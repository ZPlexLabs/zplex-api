package zechs.zplex.userdata.service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import zechs.zplex.auth.model.User;
import zechs.zplex.common.model.Library;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.config.service.FilterConfigService;
import zechs.zplex.config.service.ParentalRatingNormalizer;
import zechs.zplex.userdata.model.api.ContinueWatchingItem;
import zechs.zplex.userdata.model.api.CursorPage;
import zechs.zplex.userdata.model.api.MediaSummary;
import zechs.zplex.userdata.model.api.PlayedResponse;
import zechs.zplex.userdata.model.api.PlaylistDetailResponse;
import zechs.zplex.userdata.model.api.PlaylistItemResponse;
import zechs.zplex.userdata.model.api.PlaylistResponse;
import zechs.zplex.userdata.model.api.WatchlistItemResponse;
import zechs.zplex.userdata.repository.PlaylistRepository;

import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

@Service
@Transactional
public class UserDataReadService {
    private static final String MEDIA_JOIN = """
            JOIN LATERAL (
                SELECT m.title, m.poster_path, m.parental_rating FROM movies m
                WHERE :allowMovies AND w.media_type = 'MOVIE' AND m.id = w.tmdb_id
                UNION ALL
                SELECT s.title, s.poster_path, s.parental_rating FROM shows s
                WHERE :allowShows AND w.media_type = 'SHOW' AND s.id = w.tmdb_id
            ) media ON true
            """;
    private static final String MEDIA_ACCESS = """
            AND (CAST(:allowed AS text[]) IS NULL OR media.parental_rating = ANY(CAST(:allowed AS text[]))
                 OR (:unratedAllowed AND (media.parental_rating IS NULL
                       OR media.parental_rating = ANY(CAST(:unrated AS text[])))))
            AND NOT EXISTS (SELECT FROM user_blacklist b
                WHERE b.username = :owner AND b.media_type = w.media_type AND b.tmdb_id = w.tmdb_id)
            """;
    private static final String PLAYABLE = """
            AND (w.media_type = 'MOVIE' OR EXISTS (
                SELECT FROM seasons s JOIN episodes e ON e.season_id = s.id
                JOIN files f ON f.id = e.file_id
                WHERE s.show_id = w.tmdb_id AND s.season_number = w.season_number
                  AND e.episode_number = w.episode_number))
            """;

    private final WatchStateOwner owner;
    private final FilterConfigService filters;
    private final ParentalRatingNormalizer ratings;
    private final PlaylistRepository playlists;
    private final JdbcClient jdbc;

    public UserDataReadService(WatchStateOwner owner, FilterConfigService filters,
                               ParentalRatingNormalizer ratings, PlaylistRepository playlists, JdbcClient jdbc) {
        this.owner = owner;
        this.filters = filters;
        this.ratings = ratings;
        this.playlists = playlists;
        this.jdbc = jdbc;
    }

    public CursorPage<ContinueWatchingItem> progress(UUID accountId, boolean resumeOnly, int limit, String cursor) {
        return page(owner.forRead(accountId), resumeOnly ? Source.RESUME : Source.HISTORY,
                null, limit, cursor, (rs, row) -> new ContinueWatchingItem(rs.getLong("id"), type(rs),
                        rs.getInt("tmdb_id"), rs.getInt("season_number"), rs.getInt("episode_number"),
                        rs.getLong("progress_ms"), rs.getLong("duration_ms"), instant(rs, "updated_at"), media(rs)));
    }

    public CursorPage<WatchlistItemResponse> watchlist(UUID accountId, int limit, String cursor) {
        return page(owner.forRead(accountId), Source.WATCHLIST, null, limit, cursor,
                (rs, row) -> new WatchlistItemResponse(type(rs), rs.getInt("tmdb_id"), instant(rs, "added_at"), media(rs)));
    }

    public CursorPage<PlayedResponse> played(UUID accountId, int limit, String cursor) {
        return page(owner.forRead(accountId), Source.PLAYED, null, limit, cursor,
                (rs, row) -> new PlayedResponse(type(rs), rs.getInt("tmdb_id"), rs.getInt("season_number"),
                        rs.getInt("episode_number"), instant(rs, "played_at"), media(rs)));
    }

    public CursorPage<PlaylistResponse> playlists(UUID accountId, int limit, String cursor) {
        return page(owner.forRead(accountId), Source.PLAYLISTS, null, limit, cursor,
                (rs, row) -> new PlaylistResponse(rs.getLong("id"), rs.getString("name"),
                        instant(rs, "created_at"), instant(rs, "updated_at")));
    }

    public Optional<PlaylistDetailResponse> playlist(UUID accountId, long playlistId, int limit, String cursor) {
        User user = owner.forRead(accountId);
        return playlists.findByIdAndUsername(playlistId, user.getUsername()).map(playlist ->
                PlaylistDetailResponse.from(playlist, page(user, Source.PLAYLIST_ITEMS, playlistId, limit, cursor,
                        (rs, row) -> new PlaylistItemResponse(rs.getLong("id"), type(rs), rs.getInt("tmdb_id"),
                                rs.getInt("position"), instant(rs, "added_at"), media(rs)))));
    }

    Set<Long> visiblePlaylistItems(User user, long playlistId) {
        return bindMediaAccess(jdbc.sql("""
                SELECT w.id FROM playlist_item w %s
                WHERE w.playlist_id = :playlistId %s
                """.formatted(MEDIA_JOIN, MEDIA_ACCESS)).param("playlistId", playlistId), user)
                .query(Long.class).set();
    }

    private <T> CursorPage<T> page(User user, Source source, Long playlistId, int limit, String cursor, RowMapper<T> mapper) {
        boolean positions = source == Source.PLAYLIST_ITEMS;
        boolean withMedia = source != Source.PLAYLISTS;
        String scope = positions ? source.name() + playlistId : source.name();
        Cursor after = Cursor.parse(cursor, scope, positions);
        String direction = positions ? "ASC" : "DESC";
        String where = positions ? "w.playlist_id = :playlistId" : "w.username = :owner";
        if (source == Source.RESUME) {
            where += " AND w.resume_visible";
        }
        if (source == Source.RESUME || source == Source.HISTORY || source == Source.PLAYED) {
            where += "\n" + PLAYABLE;
        }
        if (withMedia) {
            where += "\n" + MEDIA_ACCESS;
        }
        if (after != null) {
            where += " AND (w.%s, w.id) %s (CAST(:sortValue AS %s), :rowId)".formatted(
                    source.sort, positions ? ">" : "<", positions ? "integer" : "timestamptz");
        }
        var statement = jdbc.sql("""
                SELECT w.*%s FROM %s w %s
                WHERE %s
                ORDER BY w.%s %s, w.id %s LIMIT :limit
                """.formatted(withMedia ? ", media.title, media.poster_path" : "", source.table,
                withMedia ? MEDIA_JOIN : "", where, source.sort, direction, direction))
                .param("owner", user.getUsername()).param("limit", limit + 1);
        if (positions) {
            statement.param("playlistId", playlistId);
        }
        if (withMedia) {
            bindMediaAccess(statement, user);
        }
        if (after != null) {
            statement.param("sortValue", after.value()).param("rowId", after.id());
        }
        var rows = statement.query((rs, row) -> new PageRow<>(mapper.mapRow(rs, row), new Cursor(
                positions ? Integer.toString(rs.getInt(source.sort)) : instant(rs, source.sort).toString(),
                rs.getLong("id")))).list();
        String next = rows.size() > limit ? rows.get(limit - 1).cursor().encode(scope) : null;
        return new CursorPage<>(rows.stream().limit(limit).map(PageRow::item).toList(), next);
    }

    private JdbcClient.StatementSpec bindMediaAccess(JdbcClient.StatementSpec statement, User user) {
        var storedRatings = Stream.of(MediaType.MOVIE, MediaType.SHOW)
                .flatMap(type -> filters.getFilterConfig(type).getParentalRatings().stream()).distinct().toList();
        return statement.param("owner", user.getUsername())
                .param("allowMovies", permits(user, Library.MOVIES))
                .param("allowShows", permits(user, Library.SHOWS))
                .param("allowed", ratings.allowedRatings(storedRatings,
                        user.getMaxRatingRank(), user.isAllowUnrated()), Types.ARRAY)
                .param("unratedAllowed", user.isAllowUnrated())
                .param("unrated", ratings.unratedRatings(storedRatings), Types.ARRAY);
    }

    private static boolean permits(User user, Library library) {
        return Arrays.stream(user.getAllowedLibraries()).anyMatch(id -> id == library.getId());
    }

    private static MediaType type(ResultSet rs) throws SQLException {
        return MediaType.valueOf(rs.getString("media_type"));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static MediaSummary media(ResultSet rs) throws SQLException {
        return new MediaSummary(rs.getString("title"), rs.getString("poster_path"));
    }

    private enum Source {
        RESUME("watch_progress", "updated_at"), HISTORY("watch_progress", "updated_at"),
        WATCHLIST("watchlist", "added_at"), PLAYED("played", "played_at"),
        PLAYLISTS("playlist", "updated_at"), PLAYLIST_ITEMS("playlist_item", "position");

        private final String table;
        private final String sort;

        Source(String table, String sort) {
            this.table = table;
            this.sort = sort;
        }
    }

    private record PageRow<T>(T item, Cursor cursor) {}

    private record Cursor(String value, long id) {
        String encode(String scope) {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(
                    (scope + "|" + value + "|" + id).getBytes(StandardCharsets.UTF_8));
        }

        static Cursor parse(String encoded, String scope, boolean positions) {
            if (encoded == null) {
                return null;
            }
            try {
                if (encoded.length() <= 160) {
                    String[] fields = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8).split("\\|", -1);
                    if (fields.length == 3 && fields[0].equals(scope)) {
                        long id = Long.parseLong(fields[2]);
                        if (id > 0 && positions) {
                            int position = Integer.parseInt(fields[1]);
                            if (position >= 0) {
                                return new Cursor(Integer.toString(position), id);
                            }
                        } else if (id > 0) {
                            Instant instant = Instant.parse(fields[1]);
                            int year = instant.atOffset(ZoneOffset.UTC).getYear();
                            if (year >= 1 && year <= 9999) {
                                return new Cursor(instant.toString(), id);
                            }
                        }
                    }
                }
            } catch (IllegalArgumentException | DateTimeException invalid) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cursor.");
            }
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid cursor.");
        }
    }
}

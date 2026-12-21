package zechs.zplex.media.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.media.model.NextEpisode;
import zechs.zplex.media.model.WatchState;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
public class CatalogWatchStateRepository {
    private static final String MOVIES = """
            SELECT m.id AS target_id, m.id AS tmdb_id, 0 AS season_number, 0 AS episode_number
            FROM movies m JOIN files f ON f.id = m.file_id WHERE m.id IN (:ids)
            """;
    private static final String EPISODES = """
            SELECT %s AS target_id, s.show_id AS tmdb_id, s.id AS season_id, s.season_number,
                   e.id AS episode_id, e.episode_number, e.title
            FROM seasons s JOIN episodes e ON e.season_id = s.id
            JOIN files f ON f.id = e.file_id
            WHERE e.episode_number > 0 AND %s
            """;
    private static final String STATES = """
            WITH candidates AS (%s), states AS (
                SELECT c.*, p.id IS NOT NULL AS played, w.progress_ms, w.duration_ms, w.updated_at,
                       COALESCE(w.resume_visible, false) AS resume_visible
                FROM candidates c JOIN users u ON u.account_id = :accountId
                LEFT JOIN played p ON p.username = u.username AND p.media_type = :type
                  AND p.tmdb_id = c.tmdb_id AND p.season_number = c.season_number
                  AND p.episode_number = c.episode_number
                LEFT JOIN watch_progress w ON w.username = u.username AND w.media_type = :type
                  AND w.tmdb_id = c.tmdb_id AND w.season_number = c.season_number
                  AND w.episode_number = c.episode_number
            )
            """;

    private final JdbcClient jdbc;

    public CatalogWatchStateRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Map<Integer, WatchState> titles(UUID accountId, MediaType type, Collection<Integer> visibleIds) {
        if (visibleIds.isEmpty()) {
            return Map.of();
        }
        String candidates = type == MediaType.MOVIE ? MOVIES
                : EPISODES.formatted("s.show_id", "s.show_id IN (:ids) AND s.season_number > 0");
        return read(aggregate(candidates, accountId, type).param("ids", visibleIds));
    }

    public Map<Integer, WatchState> seasons(UUID accountId, int visibleShowId) {
        return read(aggregate(EPISODES.formatted("s.id", "s.show_id = :showId"), accountId, MediaType.SHOW)
                .param("showId", visibleShowId));
    }

    public Map<Integer, WatchState> episodes(UUID accountId, int visibleShowId, int seasonId) {
        return read(aggregate(EPISODES.formatted("e.id", "s.show_id = :showId AND s.id = :seasonId"),
                accountId, MediaType.SHOW).param("showId", visibleShowId).param("seasonId", seasonId));
    }

    public Optional<NextEpisode> nextEpisode(UUID accountId, int visibleShowId) {
        return jdbc.sql(STATES.formatted(EPISODES.formatted("s.show_id", "s.show_id = :showId AND s.season_number > 0")) + """
                SELECT *, false AS aggregate_played FROM states WHERE NOT played
                ORDER BY resume_visible DESC, CASE WHEN resume_visible THEN updated_at END DESC NULLS LAST,
                         season_number, episode_number, episode_id
                LIMIT 1
                """).param("accountId", accountId).param("type", MediaType.SHOW.name()).param("showId", visibleShowId)
                .query((rs, row) -> new NextEpisode(rs.getInt("episode_id"), rs.getInt("season_id"),
                        rs.getInt("season_number"), rs.getInt("episode_number"), rs.getString("title"), state(rs)))
                .optional();
    }

    private JdbcClient.StatementSpec aggregate(String candidates, UUID accountId, MediaType type) {
        return jdbc.sql(STATES.formatted(candidates) + """
                SELECT DISTINCT ON (target_id) *, bool_and(played) OVER (PARTITION BY target_id) AS aggregate_played
                FROM states
                ORDER BY target_id, resume_visible DESC, updated_at DESC NULLS LAST, season_number, episode_number
                """).param("accountId", accountId).param("type", type.name());
    }

    private static Map<Integer, WatchState> read(JdbcClient.StatementSpec statement) {
        return statement.query(rs -> {
            Map<Integer, WatchState> states = new HashMap<>();
            while (rs.next()) {
                states.put(rs.getInt("target_id"), state(rs));
            }
            return states;
        });
    }

    private static WatchState state(ResultSet rs) throws SQLException {
        var updated = rs.getObject("updated_at", OffsetDateTime.class);
        WatchState.Progress progress = updated == null ? null : new WatchState.Progress(rs.getInt("season_number"),
                rs.getInt("episode_number"), rs.getLong("progress_ms"), rs.getLong("duration_ms"),
                updated.toInstant(), rs.getBoolean("resume_visible"));
        return new WatchState(rs.getBoolean("aggregate_played"), progress);
    }
}

package zechs.zplex.tvshows.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.common.model.UserAccess;
import zechs.zplex.config.service.FilterConfigService;
import zechs.zplex.config.service.ParentalRatingNormalizer;
import zechs.zplex.filter_parser.model.Filter;
import zechs.zplex.media.model.MediaListItem;
import zechs.zplex.media.model.query_filters.OrderBy;
import zechs.zplex.media.model.query_filters.SortBy;
import zechs.zplex.media.repository.MediaRepository;
import zechs.zplex.tvshows.model.Episode;
import zechs.zplex.tvshows.model.LatestTvShow;
import zechs.zplex.tvshows.model.Season;
import zechs.zplex.tvshows.model.TvShowDetails;
import zechs.zplex.tvshows.model.mapper.EpisodeMapper;
import zechs.zplex.tvshows.model.mapper.LatestTvShowMapper;
import zechs.zplex.tvshows.model.mapper.SeasonMapper;
import zechs.zplex.tvshows.model.mapper.TvShowDetailsMapper;

import java.sql.PreparedStatement;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

@Repository
public class TvShowsRepository extends MediaRepository {

    private static final Logger LOGGER = Logger.getLogger(TvShowsRepository.class.getName());
    private static final String SHOWS_TABLE_NAME = "shows";
    private static final String SHOWS_DETAILS_VIEW_NAME = "show_details_mv";

    public TvShowsRepository(JdbcTemplate jdbcTemplate, FilterConfigService filterConfigService,
                             ParentalRatingNormalizer ratingNormalizer) {
        super(jdbcTemplate, filterConfigService, ratingNormalizer, MediaType.SHOW);
    }

    @Override
    protected String getTableName() {
        return SHOWS_TABLE_NAME;
    }

    public List<LatestTvShow> getLatestShows(int count, UserAccess access) {
        String sql = """
                    SELECT s.id AS tmdbId,
                           s.title,
                           s.poster_path,
                           s.backdrop_path,
                           COUNT(f.id) AS episodes,
                           CASE
                               WHEN s.release_year_to = 2147483647 THEN CONCAT(s.release_year, ' - Present')
                               WHEN s.release_year_to IS NULL THEN s.release_year::TEXT
                               ELSE s.release_year || ' - ' || s.release_year_to
                           END AS release
                    FROM shows s
                             INNER JOIN seasons se ON s.id = se.show_id
                             INNER JOIN episodes e ON se.id = e.season_id
                             INNER JOIN files f ON e.file_id = f.id
                    WHERE %s
                    GROUP BY s.id, s.title, s.poster_path, s.backdrop_path, s.release_year, s.release_year_to
                    ORDER BY MAX(f.modified_time) DESC NULLS LAST, s.id ASC
                    LIMIT ?
                """.formatted(accessPredicateSql("s"));
        LOGGER.info("Fetching " + count + " latest shows from database...");
        RatingParameters ratings = ratingParameters(access);
        return jdbcTemplate.query(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql);
            int index = bindAccessPredicate(ps, 1, connection, access, ratings);
            ps.setInt(index, count);
            return ps;
        }, new LatestTvShowMapper());
    }

    public List<MediaListItem> getShows(Filter filter, SortBy sort, OrderBy order, int pageNumber, int pageSize,
                                        boolean includeNull, UserAccess access, UUID accountId, String query) {
        return getMedia(filter, sort, order, pageNumber, pageSize, includeNull, access, accountId, query);
    }

    public Integer countShows(Filter filter, SortBy sort, boolean includeNull, UserAccess access,
                              UUID accountId, String query) {
        return countMedia(filter, sort, includeNull, access, accountId, query);
    }

    public TvShowDetails getShowById(Integer tmdbId) {
        String sql = """
                SELECT v.*, source.imdb_rating AS numeric_imdb_rating,
                       to_char(to_timestamp(source.release_date / 1000.0) AT TIME ZONE 'UTC',
                               'YYYY-MM-DD') AS iso_release_date,
                       v.latest_season || jsonb_build_object('release_date',
                           to_char(to_timestamp(se.release_date / 1000.0) AT TIME ZONE 'UTC',
                                   'YYYY-MM-DD')) AS canonical_latest_season
                FROM %s v JOIN shows source ON source.id = v.id
                LEFT JOIN seasons se ON se.show_id = v.id AND se.id = (v.latest_season->>'id')::int
                WHERE v.id = ?
                """.formatted(SHOWS_DETAILS_VIEW_NAME);
        LOGGER.info("Fetching " + tmdbId + " TV Show details from database...");
        return jdbcTemplate.queryForObject(sql, new TvShowDetailsMapper(), tmdbId);
    }

    // Lightweight rating lookup for access checks on child endpoints; throws EmptyResultDataAccessException if the show is missing.
    public String getShowRating(Integer tmdbId) {
        String sql = "SELECT parental_rating FROM shows WHERE id = ? LIMIT 1";
        return jdbcTemplate.queryForObject(sql, String.class, tmdbId);
    }


    public List<Season> getSeasonsByShowId(Integer tmdbId) {
        String sql = """
                WITH episode_count AS (SELECT season_id, COUNT(*) AS episode_count FROM episodes GROUP BY season_id)
                SELECT s.id,
                       s.name,
                       to_char(to_timestamp(s.release_date / 1000.0) AT TIME ZONE 'UTC', 'YYYY-MM-DD') AS release_date,
                       s.release_year,
                       s.poster_path,
                       s.season_number,
                       ec.episode_count
                FROM seasons s
                         LEFT JOIN episode_count ec ON s.id = ec.season_id
                WHERE s.show_id = ?
                ORDER BY s.season_number
                """;
        LOGGER.info("Fetching seasons for TV Show ID " + tmdbId + " from database...");
        return jdbcTemplate.query(sql, new SeasonMapper(), tmdbId);
    }

    public List<Episode> getEpisodesBySeasonId(Integer tmdbId, Integer seasonId) {
        String sql = """
                SELECT e.id, e.title, e.episode_number, e.season_number, e.overview, e.runtime,
                       to_char(to_timestamp(e.airdate / 1000.0) AT TIME ZONE 'UTC', 'YYYY-MM-DD') AS release_date,
                       e.still_path, e.file_id, f.size AS file_size_bytes
                FROM episodes e LEFT JOIN files f ON f.id = e.file_id
                WHERE e.season_id = ?
                  AND EXISTS (SELECT 1 FROM seasons
                              WHERE id = e.season_id AND show_id = ?)
                ORDER BY e.episode_number
                """;
        LOGGER.info("Fetching episodes for Season ID " + seasonId + " from database...");
        return jdbcTemplate.query(sql, new EpisodeMapper(), seasonId, tmdbId);
    }
}

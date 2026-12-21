package zechs.zplex.movies.repository;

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
import zechs.zplex.movies.model.LatestMovie;
import zechs.zplex.movies.model.MovieDetails;
import zechs.zplex.movies.model.mapper.LatestMovieMapper;
import zechs.zplex.movies.model.mapper.MovieDetailsMapper;

import java.sql.PreparedStatement;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

@Repository
public class MoviesRepository extends MediaRepository {

    private static final Logger LOGGER = Logger.getLogger(MoviesRepository.class.getName());
    private static final String MOVIES_TABLE_NAME = "movies";
    private static final String MOVIES_DETAILS_VIEW_NAME = "movie_details_mv";

    public MoviesRepository(JdbcTemplate jdbcTemplate, FilterConfigService filterConfigService,
                            ParentalRatingNormalizer ratingNormalizer) {
        super(jdbcTemplate, filterConfigService, ratingNormalizer, MediaType.MOVIE);
    }

    @Override
    protected String getTableName() {
        return MOVIES_TABLE_NAME;
    }

    public List<LatestMovie> getLatestMovies(int count, UserAccess access) {
        String sql = "SELECT m.id, m.title, m.poster_path, m.backdrop_path, m.release_year " +
                "FROM movies m INNER JOIN files f ON m.file_id = f.id " +
                "WHERE " + accessPredicateSql("m") + " " +
                "ORDER BY f.modified_time DESC NULLS LAST, m.id ASC LIMIT ?";
        LOGGER.info("Fetching " + count + " latest movies from database...");
        RatingParameters ratings = ratingParameters(access);
        return jdbcTemplate.query(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql);
            int index = bindAccessPredicate(ps, 1, connection, access, ratings);
            ps.setInt(index, count);
            return ps;
        }, new LatestMovieMapper());
    }

    public List<MediaListItem> getMovies(Filter filter, SortBy sort, OrderBy order, int pageNumber, int pageSize,
                                         boolean includeNull, UserAccess access, UUID accountId, String query) {
        return getMedia(filter, sort, order, pageNumber, pageSize, includeNull, access, accountId, query);
    }

    public Integer countMovies(Filter filter, SortBy sort, boolean includeNull, UserAccess access,
                               UUID accountId, String query) {
        return countMedia(filter, sort, includeNull, access, accountId, query);
    }

    public MovieDetails getMovieById(Integer tmdbId) {
        String sql = """
                SELECT m.*, f.size AS file_size_bytes, source.imdb_rating AS numeric_imdb_rating,
                       to_char(to_timestamp(source.release_date / 1000.0) AT TIME ZONE 'UTC',
                               'YYYY-MM-DD') AS iso_release_date
                FROM %s m JOIN movies source ON source.id = m.id
                LEFT JOIN files f ON f.id = m.file_id WHERE m.id = ?
                """.formatted(MOVIES_DETAILS_VIEW_NAME);
        LOGGER.info("Fetching " + tmdbId + " movie details from database...");
        return jdbcTemplate.queryForObject(sql, new MovieDetailsMapper(), tmdbId);
    }

}

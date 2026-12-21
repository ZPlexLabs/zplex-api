package zechs.zplex.media.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.common.model.UserAccess;
import zechs.zplex.config.model.FilterConfig;
import zechs.zplex.config.service.FilterConfigService;
import zechs.zplex.config.service.ParentalRatingNormalizer;
import zechs.zplex.filter_parser.model.Filter;
import zechs.zplex.filter_parser.model.enums.Playstate;
import zechs.zplex.filter_parser.model.enums.Status;
import zechs.zplex.filter_parser.utils.FilterSanitizer;
import zechs.zplex.filter_parser.utils.FilterValidator;
import zechs.zplex.media.model.MediaListItem;
import zechs.zplex.media.model.mapper.MediaListItemMapper;
import zechs.zplex.media.model.query_filters.OrderBy;
import zechs.zplex.media.model.query_filters.SortBy;

import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public abstract class MediaRepository {

    private static final Logger LOGGER = Logger.getLogger(MediaRepository.class.getName());

    protected final JdbcTemplate jdbcTemplate;
    private final FilterConfigService filterConfigService;
    protected final MediaType mediaType;
    protected final ParentalRatingNormalizer ratingNormalizer;

    protected MediaRepository(JdbcTemplate jdbcTemplate, FilterConfigService filterConfigService,
                              ParentalRatingNormalizer ratingNormalizer, MediaType mediaType) {
        this.jdbcTemplate = jdbcTemplate;
        this.mediaType = mediaType;
        this.ratingNormalizer = ratingNormalizer;
        this.filterConfigService = filterConfigService;
    }

    protected abstract String getTableName();

    public List<MediaListItem> getMedia(Filter filter, SortBy sort, OrderBy order,
                                        int pageNumber, int pageSize, boolean includeNull, UserAccess access,
                                        UUID accountId, String query) {
        FilterConfig filterConfig = filterConfigService.getFilterConfig(mediaType);
        FilterValidator.validateFilters(filter, filterConfig);
        FilterSanitizer.removeDuplicates(filter);
        RatingParameters ratings = ratingParameters(access, filterConfig.getParentalRatings());

        LOGGER.log(Level.INFO, "Fetching media: filter={0}, sort={1}, order={2}, pageNumber={3}, pageSize={4}, includeNull={5}",
                new Object[]{filter, sort, order, pageNumber, pageSize, includeNull});

        String sql = "SELECT * FROM search_catalog_media(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        return jdbcTemplate.query(connection ->
                        prepareMediaStatement(connection, sql, filter, sort, order, includeNull,
                                pageNumber, pageSize, access, ratings, accountId, query),
                new MediaListItemMapper());
    }

    public Integer countMedia(Filter filter, SortBy sort, boolean includeNull, UserAccess access,
                              UUID accountId, String query) {
        FilterConfig filterConfig = filterConfigService.getFilterConfig(mediaType);
        FilterValidator.validateFilters(filter, filterConfig);
        FilterSanitizer.removeDuplicates(filter);
        RatingParameters ratings = ratingParameters(access, filterConfig.getParentalRatings());

        LOGGER.log(Level.INFO, "Counting media: filter={0}, includeNull={1}", new Object[]{filter, includeNull});

        String sql = "SELECT count_catalog_media(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) AS total";

        List<Integer> results = jdbcTemplate.query(connection ->
                        prepareMediaStatement(connection, sql, filter, sort, null, includeNull, null, null,
                                access, ratings, accountId, query),
                (rs, rowNum) -> rs.getInt("total"));

        return results.isEmpty() ? 0 : results.getFirst();
    }

    private PreparedStatement prepareMediaStatement(Connection connection, String sql, Filter filter,
                                                    SortBy sort, OrderBy order, boolean includeNull,
                                                    Integer pageNumber, Integer pageSize, UserAccess access,
                                                    RatingParameters ratings, UUID accountId, String query) throws SQLException {
        PreparedStatement ps = connection.prepareStatement(sql);
        int paramIndex = 1;

        ps.setString(paramIndex++, getTableName());
        setArrayOrNull(ps, paramIndex++, connection, filter.getStudios().toArray(new Integer[0]), "INTEGER");
        setArrayOrNull(ps, paramIndex++, connection, filter.getParentalRatings().toArray(new String[0]), "TEXT");
        setArrayOrNull(ps, paramIndex++, connection, filter.getYears().toArray(new Integer[0]), "INTEGER");
        setArrayOrNull(ps, paramIndex++, connection, filter.getGenres().toArray(new Integer[0]), "INTEGER");

        if (sort != null) {
            ps.setString(paramIndex++, sort.name().toLowerCase(Locale.ENGLISH));
        }
        if (order != null) {
            ps.setString(paramIndex++, order.name());
        }

        ps.setBoolean(paramIndex++, includeNull);

        if (pageNumber != null && pageSize != null) {
            ps.setInt(paramIndex++, pageNumber);
            ps.setInt(paramIndex++, pageSize);
        }

        paramIndex = setAccessParams(ps, paramIndex, connection, access, ratings);
        ps.setString(paramIndex++, query == null || query.isBlank() ? null : query.strip());
        Status status = filter.getStatus();
        ps.setString(paramIndex++, status == null || status == Status.ANY ? null : status.name().toLowerCase(Locale.ROOT));
        Playstate playstate = filter.getPlaystate();
        ps.setString(paramIndex++, playstate == null || playstate == Playstate.ANY ? null : playstate.name().toLowerCase(Locale.ROOT));
        ps.setObject(paramIndex, accountId);

        return ps;
    }

    // Binds the four trailing access params: allowed ratings (NULL = no ceiling), allowUnrated, unrated ratings, blacklist ids.
    private int setAccessParams(PreparedStatement ps, int index, Connection connection, UserAccess access,
                                RatingParameters ratings) throws SQLException {
        setArrayExact(ps, index++, connection, ratings.allowed(), "TEXT");
        ps.setBoolean(index++, access.isAllowUnrated());
        setArrayExact(ps, index++, connection, ratings.unrated(), "TEXT");
        Set<Integer> blacklist = access.getBlacklistedTmdbIds(mediaType);
        setArrayExact(ps, index++, connection, blacklist.toArray(new Integer[0]), "INTEGER");
        return index;
    }

    // Access WHERE fragment for inline queries (7 placeholders): keeps rows within the rating ceiling (or unrated when allowed) and not blacklisted.
    protected String accessPredicateSql(String alias) {
        return "(?::text[] IS NULL"
                + " OR " + alias + ".parental_rating = ANY(?::text[])"
                + " OR (? AND (" + alias + ".parental_rating IS NULL"
                + " OR (?::text[] IS NOT NULL AND " + alias + ".parental_rating = ANY(?::text[])))))"
                + " AND (?::int[] IS NULL OR " + alias + ".id <> ALL(?::int[]))";
    }

    // Binds the 7 placeholders of accessPredicateSql in order; returns the next index.
    protected int bindAccessPredicate(PreparedStatement ps, int index, Connection connection, UserAccess access,
                                      RatingParameters ratings) throws SQLException {
        String[] allowed = ratings.allowed();
        String[] unrated = ratings.unrated();
        Integer[] blacklist = access.getBlacklistedTmdbIds(mediaType).toArray(new Integer[0]);
        setArrayExact(ps, index++, connection, allowed, "TEXT");
        setArrayExact(ps, index++, connection, allowed, "TEXT");
        ps.setBoolean(index++, access.isAllowUnrated());
        setArrayExact(ps, index++, connection, unrated, "TEXT");
        setArrayExact(ps, index++, connection, unrated, "TEXT");
        setArrayExact(ps, index++, connection, blacklist, "INTEGER");
        setArrayExact(ps, index++, connection, blacklist, "INTEGER");
        return index;
    }

    protected RatingParameters ratingParameters(UserAccess access) {
        return ratingParameters(access, filterConfigService.getFilterConfig(mediaType).getParentalRatings());
    }

    private RatingParameters ratingParameters(UserAccess access, List<String> ratings) {
        return new RatingParameters(ratingNormalizer.allowedRatings(ratings, access.getMaxRatingRank(), access.isAllowUnrated()),
                ratingNormalizer.unratedRatings(ratings));
    }

    protected record RatingParameters(String[] allowed, String[] unrated) {
    }

    private Array createArrayOrNull(Connection connection, Object[] values, String sqlType) throws SQLException {
        if (values == null || values.length == 0) {
            return null;
        }
        return connection.createArrayOf(sqlType, values);
    }

    private void setArrayOrNull(PreparedStatement ps, int index, Connection connection, Object[] values, String sqlType) throws SQLException {
        Array array = createArrayOrNull(connection, values, sqlType);
        if (array == null) {
            ps.setNull(index, java.sql.Types.ARRAY);
        } else {
            ps.setArray(index, array);
        }
    }

    // Sends an empty array as a real empty array (a restriction), reserving SQL NULL for "no restriction".
    private void setArrayExact(PreparedStatement ps, int index, Connection connection, Object[] values, String sqlType) throws SQLException {
        if (values == null) {
            ps.setNull(index, java.sql.Types.ARRAY);
        } else {
            ps.setArray(index, connection.createArrayOf(sqlType, values));
        }
    }
}
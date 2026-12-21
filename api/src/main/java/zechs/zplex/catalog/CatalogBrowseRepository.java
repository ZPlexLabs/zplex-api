package zechs.zplex.catalog;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import zechs.zplex.common.model.Library;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.common.model.PaginatedResponse;
import zechs.zplex.common.model.UserAccess;
import zechs.zplex.config.service.FilterConfigService;
import zechs.zplex.config.service.ParentalRatingNormalizer;

import java.sql.Types;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

@Repository
class CatalogBrowseRepository {
    private static final String VISIBLE = """
            WITH visible AS (
                SELECT 'MOVIE' AS media_type, m.* FROM catalog_candidates('movies', NULL, NULL, NULL,
                    NULL, 'title', true, CAST(:allowed AS text[]), :allowUnrated, CAST(:unrated AS text[]),
                    CAST(:movieBlacklist AS int[]), NULL, NULL, NULL, :accountId) m WHERE :allowMovies
                UNION ALL
                SELECT 'SHOW' AS media_type, s.* FROM catalog_candidates('shows', NULL, NULL, NULL,
                    NULL, 'title', true, CAST(:allowed AS text[]), :allowUnrated, CAST(:unrated AS text[]),
                    CAST(:showBlacklist AS int[]), NULL, NULL, NULL, :accountId) s WHERE :allowShows
            )
            """;
    private static final String CREDITS = """
            , credits AS (
                SELECT 'MOVIE' AS media_type, id, name, image FROM movie_casts
                UNION ALL SELECT 'MOVIE', id, name, image FROM movie_crews
                UNION ALL SELECT 'SHOW', id, name, image FROM show_casts
                UNION ALL SELECT 'SHOW', id, name, image FROM show_crews
            )
            """;

    private final JdbcClient jdbc;
    private final FilterConfigService filters;
    private final ParentalRatingNormalizer ratings;

    CatalogBrowseRepository(JdbcClient jdbc, FilterConfigService filters, ParentalRatingNormalizer ratings) {
        this.jdbc = jdbc;
        this.filters = filters;
        this.ratings = ratings;
    }

    PaginatedResponse<CollectionSummary> collections(UUID accountId, UserAccess access, int page, int size) {
        return browse(VISIBLE, """
                SELECT m.collection_id, count(*)::int AS title_count FROM visible v
                JOIN movies m ON v.media_type = 'MOVIE' AND m.id = v.id
                WHERE m.collection_id IS NOT NULL GROUP BY m.collection_id
                """, "collection_id", null, null, accountId, access, page, size,
                (rs, row) -> new CollectionSummary(rs.getInt("collection_id"), rs.getInt("title_count")));
    }

    PaginatedResponse<PersonSummary> people(UUID accountId, UserAccess access, int page, int size, String query) {
        return browse(VISIBLE + CREDITS, """
                SELECT lower(btrim(c.name)) AS person_key, min(btrim(c.name)) AS name, min(c.image) AS image,
                       count(DISTINCT (v.media_type, v.id))::int AS title_count
                FROM visible v JOIN credits c ON c.media_type = v.media_type AND c.id = v.id
                WHERE btrim(c.name) <> '' AND strpos(lower(btrim(c.name)), lower(:query)) > 0
                GROUP BY lower(btrim(c.name))
                """, "person_key", "query", query, accountId, access, page, size,
                (rs, row) -> new PersonSummary(rs.getString("person_key"), rs.getString("name"),
                        rs.getString("image"), rs.getInt("title_count")));
    }

    PaginatedResponse<CatalogTitle> collectionTitles(UUID accountId, UserAccess access, int page, int size, int id) {
        return titles(VISIBLE, """
                SELECT v.* FROM visible v JOIN movies m ON v.media_type = 'MOVIE' AND m.id = v.id
                WHERE m.collection_id = :collectionId
                """, "release_year NULLS LAST, id", "collectionId", id, accountId, access, page, size);
    }

    PaginatedResponse<CatalogTitle> personTitles(UUID accountId, UserAccess access, int page, int size, String key) {
        return titles(VISIBLE + CREDITS, """
                SELECT v.* FROM visible v WHERE EXISTS (
                    SELECT FROM credits c WHERE c.media_type = v.media_type AND c.id = v.id
                      AND lower(btrim(c.name)) = lower(:personKey))
                """, "title, media_type, id", "personKey", key, accountId, access, page, size);
    }

    private PaginatedResponse<CatalogTitle> titles(String cte, String query, String sort, String parameter, Object value,
                                                    UUID accountId, UserAccess access, int page, int size) {
        return browse(cte, query, sort, parameter, value, accountId, access, page, size,
                (rs, row) -> new CatalogTitle(MediaType.valueOf(rs.getString("media_type")),
                        rs.getInt("id"), rs.getString("title"), rs.getString("poster_path"),
                        rs.getObject("imdb_rating", Double.class), rs.getString("release")));
    }

    private <T> PaginatedResponse<T> browse(String cte, String query, String sort, String parameter, Object value,
                                           UUID accountId, UserAccess access, int page, int size, RowMapper<T> mapper) {
        var storedRatings = Stream.of(MediaType.MOVIE, MediaType.SHOW)
                .flatMap(type -> filters.getFilterConfig(type).getParentalRatings().stream()).distinct().toList();
        var allowed = ratings.allowedRatings(storedRatings, access.getMaxRatingRank(), access.isAllowUnrated());
        var unrated = ratings.unratedRatings(storedRatings);
        String catalog = cte + ", results AS (" + query + ")\n";
        long count = bind(catalog + "SELECT count(*) FROM results", accountId, access, parameter, value, allowed, unrated)
                .query(Long.class).single();
        int pages = Math.toIntExact(Math.ceilDiv(count, size));
        if (page > pages) {
            return new PaginatedResponse<>(List.of(), page, pages);
        }
        var data = bind(catalog + "SELECT * FROM results ORDER BY " + sort + " LIMIT :limit OFFSET :offset",
                accountId, access, parameter, value, allowed, unrated)
                .param("limit", size).param("offset", (page - 1L) * size).query(mapper).list();
        return new PaginatedResponse<>(data, page, pages);
    }

    private JdbcClient.StatementSpec bind(String sql, UUID accountId, UserAccess access, String parameter, Object value,
                                          String[] allowed, String[] unrated) {
        var statement = jdbc.sql(sql).param("accountId", accountId)
                .param("allowed", allowed, Types.ARRAY)
                .param("allowUnrated", access.isAllowUnrated())
                .param("unrated", unrated, Types.ARRAY)
                .param("allowMovies", access.isLibraryAllowed(Library.MOVIES.getId()))
                .param("allowShows", access.isLibraryAllowed(Library.SHOWS.getId()))
                .param("movieBlacklist", access.getBlacklistedTmdbIds(MediaType.MOVIE).toArray(Integer[]::new), Types.ARRAY)
                .param("showBlacklist", access.getBlacklistedTmdbIds(MediaType.SHOW).toArray(Integer[]::new), Types.ARRAY);
        return parameter == null ? statement : statement.param(parameter, value);
    }
}

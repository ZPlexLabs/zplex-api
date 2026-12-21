package zechs.zplex.config.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import zechs.zplex.common.model.Library;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.common.model.UserAccess;
import zechs.zplex.config.model.FilterConfig;
import zechs.zplex.config.model.IdNamePair;

import java.sql.Types;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class FilterConfigService {
    private static final long TTL_NANOS = Duration.ofMinutes(1).toNanos();
    private static final String TITLES = """
            WITH titles AS (
                SELECT genres, studios[1] AS studio, release_year, parental_rating FROM %s
                WHERE %s
            )
            SELECT 0 AS kind, g.id, g.name AS label FROM genres g
            JOIN (SELECT DISTINCT unnest(genres) AS id FROM titles) used ON used.id = g.id
            WHERE g.type IN ('both', :type)
            UNION ALL
            SELECT 1, s.id, s.name FROM studios s
            JOIN (SELECT DISTINCT studio FROM titles) used ON used.studio = s.id
            UNION ALL
            SELECT DISTINCT 2, release_year, NULL::text FROM titles WHERE release_year IS NOT NULL
            UNION ALL
            SELECT DISTINCT 3, NULL::int, parental_rating FROM titles WHERE parental_rating IS NOT NULL
            ORDER BY kind, label, id
            """;
    private final ConcurrentHashMap<MediaType, Snapshot> snapshots = new ConcurrentHashMap<>();
    private final JdbcClient jdbc;
    private final ParentalRatingNormalizer ratingNormalizer;

    public FilterConfigService(JdbcClient jdbc, ParentalRatingNormalizer ratingNormalizer) {
        this.jdbc = jdbc;
        this.ratingNormalizer = ratingNormalizer;
    }

    public FilterConfig getFilterConfig(MediaType type) {
        return snapshots.compute(type, (key, previous) ->
                previous != null && System.nanoTime() - previous.loadedAt() < TTL_NANOS
                        ? previous : new Snapshot(load(key, null), System.nanoTime())).config();
    }

    public FilterConfig getAccessibleFilterConfig(MediaType type, UserAccess access) {
        if (!access.isLibraryAllowed((type == MediaType.MOVIE ? Library.MOVIES : Library.SHOWS).getId())) {
            return new FilterConfig(type.name().toLowerCase(Locale.ROOT), List.of(), List.of(), List.of(), List.of());
        }
        return load(type, access);
    }

    private FilterConfig load(MediaType type, UserAccess access) {
        String table = type == MediaType.MOVIE ? "movies" : "shows";
        String filterType = type.name().toLowerCase(Locale.ROOT);
        String predicate = access == null ? "true" : """
                (CAST(:allowed AS text[]) IS NULL OR parental_rating = ANY(CAST(:allowed AS text[]))
                OR (:allowUnrated AND (parental_rating IS NULL OR parental_rating = ANY(CAST(:unrated AS text[])))))
                AND id <> ALL(CAST(:blacklist AS int[]))
                """;
        var statement = jdbc.sql(TITLES.formatted(table, predicate)).param("type", filterType);
        if (access != null) {
            var storedRatings = getFilterConfig(type).getParentalRatings();
            statement.param("allowed", ratingNormalizer.allowedRatings(storedRatings,
                            access.getMaxRatingRank(), access.isAllowUnrated()), Types.ARRAY)
                    .param("allowUnrated", access.isAllowUnrated())
                    .param("unrated", ratingNormalizer.unratedRatings(storedRatings), Types.ARRAY)
                    .param("blacklist", access.getBlacklistedTmdbIds(type).toArray(Integer[]::new), Types.ARRAY);
        }
        return statement.query(rows -> {
            List<IdNamePair> genres = new ArrayList<>();
            List<IdNamePair> studios = new ArrayList<>();
            List<Integer> years = new ArrayList<>();
            List<String> ratings = new ArrayList<>();
            while (rows.next()) {
                switch (rows.getInt("kind")) {
                    case 0 -> genres.add(new IdNamePair(rows.getInt("id"), rows.getString("label")));
                    case 1 -> studios.add(new IdNamePair(rows.getInt("id"), rows.getString("label")));
                    case 2 -> years.add(rows.getInt("id"));
                    case 3 -> ratings.add(rows.getString("label"));
                    default -> throw new IllegalStateException("Unknown catalog filter option kind");
                }
            }
            return new FilterConfig(filterType, List.copyOf(genres), List.copyOf(studios),
                    List.copyOf(years), List.copyOf(ratings));
        });
    }

    private record Snapshot(FilterConfig config, long loadedAt) {
    }
}

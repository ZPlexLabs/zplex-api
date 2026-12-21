package zechs.zplex.config.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.config.model.FilterConfig;
import zechs.zplex.config.model.IdNamePair;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class FilterConfigService {
    private static final long TTL_NANOS = Duration.ofMinutes(1).toNanos();
    private final ConcurrentHashMap<MediaType, Snapshot> snapshots = new ConcurrentHashMap<>();
    private final JdbcClient jdbc;

    public FilterConfigService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public FilterConfig getFilterConfig(MediaType type) {
        return snapshots.compute(type, (key, previous) ->
                previous != null && System.nanoTime() - previous.loadedAt() < TTL_NANOS
                        ? previous : new Snapshot(load(key), System.nanoTime())).config();
    }

    private FilterConfig load(MediaType type) {
        String table = type == MediaType.MOVIE ? "movies" : "shows";
        String filterType = type.name().toLowerCase(Locale.ROOT);
        List<IdNamePair> genres = jdbc.sql("""
                SELECT DISTINCT g.id, g.name FROM genres g
                JOIN (SELECT DISTINCT unnest(genres) AS id FROM %s) used ON used.id = g.id
                WHERE g.type IN ('both', :type)
                ORDER BY g.name, g.id
                """.formatted(table)).param("type", filterType).query(FilterConfigService::mapOption).list();
        List<IdNamePair> studios = jdbc.sql("""
                SELECT DISTINCT s.id, s.name FROM studios s
                JOIN (SELECT DISTINCT studios[1] AS id FROM %s) used ON used.id = s.id
                ORDER BY s.name, s.id
                """.formatted(table)).query(FilterConfigService::mapOption).list();
        List<Integer> years = jdbc.sql("""
                SELECT DISTINCT release_year FROM %s WHERE release_year IS NOT NULL ORDER BY release_year
                """.formatted(table)).query(Integer.class).list();
        List<String> ratings = jdbc.sql("""
                SELECT DISTINCT parental_rating FROM %s WHERE parental_rating IS NOT NULL ORDER BY parental_rating
                """.formatted(table)).query(String.class).list();
        return new FilterConfig(filterType, List.copyOf(genres), List.copyOf(studios),
                List.copyOf(years), List.copyOf(ratings));
    }

    private static IdNamePair mapOption(java.sql.ResultSet row, int rowNum) throws java.sql.SQLException {
        return new IdNamePair(row.getInt("id"), row.getString("name"));
    }

    private record Snapshot(FilterConfig config, long loadedAt) {
    }
}

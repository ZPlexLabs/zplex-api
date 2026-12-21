package zechs.zplex.userdata.service;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.service.UserAccessService;
import zechs.zplex.common.model.Library;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.common.model.UserAccess;
import zechs.zplex.config.service.ParentalRatingNormalizer;

@Component
class WatchStateCatalog {
    private final JdbcClient jdbc;
    private final UserAccessService accessService;
    private final ParentalRatingNormalizer ratings;

    WatchStateCatalog(JdbcClient jdbc, UserAccessService accessService, ParentalRatingNormalizer ratings) {
        this.jdbc = jdbc;
        this.accessService = accessService;
        this.ratings = ratings;
    }

    void requireTitle(User user, MediaType type, int tmdbId) {
        String sql = type == MediaType.MOVIE
                ? "SELECT parental_rating FROM movies WHERE id = :id"
                : "SELECT parental_rating FROM shows WHERE id = :id";
        requireVisible(user, type, tmdbId, jdbc.sql(sql).param("id", tmdbId));
    }

    void requirePlayable(User user, MediaType type, int tmdbId, Integer season, Integer episode) {
        if (type == MediaType.MOVIE) {
            if ((season != null && season != 0) || (episode != null && episode != 0)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Movies do not have a season or episode number.");
            }
            requireVisible(user, type, tmdbId, jdbc.sql("""
                    SELECT m.parental_rating FROM movies m JOIN files f ON f.id = m.file_id WHERE m.id = :id
                    """).param("id", tmdbId));
        } else {
            if (season == null || episode == null || episode < 1) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Shows require a season and positive episode number.");
            }
            requireVisible(user, type, tmdbId, jdbc.sql("""
                    SELECT s.parental_rating FROM shows s
                    WHERE s.id = :id AND EXISTS (
                        SELECT FROM seasons se
                        JOIN episodes ep ON ep.season_id = se.id
                        JOIN files f ON f.id = ep.file_id
                        WHERE se.show_id = s.id AND se.season_number = :season AND ep.episode_number = :episode
                    )
                    """).param("id", tmdbId).param("season", season).param("episode", episode));
        }
    }

    private void requireVisible(User user, MediaType type, int tmdbId, JdbcClient.StatementSpec query) {
        UserAccess access = accessService.getAccess(user);
        Library library = type == MediaType.MOVIE ? Library.MOVIES : Library.SHOWS;
        if (!access.isLibraryAllowed(library.getId()) || access.isBlacklisted(type, tmdbId)
                || !query.query((rs, row) -> access.isRatingAllowed(ratings.rankOf(rs.getString(1))))
                        .optional().orElse(false)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Title not found.");
        }
    }
}

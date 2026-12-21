package zechs.zplex.stream.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.repository.UserRepository;
import zechs.zplex.auth.service.UserAccessService;
import zechs.zplex.auth.utils.JwtUtil;
import zechs.zplex.auth.utils.JwtUtil.GrantType;
import zechs.zplex.common.capability.Capabilities;
import zechs.zplex.common.model.MediaType;
import zechs.zplex.common.model.UserAccess;
import zechs.zplex.config.service.ParentalRatingNormalizer;
import zechs.zplex.stream.model.StreamGrantResponse;

import java.net.URI;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class StreamGrantService {

    private static final Pattern FILE_ID = Pattern.compile("[A-Za-z0-9_-]+");

    private final JdbcClient jdbc;
    private final UserRepository users;
    private final UserAccessService userAccessService;
    private final ParentalRatingNormalizer ratingNormalizer;
    private final JwtUtil jwtUtil;
    private final URI workerOrigin;

    public StreamGrantService(JdbcClient jdbc, UserRepository users, UserAccessService userAccessService,
                              ParentalRatingNormalizer ratingNormalizer, JwtUtil jwtUtil,
                              @Value("${ZPLEX_STREAM_HOST:}") String streamHost) {
        this.jdbc = jdbc;
        this.users = users;
        this.userAccessService = userAccessService;
        this.ratingNormalizer = ratingNormalizer;
        this.jwtUtil = jwtUtil;
        this.workerOrigin = streamHost.isBlank() ? null : workerOrigin(streamHost.strip());
    }

    @Transactional
    public StreamGrantResponse createGrant(UUID accountId, UUID sessionId, String fileId, GrantType type) {
        // Account mutations and session revocation acquire this lock before changing authorization.
        users.lockByAccountId(accountId).orElseThrow(() -> rejected(HttpStatus.UNAUTHORIZED));
        User user = users.findActiveSessionUser(accountId, sessionId)
                .orElseThrow(() -> rejected(HttpStatus.UNAUTHORIZED));
        var capabilities = user.getCapabilitiesAsEnum();
        if (!capabilities.contains(Capabilities.STREAM)
                || (type == GrantType.DOWNLOAD && !capabilities.contains(Capabilities.DOWNLOAD))) {
            throw rejected(HttpStatus.FORBIDDEN);
        }

        if (!FILE_ID.matcher(fileId).matches()) {
            throw rejected(HttpStatus.NOT_FOUND);
        }
        UserAccess access = userAccessService.getAccess(user);
        MediaFile mediaFile = jdbc.sql("""
                    SELECT f.id, 1 AS library_id, m.id AS tmdb_id, m.parental_rating, 'MOVIE' AS media_type
                    FROM files f JOIN movies m ON m.file_id = f.id
                    WHERE f.id = :fileId
                    UNION ALL
                    SELECT f.id, 2 AS library_id, s.id AS tmdb_id, s.parental_rating, 'SHOW' AS media_type
                    FROM files f
                    JOIN episodes e ON e.file_id = f.id
                    JOIN seasons se ON se.id = e.season_id
                    JOIN shows s ON s.id = se.show_id
                    WHERE f.id = :fileId
                    """).param("fileId", fileId)
                .query((resultSet, rowNum) -> new MediaFile(
                            resultSet.getString("id"),
                            resultSet.getInt("library_id"),
                            resultSet.getInt("tmdb_id"),
                            resultSet.getString("parental_rating"),
                            MediaType.valueOf(resultSet.getString("media_type"))))
                .list().stream()
                .filter(file -> access.isLibraryAllowed(file.libraryId())
                        && access.isRatingAllowed(ratingNormalizer.rankOf(file.parentalRating()))
                        && !access.isBlacklisted(file.mediaType(), file.tmdbId()))
                .findFirst()
                .orElseThrow(() -> rejected(HttpStatus.NOT_FOUND));
        if (workerOrigin == null) {
            throw rejected(HttpStatus.SERVICE_UNAVAILABLE);
        }

        URI url = UriComponentsBuilder.fromUri(workerOrigin)
                .replacePath(null).pathSegment("api", type.route(), mediaFile.fileId()).build().toUri();
        JwtUtil.SignedGrant grant = jwtUtil.generateStreamGrant(user, mediaFile.fileId(), type);
        return new StreamGrantResponse(url, grant.token(), "Bearer", grant.expiresAt());
    }

    private static URI workerOrigin(String host) {
        URI origin = URI.create(host);
        if (!("https".equalsIgnoreCase(origin.getScheme()) || "http".equalsIgnoreCase(origin.getScheme()))
                || origin.getHost() == null || origin.getUserInfo() != null
                || origin.getQuery() != null || origin.getFragment() != null
                || (!origin.getPath().isEmpty() && !"/".equals(origin.getPath()))) {
            throw new IllegalStateException("ZPLEX_STREAM_HOST must be an HTTP(S) origin.");
        }
        return origin;
    }

    private static ResponseStatusException rejected(HttpStatus status) {
        return new ResponseStatusException(status);
    }

    private record MediaFile(String fileId, int libraryId, int tmdbId, String parentalRating, MediaType mediaType) {
    }
}

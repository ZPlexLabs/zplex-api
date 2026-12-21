package zechs.zplex.auth.utils;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;
import zechs.zplex.auth.exception.JwtTokenNotValid;
import zechs.zplex.auth.model.User;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.Locale;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

@Component
public class JwtUtil {
    private static final Logger logger = Logger.getLogger(JwtUtil.class.getName());
    private static final Duration ACCESS_LIFETIME = Duration.ofMinutes(15);
    private static final Duration GRANT_LIFETIME = Duration.ofMinutes(2);
    private static final String TOKEN_ISSUER = "zplex-api";
    private static final int MIN_KEY_LENGTH = 32;

    private final SecretKey jwtKey;
    private final SecretKey streamGrantKey;
    private final JwtParser accessParser;

    public JwtUtil() {
        String secret = System.getenv("SECRET_KEY");
        String grantSecret = System.getenv("STREAM_GRANT_SECRET");
        jwtKey = signingKey("SECRET_KEY", secret);
        streamGrantKey = signingKey("STREAM_GRANT_SECRET", grantSecret);
        if (secret.equals(grantSecret)) {
            throw new IllegalStateException("STREAM_GRANT_SECRET must be different from SECRET_KEY.");
        }
        accessParser = Jwts.parser()
                .verifyWith(jwtKey)
                .requireIssuer(TOKEN_ISSUER)
                .require("tokenType", "access")
                .build();
    }

    private static SecretKey signingKey(String name, String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_KEY_LENGTH) {
            throw new IllegalStateException(name + " must be at least " + MIN_KEY_LENGTH + " bytes.");
        }
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public AccessSession parseAccessToken(String token) {
        try {
            Claims claims = accessParser.parseSignedClaims(token).getPayload();
            String accountId = claims.getSubject();
            String sessionId = claims.get("sid", String.class);
            if (accountId == null || sessionId == null || claims.getExpiration() == null) {
                throw new IllegalArgumentException("Required access token claims are absent");
            }
            return new AccessSession(UUID.fromString(accountId), UUID.fromString(sessionId));
        } catch (JwtException | IllegalArgumentException e) {
            logger.log(Level.FINE, "Access token rejected ({0})", e.getClass().getSimpleName());
            throw new JwtTokenNotValid();
        }
    }

    public String generateAccessToken(UUID accountId, UUID sessionId, Instant sessionDeadline) {
        Instant now = Instant.now();
        Instant expires = now.plus(ACCESS_LIFETIME);
        return Jwts.builder()
                .subject(accountId.toString())
                .claim("sid", sessionId.toString())
                .id(UUID.randomUUID().toString())
                .claim("tokenType", "access")
                .issuer(TOKEN_ISSUER)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expires.isBefore(sessionDeadline) ? expires : sessionDeadline))
                .signWith(jwtKey, Jwts.SIG.HS256)
                .compact();
    }

    public SignedGrant generateStreamGrant(User user, String fileId, GrantType type) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
        Instant expires = now.plus(GRANT_LIFETIME);
        String grant = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .claim("username", user.getUsername())
                .claim("fileId", fileId)
                .claim("grantType", type.route())
                .issuer(TOKEN_ISSUER)
                .issuedAt(Date.from(now))
                .expiration(Date.from(expires))
                .signWith(streamGrantKey, Jwts.SIG.HS256)
                .compact();
        return new SignedGrant(grant, expires);
    }

    public record AccessSession(UUID accountId, UUID sessionId) {
    }

    public enum GrantType {
        STREAM, DOWNLOAD;

        public String route() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public record SignedGrant(String token, Instant expiresAt) {
    }
}

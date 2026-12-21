package zechs.zplex.auth.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import zechs.zplex.auth.model.User;
import zechs.zplex.auth.model.api.TokenRefreshResponse;
import zechs.zplex.auth.repository.UserRepository;
import zechs.zplex.auth.utils.JwtUtil;
import zechs.zplex.auth.utils.PasswordUtil;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;

@Service
public class TokenService {
    private static final Duration MAX_SESSION_AGE = Duration.ofDays(30);
    private static final Pattern REFRESH_FORMAT = Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String DUMMY_HASH = PasswordUtil.encode(UUID.randomUUID().toString());
    private static final long CLEANUP_INTERVAL_MS = TimeUnit.MINUTES.toMillis(5);

    private final JdbcClient jdbc;
    private final JwtUtil jwtUtil;
    private final UserRepository users;
    private final AtomicLong lastCleanup = new AtomicLong();

    public TokenService(JdbcClient jdbc, JwtUtil jwtUtil, UserRepository users) {
        this.jdbc = jdbc;
        this.jwtUtil = jwtUtil;
        this.users = users;
    }

    @Transactional
    public Optional<TokenRefreshResponse> login(String username, String password) {
        Optional<User> found = users.lockByUsername(username);
        String hash = found.map(User::getPassword).orElse(DUMMY_HASH);
        if (!PasswordUtil.matches(password, hash) || found.isEmpty() || found.get().getPassword() == null) {
            return Optional.empty();
        }
        User user = found.get();
        if (PasswordUtil.needsRehash(hash)) {
            if (!PasswordUtil.isValidNewPassword(password)) {
                return Optional.empty();
            }
            user.setPassword(PasswordUtil.encode(password));
        }
        UUID sessionId = UUID.randomUUID();
        Instant now = Instant.now();
        Instant expires = now.plus(MAX_SESSION_AGE);
        jdbc.sql("INSERT INTO auth_sessions (id, account_id, created_at, expires_at) VALUES (?, ?, ?, ?)")
                .params(sessionId, user.getAccountId(), utc(now), utc(expires)).update();
        return Optional.of(issueTokens(user, sessionId, expires));
    }

    @Transactional
    public Optional<TokenRefreshResponse> rotate(String refreshToken) {
        if (refreshToken == null || !REFRESH_FORMAT.matcher(refreshToken).matches()) {
            return Optional.empty();
        }
        String digest = digest(refreshToken);
        Optional<UUID> accountId = jdbc.sql("""
                SELECT s.account_id FROM auth_refresh_tokens t JOIN auth_sessions s ON s.id = t.session_id
                WHERE t.digest = ?
                """).param(digest).query(UUID.class).optional();
        if (accountId.isEmpty()) {
            return Optional.empty();
        }
        Optional<User> user = users.lockByAccountId(accountId.get());
        if (user.isEmpty()) {
            return Optional.empty();
        }
        Optional<Rotation> found = jdbc.sql("""
                SELECT s.id, s.expires_at, t.consumed_at IS NOT NULL AS consumed
                FROM auth_refresh_tokens t JOIN auth_sessions s ON s.id = t.session_id
                WHERE t.digest = ? AND s.revoked_at IS NULL AND s.expires_at > statement_timestamp()
                FOR UPDATE OF s
                """).param(digest).query((rs, row) -> new Rotation(
                rs.getObject("id", UUID.class),
                rs.getObject("expires_at", OffsetDateTime.class).toInstant(),
                rs.getBoolean("consumed"))).optional();
        if (found.isEmpty()) {
            return Optional.empty();
        }
        Rotation rotation = found.get();
        if (rotation.consumed()) {
            revokeSession(user.get().getAccountId(), rotation.sessionId());
            return Optional.empty();
        }
        jdbc.sql("UPDATE auth_refresh_tokens SET consumed_at = statement_timestamp() WHERE digest = ?")
                .param(digest).update();
        return Optional.of(issueTokens(user.get(), rotation.sessionId(), rotation.expiresAt()));
    }

    public Optional<User> authenticate(JwtUtil.AccessSession credentials) {
        return users.findActiveSessionUser(credentials.accountId(), credentials.sessionId());
    }

    @Transactional
    public void logout(UUID accountId, UUID sessionId) {
        users.lockByAccountId(accountId).ifPresent(user -> revokeSession(accountId, sessionId));
    }

    @Transactional
    public void logoutAll(UUID accountId) {
        users.lockByAccountId(accountId).ifPresent(user -> revokeAll(accountId));
    }

    private void revokeSession(UUID accountId, UUID sessionId) {
        jdbc.sql("""
                        UPDATE auth_sessions SET revoked_at = statement_timestamp()
                        WHERE account_id = ? AND id = ? AND revoked_at IS NULL
                        """).params(accountId, sessionId).update();
    }

    void revokeAll(UUID accountId) {
        jdbc.sql("""
                UPDATE auth_sessions SET revoked_at = statement_timestamp()
                WHERE account_id = ? AND revoked_at IS NULL
                """).param(accountId).update();
    }

    private TokenRefreshResponse issueTokens(User user, UUID sessionId, Instant expires) {
        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        jdbc.sql("INSERT INTO auth_refresh_tokens (digest, session_id) VALUES (?, ?)")
                .params(digest(refreshToken), sessionId).update();
        return new TokenRefreshResponse(jwtUtil.generateAccessToken(user.getAccountId(), sessionId, expires), refreshToken);
    }

    public void cleanupExpiredSessions() {
        long now = System.currentTimeMillis();
        long previous = lastCleanup.get();
        if (now - previous < CLEANUP_INTERVAL_MS || !lastCleanup.compareAndSet(previous, now)) {
            return;
        }
        jdbc.sql("""
                DELETE FROM auth_sessions WHERE id IN (
                    SELECT id FROM auth_sessions WHERE expires_at <= statement_timestamp()
                    ORDER BY expires_at LIMIT 100 FOR UPDATE SKIP LOCKED
                )
                """).update();
    }

    private static OffsetDateTime utc(Instant time) {
        return time.atOffset(ZoneOffset.UTC);
    }

    private static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Refresh token digest is unavailable.", e);
        }
    }

    private record Rotation(UUID sessionId, Instant expiresAt, boolean consumed) {
    }
}

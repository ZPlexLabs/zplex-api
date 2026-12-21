package zechs.zplex.auth.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;

@Component
public class LoginRateLimiter {

    private static final Logger LOGGER = Logger.getLogger(LoginRateLimiter.class.getName());
    private static final int MAX_LOCAL_KEYS = 2048;
    private static final String KEY_PREFIX = "login-limit:v2:";
    private static final RedisScript<Long> RESERVE = RedisScript.of("""
            local wait = 0
            for _, key in ipairs(KEYS) do
                if tonumber(redis.call('GET', key) or '0') >= tonumber(ARGV[1]) then
                    wait = math.max(wait, 1, redis.call('TTL', key))
                end
            end
            if wait > 0 then return wait end
            for _, key in ipairs(KEYS) do
                if redis.call('INCR', key) == 1 then
                    redis.call('EXPIRE', key, ARGV[2])
                end
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;
    private final int maxAttempts;
    private final long windowSeconds;
    private final Map<String, Window> local = new HashMap<>();
    private final AtomicBoolean usingFallback = new AtomicBoolean();

    public LoginRateLimiter(
            StringRedisTemplate redis,
            @Value("${zplex.login.rate-limit.max-attempts:10}") int maxAttempts,
            @Value("${zplex.login.rate-limit.window-seconds:900}") long windowSeconds) {
        if (maxAttempts < 1 || windowSeconds < 1) {
            throw new IllegalArgumentException("Login rate limit settings must be positive.");
        }
        this.redis = redis;
        this.maxAttempts = maxAttempts;
        this.windowSeconds = windowSeconds;
    }

    public long reserveAttempt(String address, String username) {
        List<String> keys = List.of(KEY_PREFIX + "ip:" + address, KEY_PREFIX + "account:" + username);
        try {
            Long wait = redis.execute(RESERVE, keys, String.valueOf(maxAttempts), String.valueOf(windowSeconds));
            if (wait == null) {
                throw new IllegalStateException("Valkey did not return a login rate limit decision.");
            }
            if (usingFallback.getAndSet(false)) {
                LOGGER.info("Login rate limiting is using Valkey again.");
            }
            return wait;
        } catch (RedisConnectionFailureException | TransientDataAccessException e) {
            if (!usingFallback.getAndSet(true)) {
                LOGGER.warning("Valkey unavailable for login rate limiting; using bounded local counters.");
            }
            return reserveLocally(keys);
        }
    }

    private synchronized long reserveLocally(List<String> keys) {
        long now = System.currentTimeMillis() / 1000;
        local.values().removeIf(counter -> counter.expiresAt() <= now);
        long wait = 0;
        int missing = 0;
        for (String key : keys) {
            Window counter = local.get(key);
            if (counter == null) {
                missing++;
            } else if (counter.attempts() >= maxAttempts) {
                wait = Math.max(wait, counter.expiresAt() - now);
            }
        }
        if (wait > 0) {
            return wait;
        }
        if (local.size() + missing > MAX_LOCAL_KEYS) {
            return local.values().stream().mapToLong(counter -> counter.expiresAt() - now)
                    .min().orElse(windowSeconds);
        }
        for (String key : keys) {
            local.compute(key, (k, counter) -> counter == null ? new Window(1, now + windowSeconds)
                    : new Window(counter.attempts() + 1, counter.expiresAt()));
        }
        return 0;
    }

    private record Window(int attempts, long expiresAt) {
    }
}

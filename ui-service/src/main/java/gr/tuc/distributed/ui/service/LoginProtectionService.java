package gr.tuc.distributed.ui.service;

import gr.tuc.distributed.ui.config.LoginProtectionProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class LoginProtectionService {

    private final LoginProtectionProperties properties;
    private final ConcurrentHashMap<String, Bucket> buckets = new ConcurrentHashMap<>();

    public LoginDecision beforeAttempt(String username, String clientIp) {
        if (!properties.isEnabled()) {
            return LoginDecision.allowed(0L);
        }

        String normalizedUser = normalizeUsername(username);
        String normalizedIp = normalizeIp(clientIp);

        BucketSnapshot user = bucket(normalizedUser).snapshot(properties);
        BucketSnapshot ip = bucket(ipKey(normalizedIp)).snapshot(properties);

        long retryAfterSeconds = Math.max(user.retryAfterSeconds, ip.retryAfterSeconds);
        if (user.locked || ip.locked) {
            return LoginDecision.blocked(retryAfterSeconds);
        }

        long delayMillis = Math.max(user.delayMillis, ip.delayMillis);
        return LoginDecision.allowed(delayMillis);
    }

    public void recordFailure(String username, String clientIp) {
        if (!properties.isEnabled()) {
            return;
        }

        String normalizedUser = normalizeUsername(username);
        String normalizedIp = normalizeIp(clientIp);

        bucket(normalizedUser).recordFailure(properties);
        bucket(ipKey(normalizedIp)).recordFailure(properties);
    }

    public void recordSuccess(String username, String clientIp) {
        if (!properties.isEnabled()) {
            return;
        }

        String normalizedUser = normalizeUsername(username);
        String normalizedIp = normalizeIp(clientIp);

        bucket(normalizedUser).clear();
        bucket(ipKey(normalizedIp)).clear();
    }

    public boolean isAuthenticationFailureStatus(int statusCode) {
        return statusCode == 400 || statusCode == 401 || statusCode == 403;
    }

    public void sleepIfNeeded(long delayMillis) {
        if (!properties.isEnabled() || delayMillis <= 0) {
            return;
        }
        try {
            Thread.sleep(Math.min(delayMillis, TimeUnit.SECONDS.toMillis(10)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    public String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }

        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }

        String realIp = request.getHeader("X-Real-IP");
        if (realIp != null && !realIp.isBlank()) {
            return realIp.trim();
        }

        return request.getRemoteAddr();
    }

    private Bucket bucket(String key) {
        return buckets.computeIfAbsent(key, ignored -> new Bucket());
    }

    private String normalizeUsername(String username) {
        String value = username == null ? "anonymous" : username.trim();
        if (value.isEmpty()) {
            value = "anonymous";
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private String normalizeIp(String clientIp) {
        String value = clientIp == null ? "unknown" : clientIp.trim();
        if (value.isEmpty()) {
            value = "unknown";
        }
        return value.toLowerCase(Locale.ROOT);
    }

    private String ipKey(String ip) {
        return "ip:" + ip;
    }

    public record LoginDecision(boolean blocked, long retryAfterSeconds, long delayMillis) {
        static LoginDecision allowed(long delayMillis) {
            return new LoginDecision(false, 0L, delayMillis);
        }

        static LoginDecision blocked(long retryAfterSeconds) {
            return new LoginDecision(true, retryAfterSeconds, 0L);
        }
    }

    private static final class Bucket {
        private int failureCount;
        private long firstFailureAt;
        private long lastFailureAt;
        private long lockedUntil;

        synchronized BucketSnapshot snapshot(LoginProtectionProperties properties) {
            long now = Instant.now().toEpochMilli();
            if (lockedUntil > now) {
                return BucketSnapshot.locked((lockedUntil - now + 999) / 1000);
            }

            if (failureCount == 0) {
                return BucketSnapshot.allowed(0L);
            }

            if (now - firstFailureAt > properties.getAttemptWindow().toMillis()) {
                clearInternal();
                return BucketSnapshot.allowed(0L);
            }

            long backoff = computeBackoffMillis(properties, failureCount);
            return BucketSnapshot.allowed(backoff);
        }

        synchronized void recordFailure(LoginProtectionProperties properties) {
            long now = Instant.now().toEpochMilli();

            if (failureCount == 0 || now - firstFailureAt > properties.getAttemptWindow().toMillis()) {
                firstFailureAt = now;
                failureCount = 0;
            }

            failureCount++;
            lastFailureAt = now;

            if (failureCount >= properties.getMaxFailures()) {
                lockedUntil = now + properties.getLockoutDuration().toMillis();
            }
        }

        synchronized void clear() {
            clearInternal();
        }

        private void clearInternal() {
            failureCount = 0;
            firstFailureAt = 0L;
            lastFailureAt = 0L;
            lockedUntil = 0L;
        }

        private long computeBackoffMillis(LoginProtectionProperties properties, int failures) {
            long base = Math.max(0L, properties.getBaseDelay().toMillis());
            long max = Math.max(base, properties.getMaxDelay().toMillis());
            if (base == 0L) {
                return 0L;
            }

            int power = Math.min(Math.max(failures - 1, 0), 30);
            long multiplier = 1L << power;
            long delay;
            try {
                delay = Math.multiplyExact(base, multiplier);
            } catch (ArithmeticException ex) {
                delay = max;
            }
            return Math.min(delay, max);
        }
    }

    private record BucketSnapshot(boolean locked, long retryAfterSeconds, long delayMillis) {
        static BucketSnapshot locked(long retryAfterSeconds) {
            return new BucketSnapshot(true, retryAfterSeconds, 0L);
        }

        static BucketSnapshot allowed(long delayMillis) {
            return new BucketSnapshot(false, 0L, delayMillis);
        }
    }
}
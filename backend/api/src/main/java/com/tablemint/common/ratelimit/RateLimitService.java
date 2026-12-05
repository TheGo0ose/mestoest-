package com.tablemint.common.ratelimit;

import com.tablemint.common.error.DomainException;
import com.tablemint.common.error.ErrorCode;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RateLimitService {

    public static final int LOGIN_MAX_ATTEMPTS = 5;
    public static final Duration LOGIN_WINDOW = Duration.ofMinutes(1);

    public static final int CONTACT_MAX_REQUESTS = 5;
    public static final Duration CONTACT_WINDOW = Duration.ofHours(1);

    public static final int ASSISTANT_MAX_REQUESTS = 20;
    public static final Duration ASSISTANT_WINDOW = Duration.ofMinutes(1);

    private final Clock clock;
    private final Map<String, Deque<Instant>> buckets = new ConcurrentHashMap<>();

    public RateLimitService(Clock clock) {
        this.clock = clock;
    }

    public void checkLoginAllowed(String ip, String email) {
        peekLimit("LOGIN_IP:" + normalizeKey(ip), LOGIN_MAX_ATTEMPTS, LOGIN_WINDOW);
        if (email != null && !email.isBlank()) {
            peekLimit("LOGIN_EMAIL:" + email.trim().toLowerCase(Locale.ROOT), LOGIN_MAX_ATTEMPTS, LOGIN_WINDOW);
        }
    }

    public void recordFailedLogin(String ip, String email) {
        recordHit("LOGIN_IP:" + normalizeKey(ip), LOGIN_WINDOW);
        if (email != null && !email.isBlank()) {
            recordHit("LOGIN_EMAIL:" + email.trim().toLowerCase(Locale.ROOT), LOGIN_WINDOW);
        }
    }

    public void checkLoginRateLimit(String key) {
        checkLimit("LOGIN:" + normalizeKey(key), LOGIN_MAX_ATTEMPTS, LOGIN_WINDOW);
    }

    public void checkContactRateLimit(String key) {
        checkLimit("CONTACT:" + normalizeKey(key), CONTACT_MAX_REQUESTS, CONTACT_WINDOW);
    }

    public void checkAssistantRateLimit(String key) {
        checkLimit("ASSISTANT:" + normalizeKey(key), ASSISTANT_MAX_REQUESTS, ASSISTANT_WINDOW);
    }

    public void checkLimit(String bucketKey, int maxRequests, Duration window) {
        Instant now = Instant.now(clock);
        Instant cutoff = now.minus(window);

        Deque<Instant> timestamps = buckets.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxRequests) {
                Instant oldest = timestamps.peekFirst();
                long retryAfterSeconds = Math.max(1L, Duration.between(now, oldest.plus(window)).getSeconds());
                throw new DomainException(ErrorCode.RATE_LIMITED, retryAfterSeconds);
            }
            timestamps.addLast(now);
        }
    }

    private void peekLimit(String bucketKey, int maxRequests, Duration window) {
        Instant now = Instant.now(clock);
        Instant cutoff = now.minus(window);

        Deque<Instant> timestamps = buckets.get(bucketKey);
        if (timestamps == null) {
            return;
        }
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            if (timestamps.size() >= maxRequests) {
                Instant oldest = timestamps.peekFirst();
                long retryAfterSeconds = Math.max(1L, Duration.between(now, oldest.plus(window)).getSeconds());
                throw new DomainException(ErrorCode.RATE_LIMITED, retryAfterSeconds);
            }
        }
    }

    private void recordHit(String bucketKey, Duration window) {
        Instant now = Instant.now(clock);
        Instant cutoff = now.minus(window);

        Deque<Instant> timestamps = buckets.computeIfAbsent(bucketKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst().isBefore(cutoff)) {
                timestamps.pollFirst();
            }
            timestamps.addLast(now);
        }
    }

    private String normalizeKey(String key) {
        return (key != null && !key.isBlank()) ? key.trim() : "unknown";
    }

    public void clearAll() {
        buckets.clear();
    }
}

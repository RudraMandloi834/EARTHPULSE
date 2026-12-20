package com.earthpulse.api.cricket.scheduler;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Random;
import java.util.random.RandomGenerator;

/**
 * Bounded exponential backoff with jitter for provider failures. Requests are
 * never retried in a tight loop: the scheduler simply waits longer before its
 * next tick. Rate-limit responses start at a higher floor so a 429 cannot be
 * amplified by retries.
 */
@Component
public class CricketBackoffPolicy {

    private final long baseMs;
    private final long maxMs;
    private final long rateLimitFloorMs;
    private final double jitterFactor;
    private final RandomGenerator random;

    @org.springframework.beans.factory.annotation.Autowired
    public CricketBackoffPolicy(@Value("${CRICKET_BACKOFF_BASE_MS:5000}") long baseMs,
                                @Value("${CRICKET_BACKOFF_MAX_MS:900000}") long maxMs,
                                @Value("${CRICKET_BACKOFF_RATE_LIMIT_FLOOR_MS:60000}") long rateLimitFloorMs,
                                @Value("${CRICKET_BACKOFF_JITTER:0.20}") double jitterFactor) {
        // java.util.Random lives in java.base and is thread-safe, so it is available on every
        // runtime; RandomGenerator.getDefault() can require the optional jdk.random module
        // (e.g. L32X64MixRandom) and throws on stripped production runtimes.
        this(baseMs, maxMs, rateLimitFloorMs, jitterFactor, new Random());
    }

    CricketBackoffPolicy(long baseMs, long maxMs, long rateLimitFloorMs,
                         double jitterFactor, RandomGenerator random) {
        this.baseMs = Math.max(1_000L, baseMs);
        this.maxMs = Math.max(this.baseMs, maxMs);
        this.rateLimitFloorMs = Math.max(0L, Math.min(rateLimitFloorMs, this.maxMs));
        this.jitterFactor = Math.max(0.0, Math.min(jitterFactor, 0.5));
        this.random = random;
    }

    /**
     * @param consecutiveFailures 1-based failure count
     * @param rateLimited        true when the provider returned HTTP 429
     */
    public Duration nextDelay(int consecutiveFailures, boolean rateLimited) {
        int exponent = Math.max(0, Math.min(consecutiveFailures - 1, 10));
        long raw = baseMs << exponent;
        if (rateLimited) {
            raw = Math.max(raw, rateLimitFloorMs);
        }
        long capped = Math.min(raw, maxMs);
        long jitterRange = (long) (capped * jitterFactor);
        long jitter = jitterRange <= 0 ? 0L : random.nextLong(-jitterRange, jitterRange + 1);
        long result = Math.max(1_000L, Math.min(maxMs, capped + jitter));
        return Duration.ofMillis(result);
    }
}

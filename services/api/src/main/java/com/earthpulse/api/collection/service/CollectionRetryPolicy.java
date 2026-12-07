package com.earthpulse.api.collection.service;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Calculates exponential backoff, jitter, Retry-After header parsing,
 * and failure classifications for publisher sources.
 */
@Component
public class CollectionRetryPolicy {

    private static final long DEFAULT_BASE_BACKOFF_SECONDS = 60; // 1 minute
    private static final long MAX_BACKOFF_SECONDS = 86400; // 24 hours
    private static final long DEFAULT_RATE_LIMIT_COOLDOWN_SECONDS = 120; // 2 minutes

    public record BackoffCalculation(
            Duration backoffDuration,
            Instant backoffUntil,
            boolean isPermanent
    ) {}

    /**
     * Calculates the backoff duration for a fetch attempt given the HTTP status and failure count.
     */
    public BackoffCalculation calculateBackoff(
            Integer httpStatus,
            int consecutiveFailures,
            String retryAfterHeader
    ) {
        // 1. Check for Retry-After header
        if (retryAfterHeader != null && !retryAfterHeader.isBlank()) {
            Long parsedSeconds = parseRetryAfter(retryAfterHeader.trim());
            if (parsedSeconds != null && parsedSeconds > 0) {
                long jitter = ThreadLocalRandom.current().nextLong(1, 5);
                Duration duration = Duration.ofSeconds(parsedSeconds + jitter);
                return new BackoffCalculation(duration, Instant.now().plus(duration), false);
            }
        }

        // 2. Classify permanent vs transient
        if (httpStatus != null) {
            if (httpStatus == 401 || httpStatus == 403) {
                // Permanent policy / authentication block
                return new BackoffCalculation(Duration.ofDays(7), Instant.now().plus(Duration.ofDays(7)), true);
            }
            if (httpStatus == 404 || httpStatus == 410) {
                // Defunct or relocated source endpoint
                return new BackoffCalculation(Duration.ofDays(1), Instant.now().plus(Duration.ofDays(1)), true);
            }
            if (httpStatus == 429) {
                // Rate limited without Retry-After
                long base = DEFAULT_RATE_LIMIT_COOLDOWN_SECONDS * Math.max(1, consecutiveFailures);
                long jitter = ThreadLocalRandom.current().nextLong(5, 30);
                Duration duration = Duration.ofSeconds(Math.min(base + jitter, MAX_BACKOFF_SECONDS));
                return new BackoffCalculation(duration, Instant.now().plus(duration), false);
            }
        }

        // 3. Transient server errors or network disconnects: Exponential backoff with jitter
        int exponent = Math.min(consecutiveFailures, 10);
        long exponentialSeconds = DEFAULT_BASE_BACKOFF_SECONDS * (1L << exponent);
        long cappedSeconds = Math.min(exponentialSeconds, MAX_BACKOFF_SECONDS);
        long jitter = ThreadLocalRandom.current().nextLong(5, Math.max(6, cappedSeconds / 4));
        Duration duration = Duration.ofSeconds(cappedSeconds + jitter);

        return new BackoffCalculation(duration, Instant.now().plus(duration), false);
    }

    /**
     * Parses the HTTP Retry-After header (either seconds or RFC 1123 date).
     */
    public Long parseRetryAfter(String headerValue) {
        return parseRetryAfterStatic(headerValue);
    }

    /**
     * Static helper reusable across HTTP clients and schedulers to parse integer seconds or RFC 1123 dates.
     */
    public static Long parseRetryAfterStatic(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) return null;
        try {
            return Math.max(0L, Long.parseLong(headerValue.trim()));
        } catch (NumberFormatException ignored) {
            // Try parsing as HTTP Date
            try {
                Instant targetTime = DateTimeFormatter.RFC_1123_DATE_TIME.parse(headerValue.trim(), Instant::from);
                long diffSeconds = Duration.between(Instant.now(), targetTime).getSeconds();
                return Math.max(1L, diffSeconds);
            } catch (Exception ignoredDate) {
                return null;
            }
        }
    }
}

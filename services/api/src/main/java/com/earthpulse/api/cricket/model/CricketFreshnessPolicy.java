package com.earthpulse.api.cricket.model;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;

/**
 * Per-status freshness thresholds for persisted cricket match status
 * observations.
 *
 * <p>Different lifecycle states age at different rates: active play must be
 * reconfirmed frequently, innings/stumps pauses tolerate a longer refresh
 * interval, and scheduled/terminal records remain valid for hours. These
 * windows drive internal freshness marking and active-status authority; they
 * never turn an unverified state into LIVE.</p>
 */
public final class CricketFreshnessPolicy {

    public static final Duration FUTURE_OBSERVATION_TOLERANCE = Duration.ofMinutes(5);

    private static final Map<CricketMatchStatus, Duration> MAX_AGE = new EnumMap<>(CricketMatchStatus.class);

    static {
        MAX_AGE.put(CricketMatchStatus.LIVE, Duration.ofMinutes(15));
        MAX_AGE.put(CricketMatchStatus.INNINGS_BREAK, Duration.ofMinutes(30));
        MAX_AGE.put(CricketMatchStatus.DELAYED, Duration.ofMinutes(30));
        MAX_AGE.put(CricketMatchStatus.INTERRUPTED, Duration.ofMinutes(30));
        MAX_AGE.put(CricketMatchStatus.STUMPS, Duration.ofMinutes(60));
        MAX_AGE.put(CricketMatchStatus.SCHEDULED, Duration.ofHours(6));
        MAX_AGE.put(CricketMatchStatus.COMPLETED, Duration.ofHours(24));
        MAX_AGE.put(CricketMatchStatus.ABANDONED, Duration.ofHours(24));
        MAX_AGE.put(CricketMatchStatus.CANCELLED, Duration.ofHours(24));
        MAX_AGE.put(CricketMatchStatus.POSTPONED, Duration.ofHours(24));
        MAX_AGE.put(CricketMatchStatus.NO_RESULT, Duration.ofHours(24));
        MAX_AGE.put(CricketMatchStatus.UNKNOWN, Duration.ofMinutes(15));
    }

    private CricketFreshnessPolicy() {
    }

    /** Maximum age of a trusted status observation for the given status. */
    public static Duration maxAge(CricketMatchStatus status) {
        if (status == null) {
            return MAX_AGE.get(CricketMatchStatus.UNKNOWN);
        }
        return MAX_AGE.getOrDefault(status, MAX_AGE.get(CricketMatchStatus.UNKNOWN));
    }

    /** Broadest active-play window, used to prefilter SQL before Java verification. */
    public static Duration maxActiveAge() {
        Duration max = Duration.ZERO;
        for (CricketMatchStatus status : CricketMatchStatus.values()) {
            if (status.isActivePlay() && maxAge(status).compareTo(max) > 0) {
                max = maxAge(status);
            }
        }
        return max;
    }

    public static Instant observedAfter(CricketMatchStatus status, Instant now) {
        Instant safeNow = now == null ? Instant.now() : now;
        return safeNow.minus(maxAge(status));
    }

    public static Instant observedBefore(Instant now) {
        Instant safeNow = now == null ? Instant.now() : now;
        return safeNow.plus(FUTURE_OBSERVATION_TOLERANCE);
    }

    /** Classifies a match observation against its status-specific freshness window. */
    public static CricketMatchFreshness classify(CricketMatchStatus status,
                                                 Instant observedAt,
                                                 CricketProvider provider,
                                                 Instant now) {
        if (observedAt == null || provider == null) {
            return CricketMatchFreshness.UNVERIFIED;
        }
        Instant safeNow = now == null ? Instant.now() : now;
        if (observedAt.isAfter(observedBefore(safeNow))) {
            return CricketMatchFreshness.UNVERIFIED;
        }
        if (observedAt.isBefore(observedAfter(status, safeNow))) {
            return CricketMatchFreshness.STALE;
        }
        return CricketMatchFreshness.FRESH;
    }
}

package com.earthpulse.api.cricket.model;

import java.time.Duration;
import java.time.Instant;

/**
 * Single policy for whether a persisted match status may be trusted as active
 * and for marking match freshness internally.
 *
 * <p>A database row with {@code LIVE}/{@code STUMPS}/etc. is not sufficient
 * evidence by itself. Active statuses require a recent authoritative provider
 * observation timestamp and provider, evaluated against the per-status windows
 * in {@link CricketFreshnessPolicy}. Rows with no observation are
 * {@link CricketStatusVerification#UNVERIFIED}; rows whose observation is older
 * than the status-specific window are
 * {@link CricketStatusVerification#STALE}. Both are downgraded to
 * {@link CricketMatchStatus#UNKNOWN} by {@link #verify(CricketMatch, Instant)}
 * so stale storage can never be presented as fresh live play.</p>
 *
 * <p>Terminal statuses are stable closures and are not downgraded by the
 * active-status window. Scheduled/unknown fixtures are not active play and are
 * also not downgraded here. Every match still receives an internal
 * {@link CricketMatchFreshness} mark based on its status window.</p>
 */
public final class CricketStatusAuthority {

    /** Active play must be reconfirmed by a provider within this window. */
    public static final Duration ACTIVE_STATUS_MAX_AGE = Duration.ofMinutes(15);

    /** Observations further in the future than this are not trustworthy. */
    public static final Duration FUTURE_OBSERVATION_TOLERANCE =
            CricketFreshnessPolicy.FUTURE_OBSERVATION_TOLERANCE;

    private CricketStatusAuthority() {
    }

    /** Earliest observation timestamp accepted as fresh active status. */
    public static Instant activeObservedAfter(Instant now) {
        Instant safeNow = now == null ? Instant.now() : now;
        return safeNow.minus(ACTIVE_STATUS_MAX_AGE);
    }

    /** Earliest observation timestamp accepted for a specific status. */
    public static Instant observedAfter(CricketMatchStatus status, Instant now) {
        return CricketFreshnessPolicy.observedAfter(status, now);
    }

    /** Latest observation timestamp accepted as non-future active status. */
    public static Instant activeObservedBefore(Instant now) {
        Instant safeNow = now == null ? Instant.now() : now;
        return safeNow.plus(FUTURE_OBSERVATION_TOLERANCE);
    }

    /**
     * Classifies and, when necessary, downgrades the match status without
     * inventing any replacement result. A downgraded match keeps its original
     * diagnostics (phase, raw provider fields) but its public status becomes
     * {@link CricketMatchStatus#UNKNOWN}.
     */
    public static CricketMatch verify(CricketMatch match, Instant now) {
        if (match == null) {
            return null;
        }
        Instant safeNow = now == null ? Instant.now() : now;
        CricketMatchStatus status = match.status();

        if (status != null && status.isActivePlay()) {
            CricketStatusVerification verification = classifyActive(
                    status, match.statusObservedAt(), match.statusProvider(), safeNow);
            if (verification != CricketStatusVerification.CONFIRMED) {
                return copy(match, CricketMatchStatus.UNKNOWN, verification,
                        freshnessForVerification(verification));
            }
            return copy(match, status, verification,
                    CricketMatchFreshness.FRESH);
        }

        CricketStatusVerification verification;
        if (status == CricketMatchStatus.UNKNOWN) {
            if (match.statusVerification() == CricketStatusVerification.STALE
                    || match.statusVerification() == CricketStatusVerification.UNVERIFIED) {
                // Preserve the diagnosis of an already downgraded active row on
                // repeated verification (cache snapshots / detail reads).
                verification = match.statusVerification();
            } else {
                verification = match.statusObservedAt() != null && match.statusProvider() != null
                        ? CricketStatusVerification.CONFIRMED
                        : CricketStatusVerification.UNVERIFIED;
            }
        } else {
            // Terminal and scheduled statuses are not active-play claims.
            verification = CricketStatusVerification.CONFIRMED;
        }
        CricketMatchFreshness freshness = status == CricketMatchStatus.UNKNOWN
                && (verification == CricketStatusVerification.STALE
                    || verification == CricketStatusVerification.UNVERIFIED)
                ? freshnessForVerification(verification)
                : CricketFreshnessPolicy.classify(status, match.statusObservedAt(),
                        match.statusProvider(), safeNow);
        return copy(match, status, verification, freshness);
    }

    /** Classifies active status using its status-specific freshness window. */
    public static CricketStatusVerification classifyActive(CricketMatchStatus status,
                                                           Instant observedAt,
                                                           CricketProvider provider,
                                                           Instant now) {
        if (observedAt == null || provider == null) {
            return CricketStatusVerification.UNVERIFIED;
        }
        Instant safeNow = now == null ? Instant.now() : now;
        if (observedAt.isAfter(activeObservedBefore(safeNow))) {
            return CricketStatusVerification.UNVERIFIED;
        }
        if (observedAt.isBefore(CricketFreshnessPolicy.observedAfter(status, safeNow))) {
            return CricketStatusVerification.STALE;
        }
        return CricketStatusVerification.CONFIRMED;
    }

    /** Backward-compatible active classification using the LIVE window. */
    public static CricketStatusVerification classifyActive(Instant observedAt,
                                                           CricketProvider provider,
                                                           Instant now) {
        return classifyActive(CricketMatchStatus.LIVE, observedAt, provider, now);
    }

    public static boolean isConfirmedActive(CricketMatch match, Instant now) {
        return match != null
                && match.status() != null
                && match.status().isActivePlay()
                && match.statusVerification() == CricketStatusVerification.CONFIRMED
                && classifyActive(match.status(), match.statusObservedAt(), match.statusProvider(), now)
                    == CricketStatusVerification.CONFIRMED;
    }

    private static CricketMatchFreshness freshnessForVerification(CricketStatusVerification verification) {
        return verification == CricketStatusVerification.STALE
                ? CricketMatchFreshness.STALE
                : CricketMatchFreshness.UNVERIFIED;
    }

    private static CricketMatch copy(CricketMatch match,
                                     CricketMatchStatus status,
                                     CricketStatusVerification verification,
                                     CricketMatchFreshness freshness) {
        return new CricketMatch(
                match.id(),
                match.headline(),
                match.teams(),
                match.format(),
                match.series(),
                match.venue(),
                match.scheduledAt(),
                status,
                match.score(),
                match.innings(),
                match.scorecardAvailable(),
                match.primaryProvider(),
                match.matchPhase(),
                match.category(),
                match.scope(),
                match.indiaMatch(),
                match.indiaCategory(),
                match.overdue(),
                match.round(),
                match.linescore(),
                match.statusObservedAt(),
                match.statusProvider(),
                verification,
                match.actualStartAt(),
                match.displayTimezone(),
                match.displayTimezoneLabel(),
                match.venueTimezone(),
                freshness);
    }
}

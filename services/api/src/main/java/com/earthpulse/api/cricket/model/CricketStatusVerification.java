package com.earthpulse.api.cricket.model;

/**
 * Provenance/freshness classification for a match's normalized status.
 *
 * <ul>
 *   <li>{@link #CONFIRMED}: the status is supported by the provider/status
 *       rules for the current read.</li>
 *   <li>{@link #STALE}: the stored row still claimed an active status, but its
 *       provider status observation is older than the active-status freshness
 *       window. The status is downgraded to {@link CricketMatchStatus#UNKNOWN}
 *       for public reads.</li>
 *   <li>{@link #UNVERIFIED}: no authoritative provider status observation is
 *       recorded. An active stored status is degraded to
 *       {@link CricketMatchStatus#UNKNOWN} rather than being presented as
 *       LIVE.</li>
 * </ul>
 */
public enum CricketStatusVerification {
    CONFIRMED,
    STALE,
    UNVERIFIED
}

package com.earthpulse.api.cricket.model;

/**
 * Internal freshness classification for a match row, evaluated against the
 * per-status freshness policy in {@link CricketFreshnessPolicy}.
 *
 * <ul>
 *   <li>{@link #FRESH}: a provider observation exists and falls within the
 *       status-specific freshness window.</li>
 *   <li>{@link #STALE}: an observation exists but is older than the
 *       status-specific window.</li>
 *   <li>{@link #UNVERIFIED}: no authoritative observation/provenance is
 *       recorded, or the observation is too far in the future to trust.</li>
 * </ul>
 */
public enum CricketMatchFreshness {
    FRESH,
    STALE,
    UNVERIFIED
}

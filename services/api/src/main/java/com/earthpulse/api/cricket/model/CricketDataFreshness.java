package com.earthpulse.api.cricket.model;

/**
 * Explicit data freshness indicator surfaced alongside stored cricket responses.
 */
public enum CricketDataFreshness {
    FRESH,
    CACHED,
    STALE,
    UNAVAILABLE
}

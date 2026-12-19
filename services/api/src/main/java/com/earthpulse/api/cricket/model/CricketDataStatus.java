package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * Explicit data-quality envelope returned with every cricket response.
 * A degraded/stale response means stored data was served when a provider
 * refresh was unavailable or pending; it is never presented as fresh live data.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CricketDataStatus(
        boolean degraded,
        boolean stale,
        List<String> unavailableProviders,
        Instant fetchedAt,
        CricketDataFreshness dataFreshness,
        Instant lastUpdatedAt,
        List<String> providers,
        String availability) {

    /**
     * Backward-compatible 4-argument constructor preserving existing callers and tests.
     */
    public CricketDataStatus(boolean degraded, boolean stale,
                             List<String> unavailableProviders, Instant fetchedAt) {
        this(
                degraded,
                stale,
                unavailableProviders == null ? List.of() : List.copyOf(unavailableProviders),
                fetchedAt,
                deriveFreshness(degraded, stale),
                fetchedAt,
                null,
                null);
    }

    public static CricketDataStatus ok(Instant fetchedAt) {
        return new CricketDataStatus(false, false, List.of(), fetchedAt,
                CricketDataFreshness.FRESH, fetchedAt, List.of(), "AVAILABLE");
    }

    public static CricketDataStatus cached(Instant fetchedAt, Instant lastUpdatedAt,
                                           List<String> providers, String availability) {
        return new CricketDataStatus(false, false, List.of(), fetchedAt,
                CricketDataFreshness.CACHED, lastUpdatedAt,
                providers == null ? List.of() : List.copyOf(providers), availability);
    }

    public static CricketDataStatus of(boolean degraded, boolean stale,
                                       List<String> unavailableProviders, Instant fetchedAt,
                                       CricketDataFreshness dataFreshness, Instant lastUpdatedAt,
                                       List<String> providers, String availability) {
        return new CricketDataStatus(
                degraded,
                stale,
                unavailableProviders == null ? List.of() : List.copyOf(unavailableProviders),
                fetchedAt,
                dataFreshness == null ? deriveFreshness(degraded, stale) : dataFreshness,
                lastUpdatedAt,
                providers == null ? List.of() : List.copyOf(providers),
                availability);
    }

    private static CricketDataFreshness deriveFreshness(boolean degraded, boolean stale) {
        if (stale) {
            return CricketDataFreshness.STALE;
        }
        return degraded ? CricketDataFreshness.UNAVAILABLE : CricketDataFreshness.FRESH;
    }
}

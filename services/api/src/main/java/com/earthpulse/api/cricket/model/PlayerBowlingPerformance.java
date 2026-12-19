package com.earthpulse.api.cricket.model;

/**
 * Bowling performance of one player in one match. Every value is supplied by
 * the provider; a missing value stays {@code null}.
 */
public record PlayerBowlingPerformance(
        String overs,
        Integer maidens,
        Integer wickets,
        Integer concededRuns,
        Double economy) {
}

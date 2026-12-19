package com.earthpulse.api.cricket.model;

/**
 * Batting performance of one player in one match. Every value is supplied by
 * the provider; a missing value stays {@code null}.
 */
public record PlayerBattingPerformance(
        Integer runs,
        Integer balls,
        Integer fours,
        Integer sixes,
        Double strikeRate,
        String dismissal) {
}

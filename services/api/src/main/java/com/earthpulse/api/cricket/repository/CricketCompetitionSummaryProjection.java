package com.earthpulse.api.cricket.repository;

/**
 * SQL-aggregated competition summary projection (zero entity N+1 or JSONB transfer).
 */
public record CricketCompetitionSummaryProjection(
        String id,
        String name,
        String format,
        Integer season,
        int matchCount,
        int liveCount,
        int upcomingCount,
        int completedCount) {
}

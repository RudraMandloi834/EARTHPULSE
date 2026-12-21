package com.earthpulse.api.cricket.repository;

import java.time.Instant;
import java.time.OffsetDateTime;

/**
 * Lightweight list projection from {@code cricket_matches} that excludes heavy
 * scorecard batting/bowling arrays while preserving team score summaries.
 */
public record CricketMatchSummaryProjection(
        String id,
        String provider,
        String primaryProvider,
        String status,
        String matchPhase,
        String format,
        String series,
        String venue,
        String headline,
        String teamsJson,
        String scoreJson,
        String compactInningsJson,
        boolean scorecardAvailable,
        OffsetDateTime scheduledAt,
        String homeTeamId,
        String awayTeamId,
        String seriesId,
        String category,
        String scope,
        boolean indiaMatch,
        String indiaCategory,
        Instant updatedAt,
        Instant statusObservedAt,
        String statusProvider,
        OffsetDateTime actualStartAt,
        String venueTimezone) {
}

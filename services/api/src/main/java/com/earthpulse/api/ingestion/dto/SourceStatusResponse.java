package com.earthpulse.api.ingestion.dto;

import com.earthpulse.api.ingestion.IngestionSourceStatusEntity;

import java.time.Instant;

/**
 * Public DTO representing operational ingestion health and metrics for an external source.
 * Sanitized to never expose internal stack traces or connection credentials.
 */
public record SourceStatusResponse(
        String sourceId,
        String sourceName,
        boolean enabled,
        Instant lastAttemptAt,
        Instant lastSuccessAt,
        String lastStatus,
        String lastErrorMessage,
        long eventsIngestedCount,
        long eventsUpdatedCount,
        int consecutiveFailures
) {
    public static SourceStatusResponse fromEntity(IngestionSourceStatusEntity entity) {
        return new SourceStatusResponse(
                entity.getSourceId(),
                entity.getSourceName(),
                entity.isEnabled(),
                entity.getLastAttemptAt(),
                entity.getLastSuccessAt(),
                entity.getLastStatus(),
                entity.getLastErrorMessage(),
                entity.getEventsIngestedCount(),
                entity.getEventsUpdatedCount(),
                entity.getConsecutiveFailures()
        );
    }
}

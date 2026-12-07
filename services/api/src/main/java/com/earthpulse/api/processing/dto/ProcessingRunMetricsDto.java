package com.earthpulse.api.processing.dto;

import com.earthpulse.api.processing.entity.ProcessingRunEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * Telemetry snapshot for pipeline processing batch execution.
 */
public record ProcessingRunMetricsDto(
        UUID runId,
        String workerId,
        String status,
        int articlesClaimed,
        int articlesProcessed,
        int articlesFailed,
        int articlesReviewRequired,
        int articlesSyndicated,
        long durationMs,
        String errorSummary,
        Instant startedAt,
        Instant finishedAt
) {
    public static ProcessingRunMetricsDto fromEntity(ProcessingRunEntity entity) {
        if (entity == null) {
            return null;
        }
        return new ProcessingRunMetricsDto(
                entity.getId(),
                entity.getWorkerId(),
                entity.getStatus(),
                entity.getArticlesClaimed(),
                entity.getArticlesProcessed(),
                entity.getArticlesFailed(),
                entity.getArticlesReviewRequired(),
                entity.getArticlesSyndicated(),
                entity.getDurationMs() != null ? entity.getDurationMs() : 0L,
                entity.getErrorSummary(),
                entity.getStartedAt(),
                entity.getFinishedAt()
        );
    }
}

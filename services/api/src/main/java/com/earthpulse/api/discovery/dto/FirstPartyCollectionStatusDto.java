package com.earthpulse.api.discovery.dto;

import java.time.Instant;

/**
 * Truthful operational telemetry summarizing first-party publisher registry coverage,
 * collection health, backlog, and processing pipeline state. All timestamps are UTC.
 */
public record FirstPartyCollectionStatusDto(
        long activePublishersCount,
        long allowedPublishersCount,
        long healthySourcesCount,
        long totalSourcesCount,
        long totalCollectedArticles,
        long totalProcessedArticles,
        long pendingProcessingCount,
        long failedProcessingCount,
        Instant lastWorkflowExecutedAt,
        Instant lastSuccessfulCollectionAt,
        Instant lastSuccessfulProcessingAt,
        Instant latestArticlePublishedAt,
        String dataFreshness,
        String lastCollectionStatus,
        String lastCollectionExecutionMode,
        String lastCollectionWorkerId,
        int lastRunSourcesSucceeded,
        int lastRunSourcesFailed,
        long dueSourcesCount,
        String lastCollectionError,
        boolean collectionInProgress,
        boolean processingDelayed,
        String coverageNotice,
        Long latestArticleAgeMinutes,
        Long lastCollectionDurationMs,
        Long lastProcessingLatencySeconds,
        Long recentMedianPublishToCollectSeconds
) {
    /**
     * Backward-compatible 23-argument constructor preserving Phase 13P/13Q unit test contracts.
     */
    public FirstPartyCollectionStatusDto(
            long activePublishersCount,
            long allowedPublishersCount,
            long healthySourcesCount,
            long totalSourcesCount,
            long totalCollectedArticles,
            long totalProcessedArticles,
            long pendingProcessingCount,
            long failedProcessingCount,
            Instant lastWorkflowExecutedAt,
            Instant lastSuccessfulCollectionAt,
            Instant lastSuccessfulProcessingAt,
            Instant latestArticlePublishedAt,
            String dataFreshness,
            String lastCollectionStatus,
            String lastCollectionExecutionMode,
            String lastCollectionWorkerId,
            int lastRunSourcesSucceeded,
            int lastRunSourcesFailed,
            long dueSourcesCount,
            String lastCollectionError,
            boolean collectionInProgress,
            boolean processingDelayed,
            String coverageNotice
    ) {
        this(
                activePublishersCount,
                allowedPublishersCount,
                healthySourcesCount,
                totalSourcesCount,
                totalCollectedArticles,
                totalProcessedArticles,
                pendingProcessingCount,
                failedProcessingCount,
                lastWorkflowExecutedAt,
                lastSuccessfulCollectionAt,
                lastSuccessfulProcessingAt,
                latestArticlePublishedAt,
                dataFreshness,
                lastCollectionStatus,
                lastCollectionExecutionMode,
                lastCollectionWorkerId,
                lastRunSourcesSucceeded,
                lastRunSourcesFailed,
                dueSourcesCount,
                lastCollectionError,
                collectionInProgress,
                processingDelayed,
                coverageNotice,
                null,
                null,
                null,
                null
        );
    }

    /**
     * Backward-compatible 17-argument constructor preserving Phase 13O unit test contracts.
     */
    public FirstPartyCollectionStatusDto(
            long activePublishersCount,
            long allowedPublishersCount,
            long healthySourcesCount,
            long totalSourcesCount,
            long totalCollectedArticles,
            long totalProcessedArticles,
            long pendingProcessingCount,
            long failedProcessingCount,
            Instant lastSuccessfulCollectionAt,
            Instant lastSuccessfulProcessingAt,
            Instant latestArticlePublishedAt,
            String dataFreshness,
            String lastCollectionStatus,
            String lastCollectionError,
            boolean collectionInProgress,
            boolean processingDelayed,
            String coverageNotice
    ) {
        this(
                activePublishersCount,
                allowedPublishersCount,
                healthySourcesCount,
                totalSourcesCount,
                totalCollectedArticles,
                totalProcessedArticles,
                pendingProcessingCount,
                failedProcessingCount,
                lastSuccessfulCollectionAt,
                lastSuccessfulCollectionAt,
                lastSuccessfulProcessingAt,
                latestArticlePublishedAt,
                dataFreshness,
                lastCollectionStatus,
                null,
                null,
                0,
                0,
                0L,
                lastCollectionError,
                collectionInProgress,
                processingDelayed,
                coverageNotice
        );
    }
}

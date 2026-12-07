package com.earthpulse.api.collection.dto;

import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.model.CollectionRunStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Structured metrics snapshot representing news collection progress and operational health.
 */
public record CollectionMetricsDto(
        UUID runId,
        CollectionExecutionMode executionMode,
        CollectionRunStatus status,
        int sourcesDue,
        int sourcesAttempted,
        int sourcesSucceeded,
        int sourcesNotModified,
        int sourcesFailed,
        int articlesDiscovered,
        int articlesAccepted,
        int articlesDuplicate,
        int rateLimitedSources,
        int sourcesInCooldown,
        double avgFetchDurationMs,
        long maxFetchDurationMs,
        long batchDurationMs,
        Instant startedAt,
        Instant finishedAt
) {}

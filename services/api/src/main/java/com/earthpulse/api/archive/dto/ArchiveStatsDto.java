package com.earthpulse.api.archive.dto;

import java.time.Instant;
import java.util.List;

/**
 * Operational telemetry and real-time statistics snapshot of the historical news archive.
 */
public record ArchiveStatsDto(
        long totalCollectedArticles,
        long totalProcessedArticles,
        long pendingProcessingCount,
        long failedProcessingCount,
        long reviewRequiredCount,
        long syndicatedArticlesCount,
        long distinctSyndicationClustersCount,
        double syndicationRate,
        Instant earliestPublishedAt,
        Instant latestPublishedAt,
        List<CountryStatDto> articlesByCountry,
        List<CategoryStatDto> articlesByCategory,
        List<PublisherStatDto> articlesByPublisher,
        List<DailyVolumeDto> dailyCollectionVolume,
        List<DailyVolumeDto> dailyProcessingVolume,
        Instant computedAt
) {}

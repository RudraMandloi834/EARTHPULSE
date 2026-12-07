package com.earthpulse.api.geo_category.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Universal geographic coverage metrics at a specific administrative level.
 */
public record GeographicCoverageDto(
        String level,
        String identifier,
        String displayName,
        long totalCollectedArticles,
        long totalProcessedArticles,
        long distinctIndependentPublishers,
        long corroboratedEventCount,
        long breakingEventCount,
        Map<String, Long> categoryDistribution,
        Instant latestObservedArticleAt,
        double geographicClassificationCoverage,
        String dataFreshness,
        String coverageNote
) {}

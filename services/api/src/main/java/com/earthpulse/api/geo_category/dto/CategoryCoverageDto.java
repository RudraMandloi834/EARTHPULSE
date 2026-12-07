package com.earthpulse.api.geo_category.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Coverage and geographic distribution metrics for a specific category.
 */
public record CategoryCoverageDto(
        String categoryId,
        String displayName,
        long totalArticles,
        long primaryArticlesCount,
        long secondaryArticlesCount,
        double averageConfidence,
        Map<String, Long> countryDistribution,
        Map<String, Long> regionalDistribution,
        List<String> topKeywords,
        long correlatedEventCount,
        Instant latestArticleAt
) {}

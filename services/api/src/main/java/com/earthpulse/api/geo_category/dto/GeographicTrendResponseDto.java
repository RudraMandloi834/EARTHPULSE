package com.earthpulse.api.geo_category.dto;

import java.time.Instant;
import java.util.List;

/**
 * Historical time-series trend response combining geographic area, category, and temporal range.
 */
public record GeographicTrendResponseDto(
        String regionId,
        String category,
        String timeRange,
        Instant fromTime,
        Instant toTime,
        List<CategoryTrendPointDto> dataPoints,
        long totalArticles,
        long totalEvents,
        Instant calculatedAt
) {}

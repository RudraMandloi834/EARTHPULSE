package com.earthpulse.api.geo_category.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Coverage summary for a state, province, or geographic territory.
 */
public record RegionCoverageDto(
        String regionName,
        String countryCode,
        String countryName,
        long totalArticles,
        long independentPublishers,
        long corroboratedEvents,
        Map<String, Long> topCategories,
        Instant latestObservedAt
) {}

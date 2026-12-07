package com.earthpulse.api.geo_category.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Coverage summary for a sovereign country.
 */
public record CountryCoverageDto(
        String countryCode,
        String countryName,
        Double latitude,
        Double longitude,
        long totalArticles,
        long independentPublishers,
        long corroboratedEvents,
        long breakingEvents,
        Map<String, Long> topCategories,
        Instant latestObservedAt,
        String dataFreshness
) {}

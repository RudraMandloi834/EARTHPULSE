package com.earthpulse.api.geo_category.dto;

import java.time.Instant;

/**
 * Coverage summary for a localized municipality or city.
 */
public record CityCoverageDto(
        String cityName,
        String stateProvince,
        String countryCode,
        Double latitude,
        Double longitude,
        long totalArticles,
        long independentPublishers,
        long corroboratedEvents,
        Instant latestObservedAt
) {}

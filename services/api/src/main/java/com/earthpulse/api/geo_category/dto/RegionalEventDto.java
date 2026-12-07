package com.earthpulse.api.geo_category.dto;

import java.time.Instant;
import java.util.List;

/**
 * Verified event discovery item within a region or cross-border context.
 */
public record RegionalEventDto(
        String eventId,
        String title,
        String category,
        String severity,
        Double latitude,
        Double longitude,
        String countryCode,
        String stateProvince,
        String city,
        boolean isCrossBorder,
        List<String> affectedCountries,
        String corroborationStrength,
        boolean isBreaking,
        Instant eventTime
) {}

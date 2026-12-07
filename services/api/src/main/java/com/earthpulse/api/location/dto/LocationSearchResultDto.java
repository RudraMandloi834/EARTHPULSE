package com.earthpulse.api.location.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Standardized DTO for a geographic search result.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record LocationSearchResultDto(
        String id,
        String name,
        Double latitude,
        Double longitude,
        String country,
        String countryCode,
        String admin1,
        String admin2,
        String admin3,
        String admin4,
        String type,
        String featureCode,
        Long population,
        Double elevation,
        String timezone,
        String source
) {
    public static boolean isValidCoordinate(Double lat, Double lon) {
        return lat != null && lon != null
                && !lat.isNaN() && !lon.isNaN()
                && lat >= -90.0 && lat <= 90.0
                && lon >= -180.0 && lon <= 180.0;
    }
}

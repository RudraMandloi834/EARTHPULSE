package com.earthpulse.api.weather.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Standardized Air Quality DTO.
 * Explicitly categorized as ATMOSPHERIC_MODEL_ESTIMATE with disclaimer.
 */
public record AirQualityResponse(
        double latitude,
        double longitude,
        Double elevationMeters,
        String timezone,
        CurrentAirQuality current,
        Map<String, String> pollutantUnits,
        String dataSource,
        String attribution,
        String attributionUrl,
        String dataType,
        String dataClassification,
        String disclaimer,
        Instant retrievedAt
) {
    public record CurrentAirQuality(
            String time,
            Double pm25,
            Double pm10,
            Double carbonMonoxide,
            Double nitrogenDioxide,
            Double sulphurDioxide,
            Double ozone,
            Integer europeanAqi,
            Integer usAqi,
            String airQualityCategory
    ) {}
}

package com.earthpulse.api.weather.dto;

import java.time.Instant;
import java.util.List;

/**
 * DTO for physical ground-level environmental monitoring station observations (OpenAQ).
 * Clearly marked as GROUND_MONITORING_OBSERVATION.
 * When API key is not configured, returns status DISABLED_NO_API_KEY without fabricating fake data.
 */
public record GroundStationObservationResponse(
        String status,
        String message,
        List<StationObservation> stations,
        String dataSource,
        String attribution,
        String attributionUrl,
        String dataType,
        String dataClassification,
        Instant retrievedAt
) {
    public record StationObservation(
            String stationId,
            String stationName,
            String provider,
            double latitude,
            double longitude,
            Double distanceKm,
            String pollutant,
            Double value,
            String unit,
            String observationTime,
            boolean isGroundObservation
    ) {}

    public static GroundStationObservationResponse disabled(String message) {
        return new GroundStationObservationResponse(
                "DISABLED_NO_API_KEY",
                message,
                List.of(),
                "OpenAQ Ground Monitoring Network",
                "Ground-monitoring data provided by OpenAQ (https://openaq.org)",
                "https://docs.openaq.org/",
                "GROUND_MONITORING_OBSERVATION",
                "DIRECT_OBSERVATION",
                Instant.now()
        );
    }
}

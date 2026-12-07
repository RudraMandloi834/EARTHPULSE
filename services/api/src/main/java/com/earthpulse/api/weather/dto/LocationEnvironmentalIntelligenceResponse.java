package com.earthpulse.api.weather.dto;

import java.time.Instant;

/**
 * Resilient combined environmental intelligence response for a clicked geographic point or event epicenter.
 * Failure or disabled status from any one downstream source (such as unconfigured OpenAQ credentials)
 * never prevents successful weather, air quality, and radar telemetry from being returned.
 */
public record LocationEnvironmentalIntelligenceResponse(
        double latitude,
        double longitude,
        WeatherResponse weather,
        AirQualityResponse airQuality,
        GroundStationObservationResponse groundStations,
        RadarTimelineResponse radar,
        Instant retrievedAt
) {}

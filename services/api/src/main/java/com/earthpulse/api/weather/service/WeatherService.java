package com.earthpulse.api.weather.service;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.client.OpenAqClient;
import com.earthpulse.api.weather.client.OpenMeteoAirQualityClient;
import com.earthpulse.api.weather.client.OpenMeteoWeatherClient;
import com.earthpulse.api.weather.client.RainViewerClient;
import com.earthpulse.api.weather.dto.AirQualityResponse;
import com.earthpulse.api.weather.dto.GroundStationObservationResponse;
import com.earthpulse.api.weather.dto.LocationEnvironmentalIntelligenceResponse;
import com.earthpulse.api.weather.dto.RadarTimelineResponse;
import com.earthpulse.api.weather.dto.WeatherResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Service orchestrating multi-source weather, atmospheric models, radar imagery,
 * and environmental observations with resilient fallbacks and bounded caching.
 */
@Service
public class WeatherService {

    private static final Logger log = LoggerFactory.getLogger(WeatherService.class);

    private final WeatherProperties properties;
    private final OpenMeteoWeatherClient weatherClient;
    private final OpenMeteoAirQualityClient airQualityClient;
    private final OpenAqClient openAqClient;
    private final RainViewerClient rainViewerClient;
    private final WeatherCacheService cacheService;

    public WeatherService(
            WeatherProperties properties,
            OpenMeteoWeatherClient weatherClient,
            OpenMeteoAirQualityClient airQualityClient,
            OpenAqClient openAqClient,
            RainViewerClient rainViewerClient,
            WeatherCacheService cacheService
    ) {
        this.properties = properties;
        this.weatherClient = weatherClient;
        this.airQualityClient = airQualityClient;
        this.openAqClient = openAqClient;
        this.rainViewerClient = rainViewerClient;
        this.cacheService = cacheService;
    }

    /**
     * Retrieves weather forecast and current atmospheric conditions for coordinates.
     */
    public WeatherResponse getWeather(double latitude, double longitude) {
        validateCoordinates(latitude, longitude);

        String cacheKey = cacheService.toCoordinateKey(latitude, longitude);
        WeatherResponse cached = cacheService.getWeather(cacheKey, WeatherResponse.class);
        if (cached != null) {
            log.debug("Serving weather from cache for key: {}", cacheKey);
            return cached;
        }

        log.debug("Fetching fresh weather from Open-Meteo for key: {}", cacheKey);
        WeatherResponse fresh = weatherClient.fetchWeather(latitude, longitude);
        cacheService.putWeather(cacheKey, fresh);
        return fresh;
    }

    /**
     * Retrieves atmospheric air quality model estimates for coordinates.
     */
    public AirQualityResponse getAirQuality(double latitude, double longitude) {
        validateCoordinates(latitude, longitude);

        String cacheKey = cacheService.toCoordinateKey(latitude, longitude);
        AirQualityResponse cached = cacheService.getAirQuality(cacheKey, AirQualityResponse.class);
        if (cached != null) {
            log.debug("Serving air quality from cache for key: {}", cacheKey);
            return cached;
        }

        log.debug("Fetching fresh air quality from Open-Meteo for key: {}", cacheKey);
        AirQualityResponse fresh = airQualityClient.fetchAirQuality(latitude, longitude);
        cacheService.putAirQuality(cacheKey, fresh);
        return fresh;
    }

    /**
     * Retrieves ground-monitoring station air observations (OpenAQ).
     */
    public GroundStationObservationResponse getGroundStations(double latitude, double longitude, double radiusKm) {
        validateCoordinates(latitude, longitude);
        return openAqClient.fetchGroundStations(latitude, longitude, radiusKm);
    }

    /**
     * Retrieves RainViewer radar timeline and tile template with caching.
     */
    public RadarTimelineResponse getRadarTimeline() {
        String cacheKey = "radar_timeline";
        RadarTimelineResponse cached = cacheService.getRadar(cacheKey, RadarTimelineResponse.class);
        if (cached != null) {
            return cached;
        }

        RadarTimelineResponse fresh = rainViewerClient.fetchRadarTimeline();
        cacheService.putRadar(cacheKey, fresh);
        return fresh;
    }

    /**
     * Resilient combined environmental intelligence response.
     * Guaranteed not to crash if any single downstream provider (such as unconfigured OpenAQ) fails.
     */
    public LocationEnvironmentalIntelligenceResponse getLocationContext(double latitude, double longitude) {
        validateCoordinates(latitude, longitude);

        WeatherResponse weather = null;
        try {
            weather = getWeather(latitude, longitude);
        } catch (Exception e) {
            log.warn("Weather subquery failed for ({}, {}): {}", latitude, longitude, e.getMessage());
        }

        AirQualityResponse airQuality = null;
        try {
            airQuality = getAirQuality(latitude, longitude);
        } catch (Exception e) {
            log.warn("Air quality subquery failed for ({}, {}): {}", latitude, longitude, e.getMessage());
        }

        GroundStationObservationResponse groundStations = null;
        try {
            groundStations = getGroundStations(latitude, longitude, 50.0);
        } catch (Exception e) {
            log.warn("Ground stations subquery failed for ({}, {}): {}", latitude, longitude, e.getMessage());
            groundStations = GroundStationObservationResponse.disabled("Ground stations unavailable: " + e.getMessage());
        }

        RadarTimelineResponse radar = null;
        try {
            radar = getRadarTimeline();
        } catch (Exception e) {
            log.warn("Radar timeline subquery failed: {}", e.getMessage());
        }

        return new LocationEnvironmentalIntelligenceResponse(
                latitude,
                longitude,
                weather,
                airQuality,
                groundStations,
                radar,
                Instant.now()
        );
    }

    private void validateCoordinates(double latitude, double longitude) {
        if (latitude < -90.0 || latitude > 90.0) {
            throw new IllegalArgumentException("Latitude must be between -90 and 90 degrees. Received: " + latitude);
        }
        if (longitude < -180.0 || longitude > 180.0) {
            throw new IllegalArgumentException("Longitude must be between -180 and 180 degrees. Received: " + longitude);
        }
    }
}

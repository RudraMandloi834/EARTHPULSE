package com.earthpulse.api.weather;

import com.earthpulse.api.weather.dto.AirQualityResponse;
import com.earthpulse.api.weather.dto.GroundStationObservationResponse;
import com.earthpulse.api.weather.dto.LocationEnvironmentalIntelligenceResponse;
import com.earthpulse.api.weather.dto.RadarTimelineResponse;
import com.earthpulse.api.weather.dto.WeatherResponse;
import com.earthpulse.api.weather.service.WeatherService;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller exposing weather, atmospheric conditions, radar, ground stations, and environmental intelligence.
 */
@RestController
@RequestMapping("/api/v1/weather")
@Validated
public class WeatherController {

    private final WeatherService weatherService;

    public WeatherController(WeatherService weatherService) {
        this.weatherService = weatherService;
    }

    /**
     * Retrieves current weather conditions and 24h hourly forecast for coordinates.
     * Path: GET /api/v1/weather/point?lat={lat}&lon={lon}
     */
    @GetMapping("/point")
    public ResponseEntity<WeatherResponse> getWeather(
            @RequestParam("lat")
            @DecimalMin(value = "-90.0", message = "Latitude must be between -90 and 90")
            @DecimalMax(value = "90.0", message = "Latitude must be between -90 and 90")
            double lat,

            @RequestParam("lon")
            @DecimalMin(value = "-180.0", message = "Longitude must be between -180 and 180")
            @DecimalMax(value = "180.0", message = "Longitude must be between -180 and 180")
            double lon
    ) {
        WeatherResponse response = weatherService.getWeather(lat, lon);
        return ResponseEntity.ok(response);
    }

    /**
     * Retrieves atmospheric air quality model estimates (PM2.5, PM10, AQI, pollutants) for coordinates.
     * Path: GET /api/v1/weather/air-quality?lat={lat}&lon={lon}
     */
    @GetMapping("/air-quality")
    public ResponseEntity<AirQualityResponse> getAirQuality(
            @RequestParam("lat")
            @DecimalMin(value = "-90.0", message = "Latitude must be between -90 and 90")
            @DecimalMax(value = "90.0", message = "Latitude must be between -90 and 90")
            double lat,

            @RequestParam("lon")
            @DecimalMin(value = "-180.0", message = "Longitude must be between -180 and 180")
            @DecimalMax(value = "180.0", message = "Longitude must be between -180 and 180")
            double lon
    ) {
        AirQualityResponse response = weatherService.getAirQuality(lat, lon);
        return ResponseEntity.ok(response);
    }

    /**
     * Retrieves nearby physical ground monitoring station observations (OpenAQ).
     * Path: GET /api/v1/weather/ground-stations?lat={lat}&lon={lon}&radiusKm={radius}
     */
    @GetMapping("/ground-stations")
    public ResponseEntity<GroundStationObservationResponse> getGroundStations(
            @RequestParam("lat")
            @DecimalMin(value = "-90.0", message = "Latitude must be between -90 and 90")
            @DecimalMax(value = "90.0", message = "Latitude must be between -90 and 90")
            double lat,

            @RequestParam("lon")
            @DecimalMin(value = "-180.0", message = "Longitude must be between -180 and 180")
            @DecimalMax(value = "180.0", message = "Longitude must be between -180 and 180")
            double lon,

            @RequestParam(value = "radiusKm", defaultValue = "25.0")
            double radiusKm
    ) {
        GroundStationObservationResponse response = weatherService.getGroundStations(lat, lon, radiusKm);
        return ResponseEntity.ok(response);
    }

    /**
     * Retrieves RainViewer global weather radar frames and Cesium tile URL template.
     * Path: GET /api/v1/weather/radar-timeline
     */
    @GetMapping("/radar-timeline")
    public ResponseEntity<RadarTimelineResponse> getRadarTimeline() {
        RadarTimelineResponse response = weatherService.getRadarTimeline();
        return ResponseEntity.ok(response);
    }

    /**
     * Resilient combined environmental intelligence response for coordinates.
     * Path: GET /api/v1/weather/context?lat={lat}&lon={lon}
     */
    @GetMapping("/context")
    public ResponseEntity<LocationEnvironmentalIntelligenceResponse> getLocationContext(
            @RequestParam("lat")
            @DecimalMin(value = "-90.0", message = "Latitude must be between -90 and 90")
            @DecimalMax(value = "90.0", message = "Latitude must be between -90 and 90")
            double lat,

            @RequestParam("lon")
            @DecimalMin(value = "-180.0", message = "Longitude must be between -180 and 180")
            @DecimalMax(value = "180.0", message = "Longitude must be between -180 and 180")
            double lon
    ) {
        LocationEnvironmentalIntelligenceResponse response = weatherService.getLocationContext(lat, lon);
        return ResponseEntity.ok(response);
    }
}

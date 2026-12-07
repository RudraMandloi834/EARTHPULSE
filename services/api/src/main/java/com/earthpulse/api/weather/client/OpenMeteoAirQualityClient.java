package com.earthpulse.api.weather.client;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.dto.AirQualityResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client for fetching atmospheric air quality model estimates from Open-Meteo Air Quality API.
 * Uses Copernicus CAMS and regional chemical transport models.
 * API: https://open-meteo.com/en/docs/air-quality-api
 */
@Component
public class OpenMeteoAirQualityClient {

    private static final Logger log = LoggerFactory.getLogger(OpenMeteoAirQualityClient.class);

    private final WeatherProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public OpenMeteoAirQualityClient(WeatherProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();

        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));

        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", "EARTHPULSE/1.0 (Earth Intelligence Platform)")
                .build();
    }

    public OpenMeteoAirQualityClient(WeatherProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Fetches atmospheric model air quality estimate for coordinates.
     */
    public AirQualityResponse fetchAirQuality(double latitude, double longitude) {
        validateCoordinates(latitude, longitude);

        String uri = UriComponentsBuilder.fromHttpUrl(properties.getOpenMeteoAirQualityUrl())
                .queryParam("latitude", latitude)
                .queryParam("longitude", longitude)
                .queryParam("current", "pm10,pm2_5,carbon_monoxide,nitrogen_dioxide,sulphur_dioxide,ozone,european_aqi,us_aqi")
                .queryParam("timezone", "auto")
                .toUriString();

        log.debug("Calling Open-Meteo Air Quality API: {}", uri);

        try {
            String rawJson = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                throw new IllegalStateException("Open-Meteo air quality response was empty");
            }

            return parseAirQuality(rawJson, latitude, longitude);
        } catch (Exception e) {
            log.error("Failed to retrieve air quality from Open-Meteo for ({}, {}): {}", latitude, longitude, e.getMessage());
            throw new RuntimeException("Open-Meteo air quality service error: " + e.getMessage(), e);
        }
    }

    public AirQualityResponse parseAirQuality(String rawJson, double requestedLat, double requestedLon) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);

            double lat = root.path("latitude").asDouble(requestedLat);
            double lon = root.path("longitude").asDouble(requestedLon);
            Double elevation = root.has("elevation") ? root.path("elevation").asDouble() : null;
            String timezone = root.path("timezone").asText("UTC");

            JsonNode current = root.path("current");
            Double pm25 = current.has("pm2_5") ? current.path("pm2_5").asDouble() : null;
            Double pm10 = current.has("pm10") ? current.path("pm10").asDouble() : null;
            Double co = current.has("carbon_monoxide") ? current.path("carbon_monoxide").asDouble() : null;
            Double no2 = current.has("nitrogen_dioxide") ? current.path("nitrogen_dioxide").asDouble() : null;
            Double so2 = current.has("sulphur_dioxide") ? current.path("sulphur_dioxide").asDouble() : null;
            Double o3 = current.has("ozone") ? current.path("ozone").asDouble() : null;
            Integer eAqi = current.has("european_aqi") ? current.path("european_aqi").asInt() : null;
            Integer usAqi = current.has("us_aqi") ? current.path("us_aqi").asInt() : null;

            String aqiCategory = getAqiCategory(usAqi != null ? usAqi : (eAqi != null ? eAqi * 20 : 0));

            AirQualityResponse.CurrentAirQuality currentAq = new AirQualityResponse.CurrentAirQuality(
                    current.path("time").asText(),
                    pm25,
                    pm10,
                    co,
                    no2,
                    so2,
                    o3,
                    eAqi,
                    usAqi,
                    aqiCategory
            );

            Map<String, String> units = new LinkedHashMap<>();
            units.put("pm25", "µg/m³");
            units.put("pm10", "µg/m³");
            units.put("carbonMonoxide", "µg/m³");
            units.put("nitrogenDioxide", "µg/m³");
            units.put("sulphurDioxide", "µg/m³");
            units.put("ozone", "µg/m³");
            units.put("europeanAqi", "EAQI (1-5)");
            units.put("usAqi", "USAQI (0-500)");

            return new AirQualityResponse(
                    lat,
                    lon,
                    elevation,
                    timezone,
                    currentAq,
                    units,
                    "Open-Meteo Air Quality (Copernicus CAMS & Regional Models)",
                    "Air quality data by Open-Meteo.com (Copernicus Atmosphere Monitoring Service)",
                    "https://open-meteo.com/en/docs/air-quality-api",
                    "ATMOSPHERIC_MODEL_ESTIMATE",
                    "MODEL_ESTIMATE",
                    "Atmospheric model estimate derived from Copernicus CAMS and chemical transport simulations. Not a direct ground-monitoring station measurement.",
                    Instant.now()
            );
        } catch (Exception e) {
            log.error("Failed to parse Open-Meteo air quality JSON: {}", e.getMessage());
            throw new IllegalArgumentException("Invalid Open-Meteo air quality response payload", e);
        }
    }

    public static String getAqiCategory(int usAqi) {
        if (usAqi <= 50) return "Good";
        if (usAqi <= 100) return "Moderate";
        if (usAqi <= 150) return "Unhealthy for Sensitive Groups";
        if (usAqi <= 200) return "Unhealthy";
        if (usAqi <= 300) return "Very Unhealthy";
        return "Hazardous";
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

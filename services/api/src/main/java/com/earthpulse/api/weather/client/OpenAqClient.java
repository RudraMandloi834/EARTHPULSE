package com.earthpulse.api.weather.client;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.dto.GroundStationObservationResponse;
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
import java.util.ArrayList;
import java.util.List;

/**
 * Client for fetching ground-monitoring station air observations from OpenAQ v3 API.
 * Keeps integration optional and isolated; disabled if OPENAQ_API_KEY is not configured.
 * API: https://docs.openaq.org/about/about
 */
@Component
public class OpenAqClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAqClient.class);

    private final WeatherProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public OpenAqClient(WeatherProperties properties, ObjectMapper objectMapper) {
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

    public OpenAqClient(WeatherProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Retrieves nearby physical ground stations.
     * If OPENAQ_API_KEY is not configured, returns explicitly disabled status without fabricating fake stations.
     */
    public GroundStationObservationResponse fetchGroundStations(double latitude, double longitude, double radiusKm) {
        validateCoordinates(latitude, longitude);

        String apiKey = properties.getOpenAqApiKey();
        if (apiKey == null || apiKey.trim().isEmpty() || !properties.isOpenAqEnabled()) {
            log.debug("OpenAQ integration is disabled: OPENAQ_API_KEY not configured.");
            return GroundStationObservationResponse.disabled(
                    "OpenAQ ground-monitoring integration is disabled because OPENAQ_API_KEY is not configured. " +
                    "To enable direct physical ground-station telemetry, register at https://explore.openaq.org/register and set OPENAQ_API_KEY."
            );
        }

        try {
            int radiusMeters = (int) Math.min(100_000, Math.max(1_000, radiusKm * 1000));
            String uri = UriComponentsBuilder.fromHttpUrl(properties.getOpenAqUrl())
                    .queryParam("coordinates", String.format("%.4f,%.4f", latitude, longitude))
                    .queryParam("radius", radiusMeters)
                    .queryParam("limit", 10)
                    .toUriString();

            String rawJson = restClient.get()
                    .uri(uri)
                    .header("X-API-Key", apiKey.trim())
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                return new GroundStationObservationResponse(
                        "EMPTY",
                        "No ground monitoring stations found within " + radiusKm + " km",
                        List.of(),
                        "OpenAQ Ground Monitoring Network",
                        "Ground-monitoring data provided by OpenAQ (https://openaq.org)",
                        "https://docs.openaq.org/",
                        "GROUND_MONITORING_OBSERVATION",
                        "DIRECT_OBSERVATION",
                        Instant.now()
                );
            }

            return parseOpenAqStations(rawJson);
        } catch (Exception e) {
            log.warn("OpenAQ query failed: {}", e.getMessage());
            return new GroundStationObservationResponse(
                    "ERROR",
                    "Failed to retrieve OpenAQ ground stations: " + e.getMessage(),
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

    public GroundStationObservationResponse parseOpenAqStations(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode results = root.path("results");
            List<GroundStationObservationResponse.StationObservation> stations = new ArrayList<>();

            if (results.isArray()) {
                for (JsonNode loc : results) {
                    String id = loc.path("id").asText("unknown");
                    String name = loc.path("name").asText("Ground Station " + id);
                    String provider = loc.path("provider").path("name").asText("OpenAQ Network");
                    JsonNode coords = loc.path("coordinates");
                    double lat = coords.path("latitude").asDouble(0.0);
                    double lon = coords.path("longitude").asDouble(0.0);
                    Double distanceKm = loc.has("distance") ? loc.path("distance").asDouble() / 1000.0 : null;

                    JsonNode sensors = loc.path("sensors");
                    if (sensors.isArray() && !sensors.isEmpty()) {
                        for (JsonNode sensor : sensors) {
                            String param = sensor.path("parameter").path("name").asText("pm25");
                            JsonNode valueNode = sensor.path("latest");
                            Double val = valueNode.has("value") ? valueNode.path("value").asDouble() : null;
                            String unit = sensor.path("parameter").path("units").asText("µg/m³");
                            String time = valueNode.has("datetime") ? valueNode.path("datetime").asText() : Instant.now().toString();

                            if (val != null) {
                                stations.add(new GroundStationObservationResponse.StationObservation(
                                        id,
                                        name,
                                        provider,
                                        lat,
                                        lon,
                                        distanceKm,
                                        param,
                                        val,
                                        unit,
                                        time,
                                        true
                                ));
                            }
                        }
                    } else {
                        stations.add(new GroundStationObservationResponse.StationObservation(
                                id,
                                name,
                                provider,
                                lat,
                                lon,
                                distanceKm,
                                "air_quality_composite",
                                null,
                                "N/A",
                                Instant.now().toString(),
                                true
                        ));
                    }
                }
            }

            return new GroundStationObservationResponse(
                    "ACTIVE",
                    "Found " + stations.size() + " ground-monitoring observations",
                    stations,
                    "OpenAQ Ground Monitoring Network",
                    "Ground-monitoring data provided by OpenAQ (https://openaq.org)",
                    "https://docs.openaq.org/",
                    "GROUND_MONITORING_OBSERVATION",
                    "DIRECT_OBSERVATION",
                    Instant.now()
            );
        } catch (Exception e) {
            log.error("Failed to parse OpenAQ response: {}", e.getMessage());
            throw new IllegalArgumentException("Invalid OpenAQ response payload", e);
        }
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

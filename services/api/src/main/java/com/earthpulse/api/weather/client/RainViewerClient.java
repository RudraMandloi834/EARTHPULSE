package com.earthpulse.api.weather.client;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.dto.RadarTimelineResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Client for fetching weather radar timeline and XYZ tile schemas from RainViewer API.
 * API: https://www.rainviewer.com/api.html
 */
@Component
public class RainViewerClient {

    private static final Logger log = LoggerFactory.getLogger(RainViewerClient.class);

    private final WeatherProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public RainViewerClient(WeatherProperties properties, ObjectMapper objectMapper) {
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

    public RainViewerClient(WeatherProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    /**
     * Fetches current radar timeline frames and Cesium XYZ tile URL template.
     */
    public RadarTimelineResponse fetchRadarTimeline() {
        if (!properties.isRainViewerEnabled()) {
            return new RadarTimelineResponse(
                    "DISABLED",
                    null,
                    null,
                    null,
                    null,
                    null,
                    List.of(),
                    List.of(),
                    "RainViewer Weather Radar",
                    "Radar imagery provided by RainViewer (https://www.rainviewer.com)",
                    "https://www.rainviewer.com/api.html",
                    "RADAR_REFLECTIVITY_IMAGERY",
                    "DIRECT_OBSERVATION",
                    Instant.now()
            );
        }

        try {
            String rawJson = restClient.get()
                    .uri(properties.getRainViewerUrl())
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                throw new IllegalStateException("RainViewer response was empty");
            }

            return parseRadarTimeline(rawJson);
        } catch (Exception e) {
            log.warn("Failed to fetch RainViewer radar timeline: {}", e.getMessage());
            return new RadarTimelineResponse(
                    "ERROR",
                    null,
                    null,
                    null,
                    null,
                    null,
                    List.of(),
                    List.of(),
                    "RainViewer Weather Radar",
                    "Radar imagery provided by RainViewer (https://www.rainviewer.com)",
                    "https://www.rainviewer.com/api.html",
                    "RADAR_REFLECTIVITY_IMAGERY",
                    "DIRECT_OBSERVATION",
                    Instant.now()
            );
        }
    }

    public RadarTimelineResponse parseRadarTimeline(String rawJson) {
        try {
            JsonNode root = objectMapper.readTree(rawJson);
            long generated = root.path("generated").asLong(0);
            String host = root.path("host").asText("https://tilecache.rainviewer.com");

            JsonNode radarNode = root.path("radar");
            JsonNode pastNode = radarNode.path("past");
            JsonNode nowcastNode = radarNode.path("nowcast");

            List<RadarTimelineResponse.RadarFrame> pastFrames = new ArrayList<>();
            if (pastNode.isArray()) {
                for (JsonNode item : pastNode) {
                    pastFrames.add(new RadarTimelineResponse.RadarFrame(
                            item.path("time").asLong(),
                            item.path("path").asText()
                    ));
                }
            }

            List<RadarTimelineResponse.RadarFrame> nowcastFrames = new ArrayList<>();
            if (nowcastNode.isArray()) {
                for (JsonNode item : nowcastNode) {
                    nowcastFrames.add(new RadarTimelineResponse.RadarFrame(
                            item.path("time").asLong(),
                            item.path("path").asText()
                    ));
                }
            }

            String latestPath = null;
            Long latestTime = null;
            if (!pastFrames.isEmpty()) {
                RadarTimelineResponse.RadarFrame latest = pastFrames.get(pastFrames.size() - 1);
                latestPath = latest.path();
                latestTime = latest.time();
            }

            // Cesium URL template for XYZ Web Mercator tiles with universal color scheme
            // Schema: {host}{path}/256/{z}/{x}/{y}/2/1_1.png
            String tileTemplate = latestPath != null
                    ? host + latestPath + "/256/{z}/{x}/{y}/2/1_1.png"
                    : null;

            return new RadarTimelineResponse(
                    "ACTIVE",
                    generated,
                    host,
                    latestTime,
                    latestPath,
                    tileTemplate,
                    pastFrames,
                    nowcastFrames,
                    "RainViewer Global Weather Radar Network",
                    "Radar imagery provided by RainViewer (https://www.rainviewer.com)",
                    "https://www.rainviewer.com/api.html",
                    "RADAR_REFLECTIVITY_IMAGERY",
                    "DIRECT_OBSERVATION",
                    Instant.now()
            );
        } catch (Exception e) {
            log.error("Failed to parse RainViewer radar JSON: {}", e.getMessage());
            throw new IllegalArgumentException("Invalid RainViewer radar payload", e);
        }
    }
}

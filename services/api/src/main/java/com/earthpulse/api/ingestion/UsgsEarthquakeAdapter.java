package com.earthpulse.api.ingestion;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Adapter for USGS Earthquake Hazards Program GeoJSON feeds.
 * Official Source: U.S. Geological Survey (USGS), U.S. Department of the Interior.
 * Terms: Public Domain, free, no API key required.
 */
@Component
public class UsgsEarthquakeAdapter implements IngestionSourceAdapter {

    public static final String SOURCE_ID = "usgs-earthquakes";
    public static final String SOURCE_NAME = "U.S. Geological Survey (USGS)";

    private static final Logger log = LoggerFactory.getLogger(UsgsEarthquakeAdapter.class);

    private final IngestionProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public UsgsEarthquakeAdapter(IngestionProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeoutMs());
        factory.setReadTimeout(properties.getReadTimeoutMs());

        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", "EARTHPULSE/1.0 (Earth Intelligence Platform)")
                .build();
    }

    // Constructor for testing with mock RestClient
    public UsgsEarthquakeAdapter(IngestionProperties properties, RestClient restClient, ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
    }

    @Override
    public String getSourceId() {
        return SOURCE_ID;
    }

    @Override
    public String getSourceName() {
        return SOURCE_NAME;
    }

    @Override
    public boolean isEnabled() {
        return properties.isEnabled() && properties.getUsgs().isEnabled();
    }

    @Override
    public List<NormalizedEventRecord> fetchEvents() {
        String feedUrl = properties.getUsgs().getFeedUrl();
        log.info("Fetching USGS earthquake feed from: {}", feedUrl);

        String jsonPayload;
        try {
            jsonPayload = restClient.get()
                    .uri(feedUrl)
                    .retrieve()
                    .body(String.class);
        } catch (Exception e) {
            throw new IngestionException("Failed to fetch USGS earthquake feed from " + feedUrl + ": " + e.getMessage(), e);
        }

        if (jsonPayload == null || jsonPayload.isBlank()) {
            log.warn("Received empty response from USGS earthquake feed");
            return List.of();
        }

        return parseGeoJson(jsonPayload);
    }

    /**
     * Parses USGS GeoJSON payload with per-record error isolation.
     */
    public List<NormalizedEventRecord> parseGeoJson(String jsonPayload) {
        List<NormalizedEventRecord> records = new ArrayList<>();

        try {
            JsonNode root = objectMapper.readTree(jsonPayload);
            JsonNode features = root.path("features");

            if (!features.isArray()) {
                log.warn("USGS feed payload missing 'features' array");
                return List.of();
            }

            double minMagnitude = properties.getUsgs().getMinMagnitude();

            for (JsonNode feature : features) {
                try {
                    NormalizedEventRecord record = parseFeature(feature, minMagnitude);
                    if (record != null) {
                        records.add(record);
                    }
                } catch (Exception e) {
                    // Record-level error isolation: log warning and continue parsing remaining batch
                    String featureId = feature.path("id").asText("unknown");
                    log.warn("Skipping malformed USGS earthquake feature (id={}): {}", featureId, e.getMessage());
                }
            }
        } catch (Exception e) {
            throw new IngestionException("Malformed JSON received from USGS feed: " + e.getMessage(), e);
        }

        log.info("Successfully parsed {} USGS earthquake records", records.size());
        return records;
    }

    private NormalizedEventRecord parseFeature(JsonNode feature, double minMagnitude) {
        String externalId = feature.path("id").asText(null);
        if (externalId == null || externalId.isBlank()) {
            throw new IllegalArgumentException("Feature missing mandatory 'id'");
        }

        JsonNode propertiesNode = feature.path("properties");
        if (propertiesNode.isMissingNode()) {
            throw new IllegalArgumentException("Feature missing 'properties' object");
        }

        double mag = propertiesNode.path("mag").asDouble(Double.NaN);
        if (Double.isNaN(mag)) {
            // Some minor uncalibrated events lack magnitude, default to 0.0
            mag = 0.0;
        }

        if (mag < minMagnitude) {
            return null; // Skip events below configured magnitude threshold
        }

        String place = propertiesNode.path("place").asText("Unspecified location");
        String title = propertiesNode.path("title").asText(String.format("M %.1f - %s", mag, place));

        long timeEpochMs = propertiesNode.path("time").asLong(0);
        if (timeEpochMs <= 0) {
            throw new IllegalArgumentException("Feature missing valid 'time' epoch timestamp");
        }
        Instant eventTime = Instant.ofEpochMilli(timeEpochMs);

        Instant publishedAt = null;
        long updatedEpochMs = propertiesNode.path("updated").asLong(0);
        if (updatedEpochMs > 0) {
            publishedAt = Instant.ofEpochMilli(updatedEpochMs);
        }

        String sourceUrl = propertiesNode.path("url").asText(null);
        if (sourceUrl == null || sourceUrl.isBlank()) {
            sourceUrl = "https://earthquake.usgs.gov/earthquakes/eventpage/" + externalId;
        }

        // Geometry parsing
        JsonNode geometryNode = feature.path("geometry");
        JsonNode coordinatesNode = geometryNode.path("coordinates");
        if (!coordinatesNode.isArray() || coordinatesNode.size() < 2) {
            throw new IllegalArgumentException("Feature missing valid Point coordinates [lon, lat]");
        }

        double longitude = coordinatesNode.get(0).asDouble();
        double latitude = coordinatesNode.get(1).asDouble();

        Double altitudeMeters = null;
        if (coordinatesNode.size() >= 3) {
            double depthKm = coordinatesNode.get(2).asDouble();
            altitudeMeters = -depthKm * 1000.0; // Negative meters for subsurface focal depth
        }

        // Veracity mapping: official reviewed status indicates human seismologist confirmation
        String status = propertiesNode.path("status").asText("automatic");
        VeracityTier veracity = "reviewed".equalsIgnoreCase(status) ? VeracityTier.CONFIRMED : VeracityTier.REPORTED;

        // Severity mapping based on Richter / Moment magnitude
        int tsunami = propertiesNode.path("tsunami").asInt(0);
        EventSeverity severity;
        if (mag >= 7.0 || tsunami > 0) {
            severity = EventSeverity.CRITICAL;
        } else if (mag >= 5.5) {
            severity = EventSeverity.HIGH;
        } else if (mag >= 3.5) {
            severity = EventSeverity.MEDIUM;
        } else {
            severity = EventSeverity.LOW;
        }

        String summary = String.format("Seismic event magnitude %.1f recorded by USGS. Location: %s. Focal depth: %.1f km. Status: %s.",
                mag, place, altitudeMeters != null ? Math.abs(altitudeMeters / 1000.0) : 10.0, status);

        return new NormalizedEventRecord(
                SOURCE_ID,
                externalId,
                title,
                summary,
                EventCategory.DISASTER,
                severity,
                veracity,
                latitude,
                longitude,
                altitudeMeters,
                eventTime,
                publishedAt,
                SOURCE_NAME,
                sourceUrl
        );
    }
}

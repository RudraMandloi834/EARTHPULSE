package com.earthpulse.api.ingestion;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Adapter for NASA Earth Observatory Natural Event Tracker (EONET v3).
 * Official Source: NASA Goddard Space Flight Center / NASA Earth Science.
 * Terms: Public Domain, free, no API key required.
 * Domains: Severe Storms / Cyclones (Weather), Wildfires (Disaster), Volcanoes (Disaster).
 */
@Component
public class NasaEonetAdapter implements IngestionSourceAdapter {

    public static final String SOURCE_ID = "nasa-eonet";
    public static final String SOURCE_NAME = "NASA Earth Observatory (EONET)";

    private static final Logger log = LoggerFactory.getLogger(NasaEonetAdapter.class);

    private final IngestionProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public NasaEonetAdapter(IngestionProperties properties, ObjectMapper objectMapper) {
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
    public NasaEonetAdapter(IngestionProperties properties, RestClient restClient, ObjectMapper objectMapper) {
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
        return properties.isEnabled() && properties.getNasaEonet().isEnabled();
    }

    @Override
    public List<NormalizedEventRecord> fetchEvents() {
        String feedUrl = properties.getNasaEonet().getFeedUrl();
        log.info("Fetching NASA EONET feed from: {}", feedUrl);

        try {
            String rawJson = restClient.get()
                    .uri(feedUrl)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                throw new IngestionException("NASA EONET response was empty");
            }

            return parseEvents(rawJson);
        } catch (IngestionException ie) {
            throw ie;
        } catch (Exception e) {
            throw new IngestionException("Failed to fetch or parse NASA EONET feed: " + e.getMessage(), e);
        }
    }

    /**
     * Parses raw EONET JSON payload into validated NormalizedEventRecord objects.
     */
    public List<NormalizedEventRecord> parseEvents(String rawJson) {
        List<NormalizedEventRecord> records = new ArrayList<>();

        try {
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode eventsNode = root.path("events");

            if (!eventsNode.isArray()) {
                throw new IngestionException("Malformed NASA EONET payload: 'events' array missing");
            }

            for (JsonNode eventNode : eventsNode) {
                try {
                    NormalizedEventRecord record = parseSingleEvent(eventNode);
                    if (record != null) {
                        records.add(record);
                    }
                } catch (Exception e) {
                    log.warn("Skipping malformed NASA EONET event: {}", e.getMessage());
                }
            }

            log.info("Successfully parsed {} NASA EONET event records", records.size());
            return records;

        } catch (IngestionException ie) {
            throw ie;
        } catch (Exception e) {
            throw new IngestionException("Failed to parse NASA EONET JSON: " + e.getMessage(), e);
        }
    }

    private NormalizedEventRecord parseSingleEvent(JsonNode eventNode) {
        String externalId = eventNode.path("id").asText(null);
        if (externalId == null || externalId.isBlank()) {
            throw new IllegalArgumentException("Missing required event id");
        }

        String title = eventNode.path("title").asText(null);
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("Missing required event title");
        }

        // Geometry array contains chronological observations
        JsonNode geometryArray = eventNode.path("geometry");
        if (!geometryArray.isArray() || geometryArray.isEmpty()) {
            log.debug("Skipping EONET event '{}' without geometry points", externalId);
            return null;
        }

        // Use the latest observation point
        JsonNode latestGeometry = geometryArray.get(geometryArray.size() - 1);
        JsonNode coordinatesNode = latestGeometry.path("coordinates");
        if (!coordinatesNode.isArray() || coordinatesNode.size() < 2) {
            log.debug("Skipping EONET event '{}' with invalid coordinates", externalId);
            return null;
        }

        double lon = coordinatesNode.get(0).asDouble();
        double lat = coordinatesNode.get(1).asDouble();

        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            throw new IllegalArgumentException("Coordinates out of range: " + lat + ", " + lon);
        }

        // Event occurrence time
        String dateStr = latestGeometry.path("date").asText(null);
        Instant eventTime = dateStr != null ? Instant.parse(dateStr) : Instant.now();

        // Category mapping
        String categoryId = "unknown";
        JsonNode categoriesNode = eventNode.path("categories");
        if (categoriesNode.isArray() && !categoriesNode.isEmpty()) {
            categoryId = categoriesNode.get(0).path("id").asText("unknown").toLowerCase();
        }

        EventCategory category;
        String eventType;
        if (categoryId.contains("storm") || categoryId.contains("cyclone") || categoryId.contains("ice")) {
            category = EventCategory.WEATHER;
            eventType = categoryId.contains("storm") ? "severe_storm" : "ice_hazard";
        } else if (categoryId.contains("wildfire")) {
            category = EventCategory.DISASTER;
            eventType = "wildfire";
        } else if (categoryId.contains("volcano")) {
            category = EventCategory.DISASTER;
            eventType = "volcano";
        } else {
            category = EventCategory.DISASTER;
            eventType = categoryId;
        }

        // Measurements and severity determination
        Double measurementValue = null;
        String measurementUnit = null;
        if (latestGeometry.hasNonNull("magnitudeValue")) {
            measurementValue = latestGeometry.get("magnitudeValue").asDouble();
            measurementUnit = latestGeometry.path("magnitudeUnit").asText(null);
        }

        EventSeverity severity = determineSeverity(category, eventType, measurementValue, measurementUnit);
        String rawSeverity = measurementValue != null && measurementUnit != null
                ? String.format("%.0f %s", measurementValue, measurementUnit)
                : severity.getKey();

        // Status & Lifecycle
        String closedStr = eventNode.path("closed").asText(null);
        String lifecycleStatus = (closedStr != null && !closedStr.isBlank() && !closedStr.equalsIgnoreCase("null"))
                ? "RESOLVED"
                : "ACTIVE";

        // Summary
        String description = eventNode.path("description").asText(null);
        String summary = (description != null && !description.isBlank() && !description.equalsIgnoreCase("null"))
                ? description
                : String.format("NASA EONET active observation for %s (Category: %s).", title, categoryId);

        // Source URL
        String sourceUrl = eventNode.path("link").asText("https://eonet.gsfc.nasa.gov");
        JsonNode sourcesNode = eventNode.path("sources");
        if (sourcesNode.isArray() && !sourcesNode.isEmpty()) {
            String firstSourceUrl = sourcesNode.get(0).path("url").asText(null);
            if (firstSourceUrl != null && !firstSourceUrl.isBlank()) {
                sourceUrl = firstSourceUrl;
            }
        }

        return new NormalizedEventRecord(
                SOURCE_ID,
                externalId,
                title,
                summary,
                category,
                severity,
                VeracityTier.CONFIRMED,
                lat,
                lon,
                null,
                eventTime,
                eventTime,
                SOURCE_NAME,
                sourceUrl,
                eventType,
                lifecycleStatus,
                eventTime,
                null,
                null,
                rawSeverity,
                measurementValue,
                measurementUnit
        );
    }

    private EventSeverity determineSeverity(
            EventCategory category,
            String eventType,
            Double measurementValue,
            String measurementUnit
    ) {
        if (measurementValue != null) {
            if ("wildfire".equals(eventType) && "acres".equalsIgnoreCase(measurementUnit)) {
                if (measurementValue >= 50000.0) return EventSeverity.CRITICAL;
                if (measurementValue >= 5000.0) return EventSeverity.HIGH;
                if (measurementValue >= 500.0) return EventSeverity.MEDIUM;
                return EventSeverity.LOW;
            }
            if ("severe_storm".equals(eventType) && "kts".equalsIgnoreCase(measurementUnit)) {
                if (measurementValue >= 100.0) return EventSeverity.CRITICAL; // Category 3+ hurricane
                if (measurementValue >= 64.0) return EventSeverity.HIGH;     // Hurricane force
                if (measurementValue >= 34.0) return EventSeverity.MEDIUM;   // Tropical storm
                return EventSeverity.LOW;
            }
        }

        return "volcano".equals(eventType) ? EventSeverity.HIGH : EventSeverity.MEDIUM;
    }
}

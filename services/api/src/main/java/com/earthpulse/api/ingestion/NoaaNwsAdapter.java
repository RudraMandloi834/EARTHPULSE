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
 * Adapter for NOAA National Weather Service (NWS) active alerts GeoJSON feed.
 * Official Source: National Oceanic and Atmospheric Administration (NOAA) / NWS.
 * Terms: Public Domain, free, no API key required.
 * Domains: Weather and Extreme Conditions (Severe Storms, Tornadoes, Flash Floods, Blizzards).
 */
@Component
public class NoaaNwsAdapter implements IngestionSourceAdapter {

    public static final String SOURCE_ID = "noaa-nws";
    public static final String SOURCE_NAME = "National Weather Service (NOAA/NWS)";

    private static final Logger log = LoggerFactory.getLogger(NoaaNwsAdapter.class);

    private final IngestionProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public NoaaNwsAdapter(IngestionProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;

        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getConnectTimeoutMs());
        factory.setReadTimeout(properties.getReadTimeoutMs());

        this.restClient = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("User-Agent", "EARTHPULSE/1.0 (contact@earthpulse.dev)")
                .defaultHeader("Accept", "application/geo+json")
                .build();
    }

    // Constructor for testing with mock RestClient
    public NoaaNwsAdapter(IngestionProperties properties, RestClient restClient, ObjectMapper objectMapper) {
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
        return properties.isEnabled() && properties.getNoaaNws().isEnabled();
    }

    @Override
    public List<NormalizedEventRecord> fetchEvents() {
        String feedUrl = properties.getNoaaNws().getFeedUrl();
        log.info("Fetching NOAA NWS active weather alerts from: {}", feedUrl);

        try {
            String rawJson = restClient.get()
                    .uri(feedUrl)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                throw new IngestionException("NOAA NWS response was empty");
            }

            return parseEvents(rawJson);
        } catch (IngestionException ie) {
            throw ie;
        } catch (Exception e) {
            throw new IngestionException("Failed to fetch or parse NOAA NWS alerts: " + e.getMessage(), e);
        }
    }

    /**
     * Parses raw NWS GeoJSON payload into validated NormalizedEventRecord objects.
     */
    public List<NormalizedEventRecord> parseEvents(String rawJson) {
        List<NormalizedEventRecord> records = new ArrayList<>();

        try {
            JsonNode root = objectMapper.readTree(rawJson);
            JsonNode featuresNode = root.path("features");

            if (!featuresNode.isArray()) {
                throw new IngestionException("Malformed NOAA NWS payload: 'features' array missing");
            }

            for (JsonNode featureNode : featuresNode) {
                try {
                    NormalizedEventRecord record = parseSingleFeature(featureNode);
                    if (record != null) {
                        records.add(record);
                    }
                } catch (Exception e) {
                    log.debug("Skipping invalid NOAA NWS feature: {}", e.getMessage());
                }
            }

            log.info("Successfully parsed {} NOAA NWS active alerts with valid coordinates", records.size());
            return records;

        } catch (IngestionException ie) {
            throw ie;
        } catch (Exception e) {
            throw new IngestionException("Failed to parse NOAA NWS GeoJSON: " + e.getMessage(), e);
        }
    }

    private NormalizedEventRecord parseSingleFeature(JsonNode featureNode) {
        JsonNode propertiesNode = featureNode.path("properties");
        String externalId = propertiesNode.path("id").asText(null);
        if (externalId == null || externalId.isBlank()) {
            externalId = featureNode.path("id").asText(null);
        }
        if (externalId == null || externalId.isBlank()) {
            throw new IllegalArgumentException("Missing required alert id");
        }

        // Geometry: Extract coordinates or calculate centroid
        JsonNode geometryNode = featureNode.path("geometry");
        if (geometryNode.isNull() || geometryNode.isMissingNode()) {
            // As required by the guidelines: Do not invent coordinates when geometry is null
            return null;
        }

        double[] coords = extractCentroid(geometryNode);
        if (coords == null) {
            return null;
        }

        double lon = coords[0];
        double lat = coords[1];

        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            throw new IllegalArgumentException("Coordinates out of valid range: " + lat + ", " + lon);
        }

        // Event name and title
        String eventName = propertiesNode.path("event").asText("Weather Alert");
        String headline = propertiesNode.path("headline").asText(null);
        String areaDesc = propertiesNode.path("areaDesc").asText("");
        String title = (headline != null && !headline.isBlank())
                ? headline
                : String.format("%s - %s", eventName, areaDesc);

        // Timestamps & Validity bounds
        String effectiveStr = propertiesNode.path("effective").asText(null);
        String onsetStr = propertiesNode.path("onset").asText(null);
        String expiresStr = propertiesNode.path("expires").asText(null);
        String endsStr = propertiesNode.path("ends").asText(null);

        Instant eventTime = parseIsoInstant(onsetStr != null ? onsetStr : effectiveStr);
        if (eventTime == null) {
            eventTime = Instant.now();
        }

        Instant validFrom = parseIsoInstant(effectiveStr != null ? effectiveStr : onsetStr);
        Instant validUntil = parseIsoInstant(expiresStr != null ? expiresStr : endsStr);

        // Category determination
        EventCategory category;
        String eventLower = eventName.toLowerCase();
        if (eventLower.contains("flood") || eventLower.contains("tsunami") || eventLower.contains("fire")) {
            category = EventCategory.DISASTER;
        } else {
            category = EventCategory.WEATHER;
        }

        String eventType = eventName.toLowerCase().replaceAll("[^a-z0-9]+", "_");

        // Severity mapping
        String rawSeverity = propertiesNode.path("severity").asText("Moderate");
        EventSeverity severity = switch (rawSeverity.toLowerCase()) {
            case "extreme" -> EventSeverity.CRITICAL;
            case "severe" -> EventSeverity.HIGH;
            case "moderate" -> EventSeverity.MEDIUM;
            default -> EventSeverity.LOW;
        };

        // Lifecycle status
        String msgType = propertiesNode.path("msgType").asText("Alert");
        Instant now = Instant.now();
        String lifecycleStatus;
        if (validUntil != null && validUntil.isBefore(now)) {
            lifecycleStatus = "EXPIRED";
        } else if ("Cancel".equalsIgnoreCase(msgType)) {
            lifecycleStatus = "CANCELLED";
        } else if ("Update".equalsIgnoreCase(msgType)) {
            lifecycleStatus = "UPDATED";
        } else {
            lifecycleStatus = "ACTIVE";
        }

        // Summary narrative
        String description = propertiesNode.path("description").asText("");
        String summary = description.isBlank() ? title : description;
        if (summary.length() > 600) {
            summary = summary.substring(0, 600) + "...";
        }

        // Source URL
        String sourceUrl = propertiesNode.path("@id").asText("https://www.weather.gov");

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
                validFrom != null ? validFrom : eventTime,
                SOURCE_NAME,
                sourceUrl,
                eventType,
                lifecycleStatus,
                validFrom,
                validUntil,
                null,
                rawSeverity,
                null,
                null
        );
    }

    private double[] extractCentroid(JsonNode geometryNode) {
        String type = geometryNode.path("type").asText("");
        JsonNode coordinates = geometryNode.path("coordinates");

        if ("Point".equalsIgnoreCase(type) && coordinates.isArray() && coordinates.size() >= 2) {
            return new double[]{coordinates.get(0).asDouble(), coordinates.get(1).asDouble()};
        }

        if ("Polygon".equalsIgnoreCase(type) && coordinates.isArray() && !coordinates.isEmpty()) {
            JsonNode ring = coordinates.get(0); // outer ring
            if (ring.isArray() && !ring.isEmpty()) {
                double sumLon = 0.0;
                double sumLat = 0.0;
                int count = 0;
                for (JsonNode pt : ring) {
                    if (pt.isArray() && pt.size() >= 2) {
                        sumLon += pt.get(0).asDouble();
                        sumLat += pt.get(1).asDouble();
                        count++;
                    }
                }
                if (count > 0) {
                    return new double[]{sumLon / count, sumLat / count};
                }
            }
        }

        if ("MultiPolygon".equalsIgnoreCase(type) && coordinates.isArray() && !coordinates.isEmpty()) {
            JsonNode polygon = coordinates.get(0);
            if (polygon.isArray() && !polygon.isEmpty()) {
                JsonNode ring = polygon.get(0);
                if (ring.isArray() && !ring.isEmpty()) {
                    double sumLon = 0.0;
                    double sumLat = 0.0;
                    int count = 0;
                    for (JsonNode pt : ring) {
                        if (pt.isArray() && pt.size() >= 2) {
                            sumLon += pt.get(0).asDouble();
                            sumLat += pt.get(1).asDouble();
                            count++;
                        }
                    }
                    if (count > 0) {
                        return new double[]{sumLon / count, sumLat / count};
                    }
                }
            }
        }

        return null;
    }

    private Instant parseIsoInstant(String isoStr) {
        if (isoStr == null || isoStr.isBlank() || "null".equalsIgnoreCase(isoStr)) {
            return null;
        }
        try {
            return Instant.parse(isoStr);
        } catch (Exception e) {
            try {
                return java.time.OffsetDateTime.parse(isoStr).toInstant();
            } catch (Exception ex) {
                return null;
            }
        }
    }
}

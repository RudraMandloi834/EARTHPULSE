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
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.List;

/**
 * Adapter for Global Disaster Alert and Coordination System (GDACS) GeoJSON API.
 * Official Authority: United Nations (UN OCHA) & European Commission (EC-JRC).
 * Terms: Public Mandate for disaster relief and international coordination.
 */
@Component
public class GdacsDisasterAdapter implements IngestionSourceAdapter {

    public static final String SOURCE_ID = "gdacs-disasters";
    public static final String SOURCE_NAME = "Global Disaster Alert & Coordination System (GDACS)";

    private static final Logger log = LoggerFactory.getLogger(GdacsDisasterAdapter.class);

    private final IngestionProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @org.springframework.beans.factory.annotation.Autowired
    public GdacsDisasterAdapter(IngestionProperties properties, ObjectMapper objectMapper) {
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

    public GdacsDisasterAdapter(IngestionProperties properties, RestClient restClient, ObjectMapper objectMapper) {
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
        return properties.isEnabled() && properties.getGdacs().isEnabled();
    }

    @Override
    public List<NormalizedEventRecord> fetchEvents() {
        String feedUrl = properties.getGdacs().getFeedUrl();
        log.info("Fetching GDACS disaster feed from: {}", feedUrl);

        String jsonPayload;
        try {
            jsonPayload = restClient.get()
                    .uri(feedUrl)
                    .retrieve()
                    .body(String.class);
        } catch (Exception e) {
            throw new IngestionException("Failed to fetch GDACS disaster feed from " + feedUrl + ": " + e.getMessage(), e);
        }

        if (jsonPayload == null || jsonPayload.isBlank()) {
            log.warn("Received empty response from GDACS disaster feed");
            return List.of();
        }

        return parseGeoJson(jsonPayload);
    }

    public List<NormalizedEventRecord> parseGeoJson(String jsonPayload) {
        List<NormalizedEventRecord> records = new ArrayList<>();

        try {
            JsonNode root = objectMapper.readTree(jsonPayload);
            JsonNode features = root.path("features");

            if (!features.isArray()) {
                log.warn("GDACS feed payload missing 'features' array");
                return List.of();
            }

            for (JsonNode feature : features) {
                try {
                    NormalizedEventRecord record = parseFeature(feature);
                    if (record != null) {
                        records.add(record);
                    }
                } catch (Exception e) {
                    String featureId = feature.path("properties").path("eventid").asText("unknown");
                    log.warn("Skipping malformed GDACS disaster feature (id={}): {}", featureId, e.getMessage());
                }
            }
        } catch (Exception e) {
            throw new IngestionException("Malformed JSON received from GDACS feed: " + e.getMessage(), e);
        }

        log.info("Successfully parsed {} GDACS disaster records", records.size());
        return records;
    }

    private NormalizedEventRecord parseFeature(JsonNode feature) {
        JsonNode propertiesNode = feature.path("properties");
        if (propertiesNode.isMissingNode()) {
            throw new IllegalArgumentException("GDACS feature missing 'properties'");
        }

        String eventType = propertiesNode.path("eventtype").asText("").trim();
        String eventId = propertiesNode.path("eventid").asText("").trim();
        String episodeId = propertiesNode.path("episodeid").asText("").trim();

        if (eventId.isBlank()) {
            throw new IllegalArgumentException("GDACS feature missing mandatory 'eventid'");
        }

        // Form stable external identifier composite: e.g. "TC-1001343-33"
        String externalId = episodeId.isBlank()
                ? String.format("%s-%s", eventType, eventId)
                : String.format("%s-%s-%s", eventType, eventId, episodeId);

        String name = propertiesNode.path("name").asText("").trim();
        if (name.isBlank()) {
            name = propertiesNode.path("description").asText("Natural Disaster Alert");
        }

        String title = name;
        String country = propertiesNode.path("country").asText("");
        if (!country.isBlank() && !title.toLowerCase().contains(country.toLowerCase())) {
            title = String.format("%s (%s)", title, country);
        }

        String summary = propertiesNode.path("htmldescription").asText("");
        if (summary.isBlank()) {
            summary = propertiesNode.path("description").asText("Global disaster alert coordinated by UN OCHA and European Commission.");
        } else {
            // Strip any raw HTML tags from description
            summary = summary.replaceAll("<[^>]*>", "").trim();
        }

        // Geometry coordinate parsing
        JsonNode geometryNode = feature.path("geometry");
        JsonNode coordinatesNode = geometryNode.path("coordinates");
        if (!coordinatesNode.isArray() || coordinatesNode.size() < 2) {
            throw new IllegalArgumentException("GDACS feature missing valid Point coordinates");
        }

        double longitude = coordinatesNode.get(0).asDouble();
        double latitude = coordinatesNode.get(1).asDouble();

        // Timestamp parsing
        String fromDateStr = propertiesNode.path("fromdate").asText("");
        Instant eventTime = parseDate(fromDateStr);
        if (eventTime == null) {
            // Fallback to datemodified or current time
            String dateModifiedStr = propertiesNode.path("datemodified").asText("");
            eventTime = parseDate(dateModifiedStr);
            if (eventTime == null) {
                eventTime = Instant.now();
            }
        }

        Instant publishedAt = parseDate(propertiesNode.path("datemodified").asText(""));

        // Source URL
        String sourceUrl = propertiesNode.path("url").path("report").asText("");
        if (sourceUrl.isBlank()) {
            sourceUrl = String.format("https://www.gdacs.org/report.aspx?eventtype=%s&eventid=%s", eventType, eventId);
        }

        // Category mapping
        EventCategory category = mapCategory(eventType);

        // Severity mapping
        String alertLevel = propertiesNode.path("alertlevel").asText("Green").trim();
        EventSeverity severity = mapSeverity(alertLevel);

        // Veracity: Official UN/EU coordinated alerts
        String isTemporary = propertiesNode.path("istemporary").asText("false");
        VeracityTier veracity = "true".equalsIgnoreCase(isTemporary) ? VeracityTier.REPORTED : VeracityTier.CONFIRMED;

        return new NormalizedEventRecord(
                SOURCE_ID,
                externalId,
                title,
                summary,
                category,
                severity,
                veracity,
                latitude,
                longitude,
                null,
                eventTime,
                publishedAt,
                SOURCE_NAME,
                sourceUrl
        );
    }

    private EventCategory mapCategory(String eventType) {
        return switch (eventType.toUpperCase()) {
            case "TC" -> EventCategory.WEATHER; // Tropical Cyclone / Typhoon / Hurricane
            case "EQ", "FL", "VO", "WF" -> EventCategory.DISASTER; // Earthquake, Flood, Volcano, Wildfire
            default -> EventCategory.DISASTER;
        };
    }

    private EventSeverity mapSeverity(String alertLevel) {
        return switch (alertLevel.toLowerCase()) {
            case "red" -> EventSeverity.CRITICAL;
            case "orange" -> EventSeverity.HIGH;
            case "green" -> EventSeverity.MEDIUM;
            default -> EventSeverity.LOW;
        };
    }

    private Instant parseDate(String dateStr) {
        if (dateStr == null || dateStr.isBlank()) return null;
        try {
            // Try standard ISO-8601
            return Instant.parse(dateStr.endsWith("Z") ? dateStr : dateStr + "Z");
        } catch (Exception ignored) {
            try {
                // GDACS often uses "yyyy-MM-dd'T'HH:mm:ss" without zone
                TemporalAccessor accessor = DateTimeFormatter.ISO_LOCAL_DATE_TIME.parse(dateStr);
                return Instant.from(accessor.query(java.time.LocalDateTime::from).atZone(java.time.ZoneOffset.UTC));
            } catch (Exception e) {
                log.debug("Unable to parse GDACS date string: {}", dateStr);
                return null;
            }
        }
    }
}

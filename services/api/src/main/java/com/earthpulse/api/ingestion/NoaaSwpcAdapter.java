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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adapter for NOAA Space Weather Prediction Center (SWPC) alert feeds.
 * Official Source: NOAA Space Weather Prediction Center / U.S. Department of Commerce.
 * Terms: Public Domain, free, no API key required.
 * Domains: Space and Astronomy (Geomagnetic Storms, Solar Radiation Storms, Radio Blackouts).
 */
@Component
public class NoaaSwpcAdapter implements IngestionSourceAdapter {

    public static final String SOURCE_ID = "noaa-swpc";
    public static final String SOURCE_NAME = "NOAA Space Weather Prediction Center (SWPC)";

    private static final Logger log = LoggerFactory.getLogger(NoaaSwpcAdapter.class);

    private static final DateTimeFormatter SWPC_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final DateTimeFormatter SWPC_FALLBACK_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final Pattern SERIAL_PATTERN = Pattern.compile("Serial Number:\\s*(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NOAA_SCALE_PATTERN = Pattern.compile("Noaa Scale:\\s*([GSR][1-5]\\s*-[^\\r\\n]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern K_INDEX_PATTERN = Pattern.compile("K-index of\\s*(\\d+)", Pattern.CASE_INSENSITIVE);

    private final IngestionProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;

    @Autowired
    public NoaaSwpcAdapter(IngestionProperties properties, ObjectMapper objectMapper) {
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
    public NoaaSwpcAdapter(IngestionProperties properties, RestClient restClient, ObjectMapper objectMapper) {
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
        return properties.isEnabled() && properties.getNoaaSwpc().isEnabled();
    }

    @Override
    public List<NormalizedEventRecord> fetchEvents() {
        String feedUrl = properties.getNoaaSwpc().getFeedUrl();
        log.info("Fetching NOAA SWPC space weather feed from: {}", feedUrl);

        try {
            String rawJson = restClient.get()
                    .uri(feedUrl)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                throw new IngestionException("NOAA SWPC response was empty");
            }

            return parseEvents(rawJson);
        } catch (IngestionException ie) {
            throw ie;
        } catch (Exception e) {
            throw new IngestionException("Failed to fetch or parse NOAA SWPC feed: " + e.getMessage(), e);
        }
    }

    /**
     * Parses raw SWPC JSON array into validated NormalizedEventRecord objects.
     */
    public List<NormalizedEventRecord> parseEvents(String rawJson) {
        List<NormalizedEventRecord> records = new ArrayList<>();

        try {
            JsonNode root = objectMapper.readTree(rawJson);
            if (!root.isArray()) {
                throw new IngestionException("Malformed NOAA SWPC payload: root is not an array");
            }

            for (JsonNode alertNode : root) {
                try {
                    NormalizedEventRecord record = parseSingleAlert(alertNode);
                    if (record != null) {
                        records.add(record);
                    }
                } catch (Exception e) {
                    log.warn("Skipping malformed NOAA SWPC alert: {}", e.getMessage());
                }
            }

            log.info("Successfully parsed {} NOAA SWPC space weather alerts", records.size());
            return records;

        } catch (IngestionException ie) {
            throw ie;
        } catch (Exception e) {
            throw new IngestionException("Failed to parse NOAA SWPC JSON: " + e.getMessage(), e);
        }
    }

    private NormalizedEventRecord parseSingleAlert(JsonNode alertNode) {
        String productId = alertNode.path("product_id").asText(null);
        if (productId == null || productId.isBlank()) {
            throw new IllegalArgumentException("Missing required product_id");
        }

        String issueDatetimeStr = alertNode.path("issue_datetime").asText(null);
        if (issueDatetimeStr == null || issueDatetimeStr.isBlank()) {
            throw new IllegalArgumentException("Missing required issue_datetime");
        }

        Instant issueTime = parseSwpcDateTime(issueDatetimeStr);
        String rawMessage = alertNode.path("message").asText("");

        // Extract serial number if present for stable external identity
        String serialNumber = "";
        Matcher serialMatcher = SERIAL_PATTERN.matcher(rawMessage);
        if (serialMatcher.find()) {
            serialNumber = serialMatcher.group(1).trim();
        }

        String externalId = serialNumber.isEmpty()
                ? productId + "-" + issueDatetimeStr.replaceAll("[^0-9]", "")
                : productId + "-" + serialNumber;

        // Extract NOAA Scale (e.g. "G1 - Minor", "R2 - Moderate")
        String rawScale = null;
        Matcher scaleMatcher = NOAA_SCALE_PATTERN.matcher(rawMessage);
        if (scaleMatcher.find()) {
            rawScale = scaleMatcher.group(1).trim();
        }

        // Extract K-index if present
        Double kIndex = null;
        Matcher kMatcher = K_INDEX_PATTERN.matcher(rawMessage);
        if (kMatcher.find()) {
            try {
                kIndex = Double.parseDouble(kMatcher.group(1));
            } catch (NumberFormatException ignored) {}
        }

        // Determine event type, category, and severity
        String eventType;
        String upperProduct = productId.toUpperCase();
        if (upperProduct.startsWith("K") || upperProduct.contains("WARK") || upperProduct.contains("ALTK") || rawMessage.contains("Geomagnetic")) {
            eventType = "geomagnetic_storm";
        } else if (upperProduct.startsWith("S") || upperProduct.contains("WARS") || upperProduct.contains("ALTS") || rawMessage.contains("Solar Radiation")) {
            eventType = "solar_radiation_storm";
        } else if (upperProduct.startsWith("R") || upperProduct.contains("WARR") || upperProduct.contains("ALTR") || rawMessage.contains("Radio Blackout")) {
            eventType = "radio_blackout";
        } else {
            eventType = "space_weather_bulletin";
        }

        EventSeverity severity = determineSeverity(rawScale, kIndex);
        String rawSeverity = rawScale != null ? rawScale : (kIndex != null ? "Kp " + kIndex.intValue() : "Standard");

        // Lifecycle status: Warnings are ACTIVE, Watches are SCHEDULED, Alerts are OBSERVED, Summaries are RESOLVED
        String lifecycleStatus;
        if (rawMessage.toUpperCase().contains("WARNING")) {
            lifecycleStatus = "ACTIVE";
        } else if (rawMessage.toUpperCase().contains("WATCH")) {
            lifecycleStatus = "SCHEDULED";
        } else if (rawMessage.toUpperCase().contains("SUMMARY")) {
            lifecycleStatus = "RESOLVED";
        } else {
            lifecycleStatus = "OBSERVED";
        }

        // Title and summary narrative
        String title = String.format("Space Weather: %s (%s)", formatTitleType(eventType), rawSeverity);
        String summary = extractSummary(rawMessage, eventType);

        // Coordinates: Auroral & geomagnetic oval centers at high geomagnetic latitude (Fairbanks / Kiruna meridian)
        // Space weather altitude set to ionospheric altitude (400,000 meters / 400 km)
        double lat = 65.0; // High auroral geomagnetic latitude
        double lon = -147.5; // Fairbanks observatory meridian
        double altitudeMeters = 400000.0; // 400 km orbital altitude

        return new NormalizedEventRecord(
                SOURCE_ID,
                externalId,
                title,
                summary,
                EventCategory.SPACE,
                severity,
                VeracityTier.CONFIRMED,
                lat,
                lon,
                altitudeMeters,
                issueTime,
                issueTime,
                SOURCE_NAME,
                "https://www.swpc.noaa.gov",
                eventType,
                lifecycleStatus,
                issueTime,
                null,
                null,
                rawSeverity,
                kIndex,
                kIndex != null ? "Kp" : "NOAA Scale"
        );
    }

    private Instant parseSwpcDateTime(String datetimeStr) {
        try {
            LocalDateTime ldt = LocalDateTime.parse(datetimeStr.trim(), SWPC_DATE_FORMAT);
            return ldt.toInstant(ZoneOffset.UTC);
        } catch (Exception e) {
            try {
                LocalDateTime ldt = LocalDateTime.parse(datetimeStr.trim(), SWPC_FALLBACK_DATE_FORMAT);
                return ldt.toInstant(ZoneOffset.UTC);
            } catch (Exception ex) {
                return Instant.now();
            }
        }
    }

    private EventSeverity determineSeverity(String rawScale, Double kIndex) {
        if (rawScale != null) {
            String upper = rawScale.toUpperCase();
            if (upper.contains("G5") || upper.contains("G4") || upper.contains("S5") || upper.contains("S4") || upper.contains("R5") || upper.contains("R4")) {
                return EventSeverity.CRITICAL;
            }
            if (upper.contains("G3") || upper.contains("S3") || upper.contains("R3")) {
                return EventSeverity.HIGH;
            }
            if (upper.contains("G2") || upper.contains("G1") || upper.contains("S2") || upper.contains("S1") || upper.contains("R2") || upper.contains("R1")) {
                return EventSeverity.MEDIUM;
            }
        }
        if (kIndex != null) {
            if (kIndex >= 8.0) return EventSeverity.CRITICAL;
            if (kIndex >= 7.0) return EventSeverity.HIGH;
            if (kIndex >= 5.0) return EventSeverity.MEDIUM;
        }
        return EventSeverity.LOW;
    }

    private String formatTitleType(String eventType) {
        return switch (eventType) {
            case "geomagnetic_storm" -> "Geomagnetic Storm Activity";
            case "solar_radiation_storm" -> "Solar Radiation Storm";
            case "radio_blackout" -> "Ionospheric Radio Blackout";
            default -> "Planetary Space Weather Bulletin";
        };
    }

    private String extractSummary(String rawMessage, String eventType) {
        String[] lines = rawMessage.split("\\r?\\n");
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.startsWith("ALERT:") || trimmed.startsWith("WARNING:") || trimmed.startsWith("WATCH:") || trimmed.startsWith("Potential Impacts:")) {
                sb.append(trimmed).append(" ");
            }
        }
        String result = sb.toString().trim();
        if (result.isBlank()) {
            return "NOAA Space Weather Prediction Center observed " + formatTitleType(eventType) + ".";
        }
        return result.length() > 500 ? result.substring(0, 500) + "..." : result;
    }
}

package com.earthpulse.api.ingestion;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NoaaNwsAdapterTest {

    private NoaaNwsAdapter adapter;
    private IngestionProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new IngestionProperties();
        objectMapper = new ObjectMapper();
        adapter = new NoaaNwsAdapter(properties, objectMapper);
    }

    @Test
    @DisplayName("Parses valid NWS polygon alert and computes accurate centroid coordinates")
    void shouldParsePolygonAlertAndCalculateCentroid() {
        java.time.Instant now = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        String effectiveIso = now.minus(1, java.time.temporal.ChronoUnit.HOURS).toString();
        String expiresIso = now.plus(24, java.time.temporal.ChronoUnit.HOURS).toString();
        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "id": "https://api.weather.gov/alerts/urn:oid:test-warning-001",
                      "type": "Feature",
                      "geometry": {
                        "type": "Polygon",
                        "coordinates": [
                          [
                            [-95.0, 30.0],
                            [-94.0, 30.0],
                            [-94.0, 31.0],
                            [-95.0, 31.0],
                            [-95.0, 30.0]
                          ]
                        ]
                      },
                      "properties": {
                        "id": "urn:oid:test-warning-001",
                        "areaDesc": "Galveston County, TX",
                        "event": "Flash Flood Warning",
                        "effective": "%s",
                        "onset": "%s",
                        "expires": "%s",
                        "severity": "Extreme",
                        "status": "Actual",
                        "msgType": "Alert",
                        "headline": "Flash Flood Warning for Galveston County",
                        "description": "Life-threatening flash flooding observed in coastal streams."
                      }
                    }
                  ]
                }
                """.formatted(effectiveIso, effectiveIso, expiresIso);

        List<NormalizedEventRecord> records = adapter.parseEvents(json);

        assertThat(records).hasSize(1);
        NormalizedEventRecord alert = records.get(0);

        assertThat(alert.sourceId()).isEqualTo("noaa-nws");
        assertThat(alert.externalId()).isEqualTo("urn:oid:test-warning-001");
        assertThat(alert.title()).isEqualTo("Flash Flood Warning for Galveston County");
        assertThat(alert.category()).isEqualTo(EventCategory.DISASTER); // Flood mapped to DISASTER
        assertThat(alert.severity()).isEqualTo(EventSeverity.CRITICAL); // Extreme mapped to CRITICAL
        assertThat(alert.veracity()).isEqualTo(VeracityTier.CONFIRMED);

        // Centroid of [-95, 30], [-94, 30], [-94, 31], [-95, 31], [-95, 30]
        // sumLon = -473 / 5 = -94.6, sumLat = 152 / 5 = 30.4
        assertThat(alert.longitude()).isEqualTo(-94.6);
        assertThat(alert.latitude()).isEqualTo(30.4);

        assertThat(alert.validFrom()).isNotNull();
        assertThat(alert.validUntil()).isNotNull();
        assertThat(alert.rawSeverity()).isEqualTo("Extreme");
        assertThat(alert.lifecycleStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("Safely skips alerts with null geometry without inventing fake coordinates")
    void shouldSkipAlertsWithNullGeometry() {
        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "id": "urn:oid:null-geo-warning",
                      "geometry": null,
                      "properties": {
                        "id": "urn:oid:null-geo-warning",
                        "event": "Winter Weather Advisory"
                      }
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseEvents(json);
        assertThat(records).isEmpty();
    }

    @Test
    @DisplayName("Marks expired alerts correctly based on expiry timestamp")
    void shouldMarkExpiredAlerts() {
        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "id": "urn:oid:expired-alert",
                      "geometry": {
                        "type": "Point",
                        "coordinates": [-80.0, 25.0]
                      },
                      "properties": {
                        "id": "urn:oid:expired-alert",
                        "event": "Special Marine Warning",
                        "effective": "2026-10-01T10:00:00Z",
                        "expires": "2026-10-01T12:00:00Z",
                        "severity": "Moderate"
                      }
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseEvents(json);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).lifecycleStatus()).isEqualTo("EXPIRED");
    }

    @Test
    @DisplayName("Throws IngestionException when features array is missing")
    void shouldThrowWhenFeaturesArrayMissing() {
        String json = """
                { "error": "Endpoint unavailable" }
                """;

        assertThatThrownBy(() -> adapter.parseEvents(json))
                .isInstanceOf(IngestionException.class)
                .hasMessageContaining("features");
    }
}

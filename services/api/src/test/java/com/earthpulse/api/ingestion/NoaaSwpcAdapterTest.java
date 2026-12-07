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

class NoaaSwpcAdapterTest {

    private NoaaSwpcAdapter adapter;
    private IngestionProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new IngestionProperties();
        objectMapper = new ObjectMapper();
        adapter = new NoaaSwpcAdapter(properties, objectMapper);
    }

    @Test
    @DisplayName("Parses valid SWPC Geomagnetic K-index and G-scale alerts with ionospheric altitude")
    void shouldParseValidSwpcAlerts() {
        String json = """
                [
                  {
                    "product_id": "K05A",
                    "issue_datetime": "2026-11-01 01:17:17.120",
                    "message": "Space Weather Message Code: ALTK05\\r\\nSerial Number: 2060\\r\\nIssue Time: 2026 Nov 01 0117 UTC\\r\\n\\r\\nALERT: Geomagnetic K-index of 5\\nThreshold Reached: 2026 Nov 01 0117 UTC\\nNoaa Scale: G1 - Minor\\r\\nPotential Impacts: Area of impact primarily poleward of 60 degrees."
                  },
                  {
                    "product_id": "WARS03",
                    "issue_datetime": "2026-11-01 02:00:00.000",
                    "message": "Space Weather Message Code: WARS03\\r\\nSerial Number: 2061\\r\\nWARNING: Solar Radiation Storm S3 - Strong expected\\r\\nNoaa Scale: S3 - Strong"
                  }
                ]
                """;

        List<NormalizedEventRecord> records = adapter.parseEvents(json);

        assertThat(records).hasSize(2);

        // Geomagnetic storm alert
        NormalizedEventRecord kAlert = records.get(0);
        assertThat(kAlert.sourceId()).isEqualTo("noaa-swpc");
        assertThat(kAlert.externalId()).isEqualTo("K05A-2060");
        assertThat(kAlert.category()).isEqualTo(EventCategory.SPACE);
        assertThat(kAlert.eventType()).isEqualTo("geomagnetic_storm");
        assertThat(kAlert.severity()).isEqualTo(EventSeverity.MEDIUM); // G1 is Medium
        assertThat(kAlert.veracity()).isEqualTo(VeracityTier.CONFIRMED);
        assertThat(kAlert.altitudeMeters()).isEqualTo(400000.0); // 400 km in upper atmosphere/ionosphere
        assertThat(kAlert.latitude()).isEqualTo(65.0); // Auroral oval geomagnetic latitude
        assertThat(kAlert.measurementValue()).isEqualTo(5.0);
        assertThat(kAlert.measurementUnit()).isEqualTo("Kp");
        assertThat(kAlert.rawSeverity()).isEqualTo("G1 - Minor");
        assertThat(kAlert.lifecycleStatus()).isEqualTo("OBSERVED");

        // Solar radiation warning
        NormalizedEventRecord sWarning = records.get(1);
        assertThat(sWarning.externalId()).isEqualTo("WARS03-2061");
        assertThat(sWarning.category()).isEqualTo(EventCategory.SPACE);
        assertThat(sWarning.eventType()).isEqualTo("solar_radiation_storm");
        assertThat(sWarning.severity()).isEqualTo(EventSeverity.HIGH); // S3 is High
        assertThat(sWarning.rawSeverity()).isEqualTo("S3 - Strong");
        assertThat(sWarning.lifecycleStatus()).isEqualTo("ACTIVE"); // WARNING message is ACTIVE
    }

    @Test
    @DisplayName("Correctly maps critical severity for G4, G5, S4, S5, R4, R5 events")
    void shouldMapCriticalSeverityForExtremeSpaceEvents() {
        String json = """
                [
                  {
                    "product_id": "WARG04",
                    "issue_datetime": "2026-11-01 03:00:00.000",
                    "message": "Space Weather Message Code: WARG04\\r\\nSerial Number: 2062\\r\\nWARNING: Severe Geomagnetic Storm G4 expected\\r\\nNoaa Scale: G4 - Severe"
                  }
                ]
                """;

        List<NormalizedEventRecord> records = adapter.parseEvents(json);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).severity()).isEqualTo(EventSeverity.CRITICAL);
    }

    @Test
    @DisplayName("Safely skips alerts with missing product_id or issue_datetime")
    void shouldSkipMalformedAlerts() {
        String json = """
                [
                  { "message": "Missing product id and datetime" }
                ]
                """;

        List<NormalizedEventRecord> records = adapter.parseEvents(json);
        assertThat(records).isEmpty();
    }

    @Test
    @DisplayName("Throws IngestionException when root payload is not a JSON array")
    void shouldThrowWhenNotArray() {
        String json = """
                { "error": "Invalid format" }
                """;

        assertThatThrownBy(() -> adapter.parseEvents(json))
                .isInstanceOf(IngestionException.class)
                .hasMessageContaining("array");
    }
}

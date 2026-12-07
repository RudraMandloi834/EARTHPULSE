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

class GdacsDisasterAdapterTest {

    private GdacsDisasterAdapter adapter;
    private IngestionProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new IngestionProperties();
        objectMapper = new ObjectMapper();
        adapter = new GdacsDisasterAdapter(properties, objectMapper);
    }

    @Test
    @DisplayName("Parses GDACS Tropical Cyclone and maps to WEATHER category and CRITICAL severity")
    void shouldParseGdacsTropicalCyclone() {
        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "geometry": {
                        "type": "Point",
                        "coordinates": [143.5, 22.8]
                      },
                      "properties": {
                        "eventtype": "TC",
                        "eventid": 1001343,
                        "episodeid": 33,
                        "eventname": "IN-FA-26",
                        "name": "Tropical Cyclone IN-FA-26",
                        "description": "Category 4 Cyclone approaching Marshall Islands",
                        "htmldescription": "Red Tropical Cyclone IN-FA-26 in Japan, Marshall Islands.",
                        "alertlevel": "Red",
                        "country": "Marshall Islands",
                        "fromdate": "2026-10-25T06:00:00",
                        "datemodified": "2026-10-31T14:07:23",
                        "url": {
                          "report": "https://www.gdacs.org/report.aspx?eventid=1001343&episodeid=33&eventtype=TC"
                        }
                      }
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseGeoJson(json);
        assertThat(records).hasSize(1);
        NormalizedEventRecord record = records.get(0);

        assertThat(record.sourceId()).isEqualTo(GdacsDisasterAdapter.SOURCE_ID);
        assertThat(record.externalId()).isEqualTo("TC-1001343-33");
        assertThat(record.title()).contains("Tropical Cyclone IN-FA-26");
        assertThat(record.category()).isEqualTo(EventCategory.WEATHER);
        assertThat(record.severity()).isEqualTo(EventSeverity.CRITICAL);
        assertThat(record.veracity()).isEqualTo(VeracityTier.CONFIRMED);
        assertThat(record.longitude()).isEqualTo(143.5);
        assertThat(record.latitude()).isEqualTo(22.8);
        assertThat(record.sourceName()).isEqualTo(GdacsDisasterAdapter.SOURCE_NAME);
        assertThat(record.sourceUrl()).contains("eventid=1001343");
        assertThat(record.eventTime()).isNotNull();
    }

    @Test
    @DisplayName("Parses GDACS Flood and maps to DISASTER category and HIGH severity for Orange alert")
    void shouldParseGdacsFloodOrangeAlert() {
        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "geometry": {
                        "type": "Point",
                        "coordinates": [12.5, 45.4]
                      },
                      "properties": {
                        "eventtype": "FL",
                        "eventid": 200555,
                        "episodeid": 1,
                        "name": "Venice Lagoon Flood",
                        "description": "Severe tidal surge flooding historic sectors",
                        "alertlevel": "Orange",
                        "country": "Italy",
                        "fromdate": "2026-10-30T10:00:00Z"
                      }
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseGeoJson(json);
        assertThat(records).hasSize(1);
        NormalizedEventRecord record = records.get(0);

        assertThat(record.externalId()).isEqualTo("FL-200555-1");
        assertThat(record.category()).isEqualTo(EventCategory.DISASTER);
        assertThat(record.severity()).isEqualTo(EventSeverity.HIGH);
    }

    @Test
    @DisplayName("Isolates and skips malformed GDACS records without failing batch")
    void shouldIsolateMalformedGdacsRecords() {
        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "geometry": { "type": "Point", "coordinates": [250.0, 10.0] },
                      "properties": { "eventtype": "VO", "eventid": 111, "name": "Bad Coordinates" }
                    },
                    {
                      "type": "Feature",
                      "geometry": { "type": "Point", "coordinates": [14.0, 38.0] },
                      "properties": { "eventtype": "VO", "eventid": 999, "name": "Stromboli Volcano", "alertlevel": "Green" }
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseGeoJson(json);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).externalId()).isEqualTo("VO-999");
        assertThat(records.get(0).title()).contains("Stromboli Volcano");
    }

    @Test
    @DisplayName("Throws IngestionException on unparseable JSON")
    void shouldThrowOnMalformedJson() {
        assertThatThrownBy(() -> adapter.parseGeoJson("<html>Error</html>"))
                .isInstanceOf(IngestionException.class);
    }
}

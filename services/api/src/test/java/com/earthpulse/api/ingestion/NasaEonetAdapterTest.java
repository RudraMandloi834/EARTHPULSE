package com.earthpulse.api.ingestion;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NasaEonetAdapterTest {

    private NasaEonetAdapter adapter;
    private IngestionProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new IngestionProperties();
        objectMapper = new ObjectMapper();
        adapter = new NasaEonetAdapter(properties, objectMapper);
    }

    @Test
    @DisplayName("Parses valid NASA EONET payload with storms and wildfires")
    void shouldParseValidEonetPayload() {
        String json = """
                {
                  "title": "EONET Events",
                  "events": [
                    {
                      "id": "EONET_25827",
                      "title": "Wildfire South Tank Trail, Mississippi",
                      "description": "Active forest blaze",
                      "link": "https://eonet.gsfc.nasa.gov/api/v3/events/EONET_25827",
                      "closed": null,
                      "categories": [
                        { "id": "wildfires", "title": "Wildfires" }
                      ],
                      "sources": [
                        { "id": "IRWIN", "url": "https://irwin.doi.gov/observer/incidents/001" }
                      ],
                      "geometry": [
                        {
                          "magnitudeValue": 1200.0,
                          "magnitudeUnit": "acres",
                          "date": "2026-10-31T12:00:00Z",
                          "type": "Point",
                          "coordinates": [-89.1, 31.1]
                        }
                      ]
                    },
                    {
                      "id": "EONET_25828",
                      "title": "Tropical Cyclone Delta",
                      "description": "Severe oceanic cyclone",
                      "link": "https://eonet.gsfc.nasa.gov/api/v3/events/EONET_25828",
                      "closed": null,
                      "categories": [
                        { "id": "severeStorms", "title": "Severe Storms" }
                      ],
                      "sources": [
                        { "id": "JTWC", "url": "https://metoc.navy.mil/jtwc" }
                      ],
                      "geometry": [
                        {
                          "magnitudeValue": 110.0,
                          "magnitudeUnit": "kts",
                          "date": "2026-10-31T14:00:00Z",
                          "type": "Point",
                          "coordinates": [85.2, 16.4]
                        }
                      ]
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseEvents(json);

        assertThat(records).hasSize(2);

        // Wildfire record verification
        NormalizedEventRecord wildfire = records.get(0);
        assertThat(wildfire.sourceId()).isEqualTo("nasa-eonet");
        assertThat(wildfire.externalId()).isEqualTo("EONET_25827");
        assertThat(wildfire.title()).isEqualTo("Wildfire South Tank Trail, Mississippi");
        assertThat(wildfire.category()).isEqualTo(EventCategory.DISASTER);
        assertThat(wildfire.eventType()).isEqualTo("wildfire");
        assertThat(wildfire.severity()).isEqualTo(EventSeverity.MEDIUM);
        assertThat(wildfire.veracity()).isEqualTo(VeracityTier.CONFIRMED);
        assertThat(wildfire.latitude()).isEqualTo(31.1);
        assertThat(wildfire.longitude()).isEqualTo(-89.1);
        assertThat(wildfire.measurementValue()).isEqualTo(1200.0);
        assertThat(wildfire.measurementUnit()).isEqualTo("acres");
        assertThat(wildfire.lifecycleStatus()).isEqualTo("ACTIVE");
        assertThat(wildfire.sourceUrl()).isEqualTo("https://irwin.doi.gov/observer/incidents/001");

        // Tropical cyclone record verification
        NormalizedEventRecord cyclone = records.get(1);
        assertThat(cyclone.externalId()).isEqualTo("EONET_25828");
        assertThat(cyclone.category()).isEqualTo(EventCategory.WEATHER);
        assertThat(cyclone.eventType()).isEqualTo("severe_storm");
        assertThat(cyclone.severity()).isEqualTo(EventSeverity.CRITICAL); // >= 100 kts is critical
        assertThat(cyclone.latitude()).isEqualTo(16.4);
        assertThat(cyclone.longitude()).isEqualTo(85.2);
        assertThat(cyclone.measurementValue()).isEqualTo(110.0);
        assertThat(cyclone.measurementUnit()).isEqualTo("kts");
    }

    @Test
    @DisplayName("Marks resolved status when closed field is populated")
    void shouldMarkResolvedStatusWhenClosed() {
        String json = """
                {
                  "events": [
                    {
                      "id": "EONET_9999",
                      "title": "Extinguished Fire",
                      "closed": "2026-10-30T10:00:00Z",
                      "categories": [{ "id": "wildfires", "title": "Wildfires" }],
                      "geometry": [
                        { "coordinates": [10.0, 20.0], "date": "2026-10-29T10:00:00Z" }
                      ]
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseEvents(json);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).lifecycleStatus()).isEqualTo("RESOLVED");
    }

    @Test
    @DisplayName("Safely skips events without geometry points")
    void shouldSkipEventsWithoutGeometry() {
        String json = """
                {
                  "events": [
                    {
                      "id": "EONET_NO_GEO",
                      "title": "Nameless storm without point",
                      "categories": [{ "id": "severeStorms" }],
                      "geometry": []
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseEvents(json);
        assertThat(records).isEmpty();
    }

    @Test
    @DisplayName("Throws IngestionException when events array is missing")
    void shouldThrowWhenEventsArrayMissing() {
        String json = """
                { "error": "Invalid query" }
                """;

        assertThatThrownBy(() -> adapter.parseEvents(json))
                .isInstanceOf(IngestionException.class)
                .hasMessageContaining("events");
    }
}

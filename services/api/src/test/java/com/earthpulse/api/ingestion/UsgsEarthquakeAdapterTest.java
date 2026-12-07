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

class UsgsEarthquakeAdapterTest {

    private UsgsEarthquakeAdapter adapter;
    private IngestionProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new IngestionProperties();
        properties.getUsgs().setMinMagnitude(2.0);
        objectMapper = new ObjectMapper();
        adapter = new UsgsEarthquakeAdapter(properties, objectMapper);
    }

    @Test
    @DisplayName("Parses valid USGS GeoJSON payload with coordinates, depth, and review status")
    void shouldParseValidUsgsGeoJson() {
        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "id": "us7000test",
                      "properties": {
                        "mag": 6.2,
                        "place": "120 km WSW of Hualien City, Taiwan",
                        "time": 1730376000000,
                        "updated": 1730377000000,
                        "url": "https://earthquake.usgs.gov/earthquakes/eventpage/us7000test",
                        "status": "reviewed",
                        "tsunami": 0,
                        "title": "M 6.2 - 120 km WSW of Hualien City, Taiwan"
                      },
                      "geometry": {
                        "type": "Point",
                        "coordinates": [121.5, 23.8, 15.4]
                      }
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseGeoJson(json);

        assertThat(records).hasSize(1);
        NormalizedEventRecord record = records.get(0);

        assertThat(record.sourceId()).isEqualTo(UsgsEarthquakeAdapter.SOURCE_ID);
        assertThat(record.externalId()).isEqualTo("us7000test");
        assertThat(record.title()).isEqualTo("M 6.2 - 120 km WSW of Hualien City, Taiwan");
        assertThat(record.category()).isEqualTo(EventCategory.DISASTER);
        assertThat(record.severity()).isEqualTo(EventSeverity.HIGH);
        assertThat(record.veracity()).isEqualTo(VeracityTier.CONFIRMED);
        assertThat(record.longitude()).isEqualTo(121.5);
        assertThat(record.latitude()).isEqualTo(23.8);
        assertThat(record.altitudeMeters()).isEqualTo(-15400.0);
        assertThat(record.eventTime()).isEqualTo(Instant.ofEpochMilli(1730376000000L));
        assertThat(record.publishedAt()).isEqualTo(Instant.ofEpochMilli(1730377000000L));
        assertThat(record.sourceName()).isEqualTo(UsgsEarthquakeAdapter.SOURCE_NAME);
        assertThat(record.sourceUrl()).isEqualTo("https://earthquake.usgs.gov/earthquakes/eventpage/us7000test");
    }

    @Test
    @DisplayName("Maps unreviewed automatic earthquakes to REPORTED veracity tier")
    void shouldMapAutomaticStatusToReported() {
        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "id": "nc7500auto",
                      "properties": {
                        "mag": 3.8,
                        "place": "Northern California",
                        "time": 1730376000000,
                        "status": "automatic",
                        "title": "M 3.8 - Northern California"
                      },
                      "geometry": {
                        "type": "Point",
                        "coordinates": [-122.4, 38.5, 5.0]
                      }
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseGeoJson(json);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).veracity()).isEqualTo(VeracityTier.REPORTED);
        assertThat(records.get(0).severity()).isEqualTo(EventSeverity.MEDIUM);
    }

    @Test
    @DisplayName("Filters out earthquakes below configured minimum magnitude threshold")
    void shouldFilterBelowMinMagnitude() {
        properties.getUsgs().setMinMagnitude(4.0);

        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "id": "ci1111",
                      "properties": {
                        "mag": 2.1,
                        "place": "Minor Tremor",
                        "time": 1730376000000,
                        "title": "M 2.1 - Minor Tremor"
                      },
                      "geometry": { "type": "Point", "coordinates": [-118.0, 34.0, 10.0] }
                    },
                    {
                      "type": "Feature",
                      "id": "ci2222",
                      "properties": {
                        "mag": 5.2,
                        "place": "Significant Quake",
                        "time": 1730376000000,
                        "title": "M 5.2 - Significant Quake"
                      },
                      "geometry": { "type": "Point", "coordinates": [-118.0, 34.0, 10.0] }
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseGeoJson(json);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).externalId()).isEqualTo("ci2222");
    }

    @Test
    @DisplayName("Isolates malformed features and continues processing valid records in batch")
    void shouldIsolateMalformedFeaturesInBatch() {
        String json = """
                {
                  "type": "FeatureCollection",
                  "features": [
                    {
                      "type": "Feature",
                      "id": "bad-coordinates",
                      "properties": { "mag": 5.0, "time": 1730376000000, "title": "Bad Lat" },
                      "geometry": { "type": "Point", "coordinates": [-120.0, 195.0] }
                    },
                    {
                      "type": "Feature",
                      "properties": { "mag": 5.0, "time": 1730376000000, "title": "No ID" },
                      "geometry": { "type": "Point", "coordinates": [-120.0, 35.0] }
                    },
                    {
                      "type": "Feature",
                      "id": "valid-record",
                      "properties": { "mag": 5.0, "time": 1730376000000, "title": "Valid Record" },
                      "geometry": { "type": "Point", "coordinates": [-120.0, 35.0, 8.0] }
                    }
                  ]
                }
                """;

        List<NormalizedEventRecord> records = adapter.parseGeoJson(json);
        assertThat(records).hasSize(1);
        assertThat(records.get(0).externalId()).isEqualTo("valid-record");
    }

    @Test
    @DisplayName("Throws IngestionException on unparseable JSON payload")
    void shouldThrowOnMalformedJson() {
        assertThatThrownBy(() -> adapter.parseGeoJson("not a json payload"))
                .isInstanceOf(IngestionException.class)
                .hasMessageContaining("Malformed JSON");
    }
}

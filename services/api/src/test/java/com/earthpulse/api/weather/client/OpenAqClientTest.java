package com.earthpulse.api.weather.client;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.dto.GroundStationObservationResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpenAqClientTest {

    private OpenAqClient client;
    private WeatherProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new WeatherProperties();
        objectMapper = new ObjectMapper();
        client = new OpenAqClient(properties, objectMapper);
    }

    @Test
    @DisplayName("Returns disabled state when OPENAQ_API_KEY is not configured")
    void shouldReturnDisabledWhenApiKeyMissing() {
        properties.setOpenAqApiKey("");
        properties.setOpenAqEnabled(false);

        GroundStationObservationResponse response = client.fetchGroundStations(28.61, 77.21, 25.0);

        assertThat(response).isNotNull();
        assertThat(response.status()).isEqualTo("DISABLED_NO_API_KEY");
        assertThat(response.stations()).isEmpty();
        assertThat(response.dataType()).isEqualTo("GROUND_MONITORING_OBSERVATION");
        assertThat(response.dataClassification()).isEqualTo("DIRECT_OBSERVATION");
        assertThat(response.message()).contains("OPENAQ_API_KEY is not configured");
    }

    @Test
    @DisplayName("Parses valid OpenAQ v3 location JSON into GroundStationObservationResponse")
    void shouldParseValidOpenAqJson() {
        String json = """
                {
                  "results": [
                    {
                      "id": 8118,
                      "name": "US Diplomatic Post: New Delhi",
                      "provider": { "name": "AirNow" },
                      "coordinates": {
                        "latitude": 28.6358,
                        "longitude": 77.2245
                      },
                      "distance": 4200.0,
                      "sensors": [
                        {
                          "id": 101,
                          "parameter": { "name": "pm25", "units": "µg/m³" },
                          "latest": {
                            "datetime": "2026-11-01T10:00:00Z",
                            "value": 68.4
                          }
                        }
                      ]
                    }
                  ]
                }
                """;

        GroundStationObservationResponse response = client.parseOpenAqStations(json);

        assertThat(response).isNotNull();
        assertThat(response.status()).isEqualTo("ACTIVE");
        assertThat(response.stations()).hasSize(1);

        GroundStationObservationResponse.StationObservation station = response.stations().get(0);
        assertThat(station.stationId()).isEqualTo("8118");
        assertThat(station.stationName()).isEqualTo("US Diplomatic Post: New Delhi");
        assertThat(station.provider()).isEqualTo("AirNow");
        assertThat(station.latitude()).isEqualTo(28.6358);
        assertThat(station.longitude()).isEqualTo(77.2245);
        assertThat(station.distanceKm()).isEqualTo(4.2);
        assertThat(station.pollutant()).isEqualTo("pm25");
        assertThat(station.value()).isEqualTo(68.4);
        assertThat(station.unit()).isEqualTo("µg/m³");
        assertThat(station.isGroundObservation()).isTrue();
    }
}

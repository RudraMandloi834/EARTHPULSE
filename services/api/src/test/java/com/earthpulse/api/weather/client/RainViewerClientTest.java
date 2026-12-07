package com.earthpulse.api.weather.client;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.dto.RadarTimelineResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RainViewerClientTest {

    private RainViewerClient client;
    private WeatherProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new WeatherProperties();
        objectMapper = new ObjectMapper();
        client = new RainViewerClient(properties, objectMapper);
    }

    @Test
    @DisplayName("Parses RainViewer radar timeline into typed response with Cesium tile URL template")
    void shouldParseRainViewerTimeline() {
        String json = """
                {
                  "version": "2.0",
                  "generated": 1793511324,
                  "host": "https://tilecache.rainviewer.com",
                  "radar": {
                    "past": [
                      { "time": 1793506800, "path": "/v2/radar/frame1" },
                      { "time": 1793507400, "path": "/v2/radar/frame2" }
                    ],
                    "nowcast": [
                      { "time": 1793508000, "path": "/v2/radar/nowcast1" }
                    ]
                  }
                }
                """;

        RadarTimelineResponse response = client.parseRadarTimeline(json);

        assertThat(response).isNotNull();
        assertThat(response.status()).isEqualTo("ACTIVE");
        assertThat(response.host()).isEqualTo("https://tilecache.rainviewer.com");
        assertThat(response.pastFrames()).hasSize(2);
        assertThat(response.nowcastFrames()).hasSize(1);
        assertThat(response.latestFrameTime()).isEqualTo(1793507400L);
        assertThat(response.latestFramePath()).isEqualTo("/v2/radar/frame2");
        assertThat(response.tileUrlTemplate()).isEqualTo("https://tilecache.rainviewer.com/v2/radar/frame2/256/{z}/{x}/{y}/2/1_1.png");
        assertThat(response.attribution()).contains("RainViewer");
        assertThat(response.dataType()).isEqualTo("RADAR_REFLECTIVITY_IMAGERY");
    }

    @Test
    @DisplayName("Returns disabled state when rainViewerEnabled is false")
    void shouldReturnDisabledState() {
        properties.setRainViewerEnabled(false);
        RadarTimelineResponse response = client.fetchRadarTimeline();

        assertThat(response.status()).isEqualTo("DISABLED");
        assertThat(response.pastFrames()).isEmpty();
    }
}

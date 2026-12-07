package com.earthpulse.api.weather.client;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.dto.AirQualityResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenMeteoAirQualityClientTest {

    private OpenMeteoAirQualityClient client;
    private WeatherProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new WeatherProperties();
        objectMapper = new ObjectMapper();
        client = new OpenMeteoAirQualityClient(properties, objectMapper);
    }

    @Test
    @DisplayName("Parses valid Open-Meteo air quality JSON with pollutants and AQI")
    void shouldParseValidAirQualityJson() {
        String json = """
                {
                  "latitude": 28.6,
                  "longitude": 77.2,
                  "elevation": 214.0,
                  "timezone": "Asia/Kolkata",
                  "current": {
                    "time": "2026-11-01T10:30",
                    "pm10": 95.0,
                    "pm2_5": 52.3,
                    "carbon_monoxide": 410.0,
                    "nitrogen_dioxide": 24.5,
                    "sulphur_dioxide": 8.2,
                    "ozone": 68.0,
                    "european_aqi": 3,
                    "us_aqi": 142
                  }
                }
                """;

        AirQualityResponse response = client.parseAirQuality(json, 28.6, 77.2);

        assertThat(response).isNotNull();
        assertThat(response.latitude()).isEqualTo(28.6);
        assertThat(response.longitude()).isEqualTo(77.2);
        assertThat(response.dataType()).isEqualTo("ATMOSPHERIC_MODEL_ESTIMATE");
        assertThat(response.dataClassification()).isEqualTo("MODEL_ESTIMATE");
        assertThat(response.disclaimer()).contains("Not a direct ground-monitoring station measurement");

        AirQualityResponse.CurrentAirQuality current = response.current();
        assertThat(current).isNotNull();
        assertThat(current.time()).isEqualTo("2026-11-01T10:30");
        assertThat(current.pm25()).isEqualTo(52.3);
        assertThat(current.pm10()).isEqualTo(95.0);
        assertThat(current.carbonMonoxide()).isEqualTo(410.0);
        assertThat(current.nitrogenDioxide()).isEqualTo(24.5);
        assertThat(current.sulphurDioxide()).isEqualTo(8.2);
        assertThat(current.ozone()).isEqualTo(68.0);
        assertThat(current.europeanAqi()).isEqualTo(3);
        assertThat(current.usAqi()).isEqualTo(142);
        assertThat(current.airQualityCategory()).isEqualTo("Unhealthy for Sensitive Groups");

        assertThat(response.pollutantUnits()).containsEntry("pm25", "µg/m³");
        assertThat(response.pollutantUnits()).containsEntry("usAqi", "USAQI (0-500)");
    }

    @Test
    @DisplayName("Maps US AQI numeric bands to official descriptive categories")
    void shouldMapAqiCategories() {
        assertThat(OpenMeteoAirQualityClient.getAqiCategory(25)).isEqualTo("Good");
        assertThat(OpenMeteoAirQualityClient.getAqiCategory(75)).isEqualTo("Moderate");
        assertThat(OpenMeteoAirQualityClient.getAqiCategory(125)).isEqualTo("Unhealthy for Sensitive Groups");
        assertThat(OpenMeteoAirQualityClient.getAqiCategory(175)).isEqualTo("Unhealthy");
        assertThat(OpenMeteoAirQualityClient.getAqiCategory(250)).isEqualTo("Very Unhealthy");
        assertThat(OpenMeteoAirQualityClient.getAqiCategory(350)).isEqualTo("Hazardous");
    }

    @Test
    @DisplayName("Rejects out-of-range coordinates")
    void shouldRejectInvalidCoordinates() {
        assertThatThrownBy(() -> client.fetchAirQuality(-95.0, 10.0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

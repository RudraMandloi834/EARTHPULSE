package com.earthpulse.api.weather.client;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.dto.WeatherResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenMeteoWeatherClientTest {

    private OpenMeteoWeatherClient client;
    private WeatherProperties properties;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        properties = new WeatherProperties();
        objectMapper = new ObjectMapper();
        client = new OpenMeteoWeatherClient(properties, objectMapper);
    }

    @Test
    @DisplayName("Parses valid Open-Meteo weather JSON into typed WeatherResponse")
    void shouldParseValidWeatherJson() {
        String json = """
                {
                  "latitude": 28.58,
                  "longitude": 77.19,
                  "elevation": 214.0,
                  "timezone": "Asia/Kolkata",
                  "timezone_abbreviation": "IST",
                  "current": {
                    "time": "2026-11-01T11:00",
                    "interval": 900,
                    "temperature_2m": 29.5,
                    "apparent_temperature": 31.2,
                    "relative_humidity_2m": 58,
                    "is_day": 1,
                    "precipitation": 0.0,
                    "cloud_cover": 20,
                    "weather_code": 1,
                    "wind_speed_10m": 12.6,
                    "wind_direction_10m": 140
                  },
                  "hourly": {
                    "time": ["2026-11-01T00:00", "2026-11-01T01:00"],
                    "temperature_2m": [22.4, 21.8],
                    "precipitation_probability": [5, 10],
                    "weather_code": [0, 1]
                  },
                  "daily": {
                    "time": ["2026-11-01", "2026-11-02"],
                    "weather_code": [1, 2],
                    "temperature_2m_max": [31.5, 30.2],
                    "temperature_2m_min": [19.0, 18.5],
                    "precipitation_probability_max": [0, 20],
                    "precipitation_sum": [0.0, 1.2],
                    "sunrise": ["2026-11-01T06:15", "2026-11-02T06:30"],
                    "sunset": ["2026-11-01T17:40", "2026-11-02T18:05"]
                  }
                }
                """;

        WeatherResponse response = client.parseWeather(json, 28.61, 77.21);

        assertThat(response).isNotNull();
        assertThat(response.latitude()).isEqualTo(28.58);
        assertThat(response.longitude()).isEqualTo(77.19);
        assertThat(response.elevationMeters()).isEqualTo(214.0);
        assertThat(response.timezone()).isEqualTo("Asia/Kolkata");
        assertThat(response.timezoneAbbreviation()).isEqualTo("IST");
        assertThat(response.dataType()).isEqualTo("NUMERICAL_WEATHER_PREDICTION");
        assertThat(response.dataClassification()).isEqualTo("MODEL_ESTIMATE");
        assertThat(response.attribution()).contains("Open-Meteo.com");

        WeatherResponse.CurrentWeather current = response.current();
        assertThat(current).isNotNull();
        assertThat(current.time()).isEqualTo("2026-11-01T11:00");
        assertThat(current.temperatureC()).isEqualTo(29.5);
        assertThat(current.apparentTemperatureC()).isEqualTo(31.2);
        assertThat(current.relativeHumidityPercent()).isEqualTo(58);
        assertThat(current.isDay()).isEqualTo(1);
        assertThat(current.precipitationMm()).isEqualTo(0.0);
        assertThat(current.cloudCoverPercent()).isEqualTo(20);
        assertThat(current.weatherCode()).isEqualTo(1);
        assertThat(current.condition()).isEqualTo("Mainly clear");
        assertThat(current.windSpeedKmh()).isEqualTo(12.6);
        assertThat(current.windDirectionDeg()).isEqualTo(140);

        assertThat(response.hourlyForecast()).hasSize(2);
        assertThat(response.hourlyForecast().get(0).temperatureC()).isEqualTo(22.4);
        assertThat(response.hourlyForecast().get(0).precipitationProbability()).isEqualTo(5);
        assertThat(response.hourlyForecast().get(0).condition()).isEqualTo("Clear sky");

        assertThat(response.dailyForecast()).hasSize(2);
        assertThat(response.dailyForecast().get(0).date()).isEqualTo("2026-11-01");
        assertThat(response.dailyForecast().get(0).maxTempC()).isEqualTo(31.5);
        assertThat(response.dailyForecast().get(0).minTempC()).isEqualTo(19.0);
        assertThat(response.dailyForecast().get(0).precipitationProbabilityMax()).isEqualTo(0);
        assertThat(response.dailyForecast().get(0).condition()).isEqualTo("Mainly clear");
        assertThat(response.dailyForecast().get(0).sunrise()).isEqualTo("2026-11-01T06:15");
        assertThat(response.dailyForecast().get(0).sunset()).isEqualTo("2026-11-01T17:40");
        assertThat(response.dailyForecast().get(1).sunrise()).isEqualTo("2026-11-02T06:30");
        assertThat(response.dailyForecast().get(1).sunset()).isEqualTo("2026-11-02T18:05");
    }

    @Test
    @DisplayName("Maps WMO weather codes to descriptive human conditions")
    void shouldMapWmoCodesAccurately() {
        assertThat(OpenMeteoWeatherClient.getWmoConditionDescription(0)).isEqualTo("Clear sky");
        assertThat(OpenMeteoWeatherClient.getWmoConditionDescription(3)).isEqualTo("Overcast");
        assertThat(OpenMeteoWeatherClient.getWmoConditionDescription(63)).isEqualTo("Moderate rain");
        assertThat(OpenMeteoWeatherClient.getWmoConditionDescription(75)).isEqualTo("Heavy snow fall");
        assertThat(OpenMeteoWeatherClient.getWmoConditionDescription(95)).isEqualTo("Thunderstorm");
    }

    @Test
    @DisplayName("Rejects out-of-range coordinates")
    void shouldRejectInvalidCoordinates() {
        assertThatThrownBy(() -> client.fetchWeather(95.0, 10.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Latitude must be between -90 and 90");

        assertThatThrownBy(() -> client.fetchWeather(-20.0, 195.0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Longitude must be between -180 and 180");
    }

    @Test
    @DisplayName("Throws exception on malformed JSON payload")
    void shouldThrowOnMalformedJson() {
        assertThatThrownBy(() -> client.parseWeather("{invalid json", 0, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

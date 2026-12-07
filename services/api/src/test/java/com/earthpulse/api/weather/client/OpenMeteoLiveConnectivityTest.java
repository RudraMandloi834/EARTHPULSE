package com.earthpulse.api.weather.client;

import com.earthpulse.api.weather.WeatherProperties;
import com.earthpulse.api.weather.dto.AirQualityResponse;
import com.earthpulse.api.weather.dto.WeatherResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OpenMeteoLiveConnectivityTest {

    @Test
    @DisplayName("Live verification: Open-Meteo Weather returns real-world atmospheric conditions")
    void shouldFetchLiveWeatherSuccessfully() {
        WeatherProperties properties = new WeatherProperties();
        ObjectMapper objectMapper = new ObjectMapper();
        OpenMeteoWeatherClient client = new OpenMeteoWeatherClient(properties, objectMapper);

        try {
            WeatherResponse response = client.fetchWeather(28.6139, 77.2090);

            assertThat(response).isNotNull();
            assertThat(response.current()).isNotNull();
            assertThat(response.current().temperatureC()).isNotNull();
            assertThat(response.current().condition()).isNotBlank();
            assertThat(response.attribution()).contains("Open-Meteo.com");
        } catch (RuntimeException ex) {
            Assumptions.assumeTrue(false, "Skipping live external test due to network/upstream unavailability: " + ex.getMessage());
        }
    }

    @Test
    @DisplayName("Live verification: Open-Meteo Air Quality returns real-world CAMS model estimates")
    void shouldFetchLiveAirQualitySuccessfully() {
        WeatherProperties properties = new WeatherProperties();
        ObjectMapper objectMapper = new ObjectMapper();
        OpenMeteoAirQualityClient client = new OpenMeteoAirQualityClient(properties, objectMapper);

        try {
            AirQualityResponse response = client.fetchAirQuality(28.6139, 77.2090);

            assertThat(response).isNotNull();
            assertThat(response.current()).isNotNull();
            assertThat(response.current().pm25()).isNotNull();
            assertThat(response.current().airQualityCategory()).isNotBlank();
            assertThat(response.disclaimer()).contains("Not a direct ground-monitoring station measurement");
        } catch (RuntimeException ex) {
            Assumptions.assumeTrue(false, "Skipping live external test due to network/upstream unavailability: " + ex.getMessage());
        }
    }
}

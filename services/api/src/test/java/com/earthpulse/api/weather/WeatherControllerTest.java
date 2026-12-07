package com.earthpulse.api.weather;

import com.earthpulse.api.weather.dto.*;
import com.earthpulse.api.weather.service.WeatherService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class WeatherControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private WeatherService weatherService;

    @Test
    @DisplayName("GET /api/v1/weather/point returns HTTP 200 with structured weather payload")
    void shouldReturnWeather() throws Exception {
        WeatherResponse.CurrentWeather current = new WeatherResponse.CurrentWeather(
                "2026-11-01T11:00",
                28.5,
                30.1,
                55,
                0.0,
                20,
                1,
                "Mainly clear",
                12.5,
                140,
                1
        );

        WeatherResponse mockResponse = new WeatherResponse(
                28.61,
                77.21,
                214.0,
                "Asia/Kolkata",
                "IST",
                current,
                List.of(),
                List.of(),
                "Open-Meteo Global Weather Forecast",
                "Weather data by Open-Meteo.com",
                "https://open-meteo.com/",
                "NUMERICAL_WEATHER_PREDICTION",
                "MODEL_ESTIMATE",
                Instant.now()
        );

        given(weatherService.getWeather(anyDouble(), anyDouble())).willReturn(mockResponse);

        mockMvc.perform(get("/api/v1/weather/point")
                        .param("lat", "28.61")
                        .param("lon", "77.21")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.latitude", is(28.61)))
                .andExpect(jsonPath("$.longitude", is(77.21)))
                .andExpect(jsonPath("$.current.temperatureC", is(28.5)))
                .andExpect(jsonPath("$.current.condition", is("Mainly clear")))
                .andExpect(jsonPath("$.dataType", is("NUMERICAL_WEATHER_PREDICTION")))
                .andExpect(jsonPath("$.dataClassification", is("MODEL_ESTIMATE")));
    }

    @Test
    @DisplayName("GET /api/v1/weather/point rejects invalid latitude with HTTP 400")
    void shouldRejectInvalidLatitude() throws Exception {
        mockMvc.perform(get("/api/v1/weather/point")
                        .param("lat", "95.5")
                        .param("lon", "77.21")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/weather/air-quality returns HTTP 200 with pollutants and model disclaimer")
    void shouldReturnAirQuality() throws Exception {
        AirQualityResponse.CurrentAirQuality current = new AirQualityResponse.CurrentAirQuality(
                "2026-11-01T10:30",
                52.3,
                95.0,
                410.0,
                24.5,
                8.2,
                68.0,
                3,
                142,
                "Unhealthy for Sensitive Groups"
        );

        AirQualityResponse mockResponse = new AirQualityResponse(
                28.61,
                77.21,
                214.0,
                "Asia/Kolkata",
                current,
                Map.of("pm25", "µg/m³"),
                "Open-Meteo Air Quality",
                "Air quality data by Open-Meteo.com",
                "https://open-meteo.com/",
                "ATMOSPHERIC_MODEL_ESTIMATE",
                "MODEL_ESTIMATE",
                "Atmospheric model estimate derived from Copernicus CAMS.",
                Instant.now()
        );

        given(weatherService.getAirQuality(anyDouble(), anyDouble())).willReturn(mockResponse);

        mockMvc.perform(get("/api/v1/weather/air-quality")
                        .param("lat", "28.61")
                        .param("lon", "77.21")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.current.pm25", is(52.3)))
                .andExpect(jsonPath("$.current.usAqi", is(142)))
                .andExpect(jsonPath("$.current.airQualityCategory", is("Unhealthy for Sensitive Groups")))
                .andExpect(jsonPath("$.dataType", is("ATMOSPHERIC_MODEL_ESTIMATE")))
                .andExpect(jsonPath("$.dataClassification", is("MODEL_ESTIMATE")));
    }

    @Test
    @DisplayName("GET /api/v1/weather/ground-stations returns HTTP 200 with ground observations or disabled status")
    void shouldReturnGroundStations() throws Exception {
        GroundStationObservationResponse mockResponse = GroundStationObservationResponse.disabled("OPENAQ_API_KEY is not configured");
        given(weatherService.getGroundStations(anyDouble(), anyDouble(), anyDouble())).willReturn(mockResponse);

        mockMvc.perform(get("/api/v1/weather/ground-stations")
                        .param("lat", "28.61")
                        .param("lon", "77.21")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("DISABLED_NO_API_KEY")))
                .andExpect(jsonPath("$.dataType", is("GROUND_MONITORING_OBSERVATION")));
    }

    @Test
    @DisplayName("GET /api/v1/weather/radar-timeline returns HTTP 200 with radar frames and tile URL template")
    void shouldReturnRadarTimeline() throws Exception {
        RadarTimelineResponse mockResponse = new RadarTimelineResponse(
                "ACTIVE",
                1793511324L,
                "https://tilecache.rainviewer.com",
                1793507400L,
                "/v2/radar/frame2",
                "https://tilecache.rainviewer.com/v2/radar/frame2/256/{z}/{x}/{y}/2/1_1.png",
                List.of(),
                List.of(),
                "RainViewer Weather Radar",
                "Radar imagery provided by RainViewer",
                "https://www.rainviewer.com/api.html",
                "RADAR_REFLECTIVITY_IMAGERY",
                "DIRECT_OBSERVATION",
                Instant.now()
        );

        given(weatherService.getRadarTimeline()).willReturn(mockResponse);

        mockMvc.perform(get("/api/v1/weather/radar-timeline")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.tileUrlTemplate", is("https://tilecache.rainviewer.com/v2/radar/frame2/256/{z}/{x}/{y}/2/1_1.png")))
                .andExpect(jsonPath("$.dataType", is("RADAR_REFLECTIVITY_IMAGERY")));
    }

    @Test
    @DisplayName("GET /api/v1/weather/context returns HTTP 200 with resilient combined environmental intelligence")
    void shouldReturnLocationContext() throws Exception {
        LocationEnvironmentalIntelligenceResponse mockContext = new LocationEnvironmentalIntelligenceResponse(
                28.61,
                77.21,
                null,
                null,
                GroundStationObservationResponse.disabled("Not configured"),
                null,
                Instant.now()
        );

        given(weatherService.getLocationContext(anyDouble(), anyDouble())).willReturn(mockContext);

        mockMvc.perform(get("/api/v1/weather/context")
                        .param("lat", "28.61")
                        .param("lon", "77.21")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latitude", is(28.61)))
                .andExpect(jsonPath("$.longitude", is(77.21)))
                .andExpect(jsonPath("$.groundStations.status", is("DISABLED_NO_API_KEY")))
                .andExpect(jsonPath("$.retrievedAt", notNullValue()));
    }
}

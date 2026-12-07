package com.earthpulse.api.location;

import com.earthpulse.api.location.dto.LocationSearchResultDto;
import com.earthpulse.api.location.dto.LocationSearchResponse;
import com.earthpulse.api.location.service.LocationService;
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

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class LocationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private LocationService locationService;

    @Test
    @DisplayName("GET /api/v1/locations/search returns HTTP 200 with structured geographic search payload")
    void shouldReturnLocationSearchResponse() throws Exception {
        LocationSearchResultDto loc = new LocationSearchResultDto(
                "geo-1275339",
                "Mumbai",
                19.07283,
                72.88261,
                "India",
                "IN",
                "Maharashtra",
                "Mumbai Suburban",
                null,
                null,
                "city",
                "PPLA",
                12691836L,
                8.0,
                "Asia/Kolkata",
                "geocoding"
        );

        LocationSearchResponse mockResponse = new LocationSearchResponse(
                "mumbai",
                1,
                List.of(loc),
                LocationSearchResponse.DEFAULT_ATTRIBUTION,
                LocationSearchResponse.DEFAULT_ATTRIBUTION_URL,
                Instant.now(),
                false
        );

        given(locationService.search(anyString(), anyInt())).willReturn(mockResponse);

        mockMvc.perform(get("/api/v1/locations/search")
                        .param("q", "mumbai")
                        .param("count", "10")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.query", is("mumbai")))
                .andExpect(jsonPath("$.totalCount", is(1)))
                .andExpect(jsonPath("$.results[0].id", is("geo-1275339")))
                .andExpect(jsonPath("$.results[0].name", is("Mumbai")))
                .andExpect(jsonPath("$.results[0].latitude", is(19.07283)))
                .andExpect(jsonPath("$.results[0].longitude", is(72.88261)))
                .andExpect(jsonPath("$.results[0].country", is("India")))
                .andExpect(jsonPath("$.results[0].admin1", is("Maharashtra")))
                .andExpect(jsonPath("$.results[0].population", is(12691836)))
                .andExpect(jsonPath("$.attribution", containsString("Open-Meteo")));
    }

    @Test
    @DisplayName("GET /api/v1/locations/search returns HTTP 400 when query is blank or shorter than 2 chars")
    void shouldRejectTooShortQuery() throws Exception {
        mockMvc.perform(get("/api/v1/locations/search")
                        .param("q", "a")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/locations/search returns HTTP 400 when count exceeds maximum limit of 50")
    void shouldRejectTooLargeCount() throws Exception {
        mockMvc.perform(get("/api/v1/locations/search")
                        .param("q", "tokyo")
                        .param("count", "100")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/locations/labels returns HTTP 200 with list of hierarchical labels")
    void shouldReturnHierarchicalLabels() throws Exception {
        LocationSearchResultDto loc = new LocationSearchResultDto(
                "geo-country-in", "India", 20.5937, 78.9629, "India", "IN",
                null, null, null, null, "country", "PCLI", 1428000000L,
                null, null, "curated"
        );

        given(locationService.getHierarchicalLabels(anyString(), org.mockito.ArgumentMatchers.nullable(Double.class),
                org.mockito.ArgumentMatchers.nullable(Double.class), org.mockito.ArgumentMatchers.nullable(Double.class),
                org.mockito.ArgumentMatchers.nullable(Double.class), anyInt()))
                .willReturn(List.of(loc));

        mockMvc.perform(get("/api/v1/locations/labels")
                        .param("level", "A")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].name", is("India")))
                .andExpect(jsonPath("$[0].type", is("country")));
    }

    @Test
    @DisplayName("GET /api/v1/locations/labels returns HTTP 400 when limit exceeds 100")
    void shouldRejectTooLargeLabelsLimit() throws Exception {
        mockMvc.perform(get("/api/v1/locations/labels")
                        .param("limit", "150")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }
}

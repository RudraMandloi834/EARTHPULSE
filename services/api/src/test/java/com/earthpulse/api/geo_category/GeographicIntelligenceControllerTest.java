package com.earthpulse.api.geo_category;

import com.earthpulse.api.geo_category.dto.*;
import com.earthpulse.api.geo_category.service.GeographicIntelligenceService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "earthpulse.cors.allowed-origins=https://earthpulse.vercel.app,http://localhost:3000",
        "earthpulse.admin.api-key=test-admin-key-12345"
})
@AutoConfigureMockMvc
class GeographicIntelligenceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private GeographicIntelligenceService service;

    @Test
    @DisplayName("GET /api/v1/geographic-intelligence/coverage returns global coverage")
    void shouldReturnGlobalCoverage() throws Exception {
        GeographicCoverageDto dto = new GeographicCoverageDto(
                "GLOBAL",
                "GLOBAL",
                "Global Coverage",
                180L,
                180L,
                3L,
                10L,
                2L,
                Map.of("POLITICS_GOVERNMENT", 80L),
                Instant.now(),
                0.95,
                "FRESH",
                "Volume does not equal incident risk."
        );

        given(service.getGlobalCoverage()).willReturn(dto);

        mockMvc.perform(get("/api/v1/geographic-intelligence/coverage")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.level").value("GLOBAL"))
                .andExpect(jsonPath("$.totalProcessedArticles").value(180))
                .andExpect(jsonPath("$.distinctIndependentPublishers").value(3))
                .andExpect(jsonPath("$.dataFreshness").value("FRESH"));
    }

    @Test
    @DisplayName("GET /api/v1/geographic-intelligence/coverage/countries returns country summaries")
    void shouldReturnCountryCoverageList() throws Exception {
        CountryCoverageDto c = new CountryCoverageDto(
                "IN",
                "India",
                20.59,
                78.96,
                150L,
                2L,
                8L,
                1L,
                Map.of("POLITICS_GOVERNMENT", 70L),
                Instant.now(),
                "FRESH"
        );

        given(service.getCountryCoverage()).willReturn(List.of(c));

        mockMvc.perform(get("/api/v1/geographic-intelligence/coverage/countries")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].countryCode").value("IN"))
                .andExpect(jsonPath("$[0].countryName").value("India"))
                .andExpect(jsonPath("$[0].totalArticles").value(150));
    }

    @Test
    @DisplayName("GET /api/v1/geographic-intelligence/categories returns all 14 categories")
    void shouldReturnCategories() throws Exception {
        CategoryInfoDetailDto cat = new CategoryInfoDetailDto(
                "POLITICS_GOVERNMENT",
                "Politics & Government",
                List.of("prime minister"),
                List.of("politics"),
                80L
        );

        given(service.getCategories()).willReturn(List.of(cat));

        mockMvc.perform(get("/api/v1/geographic-intelligence/categories")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].categoryId").value("POLITICS_GOVERNMENT"))
                .andExpect(jsonPath("$[0].displayName").value("Politics & Government"));
    }

    @Test
    @DisplayName("GET /api/v1/geographic-intelligence/categories/{id}/coverage returns category coverage")
    void shouldReturnCategoryCoverage() throws Exception {
        CategoryCoverageDto cat = new CategoryCoverageDto(
                "DISASTERS_ACCIDENTS",
                "Disasters & Accidents",
                40L,
                30L,
                10L,
                0.90,
                Map.of("IN", 25L),
                Map.of("Odisha", 15L),
                List.of("cyclone", "flood"),
                5L,
                Instant.now()
        );

        given(service.getCategoryCoverage("DISASTERS_ACCIDENTS")).willReturn(Optional.of(cat));

        mockMvc.perform(get("/api/v1/geographic-intelligence/categories/DISASTERS_ACCIDENTS/coverage")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value("DISASTERS_ACCIDENTS"))
                .andExpect(jsonPath("$.primaryArticlesCount").value(30))
                .andExpect(jsonPath("$.secondaryArticlesCount").value(10))
                .andExpect(jsonPath("$.totalArticles").value(40));
    }

    @Test
    @DisplayName("GET /api/v1/geographic-intelligence/regions/{regionId}/intelligence returns regional dossier")
    void shouldReturnRegionalIntelligence() throws Exception {
        RegionalIntelligenceDto dto = new RegionalIntelligenceDto(
                "IN",
                "COUNTRY",
                "India",
                "IN",
                20.59,
                78.96,
                150L,
                3L,
                8L,
                2L,
                Map.of("POLITICS_GOVERNMENT", 80L),
                Map.of("STRONG", 4L),
                Collections.emptyList(),
                List.of("thehindu.com"),
                Instant.now(),
                "FRESH",
                "Coverage density notice"
        );

        given(service.getRegionalIntelligence("IN")).willReturn(Optional.of(dto));

        mockMvc.perform(get("/api/v1/geographic-intelligence/regions/IN/intelligence")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.regionId").value("IN"))
                .andExpect(jsonPath("$.regionType").value("COUNTRY"))
                .andExpect(jsonPath("$.name").value("India"))
                .andExpect(jsonPath("$.totalArticles").value(150));
    }

    @Test
    @DisplayName("GET /api/v1/geographic-intelligence/events/nearby discovers spatial events")
    void shouldReturnNearbyEvents() throws Exception {
        RegionalEventDto ev = new RegionalEventDto(
                "evt-101",
                "Cyclone Approaches Coast",
                "DISASTER",
                "CRITICAL",
                20.29,
                85.82,
                "IN",
                "Odisha",
                "Bhubaneswar",
                false,
                List.of("IN"),
                "STRONG",
                true,
                Instant.now()
        );

        given(service.getNearbyEvents(eq(20.29), eq(85.82), anyDouble(), anyInt()))
                .willReturn(List.of(ev));

        mockMvc.perform(get("/api/v1/geographic-intelligence/events/nearby")
                        .param("lat", "20.29")
                        .param("lon", "85.82")
                        .param("radiusKm", "50")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].eventId").value("evt-101"))
                .andExpect(jsonPath("$[0].isBreaking").value(true));
    }

    @Test
    @DisplayName("GET /api/v1/geographic-intelligence/trends returns time-series points")
    void shouldReturnTrends() throws Exception {
        GeographicTrendResponseDto trend = new GeographicTrendResponseDto(
                "IN",
                "ALL",
                "7d",
                Instant.now().minusSeconds(86400 * 7),
                Instant.now(),
                List.of(new CategoryTrendPointDto("2026-11-10", 15L, 2L, 1L)),
                15L,
                2L,
                Instant.now()
        );

        given(service.getTrends(any(), any(), any(), any(), any(), any(), any()))
                .willReturn(trend);

        mockMvc.perform(get("/api/v1/geographic-intelligence/trends")
                        .param("regionId", "IN")
                        .param("timeRange", "7d")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.regionId").value("IN"))
                .andExpect(jsonPath("$.timeRange").value("7d"))
                .andExpect(jsonPath("$.dataPoints", hasSize(1)));
    }

    @Test
    @DisplayName("GET geographic-intelligence endpoints reflect allowed CORS origin")
    void shouldReflectAllowedCorsOrigin() throws Exception {
        mockMvc.perform(get("/api/v1/geographic-intelligence/coverage")
                        .header("Origin", "https://earthpulse.vercel.app")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://earthpulse.vercel.app"));
    }

    @Test
    @DisplayName("GET geographic-intelligence endpoints reject disallowed CORS origin")
    void shouldRejectDisallowedCorsOrigin() throws Exception {
        mockMvc.perform(get("/api/v1/geographic-intelligence/coverage")
                        .header("Origin", "https://evil.example.com")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}

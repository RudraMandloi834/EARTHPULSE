package com.earthpulse.api.discovery.controller;

import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.discovery.dto.PersonalizedFeedResponse;
import com.earthpulse.api.discovery.dto.RelevanceReasonDto;
import com.earthpulse.api.discovery.service.PersonalizedDiscoveryService;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class PersonalizedNewsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private PersonalizedDiscoveryService discoveryService;

    private PersonalizedFeedResponse sampleResponse() {
        PersonalizedArticleDto item = new PersonalizedArticleDto(
                "art-13n-1",
                "India green hydrogen grid project expands across Tamil Nadu",
                "Clean energy infrastructure development",
                "https://thehindu.com/business/hydrogen-grid",
                "thehindu.com",
                "The Hindu",
                "database",
                Instant.now(),
                "en",
                "ENERGY_INFRASTRUCTURE",
                "Energy & Infrastructure",
                "India",
                "IN",
                "Tamil Nadu",
                "Chennai",
                13.0827,
                80.2707,
                "LOCAL",
                3,
                "MODERATE",
                82.0,
                "NORMAL",
                false,
                "cl-1",
                "Tamil Nadu Energy Expansion",
                "EMERGING",
                45.0,
                null,
                1,
                List.of("thehindu.com"),
                0.72,
                0.15,
                0.87,
                List.of("ECONOMY"),
                List.of("ENERGY_INFRASTRUCTURE"),
                List.of("IN", "Tamil Nadu"),
                List.of(
                        new RelevanceReasonDto(
                                "CATEGORY_MATCH",
                                "Matches your preferred category: Energy & Infrastructure",
                                "Categorized under Energy & Infrastructure.",
                                RelevanceReasonDto.TYPE_PERSONALIZATION
                        ),
                        new RelevanceReasonDto(
                                "MULTI_SOURCE_CORROBORATION",
                                "Covered by 3 independent publishers",
                                "Verified cross-outlet reporting (MODERATE).",
                                RelevanceReasonDto.TYPE_FACTUAL_INTELLIGENCE
                        )
                )
        );

        return new PersonalizedFeedResponse(
                "OK",
                "top_stories",
                "ranked",
                "7d",
                true,
                false,
                0,
                20,
                1,
                1,
                true,
                true,
                0,
                List.of(item),
                Map.of("personalizationEnabled", true, "interestCount", 1),
                Collections.emptyList(),
                PersonalizedFeedResponse.DEFAULT_INTEGRITY_NOTICE,
                Instant.now()
        );
    }

    @Test
    @DisplayName("GET /api/v1/news/personalized returns OK with no-store header and personalized explanation payload")
    void shouldGetPersonalizedNews() throws Exception {
        given(discoveryService.discoverFeed(any(PersonalizedDiscoveryRequest.class))).willReturn(sampleResponse());

        mockMvc.perform(get("/api/v1/news/personalized")
                        .param("interests", "ECONOMY")
                        .param("categories", "ENERGY_INFRASTRUCTURE")
                        .param("countries", "IN")
                        .param("sortBy", "ranked")
                        .param("page", "0")
                        .param("size", "20")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.status", is("OK")))
                .andExpect(jsonPath("$.personalizationApplied", is(true)))
                .andExpect(jsonPath("$.items[0].id", is("art-13n-1")))
                .andExpect(jsonPath("$.items[0].corroborationCount", is(3)))
                .andExpect(jsonPath("$.items[0].relevanceReasons[0].code", is("CATEGORY_MATCH")))
                .andExpect(jsonPath("$.factualIntegrityNotice", containsString("unaltered")));
    }

    @Test
    @DisplayName("POST /api/v1/news/personalized supports JSON request body with strict validation")
    void shouldPostPersonalizedNews() throws Exception {
        given(discoveryService.discoverFeed(any(PersonalizedDiscoveryRequest.class))).willReturn(sampleResponse());

        PersonalizedDiscoveryRequest body = new PersonalizedDiscoveryRequest(
                List.of("ECONOMY"),
                List.of("ENERGY_INFRASTRUCTURE"),
                List.of("IN"),
                List.of("Tamil Nadu"),
                List.of("Chennai"),
                null, null, null, null, null,
                "7d", "MODERATE", false, null, "ranked", "top_stories",
                true, true, null, null, 0, 20
        );

        mockMvc.perform(post("/api/v1/news/personalized")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.status", is("OK")))
                .andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    @DisplayName("Rejects out-of-range pagination and invalid country filters with HTTP 400")
    void shouldRejectInvalidParameters() throws Exception {
        mockMvc.perform(get("/api/v1/news/personalized")
                        .param("size", "250")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());

        PersonalizedFeedResponse invalidFilter = new PersonalizedFeedResponse(
                "INVALID_FILTER", "top_stories", "ranked", "7d", false, false,
                0, 20, 0, 0, true, true, 0, Collections.emptyList(),
                Collections.emptyMap(), List.of("Unrecognized country filter"),
                PersonalizedFeedResponse.DEFAULT_INTEGRITY_NOTICE, Instant.now()
        );
        given(discoveryService.discoverFeed(any())).willReturn(invalidFilter);

        mockMvc.perform(get("/api/v1/news/personalized")
                        .param("country", "ZZZ")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is("INVALID_FILTER")));
    }
}

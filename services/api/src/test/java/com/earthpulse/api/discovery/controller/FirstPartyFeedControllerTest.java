package com.earthpulse.api.discovery.controller;

import com.earthpulse.api.discovery.dto.FirstPartyCollectionStatusDto;
import com.earthpulse.api.discovery.dto.FirstPartyFeedResponse;
import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.discovery.dto.RelevanceReasonDto;
import com.earthpulse.api.discovery.service.FirstPartyFeedService;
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
class FirstPartyFeedControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private FirstPartyFeedService feedService;

    private FirstPartyCollectionStatusDto sampleStatus() {
        Instant now = Instant.now();
        return new FirstPartyCollectionStatusDto(
                21L, 2L, 5L, 12L, 186L, 186L, 0L, 0L,
                now.minusSeconds(300), now.minusSeconds(240), now.minusSeconds(600),
                "FRESH", "COMPLETED", null, false, false,
                "2 policy-verified (ALLOWED) publishers actively polled out of 21 registered sources."
        );
    }

    private FirstPartyFeedResponse sampleFeedResponse(boolean personalized, String mode) {
        Instant now = Instant.now();
        PersonalizedArticleDto item = new PersonalizedArticleDto(
                "art-13o-1",
                "India green hydrogen grid expands across Tamil Nadu",
                "First-party processed article from EARTHPULSE pipeline",
                "https://thehindu.com/business/hydrogen",
                "thehindu.com",
                "The Hindu",
                "earthpulse-rss",
                now.minusSeconds(600),
                "EXACT",
                now.minusSeconds(400),
                "The Hindu Business RSS",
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
                84.0,
                "NORMAL",
                false,
                "cl-1",
                "Tamil Nadu Energy Expansion",
                "EMERGING",
                45.0,
                null,
                1,
                List.of("thehindu.com"),
                0.75,
                personalized ? 0.14 : 0.0,
                personalized ? 0.89 : 0.75,
                personalized ? List.of("ENERGY") : List.of(),
                personalized ? List.of("ENERGY_INFRASTRUCTURE") : List.of(),
                personalized ? List.of("IN", "Tamil Nadu") : List.of(),
                personalized
                        ? List.of(new RelevanceReasonDto(
                                "CATEGORY_MATCH",
                                "Matches your preferred category: Energy & Infrastructure",
                                "Categorized under Energy & Infrastructure.",
                                RelevanceReasonDto.TYPE_PERSONALIZATION
                        ))
                        : List.of()
        );

        return new FirstPartyFeedResponse(
                "OK",
                FirstPartyFeedResponse.ATTRIBUTION_FIRST_PARTY,
                mode,
                "latest".equals(mode) ? "latest" : "ranked",
                "30d",
                personalized,
                "latest".equals(mode),
                0,
                20,
                1,
                1,
                true,
                true,
                0,
                List.of(item),
                sampleStatus(),
                Collections.emptyList(),
                FirstPartyFeedResponse.ATTRIBUTION_FIRST_PARTY + " notice",
                now
        );
    }

    @Test
    @DisplayName("GET /api/v1/news/feed returns unified first-party Global News feed with no-store header")
    void shouldGetUnifiedFirstPartyFeed() throws Exception {
        given(feedService.getFeed(any(PersonalizedDiscoveryRequest.class)))
                .willReturn(sampleFeedResponse(false, "top_stories"));

        mockMvc.perform(get("/api/v1/news/feed")
                        .param("country", "IN")
                        .param("category", "ENERGY_INFRASTRUCTURE")
                        .param("timeRange", "30d")
                        .param("mode", "top_stories"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.sourceAttribution").value(FirstPartyFeedResponse.ATTRIBUTION_FIRST_PARTY))
                .andExpect(jsonPath("$.personalizationApplied").value(false))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].provider").value("earthpulse-rss"))
                .andExpect(jsonPath("$.items[0].sourceName").value("The Hindu Business RSS"))
                .andExpect(jsonPath("$.items[0].publishedAtConfidence").value("EXACT"))
                .andExpect(jsonPath("$.collectionStatus.totalProcessedArticles").value(186))
                .andExpect(jsonPath("$.collectionStatus.dataFreshness").value("FRESH"));
    }

    @Test
    @DisplayName("POST /api/v1/news/feed applies personalized discovery preferences")
    void shouldPostPersonalizedFirstPartyFeed() throws Exception {
        given(feedService.getFeed(any(PersonalizedDiscoveryRequest.class)))
                .willReturn(sampleFeedResponse(true, "top_stories"));

        Map<String, Object> body = Map.of(
                "categories", List.of("ENERGY_INFRASTRUCTURE"),
                "countries", List.of("IN"),
                "personalized", true,
                "timeRange", "30d",
                "mode", "top_stories"
        );

        mockMvc.perform(post("/api/v1/news/feed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.personalizationApplied").value(true))
                .andExpect(jsonPath("$.items[0].relevanceReasons", hasSize(1)))
                .andExpect(jsonPath("$.items[0].matchedCategories[0]").value("ENERGY_INFRASTRUCTURE"));
    }

    @Test
    @DisplayName("GET /api/v1/news/feed/status returns truthful pipeline telemetry")
    void shouldGetFirstPartyFeedStatus() throws Exception {
        given(feedService.getCollectionStatus()).willReturn(sampleStatus());

        mockMvc.perform(get("/api/v1/news/feed/status"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.allowedPublishersCount").value(2))
                .andExpect(jsonPath("$.activePublishersCount").value(21))
                .andExpect(jsonPath("$.totalCollectedArticles").value(186))
                .andExpect(jsonPath("$.totalProcessedArticles").value(186))
                .andExpect(jsonPath("$.dataFreshness").value("FRESH"))
                .andExpect(jsonPath("$.lastCollectionStatus").value("COMPLETED"));
    }

    @Test
    @DisplayName("GET /api/v1/news/feed/location returns hierarchical first-party location intelligence")
    void shouldGetFirstPartyLocationFeed() throws Exception {
        given(feedService.getLocationFeed(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(Boolean.class), any(Integer.class), any(Integer.class)
        )).willReturn(sampleFeedResponse(false, "geographic"));

        mockMvc.perform(get("/api/v1/news/feed/location")
                        .param("city", "Chennai")
                        .param("region", "Tamil Nadu")
                        .param("country", "India")
                        .param("countryCode", "IN")
                        .param("timespan", "48h")
                        .param("lat", "13.0827")
                        .param("lon", "80.2707"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.status").value("OK"))
                .andExpect(jsonPath("$.mode").value("geographic"))
                .andExpect(jsonPath("$.sourceAttribution").value(FirstPartyFeedResponse.ATTRIBUTION_FIRST_PARTY))
                .andExpect(jsonPath("$.items[0].geographicScope").value("LOCAL"))
                .andExpect(jsonPath("$.items[0].provider").value("earthpulse-rss"))
                .andExpect(jsonPath("$.items[0].publisherName").value("The Hindu"));
    }

    @Test
    @DisplayName("GET /api/v1/news/feed/location rejects blank location with HTTP 400 INVALID_FILTER")
    void shouldRejectBlankLocationWithBadRequest() throws Exception {
        Instant now = Instant.now();
        FirstPartyFeedResponse invalid = new FirstPartyFeedResponse(
                "INVALID_FILTER", FirstPartyFeedResponse.ATTRIBUTION_FIRST_PARTY, "geographic", "ranked", "48h",
                false, false, 0, 30, 0, 0, true, true, 0, Collections.emptyList(), sampleStatus(),
                List.of("Selected location name cannot be blank."), "notice", now
        );
        given(feedService.getLocationFeed(
                any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(Boolean.class), any(Integer.class), any(Integer.class)
        )).willReturn(invalid);

        mockMvc.perform(get("/api/v1/news/feed/location").param("city", "  "))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.status").value("INVALID_FILTER"));
    }
}

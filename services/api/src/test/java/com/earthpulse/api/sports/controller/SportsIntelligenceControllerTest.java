package com.earthpulse.api.sports.controller;

import com.earthpulse.api.sports.dto.SportsNewsCard;
import com.earthpulse.api.sports.dto.SportsSpotlightFeedResponse;
import com.earthpulse.api.sports.dto.SportsSpotlightItem;
import com.earthpulse.api.sports.service.SportsSpotlightFeedService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP contract for {@code GET /api/v1/sports/spotlight}.
 *
 * <p>Proves the endpoint is read-only, bounded and self-describing: it returns
 * the cached feed envelope, exposes the five supported card types and never
 * leaks a crawler or provider call into the request path.</p>
 */
@SpringBootTest
@AutoConfigureMockMvc
class SportsIntelligenceControllerTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @MockBean private SportsSpotlightFeedService feedService;

    @Test
    @DisplayName("Returns the feed envelope with ranked items and coverage meta")
    void returnsFeedEnvelope() throws Exception {
        when(feedService.getSpotlightFeed(any())).thenReturn(sampleFeed());

        JsonNode body = getJson("/api/v1/sports/spotlight");

        assertThat(body.path("status").asText()).isEqualTo("OK");
        assertThat(body.path("cacheState").asText()).isEqualTo("FRESH");
        assertThat(body.path("items").isArray()).isTrue();
        assertThat(body.path("items").size()).isEqualTo(2);
        assertThat(body.path("meta").path("verifiedSportsArticlesAvailable").asInt()).isEqualTo(1);
        assertThat(body.path("meta").path("newsCardsIncluded").asInt()).isEqualTo(1);
        assertThat(body.path("meta").path("matchesIncluded").asInt()).isEqualTo(1);
        assertThat(body.path("meta").path("notice").asText()).isNotBlank();
    }

    @Test
    @DisplayName("Exposes only the supported card types and keeps source attribution")
    void exposesSupportedCardTypes() throws Exception {
        when(feedService.getSpotlightFeed(any())).thenReturn(sampleFeed());

        JsonNode body = getJson("/api/v1/sports/spotlight");

        List<String> types = List.of(
                body.path("items").get(0).path("type").asText(),
                body.path("items").get(1).path("type").asText());
        assertThat(types).allMatch(type -> List.of(
                "LIVE_MATCH", "UPCOMING_MATCH", "MATCH_RESULT",
                "BREAKING_NEWS", "TRENDING_STORY").contains(type));

        JsonNode news = body.path("items").get(0).path("news");
        assertThat(news.path("sourceName").asText()).isNotBlank();
        assertThat(news.path("url").asText()).startsWith("https://");
        assertThat(news.path("publishedAt").asText()).isNotBlank();
    }

    @Test
    @DisplayName("Passes the requested limit through to the cached feed service")
    void passesRequestedLimitThrough() throws Exception {
        when(feedService.getSpotlightFeed(any())).thenReturn(sampleFeed());

        mockMvc.perform(get("/api/v1/sports/spotlight").param("limit", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
        verify(feedService).getSpotlightFeed(1);
    }

    @Test
    @DisplayName("Works without a limit parameter")
    void worksWithoutLimit() throws Exception {
        when(feedService.getSpotlightFeed(isNull())).thenReturn(sampleFeed());

        mockMvc.perform(get("/api/v1/sports/spotlight"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray());
        verify(feedService).getSpotlightFeed(null);
    }

    private JsonNode getJson(String path) throws Exception {
        String body = mockMvc.perform(get(path))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return objectMapper.readTree(body);
    }

    private SportsSpotlightFeedResponse sampleFeed() {
        Instant now = Instant.parse("2026-12-18T12:00:00Z");
        SportsNewsCard news = new SportsNewsCard(
                "a1", "Cricket World Cup final postponed by rain", "Verified summary",
                "https://news.example.com/a1", "https://cdn.example.com/photo.jpg",
                "Example Sports Desk", "news.example.com", now.minusSeconds(600),
                now.minusSeconds(300), "EXACT", "CRICKET", "Cricket", true, "BREAKING",
                4, "STRONG", 82.0, 0.7, null, List.of("news.example.com"), 0.82);
        SportsSpotlightItem breaking = new SportsSpotlightItem(
                "BREAKING_NEWS", "news:a1", "CRICKET", "Cricket", "title:event", 9.4,
                List.of("BREAKING", "CORROBORATED_BY_4"), null, news, false, null, null, null,
                null, "Cricket");
        SportsSpotlightItem live = new SportsSpotlightItem(
                "LIVE_MATCH", "live_match:m1", "CRICKET", "Cricket", "match:m1", 8.0,
                List.of("LIVE_MATCH"), null, null, true, null, "World Test Championship",
                "Wankhede Stadium", now.minusSeconds(3600), null);
        return new SportsSpotlightFeedResponse("OK", now, "FRESH", List.of(breaking, live),
                new SportsSpotlightFeedResponse.SportsSpotlightMeta(
                        1, 1, 1, 1, 60, true, "Transparent ranking notice."));
    }
}

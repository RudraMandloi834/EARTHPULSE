package com.earthpulse.api.news;

import com.earthpulse.api.news.dto.LocationNewsResponse;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import com.earthpulse.api.news.service.NewsService;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class NewsControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private NewsService newsService;

    @Test
    @DisplayName("GET /api/v1/news returns HTTP 200 with standardized news intelligence payload")
    void shouldReturnNewsResponse() throws Exception {
        NewsArticleDto article = new NewsArticleDto(
                "news-abc12345",
                "Severe cyclone Remal approaches Bay of Bengal coastline",
                "https://example.com/cyclone-remal",
                null,
                "example.com",
                "20261101T080000Z",
                Instant.now(),
                "https://example.com/cyclone.jpg",
                "English",
                "India",
                "DISASTER",
                null,
                null,
                null
        );

        NewsResponse mockResponse = new NewsResponse(
                "OK",
                "india",
                "DISASTER",
                "cyclone",
                1,
                List.of(article),
                NewsResponse.DEFAULT_ATTRIBUTION,
                NewsResponse.DEFAULT_ATTRIBUTION_URL,
                Instant.now(),
                false
        );

        given(newsService.getNews(anyString(), anyString(), anyString(), anyString(), anyInt()))
                .willReturn(mockResponse);

        mockMvc.perform(get("/api/v1/news")
                        .param("region", "india")
                        .param("topic", "DISASTER")
                        .param("q", "cyclone")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("OK")))
                .andExpect(jsonPath("$.region", is("india")))
                .andExpect(jsonPath("$.topic", is("DISASTER")))
                .andExpect(jsonPath("$.totalCount", is(1)))
                .andExpect(jsonPath("$.articles[0].id", is("news-abc12345")))
                .andExpect(jsonPath("$.articles[0].title", containsString("cyclone Remal")))
                .andExpect(jsonPath("$.articles[0].domain", is("example.com")))
                .andExpect(jsonPath("$.attribution", containsString("GDELT Project")))
                .andExpect(jsonPath("$.retrievedAt", notNullValue()));
    }

    @Test
    @DisplayName("GET /api/v1/news returns HTTP 400 when limit exceeds maximum threshold")
    void shouldRejectInvalidLimit() throws Exception {
        mockMvc.perform(get("/api/v1/news")
                        .param("limit", "500")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/news/location returns HTTP 200 with location-aware intelligence")
    void shouldReturnLocationNewsResponse() throws Exception {
        NewsArticleDto article = new NewsArticleDto(
                "news-loc-1",
                "Bengaluru traffic police roll out smart signals",
                "https://example.com/blr-traffic",
                null,
                "example.com",
                "20261101T090000Z",
                Instant.now(),
                null,
                "English",
                "India",
                "LOCATION",
                12.97,
                77.59,
                "Bengaluru",
                null,
                "LOCAL",
                "Local Coverage: Headline directly centers on civic affairs in Bengaluru."
        );

        LocationNewsResponse mockLocationResponse = new LocationNewsResponse(
                "OK",
                "Bengaluru",
                "Karnataka",
                "India",
                "48h",
                1,
                List.of(article),
                LocationNewsResponse.DEFAULT_ATTRIBUTION,
                LocationNewsResponse.DEFAULT_ATTRIBUTION_URL,
                Instant.now(),
                false
        );

        given(newsService.getLocationNews(
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()
        )).willReturn(mockLocationResponse);

        mockMvc.perform(get("/api/v1/news/location")
                        .param("city", "Bengaluru")
                        .param("region", "Karnataka")
                        .param("country", "India")
                        .param("timespan", "48h")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("OK")))
                .andExpect(jsonPath("$.selectedCity", is("Bengaluru")))
                .andExpect(jsonPath("$.selectedRegion", is("Karnataka")))
                .andExpect(jsonPath("$.selectedCountry", is("India")))
                .andExpect(jsonPath("$.timespan", is("48h")))
                .andExpect(jsonPath("$.totalCount", is(1)))
                .andExpect(jsonPath("$.articles[0].id", is("news-loc-1")))
                .andExpect(jsonPath("$.articles[0].relevanceLevel", is("LOCAL")))
                .andExpect(jsonPath("$.articles[0].relevanceExplanation", containsString("Local Coverage")));
    }

    @Test
    @DisplayName("GET /api/v1/news/location rejects blank city with HTTP 400")
    void shouldRejectBlankCityParameter() throws Exception {
        mockMvc.perform(get("/api/v1/news/location")
                        .param("city", "   ")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("GET /api/v1/news with country, topic, and sort mode returns filtered news response")
    void shouldReturnCountryAndTopicFilteredNews() throws Exception {
        NewsArticleDto article = new NewsArticleDto(
                "news-us-ai",
                "US tech coalition launches AI compute initiative",
                "https://example.com/ai-compute",
                null,
                "example.com",
                "20261102T100000Z",
                Instant.now(),
                null,
                "English",
                "US",
                "TECH",
                null,
                null,
                null,
                null,
                null,
                null,
                0.85,
                2
        );

        NewsResponse mockResponse = new NewsResponse(
                "OK",
                "global",
                "TECH",
                null,
                1,
                List.of(article),
                NewsResponse.DEFAULT_ATTRIBUTION,
                NewsResponse.DEFAULT_ATTRIBUTION_URL,
                Instant.now(),
                false,
                "US",
                "ranked"
        );

        given(newsService.getNews(eq("US"), eq("global"), eq("TECH"), isNull(), eq("48h"), eq("ranked"), eq(30)))
                .willReturn(mockResponse);

        mockMvc.perform(get("/api/v1/news")
                        .param("country", "US")
                        .param("topic", "TECH")
                        .param("timespan", "48h")
                        .param("sortBy", "ranked")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("OK")))
                .andExpect(jsonPath("$.country", is("US")))
                .andExpect(jsonPath("$.topic", is("TECH")))
                .andExpect(jsonPath("$.articles[0].id", is("news-us-ai")))
                .andExpect(jsonPath("$.articles[0].corroborationCount", is(2)));
    }

    @Test
    @DisplayName("GET /api/v1/news rejects invalid country filter with HTTP 400")
    void shouldRejectInvalidCountryFilter() throws Exception {
        mockMvc.perform(get("/api/v1/news")
                        .param("country", "INVALID_XYZ")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status", is("INVALID_FILTER")));
    }

    @Test
    @DisplayName("GET /api/v1/news/countries returns supported country registry list")
    void shouldReturnSupportedCountries() throws Exception {
        mockMvc.perform(get("/api/v1/news/countries")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", notNullValue()))
                .andExpect(jsonPath("$[0].code", notNullValue()))
                .andExpect(jsonPath("$[0].name", notNullValue()));
    }

    @Test
    @DisplayName("GET /api/v1/news passes interests and personalized query parameters to news service")
    void shouldAcceptInterestsAndPersonalizedQueryParams() throws Exception {
        NewsArticleDto article = new NewsArticleDto(
                "news-ai-pers",
                "Advanced AI hardware announced by technology coalition",
                "https://example.com/ai",
                null,
                "tech.com",
                "20261102T100000Z",
                Instant.now(),
                null,
                "English",
                "US",
                "ALL",
                null,
                null,
                null,
                null,
                null,
                null,
                0.92,
                1
        );

        NewsResponse mockResponse = new NewsResponse(
                "OK",
                "global",
                "ALL",
                null,
                1,
                List.of(article),
                NewsResponse.DEFAULT_ATTRIBUTION,
                NewsResponse.DEFAULT_ATTRIBUTION_URL,
                Instant.now(),
                false,
                null,
                "ranked"
        );

        given(newsService.getNews(isNull(), eq("global"), eq("ALL"), isNull(), eq("24h"), eq("TECH,FINANCE"), eq(true), eq("ranked"), eq(30)))
                .willReturn(mockResponse);

        mockMvc.perform(get("/api/v1/news")
                        .param("interests", "TECH,FINANCE")
                        .param("personalized", "true")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("OK")))
                .andExpect(jsonPath("$.articles[0].id", is("news-ai-pers")));
    }
}

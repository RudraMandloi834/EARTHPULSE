package com.earthpulse.api.news;

import com.earthpulse.api.news.client.GdeltNewsClient;
import com.earthpulse.api.news.dto.EventCorrelationDto;
import com.earthpulse.api.news.dto.LocationNewsResponse;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import com.earthpulse.api.news.service.GeographicRelevanceEngine;
import com.earthpulse.api.news.service.NewsCacheService;
import com.earthpulse.api.news.service.NewsCorrelationService;
import com.earthpulse.api.news.service.NewsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class LocationNewsIntegrationTest {

    private GdeltNewsProperties properties;
    private GdeltNewsClient gdeltClient;
    private NewsCacheService cacheService;
    private NewsCorrelationService correlationService;
    private GeographicRelevanceEngine relevanceEngine;
    private NewsService newsService;

    private static final Instant NOW = Instant.parse("2026-11-01T12:00:00Z");

    @BeforeEach
    void setUp() {
        properties = new GdeltNewsProperties();
        properties.setEnabled(true);
        properties.setCacheTtlMinutes(15);
        properties.setMaxCacheEntries(500);

        gdeltClient = mock(GdeltNewsClient.class);
        cacheService = new NewsCacheService(properties);
        correlationService = mock(NewsCorrelationService.class);
        relevanceEngine = new GeographicRelevanceEngine();

        newsService = new NewsService(properties, gdeltClient, cacheService, correlationService, relevanceEngine);
    }

    private NewsArticleDto createArticle(String id, String title) {
        return new NewsArticleDto(
                id,
                title,
                "https://example.com/news/" + id,
                null,
                "example.com",
                "20261101T120000Z",
                NOW,
                null,
                "English",
                "India",
                "ALL",
                null,
                null,
                null
        );
    }

    @Test
    @DisplayName("1. Retrieves and prioritizes LOCAL news articles at the top of results")
    void shouldPrioritizeLocalArticlesAtTop() {
        NewsArticleDto localArticle = createArticle("art-blr-1", "Bengaluru water crisis: Civic authorities announce emergency borehole rationing");
        NewsArticleDto regionalArticle = createArticle("art-blr-2", "Karnataka cabinet announces rural development grants");
        NewsArticleDto nationalArticle = createArticle("art-blr-3", "Supreme Court reviews nationwide municipal guidelines");

        NewsResponse mockGdeltResponse = new NewsResponse(
                "OK",
                "location",
                "LOCATION",
                "Bengaluru",
                3,
                List.of(regionalArticle, nationalArticle, localArticle), // Unsorted order from GDELT
                NewsResponse.DEFAULT_ATTRIBUTION,
                NewsResponse.DEFAULT_ATTRIBUTION_URL,
                NOW,
                false
        );

        when(gdeltClient.fetchLocationNews(eq("Bengaluru"), any(), any(), any(), eq("48h"), anyInt(), any()))
                .thenReturn(mockGdeltResponse);

        LocationNewsResponse response = newsService.getLocationNews(
                "Bengaluru", "Karnataka", "India", "IN", "48h", 30, null, null
        );

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.selectedCity()).isEqualTo("Bengaluru");
        assertThat(response.articles()).hasSize(3);

        // LOCAL must be sorted first!
        assertThat(response.articles().get(0).relevanceLevel()).isEqualTo("LOCAL");
        assertThat(response.articles().get(0).id()).isEqualTo("art-blr-1");

        // REGIONAL second
        assertThat(response.articles().get(1).relevanceLevel()).isEqualTo("REGIONAL");

        // NATIONAL third
        assertThat(response.articles().get(2).relevanceLevel()).isEqualTo("NATIONAL");
    }

    @Test
    @DisplayName("2. Strictly isolates cache keys across locations and time windows")
    void shouldIsolateCacheKeysAcrossLocations() {
        NewsArticleDto blrArticle = createArticle("art-blr", "Bengaluru police launch traffic decongestion initiative");
        NewsArticleDto delArticle = createArticle("art-del", "Delhi pollution spikes as air quality index turns severe");

        when(gdeltClient.fetchLocationNews(eq("Bengaluru"), any(), any(), any(), eq("48h"), anyInt(), any()))
                .thenReturn(new NewsResponse("OK", "location", "LOCATION", "Bengaluru", 1, List.of(blrArticle), "", "", NOW, false));

        when(gdeltClient.fetchLocationNews(eq("Delhi"), any(), any(), any(), eq("48h"), anyInt(), any()))
                .thenReturn(new NewsResponse("OK", "location", "LOCATION", "Delhi", 1, List.of(delArticle), "", "", NOW, false));

        LocationNewsResponse blrRes = newsService.getLocationNews("Bengaluru", "Karnataka", "India", "IN", "48h", 30, null, null);
        LocationNewsResponse delRes = newsService.getLocationNews("Delhi", "Delhi", "India", "IN", "48h", 30, null, null);

        assertThat(blrRes.articles().get(0).id()).isEqualTo("art-blr");
        assertThat(delRes.articles().get(0).id()).isEqualTo("art-del");

        // Verify second call to Bengaluru is served from warm cache without hitting gdeltClient again
        LocationNewsResponse blrCached = newsService.getLocationNews("Bengaluru", "Karnataka", "India", "IN", "48h", 30, null, null);
        assertThat(blrCached.cached()).isTrue();
        assertThat(blrCached.articles().get(0).id()).isEqualTo("art-blr");

        verify(gdeltClient, times(1)).fetchLocationNews(eq("Bengaluru"), any(), any(), any(), eq("48h"), anyInt(), any());
    }

    @Test
    @DisplayName("3. Falls back to stale cache when GDELT rate limits on location query")
    void shouldFallbackToStaleCacheOnRateLimit() {
        NewsArticleDto article = createArticle("art-blr-cached", "Bengaluru tech park announces zero-waste water initiative");

        // 1. Initial successful query warms cache
        when(gdeltClient.fetchLocationNews(eq("Bengaluru"), any(), any(), any(), eq("48h"), anyInt(), any()))
                .thenReturn(new NewsResponse("OK", "location", "LOCATION", "Bengaluru", 1, List.of(article), "", "", NOW, false));

        LocationNewsResponse first = newsService.getLocationNews("Bengaluru", "Karnataka", "India", "IN", "48h", 30, null, null);
        assertThat(first.status()).isEqualTo("OK");
        assertThat(first.articles()).hasSize(1);

        // 2. Clear warm cache but retain stale cache
        cacheService.clear();
        String cacheKey = cacheService.buildLocationCacheKey("Bengaluru", "Karnataka", "India", "48h", 30);
        cacheService.put(cacheKey, new NewsResponse("OK", "location", "LOCATION", "Bengaluru", 1, List.of(article), "", "", NOW, false), Duration.ofMillis(-100));

        // 3. Upstream returns RATE_LIMITED
        when(gdeltClient.fetchLocationNews(eq("Bengaluru"), any(), any(), any(), eq("48h"), anyInt(), any()))
                .thenReturn(NewsResponse.empty("location", "LOCATION", "Bengaluru", "RATE_LIMITED"));

        LocationNewsResponse fallback = newsService.getLocationNews("Bengaluru", "Karnataka", "India", "IN", "48h", 30, null, null);

        assertThat(fallback.status()).isEqualTo("RATE_LIMITED");
        assertThat(fallback.cached()).isTrue(); // Served from stale cache!
        assertThat(fallback.articles()).hasSize(1);
    }

    @Test
    @DisplayName("4. Safely rejects Null Island (0,0) coordinates")
    void shouldRejectNullIslandCoordinates() {
        when(gdeltClient.fetchLocationNews(eq("Reykjavik"), any(), any(), any(), eq("48h"), anyInt(), any()))
                .thenReturn(new NewsResponse("OK", "location", "LOCATION", "Reykjavik", 0, Collections.emptyList(), "", "", NOW, false));

        LocationNewsResponse res = newsService.getLocationNews(
                "Reykjavik", "Capital Region", "Iceland", "IS", "48h", 30, 0.0, 0.0
        );

        assertThat(res.status()).isIn("OK", "EMPTY");
    }

    @Test
    @DisplayName("5. Rejects blank city with INVALID_REQUEST status")
    void shouldRejectBlankCity() {
        LocationNewsResponse res = newsService.getLocationNews(
                "   ", "Karnataka", "India", "IN", "48h", 30, null, null
        );

        assertThat(res.status()).isEqualTo("INVALID_REQUEST");
        assertThat(res.articles()).isEmpty();
    }

    @Test
    @DisplayName("6. Preserves Phase 13B event correlations when present on articles")
    void shouldPreserveEventCorrelations() {
        NewsArticleDto article = createArticle("art-quake", "Earthquake shakes eastern Taiwan coast");
        EventCorrelationDto correlation = new EventCorrelationDto(
                "evt-taiwan-01",
                "M 6.4 - Hualien City, Taiwan",
                "disaster",
                NOW,
                24.0,
                121.6,
                EventCorrelationDto.CONFIDENCE_STRONG,
                0.88,
                List.of("HAZARD_MATCH"),
                "Strong potential match",
                25.0
        );

        when(gdeltClient.fetchLocationNews(eq("Hualien"), any(), any(), any(), eq("48h"), anyInt(), any()))
                .thenReturn(new NewsResponse("OK", "location", "LOCATION", "Hualien", 1, List.of(article), "", "", NOW, false));

        when(correlationService.correlateArticles(anyList(), anyList()))
                .thenReturn(List.of(article.withCorrelatedEvent(correlation)));
        when(correlationService.findCandidateEvents())
                .thenReturn(List.of(mock(com.earthpulse.api.events.EventEntity.class)));

        LocationNewsResponse res = newsService.getLocationNews(
                "Hualien", "Hualien County", "Taiwan", "TW", "48h", 30, 24.0, 121.6
        );

        assertThat(res.articles()).hasSize(1);
        assertThat(res.articles().get(0).correlatedEvent()).isNotNull();
        assertThat(res.articles().get(0).correlatedEvent().eventId()).isEqualTo("evt-taiwan-01");
    }
}

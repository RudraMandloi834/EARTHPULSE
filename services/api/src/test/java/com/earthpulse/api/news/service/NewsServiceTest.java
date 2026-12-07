package com.earthpulse.api.news.service;

import com.earthpulse.api.news.GdeltNewsProperties;
import com.earthpulse.api.news.client.GdeltNewsClient;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

class NewsServiceTest {

    private GdeltNewsProperties properties;
    private GdeltNewsClient gdeltClient;
    private NewsCacheService cacheService;
    private NewsService newsService;

    @BeforeEach
    void setUp() {
        properties = new GdeltNewsProperties();
        gdeltClient = mock(GdeltNewsClient.class);
        cacheService = new NewsCacheService(properties);
        newsService = new NewsService(properties, gdeltClient, cacheService);
    }

    @Test
    @DisplayName("Isolates Global and India cache keys")
    void shouldIsolateGlobalAndIndiaCacheKeys() {
        String globalKey = cacheService.buildCacheKey("global", "ALL", null, "24h", 30);
        String indiaKey = cacheService.buildCacheKey("india", "ALL", null, "24h", 30);

        assertThat(globalKey).isNotEqualTo(indiaKey);
        assertThat(globalKey).startsWith("global:ALL:");
        assertThat(indiaKey).startsWith("india:ALL:");
    }

    @Test
    @DisplayName("Returns warm cache hit with cached=true")
    void shouldReturnWarmCacheHit() {
        NewsArticleDto article = new NewsArticleDto(
                "news-1", "Headline", "https://example.com/1", null, "example.com",
                "20261101T080000Z", Instant.now(), null, "English", "India", "ALL",
                null, null, null
        );
        NewsResponse freshResponse = new NewsResponse(
                "OK", "global", "ALL", null, 1, List.of(article),
                "Attribution", "https://example.com", Instant.now(), false
        );

        String cacheKey = cacheService.buildCacheKey("global", "ALL", null, "24h", 30);
        cacheService.put(cacheKey, freshResponse);

        NewsResponse response = newsService.getNews("global", "ALL", null, "24h", 30);

        assertThat(response.cached()).isTrue();
        assertThat(response.articles()).hasSize(1);
        verify(gdeltClient, never()).fetchNews(anyString(), anyString(), any(), anyString(), anyInt());
    }

    @Test
    @DisplayName("Falls back to stale cache when upstream is rate limited")
    void shouldFallbackToStaleCacheWhenRateLimited() {
        NewsArticleDto article = new NewsArticleDto(
                "news-cached", "Cached Headline", "https://example.com/cached", null,
                "example.com", "20261101T080000Z", Instant.now(), null, "English",
                "India", "ALL", null, null, null
        );
        NewsResponse staleResponse = new NewsResponse(
                "OK", "india", "ALL", null, 1, List.of(article),
                "Attribution", "https://example.com", Instant.now(), false
        );

        String cacheKey = cacheService.buildCacheKey("india", "ALL", null, "24h", 30);
        // Put with negative/zero TTL to make it immediately expired but available as stale
        cacheService.put(cacheKey, staleResponse, Duration.ofMillis(-1));

        given(gdeltClient.fetchNews(eq("india"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .willReturn(NewsResponse.empty("india", "ALL", null, "RATE_LIMITED"));

        NewsResponse response = newsService.getNews("india", "ALL", null, "24h", 30);

        assertThat(response.status()).isEqualTo("RATE_LIMITED");
        assertThat(response.cached()).isTrue();
        assertThat(response.articles()).hasSize(1);
        assertThat(response.articles().get(0).title()).isEqualTo("Cached Headline");
    }

    @Test
    @DisplayName("Falls back to stale cache when upstream is unavailable")
    void shouldFallbackToStaleCacheWhenUpstreamUnavailable() {
        NewsArticleDto article = new NewsArticleDto(
                "news-stale", "Stale Headline", "https://example.com/stale", null,
                "example.com", "20261101T080000Z", Instant.now(), null, "English",
                "Global", "ALL", null, null, null
        );
        NewsResponse staleResponse = new NewsResponse(
                "OK", "global", "ALL", null, 1, List.of(article),
                "Attribution", "https://example.com", Instant.now(), false
        );

        String cacheKey = cacheService.buildCacheKey("global", "ALL", null, "24h", 30);
        cacheService.put(cacheKey, staleResponse, Duration.ofMillis(-1));

        given(gdeltClient.fetchNews(eq("global"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .willReturn(NewsResponse.empty("global", "ALL", null, "UPSTREAM_UNAVAILABLE"));

        NewsResponse response = newsService.getNews("global", "ALL", null, "24h", 30);

        assertThat(response.status()).isEqualTo("UPSTREAM_UNAVAILABLE");
        assertThat(response.cached()).isTrue();
        assertThat(response.articles()).hasSize(1);
        assertThat(response.articles().get(0).title()).isEqualTo("Stale Headline");
    }

    @Test
    @DisplayName("Applies short negative cache when upstream fails and no stale cache exists")
    void shouldNegativeCacheFailureWhenNoStaleCache() {
        given(gdeltClient.fetchNews(eq("global"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .willReturn(NewsResponse.empty("global", "ALL", null, "RATE_LIMITED"));

        NewsResponse first = newsService.getNews("global", "ALL", null, "24h", 30);
        assertThat(first.status()).isEqualTo("RATE_LIMITED");

        // Second call within 30s should be served from negative cache without calling client again
        NewsResponse second = newsService.getNews("global", "ALL", null, "24h", 30);
        assertThat(second.status()).isEqualTo("RATE_LIMITED");

        verify(gdeltClient, times(1)).fetchNews(anyString(), anyString(), any(), anyString(), anyInt());
    }

    @Test
    @DisplayName("Returns DISABLED status when feature toggle is turned off")
    void shouldReturnDisabledWhenDisabled() {
        properties.setEnabled(false);
        NewsResponse response = newsService.getNews("global", "ALL", null, "24h", 30);
        assertThat(response.status()).isEqualTo("DISABLED");
        verify(gdeltClient, never()).fetchNews(anyString(), anyString(), any(), anyString(), anyInt());
    }

    @Test
    @DisplayName("Prevents cache stampedes by single-flighting concurrent identical requests")
    void shouldPreventCacheStampedes() throws Exception {
        AtomicInteger outboundCallCount = new AtomicInteger(0);

        NewsArticleDto article = new NewsArticleDto(
                "news-concurrent", "Concurrent Article", "https://example.com/concurrent",
                null, "example.com", "20261101T080000Z", Instant.now(), null, "English",
                "Global", "ALL", null, null, null
        );
        NewsResponse responseToReturn = new NewsResponse(
                "OK", "global", "ALL", null, 1, List.of(article),
                "Attribution", "https://example.com", Instant.now(), false
        );

        when(gdeltClient.fetchNews(eq("global"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .thenAnswer(inv -> {
                    outboundCallCount.incrementAndGet();
                    Thread.sleep(50); // Simulate network latency
                    return responseToReturn;
                });

        int numThreads = 5;
        ExecutorService executor = Executors.newFixedThreadPool(numThreads);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(numThreads);

        for (int i = 0; i < numThreads; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    newsService.getNews("global", "ALL", null, "24h", 30);
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        boolean finished = doneLatch.await(5, TimeUnit.SECONDS);
        executor.shutdown();

        assertThat(finished).isTrue();
        // Even though 5 concurrent threads queried simultaneously, only 1 outbound call was made
        assertThat(outboundCallCount.get()).isEqualTo(1);
    }

    // =========================================================================
    // Phase 13E — Personalized News Intelligence Tests
    // =========================================================================

    @Test
    @DisplayName("Phase 13E: parseInterests safely parses comma-separated topics, ignoring ALL and malformed keys")
    void shouldParseInterestsSafely() {
        java.util.Set<NewsTopicCategory> categories = newsService.parseInterests("TECH, FINANCE, invalid_token, ALL, , HEALTH");

        assertThat(categories).containsExactlyInAnyOrder(
                NewsTopicCategory.TECH,
                NewsTopicCategory.FINANCE,
                NewsTopicCategory.HEALTH
        );
        assertThat(categories).doesNotContain(NewsTopicCategory.ALL);

        assertThat(newsService.parseInterests(null)).isEmpty();
        assertThat(newsService.parseInterests("  ")).isEmpty();
    }

    @Test
    @DisplayName("Phase 13E: getNews applies personalized ranking dynamically without polluting shared cache or leaking preferences")
    void shouldApplyPersonalizationWithoutCachePollution() {
        Instant now = Instant.now();
        NewsArticleDto techArticle = new NewsArticleDto(
                "tech-1", "Artificial intelligence computing architecture breakthrough", "https://example.com/tech",
                null, "techcrunch.com", "20261102T100000Z", now.minus(2, java.time.temporal.ChronoUnit.HOURS),
                null, "English", "US", "ALL", null, null, null
        );
        NewsArticleDto politicsArticle = new NewsArticleDto(
                "pol-1", "Parliament votes on government election legislation", "https://example.com/pol",
                null, "bbc.com", "20261102T100000Z", now.minus(2, java.time.temporal.ChronoUnit.HOURS),
                null, "English", "GB", "ALL", null, null, null
        );

        when(gdeltClient.fetchNews(eq("global"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .thenReturn(new NewsResponse("OK", "global", "ALL", null, 2, List.of(techArticle, politicsArticle), "GDELT", "https://gdelt.org", now, false));

        // User A prefers TECH: Tech article should be ranked first
        NewsResponse responseUserA = newsService.getNews(null, "global", "ALL", null, "24h", "TECH", true, "ranked", 30);
        assertThat(responseUserA.articles().get(0).id()).isEqualTo("tech-1");

        // User B queries the warm cache with POLITICS interest: Politics article should be ranked first
        NewsResponse responseUserB = newsService.getNews(null, "global", "ALL", null, "24h", "POLITICS", true, "ranked", 30);
        assertThat(responseUserB.articles().get(0).id()).isEqualTo("pol-1");

        // User C queries without personalization: default ranking is preserved
        NewsResponse responseUserC = newsService.getNews(null, "global", "ALL", null, "24h", null, false, "ranked", 30);
        assertThat(responseUserC.cached()).isTrue();

        // GDELT client was only called ONCE for all three queries!
        verify(gdeltClient, times(1)).fetchNews(anyString(), anyString(), any(), anyString(), anyInt());
    }

    @Test
    @DisplayName("Phase 13E: getLocationNews ranks matching articles higher within LOCAL tier without promoting NATIONAL articles over LOCAL")
    void shouldPreserveLocationRelevanceHierarchyWithPersonalization() {
        Instant now = Instant.now();

        // Article A: LOCAL civic news (general road work)
        NewsArticleDto localGeneral = new NewsArticleDto(
                "loc-gen", "Pune municipal corporation begins bridge construction", "https://example.com/1",
                null, "punepress.com", "20261102T100000Z", now, null, "English", "IN", "LOCATION",
                null, null, "Pune", null, "LOCAL", "Direct municipal match"
        );

        // Article B: LOCAL tech news (Pune IT park expansion)
        NewsArticleDto localTech = new NewsArticleDto(
                "loc-tech", "Pune semiconductor technology center expands operations", "https://example.com/2",
                null, "punetech.com", "20261102T100000Z", now, null, "English", "IN", "LOCATION",
                null, null, "Pune", null, "LOCAL", "Direct municipal match"
        );

        // Article C: NATIONAL tech news (India national artificial intelligence council)
        NewsArticleDto nationalTech = new NewsArticleDto(
                "nat-tech", "National artificial intelligence policy announced by federal ministry", "https://example.com/3",
                null, "nationaldaily.com", "20261102T100000Z", now, null, "English", "IN", "LOCATION",
                null, null, "India", null, "NATIONAL", "National roundup"
        );

        java.util.Set<NewsTopicCategory> interests = java.util.Set.of(NewsTopicCategory.TECH);

        // Sort location articles with TECH interest
        List<NewsArticleDto> sorted = newsService.sortLocationArticles(
                List.of(localGeneral, nationalTech, localTech),
                interests,
                true
        );

        // 1. Local Tech comes first (LOCAL + matches interest)
        assertThat(sorted.get(0).id()).isEqualTo("loc-tech");
        assertThat(sorted.get(0).relevanceLevel()).isEqualTo("LOCAL");

        // 2. Local General comes second (LOCAL without interest match)
        assertThat(sorted.get(1).id()).isEqualTo("loc-gen");
        assertThat(sorted.get(1).relevanceLevel()).isEqualTo("LOCAL");

        // 3. National Tech MUST remain third (NATIONAL never jumps over LOCAL!)
        assertThat(sorted.get(2).id()).isEqualTo("nat-tech");
        assertThat(sorted.get(2).relevanceLevel()).isEqualTo("NATIONAL");
    }

    @Test
    @DisplayName("Phase 13C.3: Fails over to secondary provider when primary returns RATE_LIMITED")
    void shouldFailoverToSecondaryProviderWhenPrimaryRateLimited() {
        com.earthpulse.api.news.client.NewsProviderClient secondaryClient = mock(com.earthpulse.api.news.client.NewsProviderClient.class);
        NewsService multiNewsService = new NewsService(
                properties, gdeltClient, cacheService, null, null, null, null, secondaryClient
        );

        when(gdeltClient.fetchNews(eq("global"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .thenReturn(NewsResponse.empty("global", "ALL", null, "RATE_LIMITED", 10));

        when(secondaryClient.isAvailable()).thenReturn(true);
        when(secondaryClient.getProviderId()).thenReturn("thenewsapi");

        Instant now = Instant.now();
        NewsArticleDto secArt = new NewsArticleDto(
                "thenewsapi-1", "Secondary provider headline", "https://example.com/sec1",
                null, "reuters.com", "20261104T120000Z", now, null, "en", "US", "ALL",
                null, null, null, null, null, null, null, null, "thenewsapi"
        );
        NewsResponse secResponse = new NewsResponse(
                "OK", "global", "ALL", null, 1, List.of(secArt),
                "TheNewsAPI", "https://thenewsapi.com", now, false, null, "ranked", null, "thenewsapi"
        );
        when(secondaryClient.fetchNews(eq("global"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .thenReturn(secResponse);

        NewsResponse result = multiNewsService.getNews("global", "ALL", null, "24h", 30);

        assertThat(result.status()).isEqualTo("OK");
        assertThat(result.provider()).isEqualTo("thenewsapi");
        assertThat(result.articles()).hasSize(1);
        assertThat(result.articles().get(0).title()).isEqualTo("Secondary provider headline");
        verify(secondaryClient, times(1)).fetchNews(anyString(), anyString(), any(), anyString(), anyInt());
    }

    @Test
    @DisplayName("Phase 13C.3: Does NOT query secondary provider when primary returns valid articles")
    void shouldNotQuerySecondaryWhenPrimarySucceeds() {
        com.earthpulse.api.news.client.NewsProviderClient secondaryClient = mock(com.earthpulse.api.news.client.NewsProviderClient.class);
        NewsService multiNewsService = new NewsService(
                properties, gdeltClient, cacheService, null, null, null, null, secondaryClient
        );

        when(secondaryClient.isAvailable()).thenReturn(true);

        Instant now = Instant.now();
        NewsArticleDto primaryArt = new NewsArticleDto(
                "gdelt-1", "Primary GDELT headline", "https://example.com/pri1",
                null, "bbc.com", "20261104T120000Z", now, null, "en", "GB", "ALL",
                null, null, null, null, null, null, null, null, "gdelt"
        );
        when(gdeltClient.fetchNews(eq("global"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .thenReturn(new NewsResponse("OK", "global", "ALL", null, 1, List.of(primaryArt), "GDELT", "https://gdelt.org", now, false));

        NewsResponse result = multiNewsService.getNews("global", "ALL", null, "24h", 30);

        assertThat(result.status()).isEqualTo("OK");
        assertThat(result.provider()).isEqualTo("gdelt");
        assertThat(result.articles()).hasSize(1);
        verify(secondaryClient, never()).fetchNews(anyString(), anyString(), any(), anyString(), anyInt());
    }

    @Test
    @DisplayName("Phase 13C.3: Falls back to stale cache when both primary and secondary fail")
    void shouldFallbackToStaleCacheWhenBothProvidersFail() {
        com.earthpulse.api.news.client.NewsProviderClient secondaryClient = mock(com.earthpulse.api.news.client.NewsProviderClient.class);
        NewsService multiNewsService = new NewsService(
                properties, gdeltClient, cacheService, null, null, null, null, secondaryClient
        );

        Instant now = Instant.now();
        String cacheKey = cacheService.buildCacheKey("global", "ALL", null, "24h", 30);
        NewsArticleDto cachedArt = new NewsArticleDto(
                "cached-1", "Stale cached headline", "https://example.com/cached",
                null, "reuters.com", "20261103T100000Z", now.minus(2, java.time.temporal.ChronoUnit.HOURS),
                null, "English", "US", "ALL", null, null, null
        );
        NewsResponse staleResp = new NewsResponse("OK", "global", "ALL", null, 1, List.of(cachedArt), "GDELT", "https://gdeltproject.org/", now.minusSeconds(3600), false);
        // Put with negative TTL to simulate expired warm entry with persistent stale cache
        cacheService.put(cacheKey, staleResp, Duration.ofMillis(-1));

        when(gdeltClient.fetchNews(eq("global"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .thenReturn(NewsResponse.empty("global", "ALL", null, "UPSTREAM_UNAVAILABLE", 30));

        when(secondaryClient.isAvailable()).thenReturn(true);
        when(secondaryClient.getProviderId()).thenReturn("thenewsapi");
        when(secondaryClient.fetchNews(eq("global"), eq("ALL"), isNull(), eq("24h"), eq(30)))
                .thenReturn(NewsResponse.empty("global", "ALL", null, "RATE_LIMITED", 60));

        NewsResponse result = multiNewsService.getNews("global", "ALL", null, "24h", 30);

        assertThat(result.cached()).isTrue();
        assertThat(result.articles()).hasSize(1);
        assertThat(result.articles().get(0).title()).isEqualTo("Stale cached headline");
    }
}

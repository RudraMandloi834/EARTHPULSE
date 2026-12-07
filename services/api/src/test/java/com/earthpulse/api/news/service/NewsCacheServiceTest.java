package com.earthpulse.api.news.service;

import com.earthpulse.api.news.GdeltNewsProperties;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.dto.NewsResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class NewsCacheServiceTest {

    private GdeltNewsProperties properties;
    private NewsCacheService cacheService;

    @BeforeEach
    void setUp() {
        properties = new GdeltNewsProperties();
        properties.setMaxCacheEntries(3);
        properties.setCacheTtlMinutes(15);
        cacheService = new NewsCacheService(properties);
    }

    @Test
    @DisplayName("Enforces maximum cache capacity via LRU eviction")
    void shouldEnforceMaxCapacity() {
        NewsResponse r1 = createTestResponse("key1");
        NewsResponse r2 = createTestResponse("key2");
        NewsResponse r3 = createTestResponse("key3");
        NewsResponse r4 = createTestResponse("key4");

        cacheService.put("k1", r1);
        cacheService.put("k2", r2);
        cacheService.put("k3", r3);
        assertThat(cacheService.size()).isEqualTo(3);

        // Access k1 so it becomes recently used
        cacheService.get("k1");

        // Put k4 -> should evict k2 (eldest accessed)
        cacheService.put("k4", r4);
        assertThat(cacheService.size()).isEqualTo(3);
        assertThat(cacheService.get("k1")).isNotNull();
        assertThat(cacheService.get("k4")).isNotNull();
        assertThat(cacheService.get("k2")).isNull();
    }

    @Test
    @DisplayName("Returns null for expired entries while preserving stale fallback")
    void shouldExpireEntriesAfterTtl() {
        NewsResponse valid = createTestResponse("expired-key");
        // Expired immediately
        cacheService.put("exp", valid, Duration.ofMillis(-10));

        assertThat(cacheService.get("exp")).isNull();
        // But getStale returns the expired response
        assertThat(cacheService.getStaleIfPresent("exp")).isNotNull();
    }

    @Test
    @DisplayName("Preserves successful articles in stale fallback even after negative-cache overwrite")
    void shouldPreserveStaleFallbackAfterNegativeCache() {
        NewsResponse success = createTestResponse("successful-articles");
        cacheService.put("k", success);

        // Now overwrite with negative-cache rate limit
        NewsResponse rateLimited = NewsResponse.empty("global", "ALL", null, "RATE_LIMITED");
        cacheService.put("k", rateLimited, Duration.ofSeconds(30));

        // get() returns the active rate limited response
        NewsResponse active = cacheService.get("k");
        assertThat(active).isNotNull();
        assertThat(active.status()).isEqualTo("RATE_LIMITED");

        // getStale() returns the preserved successful articles!
        NewsResponse stale = cacheService.getStaleIfPresent("k");
        assertThat(stale).isNotNull();
        assertThat(stale.status()).isIn("OK", "CACHED");
        assertThat(stale.cached()).isTrue();
        assertThat(stale.articles()).hasSize(1);
    }

    @Test
    @DisplayName("Clears cache correctly")
    void shouldClearCache() {
        cacheService.put("k1", createTestResponse("k1"));
        assertThat(cacheService.size()).isEqualTo(1);
        cacheService.clear();
        assertThat(cacheService.size()).isEqualTo(0);
        assertThat(cacheService.get("k1")).isNull();
    }

    private NewsResponse createTestResponse(String id) {
        NewsArticleDto article = new NewsArticleDto(
                "news-" + id, "Title " + id, "https://example.com/" + id, null,
                "example.com", "20261101T080000Z", Instant.now(), null, "English",
                "Global", "ALL", null, null, null
        );
        return new NewsResponse(
                "OK", "global", "ALL", null, 1, List.of(article),
                "Attribution", "https://example.com", Instant.now(), false
        );
    }
}

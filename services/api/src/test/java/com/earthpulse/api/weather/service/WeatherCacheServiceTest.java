package com.earthpulse.api.weather.service;

import com.earthpulse.api.weather.WeatherProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class WeatherCacheServiceTest {

    private WeatherProperties properties;
    private WeatherCacheService cacheService;

    @BeforeEach
    void setUp() {
        properties = new WeatherProperties();
        properties.setMaxCacheEntries(10);
        properties.setCacheTtlMinutes(15);
        cacheService = new WeatherCacheService(properties);
    }

    @Test
    @DisplayName("Normalizes and rounds coordinates to 2 decimal places for cache key")
    void shouldRoundCoordinatesCorrectly() {
        String key1 = cacheService.toCoordinateKey(28.6139, 77.2090);
        assertThat(key1).isEqualTo("28.61:77.21");

        String key2 = cacheService.toCoordinateKey(28.6144, 77.2088);
        assertThat(key2).isEqualTo("28.61:77.21");

        // Points within ~1km map to identical cache bin
        assertThat(key1).isEqualTo(key2);
    }

    @Test
    @DisplayName("Stores and retrieves cached values within TTL")
    void shouldStoreAndRetrieveCachedValues() {
        String key = cacheService.toCoordinateKey(12.97, 77.59);
        cacheService.putWeather(key, "MockWeatherData");

        String cached = cacheService.getWeather(key, String.class);
        assertThat(cached).isEqualTo("MockWeatherData");
    }

    @Test
    @DisplayName("Enforces strict maximum capacity bound and evicts eldest")
    void shouldEnforceCapacityCeiling() {
        WeatherCacheService.BoundedTtlCache<String, String> smallCache =
                new WeatherCacheService.BoundedTtlCache<>(3, Duration.ofMinutes(10));

        smallCache.put("k1", "v1");
        smallCache.put("k2", "v2");
        smallCache.put("k3", "v3");
        assertThat(smallCache.size()).isEqualTo(3);

        // Access k1 to make it recently used
        smallCache.get("k1", String.class);

        // Insert k4, which should trigger eviction of eldest (k2)
        smallCache.put("k4", "v4");
        assertThat(smallCache.size()).isLessThanOrEqualTo(3);
        assertThat(smallCache.get("k2", String.class)).isNull();
        assertThat(smallCache.get("k1", String.class)).isEqualTo("v1");
        assertThat(smallCache.get("k4", String.class)).isEqualTo("v4");
    }

    @Test
    @DisplayName("Expires entries when time-to-live is exceeded")
    void shouldExpireEntriesAfterTtl() throws InterruptedException {
        WeatherCacheService.BoundedTtlCache<String, String> shortLivedCache =
                new WeatherCacheService.BoundedTtlCache<>(10, Duration.ofMillis(50));

        shortLivedCache.put("tempKey", "tempValue");
        assertThat(shortLivedCache.get("tempKey", String.class)).isEqualTo("tempValue");

        Thread.sleep(70);
        assertThat(shortLivedCache.get("tempKey", String.class)).isNull();
    }
}

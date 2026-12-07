package com.earthpulse.api.location.service;

import com.earthpulse.api.location.LocationProperties;
import com.earthpulse.api.location.dto.LocationSearchResultDto;
import com.earthpulse.api.location.dto.LocationSearchResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LocationCacheServiceTest {

    private LocationProperties properties;
    private LocationCacheService cacheService;

    @BeforeEach
    void setUp() {
        properties = new LocationProperties();
        properties.setMaxCacheEntries(3); // Small size for testing bounded eviction
        properties.setCacheTtlMinutes(60);
        cacheService = new LocationCacheService(properties);
    }

    @Test
    @DisplayName("Caches successful search response and marks retrieved entry as cached")
    void shouldCacheAndRetrieveResponse() {
        LocationSearchResultDto loc = new LocationSearchResultDto(
                "geo-1", "Pune", 18.52, 73.85, "India", "IN",
                "Maharashtra", null, null, null, "city", "PPL", 3124458L, 560.0, "Asia/Kolkata", "geocoding"
        );
        LocationSearchResponse response = new LocationSearchResponse(
                "pune", 1, List.of(loc),
                LocationSearchResponse.DEFAULT_ATTRIBUTION,
                LocationSearchResponse.DEFAULT_ATTRIBUTION_URL,
                Instant.now(), false
        );

        cacheService.put("pune:10", response);

        LocationSearchResponse cached = cacheService.get("pune:10");
        assertThat(cached).isNotNull();
        assertThat(cached.cached()).isTrue();
        assertThat(cached.results()).hasSize(1);
        assertThat(cached.results().get(0).name()).isEqualTo("Pune");
    }

    @Test
    @DisplayName("Strictly bounds cache capacity using LRU eviction")
    void shouldEnforceMaxCapacity() {
        for (int i = 1; i <= 5; i++) {
            LocationSearchResultDto loc = new LocationSearchResultDto(
                    "geo-" + i, "City" + i, 10.0 + i, 20.0 + i, "Country", "CO",
                    null, null, null, null, "city", "PPL", 1000L, null, null, "geocoding"
            );
            LocationSearchResponse resp = new LocationSearchResponse(
                    "city" + i, 1, List.of(loc),
                    LocationSearchResponse.DEFAULT_ATTRIBUTION,
                    LocationSearchResponse.DEFAULT_ATTRIBUTION_URL,
                    Instant.now(), false
            );
            cacheService.put("city" + i + ":10", resp);
        }

        // Capacity is 3, so size must not exceed 3
        assertThat(cacheService.size()).isEqualTo(3);
        // Oldest entries (city1, city2) must be evicted
        assertThat(cacheService.get("city1:10")).isNull();
        assertThat(cacheService.get("city2:10")).isNull();
        // Newest entries (city3, city4, city5) must be present
        assertThat(cacheService.get("city3:10")).isNotNull();
        assertThat(cacheService.get("city4:10")).isNotNull();
        assertThat(cacheService.get("city5:10")).isNotNull();
    }

    @Test
    @DisplayName("Does not cache empty search responses to prevent cache pollution")
    void shouldNotCacheEmptyResponse() {
        LocationSearchResponse emptyResp = LocationSearchResponse.empty("nonexistent");
        cacheService.put("nonexistent:10", emptyResp);

        assertThat(cacheService.get("nonexistent:10")).isNull();
        assertThat(cacheService.size()).isEqualTo(0);
    }
}

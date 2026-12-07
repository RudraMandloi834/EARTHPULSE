package com.earthpulse.api.location.service;

import com.earthpulse.api.location.client.OpenMeteoGeocodingClient;
import com.earthpulse.api.location.dto.LocationSearchResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Service orchestrating location search queries with bounded caching and Open-Meteo geocoding.
 */
@Service
public class LocationService {

    private static final Logger log = LoggerFactory.getLogger(LocationService.class);

    private final OpenMeteoGeocodingClient client;
    private final LocationCacheService cacheService;
    private final LocationHierarchyService hierarchyService;

    public LocationService(OpenMeteoGeocodingClient client,
                           LocationCacheService cacheService,
                           LocationHierarchyService hierarchyService) {
        this.client = client;
        this.cacheService = cacheService;
        this.hierarchyService = hierarchyService;
    }

    /**
     * Retrieves hierarchical geographic labels for progressive globe rendering.
     */
    public java.util.List<com.earthpulse.api.location.dto.LocationSearchResultDto> getHierarchicalLabels(
            String level, Double west, Double south, Double east, Double north, int limit) {
        return hierarchyService.getLabelsForLevel(level, west, south, east, north, limit);
    }

    /**
     * Executes location search with in-memory caching.
     */
    public LocationSearchResponse search(String query, int count) {
        if (query == null || query.trim().length() < 2) {
            return LocationSearchResponse.empty(query);
        }

        String normalizedQuery = query.trim().toLowerCase();
        int safeCount = Math.max(1, Math.min(count, 50));
        String cacheKey = normalizedQuery + ":" + safeCount;

        // 1. Check in-memory cache
        LocationSearchResponse cached = cacheService.get(cacheKey);
        if (cached != null) {
            log.debug("Location search cache hit for '{}'", cacheKey);
            return cached;
        }

        // 2. Fetch fresh results from Open-Meteo Geocoding
        LocationSearchResponse fresh = client.search(query.trim(), safeCount);

        // 3. Cache valid non-empty responses
        if (fresh.totalCount() > 0) {
            cacheService.put(cacheKey, fresh);
        }

        return fresh;
    }
}

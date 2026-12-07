package com.earthpulse.api.location.dto;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * Envelope response for global location search queries.
 */
public record LocationSearchResponse(
        String query,
        int totalCount,
        List<LocationSearchResultDto> results,
        String attribution,
        String attributionUrl,
        Instant retrievedAt,
        boolean cached
) {
    public static final String DEFAULT_ATTRIBUTION = "Open-Meteo Geocoding API (GeoNames / Natural Earth)";
    public static final String DEFAULT_ATTRIBUTION_URL = "https://open-meteo.com/en/docs/geocoding-api";

    public static LocationSearchResponse empty(String query) {
        return new LocationSearchResponse(
                query,
                0,
                Collections.emptyList(),
                DEFAULT_ATTRIBUTION,
                DEFAULT_ATTRIBUTION_URL,
                Instant.now(),
                false
        );
    }
}

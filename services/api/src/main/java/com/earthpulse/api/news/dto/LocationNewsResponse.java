package com.earthpulse.api.news.dto;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * Standardized response envelope for location-aware news intelligence queries.
 */
public record LocationNewsResponse(
        String status,
        String selectedCity,
        String selectedRegion,
        String selectedCountry,
        String timespan,
        int totalCount,
        List<NewsArticleDto> articles,
        String attribution,
        String attributionUrl,
        Instant retrievedAt,
        boolean cached,
        Integer retryAfterSeconds,
        String provider
) {
    public static final String DEFAULT_ATTRIBUTION = "GDELT Project (Global Database of Events, Language, and Tone)";
    public static final String DEFAULT_ATTRIBUTION_URL = "https://www.gdeltproject.org/";

    // 12-parameter backward-compatible constructor (Phase 13C.2)
    public LocationNewsResponse(
            String status,
            String selectedCity,
            String selectedRegion,
            String selectedCountry,
            String timespan,
            int totalCount,
            List<NewsArticleDto> articles,
            String attribution,
            String attributionUrl,
            Instant retrievedAt,
            boolean cached,
            Integer retryAfterSeconds
    ) {
        this(status, selectedCity, selectedRegion, selectedCountry, timespan, totalCount, articles, attribution, attributionUrl, retrievedAt, cached, retryAfterSeconds, "gdelt");
    }

    // 11-parameter backward-compatible constructor (Phase 13C)
    public LocationNewsResponse(
            String status,
            String selectedCity,
            String selectedRegion,
            String selectedCountry,
            String timespan,
            int totalCount,
            List<NewsArticleDto> articles,
            String attribution,
            String attributionUrl,
            Instant retrievedAt,
            boolean cached
    ) {
        this(status, selectedCity, selectedRegion, selectedCountry, timespan, totalCount, articles, attribution, attributionUrl, retrievedAt, cached, null, "gdelt");
    }

    public static LocationNewsResponse empty(
            String status,
            String city,
            String region,
            String country,
            String timespan
    ) {
        return empty(status, city, region, country, timespan, null, "gdelt", DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
    }

    public static LocationNewsResponse empty(
            String status,
            String city,
            String region,
            String country,
            String timespan,
            Integer retryAfterSeconds
    ) {
        return empty(status, city, region, country, timespan, retryAfterSeconds, "gdelt", DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
    }

    public static LocationNewsResponse empty(
            String status,
            String city,
            String region,
            String country,
            String timespan,
            Integer retryAfterSeconds,
            String provider,
            String attribution,
            String attributionUrl
    ) {
        return new LocationNewsResponse(
                status,
                city,
                region,
                country,
                timespan,
                0,
                Collections.emptyList(),
                attribution != null ? attribution : DEFAULT_ATTRIBUTION,
                attributionUrl != null ? attributionUrl : DEFAULT_ATTRIBUTION_URL,
                Instant.now(),
                false,
                retryAfterSeconds,
                provider != null ? provider : "gdelt"
        );
    }

    public LocationNewsResponse asCached() {
        String cachedStatus = ("OK".equalsIgnoreCase(this.status()) || "CACHED".equalsIgnoreCase(this.status())) ? "CACHED" : this.status();
        return new LocationNewsResponse(
                cachedStatus,
                this.selectedCity(),
                this.selectedRegion(),
                this.selectedCountry(),
                this.timespan(),
                this.totalCount(),
                this.articles(),
                this.attribution(),
                this.attributionUrl(),
                this.retrievedAt(),
                true,
                this.retryAfterSeconds(),
                this.provider()
        );
    }
}

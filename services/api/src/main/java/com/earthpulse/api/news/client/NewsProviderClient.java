package com.earthpulse.api.news.client;

import com.earthpulse.api.news.dto.NewsResponse;

import java.util.List;

/**
 * Pluggable provider interface for global and location news intelligence.
 * Decouples business ranking, spatial correlation, and caching services
 * from concrete provider clients (GDELT DOC 2.0, TheNewsAPI, World News API, etc.).
 */
public interface NewsProviderClient {

    /**
     * Unique identifier for this provider (e.g. "gdelt").
     */
    String getProviderId();

    /**
     * Indicates whether the provider is currently available (not in cooldown).
     */
    boolean isAvailable();

    /**
     * Queries news intelligence for the specified region, topic, query, and timespan.
     */
    NewsResponse fetchNews(String region, String topic, String q, String timespan, int limit);

    /**
     * Queries news intelligence for the specified country, region, topic, query, and timespan.
     */
    NewsResponse fetchNews(String country, String region, String topic, String q, String timespan, int limit);

    /**
     * Queries location-aware news intelligence for a target city.
     */
    NewsResponse fetchLocationNews(
            String city,
            String region,
            String country,
            String countryCode,
            String timespan,
            int limit,
            List<String> aliases
    );
}

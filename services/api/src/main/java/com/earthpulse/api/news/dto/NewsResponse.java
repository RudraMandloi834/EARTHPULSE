package com.earthpulse.api.news.dto;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * Standardized response envelope for GDELT news intelligence queries.
 */
public record NewsResponse(
        String status,
        String region,
        String topic,
        String query,
        int totalCount,
        List<NewsArticleDto> articles,
        String attribution,
        String attributionUrl,
        Instant retrievedAt,
        boolean cached,
        String country,
        String sortBy,
        Integer retryAfterSeconds,
        String provider
) {
    public static final String DEFAULT_ATTRIBUTION = "GDELT Project (Global Database of Events, Language, and Tone)";
    public static final String DEFAULT_ATTRIBUTION_URL = "https://www.gdeltproject.org/";

    // 13-parameter backward-compatible constructor (Phase 13C.2)
    public NewsResponse(
            String status,
            String region,
            String topic,
            String query,
            int totalCount,
            List<NewsArticleDto> articles,
            String attribution,
            String attributionUrl,
            Instant retrievedAt,
            boolean cached,
            String country,
            String sortBy,
            Integer retryAfterSeconds
    ) {
        this(status, region, topic, query, totalCount, articles, attribution, attributionUrl, retrievedAt, cached, country, sortBy, retryAfterSeconds, "gdelt");
    }

    // 12-parameter backward-compatible constructor (Phase 13D)
    public NewsResponse(
            String status,
            String region,
            String topic,
            String query,
            int totalCount,
            List<NewsArticleDto> articles,
            String attribution,
            String attributionUrl,
            Instant retrievedAt,
            boolean cached,
            String country,
            String sortBy
    ) {
        this(status, region, topic, query, totalCount, articles, attribution, attributionUrl, retrievedAt, cached, country, sortBy, null, "gdelt");
    }

    // 10-parameter backward-compatible constructor (Phases 11-13C)
    public NewsResponse(
            String status,
            String region,
            String topic,
            String query,
            int totalCount,
            List<NewsArticleDto> articles,
            String attribution,
            String attributionUrl,
            Instant retrievedAt,
            boolean cached
    ) {
        this(status, region, topic, query, totalCount, articles, attribution, attributionUrl, retrievedAt, cached, null, "ranked", null, "gdelt");
    }

    public static NewsResponse empty(String region, String topic, String query, String status) {
        return empty(null, region, topic, query, status, "ranked", null, "gdelt", DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
    }

    public static NewsResponse empty(String region, String topic, String query, String status, Integer retryAfterSeconds) {
        return empty(null, region, topic, query, status, "ranked", retryAfterSeconds, "gdelt", DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
    }

    public static NewsResponse empty(String country, String region, String topic, String query, String status, String sortBy) {
        return empty(country, region, topic, query, status, sortBy, null, "gdelt", DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
    }

    public static NewsResponse empty(String country, String region, String topic, String query, String status, String sortBy, Integer retryAfterSeconds) {
        return empty(country, region, topic, query, status, sortBy, retryAfterSeconds, "gdelt", DEFAULT_ATTRIBUTION, DEFAULT_ATTRIBUTION_URL);
    }

    public static NewsResponse empty(
            String country,
            String region,
            String topic,
            String query,
            String status,
            String sortBy,
            Integer retryAfterSeconds,
            String provider,
            String attribution,
            String attributionUrl
    ) {
        return new NewsResponse(
                status,
                region,
                topic,
                query,
                0,
                Collections.emptyList(),
                attribution != null ? attribution : DEFAULT_ATTRIBUTION,
                attributionUrl != null ? attributionUrl : DEFAULT_ATTRIBUTION_URL,
                Instant.now(),
                false,
                country,
                sortBy != null ? sortBy : "ranked",
                retryAfterSeconds,
                provider != null ? provider : "gdelt"
        );
    }

    public NewsResponse asCached() {
        String cachedStatus = ("OK".equalsIgnoreCase(this.status()) || "CACHED".equalsIgnoreCase(this.status())) ? "CACHED" : this.status();
        return new NewsResponse(
                cachedStatus,
                this.region(),
                this.topic(),
                this.query(),
                this.totalCount(),
                this.articles(),
                this.attribution(),
                this.attributionUrl(),
                this.retrievedAt(),
                true,
                this.country(),
                this.sortBy(),
                this.retryAfterSeconds(),
                this.provider()
        );
    }
}

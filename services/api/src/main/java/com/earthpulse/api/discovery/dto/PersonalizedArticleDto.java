package com.earthpulse.api.discovery.dto;

import com.earthpulse.api.news.dto.EventCorrelationDto;

import java.time.Instant;
import java.util.List;

/**
 * Unified first-party article discovery DTO preserving immutable factual signals,
 * original publisher/collection provenance, and isolated transparent relevance explanations.
 */
public record PersonalizedArticleDto(
        String id,
        String title,
        String summary,
        String canonicalUrl,
        String publisherDomain,
        String publisherName,
        String provider,
        Instant publishedAt,
        String publishedAtConfidence,
        Instant collectedAt,
        String sourceName,
        String language,
        String primaryCategory,
        String primaryCategoryDisplayName,
        String country,
        String countryCode,
        String stateProvince,
        String city,
        Double latitude,
        Double longitude,
        String geographicScope,
        // Immutable factual signals (never modified by personalization)
        int corroborationCount,
        String corroborationStrength,
        Double publisherReliabilityScore,
        String breakingNewsState,
        boolean isBreaking,
        String clusterId,
        String clusterTitle,
        String clusterEvolutionState,
        Double eventImpactScore,
        EventCorrelationDto correlatedEvent,
        int deduplicatedWireCount,
        List<String> relatedPublisherDomains,
        double factualScore,
        // Isolated personalization overlay
        double personalizationBoost,
        double personalizedScore,
        List<String> matchedInterests,
        List<String> matchedCategories,
        List<String> matchedRegions,
        List<RelevanceReasonDto> relevanceReasons
) {
    /**
     * Backward-compatible constructor omitting extended collection provenance fields.
     */
    public PersonalizedArticleDto(
            String id,
            String title,
            String summary,
            String canonicalUrl,
            String publisherDomain,
            String publisherName,
            String provider,
            Instant publishedAt,
            String language,
            String primaryCategory,
            String primaryCategoryDisplayName,
            String country,
            String countryCode,
            String stateProvince,
            String city,
            Double latitude,
            Double longitude,
            String geographicScope,
            int corroborationCount,
            String corroborationStrength,
            Double publisherReliabilityScore,
            String breakingNewsState,
            boolean isBreaking,
            String clusterId,
            String clusterTitle,
            String clusterEvolutionState,
            Double eventImpactScore,
            EventCorrelationDto correlatedEvent,
            int deduplicatedWireCount,
            List<String> relatedPublisherDomains,
            double factualScore,
            double personalizationBoost,
            double personalizedScore,
            List<String> matchedInterests,
            List<String> matchedCategories,
            List<String> matchedRegions,
            List<RelevanceReasonDto> relevanceReasons
    ) {
        this(id, title, summary, canonicalUrl, publisherDomain, publisherName, provider,
                publishedAt, "EXACT", null, null, language,
                primaryCategory, primaryCategoryDisplayName, country, countryCode, stateProvince, city,
                latitude, longitude, geographicScope, corroborationCount, corroborationStrength,
                publisherReliabilityScore, breakingNewsState, isBreaking, clusterId, clusterTitle,
                clusterEvolutionState, eventImpactScore, correlatedEvent, deduplicatedWireCount,
                relatedPublisherDomains, factualScore, personalizationBoost, personalizedScore,
                matchedInterests, matchedCategories, matchedRegions, relevanceReasons);
    }
}

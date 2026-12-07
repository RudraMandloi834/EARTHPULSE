package com.earthpulse.api.news.dto;

import java.time.Instant;

/**
 * Normalized news intelligence article item from GDELT DOC 2.0.
 */
public record NewsArticleDto(
        String id,
        String title,
        String url,
        String urlMobile,
        String domain,
        String seendate,
        Instant publishedAt,
        String socialImage,
        String language,
        String sourceCountry,
        String topic,
        Double latitude,
        Double longitude,
        String locationName,
        EventCorrelationDto correlatedEvent,
        String relevanceLevel,
        String relevanceExplanation,
        Double rankingScore,
        Integer corroborationCount,
        String provider
) {
    // Backward-compatible constructor (19 parameters: Phase 13D-13E)
    public NewsArticleDto(
            String id,
            String title,
            String url,
            String urlMobile,
            String domain,
            String seendate,
            Instant publishedAt,
            String socialImage,
            String language,
            String sourceCountry,
            String topic,
            Double latitude,
            Double longitude,
            String locationName,
            EventCorrelationDto correlatedEvent,
            String relevanceLevel,
            String relevanceExplanation,
            Double rankingScore,
            Integer corroborationCount
    ) {
        this(id, title, url, urlMobile, domain, seendate, publishedAt, socialImage, language, sourceCountry, topic, latitude, longitude, locationName, correlatedEvent, relevanceLevel, relevanceExplanation, rankingScore, corroborationCount, "gdelt");
    }

    // Backward-compatible constructor (17 parameters: Phase 13C)
    public NewsArticleDto(
            String id,
            String title,
            String url,
            String urlMobile,
            String domain,
            String seendate,
            Instant publishedAt,
            String socialImage,
            String language,
            String sourceCountry,
            String topic,
            Double latitude,
            Double longitude,
            String locationName,
            EventCorrelationDto correlatedEvent,
            String relevanceLevel,
            String relevanceExplanation
    ) {
        this(id, title, url, urlMobile, domain, seendate, publishedAt, socialImage, language, sourceCountry, topic, latitude, longitude, locationName, correlatedEvent, relevanceLevel, relevanceExplanation, null, null, "gdelt");
    }

    // Backward-compatible constructor (15 parameters: Phase 13B)
    public NewsArticleDto(
            String id,
            String title,
            String url,
            String urlMobile,
            String domain,
            String seendate,
            Instant publishedAt,
            String socialImage,
            String language,
            String sourceCountry,
            String topic,
            Double latitude,
            Double longitude,
            String locationName,
            EventCorrelationDto correlatedEvent
    ) {
        this(id, title, url, urlMobile, domain, seendate, publishedAt, socialImage, language, sourceCountry, topic, latitude, longitude, locationName, correlatedEvent, null, null, null, null, "gdelt");
    }

    // Overloaded backward-compatible constructor for existing tests and callers (14 parameters: Phase 13A)
    public NewsArticleDto(
            String id,
            String title,
            String url,
            String urlMobile,
            String domain,
            String seendate,
            Instant publishedAt,
            String socialImage,
            String language,
            String sourceCountry,
            String topic,
            Double latitude,
            Double longitude,
            String locationName
    ) {
        this(id, title, url, urlMobile, domain, seendate, publishedAt, socialImage, language, sourceCountry, topic, latitude, longitude, locationName, null, null, null, null, null, "gdelt");
    }

    public NewsArticleDto withCorrelatedEvent(EventCorrelationDto correlation) {
        return new NewsArticleDto(
                id(),
                title(),
                url(),
                urlMobile(),
                domain(),
                seendate(),
                publishedAt(),
                socialImage(),
                language(),
                sourceCountry(),
                topic(),
                latitude(),
                longitude(),
                locationName(),
                correlation,
                relevanceLevel(),
                relevanceExplanation(),
                rankingScore(),
                corroborationCount(),
                provider()
        );
    }

    public NewsArticleDto withRelevance(String relevanceLevel, String relevanceExplanation) {
        return new NewsArticleDto(
                id(),
                title(),
                url(),
                urlMobile(),
                domain(),
                seendate(),
                publishedAt(),
                socialImage(),
                language(),
                sourceCountry(),
                topic(),
                latitude(),
                longitude(),
                locationName(),
                correlatedEvent(),
                relevanceLevel,
                relevanceExplanation,
                rankingScore(),
                corroborationCount(),
                provider()
        );
    }

    public NewsArticleDto withRanking(Double rankingScore, Integer corroborationCount) {
        return new NewsArticleDto(
                id(),
                title(),
                url(),
                urlMobile(),
                domain(),
                seendate(),
                publishedAt(),
                socialImage(),
                language(),
                sourceCountry(),
                topic(),
                latitude(),
                longitude(),
                locationName(),
                correlatedEvent(),
                relevanceLevel(),
                relevanceExplanation(),
                rankingScore,
                corroborationCount,
                provider()
        );
    }

    public NewsArticleDto withProvider(String newProvider) {
        return new NewsArticleDto(
                id(),
                title(),
                url(),
                urlMobile(),
                domain(),
                seendate(),
                publishedAt(),
                socialImage(),
                language(),
                sourceCountry(),
                topic(),
                latitude(),
                longitude(),
                locationName(),
                correlatedEvent(),
                relevanceLevel(),
                relevanceExplanation(),
                rankingScore(),
                corroborationCount(),
                newProvider
        );
    }
}

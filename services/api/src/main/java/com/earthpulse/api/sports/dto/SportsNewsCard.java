package com.earthpulse.api.sports.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.time.Instant;
import java.util.List;

/**
 * A verified first-party sports article prepared for the Sports Spotlight.
 *
 * <p>Every value is carried straight from the crawler database: the publication
 * time is the publisher's own timestamp (never the collection time), the source
 * is the original publisher, and {@code url} is the canonical article URL.
 * {@code imageUrl} is only set when the publisher itself distributed an image
 * enclosure in its permitted feed; it is {@code null} otherwise and the client
 * falls back to non-photographic artwork.</p>
 *
 * <p>{@code factualScore} is the crawler's own transparent factual score. It
 * is not an engagement or popularity metric — this platform does not measure
 * either.</p>
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SportsNewsCard(
        String id,
        String title,
        String summary,
        String url,
        String imageUrl,
        String sourceName,
        String publisherDomain,
        Instant publishedAt,
        Instant collectedAt,
        String publishedAtConfidence,
        String sportTopic,
        String sportTopicLabel,
        boolean isBreaking,
        String breakingNewsState,
        int corroborationCount,
        String corroborationStrength,
        Double publisherReliabilityScore,
        Double eventImpactScore,
        String clusterId,
        List<String> relatedPublisherDomains,
        Double factualScore
) {
}

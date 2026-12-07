package com.earthpulse.api.intelligence.dto;

import java.time.Instant;

/**
 * An individual factual or quantitative claim extracted from a reporting source.
 * Preserves full provenance, original phrasing, publisher domain, and timestamp.
 */
public record ClaimDto(
        String claimId,
        String publisherDomain,
        String publisherName,
        String articleTitle,
        String articleUrl,
        Instant publishedAt,
        String rawStatement,
        String extractedValue,
        Double numericValue,
        boolean isOfficial
) {
}

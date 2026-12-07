package com.earthpulse.api.intelligence.dto;

import java.time.Instant;

/**
 * Coverage details for an independent publisher reporting on a cluster.
 */
public record PublisherCoverageDto(
        String domain,
        String publisherName,
        String countryCode,
        int articleCount,
        boolean isRegistered,
        Double reliabilityScore,
        Instant firstReportedAt,
        Instant latestReportedAt
) {
}

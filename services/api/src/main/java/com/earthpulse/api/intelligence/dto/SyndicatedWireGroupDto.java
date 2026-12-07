package com.earthpulse.api.intelligence.dto;

import java.util.List;

/**
 * Represents a cluster of syndicated wire copies sharing identical text or syndication IDs.
 * Counted as a single independent reporting unit.
 */
public record SyndicatedWireGroupDto(
        String syndicationClusterId,
        String originatingPublisher,
        int syndicatedCopyCount,
        List<String> syndicatingDomains,
        String sampleHeadline
) {
}

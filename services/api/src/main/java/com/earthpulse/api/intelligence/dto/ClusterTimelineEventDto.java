package com.earthpulse.api.intelligence.dto;

import java.time.Instant;

/**
 * Chronological update or verified reporting milestone within an incident cluster.
 */
public record ClusterTimelineEventDto(
        String id,
        Instant timestamp,
        String title,
        String summary,
        String eventType,
        String source,
        String sourceUrl,
        Double latitude,
        Double longitude
) {
}

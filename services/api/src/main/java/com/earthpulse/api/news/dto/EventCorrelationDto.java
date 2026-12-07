package com.earthpulse.api.news.dto;

import java.time.Instant;
import java.util.List;

/**
 * Normalized correlation linking a news article to a verified geographic intelligence event.
 * Represents an explainable, deterministic best-effort association.
 */
public record EventCorrelationDto(
        String eventId,
        String eventTitle,
        String eventCategory,
        Instant eventTime,
        double eventLatitude,
        double eventLongitude,
        String confidence,         // "STRONG_MATCH" or "POSSIBLE_MATCH"
        double score,              // deterministic ranking score in [0.0, 1.0]
        List<String> matchSignals, // list of active signal descriptions
        String explanation,        // human-readable match explanation
        Double distanceKm          // present only if both article and event have trustworthy coordinates
) {
    public static final String CONFIDENCE_STRONG = "STRONG_MATCH";
    public static final String CONFIDENCE_POSSIBLE = "POSSIBLE_MATCH";
}

package com.earthpulse.api.intelligence.dto;

import com.earthpulse.api.intelligence.model.ConfidenceLevel;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Transparent, deterministic reliability evaluation for a news publisher.
 * Missing evidence is never treated as negative evidence.
 */
public record PublisherReliabilityDto(
        String publisherId,
        String publisherName,
        String domain,
        double reliabilityScore,
        ConfidenceLevel confidence,
        String algorithmVersion,
        Map<String, Double> scoreComponents,
        List<String> evidenceSignals,
        List<String> missingEvidenceNotes,
        Instant evaluationTimestamp
) {
}

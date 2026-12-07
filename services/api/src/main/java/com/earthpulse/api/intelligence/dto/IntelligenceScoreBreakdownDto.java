package com.earthpulse.api.intelligence.dto;

import java.util.List;

/**
 * Transparent, explainable intelligence ranking score breakdown.
 * Distinguishes objective factual ranking signals from user personalization.
 */
public record IntelligenceScoreBreakdownDto(
        double totalFactualScore,
        double telemetryEvidenceScore,
        double corroborationScore,
        double publisherReliabilityScore,
        double recencyScore,
        double geographicRelevanceScore,
        double severityScore,
        double sourceDiversityScore,
        double uncertaintyDiscount,
        double personalizationBoost,
        double finalRankScore,
        List<String> contributingSignals,
        String scoringVersion
) {
}

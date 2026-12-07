package com.earthpulse.api.intelligence.dto;

import com.earthpulse.api.intelligence.model.ConfidenceLevel;

import java.util.List;

/**
 * Transparent, explainable impact evaluation computed from authentic hazard signals.
 */
public record ImpactAssessmentDto(
        double score,
        String level,
        ConfidenceLevel confidence,
        List<String> contributingSignals,
        List<String> missingDataIndicators,
        Double affectedPopulationEstimate,
        boolean hasCasualtiesReported,
        String casualtiesSummary
) {
}

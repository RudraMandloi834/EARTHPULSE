package com.earthpulse.api.intelligence.dto;

import java.util.List;

/**
 * Transparent provenance and clustering evidence explaining why disparate records were merged.
 */
public record ClusterEvidenceDto(
        String rationale,
        List<String> matchedPlaceTokens,
        String hazardCategory,
        Double geographicRadiusKm,
        Long temporalWindowHours,
        int distinctPublishersCount
) {
}

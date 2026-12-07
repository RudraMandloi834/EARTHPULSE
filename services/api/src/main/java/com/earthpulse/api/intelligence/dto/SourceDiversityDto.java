package com.earthpulse.api.intelligence.dto;

import java.util.List;

/**
 * Geographic and institutional diversity metrics for news sources covering an incident.
 */
public record SourceDiversityDto(
        double diversityScore,
        int distinctCountriesCount,
        int distinctRegionsCount,
        boolean isMultiNational,
        List<String> reportingCountries,
        List<String> sourceTypes,
        Double geographicSpreadKm
) {
}

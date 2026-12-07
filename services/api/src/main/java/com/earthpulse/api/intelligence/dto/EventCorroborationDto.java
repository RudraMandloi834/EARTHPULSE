package com.earthpulse.api.intelligence.dto;

import com.earthpulse.api.intelligence.model.CorroborationStrength;

import java.util.List;

/**
 * Corroboration intelligence for an incident cluster.
 * Strictly separates independent publisher counts from raw syndicated article volume.
 */
public record EventCorroborationDto(
        String clusterId,
        int independentPublisherCount,
        int totalArticleCount,
        int syndicatedArticleCount,
        CorroborationStrength corroborationStrength,
        double corroborationScore,
        int distinctCountriesCount,
        List<String> reportingCountries,
        List<PublisherCoverageDto> independentPublishers,
        List<SyndicatedWireGroupDto> syndicatedWireGroups,
        SourceDiversityDto sourceDiversity,
        String summaryRationale
) {
}

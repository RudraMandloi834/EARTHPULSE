package com.earthpulse.api.geo_category.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Deep-dive intelligence report for a specified geographic region (Country, State, or City).
 */
public record RegionalIntelligenceDto(
        String regionId,
        String regionType, // "COUNTRY", "STATE", "CITY"
        String name,
        String countryCode,
        Double latitude,
        Double longitude,
        long totalArticles,
        long independentPublishers,
        long corroboratedEvents,
        long breakingEvents,
        Map<String, Long> categoryDistribution,
        Map<String, Long> corroborationBreakdown,
        List<RegionalEventDto> recentEvents,
        List<String> topPublisherDomains,
        Instant latestObservedAt,
        String dataFreshness,
        String observationNotice
) {}

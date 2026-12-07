package com.earthpulse.api.geo_category.dto;

/**
 * Single temporal bucket in historical trend analysis.
 */
public record CategoryTrendPointDto(
        String timeBucket,
        long articleCount,
        long eventCount,
        long breakingEventCount
) {}

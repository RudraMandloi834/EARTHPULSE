package com.earthpulse.api.processing.dto;

import com.earthpulse.api.processing.model.GeographicScope;

import java.util.List;

/**
 * Result of geographic entity extraction and disambiguation.
 */
public record GeographicExtractionDto(
        String country,
        String countryCode,
        String stateProvince,
        String city,
        String region,
        String locality,
        Double latitude,
        Double longitude,
        double confidence,
        GeographicScope scope,
        List<String> matchedSignals
) {}

package com.earthpulse.api.discovery.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import java.util.List;

/**
 * Privacy-safe, stateless discovery request contract carrying client-side preferences
 * and explicit discovery filters without server-side user profile storage.
 */
public record PersonalizedDiscoveryRequest(
        List<String> interests,
        List<String> categories,
        List<String> countries,
        List<String> regions,
        List<String> cities,
        String country,
        String region,
        String city,
        String topic,
        String q,
        String timeRange,
        String minCorroboration,
        Boolean breakingOnly,
        Boolean developingOnly,
        String sortBy,
        String mode,
        Boolean personalized,
        Boolean deduplicate,
        Double contextLat,
        Double contextLon,
        @Min(0) Integer page,
        @Min(1) @Max(100) Integer size
) {
    public PersonalizedDiscoveryRequest {
        if (page == null) page = 0;
        if (size == null) size = 20;
        if (personalized == null) personalized = true;
        if (deduplicate == null) deduplicate = true;
    }
}

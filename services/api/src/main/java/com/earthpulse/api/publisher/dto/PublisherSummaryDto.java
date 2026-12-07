package com.earthpulse.api.publisher.dto;

import java.util.Map;

public record PublisherSummaryDto(
        long totalPublishers,
        long activePublishers,
        long allowedPublishers,
        long restrictedPublishers,
        long uncertainPublishers,
        long healthySources,
        long unavailableSources,
        Map<String, Long> publishersByCountry,
        Map<String, Long> sourcesByMethod
) {
}

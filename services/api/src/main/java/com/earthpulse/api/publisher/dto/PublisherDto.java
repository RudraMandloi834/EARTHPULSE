package com.earthpulse.api.publisher.dto;

import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.model.CoverageScope;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public record PublisherDto(
        UUID id,
        String name,
        String canonicalDomain,
        String websiteUrl,
        String country,
        String countryCode,
        String region,
        String language,
        PublisherType publisherType,
        CoverageScope coverageScope,
        String topicCategories,
        Double trustScore,
        boolean active,
        PolicyEligibility eligibilityStatus,
        HealthStatus healthStatus,
        String robotsStatus,
        String termsUrl,
        Instant lastHealthCheckAt,
        int totalSources,
        List<PublisherSourceDto> sources,
        Instant createdAt,
        Instant updatedAt
) {
    public static PublisherDto fromEntity(PublisherEntity entity) {
        if (entity == null) return null;
        List<PublisherSourceDto> srcDtos = entity.getSources() != null
                ? entity.getSources().stream().map(PublisherSourceDto::fromEntity).toList()
                : Collections.emptyList();

        return new PublisherDto(
                entity.getId(),
                entity.getName(),
                entity.getCanonicalDomain(),
                entity.getWebsiteUrl(),
                entity.getCountry(),
                entity.getCountryCode(),
                entity.getRegion(),
                entity.getLanguage(),
                entity.getPublisherType(),
                entity.getCoverageScope(),
                entity.getTopicCategories(),
                entity.getTrustScore(),
                entity.isActive(),
                entity.getEligibilityStatus(),
                entity.getHealthStatus(),
                entity.getRobotsStatus(),
                entity.getTermsUrl(),
                entity.getLastHealthCheckAt(),
                srcDtos.size(),
                srcDtos,
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}

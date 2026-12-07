package com.earthpulse.api.publisher.dto;

import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;

import java.time.Instant;
import java.util.UUID;

public record PublisherSourceDto(
        UUID id,
        UUID publisherId,
        String sourceName,
        AccessMethod sourceType,
        String sourceUrl,
        String category,
        PolicyEligibility eligibilityStatus,
        HealthStatus healthStatus,
        boolean active,
        Instant lastCheckedAt,
        Instant lastSuccessAt,
        Instant lastArticleAt,
        int failureCount,
        Instant cooldownUntil
) {
    public static PublisherSourceDto fromEntity(PublisherSourceEntity entity) {
        if (entity == null) return null;
        return new PublisherSourceDto(
                entity.getId(),
                entity.getPublisher() != null ? entity.getPublisher().getId() : null,
                entity.getSourceName(),
                entity.getSourceType(),
                entity.getSourceUrl(),
                entity.getCategory(),
                entity.getEligibilityStatus(),
                entity.getHealthStatus(),
                entity.isActive(),
                entity.getLastCheckedAt(),
                entity.getLastSuccessAt(),
                entity.getLastArticleAt(),
                entity.getFailureCount(),
                entity.getCooldownUntil()
        );
    }
}

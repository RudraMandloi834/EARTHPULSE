package com.earthpulse.api.publisher.dto;

import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.HealthStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PublisherHealthDto(
        UUID publisherId,
        String publisherName,
        String canonicalDomain,
        HealthStatus overallHealth,
        Instant lastHealthCheckAt,
        List<SourceHealthItemDto> sources
) {
    public record SourceHealthItemDto(
            UUID sourceId,
            String sourceName,
            AccessMethod sourceType,
            String sourceUrl,
            HealthStatus healthStatus,
            Instant lastCheckedAt,
            Instant lastSuccessAt,
            int failureCount,
            boolean inCooldown,
            Instant cooldownUntil,
            Integer lastHttpStatus,
            Long lastResponseTimeMs,
            String lastErrorMessage
    ) {}
}

package com.earthpulse.api.events.dto;

import com.earthpulse.api.events.EventEntity;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

/**
 * Public REST representation for an intelligence event.
 */
public record EventResponse(
        String id,
        String title,
        String summary,
        String category,
        String severity,
        String veracity,
        double latitude,
        double longitude,
        Double altitudeMeters,
        Instant eventTime,
        Instant publishedAt,
        Instant retrievedAt,
        String sourceName,
        String sourceUrl,
        @JsonProperty("isSimulatedDemo")
        boolean isSimulatedDemo,
        String eventType,
        String lifecycleStatus,
        Instant validFrom,
        Instant validUntil,
        Instant scheduledTime,
        String rawSeverity,
        Double measurementValue,
        String measurementUnit
) {
    public static EventResponse fromEntity(EventEntity entity) {
        return new EventResponse(
                entity.getId(),
                entity.getTitle(),
                entity.getSummary(),
                entity.getCategory().getKey(),
                entity.getSeverity().getKey(),
                entity.getVeracity() != null ? entity.getVeracity().getKey() : "UNVERIFIED",
                entity.getLatitude() != null ? entity.getLatitude() : 0.0,
                entity.getLongitude() != null ? entity.getLongitude() : 0.0,
                entity.getAltitudeMeters(),
                entity.getEventTime(),
                entity.getPublishedAt(),
                entity.getRetrievedAt(),
                entity.getSourceName(),
                entity.getSourceUrl(),
                entity.isSimulatedDemo(),
                entity.getEventType(),
                entity.getLifecycleStatus(),
                entity.getValidFrom(),
                entity.getValidUntil(),
                entity.getScheduledTime(),
                entity.getRawSeverity(),
                entity.getMeasurementValue(),
                entity.getMeasurementUnit()
        );
    }
}

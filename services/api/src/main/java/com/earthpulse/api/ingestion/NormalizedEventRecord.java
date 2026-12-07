package com.earthpulse.api.ingestion;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;

import java.time.Instant;

/**
 * Normalized internal event representation parsed from an upstream source feed.
 * Performs rigorous coordinate and mandatory field validation.
 */
public record NormalizedEventRecord(
        String sourceId,
        String externalId,
        String title,
        String summary,
        EventCategory category,
        EventSeverity severity,
        VeracityTier veracity,
        double latitude,
        double longitude,
        Double altitudeMeters,
        Instant eventTime,
        Instant publishedAt,
        String sourceName,
        String sourceUrl,
        String eventType,
        String lifecycleStatus,
        Instant validFrom,
        Instant validUntil,
        Instant scheduledTime,
        String rawSeverity,
        Double measurementValue,
        String measurementUnit
) {
    public NormalizedEventRecord {
        if (sourceId == null || sourceId.isBlank()) {
            throw new IllegalArgumentException("sourceId cannot be blank");
        }
        if (externalId == null || externalId.isBlank()) {
            throw new IllegalArgumentException("externalId cannot be blank");
        }
        if (title == null || title.isBlank()) {
            throw new IllegalArgumentException("title cannot be blank");
        }
        if (category == null) {
            throw new IllegalArgumentException("category cannot be null");
        }
        if (severity == null) {
            throw new IllegalArgumentException("severity cannot be null");
        }
        if (veracity == null) {
            throw new IllegalArgumentException("veracity cannot be null");
        }
        if (latitude < -90.0 || latitude > 90.0) {
            throw new IllegalArgumentException("Invalid latitude: " + latitude);
        }
        if (longitude < -180.0 || longitude > 180.0) {
            throw new IllegalArgumentException("Invalid longitude: " + longitude);
        }
        if (eventTime == null) {
            throw new IllegalArgumentException("eventTime cannot be null");
        }
        if (sourceName == null || sourceName.isBlank()) {
            throw new IllegalArgumentException("sourceName cannot be blank");
        }
        if (lifecycleStatus == null || lifecycleStatus.isBlank()) {
            lifecycleStatus = "ACTIVE";
        }
    }

    /**
     * Backward-compatible constructor for adapters providing standard incident fields.
     */
    public NormalizedEventRecord(
            String sourceId,
            String externalId,
            String title,
            String summary,
            EventCategory category,
            EventSeverity severity,
            VeracityTier veracity,
            double latitude,
            double longitude,
            Double altitudeMeters,
            Instant eventTime,
            Instant publishedAt,
            String sourceName,
            String sourceUrl
    ) {
        this(sourceId, externalId, title, summary, category, severity, veracity, latitude, longitude,
                altitudeMeters, eventTime, publishedAt, sourceName, sourceUrl,
                null, "ACTIVE", null, null, null, null, null, null);
    }
}

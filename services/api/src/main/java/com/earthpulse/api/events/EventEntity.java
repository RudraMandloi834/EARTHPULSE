package com.earthpulse.api.events;

import com.earthpulse.api.config.SpatialConfig;
import jakarta.persistence.*;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.locationtech.jts.geom.Point;
import org.springframework.data.domain.Persistable;

import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "events")
public class EventEntity implements Persistable<String> {

    @Id
    @Column(name = "id", length = 64, nullable = false, updatable = false)
    private String id;

    @Transient
    private boolean newEntity = true;

    @NotBlank
    @Column(name = "title", length = 255, nullable = false)
    private String title;

    @NotBlank
    @Column(name = "summary", columnDefinition = "TEXT", nullable = false)
    private String summary;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "category", length = 32, nullable = false)
    private EventCategory category;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "severity", length = 16, nullable = false)
    private EventSeverity severity;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "veracity", length = 16, nullable = false)
    private VeracityTier veracity;

    @NotNull
    @DecimalMin("-90.0")
    @DecimalMax("90.0")
    @Column(name = "latitude", nullable = false)
    private Double latitude;

    @NotNull
    @DecimalMin("-180.0")
    @DecimalMax("180.0")
    @Column(name = "longitude", nullable = false)
    private Double longitude;

    @Column(name = "altitude_meters")
    private Double altitudeMeters;

    /**
     * WGS84 Spatial Point (SRID 4326).
     * Coordinate convention: Point(x = longitude, y = latitude).
     */
    @NotNull
    @Column(name = "location", columnDefinition = "geometry(Point,4326)", nullable = false)
    private Point location;

    @NotNull
    @Column(name = "event_time", nullable = false)
    private Instant eventTime;

    @Column(name = "published_at")
    private Instant publishedAt;

    @NotNull
    @Column(name = "retrieved_at", nullable = false)
    private Instant retrievedAt;

    @NotBlank
    @Column(name = "source_name", length = 255, nullable = false)
    private String sourceName;

    @Column(name = "source_url", length = 1024)
    private String sourceUrl;

    @Column(name = "source_id", length = 64)
    private String sourceId;

    @Column(name = "external_id", length = 255)
    private String externalId;

    @Column(name = "simulated_demo", nullable = false)
    private boolean simulatedDemo = false;

    @Column(name = "event_type", length = 64)
    private String eventType;

    @Column(name = "lifecycle_status", length = 32, nullable = false)
    private String lifecycleStatus = "ACTIVE";

    @Column(name = "valid_from")
    private Instant validFrom;

    @Column(name = "valid_until")
    private Instant validUntil;

    @Column(name = "scheduled_time")
    private Instant scheduledTime;

    @Column(name = "raw_severity", length = 64)
    private String rawSeverity;

    @Column(name = "measurement_value")
    private Double measurementValue;

    @Column(name = "measurement_unit", length = 32)
    private String measurementUnit;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public EventEntity() {
    }

    public EventEntity(
            String id,
            String title,
            String summary,
            EventCategory category,
            EventSeverity severity,
            VeracityTier veracity,
            Double latitude,
            Double longitude,
            Double altitudeMeters,
            Instant eventTime,
            Instant publishedAt,
            Instant retrievedAt,
            String sourceName,
            String sourceUrl,
            boolean simulatedDemo
    ) {
        this(id, title, summary, category, severity, veracity, latitude, longitude, altitudeMeters,
                eventTime, publishedAt, retrievedAt, sourceName, sourceUrl, null, null, simulatedDemo);
    }

    public EventEntity(
            String id,
            String title,
            String summary,
            EventCategory category,
            EventSeverity severity,
            VeracityTier veracity,
            Double latitude,
            Double longitude,
            Double altitudeMeters,
            Instant eventTime,
            Instant publishedAt,
            Instant retrievedAt,
            String sourceName,
            String sourceUrl,
            String sourceId,
            String externalId,
            boolean simulatedDemo
    ) {
        this(id, title, summary, category, severity, veracity, latitude, longitude, altitudeMeters,
                eventTime, publishedAt, retrievedAt, sourceName, sourceUrl, sourceId, externalId, simulatedDemo,
                null, "ACTIVE", null, null, null, null, null, null);
    }

    public EventEntity(
            String id,
            String title,
            String summary,
            EventCategory category,
            EventSeverity severity,
            VeracityTier veracity,
            Double latitude,
            Double longitude,
            Double altitudeMeters,
            Instant eventTime,
            Instant publishedAt,
            Instant retrievedAt,
            String sourceName,
            String sourceUrl,
            String sourceId,
            String externalId,
            boolean simulatedDemo,
            String eventType,
            String lifecycleStatus,
            Instant validFrom,
            Instant validUntil,
            Instant scheduledTime,
            String rawSeverity,
            Double measurementValue,
            String measurementUnit
    ) {
        this.id = id;
        this.title = title;
        this.summary = summary;
        this.category = category;
        this.severity = severity;
        this.veracity = veracity;
        this.latitude = latitude;
        this.longitude = longitude;
        this.altitudeMeters = altitudeMeters;
        this.eventTime = eventTime;
        this.publishedAt = publishedAt;
        this.retrievedAt = retrievedAt;
        this.sourceName = sourceName;
        this.sourceUrl = sourceUrl;
        this.sourceId = sourceId;
        this.externalId = externalId;
        this.simulatedDemo = simulatedDemo;
        this.eventType = eventType;
        this.lifecycleStatus = lifecycleStatus != null ? lifecycleStatus : "ACTIVE";
        this.validFrom = validFrom;
        this.validUntil = validUntil;
        this.scheduledTime = scheduledTime;
        this.rawSeverity = rawSeverity;
        this.measurementValue = measurementValue;
        this.measurementUnit = measurementUnit;
        this.location = (longitude != null && latitude != null)
                ? SpatialConfig.createPoint(longitude, latitude)
                : null;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (retrievedAt == null) retrievedAt = now;
        if (location == null && longitude != null && latitude != null) {
            location = SpatialConfig.createPoint(longitude, latitude);
        }
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
        if (longitude != null && latitude != null) {
            location = SpatialConfig.createPoint(longitude, latitude);
        }
    }

    // Getters and Setters

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public EventCategory getCategory() {
        return category;
    }

    public void setCategory(EventCategory category) {
        this.category = category;
    }

    public EventSeverity getSeverity() {
        return severity;
    }

    public void setSeverity(EventSeverity severity) {
        this.severity = severity;
    }

    public VeracityTier getVeracity() {
        return veracity;
    }

    public void setVeracity(VeracityTier veracity) {
        this.veracity = veracity;
    }

    public Double getLatitude() {
        return latitude;
    }

    public void setLatitude(Double latitude) {
        this.latitude = latitude;
    }

    public Double getLongitude() {
        return longitude;
    }

    public void setLongitude(Double longitude) {
        this.longitude = longitude;
    }

    public Double getAltitudeMeters() {
        return altitudeMeters;
    }

    public void setAltitudeMeters(Double altitudeMeters) {
        this.altitudeMeters = altitudeMeters;
    }

    public Point getLocation() {
        return location;
    }

    public void setLocation(Point location) {
        this.location = location;
    }

    public Instant getEventTime() {
        return eventTime;
    }

    public void setEventTime(Instant eventTime) {
        this.eventTime = eventTime;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public Instant getRetrievedAt() {
        return retrievedAt;
    }

    public void setRetrievedAt(Instant retrievedAt) {
        this.retrievedAt = retrievedAt;
    }

    public String getSourceName() {
        return sourceName;
    }

    public void setSourceName(String sourceName) {
        this.sourceName = sourceName;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public void setSourceUrl(String sourceUrl) {
        this.sourceUrl = sourceUrl;
    }

    public String getSourceId() {
        return sourceId;
    }

    public void setSourceId(String sourceId) {
        this.sourceId = sourceId;
    }

    public String getExternalId() {
        return externalId;
    }

    public void setExternalId(String externalId) {
        this.externalId = externalId;
    }

    public boolean isSimulatedDemo() {
        return simulatedDemo;
    }

    public void setSimulatedDemo(boolean simulatedDemo) {
        this.simulatedDemo = simulatedDemo;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getLifecycleStatus() {
        return lifecycleStatus;
    }

    public void setLifecycleStatus(String lifecycleStatus) {
        this.lifecycleStatus = lifecycleStatus;
    }

    public Instant getValidFrom() {
        return validFrom;
    }

    public void setValidFrom(Instant validFrom) {
        this.validFrom = validFrom;
    }

    public Instant getValidUntil() {
        return validUntil;
    }

    public void setValidUntil(Instant validUntil) {
        this.validUntil = validUntil;
    }

    public Instant getScheduledTime() {
        return scheduledTime;
    }

    public void setScheduledTime(Instant scheduledTime) {
        this.scheduledTime = scheduledTime;
    }

    public String getRawSeverity() {
        return rawSeverity;
    }

    public void setRawSeverity(String rawSeverity) {
        this.rawSeverity = rawSeverity;
    }

    public Double getMeasurementValue() {
        return measurementValue;
    }

    public void setMeasurementValue(Double measurementValue) {
        this.measurementValue = measurementValue;
    }

    public String getMeasurementUnit() {
        return measurementUnit;
    }

    public void setMeasurementUnit(String measurementUnit) {
        this.measurementUnit = measurementUnit;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    @PostLoad
    @PostPersist
    void markPersisted() {
        this.newEntity = false;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        EventEntity that = (EventEntity) o;
        return Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(id);
    }
}

package com.earthpulse.api.ingestion;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.Objects;

/**
 * Operational tracking entity for external data ingestion feeds.
 * Records last execution, health status, and ingestion volume metrics.
 */
@Entity
@Table(name = "ingestion_source_status")
public class IngestionSourceStatusEntity {

    @Id
    @Column(name = "source_id", length = 64, nullable = false)
    private String sourceId;

    @Column(name = "source_name", length = 255, nullable = false)
    private String sourceName;

    @Column(name = "enabled", nullable = false)
    private boolean enabled = true;

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_success_at")
    private Instant lastSuccessAt;

    @Column(name = "last_status", length = 32, nullable = false)
    private String lastStatus = "IDLE";

    @Column(name = "last_error_message", length = 1024)
    private String lastErrorMessage;

    @Column(name = "events_ingested_count", nullable = false)
    private long eventsIngestedCount = 0;

    @Column(name = "events_updated_count", nullable = false)
    private long eventsUpdatedCount = 0;

    @Column(name = "consecutive_failures", nullable = false)
    private int consecutiveFailures = 0;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public IngestionSourceStatusEntity() {
    }

    public IngestionSourceStatusEntity(String sourceId, String sourceName, boolean enabled) {
        this.sourceId = sourceId;
        this.sourceName = sourceName;
        this.enabled = enabled;
        this.lastStatus = "IDLE";
        this.updatedAt = Instant.now();
    }

    @PrePersist
    @PreUpdate
    protected void onPersist() {
        this.updatedAt = Instant.now();
    }

    // Getters and Setters

    public String getSourceId() {
        return sourceId;
    }

    public void setSourceId(String sourceId) {
        this.sourceId = sourceId;
    }

    public String getSourceName() {
        return sourceName;
    }

    public void setSourceName(String sourceName) {
        this.sourceName = sourceName;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public void setLastAttemptAt(Instant lastAttemptAt) {
        this.lastAttemptAt = lastAttemptAt;
    }

    public Instant getLastSuccessAt() {
        return lastSuccessAt;
    }

    public void setLastSuccessAt(Instant lastSuccessAt) {
        this.lastSuccessAt = lastSuccessAt;
    }

    public String getLastStatus() {
        return lastStatus;
    }

    public void setLastStatus(String lastStatus) {
        this.lastStatus = lastStatus;
    }

    public String getLastErrorMessage() {
        return lastErrorMessage;
    }

    public void setLastErrorMessage(String lastErrorMessage) {
        this.lastErrorMessage = lastErrorMessage;
    }

    public long getEventsIngestedCount() {
        return eventsIngestedCount;
    }

    public void setEventsIngestedCount(long eventsIngestedCount) {
        this.eventsIngestedCount = eventsIngestedCount;
    }

    public long getEventsUpdatedCount() {
        return eventsUpdatedCount;
    }

    public void setEventsUpdatedCount(long eventsUpdatedCount) {
        this.eventsUpdatedCount = eventsUpdatedCount;
    }

    public int getConsecutiveFailures() {
        return consecutiveFailures;
    }

    public void setConsecutiveFailures(int consecutiveFailures) {
        this.consecutiveFailures = consecutiveFailures;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        IngestionSourceStatusEntity that = (IngestionSourceStatusEntity) o;
        return Objects.equals(sourceId, that.sourceId);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(sourceId);
    }
}

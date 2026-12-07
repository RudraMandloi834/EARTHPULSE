package com.earthpulse.api.publisher.entity;

import com.earthpulse.api.publisher.model.HealthStatus;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "publisher_health_checks")
public class PublisherHealthCheckEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "publisher_id", nullable = false)
    private UUID publisherId;

    @Column(name = "source_id", nullable = false)
    private UUID sourceId;

    @Column(name = "checked_at", nullable = false)
    private Instant checkedAt = Instant.now();

    @Column(name = "http_status")
    private Integer httpStatus;

    @Column(name = "response_time_ms")
    private Long responseTimeMs;

    @Column(name = "success", nullable = false)
    private boolean success;

    @Enumerated(EnumType.STRING)
    @Column(name = "health_status", nullable = false, length = 32)
    private HealthStatus healthStatus;

    @Column(name = "error_message", length = 1024)
    private String errorMessage;

    @Column(name = "articles_discovered_count", nullable = false)
    private int articlesDiscoveredCount = 0;

    @Column(name = "latest_article_timestamp")
    private Instant latestArticleTimestamp;

    public PublisherHealthCheckEntity() {
    }

    public PublisherHealthCheckEntity(
            UUID publisherId,
            UUID sourceId,
            Integer httpStatus,
            Long responseTimeMs,
            boolean success,
            HealthStatus healthStatus,
            String errorMessage,
            int articlesDiscoveredCount,
            Instant latestArticleTimestamp
    ) {
        this.publisherId = publisherId;
        this.sourceId = sourceId;
        this.checkedAt = Instant.now();
        this.httpStatus = httpStatus;
        this.responseTimeMs = responseTimeMs;
        this.success = success;
        this.healthStatus = healthStatus;
        this.errorMessage = errorMessage;
        this.articlesDiscoveredCount = articlesDiscoveredCount;
        this.latestArticleTimestamp = latestArticleTimestamp;
    }

    // Getters and Setters

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getPublisherId() {
        return publisherId;
    }

    public void setPublisherId(UUID publisherId) {
        this.publisherId = publisherId;
    }

    public UUID getSourceId() {
        return sourceId;
    }

    public void setSourceId(UUID sourceId) {
        this.sourceId = sourceId;
    }

    public Instant getCheckedAt() {
        return checkedAt;
    }

    public void setCheckedAt(Instant checkedAt) {
        this.checkedAt = checkedAt;
    }

    public Integer getHttpStatus() {
        return httpStatus;
    }

    public void setHttpStatus(Integer httpStatus) {
        this.httpStatus = httpStatus;
    }

    public Long getResponseTimeMs() {
        return responseTimeMs;
    }

    public void setResponseTimeMs(Long responseTimeMs) {
        this.responseTimeMs = responseTimeMs;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public HealthStatus getHealthStatus() {
        return healthStatus;
    }

    public void setHealthStatus(HealthStatus healthStatus) {
        this.healthStatus = healthStatus;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public int getArticlesDiscoveredCount() {
        return articlesDiscoveredCount;
    }

    public void setArticlesDiscoveredCount(int articlesDiscoveredCount) {
        this.articlesDiscoveredCount = articlesDiscoveredCount;
    }

    public Instant getLatestArticleTimestamp() {
        return latestArticleTimestamp;
    }

    public void setLatestArticleTimestamp(Instant latestArticleTimestamp) {
        this.latestArticleTimestamp = latestArticleTimestamp;
    }
}

package com.earthpulse.api.publisher.entity;

import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "publisher_sources", uniqueConstraints = {
        @UniqueConstraint(name = "uq_publisher_source_url", columnNames = {"publisher_id", "source_url"})
})
public class PublisherSourceEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "publisher_id", nullable = false)
    private PublisherEntity publisher;

    @Column(name = "source_name", nullable = false)
    private String sourceName;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 32)
    private AccessMethod sourceType = AccessMethod.RSS;

    @Column(name = "source_url", nullable = false, length = 2048)
    private String sourceUrl;

    @Column(name = "category", length = 64)
    private String category;

    @Enumerated(EnumType.STRING)
    @Column(name = "eligibility_status", nullable = false, length = 32)
    private PolicyEligibility eligibilityStatus = PolicyEligibility.UNCERTAIN;

    @Enumerated(EnumType.STRING)
    @Column(name = "health_status", nullable = false, length = 32)
    private HealthStatus healthStatus = HealthStatus.UNKNOWN;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Column(name = "last_checked_at")
    private Instant lastCheckedAt;

    @Column(name = "last_success_at")
    private Instant lastSuccessAt;

    @Column(name = "last_article_at")
    private Instant lastArticleAt;

    @Column(name = "failure_count", nullable = false)
    private int failureCount = 0;

    @Column(name = "cooldown_until")
    private Instant cooldownUntil;

    @Column(name = "next_fetch_at")
    private Instant nextFetchAt = Instant.now();

    @Column(name = "last_attempt_at")
    private Instant lastAttemptAt;

    @Column(name = "last_http_status")
    private Integer lastHttpStatus;

    @Column(name = "last_fetch_duration_ms")
    private Long lastFetchDurationMs;

    @Column(name = "last_article_count", nullable = false)
    private int lastArticleCount = 0;

    @Column(name = "current_etag")
    private String currentEtag;

    @Column(name = "current_last_modified")
    private String currentLastModified;

    @Column(name = "next_cursor", length = 512)
    private String nextCursor;

    @Column(name = "lease_id", length = 64)
    private String leaseId;

    @Column(name = "lease_acquired_at")
    private Instant leaseAcquiredAt;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "fetch_interval_minutes", nullable = false)
    private int fetchIntervalMinutes = 15;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    private String metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public PublisherSourceEntity() {
    }

    public PublisherSourceEntity(
            PublisherEntity publisher,
            String sourceName,
            AccessMethod sourceType,
            String sourceUrl,
            String category
    ) {
        this.publisher = publisher;
        this.sourceName = sourceName;
        this.sourceType = sourceType != null ? sourceType : AccessMethod.RSS;
        this.sourceUrl = sourceUrl;
        this.category = category;
    }

    public PublisherSourceEntity(
            UUID publisherId,
            String sourceUrl,
            AccessMethod sourceType
    ) {
        if (publisherId != null) {
            this.publisher = new PublisherEntity();
            this.publisher.setId(publisherId);
        }
        this.sourceName = sourceUrl;
        this.sourceType = sourceType != null ? sourceType : AccessMethod.RSS;
        this.sourceUrl = sourceUrl;
    }

    @Transient
    public UUID getPublisherId() {
        return publisher != null ? publisher.getId() : null;
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public boolean isInCooldown() {
        return cooldownUntil != null && Instant.now().isBefore(cooldownUntil);
    }

    // Getters and Setters

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public PublisherEntity getPublisher() {
        return publisher;
    }

    public void setPublisher(PublisherEntity publisher) {
        this.publisher = publisher;
    }

    public String getSourceName() {
        return sourceName;
    }

    public void setSourceName(String sourceName) {
        this.sourceName = sourceName;
    }

    public AccessMethod getSourceType() {
        return sourceType;
    }

    public void setSourceType(AccessMethod sourceType) {
        this.sourceType = sourceType;
    }

    public String getSourceUrl() {
        return sourceUrl;
    }

    public void setSourceUrl(String sourceUrl) {
        this.sourceUrl = sourceUrl;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category;
    }

    public PolicyEligibility getEligibilityStatus() {
        return eligibilityStatus;
    }

    public void setEligibilityStatus(PolicyEligibility eligibilityStatus) {
        this.eligibilityStatus = eligibilityStatus;
    }

    public HealthStatus getHealthStatus() {
        return healthStatus;
    }

    public void setHealthStatus(HealthStatus healthStatus) {
        this.healthStatus = healthStatus;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public Instant getLastCheckedAt() {
        return lastCheckedAt;
    }

    public void setLastCheckedAt(Instant lastCheckedAt) {
        this.lastCheckedAt = lastCheckedAt;
    }

    public Instant getLastSuccessAt() {
        return lastSuccessAt;
    }

    public void setLastSuccessAt(Instant lastSuccessAt) {
        this.lastSuccessAt = lastSuccessAt;
    }

    public Instant getLastArticleAt() {
        return lastArticleAt;
    }

    public void setLastArticleAt(Instant lastArticleAt) {
        this.lastArticleAt = lastArticleAt;
    }

    public int getFailureCount() {
        return failureCount;
    }

    public void setFailureCount(int failureCount) {
        this.failureCount = failureCount;
    }

    public Instant getCooldownUntil() {
        return cooldownUntil;
    }

    public void setCooldownUntil(Instant cooldownUntil) {
        this.cooldownUntil = cooldownUntil;
    }

    public Instant getNextFetchAt() {
        return nextFetchAt;
    }

    public void setNextFetchAt(Instant nextFetchAt) {
        this.nextFetchAt = nextFetchAt;
    }

    public Instant getLastAttemptAt() {
        return lastAttemptAt;
    }

    public void setLastAttemptAt(Instant lastAttemptAt) {
        this.lastAttemptAt = lastAttemptAt;
    }

    public Integer getLastHttpStatus() {
        return lastHttpStatus;
    }

    public void setLastHttpStatus(Integer lastHttpStatus) {
        this.lastHttpStatus = lastHttpStatus;
    }

    public Long getLastFetchDurationMs() {
        return lastFetchDurationMs;
    }

    public void setLastFetchDurationMs(Long lastFetchDurationMs) {
        this.lastFetchDurationMs = lastFetchDurationMs;
    }

    public int getLastArticleCount() {
        return lastArticleCount;
    }

    public void setLastArticleCount(int lastArticleCount) {
        this.lastArticleCount = lastArticleCount;
    }

    public String getCurrentEtag() {
        return currentEtag;
    }

    public void setCurrentEtag(String currentEtag) {
        this.currentEtag = currentEtag;
    }

    public String getCurrentLastModified() {
        return currentLastModified;
    }

    public void setCurrentLastModified(String currentLastModified) {
        this.currentLastModified = currentLastModified;
    }

    public String getNextCursor() {
        return nextCursor;
    }

    public void setNextCursor(String nextCursor) {
        this.nextCursor = nextCursor;
    }

    public String getLeaseId() {
        return leaseId;
    }

    public void setLeaseId(String leaseId) {
        this.leaseId = leaseId;
    }

    public Instant getLeaseAcquiredAt() {
        return leaseAcquiredAt;
    }

    public void setLeaseAcquiredAt(Instant leaseAcquiredAt) {
        this.leaseAcquiredAt = leaseAcquiredAt;
    }

    public Instant getLeaseExpiresAt() {
        return leaseExpiresAt;
    }

    public void setLeaseExpiresAt(Instant leaseExpiresAt) {
        this.leaseExpiresAt = leaseExpiresAt;
    }

    public int getFetchIntervalMinutes() {
        return fetchIntervalMinutes;
    }

    public void setFetchIntervalMinutes(int fetchIntervalMinutes) {
        this.fetchIntervalMinutes = fetchIntervalMinutes;
    }

    public boolean isLeased(Instant now) {
        return leaseExpiresAt != null && leaseExpiresAt.isAfter(now);
    }

    public String getMetadata() {
        return metadata;
    }

    public void setMetadata(String metadata) {
        this.metadata = metadata;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}

package com.earthpulse.api.collection.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA Entity representing a deduplicated collected news article metadata record.
 * Stores article metadata, canonical attribution, and hashes without storing full copyrighted bodies.
 */
@Entity
@Table(name = "collected_articles", uniqueConstraints = {
        @UniqueConstraint(name = "uq_collected_article_source_url", columnNames = {"source_id", "normalized_url_hash"})
})
public class CollectedArticleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "publisher_id", nullable = false)
    private UUID publisherId;

    @Column(name = "source_id", nullable = false)
    private UUID sourceId;

    @Column(name = "canonical_url", nullable = false, length = 2048)
    private String canonicalUrl;

    @Column(name = "normalized_url_hash", nullable = false, length = 64)
    private String normalizedUrlHash;

    @Column(name = "title", nullable = false, length = 1024)
    private String title;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "author", length = 255)
    private String author;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "collected_at", nullable = false)
    private Instant collectedAt = Instant.now();

    @Column(name = "content_fingerprint", length = 64)
    private String contentFingerprint;

    @Column(name = "language", length = 16)
    private String language = "en";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_metadata", columnDefinition = "jsonb")
    private String rawMetadata;

    @Column(name = "processing_status", nullable = false, length = 32)
    private String processingStatus = "PENDING";

    @Column(name = "processing_lease_id", length = 64)
    private String processingLeaseId;

    @Column(name = "processing_lease_expires_at")
    private Instant processingLeaseExpiresAt;

    @Column(name = "processed_at")
    private Instant processedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public CollectedArticleEntity() {
    }

    public CollectedArticleEntity(
            UUID publisherId,
            UUID sourceId,
            String canonicalUrl,
            String normalizedUrlHash,
            String title,
            String description,
            String author,
            Instant publishedAt,
            String contentFingerprint,
            String language,
            String rawMetadata
    ) {
        this.publisherId = publisherId;
        this.sourceId = sourceId;
        this.canonicalUrl = canonicalUrl;
        this.normalizedUrlHash = normalizedUrlHash;
        this.title = title;
        this.description = description;
        this.author = author;
        this.publishedAt = publishedAt;
        this.contentFingerprint = contentFingerprint;
        this.language = language != null ? language : "en";
        this.rawMetadata = rawMetadata;
        this.collectedAt = Instant.now();
        this.createdAt = Instant.now();
    }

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

    public String getCanonicalUrl() {
        return canonicalUrl;
    }

    public void setCanonicalUrl(String canonicalUrl) {
        this.canonicalUrl = canonicalUrl;
    }

    public String getNormalizedUrlHash() {
        return normalizedUrlHash;
    }

    public void setNormalizedUrlHash(String normalizedUrlHash) {
        this.normalizedUrlHash = normalizedUrlHash;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public Instant getPublishedAt() {
        return publishedAt;
    }

    public void setPublishedAt(Instant publishedAt) {
        this.publishedAt = publishedAt;
    }

    public Instant getCollectedAt() {
        return collectedAt;
    }

    public void setCollectedAt(Instant collectedAt) {
        this.collectedAt = collectedAt;
    }

    public String getContentFingerprint() {
        return contentFingerprint;
    }

    public void setContentFingerprint(String contentFingerprint) {
        this.contentFingerprint = contentFingerprint;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getRawMetadata() {
        return rawMetadata;
    }

    public void setRawMetadata(String rawMetadata) {
        this.rawMetadata = rawMetadata;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public String getProcessingStatus() {
        return processingStatus;
    }

    public void setProcessingStatus(String processingStatus) {
        this.processingStatus = processingStatus;
    }

    public String getProcessingLeaseId() {
        return processingLeaseId;
    }

    public void setProcessingLeaseId(String processingLeaseId) {
        this.processingLeaseId = processingLeaseId;
    }

    public Instant getProcessingLeaseExpiresAt() {
        return processingLeaseExpiresAt;
    }

    public void setProcessingLeaseExpiresAt(Instant processingLeaseExpiresAt) {
        this.processingLeaseExpiresAt = processingLeaseExpiresAt;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public void setProcessedAt(Instant processedAt) {
        this.processedAt = processedAt;
    }
}

package com.earthpulse.api.processing.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA Entity storing the fully processed, normalized, and categorized article record.
 * Contains extracted geographic loci, multi-label category confidences, syndication links,
 * and data quality tracking.
 */
@Entity
@Table(name = "processed_articles", uniqueConstraints = {
        @UniqueConstraint(name = "uq_processed_article_collected", columnNames = {"collected_article_id"})
})
public class ProcessedArticleEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "collected_article_id", nullable = false)
    private UUID collectedArticleId;

    @Column(name = "publisher_id", nullable = false)
    private UUID publisherId;

    @Column(name = "source_id", nullable = false)
    private UUID sourceId;

    @Column(name = "canonical_url", nullable = false, length = 2048)
    private String canonicalUrl;

    @Column(name = "title", nullable = false, length = 1024)
    private String title;

    @Column(name = "summary", columnDefinition = "text")
    private String summary;

    @Column(name = "author", length = 255)
    private String author;

    @Column(name = "normalized_published_at")
    private Instant normalizedPublishedAt;

    @Column(name = "published_at_confidence", nullable = false, length = 32)
    private String publishedAtConfidence = "EXACT";

    @Column(name = "published_at_source", nullable = false, length = 64)
    private String publishedAtSource = "PROVIDER_TIMESTAMP";

    @Column(name = "language", nullable = false, length = 16)
    private String language = "en";

    @Column(name = "language_confidence", nullable = false)
    private double languageConfidence = 1.0;

    @Column(name = "is_english", nullable = false)
    private boolean isEnglish = true;

    @Column(name = "primary_category", nullable = false, length = 64)
    private String primaryCategory;

    @Column(name = "primary_category_confidence", nullable = false)
    private double primaryCategoryConfidence;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "matched_categories", columnDefinition = "jsonb")
    private String matchedCategories;

    @Column(name = "country", length = 128)
    private String country;

    @Column(name = "country_code", length = 8)
    private String countryCode;

    @Column(name = "state_province", length = 128)
    private String stateProvince;

    @Column(name = "city", length = 128)
    private String city;

    @Column(name = "region", length = 128)
    private String region;

    @Column(name = "locality", length = 128)
    private String locality;

    @Column(name = "latitude")
    private Double latitude;

    @Column(name = "longitude")
    private Double longitude;

    @Column(name = "location", columnDefinition = "geometry(Point,4326)")
    private org.locationtech.jts.geom.Point location;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "publisher_id", insertable = false, updatable = false)
    private com.earthpulse.api.publisher.entity.PublisherEntity publisher;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "source_id", insertable = false, updatable = false)
    private com.earthpulse.api.publisher.entity.PublisherSourceEntity source;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "collected_article_id", insertable = false, updatable = false)
    private com.earthpulse.api.collection.entity.CollectedArticleEntity collectedArticle;

    @Column(name = "geographic_confidence", nullable = false)
    private double geographicConfidence = 0.0;

    @Column(name = "geographic_scope", nullable = false, length = 32)
    private String geographicScope = "UNCERTAIN";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "geographic_matched_signals", columnDefinition = "jsonb")
    private String geographicMatchedSignals;

    @Column(name = "is_exact_duplicate", nullable = false)
    private boolean isExactDuplicate = false;

    @Column(name = "is_syndicated", nullable = false)
    private boolean isSyndicated = false;

    @Column(name = "syndication_cluster_id", length = 64)
    private String syndicationClusterId;

    @Column(name = "syndication_similarity")
    private Double syndicationSimilarity;

    @Column(name = "syndicated_source_count")
    private int syndicatedSourceCount = 1;

    @Column(name = "processing_status", nullable = false, length = 32)
    private String processingStatus = "PROCESSED";

    @Column(name = "processing_version", nullable = false, length = 32)
    private String processingVersion = "1.0.0";

    @Column(name = "processed_at", nullable = false)
    private Instant processedAt = Instant.now();

    @Column(name = "processing_error", columnDefinition = "text")
    private String processingError;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "missing_metadata_flags", columnDefinition = "jsonb")
    private String missingMetadataFlags;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();

    public ProcessedArticleEntity() {
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (processedAt == null) processedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    // Getters and Setters

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getCollectedArticleId() {
        return collectedArticleId;
    }

    public void setCollectedArticleId(UUID collectedArticleId) {
        this.collectedArticleId = collectedArticleId;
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

    public String getAuthor() {
        return author;
    }

    public void setAuthor(String author) {
        this.author = author;
    }

    public Instant getNormalizedPublishedAt() {
        return normalizedPublishedAt;
    }

    public void setNormalizedPublishedAt(Instant normalizedPublishedAt) {
        this.normalizedPublishedAt = normalizedPublishedAt;
    }

    public String getPublishedAtConfidence() {
        return publishedAtConfidence;
    }

    public void setPublishedAtConfidence(String publishedAtConfidence) {
        this.publishedAtConfidence = publishedAtConfidence;
    }

    public String getPublishedAtSource() {
        return publishedAtSource;
    }

    public void setPublishedAtSource(String publishedAtSource) {
        this.publishedAtSource = publishedAtSource;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public double getLanguageConfidence() {
        return languageConfidence;
    }

    public void setLanguageConfidence(double languageConfidence) {
        this.languageConfidence = languageConfidence;
    }

    public boolean isEnglish() {
        return isEnglish;
    }

    public void setEnglish(boolean english) {
        isEnglish = english;
    }

    public String getPrimaryCategory() {
        return primaryCategory;
    }

    public void setPrimaryCategory(String primaryCategory) {
        this.primaryCategory = primaryCategory;
    }

    public double getPrimaryCategoryConfidence() {
        return primaryCategoryConfidence;
    }

    public void setPrimaryCategoryConfidence(double primaryCategoryConfidence) {
        this.primaryCategoryConfidence = primaryCategoryConfidence;
    }

    public String getMatchedCategories() {
        return matchedCategories;
    }

    public void setMatchedCategories(String matchedCategories) {
        this.matchedCategories = matchedCategories;
    }

    public String getCountry() {
        return country;
    }

    public void setCountry(String country) {
        this.country = country;
    }

    public String getCountryCode() {
        return countryCode;
    }

    public void setCountryCode(String countryCode) {
        this.countryCode = countryCode;
    }

    public String getStateProvince() {
        return stateProvince;
    }

    public void setStateProvince(String stateProvince) {
        this.stateProvince = stateProvince;
    }

    public String getCity() {
        return city;
    }

    public void setCity(String city) {
        this.city = city;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getLocality() {
        return locality;
    }

    public void setLocality(String locality) {
        this.locality = locality;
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

    public double getGeographicConfidence() {
        return geographicConfidence;
    }

    public void setGeographicConfidence(double geographicConfidence) {
        this.geographicConfidence = geographicConfidence;
    }

    public String getGeographicScope() {
        return geographicScope;
    }

    public void setGeographicScope(String geographicScope) {
        this.geographicScope = geographicScope;
    }

    public String getGeographicMatchedSignals() {
        return geographicMatchedSignals;
    }

    public void setGeographicMatchedSignals(String geographicMatchedSignals) {
        this.geographicMatchedSignals = geographicMatchedSignals;
    }

    public boolean isExactDuplicate() {
        return isExactDuplicate;
    }

    public void setExactDuplicate(boolean exactDuplicate) {
        isExactDuplicate = exactDuplicate;
    }

    public boolean isSyndicated() {
        return isSyndicated;
    }

    public void setSyndicated(boolean syndicated) {
        isSyndicated = syndicated;
    }

    public String getSyndicationClusterId() {
        return syndicationClusterId;
    }

    public void setSyndicationClusterId(String syndicationClusterId) {
        this.syndicationClusterId = syndicationClusterId;
    }

    public Double getSyndicationSimilarity() {
        return syndicationSimilarity;
    }

    public void setSyndicationSimilarity(Double syndicationSimilarity) {
        this.syndicationSimilarity = syndicationSimilarity;
    }

    public int getSyndicatedSourceCount() {
        return syndicatedSourceCount;
    }

    public void setSyndicatedSourceCount(int syndicatedSourceCount) {
        this.syndicatedSourceCount = syndicatedSourceCount;
    }

    public String getProcessingStatus() {
        return processingStatus;
    }

    public void setProcessingStatus(String processingStatus) {
        this.processingStatus = processingStatus;
    }

    public String getProcessingVersion() {
        return processingVersion;
    }

    public void setProcessingVersion(String processingVersion) {
        this.processingVersion = processingVersion;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }

    public void setProcessedAt(Instant processedAt) {
        this.processedAt = processedAt;
    }

    public String getProcessingError() {
        return processingError;
    }

    public void setProcessingError(String processingError) {
        this.processingError = processingError;
    }

    public String getMissingMetadataFlags() {
        return missingMetadataFlags;
    }

    public void setMissingMetadataFlags(String missingMetadataFlags) {
        this.missingMetadataFlags = missingMetadataFlags;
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

    public org.locationtech.jts.geom.Point getLocation() {
        return location;
    }

    public void setLocation(org.locationtech.jts.geom.Point location) {
        this.location = location;
    }

    public com.earthpulse.api.publisher.entity.PublisherEntity getPublisher() {
        return publisher;
    }

    public void setPublisher(com.earthpulse.api.publisher.entity.PublisherEntity publisher) {
        this.publisher = publisher;
    }

    public com.earthpulse.api.publisher.entity.PublisherSourceEntity getSource() {
        return source;
    }

    public void setSource(com.earthpulse.api.publisher.entity.PublisherSourceEntity source) {
        this.source = source;
    }

    public com.earthpulse.api.collection.entity.CollectedArticleEntity getCollectedArticle() {
        return collectedArticle;
    }

    public void setCollectedArticle(com.earthpulse.api.collection.entity.CollectedArticleEntity collectedArticle) {
        this.collectedArticle = collectedArticle;
    }

    public void updateLocationFromCoordinates() {
        if (latitude != null && longitude != null) {
            org.locationtech.jts.geom.GeometryFactory gf = new org.locationtech.jts.geom.GeometryFactory(new org.locationtech.jts.geom.PrecisionModel(), 4326);
            this.location = gf.createPoint(new org.locationtech.jts.geom.Coordinate(longitude, latitude));
        } else {
            this.location = null;
        }
    }
}

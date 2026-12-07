package com.earthpulse.api.publisher.entity;

import com.earthpulse.api.publisher.model.CoverageScope;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.model.PublisherType;
import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "news_publishers")
public class PublisherEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "canonical_domain", nullable = false, unique = true)
    private String canonicalDomain;

    @Column(name = "website_url", nullable = false, length = 1024)
    private String websiteUrl;

    @Column(name = "country", length = 100)
    private String country;

    @Column(name = "country_code", length = 8)
    private String countryCode;

    @Column(name = "region", length = 100)
    private String region;

    @Column(name = "language", nullable = false, length = 16)
    private String language = "en";

    @Enumerated(EnumType.STRING)
    @Column(name = "publisher_type", nullable = false, length = 64)
    private PublisherType publisherType = PublisherType.DIGITAL_NATIVE;

    @Enumerated(EnumType.STRING)
    @Column(name = "coverage_scope", nullable = false, length = 64)
    private CoverageScope coverageScope = CoverageScope.NATIONAL;

    @Column(name = "topic_categories", length = 255)
    private String topicCategories;

    @Column(name = "trust_score", nullable = false)
    private Double trustScore = 1.0;

    @Column(name = "active", nullable = false)
    private boolean active = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "eligibility_status", nullable = false, length = 32)
    private PolicyEligibility eligibilityStatus = PolicyEligibility.UNCERTAIN;

    @Enumerated(EnumType.STRING)
    @Column(name = "health_status", nullable = false, length = 32)
    private HealthStatus healthStatus = HealthStatus.UNKNOWN;

    @Column(name = "robots_status", nullable = false, length = 32)
    private String robotsStatus = "UNKNOWN";

    @Column(name = "terms_url", length = 1024)
    private String termsUrl;

    @Column(name = "last_health_check_at")
    private Instant lastHealthCheckAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "metadata", columnDefinition = "jsonb")
    private String metadata;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @OneToMany(mappedBy = "publisher", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private List<PublisherSourceEntity> sources = new ArrayList<>();

    public PublisherEntity() {
    }

    public PublisherEntity(String name, String canonicalDomain, PublisherType publisherType) {
        this.name = name;
        this.canonicalDomain = canonicalDomain;
        this.publisherType = (publisherType != null) ? publisherType : PublisherType.DIGITAL_NATIVE;
        this.language = "en";
        this.coverageScope = CoverageScope.NATIONAL;
    }

    public PublisherEntity(
            String name,
            String canonicalDomain,
            String websiteUrl,
            String country,
            String countryCode,
            String region,
            String language,
            PublisherType publisherType,
            CoverageScope coverageScope,
            String topicCategories
    ) {
        this.name = name;
        this.canonicalDomain = canonicalDomain;
        this.websiteUrl = websiteUrl;
        this.country = country;
        this.countryCode = countryCode;
        this.region = region;
        this.language = (language != null && !language.isBlank()) ? language : "en";
        this.publisherType = (publisherType != null) ? publisherType : PublisherType.DIGITAL_NATIVE;
        this.coverageScope = (coverageScope != null) ? coverageScope : CoverageScope.NATIONAL;
        this.topicCategories = topicCategories;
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

    public void addSource(PublisherSourceEntity source) {
        sources.add(source);
        source.setPublisher(this);
    }

    public void removeSource(PublisherSourceEntity source) {
        sources.remove(source);
        source.setPublisher(null);
    }

    // Getters and Setters

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getCanonicalDomain() {
        return canonicalDomain;
    }

    public void setCanonicalDomain(String canonicalDomain) {
        this.canonicalDomain = canonicalDomain;
    }

    public String getWebsiteUrl() {
        return websiteUrl;
    }

    public void setWebsiteUrl(String websiteUrl) {
        this.websiteUrl = websiteUrl;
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

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public PublisherType getPublisherType() {
        return publisherType;
    }

    public void setPublisherType(PublisherType publisherType) {
        this.publisherType = publisherType;
    }

    public CoverageScope getCoverageScope() {
        return coverageScope;
    }

    public void setCoverageScope(CoverageScope coverageScope) {
        this.coverageScope = coverageScope;
    }

    public String getTopicCategories() {
        return topicCategories;
    }

    public void setTopicCategories(String topicCategories) {
        this.topicCategories = topicCategories;
    }

    public Double getTrustScore() {
        return trustScore;
    }

    public void setTrustScore(Double trustScore) {
        this.trustScore = trustScore;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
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

    public String getRobotsStatus() {
        return robotsStatus;
    }

    public void setRobotsStatus(String robotsStatus) {
        this.robotsStatus = robotsStatus;
    }

    public String getTermsUrl() {
        return termsUrl;
    }

    public void setTermsUrl(String termsUrl) {
        this.termsUrl = termsUrl;
    }

    public Instant getLastHealthCheckAt() {
        return lastHealthCheckAt;
    }

    public void setLastHealthCheckAt(Instant lastHealthCheckAt) {
        this.lastHealthCheckAt = lastHealthCheckAt;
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

    public List<PublisherSourceEntity> getSources() {
        return sources;
    }

    public void setSources(List<PublisherSourceEntity> sources) {
        this.sources = sources;
    }
}

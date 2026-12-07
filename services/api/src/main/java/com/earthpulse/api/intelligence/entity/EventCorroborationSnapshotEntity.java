package com.earthpulse.api.intelligence.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA entity persisting corroboration snapshots and explainable intelligence scoring
 * for incident clusters.
 */
@Entity
@Table(name = "event_corroboration_snapshots", uniqueConstraints = {
        @UniqueConstraint(name = "uq_corroboration_cluster", columnNames = {"cluster_id"})
})
public class EventCorroborationSnapshotEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "cluster_id", nullable = false, length = 128)
    private String clusterId;

    @Column(name = "independent_publisher_count", nullable = false)
    private int independentPublisherCount;

    @Column(name = "total_article_count", nullable = false)
    private int totalArticleCount;

    @Column(name = "syndicated_article_count", nullable = false)
    private int syndicatedArticleCount;

    @Column(name = "corroboration_strength", nullable = false, length = 64)
    private String corroborationStrength;

    @Column(name = "corroboration_score", nullable = false)
    private double corroborationScore;

    @Column(name = "distinct_countries_count", nullable = false)
    private int distinctCountriesCount;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reporting_countries", columnDefinition = "jsonb")
    private String reportingCountries = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "source_diversity", columnDefinition = "jsonb")
    private String sourceDiversity = "{}";

    @Column(name = "breaking_news_state", nullable = false, length = 32)
    private String breakingNewsState = "NORMAL";

    @Column(name = "is_breaking", nullable = false)
    private boolean isBreaking = false;

    @Column(name = "breaking_velocity", nullable = false)
    private double breakingVelocity = 0.0;

    @Column(name = "conflict_count", nullable = false)
    private int conflictCount = 0;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "conflicts_summary", columnDefinition = "jsonb")
    private String conflictsSummary = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "score_breakdown", columnDefinition = "jsonb")
    private String scoreBreakdown = "{}";

    @Column(name = "algorithm_version", nullable = false, length = 32)
    private String algorithmVersion = "1.0.0";

    @Column(name = "calculated_at", nullable = false)
    private Instant calculatedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public EventCorroborationSnapshotEntity() {
    }

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
        if (calculatedAt == null) calculatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    // Getters and setters
    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getClusterId() {
        return clusterId;
    }

    public void setClusterId(String clusterId) {
        this.clusterId = clusterId;
    }

    public int getIndependentPublisherCount() {
        return independentPublisherCount;
    }

    public void setIndependentPublisherCount(int independentPublisherCount) {
        this.independentPublisherCount = independentPublisherCount;
    }

    public int getTotalArticleCount() {
        return totalArticleCount;
    }

    public void setTotalArticleCount(int totalArticleCount) {
        this.totalArticleCount = totalArticleCount;
    }

    public int getSyndicatedArticleCount() {
        return syndicatedArticleCount;
    }

    public void setSyndicatedArticleCount(int syndicatedArticleCount) {
        this.syndicatedArticleCount = syndicatedArticleCount;
    }

    public String getCorroborationStrength() {
        return corroborationStrength;
    }

    public void setCorroborationStrength(String corroborationStrength) {
        this.corroborationStrength = corroborationStrength;
    }

    public double getCorroborationScore() {
        return corroborationScore;
    }

    public void setCorroborationScore(double corroborationScore) {
        this.corroborationScore = corroborationScore;
    }

    public int getDistinctCountriesCount() {
        return distinctCountriesCount;
    }

    public void setDistinctCountriesCount(int distinctCountriesCount) {
        this.distinctCountriesCount = distinctCountriesCount;
    }

    public String getReportingCountries() {
        return reportingCountries;
    }

    public void setReportingCountries(String reportingCountries) {
        this.reportingCountries = reportingCountries;
    }

    public String getSourceDiversity() {
        return sourceDiversity;
    }

    public void setSourceDiversity(String sourceDiversity) {
        this.sourceDiversity = sourceDiversity;
    }

    public String getBreakingNewsState() {
        return breakingNewsState;
    }

    public void setBreakingNewsState(String breakingNewsState) {
        this.breakingNewsState = breakingNewsState;
    }

    public boolean isBreaking() {
        return isBreaking;
    }

    public void setBreaking(boolean breaking) {
        isBreaking = breaking;
    }

    public double getBreakingVelocity() {
        return breakingVelocity;
    }

    public void setBreakingVelocity(double breakingVelocity) {
        this.breakingVelocity = breakingVelocity;
    }

    public int getConflictCount() {
        return conflictCount;
    }

    public void setConflictCount(int conflictCount) {
        this.conflictCount = conflictCount;
    }

    public String getConflictsSummary() {
        return conflictsSummary;
    }

    public void setConflictsSummary(String conflictsSummary) {
        this.conflictsSummary = conflictsSummary;
    }

    public String getScoreBreakdown() {
        return scoreBreakdown;
    }

    public void setScoreBreakdown(String scoreBreakdown) {
        this.scoreBreakdown = scoreBreakdown;
    }

    public String getAlgorithmVersion() {
        return algorithmVersion;
    }

    public void setAlgorithmVersion(String algorithmVersion) {
        this.algorithmVersion = algorithmVersion;
    }

    public Instant getCalculatedAt() {
        return calculatedAt;
    }

    public void setCalculatedAt(Instant calculatedAt) {
        this.calculatedAt = calculatedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}

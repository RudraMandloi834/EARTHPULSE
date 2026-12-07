package com.earthpulse.api.processing.entity;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA Entity recording batch execution runs of the news processing intelligence pipeline.
 */
@Entity
@Table(name = "processing_runs")
public class ProcessingRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "worker_id", nullable = false, length = 64)
    private String workerId;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "status", nullable = false, length = 32)
    private String status = "RUNNING";

    @Column(name = "articles_claimed")
    private int articlesClaimed = 0;

    @Column(name = "articles_processed")
    private int articlesProcessed = 0;

    @Column(name = "articles_failed")
    private int articlesFailed = 0;

    @Column(name = "articles_review_required")
    private int articlesReviewRequired = 0;

    @Column(name = "articles_syndicated")
    private int articlesSyndicated = 0;

    @Column(name = "error_summary", columnDefinition = "text")
    private String errorSummary;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public ProcessingRunEntity() {
    }

    public ProcessingRunEntity(String workerId) {
        this.workerId = workerId;
        this.startedAt = Instant.now();
        this.status = "RUNNING";
        this.createdAt = Instant.now();
    }

    public void complete(String finalStatus) {
        this.finishedAt = Instant.now();
        this.durationMs = this.finishedAt.toEpochMilli() - this.startedAt.toEpochMilli();
        this.status = finalStatus;
    }

    // Getters and Setters

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getWorkerId() {
        return workerId;
    }

    public void setWorkerId(String workerId) {
        this.workerId = workerId;
    }

    public Instant getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(Instant startedAt) {
        this.startedAt = startedAt;
    }

    public Instant getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(Instant finishedAt) {
        this.finishedAt = finishedAt;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public int getArticlesClaimed() {
        return articlesClaimed;
    }

    public void setArticlesClaimed(int articlesClaimed) {
        this.articlesClaimed = articlesClaimed;
    }

    public int getArticlesProcessed() {
        return articlesProcessed;
    }

    public void setArticlesProcessed(int articlesProcessed) {
        this.articlesProcessed = articlesProcessed;
    }

    public int getArticlesFailed() {
        return articlesFailed;
    }

    public void setArticlesFailed(int articlesFailed) {
        this.articlesFailed = articlesFailed;
    }

    public int getArticlesReviewRequired() {
        return articlesReviewRequired;
    }

    public void setArticlesReviewRequired(int articlesReviewRequired) {
        this.articlesReviewRequired = articlesReviewRequired;
    }

    public int getArticlesSyndicated() {
        return articlesSyndicated;
    }

    public void setArticlesSyndicated(int articlesSyndicated) {
        this.articlesSyndicated = articlesSyndicated;
    }

    public String getErrorSummary() {
        return errorSummary;
    }

    public void setErrorSummary(String errorSummary) {
        this.errorSummary = errorSummary;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}

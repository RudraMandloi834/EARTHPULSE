package com.earthpulse.api.collection.entity;

import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.model.CollectionRunStatus;
import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA Entity recording batch execution runs of the news collection engine.
 * Provides historical auditability, execution duration metrics, and error summaries.
 */
@Entity
@Table(name = "collection_runs")
public class CollectionRunEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "execution_mode", nullable = false, length = 32)
    private CollectionExecutionMode executionMode;

    @Column(name = "worker_id", nullable = false, length = 64)
    private String workerId;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt = Instant.now();

    @Column(name = "finished_at")
    private Instant finishedAt;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private CollectionRunStatus status = CollectionRunStatus.RUNNING;

    @Column(name = "sources_due")
    private int sourcesDue = 0;

    @Column(name = "sources_attempted")
    private int sourcesAttempted = 0;

    @Column(name = "sources_succeeded")
    private int sourcesSucceeded = 0;

    @Column(name = "sources_not_modified")
    private int sourcesNotModified = 0;

    @Column(name = "sources_failed")
    private int sourcesFailed = 0;

    @Column(name = "articles_discovered")
    private int articlesDiscovered = 0;

    @Column(name = "articles_accepted")
    private int articlesAccepted = 0;

    @Column(name = "articles_duplicate")
    private int articlesDuplicate = 0;

    @Column(name = "error_summary", columnDefinition = "text")
    private String errorSummary;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public CollectionRunEntity() {
    }

    public CollectionRunEntity(CollectionExecutionMode executionMode, String workerId) {
        this.executionMode = executionMode;
        this.workerId = workerId;
        this.startedAt = Instant.now();
        this.status = CollectionRunStatus.RUNNING;
        this.createdAt = Instant.now();
    }

    public void complete(CollectionRunStatus finalStatus) {
        this.finishedAt = Instant.now();
        this.durationMs = this.finishedAt.toEpochMilli() - this.startedAt.toEpochMilli();
        this.status = finalStatus;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public CollectionExecutionMode getExecutionMode() {
        return executionMode;
    }

    public void setExecutionMode(CollectionExecutionMode executionMode) {
        this.executionMode = executionMode;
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

    public CollectionRunStatus getStatus() {
        return status;
    }

    public void setStatus(CollectionRunStatus status) {
        this.status = status;
    }

    public int getSourcesDue() {
        return sourcesDue;
    }

    public void setSourcesDue(int sourcesDue) {
        this.sourcesDue = sourcesDue;
    }

    public int getSourcesAttempted() {
        return sourcesAttempted;
    }

    public void setSourcesAttempted(int sourcesAttempted) {
        this.sourcesAttempted = sourcesAttempted;
    }

    public int getSourcesSucceeded() {
        return sourcesSucceeded;
    }

    public void setSourcesSucceeded(int sourcesSucceeded) {
        this.sourcesSucceeded = sourcesSucceeded;
    }

    public int getSourcesNotModified() {
        return sourcesNotModified;
    }

    public void setSourcesNotModified(int sourcesNotModified) {
        this.sourcesNotModified = sourcesNotModified;
    }

    public int getSourcesFailed() {
        return sourcesFailed;
    }

    public void setSourcesFailed(int sourcesFailed) {
        this.sourcesFailed = sourcesFailed;
    }

    public int getArticlesDiscovered() {
        return articlesDiscovered;
    }

    public void setArticlesDiscovered(int articlesDiscovered) {
        this.articlesDiscovered = articlesDiscovered;
    }

    public int getArticlesAccepted() {
        return articlesAccepted;
    }

    public void setArticlesAccepted(int articlesAccepted) {
        this.articlesAccepted = articlesAccepted;
    }

    public int getArticlesDuplicate() {
        return articlesDuplicate;
    }

    public void setArticlesDuplicate(int articlesDuplicate) {
        this.articlesDuplicate = articlesDuplicate;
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

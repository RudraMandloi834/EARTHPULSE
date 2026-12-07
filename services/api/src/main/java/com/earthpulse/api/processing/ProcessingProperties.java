package com.earthpulse.api.processing;

import com.earthpulse.api.processing.model.ProcessingExecutionMode;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for Phase 13I News Processing & Intelligence Pipeline.
 */
@Component
@ConfigurationProperties(prefix = "earthpulse.processing")
public class ProcessingProperties {

    /**
     * Execution mode: NONE (web API only), SCHEDULED (batch run & exit), CONTINUOUS (persistent background worker).
     */
    private ProcessingExecutionMode mode = ProcessingExecutionMode.NONE;

    /**
     * Maximum number of collected articles claimed and processed in a single batch.
     */
    private int batchSize = 50;

    /**
     * Maximum execution time in seconds for a scheduled batch before graceful termination.
     */
    private int maxExecutionDurationSeconds = 180;

    /**
     * Duration in minutes for which a claimed processing lease remains valid before expiring.
     */
    private int leaseDurationMinutes = 5;

    /**
     * Milliseconds to sleep between polling rounds in continuous worker mode.
     */
    private long pollIntervalMs = 10000;

    /**
     * Minimum English confidence score required to mark an article as English (0.0 to 1.0).
     */
    private double minEnglishConfidence = 0.60;

    /**
     * Minimum confidence score required to accept a category classification (0.0 to 1.0).
     */
    private double minCategoryConfidence = 0.30;

    /**
     * Minimum title Jaccard similarity threshold for syndication clustering (0.0 to 1.0).
     */
    private double syndicationSimilarityThreshold = 0.75;

    /**
     * Maximum lookback window in hours when searching for syndicated wire stories.
     */
    private int syndicationLookbackHours = 48;

    /**
     * Current version tag stamped on all processed article intelligence records.
     */
    private String pipelineVersion = "1.0.0";

    // Getters and Setters

    public ProcessingExecutionMode getMode() {
        return mode;
    }

    public void setMode(ProcessingExecutionMode mode) {
        this.mode = mode;
    }

    public int getBatchSize() {
        return batchSize;
    }

    public void setBatchSize(int batchSize) {
        this.batchSize = batchSize;
    }

    public int getMaxExecutionDurationSeconds() {
        return maxExecutionDurationSeconds;
    }

    public void setMaxExecutionDurationSeconds(int maxExecutionDurationSeconds) {
        this.maxExecutionDurationSeconds = maxExecutionDurationSeconds;
    }

    public int getLeaseDurationMinutes() {
        return leaseDurationMinutes;
    }

    public void setLeaseDurationMinutes(int leaseDurationMinutes) {
        this.leaseDurationMinutes = leaseDurationMinutes;
    }

    public long getPollIntervalMs() {
        return pollIntervalMs;
    }

    public void setPollIntervalMs(long pollIntervalMs) {
        this.pollIntervalMs = pollIntervalMs;
    }

    public double getMinEnglishConfidence() {
        return minEnglishConfidence;
    }

    public void setMinEnglishConfidence(double minEnglishConfidence) {
        this.minEnglishConfidence = minEnglishConfidence;
    }

    public double getMinCategoryConfidence() {
        return minCategoryConfidence;
    }

    public void setMinCategoryConfidence(double minCategoryConfidence) {
        this.minCategoryConfidence = minCategoryConfidence;
    }

    public double getSyndicationSimilarityThreshold() {
        return syndicationSimilarityThreshold;
    }

    public void setSyndicationSimilarityThreshold(double syndicationSimilarityThreshold) {
        this.syndicationSimilarityThreshold = syndicationSimilarityThreshold;
    }

    public int getSyndicationLookbackHours() {
        return syndicationLookbackHours;
    }

    public void setSyndicationLookbackHours(int syndicationLookbackHours) {
        this.syndicationLookbackHours = syndicationLookbackHours;
    }

    public String getPipelineVersion() {
        return pipelineVersion;
    }

    public void setPipelineVersion(String pipelineVersion) {
        this.pipelineVersion = pipelineVersion;
    }
}

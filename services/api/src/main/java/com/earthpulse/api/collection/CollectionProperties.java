package com.earthpulse.api.collection;

import com.earthpulse.api.collection.model.CollectionExecutionMode;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for the Phase 13H Independent News Collection Engine.
 */
@Component
@ConfigurationProperties(prefix = "earthpulse.collection")
public class CollectionProperties {

    /**
     * Engine execution mode: NONE (web API only), SCHEDULED (batch run & exit), CONTINUOUS (persistent background worker).
     */
    private CollectionExecutionMode mode = CollectionExecutionMode.NONE;

    /**
     * Maximum number of due sources claimed per collection batch.
     */
    private int batchSize = 30;

    /**
     * Maximum execution duration in seconds for a scheduled run before graceful exit.
     */
    private int maxExecutionDurationSeconds = 240; // 4 minutes (fits safely within GitHub Actions 5m cadence)

    /**
     * Duration in minutes for which a claimed database lease remains valid before expiring.
     */
    private int leaseDurationMinutes = 5;

    /**
     * Milliseconds to sleep between polling rounds in continuous worker mode.
     */
    private long pollIntervalMs = 10000;

    /**
     * Global maximum concurrent HTTP source fetches.
     */
    private int globalConcurrency = 4;

    /**
     * Maximum concurrent fetches allowed against the exact same canonical publisher domain.
     */
    private int perDomainConcurrency = 1;

    /**
     * HTTP connection establishment timeout in milliseconds.
     */
    private int connectTimeoutMs = 5000;

    /**
     * HTTP socket read timeout in milliseconds.
     */
    private int readTimeoutMs = 10000;

    /**
     * Maximum permissible response body size in bytes to prevent decompression bombs. Default 2MB.
     */
    private int maxResponseSizeBytes = 2097152;

    /**
     * Maximum number of HTTP 3xx redirects to follow with SSRF validation.
     */
    private int maxRedirects = 3;

    /**
     * Outbound crawler User-Agent identifying EarthPulse news collection.
     */
    private String userAgent = "EarthPulseBot/1.0 (+https://earthpulse.net/bot; news-collection)";

    /**
     * Default polling interval for regular RSS feeds in minutes.
     */
    private int defaultRssIntervalMinutes = 15;

    /**
     * Polling interval for high-frequency wire/breaking feeds in minutes.
     */
    private int frequentRssIntervalMinutes = 5;

    /**
     * Polling interval for low-frequency sources in minutes.
     */
    private int slowRssIntervalMinutes = 60;

    /**
     * Backoff multiplier applied to fetch interval when upstream returns HTTP 304 Not Modified.
     */
    private double notModifiedBackoffMultiplier = 1.5;

    /**
     * When true in SCHEDULED mode, automatically drains queued PENDING collected articles through ProcessingCoordinator
     * before exiting so GitHub Actions / CLI batch runs deliver queryable processed_articles in one step.
     */
    private boolean runProcessingAfterCollection = false;

    // Getters and Setters

    public CollectionExecutionMode getMode() {
        return mode;
    }

    public void setMode(CollectionExecutionMode mode) {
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

    public int getGlobalConcurrency() {
        return globalConcurrency;
    }

    public void setGlobalConcurrency(int globalConcurrency) {
        this.globalConcurrency = globalConcurrency;
    }

    public int getPerDomainConcurrency() {
        return perDomainConcurrency;
    }

    public void setPerDomainConcurrency(int perDomainConcurrency) {
        this.perDomainConcurrency = perDomainConcurrency;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    public int getMaxResponseSizeBytes() {
        return maxResponseSizeBytes;
    }

    public void setMaxResponseSizeBytes(int maxResponseSizeBytes) {
        this.maxResponseSizeBytes = maxResponseSizeBytes;
    }

    public int getMaxRedirects() {
        return maxRedirects;
    }

    public void setMaxRedirects(int maxRedirects) {
        this.maxRedirects = maxRedirects;
    }

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public int getDefaultRssIntervalMinutes() {
        return defaultRssIntervalMinutes;
    }

    public void setDefaultRssIntervalMinutes(int defaultRssIntervalMinutes) {
        this.defaultRssIntervalMinutes = defaultRssIntervalMinutes;
    }

    public int getFrequentRssIntervalMinutes() {
        return frequentRssIntervalMinutes;
    }

    public void setFrequentRssIntervalMinutes(int frequentRssIntervalMinutes) {
        this.frequentRssIntervalMinutes = frequentRssIntervalMinutes;
    }

    public int getSlowRssIntervalMinutes() {
        return slowRssIntervalMinutes;
    }

    public void setSlowRssIntervalMinutes(int slowRssIntervalMinutes) {
        this.slowRssIntervalMinutes = slowRssIntervalMinutes;
    }

    public double getNotModifiedBackoffMultiplier() {
        return notModifiedBackoffMultiplier;
    }

    public void setNotModifiedBackoffMultiplier(double notModifiedBackoffMultiplier) {
        this.notModifiedBackoffMultiplier = notModifiedBackoffMultiplier;
    }

    public boolean isRunProcessingAfterCollection() {
        return runProcessingAfterCollection;
    }

    public void setRunProcessingAfterCollection(boolean runProcessingAfterCollection) {
        this.runProcessingAfterCollection = runProcessingAfterCollection;
    }
}

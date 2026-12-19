package com.earthpulse.api.cricket.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Configuration for the cricket provider adapters.
 *
 * <p>Secrets are read from environment variables ({@code BIGBALLS_API_KEY},
 * {@code HIGHLIGHTLY_API_KEY}) supplied by the local shell/.env or Render
 * environment. They are never hardcoded, logged or returned by the API.
 * A clear configuration error is raised lazily when a provider is actually
 * used without its key, so unrelated application contexts still start.
 */
@Component
public class CricketProviderProperties {

    @Value("${BIGBALLS_API_KEY:}")
    private String bigBallsApiKey;

    @Value("${HIGHLIGHTLY_API_KEY:}")
    private String highlightlyApiKey;

    @Value("${BIGBALLS_BASE_URL:https://api.bigballsdata.com}")
    private String bigBallsBaseUrl;

    @Value("${HIGHLIGHTLY_BASE_URL:https://cricket.highlightly.net}")
    private String highlightlyBaseUrl;

    @Value("${CRICKET_CONNECT_TIMEOUT_MS:5000}")
    private int connectTimeoutMs;

    @Value("${CRICKET_READ_TIMEOUT_MS:12000}")
    private int readTimeoutMs;

    @Value("${CRICKET_MAX_CONCURRENT_REQUESTS:4}")
    private int maxConcurrentRequests;

    public String getBigBallsApiKey() {
        return bigBallsApiKey;
    }

    public void setBigBallsApiKey(String bigBallsApiKey) {
        this.bigBallsApiKey = bigBallsApiKey;
    }

    public String getHighlightlyApiKey() {
        return highlightlyApiKey;
    }

    public void setHighlightlyApiKey(String highlightlyApiKey) {
        this.highlightlyApiKey = highlightlyApiKey;
    }

    public String getBigBallsBaseUrl() {
        return bigBallsBaseUrl;
    }

    public void setBigBallsBaseUrl(String bigBallsBaseUrl) {
        this.bigBallsBaseUrl = bigBallsBaseUrl;
    }

    public String getHighlightlyBaseUrl() {
        return highlightlyBaseUrl;
    }

    public void setHighlightlyBaseUrl(String highlightlyBaseUrl) {
        this.highlightlyBaseUrl = highlightlyBaseUrl;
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

    public int getMaxConcurrentRequests() {
        return maxConcurrentRequests;
    }

    public void setMaxConcurrentRequests(int maxConcurrentRequests) {
        this.maxConcurrentRequests = maxConcurrentRequests;
    }

    public boolean isBigBallsApiKeyConfigured() {
        return !isBlank(bigBallsApiKey);
    }

    public boolean isHighlightlyApiKeyConfigured() {
        return !isBlank(highlightlyApiKey);
    }

    public String requireBigBallsApiKey() {
        if (isBlank(bigBallsApiKey)) {
            throw new IllegalStateException(
                    "cricket provider BIGBALLS API key is required: set BIGBALLS_API_KEY (environment variable)");
        }
        return bigBallsApiKey;
    }

    public String requireHighlightlyApiKey() {
        if (isBlank(highlightlyApiKey)) {
            throw new IllegalStateException(
                    "cricket provider HIGHLIGHTLY API key is required: set HIGHLIGHTLY_API_KEY (environment variable)");
        }
        return highlightlyApiKey;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

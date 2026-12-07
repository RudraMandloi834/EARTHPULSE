package com.earthpulse.api.news;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Type-safe configuration properties for TheNewsAPI secondary news intelligence provider.
 * Interfaces with https://api.thenewsapi.com/v1/news/all.
 */
@Configuration
@ConfigurationProperties(prefix = "earthpulse.news.thenewsapi")
public class TheNewsApiProperties {

    private boolean enabled = true;
    private String apiKey = "";
    private String baseUrl = "https://api.thenewsapi.com/v1/news/all";
    private int connectTimeoutMs = 10000;
    private int readTimeoutMs = 15000;
    private int rateLimitIntervalMs = 350;
    private int cooldownBackoffMs = 60000;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = (apiKey != null) ? apiKey.trim() : "";
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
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

    public int getRateLimitIntervalMs() {
        return rateLimitIntervalMs;
    }

    public void setRateLimitIntervalMs(int rateLimitIntervalMs) {
        this.rateLimitIntervalMs = rateLimitIntervalMs;
    }

    public int getCooldownBackoffMs() {
        return cooldownBackoffMs;
    }

    public void setCooldownBackoffMs(int cooldownBackoffMs) {
        this.cooldownBackoffMs = cooldownBackoffMs;
    }

    public boolean isConfigured() {
        return enabled && apiKey != null && !apiKey.isBlank();
    }
}

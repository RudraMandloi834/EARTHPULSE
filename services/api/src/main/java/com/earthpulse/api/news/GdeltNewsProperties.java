package com.earthpulse.api.news;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Type-safe configuration properties for GDELT Global and India News Intelligence.
 * Interfaces with the free public GDELT DOC 2.0 API.
 */
@Configuration
@ConfigurationProperties(prefix = "earthpulse.news")
public class GdeltNewsProperties {

    private boolean enabled = true;
    private String gdeltUrl = "https://api.gdeltproject.org/api/v2/doc/doc";
    private int cacheTtlMinutes = 15;
    private int rateLimitIntervalMs = 6000;
    private int cooldownBackoffMs = 30000;
    private int maxCacheEntries = 500;
    private int connectTimeoutMs = 20000;
    private int readTimeoutMs = 20000;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getGdeltUrl() {
        return gdeltUrl;
    }

    public void setGdeltUrl(String gdeltUrl) {
        this.gdeltUrl = gdeltUrl;
    }

    public int getCacheTtlMinutes() {
        return cacheTtlMinutes;
    }

    public void setCacheTtlMinutes(int cacheTtlMinutes) {
        this.cacheTtlMinutes = cacheTtlMinutes;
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

    public int getMaxCacheEntries() {
        return maxCacheEntries;
    }

    public void setMaxCacheEntries(int maxCacheEntries) {
        this.maxCacheEntries = maxCacheEntries;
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
}

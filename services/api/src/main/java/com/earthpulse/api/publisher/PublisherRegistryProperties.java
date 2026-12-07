package com.earthpulse.api.publisher;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for the Global Publisher Discovery and Source Registry.
 */
@Component
@ConfigurationProperties(prefix = "earthpulse.publisher-registry")
public class PublisherRegistryProperties {

    private String userAgent = "EarthPulseBot/1.0 (+https://earthpulse.net/bot; news-discovery)";
    private int connectTimeoutMs = 5000;
    private int readTimeoutMs = 8000;
    private int maxResponseSizeBytes = 2097152; // 2MB
    private long defaultCooldownMs = 60000;     // 1 minute
    private int maxConsecutiveFailures = 3;
    private long throttlePerDomainMs = 1000;    // 1 request / second / domain
    private boolean seedCatalogueEnabled = true;

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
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

    public long getDefaultCooldownMs() {
        return defaultCooldownMs;
    }

    public void setDefaultCooldownMs(long defaultCooldownMs) {
        this.defaultCooldownMs = defaultCooldownMs;
    }

    public int getMaxConsecutiveFailures() {
        return maxConsecutiveFailures;
    }

    public void setMaxConsecutiveFailures(int maxConsecutiveFailures) {
        this.maxConsecutiveFailures = maxConsecutiveFailures;
    }

    public long getThrottlePerDomainMs() {
        return throttlePerDomainMs;
    }

    public void setThrottlePerDomainMs(long throttlePerDomainMs) {
        this.throttlePerDomainMs = throttlePerDomainMs;
    }

    public boolean isSeedCatalogueEnabled() {
        return seedCatalogueEnabled;
    }

    public void setSeedCatalogueEnabled(boolean seedCatalogueEnabled) {
        this.seedCatalogueEnabled = seedCatalogueEnabled;
    }
}

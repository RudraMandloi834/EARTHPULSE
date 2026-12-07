package com.earthpulse.api.archive;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for Phase 13J Historical News Archive & Database Intelligence.
 */
@Component
@ConfigurationProperties(prefix = "earthpulse.archive")
public class ArchiveProperties {

    /**
     * Default page size for historical archive searches.
     */
    private int defaultPageSize = 20;

    /**
     * Maximum allowed page size to prevent unbounded memory allocation.
     */
    private int maxPageSize = 100;

    /**
     * Default radius in kilometers for spatial historical searches around an epicenter.
     */
    private double defaultRadiusKm = 100.0;

    /**
     * Maximum permissible search radius in kilometers.
     */
    private double maxRadiusKm = 2000.0;

    /**
     * Default temporal search window in hours when correlating events with historical articles.
     */
    private int defaultTimeWindowHours = 72;

    /**
     * Query execution timeout in seconds.
     */
    private int queryTimeoutSeconds = 10;

    /**
     * Configurable retention policy in days (0 indicates indefinite retention / default).
     */
    private int retentionDays = 0;

    // Getters and Setters

    public int getDefaultPageSize() {
        return defaultPageSize;
    }

    public void setDefaultPageSize(int defaultPageSize) {
        this.defaultPageSize = defaultPageSize;
    }

    public int getMaxPageSize() {
        return maxPageSize;
    }

    public void setMaxPageSize(int maxPageSize) {
        this.maxPageSize = maxPageSize;
    }

    public double getDefaultRadiusKm() {
        return defaultRadiusKm;
    }

    public void setDefaultRadiusKm(double defaultRadiusKm) {
        this.defaultRadiusKm = defaultRadiusKm;
    }

    public double getMaxRadiusKm() {
        return maxRadiusKm;
    }

    public void setMaxRadiusKm(double maxRadiusKm) {
        this.maxRadiusKm = maxRadiusKm;
    }

    public int getDefaultTimeWindowHours() {
        return defaultTimeWindowHours;
    }

    public void setDefaultTimeWindowHours(int defaultTimeWindowHours) {
        this.defaultTimeWindowHours = defaultTimeWindowHours;
    }

    public int getQueryTimeoutSeconds() {
        return queryTimeoutSeconds;
    }

    public void setQueryTimeoutSeconds(int queryTimeoutSeconds) {
        this.queryTimeoutSeconds = queryTimeoutSeconds;
    }

    public int getRetentionDays() {
        return retentionDays;
    }

    public void setRetentionDays(int retentionDays) {
        this.retentionDays = retentionDays;
    }
}

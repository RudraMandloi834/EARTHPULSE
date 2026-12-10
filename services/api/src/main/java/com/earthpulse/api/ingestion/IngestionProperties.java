package com.earthpulse.api.ingestion;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Type-safe configuration properties for data ingestion adapters and schedulers.
 */
@Configuration
@ConfigurationProperties(prefix = "earthpulse.ingestion")
public class IngestionProperties {

    /**
     * Master switch for the background ingestion engine.
     */
    private boolean enabled = true;

    /**
     * When true, run every enabled ingestion adapter once at application startup
     * and return. Used by the GitHub Actions scheduled collector, which cannot rely
     * on the free-tier Render instance staying awake for @Scheduled polling.
     */
    private boolean runOnStartup = false;

    /**
     * HTTP connection timeout in milliseconds.
     */
    private int connectTimeoutMs = 5000;

    /**
     * HTTP read timeout in milliseconds.
     */
    private int readTimeoutMs = 10000;

    /**
     * Bounded overall budget (seconds) for parallel external feed HTTP fetches in ingestAll().
     */
    private int batchFetchBudgetSeconds = 60;

    /**
     * Maximum transient HTTP retries per feed request (never retries permanent 4xx errors).
     */
    private int maxRetries = 1;

    /**
     * Base backoff delay in milliseconds before retrying a transient HTTP error.
     */
    private long retryBackoffMs = 400L;

    private SourceConfig usgs = new SourceConfig(
            true,
            "https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/2.5_day.geojson",
            300,
            2.5
    );

    private SourceConfig gdacs = new SourceConfig(
            true,
            "https://www.gdacs.org/gdacsapi/api/events/geteventlist/SEARCH?eventtypes=EQ,TC,FL,VO,WF&alertlevel=green;orange;red",
            600,
            0.0
    );

    private SourceConfig nasaEonet = new SourceConfig(
            true,
            "https://eonet.gsfc.nasa.gov/api/v3/events?status=open&limit=100",
            900,
            0.0
    );

    private SourceConfig noaaSwpc = new SourceConfig(
            true,
            "https://services.swpc.noaa.gov/products/alerts.json",
            300,
            0.0
    );

    private SourceConfig noaaNws = new SourceConfig(
            true,
            "https://api.weather.gov/alerts/active",
            600,
            0.0
    );

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isRunOnStartup() {
        return runOnStartup;
    }

    public void setRunOnStartup(boolean runOnStartup) {
        this.runOnStartup = runOnStartup;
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

    public int getBatchFetchBudgetSeconds() {
        return batchFetchBudgetSeconds;
    }

    public void setBatchFetchBudgetSeconds(int batchFetchBudgetSeconds) {
        this.batchFetchBudgetSeconds = batchFetchBudgetSeconds;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = maxRetries;
    }

    public long getRetryBackoffMs() {
        return retryBackoffMs;
    }

    public void setRetryBackoffMs(long retryBackoffMs) {
        this.retryBackoffMs = retryBackoffMs;
    }

    public SourceConfig getUsgs() {
        return usgs;
    }

    public void setUsgs(SourceConfig usgs) {
        this.usgs = usgs;
    }

    public SourceConfig getGdacs() {
        return gdacs;
    }

    public void setGdacs(SourceConfig gdacs) {
        this.gdacs = gdacs;
    }

    public SourceConfig getNasaEonet() {
        return nasaEonet;
    }

    public void setNasaEonet(SourceConfig nasaEonet) {
        this.nasaEonet = nasaEonet;
    }

    public SourceConfig getNoaaSwpc() {
        return noaaSwpc;
    }

    public void setNoaaSwpc(SourceConfig noaaSwpc) {
        this.noaaSwpc = noaaSwpc;
    }

    public SourceConfig getNoaaNws() {
        return noaaNws;
    }

    public void setNoaaNws(SourceConfig noaaNws) {
        this.noaaNws = noaaNws;
    }

    public static class SourceConfig {
        private boolean enabled = true;
        private String feedUrl;
        private int pollIntervalSeconds = 300;
        private double minMagnitude = 0.0;

        public SourceConfig() {
        }

        public SourceConfig(boolean enabled, String feedUrl, int pollIntervalSeconds, double minMagnitude) {
            this.enabled = enabled;
            this.feedUrl = feedUrl;
            this.pollIntervalSeconds = pollIntervalSeconds;
            this.minMagnitude = minMagnitude;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getFeedUrl() {
            return feedUrl;
        }

        public void setFeedUrl(String feedUrl) {
            this.feedUrl = feedUrl;
        }

        public int getPollIntervalSeconds() {
            return pollIntervalSeconds;
        }

        public void setPollIntervalSeconds(int pollIntervalSeconds) {
            this.pollIntervalSeconds = pollIntervalSeconds;
        }

        public double getMinMagnitude() {
            return minMagnitude;
        }

        public void setMinMagnitude(double minMagnitude) {
            this.minMagnitude = minMagnitude;
        }
    }
}

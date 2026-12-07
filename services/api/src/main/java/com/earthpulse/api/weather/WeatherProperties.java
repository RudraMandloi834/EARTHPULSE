package com.earthpulse.api.weather;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Type-safe configuration properties for weather, air quality, radar, and environmental feeds.
 */
@Configuration
@ConfigurationProperties(prefix = "earthpulse.weather")
public class WeatherProperties {

    private boolean enabled = true;
    private int connectTimeoutMs = 10000;
    private int readTimeoutMs = 10000;
    private int cacheTtlMinutes = 15;
    private int airQualityCacheTtlMinutes = 30;
    private int radarCacheTtlMinutes = 5;
    private int maxCacheEntries = 1000;

    private String openMeteoWeatherUrl = "https://api.open-meteo.com/v1/forecast";
    private String openMeteoAirQualityUrl = "https://air-quality-api.open-meteo.com/v1/air-quality";
    private String rainViewerUrl = "https://api.rainviewer.com/public/weather-maps.json";
    private boolean rainViewerEnabled = true;

    private String openAqUrl = "https://api.openaq.org/v3/locations";
    private String openAqApiKey = "";
    private boolean openAqEnabled = false;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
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

    public int getCacheTtlMinutes() {
        return cacheTtlMinutes;
    }

    public void setCacheTtlMinutes(int cacheTtlMinutes) {
        this.cacheTtlMinutes = cacheTtlMinutes;
    }

    public int getAirQualityCacheTtlMinutes() {
        return airQualityCacheTtlMinutes;
    }

    public void setAirQualityCacheTtlMinutes(int airQualityCacheTtlMinutes) {
        this.airQualityCacheTtlMinutes = airQualityCacheTtlMinutes;
    }

    public int getRadarCacheTtlMinutes() {
        return radarCacheTtlMinutes;
    }

    public void setRadarCacheTtlMinutes(int radarCacheTtlMinutes) {
        this.radarCacheTtlMinutes = radarCacheTtlMinutes;
    }

    public int getMaxCacheEntries() {
        return maxCacheEntries;
    }

    public void setMaxCacheEntries(int maxCacheEntries) {
        this.maxCacheEntries = maxCacheEntries;
    }

    public String getOpenMeteoWeatherUrl() {
        return openMeteoWeatherUrl;
    }

    public void setOpenMeteoWeatherUrl(String openMeteoWeatherUrl) {
        this.openMeteoWeatherUrl = openMeteoWeatherUrl;
    }

    public String getOpenMeteoAirQualityUrl() {
        return openMeteoAirQualityUrl;
    }

    public void setOpenMeteoAirQualityUrl(String openMeteoAirQualityUrl) {
        this.openMeteoAirQualityUrl = openMeteoAirQualityUrl;
    }

    public String getRainViewerUrl() {
        return rainViewerUrl;
    }

    public void setRainViewerUrl(String rainViewerUrl) {
        this.rainViewerUrl = rainViewerUrl;
    }

    public boolean isRainViewerEnabled() {
        return rainViewerEnabled;
    }

    public void setRainViewerEnabled(boolean rainViewerEnabled) {
        this.rainViewerEnabled = rainViewerEnabled;
    }

    public String getOpenAqUrl() {
        return openAqUrl;
    }

    public void setOpenAqUrl(String openAqUrl) {
        this.openAqUrl = openAqUrl;
    }

    public String getOpenAqApiKey() {
        return openAqApiKey;
    }

    public void setOpenAqApiKey(String openAqApiKey) {
        this.openAqApiKey = openAqApiKey;
        if (openAqApiKey != null && !openAqApiKey.trim().isEmpty()) {
            this.openAqEnabled = true;
        }
    }

    public boolean isOpenAqEnabled() {
        return openAqEnabled;
    }

    public void setOpenAqEnabled(boolean openAqEnabled) {
        this.openAqEnabled = openAqEnabled;
    }
}

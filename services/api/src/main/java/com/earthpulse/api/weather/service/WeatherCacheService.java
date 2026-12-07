package com.earthpulse.api.weather.service;

import com.earthpulse.api.weather.WeatherProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe, bounded in-memory cache with time-to-live (TTL) expiration
 * and strict capacity limits (default: 1,000 entries per cache domain).
 *
 * <h3>Coordinate Rounding &amp; Accuracy Trade-Off Analysis:</h3>
 * <p>
 * Cache keys are formed by rounding geographic coordinates to two decimal places
 * ({@code String.format(Locale.ROOT, "%.2f:%.2f", lat, lon)}).
 * </p>
 * <ul>
 *   <li><b>Spatial Resolution:</b> 0.01 degrees corresponds to approximately 1.11 km at the equator
 *       (and progressively smaller east-west distances at higher latitudes).</li>
 *   <li><b>Atmospheric Model Resolution:</b> Global numerical weather prediction (NWP) models utilized
 *       by Open-Meteo (such as ECMWF IFS 9 km, GFS 13-28 km, and DWD ICON 13 km) and chemical transport models
 *       (Copernicus CAMS 10 km) operate on grid spacing significantly coarser than 1 km.</li>
 *   <li><b>Fidelity vs. Efficiency:</b> Rounding to 0.01° produces zero perceptible loss in meteorological
 *       or atmospheric accuracy because points within ~1.1 km map to the exact same model grid cell.
 *       Crucially, it clusters repetitive clicks from nearby metropolitan coordinates, prevents rate-limit
 *       exhaustion against public APIs, and bounds memory usage to the enforced 1,000-entry capacity.</li>
 * </ul>
 */
@Service
public class WeatherCacheService {

    private static final Logger log = LoggerFactory.getLogger(WeatherCacheService.class);

    private final BoundedTtlCache<String, Object> weatherCache;
    private final BoundedTtlCache<String, Object> airQualityCache;
    private final BoundedTtlCache<String, Object> radarCache;

    public WeatherCacheService(WeatherProperties properties) {
        int maxCapacity = properties.getMaxCacheEntries();
        this.weatherCache = new BoundedTtlCache<>(maxCapacity, Duration.ofMinutes(properties.getCacheTtlMinutes()));
        this.airQualityCache = new BoundedTtlCache<>(maxCapacity, Duration.ofMinutes(properties.getAirQualityCacheTtlMinutes()));
        this.radarCache = new BoundedTtlCache<>(maxCapacity, Duration.ofMinutes(properties.getRadarCacheTtlMinutes()));
    }

    /**
     * Produces a normalized, bounded cache key from latitude and longitude rounded to 2 decimal places.
     */
    public String toCoordinateKey(double latitude, double longitude) {
        return String.format(Locale.ROOT, "%.2f:%.2f", latitude, longitude);
    }

    public <T> T getWeather(String key, Class<T> type) {
        return weatherCache.get(key, type);
    }

    public void putWeather(String key, Object value) {
        weatherCache.put(key, value);
    }

    public <T> T getAirQuality(String key, Class<T> type) {
        return airQualityCache.get(key, type);
    }

    public void putAirQuality(String key, Object value) {
        airQualityCache.put(key, value);
    }

    public <T> T getRadar(String key, Class<T> type) {
        return radarCache.get(key, type);
    }

    public void putRadar(String key, Object value) {
        radarCache.put(key, value);
    }

    public int getWeatherCacheSize() {
        return weatherCache.size();
    }

    public int getAirQualityCacheSize() {
        return airQualityCache.size();
    }

    public void clearAll() {
        weatherCache.clear();
        airQualityCache.clear();
        radarCache.clear();
    }

    /**
     * Bounded LRU and TTL Cache with strict capacity enforcement.
     */
    static class BoundedTtlCache<K, V> {

        private final int maxCapacity;
        private final Duration ttl;
        private final ReentrantLock lock = new ReentrantLock();

        private final Map<K, CacheEntry<V>> map;

        public BoundedTtlCache(int maxCapacity, Duration ttl) {
            this.maxCapacity = Math.max(1, maxCapacity);
            this.ttl = ttl;
            this.map = new LinkedHashMap<K, CacheEntry<V>>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<K, CacheEntry<V>> eldest) {
                    return size() > BoundedTtlCache.this.maxCapacity || eldest.getValue().isExpired();
                }
            };
        }

        public <T> T get(K key, Class<T> type) {
            lock.lock();
            try {
                CacheEntry<V> entry = map.get(key);
                if (entry == null) {
                    return null;
                }
                if (entry.isExpired()) {
                    map.remove(key);
                    return null;
                }
                return type.cast(entry.value());
            } finally {
                lock.unlock();
            }
        }

        public void put(K key, V value) {
            lock.lock();
            try {
                Instant expiresAt = Instant.now().plus(ttl);
                map.put(key, new CacheEntry<>(value, expiresAt));
            } finally {
                lock.unlock();
            }
        }

        public int size() {
            lock.lock();
            try {
                return map.size();
            } finally {
                lock.unlock();
            }
        }

        public void clear() {
            lock.lock();
            try {
                map.clear();
            } finally {
                lock.unlock();
            }
        }
    }

    record CacheEntry<V>(V value, Instant expiresAt) {
        public boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }
}

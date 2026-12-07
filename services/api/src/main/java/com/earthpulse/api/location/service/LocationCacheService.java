package com.earthpulse.api.location.service;

import com.earthpulse.api.location.LocationProperties;
import com.earthpulse.api.location.dto.LocationSearchResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Thread-safe bounded in-memory LRU cache with TTL expiration for geographic location search queries.
 * Strictly enforces maximum capacity (1,000 entries) and prevents cache poisoning from empty or failed queries.
 */
@Service
public class LocationCacheService {

    private static final Logger log = LoggerFactory.getLogger(LocationCacheService.class);

    private final LocationProperties properties;
    private final BoundedLocationCache cache;

    public LocationCacheService(LocationProperties properties) {
        this.properties = properties;
        this.cache = new BoundedLocationCache(
                properties.getMaxCacheEntries(),
                Duration.ofMinutes(properties.getCacheTtlMinutes())
        );
    }

    public LocationSearchResponse get(String key) {
        if (key == null) return null;
        return cache.get(key);
    }

    public void put(String key, LocationSearchResponse response) {
        if (response != null && key != null && response.totalCount() > 0) {
            cache.put(key, response, Duration.ofMinutes(properties.getCacheTtlMinutes()));
        }
    }

    public void clear() {
        cache.clear();
    }

    public int size() {
        return cache.size();
    }

    private static final class BoundedLocationCache {
        private final int maxEntries;
        private final Duration defaultTtl;
        private final ReentrantLock lock = new ReentrantLock();
        private final Map<String, CacheEntry> map;

        BoundedLocationCache(int maxEntries, Duration defaultTtl) {
            this.maxEntries = maxEntries;
            this.defaultTtl = defaultTtl;
            this.map = new LinkedHashMap<String, CacheEntry>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > maxEntries;
                }
            };
        }

        public LocationSearchResponse get(String key) {
            lock.lock();
            try {
                CacheEntry entry = map.get(key);
                if (entry == null) {
                    return null;
                }
                if (Instant.now().isAfter(entry.expiresAt())) {
                    map.remove(key);
                    return null;
                }
                LocationSearchResponse res = entry.response();
                return new LocationSearchResponse(
                        res.query(),
                        res.totalCount(),
                        res.results(),
                        res.attribution(),
                        res.attributionUrl(),
                        res.retrievedAt(),
                        true // Mark as cached
                );
            } finally {
                lock.unlock();
            }
        }

        public void put(String key, LocationSearchResponse value, Duration ttl) {
            lock.lock();
            try {
                Duration effectiveTtl = (ttl != null && !ttl.isNegative()) ? ttl : defaultTtl;
                map.put(key, new CacheEntry(value, Instant.now().plus(effectiveTtl)));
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

        public int size() {
            lock.lock();
            try {
                return map.size();
            } finally {
                lock.unlock();
            }
        }
    }

    private record CacheEntry(LocationSearchResponse response, Instant expiresAt) {}
}

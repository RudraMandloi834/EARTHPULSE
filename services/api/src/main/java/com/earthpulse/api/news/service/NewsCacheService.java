package com.earthpulse.api.news.service;

import com.earthpulse.api.news.GdeltNewsProperties;
import com.earthpulse.api.news.dto.NewsResponse;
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
 * Thread-safe bounded LRU in-memory cache for news intelligence queries.
 * Prevents downstream rate limiting, repetitive network overhead, and enables
 * resilient cross-timespan fallback during upstream provider degradation.
 */
@Service
public class NewsCacheService {

    private static final Logger log = LoggerFactory.getLogger(NewsCacheService.class);

    private final GdeltNewsProperties properties;
    private final BoundedNewsCache cache;

    public NewsCacheService(GdeltNewsProperties properties) {
        this.properties = properties;
        this.cache = new BoundedNewsCache(
                properties.getMaxCacheEntries(),
                Duration.ofMinutes(properties.getCacheTtlMinutes())
        );
    }

    public String buildCacheKey(String region, String topic, String q, String timespan, int limit) {
        String r = (region == null ? "global" : region.trim().toLowerCase(Locale.ROOT));
        String t = (topic == null ? "ALL" : topic.trim().toUpperCase(Locale.ROOT));
        String query = (q == null ? "" : q.trim().toLowerCase(Locale.ROOT));
        String ts = (timespan == null ? "24h" : timespan.trim().toLowerCase(Locale.ROOT));
        return String.format("%s:%s:%s:%s:%d", r, t, query, ts, limit);
    }

    public String buildCacheKey(String country, String region, String topic, String q, String timespan, String sortBy, int limit) {
        String c = (country == null ? "" : country.trim().toUpperCase(Locale.ROOT));
        String r = (region == null ? "global" : region.trim().toLowerCase(Locale.ROOT));
        String t = (topic == null ? "ALL" : topic.trim().toUpperCase(Locale.ROOT));
        String query = (q == null ? "" : q.trim().toLowerCase(Locale.ROOT));
        String ts = (timespan == null ? "24h" : timespan.trim().toLowerCase(Locale.ROOT));
        String s = (sortBy == null ? "ranked" : sortBy.trim().toLowerCase(Locale.ROOT));
        return String.format("news:%s:%s:%s:%s:%s:%s:%d", c, r, t, query, ts, s, limit);
    }

    public String buildLocationCacheKey(String city, String region, String country, String timespan, int limit) {
        String c = (city == null ? "" : city.trim().toLowerCase(Locale.ROOT));
        String r = (region == null ? "" : region.trim().toLowerCase(Locale.ROOT));
        String cntry = (country == null ? "" : country.trim().toLowerCase(Locale.ROOT));
        String ts = (timespan == null ? "48h" : timespan.trim().toLowerCase(Locale.ROOT));
        return String.format("location:%s:%s:%s:%s:%d", c, r, cntry, ts, limit);
    }

    public NewsResponse get(String key) {
        return cache.get(key);
    }

    public NewsResponse getStaleIfPresent(String key) {
        return cache.getStale(key);
    }

    /**
     * Finds any previously cached news for the specified city across alternative timespans or scopes.
     * Prevents empty error states when GDELT is in cooldown or degraded.
     */
    public NewsResponse getAnyStaleLocationNewsForCity(String city) {
        if (city == null || city.isBlank()) return null;
        String prefix = "location:" + city.trim().toLowerCase(Locale.ROOT) + ":";
        return cache.findFirstWithPrefix(prefix);
    }

    /**
     * Finds any previously cached news for the specified country code across alternative timespans.
     */
    public NewsResponse getAnyStaleNewsForCountry(String country) {
        if (country == null || country.isBlank()) return null;
        String prefix = "news:" + country.trim().toUpperCase(Locale.ROOT) + ":";
        return cache.findFirstWithPrefix(prefix);
    }

    /**
     * Finds any previously cached news for the specified region (e.g. "india").
     */
    public NewsResponse getAnyStaleNewsForRegion(String region) {
        if (region == null || region.isBlank()) return null;
        String prefix = region.trim().toLowerCase(Locale.ROOT) + ":";
        return cache.findFirstWithPrefix(prefix);
    }

    public void put(String key, NewsResponse response) {
        put(key, response, Duration.ofMinutes(properties.getCacheTtlMinutes()));
    }

    public void put(String key, NewsResponse response, Duration customTtl) {
        if (response != null && key != null) {
            cache.put(key, response, customTtl);
        }
    }

    public int size() {
        return cache.size();
    }

    public void clear() {
        cache.clear();
    }

    private static class BoundedNewsCache {
        private final int maxEntries;
        private final Duration ttl;
        private final ReentrantLock lock = new ReentrantLock();
        private final Map<String, CacheEntry> map;

        public BoundedNewsCache(int maxEntries, Duration ttl) {
            this.maxEntries = maxEntries;
            this.ttl = ttl;
            this.map = new LinkedHashMap<>(maxEntries, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > maxEntries;
                }
            };
        }

        public NewsResponse get(String key) {
            lock.lock();
            try {
                CacheEntry entry = map.get(key);
                if (entry == null) {
                    return null;
                }
                if (entry.isExpired()) {
                    return null;
                }
                return entry.response();
            } finally {
                lock.unlock();
            }
        }

        public NewsResponse getStale(String key) {
            lock.lock();
            try {
                CacheEntry entry = map.get(key);
                if (entry == null) {
                    return null;
                }
                if (entry.fallbackSuccessfulResponse() != null && !entry.fallbackSuccessfulResponse().articles().isEmpty()) {
                    return entry.fallbackSuccessfulResponse().asCached();
                }
                if (entry.response() != null && entry.response().articles() != null && !entry.response().articles().isEmpty()) {
                    return entry.response().asCached();
                }
                return null;
            } finally {
                lock.unlock();
            }
        }

        public NewsResponse findFirstWithPrefix(String prefix) {
            lock.lock();
            try {
                for (Map.Entry<String, CacheEntry> e : map.entrySet()) {
                    if (e.getKey().startsWith(prefix)) {
                        CacheEntry entry = e.getValue();
                        if (entry.fallbackSuccessfulResponse() != null && !entry.fallbackSuccessfulResponse().articles().isEmpty()) {
                            return entry.fallbackSuccessfulResponse().asCached();
                        }
                        if (entry.response() != null && entry.response().articles() != null && !entry.response().articles().isEmpty()) {
                            return entry.response().asCached();
                        }
                    }
                }
                return null;
            } finally {
                lock.unlock();
            }
        }

        public void put(String key, NewsResponse value, Duration entryTtl) {
            lock.lock();
            try {
                Duration effectiveTtl = entryTtl != null ? entryTtl : ttl;
                CacheEntry existing = map.get(key);
                NewsResponse fallback = null;
                if (value != null && "OK".equalsIgnoreCase(value.status()) && value.articles() != null && !value.articles().isEmpty()) {
                    fallback = value;
                } else if (existing != null) {
                    fallback = existing.fallbackSuccessfulResponse();
                }
                map.put(key, new CacheEntry(value, Instant.now().plus(effectiveTtl), fallback));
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

    record CacheEntry(NewsResponse response, Instant expiresAt, NewsResponse fallbackSuccessfulResponse) {
        public boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }
}

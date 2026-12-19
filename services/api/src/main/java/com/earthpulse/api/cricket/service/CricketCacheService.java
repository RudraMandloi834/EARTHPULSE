package com.earthpulse.api.cricket.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * Bounded, O(1) LRU in-memory read/response cache with per-key stampede
 * protection, stale-while-revalidate support, prefix invalidation, and
 * cross-instance PostgreSQL NOTIFY cache coherence.
 *
 * <p>Durable cricket data always lives in PostgreSQL; this cache eliminates
 * redundant database and serialization work on hot public GET endpoints.</p>
 */
@Service
public class CricketCacheService {

    public enum CacheState {
        FRESH,
        STALE,
        MISS
    }

    public record CachedResult<T>(T value, CacheState state, Instant storedAt) {
        public boolean hit() {
            return state != CacheState.MISS;
        }
    }

    public record CacheStats(
            long hits,
            long misses,
            long staleHits,
            long evictions,
            long invalidations,
            long coalescedRefreshes,
            int size,
            int maxEntries) {
    }

    private final Map<String, Entry> entries;
    private final Map<String, ReentrantLock> locks = new ConcurrentHashMap<>();
    private final Set<String> activeRevalidations = ConcurrentHashMap.newKeySet();
    private final int maxEntries;
    private final Clock clock;

    private final AtomicLong hits = new AtomicLong();
    private final AtomicLong misses = new AtomicLong();
    private final AtomicLong staleHits = new AtomicLong();
    private final AtomicLong evictions = new AtomicLong();
    private final AtomicLong invalidations = new AtomicLong();
    private final AtomicLong coalescedRefreshes = new AtomicLong();

    @Autowired
    public CricketCacheService(@Value("${CRICKET_CACHE_MAX_ENTRIES:1000}") int maxEntries) {
        this(maxEntries, Clock.systemUTC());
    }

    CricketCacheService(int maxEntries, Clock clock) {
        this.maxEntries = Math.max(16, maxEntries);
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.entries = new LinkedHashMap<>(128, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
                if (size() > CricketCacheService.this.maxEntries) {
                    evictions.incrementAndGet();
                    return true;
                }
                return false;
            }
        };
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String key, Duration ttl, Supplier<T> loader) {
        Instant now = clock.instant();
        Entry current = getEntry(key);
        if (current != null && current.isFresh(ttl, now)) {
            hits.incrementAndGet();
            return (T) current.value();
        }

        ReentrantLock lock = locks.computeIfAbsent(key, ignored -> new ReentrantLock());
        lock.lock();
        try {
            now = clock.instant();
            current = getEntry(key);
            if (current != null && current.isFresh(ttl, now)) {
                hits.incrementAndGet();
                return (T) current.value();
            }
            misses.incrementAndGet();
            T value = loader.get();
            if (value == null) {
                throw new IllegalStateException("cricket cache loader returned null for key " + key);
            }
            putEntry(key, new Entry(value, clock.instant()));
            return value;
        } finally {
            lock.unlock();
            if (!lock.isLocked() && !lock.hasQueuedThreads()) {
                locks.remove(key, lock);
            }
        }
    }

    /**
     * Serves fresh cache entries immediately; serves entries within {@code hardTtl}
     * immediately as STALE while deduplicating an optional asynchronous revalidation;
     * uses per-key single-flight loading on cache misses to prevent stampedes.
     */
    @SuppressWarnings("unchecked")
    public <T> CachedResult<T> getStaleWhileRevalidate(String key,
                                                       Duration softTtl,
                                                       Duration hardTtl,
                                                       Supplier<T> loader,
                                                       Runnable asyncRevalidator) {
        Instant now = clock.instant();
        Entry current = getEntry(key);
        if (current != null && current.isFresh(softTtl, now)) {
            hits.incrementAndGet();
            return new CachedResult<>((T) current.value(), CacheState.FRESH, current.storedAt());
        }
        if (current != null && current.isUsable(hardTtl, now)) {
            staleHits.incrementAndGet();
            triggerAsyncRevalidation(key, asyncRevalidator);
            return new CachedResult<>((T) current.value(), CacheState.STALE, current.storedAt());
        }

        ReentrantLock lock = locks.computeIfAbsent(key, ignored -> new ReentrantLock());
        lock.lock();
        try {
            now = clock.instant();
            current = getEntry(key);
            if (current != null && current.isFresh(softTtl, now)) {
                hits.incrementAndGet();
                return new CachedResult<>((T) current.value(), CacheState.FRESH, current.storedAt());
            }
            if (current != null && current.isUsable(hardTtl, now)) {
                staleHits.incrementAndGet();
                triggerAsyncRevalidation(key, asyncRevalidator);
                return new CachedResult<>((T) current.value(), CacheState.STALE, current.storedAt());
            }

            misses.incrementAndGet();
            T value = loader.get();
            if (value == null) {
                throw new IllegalStateException("cricket cache loader returned null for key " + key);
            }
            Instant storedAt = clock.instant();
            putEntry(key, new Entry(value, storedAt));
            return new CachedResult<>(value, CacheState.MISS, storedAt);
        } finally {
            lock.unlock();
            if (!lock.isLocked() && !lock.hasQueuedThreads()) {
                locks.remove(key, lock);
            }
        }
    }

    public <T> void put(String key, T value) {
        if (key == null || value == null) {
            return;
        }
        putEntry(key, new Entry(value, clock.instant()));
    }

    public void invalidate(String key) {
        if (key == null) {
            return;
        }
        synchronized (entries) {
            if (entries.remove(key) != null) {
                invalidations.incrementAndGet();
            }
        }
    }

    public void invalidatePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            return;
        }
        synchronized (entries) {
            Iterator<Map.Entry<String, Entry>> it = entries.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getKey().startsWith(prefix)) {
                    it.remove();
                    invalidations.incrementAndGet();
                }
            }
        }
    }

    public void invalidateMatchRelated(String matchId) {
        if (matchId != null && !matchId.isBlank()) {
            invalidate("read:match:" + matchId);
            invalidate("read:scorecard:" + matchId);
        }
        invalidatePrefix("read:live:");
        invalidatePrefix("read:matches:");
        invalidatePrefix("read:competitions:");
        // The featured selection is derived from persisted match state, so any
        // material match change (local upsert or cross-instance event) must
        // drop it. See FeaturedMatchService.CACHE_KEY.
        invalidatePrefix("read:featured");
    }

    public void clear() {
        synchronized (entries) {
            entries.clear();
        }
        activeRevalidations.clear();
    }

    public int size() {
        synchronized (entries) {
            return entries.size();
        }
    }

    public CacheStats stats() {
        return new CacheStats(
                hits.get(),
                misses.get(),
                staleHits.get(),
                evictions.get(),
                invalidations.get(),
                coalescedRefreshes.get(),
                size(),
                maxEntries);
    }

    private Entry getEntry(String key) {
        synchronized (entries) {
            return entries.get(key);
        }
    }

    private void putEntry(String key, Entry entry) {
        synchronized (entries) {
            entries.put(key, entry);
        }
    }

    private void triggerAsyncRevalidation(String key, Runnable asyncRevalidator) {
        if (asyncRevalidator == null) {
            return;
        }
        if (!activeRevalidations.add(key)) {
            coalescedRefreshes.incrementAndGet();
            return;
        }
        try {
            asyncRevalidator.run();
        } finally {
            activeRevalidations.remove(key);
        }
    }

    private record Entry(Object value, Instant storedAt) {
        boolean isFresh(Duration ttl, Instant now) {
            return ttl != null && !ttl.isZero() && !ttl.isNegative()
                    && storedAt.plus(ttl).isAfter(now);
        }

        boolean isUsable(Duration hardTtl, Instant now) {
            return hardTtl != null && !hardTtl.isZero() && !hardTtl.isNegative()
                    && storedAt.plus(hardTtl).isAfter(now);
        }
    }
}

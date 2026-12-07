/**
 * Bounded LRU + TTL cache for server-side weather, air quality, radar, and geocoding.
 * Supports explicit stale fallback while preserving the original data timestamp.
 */

export const CURRENT_WEATHER_CACHE_TTL_MS = 8 * 60 * 1000; // 8 minutes (within 5-10 min target)
export const FORECAST_CACHE_TTL_MS = 20 * 60 * 1000; // 20 minutes (within 15-30 min target)
export const AIR_QUALITY_CACHE_TTL_MS = 12 * 60 * 1000; // 12 minutes (within 10-15 min target)
export const RADAR_CACHE_TTL_MS = 10 * 60 * 1000; // 10 minutes (RainViewer documented cadence)
export const OPENAQ_CACHE_TTL_MS = 15 * 60 * 1000; // 15 minutes for optional ground stations
export const GEOCODING_CACHE_TTL_MS = 24 * 60 * 60 * 1000; // 24 hours for geocoding lookups

export const MAX_WEATHER_STALE_AGE_MS = 2 * 60 * 60 * 1000; // Up to 2h stale fallback on upstream failure
export const MAX_GEOCODING_STALE_AGE_MS = 72 * 60 * 60 * 1000; // Up to 72h stale fallback for geocoding
export const DEFAULT_MAX_CACHE_ENTRIES = 1000;

export type WeatherFreshnessState = "LIVE" | "CACHED" | "STALE";

export interface CacheEntry<T> {
  value: T;
  cachedAtMs: number;
  retrievedAtIso: string;
}

/**
 * Formats rounded geographic cache keys (~1.1 km resolution at equator), matching Spring Boot WeatherCacheService.
 */
export function formatCoordinateCacheKey(lat: number, lon: number, suffix = ""): string {
  const base = `${lat.toFixed(2)}:${lon.toFixed(2)}`;
  return suffix ? `${base}:${suffix}` : base;
}

export class BoundedTtlCache<T> {
  private readonly store = new Map<string, CacheEntry<T>>();
  private readonly maxEntries: number;
  private readonly ttlMs: number;
  private readonly maxStaleMs: number;

  constructor(
    ttlMs: number,
    maxEntries = DEFAULT_MAX_CACHE_ENTRIES,
    maxStaleMs = MAX_WEATHER_STALE_AGE_MS
  ) {
    this.ttlMs = ttlMs;
    this.maxEntries = Math.max(10, maxEntries);
    this.maxStaleMs = Math.max(ttlMs, maxStaleMs);
  }

  getFresh(key: string, nowMs = Date.now()): CacheEntry<T> | null {
    const entry = this.store.get(key);
    if (!entry) return null;

    const age = nowMs - entry.cachedAtMs;
    if (age >= this.ttlMs) {
      return null;
    }

    // Refresh LRU position
    this.store.delete(key);
    this.store.set(key, entry);
    return entry;
  }

  getStale(key: string, nowMs = Date.now()): CacheEntry<T> | null {
    const entry = this.store.get(key);
    if (!entry) return null;

    const age = nowMs - entry.cachedAtMs;
    if (age >= this.maxStaleMs) {
      this.store.delete(key);
      return null;
    }

    return entry;
  }

  set(key: string, value: T, retrievedAtIso: string, nowMs = Date.now()): void {
    if (this.store.has(key)) {
      this.store.delete(key);
    }
    this.store.set(key, {
      value,
      cachedAtMs: nowMs,
      retrievedAtIso,
    });

    while (this.store.size > this.maxEntries) {
      const oldestKey = this.store.keys().next().value;
      if (oldestKey !== undefined) {
        this.store.delete(oldestKey);
      } else {
        break;
      }
    }
  }

  clear(): void {
    this.store.clear();
  }

  size(): number {
    return this.store.size;
  }
}

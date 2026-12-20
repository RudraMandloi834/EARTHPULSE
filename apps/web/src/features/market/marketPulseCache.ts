import type { MarketPulseResponseDto } from "./marketPulseTypes";

/**
 * Bounded last-known-good client snapshot for the Market Pulse strip.
 *
 * Only raw API responses the browser already received are stored. A snapshot
 * is painted immediately on mount/revisit while a live refresh runs in the
 * background; once older than MARKET_SNAPSHOT_STALE_AFTER_MS it is marked
 * stale so the UI never implies old prices are live.
 */
export interface MarketPulseSnapshot {
  savedAt: number;
  data: MarketPulseResponseDto;
}

export interface RestoredMarketPulseSnapshot {
  data: MarketPulseResponseDto;
  savedAt: number;
  ageMs: number;
  stale: boolean;
}

export const MARKET_SNAPSHOT_STORAGE_PREFIX = "earthpulse.market.pulse.v1:";
export const MARKET_SNAPSHOT_TTL_MS = 5 * 60_000;
export const MARKET_SNAPSHOT_STALE_AFTER_MS = 60_000;

const memorySnapshots = new Map<string, MarketPulseSnapshot>();

function normalizeCityToken(city?: string | null): string {
  const clean = (city || "").trim().toLowerCase().replace(/\s+/g, " ");
  if (clean === "bangalore") return "bengaluru";
  return clean;
}

export function buildMarketScopeKey(country?: string | null, city?: string | null): string {
  const normalizedCountry = (country || "").trim().toUpperCase() || "IN";
  return `${normalizedCountry}::${normalizeCityToken(city)}`;
}

function getStorage(): Storage | null {
  if (typeof window === "undefined") return null;
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isValidResponse(value: unknown): value is MarketPulseResponseDto {
  if (!isRecord(value)) return false;
  if (typeof value.selectedCountryCode !== "string") return false;
  if (typeof value.selectedCountryName !== "string") return false;
  if (typeof value.generatedAt !== "string") return false;
  for (const key of ["gold24k", "gold22k", "silver", "petrol", "diesel"] as const) {
    if (!isRecord(value[key])) return false;
  }
  return true;
}

function isSnapshot(value: unknown): value is MarketPulseSnapshot {
  return (
    isRecord(value) &&
    typeof value.savedAt === "number" &&
    Number.isFinite(value.savedAt) &&
    isValidResponse(value.data)
  );
}

function storageKey(scopeKey: string): string {
  return `${MARKET_SNAPSHOT_STORAGE_PREFIX}${scopeKey}`;
}

function readPersisted(scopeKey: string): MarketPulseSnapshot | null {
  const storage = getStorage();
  if (!storage) return null;
  try {
    const raw = storage.getItem(storageKey(scopeKey));
    if (!raw) return null;
    const parsed: unknown = JSON.parse(raw);
    return isSnapshot(parsed) ? parsed : null;
  } catch {
    return null;
  }
}

export function readMarketPulseSnapshot(
  country?: string | null,
  city?: string | null,
  nowMs: number = Date.now()
): RestoredMarketPulseSnapshot | null {
  const scopeKey = buildMarketScopeKey(country, city);
  const snapshot = memorySnapshots.get(scopeKey) ?? readPersisted(scopeKey);
  if (!snapshot) return null;
  const ageMs = nowMs - snapshot.savedAt;
  if (!Number.isFinite(ageMs) || ageMs < 0 || ageMs > MARKET_SNAPSHOT_TTL_MS) {
    memorySnapshots.delete(scopeKey);
    return null;
  }
  const stale = snapshot.data.stale === true || ageMs > MARKET_SNAPSHOT_STALE_AFTER_MS;
  return {
    data: stale && !snapshot.data.stale ? { ...snapshot.data, stale: true } : snapshot.data,
    savedAt: snapshot.savedAt,
    ageMs,
    stale,
  };
}

export function writeMarketPulseSnapshot(
  country: string | null | undefined,
  city: string | null | undefined,
  data: MarketPulseResponseDto,
  nowMs: number = Date.now()
): void {
  if (!isValidResponse(data)) return;
  const scopeKey = buildMarketScopeKey(country, city);
  const snapshot: MarketPulseSnapshot = { savedAt: nowMs, data };
  memorySnapshots.set(scopeKey, snapshot);
  const storage = getStorage();
  if (!storage) return;
  try {
    storage.setItem(storageKey(scopeKey), JSON.stringify(snapshot));
  } catch {
    // Quota/private-mode failures must never affect live market data.
  }
}

export function clearMarketPulseSnapshotsForTest(): void {
  memorySnapshots.clear();
  const storage = getStorage();
  if (!storage) return;
  try {
    const keys: string[] = [];
    for (let i = 0; i < storage.length; i += 1) {
      const key = storage.key(i);
      if (key?.startsWith(MARKET_SNAPSHOT_STORAGE_PREFIX)) keys.push(key);
    }
    keys.forEach((key) => storage.removeItem(key));
  } catch {
    // ignore storage-only failure
  }
}

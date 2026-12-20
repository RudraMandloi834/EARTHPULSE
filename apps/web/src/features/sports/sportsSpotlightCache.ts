import type { CricketDataStatus, CricketFeaturedMatch, CricketMatch } from "./cricketTypes";
import type { SportsSpotlightFeedResponse } from "./sportsIntelligenceTypes";
import { parseSportsSpotlightFeed } from "./sportsIntelligenceApi";

/**
 * Bounded last-known-good client snapshot for the Sports Spotlight carousel.
 *
 * Only raw responses the browser already received are persisted (sessionStorage
 * + in-memory fallback); nothing is synthesized. A cached snapshot paints
 * immediately on a repeat visit while fresh data revalidates in the background.
 * Snapshots older than the stale threshold are explicitly marked stale so old
 * scores or headlines are never presented as live.
 */
export const SPORTS_FEED_SNAPSHOT_KEY = "earthpulse.sports.spotlight.feed.v1";
export const SPORTS_CRICKET_SNAPSHOT_KEY = "earthpulse.sports.spotlight.cricket.v1";
export const SPORTS_SNAPSHOT_TTL_MS = 5 * 60_000;
export const SPORTS_SNAPSHOT_STALE_AFTER_MS = 60_000;

export interface SportsFeedSnapshotRecord {
  savedAt: number;
  feed: SportsSpotlightFeedResponse;
}

export interface RestoredSportsFeedSnapshot {
  feed: SportsSpotlightFeedResponse;
  savedAt: number;
  ageMs: number;
  stale: boolean;
}

export interface SportsCricketSnapshotData {
  liveMatches: CricketMatch[];
  upcomingMatches: CricketMatch[];
  recentResults: CricketMatch[];
  featuredMatch: CricketFeaturedMatch | null;
  dataStatus: CricketDataStatus | null;
}

export interface SportsCricketSnapshotRecord extends SportsCricketSnapshotData {
  savedAt: number;
}

export interface RestoredSportsCricketSnapshot extends SportsCricketSnapshotData {
  savedAt: number;
  ageMs: number;
  stale: boolean;
}

let memoryFeedSnapshot: SportsFeedSnapshotRecord | null = null;
let memoryCricketSnapshot: SportsCricketSnapshotRecord | null = null;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function getStorage(): Storage | null {
  if (typeof window === "undefined") return null;
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}

function readJson(key: string): unknown {
  const storage = getStorage();
  if (!storage) return null;
  try {
    const raw = storage.getItem(key);
    return raw ? (JSON.parse(raw) as unknown) : null;
  } catch {
    return null;
  }
}

function writeJson(key: string, value: unknown): void {
  const storage = getStorage();
  if (!storage) return;
  try {
    storage.setItem(key, JSON.stringify(value));
  } catch {
    // Private mode/quota failures must never affect live rendering.
  }
}

function removeKey(key: string): void {
  const storage = getStorage();
  if (!storage) return;
  try {
    storage.removeItem(key);
  } catch {
    // ignore storage-only failure
  }
}

function isValidMatch(value: unknown): value is CricketMatch {
  return (
    isRecord(value) &&
    typeof value.id === "string" &&
    value.id.trim().length > 0 &&
    (value.title === undefined || typeof value.title === "string")
  );
}

function sanitizeMatches(value: unknown): CricketMatch[] {
  if (!Array.isArray(value)) return [];
  return value.filter(isValidMatch);
}

function isValidFeaturedMatch(value: unknown): value is CricketFeaturedMatch {
  return (
    isRecord(value) &&
    typeof value.matchId === "string" &&
    value.matchId.trim().length > 0
  );
}

function isValidDataStatus(value: unknown): value is CricketDataStatus {
  return (
    isRecord(value) &&
    typeof value.degraded === "boolean" &&
    typeof value.stale === "boolean" &&
    Array.isArray(value.unavailableProviders)
  );
}

function isValidFeedRecord(value: unknown): value is SportsFeedSnapshotRecord {
  if (!isRecord(value) || typeof value.savedAt !== "number" || !Number.isFinite(value.savedAt)) {
    return false;
  }
  const parsed = parseSportsSpotlightFeed(value.feed);
  return Boolean(parsed && parsed.items.length > 0);
}

function isValidCricketRecord(value: unknown): value is SportsCricketSnapshotRecord {
  if (!isRecord(value) || typeof value.savedAt !== "number" || !Number.isFinite(value.savedAt)) {
    return false;
  }
  const live = sanitizeMatches(value.liveMatches);
  const upcoming = sanitizeMatches(value.upcomingMatches);
  const results = sanitizeMatches(value.recentResults);
  const featured = value.featuredMatch === null || isValidFeaturedMatch(value.featuredMatch);
  const status = value.dataStatus === null || isValidDataStatus(value.dataStatus);
  if (!featured || !status) return false;
  return live.length > 0 || upcoming.length > 0 || results.length > 0 || Boolean(value.featuredMatch);
}

function isFresh(savedAt: number, nowMs: number): boolean {
  const ageMs = nowMs - savedAt;
  return Number.isFinite(ageMs) && ageMs >= 0 && ageMs <= SPORTS_SNAPSHOT_TTL_MS;
}

export function readSportsFeedSnapshot(
  nowMs: number = Date.now()
): RestoredSportsFeedSnapshot | null {
  const candidate: unknown = memoryFeedSnapshot ?? readJson(SPORTS_FEED_SNAPSHOT_KEY);
  if (!isValidFeedRecord(candidate)) return null;
  if (!isFresh(candidate.savedAt, nowMs)) {
    memoryFeedSnapshot = null;
    removeKey(SPORTS_FEED_SNAPSHOT_KEY);
    return null;
  }
  const feed = parseSportsSpotlightFeed(candidate.feed);
  if (!feed || feed.items.length === 0) return null;
  const ageMs = Math.max(0, nowMs - candidate.savedAt);
  const stale =
    ageMs > SPORTS_SNAPSHOT_STALE_AFTER_MS || feed.cacheState === "STALE";
  return { feed, savedAt: candidate.savedAt, ageMs, stale };
}

export function writeSportsFeedSnapshot(
  feed: SportsSpotlightFeedResponse | null | undefined,
  nowMs: number = Date.now()
): void {
  if (!feed || !Array.isArray(feed.items) || feed.items.length === 0) return;
  const record: SportsFeedSnapshotRecord = { savedAt: nowMs, feed };
  memoryFeedSnapshot = record;
  writeJson(SPORTS_FEED_SNAPSHOT_KEY, record);
}

export function readSportsCricketSnapshot(
  nowMs: number = Date.now()
): RestoredSportsCricketSnapshot | null {
  const candidate: unknown = memoryCricketSnapshot ?? readJson(SPORTS_CRICKET_SNAPSHOT_KEY);
  if (!isValidCricketRecord(candidate)) return null;
  if (!isFresh(candidate.savedAt, nowMs)) {
    memoryCricketSnapshot = null;
    removeKey(SPORTS_CRICKET_SNAPSHOT_KEY);
    return null;
  }
  const raw = candidate as unknown as Record<string, unknown>;
  const liveMatches = sanitizeMatches(raw.liveMatches);
  const upcomingMatches = sanitizeMatches(raw.upcomingMatches);
  const recentResults = sanitizeMatches(raw.recentResults);
  const featuredMatch = isValidFeaturedMatch(raw.featuredMatch) ? raw.featuredMatch : null;
  const dataStatus = isValidDataStatus(raw.dataStatus) ? raw.dataStatus : null;
  const ageMs = Math.max(0, nowMs - candidate.savedAt);
  const stale =
    ageMs > SPORTS_SNAPSHOT_STALE_AFTER_MS ||
    dataStatus?.stale === true ||
    dataStatus?.dataFreshness === "STALE";
  const restoredStatus = dataStatus
    ? stale
      ? { ...dataStatus, stale: true, dataFreshness: "STALE" as const }
      : dataStatus
    : null;
  return {
    liveMatches,
    upcomingMatches,
    recentResults,
    featuredMatch,
    dataStatus: restoredStatus,
    savedAt: candidate.savedAt,
    ageMs,
    stale,
  };
}

export function writeSportsCricketSnapshot(
  data: SportsCricketSnapshotData,
  nowMs: number = Date.now()
): void {
  const hasContent =
    data.liveMatches.length > 0 ||
    data.upcomingMatches.length > 0 ||
    data.recentResults.length > 0 ||
    data.featuredMatch !== null;
  if (!hasContent) return;
  const record: SportsCricketSnapshotRecord = {
    savedAt: nowMs,
    liveMatches: data.liveMatches,
    upcomingMatches: data.upcomingMatches,
    recentResults: data.recentResults,
    featuredMatch: data.featuredMatch,
    dataStatus: data.dataStatus,
  };
  memoryCricketSnapshot = record;
  writeJson(SPORTS_CRICKET_SNAPSHOT_KEY, record);
}

export function clearSportsSpotlightSnapshotsForTest(): void {
  memoryFeedSnapshot = null;
  memoryCricketSnapshot = null;
  removeKey(SPORTS_FEED_SNAPSHOT_KEY);
  removeKey(SPORTS_CRICKET_SNAPSHOT_KEY);
}

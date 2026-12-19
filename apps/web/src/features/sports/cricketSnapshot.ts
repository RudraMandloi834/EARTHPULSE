import type { CricketCompetition, CricketMatch } from "./cricketTypes";

/**
 * Small, tab-scoped last-known-good snapshot for the Cricket Centre.
 *
 * The snapshot exists only to paint verified data that the browser already
 * received. It is never used to invent a fixture or to bypass the API:
 *  - live scores are only restored for a very short window;
 *  - fixtures/results/competitions expire quickly;
 *  - restored data is always marked stale until a fresh response arrives.
 */

export interface CricketSnapshotCollections {
  live: CricketMatch[];
  upcoming: CricketMatch[];
  results: CricketMatch[];
  competitions: CricketCompetition[];
}

export interface CricketSnapshot {
  savedAt: number;
  collections: CricketSnapshotCollections;
}

const STORAGE_KEY = "earthpulse:cricket-centre:snapshot:v1";
const MAX_SNAPSHOT_AGE_MS = 10 * 60 * 1000;
const MAX_LIVE_AGE_MS = 60 * 1000;
const MAX_ITEMS = 60;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

const VALID_STATUSES = new Set([
  "LIVE",
  "SCHEDULED",
  "COMPLETED",
  "INNINGS_BREAK",
  "DELAYED",
  "INTERRUPTED",
  "STUMPS",
  "ABANDONED",
  "CANCELLED",
  "POSTPONED",
  "NO_RESULT",
  "UNKNOWN",
]);

function isMatch(value: unknown): value is CricketMatch {
  return (
    isRecord(value) &&
    typeof value.id === "string" &&
    typeof value.status === "string" &&
    VALID_STATUSES.has(value.status) &&
    Array.isArray(value.teams)
  );
}

function isCompetition(value: unknown): value is CricketCompetition {
  return isRecord(value) && typeof value.id === "string";
}

function matches(value: unknown): CricketMatch[] {
  return Array.isArray(value) ? value.filter(isMatch).slice(0, MAX_ITEMS) : [];
}

function competitions(value: unknown): CricketCompetition[] {
  return Array.isArray(value) ? value.filter(isCompetition).slice(0, MAX_ITEMS) : [];
}

function getStorage(): Storage | null {
  if (typeof window === "undefined") return null;
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}

export function readCricketSnapshot(now = Date.now()): CricketSnapshot | null {
  const storage = getStorage();
  if (!storage) return null;

  let parsed: unknown;
  try {
    const raw = storage.getItem(STORAGE_KEY);
    if (!raw) return null;
    parsed = JSON.parse(raw) as unknown;
  } catch {
    return null;
  }

  if (!isRecord(parsed) || typeof parsed.savedAt !== "number") return null;
  const age = now - parsed.savedAt;
  if (!Number.isFinite(age) || age < 0 || age > MAX_SNAPSHOT_AGE_MS) {
    try {
      storage.removeItem(STORAGE_KEY);
    } catch {
      // Storage can be unavailable in private modes; ignore only the cache.
    }
    return null;
  }

  const source = isRecord(parsed.collections) ? parsed.collections : {};
  const collections: CricketSnapshotCollections = {
    // Never restore an old live score as if it were current.
    live: age <= MAX_LIVE_AGE_MS ? matches(source.live) : [],
    upcoming: matches(source.upcoming),
    results: matches(source.results),
    competitions: competitions(source.competitions),
  };

  const hasAny =
    collections.live.length > 0 ||
    collections.upcoming.length > 0 ||
    collections.results.length > 0 ||
    collections.competitions.length > 0;
  return hasAny ? { savedAt: parsed.savedAt, collections } : null;
}

export function writeCricketSnapshot(
  collections: CricketSnapshotCollections,
  now = Date.now()
): void {
  const storage = getStorage();
  if (!storage) return;

  try {
    storage.setItem(
      STORAGE_KEY,
      JSON.stringify({
        savedAt: now,
        collections: {
          live: collections.live.slice(0, MAX_ITEMS),
          upcoming: collections.upcoming.slice(0, MAX_ITEMS),
          results: collections.results.slice(0, MAX_ITEMS),
          competitions: collections.competitions.slice(0, MAX_ITEMS),
        },
      })
    );
  } catch {
    // A full/disabled storage must never affect the live experience.
  }
}

export function clearCricketSnapshot(): void {
  const storage = getStorage();
  if (!storage) return;
  try {
    storage.removeItem(STORAGE_KEY);
  } catch {
    // Ignore storage-only failure.
  }
}

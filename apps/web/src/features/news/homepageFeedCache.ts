import type {
  FirstPartyCollectionStatusDto,
  PersonalizedArticleDto,
} from "@/lib/api";
import {
  filterFreshArticles,
  HOME_STORY_MAX_AGE_MS,
} from "./liveFeedReconciliation";

/**
 * Best-effort last-good snapshot for the homepage carousel.
 *
 * It is deliberately client-only and non-authoritative: every snapshot is
 * re-filtered against the publication freshness window before it can be shown,
 * and the homepage always starts a background refresh. Its only job is to let
 * an already-seen batch of stories paint immediately on repeat loads or when
 * navigating back to `/`, instead of blocking the carousel on a cold API call.
 */
export interface HomepageFeedSnapshot {
  articles: PersonalizedArticleDto[];
  collectionStatus: FirstPartyCollectionStatusDto | null;
  lastUpdatedAt: string | null;
  /** Active publication window that produced this snapshot. */
  maxAgeMs: number;
  savedAtMs: number;
}

export const HOMEPAGE_SNAPSHOT_STORAGE_KEY = "earthpulse.homepage.feed.v1";
export const HOMEPAGE_SNAPSHOT_MAX_AGE_MS = 6 * 60 * 60 * 1000;
const MAX_SNAPSHOT_ARTICLES = 60;

let memorySnapshot: HomepageFeedSnapshot | null = null;

function isSnapshot(value: unknown): value is HomepageFeedSnapshot {
  if (!value || typeof value !== "object") return false;
  const candidate = value as Partial<HomepageFeedSnapshot>;
  return (
    Array.isArray(candidate.articles) &&
    typeof candidate.savedAtMs === "number" &&
    Number.isFinite(candidate.savedAtMs) &&
    (candidate.maxAgeMs === undefined || Number.isFinite(candidate.maxAgeMs))
  );
}

function readPersistedSnapshot(): HomepageFeedSnapshot | null {
  if (typeof window === "undefined") return null;
  try {
    const raw = window.sessionStorage.getItem(HOMEPAGE_SNAPSHOT_STORAGE_KEY);
    if (!raw) return null;
    const parsed: unknown = JSON.parse(raw);
    return isSnapshot(parsed) ? parsed : null;
  } catch {
    return null;
  }
}

/**
 * Returns a snapshot that is still inside its publication window, or null.
 * Stale stories are never resurrected: they are filtered with the same rules
 * as the live feed before any UI reads them.
 */
export function readHomepageFeedSnapshot(
  nowMs: number = Date.now()
): HomepageFeedSnapshot | null {
  const snapshot = memorySnapshot ?? readPersistedSnapshot();
  if (!snapshot) return null;
  if (nowMs - snapshot.savedAtMs > HOMEPAGE_SNAPSHOT_MAX_AGE_MS) return null;

  const maxAgeMs = snapshot.maxAgeMs > 0 ? snapshot.maxAgeMs : HOME_STORY_MAX_AGE_MS;
  const freshArticles = filterFreshArticles(snapshot.articles, nowMs, maxAgeMs);
  if (freshArticles.length === 0) return null;

  return { ...snapshot, articles: freshArticles, maxAgeMs };
}

export function writeHomepageFeedSnapshot(input: {
  articles: PersonalizedArticleDto[];
  collectionStatus: FirstPartyCollectionStatusDto | null;
  lastUpdatedAt: string | null;
  maxAgeMs: number;
  nowMs?: number;
}): void {
  if (input.articles.length === 0) return;
  const snapshot: HomepageFeedSnapshot = {
    articles: input.articles.slice(0, MAX_SNAPSHOT_ARTICLES),
    collectionStatus: input.collectionStatus,
    lastUpdatedAt: input.lastUpdatedAt,
    maxAgeMs: input.maxAgeMs,
    savedAtMs: input.nowMs ?? Date.now(),
  };
  memorySnapshot = snapshot;
  if (typeof window === "undefined") return;
  try {
    window.sessionStorage.setItem(HOMEPAGE_SNAPSHOT_STORAGE_KEY, JSON.stringify(snapshot));
  } catch {
    // Quota/private-mode failures must never break the live feed.
  }
}

/** Test-only reset so later specs do not inherit an earlier snapshot. */
export function clearHomepageFeedSnapshotForTest(): void {
  resetHomepageFeedSnapshotMemoryForTest();
  if (typeof window === "undefined") return;
  try {
    window.sessionStorage.removeItem(HOMEPAGE_SNAPSHOT_STORAGE_KEY);
  } catch {
    // ignore
  }
}

/** Test-only memory reset that leaves sessionStorage intact. */
export function resetHomepageFeedSnapshotMemoryForTest(): void {
  memorySnapshot = null;
}

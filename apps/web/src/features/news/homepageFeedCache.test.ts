import { afterEach, describe, expect, it, vi } from "vitest";
import type { PersonalizedArticleDto } from "@/lib/api";
import { HOME_STORY_MAX_AGE_MS } from "./liveFeedReconciliation";
import {
  HOMEPAGE_SNAPSHOT_MAX_AGE_MS,
  HOMEPAGE_SNAPSHOT_STORAGE_KEY,
  clearHomepageFeedSnapshotForTest,
  readHomepageFeedSnapshot,
  resetHomepageFeedSnapshotMemoryForTest,
  writeHomepageFeedSnapshot,
} from "./homepageFeedCache";

function makeArticle(overrides: Partial<PersonalizedArticleDto> = {}): PersonalizedArticleDto {
  return {
    id: "art-200",
    title: "Verified grid operator publishes corridor maintenance schedule",
    summary: "The schedule was confirmed by two independent publishers.",
    canonicalUrl: "https://example.com/news/grid-maintenance",
    publisherDomain: "example.com",
    publisherName: "Example Wire",
    provider: "earthpulse-rss",
    publishedAt: new Date(Date.now() - 30 * 60 * 1000).toISOString(),
    publishedAtConfidence: "EXACT",
    collectedAt: new Date().toISOString(),
    sourceName: "National News",
    language: "en",
    primaryCategory: "ENERGY_INFRASTRUCTURE",
    primaryCategoryDisplayName: "Energy & Infrastructure",
    country: "India",
    countryCode: "IN",
    stateProvince: "Delhi",
    city: "New Delhi",
    latitude: 28.6139,
    longitude: 77.209,
    locationPrecision: "CITY",
    geographicScope: "LOCAL",
    corroborationCount: 2,
    corroborationStrength: "DEVELOPING",
    publisherReliabilityScore: 0.9,
    breakingNewsState: "NONE",
    isBreaking: false,
    clusterId: "cluster-2",
    clusterTitle: "Grid maintenance",
    clusterEvolutionState: "STABLE",
    eventImpactScore: 0.4,
    deduplicatedWireCount: 2,
    relatedPublisherDomains: ["example.org"],
    factualScore: 0.9,
    personalizationBoost: 0,
    personalizedScore: 0.8,
    matchedInterests: [],
    matchedCategories: [],
    matchedRegions: [],
    relevanceReasons: [],
    ...overrides,
  };
}

function installSessionStorage(existing?: Map<string, string>) {
  const store = existing ?? new Map<string, string>();
  Object.defineProperty(globalThis, "window", {
    configurable: true,
    value: {
      sessionStorage: {
        getItem: (key: string) => store.get(key) ?? null,
        setItem: (key: string, value: string) => void store.set(key, value),
        removeItem: (key: string) => void store.delete(key),
      },
    },
  });
  return store;
}

afterEach(() => {
  clearHomepageFeedSnapshotForTest();
  delete (globalThis as { window?: unknown }).window;
  vi.restoreAllMocks();
});

describe("homepage feed snapshot cache", () => {
  it("serves the last-good stories immediately while preserving the active window", () => {
    const nowMs = Date.now();
    writeHomepageFeedSnapshot({
      articles: [makeArticle({ id: "art-a" }), makeArticle({ id: "art-b" })],
      collectionStatus: null,
      lastUpdatedAt: "2026-12-07T10:00:00.000Z",
      maxAgeMs: HOME_STORY_MAX_AGE_MS,
      nowMs,
    });

    const snapshot = readHomepageFeedSnapshot(nowMs + 5_000);
    expect(snapshot).not.toBeNull();
    expect(snapshot?.articles.map((a) => a.id)).toEqual(["art-a", "art-b"]);
    expect(snapshot?.lastUpdatedAt).toBe("2026-12-07T10:00:00.000Z");
    expect(snapshot?.maxAgeMs).toBe(HOME_STORY_MAX_AGE_MS);
  });

  it("drops stories that have crossed the publication cutoff instead of resurrecting them", () => {
    const nowMs = Date.now();
    const staleArticle = makeArticle({
      publishedAt: new Date(nowMs - 12 * 60 * 60 * 1000).toISOString(),
    });
    writeHomepageFeedSnapshot({
      articles: [staleArticle],
      collectionStatus: null,
      lastUpdatedAt: null,
      maxAgeMs: HOME_STORY_MAX_AGE_MS,
      nowMs,
    });

    expect(readHomepageFeedSnapshot(nowMs)).toBeNull();
  });

  it("ignores a snapshot older than the cross-navigation retention limit", () => {
    const nowMs = Date.now();
    writeHomepageFeedSnapshot({
      articles: [makeArticle()],
      collectionStatus: null,
      lastUpdatedAt: null,
      maxAgeMs: HOME_STORY_MAX_AGE_MS,
      nowMs: nowMs - HOMEPAGE_SNAPSHOT_MAX_AGE_MS - 1_000,
    });

    expect(readHomepageFeedSnapshot(nowMs)).toBeNull();
  });

  it("persists to sessionStorage so a full reload can paint before the API responds", () => {
    const store = installSessionStorage();
    const nowMs = Date.now();
    writeHomepageFeedSnapshot({
      articles: [makeArticle({ id: "persisted-art" })],
      collectionStatus: null,
      lastUpdatedAt: null,
      maxAgeMs: HOME_STORY_MAX_AGE_MS,
      nowMs,
    });
    expect(store.has(HOMEPAGE_SNAPSHOT_STORAGE_KEY)).toBe(true);

    // Simulate a fresh JS context (memory cleared) that still has sessionStorage.
    resetHomepageFeedSnapshotMemoryForTest();
    delete (globalThis as { window?: unknown }).window;
    installSessionStorage(store);

    const snapshot = readHomepageFeedSnapshot(nowMs + 1_000);
    expect(snapshot?.articles.map((a) => a.id)).toEqual(["persisted-art"]);
  });

  it("never throws when sessionStorage is unavailable or corrupt", () => {
    Object.defineProperty(globalThis, "window", {
      configurable: true,
      value: {
        sessionStorage: {
          getItem: () => {
            throw new Error("SecurityError");
          },
          setItem: () => {
            throw new Error("QuotaExceededError");
          },
          removeItem: () => {
            throw new Error("SecurityError");
          },
        },
      },
    });

    expect(() =>
      writeHomepageFeedSnapshot({
        articles: [makeArticle()],
        collectionStatus: null,
        lastUpdatedAt: null,
        maxAgeMs: HOME_STORY_MAX_AGE_MS,
      })
    ).not.toThrow();
    expect(readHomepageFeedSnapshot()).not.toBeNull();
  });

  it("does not persist an empty batch", () => {
    writeHomepageFeedSnapshot({
      articles: [],
      collectionStatus: null,
      lastUpdatedAt: null,
      maxAgeMs: HOME_STORY_MAX_AGE_MS,
    });
    expect(readHomepageFeedSnapshot()).toBeNull();
  });
});

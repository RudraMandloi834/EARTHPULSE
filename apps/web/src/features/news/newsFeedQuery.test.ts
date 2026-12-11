import { describe, expect, it } from "vitest";
import {
  buildFirstPartyFeedRequestParams,
  CANONICAL_FEED_CATEGORIES,
  filterFeedItemsByPublishWindow,
  INITIAL_NEWS_FEED_QUERY,
  mapTopicOrCategoryToCanonical,
  newsFeedQueryReducer,
  resolveFeedPublishWindow,
  serializeFeedScopeKey,
  shouldClearFeedOnQueryChange,
} from "./newsFeedQuery";
import { DEFAULT_NEWS_PREFERENCES } from "./userPreferences";

describe("newsFeedQuery centralized state & parameter mapping", () => {
  it("exposes all 14 canonical categories plus ALL", () => {
    expect(CANONICAL_FEED_CATEGORIES).toHaveLength(15);
    const ids = CANONICAL_FEED_CATEGORIES.map((item) => item.id);
    expect(ids).toContain("ALL");
    expect(ids).toContain("POLITICS_GOVERNMENT");
    expect(ids).toContain("TECHNOLOGY_AI");
    expect(ids).toContain("ENERGY_INFRASTRUCTURE");
    expect(ids).toContain("EDUCATION");
    expect(ids).toContain("SPORTS");
    expect(ids).toContain("ENTERTAINMENT");
    expect(ids).toContain("CRIME_PUBLIC_SAFETY");
  });

  it("combines country, canonical category, and timeRange independently while resetting page to 0", () => {
    let state = { ...INITIAL_NEWS_FEED_QUERY, page: 3 };

    state = newsFeedQueryReducer(state, { type: "SET_COUNTRY", country: "uk" });
    expect(state.country).toBe("GB");
    expect(state.page).toBe(0);

    state = newsFeedQueryReducer(state, { type: "SET_CATEGORY", category: "TECH" });
    expect(state.country).toBe("GB");
    expect(state.category).toBe("TECHNOLOGY_AI");
    expect(state.page).toBe(0);

    state = newsFeedQueryReducer(state, { type: "SET_TIME_RANGE", timeRange: "7d" });
    expect(state.country).toBe("GB");
    expect(state.category).toBe("TECHNOLOGY_AI");
    expect(state.timeRange).toBe("7d");
    expect(state.page).toBe(0);

    state = newsFeedQueryReducer(state, { type: "SET_PAGE", page: 2 });
    expect(state.page).toBe(2);

    state = newsFeedQueryReducer(state, { type: "SET_COUNTRY", country: "IN" });
    expect(state.country).toBe("IN");
    expect(state.category).toBe("TECHNOLOGY_AI");
    expect(state.timeRange).toBe("7d");
    expect(state.page).toBe(0);
  });

  it("clears all filters back to default Global / ALL / 30d state", () => {
    let state = newsFeedQueryReducer(INITIAL_NEWS_FEED_QUERY, { type: "SET_COUNTRY", country: "US" });
    state = newsFeedQueryReducer(state, { type: "SET_CATEGORY", category: "SPORTS" });
    state = newsFeedQueryReducer(state, { type: "SET_TIME_RANGE", timeRange: "24h" });
    state = newsFeedQueryReducer(state, { type: "SET_SEARCH_QUERY", q: "cricket" });
    state = newsFeedQueryReducer(state, { type: "TOGGLE_BREAKING_ONLY" });

    const cleared = newsFeedQueryReducer(state, { type: "CLEAR_FILTERS" });
    expect(cleared.country).toBe("");
    expect(cleared.category).toBe("ALL");
    expect(cleared.timeRange).toBe("30d");
    expect(cleared.q).toBe("");
    expect(cleared.breakingOnly).toBe(false);
    expect(cleared.page).toBe(0);
  });

  it("maps legacy topic aliases and omits Global/ALL/Null Island params from API payload", () => {
    expect(mapTopicOrCategoryToCanonical("FINANCE")).toBe("BANKING_FINANCE");
    expect(mapTopicOrCategoryToCanonical("POLITICS")).toBe("POLITICS_GOVERNMENT");
    expect(mapTopicOrCategoryToCanonical("SPORTS")).toBe("SPORTS");

    const globalPayload = buildFirstPartyFeedRequestParams(
      INITIAL_NEWS_FEED_QUERY,
      { ...DEFAULT_NEWS_PREFERENCES, enabled: false },
      { lat: 0, lon: 0 }
    );
    expect(globalPayload.country).toBeUndefined();
    expect(globalPayload.category).toBeUndefined();
    expect(globalPayload.timeRange).toBe("30d");
    expect(globalPayload.contextLat).toBeUndefined();
    expect(globalPayload.contextLon).toBeUndefined();

    const filteredState = {
      ...INITIAL_NEWS_FEED_QUERY,
      country: "IN",
      category: "TECHNOLOGY_AI",
      timeRange: "24h" as const,
      q: "semiconductor",
    };
    const filteredPayload = buildFirstPartyFeedRequestParams(
      filteredState,
      { ...DEFAULT_NEWS_PREFERENCES, enabled: true, interests: ["TECH"] },
      { lat: 12.97, lon: 77.59 }
    );
    expect(filteredPayload.country).toBe("IN");
    expect(filteredPayload.category).toBe("TECHNOLOGY_AI");
    expect(filteredPayload.timeRange).toBe("24h");
    expect(filteredPayload.q).toBe("semiconductor");
    expect(filteredPayload.contextLat).toBe(12.97);
    expect(filteredPayload.contextLon).toBe(77.59);
  });

  it("flags stale-feed clearance when country, category, or timeRange changes", () => {
    const base = INITIAL_NEWS_FEED_QUERY;
    const countryChanged = newsFeedQueryReducer(base, { type: "SET_COUNTRY", country: "IN" });
    const categoryChanged = newsFeedQueryReducer(countryChanged, {
      type: "SET_CATEGORY",
      category: "HEALTH",
    });
    const timelineChanged = newsFeedQueryReducer(categoryChanged, {
      type: "SET_TIME_RANGE",
      timeRange: "1h",
    });

    expect(shouldClearFeedOnQueryChange(base, countryChanged)).toBe(true);
    expect(shouldClearFeedOnQueryChange(countryChanged, categoryChanged)).toBe(true);
    expect(shouldClearFeedOnQueryChange(categoryChanged, timelineChanged)).toBe(true);
    expect(shouldClearFeedOnQueryChange(timelineChanged, timelineChanged)).toBe(false);

    expect(serializeFeedScopeKey(base)).not.toBe(serializeFeedScopeKey(countryChanged));
    expect(serializeFeedScopeKey(countryChanged)).not.toBe(serializeFeedScopeKey(categoryChanged));
    expect(serializeFeedScopeKey(categoryChanged)).not.toBe(serializeFeedScopeKey(timelineChanged));
  });

  it("never shows old or untimestamped stories in the strict 1-hour Global News window", () => {
    const nowMs = Date.UTC(2026, 11, 6, 12, 0, 0);
    const items = [
      { id: "fresh", publishedAt: new Date(nowMs - 20 * 60_000).toISOString(), publishedAtConfidence: "EXACT" },
      { id: "edge", publishedAt: new Date(nowMs - 59 * 60_000).toISOString(), publishedAtConfidence: "EXACT" },
      { id: "old", publishedAt: new Date(nowMs - 61 * 60_000).toISOString(), publishedAtConfidence: "EXACT" },
      { id: "collected-only", publishedAt: new Date(nowMs - 5 * 60_000).toISOString(), publishedAtConfidence: "FALLBACK" },
      { id: "missing", publishedAt: null, publishedAtConfidence: "EXACT" },
      { id: "invalid", publishedAt: "not-a-date", publishedAtConfidence: "EXACT" },
      { id: "future", publishedAt: new Date(nowMs + 3 * 3_600_000).toISOString(), publishedAtConfidence: "EXACT" },
    ];

    expect(filterFeedItemsByPublishWindow(items, "1h", nowMs).map((item) => item.id)).toEqual([
      "fresh",
      "edge",
    ]);
    // Wider windows still exclude fallback, missing, invalid, and implausible future dates.
    expect(filterFeedItemsByPublishWindow(items, "24h", nowMs).map((item) => item.id)).toEqual([
      "fresh",
      "edge",
      "old",
    ]);
  });

  it("enforces exact age boundaries (1h, 24h, 48h, 7d), rejects future/fallback/invalid, and sorts newest-to-oldest", () => {
    const nowMs = Date.UTC(2026, 11, 6, 12, 0, 0);
    const at = (hours: number, id: string, confidence = "EXACT") => ({
      id,
      publishedAt: new Date(nowMs - hours * 3_600_000).toISOString(),
      publishedAtConfidence: confidence,
    });
    // Shuffled to verify newest-to-oldest ordering by real publication timestamp.
    const items = [
      at(60, "60h"),
      at(2, "2h"),
      at(8 * 24, "8d"),
      at(30, "30h"),
      at(0.5, "30m"),
      at(4 * 24, "96h"),
      at(-0.1, "future-6m"),
      at(10, "fallback-10h", "FALLBACK"),
      { id: "missing", publishedAt: null, publishedAtConfidence: "EXACT" },
      { id: "invalid", publishedAt: "invalid-ts", publishedAtConfidence: "EXACT" },
    ];

    // 1h: 0-1 hour old
    expect(filterFeedItemsByPublishWindow(items, "1h", nowMs).map((i) => i.id)).toEqual(["30m"]);
    // 24h: 0-24 hours old
    expect(filterFeedItemsByPublishWindow(items, "24h", nowMs).map((i) => i.id)).toEqual([
      "30m",
      "2h",
    ]);
    // 48h: 24-48 hours old (2h, 30m, 60h, 96h, 8d excluded; 30h included)
    expect(filterFeedItemsByPublishWindow(items, "48h", nowMs).map((i) => i.id)).toEqual([
      "30h",
    ]);
    // 7d: 48 hours-7 days old (2h, 30m, 30h, 8d excluded; 60h & 96h newest-to-oldest)
    expect(filterFeedItemsByPublishWindow(items, "7d", nowMs).map((i) => i.id)).toEqual([
      "60h",
      "96h",
    ]);
  });

  it("applies identical age boundaries to Global News and Location News", () => {
    const nowMs = Date.UTC(2026, 11, 6, 12, 0, 0);
    const globalItems = [
      { id: "30m", publishedAt: new Date(nowMs - 30 * 60_000).toISOString(), publishedAtConfidence: "EXACT" },
      { id: "2h", publishedAt: new Date(nowMs - 2 * 3_600_000).toISOString(), publishedAtConfidence: "EXACT" },
      { id: "30h", publishedAt: new Date(nowMs - 30 * 3_600_000).toISOString(), publishedAtConfidence: "EXACT" },
      { id: "60h", publishedAt: new Date(nowMs - 60 * 3_600_000).toISOString(), publishedAtConfidence: "EXACT" },
      { id: "8d", publishedAt: new Date(nowMs - 8 * 86_400_000).toISOString(), publishedAtConfidence: "EXACT" },
    ];
    const locationItems = globalItems.map((item) => ({ ...item, city: "Bengaluru" }));

    for (const range of ["1h", "24h", "48h", "7d"] as const) {
      expect(filterFeedItemsByPublishWindow(locationItems, range, nowMs).map((i) => i.id)).toEqual(
        filterFeedItemsByPublishWindow(globalItems, range, nowMs).map((i) => i.id)
      );
    }

    expect(resolveFeedPublishWindow("1h")).toEqual({ minAgeMs: 0, maxAgeMs: 1 * 3_600_000 });
    expect(resolveFeedPublishWindow("24h")).toEqual({ minAgeMs: 0, maxAgeMs: 24 * 3_600_000 });
    expect(resolveFeedPublishWindow("48h")).toEqual({ minAgeMs: 24 * 3_600_000, maxAgeMs: 48 * 3_600_000 });
    expect(resolveFeedPublishWindow("7d")).toEqual({ minAgeMs: 48 * 3_600_000, maxAgeMs: 7 * 86_400_000 });
  });

  it("keeps the News Feed on the default candidate selection (no geo_balanced)", () => {
    const params = buildFirstPartyFeedRequestParams(INITIAL_NEWS_FEED_QUERY, {
      ...DEFAULT_NEWS_PREFERENCES,
      enabled: false,
    });
    expect(params.selection).toBeUndefined();
    expect(params.country).toBeUndefined();
    expect(params.size).toBe(INITIAL_NEWS_FEED_QUERY.size);
  });
});

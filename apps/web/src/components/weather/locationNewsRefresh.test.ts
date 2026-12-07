import { describe, expect, it, vi, afterEach } from "vitest";
import { fetchFirstPartyLocationNews, type FirstPartyFeedResponse } from "@/lib/api";
import {
  createLocationNewsRequestRuntime,
  executeLocationNewsFetch,
  formatLocationRefreshedLabel,
  type LocationNewsRefreshControllerState,
} from "./locationNewsRefresh";

function makeFeed(
  items: Array<{ id: string; title: string; publishedAt?: string }>,
  generatedAt = "2026-12-07T11:10:00.000Z"
): FirstPartyFeedResponse {
  return {
    status: items.length > 0 ? "OK" : "NO_MATCHES",
    sourceAttribution: "EARTHPULSE First-Party News Collection & Intelligence Archive",
    mode: "geographic",
    sortBy: "ranked",
    timeRange: "48h",
    personalizationApplied: false,
    chronologicalOrderPreserved: false,
    page: 0,
    size: 30,
    totalElements: items.length,
    totalPages: items.length > 0 ? 1 : 0,
    isFirst: true,
    isLast: true,
    deduplicatedCount: 0,
    items: items.map((item) => ({
      id: item.id,
      title: item.title,
      summary: "Summary text",
      canonicalUrl: `https://indianexpress.com/${item.id}`,
      publisherDomain: "indianexpress.com",
      publisherName: "The Indian Express",
      provider: "earthpulse-rss",
      publishedAt: item.publishedAt ?? "2026-12-07T10:50:00.000Z",
      publishedAtConfidence: "EXACT",
      collectedAt: "2026-12-07T10:55:00.000Z",
      sourceName: "Indian Express Top Feed",
      language: "en",
      primaryCategory: "POLITICS_GOVERNMENT",
      primaryCategoryDisplayName: "Politics & Government",
      country: "India",
      countryCode: "IN",
      stateProvince: "Delhi",
      city: "Delhi",
      latitude: 28.6139,
      longitude: 77.209,
      geographicScope: "LOCAL",
      corroborationCount: 1,
      corroborationStrength: "SINGLE_SOURCE",
      publisherReliabilityScore: 90,
      breakingNewsState: "NORMAL",
      isBreaking: false,
      clusterId: null,
      clusterTitle: null,
      clusterEvolutionState: null,
      eventImpactScore: null,
      deduplicatedWireCount: 1,
      relatedPublisherDomains: ["indianexpress.com"],
      factualScore: 0.72,
      personalizationBoost: 0,
      personalizedScore: 0.72,
      matchedInterests: [],
      matchedCategories: [],
      matchedRegions: [],
      relevanceReasons: [],
    })),
    collectionStatus: {
      activePublishersCount: 19,
      allowedPublishersCount: 17,
      healthySourcesCount: 33,
      totalSourcesCount: 39,
      totalCollectedArticles: 5748,
      totalProcessedArticles: 5748,
      pendingProcessingCount: 0,
      failedProcessingCount: 0,
      lastSuccessfulCollectionAt: "2026-12-07T10:59:27Z",
      lastSuccessfulProcessingAt: "2026-12-07T10:59:56Z",
      latestArticlePublishedAt: "2026-12-07T10:57:01Z",
      dataFreshness: "FRESH",
      lastCollectionStatus: "COMPLETED",
      lastCollectionError: null,
      collectionInProgress: false,
      processingDelayed: false,
      coverageNotice: "17 policy-verified publishers",
    },
    validationWarnings: [],
    factualIntegrityNotice: "Verified archive.",
    generatedAt,
  };
}

function createHarness() {
  const runtime = createLocationNewsRequestRuntime();
  const state: LocationNewsRefreshControllerState = {
    locationFeed: null,
    newsStatus: "OK",
    isNewsLoading: false,
    refreshedAt: null,
    noNewerStories: false,
    refreshError: null,
  };
  const loadingStates: boolean[] = [];

  const applyPatch = (patch: Partial<LocationNewsRefreshControllerState>) => {
    Object.assign(state, patch);
    if (patch.isNewsLoading !== undefined) {
      loadingStates.push(patch.isNewsLoading);
    }
  };

  return { runtime, state, loadingStates, applyPatch };
}

describe("Location News manual refresh flow", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("sends refresh=1 and no-cache headers for manual refresh on active location and filters", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
      ok: true,
      json: async () => makeFeed([{ id: "del-1", title: "Delhi Metro phase update" }]),
    } as Response);

    const res = await fetchFirstPartyLocationNews({
      city: "Delhi",
      country: "India",
      countryCode: "IN",
      timespan: "48h",
      category: "POLITICS_GOVERNMENT",
      lat: 28.6139,
      lon: 77.209,
      limit: 30,
      refresh: true,
    });

    expect(res?.items).toHaveLength(1);
    const [url, init] = fetchSpy.mock.calls[0];
    expect(String(url)).toContain("/api/v1/news/feed/location?");
    expect(String(url)).toContain("city=Delhi");
    expect(String(url)).toContain("timespan=48h");
    expect(String(url)).toContain("category=POLITICS_GOVERNMENT");
    expect(String(url)).toContain("refresh=1");
    expect(init?.cache).toBe("no-store");
    expect((init?.headers as Record<string, string>)?.["Cache-Control"]).toBe("no-cache");
  });

  it("shows loading state, updates list and refreshedAt when new stories arrive", async () => {
    const { runtime, state, loadingStates, applyPatch } = createHarness();
    state.locationFeed = makeFeed(
      [{ id: "del-1", title: "Older Delhi story" }],
      "2026-12-07T11:00:00.000Z"
    );

    const updatedFeed = makeFeed(
      [
        { id: "del-2", title: "New Delhi transit dispatch" },
        { id: "del-1", title: "Older Delhi story" },
      ],
      "2026-12-07T11:12:00.000Z"
    );

    const ok = await executeLocationNewsFetch({
      runtime,
      scope: { city: "Delhi", timespan: "24h", category: "" },
      manualRefresh: true,
      getCurrentFeed: () => state.locationFeed,
      fetcher: async () => updatedFeed,
      onStateChange: applyPatch,
    });

    expect(ok).toBe(true);
    expect(loadingStates).toEqual([true, false]);
    expect(state.locationFeed?.items.map((i) => i.id)).toEqual(["del-2", "del-1"]);
    expect(state.refreshedAt).toBe("2026-12-07T11:12:00.000Z");
    expect(state.noNewerStories).toBe(false);
    expect(state.refreshError).toBeNull();
    expect(
      formatLocationRefreshedLabel(state.refreshedAt, state.noNewerStories, Date.parse("2026-12-07T11:12:10.000Z"))
    ).toBe("Updated just now");
  });

  it("updates refreshedAt and reports truthful 'Updated just now — no newer stories' when list is unchanged", async () => {
    const { runtime, state, applyPatch } = createHarness();
    state.locationFeed = makeFeed(
      [{ id: "del-1", title: "Existing Delhi story" }],
      "2026-12-07T11:00:00.000Z"
    );

    const unchangedFeed = makeFeed(
      [{ id: "del-1", title: "Existing Delhi story" }],
      "2026-12-07T11:15:00.000Z"
    );

    const ok = await executeLocationNewsFetch({
      runtime,
      scope: { city: "Delhi", timespan: "48h", category: "" },
      manualRefresh: true,
      getCurrentFeed: () => state.locationFeed,
      fetcher: async () => unchangedFeed,
      onStateChange: applyPatch,
    });

    expect(ok).toBe(true);
    expect(state.refreshedAt).toBe("2026-12-07T11:15:00.000Z");
    expect(state.noNewerStories).toBe(true);
    expect(
      formatLocationRefreshedLabel(state.refreshedAt, state.noNewerStories, Date.parse("2026-12-07T11:15:05.000Z"))
    ).toBe("Updated just now — no newer stories");
  });

  it("preserves existing valid stories and shows visible error feedback when manual refresh fails", async () => {
    const { runtime, state, applyPatch } = createHarness();
    const initialFeed = makeFeed(
      [{ id: "del-1", title: "Verified Delhi report" }],
      "2026-12-07T11:00:00.000Z"
    );
    state.locationFeed = initialFeed;
    state.refreshedAt = "2026-12-07T11:00:00.000Z";

    const ok = await executeLocationNewsFetch({
      runtime,
      scope: { city: "Delhi", timespan: "24h", category: "" },
      manualRefresh: true,
      getCurrentFeed: () => state.locationFeed,
      fetcher: async () => null,
      onStateChange: applyPatch,
    });

    expect(ok).toBe(false);
    expect(state.locationFeed?.items.map((i) => i.id)).toEqual(["del-1"]);
    expect(state.refreshedAt).toBe("2026-12-07T11:00:00.000Z");
    expect(state.refreshError).toContain("Unable to refresh location news");
    expect(state.isNewsLoading).toBe(false);
  });

  it("prevents duplicate simultaneous requests on rapid refresh clicks", async () => {
    const { runtime, state, applyPatch } = createHarness();
    state.locationFeed = makeFeed([{ id: "del-1", title: "Existing Delhi story" }]);

    let resolveFetch!: (value: FirstPartyFeedResponse) => void;
    const fetcher = vi.fn(
      () =>
        new Promise<FirstPartyFeedResponse>((resolve) => {
          resolveFetch = resolve;
        })
    );

    const p1 = executeLocationNewsFetch({
      runtime,
      scope: { city: "Delhi", timespan: "48h", category: "" },
      manualRefresh: true,
      getCurrentFeed: () => state.locationFeed,
      fetcher,
      onStateChange: applyPatch,
    });

    const p2 = executeLocationNewsFetch({
      runtime,
      scope: { city: "Delhi", timespan: "48h", category: "" },
      manualRefresh: true,
      getCurrentFeed: () => state.locationFeed,
      fetcher,
      onStateChange: applyPatch,
    });

    expect(fetcher).toHaveBeenCalledTimes(1);
    expect(await p2).toBe(false);

    resolveFetch(makeFeed([{ id: "del-1", title: "Existing Delhi story" }], "2026-12-07T11:20:00.000Z"));
    expect(await p1).toBe(true);
    expect(fetcher).toHaveBeenCalledTimes(1);
  });

  it("aborts older in-flight responses when location or filter changes so stale data never overwrites", async () => {
    const { runtime, state, applyPatch } = createHarness();

    let resolveDelhi!: (val: FirstPartyFeedResponse) => void;
    let resolveMumbai!: (val: FirstPartyFeedResponse) => void;

    const pDelhi = executeLocationNewsFetch({
      runtime,
      scope: { city: "Delhi", timespan: "24h", category: "" },
      manualRefresh: true,
      getCurrentFeed: () => state.locationFeed,
      fetcher: (_signal) =>
        new Promise<FirstPartyFeedResponse>((resolve) => {
          resolveDelhi = resolve;
        }),
      onStateChange: applyPatch,
    });

    const pMumbai = executeLocationNewsFetch({
      runtime,
      scope: { city: "Mumbai", timespan: "24h", category: "" },
      manualRefresh: false,
      getCurrentFeed: () => state.locationFeed,
      fetcher: (_signal) =>
        new Promise<FirstPartyFeedResponse>((resolve) => {
          resolveMumbai = resolve;
        }),
      onStateChange: applyPatch,
    });

    // Resolve Mumbai first, then stale Delhi arrives late
    resolveMumbai(makeFeed([{ id: "bom-1", title: "Mumbai coastal corridor update" }]));
    await pMumbai;

    resolveDelhi(makeFeed([{ id: "del-stale", title: "Stale Delhi response" }]));
    await pDelhi;

    expect(state.locationFeed?.items.map((i) => i.id)).toEqual(["bom-1"]);
  });
});

import { describe, it, expect, vi, afterEach } from "vitest";
import {
  fetchFirstPartyFeed,
  fetchFirstPartyFeedStatus,
  fetchSupportedCountries,
  FirstPartyCollectionStatusDto,
  FirstPartyFeedResponse,
} from "@/lib/api";
import {
  formatFreshnessAge,
  getFirstPartyUiState,
  getFreshnessBadgeClass,
  getNextAutoRefreshDelayMs,
  shouldTriggerVisibilityRefresh,
} from "./NewsDrawer";

const sampleStatus = (overrides: Partial<FirstPartyCollectionStatusDto> = {}): FirstPartyCollectionStatusDto => ({
  activePublishersCount: 21,
  allowedPublishersCount: 2,
  healthySourcesCount: 5,
  totalSourcesCount: 5,
  totalCollectedArticles: 186,
  totalProcessedArticles: 186,
  pendingProcessingCount: 0,
  failedProcessingCount: 0,
  lastSuccessfulCollectionAt: "2026-12-03T08:00:00Z",
  lastSuccessfulProcessingAt: "2026-12-03T08:01:00Z",
  latestArticlePublishedAt: "2026-12-03T07:50:00Z",
  dataFreshness: "FRESH",
  lastCollectionStatus: "COMPLETED",
  lastCollectionError: null,
  collectionInProgress: false,
  processingDelayed: false,
  coverageNotice: "2 policy-verified (ALLOWED) publishers actively polled out of 21 registered sources.",
  ...overrides,
});

const sampleFeed = (overrides: Partial<FirstPartyFeedResponse> = {}): FirstPartyFeedResponse => ({
  status: "OK",
  sourceAttribution: "EARTHPULSE First-Party News Intelligence",
  mode: "top_stories",
  sortBy: "ranked",
  timeRange: "30d",
  personalizationApplied: false,
  chronologicalOrderPreserved: false,
  page: 0,
  size: 20,
  totalElements: 1,
  totalPages: 1,
  isFirst: true,
  isLast: true,
  deduplicatedCount: 0,
  items: [
    {
      id: "art-1",
      title: "Chennai green corridor grid milestone",
      summary: "Verified first-party report",
      canonicalUrl: "https://thehindu.com/business/grid",
      publisherDomain: "thehindu.com",
      publisherName: "The Hindu",
      provider: "earthpulse-rss",
      publishedAt: "2026-12-03T07:50:00Z",
      publishedAtConfidence: "EXACT",
      collectedAt: "2026-12-03T08:00:00Z",
      sourceName: "The Hindu Business RSS",
      language: "en",
      primaryCategory: "ENERGY_INFRASTRUCTURE",
      primaryCategoryDisplayName: "Energy & Infrastructure",
      country: "India",
      countryCode: "IN",
      stateProvince: "Tamil Nadu",
      city: "Chennai",
      latitude: 13.0827,
      longitude: 80.2707,
      geographicScope: "LOCAL",
      corroborationCount: 2,
      corroborationStrength: "DEVELOPING",
      publisherReliabilityScore: 86,
      breakingNewsState: "NORMAL",
      isBreaking: false,
      clusterId: null,
      clusterTitle: null,
      clusterEvolutionState: null,
      eventImpactScore: null,
      deduplicatedWireCount: 1,
      relatedPublisherDomains: ["thehindu.com"],
      factualScore: 0.78,
      personalizationBoost: 0,
      personalizedScore: 0.78,
      matchedInterests: [],
      matchedCategories: [],
      matchedRegions: [],
      relevanceReasons: [],
    },
  ],
  collectionStatus: sampleStatus(),
  validationWarnings: [],
  factualIntegrityNotice: "Verified first-party news intelligence.",
  generatedAt: "2026-12-03T08:05:00Z",
  ...overrides,
});

describe("Phase 13O First-Party Global News API & UI State Contracts", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("queries GET /api/v1/news/feed with no-store cache, filter params, and strips (0,0) null-island coordinates", async () => {
    const mockFetch = vi.spyOn(globalThis, "fetch").mockResolvedValue({
      ok: true,
      json: async () => sampleFeed(),
    } as Response);

    const res = await fetchFirstPartyFeed({
      country: "IN",
      category: "TECHNOLOGY_AI",
      timeRange: "24h",
      q: "semiconductor",
      mode: "top_stories",
      sortBy: "ranked",
      personalized: false,
      contextLat: 0,
      contextLon: 0,
    });

    expect(res).not.toBeNull();
    expect(res?.sourceAttribution).toBe("EARTHPULSE First-Party News Intelligence");
    expect(res?.items[0]?.provider).toBe("earthpulse-rss");
    expect(res?.items[0]?.sourceName).toBe("The Hindu Business RSS");
    expect(res?.items[0]?.publishedAtConfidence).toBe("EXACT");

    expect(mockFetch).toHaveBeenCalledTimes(1);
    const [url, init] = mockFetch.mock.calls[0];
    const urlStr = String(url);
    expect(urlStr.startsWith("/api/v1/news/feed")).toBe(true);
    expect(urlStr).not.toContain("localhost:8080");
    const parsed = new URL(urlStr, "http://localhost");
    expect(parsed.pathname).toBe("/api/v1/news/feed");
    expect(init?.method).toBe("GET");
    expect(init?.cache).toBe("no-store");
    expect(parsed.searchParams.get("country")).toBe("IN");
    expect(parsed.searchParams.get("category")).toBe("TECHNOLOGY_AI");
    expect(parsed.searchParams.get("timeRange")).toBe("24h");
    expect(parsed.searchParams.get("q")).toBe("semiconductor");
    expect(parsed.searchParams.get("mode")).toBe("top_stories");
    expect(parsed.searchParams.get("sortBy")).toBe("ranked");
    expect(parsed.searchParams.get("personalized")).toBe("false");
    expect(parsed.searchParams.has("lat")).toBe(false);
    expect(parsed.searchParams.has("lon")).toBe(false);
  });

  it("queries /api/v1/news/feed/status and returns null gracefully on backend outage", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
      ok: true,
      json: async () => sampleStatus({ pendingProcessingCount: 5, processingDelayed: true }),
    } as Response);

    const okStatus = await fetchFirstPartyFeedStatus();
    expect(okStatus?.pendingProcessingCount).toBe(5);
    expect(okStatus?.processingDelayed).toBe(true);

    vi.spyOn(globalThis, "fetch").mockRejectedValueOnce(new Error("ECONNREFUSED"));
    const downStatus = await fetchFirstPartyFeedStatus();
    expect(downStatus).toBeNull();
  });

  it("classifies EMPTY vs NO_MATCHES vs REQUEST_FAILED vs LOADING vs OK truthfully without GDELT fallback", () => {
    expect(getFirstPartyUiState("OK", null, true)).toBe("LOADING");
    expect(getFirstPartyUiState("REQUEST_FAILED", null, false)).toBe("REQUEST_FAILED");
    expect(getFirstPartyUiState("INVALID_FILTER", null, false)).toBe("INVALID_FILTER");

    const emptyDbFeed = sampleFeed({
      status: "EMPTY",
      items: [],
      collectionStatus: sampleStatus({ totalProcessedArticles: 0, dataFreshness: "UNOBSERVED" }),
    });
    expect(getFirstPartyUiState("EMPTY", emptyDbFeed, false)).toBe("EMPTY");

    const noMatchesFeed = sampleFeed({
      status: "NO_MATCHES",
      items: [],
      collectionStatus: sampleStatus({ totalProcessedArticles: 186, dataFreshness: "RECENT" }),
    });
    expect(getFirstPartyUiState("NO_MATCHES", noMatchesFeed, false)).toBe("NO_MATCHES");

    expect(getFirstPartyUiState("OK", sampleFeed(), false)).toBe("OK");
  });

  it("formats freshness ages and exposes truthful FRESH/RECENT/STALE/ERROR/UNOBSERVED badge styles", () => {
    expect(formatFreshnessAge(0, null)).toBe("< 1m ago");
    expect(formatFreshnessAge(14, null)).toBe("14m ago");
    expect(formatFreshnessAge(125, null)).toBe("2h ago");
    expect(formatFreshnessAge(4320, null)).toBe("3d ago");
    expect(formatFreshnessAge(null, null)).toBe("No articles");

    expect(getFreshnessBadgeClass("FRESH")).toContain("emerald");
    expect(getFreshnessBadgeClass("RECENT")).toContain("cyan");
    expect(getFreshnessBadgeClass("STALE")).toContain("amber");
    expect(getFreshnessBadgeClass("ERROR")).toContain("rose");
    expect(getFreshnessBadgeClass("UNOBSERVED")).toContain("#121B2C");
  });

  it("computes polite visibility-aware auto-refresh delays and focus refresh gating", () => {
    expect(getNextAutoRefreshDelayMs(true, true, "live", false)).toBe(30_000);
    expect(getNextAutoRefreshDelayMs(true, true, "live", true)).toBe(15_000);
    expect(getNextAutoRefreshDelayMs(false, true, "live", false)).toBeNull();
    expect(getNextAutoRefreshDelayMs(true, false, "live", false)).toBeNull();
    expect(getNextAutoRefreshDelayMs(true, true, "archive", false)).toBeNull();

    const now = 1_700_000_060_000;
    expect(
      shouldTriggerVisibilityRefresh({
        autoRefreshEnabled: true,
        isOpen: true,
        activeTab: "live",
        isHidden: false,
        isLoading: false,
        lastSyncedAtMs: now - 35_000,
        nowMs: now,
      })
    ).toBe(true);

    // Avoid redundant refresh when tab was synced less than 30s ago or hidden
    expect(
      shouldTriggerVisibilityRefresh({
        autoRefreshEnabled: true,
        isOpen: true,
        activeTab: "live",
        isHidden: false,
        isLoading: false,
        lastSyncedAtMs: now - 10_000,
        nowMs: now,
      })
    ).toBe(false);
    expect(
      shouldTriggerVisibilityRefresh({
        autoRefreshEnabled: true,
        isOpen: true,
        activeTab: "live",
        isHidden: true,
        isLoading: false,
        lastSyncedAtMs: now - 45_000,
        nowMs: now,
      })
    ).toBe(false);
  });

  it("propagates AbortError on superseded filter requests while returning null cleanly on HTTP errors", async () => {
    const controller = new AbortController();
    const abortError = new DOMException("The operation was aborted.", "AbortError");
    vi.spyOn(globalThis, "fetch").mockRejectedValueOnce(abortError);
    controller.abort();

    await expect(
      fetchFirstPartyFeed({ country: "US", timeRange: "24h" }, controller.signal)
    ).rejects.toMatchObject({ name: "AbortError" });

    vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
      ok: false,
      status: 503,
    } as Response);
    await expect(fetchFirstPartyFeed({ country: "GB", timeRange: "7d" })).resolves.toBeNull();
  });

  it("falls back cleanly to /api/v1/backend/news/feed when Vercel reports 503 DATABASE_UNAVAILABLE", async () => {
    const mockFeed = sampleFeed();
    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValueOnce({
        ok: false,
        status: 503,
        clone: () => ({
          json: async () => ({ status: "DATABASE_UNAVAILABLE" }),
        }),
      } as unknown as Response)
      .mockResolvedValueOnce({
        ok: true,
        json: async () => mockFeed,
      } as Response);

    const res = await fetchFirstPartyFeed({ size: 5, timeRange: "24h" });
    expect(res).toEqual(mockFeed);
    expect(fetchSpy).toHaveBeenCalledTimes(2);
    expect(String(fetchSpy.mock.calls[0][0])).toContain("/api/v1/news/feed?");
    expect(String(fetchSpy.mock.calls[1][0])).toContain("/api/v1/backend/news/feed?");
  });

  it("routes all ordinary Global News, Status, and Country reads via same-origin Vercel API without Render dependency", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValue({
      ok: true,
      json: async () => sampleFeed(),
    } as Response);

    await fetchFirstPartyFeed({ timeRange: "24h" });
    await fetchFirstPartyFeedStatus();
    await fetchSupportedCountries();

    const calledUrls = fetchSpy.mock.calls.map((c) => String(c[0]));
    expect(calledUrls[0].startsWith("/api/v1/news/feed?")).toBe(true);
    expect(calledUrls[1]).toBe("/api/v1/news/feed/status");
    expect(calledUrls[2]).toBe("/api/v1/news/countries");
    for (const u of calledUrls) {
      expect(u).not.toContain("localhost:8080");
      expect(u).not.toContain("onrender.com");
    }
  });
});

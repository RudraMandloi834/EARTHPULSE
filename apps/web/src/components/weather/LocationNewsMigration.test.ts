import { describe, it, expect, vi, afterEach } from "vitest";
import fs from "node:fs";
import path from "node:path";
import {
  fetchFirstPartyLocationNews,
  FirstPartyCollectionStatusDto,
  FirstPartyFeedResponse,
} from "@/lib/api";
import {
  formatDailyDate,
  getAqiCategory,
  getLocationNewsUiState,
  getLocationProviderBadgeLabel,
  getWeatherIconComponent,
  getWindDirectionCardinal,
  selectLocationNewsFeed,
} from "./EnvironmentalDetailPanel";

const sampleStatus = (
  overrides: Partial<FirstPartyCollectionStatusDto> = {}
): FirstPartyCollectionStatusDto => ({
  activePublishersCount: 19,
  allowedPublishersCount: 17,
  healthySourcesCount: 33,
  totalSourcesCount: 39,
  totalCollectedArticles: 2324,
  totalProcessedArticles: 2324,
  pendingProcessingCount: 0,
  failedProcessingCount: 0,
  lastSuccessfulCollectionAt: "2026-12-03T14:01:34Z",
  lastSuccessfulProcessingAt: "2026-12-03T14:01:45Z",
  latestArticlePublishedAt: "2026-12-03T14:00:06Z",
  dataFreshness: "FRESH",
  lastCollectionStatus: "COMPLETED",
  lastCollectionError: null,
  collectionInProgress: false,
  processingDelayed: false,
  coverageNotice: "17 policy-verified (ALLOWED) publishers actively polled.",
  latestArticleAgeMinutes: 5,
  ...overrides,
});

const sampleLocationFeed = (
  overrides: Partial<FirstPartyFeedResponse> = {}
): FirstPartyFeedResponse => ({
  status: "OK",
  sourceAttribution: "EARTHPULSE First-Party News Collection & Intelligence Archive",
  mode: "geographic",
  sortBy: "ranked",
  timeRange: "48h",
  personalizationApplied: false,
  chronologicalOrderPreserved: false,
  page: 0,
  size: 30,
  totalElements: 1,
  totalPages: 1,
  isFirst: true,
  isLast: true,
  deduplicatedCount: 0,
  items: [
    {
      id: "loc-art-1",
      title: "Bengaluru Metro plans 2 airport links as part of expansion across 4 corridors",
      summary: "Transit expansion plan reviewed.",
      canonicalUrl: "https://indianexpress.com/article/cities/bangalore/metro-links",
      publisherDomain: "indianexpress.com",
      publisherName: "The Indian Express",
      provider: "earthpulse-rss",
      publishedAt: "2026-12-03T13:43:25Z",
      publishedAtConfidence: "EXACT",
      collectedAt: "2026-12-03T14:01:32Z",
      sourceName: "Indian Express Top Feed",
      language: "en",
      primaryCategory: "POLITICS_GOVERNMENT",
      primaryCategoryDisplayName: "Politics & Government",
      country: "India",
      countryCode: "IN",
      stateProvince: "Karnataka",
      city: "Bengaluru",
      latitude: 12.9716,
      longitude: 77.5946,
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
    },
  ],
  collectionStatus: sampleStatus(),
  validationWarnings: [],
  factualIntegrityNotice: "Verified first-party archive.",
  generatedAt: "2026-12-03T14:05:00Z",
  ...overrides,
});

describe("Phase 13T — Location News First-Party Feed Migration", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("calls ONLY /api/v1/news/feed/location with location, coordinate, timespan, and category filters", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
      ok: true,
      json: async () => sampleLocationFeed(),
    } as Response);

    const res = await fetchFirstPartyLocationNews({
      city: "Bengaluru",
      region: "Karnataka",
      country: "India",
      countryCode: "IN",
      timespan: "7d",
      category: "POLITICS_GOVERNMENT",
      lat: 12.9716,
      lon: 77.5946,
      limit: 30,
    });

    expect(res?.status).toBe("OK");
    expect(res?.items[0]?.publisherName).toBe("The Indian Express");
    expect(fetchSpy).toHaveBeenCalledTimes(1);

    const [url, init] = fetchSpy.mock.calls[0];
    const urlStr = String(url);
    expect(urlStr).toContain("/api/v1/news/feed/location?");
    expect(urlStr).not.toContain("/api/v1/news/location?");
    expect(urlStr).toContain("city=Bengaluru");
    expect(urlStr).toContain("region=Karnataka");
    expect(urlStr).toContain("countryCode=IN");
    expect(urlStr).toContain("timespan=7d");
    expect(urlStr).toContain("category=POLITICS_GOVERNMENT");
    expect(urlStr).toContain("lat=12.9716");
    expect(urlStr).toContain("lon=77.5946");
    expect(init?.cache).toBe("no-store");
  });

  it("never falls back to GDELT cooldown and distinguishes API errors from honest NO_MATCHES", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
      ok: false,
      status: 503,
      json: async () => ({ message: "Service unavailable" }),
    } as unknown as Response);

    const errRes = await fetchFirstPartyLocationNews({
      city: "Razavi Khorasan",
      country: "Iran",
      countryCode: "IR",
      timespan: "48h",
    });
    expect(errRes).toBeNull();
    expect(getLocationNewsUiState("REQUEST_FAILED", errRes, false)).toBe("REQUEST_FAILED");

    const noMatchesFeed = sampleLocationFeed({
      status: "NO_MATCHES",
      totalElements: 0,
      items: [],
      collectionStatus: sampleStatus({ totalProcessedArticles: 2324, dataFreshness: "FRESH" }),
    });
    expect(getLocationNewsUiState("NO_MATCHES", noMatchesFeed, false)).toBe("NO_MATCHES");

    const emptyArchiveFeed = sampleLocationFeed({
      status: "EMPTY",
      totalElements: 0,
      items: [],
      collectionStatus: sampleStatus({ totalProcessedArticles: 0, dataFreshness: "UNOBSERVED" }),
    });
    expect(getLocationNewsUiState("EMPTY", emptyArchiveFeed, false)).toBe("EMPTY");
    expect(getLocationNewsUiState("OK", null, true)).toBe("LOADING");
    expect(getLocationNewsUiState("OK", sampleLocationFeed(), false)).toBe("OK");
  });

  it("falls back to first-party backend API only when Next.js route reports DATABASE_NOT_CONFIGURED", async () => {
    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValueOnce({
        ok: false,
        status: 503,
        clone: () => ({
          json: async () => ({ status: "DATABASE_NOT_CONFIGURED" }),
        }),
        json: async () => ({ status: "DATABASE_NOT_CONFIGURED" }),
      } as unknown as Response)
      .mockResolvedValueOnce({
        ok: true,
        status: 200,
        json: async () => sampleLocationFeed(),
      } as unknown as Response);

    const res = await fetchFirstPartyLocationNews({
      city: "Bengaluru",
      countryCode: "IN",
      timespan: "48h",
    });

    expect(res?.status).toBe("OK");
    expect(res?.items[0]?.city).toBe("Bengaluru");
    expect(fetchSpy).toHaveBeenCalledTimes(2);
    expect(String(fetchSpy.mock.calls[0][0])).toContain("/api/v1/news/feed/location?");
    expect(String(fetchSpy.mock.calls[1][0])).toContain("/news/feed/location?");
  });

  it("applies exact 1h, 24h, 48h, and 7d age boundaries to Location News without silent fallback", () => {
    const nowMs = Date.UTC(2026, 11, 6, 12, 0, 0);
    const template = sampleLocationFeed().items[0];
    const at = (hours: number, id: string, confidence = "EXACT") => ({
      ...template,
      id,
      publishedAt: new Date(nowMs - hours * 3_600_000).toISOString(),
      publishedAtConfidence: confidence,
    });
    const feed = sampleLocationFeed({
      items: [
        at(60, "60h"),
        at(2, "2h"),
        at(8 * 24, "8d"),
        at(30, "30h"),
        at(0.5, "30m"),
        at(-0.2, "future"),
        at(5, "fallback", "FALLBACK"),
      ],
    });

    expect(selectLocationNewsFeed(feed, "1h", nowMs)?.items.map((i) => i.id)).toEqual(["30m"]);
    expect(selectLocationNewsFeed(feed, "24h", nowMs)?.items.map((i) => i.id)).toEqual([
      "30m",
      "2h",
    ]);
    expect(selectLocationNewsFeed(feed, "48h", nowMs)?.items.map((i) => i.id)).toEqual(["30h"]);
    expect(selectLocationNewsFeed(feed, "7d", nowMs)?.items.map((i) => i.id)).toEqual(["60h"]);

    // When the window has no matching articles (e.g. only 2h articles when viewing 48h or 7d), stay NO_MATCHES.
    const onlyNew = sampleLocationFeed({ items: [at(2, "2h")] });
    const empty48 = selectLocationNewsFeed(onlyNew, "48h", nowMs);
    expect(empty48?.items).toHaveLength(0);
    expect(empty48?.status).toBe("NO_MATCHES");
    const empty7d = selectLocationNewsFeed(onlyNew, "7d", nowMs);
    expect(empty7d?.items).toHaveLength(0);
    expect(empty7d?.status).toBe("NO_MATCHES");
  });

  it("removes GDELT cooldown banners/client calls from EnvironmentalDetailPanel and preserves Atmosphere helpers", () => {
    const panelPath = path.resolve(
      process.cwd(),
      "src/components/weather/EnvironmentalDetailPanel.tsx"
    );
    const source = fs.readFileSync(panelPath, "utf8");

    expect(source).not.toContain("GDELT Rate Limit Active");
    expect(source).not.toContain("GDELT Upstream Cooldown");
    expect(source).not.toContain("fetchLocationNews");
    expect(source).toContain("fetchFirstPartyLocationNews");

    expect(getLocationProviderBadgeLabel("earthpulse-rss")).toBe("First-Party RSS");
    expect(getLocationProviderBadgeLabel("earthpulse-crawler")).toBe("Permitted Crawl");

    // Atmosphere & Weather helpers remain intact
    expect(getWindDirectionCardinal(0)).toBe("N (0°)");
    expect(getWindDirectionCardinal(90)).toBe("E (90°)");
    expect(formatDailyDate("2026-12-03")).toBeTruthy();
    expect(getWeatherIconComponent(0, true)).toBeTruthy();
    expect(getAqiCategory(25).label).toBeTruthy();
  });
});

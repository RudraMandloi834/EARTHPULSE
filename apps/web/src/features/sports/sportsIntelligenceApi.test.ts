import { afterEach, describe, expect, it, vi } from "vitest";
import {
  clearSportsApiCaches,
  fetchSportsSpotlight,
  parseSportsSpotlightFeed,
} from "./sportsIntelligenceApi";

function validPayload() {
  return {
    status: "OK",
    generatedAt: "2026-12-18T12:00:00Z",
    cacheState: "FRESH",
    items: [
      {
        type: "BREAKING_NEWS",
        key: "news:a-1",
        sport: "CRICKET",
        sportLabel: "Cricket",
        eventGroupKey: "title:event",
        score: 9.4,
        rankReasons: ["BREAKING"],
        match: null,
        news: {
          id: "a-1",
          title: "Cricket World Cup final postponed",
          summary: "Heavy rain delayed the final.",
          url: "https://news.example.com/a-1",
          imageUrl: null,
          sourceName: "Example Sports Desk",
          publisherDomain: "news.example.com",
          publishedAt: "2026-12-18T11:45:00Z",
          collectedAt: "2026-12-18T11:50:00Z",
          publishedAtConfidence: "EXACT",
          sportTopic: "CRICKET",
          sportTopicLabel: "Cricket",
          isBreaking: true,
          breakingNewsState: "BREAKING",
          corroborationCount: 4,
          corroborationStrength: "STRONG",
          publisherReliabilityScore: 82,
          eventImpactScore: 0.7,
          relatedPublisherDomains: ["news.example.com"],
          factualScore: 0.8,
        },
        stale: false,
        winnerLabel: null,
        competition: null,
        venue: null,
        startTime: null,
        whyItMatters: "Covered by 4 independent publishers.",
      },
    ],
    meta: {
      verifiedSportsArticlesAvailable: 1,
      newsConsidered: 1,
      matchesIncluded: 0,
      candidatesWindow: 60,
      cricketAvailable: true,
      notice: "Ranking uses verified evidence only.",
    },
  };
}

afterEach(() => {
  clearSportsApiCaches();
  vi.unstubAllGlobals();
});

describe("sports intelligence API client", () => {
  it("keeps a valid feed and its transparent coverage counters", () => {
    const parsed = parseSportsSpotlightFeed(validPayload());

    expect(parsed).not.toBeNull();
    expect(parsed?.items).toHaveLength(1);
    expect(parsed?.items[0]?.news?.title).toContain("postponed");
    expect(parsed?.meta?.verifiedSportsArticlesAvailable).toBe(1);
    expect(parsed?.meta?.notice).toContain("verified evidence");
  });

  it("drops malformed cards instead of rendering a half-populated card", () => {
    const payload = validPayload();
    (payload.items as unknown[]).push({ type: "LIVE_MATCH" });
    (payload.items as unknown[]).push({ key: "no-type", news: null, match: null });

    const parsed = parseSportsSpotlightFeed(payload);

    expect(parsed?.items).toHaveLength(1);
  });

  it("rejects a response that is not a feed envelope", () => {
    expect(parseSportsSpotlightFeed(null)).toBeNull();
    expect(parseSportsSpotlightFeed("nope")).toBeNull();
    expect(parseSportsSpotlightFeed([])).toBeNull();
  });

  it("reads the unified feed through the same-origin sports proxy", async () => {
    const fetchMock = vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) => ({
      ok: true,
      status: 200,
      json: async () => validPayload(),
    }));
    vi.stubGlobal("fetch", fetchMock);

    const result = await fetchSportsSpotlight(12);

    expect(result.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const requested = String(fetchMock.mock.calls[0]?.[0]);
    expect(requested).toBe("/api/v1/sports/spotlight?limit=12");
  });

  it("serves the cached feed without a second network request", async () => {
    const fetchMock = vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) => ({
      ok: true,
      status: 200,
      json: async () => validPayload(),
    }));
    vi.stubGlobal("fetch", fetchMock);

    const first = await fetchSportsSpotlight(12);
    const second = await fetchSportsSpotlight(12);

    expect(first.ok).toBe(true);
    expect(second.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("degrades gracefully when the backend is unavailable", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new Error("network down");
      })
    );

    const result = await fetchSportsSpotlight(12);

    expect(result.ok).toBe(false);
    if (!result.ok) {
      expect(result.code).toBe("NETWORK_ERROR");
    }
  });

  it("bounds the requested limit to the backend contract", async () => {
    const fetchMock = vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) => ({
      ok: true,
      status: 200,
      json: async () => validPayload(),
    }));
    vi.stubGlobal("fetch", fetchMock);

    await fetchSportsSpotlight(999);

    expect(String(fetchMock.mock.calls[0]?.[0])).toContain("limit=20");
  });
});

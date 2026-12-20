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

describe("sports intelligence API timeout and abort behaviour", () => {
  it("returns ABORTED immediately when the caller signal is already aborted", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const controller = new AbortController();
    controller.abort();

    const result = await fetchSportsSpotlight(12, controller.signal);

    expect(result.ok).toBe(false);
    if (!result.ok) expect(result.code).toBe("ABORTED");
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("aborts a stalled sports request at the bounded timeout", async () => {
    vi.useFakeTimers();
    try {
      vi.stubGlobal(
        "fetch",
        vi.fn((_url: RequestInfo | URL, init?: RequestInit) => {
          return new Promise((_resolve, reject) => {
            init?.signal?.addEventListener("abort", () => {
              reject(Object.assign(new Error("aborted"), { name: "AbortError" }));
            });
          });
        })
      );

      const pending = fetchSportsSpotlight(12);
      await vi.advanceTimersByTimeAsync(6_100);
      const result = await pending;

      expect(result.ok).toBe(false);
      if (!result.ok) expect(result.code).toBe("TIMEOUT");
    } finally {
      vi.useRealTimers();
    }
  });
});

describe("sports intelligence API resilience", () => {
  it("deduplicates concurrent callers onto one network request", async () => {
    let release: (value: unknown) => void = () => undefined;
    const gate = new Promise((resolve) => {
      release = resolve;
    });
    const fetchMock = vi.fn(async () => {
      await gate;
      return { ok: true, status: 200, json: async () => validPayload() };
    });
    vi.stubGlobal("fetch", fetchMock);

    const first = fetchSportsSpotlight(12);
    const second = fetchSportsSpotlight(12);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    release(undefined);
    const [a, b] = await Promise.all([first, second]);

    expect(a.ok).toBe(true);
    expect(b.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("does not cancel a shared request when only one of two consumers aborts", async () => {
    let release: (value: unknown) => void = () => undefined;
    const gate = new Promise((resolve) => {
      release = resolve;
    });
    const fetchMock = vi.fn(async () => {
      await gate;
      return { ok: true, status: 200, json: async () => validPayload() };
    });
    vi.stubGlobal("fetch", fetchMock);
    const firstController = new AbortController();
    const secondController = new AbortController();

    const first = fetchSportsSpotlight(12, firstController.signal);
    const second = fetchSportsSpotlight(12, secondController.signal);
    firstController.abort();
    const firstResult = await first;
    expect(firstResult.ok).toBe(false);
    if (!firstResult.ok) expect(firstResult.code).toBe("ABORTED");
    expect(fetchMock).toHaveBeenCalledTimes(1);

    release(undefined);
    const secondResult = await second;
    expect(secondResult.ok).toBe(true);
  });

  it("cancels the underlying request when its only consumer aborts", async () => {
    let aborted = false;
    vi.stubGlobal(
      "fetch",
      vi.fn((_url: RequestInfo | URL, init?: RequestInit) => {
        return new Promise((_resolve, reject) => {
          init?.signal?.addEventListener("abort", () => {
            aborted = true;
            reject(Object.assign(new Error("aborted"), { name: "AbortError" }));
          });
        });
      })
    );
    const controller = new AbortController();
    const pending = fetchSportsSpotlight(12, controller.signal);
    controller.abort();
    const result = await pending;
    expect(result.ok).toBe(false);
    if (!result.ok) expect(result.code).toBe("ABORTED");
    expect(aborted).toBe(true);
  });

  it("serves expired cache stale-while-revalidate and refreshes the cache in background", async () => {
    vi.useFakeTimers();
    try {
      let payload = validPayload();
      const fetchMock = vi.fn(async () => ({
        ok: true,
        status: 200,
        json: async () => payload,
      }));
      vi.stubGlobal("fetch", fetchMock);

      const first = await fetchSportsSpotlight(12);
      expect(first.ok).toBe(true);

      const updated = validPayload();
      const firstItem = updated.items[0]!;
      const nextItem = {
        ...firstItem,
        key: "news:a-2",
        news: { ...firstItem.news, id: "a-2", title: "Updated verified headline" },
      };
      updated.items[0] = nextItem as unknown as (typeof updated.items)[number];
      payload = updated;
      vi.advanceTimersByTime(31_000);

      const stale = await fetchSportsSpotlight(12);
      expect(stale.ok).toBe(true);
      if (stale.ok) {
        expect(stale.stale).toBe(true);
        expect(stale.response.items[0]?.key).toBe("news:a-1");
        expect(stale.revalidating).toBeDefined();
        const fresh = await stale.revalidating;
        expect(fresh?.ok).toBe(true);
      }
      expect(fetchMock).toHaveBeenCalledTimes(2);

      const after = await fetchSportsSpotlight(12);
      expect(after.ok).toBe(true);
      if (after.ok) expect(after.response.items[0]?.key).toBe("news:a-2");
      expect(fetchMock).toHaveBeenCalledTimes(2);
    } finally {
      vi.useRealTimers();
    }
  });

  it("falls back to a stale cached feed when the refreshed request fails", async () => {
    vi.useFakeTimers();
    try {
      const fetchMock = vi
        .fn()
        .mockResolvedValueOnce({ ok: true, status: 200, json: async () => validPayload() })
        .mockRejectedValueOnce(new Error("network down"));
      vi.stubGlobal("fetch", fetchMock);

      const first = await fetchSportsSpotlight(12);
      expect(first.ok).toBe(true);
      vi.advanceTimersByTime(31_000);

      const fallback = await fetchSportsSpotlight(12);
      expect(fallback.ok).toBe(true);
      if (fallback.ok) {
        expect(fallback.stale).toBe(true);
        expect(fallback.response.items[0]?.key).toBe("news:a-1");
      }
      expect(fetchMock).toHaveBeenCalledTimes(2);
    } finally {
      vi.useRealTimers();
    }
  });
});

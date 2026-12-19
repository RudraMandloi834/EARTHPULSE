import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import fs from "node:fs";
import path from "node:path";
import { renderToStaticMarkup } from "react-dom/server";
import { FeaturedCricketCountdown } from "@/components/home/FeaturedCricketCountdown";
import { SportsPulseStrip } from "@/components/home/SportsPulseStrip";
import {
  clearCricketApiCaches,
  fetchFeaturedCricketMatch,
} from "@/features/sports/cricketApi";
import {
  computeCountdownParts,
  formatCountdownSchedule,
  isTerminalFeaturedStatus,
  isValidFeaturedPayload,
  resolveFeaturedViewState,
} from "@/features/sports/cricketFeatured";
import type {
  CricketDataStatus,
  CricketFeaturedMatch,
} from "@/features/sports/cricketTypes";
import { makeMatch } from "@/features/sports/cricketTestData";
import { selectSportsPulseMatch } from "@/features/sports/cricketUtils";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

function makeDataStatus(overrides: Partial<CricketDataStatus> = {}): CricketDataStatus {
  return {
    degraded: false,
    stale: false,
    unavailableProviders: [],
    fetchedAt: "2026-12-16T09:00:00Z",
    dataFreshness: "FRESH",
    lastUpdatedAt: "2026-12-16T09:00:00Z",
    providers: ["BIGBALLS"],
    availability: "AVAILABLE",
    ...overrides,
  };
}

function makeFeatured(overrides: Partial<CricketFeaturedMatch> = {}): CricketFeaturedMatch {
  return {
    matchId: "featured-ind-1",
    homeTeam: { id: "team-lk", name: "Sri Lanka", shortName: "SL", color: "#1f4e79", logoUrl: null },
    awayTeam: { id: "team-in", name: "India", shortName: "IND", color: "#1c5fae", logoUrl: null },
    format: "ODI",
    seriesName: "Sri Lanka tour of India",
    seriesId: null,
    seriesSeason: null,
    venue: "M Chinnaswamy Stadium, Bengaluru",
    scheduledAtUtc: "2026-12-17T13:30:00Z",
    displayTimezone: "Asia/Kolkata",
    displayTimezoneLabel: "IST",
    matchStatus: "SCHEDULED",
    matchPhase: "NOT_STARTED",
    lifecycleState: "UPCOMING",
    ranking: {
      tier: "INDIA_SENIOR_INTERNATIONAL",
      tierWeight: 100,
      timingBonus: 9,
      score: 109,
      explanation: "India senior international — Sri Lanka vs India; starts in 20h; verified SCHEDULED",
    },
    ...overrides,
  };
}

function jsonResponse(body: unknown, status = 200): Response {
  return {
    ok: status >= 200 && status < 300,
    status,
    json: async () => body,
  } as unknown as Response;
}

const NOW_MS = Date.parse("2026-12-16T12:00:00Z");

describe("Cricket Phase 3 — Featured countdown endpoint integration", () => {
  beforeEach(() => {
    clearCricketApiCaches();
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    clearCricketApiCaches();
  });

  // -------------------------------------------------------------------------
  // 1. API response parsing — AVAILABLE / EMPTY / UNAVAILABLE / invalid
  // -------------------------------------------------------------------------

  it("parses an AVAILABLE envelope into a typed featured fixture", async () => {
    const fetchMock = vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) =>
      jsonResponse({ data: makeFeatured(), dataStatus: makeDataStatus() })
    );
    vi.stubGlobal("fetch", fetchMock);

    const result = await fetchFeaturedCricketMatch();

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(String(fetchMock.mock.calls[0]?.[0])).toContain("/api/v1/cricket/matches/featured");
    expect(result.ok).toBe(true);
    if (!result.ok) throw new Error("expected success");
    expect(result.response.data?.matchId).toBe("featured-ind-1");
    expect(result.response.data?.lifecycleState).toBe("UPCOMING");
    expect(result.response.dataStatus.availability).toBe("AVAILABLE");
    expect(isValidFeaturedPayload(result.response.data)).toBe(true);
  });

  it("parses an EMPTY envelope (data omitted by NON_NULL) without inventing a fixture", async () => {
    const fetchMock = vi.fn(async () =>
      jsonResponse({
        dataStatus: makeDataStatus({ availability: "EMPTY", dataFreshness: "FRESH" }),
      })
    );
    vi.stubGlobal("fetch", fetchMock);

    const result = await fetchFeaturedCricketMatch();

    expect(result.ok).toBe(true);
    if (!result.ok) throw new Error("expected success");
    expect(result.response.data).toBeNull();
    expect(result.response.dataStatus.availability).toBe("EMPTY");
  });

  it("keeps an UNAVAILABLE envelope as a non-fabricated state", async () => {
    const fetchMock = vi.fn(async () =>
      jsonResponse({
        dataStatus: makeDataStatus({
          availability: "UNAVAILABLE",
          dataFreshness: "UNAVAILABLE",
          degraded: true,
          unavailableProviders: ["HIGHLIGHTLY"],
        }),
      })
    );
    vi.stubGlobal("fetch", fetchMock);

    const result = await fetchFeaturedCricketMatch();

    expect(result.ok).toBe(true);
    if (!result.ok) throw new Error("expected success");
    expect(result.response.data).toBeNull();
    expect(resolveFeaturedViewState({
      payload: result.response.data,
      dataStatus: result.response.dataStatus,
    }).kind).toBe("unavailable");
  });

  it("surfaces a 503 as a bounded failure instead of an empty success", async () => {
    const fetchMock = vi.fn(async () =>
      jsonResponse({ error: "FEATURED_UNAVAILABLE", message: "Featured match selection is not available." }, 503)
    );
    vi.stubGlobal("fetch", fetchMock);

    const result = await fetchFeaturedCricketMatch();

    expect(result.ok).toBe(false);
    if (result.ok) throw new Error("expected failure");
    expect(result.code).toBe("FEATURED_UNAVAILABLE");
    expect(result.status).toBe(503);
  });

  it("rejects malformed payloads (missing schedule, unknown lifecycle, no ranking)", () => {
    expect(isValidFeaturedPayload(makeFeatured())).toBe(true);
    expect(isValidFeaturedPayload(makeFeatured({ scheduledAtUtc: "not-a-timestamp" }))).toBe(false);
    expect(isValidFeaturedPayload(makeFeatured({ scheduledAtUtc: "" }))).toBe(false);
    expect(isValidFeaturedPayload({ ...makeFeatured(), lifecycleState: "SOMETIME" })).toBe(false);
    expect(isValidFeaturedPayload({ ...makeFeatured(), ranking: undefined })).toBe(false);
    expect(isValidFeaturedPayload({ ...makeFeatured(), matchId: "" })).toBe(false);
    expect(isValidFeaturedPayload(null)).toBe(false);
  });

  it("serves repeated featured reads from the short client cache instead of refetching", async () => {
    const fetchMock = vi.fn(async () =>
      jsonResponse({ data: makeFeatured(), dataStatus: makeDataStatus() })
    );
    vi.stubGlobal("fetch", fetchMock);

    await fetchFeaturedCricketMatch();
    await fetchFeaturedCricketMatch();

    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  // -------------------------------------------------------------------------
  // 2. Countdown arithmetic, timezone, zero, awaiting, live
  // -------------------------------------------------------------------------

  it("computes days/hours/minutes/seconds from the UTC start instant", () => {
    const parts = computeCountdownParts("2026-12-17T15:04:05Z", NOW_MS);
    expect(parts).toEqual({
      totalSeconds: 86_400 + 3 * 3_600 + 4 * 60 + 5,
      days: 1,
      hours: 3,
      minutes: 4,
      seconds: 5,
      reachedZero: false,
    });
  });

  it("formats the kickoff in IST from the canonical UTC instant", () => {
    const schedule = formatCountdownSchedule("2026-12-17T13:30:00Z", "Asia/Kolkata");
    expect(schedule?.istLabel).toContain("19:00");
    expect(schedule?.istLabel).toContain("IST");
    expect(schedule?.sameZoneAsIst).toBe(true);
  });

  it("marks a reached-zero countdown as awaiting confirmation, never live", () => {
    const view = resolveFeaturedViewState({
      payload: makeFeatured({ scheduledAtUtc: "2026-12-16T11:59:00Z" }),
      dataStatus: makeDataStatus(),
      nowMs: NOW_MS,
    });
    expect(view.kind).toBe("match");
    expect(view.mode).toBe("awaiting");
  });

  it("honours the backend AWAITING_CONFIRMATION lifecycle", () => {
    const view = resolveFeaturedViewState({
      payload: makeFeatured({ lifecycleState: "AWAITING_CONFIRMATION" }),
      dataStatus: makeDataStatus(),
      nowMs: NOW_MS,
    });
    expect(view.mode).toBe("awaiting");
  });

  it("renders a verified LIVE state only from the backend lifecycle", () => {
    const view = resolveFeaturedViewState({
      payload: makeFeatured({ lifecycleState: "LIVE_NOW", matchStatus: "LIVE" }),
      dataStatus: makeDataStatus(),
      nowMs: NOW_MS,
    });
    expect(view.mode).toBe("live");
    expect(view.kind).toBe("match");
  });

  it("hides terminal fixtures defensively instead of showing them as upcoming", () => {
    for (const status of ["COMPLETED", "POSTPONED", "CANCELLED", "ABANDONED", "NO_RESULT"] as const) {
      expect(isTerminalFeaturedStatus(status)).toBe(true);
      const view = resolveFeaturedViewState({
        payload: makeFeatured({ matchStatus: status }),
        dataStatus: makeDataStatus(),
        nowMs: NOW_MS,
      });
      expect(view.kind).toBe("empty");
      expect(view.terminal).toBe(true);
    }
    expect(isTerminalFeaturedStatus("SCHEDULED")).toBe(false);
  });

  it("handles stale and degraded envelopes without discarding verified data", () => {
    const stale = resolveFeaturedViewState({
      payload: makeFeatured(),
      dataStatus: makeDataStatus({ stale: true, dataFreshness: "STALE" }),
      nowMs: NOW_MS,
    });
    expect(stale.kind).toBe("match");
    expect(stale.stale).toBe(true);

    const degraded = resolveFeaturedViewState({
      payload: makeFeatured(),
      dataStatus: makeDataStatus({ degraded: true, unavailableProviders: ["HIGHLIGHTLY"] }),
      nowMs: NOW_MS,
    });
    expect(degraded.kind).toBe("match");
    expect(degraded.degraded).toBe(true);
    expect(degraded.mode).toBe("countdown");
  });

  it("degrades malformed or timestamp-less payloads to the empty state", () => {
    expect(
      resolveFeaturedViewState({
        payload: makeFeatured({ scheduledAtUtc: "garbage" }),
        dataStatus: makeDataStatus(),
        nowMs: NOW_MS,
      }).kind
    ).toBe("empty");
    expect(
      resolveFeaturedViewState({ payload: null, dataStatus: makeDataStatus(), nowMs: NOW_MS }).kind
    ).toBe("empty");
    expect(
      resolveFeaturedViewState({ payload: null, dataStatus: null, failure: true }).kind
    ).toBe("unavailable");
  });

  // -------------------------------------------------------------------------
  // 3. Component wiring — no per-second network, visibility recovery, SSR
  // -------------------------------------------------------------------------

  it("never issues per-second network requests from the ticking clock", () => {
    const source = readSource("src/components/home/FeaturedCricketCountdown.tsx");
    // The interval only refreshes local time state (syncClock -> setNowMs).
    expect(source).toMatch(/setInterval\(\(\) => \{[\s\S]*syncClock\(\)[\s\S]*\}, 1_000\)/);
    expect(source).not.toMatch(/setInterval\([^)]*fetchFeaturedCricketMatch/);
    expect(source).not.toContain("setInterval(() => void load");
    // Recalculates after background/foreground recovery.
    expect(source).toContain('addEventListener("visibilitychange"');
    expect(source).toContain('addEventListener("focus"');
    expect(source).toContain('removeEventListener("visibilitychange"');
    // Bounded retry/backoff instead of aggressive polling.
    expect(source).toContain("RETRY_DELAYS_MS");
  });

  it("renders a hydration-safe loading shell on the server for desktop and mobile", () => {
    const html = renderToStaticMarkup(<FeaturedCricketCountdown />);
    expect(html).toContain('data-testid="featured-countdown-loading"');
    expect(html).not.toContain('data-testid="featured-countdown-timer"');
  });

  it("does not duplicate the featured match inside Sports Pulse", () => {
    const nowMs = NOW_MS;
    const featuredUpcoming = makeMatch({
      id: "featured-ind-1",
      status: "SCHEDULED",
      scheduledAt: "2026-12-17T13:30:00Z",
    });
    const otherUpcoming = makeMatch({
      id: "other-upcoming",
      status: "SCHEDULED",
      scheduledAt: "2026-12-18T13:30:00Z",
    });
    const liveMatch = makeMatch({
      id: "live-1",
      status: "LIVE",
      scheduledAt: "2026-12-16T11:00:00Z",
    });

    expect(
      selectSportsPulseMatch([liveMatch], [featuredUpcoming, otherUpcoming], nowMs, "featured-ind-1")?.id
    ).toBe("live-1");
    expect(
      selectSportsPulseMatch([], [featuredUpcoming, otherUpcoming], nowMs, "featured-ind-1")
    ).toBeNull();
    expect(renderToStaticMarkup(<SportsPulseStrip excludeMatchId="featured-ind-1" />)).toContain(
      'data-testid="sports-pulse-skeleton"'
    );
  });

  it("waits for the featured selection before fetching or rendering its own match", () => {
    // While pending the strip must render its skeleton (no fixture, no fetch).
    expect(renderToStaticMarkup(<SportsPulseStrip featuredPending />)).toContain(
      'data-testid="sports-pulse-skeleton"'
    );

    const stripSource = readSource("src/components/home/SportsPulseStrip.tsx");
    expect(stripSource).toMatch(/if \(featuredPending\) \{[\s\S]*setIsLoading\(true\)[\s\S]*return/);
    expect(stripSource).toMatch(/\}, \[excludeMatchId, featuredPending\]\)/);
    // The strip still refuses to render the featured fixture if it arrives late.
    expect(stripSource).toContain("excludeMatchId && match?.id === excludeMatchId ? null : match");

    // The countdown reports only settled selections, synchronously with the
    // state update that renders them (no loading state is ever reported).
    const countdownSource = readSource("src/components/home/FeaturedCricketCountdown.tsx");
    expect(countdownSource).toContain("function notifySelection(");
    expect(countdownSource).toMatch(/notifiedSelectionRef\.current === matchId/);
    expect(countdownSource).not.toMatch(/if \(isLoading\) return;\s*\n\s*onFeaturedMatchChange/);
    expect(countdownSource).toContain("notifySelection(next.matchId)");
    expect(countdownSource).toContain("notifySelection(null)");

    // The homepage now mounts the single unified Sports Spotlight carousel in
    // place of the legacy split countdown + pulse strip, so the featured
    // fixture can never render twice.
    const homeSource = readSource("src/components/home/CinematicHomepage.tsx");
    expect(homeSource).toContain("<SportsSpotlightCarousel");
    expect(homeSource).not.toContain("<FeaturedCricketCountdown");
    expect(homeSource).not.toContain("<SportsPulseStrip");
  });

  it("states partial provider coverage in text, not colour alone", () => {
    const degraded = resolveFeaturedViewState({
      payload: makeFeatured(),
      dataStatus: makeDataStatus({ degraded: true, unavailableProviders: ["HIGHLIGHTLY"] }),
      nowMs: NOW_MS,
    });
    expect(degraded.degraded).toBe(true);

    const source = readSource("src/components/home/FeaturedCricketCountdown.tsx");
    expect(source).toContain('data-testid="featured-countdown-degraded"');
    expect(source).toContain("Partial data");
    expect(source).toMatch(/view\.degraded && !view\.stale/);
  });
});

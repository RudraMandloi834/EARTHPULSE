import { afterEach, describe, expect, it, vi } from "vitest";
import fs from "node:fs";
import path from "node:path";
import { renderToStaticMarkup } from "react-dom/server";
import { FeaturedCricketCountdown } from "@/components/home/FeaturedCricketCountdown";
import { SportsPulseStrip } from "@/components/home/SportsPulseStrip";
import { clearCricketApiCaches, fetchFeaturedCricketMatch } from "@/features/sports/cricketApi";
import { isValidFeaturedPayload, resolveFeaturedViewState } from "@/features/sports/cricketFeatured";
import {
  isSameFeaturedSelection,
  isTerminalMatchStatus,
  planFeaturedRefresh,
  ROTATION_FALLBACK_MAX_POLLS,
  ROTATION_FALLBACK_POLL_MS,
  ROTATION_MAX_AUTO_REFRESHES_PER_MATCH,
  ROTATION_MIN_REFRESH_INTERVAL_MS,
  ROTATION_VISIBILITY_REFRESH_AFTER_MS,
  shouldRefreshForCricketEvent,
} from "@/features/sports/cricketFeaturedRotation";
import type { CricketDataStatus, CricketFeaturedMatch } from "@/features/sports/cricketTypes";
import { makeMatch } from "@/features/sports/cricketTestData";
import { selectSportsPulseMatch } from "@/features/sports/cricketUtils";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

const COUNTDOWN_SRC = "src/components/home/FeaturedCricketCountdown.tsx";
const ROTATION_SRC = "src/features/sports/cricketFeaturedRotation.ts";
const HOME_SRC = "src/components/home/CinematicHomepage.tsx";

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
    matchId: "featured-sl-ind",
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
      explanation: "India senior international — Sri Lanka vs India; verified SCHEDULED",
    },
    ...overrides,
  };
}

const NOW_MS = Date.parse("2026-12-16T12:00:00Z");

describe("Phase 5 — Featured match automatic rotation", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    clearCricketApiCaches();
  });

  // -----------------------------------------------------------------------
  // 1. Stability — the same match survives refreshes
  // -----------------------------------------------------------------------

  it("keeps the same featured match across repeated backend refreshes", () => {
    const first = makeFeatured();
    const refreshed = makeFeatured();

    // The backend repeats its selection: it is display-identical, so the
    // component keeps the existing object instead of remounting the countdown.
    expect(isSameFeaturedSelection(first, refreshed)).toBe(true);
    expect(refreshed.matchId).toBe(first.matchId);

    const source = readSource(COUNTDOWN_SRC);
    expect(source).toContain("isSameFeaturedSelection(previous, next) ? previous : next");
  });

  it("treats a changed lifecycle as the same match, not a rotation", () => {
    const scheduled = makeFeatured();
    const live = makeFeatured({ lifecycleState: "LIVE_NOW", matchStatus: "LIVE" });

    expect(live.matchId).toBe(scheduled.matchId);
    // Same id but a material change: the card must re-render with new state.
    expect(isSameFeaturedSelection(scheduled, live)).toBe(false);
  });

  // -----------------------------------------------------------------------
  // 2. Terminal current match triggers re-evaluation
  // -----------------------------------------------------------------------

  it("re-evaluates once when the current match turns terminal", () => {
    expect(isTerminalMatchStatus("COMPLETED")).toBe(true);
    expect(isTerminalMatchStatus("ABANDONED")).toBe(true);
    expect(isTerminalMatchStatus("LIVE")).toBe(false);
    expect(isTerminalMatchStatus("SCHEDULED")).toBe(false);
    expect(isTerminalMatchStatus(null)).toBe(false);

    const plan = planFeaturedRefresh({
      reason: "terminal",
      currentMatchId: "featured-sl-ind",
      attemptsForMatch: 0,
      lastAttemptAtMs: NOW_MS,
      nowMs: NOW_MS + 3_000,
    });
    // Prompt (no 20 s floor) but only once per match via the local ref guard.
    expect(plan.allowed).toBe(true);

    const source = readSource(COUNTDOWN_SRC);
    expect(source).toContain('terminalRevalidatedMatchRef.current === payload.matchId');
    expect(source).toContain('requestRefreshRef.current("terminal")');
  });

  // -----------------------------------------------------------------------
  // 3. Backend-selected replacement is displayed
  // -----------------------------------------------------------------------

  it("accepts a different backend selection as the new featured match", async () => {
    const replacement = makeFeatured({
      matchId: "featured-aus-eng",
      homeTeam: { id: "team-au", name: "Australia", shortName: "AUS", color: "#1b3a6b", logoUrl: null },
      awayTeam: { id: "team-gb", name: "England", shortName: "ENG", color: "#7a1f2b", logoUrl: null },
      scheduledAtUtc: "2026-12-18T04:00:00Z",
    });

    vi.stubGlobal(
      "fetch",
      vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) =>
        ({
          ok: true,
          status: 200,
          json: async () => ({ data: replacement, dataStatus: makeDataStatus() }),
        }) as unknown as Response
      )
    );

    const result = await fetchFeaturedCricketMatch();
    if (!result.ok) throw new Error("expected success");

    expect(result.response.data?.matchId).toBe("featured-aus-eng");
    expect(isValidFeaturedPayload(result.response.data)).toBe(true);
    expect(isSameFeaturedSelection(makeFeatured(), result.response.data)).toBe(false);

    const view = resolveFeaturedViewState({
      payload: result.response.data,
      dataStatus: result.response.dataStatus,
      nowMs: NOW_MS,
    });
    expect(view.kind).toBe("match");
    expect(view.mode).toBe("countdown");
  });

  // -----------------------------------------------------------------------
  // 4. EMPTY never fabricates a replacement
  // -----------------------------------------------------------------------

  it("renders the empty state when the backend reports EMPTY", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (_input: RequestInfo | URL, _init?: RequestInit) =>
        ({
          ok: true,
          status: 200,
          json: async () => ({ dataStatus: makeDataStatus({ availability: "EMPTY" }) }),
        }) as unknown as Response
      )
    );

    const result = await fetchFeaturedCricketMatch();
    if (!result.ok) throw new Error("expected success");

    expect(result.response.data).toBeNull();
    expect(
      resolveFeaturedViewState({
        payload: result.response.data,
        dataStatus: result.response.dataStatus,
        nowMs: NOW_MS,
      }).kind
    ).toBe("empty");

    // The frontend never invents a next match from the list endpoints.
    const source = readSource(COUNTDOWN_SRC);
    expect(source).not.toContain("fetchCricketMatches");
    expect(source).not.toContain("fetchCricketLive");
  });

  // -----------------------------------------------------------------------
  // 5. Failures and stale data do not rotate or loop
  // -----------------------------------------------------------------------

  it("retains the current match on a temporary failure instead of rotating", () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new Error("network down");
      })
    );

    const source = readSource(COUNTDOWN_SRC);
    // Retained snapshots survive a failure; nothing else is substituted.
    expect(source).toContain("const retained = retainedRef.current;");
    expect(source).toContain("setPayload(retained.payload)");
    expect(source).toMatch(/retainedRef\.current = null;\s*\n\s*currentMatchIdRef\.current = null;/);
    // A failed refresh never reports a new featured id.
    expect(source).toMatch(/if \(result\.code === "ABORTED"\) \{\s*\n\s*return;\s*\n\s*\}/);
  });

  it("bounds stale-driven re-checks so stale data cannot create a rotation loop", () => {
    let attempts = 0;
    const results = [];
    for (let index = 0; index < ROTATION_MAX_AUTO_REFRESHES_PER_MATCH + 1; index += 1) {
      const plan = planFeaturedRefresh({
        reason: "stale",
        currentMatchId: "featured-sl-ind",
        attemptsForMatch: attempts,
        lastAttemptAtMs: null,
        nowMs: NOW_MS + index * 60_000,
      });
      results.push(plan.allowed);
      if (plan.allowed && plan.countsAsAuto) attempts += 1;
    }

    expect(results).toEqual([
      true,
      true,
      true,
      false,
    ]);
    expect(attempts).toBe(ROTATION_MAX_AUTO_REFRESHES_PER_MATCH);

    // The same match keeps its budget for the lifetime of the selection; a new
    // featured match starts with a fresh budget.
    expect(
      planFeaturedRefresh({
        reason: "stale",
        currentMatchId: "featured-aus-eng",
        attemptsForMatch: 0,
        lastAttemptAtMs: null,
        nowMs: NOW_MS,
      }).allowed
    ).toBe(true);
  });

  it("coalesces event bursts behind the backend cache floor", () => {
    const first = planFeaturedRefresh({
      reason: "event",
      currentMatchId: "featured-sl-ind",
      attemptsForMatch: 0,
      lastAttemptAtMs: NOW_MS,
      nowMs: NOW_MS + 1_000,
    });
    expect(first.allowed).toBe(false);
    expect(first.waitMs).toBe(ROTATION_MIN_REFRESH_INTERVAL_MS - 1_000);

    const later = planFeaturedRefresh({
      reason: "event",
      currentMatchId: "featured-sl-ind",
      attemptsForMatch: 0,
      lastAttemptAtMs: NOW_MS,
      nowMs: NOW_MS + ROTATION_MIN_REFRESH_INTERVAL_MS,
    });
    expect(later.allowed).toBe(true);
    expect(ROTATION_MIN_REFRESH_INTERVAL_MS).toBeGreaterThanOrEqual(20_000);
  });

  // -----------------------------------------------------------------------
  // 6. Live matches keep backend priority
  // -----------------------------------------------------------------------

  it("keeps a verified LIVE match featured while it stays eligible", () => {
    const live = makeFeatured({ lifecycleState: "LIVE_NOW", matchStatus: "LIVE" });
    const repeated = makeFeatured({ lifecycleState: "LIVE_NOW", matchStatus: "LIVE" });

    expect(isSameFeaturedSelection(live, repeated)).toBe(true);
    expect(
      resolveFeaturedViewState({
        payload: live,
        dataStatus: makeDataStatus(),
        nowMs: NOW_MS,
      }).mode
    ).toBe("live");

    // A live match never triggers the terminal re-evaluation path.
    expect(isTerminalMatchStatus(live.matchStatus)).toBe(false);
    // Score churn is not a rotation trigger.
    expect(
      shouldRefreshForCricketEvent("score.updated", { matchId: live.matchId, status: "LIVE" }, live.matchId)
    ).toBe(false);
    expect(
      shouldRefreshForCricketEvent(
        "scorecard.updated",
        { matchId: live.matchId, status: "LIVE" },
        live.matchId
      )
    ).toBe(false);
  });

  it("never infers LIVE from the scheduled time or a zero countdown", () => {
    const started = makeFeatured({
      scheduledAtUtc: "2026-12-16T11:59:00Z",
      lifecycleState: "UPCOMING",
      matchStatus: "SCHEDULED",
    });

    const view = resolveFeaturedViewState({
      payload: started,
      dataStatus: makeDataStatus(),
      nowMs: NOW_MS,
    });
    expect(view.mode).toBe("awaiting");
    expect(view.mode).not.toBe("live");
  });

  // -----------------------------------------------------------------------
  // 7. Event relevance and visibility recovery
  // -----------------------------------------------------------------------

  it("refreshes on material events only", () => {
    const currentId = "featured-sl-ind";

    expect(
      shouldRefreshForCricketEvent("match.created", { matchId: "other", status: "SCHEDULED" }, currentId)
    ).toBe(true);
    expect(
      shouldRefreshForCricketEvent("match.started", { matchId: "other", status: "LIVE" }, currentId)
    ).toBe(true);
    expect(
      shouldRefreshForCricketEvent("match.updated", { matchId: currentId, status: "COMPLETED" }, currentId)
    ).toBe(true);
    expect(
      shouldRefreshForCricketEvent("match.updated", { matchId: "other", status: "COMPLETED" }, currentId)
    ).toBe(true);
    expect(
      shouldRefreshForCricketEvent("match.updated", { matchId: "other", status: "SCHEDULED" }, currentId)
    ).toBe(false);
    expect(
      shouldRefreshForCricketEvent("score.updated", { matchId: currentId, status: "LIVE" }, currentId)
    ).toBe(false);

    const source = readSource(COUNTDOWN_SRC);
    expect(source).toContain("shouldRefreshForCricketEvent(context.name, eventPayload");
    expect(source).toContain("useCricketEvents({");
    expect(source).toContain('onResync: () => requestRefreshRef.current("resync")');
    expect(source).toContain('setSseFallbackExhausted(false)');
    expect(ROTATION_FALLBACK_MAX_POLLS).toBeLessThanOrEqual(5);
    expect(ROTATION_FALLBACK_POLL_MS).toBeGreaterThanOrEqual(30_000);
  });

  it("does not duplicate requests when a tab regains focus repeatedly", () => {
    const justRefreshed = planFeaturedRefresh({
      reason: "visible",
      currentMatchId: "featured-sl-ind",
      attemptsForMatch: 0,
      lastAttemptAtMs: NOW_MS,
      nowMs: NOW_MS + 5_000,
    });
    expect(justRefreshed.allowed).toBe(false);
    // Focus recovery never queues a trailing request of its own.
    expect(justRefreshed.waitMs).toBeNull();

    const afterAWhile = planFeaturedRefresh({
      reason: "visible",
      currentMatchId: "featured-sl-ind",
      attemptsForMatch: 0,
      lastAttemptAtMs: NOW_MS,
      nowMs: NOW_MS + ROTATION_VISIBILITY_REFRESH_AFTER_MS,
    });
    expect(afterAWhile.allowed).toBe(true);
    expect(ROTATION_VISIBILITY_REFRESH_AFTER_MS).toBeGreaterThanOrEqual(60_000);

    const source = readSource(COUNTDOWN_SRC);
    expect(source).toContain('requestRefreshRef.current("visible")');
    expect(source).toContain('document.addEventListener("visibilitychange", handleRecovery)');
    expect(source).toContain('window.addEventListener("focus", handleRecovery)');
  });

  // -----------------------------------------------------------------------
  // 8. Sports Pulse stays duplicate-free after a rotation
  // -----------------------------------------------------------------------

  it("never duplicates the newly featured match in Sports Pulse", () => {
    const nowMs = NOW_MS;
    const rotated = makeMatch({
      id: "featured-aus-eng",
      status: "LIVE",
      scheduledAt: "2026-12-16T11:00:00Z",
    });
    const otherLive = makeMatch({
      id: "live-other",
      status: "LIVE",
      scheduledAt: "2026-12-16T09:00:00Z",
    });

    // The rotated fixture is a live match, so the strip would otherwise show it.
    expect(selectSportsPulseMatch([rotated, otherLive], [], nowMs, "featured-aus-eng")?.id).toBe(
      "live-other"
    );
    expect(selectSportsPulseMatch([rotated], [], nowMs, "featured-aus-eng")).toBeNull();

    const stripSource = readSource("src/components/home/SportsPulseStrip.tsx");
    expect(stripSource).toContain("excludeMatchId && match?.id === excludeMatchId ? null : match");

    // The new id is reported in the same commit as the new card.
    const countdownSource = readSource(COUNTDOWN_SRC);
    expect(countdownSource).toMatch(/notifySelection\(next\.matchId\);/);
    // The homepage now mounts the unified Sports Spotlight carousel instead of
    // the legacy split countdown + strip, so the same fixture can never appear twice.
    expect(readSource(HOME_SRC)).toContain("<SportsSpotlightCarousel");
    expect(readSource(HOME_SRC)).not.toContain("<FeaturedCricketCountdown");
    expect(readSource(HOME_SRC)).not.toContain("<SportsPulseStrip");
  });

  // -----------------------------------------------------------------------
  // 9. No polling per second, no frontend ranking
  // -----------------------------------------------------------------------

  it("never issues per-second network requests for rotation", () => {
    const source = readSource(COUNTDOWN_SRC);
    expect(source).not.toMatch(/setInterval\([^)]*fetchFeaturedCricketMatch/);
    expect(source).not.toContain("setInterval(() => void load");
    // The only 1 s interval is the local clock.
    expect(source).toMatch(/setInterval\(\(\) => \{[\s\S]*syncClock\(\)[\s\S]*\}, 1_000\)/);
    expect(source).toContain("ROTATION_FALLBACK_POLL_MS");
    expect(ROTATION_FALLBACK_POLL_MS).toBeGreaterThan(1_000);
  });

  it("implements no frontend ranking or match selection", () => {
    const rotation = readSource(ROTATION_SRC);
    expect(rotation).not.toMatch(/tierWeight|timingBonus/);
    expect(rotation).not.toMatch(/\.sort\(/);
    expect(rotation).not.toMatch(/scheduledAtUtc\s*[<>]/);
    expect(rotation).not.toContain("tier:");

    const source = readSource(COUNTDOWN_SRC);
    expect(source).not.toContain("tierWeight");
    expect(source).not.toContain("timingBonus");

    // The homepage never chooses between fixtures.
    const homeSource = readSource(HOME_SRC);
    expect(homeSource).not.toContain("fetchFeaturedCricketMatch");
    expect(homeSource).not.toContain("fetchCricketMatches");
  });

  it("keeps the server-rendered shell hydration-safe after the rotation work", () => {
    const html = renderToStaticMarkup(<FeaturedCricketCountdown />);
    expect(html).toContain('data-testid="featured-countdown-loading"');
    expect(html).not.toContain('data-testid="featured-countdown-timer"');
    expect(renderToStaticMarkup(<SportsPulseStrip featuredPending />)).toContain(
      'data-testid="sports-pulse-skeleton"'
    );
  });
});

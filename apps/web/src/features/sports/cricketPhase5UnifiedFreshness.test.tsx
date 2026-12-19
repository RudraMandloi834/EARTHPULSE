import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import { CricketFreshnessBadge } from "@/components/sports/CricketFreshnessBadge";
import { FeaturedCricketCountdown } from "@/components/home/FeaturedCricketCountdown";
import { SportsPulseStrip } from "@/components/home/SportsPulseStrip";
import { MatchCard } from "@/components/sports/MatchCard";
import {
  computeCountdownParts,
  selectFeaturedUpcomingMatch,
} from "./cricketFeatured";
import { applyCricketEvent } from "./cricketSse";
import type { CricketDataStatus, CricketMatch, CricketScoreState } from "./cricketTypes";
import {
  formatRelativeAgeLabel,
  getDomainFreshnessThresholdsMs,
  getMatchScorecardAvailabilityState,
  isCompletedResultStatus,
  markRecoveredSseStatus,
  resolveMatchStatus,
  resolveUnifiedCricketDataState,
  selectSportsPulseMatch,
} from "./cricketUtils";

const MATCH_DETAIL_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/sports/MatchDetail.tsx"),
  "utf8"
);
const CRICKET_CENTRE_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/sports/CricketCentre.tsx"),
  "utf8"
);
const SPORTS_PULSE_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/home/SportsPulseStrip.tsx"),
  "utf8"
);
const COUNTDOWN_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/home/FeaturedCricketCountdown.tsx"),
  "utf8"
);
const PLAYER_PROFILE_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/sports/PlayerProfile.tsx"),
  "utf8"
);

function makeMatch(overrides: Partial<CricketMatch> = {}): CricketMatch {
  return {
    id: overrides.id ?? "p5-m-1",
    headline: overrides.headline ?? "India vs England",
    format: overrides.format ?? "ODI",
    status: overrides.status ?? "SCHEDULED",
    matchPhase: overrides.matchPhase ?? "NOT_STARTED",
    series: overrides.series ?? "England Tour of India 2026",
    venue: overrides.venue ?? "Narendra Modi Stadium, Ahmedabad",
    scheduledAt: overrides.scheduledAt ?? "2026-12-20T08:00:00Z",
    indiaMatch: overrides.indiaMatch ?? true,
    teams: overrides.teams ?? [
      { name: "India", shortName: "IND", color: "#2563eb" },
      { name: "England", shortName: "ENG", color: "#1d4ed8" },
    ],
    score:
      overrides.score !== undefined
        ? overrides.score
        : {
            homeScore: null,
            awayScore: null,
            overs: null,
            wickets: null,
            total: null,
            result: null,
          },
    innings: overrides.innings ?? [],
    scorecardAvailable: overrides.scorecardAvailable ?? false,
    primaryProvider: overrides.primaryProvider ?? "BIGBALLS",
    overdue: overrides.overdue ?? false,
    category: overrides.category ?? "MENS",
    scope: overrides.scope ?? "INTERNATIONAL",
  };
}

describe("Phase 5 — Unified Data Freshness, Match Status & Reliability", () => {
  it("applies domain-specific freshness thresholds and distinguishes observed, synced, and checked timestamps", () => {
    const nowMs = Date.parse("2026-12-15T12:10:00Z");

    expect(getDomainFreshnessThresholdsMs("live").freshMs).toBeLessThan(
      getDomainFreshnessThresholdsMs("series").freshMs
    );

    const liveState: CricketScoreState[] = [
      {
        inningsId: "inns-1",
        runs: 145,
        wickets: 2,
        overs: "16.4",
        runRate: "8.70",
        target: null,
        requiredRunRate: null,
        matchStatus: "LIVE",
        provider: "BIGBALLS",
        providerRecordedAt: "2026-12-15T12:09:40Z", // 20s ago
        earthpulseFetchedAt: "2026-12-15T12:09:50Z", // 10s ago
        earthpulseUpdatedAt: "2026-12-15T12:09:50Z",
        dataAvailability: "AVAILABLE",
      },
    ];

    // 1. Fresh live score
    const freshLive = resolveUnifiedCricketDataState({
      domain: "live",
      status: {
        degraded: false,
        stale: false,
        unavailableProviders: [],
        fetchedAt: "2026-12-15T12:09:55Z",
        lastUpdatedAt: "2026-12-15T12:09:50Z",
        dataFreshness: "FRESH",
        availability: "AVAILABLE",
      },
      hasData: true,
      isActiveMatch: true,
      scoreStates: liveState,
      nowMs,
    });
    expect(freshLive.unifiedState).toBe("LIVE");
    expect(freshLive.freshnessTier).toBe("fresh");
    expect(freshLive.providerObservedAt).toBe("2026-12-15T12:09:40Z");
    expect(freshLive.syncedAt).toBe("2026-12-15T12:09:50Z");
    expect(freshLive.checkedAt).toBe("2026-12-15T12:09:55Z");

    // 2. Old live snapshot masked by a recent API check (fetchedAt recent, syncedAt 15m old -> Stale for live, Recent for series!)
    const staleByAgeLive = resolveUnifiedCricketDataState({
      domain: "live",
      status: {
        degraded: false,
        stale: false,
        unavailableProviders: [],
        fetchedAt: "2026-12-15T12:09:58Z",
        lastUpdatedAt: "2026-12-15T11:55:00Z", // 15m old
        dataFreshness: "CACHED",
        availability: "AVAILABLE",
      },
      hasData: true,
      isActiveMatch: true,
      nowMs,
    });
    expect(staleByAgeLive.unifiedState).toBe("STALE");
    expect(staleByAgeLive.freshnessTier).toBe("stale");

    const freshSeriesSameAge = resolveUnifiedCricketDataState({
      domain: "series",
      status: {
        degraded: false,
        stale: false,
        unavailableProviders: [],
        fetchedAt: "2026-12-15T12:09:58Z",
        lastUpdatedAt: "2026-12-15T11:55:00Z", // 15m old is Fresh for series!
        dataFreshness: "CACHED",
        availability: "AVAILABLE",
      },
      hasData: true,
      nowMs,
    });
    expect(freshSeriesSameAge.unifiedState).toBe("AVAILABLE");
    expect(freshSeriesSameAge.freshnessTier).toBe("fresh");
    expect(formatRelativeAgeLabel("2026-12-15T11:55:00Z", nowMs)).toBe("15m ago");
  });

  it("maps AVAILABLE, LIVE, STALE, PARTIAL, PENDING, UNAVAILABLE and ERROR without false promotion", () => {
    const base: CricketDataStatus = {
      degraded: false,
      stale: false,
      unavailableProviders: [],
      fetchedAt: "2026-12-15T12:00:00Z",
      lastUpdatedAt: "2026-12-15T12:00:00Z",
      dataFreshness: "FRESH",
      availability: "AVAILABLE",
    };
    const nowMs = Date.parse("2026-12-15T12:00:10Z");

    expect(
      resolveUnifiedCricketDataState({ domain: "schedule", status: base, hasData: true, nowMs }).unifiedState
    ).toBe("AVAILABLE");

    expect(
      resolveUnifiedCricketDataState({
        domain: "schedule",
        status: { ...base, degraded: true, unavailableProviders: ["BIGBALLS"] },
        hasData: true,
        nowMs,
      }).unifiedState
    ).toBe("PARTIAL");

    expect(
      resolveUnifiedCricketDataState({
        domain: "scorecard",
        status: { ...base, availability: "PENDING" },
        hasData: false,
        nowMs,
      }).unifiedState
    ).toBe("PENDING");

    expect(
      resolveUnifiedCricketDataState({
        domain: "live",
        status: { ...base, dataFreshness: "UNAVAILABLE", availability: "UNAVAILABLE" },
        hasData: false,
        nowMs,
      }).unifiedState
    ).toBe("UNAVAILABLE");

    expect(
      resolveUnifiedCricketDataState({
        domain: "match",
        status: null,
        hasData: false,
        failure: { code: "NETWORK_ERROR", message: "Backend failed" },
        nowMs,
      }).unifiedState
    ).toBe("ERROR");

    // Stale retention keeps last valid data visible while marking STALE, never LIVE
    const retainedHtml = renderToStaticMarkup(
      <CricketFreshnessBadge
        domain="live"
        status={{ ...base, stale: true, dataFreshness: "STALE" }}
        hasData
        isActiveMatch
        variant="detail"
        testId="p5-freshness-detail"
      />
    );
    expect(retainedHtml).toContain('data-unified-state="STALE"');
    expect(retainedHtml).toContain("Stale");
  });

  it("enforces completed-result precedence, postponed/abandoned/no-result distinctness, and UNKNOWN status safety", () => {
    expect(
      resolveMatchStatus(
        makeMatch({
          status: "LIVE",
          score: {
            homeScore: 220,
            awayScore: 224,
            overs: "46.0",
            wickets: 4,
            total: 224,
            result: "India won by 6 wickets",
          },
        })
      )
    ).toBe("COMPLETED");

    expect(resolveMatchStatus(makeMatch({ status: "UNKNOWN" }))).toBe("UNKNOWN");
    expect(
      resolveMatchStatus({ ...makeMatch(), status: "WEIRD_UPSTREAM" as CricketMatch["status"] })
    ).toBe("UNKNOWN");

    expect(isCompletedResultStatus("POSTPONED")).toBe(false);
    expect(isCompletedResultStatus("ABANDONED")).toBe(true);
    expect(isCompletedResultStatus("NO_RESULT")).toBe(true);

    const staleLiveCard = renderToStaticMarkup(
      <MatchCard
        match={makeMatch({ id: "live-stale", status: "LIVE", matchPhase: "LIVE" })}
        isStale
      />
    );
    expect(staleLiveCard).toContain("Stale live");
    expect(staleLiveCard).not.toContain("ep-live-dot");
  });

  it("keeps homepage countdown zero non-LIVE, deduplicates Sports Pulse, and promotes next eligible fixture", () => {
    const nowMs = Date.parse("2026-12-15T12:00:00Z");
    const reachedZeroParts = computeCountdownParts("2026-12-15T12:00:00Z", nowMs);
    expect(reachedZeroParts?.reachedZero).toBe(true);
    expect(reachedZeroParts?.totalSeconds).toBe(0);

    const terminalMatch = makeMatch({
      id: "m-completed",
      status: "COMPLETED",
      scheduledAt: "2026-12-15T14:00:00Z",
    });
    const postponedMatch = makeMatch({
      id: "m-postponed",
      status: "POSTPONED",
      scheduledAt: "2026-12-15T15:00:00Z",
    });
    const nextUpcoming = makeMatch({
      id: "m-next",
      status: "SCHEDULED",
      scheduledAt: "2026-12-16T09:00:00Z",
    });

    const featured = selectFeaturedUpcomingMatch(
      [terminalMatch, postponedMatch, nextUpcoming],
      nowMs
    );
    expect(featured?.id).toBe("m-next");

    // Sports Pulse never duplicates the featured countdown match
    expect(selectSportsPulseMatch([], [nextUpcoming], nowMs, featured?.id)).toBeNull();

    expect(COUNTDOWN_SRC).toContain("Awaiting live confirmation");
    expect(SPORTS_PULSE_SRC).toContain("STALE_RETENTION_MS");
    expect(SPORTS_PULSE_SRC).toContain("Stale live");

    expect(renderToStaticMarkup(<FeaturedCricketCountdown />)).toContain(
      "featured-countdown-loading"
    );
    expect(renderToStaticMarkup(<SportsPulseStrip excludeMatchId="m-next" />)).toBeTruthy();
  });

  it("supports SSE fresh-data recovery and consistent player and scorecard states", () => {
    const previousStatus: CricketDataStatus = {
      degraded: true,
      stale: true,
      unavailableProviders: ["BIGBALLS"],
      fetchedAt: "2026-12-15T11:50:00Z",
      lastUpdatedAt: "2026-12-15T11:45:00Z",
      dataFreshness: "STALE",
      availability: "AVAILABLE",
    };
    const recovered = markRecoveredSseStatus(previousStatus, "2026-12-15T12:00:00Z");
    expect(recovered.stale).toBe(false);
    expect(recovered.degraded).toBe(false);
    expect(recovered.dataFreshness).toBe("FRESH");

    const staleLive = makeMatch({
      id: "sse-1",
      status: "LIVE",
      matchPhase: "LIVE",
      score: { homeScore: 100, awayScore: null, overs: "12.0", wickets: 1, total: 100, result: null },
    });
    const sseUpdated = applyCricketEvent([staleLive], {
      matchId: "sse-1",
      headline: staleLive.headline,
      format: "ODI",
      series: staleLive.series,
      venue: staleLive.venue,
      scheduledAt: staleLive.scheduledAt,
      status: "COMPLETED",
      score: {
        homeScore: 250,
        awayScore: 251,
        overs: "48.3",
        wickets: 5,
        total: 251,
        result: "England won by 5 wickets",
      },
      scorecardAvailable: true,
      liveState: null,
      providerRecordedAt: "2026-12-15T12:00:00Z",
      fetchedAt: "2026-12-15T12:00:02Z",
      matchPhase: "COMPLETED",
    });
    expect(sseUpdated[0]?.status).toBe("COMPLETED");

    // Verify all screens wire unified freshness & SSE recovery
    expect(MATCH_DETAIL_SRC).toContain("markRecoveredSseStatus");
    expect(MATCH_DETAIL_SRC).toContain("match-detail-scorecard-stale");
    expect(CRICKET_CENTRE_SRC).toContain("markRecoveredSseStatus");
    expect(CRICKET_CENTRE_SRC).toContain("cricket-centre-freshness");
    expect(PLAYER_PROFILE_SRC).toContain("CricketFreshnessBadge");
    expect(PLAYER_PROFILE_SRC).toContain("Unable to load player profile right now");

    // Scorecard missing vs unavailable
    expect(
      getMatchScorecardAvailabilityState(
        makeMatch({ status: "COMPLETED", primaryProvider: "HIGHLIGHTLY", score: null }),
        null,
        { matchId: "hl-only", availability: "UNAVAILABLE_ON_PROVIDER", innings: [] }
      ).kind
    ).toBe("UNSUPPORTED_PROVIDER");
    expect(
      getMatchScorecardAvailabilityState(
        makeMatch({ status: "COMPLETED", primaryProvider: "BIGBALLS", score: null }),
        { degraded: true, unavailableProviders: ["BIGBALLS"] },
        { matchId: "bb-fail", availability: "FAILED", innings: [] }
      ).kind
    ).toBe("TEMPORARILY_UNAVAILABLE");
  });
});

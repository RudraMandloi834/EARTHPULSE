import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import { CricketCentre } from "@/components/sports/CricketCentre";
import { MatchCard } from "@/components/sports/MatchCard";
import {
  CRICKET_CATEGORY_OPTIONS,
  CRICKET_RESULT_OUTCOME_OPTIONS,
  CRICKET_SCOPE_OPTIONS,
  CRICKET_UPCOMING_BUCKETS,
} from "./cricketConstants";
import type {
  CricketFilterState,
  CricketMatch,
  CricketStanding,
} from "./cricketTypes";
import {
  classifyUpcomingBucket,
  countActiveCricketFilters,
  cricketFiltersFromSearchParams,
  cricketFiltersToSearchParams,
  filterCricketMatches,
  getIstUpcomingBucketRange,
  getMatchScorecardAvailabilityState,
  hasActiveCricketFilters,
  hasVerifiedStandings,
  isCompletedResultStatus,
} from "./cricketUtils";

const CENTRE_SOURCE = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/sports/CricketCentre.tsx"),
  "utf8"
);

function makeMatch(overrides: Partial<CricketMatch> = {}): CricketMatch {
  return {
    id: overrides.id ?? "p3-match-1",
    headline: overrides.headline ?? "Sri Lanka vs India",
    format: overrides.format ?? "ODI",
    status: overrides.status ?? "SCHEDULED",
    matchPhase: overrides.matchPhase ?? "NOT_STARTED",
    series: overrides.series ?? "India Tour of Sri Lanka 2026",
    venue: overrides.venue ?? "R. Premadasa Stadium, Colombo",
    scheduledAt: overrides.scheduledAt ?? "2026-12-16T08:30:00Z",
    indiaMatch: overrides.indiaMatch ?? true,
    indiaCategory: overrides.indiaCategory ?? null,
    teams: overrides.teams ?? [
      { name: "Sri Lanka", shortName: "SL", color: "#1d4ed8" },
      { name: "India", shortName: "IND", color: "#2563eb" },
    ],
    score:
      overrides.score !== undefined
        ? overrides.score
        : {
            homeScore: 280,
            awayScore: 284,
            overs: "47.2",
            wickets: 4,
            total: 284,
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

describe("Phase 3 — Cricket Centre Tabs, Server Pagination & Discovery", () => {
  it("renders genuine single-tabpanel navigation on SSR without stacked sections", () => {
    const html = renderToStaticMarkup(<CricketCentre />);

    expect(html).toContain('role="tablist"');
    expect(html).toContain('role="tab"');
    expect(html).toContain('role="tabpanel"');
    expect(html).toContain("cricket-panel-live");
    expect(html).not.toContain("cricket-panel-upcoming");
    expect(html).not.toContain("cricket-panel-results");
    expect(html).not.toContain("cricket-panel-series");
  });

  it("synchronizes tab and server page state via URL query params and popstate", () => {
    expect(CENTRE_SOURCE).toContain('window.addEventListener("popstate", handlePopState)');
    expect(CENTRE_SOURCE).toContain("window.history.pushState");
    expect(CENTRE_SOURCE).toContain('params.set("tab", primarySection)');
    expect(CENTRE_SOURCE).toContain('params.set("page", String(serverPage))');
    expect(CENTRE_SOURCE).toContain("setServerPage(0)");
  });

  it("requests true server-side pagination beyond 50 matches and exposes pagination controls", () => {
    expect(CENTRE_SOURCE).toContain("const SERVER_PAGE_SIZE = 24;");
    expect(CENTRE_SOURCE).toContain("page: serverPage");
    expect(CENTRE_SOURCE).toContain("limit: SERVER_PAGE_SIZE");
    expect(CENTRE_SOURCE).toContain("cricket-upcoming-pagination");
    expect(CENTRE_SOURCE).toContain("cricket-results-pagination");
    expect(CENTRE_SOURCE).toContain("`${testId}-prev`");
    expect(CENTRE_SOURCE).toContain("`${testId}-next`");
    expect(CENTRE_SOURCE).toContain("totalItems");
  });

  it("classifies IST upcoming buckets accurately across Today, Tomorrow, Next 7 days, and Later", () => {
    const now = new Date("2026-12-15T10:00:00Z"); // 15:30 IST on 2026-12-15
    expect(getIstUpcomingBucketRange("today", now)).toEqual({
      from: "2026-12-15",
      to: "2026-12-15",
    });
    expect(getIstUpcomingBucketRange("tomorrow", now)).toEqual({
      from: "2026-12-16",
      to: "2026-12-16",
    });
    expect(getIstUpcomingBucketRange("next7", now)).toEqual({
      from: "2026-12-15",
      to: "2026-12-21",
    });
    expect(getIstUpcomingBucketRange("later", now)).toEqual({
      from: "2026-12-22",
      to: "",
    });

    // 2026-12-15T20:00:00Z is 2026-12-16 01:30 IST -> Tomorrow in IST
    expect(classifyUpcomingBucket("2026-12-15T20:00:00Z", now)).toBe("tomorrow");
    expect(classifyUpcomingBucket("2026-12-15T16:00:00Z", now)).toBe("today");
    expect(classifyUpcomingBucket("2026-12-20T08:00:00Z", now)).toBe("next7");
    expect(classifyUpcomingBucket("2026-12-25T08:00:00Z", now)).toBe("later");
    expect(CRICKET_UPCOMING_BUCKETS.map((b) => b.id)).toEqual([
      "all",
      "today",
      "tomorrow",
      "next7",
      "later",
    ]);
  });

  it("filters and round-trips scope and category alongside existing cricket discovery filters", () => {
    const filters: CricketFilterState = {
      format: "ODI",
      from: "2026-12-16",
      to: "2026-12-22",
      series: "",
      venue: "",
      query: "India",
      indiaOnly: true,
      scope: "INTERNATIONAL",
      category: "WOMENS",
    };

    const params = cricketFiltersToSearchParams(filters);
    expect(params.get("scope")).toBe("INTERNATIONAL");
    expect(params.get("category")).toBe("WOMENS");

    const parsed = cricketFiltersFromSearchParams(params);
    expect(parsed.scope).toBe("INTERNATIONAL");
    expect(parsed.category).toBe("WOMENS");
    expect(hasActiveCricketFilters(parsed)).toBe(true);
    expect(countActiveCricketFilters(parsed)).toBeGreaterThanOrEqual(5);

    const matches: CricketMatch[] = [
      makeMatch({
        id: "w-ind",
        headline: "India Women vs Australia Women",
        category: "WOMENS",
        indiaCategory: "WOMENS_INTERNATIONAL",
        scope: "INTERNATIONAL",
        scheduledAt: "2026-12-17T08:30:00Z",
      }),
      makeMatch({
        id: "w-ind-alt",
        headline: "India Women vs England Women",
        category: "WOMENS_INTERNATIONAL",
        scope: "INTERNATIONAL",
        scheduledAt: "2026-12-18T08:30:00Z",
      }),
      makeMatch({
        id: "m-ind",
        headline: "India vs Sri Lanka",
        category: "MENS",
        indiaCategory: "MENS_INTERNATIONAL",
        scope: "INTERNATIONAL",
        scheduledAt: "2026-12-17T08:30:00Z",
      }),
      makeMatch({
        id: "dom-w",
        headline: "India A Women vs Mumbai Women",
        category: "WOMENS",
        scope: "DOMESTIC",
        scheduledAt: "2026-12-17T08:30:00Z",
      }),
    ];

    const filtered = filterCricketMatches(matches, parsed);
    expect(filtered.map((m) => m.id)).toEqual(["w-ind", "w-ind-alt"]);
    expect(CRICKET_SCOPE_OPTIONS.map((o) => o.value)).toEqual([
      "",
      "INTERNATIONAL",
      "DOMESTIC",
      "FRANCHISE",
    ]);
    expect(CRICKET_CATEGORY_OPTIONS.map((o) => o.value)).toEqual([
      "",
      "MENS",
      "WOMENS",
      "YOUTH",
    ]);
  });

  it("includes Completed, Abandoned, Cancelled, and No Result in Results while excluding Postponed", () => {
    expect(CRICKET_RESULT_OUTCOME_OPTIONS.map((o) => o.value)).toEqual([
      "",
      "COMPLETED",
      "ABANDONED",
      "CANCELLED",
      "NO_RESULT",
    ]);
    expect(isCompletedResultStatus("COMPLETED")).toBe(true);
    expect(isCompletedResultStatus("ABANDONED")).toBe(true);
    expect(isCompletedResultStatus("CANCELLED")).toBe(true);
    expect(isCompletedResultStatus("NO_RESULT")).toBe(true);
    expect(isCompletedResultStatus("POSTPONED")).toBe(false);
    expect(isCompletedResultStatus("SCHEDULED")).toBe(false);
    expect(isCompletedResultStatus("LIVE")).toBe(false);
  });

  it("reports four distinct honest scorecard readiness states without leaking provider names", () => {
    const full = makeMatch({ id: "sc-1", scorecardAvailable: true });
    const summary = makeMatch({
      id: "sc-2",
      scorecardAvailable: false,
      primaryProvider: "BIGBALLS",
      score: {
        homeScore: 198,
        awayScore: 200,
        overs: "19.1",
        wickets: 4,
        total: 200,
        result: "India won by 6 wickets",
      },
    });
    const unsupported = makeMatch({
      id: "sc-3",
      scorecardAvailable: false,
      primaryProvider: "HIGHLIGHTLY",
      score: null,
    });
    const tempUnavailable = makeMatch({
      id: "sc-4",
      scorecardAvailable: false,
      primaryProvider: "BIGBALLS",
      score: null,
    });

    expect(getMatchScorecardAvailabilityState(full)).toEqual({
      kind: "FULL",
      label: "Full scorecard available",
    });
    expect(getMatchScorecardAvailabilityState(summary)).toEqual({
      kind: "SUMMARY_ONLY",
      label: "Summary only",
    });
    expect(getMatchScorecardAvailabilityState(unsupported)).toEqual({
      kind: "UNSUPPORTED_PROVIDER",
      label: "Not provided by available provider",
    });
    expect(getMatchScorecardAvailabilityState(tempUnavailable)).toEqual({
      kind: "TEMPORARILY_UNAVAILABLE",
      label: "Temporarily unavailable",
    });
    expect(
      getMatchScorecardAvailabilityState(summary, {
        degraded: true,
        unavailableProviders: ["BIGBALLS"],
      })
    ).toEqual({
      kind: "TEMPORARILY_UNAVAILABLE",
      label: "Temporarily unavailable",
    });

    for (const match of [full, summary, unsupported, tempUnavailable]) {
      const html = renderToStaticMarkup(<MatchCard match={match} />);
      expect(html).not.toMatch(/Big Balls|Highlightly|BIGBALLS|HIGHLIGHTLY/i);
    }
  });

  it("exposes verified series standings only when backend reports non-empty AVAILABLE data", () => {
    expect(CENTRE_SOURCE).not.toContain("cricket-series-standings-btn-");
    expect(CENTRE_SOURCE).not.toContain("Participating teams");
    expect(CENTRE_SOURCE).toContain("cricket-series-matches-btn-");
    expect(CENTRE_SOURCE).toContain("stripHlPrefix");

    const availableStanding: CricketStanding = {
      leagueId: "54638607",
      season: 2026,
      standings: [
        {
          teamName: "Canada",
          played: 4,
          won: 3,
          lost: 1,
          tied: 0,
          points: 6,
          netRunRate: "+0.820",
        },
      ],
    };
    const emptyStanding: CricketStanding = {
      ...availableStanding,
      standings: [],
    };
    expect(hasVerifiedStandings(availableStanding)).toBe(true);
    expect(hasVerifiedStandings(emptyStanding)).toBe(false);
    expect(hasVerifiedStandings(null)).toBe(false);
  });
});

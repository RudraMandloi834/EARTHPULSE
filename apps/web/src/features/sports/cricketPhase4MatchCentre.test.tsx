import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { afterEach, describe, expect, it, vi } from "vitest";
import { MatchDetail } from "@/components/sports/MatchDetail";
import { TeamMonogram } from "@/components/sports/CricketMatchParts";
import { applyCricketEvent } from "./cricketSse";
import type {
  CricketInnings,
  CricketMatch,
  CricketScorecard,
} from "./cricketTypes";
import {
  extractMatchPlayerPerformances,
  getMatchScorecardAvailabilityState,
  resolveMatchStatus,
  resolveScorecardInnings,
} from "./cricketUtils";

const MATCH_DETAIL_SOURCE = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/sports/MatchDetail.tsx"),
  "utf8"
);

function makeMatch(overrides: Partial<CricketMatch> = {}): CricketMatch {
  return {
    id: overrides.id ?? "p4-match-1",
    headline: overrides.headline ?? "India vs Australia",
    format: overrides.format ?? "ODI",
    status: overrides.status ?? "COMPLETED",
    matchPhase: overrides.matchPhase ?? "COMPLETED",
    series: overrides.series ?? "Border-Gavaskar Series",
    venue: overrides.venue ?? "Wankhede Stadium, Mumbai",
    scheduledAt: overrides.scheduledAt ?? "2026-12-15T08:00:00Z",
    indiaMatch: overrides.indiaMatch ?? true,
    teams: overrides.teams ?? [
      { name: "India", shortName: "IND", color: "#2563eb" },
      { name: "Australia", shortName: "AUS", color: "#eab308" },
    ],
    score:
      overrides.score !== undefined
        ? overrides.score
        : {
            homeScore: 292,
            awayScore: 280,
            overs: "50.0",
            wickets: 7,
            total: 292,
            result: "India won by 12 runs",
          },
    innings: overrides.innings ?? [],
    scorecardAvailable: overrides.scorecardAvailable ?? false,
    primaryProvider: overrides.primaryProvider ?? "BIGBALLS",
    overdue: overrides.overdue ?? false,
    category: overrides.category ?? "MENS",
    scope: overrides.scope ?? "INTERNATIONAL",
  };
}

function makeDetailedInnings(): CricketInnings[] {
  return [
    {
      teamName: "India",
      overs: "50.0",
      runs: 292,
      wickets: 7,
      batting: [
        {
          player: "Rohit Sharma",
          playerId: "player-rohit",
          runs: 84,
          balls: 71,
          fours: 10,
          sixes: 3,
          strikeRate: "118.31",
          dismissal: "caught · Inglis b Starc",
        },
        {
          player: "Unknown Lower Order",
          playerId: null,
          runs: null,
          balls: null,
          fours: null,
          sixes: null,
          strikeRate: null,
          dismissal: null,
        },
      ],
      bowling: [
        {
          player: "Jasprit Bumrah",
          playerId: "player-bumrah",
          overs: "10.0",
          maidens: 1,
          runs: 41,
          wickets: 4,
          economy: "4.10",
          wides: 2,
          noBalls: 0,
        },
      ],
      extras: { total: 14, byes: 1, legByes: 3, wides: 9, noBalls: 1, penalty: 0 },
      fallOfWickets: [{ wicketNumber: 1, player: "Shubman Gill", score: 42, overs: "6.4" }],
      partnerships: [{ wicketNumber: 2, batterOne: "Rohit Sharma", batterTwo: "Virat Kohli", runs: 112, balls: 98 }],
    },
  ];
}

describe("Phase 4 — Match Centre & Verified Scorecards", () => {
  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("distinguishes all five scorecard availability states accurately", () => {
    const detailedInnings = makeDetailedInnings();
    const fullScorecard: CricketScorecard = {
      matchId: "p4-match-1",
      availability: "AVAILABLE",
      innings: detailedInnings,
    };

    expect(
      getMatchScorecardAvailabilityState(
        makeMatch({ scorecardAvailable: true }),
        null,
        fullScorecard
      )
    ).toEqual({ kind: "FULL", label: "Full scorecard available" });

    expect(
      getMatchScorecardAvailabilityState(
        makeMatch({
          status: "COMPLETED",
          primaryProvider: "HIGHLIGHTLY",
          scorecardAvailable: false,
          score: { homeScore: 185, awayScore: 189, overs: "19.2", wickets: 4, total: 189, result: "Australia won by 6 wickets" },
        }),
        null,
        { matchId: "p4-match-1", availability: "UNAVAILABLE_ON_PROVIDER", innings: [] }
      )
    ).toEqual({ kind: "SUMMARY_ONLY", label: "Summary only" });

    expect(
      getMatchScorecardAvailabilityState(
        makeMatch({
          status: "COMPLETED",
          primaryProvider: "HIGHLIGHTLY",
          scorecardAvailable: false,
          score: null,
        }),
        null,
        { matchId: "p4-match-1", availability: "UNAVAILABLE_ON_PROVIDER", innings: [] }
      )
    ).toEqual({ kind: "UNSUPPORTED_PROVIDER", label: "Not provided by available provider" });

    expect(
      getMatchScorecardAvailabilityState(
        makeMatch({ status: "LIVE", primaryProvider: "BIGBALLS", scorecardAvailable: false }),
        null,
        { matchId: "p4-match-1", availability: "FAILED", innings: [] }
      )
    ).toEqual({ kind: "TEMPORARILY_UNAVAILABLE", label: "Temporarily unavailable" });

    expect(
      getMatchScorecardAvailabilityState(
        makeMatch({ status: "LIVE", primaryProvider: "BIGBALLS", scorecardAvailable: false }),
        null,
        { matchId: "p4-match-1", availability: "PENDING", innings: [] }
      )
    ).toEqual({ kind: "UPDATING", label: "Still being updated" });
  });

  it("handles missing innings, Highlightly summary-only fixtures, and null player stats without inventing zeros", () => {
    const emptyScorecard: CricketScorecard = {
      matchId: "p4-hl-only",
      availability: "UNAVAILABLE_ON_PROVIDER",
      innings: [],
    };
    const hlMatch = makeMatch({
      id: "p4-hl-only",
      primaryProvider: "HIGHLIGHTLY",
      innings: [],
      scorecardAvailable: false,
    });
    expect(resolveScorecardInnings(emptyScorecard, hlMatch)).toEqual([]);

    const detailed = makeDetailedInnings();
    const groups = extractMatchPlayerPerformances(detailed);
    expect(groups).toHaveLength(1);
    expect(groups[0]?.team).toBe("India");
    const unknownPlayer = groups[0]?.players.find((p) => p.name === "Unknown Lower Order");
    expect(unknownPlayer).toBeDefined();
    expect(unknownPlayer?.playerId).toBeNull();
    expect(unknownPlayer?.batting?.runs).toBeNull();
    expect(unknownPlayer?.bowling).toBeNull();
  });

  it("never renders LIVE status from stale completed-result text and preserves SSE updates scoped to matchId", () => {
    const staleCompletedMatch = makeMatch({
      id: "p4-stale-completed",
      status: "LIVE",
      score: {
        homeScore: 240,
        awayScore: 241,
        overs: "49.1",
        wickets: 5,
        total: 241,
        result: "India won by 5 wickets",
      },
    });
    expect(resolveMatchStatus(staleCompletedMatch)).toBe("COMPLETED");

    const liveMatch = makeMatch({
      id: "p4-live",
      status: "LIVE",
      matchPhase: "LIVE",
      score: { homeScore: 120, awayScore: null, overs: "15.0", wickets: 2, total: 120, result: null },
    });
    const updated = applyCricketEvent([liveMatch], {
      matchId: "p4-live",
      headline: liveMatch.headline,
      format: liveMatch.format,
      series: liveMatch.series,
      venue: liveMatch.venue,
      scheduledAt: liveMatch.scheduledAt,
      status: "LIVE",
      score: { homeScore: 126, awayScore: null, overs: "15.2", wickets: 2, total: 126, result: null },
      scorecardAvailable: true,
      liveState: null,
      providerRecordedAt: "2026-12-15T12:00:00Z",
      fetchedAt: "2026-12-15T12:00:05Z",
      matchPhase: "LIVE",
    });
    expect(updated[0]?.score?.total).toBe(126);
  });

  it("renders team logos only when supplied over a valid http(s) URL and falls back to TeamMonogram otherwise", () => {
    const noLogoHtml = renderToStaticMarkup(
      <TeamMonogram team={{ name: "India", shortName: "IND", color: "#2563eb" }} index={0} />
    );
    expect(noLogoHtml).toContain("IND");
    expect(noLogoHtml).not.toContain("<img");

    const unsafeLogoHtml = renderToStaticMarkup(
      <TeamMonogram
        team={{ name: "India", shortName: "IND", color: "#2563eb", logoUrl: "javascript:alert(1)" }}
        index={0}
      />
    );
    expect(unsafeLogoHtml).not.toContain("<img");

    const validLogoHtml = renderToStaticMarkup(
      <TeamMonogram
        team={{
          name: "India",
          shortName: "IND",
          color: "#2563eb",
          logoUrl: "https://cdn.example.com/ind.png",
        }}
        index={0}
      />
    );
    expect(validLogoHtml).toContain("<img");
    expect(validLogoHtml).toContain("https://cdn.example.com/ind.png");
  });

  it("renders the match-centre sections and keeps the removed highlights feature out of the UI", () => {
    expect(fs.existsSync(path.resolve(process.cwd(), "src/components/sports/HighlightsPlaceholder.tsx"))).toBe(
      false
    );
    expect(MATCH_DETAIL_SOURCE).not.toMatch(/CricketHighlights|fetchCricketHighlights|\/cricket\/highlights/i);
    expect(MATCH_DETAIL_SOURCE).not.toContain("HighlightsPlaceholder");

    // Ensure MatchDetail renders without H2H/team form faking, polling loops, or provider leaks
    expect(MATCH_DETAIL_SOURCE).not.toMatch(/Head-to-Head|H2H|Last 5 matches|setInterval/i);
    expect(MATCH_DETAIL_SOURCE).toContain("match-detail-freshness");
    expect(MATCH_DETAIL_SOURCE).toContain("match-detail-scorecard-state-badge");
    expect(MATCH_DETAIL_SOURCE).toContain("PlayerPerformancesSection");
    expect(MATCH_DETAIL_SOURCE).toContain('id="squads"');
    expect(MATCH_DETAIL_SOURCE).toContain('id="overs"');
    expect(MATCH_DETAIL_SOURCE).toContain('id="graphs"');
    expect(MATCH_DETAIL_SOURCE).toContain("extractMatchSquads");
    expect(MATCH_DETAIL_SOURCE).toContain("getConfirmedOvers");
    expect(MATCH_DETAIL_SOURCE).toContain("getInningsTotalBars");
    const loadingHtml = renderToStaticMarkup(<MatchDetail matchId="match-specific-123" />);
    expect(loadingHtml).toContain("match-detail-loading");
  });
});

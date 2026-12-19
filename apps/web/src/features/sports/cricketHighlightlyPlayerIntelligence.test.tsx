import fs from "node:fs";
import path from "node:path";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  clearCricketApiCaches,
  fetchCricketLive,
  fetchCricketPlayer,
  fetchCricketPlayerSquads,
} from "./cricketApi";
import {
  getFieldingAggregate,
  getFormatCareerAggregate,
  getFormatYearRows,
  getRunsBySeason,
  hasFieldingData,
  parseOversToDecimal,
} from "./cricketPlayerStats";
import {
  formatBattingStyle,
  formatBowlingStyle,
  getPlayerFormatKey,
  getPlayerFormatLabel,
  getSquadSourceLabel,
  isConfirmedPlayingXi,
} from "./cricketUtils";
import type { CricketResponse, PlayerFormatSummary } from "./cricketTypes";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

const ODIS_FORMAT: PlayerFormatSummary = {
  format: "ODIs",
  batting: [
    {
      year: 2008,
      statistics: [
        { displayName: "Matches", value: 5 },
        { displayName: "Innings", value: 5 },
        { displayName: "Runs", value: 159 },
        { displayName: "Balls Faced", value: 239 },
        { displayName: "Fours", value: 21 },
        { displayName: "Sixes", value: 1 },
        { displayName: "Fifties", value: 1 },
        { displayName: "Hundreds", value: 0 },
        { displayName: "Ducks", value: 0 },
        { displayName: "Not Outs", value: 0 },
        { displayName: "High Score", value: 54 },
        { displayName: "Batting Average", value: 31.8 },
        { displayName: "Strike Rate", value: 66.52 },
      ],
    },
    {
      year: 2009,
      statistics: [
        { displayName: "Matches", value: 10 },
        { displayName: "Innings", value: 8 },
        { displayName: "Runs", value: 325 },
        { displayName: "Balls Faced", value: 385 },
        { displayName: "Fours", value: 36 },
        { displayName: "Sixes", value: 3 },
        { displayName: "Fifties", value: 2 },
        { displayName: "Hundreds", value: 1 },
        { displayName: "Ducks", value: 3 },
        { displayName: "Not Outs", value: 2 },
        { displayName: "High Score", value: 107 },
        { displayName: "Batting Average", value: 54.16 },
        { displayName: "Strike Rate", value: 84.41 },
      ],
    },
  ],
  bowling: [
    {
      year: 2008,
      statistics: [
        { displayName: "Season", value: "year 2008" },
        { displayName: "Matches", value: 5 },
      ],
    },
    {
      year: 2009,
      statistics: [
        { displayName: "Matches", value: 10 },
        { displayName: "Innings", value: 1 },
        { displayName: "Overs", value: 3 },
        { displayName: "Runs Conceded", value: 21 },
        { displayName: "Maidens", value: 0 },
        { displayName: "Wickets", value: 1 },
        { displayName: "Economy Rate", value: 7 },
      ],
    },
  ],
  fielding: [
    {
      year: 2008,
      statistics: [
        { displayName: "Matches", value: 5 },
        { displayName: "Dismissals", value: 3 },
        { displayName: "Catches", value: 3 },
        { displayName: "Stumpings", value: 0 },
      ],
    },
  ],
};

describe("Cricket — Highlightly player intelligence", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    clearCricketApiCaches();
  });

  describe("career aggregation", () => {
    it("sums supplied season rows into a per-format career summary", () => {
      const aggregate = getFormatCareerAggregate(ODIS_FORMAT);

      expect(aggregate.matches).toBe(15);
      expect(aggregate.innings).toBe(13);
      expect(aggregate.runs).toBe(484);
      expect(aggregate.ballsFaced).toBe(624);
      expect(aggregate.fours).toBe(57);
      expect(aggregate.sixes).toBe(4);
      expect(aggregate.fifties).toBe(3);
      expect(aggregate.hundreds).toBe(1);
      expect(aggregate.ducks).toBe(3);
      expect(aggregate.notOuts).toBe(2);
      expect(aggregate.highScore).toBe(107);
    });

    it("derives average, strike rate, economy and best bowling from supplied components", () => {
      const aggregate = getFormatCareerAggregate(ODIS_FORMAT);

      // 484 runs over 11 dismissals (13 innings - 2 not outs).
      expect(aggregate.battingAverage).toBeCloseTo(44, 2);
      // 484 runs from 624 balls.
      expect(aggregate.strikeRate).toBeCloseTo(77.56, 2);
      expect(aggregate.wickets).toBe(1);
      expect(aggregate.runsConceded).toBe(21);
      expect(aggregate.bowlingAverage).toBe(21);
      expect(aggregate.economy).toBe(7);
      expect(aggregate.bestBowling).toBe("1/21");
      expect(aggregate.derived).toBe(true);
    });

    it("keeps a missing statistic null instead of reporting zero", () => {
      const partial: PlayerFormatSummary = {
        format: "Tests",
        batting: [
          {
            year: 2011,
            statistics: [
              { displayName: "Matches", value: 5 },
              { displayName: "Innings", value: 9 },
              { displayName: "Runs", value: 202 },
              { displayName: "Balls Faced", value: 473 },
              { displayName: "Not Outs", value: 0 },
            ],
          },
          {
            // The player batted but the provider left the runs out: missing
            // data, not a zero.
            year: 2012,
            statistics: [
              { displayName: "Matches", value: 9 },
              { displayName: "Innings", value: 16 },
            ],
          },
        ],
        bowling: [],
        fielding: [],
      };

      const aggregate = getFormatCareerAggregate(partial);

      expect(aggregate.runs).toBeNull();
      expect(aggregate.battingAverage).toBeNull();
      expect(aggregate.strikeRate).toBeNull();
      expect(aggregate.innings).toBe(25);
      expect(aggregate.matches).toBe(14);
      expect(aggregate.fours).toBeNull();
      expect(aggregate.highScore).toBeNull();
    });

    it("excludes seasons without that discipline instead of counting them as zero", () => {
      const battingOnly: PlayerFormatSummary = {
        format: "ODIs",
        batting: [
          {
            year: 2008,
            statistics: [
              { displayName: "Matches", value: 5 },
              { displayName: "Innings", value: 5 },
              { displayName: "Runs", value: 159 },
            ],
          },
        ],
        // The player did not bowl in this season: no bowling figures at all.
        bowling: [{ year: 2008, statistics: [{ displayName: "Matches", value: 5 }] }],
        fielding: [],
      };

      const aggregate = getFormatCareerAggregate(battingOnly);

      expect(aggregate.seasons).toBe(1);
      expect(aggregate.bowlingSeasons).toBe(0);
      expect(aggregate.runs).toBe(159);
      expect(aggregate.wickets).toBeNull();
      expect(aggregate.bestBowling).toBeNull();
    });

    it("returns an all-null aggregate for a format with no supplied discipline", () => {
      const empty: PlayerFormatSummary = {
        format: "T20Is",
        batting: [],
        bowling: [],
        fielding: [],
      };

      const aggregate = getFormatCareerAggregate(empty);

      expect(aggregate.seasons).toBe(0);
      expect(aggregate.runs).toBeNull();
      expect(aggregate.wickets).toBeNull();
      expect(aggregate.bestBowling).toBeNull();
      expect(aggregate.derived).toBe(false);
    });

    it("reads the fielding totals only when the provider supplied them", () => {
      expect(hasFieldingData(ODIS_FORMAT)).toBe(true);
      const fielding = getFieldingAggregate(ODIS_FORMAT);
      expect(fielding.dismissals).toBe(3);
      expect(fielding.catches).toBe(3);
      expect(fielding.stumpings).toBe(0);

      const withoutFielding: PlayerFormatSummary = {
        format: "T20Is",
        batting: [],
        bowling: [],
        fielding: [],
      };
      expect(hasFieldingData(withoutFielding)).toBe(false);
      expect(getFieldingAggregate(withoutFielding).catches).toBeNull();
    });

    it("builds year-by-year rows and a runs chart only from supplied numbers", () => {
      const rows = getFormatYearRows(ODIS_FORMAT, "batting");
      expect(rows).toHaveLength(2);
      expect(rows[0]?.label).toBe("2008");

      const runs = getRunsBySeason(ODIS_FORMAT);
      expect(runs).toEqual([
        { year: 2008, runs: 159 },
        { year: 2009, runs: 325 },
      ]);
    });
  });

  describe("format and style helpers", () => {
    it("parses cricket overs notation into decimal overs", () => {
      expect(parseOversToDecimal("5.4")).toBeCloseTo(5.6667, 3);
      expect(parseOversToDecimal("15")).toBe(15);
      expect(parseOversToDecimal("not supplied")).toBeNull();
      expect(parseOversToDecimal(null)).toBeNull();
    });

    it("maps provider style codes to readable labels and keeps unknown codes verbatim", () => {
      expect(formatBattingStyle("rhb")).toBe("Right-hand bat");
      expect(formatBattingStyle("lhb")).toBe("Left-hand bat");
      expect(formatBattingStyle("xyz")).toBe("xyz");
      expect(formatBattingStyle(null)).toBeNull();
      expect(formatBowlingStyle("rmw")).toBe("Right-arm medium-fast");
      expect(formatBowlingStyle("rm")).toBe("Right-arm medium");
      expect(formatBowlingStyle(null)).toBeNull();
    });

    it("labels the international formats and never invents a confirmed XI", () => {
      expect(getPlayerFormatLabel("Tests")).toBe("Test");
      expect(getPlayerFormatLabel("ODIs")).toBe("ODI");
      expect(getPlayerFormatLabel("T20Is")).toBe("T20I");
      expect(getPlayerFormatKey("T20Is")).toBe("t20is");

      expect(getSquadSourceLabel("MATCH_SQUAD")).toBe("Match squad");
      expect(getSquadSourceLabel("TEAM_ROSTER")).toBe("Team roster");
      expect(getSquadSourceLabel(null)).toBe("Squad not supplied");

      // A squad source is never a confirmed XI unless the provider says so.
      expect(isConfirmedPlayingXi("MATCH_SQUAD", false)).toBe(false);
      expect(isConfirmedPlayingXi("MATCH_SQUAD", true)).toBe(true);
      expect(isConfirmedPlayingXi("TEAM_ROSTER", true)).toBe(false);
    });
  });

  describe("API client", () => {
    let fetchMock: ReturnType<typeof vi.fn>;

    beforeEach(() => {
      clearCricketApiCaches();
      fetchMock = vi.fn();
      vi.stubGlobal("fetch", fetchMock);
    });

    it("reads match squads from the dedicated squads endpoint", async () => {
      const payload: CricketResponse<unknown> = {
        data: {
          teams: [
            {
              name: "Royal Challengers Bangalore",
              abbreviation: "RCB",
              logo: null,
              teamId: "11759092",
              players: [
                {
                  name: "Virat Kohli",
                  playerId: "hl-1",
                  providerPlayerId: "hl-1",
                  roles: ["captain"],
                  battingStyles: ["rhb"],
                  bowlingStyles: [],
                  captain: true,
                  wicketkeeper: null,
                  imageUrl: null,
                  confirmedXi: false,
                },
              ],
              lineupStatus: "MATCH_SQUAD",
            },
          ],
          provider: "HIGHLIGHTLY",
          source: "MATCH_SQUAD",
          availability: "AVAILABLE",
          confirmedPlayingXi: false,
          note: "Match squad published by Highlightly.",
          updatedAt: "2026-12-18T10:00:00Z",
        },
        dataStatus: {
          degraded: false,
          stale: false,
          unavailableProviders: [],
          fetchedAt: "2026-12-18T10:00:00Z",
          dataFreshness: "FRESH",
          availability: "AVAILABLE",
        },
      };
      fetchMock.mockResolvedValueOnce(jsonResponse(payload));

      const result = await fetchCricketPlayerSquads("match-1");

      expect(result.ok).toBe(true);
      if (!result.ok) return;
      expect(String(fetchMock.mock.calls[0]![0])).toBe("/api/v1/cricket/matches/match-1/squads");
      expect(result.response.data?.source).toBe("MATCH_SQUAD");
      expect(result.response.data?.confirmedPlayingXi).toBe(false);
    });

    it("requests a player profile without a provider by default and adds the match when asked", async () => {
      fetchMock.mockResolvedValue(
        jsonResponse({
          data: {
            id: "hl-1",
            name: "Virat Kohli",
            team: "RCB",
            profile: {},
            summary: [],
          },
          dataStatus: {
            degraded: false,
            stale: false,
            unavailableProviders: [],
            fetchedAt: "2026-12-18T10:00:00Z",
            availability: "AVAILABLE",
          },
        })
      );

      await fetchCricketPlayer("hl-1");
      await fetchCricketPlayer("hl-1", undefined, undefined, { matchId: "match-1" });

      expect(String(fetchMock.mock.calls[0]![0])).toBe("/api/v1/cricket/players/hl-1");
      expect(String(fetchMock.mock.calls[1]![0])).toBe(
        "/api/v1/cricket/players/hl-1?matchId=match-1"
      );
    });

    it("leaves the Big Balls live-score endpoint untouched", async () => {
      fetchMock.mockResolvedValueOnce(
        jsonResponse({
          data: [],
          dataStatus: {
            degraded: false,
            stale: false,
            unavailableProviders: [],
            fetchedAt: "2026-12-18T10:00:00Z",
            availability: "AVAILABLE",
          },
        })
      );

      const result = await fetchCricketLive(50);

      expect(result.ok).toBe(true);
      expect(String(fetchMock.mock.calls[0]![0])).toBe("/api/v1/cricket/live?limit=50");
    });
  });

  describe("UI contracts", () => {
    it("renders provider squad panels with monograms, markers and an honest XI statement", () => {
      const source = readSource("src/components/sports/MatchDetail.tsx");

      expect(source).toContain("fetchCricketPlayerSquads");
      expect(source).toContain("match-detail-provider-squads");
      expect(source).toContain("squad-player-monogram");
      expect(source).toContain("squad-player-marker-");
      expect(source).toContain("Captain");
      expect(source).toContain("Wicketkeeper");
      expect(source).toContain("Playing XI not confirmed");
      expect(source).toContain("match-squad-source");
      expect(source).toContain("Squad updated");
      // The scorecard-derived fallback stays available and honestly labelled.
      expect(source).toContain("extractMatchSquads");
      expect(source).toContain("PlayerPerformancesSection");
      expect(source).toContain("CRICKET_PLAYING_XI_UNAVAILABLE_TEXT");
    });

    it("renders a format selector, year-by-year tables and match performance on the player profile", () => {
      const source = readSource("src/components/sports/PlayerProfile.tsx");

      expect(source).toContain("player-format-selector");
      expect(source).toContain("player-format-tab-");
      expect(source).toContain("player-year-by-year");
      expect(source).toContain("player-year-by-year-table");
      expect(source).toContain("player-runs-chart");
      expect(source).toContain("player-match-performance");
      expect(source).toContain("player-monogram");
      expect(source).toContain("getFormatCareerAggregate");
      expect(source).toContain("matchId: matchId ?? null");
    });

    it("keeps the provider split honest in the backend contract comments", () => {
      const types = readSource("src/features/sports/cricketTypes.ts");

      expect(types).toContain("export interface CricketSquad");
      expect(types).toContain("export interface PlayerFormatSummary");
      expect(types).toContain("export interface PlayerMatchPerformance");
      expect(types).toContain("confirmedPlayingXi");
      expect(types).toContain("formats?: PlayerFormatSummary[] | null");
      expect(types).toContain("matchPerformance?: PlayerMatchPerformance | null");
    });
  });
});

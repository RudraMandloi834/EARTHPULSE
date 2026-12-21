import { describe, expect, it } from "vitest";
import {
  combineCricketDataStatus,
  countActiveCricketFilters,
  cricketFiltersFromSearchParams,
  cricketFiltersToSearchParams,
  describeCricketFailure,
  filterCricketMatches,
  extractMatchSquads,
  formatMatchDateTime,
  formatScoreLine,
  getBattingRunBars,
  getBowlingWicketBars,
  getConfirmedOvers,
  getInningsOrdinal,
  getInningsTeamLabel,
  getInningsTotalBars,
  getLivePhaseLabel,
  getMatchesForTab,
  getMatchStatusLabel,
  getMatchTabId,
  getMatchTitle,
  getPlayerCoverageItems,
  getPlayerCoverageNote,
  getPlayerCoverageScopeLabel,
  getProviderLabel,
  getTeamOptions,
  getTeamPairLabel,
  getTopBatting,
  getTopBowling,
  hasActiveCricketFilters,
  hasVerifiedStandings,
  isIndiaMatch,
  isScorecardAvailable,
  resolveMatchStatus,
  resolveScorecardInnings,
  selectSportsPulseMatch,
  sortMatchesChronologically,
} from "./cricketUtils";
import {
  makeFilters,
  makeInnings,
  makeMatch,
  makeScore,
  makeScorecard,
} from "./cricketTestData";
import type { CricketInnings, CricketPlayerCoverage, CricketTeam } from "./cricketTypes";

describe("Cricket Centre Phase 6 — selectors, filters and honest formatting", () => {
  it("derives status buckets and supports the overview and competitions tabs", () => {
    expect(getMatchTabId(makeMatch({ status: "LIVE" }))).toBe("live");
    expect(getMatchTabId(makeMatch({ status: "SCHEDULED" }))).toBe("upcoming");
    expect(getMatchTabId(makeMatch({ status: "COMPLETED" }))).toBe("results");
    expect(getMatchesForTab("overview", [makeMatch({ id: "a" })]).map((m) => m.id)).toEqual(["a"]);
    expect(getMatchesForTab("series", [makeMatch()])).toEqual([]);
  });

  it("filters and sorts matches chronologically per tab", () => {
    const matches = [
      makeMatch({ id: "live-1", status: "LIVE" }),
      makeMatch({ id: "up-late", status: "SCHEDULED", scheduledAt: "2026-12-20T10:00:00Z" }),
      makeMatch({ id: "up-soon", status: "SCHEDULED", scheduledAt: "2026-12-15T10:00:00Z" }),
      makeMatch({ id: "done", status: "COMPLETED" }),
    ];

    expect(getMatchesForTab("live", matches).map((match) => match.id)).toEqual(["live-1"]);
    expect(getMatchesForTab("upcoming", matches).map((match) => match.id)).toEqual([
      "up-soon",
      "up-late",
    ]);
    expect(getMatchesForTab("results", matches).map((match) => match.id)).toEqual(["done"]);
  });

  it("maps statuses to honest display labels", () => {
    expect(getMatchStatusLabel("LIVE")).toBe("LIVE");
    expect(getMatchStatusLabel("SCHEDULED")).toBe("Upcoming");
    expect(getMatchStatusLabel("COMPLETED")).toBe("Result");
  });

  it("upgrades a stale LIVE status to completed when the result says so", () => {
    const completedWithStaleStatus = makeMatch({
      status: "LIVE",
      score: makeScore({ result: "Sri Lanka U19 won by 89 runs" }),
    });

    expect(resolveMatchStatus(completedWithStaleStatus)).toBe("COMPLETED");
    expect(getMatchTabId(completedWithStaleStatus)).toBe("results");
    expect(getLivePhaseLabel(completedWithStaleStatus)).toBe("Result");
    expect(getMatchesForTab("live", [completedWithStaleStatus])).toEqual([]);
    expect(getMatchesForTab("results", [completedWithStaleStatus]).map((m) => m.id)).toEqual([
      "match-1",
    ]);
  });

  it("downgrades stale or unverified active statuses to UNKNOWN", () => {
    for (const verification of ["STALE", "UNVERIFIED"] as const) {
      const staleLive = makeMatch({ status: "LIVE", statusVerification: verification });
      expect(resolveMatchStatus(staleLive)).toBe("UNKNOWN");
      expect(getMatchTabId(staleLive)).toBeNull();
      expect(getMatchesForTab("live", [staleLive])).toEqual([]);

      const staleStumps = makeMatch({ status: "STUMPS", statusVerification: verification });
      expect(resolveMatchStatus(staleStumps)).toBe("UNKNOWN");
    }

    // Terminal prose still resolves even when the old row claims an active status.
    const completedWithVerification = makeMatch({
      status: "LIVE",
      statusVerification: "STALE",
      score: makeScore({ result: "India won by 5 wickets" }),
    });
    expect(resolveMatchStatus(completedWithVerification)).toBe("COMPLETED");

    // A confirmed active observation remains active.
    const confirmed = makeMatch({ status: "LIVE", statusVerification: "CONFIRMED" });
    expect(resolveMatchStatus(confirmed)).toBe("LIVE");
  });

  it("keeps an in-play match LIVE when no completed result is supplied", () => {
    const liveMatch = makeMatch({ status: "LIVE" });
    expect(resolveMatchStatus(liveMatch)).toBe("LIVE");
    expect(getMatchTabId(liveMatch)).toBe("live");
    expect(getLivePhaseLabel(liveMatch)).toBe("LIVE");
  });

  it("uses a backend-observed phase before falling back to explicit result text", () => {
    expect(getLivePhaseLabel(makeMatch({ status: "LIVE", matchPhase: "RAIN_DELAY" }))).toBe(
      "Rain delay"
    );
    expect(getLivePhaseLabel(makeMatch({ status: "LIVE", matchPhase: "INNINGS_BREAK" }))).toBe(
      "Innings break"
    );
    expect(
      getLivePhaseLabel(makeMatch({ status: "LIVE", score: makeScore({ result: "Innings break" }) }))
    ).toBe("Innings break");
    expect(getLivePhaseLabel(makeMatch({ status: "SCHEDULED" }))).toBe("Upcoming");
    expect(getLivePhaseLabel(makeMatch({ status: "COMPLETED" }))).toBe("Result");
  });

  it("keeps provider labels internal-only", () => {
    expect(getProviderLabel("BIGBALLS")).toBe("Big Balls");
    expect(getProviderLabel("HIGHLIGHTLY")).toBe("Highlightly");
    expect(getProviderLabel(null)).toBeNull();
    expect(getProviderLabel("OTHER")).toBeNull();
  });

  it("formats scores only from returned fields and handles missing values", () => {
    expect(formatScoreLine(makeScore())).toBe("12.3 overs · 210/4");
    expect(formatScoreLine(makeScore({ overs: null }))).toBe("210/4");
    expect(formatScoreLine(null)).toBeNull();
  });

  it("never invents a date or match title", () => {
    expect(formatMatchDateTime(null)).toBe("Time not available");
    expect(formatMatchDateTime("not-a-date")).toBe("Time not available");
    expect(formatMatchDateTime("2026-12-14T13:30:00Z")).not.toBe("Time not available");
    expect(getTeamPairLabel(makeMatch())).toBe("India vs Australia");
    expect(getTeamPairLabel(makeMatch({ teams: [] }))).toBeNull();
  });

  it("filters by format, date range, competition, venue and free-text search", () => {
    const matches = [
      makeMatch({ id: "t20", format: "T20", scheduledAt: "2026-12-14T13:30:00Z" }),
      makeMatch({
        id: "odi",
        format: "ODI",
        series: "ICC Champions Trophy 2026",
        venue: "Wankhede Stadium, Mumbai",
        scheduledAt: "2026-12-20T08:00:00Z",
        teams: [
          { name: "England", shortName: "ENG", color: null },
          { name: "South Africa", shortName: "SA", color: null },
        ],
        headline: "England vs South Africa",
      }),
    ];

    expect(filterCricketMatches(matches, makeFilters({ format: "ODI" })).map((m) => m.id)).toEqual([
      "odi",
    ]);
    expect(
      filterCricketMatches(matches, makeFilters({ from: "2026-12-15", to: "2026-12-21" })).map(
        (m) => m.id
      )
    ).toEqual(["odi"]);
    expect(
      filterCricketMatches(matches, makeFilters({ series: "Champions" })).map((m) => m.id)
    ).toEqual(["odi"]);
    expect(
      filterCricketMatches(matches, makeFilters({ venue: "Wankhede" })).map((m) => m.id)
    ).toEqual(["odi"]);
    expect(
      filterCricketMatches(matches, makeFilters({ query: "South Africa" })).map((m) => m.id)
    ).toEqual(["odi"]);
    expect(
      filterCricketMatches(matches, makeFilters({ query: "ICC Champions" })).map((m) => m.id)
    ).toEqual(["odi"]);
  });

  it("keeps India as a quick filter without hiding other internationals by default", () => {
    const india = makeMatch({ id: "india" });
    const other = makeMatch({
      id: "other",
      headline: "England vs South Africa",
      teams: [
        { name: "England", shortName: "ENG", color: null },
        { name: "South Africa", shortName: "SA", color: null },
      ],
    });
    const westIndies = makeMatch({
      id: "windies",
      headline: "West Indies vs New Zealand",
      teams: [
        { name: "West Indies", shortName: "WI", color: null },
        { name: "New Zealand", shortName: "NZ", color: null },
      ],
    });

    expect(isIndiaMatch(india)).toBe(true);
    expect(isIndiaMatch(westIndies)).toBe(false);
    expect(filterCricketMatches([india, other, westIndies], makeFilters()).map((m) => m.id)).toEqual(
      ["india", "other", "windies"]
    );
    expect(
      filterCricketMatches([india, other, westIndies], makeFilters({ indiaOnly: true })).map(
        (m) => m.id
      )
    ).toEqual(["india"]);
  });

  it("reports and persists active filters through the URL", () => {
    const filters = makeFilters({
      format: "Test",
      from: "2026-12-01",
      to: "2026-12-31",
      series: "Border-Gavaskar Trophy",
      venue: "MCG",
      query: "Australia",
      indiaOnly: true,
    });
    expect(hasActiveCricketFilters(filters)).toBe(true);
    expect(countActiveCricketFilters(filters)).toBe(7);
    expect(hasActiveCricketFilters(makeFilters())).toBe(false);

    const params = cricketFiltersToSearchParams(filters);
    expect(params.get("format")).toBe("Test");
    expect(params.get("india")).toBe("1");
    expect(cricketFiltersFromSearchParams(params)).toEqual(filters);

    const invalid = cricketFiltersFromSearchParams(
      new URLSearchParams("format=T10&from=yesterday&to=2026-13-99")
    );
    expect(invalid.format).toBe("");
    expect(invalid.from).toBe("");
    expect(invalid.to).toBe("");
  });

  it("selects one featured live match, otherwise the next upcoming fixture, otherwise null", () => {
    const live = makeMatch({ id: "live-1", status: "LIVE" });
    const upcoming = makeMatch({
      id: "up-1",
      status: "SCHEDULED",
      scheduledAt: "2026-12-15T10:00:00Z",
    });

    expect(selectSportsPulseMatch([live], [upcoming])?.id).toBe("live-1");
    expect(selectSportsPulseMatch([], [upcoming])?.id).toBe("up-1");
    expect(selectSportsPulseMatch([], [])).toBeNull();
    expect(
      selectSportsPulseMatch([makeMatch({ id: "done", status: "COMPLETED" })], [upcoming])?.id
    ).toBe("up-1");
  });

  it("combines per-request envelopes without hiding partial data-source outages", () => {
    const combined = combineCricketDataStatus([
      { degraded: false, stale: false, unavailableProviders: [], fetchedAt: "2026-12-14T10:00:00Z" },
      {
        degraded: true,
        stale: true,
        unavailableProviders: ["BIGBALLS"],
        fetchedAt: "2026-12-14T10:01:00Z",
      },
      null,
    ]);

    expect(combined.degraded).toBe(true);
    expect(combined.stale).toBe(true);
    expect(combined.unavailableProviders).toEqual(["BIGBALLS"]);
    expect(combined.fetchedAt).toBe("2026-12-14T10:01:00Z");
  });

  it("sorts fixtures with missing dates last", () => {
    const sorted = sortMatchesChronologically([
      makeMatch({ id: "missing", scheduledAt: null }),
      makeMatch({ id: "later", scheduledAt: "2026-12-20T10:00:00Z" }),
      makeMatch({ id: "sooner", scheduledAt: "2026-12-15T10:00:00Z" }),
    ]);
    expect(sorted.map((match) => match.id)).toEqual(["sooner", "later", "missing"]);
  });

  it("turns quota and provider failures into non-fabricated user messages", () => {
    expect(describeCricketFailure("CRICKET_PROVIDER_ERROR", "HTTP 429")).toContain("quota");
    expect(describeCricketFailure("RATE_LIMITED", "HTTP 429")).toContain("quota");
    expect(describeCricketFailure("CRICKET_PROVIDER_NOT_CONFIGURED", "missing key")).toContain(
      "not configured"
    );
    expect(describeCricketFailure("NOT_FOUND", "Cricket match not found: x")).toBe(
      "Cricket match not found: x"
    );
    expect(describeCricketFailure("NETWORK_ERROR", "offline")).toContain("temporarily unavailable");
  });

  it("accepts standings only when the backend returns a league id and real rows", () => {
    expect(
      hasVerifiedStandings({
        leagueId: "series-1",
        season: 2026,
        standings: [
          {
            teamName: "India",
            played: 5,
            won: 4,
            lost: 1,
            tied: 0,
            points: 8,
            netRunRate: "+0.450",
          },
        ],
      })
    ).toBe(true);
    expect(hasVerifiedStandings({ leagueId: "series-1", season: 2026, standings: [] })).toBe(false);
    expect(hasVerifiedStandings({ leagueId: "", season: 2026, standings: [] })).toBe(false);
    expect(hasVerifiedStandings(null)).toBe(false);
  });

  it("uses the authoritative scorecard innings when AVAILABLE, else persisted match innings", () => {
    const match = makeMatch({ innings: [makeInnings({ teamName: "IND" })] });
    const scorecard = makeScorecard({
      availability: "AVAILABLE",
      innings: [makeInnings({ teamName: "AUS" })],
    });

    expect(resolveScorecardInnings(scorecard, match).map((i) => i.teamName)).toEqual(["AUS"]);
    expect(isScorecardAvailable(scorecard, match)).toBe(true);

    const unavailable = makeScorecard({ availability: "UNAVAILABLE", innings: [] });
    expect(resolveScorecardInnings(unavailable, match).map((i) => i.teamName)).toEqual(["IND"]);
    expect(isScorecardAvailable(unavailable, match)).toBe(true);
    expect(isScorecardAvailable(unavailable, makeMatch({ innings: [] }))).toBe(false);
  });

  it("derives top returns only from supplied scorecard entries", () => {
    const innings = makeInnings({
      batting: [
        { player: "A", runs: 12, balls: 9, strikeRate: "133.33", fours: 1, sixes: 0, dismissal: null },
        { player: "B", runs: 44, balls: 30, strikeRate: "146.66", fours: 3, sixes: 1, dismissal: null },
      ],
      bowling: [
        {
          player: "C",
          overs: "4",
          maidens: 0,
          runs: 30,
          wickets: 1,
          economy: "7.50",
          wides: null,
          noBalls: null,
        },
        {
          player: "D",
          overs: "4",
          maidens: 1,
          runs: 20,
          wickets: 3,
          economy: "5.00",
          wides: null,
          noBalls: null,
        },
      ],
    });

    expect(getTopBatting(innings).map((entry) => entry.player)).toEqual(["B", "A"]);
    expect(getTopBowling(innings).map((entry) => entry.player)).toEqual(["D", "C"]);
    expect(getTopBatting(makeInnings({ batting: [] }))).toEqual([]);
    expect(getTopBowling(makeInnings({ bowling: [] }))).toEqual([]);
    expect(
      getTopBatting(makeInnings({ batting: null as unknown as [] }))
    ).toEqual([]);
    expect(
      getTopBowling(makeInnings({ bowling: null as unknown as [] }))
    ).toEqual([]);
  });

  it("normalizes null provider text without crashing or inventing identities", () => {
    const nullNameTeam = { name: null, shortName: null, color: null } as unknown as CricketTeam;
    const abbreviationOnlyTeam = {
      name: null,
      shortName: "AUS",
      color: null,
    } as unknown as CricketTeam;
    const match = makeMatch({
      headline: null as unknown as string,
      series: null,
      venue: null,
      teams: [nullNameTeam, abbreviationOnlyTeam],
    });

    expect(getMatchTitle(match)).toBe("AUS");
    expect(getTeamPairLabel(match)).toBe("AUS");
    expect(getTeamOptions([match])).toEqual(["AUS"]);
    expect(isIndiaMatch(match)).toBe(false);
    expect(getLivePhaseLabel(match)).toBe("LIVE");

    expect(getMatchTitle(makeMatch({ headline: null as unknown as string, teams: [] }))).toBe(
      "Cricket match"
    );
    expect(getTeamPairLabel(makeMatch({ teams: [] }))).toBeNull();
  });

  it("does not match a blank team query to blank provider team names", () => {
    const match = makeMatch({
      headline: "",
      series: null,
      venue: null,
      teams: [{ name: null, shortName: null, color: null } as unknown as CricketTeam],
    });

    expect(filterCricketMatches([match], makeFilters({ query: "India" }))).toEqual([]);
    expect(filterCricketMatches([match], makeFilters({ query: "Any" }))).toEqual([]);
  });

  it("tolerates a missing teams array without inventing a fixture identity", () => {
    const match = makeMatch({
      headline: null as unknown as string,
      teams: null as unknown as CricketTeam[],
      series: null,
      venue: null,
    });

    expect(getMatchTitle(match)).toBe("Cricket match");
    expect(getTeamPairLabel(match)).toBeNull();
    expect(getTeamOptions([match])).toEqual([]);
    expect(isIndiaMatch(match)).toBe(false);
    expect(filterCricketMatches([match], makeFilters({ query: "India" }))).toEqual([]);
    expect(filterCricketMatches([match], makeFilters({ format: "T20" }))).toHaveLength(1);
  });

  it("formats malformed scores honestly instead of printing null values", () => {
    expect(formatScoreLine(makeScore({ total: null as unknown as number }))).toBe("12.3 overs");
    expect(
      formatScoreLine(
        makeScore({
          overs: null,
          total: null as unknown as number,
          wickets: null as unknown as number,
        })
      )
    ).toBeNull();
    expect(getLivePhaseLabel(makeMatch({ score: makeScore({ result: null }) }))).toBe("LIVE");
  });

  it("resolves ties, draws, no result and abandoned matches out of LIVE", () => {
    expect(resolveMatchStatus(makeMatch({ status: "LIVE", score: makeScore({ result: "Match tied" }) }))).toBe("COMPLETED");
    expect(resolveMatchStatus(makeMatch({ status: "LIVE", score: makeScore({ result: "Match drawn" }) }))).toBe("COMPLETED");
    expect(resolveMatchStatus(makeMatch({ status: "LIVE", score: makeScore({ result: "No result" }) }))).toBe("NO_RESULT");
    expect(resolveMatchStatus(makeMatch({ status: "LIVE", score: makeScore({ result: "Match abandoned due to rain" }) }))).toBe("ABANDONED");
    expect(getMatchStatusLabel("NO_RESULT")).toBe("No result");
    expect(getMatchTabId(makeMatch({ status: "NO_RESULT" }))).toBe("results");
  });

  it("formats available team totals and runs without wickets honestly when scorecard is unavailable", () => {
    expect(
      formatScoreLine(
        makeScore({ overs: "42.5", total: 187, wickets: null }),
        makeMatch().teams
      )
    ).toBe("42.5 overs · 187");

    expect(
      formatScoreLine(
        makeScore({ overs: null, total: null, wickets: null, homeScore: 171, awayScore: 167 }),
        makeMatch().teams
      )
    ).toBe("IND 171 · AUS 167");
  });

  it("preserves provider innings ordinals, labels and confirmed overs without inferring values", () => {
    const numbered = makeInnings({ inningsNumber: 2, teamName: "Australia", overs: " 20.0 " });
    expect(getInningsOrdinal(numbered, 0)).toBe(2);
    expect(getInningsOrdinal(makeInnings({ inningsNumber: null }), 3)).toBe(4);
    expect(getInningsTeamLabel(numbered, 0)).toBe("Australia");
    expect(getInningsTeamLabel(makeInnings({ teamName: "Innings 1" }), 2)).toBe("Innings 3");
    expect(getConfirmedOvers(" 12.3 ")).toBe("12.3");
    expect(getConfirmedOvers("   ")).toBeNull();
    expect(getConfirmedOvers(null)).toBeNull();
  });

  it("derives match squads only from scorecard participants and links them by stable ids/names", () => {
    const innings: CricketInnings[] = [
      makeInnings({
        teamName: "India",
        batting: [
          { player: "Rohit Sharma", playerId: "p-rohit", runs: 84, balls: 71, strikeRate: "118.31", fours: 10, sixes: 3, dismissal: "caught" },
          { player: "Unknown Lower Order", playerId: null, runs: null, balls: null, strikeRate: null, fours: null, sixes: null, dismissal: null },
        ],
        bowling: [
          { player: "Jasprit Bumrah", playerId: "p-bumrah", overs: "10.0", maidens: 1, runs: 41, wickets: 4, economy: "4.10", wides: 2, noBalls: 0 },
        ],
        fallOfWickets: [{ wicketNumber: 1, player: "Shubman Gill", score: 42, overs: "6.4" }],
        partnerships: [{ wicketNumber: 2, batterOne: "Rohit Sharma", batterTwo: "Virat Kohli", runs: 112, balls: 98 }],
      }),
      makeInnings({
        teamName: "India",
        batting: [
          { player: "Rohit Sharma", playerId: "p-rohit", runs: 12, balls: 9, strikeRate: "133.33", fours: 1, sixes: 0, dismissal: "bowled" },
        ],
        bowling: [],
        fallOfWickets: [],
        partnerships: [],
      }),
      makeInnings({
        teamName: "Australia",
        batting: [],
        bowling: [],
        fallOfWickets: [],
        partnerships: [],
      }),
    ];

    const squads = extractMatchSquads(innings);
    expect(squads).toHaveLength(1);
    expect(squads[0]?.team).toBe("India");
    expect(squads[0]?.players.map((p) => p.name)).toEqual([
      "Rohit Sharma",
      "Unknown Lower Order",
      "Jasprit Bumrah",
      "Shubman Gill",
      "Virat Kohli",
    ]);
    const rohit = squads[0]?.players.find((p) => p.name === "Rohit Sharma");
    expect(rohit?.playerId).toBe("p-rohit");
    expect(rohit?.appearedAsBatter).toBe(true);
    const unknown = squads[0]?.players.find((p) => p.name === "Unknown Lower Order");
    expect(unknown?.playerId).toBeNull();
    expect(extractMatchSquads([])).toEqual([]);
  });

  it("builds chart data strictly from supplied finite scorecard figures", () => {
    const innings = [
      makeInnings({
        inningsNumber: 1,
        teamName: "India",
        runs: 180,
        wickets: 6,
        overs: "20.0",
        batting: [
          { player: "A", playerId: "p-a", runs: 70, balls: 45, strikeRate: "155.56", fours: 6, sixes: 3, dismissal: null },
          { player: "Missing", playerId: null, runs: null as unknown as number, balls: null, strikeRate: null, fours: null, sixes: null, dismissal: null },
          { player: "B", playerId: null, runs: 40, balls: 30, strikeRate: "133.33", fours: 2, sixes: 1, dismissal: "bowled" },
        ],
        bowling: [
          { player: "C", playerId: "p-c", overs: "4.0", maidens: 0, runs: 30, wickets: 3, economy: "7.50", wides: 1, noBalls: 0 },
          { player: "D", playerId: null, overs: "4.0", maidens: 1, runs: 20, wickets: 1, economy: "5.00", wides: 0, noBalls: 0 },
        ],
      }),
      makeInnings({
        inningsNumber: 2,
        teamName: "Australia",
        runs: null as unknown as number,
        wickets: null,
        overs: "0.0",
        batting: [],
        bowling: [],
      }),
    ];

    const totals = getInningsTotalBars(innings);
    expect(totals).toEqual([
      { label: "India", value: 180, detail: "180/6 · 20.0 ov", inningsIndex: 0 },
    ]);
    expect(getBattingRunBars(innings, 1)).toEqual([
      { name: "A", playerId: "p-a", value: 70, team: "India" },
    ]);
    expect(getBowlingWicketBars(innings, 5)).toEqual([
      { name: "C", playerId: "p-c", value: 3, team: "India" },
      { name: "D", playerId: null, value: 1, team: "India" },
    ]);
    expect(getInningsTotalBars([])).toEqual([]);
  });

  it("formats player coverage labels, items and notes without claiming unsupplied scopes", () => {
    const career: CricketPlayerCoverage = {
      statsScope: "CAREER",
      providerStatsAvailable: true,
      careerBattingAvailable: true,
      careerBowlingAvailable: false,
      seasonBreakdownAvailable: false,
      tournamentBreakdownAvailable: false,
      earthpulseMatchHistoryOnly: false,
    };
    expect(getPlayerCoverageScopeLabel(career)).toBe("Career statistics coverage");
    expect(getPlayerCoverageItems(career)).toEqual([
      { key: "careerBatting", label: "Career batting", available: true },
      { key: "careerBowling", label: "Career bowling", available: false },
      { key: "season", label: "Season breakdown", available: false },
      { key: "tournament", label: "Tournament breakdown", available: false },
    ]);
    expect(getPlayerCoverageNote(career)).toContain("only the statistics supplied");

    const historyOnly: CricketPlayerCoverage = {
      ...career,
      providerStatsAvailable: false,
      careerBattingAvailable: false,
      earthpulseMatchHistoryOnly: true,
    };
    expect(getPlayerCoverageNote(historyOnly)).toContain("No provider career");
    expect(getPlayerCoverageScopeLabel(historyOnly)).toBe("Career statistics coverage");
    expect(getPlayerCoverageScopeLabel(null)).toBe("Statistics coverage not supplied");
    expect(getPlayerCoverageItems(null)).toEqual([]);
    expect(getPlayerCoverageNote(null)).toContain("Coverage metadata was not supplied");
  });
});

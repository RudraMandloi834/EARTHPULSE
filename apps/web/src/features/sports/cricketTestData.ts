import type {
  CricketCompetition,
  CricketDataStatus,
  CricketEventPayload,
  CricketFilterState,
  CricketInnings,
  CricketMatch,
  CricketResponse,
  CricketScore,
  CricketScorecard,
  CricketSeries,
} from "./cricketTypes";
import { EMPTY_CRICKET_FILTERS } from "./cricketUtils";

/** Clearly marked test-only fixtures. Never imported by production code. */

export const OK_STATUS: CricketDataStatus = {
  degraded: false,
  stale: false,
  unavailableProviders: [],
  fetchedAt: "2026-12-14T10:00:00Z",
};

export function makeScore(overrides: Partial<CricketScore> = {}): CricketScore {
  return {
    overs: "12.3",
    total: 210,
    wickets: 4,
    result: null,
    homeScore: 210,
    awayScore: 120,
    ...overrides,
  };
}

export function makeMatch(overrides: Partial<CricketMatch> = {}): CricketMatch {
  return {
    id: "match-1",
    headline: "India vs Australia",
    teams: [
      { name: "India", shortName: "IND", color: "#3B82F6" },
      { name: "Australia", shortName: "AUS", color: "#38BDF8" },
    ],
    format: "T20",
    series: "ICC T20 World Cup 2026",
    venue: "Eden Gardens, Kolkata",
    scheduledAt: "2026-12-14T13:30:00Z",
    status: "LIVE",
    score: makeScore(),
    innings: [],
    scorecardAvailable: false,
    primaryProvider: "BIGBALLS",
    matchPhase: null,
    ...overrides,
  };
}

export function makeEnvelope<T>(data: T, status: Partial<CricketDataStatus> = {}): CricketResponse<T> {
  return { data, dataStatus: { ...OK_STATUS, ...status } };
}

export function makeInnings(overrides: Partial<CricketInnings> = {}): CricketInnings {
  return {
    teamName: "IND",
    overs: "12.3",
    runs: 210,
    wickets: 4,
    batting: [
      {
        player: "S. Iyer",
        runs: 78,
        balls: 52,
        strikeRate: "150.00",
        fours: 6,
        sixes: 3,
        dismissal: "caught · J. Hazlewood",
      },
    ],
    bowling: [
      {
        player: "J. Hazlewood",
        overs: "6.1",
        maidens: 1,
        runs: 62,
        wickets: 2,
        economy: "10.05",
        wides: 2,
        noBalls: 0,
      },
    ],
    ...overrides,
  };
}

export function makeScorecard(overrides: Partial<CricketScorecard> = {}): CricketScorecard {
  return {
    matchId: "match-1",
    availability: "AVAILABLE",
    innings: [makeInnings()],
    ...overrides,
  };
}

export function makeSeries(overrides: Partial<CricketSeries> = {}): CricketSeries {
  return {
    id: "series-1",
    name: "ICC T20 World Cup 2026",
    format: "T20",
    season: 2026,
    matchCount: 12,
    status: "ACTIVE",
    ...overrides,
  };
}

export function makeCompetition(overrides: Partial<CricketCompetition> = {}): CricketCompetition {
  return {
    id: "series-1",
    name: "ICC T20 World Cup 2026",
    format: "T20",
    season: 2026,
    matchCount: 12,
    liveCount: 1,
    upcomingCount: 6,
    completedCount: 5,
    ...overrides,
  };
}

export function makeFilters(overrides: Partial<CricketFilterState> = {}): CricketFilterState {
  return { ...EMPTY_CRICKET_FILTERS, ...overrides };
}

export function makeEventPayload(
  overrides: Partial<CricketEventPayload> = {}
): CricketEventPayload {
  return {
    matchId: "match-1",
    headline: "India vs Australia",
    format: "T20",
    series: "ICC T20 World Cup 2026",
    venue: "Eden Gardens, Kolkata",
    scheduledAt: "2026-12-14T13:30:00Z",
    status: "LIVE",
    score: makeScore(),
    scorecardAvailable: false,
    liveState: null,
    providerRecordedAt: "2026-12-14T09:59:30Z",
    fetchedAt: "2026-12-14T10:00:00Z",
    matchPhase: null,
    ...overrides,
  };
}

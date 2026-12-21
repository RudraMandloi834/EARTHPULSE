/**
 * Earthpulse Cricket — frontend contracts.
 *
 * These types mirror the normalized Spring Boot cricket API
 * (`services/api/src/main/java/com/earthpulse/api/cricket/model`). No values are
 * synthesized on the client: every field is optional/nullable wherever the
 * backend can legitimately return an unavailable provider value.
 */

export type CricketTabId = "overview" | "live" | "upcoming" | "results" | "series";
export type UpcomingTimeBucket = "all" | "today" | "tomorrow" | "next7" | "later";
export type ScorecardAvailabilityKind =
  | "FULL"
  | "SUMMARY_ONLY"
  | "UNSUPPORTED_PROVIDER"
  | "TEMPORARILY_UNAVAILABLE"
  | "UPDATING";

export type CricketMatchStatus =
  | "LIVE"
  | "SCHEDULED"
  | "COMPLETED"
  | "INNINGS_BREAK"
  | "DELAYED"
  | "INTERRUPTED"
  | "STUMPS"
  | "ABANDONED"
  | "CANCELLED"
  | "POSTPONED"
  | "NO_RESULT"
  | "UNKNOWN";

export type CricketMatchFormat =
  | "Test"
  | "ODI"
  | "T20"
  | "T20I"
  | "First-Class"
  | "List A"
  | "T10"
  | "The Hundred"
  | "Domestic T20"
  | "Unknown";

/** Backend-observed phase. Null means no phase has been observed. */
export type CricketMatchPhase =
  | "NOT_STARTED"
  | "LIVE"
  | "INNINGS_BREAK"
  | "RAIN_DELAY"
  | "TEA"
  | "LUNCH"
  | "STUMPS"
  | "COMPLETED"
  | null;

export type CricketAvailability =
  | "AVAILABLE"
  | "NOT_STARTED"
  | "PENDING"
  | "UNAVAILABLE_ON_PROVIDER"
  | "FAILED"
  | "UNAVAILABLE";

export type CricketProviderId = "BIGBALLS" | "HIGHLIGHTLY";

export type CricketSeriesStatus = "ACTIVE" | "FINISHED";

export interface CricketTab {
  id: CricketTabId;
  label: string;
}

export type CricketDataFreshness = "FRESH" | "CACHED" | "STALE" | "UNAVAILABLE";
export type CricketStatusFreshness = "FRESH" | "STALE" | "UNVERIFIED";

export type UnifiedCricketState =
  | "AVAILABLE"
  | "LIVE"
  | "STALE"
  | "PARTIAL"
  | "PENDING"
  | "UNAVAILABLE"
  | "ERROR";

export type CricketFreshnessDomain =
  | "live"
  | "match"
  | "scorecard"
  | "schedule"
  | "results"
  | "series"
  | "player";

export type CricketFreshnessTier =
  | "fresh"
  | "recent"
  | "delayed"
  | "stale"
  | "updating"
  | "unavailable";

export interface CricketPagination {
  page: number;
  limit: number;
  totalItems: number;
  totalPages: number;
  hasNext: boolean;
  hasPrevious: boolean;
}

export type CricketIndiaCategory =
  | "NATIONAL_TEAMS"
  | "MENS_INTERNATIONAL"
  | "WOMENS_INTERNATIONAL"
  | "U19_INDIA_A"
  | "YOUTH_U19"
  | "INDIA_A"
  | "DOMESTIC_INDIA"
  | "FRANCHISE_INDIA";

export interface CricketAppliedFilters {
  status?: CricketMatchStatus | null;
  format?: CricketMatchFormat | null;
  from?: string | null;
  to?: string | null;
  timezone?: string | null;
  series?: string | null;
  team?: string | null;
  query?: string | null;
  category?: string | null;
  indiaOnly?: boolean | null;
  indiaCategory?: string | null;
  scope?: string | null;
  page?: number | null;
}

/** Persisted data-quality envelope returned with every cricket response. */
export interface CricketDataStatus {
  degraded: boolean;
  stale: boolean;
  unavailableProviders: string[];
  fetchedAt: string | null;
  dataFreshness?: CricketDataFreshness;
  lastUpdatedAt?: string | null;
  providers?: string[];
  availability?: string | null;
}

export interface CricketResponse<T> {
  data: T;
  dataStatus: CricketDataStatus;
  pagination?: CricketPagination | null;
  filters?: CricketAppliedFilters | null;
}

export interface CricketTeam {
  name: string;
  shortName: string;
  color: string | null;
  logoUrl?: string | null;
}

export interface CricketScore {
  overs: string | null;
  total: number | null;
  wickets: number | null;
  result: string | null;
  homeScore: number | null;
  awayScore: number | null;
}

export interface CricketBattingEntry {
  player: string;
  runs: number | null;
  balls: number | null;
  strikeRate: string | null;
  fours: number | null;
  sixes: number | null;
  dismissal: string | null;
  playerId?: string | null;
}

export interface CricketBowlingEntry {
  player: string;
  overs: string | null;
  maidens: number | null;
  runs: number | null;
  wickets: number | null;
  economy: string | null;
  wides: number | null;
  noBalls: number | null;
  playerId?: string | null;
}

export interface CricketExtras {
  total: number | null;
  byes: number | null;
  legByes: number | null;
  wides: number | null;
  noBalls: number | null;
  penalty: number | null;
}

export interface CricketFallOfWicket {
  wicketNumber: number | null;
  player: string | null;
  score: number | null;
  overs: string | null;
}

export interface CricketPartnership {
  wicketNumber: number | null;
  batterOne: string | null;
  batterTwo: string | null;
  runs: number | null;
  balls: number | null;
}

export interface CricketInnings {
  teamName: string;
  overs: string | null;
  runs: number | null;
  wickets: number | null;
  batting: CricketBattingEntry[];
  bowling: CricketBowlingEntry[];
  extras?: CricketExtras | null;
  fallOfWickets?: CricketFallOfWicket[] | null;
  partnerships?: CricketPartnership[] | null;
  inningsNumber?: number | null;
}

export interface CricketLinescore {
  home: number[] | null;
  away: number[] | null;
}

export interface CricketMatch {
  id: string;
  headline: string;
  teams: CricketTeam[];
  format: CricketMatchFormat | null;
  series: string | null;
  venue: string | null;
  scheduledAt: string | null;
  status: CricketMatchStatus;
  score: CricketScore | null;
  innings: CricketInnings[];
  scorecardAvailable: boolean;
  primaryProvider: CricketProviderId | null;
  matchPhase: CricketMatchPhase;
  category?: string | null;
  scope?: string | null;
  indiaMatch?: boolean | null;
  indiaCategory?: CricketIndiaCategory | string | null;
  overdue?: boolean | null;
  round?: string | null;
  linescore?: CricketLinescore | null;
  /**
   * Provider status provenance. Active statuses are only trusted when the
   * backend observed them recently; stale/unverified active rows are returned
   * as UNKNOWN with STALE/UNVERIFIED verification.
   */
  statusObservedAt?: string | null;
  statusProvider?: CricketProviderId | null;
  statusVerification?: "CONFIRMED" | "STALE" | "UNVERIFIED" | null;
  /** Optional provider-observed actual start (UTC); never copied from scheduledAt. */
  actualStartAt?: string | null;
  /** Platform display timezone for this match (defaults to Asia/Kolkata / IST). */
  displayTimezone?: string | null;
  displayTimezoneLabel?: string | null;
  /** Validated IANA venue timezone supplied by a provider; null when unknown. */
  venueTimezone?: string | null;
  /** Internal freshness classification for the match observation. */
  freshness?: CricketStatusFreshness | null;
}

/**
 * Backend-authoritative lifecycle for the single featured fixture
 * (`GET /api/v1/cricket/matches/featured`). Mirrors
 * `com.earthpulse.api.cricket.model.FeaturedLifecycle`.
 */
export type CricketFeaturedLifecycle =
  | "LIVE_NOW"
  | "STARTING_SOON"
  | "UPCOMING"
  | "AWAITING_CONFIRMATION";

/** Canonical team identity attached to the featured fixture. `logoUrl` is never populated. */
export interface CricketFeaturedTeamRef {
  id: string | null;
  name: string;
  shortName?: string | null;
  color?: string | null;
  logoUrl?: string | null;
}

/** Transparent editorial ranking attached to the featured fixture. */
export interface CricketFeaturedRanking {
  tier: string;
  tierWeight: number;
  timingBonus: number;
  score: number;
  explanation: string;
}

/**
 * Featured fixture payload. Mirrors
 * `com.earthpulse.api.cricket.model.FeaturedMatch`.
 *
 * `scheduledAtUtc` is the canonical countdown source of truth (offset zero);
 * `displayTimezone` carries the platform display zone (Asia/Kolkata / IST).
 */
export interface CricketFeaturedMatch {
  matchId: string;
  homeTeam: CricketFeaturedTeamRef;
  awayTeam: CricketFeaturedTeamRef;
  format: CricketMatchFormat | null;
  seriesName: string | null;
  seriesId: string | null;
  seriesSeason: number | null;
  venue: string | null;
  scheduledAtUtc: string;
  displayTimezone: string;
  displayTimezoneLabel: string;
  matchStatus: CricketMatchStatus;
  matchPhase: CricketMatchPhase;
  lifecycleState: CricketFeaturedLifecycle;
  ranking: CricketFeaturedRanking;
}

/** Latest persisted per-innings live state. Provider and Earthpulse times stay separate. */
export interface CricketScoreState {
  inningsId: string;
  runs: number | null;
  wickets: number | null;
  overs: string | null;
  runRate: string | null;
  target: number | null;
  requiredRunRate: string | null;
  matchStatus: CricketMatchStatus;
  provider: CricketProviderId | null;
  providerRecordedAt: string | null;
  earthpulseFetchedAt: string | null;
  earthpulseUpdatedAt: string | null;
  dataAvailability: CricketAvailability;
  battingTeam?: string | null;
  dlsTarget?: number | null;
  resultMethod?: string | null;
  inningsNumber?: number | null;
  matchPhase?: CricketMatchPhase | string | null;
}

export interface CricketMatchDetail {
  match: CricketMatch;
  liveState: CricketScoreState[];
}

export interface CricketScorecard {
  matchId: string;
  availability: CricketAvailability;
  innings: CricketInnings[];
}

export interface CricketSeries {
  id: string;
  name: string;
  format: CricketMatchFormat | null;
  season: number | null;
  matchCount: number;
  status: CricketSeriesStatus;
}

/** Competition discovery record derived from persisted matches. */
export interface CricketCompetition {
  id: string;
  name: string;
  format: CricketMatchFormat | null;
  season: number | null;
  matchCount: number;
  liveCount: number;
  upcomingCount: number;
  completedCount: number;
}

export interface TeamStanding {
  teamName: string;
  played: number;
  won: number;
  lost: number;
  tied: number;
  points: number;
  netRunRate: string | null;
}

export interface CricketStanding {
  leagueId: string;
  season: number | null;
  standings: TeamStanding[];
}

export interface PlayerStat {
  displayName: string;
  value: unknown;
}

export interface PlayerSummary {
  year: number | null;
  statistics: PlayerStat[];
}

/**
 * Career statistics for one cricket format.
 *
 * Mirrors `com.earthpulse.api.cricket.model.PlayerFormatSummary`. Highlightly
 * publishes Tests / ODIs / T20Is year by year and never publishes one merged
 * career total, so each discipline stays a separate list. An empty list means
 * "the provider supplied nothing for this discipline" — never a zero.
 */
export interface PlayerFormatSummary {
  format: string;
  batting: PlayerSummary[];
  bowling: PlayerSummary[];
  fielding: PlayerSummary[];
}

/** Batting figures of one player in one match. Missing values stay null. */
export interface PlayerBattingPerformance {
  runs: number | null;
  balls: number | null;
  fours: number | null;
  sixes: number | null;
  strikeRate: number | null;
  dismissal: string | null;
}

/** Bowling figures of one player in one match. Missing values stay null. */
export interface PlayerBowlingPerformance {
  overs: string | null;
  maidens: number | null;
  wickets: number | null;
  concededRuns: number | null;
  economy: number | null;
}

/**
 * Match-specific figures of one player.
 *
 * Highlightly publishes batting and bowling cards per innings but only team
 * fielding totals, so there is no per-player fielding block: the fielding
 * component is absent rather than shown as zero.
 */
export interface PlayerMatchPerformance {
  matchId: string | null;
  team: string | null;
  playerName: string | null;
  batting: PlayerBattingPerformance | null;
  bowling: PlayerBowlingPerformance | null;
  source: string | null;
}

/**
 * One player inside a squad panel.
 *
 * `imageUrl` is always null: neither Big Balls nor Highlightly publishes player
 * photographs, so the UI renders a neutral monogram instead of a fabricated
 * portrait.
 */
export interface CricketSquadPlayer {
  name: string;
  playerId: string | null;
  providerPlayerId: string | null;
  roles: string[];
  battingStyles: string[];
  bowlingStyles: string[];
  captain: boolean | null;
  wicketkeeper: boolean | null;
  imageUrl: string | null;
  confirmedXi: boolean;
}

/** One team panel inside a squad response. */
export interface CricketSquadTeam {
  name: string | null;
  abbreviation: string | null;
  logo: string | null;
  teamId: string | null;
  players: CricketSquadPlayer[];
  lineupStatus: string | null;
}

/**
 * Squads for one cricket match.
 *
 * `source` states exactly what the provider supplied:
 * `MATCH_SQUAD` (provider match squad), `TEAM_ROSTER` (general team list),
 * `SCORECARD_PARTICIPANTS` or `NONE`. `confirmedPlayingXi` is only true when
 * the provider itself marks a playing XI — Highlightly does not, so it stays
 * false and the UI never labels a squad list as a confirmed XI.
 */
export interface CricketSquad {
  teams: CricketSquadTeam[];
  provider: string | null;
  source: string | null;
  availability: string | null;
  confirmedPlayingXi: boolean;
  note: string | null;
  updatedAt: string | null;
  /** Provider match cards, keyed by the lower-cased player name. */
  playerPerformances?: Record<string, PlayerMatchPerformance> | null;
}

export type CricketPlayerCoverageScope = "CAREER" | "SEASON" | "TOURNAMENT" | "NONE";

/** Honest description of the statistics coverage actually supplied by the backend. */
export interface CricketPlayerCoverage {
  statsScope: CricketPlayerCoverageScope;
  providerStatsAvailable: boolean;
  careerBattingAvailable: boolean;
  careerBowlingAvailable: boolean;
  seasonBreakdownAvailable: boolean;
  tournamentBreakdownAvailable: boolean;
  earthpulseMatchHistoryOnly: boolean;
  updatedAt?: string | null;
}

export interface CricketPlayer {
  id: string;
  name: string;
  team: string | null;
  profile: Record<string, unknown> | null;
  summary: PlayerSummary[];
  provider?: CricketProviderId | null;
  coverage?: CricketPlayerCoverage | null;
  /** Per-format, per-year career breakdown (Highlightly). */
  formats?: PlayerFormatSummary[] | null;
  /** Match-specific figures; only present when a match was requested. */
  matchPerformance?: PlayerMatchPerformance | null;
}

/** SSE material-change names emitted by Phase 4 (`CricketChangeType.wireName()`). */
export type CricketChangeType =
  | "match.created"
  | "match.started"
  | "match.updated"
  | "score.updated"
  | "scorecard.updated";

/**
 * Compact SSE payload. It intentionally omits full scorecards and ball-by-ball
 * history, matching the Phase 4 backend contract.
 */
export interface CricketEventPayload {
  matchId: string;
  headline: string;
  format: CricketMatchFormat | null;
  series: string | null;
  venue: string | null;
  scheduledAt: string | null;
  status: CricketMatchStatus;
  score: CricketScore | null;
  scorecardAvailable: boolean;
  liveState: CricketScoreState | null;
  providerRecordedAt: string | null;
  fetchedAt: string | null;
  matchPhase: CricketMatchPhase;
}

/** Additive server-side discovery query. */
export interface CricketMatchQuery {
  status?: CricketMatchStatus | CricketMatchStatus[];
  limit?: number;
  page?: number;
  format?: CricketMatchFormat | CricketMatchFormat[];
  from?: string;
  to?: string;
  tz?: string;
  series?: string;
  team?: string;
  category?: string;
  indiaOnly?: boolean;
  indiaCategory?: string;
  scope?: string;
  q?: string;
  excludeOverdue?: boolean;
  overdueOnly?: boolean;
}

/** UI filter state. Unsupported dimensions are intentionally absent. */
export interface CricketFilterState {
  format: CricketMatchFormat | "";
  from: string;
  to: string;
  series: string;
  venue: string;
  query: string;
  indiaOnly: boolean;
  indiaCategory?: CricketIndiaCategory | "";
  statusFilter?: CricketMatchStatus | "";
  scope?: string;
  category?: string;
}

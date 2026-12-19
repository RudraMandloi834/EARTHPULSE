import type {
  CricketDataStatus,
  CricketFeaturedLifecycle,
  CricketFeaturedMatch,
  CricketMatch,
  CricketMatchStatus,
} from "./cricketTypes";
import {
  getMatchTitle,
  isIndiaMatch,
  isOverdueScheduledMatch,
  resolveMatchStatus,
} from "./cricketUtils";

export interface CountdownParts {
  totalSeconds: number;
  days: number;
  hours: number;
  minutes: number;
  seconds: number;
  reachedZero: boolean;
}

export interface CountdownScheduleDisplay {
  localLabel: string;
  istLabel: string;
  sameZoneAsIst: boolean;
}

export type FeaturedPriorityTier = 1 | 2 | 3 | 4 | 5 | 6;

const MAJOR_TOURNAMENT_PATTERN =
  /\b(world\s*cup|t20\s*world\s*cup|champions\s*trophy|asia\s*cup|world\s*test\s*championship|wtc|icc|ashes|tri-?nation|tri-?series|quadrangular|championship)\b/i;

const KNOCKOUT_PATTERN =
  /\b(?:grand\s+)?finals?\b|\bsemi-?finals?\b|\bquarter-?finals?\b|\beliminator\b|\bplay-?offs?\b/i;

const YOUTH_OR_A_PATTERN = /\b(?:u-?19|under-?19s?|india\s+a|lions)\b/i;
const WOMEN_PATTERN = /\bwomen(?:'?s)?\b/i;

/**
 * Parses a canonical UTC ISO timestamp string to epoch milliseconds.
 * Rejects empty strings, malformed dates, and non-finite timestamps.
 */
export function parseScheduledTimestampMs(iso: string | null | undefined): number | null {
  if (typeof iso !== "string") return null;
  const trimmed = iso.trim();
  if (!trimmed) return null;
  const ms = Date.parse(trimmed);
  return Number.isFinite(ms) ? ms : null;
}

function isWomenMatch(match: CricketMatch): boolean {
  const category = (match.category ?? "").toUpperCase();
  const indiaCategory = (match.indiaCategory ?? "").toUpperCase();
  if (category === "WOMENS" || indiaCategory === "WOMENS_INTERNATIONAL") {
    return true;
  }
  const text = `${match.series ?? ""} ${match.headline ?? ""}`;
  return WOMEN_PATTERN.test(text);
}

function isYouthOrSecondStringMatch(match: CricketMatch): boolean {
  const category = (match.category ?? "").toUpperCase();
  const indiaCategory = (match.indiaCategory ?? "").toUpperCase();
  if (category === "YOUTH" || indiaCategory === "YOUTH_U19" || indiaCategory === "INDIA_A") {
    return true;
  }
  const text = `${match.series ?? ""} ${match.headline ?? ""}`;
  return YOUTH_OR_A_PATTERN.test(text);
}

function isInternationalMatch(match: CricketMatch): boolean {
  const scope = (match.scope ?? "").toUpperCase();
  const indiaCategory = (match.indiaCategory ?? "").toUpperCase();
  if (scope === "DOMESTIC" || scope === "FRANCHISE") {
    return false;
  }
  if (
    scope === "INTERNATIONAL" ||
    indiaCategory === "MENS_INTERNATIONAL" ||
    indiaCategory === "WOMENS_INTERNATIONAL"
  ) {
    return true;
  }
  return match.format === "Test" || match.format === "ODI" || match.format === "T20I";
}

/**
 * Deterministic priority ranking for upcoming featured matches using only
 * verified match attributes (never invented popularity or demand scores):
 *   1. India international matches
 *   2. Major international tournaments
 *   3. Verified finals and knockout matches
 *   4. Women's international matches
 *   5. U19 and other international matches
 *   6. Other verified upcoming fixtures
 */
export function getFeaturedUpcomingTier(match: CricketMatch): FeaturedPriorityTier {
  const india = isIndiaMatch(match);
  const international = isInternationalMatch(match);
  const women = isWomenMatch(match);
  const youthOrA = isYouthOrSecondStringMatch(match);
  const text = `${match.series ?? ""} ${match.headline ?? ""}`;

  if (india && international && !youthOrA) {
    return 1;
  }
  if (international && !women && !youthOrA && MAJOR_TOURNAMENT_PATTERN.test(text)) {
    return 2;
  }
  if (KNOCKOUT_PATTERN.test(text)) {
    return 3;
  }
  if (women && international && !youthOrA) {
    return 4;
  }
  if (international || youthOrA) {
    return 5;
  }
  return 6;
}

export function isValidUpcomingFeaturedCandidate(
  match: CricketMatch,
  nowMs: number = Date.now()
): boolean {
  if (resolveMatchStatus(match) !== "SCHEDULED") return false;
  if (match.overdue === true || isOverdueScheduledMatch(match, nowMs)) return false;
  const scheduledMs = parseScheduledTimestampMs(match.scheduledAt);
  if (scheduledMs === null || scheduledMs <= nowMs) return false;
  return getMatchTitle(match).trim().length > 0;
}

/**
 * Selects one upcoming match using verified tier priority and chronological
 * proximity as tie-breaker. Excludes completed, cancelled, abandoned, postponed,
 * live, overdue, and invalid/missing timestamp entries.
 */
export function selectFeaturedUpcomingMatch(
  matches: CricketMatch[],
  nowMs: number = Date.now()
): CricketMatch | null {
  const candidates = (Array.isArray(matches) ? matches : [])
    .filter((match) => isValidUpcomingFeaturedCandidate(match, nowMs))
    .map((match) => ({
      match,
      tier: getFeaturedUpcomingTier(match),
      scheduledMs: parseScheduledTimestampMs(match.scheduledAt) as number,
    }));

  if (candidates.length === 0) return null;

  candidates.sort((a, b) => {
    if (a.tier !== b.tier) return a.tier - b.tier;
    if (a.scheduledMs !== b.scheduledMs) return a.scheduledMs - b.scheduledMs;
    return a.match.id.localeCompare(b.match.id);
  });

  return candidates[0]!.match;
}

/**
 * Computes remaining days, hours, minutes, seconds from canonical UTC start
 * timestamp and current epoch time. Reached-zero state is explicit and never
 * implies a LIVE match transition on its own.
 */
export function computeCountdownParts(
  scheduledAtIso: string | null | undefined,
  nowMs: number = Date.now()
): CountdownParts | null {
  const targetMs = parseScheduledTimestampMs(scheduledAtIso);
  if (targetMs === null || !Number.isFinite(nowMs)) return null;

  const diffMs = targetMs - nowMs;
  if (diffMs <= 0) {
    return {
      totalSeconds: 0,
      days: 0,
      hours: 0,
      minutes: 0,
      seconds: 0,
      reachedZero: true,
    };
  }

  const totalSeconds = diffMs < 1000 ? 1 : Math.floor(diffMs / 1000);
  const days = Math.floor(totalSeconds / 86_400);
  const hours = Math.floor((totalSeconds % 86_400) / 3_600);
  const minutes = Math.floor((totalSeconds % 3_600) / 60);
  const seconds = totalSeconds % 60;

  return {
    totalSeconds,
    days,
    hours,
    minutes,
    seconds,
    reachedZero: false,
  };
}

function formatZonedTimestamp(date: Date, timeZone?: string, forceIstLabel = false): string {
  try {
    const formatter = new Intl.DateTimeFormat("en-IN", {
      weekday: "short",
      day: "2-digit",
      month: "short",
      hour: "2-digit",
      minute: "2-digit",
      hour12: false,
      ...(timeZone ? { timeZone } : {}),
      timeZoneName: "short",
    });
    const formatted = formatter.format(date);
    if (forceIstLabel) {
      return formatted.replace(/GMT\+5:30|UTC\+5:30/g, "IST");
    }
    return formatted;
  } catch {
    return date.toISOString();
  }
}

/**
 * Formats canonical UTC kickoff timestamp into user's local timezone and IST
 * (`Asia/Kolkata`). Avoids repeating duplicate timezone strings when the user's
 * local timezone is already IST.
 */
export function formatCountdownSchedule(
  scheduledAtIso: string | null | undefined,
  localTimeZone?: string
): CountdownScheduleDisplay | null {
  const targetMs = parseScheduledTimestampMs(scheduledAtIso);
  if (targetMs === null) return null;

  const date = new Date(targetMs);
  let resolvedLocalZone = localTimeZone;
  if (!resolvedLocalZone) {
    try {
      resolvedLocalZone = Intl.DateTimeFormat().resolvedOptions().timeZone;
    } catch {
      resolvedLocalZone = undefined;
    }
  }

  const sameZoneAsIst =
    resolvedLocalZone === "Asia/Kolkata" || resolvedLocalZone === "Asia/Calcutta";
  const istLabel = formatZonedTimestamp(date, "Asia/Kolkata", true);
  const localLabel = sameZoneAsIst
    ? istLabel
    : formatZonedTimestamp(date, resolvedLocalZone, false);

  return {
    localLabel,
    istLabel,
    sameZoneAsIst,
  };
}

// ---------------------------------------------------------------------------
// Phase 3 — featured endpoint (`/api/v1/cricket/matches/featured`) helpers
// ---------------------------------------------------------------------------

const FEATURED_LIFECYCLES: ReadonlySet<string> = new Set<CricketFeaturedLifecycle>([
  "LIVE_NOW",
  "STARTING_SOON",
  "UPCOMING",
  "AWAITING_CONFIRMATION",
]);

const TERMINAL_MATCH_STATUSES: ReadonlySet<CricketMatchStatus> = new Set<CricketMatchStatus>([
  "COMPLETED",
  "ABANDONED",
  "CANCELLED",
  "POSTPONED",
  "NO_RESULT",
]);

function isRecordValue(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function hasTeamIdentity(value: unknown): boolean {
  return isRecordValue(value) && typeof value.name === "string" && value.name.trim().length > 0;
}

/**
 * Structural validation for the featured payload.
 *
 * Returns false for anything that cannot be rendered honestly: missing match
 * identity, missing/invalid UTC start instant, unknown lifecycle, or absent
 * ranking explanation. Invalid payloads are never partially displayed.
 */
export function isValidFeaturedPayload(value: unknown): value is CricketFeaturedMatch {
  if (!isRecordValue(value)) return false;
  if (typeof value.matchId !== "string" || value.matchId.trim().length === 0) return false;
  if (!hasTeamIdentity(value.homeTeam) || !hasTeamIdentity(value.awayTeam)) return false;
  if (typeof value.lifecycleState !== "string" || !FEATURED_LIFECYCLES.has(value.lifecycleState)) {
    return false;
  }
  if (typeof value.matchStatus !== "string") return false;
  if (typeof value.scheduledAtUtc !== "string") return false;
  if (parseScheduledTimestampMs(value.scheduledAtUtc) === null) return false;
  if (!isRecordValue(value.ranking)) return false;
  if (typeof value.ranking.tier !== "string" || value.ranking.tier.trim().length === 0) return false;
  if (
    typeof value.ranking.explanation !== "string" ||
    value.ranking.explanation.trim().length === 0
  ) {
    return false;
  }
  return true;
}

/** Completed, abandoned, cancelled, postponed and no-result fixtures are never featured as upcoming. */
export function isTerminalFeaturedStatus(status: CricketMatchStatus | string | null | undefined): boolean {
  return typeof status === "string" && TERMINAL_MATCH_STATUSES.has(status as CricketMatchStatus);
}

export type FeaturedPresentationMode = "live" | "countdown" | "awaiting" | null;

export interface FeaturedViewState {
  kind: "match" | "empty" | "unavailable";
  /** True when the payload or envelope is explicitly stale. */
  stale: boolean;
  /** True when the backend reports degraded provider coverage. */
  degraded: boolean;
  /** Backend-authoritative presentation mode for a renderable fixture. */
  mode: FeaturedPresentationMode;
  /** True when the payload describes a terminal fixture (defensively hidden). */
  terminal: boolean;
}

/**
 * Resolves the featured card's presentation state from the envelope + payload.
 *
 * The backend is the lifecycle authority: `LIVE_NOW`, `STARTING_SOON`,
 * `UPCOMING` and `AWAITING_CONFIRMATION` map directly. A countdown that reaches
 * zero is presented as awaiting confirmation and never flips to live on its own.
 * Terminal fixtures, invalid timestamps and malformed payloads degrade to the
 * empty state instead of rendering a misleading upcoming fixture.
 */
export function resolveFeaturedViewState(input: {
  payload: CricketFeaturedMatch | null | undefined;
  dataStatus: CricketDataStatus | null | undefined;
  failure?: boolean;
  nowMs?: number;
}): FeaturedViewState {
  const dataStatus = input.dataStatus ?? null;
  const stale = Boolean(
    dataStatus?.stale || dataStatus?.dataFreshness === "STALE"
  );
  const degraded = Boolean(dataStatus?.degraded);
  const failure = input.failure === true;

  if (input.payload) {
    if (!isValidFeaturedPayload(input.payload)) {
      return { kind: "empty", stale, degraded, mode: null, terminal: false };
    }
    if (isTerminalFeaturedStatus(input.payload.matchStatus)) {
      return { kind: "empty", stale, degraded, mode: null, terminal: true };
    }
    if (input.payload.lifecycleState === "LIVE_NOW") {
      return { kind: "match", stale, degraded, mode: "live", terminal: false };
    }
    if (input.payload.lifecycleState === "AWAITING_CONFIRMATION") {
      return { kind: "match", stale, degraded, mode: "awaiting", terminal: false };
    }
    const countdown = computeCountdownParts(input.payload.scheduledAtUtc, input.nowMs ?? Date.now());
    if (!countdown) {
      return { kind: "empty", stale, degraded, mode: null, terminal: false };
    }
    return {
      kind: "match",
      stale,
      degraded,
      mode: countdown.reachedZero ? "awaiting" : "countdown",
      terminal: false,
    };
  }

  const availability = dataStatus?.availability ?? null;
  if (failure || availability === "UNAVAILABLE" || dataStatus?.dataFreshness === "UNAVAILABLE") {
    return { kind: "unavailable", stale, degraded, mode: null, terminal: false };
  }
  return { kind: "empty", stale, degraded, mode: null, terminal: false };
}

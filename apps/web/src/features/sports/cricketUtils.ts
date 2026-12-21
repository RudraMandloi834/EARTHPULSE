import type {
  CricketBattingEntry,
  CricketBowlingEntry,
  CricketDataFreshness,
  CricketDataStatus,
  CricketFilterState,
  CricketFreshnessDomain,
  CricketFreshnessTier,
  CricketInnings,
  CricketMatch,
  CricketMatchFormat,
  CricketMatchStatus,
  CricketPlayerCoverage,
  CricketProviderId,
  CricketScore,
  CricketScoreState,
  CricketScorecard,
  CricketStanding,
  CricketTabId,
  CricketTeam,
  ScorecardAvailabilityKind,
  UnifiedCricketState,
  UpcomingTimeBucket,
} from "./cricketTypes";
import type { CricketQuickCategoryId } from "./cricketConstants";

/**
 * Pure Cricket Centre selectors and formatters. Everything here works on real
 * backend records; nothing fabricates a match, score, team or result.
 */

export const EMPTY_CRICKET_FILTERS: CricketFilterState = {
  format: "",
  from: "",
  to: "",
  series: "",
  venue: "",
  query: "",
  indiaOnly: false,
};

/**
 * Resolves the effective match status. A match that still carries a stale
 * LIVE status but has a provider result text such as
 * "Sri Lanka U19 won by 89 runs" is completed: a completed result must never
 * display a LIVE badge. Nothing is inferred from scores or innings alone.
 */
const TERMINAL_RESULT_PATTERN =
  /\b(won|lost|defeated) by\b|\b(match drawn|test drawn|drawn|match tied|tied|match over|match ended|no result|abandoned|washed out|cancelled|canceled|postponed)\b/i;

export function isActiveCricketStatus(status: CricketMatchStatus): boolean {
  return (
    status === "LIVE" ||
    status === "INNINGS_BREAK" ||
    status === "DELAYED" ||
    status === "INTERRUPTED" ||
    status === "STUMPS"
  );
}

export function isTerminalCricketStatus(status: CricketMatchStatus): boolean {
  return (
    status === "COMPLETED" ||
    status === "ABANDONED" ||
    status === "CANCELLED" ||
    status === "POSTPONED" ||
    status === "NO_RESULT"
  );
}

/** Terminal outcomes shown in Results tab; excludes postponed fixtures until rescheduled. */
export function isCompletedResultStatus(status: CricketMatchStatus): boolean {
  return (
    status === "COMPLETED" ||
    status === "ABANDONED" ||
    status === "CANCELLED" ||
    status === "NO_RESULT"
  );
}

/**
 * Resolves the effective match status. A match that still carries a stale
 * active status but has a provider result text such as
 * "Sri Lanka U19 won by 89 runs", "Match tied", "Match drawn", "No result"
 * or "Abandoned" is terminal: a completed result must never display a LIVE badge.
 */
const KNOWN_CRICKET_STATUSES = new Set<CricketMatchStatus>([
  "LIVE",
  "INNINGS_BREAK",
  "DELAYED",
  "INTERRUPTED",
  "STUMPS",
  "SCHEDULED",
  "COMPLETED",
  "ABANDONED",
  "CANCELLED",
  "POSTPONED",
  "NO_RESULT",
  "UNKNOWN",
]);

export function resolveMatchStatus(match: CricketMatch): CricketMatchStatus {
  const rawStatus = match.status;
  if (typeof rawStatus !== "string" || !KNOWN_CRICKET_STATUSES.has(rawStatus as CricketMatchStatus)) {
    return "UNKNOWN";
  }
  if (isTerminalCricketStatus(rawStatus)) return rawStatus;
  if (!isActiveCricketStatus(rawStatus)) return rawStatus;
  const result = normalized(getVerifiedResultText(match));
  if (/\b(abandoned|washed out)\b/i.test(result)) return "ABANDONED";
  if (/\b(cancelled|canceled)\b/i.test(result)) return "CANCELLED";
  if (/\bpostponed\b/i.test(result)) return "POSTPONED";
  if (/\bno result\b/i.test(result)) return "NO_RESULT";
  if (TERMINAL_RESULT_PATTERN.test(result)) return "COMPLETED";
  // The backend marks active statuses as STALE/UNVERIFIED when the provider
  // observation is missing or older than the freshness window. Never present
  // those rows as LIVE/active play.
  if (
    match.statusVerification === "STALE" ||
    match.statusVerification === "UNVERIFIED" ||
    match.freshness === "STALE" ||
    match.freshness === "UNVERIFIED"
  ) {
    return "UNKNOWN";
  }
  return rawStatus;
}

export function getMatchTabId(
  match: CricketMatch
): Exclude<CricketTabId, "overview" | "series"> | null {
  const status = resolveMatchStatus(match);
  if (isActiveCricketStatus(status)) return "live";
  if (status === "SCHEDULED") return "upcoming";
  if (isTerminalCricketStatus(status)) return "results";
  return null;
}

export function getMatchesForTab(tabId: CricketTabId, matches: CricketMatch[]): CricketMatch[] {
  if (tabId === "series") return [];
  if (tabId === "overview") return sortMatchesChronologically(matches);
  return sortMatchesChronologically(matches.filter((match) => getMatchTabId(match) === tabId));
}

export function getMatchStatusLabel(status: CricketMatchStatus): string {
  switch (status) {
    case "LIVE":
      return "LIVE";
    case "INNINGS_BREAK":
      return "Innings break";
    case "DELAYED":
      return "Delayed";
    case "INTERRUPTED":
      return "Interrupted";
    case "STUMPS":
      return "Stumps";
    case "SCHEDULED":
      return "Upcoming";
    case "COMPLETED":
      return "Result";
    case "ABANDONED":
      return "Abandoned";
    case "CANCELLED":
      return "Cancelled";
    case "POSTPONED":
      return "Postponed";
    case "NO_RESULT":
      return "No result";
    case "UNKNOWN":
      return "Status unavailable";
  }
}

/**
 * Conservative live-phase label. A provider-observed phase is used when the
 * backend supplies it; otherwise the label only upgrades when the provider's
 * result text explicitly says so. Nothing is inferred.
 */
const OVERDUE_GRACE_MS = 2 * 3_600_000;

export function isOverdueScheduledMatch(
  match: CricketMatch,
  nowMs?: number
): boolean {
  if (resolveMatchStatus(match) !== "SCHEDULED") return false;
  if (match.overdue === true) return true;
  if (match.overdue === false || nowMs === undefined) return false;
  if (typeof match.scheduledAt !== "string" || !match.scheduledAt) return false;
  const scheduledMs = new Date(match.scheduledAt).getTime();
  return Number.isFinite(scheduledMs) && scheduledMs < nowMs - OVERDUE_GRACE_MS;
}

export function getLivePhaseLabel(match: CricketMatch): string {
  const status = resolveMatchStatus(match);
  if (status === "SCHEDULED") {
    return match.overdue === true ? "Awaiting provider update" : "Upcoming";
  }
  if (isTerminalCricketStatus(status) || status === "UNKNOWN") {
    return getMatchStatusLabel(status);
  }
  if (status === "INNINGS_BREAK") return "Innings break";
  if (status === "INTERRUPTED") return "Interrupted";
  if (status === "STUMPS") return "Stumps";

  switch (match.matchPhase) {
    case "INNINGS_BREAK":
      return "Innings break";
    case "RAIN_DELAY":
      return "Rain delay";
    case "LUNCH":
      return "Lunch";
    case "TEA":
      return "Tea";
    case "STUMPS":
      return "Stumps";
    case "NOT_STARTED":
    case "LIVE":
    case "COMPLETED":
    case null:
    case undefined:
      break;
  }

  if (status === "DELAYED") return "Delayed";

  const result = normalized(getVerifiedResultText(match));
  if (/\brain\b|\brain delay\b|\brain stopped\b|\bweather delay\b/.test(result)) {
    return "Rain delay";
  }
  if (/\binnings break\b|\bbreak\b/.test(result)) return "Innings break";
  if (/\blunch\b/.test(result)) return "Lunch";
  if (/\btea\b/.test(result)) return "Tea";
  if (/\bstumps\b/.test(result)) return "Stumps";
  return "LIVE";
}

/**
 * Internal-only provider label helper. Customer-facing screens must not print
 * provider names; diagnostics remain in the backend and server logs.
 */
export function getProviderLabel(provider: CricketProviderId | string | null): string | null {
  if (provider === "BIGBALLS") return "Big Balls";
  if (provider === "HIGHLIGHTLY") return "Highlightly";
  return null;
}

/**
 * Human-readable batting style.
 *
 * Highlightly publishes short codes (`rhb`, `lhb`, `rmb`, `lmb`). Anything the
 * provider already spells out is returned unchanged; unknown codes are shown
 * verbatim rather than guessed at.
 */
export function formatBattingStyle(code: string | null | undefined): string | null {
  const value = typeof code === "string" ? code.trim() : "";
  if (!value) return null;
  const known: Record<string, string> = {
    rhb: "Right-hand bat",
    lhb: "Left-hand bat",
    rmb: "Right-hand medium",
    lmb: "Left-hand medium",
  };
  return known[value.toLowerCase()] ?? value;
}

/**
 * Human-readable bowling style.
 *
 * Highlightly publishes short codes (`rm`, `lm`, `rmw`, `lmw`, `rfm`, `lfm`,
 * `rob`, `lob`, `sla`, `srb`, ...). Unknown codes are shown verbatim rather
 * than guessed at.
 */
export function formatBowlingStyle(code: string | null | undefined): string | null {
  const value = typeof code === "string" ? code.trim() : "";
  if (!value) return null;
  const known: Record<string, string> = {
    rm: "Right-arm medium",
    lm: "Left-arm medium",
    rmw: "Right-arm medium-fast",
    lmw: "Left-arm medium-fast",
    rfm: "Right-arm fast",
    lfm: "Left-arm fast",
    rft: "Right-arm fast-medium",
    lft: "Left-arm fast-medium",
    rob: "Right-arm off break",
    lob: "Left-arm leg break",
    sla: "Slow left-arm orthodox",
    srb: "Slow right-arm",
  };
  return known[value.toLowerCase()] ?? value;
}

/**
 * Squad source label.
 *
 * Highlightly publishes a match squad but never splits it into a confirmed
 * playing XI and a bench, so the UI must say "Match squad" and never
 * "Confirmed XI".
 */
export function getSquadSourceLabel(source: string | null | undefined): string {
  if (source === "MATCH_SQUAD") return "Match squad";
  if (source === "TEAM_ROSTER") return "Team roster";
  if (source === "SCORECARD_PARTICIPANTS") return "Scorecard participants";
  return "Squad not supplied";
}

/** True when the provider itself marked a confirmed playing XI. */
export function isConfirmedPlayingXi(source: string | null | undefined, confirmed: boolean): boolean {
  return confirmed === true && source === "MATCH_SQUAD";
}

/**
 * Canonical international format label used by the player profile format
 * selector. Highlightly publishes `Tests`, `ODIs` and `T20Is`.
 */
export function getPlayerFormatLabel(format: string | null | undefined): string {
  const value = typeof format === "string" ? format.trim() : "";
  if (!value) return "Unknown format";
  const known: Record<string, string> = {
    tests: "Test",
    test: "Test",
    odis: "ODI",
    odi: "ODI",
    t20is: "T20I",
    t20i: "T20I",
    firstclass: "First-class",
    "first-class": "First-class",
    lista: "List A",
    "list a": "List A",
  };
  return known[value.toLowerCase()] ?? value;
}

/** Short format key used for stable React keys and selectors. */
export function getPlayerFormatKey(format: string | null | undefined): string {
  const value = typeof format === "string" ? format.trim() : "";
  return value ? value.toLowerCase().replace(/[^a-z0-9]+/g, "-") : "unknown";
}

export const CRICKET_DISPLAY_TIMEZONE = "Asia/Kolkata";
export const CRICKET_DISPLAY_TIMEZONE_LABEL = "IST";

export interface CricketTimeFormatOptions {
  timeZone?: string | null;
  timeZoneLabel?: string | null;
}

function isValidTimeZone(value: string | null | undefined): value is string {
  if (typeof value !== "string" || !value.trim()) return false;
  try {
    new Intl.DateTimeFormat("en-GB", { timeZone: value.trim() }).format(new Date(0));
    return true;
  } catch {
    return false;
  }
}

/** Normalizes a backend venue timezone using only a real IANA zone; never infers one. */
export function resolveVenueTimezone(value: string | null | undefined): string | null {
  return isValidTimeZone(value) ? value.trim() : null;
}

export function resolveMatchDisplayTimeOptions(
  match: Pick<CricketMatch, "displayTimezone" | "displayTimezoneLabel"> | null | undefined
): { timeZone: string; timeZoneLabel: string } {
  const timeZone =
    resolveVenueTimezone(match?.displayTimezone) ?? CRICKET_DISPLAY_TIMEZONE;
  const rawLabel =
    typeof match?.displayTimezoneLabel === "string" ? match.displayTimezoneLabel.trim() : "";
  return {
    timeZone,
    timeZoneLabel: rawLabel || defaultZoneLabel(timeZone),
  };
}

function defaultZoneLabel(timeZone: string): string {
  if (timeZone === "Asia/Kolkata" || timeZone === "Asia/Calcutta") {
    return CRICKET_DISPLAY_TIMEZONE_LABEL;
  }
  if (timeZone === "UTC" || timeZone === "Etc/UTC" || timeZone === "GMT") return "UTC";
  return timeZone;
}

function resolvedFormatContract(options?: CricketTimeFormatOptions): {
  timeZone: string;
  timeZoneLabel: string;
} {
  const timeZone = resolveVenueTimezone(options?.timeZone) ?? CRICKET_DISPLAY_TIMEZONE;
  const rawLabel = typeof options?.timeZoneLabel === "string" ? options.timeZoneLabel.trim() : "";
  return { timeZone, timeZoneLabel: rawLabel || defaultZoneLabel(timeZone) };
}

export function formatMatchDateTimeOrNull(
  iso: string | null | undefined,
  options?: CricketTimeFormatOptions
): string | null {
  if (!iso) return null;
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  const { timeZone, timeZoneLabel } = resolvedFormatContract(options);
  try {
    const formatted = new Intl.DateTimeFormat("en-GB", {
      weekday: "short",
      day: "2-digit",
      month: "short",
      year: "numeric",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
      timeZone,
    }).format(date);
    return `${formatted} ${timeZoneLabel}`;
  } catch {
    return null;
  }
}

export function formatMatchDateOrNull(
  iso: string | null | undefined,
  options?: CricketTimeFormatOptions
): string | null {
  if (!iso) return null;
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  const { timeZone } = resolvedFormatContract(options);
  try {
    return new Intl.DateTimeFormat("en-GB", {
      weekday: "short",
      day: "2-digit",
      month: "short",
      year: "numeric",
      timeZone,
    }).format(date);
  } catch {
    return null;
  }
}

export function formatMatchTimeOrNull(
  iso: string | null | undefined,
  options?: CricketTimeFormatOptions
): string | null {
  if (!iso) return null;
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  const { timeZone, timeZoneLabel } = resolvedFormatContract(options);
  try {
    const formatted = new Intl.DateTimeFormat("en-GB", {
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
      timeZone,
    }).format(date);
    return `${formatted} ${timeZoneLabel}`;
  } catch {
    return null;
  }
}

export function formatMatchDateTime(
  iso: string | null | undefined,
  options?: CricketTimeFormatOptions
): string {
  return formatMatchDateTimeOrNull(iso, options) ?? "Time not available";
}

export function formatMatchDate(
  iso: string | null | undefined,
  options?: CricketTimeFormatOptions
): string {
  return formatMatchDateOrNull(iso, options) ?? "Date not available";
}

export function formatMatchTime(
  iso: string | null | undefined,
  options?: CricketTimeFormatOptions
): string {
  return formatMatchTimeOrNull(iso, options) ?? "Time not available";
}

/**
 * Venue-local start time. Only rendered when the backend supplied a valid,
 * provider-backed IANA venue timezone; never guessed from venue/city text.
 */
export function formatVenueLocalDateTime(
  iso: string | null | undefined,
  venueTimezone: string | null | undefined
): string | null {
  if (!iso) return null;
  const zone = resolveVenueTimezone(venueTimezone);
  if (!zone) return null;
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return null;
  try {
    const formatted = new Intl.DateTimeFormat("en-GB", {
      weekday: "short",
      day: "2-digit",
      month: "short",
      year: "numeric",
      hour: "2-digit",
      minute: "2-digit",
      hourCycle: "h23",
      timeZone: zone,
      timeZoneName: "short",
    })
      .format(date)
      .replace(/GMT\+5:30|UTC\+5:30/g, "IST");
    return `Venue local (${zone}): ${formatted}`;
  } catch {
    return null;
  }
}

function validRuns(value: unknown): number | null {
  return typeof value === "number" &&
    Number.isFinite(value) &&
    Number.isInteger(value) &&
    value >= 0
    ? value
    : null;
}

function validWickets(value: unknown): number | null {
  const wickets = validRuns(value);
  return wickets !== null && wickets <= 10 ? wickets : null;
}

function validOvers(value: unknown): string | null {
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  return /^\d+(?:\.[0-5])?$/.test(trimmed) ? trimmed : null;
}

/** Sanitizes provider result text; never invents a result. */
export function getVerifiedResultText(match: CricketMatch | null | undefined): string | null {
  const result = match?.score?.result;
  if (typeof result !== "string") return null;
  const cleaned = result
    .replace(/[\u0000-\u001F\u007F]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  if (!cleaned) return null;
  return cleaned.length > 500 ? cleaned.slice(0, 500).trim() : cleaned;
}

export function formatScoreLine(
  score: CricketScore | null | undefined,
  teams?: CricketTeam[]
): string | null {
  if (!score) return null;
  const oversValue = validOvers(score.overs);
  const overs =
    oversValue !== null ? `${oversValue} overs` : null;
  const total = validRuns(score.total);
  const wickets = validWickets(score.wickets);
  const home = validRuns(score.homeScore);
  const away = validRuns(score.awayScore);

  let totalText: string | null = null;
  if (total !== null && wickets !== null) {
    totalText = `${total}/${wickets}`;
  } else if (total !== null) {
    totalText = `${total}`;
  } else if (teams && teams.length > 0 && (home !== null || away !== null)) {
    const homeLabel = teams[0]?.shortName?.trim() || teams[0]?.name?.trim() || "";
    const awayLabel = teams[1]?.shortName?.trim() || teams[1]?.name?.trim() || "";
    const parts: string[] = [];
    if (home !== null) {
      parts.push(homeLabel ? `${homeLabel} ${home}` : `${home}`);
    }
    if (away !== null) {
      parts.push(awayLabel ? `${awayLabel} ${away}` : `${away}`);
    }
    totalText = parts.join(" · ");
  }

  const line = [overs, totalText].filter(Boolean).join(" · ");
  return line.length > 0 ? line : null;
}

function teamDisplayName(team: { name?: unknown; shortName?: unknown } | null | undefined): string {
  const name = typeof team?.name === "string" ? team.name.trim() : "";
  if (name) return name;
  return typeof team?.shortName === "string" ? team.shortName.trim() : "";
}

export function getTeamLabel(team: CricketTeam | null | undefined): string {
  return teamDisplayName(team);
}

export interface CricketScoreDisplay {
  main: string;
  detail: string | null;
}

/** Score display for one team's supplied innings. Never estimates missing values. */
export function getInningsScoreDisplay(innings: CricketInnings | null | undefined): CricketScoreDisplay | null {
  if (!innings) return null;
  const runs = validRuns(innings.runs);
  if (runs === null) return null;
  const wickets = validWickets(innings.wickets);
  const overs = validOvers(innings.overs);
  return {
    main: wickets !== null ? `${runs}/${wickets}` : `${runs}`,
    detail: overs ? `${overs} ov` : null,
  };
}

function normalizeTeamToken(value: unknown): string {
  return typeof value === "string" ? value.trim().toLowerCase() : "";
}

/** Finds the innings that belongs to a team using supplied names only. */
export function findTeamInnings(
  match: CricketMatch,
  team: CricketTeam | null | undefined
): CricketInnings | null {
  const teamName = normalizeTeamToken(teamDisplayName(team));
  const shortName = normalizeTeamToken(team?.shortName);
  if (!teamName && !shortName) return null;
  const list = Array.isArray(match.innings) ? match.innings : [];

  return (
    list.find((innings) => {
      const name = normalizeTeamToken(innings?.teamName);
      if (!name) return false;
      const matchesName =
        Boolean(teamName) &&
        (name === teamName || name.includes(teamName) || teamName.includes(name));
      const matchesShort =
        Boolean(shortName) &&
        (name === shortName || name.includes(shortName) || shortName.includes(name));
      return matchesName || matchesShort;
    }) ?? null
  );
}

/**
 * Falls back to an aggregate score supplied by the provider when per-team
 * innings are unavailable.
 */
export function getAggregateScoreDisplay(
  score: CricketScore | null | undefined,
  teams: CricketTeam[] = []
): CricketScoreDisplay | null {
  if (!score) return null;
  const total = validRuns(score.total);
  const wickets = validWickets(score.wickets);
  const overs = validOvers(score.overs);
  if (total !== null) {
    return {
      main: wickets !== null ? `${total}/${wickets}` : `${total}`,
      detail: overs ? `${overs} overs` : null,
    };
  }
  const home = validRuns(score.homeScore);
  const away = validRuns(score.awayScore);
  if (home === null && away === null) return null;

  const homeLabel = safeTeamShort(teams[0]) || teamDisplayName(teams[0]);
  const awayLabel = safeTeamShort(teams[1]) || teamDisplayName(teams[1]);
  const parts: string[] = [];
  if (home !== null) parts.push(homeLabel ? `${homeLabel} ${home}` : `${home}`);
  if (away !== null) parts.push(awayLabel ? `${awayLabel} ${away}` : `${away}`);
  return {
    main: parts.join(" · "),
    detail: overs ? `${overs} overs` : null,
  };
}

function safeTeamShort(team: CricketTeam | null | undefined): string {
  return typeof team?.shortName === "string" ? team.shortName.trim() : "";
}

export function getMatchTitle(match: CricketMatch): string {
  const headline = typeof match.headline === "string" ? match.headline.trim() : "";
  if (headline.length > 0) return headline;
  const names = (Array.isArray(match.teams) ? match.teams : [])
    .map(teamDisplayName)
    .filter((name) => name.length > 0);
  return names.length > 0 ? names.join(" vs ") : "Cricket match";
}

export function getTeamPairLabel(match: CricketMatch): string | null {
  const names = (Array.isArray(match.teams) ? match.teams : [])
    .map(teamDisplayName)
    .filter((name) => name.length > 0);
  return names.length >= 2 ? `${names[0]} vs ${names[1]}` : names[0] ?? null;
}

export function sortMatchesChronologically(matches: CricketMatch[]): CricketMatch[] {
  return [...matches].sort((a, b) => {
    const aTime = a.scheduledAt ? new Date(a.scheduledAt).getTime() : Number.MAX_SAFE_INTEGER;
    const bTime = b.scheduledAt ? new Date(b.scheduledAt).getTime() : Number.MAX_SAFE_INTEGER;
    if (aTime === bTime) {
      const aId = typeof a.id === "string" ? a.id : "";
      const bId = typeof b.id === "string" ? b.id : "";
      return aId.localeCompare(bId);
    }
    return aTime - bTime;
  });
}

/**
 * Canonical relevance tier matching backend SQL ordering:
 * Men's senior international (India first) -> Women's senior international
 * (India first) -> Other ICC/international -> U19 & India A -> Franchise ->
 * Domestic -> Unknown. Uses strictly canonical fields, never team-name regexes.
 */
export function cricketMatchRelevanceTier(match: CricketMatch): number {
  const india = match.indiaMatch === true;
  const indiaCat = normalized(match.indiaCategory).toUpperCase();
  const scope = normalized(match.scope).toUpperCase();
  const cat = normalized(match.category).toUpperCase();
  const nonAdultOrLocal =
    indiaCat === "YOUTH_U19" ||
    indiaCat === "INDIA_A" ||
    indiaCat === "DOMESTIC_INDIA" ||
    indiaCat === "FRANCHISE_INDIA";

  if (india && indiaCat === "MENS_INTERNATIONAL") return 10;
  if (scope === "INTERNATIONAL" && cat === "MENS" && !nonAdultOrLocal) return 15;
  if (india && indiaCat === "WOMENS_INTERNATIONAL") return 20;
  if (scope === "INTERNATIONAL" && cat === "WOMENS" && !nonAdultOrLocal) return 25;
  if (scope === "INTERNATIONAL" && cat !== "YOUTH" && !nonAdultOrLocal) return 30;
  if (indiaCat === "INDIA_A" || indiaCat === "YOUTH_U19") return 40;
  if (cat === "YOUTH") return 42;
  if (indiaCat === "FRANCHISE_INDIA") return 50;
  if (scope === "FRANCHISE") return 52;
  if (indiaCat === "DOMESTIC_INDIA") return 60;
  if (scope === "DOMESTIC") return 62;
  return 70;
}

export function sortMatchesByRelevance(
  matches: CricketMatch[],
  descendingTime = false
): CricketMatch[] {
  return [...matches].sort((a, b) => {
    const tierDiff = cricketMatchRelevanceTier(a) - cricketMatchRelevanceTier(b);
    if (tierDiff !== 0) return tierDiff;
    const aHasTime = Boolean(a.scheduledAt);
    const bHasTime = Boolean(b.scheduledAt);
    if (!aHasTime && bHasTime) return 1;
    if (aHasTime && !bHasTime) return -1;
    if (aHasTime && bHasTime) {
      const aTime = new Date(a.scheduledAt!).getTime();
      const bTime = new Date(b.scheduledAt!).getTime();
      if (aTime !== bTime) {
        return descendingTime ? bTime - aTime : aTime - bTime;
      }
    }
    const aId = typeof a.id === "string" ? a.id : "";
    const bId = typeof b.id === "string" ? b.id : "";
    return aId.localeCompare(bId);
  });
}

function normalized(value: unknown): string {
  if (typeof value === "string") return value.trim().toLowerCase();
  if (typeof value === "number" && Number.isFinite(value)) return String(value);
  return "";
}

function containsText(haystack: unknown, needle: string): boolean {
  return normalized(haystack).includes(normalized(needle));
}

export function matchDateKey(match: CricketMatch): string | null {
  if (typeof match.scheduledAt !== "string" || !match.scheduledAt) return null;
  const parsed = new Date(match.scheduledAt);
  if (Number.isNaN(parsed.getTime())) {
    const key = match.scheduledAt.slice(0, 10);
    return /^\d{4}-\d{2}-\d{2}$/.test(key) ? key : null;
  }
  try {
    return new Intl.DateTimeFormat("en-CA", {
      timeZone: "Asia/Kolkata",
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
    }).format(parsed);
  } catch {
    return match.scheduledAt.slice(0, 10);
  }
}

export function getIstDatePresetRange(
  preset: "today" | "tomorrow" | "next7" | "last7",
  now = new Date()
): { from: string; to: string } {
  const todayKey = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Kolkata",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(now);
  const shiftDays = (baseKey: string, delta: number): string => {
    const [y, m, d] = baseKey.split("-").map(Number);
    const dt = new Date(Date.UTC(y!, m! - 1, d! + delta));
    return dt.toISOString().slice(0, 10);
  };
  switch (preset) {
    case "today":
      return { from: todayKey, to: todayKey };
    case "tomorrow": {
      const t = shiftDays(todayKey, 1);
      return { from: t, to: t };
    }
    case "next7":
      return { from: todayKey, to: shiftDays(todayKey, 6) };
    case "last7":
      return { from: shiftDays(todayKey, -6), to: todayKey };
  }
}

export function getIstUpcomingBucketRange(
  bucket: UpcomingTimeBucket,
  now = new Date()
): { from: string; to: string } {
  const todayKey = new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Kolkata",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).format(now);
  const shiftDays = (baseKey: string, delta: number): string => {
    const [y, m, d] = baseKey.split("-").map(Number);
    const dt = new Date(Date.UTC(y!, m! - 1, d! + delta));
    return dt.toISOString().slice(0, 10);
  };
  switch (bucket) {
    case "today":
      return { from: todayKey, to: todayKey };
    case "tomorrow": {
      const tomorrow = shiftDays(todayKey, 1);
      return { from: tomorrow, to: tomorrow };
    }
    case "next7":
      return { from: todayKey, to: shiftDays(todayKey, 6) };
    case "later":
      return { from: shiftDays(todayKey, 7), to: "" };
    case "all":
      return { from: "", to: "" };
  }
}

export function classifyUpcomingBucket(
  scheduledAt: string | null | undefined,
  now = new Date()
): Exclude<UpcomingTimeBucket, "all"> | null {
  if (!scheduledAt) return null;
  const parsed = new Date(scheduledAt);
  if (Number.isNaN(parsed.getTime())) return null;
  const dateKey = matchDateKey({ scheduledAt } as CricketMatch);
  if (!dateKey) return null;
  const todayRange = getIstUpcomingBucketRange("today", now);
  const tomorrowRange = getIstUpcomingBucketRange("tomorrow", now);
  const next7Range = getIstUpcomingBucketRange("next7", now);
  if (dateKey <= todayRange.to) return "today";
  if (dateKey === tomorrowRange.from) return "tomorrow";
  if (dateKey <= next7Range.to) return "next7";
  return "later";
}

const NON_INDIA_COUNTRY_PATTERN = /\b(indonesia|indiana|west indies|windies)\b/i;
const STRICT_INDIA_TEAM_NAMES = new Set([
  "india",
  "team india",
  "india men",
  "india women",
  "india women's",
  "india under-19s",
  "india u19",
  "india u-19",
  "india women under-19s",
  "india women u19",
  "india a",
  "india a women",
]);
const STRICT_INDIA_SHORT_CODES = new Set([
  "ind",
  "ind-w",
  "indw",
  "ind-u19",
  "indw-u19",
  "ind-a",
  "indw-a",
]);

/**
 * Reliable India detection: trusts canonical backend `indiaMatch` first, with
 * strict fallback matching on known India canonical names (never "ind" substrings).
 */
export function isIndiaMatch(match: CricketMatch): boolean {
  if (typeof match.indiaMatch === "boolean") {
    return match.indiaMatch;
  }
  const hasIndiaTeam = (Array.isArray(match.teams) ? match.teams : []).some((team) => {
    const name = normalized(team?.name);
    const short = normalized(team?.shortName);
    if (NON_INDIA_COUNTRY_PATTERN.test(name)) return false;
    return STRICT_INDIA_TEAM_NAMES.has(name) || STRICT_INDIA_SHORT_CODES.has(short);
  });
  if (hasIndiaTeam) return true;
  const headline = normalized(match.headline);
  if (NON_INDIA_COUNTRY_PATTERN.test(headline)) return false;
  return /\bindia(?:\s+(?:women|a|u19|under-?19s?))?\b/i.test(headline);
}

/**
 * Applies cricket discovery filters consistently on the client alongside
 * server-side PostgreSQL queries.
 */
/**
 * Primary format selector semantics. The Cricket Centre exposes four broad
 * choices (All, Test, ODI, T20) while providers store finer-grained formats
 * such as T20I and Domestic T20. Selecting T20 therefore includes every
 * twenty-over variant; selecting ODI stays strictly international one-day.
 */
export function formatMatchesSelection(
  matchFormat: CricketMatchFormat | null | undefined,
  selected: CricketMatchFormat | "" | null | undefined
): boolean {
  if (!selected) return true;
  if (!matchFormat) return false;
  if (matchFormat === selected) return true;
  if (selected === "T20") {
    return (
      matchFormat === "T20I" ||
      matchFormat === "Domestic T20" ||
      matchFormat === "The Hundred" ||
      matchFormat === "T10"
    );
  }
  return false;
}

/** Formats queried on the backend for a primary format selection. */
export function serverFormatsForSelection(
  selected: CricketMatchFormat | "" | null | undefined
): CricketMatchFormat[] {
  if (!selected) return [];
  if (selected === "T20") {
    return ["T20", "T20I", "Domestic T20", "The Hundred", "T10"];
  }
  return [selected];
}

const CRICKET_SEARCH_SYNONYM_GROUPS: readonly (readonly string[])[] = [
  ["ind", "india"],
  ["ind w", "indw", "in w", "india w", "india women", "india womens"],
  ["ind u19", "ind19", "india u19", "india under 19", "india under 19s"],
  ["ind w u19", "indw19", "india women u19", "india u19 women", "india women under 19s"],
  ["ind a", "inda", "india a"],
  ["ind a women", "india a women", "india women a", "ind w a"],
  ["sl", "sri lanka"],
  ["sl w", "slw", "sri lanka women"],
  ["aus", "australia"],
  ["aus w", "ausw", "australia women"],
  ["eng", "england"],
  ["eng w", "engw", "england women"],
  ["sa", "rsa", "south africa"],
  ["sa w", "rsaw", "rsa w", "south africa women"],
  ["nz", "new zealand"],
  ["nz w", "nzw", "new zealand women"],
  ["pak", "pakistan"],
  ["pak w", "pakw", "pakistan women"],
  ["ban", "bd", "bangladesh"],
  ["ban w", "bd w", "banw", "bangladesh women"],
  ["wi", "west indies", "windies"],
  ["wi w", "wiw", "west indies women"],
  ["afg", "afghanistan"],
  ["ire", "ireland"],
  ["zim", "zimbabwe"],
  ["sco", "scotland"],
  ["ned", "netherlands"],
  ["uae", "united arab emirates"],
  ["usa", "united states"],
  ["png", "papua new guinea"],
  ["nep", "nepal"],
  ["nam", "namibia"],
  ["omn", "oman"],
  ["ipl", "indian premier league"],
  ["wpl", "women s premier league", "womens premier league"],
  ["bbl", "big bash league", "big bash"],
  ["wbbl", "women s big bash league", "womens big bash", "women s big bash"],
  ["psl", "pakistan super league"],
  ["cpl", "caribbean premier league"],
  ["ilt20", "international league t20"],
  ["mlc", "major league cricket"],
  ["bpl", "bangladesh premier league"],
  ["lpl", "lanka premier league"],
  ["vht", "vijay hazare", "vijay hazare trophy"],
  ["smat", "syed mushtaq ali", "syed mushtaq ali trophy"],
  ["bgt", "border gavaskar", "border gavaskar trophy"],
  ["wtc", "world test championship"],
  ["csk", "chennai super kings"],
  ["mi", "mumbai indians"],
  ["rcb", "royal challengers bengaluru", "royal challengers bangalore"],
  ["kkr", "kolkata knight riders"],
  ["srh", "sunrisers hyderabad"],
  ["dc", "delhi capitals"],
  ["rr", "rajasthan royals"],
  ["pbks", "kxip", "punjab kings"],
  ["gt", "gujarat titans"],
  ["lsg", "lucknow super giants"],
  ["mum", "mumbai"],
  ["tn", "tamil nadu"],
  ["kar", "karnataka"],
  ["del", "delhi"],
];

const CRICKET_SEARCH_ALIAS_MAP = new Map<string, string[]>();
const CRICKET_SHORT_CODES = new Set<string>();
for (const group of CRICKET_SEARCH_SYNONYM_GROUPS) {
  for (const term of group) {
    const existing = CRICKET_SEARCH_ALIAS_MAP.get(term) ?? [];
    const merged = Array.from(new Set([...existing, ...group]));
    CRICKET_SEARCH_ALIAS_MAP.set(term, merged);
    if (!term.includes(" ") && term.length <= 5) {
      CRICKET_SHORT_CODES.add(term);
    }
  }
}

function normalizeSearchString(value: string | null | undefined): string {
  if (!value) return "";
  return value
    .toLowerCase()
    .replace(/['\u2019]/g, " ")
    .replace(/\./g, "")
    .replace(/[^a-z0-9]+/g, " ")
    .replace(/\s+/g, " ")
    .trim();
}

function escapeRegexLiteral(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

function buildSearchTermRegex(normTerm: string, strictPhrase: boolean): RegExp {
  const variants = new Set<string>([normTerm]);
  for (const synonym of CRICKET_SEARCH_ALIAS_MAP.get(normTerm) ?? []) {
    variants.add(synonym);
  }
  if (normTerm.includes("bangalore")) {
    variants.add(normTerm.replace(/bangalore/g, "bengaluru"));
  } else if (normTerm.includes("bengaluru")) {
    variants.add(normTerm.replace(/bengaluru/g, "bangalore"));
  }
  const branches = Array.from(variants)
    .filter((variant) => variant.length > 0)
    .map((variant) => {
      const escaped = escapeRegexLiteral(variant);
      const allowPrefix =
        !strictPhrase &&
        variant.length >= 4 &&
        !variant.includes(" ") &&
        !CRICKET_SHORT_CODES.has(variant) &&
        variant !== "india" &&
        variant !== "sri" &&
        variant !== "women";
      return allowPrefix ? `\\b${escaped}` : `\\b${escaped}\\b`;
    });
  return new RegExp(`(?:${branches.join("|")})`, "i");
}

/** Token- and alias-aware frontend match search matching backend CricketSearchSpec semantics. */
export function matchesCricketSearchQuery(
  match: CricketMatch,
  rawQuery: string | null | undefined
): boolean {
  const norm = normalizeSearchString(rawQuery);
  if (!norm) return true;

  const teamFieldsText = [
    match.headline,
    ...(Array.isArray(match.teams)
      ? match.teams.flatMap((team) => [team?.name, team?.shortName])
      : []),
  ]
    .map((part) => normalizeSearchString(part))
    .filter(Boolean)
    .join(" ");

  const allFieldsText = [teamFieldsText, match.series, match.venue]
    .map((part) => normalizeSearchString(part))
    .filter(Boolean)
    .join(" ");

  if (!allFieldsText) return false;

  const vsMatch = /\s+(?:vs?|versus)\s+/.exec(norm);
  if (vsMatch) {
    const left = norm.slice(0, vsMatch.index).trim();
    const right = norm.slice(vsMatch.index + vsMatch[0].length).trim();
    if (left && right) {
      return (
        buildSearchTermRegex(left, true).test(teamFieldsText) &&
        buildSearchTermRegex(right, true).test(teamFieldsText)
      );
    }
  }

  const stripped = norm.replace(/\s+(?:vs?|versus)$/, "").trim();
  if (!stripped) return true;
  if (buildSearchTermRegex(stripped, false).test(allFieldsText)) {
    return true;
  }

  const tokens = stripped
    .split(" ")
    .filter((token) => token.length > 0 && token !== "vs" && token !== "v" && token !== "versus");
  if (tokens.length === 0) return true;
  return tokens.every((token) => buildSearchTermRegex(token, false).test(allFieldsText));
}

export function filterCricketMatches(
  matches: CricketMatch[],
  filters: CricketFilterState
): CricketMatch[] {
  return matches.filter((match) => {
    if (filters.format && !formatMatchesSelection(match.format, filters.format)) return false;

    if (filters.statusFilter) {
      const effective = resolveMatchStatus(match);
      if (filters.statusFilter === "LIVE") {
        if (!isActiveCricketStatus(effective)) return false;
      } else if (effective !== filters.statusFilter) {
        return false;
      }
    }

    if (filters.from || filters.to) {
      const dateKey = matchDateKey(match);
      if (!dateKey) return false;
      if (filters.from && dateKey < filters.from) return false;
      if (filters.to && dateKey > filters.to) return false;
    }

    if (filters.series && !containsText(match.series, filters.series)) return false;
    if (filters.venue && !containsText(match.venue, filters.venue)) return false;

    if (filters.query && !matchesCricketSearchQuery(match, filters.query)) {
      return false;
    }

    if (filters.indiaOnly && !isIndiaMatch(match)) return false;
    if (filters.indiaCategory) {
      if (!isIndiaMatch(match)) return false;
      const wantIndiaCat = normalized(filters.indiaCategory).toUpperCase();
      const actualIndiaCat = normalized(match.indiaCategory).toUpperCase();
      if (wantIndiaCat === "NATIONAL_TEAMS") {
        if (
          actualIndiaCat !== "MENS_INTERNATIONAL" &&
          actualIndiaCat !== "WOMENS_INTERNATIONAL" &&
          actualIndiaCat !== "YOUTH_U19" &&
          actualIndiaCat !== "INDIA_A"
        ) {
          return false;
        }
      } else if (wantIndiaCat === "U19_INDIA_A") {
        if (actualIndiaCat !== "YOUTH_U19" && actualIndiaCat !== "INDIA_A") {
          return false;
        }
      } else if (actualIndiaCat !== wantIndiaCat) {
        return false;
      }
    }
    if (filters.scope && normalized(match.scope) !== normalized(filters.scope)) return false;
    if (filters.category) {
      const want = normalized(filters.category);
      const matchCat = normalized(match.category);
      const matchIndiaCat = normalized(match.indiaCategory);
      const categoryMatches =
        matchCat === want ||
        (want === "u19_india_a" &&
          (matchCat === "youth" ||
            matchIndiaCat === "youth_u19" ||
            matchIndiaCat === "india_a")) ||
        (want === "national_teams" &&
          normalized(match.scope) === "international" &&
          matchIndiaCat !== "domestic_india" &&
          matchIndiaCat !== "franchise_india") ||
        (want === "mens" &&
          (matchCat.startsWith("mens_") || matchIndiaCat.startsWith("mens_"))) ||
        (want === "womens" &&
          (matchCat.startsWith("womens_") || matchIndiaCat.startsWith("womens_"))) ||
        (want === "youth" &&
          (matchCat.includes("u19") ||
            matchCat.includes("youth") ||
            matchIndiaCat.includes("u19") ||
            matchIndiaCat.includes("youth")));
      if (!categoryMatches) return false;
    }

    return true;
  });
}

export function hasActiveCricketFilters(filters: CricketFilterState): boolean {
  return Boolean(
    filters.format ||
      filters.from ||
      filters.to ||
      filters.series ||
      filters.venue ||
      filters.query ||
      filters.indiaOnly ||
      filters.indiaCategory ||
      filters.statusFilter ||
      filters.scope ||
      filters.category
  );
}

export function countActiveCricketFilters(filters: CricketFilterState): number {
  return [
    filters.format,
    filters.from,
    filters.to,
    filters.series,
    filters.venue,
    filters.query,
    filters.indiaOnly ? "india" : "",
    filters.indiaCategory,
    filters.statusFilter,
    filters.scope,
    filters.category,
  ].filter(Boolean).length;
}

export function getTeamOptions(matches: CricketMatch[]): string[] {
  const names = new Set<string>();
  for (const match of matches) {
    for (const team of Array.isArray(match.teams) ? match.teams : []) {
      const name = teamDisplayName(team);
      if (name) names.add(name);
    }
  }
  return [...names].sort((a, b) => a.localeCompare(b));
}

export function getSeriesOptions(matches: CricketMatch[]): string[] {
  const names = new Set<string>();
  for (const match of matches) {
    if (match.series && match.series.trim()) names.add(match.series.trim());
  }
  return [...names].sort((a, b) => a.localeCompare(b));
}

export function getVenueOptions(matches: CricketMatch[]): string[] {
  const names = new Set<string>();
  for (const match of matches) {
    if (match.venue && match.venue.trim()) names.add(match.venue.trim());
  }
  return [...names].sort((a, b) => a.localeCompare(b));
}

const FILTER_FORMATS: CricketMatchFormat[] = [
  "Test",
  "ODI",
  "T20",
  "T20I",
  "First-Class",
  "List A",
  "Domestic T20",
];

const INDIA_CATEGORY_SET = new Set([
  "NATIONAL_TEAMS",
  "MENS_INTERNATIONAL",
  "WOMENS_INTERNATIONAL",
  "U19_INDIA_A",
  "YOUTH_U19",
  "INDIA_A",
  "DOMESTIC_INDIA",
  "FRANCHISE_INDIA",
]);

const STATUS_FILTER_SET = new Set([
  "LIVE",
  "SCHEDULED",
  "COMPLETED",
  "ABANDONED",
  "CANCELLED",
  "POSTPONED",
  "NO_RESULT",
]);

const SCOPE_FILTER_SET = new Set(["INTERNATIONAL", "DOMESTIC", "FRANCHISE"]);
const CATEGORY_FILTER_SET = new Set(["MENS", "WOMENS", "YOUTH", "U19_INDIA_A", "NATIONAL_TEAMS"]);

function isIsoDateKey(value: string): boolean {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) return false;
  const year = Number(value.slice(0, 4));
  const month = Number(value.slice(5, 7));
  const day = Number(value.slice(8, 10));
  const date = new Date(Date.UTC(year, month - 1, day));
  return (
    date.getUTCFullYear() === year &&
    date.getUTCMonth() === month - 1 &&
    date.getUTCDate() === day
  );
}

export function dedupeMatchesById(matches: CricketMatch[]): CricketMatch[] {
  const seen = new Set<string>();
  const out: CricketMatch[] = [];
  for (const match of matches) {
    if (!match || !match.id || seen.has(match.id)) continue;
    seen.add(match.id);
    out.push(match);
  }
  return out;
}

export function resolveActiveQuickCategory(filters: CricketFilterState): CricketQuickCategoryId {
  const indiaCat = normalized(filters.indiaCategory).toUpperCase();
  const scope = normalized(filters.scope).toUpperCase();
  const cat = normalized(filters.category).toUpperCase();

  if (indiaCat === "NATIONAL_TEAMS") return "NATIONAL_TEAMS";
  if (indiaCat === "MENS_INTERNATIONAL") return "MENS_INTERNATIONAL";
  if (indiaCat === "WOMENS_INTERNATIONAL") return "WOMENS_INTERNATIONAL";
  if (indiaCat === "U19_INDIA_A" || indiaCat === "YOUTH_U19" || indiaCat === "INDIA_A") {
    return "U19_INDIA_A";
  }
  if (indiaCat === "DOMESTIC_INDIA") return "DOMESTIC";
  if (indiaCat === "FRANCHISE_INDIA") return "FRANCHISE";

  if (scope === "DOMESTIC") return "DOMESTIC";
  if (scope === "FRANCHISE") return "FRANCHISE";
  if (scope === "INTERNATIONAL" && cat === "MENS") return "MENS_INTERNATIONAL";
  if (scope === "INTERNATIONAL" && cat === "WOMENS") return "WOMENS_INTERNATIONAL";
  if (scope === "INTERNATIONAL" && !cat) return "NATIONAL_TEAMS";
  if (cat === "NATIONAL_TEAMS") return "NATIONAL_TEAMS";
  if (cat === "U19_INDIA_A" || cat === "YOUTH") return "U19_INDIA_A";
  return "";
}

export function patchForQuickCategory(
  filters: CricketFilterState,
  quickId: CricketQuickCategoryId
): Partial<CricketFilterState> {
  const current = resolveActiveQuickCategory(filters);
  if (!quickId || current === quickId) {
    return { indiaCategory: "", scope: "", category: "" };
  }
  if (filters.indiaOnly) {
    switch (quickId) {
      case "NATIONAL_TEAMS":
        return { indiaOnly: true, indiaCategory: "NATIONAL_TEAMS", scope: "", category: "" };
      case "MENS_INTERNATIONAL":
        return { indiaOnly: true, indiaCategory: "MENS_INTERNATIONAL", scope: "", category: "" };
      case "WOMENS_INTERNATIONAL":
        return { indiaOnly: true, indiaCategory: "WOMENS_INTERNATIONAL", scope: "", category: "" };
      case "U19_INDIA_A":
        return { indiaOnly: true, indiaCategory: "U19_INDIA_A", scope: "", category: "" };
      case "DOMESTIC":
        return { indiaOnly: true, indiaCategory: "DOMESTIC_INDIA", scope: "", category: "" };
      case "FRANCHISE":
        return { indiaOnly: true, indiaCategory: "FRANCHISE_INDIA", scope: "", category: "" };
    }
  }
  switch (quickId) {
    case "NATIONAL_TEAMS":
      return { indiaCategory: "", scope: "INTERNATIONAL", category: "" };
    case "MENS_INTERNATIONAL":
      return { indiaCategory: "", scope: "INTERNATIONAL", category: "MENS" };
    case "WOMENS_INTERNATIONAL":
      return { indiaCategory: "", scope: "INTERNATIONAL", category: "WOMENS" };
    case "U19_INDIA_A":
      return { indiaCategory: "", scope: "", category: "U19_INDIA_A" };
    case "DOMESTIC":
      return { indiaCategory: "", scope: "DOMESTIC", category: "" };
    case "FRANCHISE":
      return { indiaCategory: "", scope: "FRANCHISE", category: "" };
  }
}

export function toggleIndiaFilterPatch(filters: CricketFilterState): Partial<CricketFilterState> {
  const nextIndia = !filters.indiaOnly;
  const activeQuick = resolveActiveQuickCategory(filters);
  if (nextIndia) {
    const base: Partial<CricketFilterState> = { indiaOnly: true };
    if (activeQuick) {
      return { ...base, ...patchForQuickCategory({ ...filters, indiaOnly: true, indiaCategory: "" }, activeQuick) };
    }
    return { ...base, indiaCategory: filters.indiaCategory ?? "" };
  }
  if (activeQuick) {
    return { indiaOnly: false, ...patchForQuickCategory({ ...filters, indiaOnly: false, indiaCategory: "" }, activeQuick) };
  }
  return { indiaOnly: false, indiaCategory: "" };
}

export function cricketFiltersToSearchParams(filters: CricketFilterState): URLSearchParams {
  const params = new URLSearchParams();
  if (filters.format) params.set("format", filters.format);
  if (filters.from) params.set("from", filters.from);
  if (filters.to) params.set("to", filters.to);
  if (filters.series) params.set("series", filters.series);
  if (filters.venue) params.set("venue", filters.venue);
  if (filters.query) params.set("q", filters.query);
  if (filters.indiaOnly) params.set("india", "1");
  if (filters.indiaCategory) params.set("indiaCategory", filters.indiaCategory);
  if (filters.statusFilter) params.set("status", filters.statusFilter);
  if (filters.scope) params.set("scope", filters.scope);
  if (filters.category) params.set("category", filters.category);
  return params;
}

export function cricketFiltersFromSearchParams(params: URLSearchParams): CricketFilterState {
  const format = params.get("format") ?? "";
  const from = params.get("from") ?? "";
  const to = params.get("to") ?? "";
  const indiaCategoryRaw = params.get("indiaCategory") ?? "";
  const statusRaw = params.get("status") ?? "";
  const scopeRaw = (params.get("scope") ?? "").toUpperCase();
  const categoryRaw = (params.get("category") ?? "").toUpperCase();
  const state: CricketFilterState = {
    format: FILTER_FORMATS.includes(format as CricketMatchFormat)
      ? (format as CricketMatchFormat)
      : "",
    from: isIsoDateKey(from) ? from : "",
    to: isIsoDateKey(to) ? to : "",
    series: (params.get("series") ?? "").slice(0, 120),
    venue: (params.get("venue") ?? "").slice(0, 120),
    query: (params.get("q") ?? "").slice(0, 120),
    indiaOnly: params.get("india") === "1" || INDIA_CATEGORY_SET.has(indiaCategoryRaw),
  };
  if (INDIA_CATEGORY_SET.has(indiaCategoryRaw)) {
    state.indiaCategory = indiaCategoryRaw as CricketFilterState["indiaCategory"];
  }
  if (STATUS_FILTER_SET.has(statusRaw)) {
    state.statusFilter = statusRaw as CricketFilterState["statusFilter"];
  }
  if (SCOPE_FILTER_SET.has(scopeRaw)) {
    state.scope = scopeRaw;
  }
  if (CATEGORY_FILTER_SET.has(categoryRaw)) {
    state.category = categoryRaw;
  }
  return state;
}

export interface CricketDataStatePresentation {
  tone: "fresh" | "cached" | "pending" | "stale" | "unavailable";
  label: string;
  shouldRevalidate: boolean;
}

export function describeCricketDataState(
  status: Pick<CricketDataStatus, "degraded" | "stale" | "dataFreshness" | "availability"> | null | undefined
): CricketDataStatePresentation {
  if (!status) {
    return { tone: "pending", label: "Checking database", shouldRevalidate: false };
  }
  if (status.availability === "PENDING") {
    return {
      tone: "pending",
      label: "Updating data in background",
      shouldRevalidate: true,
    };
  }
  if (status.dataFreshness === "UNAVAILABLE" || (status.degraded && status.availability === "UNAVAILABLE")) {
    return {
      tone: "unavailable",
      label: "Source temporarily unavailable",
      shouldRevalidate: false,
    };
  }
  if (status.stale || status.dataFreshness === "STALE") {
    return {
      tone: "stale",
      label: "Showing stored snapshot while refreshing",
      shouldRevalidate: true,
    };
  }
  if (status.dataFreshness === "CACHED") {
    return {
      tone: "cached",
      label: "Cached from Earthpulse database",
      shouldRevalidate: false,
    };
  }
  return {
    tone: "fresh",
    label: "Synchronized",
    shouldRevalidate: false,
  };
}

/**
 * Homepage Sports Pulse: at most one featured live match, else (when no featured
 * countdown upcoming match is displayed) the next upcoming fixture, else null
 * so the caller shows a compact link to the Cricket Centre without duplication.
 */
export function selectSportsPulseMatch(
  liveMatches: CricketMatch[],
  upcomingMatches: CricketMatch[],
  nowMs?: number,
  excludeMatchId?: string | null
): CricketMatch | null {
  const excluded = typeof excludeMatchId === "string" ? excludeMatchId.trim() : "";
  const live = sortMatchesChronologically(liveMatches).find(
    (match) => match.id !== excluded && isActiveCricketStatus(resolveMatchStatus(match))
  );
  if (live) return live;
  if (excluded) {
    return null;
  }
  const upcoming = sortMatchesChronologically(upcomingMatches).find(
    (match) =>
      resolveMatchStatus(match) === "SCHEDULED" &&
      !isOverdueScheduledMatch(match, nowMs)
  );
  return upcoming ?? null;
}

export function selectFeaturedLiveMatch(matches: CricketMatch[]): CricketMatch | null {
  return (
    sortMatchesByRelevance(
      matches.filter((match) => isActiveCricketStatus(resolveMatchStatus(match)))
    )[0] ?? null
  );
}

export interface CombinedCricketDataStatus {
  degraded: boolean;
  stale: boolean;
  unavailableProviders: string[];
  fetchedAt: string | null;
  lastUpdatedAt?: string | null;
  dataFreshness?: CricketDataFreshness;
  availability?: string | null;
}

/** Combines per-request envelopes without ever hiding a provider outage. */
export function combineCricketDataStatus(
  statuses: Array<CricketDataStatus | null | undefined>
): CombinedCricketDataStatus {
  const present = statuses.filter((status): status is CricketDataStatus => Boolean(status));
  const providers = new Set<string>();
  let degraded = false;
  let stale = false;
  let fetchedAt: string | null = null;
  let lastUpdatedAt: string | null = null;
  let hasAvailable = false;
  let hasPending = false;
  let hasUnavailable = false;

  for (const status of present) {
    degraded = degraded || status.degraded;
    stale = stale || status.stale || status.dataFreshness === "STALE";
    for (const provider of status.unavailableProviders) providers.add(provider);
    if (
      status.fetchedAt &&
      (!fetchedAt || new Date(status.fetchedAt).getTime() > new Date(fetchedAt).getTime())
    ) {
      fetchedAt = status.fetchedAt;
    }
    if (
      status.lastUpdatedAt &&
      (!lastUpdatedAt || new Date(status.lastUpdatedAt).getTime() > new Date(lastUpdatedAt).getTime())
    ) {
      lastUpdatedAt = status.lastUpdatedAt;
    }
    const avail = (status.availability ?? "").toUpperCase();
    if (avail === "AVAILABLE") hasAvailable = true;
    if (avail === "PENDING") hasPending = true;
    if (avail === "UNAVAILABLE" || avail === "FAILED" || status.dataFreshness === "UNAVAILABLE") {
      hasUnavailable = true;
    }
  }

  let dataFreshness: CricketDataFreshness | undefined;
  if (present.length > 0) {
    if (stale) dataFreshness = "STALE";
    else if (hasUnavailable && !hasAvailable) dataFreshness = "UNAVAILABLE";
    else if (present.some((s) => s.dataFreshness === "CACHED")) dataFreshness = "CACHED";
    else if (present.some((s) => s.dataFreshness === "FRESH")) dataFreshness = "FRESH";
  }

  let availability: string | null = null;
  if (hasAvailable) availability = "AVAILABLE";
  else if (hasPending) availability = "PENDING";
  else if (hasUnavailable) availability = "UNAVAILABLE";

  return {
    degraded: degraded || providers.size > 0,
    stale,
    unavailableProviders: [...providers].sort(),
    fetchedAt,
    lastUpdatedAt,
    dataFreshness,
    availability,
  };
}

export interface CricketFreshnessThresholds {
  freshMs: number;
  recentMs: number;
  delayedMs: number;
}

/**
 * Domain-specific freshness windows. Live telemetry ages quickly; series
 * catalogues and player career summaries remain valid much longer.
 */
export function getDomainFreshnessThresholdsMs(
  domain: CricketFreshnessDomain
): CricketFreshnessThresholds {
  switch (domain) {
    case "live":
      return { freshMs: 45_000, recentMs: 3 * 60_000, delayedMs: 10 * 60_000 };
    case "match":
    case "scorecard":
      return { freshMs: 2 * 60_000, recentMs: 15 * 60_000, delayedMs: 60 * 60_000 };
    case "schedule":
    case "results":
      return { freshMs: 15 * 60_000, recentMs: 2 * 3_600_000, delayedMs: 6 * 3_600_000 };
    case "series":
    case "player":
      return { freshMs: 60 * 60_000, recentMs: 6 * 3_600_000, delayedMs: 24 * 3_600_000 };
  }
}

function parseFiniteEpoch(iso: string | null | undefined): number | null {
  if (typeof iso !== "string" || !iso.trim()) return null;
  const ms = Date.parse(iso);
  return Number.isFinite(ms) ? ms : null;
}

function latestValidIso(candidates: Array<string | null | undefined>): string | null {
  let bestIso: string | null = null;
  let bestMs = -Infinity;
  for (const iso of candidates) {
    const ms = parseFiniteEpoch(iso);
    if (ms !== null && ms > bestMs) {
      bestMs = ms;
      bestIso = iso as string;
    }
  }
  return bestIso;
}

export interface UnifiedCricketDataResolution {
  unifiedState: UnifiedCricketState;
  stateLabel: string;
  freshnessTier: CricketFreshnessTier;
  freshnessLabel: string;
  shouldRevalidate: boolean;
  isStale: boolean;
  isPartial: boolean;
  providerObservedAt: string | null;
  syncedAt: string | null;
  checkedAt: string | null;
  lastSuccessfulAt: string | null;
}

/**
 * Unified interpretation of backend data states (`AVAILABLE`, `LIVE`, `STALE`,
 * `PARTIAL`, `PENDING`, `UNAVAILABLE`, `ERROR`), cleanly separating provider
 * event observation time, backend fetch/persistence time, and API check time.
 */
export function resolveUnifiedCricketDataState(options: {
  domain: CricketFreshnessDomain;
  status?: Partial<CricketDataStatus> | null;
  hasData?: boolean;
  isActiveMatch?: boolean;
  failure?: { code?: string; message?: string } | null;
  scoreStates?: CricketScoreState[] | null;
  nowMs?: number;
}): UnifiedCricketDataResolution {
  const {
    domain,
    status,
    hasData = false,
    isActiveMatch = false,
    failure = null,
    scoreStates = null,
    nowMs = Date.now(),
  } = options;

  const statesList = Array.isArray(scoreStates) ? scoreStates : [];
  const providerObservedAt = latestValidIso(statesList.map((s) => s.providerRecordedAt));
  // Prefer actual provider fetch timestamps over maintenance updated_at values.
  const stateFetchedAt = latestValidIso(statesList.map((s) => s.earthpulseFetchedAt));
  const stateUpdatedAt = latestValidIso(statesList.map((s) => s.earthpulseUpdatedAt));
  const syncedAt =
    stateFetchedAt ?? latestValidIso([status?.lastUpdatedAt, stateUpdatedAt]);
  const checkedAt = latestValidIso([status?.fetchedAt]);
  const lastSuccessfulAt = syncedAt ?? providerObservedAt ?? (hasData ? checkedAt : null);

  const rawAvail = (status?.availability ?? "").toUpperCase();
  const unavailableCount = Array.isArray(status?.unavailableProviders)
    ? status.unavailableProviders.length
    : 0;
  const hasProviderOutage = Boolean(status?.degraded) || unavailableCount > 0;
  const isErrorFailure = Boolean(failure) && failure?.code !== "ABORTED";

  // Age is evaluated against actual underlying content persistence/observation time,
  // never merely `checkedAt` (`fetchedAt`) so stale stored snapshots are never masked.
  const ageAnchorIso = syncedAt ?? providerObservedAt ?? checkedAt;
  const ageAnchorMs = parseFiniteEpoch(ageAnchorIso);
  const ageMs = ageAnchorMs !== null ? Math.max(0, nowMs - ageAnchorMs) : null;
  const thresholds = getDomainFreshnessThresholdsMs(domain);

  let freshnessTier: CricketFreshnessTier;
  if (rawAvail === "PENDING" && !hasData) {
    freshnessTier = "updating";
  } else if (!hasData && (rawAvail === "UNAVAILABLE" || rawAvail === "FAILED" || isErrorFailure)) {
    freshnessTier = "unavailable";
  } else if (status?.stale || status?.dataFreshness === "STALE" || isErrorFailure) {
    freshnessTier = "stale";
  } else if (ageMs === null) {
    freshnessTier = status?.dataFreshness === "UNAVAILABLE" ? "unavailable" : "recent";
  } else if (ageMs <= thresholds.freshMs) {
    freshnessTier = "fresh";
  } else if (ageMs <= thresholds.recentMs) {
    freshnessTier = "recent";
  } else if (ageMs <= thresholds.delayedMs) {
    freshnessTier = "delayed";
  } else {
    freshnessTier = "stale";
  }

  let unifiedState: UnifiedCricketState;
  if (!hasData && (isErrorFailure || rawAvail === "FAILED")) {
    unifiedState =
      failure?.code === "CRICKET_PROVIDER_NOT_CONFIGURED" ? "UNAVAILABLE" : "ERROR";
  } else if (!hasData && rawAvail === "PENDING") {
    unifiedState = "PENDING";
  } else if (
    !hasData &&
    (status?.dataFreshness === "UNAVAILABLE" ||
      rawAvail === "UNAVAILABLE" ||
      rawAvail === "UNAVAILABLE_ON_PROVIDER" ||
      hasProviderOutage)
  ) {
    unifiedState = "UNAVAILABLE";
  } else if (!hasData && !status) {
    unifiedState = "PENDING";
  } else if (freshnessTier === "stale" || Boolean(status?.stale) || status?.dataFreshness === "STALE") {
    unifiedState = "STALE";
  } else if (hasProviderOutage || isErrorFailure) {
    unifiedState = "PARTIAL";
  } else if (
    isActiveMatch &&
    (domain === "live" || domain === "match") &&
    hasData &&
    (freshnessTier === "fresh" || freshnessTier === "recent")
  ) {
    unifiedState = "LIVE";
  } else if (hasData || rawAvail === "AVAILABLE") {
    unifiedState = "AVAILABLE";
  } else {
    unifiedState = "UNAVAILABLE";
  }

  const stateLabels: Record<UnifiedCricketState, string> = {
    LIVE: "Live",
    AVAILABLE: "Available",
    PARTIAL: "Partial data",
    PENDING: "Updating",
    STALE: "Stale",
    UNAVAILABLE: "Unavailable",
    ERROR: "Error",
  };

  const freshnessLabels: Record<CricketFreshnessTier, string> = {
    fresh: "Fresh",
    recent: "Recently updated",
    delayed: "Delayed",
    stale: "Stale",
    updating: "Updating",
    unavailable: "Unavailable",
  };

  return {
    unifiedState,
    stateLabel: stateLabels[unifiedState],
    freshnessTier,
    freshnessLabel: freshnessLabels[freshnessTier],
    shouldRevalidate:
      unifiedState === "PENDING" ||
      (unifiedState === "STALE" && rawAvail !== "UNAVAILABLE"),
    isStale: unifiedState === "STALE" || freshnessTier === "stale",
    isPartial: unifiedState === "PARTIAL",
    providerObservedAt,
    syncedAt,
    checkedAt,
    lastSuccessfulAt,
  };
}

/** Produces a fresh data-status envelope when real SSE event telemetry recovers. */
export function markRecoveredSseStatus(
  previous: CricketDataStatus | null | undefined,
  fetchedAt?: string | null,
  lastUpdatedAt?: string | null
): CricketDataStatus {
  const nowIso = new Date().toISOString();
  return {
    degraded: false,
    stale: false,
    unavailableProviders: [],
    fetchedAt: fetchedAt || nowIso,
    lastUpdatedAt: lastUpdatedAt || previous?.lastUpdatedAt || fetchedAt || nowIso,
    dataFreshness: "FRESH",
    availability: "AVAILABLE",
    providers: previous?.providers,
  };
}

export function formatRelativeAgeLabel(iso: string | null | undefined, nowMs = Date.now()): string | null {
  const ms = parseFiniteEpoch(iso);
  if (ms === null) return null;
  const diffSec = Math.max(0, Math.round((nowMs - ms) / 1_000));
  if (diffSec < 60) return "Just now";
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}m ago`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}h ago`;
  const diffDays = Math.floor(diffHr / 24);
  return `${diffDays}d ago`;
}

export function isSafeHttpUrl(raw: string | null | undefined): boolean {
  if (!raw) return false;
  try {
    const parsed = new URL(raw);
    return parsed.protocol === "http:" || parsed.protocol === "https:";
  } catch {
    return false;
  }
}

/**
 * Standings are rendered only when the backend returned a real league id and
 * at least one row. An empty or missing table is shown as unavailable rather
 * than as a fabricated league table.
 */
export function hasVerifiedStandings(
  standing: CricketStanding | null | undefined
): standing is CricketStanding {
  return Boolean(
    standing &&
      typeof standing.leagueId === "string" &&
      standing.leagueId.length > 0 &&
      Array.isArray(standing.standings) &&
      standing.standings.length > 0
  );
}

/**
 * Scorecard/innings fallback. The scorecard endpoint is authoritative when it
 * reports AVAILABLE; otherwise the match's persisted innings are used. No
 * innings are synthesized when both are empty.
 */
export function resolveScorecardInnings(
  scorecard: CricketScorecard | null | undefined,
  match: CricketMatch
): CricketInnings[] {
  const matchInnings = Array.isArray(match.innings) ? match.innings : [];
  if (
    scorecard?.availability === "AVAILABLE" &&
    Array.isArray(scorecard.innings) &&
    scorecard.innings.length > 0
  ) {
    return scorecard.innings;
  }
  return matchInnings;
}

export function isScorecardAvailable(
  scorecard: CricketScorecard | null | undefined,
  match: CricketMatch
): boolean {
  return resolveScorecardInnings(scorecard, match).length > 0;
}

export function getMatchScorecardAvailabilityState(
  match: CricketMatch,
  dataStatus?: Pick<CricketDataStatus, "degraded" | "unavailableProviders" | "availability"> | null,
  scorecard?: CricketScorecard | null
): { kind: ScorecardAvailabilityKind; label: string } {
  const scorecardHasInnings =
    Boolean(scorecard) &&
    Array.isArray(scorecard?.innings) &&
    (scorecard?.innings.length ?? 0) > 0;
  const matchHasInnings = Array.isArray(match.innings) && match.innings.length > 0;

  if (
    (scorecard?.availability === "AVAILABLE" && scorecardHasInnings) ||
    (!scorecard && match.scorecardAvailable) ||
    (matchHasInnings &&
      scorecard?.availability !== "PENDING" &&
      scorecard?.availability !== "FAILED")
  ) {
    return { kind: "FULL", label: "Full scorecard available" };
  }

  const isDegraded =
    Boolean(dataStatus?.degraded) ||
    (Array.isArray(dataStatus?.unavailableProviders) &&
      dataStatus.unavailableProviders.length > 0) ||
    scorecard?.availability === "FAILED" ||
    scorecard?.availability === "UNAVAILABLE";

  if (
    scorecard?.availability === "PENDING" ||
    dataStatus?.availability === "PENDING" ||
    (!isDegraded &&
      match.primaryProvider === "BIGBALLS" &&
      isActiveCricketStatus(resolveMatchStatus(match)))
  ) {
    return { kind: "UPDATING", label: "Still being updated" };
  }

  if (isDegraded) {
    return { kind: "TEMPORARILY_UNAVAILABLE", label: "Temporarily unavailable" };
  }

  const hasSummary =
    Boolean(getVerifiedResultText(match)) ||
    Boolean(
      match.score &&
        (validRuns(match.score.total) !== null ||
          validRuns(match.score.homeScore) !== null ||
          validRuns(match.score.awayScore) !== null)
    ) ||
    matchHasInnings;

  if (
    (match.primaryProvider === "HIGHLIGHTLY" ||
      scorecard?.availability === "UNAVAILABLE_ON_PROVIDER") &&
    !hasSummary
  ) {
    return { kind: "UNSUPPORTED_PROVIDER", label: "Not provided by available provider" };
  }

  if (hasSummary) {
    return { kind: "SUMMARY_ONLY", label: "Summary only" };
  }

  if (match.primaryProvider === "HIGHLIGHTLY") {
    return { kind: "UNSUPPORTED_PROVIDER", label: "Not provided by available provider" };
  }

  return { kind: "TEMPORARILY_UNAVAILABLE", label: "Temporarily unavailable" };
}

export interface MatchPlayerPerformance {
  name: string;
  playerId: string | null;
  batting: CricketBattingEntry | null;
  bowling: CricketBowlingEntry | null;
}

export interface TeamMatchPerformances {
  team: string;
  players: MatchPlayerPerformance[];
}

/**
 * Aggregates verified per-match batting and bowling performances strictly from
 * returned scorecard innings without fabricating career totals or missing zeros.
 */
export function extractMatchPlayerPerformances(
  innings: CricketInnings[]
): TeamMatchPerformances[] {
  if (!Array.isArray(innings) || innings.length === 0) return [];
  const groupsByTeam = new Map<
    string,
    { team: string; byPlayer: Map<string, MatchPlayerPerformance> }
  >();

  for (const item of innings) {
    const teamName = typeof item?.teamName === "string" ? item.teamName.trim() : "";
    const teamKey = teamName.toLowerCase() || "__unknown__";
    let group = groupsByTeam.get(teamKey);
    if (!group) {
      group = { team: teamName, byPlayer: new Map() };
      groupsByTeam.set(teamKey, group);
    }

    const ensurePlayer = (rawName: string, rawId?: string | null): MatchPlayerPerformance => {
      const cleanName = rawName.trim();
      const playerKey = cleanName.toLowerCase();
      const existing = group!.byPlayer.get(playerKey);
      const cleanId = typeof rawId === "string" && rawId.trim() ? rawId.trim() : null;
      if (existing) {
        if (!existing.playerId && cleanId) existing.playerId = cleanId;
        return existing;
      }
      const created: MatchPlayerPerformance = {
        name: cleanName,
        playerId: cleanId,
        batting: null,
        bowling: null,
      };
      group!.byPlayer.set(playerKey, created);
      return created;
    };

    for (const entry of Array.isArray(item?.batting) ? item.batting : []) {
      if (typeof entry?.player !== "string" || !entry.player.trim()) continue;
      const perf = ensurePlayer(entry.player, entry.playerId);
      if (!perf.batting) perf.batting = entry;
    }

    for (const entry of Array.isArray(item?.bowling) ? item.bowling : []) {
      if (typeof entry?.player !== "string" || !entry.player.trim()) continue;
      const perf = ensurePlayer(entry.player, entry.playerId);
      if (!perf.bowling) perf.bowling = entry;
    }
  }

  return [...groupsByTeam.values()]
    .map((group) => ({ team: group.team, players: [...group.byPlayer.values()] }))
    .filter((group) => group.players.length > 0);
}

/** Display ordinal derived from provider innings numbering when supplied. */
export function getInningsOrdinal(
  innings: Pick<CricketInnings, "inningsNumber"> | null | undefined,
  index: number
): number {
  const supplied = innings?.inningsNumber;
  if (typeof supplied === "number" && Number.isFinite(supplied) && supplied > 0) {
    return Math.floor(supplied);
  }
  return index + 1;
}

/** Team label for an innings, falling back to the display ordinal only. */
export function getInningsTeamLabel(
  innings: CricketInnings | null | undefined,
  index: number
): string {
  const raw = typeof innings?.teamName === "string" ? innings.teamName.trim() : "";
  if (raw && !/^innings\s+\d+$/i.test(raw)) return raw;
  return `Innings ${getInningsOrdinal(innings, index)}`;
}

/** Provider-supplied overs text only; null when absent or blank. */
export function getConfirmedOvers(
  value: string | null | undefined
): string | null {
  return typeof value === "string" && value.trim().length > 0 ? value.trim() : null;
}

export interface MatchSquadPlayer {
  name: string;
  playerId: string | null;
  appearedAsBatter: boolean;
  appearedAsBowler: boolean;
}

export interface MatchSquad {
  team: string;
  players: MatchSquadPlayer[];
}

/**
 * Derives match squads strictly from participants present in the verified
 * scorecard (batting, bowling, fall of wickets and partnerships). This is not
 * a confirmed playing XI and never adds players the provider did not supply.
 */
export function extractMatchSquads(innings: CricketInnings[]): MatchSquad[] {
  if (!Array.isArray(innings) || innings.length === 0) return [];
  interface MutableSquad {
    team: string;
    byKey: Map<string, MatchSquadPlayer>;
  }
  const squads = new Map<string, MutableSquad>();

  const squadFor = (rawTeam: string, index: number): MutableSquad => {
    const team = rawTeam.trim() || `Innings ${index + 1}`;
    const key = team.toLowerCase();
    let squad = squads.get(key);
    if (!squad) {
      squad = { team, byKey: new Map() };
      squads.set(key, squad);
    }
    return squad;
  };

  const playerKey = (name: string, playerId: string | null): string =>
    playerId ? `id:${playerId}` : `name:${name.toLowerCase()}`;

  const addPlayer = (
    squad: MutableSquad,
    rawName: unknown,
    rawId: unknown,
    role: "bat" | "bowl" | "other"
  ) => {
    const name = typeof rawName === "string" ? rawName.trim() : "";
    if (!name) return;
    const playerId = typeof rawId === "string" && rawId.trim() ? rawId.trim() : null;
    let existing: MatchSquadPlayer | undefined;
    for (const candidate of squad.byKey.values()) {
      if (
        (playerId && candidate.playerId === playerId) ||
        candidate.name.toLowerCase() === name.toLowerCase()
      ) {
        existing = candidate;
        break;
      }
    }
    if (!existing) {
      existing = { name, playerId, appearedAsBatter: false, appearedAsBowler: false };
      squad.byKey.set(playerKey(name, playerId), existing);
    } else if (!existing.playerId && playerId) {
      squad.byKey.delete(playerKey(existing.name, null));
      existing.playerId = playerId;
      squad.byKey.set(playerKey(existing.name, playerId), existing);
    }
    if (role === "bat") existing.appearedAsBatter = true;
    if (role === "bowl") existing.appearedAsBowler = true;
  };

  innings.forEach((item, index) => {
    if (!item) return;
    const squad = squadFor(typeof item.teamName === "string" ? item.teamName : "", index);
    for (const entry of Array.isArray(item.batting) ? item.batting : []) {
      addPlayer(squad, entry?.player, entry?.playerId, "bat");
    }
    for (const entry of Array.isArray(item.bowling) ? item.bowling : []) {
      addPlayer(squad, entry?.player, entry?.playerId, "bowl");
    }
    for (const wicket of Array.isArray(item.fallOfWickets) ? item.fallOfWickets : []) {
      addPlayer(squad, wicket?.player, null, "other");
    }
    for (const partnership of Array.isArray(item.partnerships) ? item.partnerships : []) {
      addPlayer(squad, partnership?.batterOne, null, "other");
      addPlayer(squad, partnership?.batterTwo, null, "other");
    }
  });

  return [...squads.values()]
    .map((squad) => ({ team: squad.team, players: [...squad.byKey.values()] }))
    .filter((squad) => squad.players.length > 0);
}

export interface MatchInningsTotalBar {
  label: string;
  value: number;
  detail: string | null;
  inningsIndex: number;
}

/** Chartable innings totals strictly from supplied finite runs. */
export function getInningsTotalBars(innings: CricketInnings[]): MatchInningsTotalBar[] {
  if (!Array.isArray(innings)) return [];
  const bars: MatchInningsTotalBar[] = [];
  innings.forEach((item, index) => {
    if (typeof item?.runs !== "number" || !Number.isFinite(item.runs)) return;
    const wickets =
      typeof item.wickets === "number" && Number.isFinite(item.wickets)
        ? `/${item.wickets}`
        : "";
    const overs = getConfirmedOvers(item.overs);
    bars.push({
      label: getInningsTeamLabel(item, index),
      value: item.runs,
      detail: overs ? `${item.runs}${wickets} · ${overs} ov` : `${item.runs}${wickets}`,
      inningsIndex: index,
    });
  });
  return bars;
}

export interface MatchPlayerBar {
  name: string;
  playerId: string | null;
  value: number;
  team: string | null;
}

/** Chartable batting runs from scorecard rows with supplied finite runs. */
export function getBattingRunBars(innings: CricketInnings[], limit = 5): MatchPlayerBar[] {
  const rows: MatchPlayerBar[] = [];
  if (!Array.isArray(innings)) return rows;
  innings.forEach((item, index) => {
    const team = getInningsTeamLabel(item, index);
    for (const entry of Array.isArray(item?.batting) ? item.batting : []) {
      const name = typeof entry?.player === "string" ? entry.player.trim() : "";
      if (!name || typeof entry.runs !== "number" || !Number.isFinite(entry.runs)) continue;
      rows.push({
        name,
        playerId: typeof entry.playerId === "string" && entry.playerId.trim() ? entry.playerId.trim() : null,
        value: entry.runs,
        team,
      });
    }
  });
  return rows.sort((a, b) => b.value - a.value).slice(0, Math.max(0, limit));
}

/** Chartable bowling wickets from scorecard rows with supplied finite wickets. */
export function getBowlingWicketBars(innings: CricketInnings[], limit = 5): MatchPlayerBar[] {
  const rows: MatchPlayerBar[] = [];
  if (!Array.isArray(innings)) return rows;
  innings.forEach((item, index) => {
    const team = getInningsTeamLabel(item, index);
    for (const entry of Array.isArray(item?.bowling) ? item.bowling : []) {
      const name = typeof entry?.player === "string" ? entry.player.trim() : "";
      if (!name || typeof entry.wickets !== "number" || !Number.isFinite(entry.wickets)) continue;
      rows.push({
        name,
        playerId: typeof entry.playerId === "string" && entry.playerId.trim() ? entry.playerId.trim() : null,
        value: entry.wickets,
        team,
      });
    }
  });
  return rows.sort((a, b) => b.value - a.value).slice(0, Math.max(0, limit));
}

export type PlayerCoverageKey = "careerBatting" | "careerBowling" | "season" | "tournament";

export interface PlayerCoverageItem {
  key: PlayerCoverageKey;
  label: string;
  available: boolean;
}

export function getPlayerCoverageScopeLabel(
  coverage: CricketPlayerCoverage | null | undefined
): string {
  switch (coverage?.statsScope) {
    case "CAREER":
      return "Career statistics coverage";
    case "SEASON":
      return "Season statistics coverage";
    case "TOURNAMENT":
      return "Tournament statistics coverage";
    case "NONE":
      return "No statistics supplied";
    default:
      return "Statistics coverage not supplied";
  }
}

export function getPlayerCoverageItems(
  coverage: CricketPlayerCoverage | null | undefined
): PlayerCoverageItem[] {
  if (!coverage) return [];
  return [
    {
      key: "careerBatting",
      label: "Career batting",
      available: Boolean(coverage.careerBattingAvailable),
    },
    {
      key: "careerBowling",
      label: "Career bowling",
      available: Boolean(coverage.careerBowlingAvailable),
    },
    {
      key: "season",
      label: "Season breakdown",
      available: Boolean(coverage.seasonBreakdownAvailable),
    },
    {
      key: "tournament",
      label: "Tournament breakdown",
      available: Boolean(coverage.tournamentBreakdownAvailable),
    },
  ];
}

export function getPlayerCoverageNote(
  coverage: CricketPlayerCoverage | null | undefined
): string {
  if (!coverage) {
    return "Coverage metadata was not supplied. No career, season or tournament totals are estimated.";
  }
  if (!coverage.providerStatsAvailable) {
    return "No provider career or summary statistics are available. Only Earthpulse-recorded match history may be shown; no totals are fabricated.";
  }
  if (coverage.earthpulseMatchHistoryOnly) {
    return "Only Earthpulse-recorded match history is available. No provider career aggregate is presented as complete.";
  }
  return "Coverage reflects only the statistics supplied by the connected cricket data source. Unsupplied scopes are not estimated.";
}

/** Top real batting returns for the overview. Never adds players or values. */
export function getTopBatting(innings: CricketInnings, limit = 3) {
  return (Array.isArray(innings.batting) ? innings.batting : [])
    .filter((entry) => typeof entry?.player === "string" && entry.player.trim().length > 0)
    .sort((a, b) => (b.runs ?? -1) - (a.runs ?? -1))
    .slice(0, limit);
}

/** Top real bowling returns for the overview. Never adds players or values. */
export function getTopBowling(innings: CricketInnings, limit = 3) {
  return (Array.isArray(innings.bowling) ? innings.bowling : [])
    .filter((entry) => typeof entry?.player === "string" && entry.player.trim().length > 0)
    .sort(
      (a, b) =>
        (b.wickets ?? -1) - (a.wickets ?? -1) ||
        (a.runs ?? Number.MAX_SAFE_INTEGER) - (b.runs ?? Number.MAX_SAFE_INTEGER)
    )
    .slice(0, limit);
}

/** User-facing quota/provider message. Never includes credentials or payloads. */
export function describeCricketFailure(code: string, message: string): string {
  if (code === "CRICKET_PROVIDER_ERROR" || code === "RATE_LIMITED") {
    return "The cricket data quota or rate limit was reached. Last known good data is shown where available.";
  }
  if (code === "CRICKET_PROVIDER_NOT_CONFIGURED") {
    return "Cricket data sources are not configured on the server. No synthetic data is displayed.";
  }
  if (code === "NOT_FOUND") return message;
  if (code === "NETWORK_ERROR" || code === "UNAVAILABLE") {
    return "Live cricket data is temporarily unavailable. No fixtures are being invented.";
  }
  return message;
}

const NAMED_HTML_ENTITIES: Record<string, string> = {
  amp: "&",
  lt: "<",
  gt: ">",
  quot: "\"",
  apos: "'",
  nbsp: " ",
};

/**
 * Single-pass HTML entity decoder for provider plain-text strings such as
 * highlight titles. Never injects HTML and never double-decodes already
 * escaped entities (e.g. `&amp;amp;` -> `&amp;`).
 */
export function decodeHtmlEntities(raw: string | null | undefined): string {
  if (typeof raw !== "string" || raw.length === 0 || !raw.includes("&")) {
    return typeof raw === "string" ? raw : "";
  }
  return raw.replace(/&(#\d+|#x[0-9a-fA-F]+|[a-zA-Z]+);/g, (entity, token: string) => {
    if (token.startsWith("#x") || token.startsWith("#X")) {
      const codePoint = Number.parseInt(token.slice(2), 16);
      return isValidUnicodeCodePoint(codePoint) ? String.fromCodePoint(codePoint) : entity;
    }
    if (token.startsWith("#")) {
      const codePoint = Number.parseInt(token.slice(1), 10);
      return isValidUnicodeCodePoint(codePoint) ? String.fromCodePoint(codePoint) : entity;
    }
    const mapped = NAMED_HTML_ENTITIES[token.toLowerCase()];
    return mapped !== undefined ? mapped : entity;
  });
}

function isValidUnicodeCodePoint(codePoint: number): boolean {
  return (
    Number.isInteger(codePoint) &&
    codePoint > 0 &&
    codePoint <= 0x10ffff &&
    (codePoint < 0xd800 || codePoint > 0xdfff)
  );
}

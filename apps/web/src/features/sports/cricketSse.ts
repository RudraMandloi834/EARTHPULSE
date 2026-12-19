import type {
  CricketEventPayload,
  CricketMatch,
  CricketMatchPhase,
  CricketProviderId,
  CricketScore,
  CricketScoreState,
} from "./cricketTypes";

/**
 * Pure helpers behind the browser EventSource connection. Keeping parsing,
 * deduplication, reconnect policy and merge logic pure makes them testable
 * without a DOM.
 */

export type CricketSseStatus =
  | "idle"
  | "connecting"
  | "connected"
  | "reconnecting"
  | "polling"
  | "unavailable";

export interface CricketConnectedEvent {
  status: string;
  clientId: string;
  timestamp: string;
  heartbeatMs: number;
}

export const MAX_SSE_RECONNECT_ATTEMPTS = 6;
export const SSE_RECONNECT_BASE_MS = 1_000;
export const SSE_RECONNECT_MAX_MS = 30_000;
export const SSE_STABLE_CONNECTION_MS = 30_000;
export const SSE_FALLBACK_POLL_MS = 30_000;
export const MAX_SSE_FALLBACK_POLLS = 5;
export const SSE_MAX_SEEN_IDS = 256;
/**
 * How long a healthy-looking SSE connection may go without a *material*
 * (non-heartbeat) event before the client treats the rendered snapshot as
 * stale and starts a bounded fallback poll. Heartbeats never reset this clock.
 */
export const SSE_MATERIAL_STALE_MS = 45_000;

/**
 * True when a connected SSE stream has not delivered a material match/score
 * event recently enough to trust the currently rendered snapshot. Heartbeats
 * are intentionally ignored. A null {@code lastMaterialEventAtMs} means the
 * socket is up but has only heartbeated, which is treated as stale.
 */
export function isSseDataStale(
  status: CricketSseStatus,
  lastMaterialEventAtMs: number | null,
  nowMs: number,
  staleMs: number = SSE_MATERIAL_STALE_MS
): boolean {
  if (status !== "connected") return false;
  if (lastMaterialEventAtMs === null || Number.isNaN(lastMaterialEventAtMs)) return true;
  return nowMs - lastMaterialEventAtMs >= staleMs;
}


function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function safeJson(raw: string): unknown {
  try {
    return JSON.parse(raw);
  } catch {
    return null;
  }
}

export function parseConnectedEvent(raw: string): CricketConnectedEvent | null {
  const body = safeJson(raw);
  if (!isRecord(body) || typeof body.status !== "string") return null;
  return {
    status: body.status,
    clientId: typeof body.clientId === "string" ? body.clientId : "",
    timestamp: typeof body.timestamp === "string" ? body.timestamp : "",
    heartbeatMs: typeof body.heartbeatMs === "number" ? body.heartbeatMs : 0,
  };
}

export function parseHeartbeatEvent(raw: string): string | null {
  const body = safeJson(raw);
  if (!isRecord(body) || typeof body.timestamp !== "string") return null;
  return body.timestamp;
}

export function parseResyncEvent(raw: string): string | null {
  const body = safeJson(raw);
  if (!isRecord(body)) return null;
  return typeof body.reason === "string" ? body.reason : "resync";
}

const STATUSES = new Set([
  "LIVE",
  "SCHEDULED",
  "COMPLETED",
  "INNINGS_BREAK",
  "DELAYED",
  "INTERRUPTED",
  "STUMPS",
  "ABANDONED",
  "CANCELLED",
  "POSTPONED",
  "NO_RESULT",
  "UNKNOWN",
]);
const FORMATS = new Set([
  "Test",
  "ODI",
  "T20",
  "T20I",
  "First-Class",
  "List A",
  "T10",
  "The Hundred",
  "Domestic T20",
  "Unknown",
]);
const AVAILABILITIES = new Set([
  "AVAILABLE",
  "NOT_STARTED",
  "PENDING",
  "UNAVAILABLE_ON_PROVIDER",
  "FAILED",
  "UNAVAILABLE",
]);
const PHASES = new Set([
  "NOT_STARTED",
  "LIVE",
  "INNINGS_BREAK",
  "RAIN_DELAY",
  "TEA",
  "LUNCH",
  "STUMPS",
  "COMPLETED",
]);

function parsePhase(value: unknown): CricketMatchPhase {
  return typeof value === "string" && PHASES.has(value) ? (value as CricketMatchPhase) : null;
}

function parseScore(value: unknown): CricketScore | null {
  if (!isRecord(value)) return null;
  const total = typeof value.total === "number" && Number.isFinite(value.total) ? value.total : null;
  const wickets =
    typeof value.wickets === "number" && Number.isFinite(value.wickets) ? value.wickets : null;
  const homeScore =
    typeof value.homeScore === "number" && Number.isFinite(value.homeScore) ? value.homeScore : null;
  const awayScore =
    typeof value.awayScore === "number" && Number.isFinite(value.awayScore) ? value.awayScore : null;
  const result = typeof value.result === "string" ? value.result : null;
  const overs = typeof value.overs === "string" ? value.overs : null;
  if (total === null && homeScore === null && awayScore === null && result === null && overs === null) {
    return null;
  }
  return { overs, total, wickets, result, homeScore, awayScore };
}

function parseScoreState(value: unknown): CricketScoreState | null {
  if (!isRecord(value)) return null;
  if (typeof value.inningsId !== "string") return null;
  const runs =
    typeof value.runs === "number" && Number.isFinite(value.runs) ? value.runs : null;
  const wickets =
    typeof value.wickets === "number" && Number.isFinite(value.wickets) ? value.wickets : null;
  const availability = AVAILABILITIES.has(String(value.dataAvailability))
    ? (value.dataAvailability as CricketScoreState["dataAvailability"])
    : "UNAVAILABLE_ON_PROVIDER";
  return {
    inningsId: value.inningsId,
    runs,
    wickets,
    overs: typeof value.overs === "string" ? value.overs : null,
    runRate: typeof value.runRate === "string" ? value.runRate : null,
    target: typeof value.target === "number" ? value.target : null,
    requiredRunRate: typeof value.requiredRunRate === "string" ? value.requiredRunRate : null,
    matchStatus: STATUSES.has(String(value.matchStatus))
      ? (value.matchStatus as CricketScoreState["matchStatus"])
      : "UNKNOWN",
    provider: parseProvider(value.provider),
    providerRecordedAt: typeof value.providerRecordedAt === "string" ? value.providerRecordedAt : null,
    earthpulseFetchedAt: typeof value.earthpulseFetchedAt === "string" ? value.earthpulseFetchedAt : null,
    earthpulseUpdatedAt: typeof value.earthpulseUpdatedAt === "string" ? value.earthpulseUpdatedAt : null,
    dataAvailability: availability,
    battingTeam: typeof value.battingTeam === "string" ? value.battingTeam : null,
    dlsTarget: typeof value.dlsTarget === "number" && Number.isFinite(value.dlsTarget) ? value.dlsTarget : null,
    resultMethod: typeof value.resultMethod === "string" ? value.resultMethod : null,
    inningsNumber:
      typeof value.inningsNumber === "number" && Number.isFinite(value.inningsNumber)
        ? value.inningsNumber
        : null,
    matchPhase: typeof value.matchPhase === "string" ? value.matchPhase : null,
  };
}

export function parseProvider(value: unknown): CricketProviderId | null {
  return value === "BIGBALLS" || value === "HIGHLIGHTLY" ? value : null;
}

/**
 * Parses a named SSE event's data into the compact Phase 4 payload. Malformed
 * or non-material events are ignored rather than turned into fake updates.
 */
export function parseCricketEventPayload(raw: string): CricketEventPayload | null {
  const body = safeJson(raw);
  if (!isRecord(body)) return null;
  if (typeof body.matchId !== "string" || body.matchId.length === 0) return null;
  if (!STATUSES.has(String(body.status))) return null;

  const format = body.format;
  return {
    matchId: body.matchId,
    headline: typeof body.headline === "string" ? body.headline : "",
    format:
      typeof format === "string" && FORMATS.has(format)
        ? (format as CricketEventPayload["format"])
        : null,
    series: typeof body.series === "string" ? body.series : null,
    venue: typeof body.venue === "string" ? body.venue : null,
    scheduledAt: typeof body.scheduledAt === "string" ? body.scheduledAt : null,
    status: body.status as CricketEventPayload["status"],
    score: parseScore(body.score),
    scorecardAvailable: body.scorecardAvailable === true,
    liveState: parseScoreState(body.liveState),
    providerRecordedAt: typeof body.providerRecordedAt === "string" ? body.providerRecordedAt : null,
    fetchedAt: typeof body.fetchedAt === "string" ? body.fetchedAt : null,
    matchPhase: parsePhase(body.matchPhase),
  };
}

/**
 * Bounded duplicate suppression. Event IDs are stable across local delivery
 * and the PostgreSQL NOTIFY hop, so the same id may arrive twice.
 */
export function createEventDeduplicator(maxIds = SSE_MAX_SEEN_IDS) {
  const seen = new Set<string>();
  const order: string[] = [];
  return {
    accept(id: string | null | undefined): boolean {
      if (!id) return true;
      if (seen.has(id)) return false;
      seen.add(id);
      order.push(id);
      while (order.length > maxIds) {
        const oldest = order.shift();
        if (oldest) seen.delete(oldest);
      }
      return true;
    },
    size(): number {
      return seen.size;
    },
  };
}

/**
 * Bounded exponential backoff with jitter for manual SSE reconnects.
 * `random` is injectable so tests are deterministic.
 */
export function nextReconnectDelay(
  attempt: number,
  random: () => number = Math.random,
  baseMs = SSE_RECONNECT_BASE_MS,
  maxMs = SSE_RECONNECT_MAX_MS
): number {
  const safeAttempt = Math.max(0, Math.floor(attempt));
  const exponential = Math.min(maxMs, baseMs * 2 ** safeAttempt);
  const jitter = 0.2;
  const factor = 1 - jitter + random() * jitter * 2;
  return Math.min(maxMs, Math.max(baseMs, Math.round(exponential * factor)));
}

export function buildCricketEventsUrl(lastEventId?: string | null): string {
  if (!lastEventId) return "/api/v1/cricket/events";
  return `/api/v1/cricket/events?lastEventId=${encodeURIComponent(lastEventId)}`;
}

/**
 * Applies a compact SSE payload to a list of matches. Only the affected match
 * object is replaced so memoized cards for other matches keep their identity.
 * A null score in the event never wipes a last-known-good stored score.
 */
export function applyCricketEvent(
  matches: CricketMatch[],
  payload: CricketEventPayload
): CricketMatch[] {
  let changed = false;
  const next = matches.map((match) => {
    if (match.id !== payload.matchId) return match;
    changed = true;
    return {
      ...match,
      headline: payload.headline || match.headline,
      format: payload.format ?? match.format,
      series: payload.series ?? match.series,
      venue: payload.venue ?? match.venue,
      scheduledAt: payload.scheduledAt ?? match.scheduledAt,
      status: payload.status,
      score: payload.score ?? match.score,
      scorecardAvailable: payload.scorecardAvailable || match.scorecardAvailable,
      matchPhase: payload.matchPhase ?? match.matchPhase,
    };
  });
  return changed ? next : matches;
}

/**
 * Applies a compact SSE payload to the three status buckets. The affected
 * match is removed from every bucket and re-inserted under its new status, so
 * a scheduled→live or live→completed transition never creates duplicate
 * cards. Matches absent from all buckets are left for a bounded list re-sync
 * because the compact payload does not carry full team records.
 */
export function applyCricketEventToBuckets(
  buckets: {
    live: CricketMatch[];
    upcoming: CricketMatch[];
    results: CricketMatch[];
  },
  payload: CricketEventPayload
): {
  live: CricketMatch[];
  upcoming: CricketMatch[];
  results: CricketMatch[];
} {
  const all = [...buckets.live, ...buckets.upcoming, ...buckets.results];
  const existing = all.find((match) => match.id === payload.matchId);
  if (!existing) return buckets;

  const updated = applyCricketEvent([existing], payload)[0] ?? existing;
  const without = {
    live: buckets.live.filter((match) => match.id !== updated.id),
    upcoming: buckets.upcoming.filter((match) => match.id !== updated.id),
    results: buckets.results.filter((match) => match.id !== updated.id),
  };

  switch (updated.status) {
    case "LIVE":
    case "INNINGS_BREAK":
    case "DELAYED":
    case "INTERRUPTED":
    case "STUMPS":
      return { ...without, live: [...without.live, updated] };
    case "SCHEDULED":
    case "POSTPONED":
      return { ...without, upcoming: [...without.upcoming, updated] };
    case "COMPLETED":
    case "ABANDONED":
    case "CANCELLED":
    case "NO_RESULT":
      return { ...without, results: [...without.results, updated] };
    default:
      return without;
  }
}

/** True when the event belongs to a tab's status bucket. */
export function eventMatchesStatus(
  payload: CricketEventPayload,
  status: CricketMatch["status"]
): boolean {
  return payload.status === status;
}

import type {
  CricketCompetition,
  CricketFeaturedMatch,
  CricketMatch,
  CricketMatchDetail,
  CricketMatchQuery,
  CricketMatchStatus,
  CricketPlayer,
  CricketProviderId,
  CricketResponse,
  CricketScorecard,
  CricketSeries,
  CricketSquad,
  CricketStanding,
} from "./cricketTypes";

/**
 * Same-origin client for the normalized Spring Boot cricket API.
 *
 * All browser traffic goes through `/api/v1/cricket/*`, which is a Next.js
 * route handler that proxies to the Spring Boot backend server-side. Provider
 * credentials never reach the browser.
 *
 * Requests are deduplicated in-flight and cached briefly. A cache entry is
 * only a bounded convenience: it never invents data and is never used as a
 * substitute for a failed response.
 */

const CRICKET_API_BASE = "/api/v1/cricket";
const DEFAULT_CACHE_TTL_MS = 15_000;
const REQUEST_TIMEOUT_MS = 20_000;

export interface CricketApiFailure {
  ok: false;
  status: number;
  code: string;
  message: string;
}

export interface CricketApiSuccess<T> {
  ok: true;
  response: CricketResponse<T>;
}

export type CricketApiResult<T> = CricketApiSuccess<T> | CricketApiFailure;

interface CacheEntry {
  at: number;
  response: CricketResponse<unknown>;
}

interface InflightEntry {
  controller: AbortController;
  subscribers: Set<symbol>;
  promise: Promise<CricketApiResult<unknown>>;
  abortedByAllConsumers: boolean;
}

const cache = new Map<string, CacheEntry>();
const inflight = new Map<string, InflightEntry>();

const ABORTED_FAILURE: CricketApiFailure = {
  ok: false,
  status: 0,
  code: "ABORTED",
  message: "The cricket request was cancelled.",
};

export function clearCricketApiCaches(): void {
  for (const entry of inflight.values()) {
    entry.abortedByAllConsumers = true;
    entry.controller.abort();
  }
  cache.clear();
  inflight.clear();
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isDataStatus(value: unknown): boolean {
  return (
    isRecord(value) &&
    typeof value.degraded === "boolean" &&
    typeof value.stale === "boolean" &&
    Array.isArray(value.unavailableProviders)
  );
}

function isEnvelope(value: unknown): value is CricketResponse<unknown> {
  if (!isRecord(value) || !isDataStatus(value.dataStatus)) {
    return false;
  }
  if ("data" in value) {
    return true;
  }
  // Backend CricketResponse uses @JsonInclude(NON_NULL), omitting "data" when null for PENDING/EMPTY/UNAVAILABLE responses.
  const status = value.dataStatus as Record<string, unknown>;
  return (
    status.availability === "PENDING" ||
    status.availability === "EMPTY" ||
    status.availability === "UNAVAILABLE" ||
    status.dataFreshness === "UNAVAILABLE"
  );
}

function defaultFailure(status: number): CricketApiFailure {
  if (status === 404) {
    return { ok: false, status, code: "NOT_FOUND", message: "The requested cricket record was not found." };
  }
  if (status === 429) {
    return {
      ok: false,
      status,
      code: "RATE_LIMITED",
      message: "The cricket provider quota has been reached. Cached data is shown where available.",
    };
  }
  if (status === 503) {
    return {
      ok: false,
      status,
      code: "UNAVAILABLE",
      message: "Cricket data is temporarily unavailable. Cached data is shown where available.",
    };
  }
  return {
    ok: false,
    status,
    code: "REQUEST_FAILED",
    message: "Cricket data could not be loaded.",
  };
}

async function readFailure(response: Response): Promise<CricketApiFailure> {
  const fallback = defaultFailure(response.status);
  try {
    const body = (await response.json()) as unknown;
    if (isRecord(body)) {
      const code = typeof body.error === "string" ? body.error : fallback.code;
      const message = typeof body.message === "string" && body.message.trim().length > 0
        ? body.message
        : fallback.message;
      return { ok: false, status: response.status, code, message };
    }
  } catch {
    // Non-JSON error body: use the sanitized default.
  }
  return fallback;
}

function buildQuery(
  params: Record<
    string,
    string | number | boolean | undefined | readonly (string | number | boolean)[]
  >
): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null) continue;
    if (Array.isArray(value)) {
      for (const item of value) {
        if (item === undefined || item === null) continue;
        const text = String(item);
        if (text.length > 0) search.append(key, text);
      }
      continue;
    }
    if (String(value).length > 0) {
      search.set(key, String(value));
    }
  }
  const encoded = search.toString();
  return encoded ? `?${encoded}` : "";
}

async function requestCricketJson<T>(
  path: string,
  options: { signal?: AbortSignal; ttlMs?: number; force?: boolean } = {}
): Promise<CricketApiResult<T>> {
  if (options.signal?.aborted) {
    return ABORTED_FAILURE;
  }

  const ttlMs = options.ttlMs ?? DEFAULT_CACHE_TTL_MS;
  const cached = cache.get(path);
  if (!options.force && cached && Date.now() - cached.at < ttlMs) {
    return { ok: true, response: cached.response as CricketResponse<T> };
  }

  let entry = inflight.get(path);
  if (entry && (entry.abortedByAllConsumers || entry.controller.signal.aborted)) {
    inflight.delete(path);
    entry = undefined;
  }

  if (!entry) {
    const controller = new AbortController();
    const subscribers = new Set<symbol>();
    const createdEntry: InflightEntry = {
      controller,
      subscribers,
      abortedByAllConsumers: false,
      promise: Promise.resolve(ABORTED_FAILURE),
    };

    createdEntry.promise = (async (): Promise<CricketApiResult<unknown>> => {
      const timeout = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
      try {
        const res = await fetch(`${CRICKET_API_BASE}${path}`, {
          method: "GET",
          headers: { Accept: "application/json" },
          cache: "no-store",
          signal: controller.signal,
        });

        if (!res.ok) {
          return await readFailure(res);
        }

        const body = (await res.json()) as unknown;
        if (!isEnvelope(body)) {
          return {
            ok: false,
            status: 502,
            code: "INVALID_RESPONSE",
            message: "The cricket API returned an unexpected response.",
          };
        }

        const response = (
          "data" in body ? body : { ...(body as Record<string, unknown>), data: null }
        ) as CricketResponse<T>;
        const isPending = response.dataStatus?.availability === "PENDING";
        if (!isPending) {
          cache.set(path, { at: Date.now(), response: response as CricketResponse<unknown> });
        }
        return { ok: true, response };
      } catch (error) {
        const aborted = error instanceof Error && error.name === "AbortError";
        if (aborted && !createdEntry.abortedByAllConsumers) {
          return {
            ok: false,
            status: 0,
            code: "NETWORK_ERROR",
            message: "The cricket request timed out.",
          };
        }
        return aborted
          ? ABORTED_FAILURE
          : {
              ok: false,
              status: 0,
              code: "NETWORK_ERROR",
              message: "The cricket API is temporarily unreachable.",
            };
      } finally {
        clearTimeout(timeout);
        if (inflight.get(path) === createdEntry) {
          inflight.delete(path);
        }
      }
    })();

    inflight.set(path, createdEntry);
    entry = createdEntry;
  }

  const consumerToken = Symbol("cricket-api-consumer");
  entry.subscribers.add(consumerToken);

  return new Promise<CricketApiResult<T>>((resolve) => {
    let settled = false;

    const cleanup = () => {
      options.signal?.removeEventListener("abort", onCallerAbort);
      entry!.subscribers.delete(consumerToken);
    };

    const finish = (result: CricketApiResult<T>) => {
      if (settled) return;
      settled = true;
      cleanup();
      resolve(result);
    };

    const onCallerAbort = () => {
      if (settled) return;
      entry!.subscribers.delete(consumerToken);
      if (entry!.subscribers.size === 0) {
        entry!.abortedByAllConsumers = true;
        if (inflight.get(path) === entry) {
          inflight.delete(path);
        }
        entry!.controller.abort();
      }
      finish(ABORTED_FAILURE);
    };

    if (options.signal?.aborted) {
      onCallerAbort();
      return;
    }

    options.signal?.addEventListener("abort", onCallerAbort, { once: true });

    entry!.promise.then(
      (result) => finish(result as CricketApiResult<T>),
      () => finish(defaultFailure(500))
    );
  });
}

export function fetchCricketLive(
  limit = 50,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<CricketApiResult<CricketMatch[]>> {
  return requestCricketJson<CricketMatch[]>(
    `/live${buildQuery({ limit })}`,
    { signal, force: options?.force }
  );
}

/**
 * Featured fixture read (`GET /api/v1/cricket/matches/featured`).
 *
 * Read-only and provider-free: the backend ranks the persisted pool and never
 * triggers provider work. The short client TTL mirrors the backend's 20 s soft
 * featured cache; `data: null` is a legitimate EMPTY/UNAVAILABLE envelope and
 * is never replaced with a fabricated fixture.
 */
export function fetchFeaturedCricketMatch(
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<CricketApiResult<CricketFeaturedMatch | null>> {
  return requestCricketJson<CricketFeaturedMatch | null>(
    "/matches/featured",
    { signal, force: options?.force, ttlMs: 20_000 }
  );
}

export function fetchCricketMatches(
  status?: CricketMatchStatus,
  limit = 50,
  signal?: AbortSignal,
  options?: { force?: boolean; excludeOverdue?: boolean; overdueOnly?: boolean }
): Promise<CricketApiResult<CricketMatch[]>> {
  return requestCricketJson<CricketMatch[]>(
    `/matches${buildQuery({
      status,
      limit,
      excludeOverdue: options?.excludeOverdue,
      overdueOnly: options?.overdueOnly,
    })}`,
    { signal, force: options?.force }
  );
}

/**
 * Server-side discovery query. The Cricket Centre filters already-fetched
 * records locally to avoid extra provider refreshes; this client exists for
 * direct links and future server-paginated views.
 */
export function fetchCricketMatchQuery(
  query: CricketMatchQuery,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<CricketApiResult<CricketMatch[]>> {
  return requestCricketJson<CricketMatch[]>(
    `/matches${buildQuery({
      status: query.status,
      limit: query.limit,
      page: query.page,
      format: query.format,
      from: query.from,
      to: query.to,
      tz: query.tz,
      series: query.series,
      team: query.team,
      category: query.category,
      indiaOnly: query.indiaOnly,
      indiaCategory: query.indiaCategory,
      scope: query.scope,
      q: query.q,
      excludeOverdue: query.excludeOverdue,
      overdueOnly: query.overdueOnly,
    })}`,
    { signal, force: options?.force }
  );
}

export function fetchCricketMatch(
  matchId: string,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<CricketApiResult<CricketMatchDetail>> {
  return requestCricketJson<CricketMatchDetail>(
    `/matches/${encodeURIComponent(matchId)}`,
    { signal, force: options?.force, ttlMs: 10_000 }
  );
}

export function fetchCricketScorecard(
  matchId: string,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<CricketApiResult<CricketScorecard>> {
  return requestCricketJson<CricketScorecard>(
    `/matches/${encodeURIComponent(matchId)}/scorecard`,
    { signal, force: options?.force, ttlMs: 30_000 }
  );
}

export function fetchCricketSeries(
  limit = 50,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<CricketApiResult<CricketSeries[]>> {
  return requestCricketJson<CricketSeries[]>(
    `/series${buildQuery({ limit })}`,
    { signal, force: options?.force, ttlMs: 60_000 }
  );
}

/** Competition discovery derived from persisted matches and series. */
export function fetchCricketCompetitions(
  limit = 50,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<CricketApiResult<CricketCompetition[]>> {
  return requestCricketJson<CricketCompetition[]>(
    `/competitions${buildQuery({ limit })}`,
    { signal, force: options?.force, ttlMs: 60_000 }
  );
}

export function fetchCricketStandings(
  leagueId: string,
  season?: number,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<CricketApiResult<CricketStanding>> {
  return requestCricketJson<CricketStanding>(
    `/standings${buildQuery({ leagueId, season })}`,
    { signal, force: options?.force, ttlMs: 60_000 }
  );
}

/**
 * Player profile read (`GET /api/v1/cricket/players/{playerId}`).
 *
 * Highlightly is the dedicated cricket player source, so no provider is passed
 * by default. `matchId` adds the provider's match-specific figures for that
 * player; unsupported values stay absent rather than being zeroed.
 */
export function fetchCricketPlayer(
  playerId: string,
  provider?: CricketProviderId,
  signal?: AbortSignal,
  options?: { matchId?: string | null; force?: boolean }
): Promise<CricketApiResult<CricketPlayer>> {
  return requestCricketJson<CricketPlayer>(
    `/players/${encodeURIComponent(playerId)}${buildQuery({
      provider,
      matchId: options?.matchId ?? undefined,
    })}`,
    { signal, ttlMs: 60_000, force: options?.force }
  );
}

/**
 * Match squads (`GET /api/v1/cricket/matches/{matchId}/squads`).
 *
 * Served from the persisted provider payload; the browser never triggers a
 * provider call. A squad is labelled `MATCH_SQUAD` or `TEAM_ROSTER` and is
 * never presented as a confirmed playing XI.
 */
export function fetchCricketPlayerSquads(
  matchId: string,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<CricketApiResult<CricketSquad | null>> {
  return requestCricketJson<CricketSquad | null>(
    `/matches/${encodeURIComponent(matchId)}/squads`,
    { signal, ttlMs: 30_000, force: options?.force }
  );
}

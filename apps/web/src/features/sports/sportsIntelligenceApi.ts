import type {
  SportsNewsCard,
  SportsSpotlightFeedResponse,
  SportsSpotlightItem,
} from "./sportsIntelligenceTypes";

/**
 * Same-origin client for the unified Sports Spotlight API.
 *
 * The browser never talks to a sports provider or to the crawler directly:
 * `/api/v1/sports/spotlight` is a Next.js route handler that proxies the
 * read-only Spring Boot endpoint, which is itself cached server-side. Requests
 * are deduplicated in-flight and cached briefly, so a carousel rotation never
 * produces network traffic — only an explicit refresh does.
 */

const SPORTS_API_BASE = "/api/v1/sports";
const DEFAULT_CACHE_TTL_MS = 30_000;
export const SPORTS_SPOTLIGHT_STALE_CACHE_TTL_MS = 5 * 60_000;
export const SPORTS_SPOTLIGHT_REQUEST_TIMEOUT_MS = 6_000;
export const SPORTS_SPOTLIGHT_LIMIT = 12;

export interface SportsApiFailure {
  ok: false;
  status: number;
  code: string;
  message: string;
}

export interface SportsApiSuccess {
  ok: true;
  response: SportsSpotlightFeedResponse;
  /** True when served from a stale cache entry while fresh data is unavailable. */
  stale?: boolean;
  /** Background revalidation promise when a stale cached entry was served. */
  revalidating?: Promise<SportsApiResult>;
}

export type SportsApiResult = SportsApiSuccess | SportsApiFailure;

interface CacheEntry {
  at: number;
  response: SportsSpotlightFeedResponse;
}

interface InflightEntry {
  controller: AbortController;
  subscribers: Set<symbol>;
  promise: Promise<SportsApiResult>;
  background: boolean;
  abortedByAll: boolean;
}

const cache = new Map<string, CacheEntry>();
const inflight = new Map<string, InflightEntry>();

const ABORTED_FAILURE: SportsApiFailure = {
  ok: false,
  status: 0,
  code: "ABORTED",
  message: "The sports intelligence request was cancelled.",
};

const TIMEOUT_FAILURE: SportsApiFailure = {
  ok: false,
  status: 0,
  code: "TIMEOUT",
  message: "The sports intelligence request timed out.",
};

const NETWORK_FAILURE: SportsApiFailure = {
  ok: false,
  status: 0,
  code: "NETWORK_ERROR",
  message: "The sports intelligence API is temporarily unreachable.",
};

export function clearSportsApiCaches(): void {
  for (const entry of inflight.values()) {
    entry.abortedByAll = true;
    entry.controller.abort();
  }
  cache.clear();
  inflight.clear();
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isNewsCard(value: unknown): value is SportsNewsCard {
  return (
    isRecord(value) &&
    typeof value.id === "string" &&
    typeof value.title === "string" &&
    typeof value.url === "string"
  );
}

function isSpotlightItem(value: unknown): value is SportsSpotlightItem {
  return isRecord(value) && typeof value.type === "string" && typeof value.key === "string";
}

/**
 * Validates the backend envelope. Unknown or malformed entries are dropped
 * rather than rendered, so a partial upstream response can never produce a
 * half-populated card.
 */
export function parseSportsSpotlightFeed(payload: unknown): SportsSpotlightFeedResponse | null {
  if (!isRecord(payload)) return null;
  const rawItems = Array.isArray(payload.items) ? payload.items : [];
  const items: SportsSpotlightItem[] = [];
  for (const raw of rawItems) {
    if (!isSpotlightItem(raw)) continue;
    const news = isRecord(raw.news) && isNewsCard(raw.news) ? raw.news : null;
    items.push({ ...(raw as unknown as SportsSpotlightItem), news });
  }
  const meta = isRecord(payload.meta)
    ? {
        verifiedSportsArticlesAvailable:
          typeof payload.meta.verifiedSportsArticlesAvailable === "number"
            ? payload.meta.verifiedSportsArticlesAvailable
            : 0,
        newsConsidered:
          typeof payload.meta.newsConsidered === "number" ? payload.meta.newsConsidered : 0,
        newsCardsIncluded:
          typeof payload.meta.newsCardsIncluded === "number" ? payload.meta.newsCardsIncluded : 0,
        matchesIncluded:
          typeof payload.meta.matchesIncluded === "number" ? payload.meta.matchesIncluded : 0,
        candidatesWindow:
          typeof payload.meta.candidatesWindow === "number" ? payload.meta.candidatesWindow : 0,
        cricketAvailable: payload.meta.cricketAvailable === true,
        notice: typeof payload.meta.notice === "string" ? payload.meta.notice : null,
      }
    : null;

  return {
    status: typeof payload.status === "string" ? payload.status : "UNKNOWN",
    generatedAt: typeof payload.generatedAt === "string" ? payload.generatedAt : null,
    cacheState: typeof payload.cacheState === "string" ? payload.cacheState : null,
    items,
    meta,
  };
}

function startRequest(path: string): InflightEntry {
  const controller = new AbortController();
  let timedOut = false;
  const timeout = setTimeout(() => {
    timedOut = true;
    controller.abort();
  }, SPORTS_SPOTLIGHT_REQUEST_TIMEOUT_MS);
  const entry: InflightEntry = {
    controller,
    subscribers: new Set<symbol>(),
    promise: Promise.resolve(ABORTED_FAILURE),
    background: false,
    abortedByAll: false,
  };
  entry.promise = (async (): Promise<SportsApiResult> => {
    try {
      const response = await fetch(`${SPORTS_API_BASE}${path}`, {
        method: "GET",
        headers: { Accept: "application/json" },
        cache: "no-store",
        signal: controller.signal,
      });
      if (!response.ok) {
        return {
          ok: false,
          status: response.status,
          code: response.status === 404 ? "NOT_FOUND" : "REQUEST_FAILED",
          message: "Sports intelligence is temporarily unavailable.",
        };
      }
      const payload = (await response.json()) as unknown;
      const parsed = parseSportsSpotlightFeed(payload);
      if (!parsed) {
        return {
          ok: false,
          status: 502,
          code: "INVALID_RESPONSE",
          message: "The sports intelligence API returned an unexpected response.",
        };
      }
      // Never cache an empty envelope: a transient empty response must not
      // suppress the next refresh for the whole cache window.
      if (parsed.items.length > 0) {
        cache.set(path, { at: Date.now(), response: parsed });
      }
      return { ok: true, response: parsed };
    } catch {
      if (timedOut) return { ...TIMEOUT_FAILURE };
      if (entry.abortedByAll || controller.signal.aborted) return { ...ABORTED_FAILURE };
      return { ...NETWORK_FAILURE };
    } finally {
      clearTimeout(timeout);
      if (inflight.get(path) === entry) inflight.delete(path);
    }
  })();
  inflight.set(path, entry);
  return entry;
}

function subscribe(
  path: string,
  entry: InflightEntry,
  signal?: AbortSignal
): Promise<SportsApiResult> {
  if (signal?.aborted) return Promise.resolve({ ...ABORTED_FAILURE });
  const token = Symbol("sports-api-consumer");
  entry.subscribers.add(token);
  return new Promise<SportsApiResult>((resolve) => {
    let settled = false;
    const cleanup = () => {
      entry.subscribers.delete(token);
      signal?.removeEventListener("abort", onAbort);
    };
    const finish = (result: SportsApiResult) => {
      if (settled) return;
      settled = true;
      cleanup();
      resolve(result);
    };
    const onAbort = () => {
      if (settled) return;
      entry.subscribers.delete(token);
      if (!entry.background && entry.subscribers.size === 0) {
        entry.abortedByAll = true;
        if (inflight.get(path) === entry) inflight.delete(path);
        entry.controller.abort();
      }
      finish({ ...ABORTED_FAILURE });
    };
    signal?.addEventListener("abort", onAbort, { once: true });
    if (signal?.aborted) {
      onAbort();
      return;
    }
    entry.promise.then(
      (result) => finish(result),
      () => finish({ ...NETWORK_FAILURE })
    );
  });
}

function attachBackgroundAbort(entry: InflightEntry, path: string, signal?: AbortSignal): void {
  if (!signal) return;
  const onAbort = () => {
    if (entry.subscribers.size > 0) return;
    if (inflight.get(path) === entry) inflight.delete(path);
    entry.abortedByAll = true;
    entry.controller.abort();
  };
  signal.addEventListener("abort", onAbort, { once: true });
  void entry.promise.then(() => {
    signal.removeEventListener("abort", onAbort);
  });
}

/**
 * Reads the unified sports feed. `limit` is bounded by the backend (1–20).
 *
 * - Fresh cache entries (<30 s) are returned without network traffic.
 * - Expired entries younger than the stale window are served immediately as
 *   `stale: true` while a background revalidation runs (stale-while-revalidate).
 * - Concurrent callers share one in-flight request; aborting one caller only
 *   cancels the network request when no other consumer still needs it.
 * - A bounded timeout turns a stalled upstream into a clean failure, and a
 *   stale cached feed can be returned as a last-known-good fallback.
 */
export async function fetchSportsSpotlight(
  limit: number = SPORTS_SPOTLIGHT_LIMIT,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<SportsApiResult> {
  const bounded = Math.max(1, Math.min(20, Math.round(limit)));
  const path = `/spotlight?limit=${bounded}`;

  if (signal?.aborted) {
    return { ...ABORTED_FAILURE };
  }

  if (!options?.force) {
    const cached = cache.get(path);
    if (cached) {
      const age = Date.now() - cached.at;
      if (age < DEFAULT_CACHE_TTL_MS) {
        return { ok: true, response: cached.response };
      }
      if (age < SPORTS_SPOTLIGHT_STALE_CACHE_TTL_MS) {
        let entry = inflight.get(path);
        if (!entry || entry.abortedByAll || entry.controller.signal.aborted) {
          entry = startRequest(path);
          entry.background = true;
          attachBackgroundAbort(entry, path, signal);
        }
        const revalidating = entry.promise;
        return {
          ok: true,
          response: cached.response,
          stale: true,
          revalidating,
        };
      }
    }
  }

  let entry = inflight.get(path);
  if (!entry || entry.abortedByAll || entry.controller.signal.aborted) {
    entry = startRequest(path);
  }
  const result = await subscribe(path, entry, signal);
  if (result.ok) return result;
  if (result.code === "ABORTED") return result;

  // Stale-if-error: keep valid last-known-good data usable rather than
  // discarding it on a transient failure, clearly marked as stale.
  const stale = cache.get(path);
  if (stale && Date.now() - stale.at < SPORTS_SPOTLIGHT_STALE_CACHE_TTL_MS) {
    return { ok: true, response: stale.response, stale: true };
  }
  return result;
}

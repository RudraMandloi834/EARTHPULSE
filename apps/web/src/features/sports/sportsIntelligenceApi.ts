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
const REQUEST_TIMEOUT_MS = 20_000;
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
}

export type SportsApiResult = SportsApiSuccess | SportsApiFailure;

interface CacheEntry {
  at: number;
  response: SportsSpotlightFeedResponse;
}

const cache = new Map<string, CacheEntry>();
const inflight = new Map<string, Promise<SportsApiResult>>();

export function clearSportsApiCaches(): void {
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

/**
 * Reads the unified sports feed. `limit` is bounded by the backend (1–20).
 */
export function fetchSportsSpotlight(
  limit: number = SPORTS_SPOTLIGHT_LIMIT,
  signal?: AbortSignal,
  options?: { force?: boolean }
): Promise<SportsApiResult> {
  const bounded = Math.max(1, Math.min(20, Math.round(limit)));
  const path = `/spotlight?limit=${bounded}`;

  if (!options?.force) {
    const cached = cache.get(path);
    if (cached && Date.now() - cached.at < DEFAULT_CACHE_TTL_MS) {
      return Promise.resolve({ ok: true, response: cached.response });
    }
  }

  const existing = inflight.get(path);
  if (existing) return existing;

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS);
  const onAbort = () => controller.abort();
  signal?.addEventListener("abort", onAbort, { once: true });

  let promise: Promise<SportsApiResult>;
  const token: { promise: Promise<SportsApiResult> | null } = { promise: null };
  promise = (async (): Promise<SportsApiResult> => {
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
      cache.set(path, { at: Date.now(), response: parsed });
      return { ok: true, response: parsed };
    } catch {
      return {
        ok: false,
        status: 0,
        code: "NETWORK_ERROR",
        message: "The sports intelligence API is temporarily unreachable.",
      };
    } finally {
      clearTimeout(timeout);
      signal?.removeEventListener("abort", onAbort);
      if (inflight.get(path) === token.promise) inflight.delete(path);
    }
  })();

  token.promise = promise;
  inflight.set(path, promise);
  return promise;
}

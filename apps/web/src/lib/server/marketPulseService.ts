import {
  MARKET_COUNTRIES,
  resolveHonestFreshnessLabel,
  resolveMarketCountry,
  TROY_OUNCE_IN_GRAMS,
  type MarketAttributionLinkDto,
  type MarketCountryOption,
  type MarketDataStatus,
  type MarketFreshnessLabel,
  type MarketHistoryPoint,
  type MarketPriceItemDto,
  type MarketPulseResponseDto,
  type MarketStatusBadge,
} from "@/features/market/marketPulseTypes";

export const GLOBAL_SPOT_CACHE_TTL_MS = 30 * 1000; // 30 seconds (matches Gold-API live cadence)
export const MANUAL_REFRESH_COOLDOWN_MS = 5 * 1000; // Minimum 5s guard against rapid manual clicks
export const RETAIL_CHECK_INTERVAL_MS = 5 * 60 * 1000; // 5 minutes for permitted Indian retail jeweller APIs
export const RETAIL_MANUAL_COOLDOWN_MS = 30 * 1000; // 30s min guard on manual retail API checks
// Nebula Metals publishes twice per weekday (Indian market sessions), not every few minutes.
// A 2-hour TTL keeps displayed city rates reasonably current while avoiding needless prepaid credit use.
export const NEBULA_CACHE_TTL_MS = 2 * 60 * 60 * 1000;
export const NEBULA_CITIES_CACHE_TTL_MS = 6 * 60 * 60 * 1000; // 6 hours for free /metals/cities list
// NOTE: manual refresh no longer bypasses the Nebula data TTL — it reuses valid cached Gold/Silver rates.
export const NEBULA_RATE_LIMIT_BACKOFF_MS = 5 * 60 * 1000; // 5m cooldown after HTTP 429 or auth/credit failure
// Persistent-cache note: the Market Pulse / Nebula caches below are in-process, per Node server instance.
// A cold start or an additional server instance begins with an empty cache and may issue at most one
// Gold + one Silver provider request on its first India market request. No shared/persistent cache store
// is configured for the web tier (the Postgres instance is the system of record, not a market cache),
// so multi-instance deployments inherit this per-instance limitation. Within one instance, concurrent
// requests share a single in-flight refresh (see __earthpulseNebulaInFlight / __earthpulseMarketInFlight).
export const INDIA_PETROLEUM_CACHE_TTL_MS = 5 * 60 * 1000; // 5 minutes (matches CDN cache guidance; avoids 429)
export const INDIA_PETROLEUM_CITIES_CACHE_TTL_MS = 6 * 60 * 60 * 1000; // 6 hours for /v1/cities
export const INDIA_PETROLEUM_MANUAL_COOLDOWN_MS = 30 * 1000; // 30s min guard on manual fuel refreshes
export const INDIA_PETROLEUM_RATE_LIMIT_BACKOFF_MS = 5 * 60 * 1000; // 5m cooldown after HTTP 429
export const FRANCE_FUEL_CACHE_TTL_MS = 10 * 60 * 1000; // 10 minutes (station-average national feed)
export const FRANCE_FUEL_MANUAL_COOLDOWN_MS = 30 * 1000; // 30s min guard on manual France fuel refreshes
export const MARKET_PULSE_CACHE_TTL_MS = GLOBAL_SPOT_CACHE_TTL_MS;
export const FX_RATE_CACHE_TTL_MS = 60 * 60 * 1000; // 60 minutes (respects daily open.er-api.com cadence)
// Freshness thresholds are derived from the provider's own quote/publication timestamp, never from
// the frontend polling interval. A successful HTTP 200 with an old quote must not be labelled LIVE.
export const SPOT_QUOTE_STALE_MS = 15 * 60 * 1000; // Gold-API normally refreshes every few seconds
export const FX_QUOTE_STALE_MS = 48 * 60 * 60 * 1000; // ExchangeRate-API Open Access refreshes daily
export const RETAIL_QUOTE_STALE_MS = 72 * 60 * 60 * 1000; // tolerate the Friday-close → Monday-open gap
export const FUEL_SOURCE_STALE_MS = 48 * 60 * 60 * 1000; // India Petroleum API / France feed fetch age
export const FUEL_PUBLICATION_STALE_MS = 72 * 60 * 60 * 1000; // allow a long weekend without a new daily table
// Structured, deduplicated operational warnings. No external monitoring service is introduced;
// these logs are the hook for log-based alerting (and every response also exposes status/badges).
const MARKET_ANOMALY_LOG_INTERVAL_MS = 15 * 60 * 1000;
const UPSTREAM_TIMEOUT_MS = 6500;
const TRANSIENT_RETRY_DELAY_MS = 250;

const NEBULA_BASE_URL = "https://workspace.nebulaapi.com";
const NEBULA_CITIES_URL = `${NEBULA_BASE_URL}/metals/cities`;
const NEBULA_GOLD_URL = `${NEBULA_BASE_URL}/gold_price`;
const NEBULA_SILVER_URL = `${NEBULA_BASE_URL}/silver_price`;
const NEBULA_BROWSER_UA =
  "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

const INDIA_PETROLEUM_BASE_URL = "https://india-petroleum-api.vercel.app";
const INDIA_PETROLEUM_CITIES_URL = `${INDIA_PETROLEUM_BASE_URL}/v1/cities`;
const INDIA_PETROLEUM_LATEST_URL = `${INDIA_PETROLEUM_BASE_URL}/v1/prices/latest`;
const FRANCE_FUEL_BASE_URL = "https://data.economie.gouv.fr";
const FRANCE_FUEL_AVG_URL =
  `${FRANCE_FUEL_BASE_URL}/api/explore/v2.1/catalog/datasets/prix-des-carburants-en-france-flux-instantane-v2/records?select=avg(gazole_prix)%20as%20diesel_eur,avg(sp95_prix)%20as%20sp95_eur,max(gazole_maj)%20as%20diesel_updated,max(sp95_maj)%20as%20petrol_updated&limit=1`;
const GOLD_API_XAU_URL = "https://api.gold-api.com/price/XAU";
const GOLD_API_XAG_URL = "https://api.gold-api.com/price/XAG";
const OPEN_ER_USD_URL = "https://open.er-api.com/v6/latest/USD";

const GOLD_API_DIRECT_CURRENCIES = new Set([
  "USD",
  "INR",
  "GBP",
  "EUR",
  "JPY",
  "SGD",
  "AUD",
  "CAD",
]);

export const DEFAULT_INDIA_CITIES = [
  "Delhi",
  "Mumbai",
  "Chennai",
  "Kolkata",
  "Bengaluru",
  "Hyderabad",
  "Pune",
  "Ahmedabad",
];

export const INDIA_PETROLEUM_METRO_CITIES = [
  "Delhi",
  "Mumbai",
  "Chennai",
  "Kolkata",
];

export type MarketFetchLike = (
  input: string | URL,
  init?: RequestInit
) => Promise<Response>;

interface CachedMarketEntry {
  data: MarketPulseResponseDto;
  cachedAtMs: number;
}

interface CachedFxEntry {
  rates: Record<string, number>;
  updatedAtIso: string;
  cachedAtMs: number;
  timestampVerified: boolean;
}

interface CachedSpotBaseEntry {
  xauUsdOz: number;
  xagUsdOz: number;
  xauUpdatedIso: string | null;
  xagUpdatedIso: string | null;
  cachedAtMs: number;
}

interface CachedDirectSpotEntry {
  currencyCode: string;
  xauPricePerOz: number;
  xagPricePerOz: number;
  exchangeRate: number | null;
  xauUpdatedIso: string | null;
  xagUpdatedIso: string | null;
  cachedAtMs: number;
}

export interface ParsedRetailJewellerRates {
  providerName: string;
  providerUrl: string | null;
  gold24kPer10g: number | null;
  gold22kPer10g: number | null;
  silverPerKg: number | null;
  updatedAtIso: string | null;
  silverUpdatedAtIso?: string | null;
  dataDate?: string | null;
  confidence?: string | null;
  cityAdjustmentSource?: string | null;
  city: string | null;
  isCityScoped: boolean;
  gstIncluded: boolean | null;
  makingChargesIncluded: boolean;
  goldFromCache?: boolean;
  silverFromCache?: boolean;
  goldStale?: boolean;
  silverStale?: boolean;
}

interface CachedRetailEntry {
  data: ParsedRetailJewellerRates;
  checkedAtMs: number;
}

interface CachedMetalsEntry {
  gold24k: MarketPriceItemDto;
  gold22k: MarketPriceItemDto;
  silver: MarketPriceItemDto;
  crudeOil: MarketPriceItemDto | null;
  cityMap: Record<
    string,
    {
      gold24k?: MarketPriceItemDto;
      gold22k?: MarketPriceItemDto;
      silver?: MarketPriceItemDto;
    }
  >;
  updatedAtIso: string | null;
  providerName: string;
  attributions: MarketAttributionLinkDto[];
  cachedAtMs: number;
}

interface ParsedFuelCityRates {
  city: string;
  petrol: number | null;
  petrolChange: number | null;
  petrolChangePct: number | null;
  petrolHistory: MarketHistoryPoint[];
  diesel: number | null;
  dieselChange: number | null;
  dieselChangePct: number | null;
  dieselHistory: MarketHistoryPoint[];
  petrolChangeDate: string | null;
  dieselChangeDate: string | null;
  updatedAtIso: string | null;
  dataDate: string | null;
}

interface CachedFuelCatalog {
  byCity: Map<string, ParsedFuelCityRates>;
  supportedCities: string[];
  updatedAtIso: string | null;
  dataDate: string | null;
  attributionNote: string | null;
  cachedAtMs: number;
}

interface CachedFuelCitiesList {
  cities: string[];
  cachedAtMs: number;
}

interface CachedFranceFuelEntry {
  petrolEur: number | null;
  dieselEur: number | null;
  petrolUpdatedIso: string | null;
  dieselUpdatedIso: string | null;
  updatedAtIso: string | null;
  cachedAtMs: number;
}

interface CachedNebulaGoldCityEntry {
  gold24kPer10g: number | null;
  gold22kPer10g: number | null;
  city: string | null;
  level: string | null;
  isCityScoped: boolean;
  dataDate: string | null;
  updatedAtIso: string | null;
  confidence: string | null;
  cityAdjustmentSource: string | null;
  gstIncluded: boolean | null;
  engineStale: boolean;
  checkedAtMs: number;
}

interface CachedNebulaSilverEntry {
  silverPerKg: number | null;
  level: string | null;
  isCityScoped: boolean;
  dataDate: string | null;
  updatedAtIso: string | null;
  confidence: string | null;
  gstIncluded: boolean | null;
  engineStale: boolean;
  checkedAtMs: number;
}

interface CachedNebulaCitiesList {
  cities: string[];
  cachedAtMs: number;
}

const globalMarketState = globalThis as unknown as {
  __earthpulseMarketCache?: Map<string, CachedMarketEntry>;
  __earthpulseMarketInFlight?: Map<string, Promise<MarketPulseServiceResult>>;
  __earthpulseFxCache?: CachedFxEntry | null;
  __earthpulseFxInFlight?: Promise<FxCatalogLookupResult | null> | null;
  __earthpulseSpotBaseCache?: CachedSpotBaseEntry | null;
  __earthpulseSpotBaseInFlight?: Promise<SpotBaseLookupResult | null> | null;
  __earthpulseSpotDirectCache?: Map<string, CachedDirectSpotEntry>;
  __earthpulseSpotDirectInFlight?: Map<string, Promise<DirectSpotLookupResult>>;
  __earthpulseRetailCache?: CachedRetailEntry | null;
  __earthpulseRetailInFlight?: Promise<RetailLookupResult> | null;
  __earthpulseNebulaGoldCache?: Map<string, CachedNebulaGoldCityEntry>;
  __earthpulseNebulaSilverCache?: CachedNebulaSilverEntry | null;
  __earthpulseNebulaCitiesCache?: CachedNebulaCitiesList | null;
  __earthpulseNebulaInFlight?: Map<string, Promise<RetailLookupResult>>;
  __earthpulseNebulaRateLimitedUntilMs?: number;
  __earthpulseNebulaAuthBlocked?: { message: string; untilMs: number } | null;
  __earthpulsePetroleumFuelCache?: CachedFuelCatalog | null;
  __earthpulsePetroleumFuelInFlight?: Promise<void> | null;
  __earthpulsePetroleumCitiesCache?: CachedFuelCitiesList | null;
  __earthpulsePetroleumRateLimitedUntilMs?: number;
  __earthpulseFranceFuelCache?: CachedFranceFuelEntry | null;
  __earthpulseFranceFuelInFlight?: Promise<void> | null;
  __earthpulseFranceRateLimitedUntilMs?: number;
  __earthpulseSpotMetalsCache?: Map<string, CachedMetalsEntry>;
  __earthpulseMarketAnomalyLog?: Map<string, number>;
  __earthpulseMarketFetchImpl?: MarketFetchLike | null;
};

function getMarketCache(): Map<string, CachedMarketEntry> {
  if (!globalMarketState.__earthpulseMarketCache) {
    globalMarketState.__earthpulseMarketCache = new Map();
  }
  return globalMarketState.__earthpulseMarketCache;
}

function getInFlightMap(): Map<string, Promise<MarketPulseServiceResult>> {
  if (!globalMarketState.__earthpulseMarketInFlight) {
    globalMarketState.__earthpulseMarketInFlight = new Map();
  }
  return globalMarketState.__earthpulseMarketInFlight;
}

export function setMarketFetchImplForTest(impl: MarketFetchLike | null): void {
  globalMarketState.__earthpulseMarketFetchImpl = impl;
}

export function clearMarketPulseCaches(): void {
  globalMarketState.__earthpulseMarketCache?.clear();
  globalMarketState.__earthpulseMarketInFlight?.clear();
  globalMarketState.__earthpulseFxCache = null;
  globalMarketState.__earthpulseFxInFlight = null;
  globalMarketState.__earthpulseSpotBaseCache = null;
  globalMarketState.__earthpulseSpotBaseInFlight = null;
  globalMarketState.__earthpulseSpotDirectCache?.clear();
  globalMarketState.__earthpulseSpotDirectInFlight?.clear();
  globalMarketState.__earthpulseRetailCache = null;
  globalMarketState.__earthpulseRetailInFlight = null;
  globalMarketState.__earthpulseNebulaGoldCache?.clear();
  globalMarketState.__earthpulseNebulaSilverCache = null;
  globalMarketState.__earthpulseNebulaCitiesCache = null;
  globalMarketState.__earthpulseNebulaInFlight?.clear();
  globalMarketState.__earthpulseNebulaRateLimitedUntilMs = 0;
  globalMarketState.__earthpulseNebulaAuthBlocked = null;
  globalMarketState.__earthpulsePetroleumFuelCache = null;
  globalMarketState.__earthpulsePetroleumFuelInFlight = null;
  globalMarketState.__earthpulsePetroleumCitiesCache = null;
  globalMarketState.__earthpulsePetroleumRateLimitedUntilMs = 0;
  globalMarketState.__earthpulseFranceFuelCache = null;
  globalMarketState.__earthpulseFranceFuelInFlight = null;
  globalMarketState.__earthpulseFranceRateLimitedUntilMs = 0;
  globalMarketState.__earthpulseSpotMetalsCache?.clear();
  globalMarketState.__earthpulseMarketAnomalyLog?.clear();
}

/**
 * Emits at most one structured warning per event/city every 15 minutes so stale-data conditions
 * are alertable without flooding logs on every 30-second client poll.
 */
function logMarketAnomaly(event: string, meta: Record<string, unknown>): void {
  const key = `${event}:${String(meta.city ?? meta.provider ?? "global")}`;
  const nowMs = Date.now();
  const store =
    globalMarketState.__earthpulseMarketAnomalyLog ??
    (globalMarketState.__earthpulseMarketAnomalyLog = new Map());
  const lastLoggedMs = store.get(key) ?? 0;
  if (nowMs - lastLoggedMs < MARKET_ANOMALY_LOG_INTERVAL_MS) return;
  store.set(key, nowMs);
  console.warn(
    `[earthpulse] market_anomaly ${JSON.stringify({ event, ...meta, at: new Date(nowMs).toISOString() })}`
  );
}

function resolveNebulaErrorReason(status: number, body: unknown): { message: string; isAuthOrCredit: boolean } {
  const rec = asRecord(body);
  const rawMsg = typeof rec?.message === "string" ? rec.message.trim() : "";
  if (status === 401) {
    return {
      isAuthOrCredit: true,
      message: "Nebula Metals authentication failed — verify NEBULA_API_KEY",
    };
  }
  if (status === 403) {
    const low = rawMsg.toLowerCase();
    if (low.includes("credit") || low.includes("limit") || low.includes("exceeded")) {
      return {
        isAuthOrCredit: true,
        message: "Nebula Metals credits exhausted or plan inactive",
      };
    }
    return {
      isAuthOrCredit: true,
      message: "Nebula Metals access denied — verify NEBULA_API_KEY plan",
    };
  }
  if (status === 400) {
    return {
      isAuthOrCredit: false,
      message: "Price unavailable for this city.",
    };
  }
  return {
    isAuthOrCredit: false,
    message: `Nebula Metals error (HTTP ${status})`,
  };
}

function parseRetryAfterMs(res: Response, fallbackMs = NEBULA_RATE_LIMIT_BACKOFF_MS): number {
  const raw = res.headers?.get?.("retry-after")?.trim();
  if (!raw) return fallbackMs;
  const seconds = Number(raw);
  if (Number.isFinite(seconds) && seconds > 0) {
    return Math.min(30 * 60 * 1000, Math.max(30 * 1000, Math.round(seconds * 1000)));
  }
  const dateMs = Date.parse(raw);
  if (Number.isFinite(dateMs) && dateMs > Date.now()) {
    return Math.min(30 * 60 * 1000, Math.max(30 * 1000, dateMs - Date.now()));
  }
  return fallbackMs;
}

async function fetchWithBoundedRetry(
  url: string,
  headers?: Record<string, string>
): Promise<Response> {
  let attempt = 0;
  while (true) {
    attempt += 1;
    try {
      const res = await fetchWithTimeout(url, headers);
      // Never retry client, auth, or rate-limit errors (400/401/403/404/429)
      if (res.ok || res.status < 500 || attempt >= 2) {
        return res;
      }
    } catch (err) {
      if (attempt >= 2) throw err;
    }
    const backoffMs = Math.min(TRANSIENT_RETRY_DELAY_MS * 2 ** (attempt - 1), 2_000);
    await new Promise((r) => setTimeout(r, backoffMs));
  }
}

async function fetchWithTimeout(
  url: string,
  headers?: Record<string, string>
): Promise<Response> {
  const impl = globalMarketState.__earthpulseMarketFetchImpl ?? fetch;
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), UPSTREAM_TIMEOUT_MS);
  try {
    return await impl(url, {
      method: "GET",
      headers: {
        Accept: "application/json",
        ...headers,
      },
      cache: "no-store",
      signal: controller.signal,
    });
  } finally {
    clearTimeout(timer);
  }
}

function toFiniteNumber(raw: unknown): number | null {
  if (typeof raw === "number") return Number.isFinite(raw) ? raw : null;
  if (typeof raw === "string") {
    const cleaned = raw.replace(/[₹$,\s]/g, "").trim();
    if (!cleaned) return null;
    const parsed = Number(cleaned);
    return Number.isFinite(parsed) ? parsed : null;
  }
  return null;
}

function toIsoOrNull(raw: unknown): string | null {
  if (typeof raw !== "string" && typeof raw !== "number") return null;
  const d = new Date(raw);
  return Number.isNaN(d.getTime()) ? null : d.toISOString();
}

function round2(n: number): number {
  return Math.round(n * 100) / 100;
}

/**
 * True only when a parseable provider timestamp is older than the source-specific threshold.
 * Missing/invalid timestamps are handled separately (they must never be labelled LIVE).
 */
function isQuoteOlderThan(
  iso: string | null | undefined,
  thresholdMs: number,
  nowMs = Date.now()
): boolean {
  if (!iso) return false;
  const parsedMs = Date.parse(iso);
  if (!Number.isFinite(parsedMs)) return false;
  return nowMs - parsedMs > thresholdMs;
}

export function normalizeMarketCityKey(city?: string | null): string {
  const trimmed = (city || "").trim().toLowerCase().replace(/\s+/g, " ");
  if (!trimmed) return "";
  if (trimmed === "bangalore") return "bengaluru";
  if (trimmed === "delhi" || trimmed === "new delhi") return "new delhi";
  if (trimmed === "greater mumbai" || trimmed === "mumbai city") return "mumbai";
  if (trimmed === "madras") return "chennai";
  if (trimmed === "calcutta") return "kolkata";
  return trimmed;
}

/**
 * Resolves a friendly Indian city name to the canonical Nebula Metals `/metals/cities` parameter.
 * For Mumbai/Delhi/Bengaluru, docs explicitly use Greater Mumbai / New Delhi / Bangalore.
 */
export function resolveNebulaCityName(
  requestedCity?: string | null,
  nebulaCities?: readonly string[] | null
): string | null {
  const cleaned = (requestedCity || "").trim();
  if (!cleaned) return null;
  const lower = cleaned.toLowerCase().replace(/\s+/g, " ");

  const aliasCandidates: Record<string, string[]> = {
    delhi: ["New Delhi", "Central Delhi"],
    "new delhi": ["New Delhi"],
    mumbai: ["Greater Mumbai", "Mumbai City"],
    "greater mumbai": ["Greater Mumbai"],
    "mumbai city": ["Mumbai City"],
    bengaluru: ["Bangalore"],
    bangalore: ["Bangalore"],
    gurugram: ["Gurugram", "Gurgaon"],
    gurgaon: ["Gurugram", "Gurgaon"],
    madras: ["Chennai"],
    calcutta: ["Kolkata"],
  };

  if (nebulaCities && nebulaCities.length > 0) {
    const exactMatch = nebulaCities.find((c) => c.toLowerCase() === lower);
    if (exactMatch) return exactMatch;
    const candidates = aliasCandidates[lower];
    if (candidates) {
      for (const candidate of candidates) {
        const hit = nebulaCities.find((c) => c.toLowerCase() === candidate.toLowerCase());
        if (hit) return hit;
      }
    }
    return null;
  }

  const candidates = aliasCandidates[lower];
  if (candidates) return candidates[0]!;
  return cleaned;
}

/**
 * Resolves strictly against the 4 metro slugs supported by India Petroleum API (`delhi`, `mumbai`, `chennai`, `kolkata`).
 * Never guesses or falls back to another city for unsupported cities.
 */
export function resolvePetroleumCitySlug(
  requestedCity?: string | null
): { slug: "delhi" | "mumbai" | "chennai" | "kolkata"; label: string } | null {
  const key = normalizeMarketCityKey(requestedCity);
  switch (key) {
    case "new delhi":
      return { slug: "delhi", label: "Delhi" };
    case "mumbai":
      return { slug: "mumbai", label: "Mumbai" };
    case "chennai":
      return { slug: "chennai", label: "Chennai" };
    case "kolkata":
      return { slug: "kolkata", label: "Kolkata" };
    default:
      return null;
  }
}

export function formatFriendlyIndiaCityLabel(rawCity?: string | null): string | null {
  const trimmed = (rawCity || "").trim();
  if (!trimmed) return null;
  const key = normalizeMarketCityKey(trimmed);
  switch (key) {
    case "new delhi":
      return "Delhi";
    case "mumbai":
      return "Mumbai";
    case "bengaluru":
      return "Bengaluru";
    case "chennai":
      return "Chennai";
    case "kolkata":
      return "Kolkata";
    default:
      return trimmed;
  }
}

function findMatchingCityKey(
  availableCities: readonly string[],
  requestedCity?: string | null
): string | null {
  if (!requestedCity || !requestedCity.trim()) return null;
  const targetNorm = normalizeMarketCityKey(requestedCity);
  for (const city of availableCities) {
    if (normalizeMarketCityKey(city) === targetNorm) {
      return city;
    }
  }
  return null;
}

function parseHistoryArray(raw: unknown): MarketHistoryPoint[] {
  if (!Array.isArray(raw)) return [];
  const points: MarketHistoryPoint[] = [];
  for (const entry of raw) {
    if (!entry || typeof entry !== "object") continue;
    const rec = entry as Record<string, unknown>;
    const price = toFiniteNumber(rec.price ?? rec.value ?? rec.rate ?? rec.close);
    const ts = toIsoOrNull(rec.timestamp ?? rec.date ?? rec.updatedAt ?? rec.updated ?? rec.time);
    if (price !== null && price > 0 && ts) {
      points.push({ timestamp: ts, price: round2(price) });
    }
  }
  if (points.length < 2) return [];
  points.sort((a, b) => Date.parse(a.timestamp) - Date.parse(b.timestamp));
  return points;
}

function asRecord(val: unknown): Record<string, unknown> | null {
  return val && typeof val === "object" && !Array.isArray(val)
    ? (val as Record<string, unknown>)
    : null;
}

export function parseNebulaCitiesPayload(payload: unknown): string[] {
  const root = asRecord(payload);
  if (!root || !Array.isArray(root.cities)) return [];
  const seen = new Set<string>();
  const out: string[] = [];
  for (const item of root.cities) {
    if (typeof item !== "string") continue;
    const clean = item.trim();
    if (!clean) continue;
    const key = clean.toLowerCase();
    if (!seen.has(key)) {
      seen.add(key);
      out.push(clean);
    }
  }
  return out;
}

export interface ParsedNebulaGoldPayload {
  city: string;
  /** Provider pricing level. Retails requests are explicitly `retail`; without it Nebula returns a national benchmark. */
  level: string | null;
  /** True only when the provider actually applied a city-specific retail rate. */
  isCityScoped: boolean;
  dataDate: string | null;
  gold24kPer10g: number | null;
  gold22kPer10g: number | null;
  gstIncluded: boolean | null;
  confidence: string | null;
  cityAdjustmentSource: string | null;
  engineStale: boolean;
  updatedAtIso: string | null;
}

export function parseNebulaGoldPayload(payload: unknown): ParsedNebulaGoldPayload | null {
  const root = asRecord(payload);
  if (!root || root.success === false) return null;
  const prices = asRecord(root.prices);
  if (!prices) return null;

  const extract10g = (purityObj: Record<string, unknown> | null): number | null => {
    if (!purityObj) return null;
    const for10g = toFiniteNumber(purityObj.priceFor10g);
    if (for10g !== null && for10g > 0) return round2(for10g);
    const perGram = toFiniteNumber(purityObj.pricePerGram ?? purityObj.finalPricePerGram);
    if (perGram !== null && perGram > 0) return round2(perGram * 10);
    return null;
  };

  const g24Obj = asRecord(prices.gold24k);
  const g22Obj = asRecord(prices.gold22k);
  const g24 = extract10g(g24Obj);
  const g22 = extract10g(g22Obj);
  if (g24 === null && g22 === null) return null;

  const meta = asRecord(root.metadata);
  const sourceDetails = asRecord(meta?.source_details);
  const engine = asRecord(sourceDetails?.engine);
  const updatedAtIso =
    toIsoOrNull(meta?.last_verified_against_market_iso ?? meta?.last_verified_against_market) ??
    toIsoOrNull(root.timestamp) ??
    (typeof root.date === "string" ? toIsoOrNull(`${root.date.trim()}T00:00:00Z`) : null);
  const providerCity = typeof root.city === "string" && root.city.trim() ? root.city.trim() : null;
  const level =
    typeof root.level === "string" && root.level.trim() ? root.level.trim().toLowerCase() : null;

  return {
    city: providerCity ?? "India",
    level,
    // A benchmark response has `city: null`. Any concrete city plus a non-benchmark level is
    // treated as city-specific; `level` is recorded so diagnostics can flag contract drift.
    isCityScoped: level !== "benchmark" && Boolean(providerCity),
    dataDate: typeof root.date === "string" && root.date.trim() ? root.date.trim() : null,
    gold24kPer10g: g24,
    gold22kPer10g: g22,
    gstIncluded: typeof meta?.gst_included === "boolean" ? meta.gst_included : null,
    confidence: typeof meta?.confidence === "string" ? meta.confidence.trim().toLowerCase() : null,
    cityAdjustmentSource:
      typeof meta?.city_adjustment_source === "string" ? meta.city_adjustment_source.trim() : null,
    engineStale: engine?.stale === true,
    updatedAtIso,
  };
}

export interface ParsedNebulaSilverPayload {
  city: string;
  /** Provider pricing level (`retail` or `benchmark`). */
  level: string | null;
  isCityScoped: boolean;
  dataDate: string | null;
  silverPerKg: number | null;
  gstIncluded: boolean | null;
  confidence: string | null;
  engineStale: boolean;
  updatedAtIso: string | null;
}

export function parseNebulaSilverPayload(payload: unknown): ParsedNebulaSilverPayload | null {
  const root = asRecord(payload);
  if (!root || root.success === false) return null;
  const prices = asRecord(root.prices);
  const silverObj = asRecord(prices?.silver);
  if (!silverObj) return null;

  const perKg = toFiniteNumber(silverObj.pricePerKg);
  const perGram = toFiniteNumber(silverObj.pricePerGram ?? silverObj.finalPricePerGram);
  const silverPerKg =
    perKg !== null && perKg > 0
      ? round2(perKg)
      : perGram !== null && perGram > 0
        ? round2(perGram * 1000)
        : null;
  if (silverPerKg === null) return null;

  const meta = asRecord(root.metadata);
  const sourceDetails = asRecord(meta?.source_details);
  const engine = asRecord(sourceDetails?.engine);
  const updatedAtIso =
    toIsoOrNull(meta?.last_verified_against_market_iso ?? meta?.last_verified_against_market) ??
    toIsoOrNull(root.timestamp) ??
    (typeof root.date === "string" ? toIsoOrNull(`${root.date.trim()}T00:00:00Z`) : null);

  const providerCity = typeof root.city === "string" && root.city.trim() ? root.city.trim() : null;
  const level =
    typeof root.level === "string" && root.level.trim() ? root.level.trim().toLowerCase() : null;

  return {
    city: providerCity ?? "India",
    level,
    isCityScoped: level !== "benchmark" && Boolean(providerCity),
    dataDate: typeof root.date === "string" && root.date.trim() ? root.date.trim() : null,
    silverPerKg,
    gstIncluded: typeof meta?.gst_included === "boolean" ? meta.gst_included : null,
    confidence: typeof meta?.confidence === "string" ? meta.confidence.trim().toLowerCase() : null,
    engineStale: engine?.stale === true,
    updatedAtIso,
  };
}

export function parseIndiaPetroleumCitiesPayload(payload: unknown): string[] {
  const root = asRecord(payload);
  if (!root || root.success === false || !Array.isArray(root.data)) return [];
  const out: string[] = [];
  const seen = new Set<string>();
  for (const row of root.data) {
    const rec = asRecord(row);
    const name =
      typeof rec?.name === "string"
        ? rec.name.trim()
        : typeof rec?.slug === "string"
          ? rec.slug.trim()
          : "";
    if (!name) continue;
    const formatted = formatFriendlyIndiaCityLabel(name) ?? name;
    const key = normalizeMarketCityKey(formatted);
    if (!seen.has(key)) {
      seen.add(key);
      out.push(formatted);
    }
  }
  return out;
}

export function parseIndiaPetroleumLatestPayload(payload: unknown): {
  byCity: Map<string, ParsedFuelCityRates>;
  supportedCities: string[];
  updatedAtIso: string | null;
  dataDate: string | null;
  attributionNote: string | null;
} {
  const byCity = new Map<string, ParsedFuelCityRates>();
  const root = asRecord(payload);
  if (!root || root.success === false) {
    return { byCity, supportedCities: [], updatedAtIso: null, dataDate: null, attributionNote: null };
  }

  const data = asRecord(root.data);
  if (!data) {
    return { byCity, supportedCities: [], updatedAtIso: null, dataDate: null, attributionNote: null };
  }

  const meta = asRecord(root.meta);
  const dataDate =
    typeof data.date === "string" && data.date.trim()
      ? data.date.trim()
      : typeof meta?.source_posted_date === "string" && meta.source_posted_date.trim()
        ? meta.source_posted_date.trim()
        : null;
  const updatedAtIso =
    toIsoOrNull(meta?.latest_fetched_at) ??
    (dataDate ? toIsoOrNull(`${dataDate}T00:00:00Z`) : null);
  const attributionNote = typeof meta?.attribution === "string" ? meta.attribution.trim() : null;

  const petrolMap = asRecord(data.petrol);
  const dieselMap = asRecord(data.diesel);
  const lastChange = asRecord(meta?.last_change);
  const lastChangePetrol = asRecord(lastChange?.petrol);
  const lastChangeDiesel = asRecord(lastChange?.diesel);

  const slugs = new Set<string>();
  if (petrolMap) Object.keys(petrolMap).forEach((s) => slugs.add(s.toLowerCase()));
  if (dieselMap) Object.keys(dieselMap).forEach((s) => slugs.add(s.toLowerCase()));

  const computeDelta = (
    changeRoot: Record<string, unknown> | null,
    slug: string,
    currentPrice: number | null
  ): { change: number | null; changePct: number | null; changeDate: string | null } => {
    if (currentPrice === null || !changeRoot) {
      return { change: null, changePct: null, changeDate: null };
    }
    const row = asRecord(changeRoot[slug]);
    const fromVal = toFiniteNumber(row?.from);
    const toVal = toFiniteNumber(row?.to);
    if (fromVal === null || fromVal <= 0 || toVal === null) {
      return { change: null, changePct: null, changeDate: null };
    }
    if (Math.abs(toVal - currentPrice) > 0.02) {
      return { change: null, changePct: null, changeDate: null };
    }
    const diff = round2(currentPrice - fromVal);
    return {
      change: diff,
      changePct: round2((diff / fromVal) * 100),
      // PPAC revision date for the last actual change (may be long before the data date).
      changeDate: typeof row?.date === "string" && row.date.trim() ? row.date.trim() : null,
    };
  };

  for (const slug of slugs) {
    const resolved = resolvePetroleumCitySlug(slug);
    if (!resolved) continue;
    const pRaw = toFiniteNumber(petrolMap?.[slug]);
    const dRaw = toFiniteNumber(dieselMap?.[slug]);
    const petrol = pRaw !== null && pRaw > 0 ? round2(pRaw) : null;
    const diesel = dRaw !== null && dRaw > 0 ? round2(dRaw) : null;
    if (petrol === null && diesel === null) continue;

    const pDelta = computeDelta(lastChangePetrol, resolved.slug, petrol);
    const dDelta = computeDelta(lastChangeDiesel, resolved.slug, diesel);
    const key = normalizeMarketCityKey(resolved.label);

    byCity.set(key, {
      city: resolved.label,
      petrol,
      petrolChange: pDelta.change,
      petrolChangePct: pDelta.changePct,
      petrolHistory: [],
      diesel,
      dieselChange: dDelta.change,
      dieselChangePct: dDelta.changePct,
      dieselHistory: [],
      petrolChangeDate: pDelta.changeDate,
      dieselChangeDate: dDelta.changeDate,
      updatedAtIso,
      dataDate,
    });
  }

  const supportedCities = Array.from(byCity.values()).map((entry) => entry.city);
  return { byCity, supportedCities, updatedAtIso, dataDate, attributionNote };
}

export interface ParsedFranceFuelPayload {
  petrolEur: number | null;
  dieselEur: number | null;
  petrolUpdatedIso: string | null;
  dieselUpdatedIso: string | null;
  updatedAtIso: string | null;
}

export function parseFranceFuelPayload(payload: unknown): ParsedFranceFuelPayload | null {
  const root = asRecord(payload);
  if (!root || !Array.isArray(root.results) || root.results.length === 0) return null;
  const row = asRecord(root.results[0]);
  if (!row) return null;

  const pRaw = toFiniteNumber(row.sp95_eur ?? row.e10_eur);
  const dRaw = toFiniteNumber(row.diesel_eur);
  const petrolEur = pRaw !== null && pRaw > 0 && pRaw < 20 ? round2(pRaw) : null;
  const dieselEur = dRaw !== null && dRaw > 0 && dRaw < 20 ? round2(dRaw) : null;
  if (petrolEur === null && dieselEur === null) return null;

  const petrolUpdatedIso = toIsoOrNull(row.petrol_updated);
  const dieselUpdatedIso = toIsoOrNull(row.diesel_updated);
  const timestamps = [petrolUpdatedIso, dieselUpdatedIso]
    .filter((v): v is string => Boolean(v))
    .map((v) => Date.parse(v))
    .filter((ms) => Number.isFinite(ms));
  const updatedAtIso = timestamps.length > 0 ? new Date(Math.max(...timestamps)).toISOString() : null;

  return {
    petrolEur,
    dieselEur,
    petrolUpdatedIso,
    dieselUpdatedIso,
    updatedAtIso,
  };
}

function makeUnavailableItem(
  id: MarketPriceItemDto["id"],
  label: string,
  unitLabel: string,
  providerName: string | null,
  unavailableReason: string,
  currencyCode = "USD"
): MarketPriceItemDto {
  return {
    id,
    label,
    subLabel: null,
    unitLabel,
    currency: currencyCode,
    price: null,
    change: null,
    changePercent: null,
    scope: "UNAVAILABLE",
    city: null,
    updatedAt: null,
    freshnessLabel: "Unavailable",
    history: [],
    providerName,
    unavailableReason,
  };
}

interface FxCatalogLookupResult {
  rates: Record<string, number>;
  updatedAtIso: string;
  stale: boolean;
}

async function fetchUsdFxCatalog(nowMs: number): Promise<FxCatalogLookupResult | null> {
  const cached = globalMarketState.__earthpulseFxCache;
  if (cached && nowMs - cached.cachedAtMs < FX_RATE_CACHE_TTL_MS) {
    // A daily reference quote older than 48h (or one whose source timestamp was never
    // verifiable) must be presented as stale, never as a fresh conversion.
    const stale =
      !cached.timestampVerified ||
      isQuoteOlderThan(cached.updatedAtIso, FX_QUOTE_STALE_MS, nowMs);
    if (stale) {
      logMarketAnomaly("fx_stale", {
        provider: "open.er-api.com",
        updatedAt: cached.updatedAtIso,
        timestampVerified: cached.timestampVerified,
      });
    }
    return {
      rates: cached.rates,
      updatedAtIso: cached.updatedAtIso,
      stale,
    };
  }

  const inFlight = globalMarketState.__earthpulseFxInFlight;
  if (inFlight) return inFlight;

  const work = (async (): Promise<FxCatalogLookupResult | null> => {
    try {
      const res = await fetchWithTimeout(OPEN_ER_USD_URL);
      if (!res.ok) {
        logMarketAnomaly("fx_http_error", {
          provider: "open.er-api.com",
          status: res.status,
        });
        return cached
          ? { rates: cached.rates, updatedAtIso: cached.updatedAtIso, stale: true }
          : null;
      }
      const json = (await res.json()) as {
        result?: string;
        time_last_update_utc?: string;
        rates?: Record<string, unknown>;
      };
      const parsedRates: Record<string, number> = { USD: 1 };
      if (json?.rates && typeof json.rates === "object") {
        for (const [rawKey, rawVal] of Object.entries(json.rates)) {
          const code = rawKey.trim().toUpperCase();
          const rate = toFiniteNumber(rawVal);
          if (code && rate !== null && rate > 0) {
            parsedRates[code] = rate;
          }
        }
      }
      // Require at least one non-USD rate (or valid explicit rates object) so empty payloads don't clobber cache
      if (Object.keys(parsedRates).length <= 1 && !json?.rates?.USD) {
        logMarketAnomaly("fx_payload_invalid", { provider: "open.er-api.com" });
        return cached
          ? { rates: cached.rates, updatedAtIso: cached.updatedAtIso, stale: true }
          : null;
      }
      const parsedUpdatedIso = toIsoOrNull(json.time_last_update_utc);
      const updatedIso = parsedUpdatedIso ?? new Date(nowMs).toISOString();
      const timestampVerified = Boolean(parsedUpdatedIso);
      const entry: CachedFxEntry = {
        rates: parsedRates,
        updatedAtIso: updatedIso,
        cachedAtMs: nowMs,
        timestampVerified,
      };
      globalMarketState.__earthpulseFxCache = entry;
      const stale =
        !timestampVerified ||
        isQuoteOlderThan(entry.updatedAtIso, FX_QUOTE_STALE_MS, nowMs);
      if (stale) {
        logMarketAnomaly("fx_stale", {
          provider: "open.er-api.com",
          updatedAt: entry.updatedAtIso,
          timestampVerified,
        });
      }
      return {
        rates: entry.rates,
        updatedAtIso: entry.updatedAtIso,
        stale,
      };
    } catch {
      if (cached) {
        logMarketAnomaly("fx_fetch_failed", {
          provider: "open.er-api.com",
          updatedAt: cached.updatedAtIso,
        });
        return { rates: cached.rates, updatedAtIso: cached.updatedAtIso, stale: true };
      }
      logMarketAnomaly("fx_fetch_failed", { provider: "open.er-api.com" });
      return null;
    }
  })().finally(() => {
    globalMarketState.__earthpulseFxInFlight = null;
  });

  globalMarketState.__earthpulseFxInFlight = work;
  return work;
}

interface SpotBaseLookupResult {
  xauUsdOz: number;
  xagUsdOz: number;
  xauUpdatedIso: string | null;
  xagUpdatedIso: string | null;
  stale: boolean;
}

async function fetchSpotBaseUsd(
  nowMs: number,
  forceRefresh = false
): Promise<SpotBaseLookupResult | null> {
  const cached = globalMarketState.__earthpulseSpotBaseCache;
  const minCooldownOk = !cached || nowMs - cached.cachedAtMs >= MANUAL_REFRESH_COOLDOWN_MS;
  const isFresh = cached && nowMs - cached.cachedAtMs < GLOBAL_SPOT_CACHE_TTL_MS;
  if (isFresh && !(forceRefresh && minCooldownOk)) {
    return {
      xauUsdOz: cached.xauUsdOz,
      xagUsdOz: cached.xagUsdOz,
      xauUpdatedIso: cached.xauUpdatedIso,
      xagUpdatedIso: cached.xagUpdatedIso,
      stale: false,
    };
  }

  if (globalMarketState.__earthpulseSpotBaseInFlight) {
    return globalMarketState.__earthpulseSpotBaseInFlight;
  }

  const work = (async (): Promise<SpotBaseLookupResult | null> => {
    try {
      const [xauRes, xagRes] = await Promise.all([
        fetchWithTimeout(GOLD_API_XAU_URL),
        fetchWithTimeout(GOLD_API_XAG_URL),
      ]);
      if (!xauRes.ok || !xagRes.ok) {
        return cached
          ? {
              xauUsdOz: cached.xauUsdOz,
              xagUsdOz: cached.xagUsdOz,
              xauUpdatedIso: cached.xauUpdatedIso,
              xagUpdatedIso: cached.xagUpdatedIso,
              stale: true,
            }
          : null;
      }

      const xauJson = (await xauRes.json()) as { price?: unknown; updatedAt?: unknown };
      const xagJson = (await xagRes.json()) as { price?: unknown; updatedAt?: unknown };
      const xauUsdOz = toFiniteNumber(xauJson.price);
      const xagUsdOz = toFiniteNumber(xagJson.price);
      if (xauUsdOz === null || xagUsdOz === null || xauUsdOz <= 0 || xagUsdOz <= 0) {
        return cached
          ? {
              xauUsdOz: cached.xauUsdOz,
              xagUsdOz: cached.xagUsdOz,
              xauUpdatedIso: cached.xauUpdatedIso,
              xagUpdatedIso: cached.xagUpdatedIso,
              stale: true,
            }
          : null;
      }

      const xauUpdatedIso = toIsoOrNull(xauJson.updatedAt);
      const xagUpdatedIso = toIsoOrNull(xagJson.updatedAt);
      const baseEntry: CachedSpotBaseEntry = {
        xauUsdOz,
        xagUsdOz,
        xauUpdatedIso,
        xagUpdatedIso,
        cachedAtMs: nowMs,
      };
      globalMarketState.__earthpulseSpotBaseCache = baseEntry;
      const directCache =
        globalMarketState.__earthpulseSpotDirectCache ??
        (globalMarketState.__earthpulseSpotDirectCache = new Map());
      directCache.set("USD", {
        currencyCode: "USD",
        xauPricePerOz: xauUsdOz,
        xagPricePerOz: xagUsdOz,
        exchangeRate: 1,
        xauUpdatedIso,
        xagUpdatedIso,
        cachedAtMs: nowMs,
      });
      return {
        xauUsdOz,
        xagUsdOz,
        xauUpdatedIso,
        xagUpdatedIso,
        stale: false,
      };
    } catch {
      return cached
        ? {
            xauUsdOz: cached.xauUsdOz,
            xagUsdOz: cached.xagUsdOz,
            xauUpdatedIso: cached.xauUpdatedIso,
            xagUpdatedIso: cached.xagUpdatedIso,
            stale: true,
          }
        : null;
    }
  })().finally(() => {
    globalMarketState.__earthpulseSpotBaseInFlight = null;
  });

  globalMarketState.__earthpulseSpotBaseInFlight = work;
  return work;
}

interface DirectSpotLookupResult {
  supported: boolean;
  entry: CachedDirectSpotEntry | null;
  stale: boolean;
}

async function fetchDirectCurrencySpot(
  currencyCode: string,
  nowMs: number,
  forceRefresh = false
): Promise<DirectSpotLookupResult> {
  const code = currencyCode.toUpperCase();
  if (!GOLD_API_DIRECT_CURRENCIES.has(code)) {
    return { supported: false, entry: null, stale: false };
  }

  const cache =
    globalMarketState.__earthpulseSpotDirectCache ??
    (globalMarketState.__earthpulseSpotDirectCache = new Map());
  const cached = cache.get(code) ?? null;
  const minCooldownOk = !cached || nowMs - cached.cachedAtMs >= MANUAL_REFRESH_COOLDOWN_MS;
  if (cached && nowMs - cached.cachedAtMs < GLOBAL_SPOT_CACHE_TTL_MS && !(forceRefresh && minCooldownOk)) {
    return { supported: true, entry: cached, stale: false };
  }

  const inFlight =
    globalMarketState.__earthpulseSpotDirectInFlight ??
    (globalMarketState.__earthpulseSpotDirectInFlight = new Map());
  const pending = inFlight.get(code);
  if (pending) return pending;

  const work = (async (): Promise<DirectSpotLookupResult> => {
    try {
      const suffix = code === "USD" ? "" : `/${encodeURIComponent(code)}`;
      const [xauRes, xagRes] = await Promise.all([
        fetchWithTimeout(`${GOLD_API_XAU_URL}${suffix}`),
        fetchWithTimeout(`${GOLD_API_XAG_URL}${suffix}`),
      ]);

      // If endpoint explicitly indicates currency unsupported (404 / 400), fall back to USD + FX
      if (xauRes.status === 404 || xagRes.status === 404 || xauRes.status === 400 || xagRes.status === 400) {
        return { supported: false, entry: null, stale: false };
      }

      if (!xauRes.ok || !xagRes.ok) {
        return cached
          ? { supported: true, entry: cached, stale: true }
          : { supported: true, entry: null, stale: true };
      }

      const xauJson = (await xauRes.json()) as {
        currency?: unknown;
        exchangeRate?: unknown;
        price?: unknown;
        updatedAt?: unknown;
        error?: unknown;
      };
      const xagJson = (await xagRes.json()) as {
        currency?: unknown;
        exchangeRate?: unknown;
        price?: unknown;
        updatedAt?: unknown;
        error?: unknown;
      };

      if (xauJson.error || xagJson.error) {
        return { supported: false, entry: null, stale: false };
      }

      const xauPricePerOz = toFiniteNumber(xauJson.price);
      const xagPricePerOz = toFiniteNumber(xagJson.price);
      if (
        xauPricePerOz === null ||
        xagPricePerOz === null ||
        xauPricePerOz <= 0 ||
        xagPricePerOz <= 0
      ) {
        return cached
          ? { supported: true, entry: cached, stale: true }
          : { supported: true, entry: null, stale: true };
      }

      // Require explicit matching currency from Gold-API direct endpoint (otherwise fall back cleanly to USD + FX)
      const returnedCurr =
        typeof xauJson.currency === "string" ? xauJson.currency.trim().toUpperCase() : "";
      if (code !== "USD" && returnedCurr !== code) {
        return { supported: false, entry: null, stale: false };
      }

      const entry: CachedDirectSpotEntry = {
        currencyCode: code,
        xauPricePerOz,
        xagPricePerOz,
        exchangeRate: toFiniteNumber(xauJson.exchangeRate) ?? (code === "USD" ? 1 : null),
        xauUpdatedIso: toIsoOrNull(xauJson.updatedAt),
        xagUpdatedIso: toIsoOrNull(xagJson.updatedAt),
        cachedAtMs: nowMs,
      };
      cache.set(code, entry);
      if (code === "USD") {
        globalMarketState.__earthpulseSpotBaseCache = {
          xauUsdOz: xauPricePerOz,
          xagUsdOz: xagPricePerOz,
          xauUpdatedIso: entry.xauUpdatedIso,
          xagUpdatedIso: entry.xagUpdatedIso,
          cachedAtMs: nowMs,
        };
      }
      return { supported: true, entry, stale: false };
    } catch {
      return cached
        ? { supported: true, entry: cached, stale: true }
        : { supported: true, entry: null, stale: true };
    }
  })().finally(() => {
    inFlight.delete(code);
  });

  inFlight.set(code, work);
  return work;
}

export function parsePermittedRetailGoldPayload(
  rawJson: unknown
): ParsedRetailJewellerRates | null {
  const root = asRecord(rawJson);
  if (!root) return null;
  const payload = asRecord(root.data) ?? root;

  const gold24k10gDirect = toFiniteNumber(
    payload.gold24kPer10g ?? payload.gold_24k_per_10g ?? payload.gold24k ?? payload.gold_24k
  );
  const gold24kGram = toFiniteNumber(
    payload.gold24kPerGram ?? payload.gold_24k_per_gram ?? payload.rate24kPerGram
  );
  const gold24kPer10g =
    gold24k10gDirect !== null && gold24k10gDirect > 1000
      ? round2(gold24k10gDirect)
      : gold24kGram !== null && gold24kGram > 100
        ? round2(gold24kGram * 10)
        : null;

  const gold22k10gDirect = toFiniteNumber(
    payload.gold22kPer10g ?? payload.gold_22k_per_10g ?? payload.gold22k ?? payload.gold_22k
  );
  const gold22kGram = toFiniteNumber(
    payload.gold22kPerGram ?? payload.gold_22k_per_gram ?? payload.rate22kPerGram
  );
  const gold22kPer10g =
    gold22k10gDirect !== null && gold22k10gDirect > 1000
      ? round2(gold22k10gDirect)
      : gold22kGram !== null && gold22kGram > 100
        ? round2(gold22kGram * 10)
        : null;

  if (gold24kPer10g === null || gold22kPer10g === null) {
    return null;
  }

  const silverKgDirect = toFiniteNumber(
    payload.silverPerKg ?? payload.silver_per_kg ?? payload.silver999PerKg ?? payload.silver
  );
  const silverGram = toFiniteNumber(
    payload.silverPerGram ?? payload.silver_per_gram ?? payload.rateSilverPerGram
  );
  const silverPerKg =
    silverKgDirect !== null && silverKgDirect > 1000
      ? round2(silverKgDirect)
      : silverGram !== null && silverGram > 1
        ? round2(silverGram * 1000)
        : null;

  const providerName =
    typeof payload.providerName === "string" && payload.providerName.trim()
      ? payload.providerName.trim()
      : typeof payload.jewellerName === "string" && payload.jewellerName.trim()
        ? payload.jewellerName.trim()
        : "Permitted India Retail Feed";

  const providerUrl =
    typeof payload.providerUrl === "string" && payload.providerUrl.trim().startsWith("http")
      ? payload.providerUrl.trim()
      : null;

  const city =
    typeof payload.city === "string" && payload.city.trim().length > 0
      ? payload.city.trim()
      : null;
  const rawScope = typeof payload.scope === "string" ? payload.scope.trim().toUpperCase() : "";
  const isCityScoped = Boolean(city && (rawScope === "CITY" || rawScope === "LOCAL" || rawScope === ""));

  const updatedAtIso = toIsoOrNull(
    payload.publishedAt ?? payload.updatedAt ?? payload.updated_at ?? payload.timestamp
  );
  const gstIncluded =
    typeof payload.gstIncluded === "boolean"
      ? payload.gstIncluded
      : typeof payload.gst_included === "boolean"
        ? payload.gst_included
        : null;
  const makingChargesIncluded =
    typeof payload.makingChargesIncluded === "boolean"
      ? payload.makingChargesIncluded
      : typeof payload.making_charges_included === "boolean"
        ? payload.making_charges_included
        : false;

  return {
    providerName,
    providerUrl,
    gold24kPer10g,
    gold22kPer10g,
    silverPerKg,
    updatedAtIso,
    city: isCityScoped ? city : null,
    isCityScoped,
    gstIncluded,
    makingChargesIncluded,
  };
}

interface RetailLookupResult {
  configured: boolean;
  retail: ParsedRetailJewellerRates | null;
  stale: boolean;
  errorReason?: string | null;
}

/**
 * Queries Nebula Metals `/gold_price?city=...&level=retail` (per-city retail) and
 * `/silver_price?city=...&level=retail` (national India retail rate shared across cities)
 * with in-flight deduplication and 401/403/429 guards.
 *
 * `level=retail` is required. Without it the provider ignores `city` and returns a national
 * benchmark, which must never be presented as a city-specific retail rate.
 */
function logNebulaDiagnostics(event: string, meta: Record<string, unknown>): void {
  // Safe diagnostics only: operational event + counters/flags. Never logs API keys or request headers.
  console.info(`[earthpulse] ${event} ${JSON.stringify(meta)}`);
}

async function fetchNebulaIndiaMetals(
  apiKey: string,
  requestedCity: string | null,
  nebulaCitiesCatalog: readonly string[] | null,
  nowMs: number
): Promise<RetailLookupResult> {
  const friendlyDisplayCity = formatFriendlyIndiaCityLabel(requestedCity) ?? "Delhi";
  const resolvedNebulaCity = resolveNebulaCityName(requestedCity ?? "Delhi", nebulaCitiesCatalog);

  if (!resolvedNebulaCity) {
    return {
      configured: true,
      retail: null,
      stale: false,
      errorReason: "Price unavailable for this city.",
    };
  }

  const goldCacheMap =
    globalMarketState.__earthpulseNebulaGoldCache ??
    (globalMarketState.__earthpulseNebulaGoldCache = new Map());
  const cityKey = normalizeMarketCityKey(resolvedNebulaCity) || normalizeMarketCityKey(friendlyDisplayCity);
  const cachedGold = goldCacheMap.get(cityKey) ?? null;
  const cachedSilver = globalMarketState.__earthpulseNebulaSilverCache ?? null;

  // Credit-saving policy: manual refreshes must never bypass the 10-minute provider data TTL.
  // Valid cached Gold/Silver rates are reused; a provider refresh only happens once cached data is stale.
  const goldFresh = Boolean(cachedGold && nowMs - cachedGold.checkedAtMs < NEBULA_CACHE_TTL_MS);
  const silverFresh = Boolean(cachedSilver && nowMs - cachedSilver.checkedAtMs < NEBULA_CACHE_TTL_MS);

  const buildCombinedResult = (
    g: CachedNebulaGoldCityEntry | null,
    s: CachedNebulaSilverEntry | null,
    goldFromCache: boolean,
    silverFromCache: boolean,
    goldStale: boolean,
    silverStale: boolean,
    errorReason?: string | null
  ): RetailLookupResult => {
    if (!g && !s) {
      return {
        configured: true,
        retail: null,
        stale: false,
        errorReason: errorReason ?? "Price unavailable for this city.",
      };
    }
    return {
      configured: true,
      stale: goldStale || silverStale || Boolean(g?.engineStale && s?.engineStale),
      errorReason,
      retail: {
        providerName: "Nebula Metals",
        providerUrl: "https://metals.nebulaapi.com",
        gold24kPer10g: g?.gold24kPer10g ?? null,
        gold22kPer10g: g?.gold22kPer10g ?? null,
        silverPerKg: s?.silverPerKg ?? null,
        updatedAtIso: g?.updatedAtIso ?? s?.updatedAtIso ?? null,
        silverUpdatedAtIso: s?.updatedAtIso ?? g?.updatedAtIso ?? null,
        dataDate: g?.dataDate ?? s?.dataDate ?? null,
        confidence: g?.confidence ?? s?.confidence ?? null,
        cityAdjustmentSource: g?.cityAdjustmentSource ?? null,
        city: g?.isCityScoped ? friendlyDisplayCity : null,
        isCityScoped: Boolean(g?.isCityScoped),
        gstIncluded: g?.gstIncluded ?? s?.gstIncluded ?? true,
        makingChargesIncluded: false,
        goldFromCache,
        silverFromCache,
        goldStale: goldStale || Boolean(g?.engineStale),
        silverStale: silverStale || Boolean(s?.engineStale),
      },
    };
  };

  if (goldFresh && silverFresh) {
    logNebulaDiagnostics("nebula_cache_hit", { cityKey, source: "gold+silver" });
    return buildCombinedResult(cachedGold, cachedSilver, true, true, false, false);
  }
  logNebulaDiagnostics("nebula_cache_miss", { cityKey });

  const rateLimitedUntil = globalMarketState.__earthpulseNebulaRateLimitedUntilMs ?? 0;
  if (rateLimitedUntil > nowMs) {
    const msg = "Nebula Metals rate limit reached (HTTP 429)";
    return cachedGold || cachedSilver
      ? buildCombinedResult(cachedGold, cachedSilver, true, true, true, true, msg)
      : { configured: true, retail: null, stale: false, errorReason: msg };
  }

  const authBlocked = globalMarketState.__earthpulseNebulaAuthBlocked;
  if (authBlocked && authBlocked.untilMs > nowMs) {
    return cachedGold || cachedSilver
      ? buildCombinedResult(cachedGold, cachedSilver, true, true, true, true, authBlocked.message)
      : { configured: true, retail: null, stale: false, errorReason: authBlocked.message };
  }

  const inFlightMap =
    globalMarketState.__earthpulseNebulaInFlight ??
    (globalMarketState.__earthpulseNebulaInFlight = new Map());
  const existingFlight = inFlightMap.get(cityKey);
  if (existingFlight) return existingFlight;

  let providerRequestCount = 0;

  const work = (async (): Promise<RetailLookupResult> => {
    let activeGold = cachedGold;
    let activeSilver = cachedSilver;
    let goldFromCache = goldFresh;
    let silverFromCache = silverFresh;
    let goldStale = false;
    let silverStale = false;
    let errorReason: string | null = null;

    const reqHeaders = {
      "x-api-key": apiKey,
      "User-Agent": NEBULA_BROWSER_UA,
    };

    try {
      const promises: Array<Promise<{ kind: "gold" | "silver"; res: Response }>> = [];
      if (!goldFresh) {
        providerRequestCount += 1;
        // `level=retail` is mandatory: without it Nebula ignores `city` and returns a national benchmark.
        const goldUrl =
          `${NEBULA_GOLD_URL}?city=${encodeURIComponent(resolvedNebulaCity)}&level=retail`;
        promises.push(fetchWithBoundedRetry(goldUrl, reqHeaders).then((res) => ({ kind: "gold", res })));
      }
      if (!silverFresh) {
        providerRequestCount += 1;
        const silverUrl =
          `${NEBULA_SILVER_URL}?city=${encodeURIComponent(resolvedNebulaCity)}&level=retail`;
        promises.push(fetchWithBoundedRetry(silverUrl, reqHeaders).then((res) => ({ kind: "silver", res })));
      }

      const settled = await Promise.allSettled(promises);

      for (const item of settled) {
        if (item.status === "rejected") {
          errorReason = "Nebula Metals request failed or timed out";
          if (activeGold && !goldFresh) goldStale = true;
          if (activeSilver && !silverFresh) silverStale = true;
          continue;
        }
        const { kind, res } = item.value;

        if (res.status === 401 || res.status === 403) {
          let errBody: unknown = null;
          try {
            errBody = await res.clone().json();
          } catch {
            errBody = null;
          }
          const resolvedErr = resolveNebulaErrorReason(res.status, errBody);
          errorReason = resolvedErr.message;
          if (resolvedErr.isAuthOrCredit) {
            globalMarketState.__earthpulseNebulaAuthBlocked = {
              message: resolvedErr.message,
              untilMs: nowMs + NEBULA_RATE_LIMIT_BACKOFF_MS,
            };
          }
          if (kind === "gold" && activeGold) goldStale = true;
          if (kind === "silver" && activeSilver) silverStale = true;
          continue;
        }

        if (res.status === 429) {
          const backoffMs = parseRetryAfterMs(res, NEBULA_RATE_LIMIT_BACKOFF_MS);
          globalMarketState.__earthpulseNebulaRateLimitedUntilMs = nowMs + backoffMs;
          errorReason = "Nebula Metals rate limit reached (HTTP 429)";
          if (kind === "gold" && activeGold) goldStale = true;
          if (kind === "silver" && activeSilver) silverStale = true;
          continue;
        }

        if (res.status === 400) {
          errorReason = "Price unavailable for this city.";
          if (kind === "gold") activeGold = null;
          continue;
        }

        if (!res.ok) {
          errorReason = `Nebula Metals error (HTTP ${res.status})`;
          if (kind === "gold" && activeGold) goldStale = true;
          if (kind === "silver" && activeSilver) silverStale = true;
          continue;
        }

        globalMarketState.__earthpulseNebulaAuthBlocked = null;
        let jsonBody: unknown;
        try {
          jsonBody = await res.json();
        } catch {
          errorReason = "Malformed Nebula Metals response";
          if (kind === "gold" && activeGold) goldStale = true;
          if (kind === "silver" && activeSilver) silverStale = true;
          continue;
        }

        if (kind === "gold") {
          const parsedGold = parseNebulaGoldPayload(jsonBody);
          if (parsedGold) {
            activeGold = {
              gold24kPer10g: parsedGold.gold24kPer10g,
              gold22kPer10g: parsedGold.gold22kPer10g,
              // Never claim a city when the provider answered with a national benchmark.
              city: parsedGold.isCityScoped ? parsedGold.city : null,
              level: parsedGold.level,
              isCityScoped: parsedGold.isCityScoped,
              dataDate: parsedGold.dataDate,
              updatedAtIso: parsedGold.updatedAtIso,
              confidence: parsedGold.confidence,
              cityAdjustmentSource: parsedGold.cityAdjustmentSource,
              gstIncluded: parsedGold.gstIncluded,
              engineStale: parsedGold.engineStale,
              checkedAtMs: nowMs,
            };
            goldCacheMap.set(cityKey, activeGold);
            goldFromCache = false;
            goldStale = parsedGold.engineStale;
          } else {
            errorReason = "Malformed Nebula Metals gold payload";
            if (activeGold) goldStale = true;
          }
        } else {
          const parsedSilver = parseNebulaSilverPayload(jsonBody);
          if (parsedSilver) {
            activeSilver = {
              silverPerKg: parsedSilver.silverPerKg,
              level: parsedSilver.level,
              isCityScoped: parsedSilver.isCityScoped,
              dataDate: parsedSilver.dataDate,
              updatedAtIso: parsedSilver.updatedAtIso,
              confidence: parsedSilver.confidence,
              gstIncluded: parsedSilver.gstIncluded,
              engineStale: parsedSilver.engineStale,
              checkedAtMs: nowMs,
            };
            globalMarketState.__earthpulseNebulaSilverCache = activeSilver;
            silverFromCache = false;
            silverStale = parsedSilver.engineStale;
          } else {
            errorReason = "Malformed Nebula Metals silver payload";
            if (activeSilver) silverStale = true;
          }
        }
      }

      return buildCombinedResult(
        activeGold,
        activeSilver,
        goldFromCache,
        silverFromCache,
        goldStale,
        silverStale,
        errorReason
      );
    } catch {
      const msg = "Nebula Metals request failed or timed out";
      return activeGold || activeSilver
        ? buildCombinedResult(activeGold, activeSilver, true, true, true, true, msg)
        : { configured: true, retail: null, stale: false, errorReason: msg };
    }
  })().finally(() => {
    inFlightMap.delete(cityKey);
  });

  const tracked: Promise<RetailLookupResult> = work.then(
    (result) => {
      logNebulaDiagnostics("nebula_refresh_settled", {
        cityKey,
        providerRequests: providerRequestCount,
        stale: Boolean(result.stale),
        error: result.errorReason ?? null,
        goldFromCache: result.retail?.goldFromCache ?? null,
        silverFromCache: result.retail?.silverFromCache ?? null,
      });
      return result;
    },
    (error) => {
      logNebulaDiagnostics("nebula_refresh_failed", {
        cityKey,
        providerRequests: providerRequestCount,
        error: error instanceof Error ? error.message : "unknown_error",
      });
      throw error;
    }
  );

  logNebulaDiagnostics("nebula_refresh_start", { cityKey, providerRequests: providerRequestCount });

  inFlightMap.set(cityKey, tracked);
  return tracked;
}

/**
 * Queries a server-configured, explicitly permitted Indian retail jeweller JSON feed.
 * Never falls back to IBJA wholesale rates or scrapes Terms-prohibited jeweller storefronts.
 */
async function fetchIndiaRetailRates(
  nowMs: number,
  forceRefresh = false
): Promise<RetailLookupResult> {
  const feedUrl = process.env.RETAIL_GOLD_FEED_URL?.trim() || "";
  if (!feedUrl) {
    return { configured: false, retail: null, stale: false };
  }

  const cached = globalMarketState.__earthpulseRetailCache;
  const minCooldownOk = !cached || nowMs - cached.checkedAtMs >= RETAIL_MANUAL_COOLDOWN_MS;
  if (
    cached &&
    nowMs - cached.checkedAtMs < RETAIL_CHECK_INTERVAL_MS &&
    !(forceRefresh && minCooldownOk)
  ) {
    return { configured: true, retail: cached.data, stale: false };
  }

  if (globalMarketState.__earthpulseRetailInFlight) {
    return globalMarketState.__earthpulseRetailInFlight;
  }

  const work = (async (): Promise<RetailLookupResult> => {
    try {
      const apiKey = process.env.RETAIL_GOLD_API_KEY?.trim();
      const headers: Record<string, string> = { Accept: "application/json" };
      if (apiKey) headers["x-api-key"] = apiKey;

      const res = await fetchWithTimeout(feedUrl, headers);
      if (!res.ok) {
        return cached
          ? { configured: true, retail: cached.data, stale: true }
          : { configured: true, retail: null, stale: false };
      }

      const rawJson = await res.json();
      const parsed = parsePermittedRetailGoldPayload(rawJson);
      if (!parsed) {
        return cached
          ? { configured: true, retail: cached.data, stale: true }
          : { configured: true, retail: null, stale: false };
      }

      globalMarketState.__earthpulseRetailCache = {
        data: parsed,
        checkedAtMs: nowMs,
      };
      return { configured: true, retail: parsed, stale: false };
    } catch {
      return cached
        ? { configured: true, retail: cached.data, stale: true }
        : { configured: true, retail: null, stale: false };
    }
  })().finally(() => {
    globalMarketState.__earthpulseRetailInFlight = null;
  });

  globalMarketState.__earthpulseRetailInFlight = work;
  return work;
}

interface SpotMetalsConversionResult {
  entry: CachedMetalsEntry;
  fxRateFromUsd: number | null;
  fxUpdatedAtIso: string | null;
  spotUpdatedAtIso: string | null;
  stale: boolean;
}

function buildSpotEntry(params: {
  country: MarketCountryOption;
  currencyCode: string;
  unitSym: string;
  gold24kPer10g: number;
  gold22kPer10g: number;
  silverPerKg: number;
  xauUpdatedIso: string | null;
  xagUpdatedIso: string | null;
  providerName: string;
  attributions: MarketAttributionLinkDto[];
  stale: boolean;
  nowMs: number;
}): CachedMetalsEntry {
  const {
    currencyCode,
    unitSym,
    gold24kPer10g,
    gold22kPer10g,
    silverPerKg,
    xauUpdatedIso,
    xagUpdatedIso,
    providerName,
    attributions,
    stale,
    nowMs,
  } = params;

  if (!xauUpdatedIso) {
    logMarketAnomaly("spot_timestamp_missing", { provider: providerName, asset: "XAU" });
  }
  if (!xagUpdatedIso) {
    logMarketAnomaly("spot_timestamp_missing", { provider: providerName, asset: "XAG" });
  }
  const xauAgeStale = isQuoteOlderThan(xauUpdatedIso, SPOT_QUOTE_STALE_MS, nowMs);
  const xagAgeStale = isQuoteOlderThan(xagUpdatedIso, SPOT_QUOTE_STALE_MS, nowMs);
  const goldQuoteStale = stale || xauAgeStale;
  const silverQuoteStale = stale || xagAgeStale;
  // LIVE is reserved for a verified, recent provider quote. A successful HTTP 200 with a missing
  // timestamp is labelled LATEST_PUBLISHED; an old quote is labelled STALE.
  const goldStatusBadge: MarketStatusBadge = goldQuoteStale
    ? "STALE"
    : xauUpdatedIso
      ? "LIVE"
      : "LATEST_PUBLISHED";
  const silverStatusBadge: MarketStatusBadge = silverQuoteStale
    ? "STALE"
    : xagUpdatedIso
      ? "LIVE"
      : "LATEST_PUBLISHED";
  const xauFreshness = goldQuoteStale
    ? "Stale"
    : xauUpdatedIso
      ? resolveHonestFreshnessLabel(xauUpdatedIso, false, nowMs)
      : "Latest rates";
  const xagFreshness = silverQuoteStale
    ? "Stale"
    : xagUpdatedIso
      ? resolveHonestFreshnessLabel(xagUpdatedIso, false, nowMs)
      : "Latest rates";

  return {
    gold24k: {
      id: "gold_24k",
      label: "Gold 24K",
      subLabel: `Global spot reference · ${currencyCode}`,
      unitLabel: `${unitSym} / 10g`,
      currency: currencyCode,
      price: gold24kPer10g,
      change: null,
      changePercent: null,
      scope: "NATIONAL_REFERENCE",
      city: null,
      updatedAt: xauUpdatedIso,
      freshnessLabel: xauFreshness,
      statusBadge: goldStatusBadge,
      purityNote: "Global spot reference (999/24K oz scaled to 10g)",
      sourceNote: providerName,
      history: [],
      providerName,
    },
    gold22k: {
      id: "gold_22k",
      label: "Gold 22K",
      subLabel: `Global purity reference · ${currencyCode}`,
      unitLabel: `${unitSym} / 10g`,
      currency: currencyCode,
      price: gold22kPer10g,
      change: null,
      changePercent: null,
      scope: "NATIONAL_REFERENCE",
      city: null,
      updatedAt: xauUpdatedIso,
      freshnessLabel: xauFreshness,
      statusBadge: goldStatusBadge,
      purityNote: "Calculated purity-equivalent reference (24K spot × 22/24)",
      sourceNote: providerName,
      history: [],
      providerName,
    },
    silver: {
      id: "silver",
      label: "Silver",
      subLabel: `Global spot reference · ${currencyCode}`,
      unitLabel: `${unitSym} / kg`,
      currency: currencyCode,
      price: silverPerKg,
      change: null,
      changePercent: null,
      scope: "NATIONAL_REFERENCE",
      city: null,
      updatedAt: xagUpdatedIso,
      freshnessLabel: xagFreshness,
      statusBadge: silverStatusBadge,
      purityNote: "Global spot reference (oz scaled to 1 kg)",
      sourceNote: providerName,
      history: [],
      providerName,
    },
    crudeOil: null,
    cityMap: {},
    // Group clock = oldest quote timestamp, i.e. the limiting source for the metals group.
    updatedAtIso:
      xauUpdatedIso && xagUpdatedIso
        ? Date.parse(xagUpdatedIso) < Date.parse(xauUpdatedIso)
          ? xagUpdatedIso
          : xauUpdatedIso
        : xauUpdatedIso ?? xagUpdatedIso,
    providerName,
    attributions,
    cachedAtMs: nowMs,
  };
}

async function fetchSpotReferenceMetalsForCountry(
  country: MarketCountryOption,
  nowMs: number,
  forceRefresh = false
): Promise<{
  data: SpotMetalsConversionResult | null;
  currencyUnsupported: boolean;
  unsupportedReason?: string;
}> {
  if (!country.currencySupported || !country.currencyCode || !country.currencySymbol) {
    return {
      data: null,
      currencyUnsupported: true,
      unsupportedReason: `Currency mapping unavailable for ${country.name}`,
    };
  }

  const currencyCode = country.currencyCode.toUpperCase();
  const unitSym = country.currencySymbol.trim();
  const spotMap =
    globalMarketState.__earthpulseSpotMetalsCache ??
    (globalMarketState.__earthpulseSpotMetalsCache = new Map());
  const spotCacheKey = `${country.code}::${currencyCode}`;
  const cachedConverted = spotMap.get(spotCacheKey);

  // 1. Prefer direct live currency endpoint on Gold-API when natively supported (avoids daily FX lag for INR, GBP, etc.)
  const directSpot = await fetchDirectCurrencySpot(currencyCode, nowMs, forceRefresh);
  if (directSpot.supported && directSpot.entry) {
    const e = directSpot.entry;
    const gold24kPer10g = round2((e.xauPricePerOz / TROY_OUNCE_IN_GRAMS) * 10);
    const gold22kPer10g = round2(gold24kPer10g * (22 / 24));
    const silverPerKg = round2((e.xagPricePerOz / TROY_OUNCE_IN_GRAMS) * 1000);
    const quoteAgeStale =
      isQuoteOlderThan(e.xauUpdatedIso, SPOT_QUOTE_STALE_MS, nowMs) ||
      isQuoteOlderThan(e.xagUpdatedIso, SPOT_QUOTE_STALE_MS, nowMs);
    const stale = directSpot.stale || quoteAgeStale;
    const entry = buildSpotEntry({
      country,
      currencyCode,
      unitSym,
      gold24kPer10g,
      gold22kPer10g,
      silverPerKg,
      xauUpdatedIso: e.xauUpdatedIso,
      xagUpdatedIso: e.xagUpdatedIso,
      providerName: "Gold-API",
      attributions: [
        {
          name: "Gold-API",
          url: "https://gold-api.com",
          note: `Global live spot (${currencyCode})`,
        },
      ],
      stale,
      nowMs,
    });
    spotMap.set(spotCacheKey, entry);
    return {
      data: {
        entry,
        fxRateFromUsd: e.exchangeRate,
        fxUpdatedAtIso: e.xauUpdatedIso,
        spotUpdatedAtIso: e.xauUpdatedIso,
        stale,
      },
      currencyUnsupported: false,
    };
  }

  // 2. Fallback to USD spot + ExchangeRate-API FX conversion (e.g. AED)
  const [fx, spot] = await Promise.all([
    fetchUsdFxCatalog(nowMs),
    fetchSpotBaseUsd(nowMs, forceRefresh),
  ]);

  if (!fx || !spot) {
    if (cachedConverted) {
      return {
        data: {
          entry: cachedConverted,
          fxRateFromUsd: null,
          fxUpdatedAtIso: cachedConverted.updatedAtIso ?? null,
          spotUpdatedAtIso: cachedConverted.updatedAtIso ?? null,
          stale: true,
        },
        currencyUnsupported: false,
      };
    }
    return { data: null, currencyUnsupported: false };
  }

  const targetFxRate = currencyCode === "USD" ? 1 : fx.rates[currencyCode];
  if (typeof targetFxRate !== "number" || !Number.isFinite(targetFxRate) || targetFxRate <= 0) {
    return {
      data: null,
      currencyUnsupported: true,
      unsupportedReason: `FX rate unavailable for ${currencyCode}`,
    };
  }

  const spotQuoteAgeStale =
    isQuoteOlderThan(spot.xauUpdatedIso, SPOT_QUOTE_STALE_MS, nowMs) ||
    isQuoteOlderThan(spot.xagUpdatedIso, SPOT_QUOTE_STALE_MS, nowMs);
  const anyStale = fx.stale || spot.stale || spotQuoteAgeStale;

  // 1 troy ounce = 31.1034768 grams -> convert USD/oz spot + USD->target FX to selected currency / 10g & / kg
  const gold24kPer10g = round2((spot.xauUsdOz / TROY_OUNCE_IN_GRAMS) * targetFxRate * 10);
  const gold22kPer10g = round2(gold24kPer10g * (22 / 24));
  const silverPerKg = round2((spot.xagUsdOz / TROY_OUNCE_IN_GRAMS) * targetFxRate * 1000);

  const entry = buildSpotEntry({
    country,
    currencyCode,
    unitSym,
    gold24kPer10g,
    gold22kPer10g,
    silverPerKg,
    xauUpdatedIso: spot.xauUpdatedIso,
    xagUpdatedIso: spot.xagUpdatedIso,
    providerName: "Gold-API + ExchangeRate-API",
    attributions: [
      { name: "Gold-API", url: "https://gold-api.com", note: "Global XAU/XAG USD spot" },
      {
        name: "Rates By Exchange Rate API",
        url: "https://www.exchangerate-api.com",
        note: `USD/${currencyCode} FX reference`,
      },
    ],
    stale: anyStale,
    nowMs,
  });

  spotMap.set(spotCacheKey, entry);
  return {
    data: {
      entry,
      fxRateFromUsd: targetFxRate,
      fxUpdatedAtIso: fx.updatedAtIso,
      spotUpdatedAtIso: spot.xauUpdatedIso,
      stale: anyStale,
    },
    currencyUnsupported: false,
  };
}

export interface MarketPulseServiceResult {
  httpStatus: number;
  cacheControl: string;
  body: MarketPulseResponseDto;
}

function cloneMarketItemAsCached(item: MarketPriceItemDto): MarketPriceItemDto {
  if (item.price === null || item.scope === "UNAVAILABLE") {
    return {
      ...item,
      dataStatus: "UNAVAILABLE",
      statusBadge: "UNAVAILABLE",
      source: item.source ?? item.providerName,
      unit: item.unit ?? item.unitLabel,
    };
  }
  const nextStatus: MarketStatusBadge =
    item.statusBadge === "STALE" ? "STALE" : "CACHED";
  const nextDataStatus = item.statusBadge === "STALE" ? "STALE" : "CACHED";
  return {
    ...item,
    statusBadge: nextStatus,
    dataStatus: nextDataStatus,
    source: item.source ?? item.providerName,
    unit: item.unit ?? item.unitLabel,
  };
}

function tagCachedMarketPulseResponse(body: MarketPulseResponseDto): MarketPulseResponseDto {
  const cloneGroup = (
    group: MarketPulseResponseDto["groups"]["metals"]
  ): MarketPulseResponseDto["groups"]["metals"] => {
    const isUnavailable = group.statusBadge === "UNAVAILABLE" || !group.providerConfigured;
    const nextBadge: MarketStatusBadge = isUnavailable
      ? "UNAVAILABLE"
      : group.stale || group.statusBadge === "STALE"
        ? "STALE"
        : "CACHED";
    return {
      ...group,
      statusBadge: nextBadge,
      dataStatus: nextBadge === "UNAVAILABLE" ? "UNAVAILABLE" : nextBadge === "STALE" ? "STALE" : "CACHED",
      source: group.source ?? group.providerName,
    };
  };

  return {
    ...body,
    gold24k: cloneMarketItemAsCached(body.gold24k),
    gold22k: cloneMarketItemAsCached(body.gold22k),
    silver: cloneMarketItemAsCached(body.silver),
    retailGold24k: body.retailGold24k ? cloneMarketItemAsCached(body.retailGold24k) : null,
    retailGold22k: body.retailGold22k ? cloneMarketItemAsCached(body.retailGold22k) : null,
    retailSilver: body.retailSilver ? cloneMarketItemAsCached(body.retailSilver) : null,
    petrol: cloneMarketItemAsCached(body.petrol),
    diesel: cloneMarketItemAsCached(body.diesel),
    groups: {
      metals: cloneGroup(body.groups.metals),
      retailMetals: body.groups.retailMetals ? cloneGroup(body.groups.retailMetals) : null,
      fuel: cloneGroup(body.groups.fuel),
    },
  };
}

function buildIndiaSupportedCitiesList(
  nebulaCities?: readonly string[] | null,
  fuelCities?: readonly string[] | null
): string[] {
  const seen = new Set<string>();
  const out: string[] = [];
  const pushUnique = (raw: string) => {
    const label = formatFriendlyIndiaCityLabel(raw) ?? raw.trim();
    if (!label) return;
    const key = normalizeMarketCityKey(label);
    if (!seen.has(key)) {
      seen.add(key);
      out.push(label);
    }
  };

  for (const c of DEFAULT_INDIA_CITIES) pushUnique(c);
  if (fuelCities) {
    for (const c of fuelCities) pushUnique(c);
  }
  if (nebulaCities) {
    for (const c of nebulaCities) pushUnique(c);
  }
  return out;
}

export async function getMarketPulse(
  requestedCity?: string | null,
  requestedCountry?: string | null,
  options?: { manualRefresh?: boolean }
): Promise<MarketPulseServiceResult> {
  const nowMs = Date.now();
  const country = resolveMarketCountry(requestedCountry);
  const currencyKey = country.currencyCode ?? "UNSUPPORTED";
  const normReqCity = country.fuelSupported ? normalizeMarketCityKey(requestedCity) || "default" : "no-fuel";
  const cacheKey = `${country.code}::${currencyKey}::${normReqCity}`;

  const cache = getMarketCache();
  const cached = cache.get(cacheKey);
  const manualForce = Boolean(
    options?.manualRefresh && (!cached || nowMs - cached.cachedAtMs >= MANUAL_REFRESH_COOLDOWN_MS)
  );
  if (cached && nowMs - cached.cachedAtMs < GLOBAL_SPOT_CACHE_TTL_MS && !manualForce) {
    return {
      httpStatus: cached.data.status === "UNAVAILABLE" ? 503 : 200,
      cacheControl: "no-store",
      body: tagCachedMarketPulseResponse(cached.data),
    };
  }

  const inFlight = getInFlightMap();
  const pending = inFlight.get(cacheKey);
  if (pending) return pending;

  const workPromise = executeMarketPulseFetch(
    country,
    country.fuelSupported ? (requestedCity ?? null) : null,
    cacheKey,
    nowMs,
    cached ?? null,
    manualForce
  ).finally(() => {
    inFlight.delete(cacheKey);
  });

  inFlight.set(cacheKey, workPromise);
  return workPromise;
}

async function executeMarketPulseFetch(
  country: MarketCountryOption,
  requestedCity: string | null,
  cacheKey: string,
  nowMs: number,
  staleFallback: CachedMarketEntry | null,
  forceRefresh = false
): Promise<MarketPulseServiceResult> {
  const nebulaApiKey = process.env.NEBULA_API_KEY?.trim() || "";
  const hasDedicatedRetailFeed = Boolean(process.env.RETAIL_GOLD_FEED_URL?.trim());
  const attributions: MarketAttributionLinkDto[] = [];

  let fuelCatalog: CachedFuelCatalog | null = globalMarketState.__earthpulsePetroleumFuelCache ?? null;
  let franceFuelCatalog: CachedFranceFuelEntry | null = globalMarketState.__earthpulseFranceFuelCache ?? null;
  let fuelStale = false;
  let fuelFromCache = false;
  let fuelErrorReason: string | null = null;
  const isIndiaFuel = country.code === "IN" && country.fuelSupported;
  const isFranceFuel = country.code === "FR" && country.fuelSupported;
  const fuelSupportedForCountry = isIndiaFuel || isFranceFuel;
  const fuelConfigured = fuelSupportedForCountry;

  // Optionally refresh free Nebula cities catalog (6h cache, 0 credits)
  let nebulaCitiesCatalog = globalMarketState.__earthpulseNebulaCitiesCache ?? null;
  if (
    country.code === "IN" &&
    (!nebulaCitiesCatalog || nowMs - nebulaCitiesCatalog.cachedAtMs >= NEBULA_CITIES_CACHE_TTL_MS)
  ) {
    try {
      const citiesRes = await fetchWithBoundedRetry(NEBULA_CITIES_URL, {
        "User-Agent": NEBULA_BROWSER_UA,
      });
      if (citiesRes.ok) {
        const parsedCities = parseNebulaCitiesPayload(await citiesRes.json());
        if (parsedCities.length > 0) {
          nebulaCitiesCatalog = { cities: parsedCities, cachedAtMs: nowMs };
          globalMarketState.__earthpulseNebulaCitiesCache = nebulaCitiesCatalog;
        }
      }
    } catch {
      // Optional discovery list; keep defaults gracefully
    }
  }

  // Optionally refresh India Petroleum cities list (6h cache, keyless)
  let petroleumCitiesCatalog = globalMarketState.__earthpulsePetroleumCitiesCache ?? null;
  if (
    isIndiaFuel &&
    (!petroleumCitiesCatalog || nowMs - petroleumCitiesCatalog.cachedAtMs >= INDIA_PETROLEUM_CITIES_CACHE_TTL_MS) &&
    (globalMarketState.__earthpulsePetroleumRateLimitedUntilMs ?? 0) <= nowMs
  ) {
    try {
      const petCitiesRes = await fetchWithBoundedRetry(INDIA_PETROLEUM_CITIES_URL);
      if (petCitiesRes.ok) {
        const parsedPetCities = parseIndiaPetroleumCitiesPayload(await petCitiesRes.json());
        if (parsedPetCities.length > 0) {
          petroleumCitiesCatalog = { cities: parsedPetCities, cachedAtMs: nowMs };
          globalMarketState.__earthpulsePetroleumCitiesCache = petroleumCitiesCatalog;
        }
      }
    } catch {
      // Optional discovery endpoint; continue gracefully with /v1/prices/latest & defaults
    }
  }

  // Fetch India Petroleum /v1/prices/latest (returns all 4 supported metros in 1 call; 5m cache TTL)
  if (isIndiaFuel) {
    const isFuelCacheFresh =
      fuelCatalog &&
      nowMs - fuelCatalog.cachedAtMs < INDIA_PETROLEUM_CACHE_TTL_MS;
    const minFuelCooldownOk =
      !fuelCatalog || nowMs - fuelCatalog.cachedAtMs >= INDIA_PETROLEUM_MANUAL_COOLDOWN_MS;
    const rateLimitedUntil = globalMarketState.__earthpulsePetroleumRateLimitedUntilMs ?? 0;

    if (rateLimitedUntil > nowMs) {
      fuelErrorReason = "India Petroleum API rate limit reached (HTTP 429)";
      if (fuelCatalog) fuelStale = true;
    } else if (!isFuelCacheFresh || (forceRefresh && minFuelCooldownOk)) {
      let flight = globalMarketState.__earthpulsePetroleumFuelInFlight ?? null;
      if (!flight) {
        flight = (async () => {
          try {
            const fuelRes = await fetchWithBoundedRetry(INDIA_PETROLEUM_LATEST_URL);
            if (fuelRes.status === 429) {
              const backoffMs = parseRetryAfterMs(fuelRes, INDIA_PETROLEUM_RATE_LIMIT_BACKOFF_MS);
              globalMarketState.__earthpulsePetroleumRateLimitedUntilMs = nowMs + backoffMs;
              fuelErrorReason = "India Petroleum API rate limit reached (HTTP 429)";
              if (fuelCatalog) fuelStale = true;
              return;
            }
            if (!fuelRes.ok) {
              fuelErrorReason = `India Petroleum API error (HTTP ${fuelRes.status})`;
              if (fuelCatalog) fuelStale = true;
              return;
            }
            let rawJson: unknown;
            try {
              rawJson = await fuelRes.json();
            } catch {
              fuelErrorReason = "Malformed India Petroleum response";
              if (fuelCatalog) fuelStale = true;
              return;
            }
            const parsed = parseIndiaPetroleumLatestPayload(rawJson);
            if (parsed.byCity.size > 0) {
              fuelCatalog = {
                byCity: parsed.byCity,
                supportedCities: parsed.supportedCities,
                updatedAtIso: parsed.updatedAtIso,
                dataDate: parsed.dataDate,
                attributionNote: parsed.attributionNote,
                cachedAtMs: nowMs,
              };
              globalMarketState.__earthpulsePetroleumFuelCache = fuelCatalog;
              fuelFromCache = false;
            } else {
              fuelErrorReason = "City fuel rates unavailable from India Petroleum API";
              if (fuelCatalog) fuelStale = true;
            }
          } catch {
            fuelErrorReason = "India Petroleum API request failed or timed out";
            if (fuelCatalog) fuelStale = true;
          }
        })().finally(() => {
          globalMarketState.__earthpulsePetroleumFuelInFlight = null;
        });
        globalMarketState.__earthpulsePetroleumFuelInFlight = flight;
      }
      await flight;
      fuelCatalog = globalMarketState.__earthpulsePetroleumFuelCache ?? fuelCatalog;
    } else if (fuelCatalog) {
      fuelFromCache = true;
    }

    attributions.push({
      name: "India Petroleum API (PPAC-sourced)",
      url: INDIA_PETROLEUM_BASE_URL,
      note:
        fuelCatalog?.attributionNote ||
        "Third-party API republishing Petroleum Planning & Analysis Cell (PPAC) metro retail prices",
    });
  } else if (isFranceFuel) {
    const isFranceCacheFresh =
      franceFuelCatalog &&
      nowMs - franceFuelCatalog.cachedAtMs < FRANCE_FUEL_CACHE_TTL_MS;
    const minFranceCooldownOk =
      !franceFuelCatalog || nowMs - franceFuelCatalog.cachedAtMs >= FRANCE_FUEL_MANUAL_COOLDOWN_MS;
    const frRateLimitedUntil = globalMarketState.__earthpulseFranceRateLimitedUntilMs ?? 0;

    if (frRateLimitedUntil > nowMs) {
      fuelErrorReason = "France fuel API rate limit reached (HTTP 429)";
      if (franceFuelCatalog) fuelStale = true;
    } else if (!isFranceCacheFresh || (forceRefresh && minFranceCooldownOk)) {
      let frFlight = globalMarketState.__earthpulseFranceFuelInFlight ?? null;
      if (!frFlight) {
        frFlight = (async () => {
          try {
            const frRes = await fetchWithBoundedRetry(FRANCE_FUEL_AVG_URL);
            if (frRes.status === 429) {
              const backoffMs = parseRetryAfterMs(frRes, INDIA_PETROLEUM_RATE_LIMIT_BACKOFF_MS);
              globalMarketState.__earthpulseFranceRateLimitedUntilMs = nowMs + backoffMs;
              fuelErrorReason = "France fuel API rate limit reached (HTTP 429)";
              if (franceFuelCatalog) fuelStale = true;
              return;
            }
            if (!frRes.ok) {
              fuelErrorReason = `France fuel API error (HTTP ${frRes.status})`;
              if (franceFuelCatalog) fuelStale = true;
              return;
            }
            let rawJson: unknown;
            try {
              rawJson = await frRes.json();
            } catch {
              fuelErrorReason = "Malformed France fuel response";
              if (franceFuelCatalog) fuelStale = true;
              return;
            }
            const parsed = parseFranceFuelPayload(rawJson);
            if (parsed) {
              franceFuelCatalog = { ...parsed, cachedAtMs: nowMs };
              globalMarketState.__earthpulseFranceFuelCache = franceFuelCatalog;
              fuelFromCache = false;
            } else {
              fuelErrorReason = "Fuel prices unavailable for this country";
              if (franceFuelCatalog) fuelStale = true;
            }
          } catch {
            fuelErrorReason = "France fuel request failed or timed out";
            if (franceFuelCatalog) fuelStale = true;
          }
        })().finally(() => {
          globalMarketState.__earthpulseFranceFuelInFlight = null;
        });
        globalMarketState.__earthpulseFranceFuelInFlight = frFlight;
      }
      await frFlight;
      franceFuelCatalog = globalMarketState.__earthpulseFranceFuelCache ?? franceFuelCatalog;
    } else if (franceFuelCatalog) {
      fuelFromCache = true;
    }

    attributions.push({
      name: "Prix Carburants (France)",
      url: "https://www.prix-carburants.gouv.fr",
      note: "French Ministry of Economy national station average (SP95 / Gazole)",
    });
  }

  const supportedCities = isIndiaFuel
    ? buildIndiaSupportedCitiesList(
        nebulaCitiesCatalog?.cities ?? null,
        petroleumCitiesCatalog?.cities ?? fuelCatalog?.supportedCities ?? null
      )
    : [];
  const defaultCity = isIndiaFuel ? INDIA_PETROLEUM_METRO_CITIES[0]! : null;
  const matchedCityFromSupported = isIndiaFuel
    ? findMatchingCityKey(supportedCities, requestedCity)
    : null;
  const selectedCity = isIndiaFuel
    ? matchedCityFromSupported ??
      (requestedCity?.trim() ? formatFriendlyIndiaCityLabel(requestedCity) ?? requestedCity.trim() : defaultCity)
    : null;
  // No location/city supplied by the caller: `selectedCity` is the disclosed default (Delhi),
  // preserved for backwards compatibility but flagged so clients never present it as chosen.
  const selectedCityIsDefault = isIndiaFuel && !requestedCity?.trim();

  // Global Spot always comes strictly from Gold-API (+ ExchangeRate-API FX)
  let metalsEntry: CachedMetalsEntry | null = null;
  let metalsStale = false;
  let fxRateFromUsd: number | null = null;
  let fxUpdatedAtIso: string | null = null;
  let spotUpdatedAtIso: string | null = null;
  let currencyUnsupported = !country.currencySupported || !country.currencyCode;
  let unsupportedCurrencyReason = currencyUnsupported
    ? `Currency mapping unavailable for ${country.name}`
    : undefined;

  // India city-level Gold & Silver come from Nebula Metals (or optional licensed RETAIL_GOLD_FEED_URL)
  const retailPromise =
    country.code === "IN" && !currencyUnsupported
      ? hasDedicatedRetailFeed
        ? fetchIndiaRetailRates(nowMs, forceRefresh)
        : nebulaApiKey
          ? fetchNebulaIndiaMetals(
              nebulaApiKey,
              selectedCity,
              nebulaCitiesCatalog?.cities ?? null,
              nowMs
            )
          : Promise.resolve<RetailLookupResult>({
              configured: false,
              retail: null,
              stale: false,
              errorReason: "NEBULA_API_KEY not configured",
            })
      : Promise.resolve<RetailLookupResult>({ configured: false, retail: null, stale: false });

  if (!currencyUnsupported) {
    const spotRef = await fetchSpotReferenceMetalsForCountry(country, nowMs, forceRefresh);
    if (spotRef.currencyUnsupported) {
      currencyUnsupported = true;
      unsupportedCurrencyReason = spotRef.unsupportedReason;
    } else if (spotRef.data) {
      metalsEntry = spotRef.data.entry;
      fxRateFromUsd = spotRef.data.fxRateFromUsd;
      fxUpdatedAtIso = spotRef.data.fxUpdatedAtIso;
      spotUpdatedAtIso = spotRef.data.spotUpdatedAtIso;
      if (spotRef.data.stale || nowMs - spotRef.data.entry.cachedAtMs >= GLOBAL_SPOT_CACHE_TTL_MS) {
        metalsStale = true;
      }
    }
  }

  const retailResult = await retailPromise;
  const retailRates = retailResult.retail;
  // Also age the publication itself: a fresh fetch of yesterday's retail table is still delayed data.
  const retailAgeStale = isQuoteOlderThan(
    retailRates?.updatedAtIso,
    RETAIL_QUOTE_STALE_MS,
    nowMs
  );
  const retailStale = retailResult.stale || retailAgeStale;
  const retailConfigured = retailResult.configured;

  if (metalsStale) {
    logMarketAnomaly("metals_stale", {
      city: selectedCity ?? country.code,
      provider: metalsEntry?.providerName ?? "Gold-API",
      updatedAt: metalsEntry?.updatedAtIso ?? null,
    });
  }
  if (retailStale) {
    logMarketAnomaly("retail_stale", {
      city: selectedCity ?? country.code,
      provider: retailRates?.providerName ?? "Nebula Metals",
      updatedAt: retailRates?.updatedAtIso ?? null,
      ageStale: retailAgeStale,
      fetchStale: retailResult.stale,
    });
  }
  if (currencyUnsupported && unsupportedCurrencyReason) {
    logMarketAnomaly("currency_unsupported", {
      city: selectedCity ?? country.code,
      reason: unsupportedCurrencyReason,
    });
  }

  if (metalsEntry) {
    for (const attr of metalsEntry.attributions) {
      if (!attributions.some((existing) => existing.url === attr.url)) {
        attributions.push(attr);
      }
    }
  }

  if (retailRates?.providerUrl) {
    attributions.push({
      name: retailRates.providerName,
      url: retailRates.providerUrl,
      note:
        retailRates.isCityScoped && retailRates.city
          ? `India city bullion market estimate (${retailRates.city})`
          : "India retail rate reference",
    });
  }

  const petroleumCityMatch = isIndiaFuel && selectedCity
    ? resolvePetroleumCitySlug(selectedCity)
    : null;
  const matchedFuel =
    isIndiaFuel && petroleumCityMatch && fuelCatalog
      ? fuelCatalog.byCity.get(normalizeMarketCityKey(petroleumCityMatch.label)) ?? null
      : null;
  const fuelUpdatedAt = isIndiaFuel
    ? matchedFuel
      ? matchedFuel.updatedAtIso ?? fuelCatalog?.updatedAtIso ?? null
      : null
    : isFranceFuel
      ? franceFuelCatalog?.updatedAtIso ?? null
      : null;

  const isUnsupportedIndianFuelCity = Boolean(
    isIndiaFuel && selectedCity && !petroleumCityMatch
  );

  const petrolUnavailableReason = !fuelSupportedForCountry
    ? "Fuel prices unavailable for this country"
    : isIndiaFuel && isUnsupportedIndianFuelCity
      ? "Price unavailable for this city."
      : isFranceFuel
        ? fuelErrorReason || "Fuel prices unavailable for this country"
        : fuelErrorReason || "Price unavailable for this city.";
  const dieselUnavailableReason = !fuelSupportedForCountry
    ? "Fuel prices unavailable for this country"
    : isIndiaFuel && isUnsupportedIndianFuelCity
      ? "Price unavailable for this city."
      : isFranceFuel
        ? fuelErrorReason || "Fuel prices unavailable for this country"
        : fuelErrorReason || "Price unavailable for this city.";

  const hasAvailableIndiaFuel = Boolean(
    isIndiaFuel &&
      petroleumCityMatch &&
      matchedFuel &&
      (matchedFuel.petrol !== null || matchedFuel.diesel !== null)
  );
  const hasAvailableFranceFuel = Boolean(
    isFranceFuel &&
      franceFuelCatalog &&
      (franceFuelCatalog.petrolEur !== null || franceFuelCatalog.dieselEur !== null)
  );
  const hasAvailableFuel = hasAvailableIndiaFuel || hasAvailableFranceFuel;
  // Fuel is a daily publication. Age it from the provider's own fetch/publication timestamps
  // (never from frontend polling), while tolerating weekends/holidays without a new table.
  const fuelPublicationDate = isIndiaFuel
    ? matchedFuel?.dataDate ?? fuelCatalog?.dataDate ?? null
    : null;
  const fuelPublicationAgeStale = isQuoteOlderThan(
    fuelPublicationDate ? `${fuelPublicationDate}T00:00:00Z` : null,
    FUEL_PUBLICATION_STALE_MS,
    nowMs
  );
  const fuelSourceAgeStale = isQuoteOlderThan(fuelUpdatedAt, FUEL_SOURCE_STALE_MS, nowMs);
  const fuelAgeStale = fuelPublicationAgeStale || fuelSourceAgeStale;
  const fuelEffectiveStale = fuelStale || fuelAgeStale;
  if (
    fuelSupportedForCountry &&
    !isUnsupportedIndianFuelCity &&
    (!hasAvailableFuel || fuelEffectiveStale)
  ) {
    logMarketAnomaly("fuel_unavailable_or_stale", {
      city: selectedCity ?? country.code,
      provider: isFranceFuel ? "Prix Carburants (France)" : "India Petroleum API (PPAC-sourced)",
      available: hasAvailableFuel,
      dataDate: fuelPublicationDate,
      updatedAt: fuelUpdatedAt,
      fetchStale: fuelStale,
      ageStale: fuelAgeStale,
      error: fuelErrorReason,
    });
  }
  const fuelFreshness: MarketFreshnessLabel = hasAvailableFuel
    ? fuelEffectiveStale
      ? "Stale"
      : "Latest rates"
    : "Unavailable";
  const fuelStatusBadge: MarketStatusBadge = !hasAvailableFuel
    ? "UNAVAILABLE"
    : fuelEffectiveStale
      ? "STALE"
      : fuelFromCache
        ? "CACHED"
        : "LATEST_PUBLISHED";
  const fuelDataStatus = !hasAvailableFuel
    ? "UNAVAILABLE"
    : fuelEffectiveStale
      ? "STALE"
      : fuelFromCache
        ? "CACHED"
        : "LATEST_PUBLISHED";

  const fuelUnitLabel = country.currencySymbol ? `${country.currencySymbol.trim()} / L` : "per L";
  const fuelCurrencyCode = country.currencyCode ?? "USD";
  const fuelProviderName = isFranceFuel
    ? "Prix Carburants (France)"
    : "India Petroleum API (PPAC-sourced)";

  const petrolItem: MarketPriceItemDto =
    isIndiaFuel && petroleumCityMatch && matchedFuel && matchedFuel.petrol !== null
      ? {
          id: "petrol",
          label: "Petrol",
          subLabel: `PPAC retail · ${petroleumCityMatch.label}`,
          unitLabel: "₹ / L",
          unit: "₹ / L",
          currency: "INR",
          price: matchedFuel.petrol,
          change: matchedFuel.petrolChange,
          changePercent: matchedFuel.petrolChangePct,
          scope: "CITY",
          city: petroleumCityMatch.label,
          updatedAt: fuelUpdatedAt,
          dataDate: matchedFuel.dataDate,
          changeDate: matchedFuel.petrolChangeDate,
          freshnessLabel: fuelFreshness,
          statusBadge: fuelStatusBadge,
          dataStatus: fuelDataStatus,
          history: matchedFuel.petrolHistory,
          providerName: fuelProviderName,
          source: fuelProviderName,
        }
      : isFranceFuel && franceFuelCatalog && franceFuelCatalog.petrolEur !== null
        ? {
            id: "petrol",
            label: "Petrol",
            subLabel: "SP95 station average · France",
            unitLabel: "€ / L",
            unit: "€ / L",
            currency: "EUR",
            price: franceFuelCatalog.petrolEur,
            change: null,
            changePercent: null,
            scope: "NATIONAL_REFERENCE",
            city: null,
            updatedAt: franceFuelCatalog.petrolUpdatedIso ?? fuelUpdatedAt,
            dataDate: null,
            freshnessLabel: fuelFreshness,
            statusBadge: fuelStatusBadge,
            dataStatus: fuelDataStatus,
            history: [],
            providerName: fuelProviderName,
            source: fuelProviderName,
          }
        : {
            ...makeUnavailableItem(
              "petrol",
              "Petrol",
              fuelUnitLabel,
              fuelSupportedForCountry ? fuelProviderName : null,
              petrolUnavailableReason,
              fuelCurrencyCode
            ),
            unit: fuelUnitLabel,
            statusBadge: "UNAVAILABLE",
            dataStatus: "UNAVAILABLE",
            source: fuelSupportedForCountry ? fuelProviderName : null,
          };

  const dieselItem: MarketPriceItemDto =
    isIndiaFuel && petroleumCityMatch && matchedFuel && matchedFuel.diesel !== null
      ? {
          id: "diesel",
          label: "Diesel",
          subLabel: `PPAC retail · ${petroleumCityMatch.label}`,
          unitLabel: "₹ / L",
          unit: "₹ / L",
          currency: "INR",
          price: matchedFuel.diesel,
          change: matchedFuel.dieselChange,
          changePercent: matchedFuel.dieselChangePct,
          scope: "CITY",
          city: petroleumCityMatch.label,
          updatedAt: fuelUpdatedAt,
          dataDate: matchedFuel.dataDate,
          changeDate: matchedFuel.dieselChangeDate,
          freshnessLabel: fuelFreshness,
          statusBadge: fuelStatusBadge,
          dataStatus: fuelDataStatus,
          history: matchedFuel.dieselHistory,
          providerName: fuelProviderName,
          source: fuelProviderName,
        }
      : isFranceFuel && franceFuelCatalog && franceFuelCatalog.dieselEur !== null
        ? {
            id: "diesel",
            label: "Diesel",
            subLabel: "Gazole station average · France",
            unitLabel: "€ / L",
            unit: "€ / L",
            currency: "EUR",
            price: franceFuelCatalog.dieselEur,
            change: null,
            changePercent: null,
            scope: "NATIONAL_REFERENCE",
            city: null,
            updatedAt: franceFuelCatalog.dieselUpdatedIso ?? fuelUpdatedAt,
            dataDate: null,
            freshnessLabel: fuelFreshness,
            statusBadge: fuelStatusBadge,
            dataStatus: fuelDataStatus,
            history: [],
            providerName: fuelProviderName,
            source: fuelProviderName,
          }
        : {
            ...makeUnavailableItem(
              "diesel",
              "Diesel",
              fuelUnitLabel,
              fuelSupportedForCountry ? fuelProviderName : null,
              dieselUnavailableReason,
              fuelCurrencyCode
            ),
            unit: fuelUnitLabel,
            statusBadge: "UNAVAILABLE",
            dataStatus: "UNAVAILABLE",
            source: fuelSupportedForCountry ? fuelProviderName : null,
          };

  // If fresh fetch completely failed across all sources, fall back cleanly to stale cached response
  const hasAnyMetals = Boolean(metalsEntry && (metalsEntry.gold24k.price !== null || metalsEntry.silver.price !== null));
  const hasAnyRetail = Boolean(retailRates);
  const hasAnyFuel = petrolItem.price !== null || dieselItem.price !== null;

  if (!currencyUnsupported && !hasAnyMetals && !hasAnyRetail && !hasAnyFuel && staleFallback) {
    const staleBody: MarketPulseResponseDto = {
      ...staleFallback.data,
      gold24k: {
        ...staleFallback.data.gold24k,
        freshnessLabel: "Stale",
        statusBadge: staleFallback.data.gold24k.price !== null ? "STALE" : "UNAVAILABLE",
        dataStatus: staleFallback.data.gold24k.price !== null ? "STALE" : "UNAVAILABLE",
      },
      gold22k: {
        ...staleFallback.data.gold22k,
        freshnessLabel: "Stale",
        statusBadge: staleFallback.data.gold22k.price !== null ? "STALE" : "UNAVAILABLE",
        dataStatus: staleFallback.data.gold22k.price !== null ? "STALE" : "UNAVAILABLE",
      },
      silver: {
        ...staleFallback.data.silver,
        freshnessLabel: "Stale",
        statusBadge: staleFallback.data.silver.price !== null ? "STALE" : "UNAVAILABLE",
        dataStatus: staleFallback.data.silver.price !== null ? "STALE" : "UNAVAILABLE",
      },
      retailGold24k: staleFallback.data.retailGold24k
        ? {
            ...staleFallback.data.retailGold24k,
            freshnessLabel: "Stale",
            statusBadge: staleFallback.data.retailGold24k.price !== null ? "STALE" : "UNAVAILABLE",
            dataStatus: staleFallback.data.retailGold24k.price !== null ? "STALE" : "UNAVAILABLE",
          }
        : null,
      retailGold22k: staleFallback.data.retailGold22k
        ? {
            ...staleFallback.data.retailGold22k,
            freshnessLabel: "Stale",
            statusBadge: staleFallback.data.retailGold22k.price !== null ? "STALE" : "UNAVAILABLE",
            dataStatus: staleFallback.data.retailGold22k.price !== null ? "STALE" : "UNAVAILABLE",
          }
        : null,
      retailSilver: staleFallback.data.retailSilver
        ? {
            ...staleFallback.data.retailSilver,
            freshnessLabel: "Stale",
            statusBadge: staleFallback.data.retailSilver.price !== null ? "STALE" : "UNAVAILABLE",
            dataStatus: staleFallback.data.retailSilver.price !== null ? "STALE" : "UNAVAILABLE",
          }
        : null,
      // Fuel items must not retain their pre-failure badges (e.g. LIVE/LATEST_PUBLISHED).
      petrol: {
        ...staleFallback.data.petrol,
        freshnessLabel: staleFallback.data.petrol.price !== null ? "Stale" : "Unavailable",
        statusBadge: staleFallback.data.petrol.price !== null ? "STALE" : "UNAVAILABLE",
        dataStatus: staleFallback.data.petrol.price !== null ? "STALE" : "UNAVAILABLE",
      },
      diesel: {
        ...staleFallback.data.diesel,
        freshnessLabel: staleFallback.data.diesel.price !== null ? "Stale" : "Unavailable",
        statusBadge: staleFallback.data.diesel.price !== null ? "STALE" : "UNAVAILABLE",
        dataStatus: staleFallback.data.diesel.price !== null ? "STALE" : "UNAVAILABLE",
      },
      stale: true,
      groups: {
        metals: {
          ...staleFallback.data.groups.metals,
          stale: true,
          freshnessLabel: "Stale",
          statusBadge: "STALE",
          dataStatus: "STALE",
        },
        retailMetals: staleFallback.data.groups.retailMetals
          ? {
              ...staleFallback.data.groups.retailMetals,
              stale: true,
              freshnessLabel: "Stale",
              statusBadge: "STALE",
              dataStatus: "STALE",
            }
          : null,
        fuel: {
          ...staleFallback.data.groups.fuel,
          stale: true,
          freshnessLabel: "Stale",
          statusBadge: "STALE",
          dataStatus: "STALE",
        },
      },
      notice: "Showing cached market rates while upstream provider refresh retries.",
      generatedAt: new Date(nowMs).toISOString(),
    };
    return {
      httpStatus: 200,
      cacheControl: "no-store",
      body: staleBody,
    };
  }

  const metalsCityEntry =
    fuelSupportedForCountry && selectedCity
      ? metalsEntry?.cityMap[normalizeMarketCityKey(selectedCity)]
      : undefined;
  const currencySym = country.currencySymbol?.trim() || "";
  const currencyCode = country.currencyCode ?? "UNSUPPORTED";
  const goldUnit = currencySym ? `${currencySym} / 10g` : "per 10g";
  const silverUnit = currencySym ? `${currencySym} / kg` : "per kg";
  const metalUnavailableMsg = currencyUnsupported
    ? unsupportedCurrencyReason || `Unsupported currency for ${country.name}`
    : "Bullion rates unavailable";

  const g24Item =
    metalsCityEntry?.gold24k ??
    metalsEntry?.gold24k ??
    makeUnavailableItem("gold_24k", "Gold 24K", goldUnit, null, metalUnavailableMsg, currencyCode);
  const g22Item =
    metalsCityEntry?.gold22k ??
    metalsEntry?.gold22k ??
    makeUnavailableItem("gold_22k", "Gold 22K", goldUnit, null, metalUnavailableMsg, currencyCode);
  const silverItem =
    metalsCityEntry?.silver ??
    metalsEntry?.silver ??
    makeUnavailableItem(
      "silver",
      "Silver",
      silverUnit,
      null,
      currencyUnsupported ? metalUnavailableMsg : "Silver rate unavailable",
      currencyCode
    );

  // Build India city market estimate items cleanly from Nebula Metals (or licensed RETAIL_GOLD_FEED_URL)
  const buildRetailUnavailable = (
    id: MarketPriceItemDto["id"],
    label: string,
    unitLabel: string,
    reason = retailResult.errorReason ??
      (retailConfigured ? "City bullion rate unavailable" : "NEBULA_API_KEY not configured")
  ): MarketPriceItemDto => ({
    ...makeUnavailableItem(
      id,
      label,
      unitLabel,
      retailConfigured ? retailRates?.providerName ?? (nebulaApiKey ? "Nebula Metals" : "Permitted India Retail Feed") : null,
      reason,
      "INR"
    ),
    unit: unitLabel,
    source: retailConfigured ? retailRates?.providerName ?? (nebulaApiKey ? "Nebula Metals" : "Permitted India Retail Feed") : null,
    statusBadge: "UNAVAILABLE",
    dataStatus: "UNAVAILABLE",
    makingChargesIncluded: false,
    gstIncluded: null,
  });

  const buildRetailItem = (
    id: MarketPriceItemDto["id"],
    label: string,
    unitLabel: string,
    price: number | null,
    missingReason: string
  ): MarketPriceItemDto | null => {
    if (country.code !== "IN" || currencyUnsupported) return null;
    if (!retailRates || price === null) {
      return buildRetailUnavailable(id, label, unitLabel, retailRates ? missingReason : undefined);
    }

    const isSilver = id === "silver_retail";
    const itemUpdatedAt = (isSilver ? retailRates.silverUpdatedAtIso : retailRates.updatedAtIso) ?? retailRates.updatedAtIso;
    // A fresh HTTP fetch of an old publication must still surface as stale.
    const itemAgeStale = isQuoteOlderThan(itemUpdatedAt, RETAIL_QUOTE_STALE_MS, nowMs);
    const itemStale =
      (isSilver ? Boolean(retailRates.silverStale ?? retailStale) : Boolean(retailRates.goldStale ?? retailStale)) ||
      itemAgeStale;
    const itemFromCache = isSilver ? Boolean(retailRates.silverFromCache) : Boolean(retailRates.goldFromCache);
    const isNebula = retailRates.providerName === "Nebula Metals";

    // Silver retail is a national rate even at retail level; gold is city-specific only when
    // the provider confirms a retail, city-scoped response.
    const scopeLabel = isSilver && isNebula
      ? "India national est."
      : retailRates.isCityScoped && retailRates.city
        ? retailRates.city
        : "India national est.";
    const gstText =
      retailRates.gstIncluded === true
        ? "Incl. GST"
        : retailRates.gstIncluded === false
          ? "Excl. GST"
          : "GST unspecified";
    const makingText = retailRates.makingChargesIncluded
      ? "Making charges incl."
      : "Making charges excl.";
    // Retail updates are semi-daily; use the retail-specific 72h threshold rather than the
    // generic 24h label so the text and badge never contradict each other.
    const retailFreshness: MarketFreshnessLabel = itemStale
      ? "Stale"
      : itemUpdatedAt
        ? "Latest rates"
        : "Updated today";

    const statusBadge: MarketStatusBadge = itemStale
      ? "STALE"
      : itemFromCache
        ? "CACHED"
        : "LATEST_PUBLISHED";
    const dataStatus = itemStale
      ? "STALE"
      : itemFromCache
        ? "CACHED"
        : "LATEST_PUBLISHED";

    return {
      id,
      label,
      subLabel: `${retailRates.providerName} · ${scopeLabel} · ${gstText} · ${makingText}`,
      unitLabel,
      unit: unitLabel,
      currency: "INR",
      price,
      change: null,
      changePercent: null,
      scope: isSilver && isNebula ? "RETAIL_REFERENCE" : retailRates.isCityScoped ? "CITY" : "RETAIL_REFERENCE",
      city: isSilver && isNebula ? null : retailRates.isCityScoped ? retailRates.city : null,
      updatedAt: itemUpdatedAt,
      dataDate: retailRates.dataDate ?? null,
      freshnessLabel: retailFreshness,
      statusBadge,
      dataStatus,
      confidence: retailRates.confidence ?? null,
      purityNote: `${gstText} · ${makingText}`,
      sourceNote: isNebula
        ? retailRates.isCityScoped && !(isSilver)
          ? `${retailRates.providerName} (city retail estimate)`
          : `${retailRates.providerName} (India retail estimate)`
        : retailRates.providerName,
      scopeLabel,
      gstIncluded: retailRates.gstIncluded,
      makingChargesIncluded: retailRates.makingChargesIncluded,
      history: [],
      providerName: retailRates.providerName,
      source: retailRates.providerName,
    };
  };

  const retailGold24k = buildRetailItem(
    "gold_24k_retail",
    "Gold 24K Est.",
    "₹ / 10g",
    retailRates?.gold24kPer10g ?? null,
    "Price unavailable for this city."
  );
  const retailGold22k = buildRetailItem(
    "gold_22k_retail",
    "Gold 22K Est.",
    "₹ / 10g",
    retailRates?.gold22kPer10g ?? null,
    "Price unavailable for this city."
  );
  const retailSilver = buildRetailItem(
    "silver_retail",
    "Silver Est.",
    "₹ / kg",
    retailRates?.silverPerKg ?? null,
    "Silver estimate unavailable from source"
  );

  const metalsFreshness: MarketFreshnessLabel = hasAnyMetals
    ? resolveHonestFreshnessLabel(metalsEntry?.updatedAtIso, metalsStale, nowMs)
    : "Unavailable";

  const status: MarketPulseResponseDto["status"] =
    hasAnyMetals && hasAnyFuel ? "OK" : hasAnyMetals || hasAnyRetail || hasAnyFuel ? "PARTIAL" : "UNAVAILABLE";

  const notice = currencyUnsupported
    ? unsupportedCurrencyReason || `Currency conversion unavailable for ${country.name}.`
    : !fuelSupportedForCountry
      ? `Fuel prices unavailable for ${country.name}; showing ${currencyCode} market estimates.`
      : isIndiaFuel && isUnsupportedIndianFuelCity
        ? `Fuel prices unavailable for ${selectedCity}; PPAC metro rates cover Delhi, Mumbai, Chennai & Kolkata.`
        : status === "PARTIAL" && country.code === "IN" && !nebulaApiKey && !hasDedicatedRetailFeed && !hasAnyRetail
          ? `Showing PPAC fuel. Configure NEBULA_API_KEY on server for India city Gold/Silver estimates.`
          : status === "PARTIAL" && !hasAnyFuel
            ? fuelErrorReason || "Fuel prices temporarily unavailable from provider."
            : status === "UNAVAILABLE"
              ? "Market providers are temporarily unreachable."
              : null;

  const finalizeSpotItem = (item: MarketPriceItemDto): MarketPriceItemDto => {
    if (item.price === null) {
      return {
        ...item,
        unit: item.unit ?? item.unitLabel,
        source: item.source ?? item.providerName,
        statusBadge: "UNAVAILABLE",
        dataStatus: "UNAVAILABLE",
      };
    }
    if (metalsStale) {
      return {
        ...item,
        unit: item.unit ?? item.unitLabel,
        source: item.source ?? item.providerName,
        freshnessLabel: "Stale",
        statusBadge: "STALE",
        dataStatus: "STALE",
      };
    }
    return {
      ...item,
      unit: item.unit ?? item.unitLabel,
      source: item.source ?? item.providerName,
      statusBadge: item.statusBadge ?? "LIVE",
      // Keep the data status aligned with the badge: a missing provider timestamp is not LIVE.
      dataStatus:
        item.dataStatus ??
        (item.statusBadge === "LATEST_PUBLISHED" ? "LATEST_PUBLISHED" : "LIVE"),
    };
  };

  const retailHasAnyAvailable = Boolean(
    retailRates &&
      (retailRates.gold24kPer10g !== null ||
        retailRates.gold22kPer10g !== null ||
        retailRates.silverPerKg !== null)
  );
  const retailGroupCached = Boolean(
    retailRates && retailRates.goldFromCache && (retailRates.silverPerKg === null || retailRates.silverFromCache)
  );
  const retailGroupStatusBadge: MarketStatusBadge = !retailHasAnyAvailable
    ? "UNAVAILABLE"
    : retailStale
      ? "STALE"
      : retailGroupCached
        ? "CACHED"
        : "LATEST_PUBLISHED";
  const retailGroupDataStatus = !retailHasAnyAvailable
    ? "UNAVAILABLE"
    : retailStale
      ? "STALE"
      : retailGroupCached
        ? "CACHED"
        : "LIVE";

  const responseBody: MarketPulseResponseDto = {
    status,
    selectedCountryCode: country.code,
    selectedCountryName: country.name,
    selectedCurrencyCode: country.currencyCode,
    selectedCurrencySymbol: country.currencySymbol,
    currencySupportedForCountry: !currencyUnsupported,
    fxRateFromUsd,
    fxUpdatedAt: fxUpdatedAtIso,
    spotUpdatedAt: spotUpdatedAtIso ?? metalsEntry?.updatedAtIso ?? null,
    fuelSupportedForCountry,
    supportedCountries: MARKET_COUNTRIES,
    selectedCity: isIndiaFuel ? selectedCity : null,
    defaultCity: isIndiaFuel ? defaultCity : null,
    selectedCityIsDefault: isIndiaFuel ? selectedCityIsDefault : false,
    supportedCities: isIndiaFuel ? supportedCities : [],
    gold24k: finalizeSpotItem(g24Item),
    gold22k: finalizeSpotItem(g22Item),
    silver: finalizeSpotItem(silverItem),
    retailGold24k,
    retailGold22k,
    retailSilver,
    petrol: petrolItem,
    diesel: dieselItem,
    crudeOil: null,
    groups: {
      metals: {
        updatedAt: metalsEntry?.updatedAtIso ?? null,
        freshnessLabel: metalsFreshness,
        // Group LIVE requires verified timestamps for BOTH gold and silver quotes;
        // a single missing timestamp downgrades the whole group to LATEST_PUBLISHED.
        statusBadge: !hasAnyMetals
          ? "UNAVAILABLE"
          : metalsStale
            ? "STALE"
            : metalsEntry?.gold24k.updatedAt && metalsEntry?.silver.updatedAt
              ? "LIVE"
              : "LATEST_PUBLISHED",
        dataStatus: !hasAnyMetals
          ? "UNAVAILABLE"
          : metalsStale
            ? "STALE"
            : metalsEntry?.gold24k.updatedAt && metalsEntry?.silver.updatedAt
              ? "LIVE"
              : "LATEST_PUBLISHED",
        stale: metalsStale,
        providerName: metalsEntry?.providerName ?? (currencyUnsupported ? "Unsupported currency" : "Unavailable"),
        source: metalsEntry?.providerName ?? (currencyUnsupported ? "Unsupported currency" : "Unavailable"),
        providerConfigured: !currencyUnsupported,
      },
      retailMetals:
        country.code === "IN" && !currencyUnsupported
          ? {
              updatedAt: retailRates?.updatedAtIso ?? null,
              freshnessLabel: !retailHasAnyAvailable
                ? "Unavailable"
                : retailStale
                  ? "Stale"
                  : retailRates?.updatedAtIso
                    ? "Latest rates"
                    : "Updated today",
              statusBadge: retailGroupStatusBadge,
              dataStatus: retailGroupDataStatus,
              stale: retailStale,
              providerName:
                retailRates?.providerName ??
                (nebulaApiKey ? "Nebula Metals" : "NEBULA_API_KEY not configured"),
              source:
                retailRates?.providerName ??
                (nebulaApiKey ? "Nebula Metals" : "NEBULA_API_KEY not configured"),
              providerConfigured: retailConfigured,
            }
          : null,
      fuel: {
        updatedAt: fuelUpdatedAt,
        freshnessLabel: fuelFreshness,
        statusBadge: fuelStatusBadge,
        dataStatus: fuelDataStatus,
        stale: fuelEffectiveStale,
        providerName: !fuelSupportedForCountry
          ? "No provider coverage"
          : fuelProviderName,
        source: !fuelSupportedForCountry
          ? "No provider coverage"
          : fuelProviderName,
        providerConfigured: fuelConfigured,
      },
    },
    attributions,
    stale: metalsStale || retailStale || fuelEffectiveStale,
    notice,
    generatedAt: new Date(nowMs).toISOString(),
  };

  if (status !== "UNAVAILABLE" || currencyUnsupported) {
    getMarketCache().set(cacheKey, { data: responseBody, cachedAtMs: nowMs });
  }

  return {
    httpStatus: currencyUnsupported ? 200 : status === "UNAVAILABLE" ? 503 : 200,
    cacheControl: "no-store",
    body: responseBody,
  };
}

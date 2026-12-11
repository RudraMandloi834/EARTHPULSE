/**
 * INR exchange-rate intelligence for EARTHPULSE.
 *
 * Provider: ExchangeRate-API Open Access endpoint (keyless, attribution required).
 * The open endpoint publishes one verified reference quote per day, so fresh quotes
 * are labelled DELAYED — never LIVE. If a refresh fails, the last verified snapshot
 * is served as STALE; if nothing verified exists, UNAVAILABLE is returned. Rates are
 * never fabricated or inferred from another currency.
 */

import type {
  CurrencyRateDto,
  RateUpdateFrequency,
} from "@/lib/api";
import { fetchJsonWithRetry, type FetchLike } from "@/lib/server/weather/httpClient";
import { BoundedTtlCache } from "@/lib/server/weather/weatherCache";
import {
  getCurrencyDefinition,
  normalizeCurrencyCode,
} from "./countryCurrency";

const DEFAULT_EXCHANGE_RATE_URL = "https://open.er-api.com/v6/latest/INR";

export const EXCHANGE_RATE_CACHE_TTL_MS = 60 * 60 * 1000; // 1 hour
export const MAX_EXCHANGE_RATE_STALE_AGE_MS = 7 * 24 * 60 * 60 * 1000; // 7 days
const BASE_CURRENCY = "INR";

const PROVIDER_NAME = "ExchangeRate-API (Open Access)";
const PROVIDER_URL = "https://www.exchangerate-api.com/docs/free";
const ATTRIBUTION = "Rates by ExchangeRate-API (Open Access)";
const ATTRIBUTION_URL = "https://www.exchangerate-api.com";

interface OpenErApiResponse {
  result?: string;
  provider?: string;
  documentation?: string;
  terms_of_use?: string;
  time_last_update_unix?: number;
  time_next_update_unix?: number;
  base_code?: string;
  rates?: Record<string, unknown>;
}

interface RateSnapshot {
  baseCode: string;
  /** Units of the quoted currency per 1 INR, exactly as published by the provider. */
  rates: Record<string, number>;
  timeLastUpdateUnix: number | null;
  timeNextUpdateUnix: number | null;
  retrievedAt: string;
}

interface LoadedSnapshot {
  snapshot: RateSnapshot;
  cached: boolean;
  stale: boolean;
}

export interface ExchangeRateOptions {
  fetchImpl?: FetchLike;
  nowMs?: number;
  skipCache?: boolean;
  exchangeRateUrl?: string;
}

const snapshotCache = new BoundedTtlCache<RateSnapshot>(
  EXCHANGE_RATE_CACHE_TTL_MS,
  8,
  MAX_EXCHANGE_RATE_STALE_AGE_MS
);

const previousSnapshots = new Map<string, RateSnapshot>();
const inFlight = new Map<string, Promise<LoadedSnapshot>>();

export function clearExchangeRateCaches(): void {
  snapshotCache.clear();
  previousSnapshots.clear();
  inFlight.clear();
}

function toSafeTimestamp(value: unknown): number | null {
  if (typeof value !== "number" || !Number.isFinite(value) || value <= 0) {
    return null;
  }
  const ms = value * 1000;
  return Number.isFinite(ms) ? value : null;
}

function parseProviderRates(raw: unknown): Record<string, number> {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
    throw new Error("Exchange-rate provider returned an invalid rates object");
  }
  const parsed: Record<string, number> = {};
  for (const [key, value] of Object.entries(raw as Record<string, unknown>)) {
    const code = key.trim().toUpperCase();
    if (!/^[A-Z]{3}$/.test(code)) continue;
    if (typeof value !== "number" || !Number.isFinite(value) || value <= 0) continue;
    parsed[code] = value;
  }
  if (Object.keys(parsed).length === 0) {
    throw new Error("Exchange-rate provider returned no usable rates");
  }
  parsed[BASE_CURRENCY] = 1;
  return parsed;
}

async function fetchSnapshot(
  nowMs: number,
  options: ExchangeRateOptions
): Promise<RateSnapshot> {
  const baseUrl =
    options.exchangeRateUrl ??
    process.env.EXCHANGE_RATE_API_URL?.trim() ??
    DEFAULT_EXCHANGE_RATE_URL;

  const raw = await fetchJsonWithRetry<OpenErApiResponse>(baseUrl, {
    providerName: "ExchangeRate-API",
    timeoutMs: 7000,
    maxRetries: 1,
    fetchImpl: options.fetchImpl,
  });

  if (raw.result && raw.result !== "success") {
    throw new Error("Exchange-rate provider reported a non-success result");
  }
  if (raw.base_code && raw.base_code.trim().toUpperCase() !== BASE_CURRENCY) {
    throw new Error("Exchange-rate provider returned an unexpected base currency");
  }

  return {
    baseCode: BASE_CURRENCY,
    rates: parseProviderRates(raw.rates),
    timeLastUpdateUnix: toSafeTimestamp(raw.time_last_update_unix),
    timeNextUpdateUnix: toSafeTimestamp(raw.time_next_update_unix),
    retrievedAt: new Date(nowMs).toISOString(),
  };
}

async function loadSnapshot(
  nowMs: number,
  options: ExchangeRateOptions
): Promise<LoadedSnapshot> {
  if (!options.skipCache) {
    const fresh = snapshotCache.getFresh(BASE_CURRENCY, nowMs);
    if (fresh) {
      return { snapshot: fresh.value, cached: true, stale: false };
    }
    const pending = inFlight.get(BASE_CURRENCY);
    if (pending) {
      return pending;
    }
  }

  const task = (async (): Promise<LoadedSnapshot> => {
    const previous = snapshotCache.getStale(BASE_CURRENCY, nowMs);
    try {
      const snapshot = await fetchSnapshot(nowMs, options);
      if (previous) {
        previousSnapshots.set(BASE_CURRENCY, previous.value);
      }
      snapshotCache.set(BASE_CURRENCY, snapshot, snapshot.retrievedAt, nowMs);
      return { snapshot, cached: false, stale: false };
    } catch (err) {
      const stale = snapshotCache.getStale(BASE_CURRENCY, nowMs);
      if (stale) {
        return { snapshot: stale.value, cached: true, stale: true };
      }
      throw err;
    }
  })();

  if (!options.skipCache) {
    inFlight.set(BASE_CURRENCY, task);
  }

  try {
    return await task;
  } finally {
    if (inFlight.get(BASE_CURRENCY) === task) {
      inFlight.delete(BASE_CURRENCY);
    }
  }
}

function resolveUpdateFrequency(
  lastUnix: number | null,
  nextUnix: number | null
): RateUpdateFrequency {
  if (lastUnix == null || nextUnix == null || nextUnix <= lastUnix) {
    return "DAILY";
  }
  const intervalSec = nextUnix - lastUnix;
  if (intervalSec <= 90) return "MINUTE";
  if (intervalSec <= 2 * 60 * 60) return "HOURLY";
  return "DAILY";
}

function resolveRefreshAfterMs(
  snapshot: RateSnapshot,
  nowMs: number,
  stale: boolean
): number {
  const minMs = 5 * 60 * 1000;
  const maxMs = 24 * 60 * 60 * 1000;
  if (stale) return minMs;
  if (snapshot.timeNextUpdateUnix != null) {
    const remaining = snapshot.timeNextUpdateUnix * 1000 - nowMs;
    return Math.min(maxMs, Math.max(minMs, remaining));
  }
  return 6 * 60 * 60 * 1000;
}

function isoFromUnix(unix: number | null): string | null {
  if (unix == null) return null;
  const ms = unix * 1000;
  if (!Number.isFinite(ms)) return null;
  return new Date(ms).toISOString();
}

function unavailableRate(
  currencyCode: string,
  countryCode: string | null,
  retrievedAt: string,
  warning: string
): CurrencyRateDto {
  return {
    status: "UNAVAILABLE",
    currency: getCurrencyDefinition(currencyCode),
    countryCode,
    inrPerUnit: null,
    inrPer10: null,
    inrPer100: null,
    previousInrPerUnit: null,
    changePercent: null,
    changeDirection: null,
    provider: PROVIDER_NAME,
    providerUrl: PROVIDER_URL,
    attribution: ATTRIBUTION,
    attributionUrl: ATTRIBUTION_URL,
    quoteTimestamp: null,
    lastSuccessfulUpdate: null,
    nextUpdate: null,
    updateFrequency: "DAILY",
    refreshAfterMs: 5 * 60 * 1000,
    cached: false,
    stale: false,
    warnings: [warning],
  };
}

function identityRate(
  countryCode: string | null,
  nowMs: number
): CurrencyRateDto {
  const nowIso = new Date(nowMs).toISOString();
  return {
    status: "LIVE",
    currency: getCurrencyDefinition("INR"),
    countryCode: countryCode ?? "IN",
    inrPerUnit: 1,
    inrPer10: 10,
    inrPer100: 100,
    previousInrPerUnit: 1,
    changePercent: 0,
    changeDirection: "FLAT",
    provider: "Fixed identity (Indian rupee)",
    providerUrl: "https://www.rbi.org.in/",
    attribution: "INR identity — no conversion applied",
    attributionUrl: "https://www.rbi.org.in/",
    quoteTimestamp: nowIso,
    lastSuccessfulUpdate: nowIso,
    nextUpdate: null,
    updateFrequency: "IDENTITY",
    refreshAfterMs: 24 * 60 * 60 * 1000,
    cached: false,
    stale: false,
    warnings: [],
  };
}

export async function getCurrencyRate(
  currencyCodeInput: string,
  countryCode: string | null = null,
  options: ExchangeRateOptions = {}
): Promise<CurrencyRateDto> {
  const currencyCode = normalizeCurrencyCode(currencyCodeInput);
  const nowMs = options.nowMs ?? Date.now();
  const retrievedAt = new Date(nowMs).toISOString();

  if (currencyCode === BASE_CURRENCY) {
    return identityRate(countryCode, nowMs);
  }

  let loaded: LoadedSnapshot;
  try {
    loaded = await loadSnapshot(nowMs, options);
  } catch {
    return unavailableRate(
      currencyCode,
      countryCode,
      retrievedAt,
      "No verified INR quote is currently available from the exchange-rate provider."
    );
  }

  const { snapshot, cached, stale } = loaded;
  const providerRate = snapshot.rates[currencyCode];
  if (providerRate == null || !Number.isFinite(providerRate) || providerRate <= 0) {
    return {
      ...unavailableRate(
        currencyCode,
        countryCode,
        retrievedAt,
        `The exchange-rate provider does not publish a verified INR quote for ${currencyCode}. No rate was inferred.`
      ),
      cached,
      stale,
    };
  }

  const inrPerUnit = 1 / providerRate;
  const previousSnapshot = previousSnapshots.get(BASE_CURRENCY);
  const previousProviderRate = previousSnapshot?.rates[currencyCode];
  const previousInrPerUnit =
    previousProviderRate != null &&
    Number.isFinite(previousProviderRate) &&
    previousProviderRate > 0
      ? 1 / previousProviderRate
      : null;

  let changePercent: number | null = null;
  let changeDirection: CurrencyRateDto["changeDirection"] = null;
  if (previousInrPerUnit != null && previousInrPerUnit > 0) {
    changePercent = ((inrPerUnit - previousInrPerUnit) / previousInrPerUnit) * 100;
    if (!Number.isFinite(changePercent)) {
      changePercent = null;
    } else if (Math.abs(changePercent) < 0.001) {
      changeDirection = "FLAT";
    } else {
      changeDirection = changePercent > 0 ? "UP" : "DOWN";
    }
  }

  const updateFrequency = resolveUpdateFrequency(
    snapshot.timeLastUpdateUnix,
    snapshot.timeNextUpdateUnix
  );
  const warnings: string[] = [];
  if (stale) {
    warnings.push("Refresh failed; showing the last verified cached quote.");
  }

  return {
    status: stale ? "STALE" : updateFrequency === "MINUTE" ? "LIVE" : "DELAYED",
    currency: getCurrencyDefinition(currencyCode),
    countryCode,
    inrPerUnit,
    inrPer10: inrPerUnit * 10,
    inrPer100: inrPerUnit * 100,
    previousInrPerUnit,
    changePercent,
    changeDirection,
    provider: PROVIDER_NAME,
    providerUrl: PROVIDER_URL,
    attribution: ATTRIBUTION,
    attributionUrl: ATTRIBUTION_URL,
    quoteTimestamp: isoFromUnix(snapshot.timeLastUpdateUnix),
    lastSuccessfulUpdate: snapshot.retrievedAt,
    nextUpdate: isoFromUnix(snapshot.timeNextUpdateUnix),
    updateFrequency,
    refreshAfterMs: resolveRefreshAfterMs(snapshot, nowMs, stale),
    cached,
    stale,
    warnings,
  };
}

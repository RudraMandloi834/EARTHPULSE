/**
 * Reverse geocoding for EARTHPULSE location intelligence.
 *
 * Primary provider: Nominatim / OpenStreetMap (keyless, max 1 request/second,
 * requires application User-Agent and OSM attribution).
 * Fallback/classifier: BigDataCloud reverse-geocode-client (keyless) used only when
 * Nominatim cannot resolve a point, so oceans and remote points are classified
 * honestly instead of being guessed from proximity.
 *
 * The exact user-clicked coordinates are always preserved. Provider coordinates are
 * reported separately and never overwrite the selection.
 */

import type {
  LocalityKind,
  ReverseGeocodeLocationDto,
} from "@/lib/api";
import { fetchJsonWithRetry, type FetchLike } from "@/lib/server/weather/httpClient";
import { validateAndParseCoordinates } from "@/lib/server/weather/weatherService";
import { BoundedTtlCache } from "@/lib/server/weather/weatherCache";
import { getFlagEmoji } from "./countryCurrency";

const DEFAULT_NOMINATIM_URL = "https://nominatim.openstreetmap.org/reverse";
const DEFAULT_BIGDATACLOUD_URL =
  "https://api.bigdatacloud.net/data/reverse-geocode-client";

export const REVERSE_GEOCODE_CACHE_TTL_MS = 7 * 24 * 60 * 60 * 1000; // 7 days
export const MAX_REVERSE_GEOCODE_STALE_AGE_MS = 30 * 24 * 60 * 60 * 1000; // 30 days
const CACHE_PRECISION = 3; // ~110 m at the equator: precise enough for locality reuse.
const NOMINATIM_MIN_INTERVAL_MS = 1100; // Policy: absolute maximum of 1 request/second.

const NOMINATIM_ATTRIBUTION = "© OpenStreetMap contributors, ODbL 1.0";
const NOMINATIM_ATTRIBUTION_URL = "https://www.openstreetmap.org/copyright";
const BIGDATACLOUD_ATTRIBUTION = "BigDataCloud reverse geocode";
const BIGDATACLOUD_ATTRIBUTION_URL =
  "https://www.bigdatacloud.com/free-api/free-reverse-geocode-to-city-api";

interface NominatimAddress {
  [key: string]: string | undefined;
}

interface NominatimResponse {
  error?: string;
  lat?: string;
  lon?: string;
  display_name?: string;
  name?: string;
  category?: string;
  type?: string;
  address?: NominatimAddress;
  extratags?: Record<string, string>;
}

interface BigDataCloudInfoEntry {
  name?: string;
  description?: string;
  order?: number;
}

interface BigDataCloudResponse {
  latitude?: number;
  longitude?: number;
  countryName?: string;
  countryCode?: string;
  principalSubdivision?: string;
  city?: string;
  locality?: string;
  localityInfo?: {
    administrative?: BigDataCloudInfoEntry[];
    informative?: BigDataCloudInfoEntry[];
  };
}

export interface ReverseGeocodeOptions {
  fetchImpl?: FetchLike;
  nowMs?: number;
  skipCache?: boolean;
  minIntervalMs?: number;
  nominatimUrl?: string;
  bigDataCloudUrl?: string;
  /** Disable the BigDataCloud ocean/unresolved fallback (useful for tests). */
  oceanProbe?: boolean;
}

const reverseGeocodeCache = new BoundedTtlCache<ReverseGeocodeLocationDto>(
  REVERSE_GEOCODE_CACHE_TTL_MS,
  2000,
  MAX_REVERSE_GEOCODE_STALE_AGE_MS
);

const inFlight = new Map<string, Promise<ReverseGeocodeLocationDto>>();

let nominatimQueue: Promise<void> = Promise.resolve();
let lastNominatimRequestMs = 0;
let nominatimQueued = 0;
const MAX_NOMINATIM_QUEUE = 40;

export function clearReverseGeocodeCache(): void {
  reverseGeocodeCache.clear();
  inFlight.clear();
  nominatimQueue = Promise.resolve();
  lastNominatimRequestMs = 0;
  nominatimQueued = 0;
}

export function formatReverseGeocodeCacheKey(lat: number, lon: number): string {
  const factor = 10 ** CACHE_PRECISION;
  const roundedLat = Math.round(lat * factor) / factor;
  const roundedLon = Math.round(lon * factor) / factor;
  return `${roundedLat.toFixed(CACHE_PRECISION)}:${roundedLon.toFixed(CACHE_PRECISION)}`;
}

function sleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

/**
 * Serializes Nominatim calls so the application never exceeds the provider's
 * one-request-per-second policy, regardless of concurrent globe clicks.
 */
async function runNominatimThrottled<T>(
  task: () => Promise<T>,
  minIntervalMs: number
): Promise<T> {
  if (minIntervalMs <= 0) {
    return task();
  }
  if (nominatimQueued >= MAX_NOMINATIM_QUEUE) {
    throw new Error("Nominatim request queue is full; try again shortly.");
  }
  nominatimQueued += 1;
  const run = nominatimQueue.then(async () => {
    const now = Date.now();
    const waitMs = lastNominatimRequestMs + minIntervalMs - now;
    if (waitMs > 0) {
      await sleep(waitMs);
    }
    lastNominatimRequestMs = Date.now();
    return task();
  });
  nominatimQueue = run.then(
    () => undefined,
    () => undefined
  );
  try {
    return await run;
  } finally {
    nominatimQueued = Math.max(0, nominatimQueued - 1);
  }
}

function sanitizeLabel(value: unknown, maxLength = 180): string | null {
  if (typeof value !== "string") return null;
  const cleaned = value
    .replace(/<[^>]*>/g, " ")
    .replace(/[\u0000-\u001f\u007f]/g, " ")
    .replace(/\s+/g, " ")
    .trim();
  if (!cleaned) return null;
  return cleaned.slice(0, maxLength);
}

function normalizeCountryCode(raw: unknown): string | null {
  if (typeof raw !== "string") return null;
  const code = raw.trim().toUpperCase();
  return /^[A-Z]{2}$/.test(code) ? code : null;
}

function parseProviderCoordinates(
  rawLat: unknown,
  rawLon: unknown
): { lat: number; lon: number } | null {
  const lat = typeof rawLat === "string" || typeof rawLat === "number" ? Number(rawLat) : NaN;
  const lon = typeof rawLon === "string" || typeof rawLon === "number" ? Number(rawLon) : NaN;
  if (
    !Number.isFinite(lat) ||
    !Number.isFinite(lon) ||
    lat < -90 ||
    lat > 90 ||
    lon < -180 ||
    lon > 180
  ) {
    return null;
  }
  return { lat, lon };
}

function distanceKm(
  lat1: number,
  lon1: number,
  lat2: number,
  lon2: number
): number {
  const toRad = (deg: number) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) ** 2;
  return 6371 * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function extractTimezone(extratags?: Record<string, string>): string | null {
  const raw = extratags?.timezone;
  if (!raw) return null;
  const tz = raw.trim();
  if (tz === "UTC" || /^[A-Za-z][A-Za-z0-9_+\-/]*\/[A-Za-z0-9_+\-/]+$/.test(tz)) {
    return tz;
  }
  return null;
}

interface LocalityCandidate {
  name: string;
  kind: LocalityKind;
}

const LOCALITY_KEYS: Array<[string, LocalityKind]> = [
  ["road", "STREET"],
  ["pedestrian", "STREET"],
  ["footway", "STREET"],
  ["neighbourhood", "NEIGHBOURHOOD"],
  ["suburb", "SUBURB"],
  ["village", "VILLAGE"],
  ["hamlet", "VILLAGE"],
  ["town", "TOWN"],
  ["city", "CITY"],
  ["municipality", "MUNICIPALITY"],
  ["city_district", "MUNICIPALITY"],
];

function resolveLocality(address: NominatimAddress): LocalityCandidate | null {
  for (const [key, kind] of LOCALITY_KEYS) {
    const name = sanitizeLabel(address[key]);
    if (name) {
      return { name, kind };
    }
  }
  return null;
}

function resolveOceanName(
  address: NominatimAddress,
  raw: NominatimResponse
): string | null {
  const addressed =
    sanitizeLabel(address.ocean) ??
    sanitizeLabel(address.sea) ??
    sanitizeLabel(address.bay);
  if (addressed) return addressed;
  if (raw.type === "ocean" || raw.type === "sea") {
    return sanitizeLabel(raw.name);
  }
  return null;
}

function buildWarnings(
  clickedLat: number,
  clickedLon: number,
  providerCoords: { lat: number; lon: number } | null
): string[] {
  if (!providerCoords) return [];
  const km = distanceKm(clickedLat, clickedLon, providerCoords.lat, providerCoords.lon);
  if (km <= 1) return [];
  return [
    `Resolved feature is ${km.toFixed(1)} km from the clicked point; the clicked coordinates are retained.`,
  ];
}

function buildUnavailable(
  lat: number,
  lon: number,
  retrievedAt: string,
  warning: string
): ReverseGeocodeLocationDto {
  return {
    status: "UNAVAILABLE",
    latitude: lat,
    longitude: lon,
    providerLatitude: null,
    providerLongitude: null,
    locality: null,
    localityKind: null,
    district: null,
    state: null,
    country: null,
    countryCode: null,
    flag: null,
    timezone: null,
    ocean: null,
    displayName: null,
    provider: "No verified reverse-geocode provider response",
    attribution: "OpenStreetMap / BigDataCloud",
    attributionUrl: NOMINATIM_ATTRIBUTION_URL,
    retrievedAt,
    cached: false,
    stale: false,
    warnings: [warning],
  };
}

function parseNominatimResult(
  raw: NominatimResponse,
  clickedLat: number,
  clickedLon: number,
  retrievedAt: string
): ReverseGeocodeLocationDto | null {
  const address = raw.address ?? {};
  const countryCode = normalizeCountryCode(address.country_code);
  const country = sanitizeLabel(address.country);
  const ocean = resolveOceanName(address, raw);
  const locality = resolveLocality(address);
  const providerCoords = parseProviderCoordinates(raw.lat, raw.lon);
  const displayName = sanitizeLabel(raw.display_name, 240);

  if (!countryCode && !country && !ocean && !displayName) {
    return null;
  }

  let status: ReverseGeocodeLocationDto["status"];
  if (ocean && !locality) {
    status = "OCEAN";
  } else if (countryCode && locality) {
    status = "OK";
  } else if (countryCode || country) {
    status = "COUNTRY_ONLY";
  } else {
    return null;
  }

  const isOcean = status === "OCEAN";
  const warnings = buildWarnings(clickedLat, clickedLon, providerCoords);
  if (status === "COUNTRY_ONLY") {
    warnings.push(
      "Only country-level resolution was returned; no verified locality name is shown."
    );
  }

  return {
    status,
    latitude: clickedLat,
    longitude: clickedLon,
    providerLatitude: providerCoords?.lat ?? null,
    providerLongitude: providerCoords?.lon ?? null,
    locality: isOcean ? null : locality?.name ?? null,
    localityKind: isOcean ? null : locality?.kind ?? null,
    district: isOcean
      ? null
      : sanitizeLabel(address.county) ??
        sanitizeLabel(address.state_district) ??
        sanitizeLabel(address.district),
    state: isOcean
      ? null
      : sanitizeLabel(address.state) ??
        sanitizeLabel(address.province) ??
        sanitizeLabel(address.region),
    country: isOcean ? null : country,
    countryCode: isOcean ? null : countryCode,
    flag: !isOcean && countryCode ? getFlagEmoji(countryCode) : null,
    timezone: isOcean ? null : extractTimezone(raw.extratags),
    ocean: isOcean ? ocean : null,
    displayName,
    provider: "Nominatim (OpenStreetMap)",
    attribution: NOMINATIM_ATTRIBUTION,
    attributionUrl: NOMINATIM_ATTRIBUTION_URL,
    retrievedAt,
    cached: false,
    stale: false,
    warnings,
  };
}

function findOceanEntry(
  entries: BigDataCloudInfoEntry[] | undefined
): string | null {
  if (!entries) return null;
  for (const entry of entries) {
    const name = sanitizeLabel(entry.name);
    const description = sanitizeLabel(entry.description);
    const combined = `${name ?? ""} ${description ?? ""}`;
    if (/\b(?:Ocean|Sea|Gulf|Bay|Strait|Channel)\b/i.test(combined)) {
      return name ?? description;
    }
  }
  return null;
}

function parseBigDataCloudResult(
  raw: BigDataCloudResponse,
  clickedLat: number,
  clickedLon: number,
  retrievedAt: string
): ReverseGeocodeLocationDto | null {
  const countryCode = normalizeCountryCode(raw.countryCode);
  const country = sanitizeLabel(raw.countryName);
  const locality = sanitizeLabel(raw.locality) ?? sanitizeLabel(raw.city);
  const state = sanitizeLabel(raw.principalSubdivision);
  const ocean = findOceanEntry(raw.localityInfo?.informative);

  if (!countryCode && !country && !ocean) {
    return null;
  }

  let status: ReverseGeocodeLocationDto["status"];
  if (ocean && (!countryCode || !locality)) {
    status = "OCEAN";
  } else if (countryCode && locality) {
    status = "OK";
  } else if (countryCode || country) {
    status = "COUNTRY_ONLY";
  } else {
    return null;
  }

  const isOcean = status === "OCEAN";
  const warnings: string[] = [];
  if (status === "OCEAN") {
    warnings.push(
      "No land feature was verified; the point is classified as open water."
    );
  } else {
    warnings.push(
      "Street-level verification was unavailable; a verified locality fallback was used."
    );
  }
  if (status === "COUNTRY_ONLY") {
    warnings.push(
      "Only country-level resolution was returned; no verified locality name is shown."
    );
  }

  return {
    status,
    latitude: clickedLat,
    longitude: clickedLon,
    providerLatitude:
      typeof raw.latitude === "number" && Number.isFinite(raw.latitude)
        ? raw.latitude
        : null,
    providerLongitude:
      typeof raw.longitude === "number" && Number.isFinite(raw.longitude)
        ? raw.longitude
        : null,
    locality: isOcean ? null : locality,
    localityKind: isOcean ? null : locality ? "CITY" : null,
    district: null,
    state: isOcean ? null : state,
    country: isOcean ? null : country,
    countryCode: isOcean ? null : countryCode,
    flag: !isOcean && countryCode ? getFlagEmoji(countryCode) : null,
    timezone: null,
    ocean: isOcean ? ocean : null,
    displayName: isOcean
      ? null
      : [locality, state, country].filter(Boolean).join(", ") || null,
    provider: "BigDataCloud Reverse Geocode",
    attribution: BIGDATACLOUD_ATTRIBUTION,
    attributionUrl: BIGDATACLOUD_ATTRIBUTION_URL,
    retrievedAt,
    cached: false,
    stale: false,
    warnings,
  };
}

async function fetchNominatim(
  lat: number,
  lon: number,
  retrievedAt: string,
  options: ReverseGeocodeOptions
): Promise<ReverseGeocodeLocationDto | null> {
  const baseUrl =
    options.nominatimUrl ??
    process.env.NOMINATIM_REVERSE_URL?.trim() ??
    DEFAULT_NOMINATIM_URL;
  const url = new URL(baseUrl);
  url.searchParams.set("format", "jsonv2");
  url.searchParams.set("lat", String(lat));
  url.searchParams.set("lon", String(lon));
  url.searchParams.set("zoom", "18");
  url.searchParams.set("addressdetails", "1");
  url.searchParams.set("extratags", "1");
  url.searchParams.set("accept-language", "en");
  const contactEmail = process.env.NOMINATIM_CONTACT_EMAIL?.trim();
  if (contactEmail) {
    url.searchParams.set("email", contactEmail);
  }

  const raw = await runNominatimThrottled(
    () =>
      fetchJsonWithRetry<NominatimResponse>(url.toString(), {
        providerName: "Nominatim",
        timeoutMs: 7000,
        maxRetries: 0,
        headers: {
          "User-Agent":
            "EARTHPULSE/1.0 (Earth Intelligence Platform; location intelligence)",
        },
        fetchImpl: options.fetchImpl,
      }),
    options.minIntervalMs ?? NOMINATIM_MIN_INTERVAL_MS
  );

  if (raw.error) {
    return null;
  }
  return parseNominatimResult(raw, lat, lon, retrievedAt);
}

async function fetchBigDataCloud(
  lat: number,
  lon: number,
  retrievedAt: string,
  options: ReverseGeocodeOptions
): Promise<ReverseGeocodeLocationDto | null> {
  const baseUrl =
    options.bigDataCloudUrl ??
    process.env.BIGDATACLOUD_REVERSE_URL?.trim() ??
    DEFAULT_BIGDATACLOUD_URL;
  const url = new URL(baseUrl);
  url.searchParams.set("latitude", String(lat));
  url.searchParams.set("longitude", String(lon));
  url.searchParams.set("localityLanguage", "en");

  const raw = await fetchJsonWithRetry<BigDataCloudResponse>(url.toString(), {
    providerName: "BigDataCloud",
    timeoutMs: 6000,
    maxRetries: 0,
    fetchImpl: options.fetchImpl,
  });

  return parseBigDataCloudResult(raw, lat, lon, retrievedAt);
}

function withCacheFlags(
  value: ReverseGeocodeLocationDto,
  cached: boolean,
  stale: boolean
): ReverseGeocodeLocationDto {
  return { ...value, cached, stale };
}

export async function reverseGeocode(
  lat: number,
  lon: number,
  options: ReverseGeocodeOptions = {}
): Promise<ReverseGeocodeLocationDto> {
  const { lat: safeLat, lon: safeLon } = validateAndParseCoordinates(lat, lon);
  const nowMs = options.nowMs ?? Date.now();
  const retrievedAt = new Date(nowMs).toISOString();
  const key = formatReverseGeocodeCacheKey(safeLat, safeLon);

  if (!options.skipCache) {
    const fresh = reverseGeocodeCache.getFresh(key, nowMs);
    if (fresh) {
      return withCacheFlags(fresh.value, true, false);
    }
    const pending = inFlight.get(key);
    if (pending) {
      return pending;
    }
  }

  const task = (async (): Promise<ReverseGeocodeLocationDto> => {
    let result: ReverseGeocodeLocationDto | null = null;

    try {
      result = await fetchNominatim(safeLat, safeLon, retrievedAt, options);
    } catch {
      result = null;
    }

    if (!result) {
      const oceanProbeDisabled =
        options.oceanProbe === false ||
        process.env.LOCATION_INTELLIGENCE_OCEAN_PROBE?.trim() === "false";
      if (!oceanProbeDisabled) {
        try {
          result = await fetchBigDataCloud(safeLat, safeLon, retrievedAt, options);
        } catch {
          result = null;
        }
      }
    }

    if (result) {
      reverseGeocodeCache.set(key, result, result.retrievedAt, nowMs);
      return result;
    }

    const stale = reverseGeocodeCache.getStale(key, nowMs);
    if (stale) {
      return {
        ...stale.value,
        cached: true,
        stale: true,
        warnings: [
          ...stale.value.warnings,
          "Refresh failed; showing the last verified cached result.",
        ],
      };
    }

    return buildUnavailable(
      safeLat,
      safeLon,
      retrievedAt,
      "No verified place could be resolved for these coordinates. The exact clicked point is retained."
    );
  })();

  if (!options.skipCache) {
    inFlight.set(key, task);
  }

  try {
    return await task;
  } finally {
    if (inFlight.get(key) === task) {
      inFlight.delete(key);
    }
  }
}

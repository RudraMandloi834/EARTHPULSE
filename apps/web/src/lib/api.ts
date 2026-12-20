import { EarthPulseEvent, EventCategory, EventSeverity, VeracityTier } from "@/features/events/demoEvents";

/**
 * Base URL for backend-owned APIs (events, intelligence, publishers, archive).
 *
 * All browser traffic is same-origin. Next.js route handlers proxy these paths to
 * the Render backend server-side (see app/api/v1/[...path]/route.ts), which:
 *  - avoids browser CORS failures when Render's CORS_ALLOWED_ORIGINS is stale,
 *  - removes the old localhost:8080 fallback that silently broke production when
 *    NEXT_PUBLIC_API_BASE_URL was missing at Vercel build time,
 *  - keeps the backend origin server-only.
 */
const API_BASE_URL = "/api/v1";

/**
 * Same-origin proxy entry point that always forwards to the Render backend.
 * Used only as a fallback when a local Next.js data route reports
 * DATABASE_NOT_CONFIGURED (Vercel deployment without Neon credentials).
 */
const BACKEND_FALLBACK_BASE = "/api/v1/backend";

/**
 * Same-origin Next.js / Vercel Route Handler base for first-party Neon news reads
 * and server-side weather, radar, air-quality, and geocoding telemetry.
 * Avoids Render / localhost:8080 dependencies for News and Weather.
 */
const SAME_ORIGIN_NEWS_API_BASE = "/api/v1";
const SAME_ORIGIN_WEATHER_API_BASE = "/api/v1";

const FEED_REQUEST_TIMEOUT_MS = 12_000;
const MARKET_REQUEST_TIMEOUT_MS = 10_000;
const EVENTS_REQUEST_TIMEOUT_MS = 8_000;
const SUPPORT_REQUEST_TIMEOUT_MS = 6_000;

interface TimedSignal {
  signal: AbortSignal;
  timedOut: () => boolean;
  cleanup: () => void;
}

/**
 * Binds an optional caller AbortSignal to a bounded timeout so a stalled
 * upstream can never leave a widget loading forever. Callers distinguish a
 * timeout from a deliberate supersede via `timedOut()`.
 */
function createTimedSignal(
  externalSignal: AbortSignal | undefined,
  timeoutMs: number
): TimedSignal {
  const controller = new AbortController();
  let didTimeout = false;
  const timeoutId = setTimeout(() => {
    didTimeout = true;
    controller.abort();
  }, timeoutMs);
  const onExternalAbort = () => controller.abort();
  if (externalSignal) {
    if (externalSignal.aborted) {
      controller.abort();
    } else {
      externalSignal.addEventListener("abort", onExternalAbort, { once: true });
    }
  }
  return {
    signal: controller.signal,
    timedOut: () => didTimeout,
    cleanup: () => {
      clearTimeout(timeoutId);
      externalSignal?.removeEventListener("abort", onExternalAbort);
    },
  };
}

export interface BackendEventDto {
  id: string;
  title: string;
  summary: string;
  category: string;
  severity: string;
  veracity: string;
  latitude: number;
  longitude: number;
  altitudeMeters: number | null;
  eventTime: string;
  publishedAt: string | null;
  retrievedAt: string;
  sourceName: string;
  sourceUrl: string | null;
  isSimulatedDemo: boolean;
  eventType: string | null;
  lifecycleStatus: string | null;
  validFrom: string | null;
  validUntil: string | null;
  scheduledTime: string | null;
  rawSeverity: string | null;
  measurementValue: number | null;
  measurementUnit: string | null;
}

export interface BackendPagedResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  isFirst: boolean;
  isLast: boolean;
}

export interface CategoryInfo {
  key: string;
  displayName: string;
  description: string;
}

export interface EventSummaryDto {
  totalEvents: number;
  realEventsCount: number;
  simulatedEventsCount: number;
  earthquakes24hCount: number;
  activeDisastersCount: number;
  criticalCount: number;
  highCount: number;
  mediumCount: number;
  lowCount: number;
  earliestEventTime: string | null;
  latestEventTime: string | null;
}

export interface FetchEventsParams {
  category?: string;
  severity?: string;
  sourceId?: string;
  isSimulatedDemo?: boolean;
  from?: string;
  to?: string;
  page?: number;
  size?: number;
}

export interface ViewportQueryOptions {
  west: number;
  south: number;
  east: number;
  north: number;
  zoom?: number;
  limit?: number;
  category?: string;
}

/**
 * Transforms a BackendEventDto from the REST API to frontend EarthPulseEvent contract.
 */
export function mapDtoToEvent(dto: BackendEventDto): EarthPulseEvent {
  return {
    id: dto.id,
    title: dto.title,
    summary: dto.summary,
    category: dto.category as EventCategory,
    severity: dto.severity as EventSeverity,
    veracity: dto.veracity as VeracityTier,
    latitude: dto.latitude,
    longitude: dto.longitude,
    altitudeMeters: dto.altitudeMeters ?? undefined,
    timestamp: dto.eventTime,
    eventTime: dto.eventTime,
    publishedAt: dto.publishedAt,
    retrievedAt: dto.retrievedAt,
    source: dto.sourceName,
    sourceName: dto.sourceName,
    sourceUrl: dto.sourceUrl,
    isSimulatedDemo: dto.isSimulatedDemo,
    eventType: dto.eventType ?? undefined,
    lifecycleStatus: dto.lifecycleStatus ?? undefined,
    validFrom: dto.validFrom,
    validUntil: dto.validUntil,
    scheduledTime: dto.scheduledTime,
    rawSeverity: dto.rawSeverity,
    measurementValue: dto.measurementValue,
    measurementUnit: dto.measurementUnit,
  };
}

/**
 * Checks connectivity to the backend API health endpoint.
 */
export async function checkBackendHealth(): Promise<boolean> {
  try {
    const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 2000);
    const res = await fetch(`${API_BASE_URL}/health`, {
      signal: controller.signal,
      cache: "no-store",
    });
    clearTimeout(timeout);
    if (!res.ok) return false;
    const data = await res.json();
    return data.status === "UP";
  } catch {
    return false;
  }
}

/**
 * Fetches paginated events from GET /api/v1/events with optional multi-dimensional filters.
 */
export async function fetchEvents(
  params?: FetchEventsParams,
  signal?: AbortSignal
): Promise<BackendPagedResponse<EarthPulseEvent> | null> {
  try {
    const query = new URLSearchParams();
    if (params?.category && params.category !== "all") query.set("category", params.category);
    if (params?.severity && params.severity !== "all") query.set("severity", params.severity);
    if (params?.sourceId && params.sourceId !== "all") query.set("sourceId", params.sourceId);
    if (params?.isSimulatedDemo !== undefined) {
      query.set("isSimulatedDemo", params.isSimulatedDemo.toString());
    }
    if (params?.from) query.set("from", params.from);
    if (params?.to) query.set("to", params.to);
    if (params?.page !== undefined) query.set("page", params.page.toString());
    if (params?.size !== undefined) query.set("size", params.size.toString());

    const url = `${API_BASE_URL}/events${query.toString() ? `?${query.toString()}` : ""}`;
    const timed = createTimedSignal(signal, EVENTS_REQUEST_TIMEOUT_MS);
    try {
      const res = await fetch(url, { cache: "no-store", signal: timed.signal });
      if (!res.ok) return null;

      const data: BackendPagedResponse<BackendEventDto> = await res.json();
      return {
        ...data,
        content: data.content.map(mapDtoToEvent),
      };
    } finally {
      timed.cleanup();
    }
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") {
      return null;
    }
    return null;
  }
}

/**
 * Fetches authentic aggregated situation telemetry from GET /api/v1/events/summary.
 */
export async function fetchEventSummary(signal?: AbortSignal): Promise<EventSummaryDto | null> {
  try {
    const res = await fetch(`${API_BASE_URL}/events/summary`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") {
      return null;
    }
    return null;
  }
}

/**
 * Computes deterministic fallback situation summary directly from local event records
 * when the remote API is offline or unreachable.
 */
export function computeFallbackSummary(events: EarthPulseEvent[]): EventSummaryDto {
  const total = events.length;
  const real = events.filter((e) => !e.isSimulatedDemo).length;
  const simulated = events.filter((e) => e.isSimulatedDemo).length;

  const nowMs = Date.now();
  const past24hMs = nowMs - 24 * 60 * 60 * 1000;

  const earthquakes24h = events.filter((e) => {
    const timeMs = new Date(e.timestamp).getTime();
    return e.category === "disaster" && timeMs >= past24hMs;
  }).length;

  const activeDisasters = events.filter((e) => e.category === "disaster").length;
  const critical = events.filter((e) => e.severity === "critical").length;
  const high = events.filter((e) => e.severity === "high").length;
  const medium = events.filter((e) => e.severity === "medium").length;
  const low = events.filter((e) => e.severity === "low").length;

  const timestamps = events
    .map((e) => new Date(e.timestamp).getTime())
    .filter((t) => !isNaN(t));

  const earliest = timestamps.length > 0 ? new Date(Math.min(...timestamps)).toISOString() : null;
  const latest = timestamps.length > 0 ? new Date(Math.max(...timestamps)).toISOString() : null;

  return {
    totalEvents: total,
    realEventsCount: real,
    simulatedEventsCount: simulated,
    earthquakes24hCount: earthquakes24h,
    activeDisastersCount: activeDisasters,
    criticalCount: critical,
    highCount: high,
    mediumCount: medium,
    lowCount: low,
    earliestEventTime: earliest,
    latestEventTime: latest,
  };
}

/**
 * Fetches single event by ID from GET /api/v1/events/{id}.
 */
export async function fetchEventById(id: string): Promise<EarthPulseEvent | null> {
  try {
    const res = await fetch(`${API_BASE_URL}/events/${encodeURIComponent(id)}`, {
      cache: "no-store",
    });
    if (!res.ok) return null;
    const data: BackendEventDto = await res.json();
    return mapDtoToEvent(data);
  } catch {
    return null;
  }
}

/**
 * Fetches spatial events intersecting the given viewport bounding box from GET /api/v1/events/viewport.
 */
export async function fetchViewportEvents(
  viewport: ViewportQueryOptions
): Promise<EarthPulseEvent[] | null> {
  try {
    const query = new URLSearchParams({
      west: viewport.west.toString(),
      south: viewport.south.toString(),
      east: viewport.east.toString(),
      north: viewport.north.toString(),
    });
    if (viewport.zoom !== undefined) query.set("zoom", viewport.zoom.toString());
    if (viewport.limit !== undefined) query.set("limit", viewport.limit.toString());
    if (viewport.category && viewport.category !== "all") query.set("category", viewport.category);

    const res = await fetch(`${API_BASE_URL}/events/viewport?${query.toString()}`, {
      cache: "no-store",
    });
    if (!res.ok) return null;
    const list: BackendEventDto[] = await res.json();
    return list.map(mapDtoToEvent);
  } catch {
    return null;
  }
}

/**
 * Fetches supported event categories from GET /api/v1/categories.
 */
export async function fetchCategories(): Promise<CategoryInfo[] | null> {
  try {
    const res = await fetch(`${API_BASE_URL}/categories`, { cache: "no-store" });
    if (!res.ok) return null;
    return await res.json();
  } catch {
    return null;
  }
}

export interface SourceStatusDto {
  sourceId: string;
  sourceName: string;
  enabled: boolean;
  lastAttemptAt: string | null;
  lastSuccessAt: string | null;
  lastStatus: string;
  lastErrorMessage: string | null;
  eventsIngestedCount: number;
  eventsUpdatedCount: number;
  consecutiveFailures: number;
}

/**
 * Fetches ingestion source health and metrics from GET /api/v1/ingestion/sources.
 */
export async function fetchIngestionSources(
  signal?: AbortSignal
): Promise<SourceStatusDto[] | null> {
  try {
    const res = await fetch(`${API_BASE_URL}/ingestion/sources`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") {
      return null;
    }
    return null;
  }
}

// ==============================================================================
// Weather & Environmental Intelligence Types & Fetchers (Phase 6)
// ==============================================================================

export type WeatherFreshnessState = "LIVE" | "CACHED" | "STALE";

export interface WeatherDto {
  latitude: number;
  longitude: number;
  elevationMeters: number | null;
  timezone: string;
  timezoneAbbreviation: string;
  current: {
    time: string;
    temperatureC: number | null;
    apparentTemperatureC: number | null;
    relativeHumidityPercent: number | null;
    precipitationMm: number | null;
    cloudCoverPercent: number | null;
    weatherCode: number;
    condition: string;
    windSpeedKmh: number | null;
    windDirectionDeg: number | null;
    isDay: number | null;
  } | null;
  hourlyForecast: Array<{
    time: string;
    temperatureC: number | null;
    precipitationProbability: number | null;
    weatherCode: number;
    condition: string;
  }>;
  dailyForecast: Array<{
    date: string;
    maxTempC: number | null;
    minTempC: number | null;
    precipitationProbabilityMax: number | null;
    precipitationSumMm: number | null;
    weatherCode: number;
    condition: string;
    /** Location-local solar rise time (e.g. "2026-12-07T06:58"); absent when unavailable. */
    sunrise?: string | null;
    /** Location-local solar set time (e.g. "2026-12-07T17:24"); absent when unavailable. */
    sunset?: string | null;
  }>;
  dataSource: string;
  attribution: string;
  attributionUrl: string;
  dataType: string;
  dataClassification: string;
  retrievedAt: string;
  cached?: boolean;
  stale?: boolean;
  freshness?: WeatherFreshnessState;
}

export interface AirQualityDto {
  latitude: number;
  longitude: number;
  elevationMeters: number | null;
  timezone: string;
  current: {
    time: string;
    pm25: number | null;
    pm10: number | null;
    carbonMonoxide: number | null;
    nitrogenDioxide: number | null;
    sulphurDioxide: number | null;
    ozone: number | null;
    europeanAqi: number | null;
    usAqi: number | null;
    airQualityCategory: string;
  } | null;
  pollutantUnits: Record<string, string>;
  dataSource: string;
  attribution: string;
  attributionUrl: string;
  dataType: string;
  dataClassification: string;
  disclaimer: string;
  retrievedAt: string;
  cached?: boolean;
  stale?: boolean;
  freshness?: WeatherFreshnessState;
}

export interface GroundStationDto {
  status: string;
  message: string;
  stations: Array<{
    stationId: string;
    stationName: string;
    provider: string;
    latitude: number;
    longitude: number;
    distanceKm: number | null;
    pollutant: string;
    value: number | null;
    unit: string;
    observationTime: string;
    isGroundObservation: boolean;
  }>;
  dataSource: string;
  attribution: string;
  attributionUrl: string;
  dataType: string;
  dataClassification: string;
  retrievedAt: string;
  cached?: boolean;
  stale?: boolean;
  freshness?: WeatherFreshnessState;
}

export interface RadarTimelineDto {
  status: string;
  generatedTime: number | null;
  host: string | null;
  latestFrameTime: number | null;
  latestFramePath: string | null;
  tileUrlTemplate: string | null;
  pastFrames: Array<{ time: number; path: string }>;
  nowcastFrames: Array<{ time: number; path: string }>;
  dataSource: string;
  attribution: string;
  attributionUrl: string;
  dataType: string;
  dataClassification: string;
  retrievedAt: string;
  cached?: boolean;
  stale?: boolean;
  freshness?: WeatherFreshnessState;
}

export interface LocationContextDto {
  latitude: number;
  longitude: number;
  weather: WeatherDto | null;
  airQuality: AirQualityDto | null;
  groundStations: GroundStationDto | null;
  radar: RadarTimelineDto | null;
  retrievedAt: string;
  cached?: boolean;
  stale?: boolean;
  freshness?: WeatherFreshnessState;
}

// ==============================================================================
// Global Location Intelligence: reverse geocoding, country currency, FX rates
// ==============================================================================

export type LocationResolutionStatus = "OK" | "COUNTRY_ONLY" | "OCEAN" | "UNAVAILABLE";

export type LocalityKind =
  | "STREET"
  | "NEIGHBOURHOOD"
  | "SUBURB"
  | "VILLAGE"
  | "TOWN"
  | "CITY"
  | "MUNICIPALITY"
  | null;

export interface ReverseGeocodeLocationDto {
  status: LocationResolutionStatus;
  /** Exact clicked latitude. Never replaced by the provider's nearby result. */
  latitude: number;
  /** Exact clicked longitude. Never replaced by the provider's nearby result. */
  longitude: number;
  providerLatitude: number | null;
  providerLongitude: number | null;
  locality: string | null;
  localityKind: LocalityKind;
  district: string | null;
  state: string | null;
  country: string | null;
  countryCode: string | null;
  flag: string | null;
  timezone: string | null;
  ocean: string | null;
  displayName: string | null;
  provider: string;
  attribution: string;
  attributionUrl: string;
  retrievedAt: string;
  cached: boolean;
  stale: boolean;
  warnings: string[];
}

export interface CurrencyDefinitionDto {
  code: string;
  name: string;
  symbol: string;
}

export interface CountryCurrencyDto {
  status: "OK" | "UNSUPPORTED_COUNTRY";
  countryCode: string;
  countryName: string | null;
  flag: string | null;
  currencies: CurrencyDefinitionDto[];
  primaryCurrency: CurrencyDefinitionDto | null;
  ambiguous: boolean;
  note: string | null;
  provider: string;
}

export type ExchangeRateStatus = "LIVE" | "DELAYED" | "STALE" | "UNAVAILABLE";
export type RateUpdateFrequency = "DAILY" | "HOURLY" | "MINUTE" | "IDENTITY";

export interface CurrencyRateDto {
  status: ExchangeRateStatus;
  currency: CurrencyDefinitionDto;
  countryCode: string | null;
  /** Value of one unit of the local currency in INR. */
  inrPerUnit: number | null;
  inrPer10: number | null;
  inrPer100: number | null;
  previousInrPerUnit: number | null;
  changePercent: number | null;
  changeDirection: "UP" | "DOWN" | "FLAT" | null;
  provider: string;
  providerUrl: string;
  attribution: string;
  attributionUrl: string;
  quoteTimestamp: string | null;
  lastSuccessfulUpdate: string | null;
  nextUpdate: string | null;
  updateFrequency: RateUpdateFrequency;
  refreshAfterMs: number;
  cached: boolean;
  stale: boolean;
  warnings: string[];
}

export interface LocationIntelligenceDto {
  latitude: number;
  longitude: number;
  location: ReverseGeocodeLocationDto | null;
  countryCurrency: CountryCurrencyDto | null;
  rate: CurrencyRateDto | null;
  retrievedAt: string;
  warnings: string[];
}

async function fetchLocationIntelligenceJson<T>(
  path: string,
  signal?: AbortSignal
): Promise<T | null> {
  try {
    const res = await fetch(`${SAME_ORIGIN_WEATHER_API_BASE}${path}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return (await res.json()) as T;
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches verified reverse-geocoded location + country currency + INR rate in one
 * same-origin request. Returns null on transport failure so the panel can show a
 * truthful retry state rather than inventing values.
 */
export async function fetchLocationIntelligence(
  lat: number,
  lon: number,
  signal?: AbortSignal
): Promise<LocationIntelligenceDto | null> {
  return fetchLocationIntelligenceJson<LocationIntelligenceDto>(
    `/locations/intelligence?lat=${encodeURIComponent(lat)}&lon=${encodeURIComponent(lon)}`,
    signal
  );
}

export async function fetchReverseGeocode(
  lat: number,
  lon: number,
  signal?: AbortSignal
): Promise<ReverseGeocodeLocationDto | null> {
  return fetchLocationIntelligenceJson<ReverseGeocodeLocationDto>(
    `/locations/reverse-geocode?lat=${encodeURIComponent(lat)}&lon=${encodeURIComponent(lon)}`,
    signal
  );
}

export async function fetchCountryCurrency(
  countryCode: string,
  signal?: AbortSignal
): Promise<CountryCurrencyDto | null> {
  return fetchLocationIntelligenceJson<CountryCurrencyDto>(
    `/locations/currency?countryCode=${encodeURIComponent(countryCode)}`,
    signal
  );
}

export async function fetchCurrencyRate(
  currencyCode: string,
  countryCode?: string | null,
  signal?: AbortSignal
): Promise<CurrencyRateDto | null> {
  const params = new URLSearchParams({ currency: currencyCode });
  if (countryCode) params.set("countryCode", countryCode);
  return fetchLocationIntelligenceJson<CurrencyRateDto>(
    `/locations/exchange-rate?${params.toString()}`,
    signal
  );
}

/**
 * Fetches weather forecast and current conditions for coordinates via same-origin Vercel/Next.js route.
 */
export async function fetchWeatherPoint(
  lat: number,
  lon: number,
  signal?: AbortSignal
): Promise<WeatherDto | null> {
  try {
    const res = await fetch(
      `${SAME_ORIGIN_WEATHER_API_BASE}/weather/point?lat=${encodeURIComponent(lat)}&lon=${encodeURIComponent(lon)}`,
      { cache: "no-store", signal }
    );
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches air quality model estimates for coordinates via same-origin Vercel/Next.js route.
 */
export async function fetchAirQualityPoint(
  lat: number,
  lon: number,
  signal?: AbortSignal
): Promise<AirQualityDto | null> {
  try {
    const res = await fetch(
      `${SAME_ORIGIN_WEATHER_API_BASE}/weather/air-quality?lat=${encodeURIComponent(lat)}&lon=${encodeURIComponent(lon)}`,
      { cache: "no-store", signal }
    );
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches global RainViewer radar timeline frames and XYZ tile URL schema via same-origin Vercel/Next.js route.
 */
export async function fetchRadarTimeline(
  signal?: AbortSignal
): Promise<RadarTimelineDto | null> {
  try {
    const res = await fetch(`${SAME_ORIGIN_WEATHER_API_BASE}/weather/radar-timeline`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches combined resilient environmental intelligence context for coordinates
 * via same-origin Vercel/Next.js route (no Render or localhost:8080 dependency).
 */
export async function fetchLocationContext(
  lat: number,
  lon: number,
  signal?: AbortSignal
): Promise<LocationContextDto | null> {
  try {
    const res = await fetch(
      `${SAME_ORIGIN_WEATHER_API_BASE}/weather/context?lat=${encodeURIComponent(lat)}&lon=${encodeURIComponent(lon)}`,
      { cache: "no-store", signal }
    );
    if (!res.ok) {
      throw new Error(
        `Atmospheric telemetry service returned HTTP ${res.status}. ` +
          "Live weather is temporarily unavailable; no synthetic fallback values are shown."
      );
    }
    const payload = (await res.json()) as LocationContextDto | null;
    if (!payload || (!payload.weather && !payload.airQuality)) {
      throw new Error(
        "Atmospheric telemetry service returned an empty payload. " +
          "No current conditions or air quality are available for these coordinates."
      );
    }
    return payload;
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    if (err instanceof TypeError) {
      throw new Error(
        `Unable to reach the same-origin atmospheric telemetry API (${SAME_ORIGIN_WEATHER_API_BASE}/weather/context). ` +
          "Check your network connection and retry."
      );
    }
    throw err;
  }
}

export interface EventCorrelationDto {
  eventId: string;
  eventTitle: string;
  eventCategory: string;
  eventTime?: string | null;
  eventLatitude: number;
  eventLongitude: number;
  confidence: "STRONG_MATCH" | "POSSIBLE_MATCH";
  score: number;
  matchSignals: string[];
  explanation: string;
  distanceKm?: number | null;
}

export interface NewsArticleDto {
  id: string;
  title: string;
  url: string;
  urlMobile?: string | null;
  domain: string;
  seendate?: string | null;
  publishedAt?: string | null;
  socialImage?: string | null;
  language?: string | null;
  sourceCountry?: string | null;
  topic?: string | null;
  latitude?: number | null;
  longitude?: number | null;
  locationName?: string | null;
  correlatedEvent?: EventCorrelationDto | null;
  relevanceLevel?: "LOCAL" | "REGIONAL" | "NATIONAL" | "UNCERTAIN" | null;
  relevanceExplanation?: string | null;
  rankingScore?: number | null;
  corroborationCount?: number | null;
  provider?: string | null;
}

export interface NewsResponseDto {
  status: string;
  region: string;
  topic: string;
  query?: string | null;
  totalCount: number;
  articles: NewsArticleDto[];
  attribution: string;
  attributionUrl: string;
  retrievedAt: string;
  cached: boolean;
  country?: string | null;
  sortBy?: string;
  retryAfterSeconds?: number | null;
  provider?: string | null;
}

export interface CountryDefinitionDto {
  code: string;
  name: string;
  gdeltCode?: string;
  subjectTokens?: string[];
}

export const DEFAULT_SUPPORTED_COUNTRIES: CountryDefinitionDto[] = [
  { code: "IN", name: "India" },
  { code: "US", name: "United States" },
  { code: "GB", name: "United Kingdom" },
  { code: "JP", name: "Japan" },
  { code: "DE", name: "Germany" },
  { code: "FR", name: "France" },
  { code: "BR", name: "Brazil" },
  { code: "AU", name: "Australia" },
  { code: "CA", name: "Canada" },
  { code: "ZA", name: "South Africa" },
  { code: "ID", name: "Indonesia" },
  { code: "SA", name: "Saudi Arabia" },
  { code: "KR", name: "South Korea" },
  { code: "UA", name: "Ukraine" },
  { code: "IL", name: "Israel" },
  { code: "SG", name: "Singapore" },
  { code: "MX", name: "Mexico" },
  { code: "EG", name: "Egypt" },
  { code: "NG", name: "Nigeria" },
  { code: "KE", name: "Kenya" },
  { code: "IT", name: "Italy" },
  { code: "ES", name: "Spain" },
  { code: "CN", name: "China" },
  { code: "RS", name: "Russia" },
];

export interface LocationNewsResponseDto {
  status: string;
  selectedCity: string;
  selectedRegion?: string | null;
  selectedCountry?: string | null;
  timespan: string;
  totalArticles: number;
  articles: NewsArticleDto[];
  attribution: string;
  attributionUrl?: string | null;
  retrievedAt: string;
  cached: boolean;
  retryAfterSeconds?: number | null;
  provider?: string | null;
}

export interface LocationNewsQueryParams {
  city: string;
  region?: string | null;
  country?: string | null;
  countryCode?: string | null;
  timespan?: "24h" | "48h" | "7d";
  interests?: string;
  personalized?: boolean;
  limit?: number;
  lat?: number | null;
  lon?: number | null;
}

export interface NewsQueryParams {
  country?: string;
  region?: string;
  topic?: string;
  q?: string;
  timespan?: "24h" | "48h" | "7d" | string;
  interests?: string;
  personalized?: boolean;
  sortBy?: "ranked" | "latest";
  limit?: number;
}

/**
 * Fetches GDELT DOC 2.0 Global and Country news intelligence from the backend.
 */
export async function fetchNews(
  params: NewsQueryParams = {},
  signal?: AbortSignal
): Promise<NewsResponseDto | null> {
  try {
    const searchParams = new URLSearchParams();
    if (params.country) searchParams.set("country", params.country);
    if (params.region) searchParams.set("region", params.region);
    if (params.topic) searchParams.set("topic", params.topic);
    if (params.q && params.q.trim()) searchParams.set("q", params.q.trim());
    if (params.timespan) searchParams.set("timespan", params.timespan);
    if (params.interests) searchParams.set("interests", params.interests);
    if (params.personalized != null) searchParams.set("personalized", params.personalized.toString());
    if (params.sortBy) searchParams.set("sortBy", params.sortBy);
    if (params.limit) searchParams.set("limit", params.limit.toString());

    const queryString = searchParams.toString();
    const url = `${API_BASE_URL}/news${queryString ? `?${queryString}` : ""}`;

    const res = await fetch(url, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) {
      try {
        const errJson = await res.json();
        if (errJson && typeof errJson.status === "string") {
          return errJson;
        }
      } catch {
        // fallback
      }
      return {
        status: res.status === 429 ? "RATE_LIMITED" : "REQUEST_FAILED",
        region: params.region || "global",
        topic: params.topic || "ALL",
        query: params.q || null,
        country: params.country || null,
        sortBy: params.sortBy || "ranked",
        totalCount: 0,
        articles: [],
        attribution: "GDELT Project (https://www.gdeltproject.org/)",
        attributionUrl: "https://www.gdeltproject.org/",
        retrievedAt: new Date().toISOString(),
        cached: false,
      };
    }
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches the list of supported countries for news filtering.
 */
export async function fetchSupportedCountries(signal?: AbortSignal): Promise<CountryDefinitionDto[]> {
  const timed = createTimedSignal(signal, SUPPORT_REQUEST_TIMEOUT_MS);
  try {
    const res = await fetch(`${SAME_ORIGIN_NEWS_API_BASE}/news/countries`, {
      cache: "no-store",
      signal: timed.signal,
    });
    if (!res.ok) return DEFAULT_SUPPORTED_COUNTRIES;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return DEFAULT_SUPPORTED_COUNTRIES;
    return DEFAULT_SUPPORTED_COUNTRIES;
  } finally {
    timed.cleanup();
  }
}

/**
 * Fetches location-aware news intelligence for a specific city/locality.
 */
export async function fetchLocationNews(
  params: LocationNewsQueryParams,
  signal?: AbortSignal
): Promise<LocationNewsResponseDto | null> {
  if (!params.city || !params.city.trim()) {
    return null;
  }
  try {
    const searchParams = new URLSearchParams();
    searchParams.set("city", params.city.trim());
    if (params.region && params.region.trim()) searchParams.set("region", params.region.trim());
    if (params.country && params.country.trim()) searchParams.set("country", params.country.trim());
    if (params.countryCode && params.countryCode.trim()) searchParams.set("countryCode", params.countryCode.trim());
    if (params.timespan) searchParams.set("timespan", params.timespan);
    if (params.interests) searchParams.set("interests", params.interests);
    if (params.personalized != null) searchParams.set("personalized", params.personalized.toString());
    if (params.limit) searchParams.set("limit", params.limit.toString());
    if (params.lat != null && params.lon != null && !(params.lat === 0 && params.lon === 0)) {
      searchParams.set("lat", params.lat.toString());
      searchParams.set("lon", params.lon.toString());
    }

    const queryString = searchParams.toString();
    const url = `${API_BASE_URL}/news/location?${queryString}`;

    const res = await fetch(url, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) {
      try {
        const errJson = await res.json();
        if (errJson && typeof errJson.status === "string") {
          return errJson;
        }
      } catch {
        // fallback
      }
      return {
        selectedCity: params.city,
        selectedRegion: params.region ?? null,
        selectedCountry: params.country ?? null,
        timespan: params.timespan ?? "48h",
        articles: [],
        totalArticles: 0,
        retrievedAt: new Date().toISOString(),
        status: res.status === 429 ? "RATE_LIMITED" : "REQUEST_FAILED",
        cached: false,
        attribution: "GDELT Project (https://www.gdeltproject.org/)",
        retryAfterSeconds: res.status === 429 ? 15 : 10,
      };
    }
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return {
      selectedCity: params.city,
      selectedRegion: params.region ?? null,
      selectedCountry: params.country ?? null,
      timespan: params.timespan ?? "48h",
      articles: [],
      totalArticles: 0,
      retrievedAt: new Date().toISOString(),
      status: "REQUEST_FAILED",
      cached: false,
      attribution: "GDELT Project (https://www.gdeltproject.org/)",
    };
  }
}

export interface BackendLocationSearchResultDto {
  id: string;
  name: string;
  latitude: number;
  longitude: number;
  country: string | null;
  countryCode: string | null;
  admin1: string | null;
  admin2: string | null;
  admin3: string | null;
  admin4: string | null;
  type: string;
  featureCode: string | null;
  population: number | null;
  elevation: number | null;
  timezone: string | null;
  source: string;
}

export interface BackendLocationSearchResponseDto {
  query: string;
  totalCount: number;
  results: BackendLocationSearchResultDto[];
  attribution: string;
  attributionUrl: string;
  retrievedAt: string;
  cached: boolean;
  stale?: boolean;
  freshness?: WeatherFreshnessState;
}

/**
 * Searches global locations via same-origin Vercel/Next.js geocoding route (cached 24h server-side).
 */
export async function searchLocationsApi(
  query: string,
  count = 10,
  signal?: AbortSignal
): Promise<BackendLocationSearchResponseDto | null> {
  const trimmed = query.trim();
  if (trimmed.length < 2) return null;

  try {
    const url = `${SAME_ORIGIN_WEATHER_API_BASE}/locations/search?q=${encodeURIComponent(trimmed)}&count=${count}`;
    const res = await fetch(url, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

// ==========================================
// Phase 13F: Advanced Event Intelligence
// ==========================================

export type EvolutionState = "EMERGING" | "ESCALATING" | "STABILIZING" | "RESOLVED" | "UNKNOWN";
export type ConfidenceLevel = "HIGH" | "MEDIUM" | "LOW";

export interface ClusterLocationDto {
  name: string;
  latitude: number | null;
  longitude: number | null;
  isPrimary: boolean;
  hasCoordinates?: boolean;
}

export interface ImpactAssessmentDto {
  score: number;
  level: string; // CRITICAL, HIGH, MEDIUM, LOW, MINIMAL
  confidence: ConfidenceLevel;
  contributingSignals: string[];
  missingDataIndicators: string[];
  affectedPopulationEstimate: number | null;
  hasCasualtiesReported: boolean;
  casualtiesSummary: string | null;
}

export interface ClusterEvidenceDto {
  rationale: string;
  matchedTokens: string[];
  hazardCategory: string;
  spreadRadiusKm: number | null;
  temporalWindowHours: number;
  corroboratingPublishers: number;
}

export interface ClusterTimelineEventDto {
  id: string;
  timestamp: string;
  title: string;
  summary: string;
  eventType: string;
  source: string;
  sourceUrl: string | null;
  latitude: number | null;
  longitude: number | null;
}

export type CorroborationStrength =
  | "UNCONFIRMED"
  | "SINGLE_SOURCE"
  | "DEVELOPING"
  | "MODERATE"
  | "STRONG"
  | "HIGHLY_CORROBORATED";

export type BreakingNewsState =
  | "NORMAL"
  | "DEVELOPING"
  | "BREAKING"
  | "MAJOR_DEVELOPING"
  | "STABILIZING";

export type ConflictCategory =
  | "CASUALTIES"
  | "FINANCIAL_DAMAGE"
  | "EVENT_TIMING"
  | "GEOGRAPHIC_LOCATION"
  | "DAMAGE_SEVERITY"
  | "OFFICIAL_VS_UNOFFICIAL"
  | "STATUS_DISCREPANCY";

export type ConflictStatus =
  | "TEMPORAL_UPDATE"
  | "POTENTIAL_DIFFERENCE"
  | "UNRESOLVED"
  | "CONFIRMED_CONTRADICTION";

export interface ClaimDto {
  claimId: string;
  publisherDomain: string;
  publisherName: string;
  articleTitle: string;
  articleUrl: string;
  publishedAt: string;
  rawStatement: string;
  extractedValue: string;
  numericValue: number | null;
  isOfficial: boolean;
}

export interface ReportConflictDto {
  conflictId: string;
  category: ConflictCategory;
  status: ConflictStatus;
  topic: string;
  description: string;
  claims: ClaimDto[];
  firstObserved: string;
  reasoning: string;
}

export interface PublisherCoverageDto {
  domain: string;
  publisherName: string;
  countryCode: string;
  articleCount: number;
  isRegistered: boolean;
  reliabilityScore: number | null;
  firstReportedAt: string | null;
  latestReportedAt: string | null;
}

export interface SyndicatedWireGroupDto {
  syndicationClusterId: string;
  originatingPublisher: string;
  syndicatedCopyCount: number;
  syndicatingDomains: string[];
  sampleHeadline: string;
}

export interface SourceDiversityDto {
  diversityScore: number;
  distinctCountriesCount: number;
  distinctRegionsCount: number;
  isMultiNational: boolean;
  reportingCountries: string[];
  sourceTypes: string[];
  geographicSpreadKm: number | null;
}

export interface EventCorroborationDto {
  clusterId: string;
  independentPublisherCount: number;
  totalArticleCount: number;
  syndicatedArticleCount: number;
  corroborationStrength: CorroborationStrength;
  corroborationScore: number;
  distinctCountriesCount: number;
  reportingCountries: string[];
  independentPublishers: PublisherCoverageDto[];
  syndicatedWireGroups: SyndicatedWireGroupDto[];
  sourceDiversity: SourceDiversityDto;
  summaryRationale: string;
}

export interface BreakingNewsStatusDto {
  state: BreakingNewsState;
  isBreaking: boolean;
  velocityScore: number;
  independentPublisherCount: number;
  recentArticlesWindowHours: number;
  triggerSignals: string[];
  reasoning: string;
  evaluatedAt: string;
}

export interface PublisherReliabilityDto {
  publisherId: string | null;
  publisherName: string;
  domain: string;
  reliabilityScore: number;
  confidence: ConfidenceLevel;
  algorithmVersion: string;
  scoreComponents: Record<string, number>;
  evidenceSignals: string[];
  missingEvidenceNotes: string[];
  evaluationTimestamp: string;
}

export interface IntelligenceScoreBreakdownDto {
  totalFactualScore: number;
  telemetryEvidenceScore: number;
  corroborationScore: number;
  publisherReliabilityScore: number;
  recencyScore: number;
  geographicRelevanceScore: number;
  severityScore: number;
  sourceDiversityScore: number;
  uncertaintyDiscount: number;
  personalizationBoost: number;
  finalRankScore: number;
  contributingSignals: string[];
  scoringVersion: string;
}

export interface ClusterSummaryDto {
  clusterId: string;
  title: string;
  summary: string;
  hazardCategory: string;
  evolutionState: EvolutionState;
  impactScore: number;
  confidence: ConfidenceLevel;
  primaryLocation: ClusterLocationDto;
  firstObserved: string;
  lastUpdated: string;
  articleCount: number;
  linkedEventCount: number;
  independentPublisherCount: number;
  publisherDomains: string[];
  corroborationStrength?: CorroborationStrength | string;
  breakingNewsState?: BreakingNewsState | string;
  isBreaking?: boolean;
  conflictCount?: number;
  distinctCountriesCount?: number;
}

export interface IntelligenceClusterDto {
  clusterId: string;
  title: string;
  summary: string;
  hazardCategory: string;
  evolutionState: EvolutionState;
  evolutionReasoning: string;
  impactAssessment: ImpactAssessmentDto;
  evidence: ClusterEvidenceDto;
  primaryLocation: ClusterLocationDto;
  verifiedLocations: ClusterLocationDto[];
  firstObserved: string;
  lastUpdated: string;
  articleCount: number;
  linkedEventCount: number;
  independentPublisherCount: number;
  linkedEvents: BackendEventDto[];
  relatedArticles: NewsArticleDto[];
  timeline: ClusterTimelineEventDto[];
  corroboration?: EventCorroborationDto;
  breakingNews?: BreakingNewsStatusDto;
  conflicts?: ReportConflictDto[];
  scoreBreakdown?: IntelligenceScoreBreakdownDto;
}

export interface FetchClustersParams {
  status?: string;
  category?: string;
  timespan?: "24h" | "48h" | "7d" | string;
  minImpact?: number;
  isBreaking?: boolean;
  minCorroboration?: string;
  interests?: string;
  personalized?: boolean;
  page?: number;
  size?: number;
}

/**
 * Fetches paginated incident intelligence clusters from the backend API.
 */
export async function fetchIntelligenceClusters(
  params: FetchClustersParams = {},
  signal?: AbortSignal
): Promise<BackendPagedResponse<ClusterSummaryDto> | null> {
  const query = new URLSearchParams();
  if (params.status && params.status !== "ALL") query.append("status", params.status);
  if (params.category && params.category !== "ALL") query.append("category", params.category);
  if (params.timespan) query.append("timespan", params.timespan);
  if (params.minImpact && params.minImpact > 0) query.append("minImpact", params.minImpact.toString());
  if (params.isBreaking !== undefined) query.append("isBreaking", params.isBreaking.toString());
  if (params.minCorroboration && params.minCorroboration !== "ALL") query.append("minCorroboration", params.minCorroboration);
  if (params.interests) query.append("interests", params.interests);
  if (params.personalized) query.append("personalized", "true");
  if (params.page !== undefined) query.append("page", params.page.toString());
  if (params.size !== undefined) query.append("size", params.size.toString());

  try {
    const timed = createTimedSignal(signal, EVENTS_REQUEST_TIMEOUT_MS);
    try {
      const res = await fetch(`${API_BASE_URL}/intelligence/clusters?${query.toString()}`, {
        cache: "no-store",
        signal: timed.signal,
      });
      if (!res.ok) return null;
      return await res.json();
    } finally {
      timed.cleanup();
    }
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches corroboration details for an incident cluster.
 */
export async function fetchClusterCorroboration(
  id: string,
  signal?: AbortSignal
): Promise<EventCorroborationDto | null> {
  if (!id) return null;
  try {
    const res = await fetch(`${API_BASE_URL}/intelligence/clusters/${encodeURIComponent(id)}/corroboration`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches conflicting reports for an incident cluster.
 */
export async function fetchClusterConflicts(
  id: string,
  signal?: AbortSignal
): Promise<ReportConflictDto[] | null> {
  if (!id) return null;
  try {
    const res = await fetch(`${API_BASE_URL}/intelligence/clusters/${encodeURIComponent(id)}/conflicts`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches breaking news clusters with velocity metrics.
 */
export async function fetchBreakingNews(
  params: { timespan?: string; minVelocity?: number; page?: number; size?: number } = {},
  signal?: AbortSignal
): Promise<BackendPagedResponse<ClusterSummaryDto> | null> {
  const query = new URLSearchParams();
  if (params.timespan) query.append("timespan", params.timespan);
  if (params.minVelocity !== undefined) query.append("minVelocity", params.minVelocity.toString());
  if (params.page !== undefined) query.append("page", params.page.toString());
  if (params.size !== undefined) query.append("size", params.size.toString());

  try {
    const res = await fetch(`${API_BASE_URL}/intelligence/breaking?${query.toString()}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches publisher reliability scoring.
 */
export async function fetchPublisherReliability(
  idOrDomain: string,
  signal?: AbortSignal
): Promise<PublisherReliabilityDto | null> {
  if (!idOrDomain) return null;
  try {
    const res = await fetch(`${API_BASE_URL}/intelligence/publishers/${encodeURIComponent(idOrDomain)}/reliability`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches complete intelligence details for a single cluster.
 */
export async function fetchClusterDetails(
  id: string,
  signal?: AbortSignal
): Promise<IntelligenceClusterDto | null> {
  if (!id) return null;
  try {
    const res = await fetch(`${API_BASE_URL}/intelligence/clusters/${encodeURIComponent(id)}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches chronological timeline events for a cluster.
 */
export async function fetchClusterTimeline(
  id: string,
  signal?: AbortSignal
): Promise<ClusterTimelineEventDto[]> {
  if (!id) return [];
  try {
    const res = await fetch(
      `${API_BASE_URL}/intelligence/clusters/${encodeURIComponent(id)}/timeline`,
      {
        cache: "no-store",
        signal,
      }
    );
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

// ---------------------------------------------------------------------------
// Phase 13G: Global Publisher Discovery & Source Registry Contracts & APIs
// ---------------------------------------------------------------------------

export type PublisherType =
  | "international_wire"
  | "national_newspaper"
  | "regional_press"
  | "local_news"
  | "broadcaster"
  | "digital_native"
  | "financial"
  | "science_tech"
  | "sports"
  | "public_information";

export type AccessMethod =
  | "rss"
  | "atom"
  | "official_api"
  | "permitted_html";

export type CoverageScope =
  | "global"
  | "national"
  | "regional"
  | "local";

export type PolicyEligibility =
  | "allowed"
  | "restricted"
  | "uncertain"
  | "temporarily_unavailable"
  | "disabled";

export type HealthStatus =
  | "healthy"
  | "degraded"
  | "unavailable"
  | "policy_restricted"
  | "cooldown"
  | "unknown";

export interface PublisherSourceDto {
  id: string;
  publisherId: string;
  sourceName: string;
  sourceType: AccessMethod;
  sourceUrl: string;
  category: string;
  eligibilityStatus: PolicyEligibility;
  healthStatus: HealthStatus;
  active: boolean;
  lastCheckedAt: string | null;
  lastSuccessAt: string | null;
  lastArticleAt: string | null;
  failureCount: number;
  cooldownUntil: string | null;
}

export interface PublisherDto {
  id: string;
  name: string;
  canonicalDomain: string;
  websiteUrl: string;
  country: string;
  countryCode: string;
  region: string | null;
  language: string;
  publisherType: PublisherType;
  coverageScope: CoverageScope;
  topicCategories: string | null;
  trustScore: number | null;
  active: boolean;
  eligibilityStatus: PolicyEligibility;
  healthStatus: HealthStatus;
  robotsStatus: string | null;
  termsUrl: string | null;
  lastHealthCheckAt: string | null;
  totalSources: number;
  sources: PublisherSourceDto[];
  createdAt: string;
  updatedAt: string;
}

export interface SourceHealthItemDto {
  sourceId: string;
  sourceName: string;
  sourceType: AccessMethod;
  sourceUrl: string;
  healthStatus: HealthStatus;
  lastCheckedAt: string | null;
  lastSuccessAt: string | null;
  failureCount: number;
  inCooldown: boolean;
  cooldownUntil: string | null;
  lastHttpStatus: number | null;
  lastResponseTimeMs: number | null;
  lastErrorMessage: string | null;
}

export interface PublisherHealthDto {
  publisherId: string;
  publisherName: string;
  canonicalDomain: string;
  overallHealth: HealthStatus;
  lastHealthCheckAt: string | null;
  sources: SourceHealthItemDto[];
}

export interface PublisherSummaryDto {
  totalPublishers: number;
  activePublishers: number;
  allowedPublishers: number;
  restrictedPublishers: number;
  uncertainPublishers: number;
  healthySources: number;
  unavailableSources: number;
  publishersByCountry: Record<string, number>;
  sourcesByMethod: Record<string, number>;
}

export interface FetchPublishersParams {
  country?: string;
  countryCode?: string;
  region?: string;
  publisherType?: string;
  eligibility?: string;
  health?: string;
  active?: boolean;
  category?: string;
  q?: string;
  page?: number;
  size?: number;
  sortBy?: string;
  sortDir?: "asc" | "desc";
}

/**
 * Fetches publishers with multi-attribute filtering and pagination.
 */
export async function fetchPublishers(
  params?: FetchPublishersParams,
  signal?: AbortSignal
): Promise<BackendPagedResponse<PublisherDto> | null> {
  const query = new URLSearchParams();
  if (params?.country) query.set("country", params.country);
  if (params?.countryCode) query.set("countryCode", params.countryCode);
  if (params?.region) query.set("region", params.region);
  if (params?.publisherType) query.set("publisherType", params.publisherType);
  if (params?.eligibility) query.set("eligibility", params.eligibility);
  if (params?.health) query.set("health", params.health);
  if (params?.active !== undefined) query.set("active", String(params.active));
  if (params?.category) query.set("category", params.category);
  if (params?.q) query.set("q", params.q);
  if (params?.page !== undefined) query.set("page", String(params.page));
  if (params?.size !== undefined) query.set("size", String(params.size));
  if (params?.sortBy) query.set("sortBy", params.sortBy);
  if (params?.sortDir) query.set("sortDir", params.sortDir);

  try {
    const res = await fetch(`${API_BASE_URL}/publishers?${query.toString()}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches aggregated metrics across the publisher registry.
 */
export async function fetchPublisherSummary(
  signal?: AbortSignal
): Promise<PublisherSummaryDto | null> {
  try {
    const res = await fetch(`${API_BASE_URL}/publishers/summary`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches publisher by UUID.
 */
export async function fetchPublisherById(
  id: string,
  signal?: AbortSignal
): Promise<PublisherDto | null> {
  if (!id) return null;
  try {
    const res = await fetch(`${API_BASE_URL}/publishers/${encodeURIComponent(id)}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Fetches all sources for a publisher.
 */
export async function fetchPublisherSources(
  id: string,
  signal?: AbortSignal
): Promise<PublisherSourceDto[]> {
  if (!id) return [];
  try {
    const res = await fetch(`${API_BASE_URL}/publishers/${encodeURIComponent(id)}/sources`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

/**
 * Fetches live health checks for a publisher and its sources.
 */
export async function fetchPublisherHealth(
  id: string,
  signal?: AbortSignal
): Promise<PublisherHealthDto | null> {
  if (!id) return null;
  try {
    const res = await fetch(`${API_BASE_URL}/publishers/${encodeURIComponent(id)}/health`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

// ============================================================================
// Phase 13J: Historical News Archive & Database Intelligence Contracts
// ============================================================================

export interface ArchiveArticleDto {
  id: string;
  collectedArticleId: string;
  canonicalUrl: string;
  title: string;
  summary: string | null;
  author: string | null;
  normalizedPublishedAt: string | null;
  publishedAtConfidence: string;
  publishedAtSource: string;
  collectedAt: string | null;
  processedAt: string | null;
  language: string;
  languageConfidence: number;
  isEnglish: boolean;
  primaryCategory: string;
  primaryCategoryDisplayName: string;
  primaryCategoryConfidence: number;
  matchedCategories: Array<{
    category: string;
    confidence: number;
    explanation?: string;
    matchedKeywords?: string[];
  }>;
  country: string | null;
  countryCode: string | null;
  stateProvince: string | null;
  city: string | null;
  region: string | null;
  locality: string | null;
  latitude: number | null;
  longitude: number | null;
  geographicConfidence: number;
  geographicScope: string;
  geographicMatchedSignals: string[];
  isExactDuplicate: boolean;
  isSyndicated: boolean;
  syndicationClusterId: string | null;
  syndicationSimilarity: number | null;
  syndicatedSourceCount: number;
  processingStatus: string;
  missingMetadataFlags: string[];
  publisherId: string;
  publisherName: string;
  publisherDomain: string;
  publisherCountry: string | null;
  publisherTrustScore: number | null;
  sourceId: string;
  sourceName: string;
  sourceUrl: string;
}

export interface CountryStatDto {
  countryCode: string;
  country: string;
  articleCount: number;
}

export interface CategoryStatDto {
  category: string;
  displayName: string;
  articleCount: number;
}

export interface PublisherStatDto {
  publisherId: string;
  publisherName: string;
  canonicalDomain: string;
  country: string;
  articleCount: number;
}

export interface DailyVolumeDto {
  date: string;
  volume: number;
}

export interface ArchiveStatsDto {
  totalCollectedArticles: number;
  totalProcessedArticles: number;
  pendingProcessingCount: number;
  failedProcessingCount: number;
  reviewRequiredCount: number;
  syndicatedArticlesCount: number;
  distinctSyndicationClustersCount: number;
  syndicationRate: number;
  earliestPublishedAt: string | null;
  latestPublishedAt: string | null;
  articlesByCountry: CountryStatDto[];
  articlesByCategory: CategoryStatDto[];
  articlesByPublisher: PublisherStatDto[];
  dailyCollectionVolume: DailyVolumeDto[];
  dailyProcessingVolume: DailyVolumeDto[];
  computedAt: string;
}

export interface ArchiveSearchFilter {
  scope?: string;
  country?: string;
  countryCode?: string;
  stateProvince?: string;
  city?: string;
  category?: string;
  publisherId?: string;
  publisherDomain?: string;
  keyword?: string;
  timePreset?: "1h" | "24h" | "48h" | "7d" | "30d" | "all" | "custom" | string;
  fromPublishedAt?: string;
  toPublishedAt?: string;
  fromCollectedAt?: string;
  toCollectedAt?: string;
  processingStatus?: string;
  syndicated?: boolean;
  minLat?: number;
  minLon?: number;
  maxLat?: number;
  maxLon?: number;
  centerLat?: number;
  centerLon?: number;
  radiusKm?: number;
  page?: number;
  size?: number;
  sortBy?: string;
  sortDirection?: "ASC" | "DESC" | string;
}

export interface EventArchiveRelationDto {
  eventId: string;
  eventTitle: string;
  eventCategory: string;
  eventSeverity: string;
  eventLatitude: number | null;
  eventLongitude: number | null;
  eventTime: string;
  searchRadiusKm: number;
  temporalWindowHours: number;
  correlatedArticles: ArchiveArticleDto[];
  totalCorrelatedArticles: number;
  independentPublisherCount: number;
  syndicatedStoryCount: number;
}

export interface ArchivePagedResponse {
  content: ArchiveArticleDto[];
  pageable: {
    pageNumber: number;
    pageSize: number;
  };
  totalElements: number;
  totalPages: number;
  size: number;
  number: number;
  first: boolean;
  last: boolean;
  empty: boolean;
}

/**
 * Searches historical news archive with faceted multi-dimensional filtering.
 */
export async function fetchArchiveArticles(
  filter: Partial<ArchiveSearchFilter> = {},
  signal?: AbortSignal
): Promise<ArchivePagedResponse | null> {
  try {
    const params = new URLSearchParams();
    if (filter.scope) params.set("scope", filter.scope);
    if (filter.country) params.set("country", filter.country);
    if (filter.countryCode) params.set("countryCode", filter.countryCode);
    if (filter.stateProvince) params.set("stateProvince", filter.stateProvince);
    if (filter.city) params.set("city", filter.city);
    if (filter.category) params.set("category", filter.category);
    if (filter.publisherId) params.set("publisherId", filter.publisherId);
    if (filter.publisherDomain) params.set("publisherDomain", filter.publisherDomain);
    if (filter.keyword && filter.keyword.trim()) params.set("keyword", filter.keyword.trim());
    if (filter.timePreset) params.set("timePreset", filter.timePreset);
    if (filter.fromPublishedAt) params.set("fromPublishedAt", filter.fromPublishedAt);
    if (filter.toPublishedAt) params.set("toPublishedAt", filter.toPublishedAt);
    if (filter.fromCollectedAt) params.set("fromCollectedAt", filter.fromCollectedAt);
    if (filter.toCollectedAt) params.set("toCollectedAt", filter.toCollectedAt);
    if (filter.processingStatus) params.set("processingStatus", filter.processingStatus);
    if (filter.syndicated != null) params.set("syndicated", filter.syndicated.toString());
    if (filter.minLat != null) params.set("minLat", filter.minLat.toString());
    if (filter.minLon != null) params.set("minLon", filter.minLon.toString());
    if (filter.maxLat != null) params.set("maxLat", filter.maxLat.toString());
    if (filter.maxLon != null) params.set("maxLon", filter.maxLon.toString());
    if (filter.centerLat != null) params.set("centerLat", filter.centerLat.toString());
    if (filter.centerLon != null) params.set("centerLon", filter.centerLon.toString());
    if (filter.radiusKm != null) params.set("radiusKm", filter.radiusKm.toString());
    if (filter.page != null) params.set("page", filter.page.toString());
    if (filter.size != null) params.set("size", filter.size.toString());
    if (filter.sortBy) params.set("sortBy", filter.sortBy);
    if (filter.sortDirection) params.set("sortDirection", filter.sortDirection);

    const queryString = params.toString();
    const url = `${API_BASE_URL}/archive/articles${queryString ? `?${queryString}` : ""}`;

    const res = await fetch(url, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Retrieves a single historical article by ID with full provenance.
 */
export async function fetchArchiveArticleById(
  id: string,
  signal?: AbortSignal
): Promise<ArchiveArticleDto | null> {
  if (!id) return null;
  try {
    const res = await fetch(`${API_BASE_URL}/archive/articles/${encodeURIComponent(id)}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Retrieves clustered news coverage under a syndication cluster ID.
 */
export async function fetchArchiveSyndication(
  clusterId: string,
  signal?: AbortSignal
): Promise<ArchiveArticleDto[]> {
  if (!clusterId) return [];
  try {
    const res = await fetch(`${API_BASE_URL}/archive/articles/syndication/${encodeURIComponent(clusterId)}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

/**
 * Retrieves real-time operational statistics for the historical news archive.
 */
export async function fetchArchiveStats(
  signal?: AbortSignal
): Promise<ArchiveStatsDto | null> {
  try {
    const res = await fetch(`${API_BASE_URL}/archive/stats`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Retrieves historical news articles correlated with a physical incident event.
 */
export async function fetchEventRelatedArchiveArticles(
  eventId: string,
  radiusKm?: number,
  timeWindowHours?: number,
  signal?: AbortSignal
): Promise<EventArchiveRelationDto | null> {
  if (!eventId) return null;
  try {
    const params = new URLSearchParams();
    if (radiusKm != null) params.set("radiusKm", radiusKm.toString());
    if (timeWindowHours != null) params.set("timeWindowHours", timeWindowHours.toString());

    const queryString = params.toString();
    const url = `${API_BASE_URL}/archive/events/${encodeURIComponent(eventId)}/articles${queryString ? `?${queryString}` : ""}`;

    const res = await fetch(url, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Spatial radius discovery for historical articles.
 */
export async function fetchArchiveInRadius(
  lat: number,
  lon: number,
  radiusKm = 100,
  page = 0,
  size = 20,
  signal?: AbortSignal
): Promise<ArchivePagedResponse | null> {
  try {
    const params = new URLSearchParams({
      lat: lat.toString(),
      lon: lon.toString(),
      radiusKm: radiusKm.toString(),
      page: page.toString(),
      size: size.toString(),
    });
    const res = await fetch(`${API_BASE_URL}/archive/geo/radius?${params.toString()}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Spatial bounding-box discovery for historical articles.
 */
export async function fetchArchiveInBoundingBox(
  minLat: number,
  minLon: number,
  maxLat: number,
  maxLon: number,
  page = 0,
  size = 20,
  signal?: AbortSignal
): Promise<ArchivePagedResponse | null> {
  try {
    const params = new URLSearchParams({
      minLat: minLat.toString(),
      minLon: minLon.toString(),
      maxLat: maxLat.toString(),
      maxLon: maxLon.toString(),
      page: page.toString(),
      size: size.toString(),
    });
    const res = await fetch(`${API_BASE_URL}/archive/geo/bounding-box?${params.toString()}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

// ============================================================================
// Phase 13M: Geographic & Category Intelligence Contracts
// ============================================================================

export interface GeographicCoverageDto {
  level: string;
  identifier: string;
  displayName: string;
  totalCollectedArticles: number;
  totalProcessedArticles: number;
  distinctIndependentPublishers: number;
  corroboratedEventCount: number;
  breakingEventCount: number;
  categoryDistribution: Record<string, number>;
  latestObservedArticleAt: string | null;
  geographicClassificationCoverage: number;
  dataFreshness: string;
  coverageNote: string;
}

export interface CountryCoverageDto {
  countryCode: string;
  countryName: string;
  latitude: number | null;
  longitude: number | null;
  totalArticles: number;
  independentPublishers: number;
  corroboratedEvents: number;
  breakingEvents: number;
  topCategories: Record<string, number>;
  latestObservedAt: string | null;
  dataFreshness: string;
}

export interface RegionCoverageDto {
  regionName: string;
  countryCode: string;
  countryName: string;
  totalArticles: number;
  independentPublishers: number;
  corroboratedEvents: number;
  topCategories: Record<string, number>;
  latestObservedAt: string | null;
}

export interface CityCoverageDto {
  cityName: string;
  stateProvince: string | null;
  countryCode: string | null;
  latitude: number | null;
  longitude: number | null;
  totalArticles: number;
  independentPublishers: number;
  corroboratedEvents: number;
  latestObservedAt: string | null;
}

export interface CategoryInfoDetailDto {
  categoryId: string;
  displayName: string;
  primaryKeywords: string[];
  secondaryKeywords: string[];
  articleCount: number;
}

export interface CategoryCoverageDto {
  categoryId: string;
  displayName: string;
  totalArticles: number;
  primaryArticlesCount: number;
  secondaryArticlesCount: number;
  averageConfidence: number;
  countryDistribution: Record<string, number>;
  regionalDistribution: Record<string, number>;
  topKeywords: string[];
  correlatedEventCount: number;
  latestArticleAt: string | null;
}

export interface RegionalEventDto {
  eventId: string;
  title: string;
  category: string;
  severity: string;
  latitude: number | null;
  longitude: number | null;
  countryCode: string | null;
  stateProvince: string | null;
  city: string | null;
  isCrossBorder: boolean;
  affectedCountries: string[];
  corroborationStrength: string;
  isBreaking: boolean;
  eventTime: string;
}

export interface RegionalIntelligenceDto {
  regionId: string;
  regionType: string;
  name: string;
  countryCode: string | null;
  latitude: number | null;
  longitude: number | null;
  totalArticles: number;
  independentPublishers: number;
  corroboratedEvents: number;
  breakingEvents: number;
  categoryDistribution: Record<string, number>;
  corroborationBreakdown: Record<string, number>;
  recentEvents: RegionalEventDto[];
  topPublisherDomains: string[];
  latestObservedAt: string | null;
  dataFreshness: string;
  observationNotice: string;
}

export interface CategoryTrendPointDto {
  timeBucket: string;
  articleCount: number;
  eventCount: number;
  breakingEventCount: number;
}

export interface GeographicTrendResponseDto {
  regionId: string;
  category: string;
  timeRange: string;
  fromTime: string;
  toTime: string;
  dataPoints: CategoryTrendPointDto[];
  totalArticles: number;
  totalEvents: number;
  calculatedAt: string;
}

/**
 * Retrieves global coverage metrics.
 */
export async function fetchGlobalCoverage(
  signal?: AbortSignal
): Promise<GeographicCoverageDto | null> {
  try {
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/coverage`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Lists sovereign country coverage summaries.
 */
export async function fetchCountryCoverage(
  signal?: AbortSignal
): Promise<CountryCoverageDto[]> {
  try {
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/coverage/countries`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

/**
 * Lists state or province coverage summaries.
 */
export async function fetchRegionCoverage(
  countryCode?: string,
  signal?: AbortSignal
): Promise<RegionCoverageDto[]> {
  try {
    const params = new URLSearchParams();
    if (countryCode) params.set("countryCode", countryCode);
    const qs = params.toString();
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/coverage/regions${qs ? `?${qs}` : ""}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

/**
 * Lists city coverage summaries.
 */
export async function fetchCityCoverage(
  countryCode?: string,
  stateProvince?: string,
  signal?: AbortSignal
): Promise<CityCoverageDto[]> {
  try {
    const params = new URLSearchParams();
    if (countryCode) params.set("countryCode", countryCode);
    if (stateProvince) params.set("stateProvince", stateProvince);
    const qs = params.toString();
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/coverage/cities${qs ? `?${qs}` : ""}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

/**
 * Lists all 14 canonical categories with metadata.
 */
export async function fetchCategoriesDetail(
  signal?: AbortSignal
): Promise<CategoryInfoDetailDto[]> {
  try {
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/categories`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

/**
 * Retrieves category-specific coverage.
 */
export async function fetchCategoryCoverage(
  categoryId: string,
  signal?: AbortSignal
): Promise<CategoryCoverageDto | null> {
  if (!categoryId) return null;
  try {
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/categories/${encodeURIComponent(categoryId)}/coverage`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Retrieves deep-dive regional intelligence dossier.
 */
export async function fetchRegionalIntelligence(
  regionId: string,
  signal?: AbortSignal
): Promise<RegionalIntelligenceDto | null> {
  if (!regionId) return null;
  try {
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/regions/${encodeURIComponent(regionId)}/intelligence`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Discovers verified events within a region.
 */
export async function fetchRegionalEvents(
  regionId: string,
  category?: string,
  limit = 20,
  signal?: AbortSignal
): Promise<RegionalEventDto[]> {
  if (!regionId) return [];
  try {
    const params = new URLSearchParams();
    if (category) params.set("category", category);
    params.set("limit", limit.toString());
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/regions/${encodeURIComponent(regionId)}/events?${params.toString()}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

/**
 * Discovers verified events near coordinates.
 */
export async function fetchNearbyEvents(
  lat: number,
  lon: number,
  radiusKm = 50,
  limit = 20,
  signal?: AbortSignal
): Promise<RegionalEventDto[]> {
  try {
    const params = new URLSearchParams({
      lat: lat.toString(),
      lon: lon.toString(),
      radiusKm: radiusKm.toString(),
      limit: limit.toString(),
    });
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/events/nearby?${params.toString()}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

/**
 * Discovers cross-border events.
 */
export async function fetchCrossBorderEvents(
  limit = 20,
  signal?: AbortSignal
): Promise<RegionalEventDto[]> {
  try {
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/events/cross-border?limit=${limit}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return [];
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return [];
    return [];
  }
}

/**
 * Multi-dimensional trend analysis.
 */
export async function fetchGeographicTrends(
  params: {
    regionId?: string;
    category?: string;
    timeRange?: string;
    from?: string;
    to?: string;
    corroboration?: string;
    isBreaking?: boolean;
  } = {},
  signal?: AbortSignal
): Promise<GeographicTrendResponseDto | null> {
  try {
    const q = new URLSearchParams();
    if (params.regionId) q.set("regionId", params.regionId);
    if (params.category) q.set("category", params.category);
    if (params.timeRange) q.set("timeRange", params.timeRange);
    if (params.from) q.set("from", params.from);
    if (params.to) q.set("to", params.to);
    if (params.corroboration) q.set("corroboration", params.corroboration);
    if (params.isBreaking != null) q.set("isBreaking", params.isBreaking.toString());

    const qs = q.toString();
    const res = await fetch(`${API_BASE_URL}/geographic-intelligence/trends${qs ? `?${qs}` : ""}`, {
      cache: "no-store",
      signal,
    });
    if (!res.ok) return null;
    return await res.json();
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

// ============================================================================
// Phase 13N: Personalized News Discovery & Relevance Engine Contracts
// ============================================================================

export interface RelevanceReasonDto {
  code: string;
  label: string;
  detail: string;
  signalType: "PERSONALIZATION" | "FACTUAL_INTELLIGENCE" | string;
}

export type LocationPrecision = "CITY" | "REGION" | "COUNTRY" | "UNKNOWN";

export interface PersonalizedArticleDto {
  id: string;
  title: string;
  summary: string | null;
  canonicalUrl: string;
  publisherDomain: string;
  publisherName: string;
  provider: string;
  publishedAt: string | null;
  publishedAtConfidence?: string | null;
  collectedAt?: string | null;
  sourceName?: string | null;
  language: string;
  primaryCategory: string;
  primaryCategoryDisplayName: string;
  country: string | null;
  countryCode: string | null;
  stateProvince: string | null;
  city: string | null;
  latitude: number | null;
  longitude: number | null;
  locationPrecision?: LocationPrecision;
  geographicScope: "LOCAL" | "REGIONAL" | "NATIONAL" | "UNCERTAIN" | string;
  corroborationCount: number;
  corroborationStrength: string;
  publisherReliabilityScore: number | null;
  breakingNewsState: string;
  isBreaking: boolean;
  clusterId: string | null;
  clusterTitle: string | null;
  clusterEvolutionState: string | null;
  eventImpactScore: number | null;
  correlatedEvent?: EventCorrelationDto | null;
  deduplicatedWireCount: number;
  relatedPublisherDomains: string[];
  factualScore: number;
  personalizationBoost: number;
  personalizedScore: number;
  matchedInterests: string[];
  matchedCategories: string[];
  matchedRegions: string[];
  relevanceReasons: RelevanceReasonDto[];
}

export interface PersonalizedDiscoveryRequest {
  interests?: string[];
  categories?: string[];
  countries?: string[];
  regions?: string[];
  cities?: string[];
  country?: string;
  region?: string;
  city?: string;
  category?: string;
  topic?: string;
  q?: string;
  timeRange?: string;
  timespan?: string;
  minCorroboration?: string;
  breakingOnly?: boolean;
  developingOnly?: boolean;
  sortBy?: "ranked" | "latest";
  mode?: "top_stories" | "latest" | "topics" | "geographic" | "events" | string;
  /**
   * Candidate-selection strategy for the shared first-party feed.
   * - "default": latest global/country/category candidates (unchanged legacy behavior).
   * - "geo_balanced": opt-in geographically balanced candidate window for the globe.
   */
  selection?: "default" | "geo_balanced";
  personalized?: boolean;
  deduplicate?: boolean;
  contextLat?: number;
  contextLon?: number;
  page?: number;
  size?: number;
}

export interface PersonalizedFeedResponse {
  status: string;
  mode: string;
  sortBy: string;
  timeRange: string;
  personalizationApplied: boolean;
  chronologicalOrderPreserved: boolean;
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  isFirst: boolean;
  isLast: boolean;
  deduplicatedCount: number;
  items: PersonalizedArticleDto[];
  activePreferencesSummary: Record<string, unknown>;
  validationWarnings: string[];
  factualIntegrityNotice: string;
  generatedAt: string;
}

function buildCleanDiscoveryPayload(request: PersonalizedDiscoveryRequest): PersonalizedDiscoveryRequest {
  const cleanPayload: PersonalizedDiscoveryRequest = { ...request };
  if (cleanPayload.contextLat === 0 && cleanPayload.contextLon === 0) {
    delete cleanPayload.contextLat;
    delete cleanPayload.contextLon;
  }
  return cleanPayload;
}

async function postDiscoveryEndpoint<T>(
  path: string,
  request: PersonalizedDiscoveryRequest,
  signal?: AbortSignal
): Promise<T | null> {
  try {
    const res = await fetch(`${SAME_ORIGIN_NEWS_API_BASE}${path}`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(buildCleanDiscoveryPayload(request)),
      cache: "no-store",
      signal,
    });
    if (!res.ok) {
      try {
        const errJson = await res.json();
        if (errJson && typeof errJson.status === "string") {
          return errJson as T;
        }
      } catch {
        // ignore parse fallback
      }
      return null;
    }
    return (await res.json()) as T;
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

/**
 * Queries POST /api/v1/news/personalized using a privacy-safe stateless request body.
 */
export async function fetchPersonalizedNews(
  request: PersonalizedDiscoveryRequest = {},
  signal?: AbortSignal
): Promise<PersonalizedFeedResponse | null> {
  return postDiscoveryEndpoint<PersonalizedFeedResponse>("/news/personalized", request, signal);
}

// ---------------------------------------------------------------------------
// Phase 13O: First-Party Global News API Types & Fetchers
// ---------------------------------------------------------------------------

export interface SourceHealthFailureDto {
  sourceName: string;
  publisherDomain: string | null;
  healthStatus: string;
  eligibilityStatus: string;
  failureCount: number;
  lastHttpStatus: number | null;
  lastAttemptAt: string | null;
  lastSuccessAt: string | null;
  nextFetchAt: string | null;
}

export interface FirstPartyCollectionStatusDto {
  activePublishersCount: number;
  allowedPublishersCount: number;
  healthySourcesCount: number;
  totalSourcesCount: number;
  allowedActiveRssSourcesCount?: number;
  totalCollectedArticles: number;
  totalProcessedArticles: number;
  pendingProcessingCount: number;
  failedProcessingCount: number;
  lastWorkflowExecutedAt?: string | null;
  lastSuccessfulCollectionAt: string | null;
  lastSuccessfulSourceFetchAt?: string | null;
  lastSuccessfulProcessingAt: string | null;
  oldestArticlePublishedAt?: string | null;
  latestArticlePublishedAt: string | null;
  dataFreshness: "FRESH" | "RECENT" | "STALE" | "DORMANT" | "ERROR" | "UNOBSERVED" | string;
  lastCollectionStatus: string;
  lastCollectionExecutionMode?: string | null;
  lastCollectionWorkerId?: string | null;
  lastRunSourcesSucceeded?: number;
  lastRunSourcesFailed?: number;
  lastRunArticlesAccepted?: number;
  dueSourcesCount?: number;
  lastCollectionError: string | null;
  collectionInProgress: boolean;
  processingDelayed: boolean;
  coverageNotice: string;
  latestArticleAgeMinutes?: number | null;
  lastCollectionDurationMs?: number | null;
  lastProcessingLatencySeconds?: number | null;
  recentMedianPublishToCollectSeconds?: number | null;
  perSourceFailures?: SourceHealthFailureDto[];
  consecutiveFailedRuns?: number;
  alertState?: "OK" | "WARN" | "CRITICAL" | string;
  alertReasons?: string[];
  generatedAt?: string;
}

export interface FirstPartyFeedResponse {
  status: "OK" | "EMPTY" | "NO_MATCHES" | "INVALID_FILTER" | string;
  sourceAttribution: string;
  mode: string;
  sortBy: string;
  timeRange: string;
  personalizationApplied: boolean;
  chronologicalOrderPreserved: boolean;
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  isFirst: boolean;
  isLast: boolean;
  deduplicatedCount: number;
  items: PersonalizedArticleDto[];
  collectionStatus: FirstPartyCollectionStatusDto;
  validationWarnings: string[];
  factualIntegrityNotice: string;
  generatedAt: string;
}

/**
 * Primary Phase 13O Global News endpoint backed strictly by EARTHPULSE's first-party PostgreSQL pipeline.
 */
export function buildFirstPartyFeedSearchParams(
  request: PersonalizedDiscoveryRequest = {}
): URLSearchParams {
  const cleanPayload = buildCleanDiscoveryPayload(request);
  const params = new URLSearchParams();

  if (cleanPayload.country) params.set("country", cleanPayload.country);
  if (cleanPayload.region) params.set("region", cleanPayload.region);
  if (cleanPayload.city) params.set("city", cleanPayload.city);
  if (cleanPayload.category) params.set("category", cleanPayload.category);
  if (cleanPayload.topic) params.set("topic", cleanPayload.topic);
  if (cleanPayload.q) params.set("q", cleanPayload.q);
  if (cleanPayload.timeRange) params.set("timeRange", cleanPayload.timeRange);
  if (cleanPayload.timespan) params.set("timespan", cleanPayload.timespan);
  if (cleanPayload.sortBy) params.set("sortBy", cleanPayload.sortBy);
  if (cleanPayload.mode) params.set("mode", cleanPayload.mode);
  if (cleanPayload.selection) params.set("selection", cleanPayload.selection);
  if (cleanPayload.minCorroboration != null) {
    params.set("minCorroboration", String(cleanPayload.minCorroboration));
  }
  if (cleanPayload.breakingOnly !== undefined) {
    params.set("breakingOnly", String(cleanPayload.breakingOnly));
  }
  if (cleanPayload.personalized !== undefined) {
    params.set("personalized", String(cleanPayload.personalized));
  }
  if (cleanPayload.interests?.length) {
    params.set("interests", cleanPayload.interests.join(","));
  }
  if (cleanPayload.categories?.length) {
    params.set("categories", cleanPayload.categories.join(","));
  }
  if (cleanPayload.countries?.length) {
    params.set("countries", cleanPayload.countries.join(","));
  }
  if (cleanPayload.regions?.length) {
    params.set("regions", cleanPayload.regions.join(","));
  }
  if (cleanPayload.cities?.length) {
    params.set("cities", cleanPayload.cities.join(","));
  }
  if (cleanPayload.deduplicate !== undefined) {
    params.set("deduplicate", String(cleanPayload.deduplicate));
  }
  if (cleanPayload.contextLat != null && cleanPayload.contextLon != null) {
    params.set("lat", String(cleanPayload.contextLat));
    params.set("lon", String(cleanPayload.contextLon));
  }
  if (cleanPayload.page != null) params.set("page", String(cleanPayload.page));
  if (cleanPayload.size != null) params.set("size", String(cleanPayload.size));

  return params;
}

async function fetchWithDatabaseConfigFallback(
  sameOriginUrl: string,
  backendFallbackUrl: string,
  init: RequestInit
): Promise<Response> {
  const response = await fetch(sameOriginUrl, init);
  if (response.status === 503 && backendFallbackUrl !== sameOriginUrl) {
    try {
      const cloned = response.clone();
      const errBody = (await cloned.json()) as { status?: string };
      if (
        errBody?.status === "DATABASE_NOT_CONFIGURED" ||
        errBody?.status === "DATABASE_UNAVAILABLE"
      ) {
        return fetch(backendFallbackUrl, init);
      }
    } catch {
      // ignore non-JSON 503 payloads and return original response
    }
  }
  return response;
}

export async function fetchFirstPartyFeed(
  request: PersonalizedDiscoveryRequest = {},
  signal?: AbortSignal
): Promise<FirstPartyFeedResponse | null> {
  const timed = createTimedSignal(signal, FEED_REQUEST_TIMEOUT_MS);
  try {
    const query = buildFirstPartyFeedSearchParams(request).toString();
    const sameOriginUrl = query
      ? `${SAME_ORIGIN_NEWS_API_BASE}/news/feed?${query}`
      : `${SAME_ORIGIN_NEWS_API_BASE}/news/feed`;
    const backendUrl = query
      ? `${BACKEND_FALLBACK_BASE}/news/feed?${query}`
      : `${BACKEND_FALLBACK_BASE}/news/feed`;
    const response = await fetchWithDatabaseConfigFallback(sameOriginUrl, backendUrl, {
      method: "GET",
      headers: {
        Accept: "application/json",
      },
      cache: "no-store",
      signal: timed.signal,
    });
    if (!response.ok) {
      return null;
    }
    return (await response.json()) as FirstPartyFeedResponse;
  } catch (err: unknown) {
    if (
      (err instanceof Error || (typeof DOMException !== "undefined" && err instanceof DOMException)) &&
      err.name === "AbortError"
    ) {
      // A bounded request timeout behaves like a failed fetch (null) so the
      // caller can preserve last-known-good data and schedule a retry; an
      // explicit caller abort still propagates as AbortError.
      if (signal?.aborted) throw err;
      return null;
    }
    return null;
  } finally {
    timed.cleanup();
  }
}

/**
 * Queries truthful first-party publisher coverage and collection pipeline status.
 */
export async function fetchFirstPartyFeedStatus(
  signal?: AbortSignal
): Promise<FirstPartyCollectionStatusDto | null> {
  const timed = createTimedSignal(signal, SUPPORT_REQUEST_TIMEOUT_MS);
  try {
    const res = await fetchWithDatabaseConfigFallback(
      `${SAME_ORIGIN_NEWS_API_BASE}/news/feed/status`,
      `${BACKEND_FALLBACK_BASE}/news/feed/status`,
      {
        cache: "no-store",
        signal: timed.signal,
      }
    );
    if (!res.ok) return null;
    return (await res.json()) as FirstPartyCollectionStatusDto;
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  } finally {
    timed.cleanup();
  }
}

export interface FirstPartyLocationNewsQueryParams {
  city: string;
  region?: string | null;
  country?: string | null;
  countryCode?: string | null;
  timespan?: "24h" | "48h" | "7d" | "30d";
  category?: string;
  interests?: string[];
  personalized?: boolean;
  limit?: number;
  lat?: number | null;
  lon?: number | null;
  refresh?: boolean;
}

/**
 * First-party Location News endpoint backed strictly by EARTHPULSE's PostgreSQL + PostGIS archive.
 * Zero GDELT dependency or fallback.
 */
export async function fetchFirstPartyLocationNews(
  params: FirstPartyLocationNewsQueryParams,
  signal?: AbortSignal
): Promise<FirstPartyFeedResponse | null> {
  if (!params.city || !params.city.trim()) {
    return null;
  }
  try {
    const searchParams = new URLSearchParams();
    searchParams.set("city", params.city.trim());
    if (params.region && params.region.trim()) searchParams.set("region", params.region.trim());
    if (params.country && params.country.trim()) searchParams.set("country", params.country.trim());
    if (params.countryCode && params.countryCode.trim()) searchParams.set("countryCode", params.countryCode.trim());
    if (params.timespan) searchParams.set("timespan", params.timespan);
    if (params.category && params.category.trim()) searchParams.set("category", params.category.trim());
    if (params.interests && params.interests.length > 0) searchParams.set("interests", params.interests.join(","));
    if (params.personalized != null) searchParams.set("personalized", params.personalized.toString());
    if (params.limit) searchParams.set("limit", params.limit.toString());
    if (
      params.lat != null &&
      params.lon != null &&
      !Number.isNaN(params.lat) &&
      !Number.isNaN(params.lon) &&
      !(params.lat === 0 && params.lon === 0)
    ) {
      searchParams.set("lat", params.lat.toString());
      searchParams.set("lon", params.lon.toString());
    }
    if (params.refresh) {
      searchParams.set("refresh", "1");
    }

    const res = await fetchWithDatabaseConfigFallback(
      `${SAME_ORIGIN_NEWS_API_BASE}/news/feed/location?${searchParams.toString()}`,
      `${BACKEND_FALLBACK_BASE}/news/feed/location?${searchParams.toString()}`,
      {
        cache: "no-store",
        headers: params.refresh ? { "Cache-Control": "no-cache" } : undefined,
        signal,
      }
    );
    if (!res.ok) {
      try {
        const errJson = (await res.json()) as FirstPartyFeedResponse;
        if (errJson && errJson.status === "INVALID_FILTER") {
          return errJson;
        }
      } catch {
        // ignore JSON parse failure on non-OK HTTP status
      }
      return null;
    }
    return (await res.json()) as FirstPartyFeedResponse;
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  }
}

export async function fetchMarketPulse(
  cityOrParams?: string | { country?: string; city?: string; refresh?: boolean },
  signal?: AbortSignal
): Promise<import("@/features/market/marketPulseTypes").MarketPulseResponseDto | null> {
  const timed = createTimedSignal(signal, MARKET_REQUEST_TIMEOUT_MS);
  try {
    const qs = new URLSearchParams();
    if (typeof cityOrParams === "string") {
      if (cityOrParams.trim()) qs.set("city", cityOrParams.trim());
    } else if (cityOrParams) {
      if (cityOrParams.country && cityOrParams.country.trim()) {
        qs.set("country", cityOrParams.country.trim());
      }
      if (cityOrParams.city && cityOrParams.city.trim()) {
        qs.set("city", cityOrParams.city.trim());
      }
      if (cityOrParams.refresh) {
        qs.set("refresh", "1");
      }
    }
    const url = `${SAME_ORIGIN_NEWS_API_BASE}/market/pulse${qs.toString() ? `?${qs.toString()}` : ""}`;
    const res = await fetch(url, {
      cache: "no-store",
      signal: timed.signal,
    });
    const json = (await res.json()) as import("@/features/market/marketPulseTypes").MarketPulseResponseDto;
    if (!json || typeof json !== "object") return null;
    return json;
  } catch (err: unknown) {
    if (err instanceof DOMException && err.name === "AbortError") return null;
    return null;
  } finally {
    timed.cleanup();
  }
}





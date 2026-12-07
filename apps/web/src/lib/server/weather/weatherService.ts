import type {
  AirQualityDto,
  BackendLocationSearchResponseDto,
  GroundStationDto,
  LocationContextDto,
  RadarTimelineDto,
  WeatherDto,
} from "@/lib/api";
import { UpstreamHttpError } from "./httpClient";
import {
  AIR_QUALITY_CACHE_TTL_MS,
  BoundedTtlCache,
  CURRENT_WEATHER_CACHE_TTL_MS,
  FORECAST_CACHE_TTL_MS,
  formatCoordinateCacheKey,
  GEOCODING_CACHE_TTL_MS,
  MAX_GEOCODING_STALE_AGE_MS,
  MAX_WEATHER_STALE_AGE_MS,
  OPENAQ_CACHE_TTL_MS,
  RADAR_CACHE_TTL_MS,
  type WeatherFreshnessState,
} from "./weatherCache";
import {
  buildOpenAqDisabledResponse,
  buildRainViewerDisabledOrErrorResponse,
  fetchOpenAqStations,
  fetchOpenMeteoAirQuality,
  fetchOpenMeteoGeocoding,
  fetchOpenMeteoWeather,
  fetchRainViewerRadar,
  type ProviderConfigOverrides,
} from "./weatherProviders";

export class InvalidCoordinateError extends Error {
  readonly statusCode = 400;
  constructor(message: string) {
    super(message);
    this.name = "InvalidCoordinateError";
  }
}

export class InvalidQueryError extends Error {
  readonly statusCode = 400;
  constructor(message: string) {
    super(message);
    this.name = "InvalidQueryError";
  }
}

export class TelemetryUnavailableError extends Error {
  readonly statusCode = 503;
  constructor(message: string) {
    super(message);
    this.name = "TelemetryUnavailableError";
  }
}

interface ForecastCacheSlice {
  latitude: number;
  longitude: number;
  elevationMeters: number | null;
  timezone: string;
  timezoneAbbreviation: string;
  hourlyForecast: WeatherDto["hourlyForecast"];
  dailyForecast: WeatherDto["dailyForecast"];
  dataSource: string;
  attribution: string;
  attributionUrl: string;
  dataType: string;
  dataClassification: string;
}

interface CurrentWeatherCacheSlice {
  current: WeatherDto["current"];
}

export interface WeatherServiceOptions extends ProviderConfigOverrides {
  nowMs?: number;
}

const currentWeatherCache = new BoundedTtlCache<CurrentWeatherCacheSlice>(
  CURRENT_WEATHER_CACHE_TTL_MS,
  1000,
  MAX_WEATHER_STALE_AGE_MS
);
const forecastCache = new BoundedTtlCache<ForecastCacheSlice>(
  FORECAST_CACHE_TTL_MS,
  1000,
  MAX_WEATHER_STALE_AGE_MS
);
const airQualityCache = new BoundedTtlCache<AirQualityDto>(
  AIR_QUALITY_CACHE_TTL_MS,
  1000,
  MAX_WEATHER_STALE_AGE_MS
);
const radarCache = new BoundedTtlCache<RadarTimelineDto>(
  RADAR_CACHE_TTL_MS,
  8,
  MAX_WEATHER_STALE_AGE_MS
);
const openAqCache = new BoundedTtlCache<GroundStationDto>(
  OPENAQ_CACHE_TTL_MS,
  500,
  MAX_WEATHER_STALE_AGE_MS
);
const geocodingCache = new BoundedTtlCache<BackendLocationSearchResponseDto>(
  GEOCODING_CACHE_TTL_MS,
  1000,
  MAX_GEOCODING_STALE_AGE_MS
);

export function clearAllWeatherCaches(): void {
  currentWeatherCache.clear();
  forecastCache.clear();
  airQualityCache.clear();
  radarCache.clear();
  openAqCache.clear();
  geocodingCache.clear();
}

export function validateAndParseCoordinates(
  latRaw: string | number | null | undefined,
  lonRaw: string | number | null | undefined
): { lat: number; lon: number } {
  if (latRaw === null || latRaw === undefined || String(latRaw).trim() === "") {
    throw new InvalidCoordinateError("Latitude parameter (lat) is required.");
  }
  if (lonRaw === null || lonRaw === undefined || String(lonRaw).trim() === "") {
    throw new InvalidCoordinateError("Longitude parameter (lon) is required.");
  }

  const lat = typeof latRaw === "number" ? latRaw : Number(String(latRaw).trim());
  const lon = typeof lonRaw === "number" ? lonRaw : Number(String(lonRaw).trim());

  if (!Number.isFinite(lat) || lat < -90 || lat > 90) {
    throw new InvalidCoordinateError(
      "Latitude must be a finite number between -90 and 90 degrees."
    );
  }
  if (!Number.isFinite(lon) || lon < -180 || lon > 180) {
    throw new InvalidCoordinateError(
      "Longitude must be a finite number between -180 and 180 degrees."
    );
  }

  return { lat, lon };
}

function buildWeatherDtoFromSlices(
  currentEntry: CurrentWeatherCacheSlice,
  forecastEntry: ForecastCacheSlice,
  retrievedAt: string,
  cached: boolean,
  stale: boolean,
  freshness: WeatherFreshnessState
): WeatherDto {
  return {
    latitude: forecastEntry.latitude,
    longitude: forecastEntry.longitude,
    elevationMeters: forecastEntry.elevationMeters,
    timezone: forecastEntry.timezone,
    timezoneAbbreviation: forecastEntry.timezoneAbbreviation,
    current: currentEntry.current,
    hourlyForecast: forecastEntry.hourlyForecast,
    dailyForecast: forecastEntry.dailyForecast,
    dataSource: forecastEntry.dataSource,
    attribution: forecastEntry.attribution,
    attributionUrl: forecastEntry.attributionUrl,
    dataType: forecastEntry.dataType,
    dataClassification: forecastEntry.dataClassification,
    retrievedAt,
    cached,
    stale,
    freshness,
  };
}

export async function getWeatherPoint(
  lat: number,
  lon: number,
  options: WeatherServiceOptions = {}
): Promise<WeatherDto> {
  validateAndParseCoordinates(lat, lon);
  const nowMs = options.nowMs ?? Date.now();
  const key = formatCoordinateCacheKey(lat, lon);

  const freshCurrent = currentWeatherCache.getFresh(key, nowMs);
  const freshForecast = forecastCache.getFresh(key, nowMs);

  // Both current (8m) and forecast (20m) are fresh in cache
  if (freshCurrent && freshForecast) {
    return buildWeatherDtoFromSlices(
      freshCurrent.value,
      freshForecast.value,
      freshCurrent.retrievedAtIso,
      true,
      false,
      "CACHED"
    );
  }

  // Forecast is still fresh (<20m) while current weather expired (>=8m): refresh current only
  if (!freshCurrent && freshForecast) {
    try {
      const liveCurrent = await fetchOpenMeteoWeather(lat, lon, "current_only", options);
      const currentTimestamp = liveCurrent.retrievedAt;
      const newCurrentSlice: CurrentWeatherCacheSlice = { current: liveCurrent.current };
      currentWeatherCache.set(key, newCurrentSlice, currentTimestamp, nowMs);
      return buildWeatherDtoFromSlices(
        newCurrentSlice,
        freshForecast.value,
        currentTimestamp,
        false,
        false,
        "LIVE"
      );
    } catch (err) {
      const staleCurrent = currentWeatherCache.getStale(key, nowMs);
      if (staleCurrent) {
        return buildWeatherDtoFromSlices(
          staleCurrent.value,
          freshForecast.value,
          staleCurrent.retrievedAtIso,
          true,
          true,
          "STALE"
        );
      }
      throw err;
    }
  }

  // Forecast missing/expired: fetch full weather + hourly + daily
  try {
    const liveFull = await fetchOpenMeteoWeather(lat, lon, "full", options);
    const ts = liveFull.retrievedAt;
    const currentSlice: CurrentWeatherCacheSlice = { current: liveFull.current };
    const forecastSlice: ForecastCacheSlice = {
      latitude: liveFull.latitude,
      longitude: liveFull.longitude,
      elevationMeters: liveFull.elevationMeters,
      timezone: liveFull.timezone,
      timezoneAbbreviation: liveFull.timezoneAbbreviation,
      hourlyForecast: liveFull.hourlyForecast,
      dailyForecast: liveFull.dailyForecast,
      dataSource: liveFull.dataSource,
      attribution: liveFull.attribution,
      attributionUrl: liveFull.attributionUrl,
      dataType: liveFull.dataType,
      dataClassification: liveFull.dataClassification,
    };
    currentWeatherCache.set(key, currentSlice, ts, nowMs);
    forecastCache.set(key, forecastSlice, ts, nowMs);

    return {
      ...liveFull,
      cached: false,
      stale: false,
      freshness: "LIVE",
    };
  } catch (err) {
    const staleCurrent = currentWeatherCache.getStale(key, nowMs);
    const staleForecast = forecastCache.getStale(key, nowMs);
    if (staleCurrent && staleForecast) {
      return buildWeatherDtoFromSlices(
        staleCurrent.value,
        staleForecast.value,
        staleCurrent.retrievedAtIso,
        true,
        true,
        "STALE"
      );
    }
    throw err;
  }
}

export async function getAirQualityPoint(
  lat: number,
  lon: number,
  options: WeatherServiceOptions = {}
): Promise<AirQualityDto> {
  validateAndParseCoordinates(lat, lon);
  const nowMs = options.nowMs ?? Date.now();
  const key = formatCoordinateCacheKey(lat, lon);

  const fresh = airQualityCache.getFresh(key, nowMs);
  if (fresh) {
    return {
      ...fresh.value,
      retrievedAt: fresh.retrievedAtIso,
      cached: true,
      stale: false,
      freshness: "CACHED",
    };
  }

  try {
    const live = await fetchOpenMeteoAirQuality(lat, lon, options);
    airQualityCache.set(key, live, live.retrievedAt, nowMs);
    return {
      ...live,
      cached: false,
      stale: false,
      freshness: "LIVE",
    };
  } catch (err) {
    const stale = airQualityCache.getStale(key, nowMs);
    if (stale) {
      return {
        ...stale.value,
        retrievedAt: stale.retrievedAtIso,
        cached: true,
        stale: true,
        freshness: "STALE",
      };
    }
    throw err;
  }
}

export async function getRadarTimeline(
  options: WeatherServiceOptions = {}
): Promise<RadarTimelineDto> {
  const nowMs = options.nowMs ?? Date.now();
  const key = "global:radar";

  const enabled =
    options.rainViewerEnabled ?? process.env.RAIN_VIEWER_ENABLED !== "false";
  if (!enabled) {
    return {
      ...buildRainViewerDisabledOrErrorResponse("DISABLED"),
      cached: false,
      stale: false,
      freshness: "LIVE",
    };
  }

  const fresh = radarCache.getFresh(key, nowMs);
  if (fresh) {
    return {
      ...fresh.value,
      retrievedAt: fresh.retrievedAtIso,
      cached: true,
      stale: false,
      freshness: "CACHED",
    };
  }

  try {
    const live = await fetchRainViewerRadar(options);
    if (live.status === "ACTIVE") {
      radarCache.set(key, live, live.retrievedAt, nowMs);
    }
    return {
      ...live,
      cached: false,
      stale: false,
      freshness: "LIVE",
    };
  } catch {
    const stale = radarCache.getStale(key, nowMs);
    if (stale) {
      return {
        ...stale.value,
        retrievedAt: stale.retrievedAtIso,
        cached: true,
        stale: true,
        freshness: "STALE",
      };
    }
    return {
      ...buildRainViewerDisabledOrErrorResponse("ERROR"),
      cached: false,
      stale: false,
      freshness: "LIVE",
    };
  }
}

export async function getGroundStations(
  lat: number,
  lon: number,
  radiusKm = 25,
  options: WeatherServiceOptions = {}
): Promise<GroundStationDto> {
  validateAndParseCoordinates(lat, lon);
  const safeRadius = Number.isFinite(radiusKm) && radiusKm > 0 ? Math.min(100, radiusKm) : 25;
  const nowMs = options.nowMs ?? Date.now();

  const apiKey =
    options.openAqApiKey !== undefined
      ? options.openAqApiKey.trim()
      : (process.env.OPENAQ_API_KEY?.trim() ?? "");
  const enabled =
    options.openAqEnabled ?? process.env.OPENAQ_ENABLED !== "false";

  if (!apiKey || !enabled) {
    return {
      ...buildOpenAqDisabledResponse(),
      cached: false,
      stale: false,
      freshness: "LIVE",
    };
  }

  const key = formatCoordinateCacheKey(lat, lon, `r${Math.round(safeRadius)}`);
  const fresh = openAqCache.getFresh(key, nowMs);
  if (fresh) {
    return {
      ...fresh.value,
      retrievedAt: fresh.retrievedAtIso,
      cached: true,
      stale: false,
      freshness: "CACHED",
    };
  }

  try {
    const live = await fetchOpenAqStations(lat, lon, safeRadius, options);
    openAqCache.set(key, live, live.retrievedAt, nowMs);
    return {
      ...live,
      cached: false,
      stale: false,
      freshness: "LIVE",
    };
  } catch (err) {
    const stale = openAqCache.getStale(key, nowMs);
    if (stale) {
      return {
        ...stale.value,
        retrievedAt: stale.retrievedAtIso,
        cached: true,
        stale: true,
        freshness: "STALE",
      };
    }

    const safeMessage =
      err instanceof UpstreamHttpError
        ? `OpenAQ ground-station telemetry returned HTTP ${err.status}.`
        : "OpenAQ ground-station telemetry is temporarily unavailable.";

    return {
      status: "ERROR",
      message: safeMessage,
      stations: [],
      dataSource: "OpenAQ Ground Monitoring Network",
      attribution: "Ground-monitoring data provided by OpenAQ (https://openaq.org)",
      attributionUrl: "https://docs.openaq.org/",
      dataType: "GROUND_MONITORING_OBSERVATION",
      dataClassification: "DIRECT_OBSERVATION",
      retrievedAt: new Date(nowMs).toISOString(),
      cached: false,
      stale: false,
      freshness: "LIVE",
    };
  }
}

export async function getLocationContext(
  lat: number,
  lon: number,
  options: WeatherServiceOptions = {}
): Promise<LocationContextDto> {
  validateAndParseCoordinates(lat, lon);
  const nowMs = options.nowMs ?? Date.now();

  const [weatherRes, aqRes, gsRes, radarRes] = await Promise.allSettled([
    getWeatherPoint(lat, lon, { ...options, nowMs }),
    getAirQualityPoint(lat, lon, { ...options, nowMs }),
    getGroundStations(lat, lon, 25, { ...options, nowMs }),
    getRadarTimeline({ ...options, nowMs }),
  ]);

  const weather = weatherRes.status === "fulfilled" ? weatherRes.value : null;
  const airQuality = aqRes.status === "fulfilled" ? aqRes.value : null;
  const groundStations = gsRes.status === "fulfilled" ? gsRes.value : null;
  const radar = radarRes.status === "fulfilled" ? radarRes.value : null;

  if (!weather && !airQuality) {
    throw new TelemetryUnavailableError(
      "Upstream atmospheric weather and air quality providers are temporarily unavailable."
    );
  }

  const telemetrySlices = [weather, airQuality, radar].filter(Boolean) as Array<{
    cached?: boolean;
    stale?: boolean;
    freshness?: WeatherFreshnessState;
    retrievedAt: string;
  }>;

  const anyStale = telemetrySlices.some((s) => s.stale === true);
  const allCached =
    telemetrySlices.length > 0 && telemetrySlices.every((s) => s.cached === true);
  const freshness: WeatherFreshnessState = anyStale
    ? "STALE"
    : allCached
    ? "CACHED"
    : "LIVE";

  // Preserve actual timestamp when serving cached/stale primary telemetry
  const primaryTimestamp =
    weather?.retrievedAt || airQuality?.retrievedAt || new Date(nowMs).toISOString();

  return {
    latitude: lat,
    longitude: lon,
    weather,
    airQuality,
    groundStations,
    radar,
    retrievedAt: freshness === "LIVE" ? new Date(nowMs).toISOString() : primaryTimestamp,
    cached: freshness !== "LIVE",
    stale: anyStale,
    freshness,
  };
}

export async function searchLocations(
  query: string,
  count = 10,
  options: WeatherServiceOptions = {}
): Promise<BackendLocationSearchResponseDto> {
  const trimmed = query.trim();
  if (trimmed.length < 2 || trimmed.length > 100) {
    throw new InvalidQueryError(
      "Search query must be between 2 and 100 characters."
    );
  }
  const safeCount = Number.isFinite(count)
    ? Math.min(50, Math.max(1, Math.trunc(count)))
    : 10;

  const nowMs = options.nowMs ?? Date.now();
  const key = `${trimmed.toLowerCase()}:${safeCount}`;

  const fresh = geocodingCache.getFresh(key, nowMs);
  if (fresh) {
    return {
      ...fresh.value,
      retrievedAt: fresh.retrievedAtIso,
      cached: true,
      stale: false,
      freshness: "CACHED",
    };
  }

  try {
    const live = await fetchOpenMeteoGeocoding(trimmed, safeCount, options);
    if (live.totalCount > 0) {
      geocodingCache.set(key, live, live.retrievedAt, nowMs);
    }
    return {
      ...live,
      cached: false,
      stale: false,
      freshness: "LIVE",
    };
  } catch (err) {
    const stale = geocodingCache.getStale(key, nowMs);
    if (stale) {
      return {
        ...stale.value,
        retrievedAt: stale.retrievedAtIso,
        cached: true,
        stale: true,
        freshness: "STALE",
      };
    }
    throw err;
  }
}

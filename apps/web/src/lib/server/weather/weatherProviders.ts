import type {
  AirQualityDto,
  BackendLocationSearchResponseDto,
  BackendLocationSearchResultDto,
  GroundStationDto,
  RadarTimelineDto,
  WeatherDto,
} from "@/lib/api";
import { determineLocationType } from "@/features/search/geocodingService";
import { isValidCoordinate } from "@/features/search/locationTypes";
import { fetchJsonWithRetry, type FetchLike } from "./httpClient";

const DEFAULT_OPEN_METEO_WEATHER_URL = "https://api.open-meteo.com/v1/forecast";
const DEFAULT_OPEN_METEO_AQ_URL = "https://air-quality-api.open-meteo.com/v1/air-quality";
const DEFAULT_OPEN_METEO_GEOCODING_URL = "https://geocoding-api.open-meteo.com/v1/search";
const DEFAULT_RAIN_VIEWER_URL = "https://api.rainviewer.com/public/weather-maps.json";
const DEFAULT_OPENAQ_URL = "https://api.openaq.org/v3/locations";

const CURRENT_WEATHER_FIELDS =
  "temperature_2m,relative_humidity_2m,apparent_temperature,is_day,precipitation,weather_code,cloud_cover,wind_speed_10m,wind_direction_10m";
const HOURLY_WEATHER_FIELDS = "temperature_2m,precipitation_probability,weather_code";
const DAILY_WEATHER_FIELDS =
  "weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,precipitation_sum,sunrise,sunset";
const AIR_QUALITY_CURRENT_FIELDS =
  "pm10,pm2_5,carbon_monoxide,nitrogen_dioxide,sulphur_dioxide,ozone,european_aqi,us_aqi";

export interface ProviderConfigOverrides {
  fetchImpl?: FetchLike;
  openMeteoWeatherUrl?: string;
  openMeteoAqUrl?: string;
  openMeteoGeocodingUrl?: string;
  rainViewerUrl?: string;
  rainViewerEnabled?: boolean;
  openAqUrl?: string;
  openAqApiKey?: string;
  openAqEnabled?: boolean;
  timeoutMs?: number;
}

export function getWmoConditionDescription(code: number): string {
  switch (code) {
    case 0:
      return "Clear sky";
    case 1:
      return "Mainly clear";
    case 2:
      return "Partly cloudy";
    case 3:
      return "Overcast";
    case 45:
      return "Fog";
    case 48:
      return "Depositing rime fog";
    case 51:
      return "Light drizzle";
    case 53:
      return "Moderate drizzle";
    case 55:
      return "Dense drizzle";
    case 56:
    case 57:
      return "Freezing drizzle";
    case 61:
      return "Slight rain";
    case 63:
      return "Moderate rain";
    case 65:
      return "Heavy rain";
    case 66:
    case 67:
      return "Freezing rain";
    case 71:
      return "Slight snow fall";
    case 73:
      return "Moderate snow fall";
    case 75:
      return "Heavy snow fall";
    case 77:
      return "Snow grains";
    case 80:
      return "Slight rain showers";
    case 81:
      return "Moderate rain showers";
    case 82:
      return "Violent rain showers";
    case 85:
    case 86:
      return "Snow showers";
    case 95:
      return "Thunderstorm";
    case 96:
    case 99:
      return "Thunderstorm with hail";
    default:
      return `Atmospheric conditions code ${code}`;
  }
}

export function getAqiCategoryDescription(usAqi: number): string {
  if (usAqi <= 50) return "Good";
  if (usAqi <= 100) return "Moderate";
  if (usAqi <= 150) return "Unhealthy for Sensitive Groups";
  if (usAqi <= 200) return "Unhealthy";
  if (usAqi <= 300) return "Very Unhealthy";
  return "Hazardous";
}

function asFiniteNumber(value: unknown): number | null {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function asInteger(value: unknown): number | null {
  return typeof value === "number" && Number.isFinite(value) ? Math.trunc(value) : null;
}

interface RawOpenMeteoWeatherPayload {
  latitude?: number;
  longitude?: number;
  elevation?: number;
  timezone?: string;
  timezone_abbreviation?: string;
  current?: {
    time?: string;
    temperature_2m?: number;
    apparent_temperature?: number;
    relative_humidity_2m?: number;
    precipitation?: number;
    cloud_cover?: number;
    weather_code?: number;
    wind_speed_10m?: number;
    wind_direction_10m?: number;
    is_day?: number;
  };
  hourly?: {
    time?: string[];
    temperature_2m?: Array<number | null>;
    precipitation_probability?: Array<number | null>;
    weather_code?: Array<number | null>;
  };
  daily?: {
    time?: string[];
    temperature_2m_max?: Array<number | null>;
    temperature_2m_min?: Array<number | null>;
    precipitation_probability_max?: Array<number | null>;
    precipitation_sum?: Array<number | null>;
    weather_code?: Array<number | null>;
    sunrise?: Array<string | number | null> | null;
    sunset?: Array<string | number | null> | null;
  };
}

export function parseOpenMeteoWeatherPayload(
  root: RawOpenMeteoWeatherPayload,
  requestedLat: number,
  requestedLon: number,
  retrievedAtIso = new Date().toISOString()
): WeatherDto {
  const lat = asFiniteNumber(root.latitude) ?? requestedLat;
  const lon = asFiniteNumber(root.longitude) ?? requestedLon;
  const elevationMeters = asFiniteNumber(root.elevation);
  const timezone = typeof root.timezone === "string" && root.timezone ? root.timezone : "UTC";
  const timezoneAbbreviation =
    typeof root.timezone_abbreviation === "string" && root.timezone_abbreviation
      ? root.timezone_abbreviation
      : "UTC";

  let current: WeatherDto["current"] = null;
  if (root.current && typeof root.current === "object") {
    const code = asInteger(root.current.weather_code) ?? 0;
    current = {
      time: typeof root.current.time === "string" ? root.current.time : "",
      temperatureC: asFiniteNumber(root.current.temperature_2m),
      apparentTemperatureC: asFiniteNumber(root.current.apparent_temperature),
      relativeHumidityPercent: asInteger(root.current.relative_humidity_2m),
      precipitationMm: asFiniteNumber(root.current.precipitation),
      cloudCoverPercent: asInteger(root.current.cloud_cover),
      weatherCode: code,
      condition: getWmoConditionDescription(code),
      windSpeedKmh: asFiniteNumber(root.current.wind_speed_10m),
      windDirectionDeg: asInteger(root.current.wind_direction_10m),
      isDay: asInteger(root.current.is_day),
    };
  }

  const hourlyForecast: WeatherDto["hourlyForecast"] = [];
  if (root.hourly && Array.isArray(root.hourly.time)) {
    const times = root.hourly.time;
    const temps = root.hourly.temperature_2m ?? [];
    const probs = root.hourly.precipitation_probability ?? [];
    const codes = root.hourly.weather_code ?? [];
    const count = Math.min(times.length, 24);
    for (let i = 0; i < count; i++) {
      const c = asInteger(codes[i]) ?? 0;
      hourlyForecast.push({
        time: String(times[i] ?? ""),
        temperatureC: asFiniteNumber(temps[i]),
        precipitationProbability: asInteger(probs[i]),
        weatherCode: c,
        condition: getWmoConditionDescription(c),
      });
    }
  }

  const dailyForecast: WeatherDto["dailyForecast"] = [];
  if (root.daily && Array.isArray(root.daily.time)) {
    const dates = root.daily.time;
    const maxTemps = root.daily.temperature_2m_max ?? [];
    const minTemps = root.daily.temperature_2m_min ?? [];
    const probs = root.daily.precipitation_probability_max ?? [];
    const sums = root.daily.precipitation_sum ?? [];
    const codes = root.daily.weather_code ?? [];
    const sunrises = root.daily.sunrise ?? [];
    const sunsets = root.daily.sunset ?? [];
    for (let i = 0; i < dates.length; i++) {
      const c = asInteger(codes[i]) ?? 0;
      dailyForecast.push({
        date: String(dates[i] ?? ""),
        maxTempC: asFiniteNumber(maxTemps[i]),
        minTempC: asFiniteNumber(minTemps[i]),
        precipitationProbabilityMax: asInteger(probs[i]),
        precipitationSumMm: asFiniteNumber(sums[i]),
        weatherCode: c,
        condition: getWmoConditionDescription(c),
        sunrise: sunrises[i] != null && sunrises[i] !== "" ? String(sunrises[i]) : null,
        sunset: sunsets[i] != null && sunsets[i] !== "" ? String(sunsets[i]) : null,
      });
    }
  }

  return {
    latitude: lat,
    longitude: lon,
    elevationMeters,
    timezone,
    timezoneAbbreviation,
    current,
    hourlyForecast,
    dailyForecast,
    dataSource: "Open-Meteo Global Weather Forecast",
    attribution: "Weather data by Open-Meteo.com",
    attributionUrl: "https://open-meteo.com/",
    dataType: "NUMERICAL_WEATHER_PREDICTION",
    dataClassification: "MODEL_ESTIMATE",
    retrievedAt: retrievedAtIso,
  };
}

export async function fetchOpenMeteoWeather(
  lat: number,
  lon: number,
  mode: "full" | "current_only" = "full",
  overrides: ProviderConfigOverrides = {}
): Promise<WeatherDto> {
  const baseUrl =
    overrides.openMeteoWeatherUrl ||
    process.env.OPEN_METEO_WEATHER_URL?.trim() ||
    DEFAULT_OPEN_METEO_WEATHER_URL;

  const url = new URL(baseUrl);
  url.searchParams.set("latitude", String(lat));
  url.searchParams.set("longitude", String(lon));
  url.searchParams.set("current", CURRENT_WEATHER_FIELDS);
  if (mode === "full") {
    url.searchParams.set("hourly", HOURLY_WEATHER_FIELDS);
    url.searchParams.set("daily", DAILY_WEATHER_FIELDS);
    url.searchParams.set("forecast_days", "7");
  }
  url.searchParams.set("timezone", "auto");

  const payload = await fetchJsonWithRetry<RawOpenMeteoWeatherPayload>(url.toString(), {
    providerName: "Open-Meteo Weather",
    timeoutMs: overrides.timeoutMs ?? 8000,
    maxRetries: 1,
    fetchImpl: overrides.fetchImpl,
  });

  if (!payload || typeof payload !== "object" || (!payload.current && !payload.daily && !payload.hourly)) {
    throw new Error("Open-Meteo Weather response missing atmospheric fields");
  }

  return parseOpenMeteoWeatherPayload(payload, lat, lon);
}

interface RawOpenMeteoAirQualityPayload {
  latitude?: number;
  longitude?: number;
  elevation?: number;
  timezone?: string;
  current?: {
    time?: string;
    pm2_5?: number;
    pm10?: number;
    carbon_monoxide?: number;
    nitrogen_dioxide?: number;
    sulphur_dioxide?: number;
    ozone?: number;
    european_aqi?: number;
    us_aqi?: number;
  };
}

export function parseOpenMeteoAirQualityPayload(
  root: RawOpenMeteoAirQualityPayload,
  requestedLat: number,
  requestedLon: number,
  retrievedAtIso = new Date().toISOString()
): AirQualityDto {
  const lat = asFiniteNumber(root.latitude) ?? requestedLat;
  const lon = asFiniteNumber(root.longitude) ?? requestedLon;
  const elevationMeters = asFiniteNumber(root.elevation);
  const timezone = typeof root.timezone === "string" && root.timezone ? root.timezone : "UTC";

  const cur = root.current ?? {};
  const pm25 = asFiniteNumber(cur.pm2_5);
  const pm10 = asFiniteNumber(cur.pm10);
  const carbonMonoxide = asFiniteNumber(cur.carbon_monoxide);
  const nitrogenDioxide = asFiniteNumber(cur.nitrogen_dioxide);
  const sulphurDioxide = asFiniteNumber(cur.sulphur_dioxide);
  const ozone = asFiniteNumber(cur.ozone);
  const europeanAqi = asInteger(cur.european_aqi);
  const usAqi = asInteger(cur.us_aqi);

  const airQualityCategory = getAqiCategoryDescription(
    usAqi != null ? usAqi : europeanAqi != null ? europeanAqi * 20 : 0
  );

  return {
    latitude: lat,
    longitude: lon,
    elevationMeters,
    timezone,
    current: root.current
      ? {
          time: typeof cur.time === "string" ? cur.time : "",
          pm25,
          pm10,
          carbonMonoxide,
          nitrogenDioxide,
          sulphurDioxide,
          ozone,
          europeanAqi,
          usAqi,
          airQualityCategory,
        }
      : null,
    pollutantUnits: {
      pm25: "µg/m³",
      pm10: "µg/m³",
      carbonMonoxide: "µg/m³",
      nitrogenDioxide: "µg/m³",
      sulphurDioxide: "µg/m³",
      ozone: "µg/m³",
      europeanAqi: "EAQI (1-5)",
      usAqi: "USAQI (0-500)",
    },
    dataSource: "Open-Meteo Air Quality (Copernicus CAMS & Regional Models)",
    attribution: "Air quality data by Open-Meteo.com (Copernicus Atmosphere Monitoring Service)",
    attributionUrl: "https://open-meteo.com/en/docs/air-quality-api",
    dataType: "ATMOSPHERIC_MODEL_ESTIMATE",
    dataClassification: "MODEL_ESTIMATE",
    disclaimer:
      "Atmospheric model estimate derived from Copernicus CAMS and chemical transport simulations. Not a direct ground-monitoring station measurement.",
    retrievedAt: retrievedAtIso,
  };
}

export async function fetchOpenMeteoAirQuality(
  lat: number,
  lon: number,
  overrides: ProviderConfigOverrides = {}
): Promise<AirQualityDto> {
  const baseUrl =
    overrides.openMeteoAqUrl ||
    process.env.OPEN_METEO_AQ_URL?.trim() ||
    DEFAULT_OPEN_METEO_AQ_URL;

  const url = new URL(baseUrl);
  url.searchParams.set("latitude", String(lat));
  url.searchParams.set("longitude", String(lon));
  url.searchParams.set("current", AIR_QUALITY_CURRENT_FIELDS);
  url.searchParams.set("timezone", "auto");

  const payload = await fetchJsonWithRetry<RawOpenMeteoAirQualityPayload>(url.toString(), {
    providerName: "Open-Meteo Air Quality",
    timeoutMs: overrides.timeoutMs ?? 8000,
    maxRetries: 1,
    fetchImpl: overrides.fetchImpl,
  });

  if (!payload || typeof payload !== "object" || !payload.current) {
    throw new Error("Open-Meteo Air Quality response missing current metrics");
  }

  return parseOpenMeteoAirQualityPayload(payload, lat, lon);
}

interface RawRainViewerPayload {
  generated?: number;
  host?: string;
  radar?: {
    past?: Array<{ time?: number; path?: string }>;
    nowcast?: Array<{ time?: number; path?: string }>;
  };
}

export function buildRainViewerDisabledOrErrorResponse(
  status: "DISABLED" | "ERROR",
  retrievedAtIso = new Date().toISOString()
): RadarTimelineDto {
  return {
    status,
    generatedTime: null,
    host: null,
    latestFrameTime: null,
    latestFramePath: null,
    tileUrlTemplate: null,
    pastFrames: [],
    nowcastFrames: [],
    dataSource: "RainViewer Weather Radar",
    attribution: "Radar imagery provided by RainViewer (https://www.rainviewer.com)",
    attributionUrl: "https://www.rainviewer.com/api.html",
    dataType: "RADAR_REFLECTIVITY_IMAGERY",
    dataClassification: "DIRECT_OBSERVATION",
    retrievedAt: retrievedAtIso,
  };
}

export function parseRainViewerPayload(
  root: RawRainViewerPayload,
  retrievedAtIso = new Date().toISOString()
): RadarTimelineDto {
  const generatedTime = asInteger(root.generated) ?? 0;
  const host =
    typeof root.host === "string" && root.host.trim()
      ? root.host.trim().replace(/\/+$/, "")
      : "https://tilecache.rainviewer.com";

  const pastFrames: RadarTimelineDto["pastFrames"] = Array.isArray(root.radar?.past)
    ? root.radar.past
        .filter((f) => typeof f?.time === "number" && typeof f?.path === "string" && f.path.trim())
        .map((f) => ({ time: Math.trunc(f.time!), path: f.path!.trim() }))
    : [];

  const nowcastFrames: RadarTimelineDto["nowcastFrames"] = Array.isArray(root.radar?.nowcast)
    ? root.radar.nowcast
        .filter((f) => typeof f?.time === "number" && typeof f?.path === "string" && f.path.trim())
        .map((f) => ({ time: Math.trunc(f.time!), path: f.path!.trim() }))
    : [];

  const latest = pastFrames.length > 0 ? pastFrames[pastFrames.length - 1] : null;
  const latestFrameTime = latest ? latest.time : null;
  const latestFramePath = latest ? latest.path : null;
  const tileUrlTemplate = latestFramePath
    ? `${host}${latestFramePath.startsWith("/") ? latestFramePath : `/${latestFramePath}`}/256/{z}/{x}/{y}/2/1_1.png`
    : null;

  return {
    status: "ACTIVE",
    generatedTime,
    host,
    latestFrameTime,
    latestFramePath,
    tileUrlTemplate,
    pastFrames,
    nowcastFrames,
    dataSource: "RainViewer Global Weather Radar Network",
    attribution: "Radar imagery provided by RainViewer (https://www.rainviewer.com)",
    attributionUrl: "https://www.rainviewer.com/api.html",
    dataType: "RADAR_REFLECTIVITY_IMAGERY",
    dataClassification: "DIRECT_OBSERVATION",
    retrievedAt: retrievedAtIso,
  };
}

export async function fetchRainViewerRadar(
  overrides: ProviderConfigOverrides = {}
): Promise<RadarTimelineDto> {
  const enabled =
    overrides.rainViewerEnabled ?? process.env.RAIN_VIEWER_ENABLED !== "false";

  if (!enabled) {
    return buildRainViewerDisabledOrErrorResponse("DISABLED");
  }

  const url =
    overrides.rainViewerUrl ||
    process.env.RAIN_VIEWER_URL?.trim() ||
    DEFAULT_RAIN_VIEWER_URL;

  const payload = await fetchJsonWithRetry<RawRainViewerPayload>(url, {
    providerName: "RainViewer",
    timeoutMs: overrides.timeoutMs ?? 7000,
    maxRetries: 1,
    fetchImpl: overrides.fetchImpl,
  });

  if (!payload || typeof payload !== "object" || !payload.radar) {
    throw new Error("RainViewer payload missing radar frames");
  }

  return parseRainViewerPayload(payload);
}

export function buildOpenAqDisabledResponse(
  message = "OpenAQ ground-monitoring integration is disabled because OPENAQ_API_KEY is not configured. To enable direct physical ground-station telemetry, register at https://explore.openaq.org/register and set OPENAQ_API_KEY.",
  retrievedAtIso = new Date().toISOString()
): GroundStationDto {
  return {
    status: "DISABLED_NO_API_KEY",
    message,
    stations: [],
    dataSource: "OpenAQ Ground Monitoring Network",
    attribution: "Ground-monitoring data provided by OpenAQ (https://openaq.org)",
    attributionUrl: "https://docs.openaq.org/",
    dataType: "GROUND_MONITORING_OBSERVATION",
    dataClassification: "DIRECT_OBSERVATION",
    retrievedAt: retrievedAtIso,
  };
}

interface RawOpenAqPayload {
  results?: Array<{
    id?: string | number;
    name?: string;
    provider?: { name?: string };
    coordinates?: { latitude?: number; longitude?: number };
    distance?: number;
    sensors?: Array<{
      parameter?: { name?: string; units?: string };
      latest?: { value?: number; datetime?: string };
    }>;
  }>;
}

export function parseOpenAqPayload(
  root: RawOpenAqPayload,
  retrievedAtIso = new Date().toISOString()
): GroundStationDto {
  const stations: GroundStationDto["stations"] = [];
  const results = Array.isArray(root?.results) ? root.results : [];

  for (const loc of results) {
    const id = loc.id != null ? String(loc.id) : "unknown";
    const stationName = loc.name || `Ground Station ${id}`;
    const provider = loc.provider?.name || "OpenAQ Network";
    const latitude = asFiniteNumber(loc.coordinates?.latitude) ?? 0;
    const longitude = asFiniteNumber(loc.coordinates?.longitude) ?? 0;
    const distanceKm = asFiniteNumber(loc.distance) != null ? loc.distance! / 1000 : null;

    if (Array.isArray(loc.sensors) && loc.sensors.length > 0) {
      for (const sensor of loc.sensors) {
        const value = asFiniteNumber(sensor.latest?.value);
        if (value == null) continue;
        stations.push({
          stationId: id,
          stationName,
          provider,
          latitude,
          longitude,
          distanceKm,
          pollutant: sensor.parameter?.name || "pm25",
          value,
          unit: sensor.parameter?.units || "µg/m³",
          observationTime: sensor.latest?.datetime || retrievedAtIso,
          isGroundObservation: true,
        });
      }
    } else {
      stations.push({
        stationId: id,
        stationName,
        provider,
        latitude,
        longitude,
        distanceKm,
        pollutant: "air_quality_composite",
        value: null,
        unit: "N/A",
        observationTime: retrievedAtIso,
        isGroundObservation: true,
      });
    }
  }

  return {
    status: stations.length > 0 ? "ACTIVE" : "EMPTY",
    message:
      stations.length > 0
        ? `Found ${stations.length} ground-monitoring observations`
        : "No ground monitoring stations found nearby",
    stations,
    dataSource: "OpenAQ Ground Monitoring Network",
    attribution: "Ground-monitoring data provided by OpenAQ (https://openaq.org)",
    attributionUrl: "https://docs.openaq.org/",
    dataType: "GROUND_MONITORING_OBSERVATION",
    dataClassification: "DIRECT_OBSERVATION",
    retrievedAt: retrievedAtIso,
  };
}

export async function fetchOpenAqStations(
  lat: number,
  lon: number,
  radiusKm = 25,
  overrides: ProviderConfigOverrides = {}
): Promise<GroundStationDto> {
  const apiKey =
    overrides.openAqApiKey !== undefined
      ? overrides.openAqApiKey.trim()
      : (process.env.OPENAQ_API_KEY?.trim() ?? "");
  const enabled =
    overrides.openAqEnabled ?? process.env.OPENAQ_ENABLED !== "false";

  if (!apiKey || !enabled) {
    return buildOpenAqDisabledResponse();
  }

  const baseUrl =
    overrides.openAqUrl || process.env.OPENAQ_URL?.trim() || DEFAULT_OPENAQ_URL;
  const radiusMeters = Math.round(Math.min(100_000, Math.max(1_000, radiusKm * 1000)));
  const url = new URL(baseUrl);
  url.searchParams.set("coordinates", `${lat.toFixed(4)},${lon.toFixed(4)}`);
  url.searchParams.set("radius", String(radiusMeters));
  url.searchParams.set("limit", "10");

  const payload = await fetchJsonWithRetry<RawOpenAqPayload>(url.toString(), {
    providerName: "OpenAQ",
    timeoutMs: overrides.timeoutMs ?? 7000,
    maxRetries: 1,
    headers: {
      "X-API-Key": apiKey,
    },
    fetchImpl: overrides.fetchImpl,
  });

  return parseOpenAqPayload(payload);
}

interface RawGeocodingPayload {
  results?: Array<{
    id?: number;
    name?: string;
    latitude?: number;
    longitude?: number;
    elevation?: number;
    feature_code?: string;
    country_code?: string;
    country?: string;
    timezone?: string;
    population?: number;
    admin1?: string;
    admin2?: string;
    admin3?: string;
    admin4?: string;
  }>;
}

export function parseOpenMeteoGeocodingResults(
  payload: RawGeocodingPayload,
  query: string
): BackendLocationSearchResultDto[] {
  if (!payload || !Array.isArray(payload.results)) return [];

  const rawList: BackendLocationSearchResultDto[] = [];
  for (const item of payload.results) {
    const lat = asFiniteNumber(item.latitude);
    const lon = asFiniteNumber(item.longitude);
    if (lat == null || lon == null || !isValidCoordinate(lat, lon)) continue;

    const name = typeof item.name === "string" ? item.name.trim() : "";
    if (!name) continue;

    const id =
      typeof item.id === "number" && item.id > 0
        ? `geo-${item.id}`
        : `geo-${Math.abs(Math.round(lat * 10000))}-${Math.abs(Math.round(lon * 10000))}`;
    const population = asInteger(item.population);
    const featureCode = item.feature_code ?? null;
    const type = determineLocationType(featureCode ?? undefined, population ?? undefined);

    rawList.push({
      id,
      name,
      latitude: lat,
      longitude: lon,
      country: item.country ?? null,
      countryCode: item.country_code ?? null,
      admin1: item.admin1 ?? null,
      admin2: item.admin2 ?? null,
      admin3: item.admin3 ?? null,
      admin4: item.admin4 ?? null,
      type,
      featureCode,
      population,
      elevation: asFiniteNumber(item.elevation),
      timezone: item.timezone ?? null,
      source: "geocoding",
    });
  }

  // Deduplicate matching Java OpenMeteoGeocodingClient.deduplicateAndRank
  const deduplicated: BackendLocationSearchResultDto[] = [];
  for (const candidate of rawList) {
    const isDup = deduplicated.some((existing) => {
      const sameName = existing.name.toLowerCase() === candidate.name.toLowerCase();
      const sameAdmin1 = (existing.admin1 ?? "").toLowerCase() === (candidate.admin1 ?? "").toLowerCase();
      const sameCountry =
        (existing.countryCode ?? "").toLowerCase() === (candidate.countryCode ?? "").toLowerCase();
      const closeCoord =
        Math.abs(existing.latitude - candidate.latitude) < 0.1 &&
        Math.abs(existing.longitude - candidate.longitude) < 0.1;
      return (sameName && sameAdmin1 && sameCountry) || closeCoord;
    });
    if (!isDup) deduplicated.push(candidate);
  }

  const normalizedQuery = query.toLowerCase().trim();
  deduplicated.sort((a, b) => {
    const aExact = a.name.toLowerCase() === normalizedQuery;
    const bExact = b.name.toLowerCase() === normalizedQuery;
    if (aExact !== bExact) return aExact ? -1 : 1;

    const aPrefix = a.name.toLowerCase().startsWith(normalizedQuery);
    const bPrefix = b.name.toLowerCase().startsWith(normalizedQuery);
    if (aPrefix !== bPrefix) return aPrefix ? -1 : 1;

    return (b.population ?? 0) - (a.population ?? 0);
  });

  return deduplicated;
}

function scoreContextMatch(
  loc: BackendLocationSearchResultDto,
  primary: string,
  sub: string,
  country: string
): number {
  let score = 0;
  if (loc.name.toLowerCase() === primary.toLowerCase()) score += 10;
  if (sub) {
    if (loc.admin1?.toLowerCase().includes(sub)) score += 8;
    if (loc.country?.toLowerCase().includes(sub)) score += 6;
  }
  if (country) {
    if (loc.country?.toLowerCase().includes(country)) score += 10;
    if (loc.countryCode?.toLowerCase() === country) score += 10;
  }
  return score;
}

export async function fetchOpenMeteoGeocoding(
  query: string,
  count = 10,
  overrides: ProviderConfigOverrides = {}
): Promise<BackendLocationSearchResponseDto> {
  const trimmed = query.trim();
  const safeCount = Math.min(50, Math.max(1, Math.trunc(count)));
  const baseUrl =
    overrides.openMeteoGeocodingUrl ||
    process.env.OPEN_METEO_GEOCODING_URL?.trim() ||
    DEFAULT_OPEN_METEO_GEOCODING_URL;

  const queryOnce = async (term: string, termCount: number) => {
    const url = new URL(baseUrl);
    url.searchParams.set("name", term);
    url.searchParams.set("count", String(termCount));
    url.searchParams.set("language", "en");
    url.searchParams.set("format", "json");

    const raw = await fetchJsonWithRetry<RawGeocodingPayload>(url.toString(), {
      providerName: "Open-Meteo Geocoding",
      timeoutMs: overrides.timeoutMs ?? 7000,
      maxRetries: 1,
      fetchImpl: overrides.fetchImpl,
    });
    return parseOpenMeteoGeocodingResults(raw, term);
  };

  let results = await queryOnce(trimmed, safeCount);

  if (results.length === 0 && trimmed.includes(",")) {
    const parts = trimmed.split(",").map((p) => p.trim());
    const primaryName = parts[0] ?? "";
    if (primaryName.length >= 2) {
      const fallbackResults = await queryOnce(primaryName, Math.min(50, safeCount * 2));
      if (fallbackResults.length > 0) {
        const subContext = (parts[1] ?? "").toLowerCase();
        const countryContext = (parts[2] ?? "").toLowerCase();
        results = [...fallbackResults]
          .sort((a, b) => {
            const diff =
              scoreContextMatch(b, primaryName, subContext, countryContext) -
              scoreContextMatch(a, primaryName, subContext, countryContext);
            if (diff !== 0) return diff;
            return (b.population ?? 0) - (a.population ?? 0);
          })
          .slice(0, safeCount);
      }
    }
  }

  return {
    query: trimmed,
    totalCount: results.length,
    results,
    attribution: "Open-Meteo Geocoding API (GeoNames / Natural Earth)",
    attributionUrl: "https://open-meteo.com/en/docs/geocoding-api",
    retrievedAt: new Date().toISOString(),
    cached: false,
  };
}

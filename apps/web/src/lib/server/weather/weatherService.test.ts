import { afterEach, describe, expect, it, vi } from "vitest";
import {
  clearAllWeatherCaches,
  getAirQualityPoint,
  getGroundStations,
  getLocationContext,
  getRadarTimeline,
  getWeatherPoint,
  InvalidCoordinateError,
  searchLocations,
  TelemetryUnavailableError,
  validateAndParseCoordinates,
} from "./weatherService";
import {
  getAqiCategoryDescription,
  getWmoConditionDescription,
} from "./weatherProviders";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

const SAMPLE_WEATHER_PAYLOAD = {
  latitude: 28.625,
  longitude: 77.25,
  elevation: 216,
  timezone: "Asia/Kolkata",
  timezone_abbreviation: "IST",
  current: {
    time: "2026-12-07T15:30",
    temperature_2m: 23.4,
    apparent_temperature: 22.8,
    relative_humidity_2m: 44,
    precipitation: 0,
    cloud_cover: 15,
    weather_code: 2,
    wind_speed_10m: 9.7,
    wind_direction_10m: 310,
    is_day: 1,
  },
  hourly: {
    time: Array.from({ length: 30 }, (_, i) => `2026-12-07T${String(i % 24).padStart(2, "0")}:00`),
    temperature_2m: Array.from({ length: 30 }, (_, i) => 18 + (i % 10)),
    precipitation_probability: Array.from({ length: 30 }, () => 5),
    weather_code: Array.from({ length: 30 }, () => 1),
  },
  daily: {
    time: ["2026-12-07", "2026-12-08", "2026-12-09", "2026-12-10", "2026-12-11", "2026-12-12", "2026-12-13"],
    temperature_2m_max: [25.1, 24.5, 24.0, 23.8, 24.2, 25.0, 25.4],
    temperature_2m_min: [11.2, 10.8, 10.5, 11.0, 11.4, 11.8, 12.1],
    precipitation_probability_max: [0, 5, 10, 0, 0, 5, 0],
    precipitation_sum: [0, 0, 0.2, 0, 0, 0, 0],
    weather_code: [2, 1, 61, 0, 1, 2, 0],
    sunrise: ["2026-12-07T06:22", "2026-12-08T06:27", "2026-12-09T06:31", "2026-12-10T06:24", "2026-12-11T06:29", "2026-12-12T06:25", "2026-12-13T06:30"],
    sunset: ["2026-12-07T17:45", "2026-12-08T17:40", "2026-12-09T17:52", "2026-12-10T17:47", "2026-12-11T17:53", "2026-12-12T17:58", "2026-12-13T18:02"],
  },
};

const SAMPLE_AQ_PAYLOAD = {
  latitude: 28.6,
  longitude: 77.2,
  elevation: 216,
  timezone: "Asia/Kolkata",
  current: {
    time: "2026-12-07T15:00",
    pm2_5: 62.5,
    pm10: 112.0,
    carbon_monoxide: 920.0,
    nitrogen_dioxide: 48.2,
    sulphur_dioxide: 14.1,
    ozone: 38.4,
    european_aqi: 4,
    us_aqi: 155,
  },
};

const SAMPLE_RAINVIEWER_PAYLOAD = {
  generated: 1796637600,
  host: "https://tilecache.rainviewer.com",
  radar: {
    past: [
      { time: 1796637000, path: "/v2/radar/1796637000" },
      { time: 1796637600, path: "/v2/radar/1796637600" },
    ],
    nowcast: [{ time: 1796638200, path: "/v2/radar/nowcast_1" }],
  },
};

const SAMPLE_GEOCODING_PAYLOAD = {
  results: [
    {
      id: 1261481,
      name: "New Delhi",
      latitude: 28.63576,
      longitude: 77.22445,
      elevation: 216,
      feature_code: "PPLC",
      country_code: "IN",
      country: "India",
      timezone: "Asia/Kolkata",
      population: 10927986,
      admin1: "Delhi",
    },
  ],
};

describe("server weather service", () => {
  afterEach(() => {
    clearAllWeatherCaches();
    vi.unstubAllEnvs();
  });

  it("validates latitude and longitude bounds strictly", () => {
    expect(validateAndParseCoordinates("28.6139", "77.209")).toEqual({
      lat: 28.6139,
      lon: 77.209,
    });
    expect(() => validateAndParseCoordinates(null, "77")).toThrow(InvalidCoordinateError);
    expect(() => validateAndParseCoordinates("91", "0")).toThrow(InvalidCoordinateError);
    expect(() => validateAndParseCoordinates("0", "181")).toThrow(InvalidCoordinateError);
    expect(() => validateAndParseCoordinates("abc", "10")).toThrow(InvalidCoordinateError);
  });

  it("parses current weather, 24h hourly cap, 7d daily forecast, and WMO descriptions", async () => {
    expect(getWmoConditionDescription(0)).toBe("Clear sky");
    expect(getWmoConditionDescription(61)).toBe("Slight rain");
    expect(getWmoConditionDescription(96)).toBe("Thunderstorm with hail");

    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(SAMPLE_WEATHER_PAYLOAD));
    const res = await getWeatherPoint(28.6139, 77.209, { fetchImpl: fetchMock, nowMs: 1_000_000 });

    expect(res.timezone).toBe("Asia/Kolkata");
    expect(res.timezoneAbbreviation).toBe("IST");
    expect(res.current?.temperatureC).toBe(23.4);
    expect(res.current?.condition).toBe("Partly cloudy");
    expect(res.current?.isDay).toBe(1);
    expect(res.hourlyForecast).toHaveLength(24);
    expect(res.dailyForecast).toHaveLength(7);
    expect(res.dailyForecast[2]?.condition).toBe("Slight rain");
    expect(res.dailyForecast[0]?.sunrise).toBe("2026-12-07T06:22");
    expect(res.dailyForecast[0]?.sunset).toBe("2026-12-07T17:45");
    expect(res.dailyForecast[6]?.sunrise).toBe("2026-12-13T06:30");
    expect(res.attribution).toBe("Weather data by Open-Meteo.com");
    expect(res.dataClassification).toBe("MODEL_ESTIMATE");
    expect(res.freshness).toBe("LIVE");
    expect(res.cached).toBe(false);
  });

  it("preserves both European AQI and US AQI plus exact AQI category mapping", async () => {
    expect(getAqiCategoryDescription(25)).toBe("Good");
    expect(getAqiCategoryDescription(75)).toBe("Moderate");
    expect(getAqiCategoryDescription(125)).toBe("Unhealthy for Sensitive Groups");
    expect(getAqiCategoryDescription(155)).toBe("Unhealthy");
    expect(getAqiCategoryDescription(240)).toBe("Very Unhealthy");
    expect(getAqiCategoryDescription(350)).toBe("Hazardous");

    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(SAMPLE_AQ_PAYLOAD));
    const aq = await getAirQualityPoint(28.6139, 77.209, { fetchImpl: fetchMock, nowMs: 1_000_000 });

    expect(aq.current?.europeanAqi).toBe(4);
    expect(aq.current?.usAqi).toBe(155);
    expect(aq.current?.airQualityCategory).toBe("Unhealthy");
    expect(aq.pollutantUnits.europeanAqi).toBe("EAQI (1-5)");
    expect(aq.pollutantUnits.usAqi).toBe("USAQI (0-500)");
    expect(aq.disclaimer).toContain("Copernicus CAMS");
  });

  it("parses RainViewer timeline and builds the Cesium XYZ tile template", async () => {
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(SAMPLE_RAINVIEWER_PAYLOAD));
    const radar = await getRadarTimeline({ fetchImpl: fetchMock, nowMs: 1_000_000 });

    expect(radar.status).toBe("ACTIVE");
    expect(radar.latestFrameTime).toBe(1796637600);
    expect(radar.latestFramePath).toBe("/v2/radar/1796637600");
    expect(radar.tileUrlTemplate).toBe(
      "https://tilecache.rainviewer.com/v2/radar/1796637600/256/{z}/{x}/{y}/2/1_1.png"
    );
    expect(radar.pastFrames).toHaveLength(2);
    expect(radar.nowcastFrames).toHaveLength(1);
  });

  it("keeps OpenAQ disabled without calling OpenAQ when OPENAQ_API_KEY is unset and never leaks keys", async () => {
    const fetchMock = vi.fn();
    const disabled = await getGroundStations(28.6139, 77.209, 25, {
      fetchImpl: fetchMock,
      openAqApiKey: "",
    });
    expect(disabled.status).toBe("DISABLED_NO_API_KEY");
    expect(disabled.stations).toEqual([]);
    expect(fetchMock).not.toHaveBeenCalled();

    const secret = "openaq_secret_should_never_leak";
    const failingFetch = vi.fn().mockResolvedValue(jsonResponse({ error: "unauthorized" }, 401));
    const errored = await getGroundStations(28.6139, 77.209, 25, {
      fetchImpl: failingFetch,
      openAqApiKey: secret,
    });
    expect(errored.status).toBe("ERROR");
    expect(JSON.stringify(errored)).not.toContain(secret);
    // Auth 401 error must NOT retry
    expect(failingFetch).toHaveBeenCalledTimes(1);
  });

  it("never retries 429 quota/rate-limit errors and serves stale cached data with preserved timestamp instead of LIVE", async () => {
    const t0 = Date.UTC(2026, 11, 7, 10, 0, 0);
    const liveFetch = vi.fn().mockResolvedValue(jsonResponse(SAMPLE_WEATHER_PAYLOAD));
    const initial = await getWeatherPoint(28.6139, 77.209, { fetchImpl: liveFetch, nowMs: t0 });
    expect(initial.freshness).toBe("LIVE");
    expect(initial.cached).toBe(false);
    const originalRetrievedAt = initial.retrievedAt;

    // 3 minutes later -> fresh cached hit preserves original retrievedAt
    const cached = await getWeatherPoint(28.6139, 77.209, {
      fetchImpl: liveFetch,
      nowMs: t0 + 3 * 60 * 1000,
    });
    expect(liveFetch).toHaveBeenCalledTimes(1);
    expect(cached.cached).toBe(true);
    expect(cached.stale).toBe(false);
    expect(cached.freshness).toBe("CACHED");
    expect(cached.retrievedAt).toBe(originalRetrievedAt);

    // 25 minutes later -> forecast + current expired, upstream returns 429 quota error (must not retry)
    const quotaFetch = vi.fn().mockResolvedValue(jsonResponse({ error: "rate limited" }, 429));
    const stale = await getWeatherPoint(28.6139, 77.209, {
      fetchImpl: quotaFetch,
      nowMs: t0 + 25 * 60 * 1000,
    });
    expect(quotaFetch).toHaveBeenCalledTimes(1);
    expect(stale.cached).toBe(true);
    expect(stale.stale).toBe(true);
    expect(stale.freshness).toBe("STALE");
    expect(stale.retrievedAt).toBe(originalRetrievedAt);
  });

  it("isolates failing providers so an air-quality error does not block weather, and fails cleanly if both fail", async () => {
    const partialFetch = vi.fn(async (input: string | URL) => {
      const url = String(input);
      if (url.includes("/v1/forecast")) return jsonResponse(SAMPLE_WEATHER_PAYLOAD);
      if (url.includes("/v1/air-quality")) return jsonResponse({ error: "down" }, 500);
      if (url.includes("weather-maps.json")) return jsonResponse(SAMPLE_RAINVIEWER_PAYLOAD);
      return jsonResponse({}, 404);
    });

    const ctx = await getLocationContext(28.6139, 77.209, { fetchImpl: partialFetch, nowMs: 1_000_000 });
    expect(ctx.weather?.current?.temperatureC).toBe(23.4);
    expect(ctx.airQuality).toBeNull();
    expect(ctx.radar?.status).toBe("ACTIVE");
    expect(ctx.groundStations?.status).toBe("DISABLED_NO_API_KEY");

    clearAllWeatherCaches();
    const allFailFetch = vi.fn().mockRejectedValue(new Error("connect ECONNREFUSED"));
    await expect(
      getLocationContext(28.6139, 77.209, { fetchImpl: allFailFetch, timeoutMs: 200 })
    ).rejects.toThrow(TelemetryUnavailableError);
  });

  it("caches geocoding results for 24 hours on the server", async () => {
    const t0 = Date.UTC(2026, 11, 7, 10, 0, 0);
    const geoFetch = vi.fn().mockResolvedValue(jsonResponse(SAMPLE_GEOCODING_PAYLOAD));

    const first = await searchLocations("New Delhi", 10, { fetchImpl: geoFetch, nowMs: t0 });
    expect(first.totalCount).toBe(1);
    expect(first.results[0]?.name).toBe("New Delhi");
    expect(first.cached).toBe(false);

    // 12 hours later -> 24h cache hit
    const second = await searchLocations("New Delhi", 10, {
      fetchImpl: geoFetch,
      nowMs: t0 + 12 * 60 * 60 * 1000,
    });
    expect(geoFetch).toHaveBeenCalledTimes(1);
    expect(second.cached).toBe(true);
    expect(second.retrievedAt).toBe(first.retrievedAt);
  });
});

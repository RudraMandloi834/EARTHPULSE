import { afterEach, describe, expect, it, vi } from "vitest";
import { NextRequest } from "next/server";
import { GET as getWeatherContextRoute } from "./context/route";
import { GET as getWeatherPointRoute } from "./point/route";
import { GET as getAirQualityRoute } from "./air-quality/route";
import { GET as getRadarTimelineRoute } from "./radar-timeline/route";
import { GET as getGroundStationsRoute } from "./ground-stations/route";
import { GET as getGeocodeRoute } from "./geocode/route";
import { GET as getLocationSearchRoute } from "../locations/search/route";
import { clearAllWeatherCaches } from "@/lib/server/weather/weatherService";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

describe("Next.js same-origin weather & geocoding API routes", () => {
  afterEach(() => {
    clearAllWeatherCaches();
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
  });

  it("returns 400 on invalid coordinates or invalid search query", async () => {
    const badCoordReq = new NextRequest("http://localhost:3000/api/v1/weather/context?lat=99&lon=10");
    const badCoordRes = await getWeatherContextRoute(badCoordReq);
    expect(badCoordRes.status).toBe(400);

    const badPointRes = await getWeatherPointRoute(
      new NextRequest("http://localhost:3000/api/v1/weather/point?lat=foo&lon=10")
    );
    expect(badPointRes.status).toBe(400);

    const badQueryRes = await getGeocodeRoute(
      new NextRequest("http://localhost:3000/api/v1/weather/geocode?q=a")
    );
    expect(badQueryRes.status).toBe(400);
  });

  it("serves compatible weather context, point, air quality, radar, ground stations, and location search payloads", async () => {
    vi.stubEnv("OPENAQ_API_KEY", "");
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: string | URL) => {
        const url = String(input);
        if (url.includes("/v1/forecast")) {
          return jsonResponse({
            latitude: 51.5,
            longitude: -0.12,
            elevation: 25,
            timezone: "Europe/London",
            timezone_abbreviation: "GMT",
            current: {
              time: "2026-12-07T10:00",
              temperature_2m: 8.2,
              apparent_temperature: 5.5,
              relative_humidity_2m: 82,
              precipitation: 0.4,
              cloud_cover: 75,
              weather_code: 61,
              wind_speed_10m: 18.0,
              wind_direction_10m: 240,
              is_day: 1,
            },
            hourly: {
              time: ["2026-12-07T10:00"],
              temperature_2m: [8.2],
              precipitation_probability: [65],
              weather_code: [61],
            },
            daily: {
              time: ["2026-12-07"],
              temperature_2m_max: [10.0],
              temperature_2m_min: [4.2],
              precipitation_probability_max: [70],
              precipitation_sum: [2.4],
              weather_code: [61],
            },
          });
        }
        if (url.includes("/v1/air-quality")) {
          return jsonResponse({
            latitude: 51.5,
            longitude: -0.1,
            timezone: "Europe/London",
            current: {
              time: "2026-12-07T10:00",
              pm2_5: 9.2,
              pm10: 14.0,
              carbon_monoxide: 240,
              nitrogen_dioxide: 21,
              sulphur_dioxide: 3.1,
              ozone: 42,
              european_aqi: 2,
              us_aqi: 38,
            },
          });
        }
        if (url.includes("weather-maps.json")) {
          return jsonResponse({
            generated: 1796637600,
            host: "https://tilecache.rainviewer.com",
            radar: {
              past: [{ time: 1796637600, path: "/v2/radar/1796637600" }],
              nowcast: [],
            },
          });
        }
        if (url.includes("geocoding-api.open-meteo.com")) {
          return jsonResponse({
            results: [
              {
                id: 2643743,
                name: "London",
                latitude: 51.50853,
                longitude: -0.12574,
                country_code: "GB",
                country: "United Kingdom",
                feature_code: "PPLC",
                population: 8961989,
                admin1: "England",
              },
            ],
          });
        }
        return jsonResponse({}, 404);
      })
    );

    const ctxRes = await getWeatherContextRoute(
      new NextRequest("http://localhost:3000/api/v1/weather/context?lat=51.5074&lon=-0.1278")
    );
    expect(ctxRes.status).toBe(200);
    expect(ctxRes.headers.get("X-EarthPulse-Weather-Source")).toBe("vercel-same-origin");
    const ctxJson = await ctxRes.json();
    expect(ctxJson.weather.current.condition).toBe("Slight rain");
    expect(ctxJson.airQuality.current.usAqi).toBe(38);
    expect(ctxJson.radar.status).toBe("ACTIVE");
    expect(ctxJson.groundStations.status).toBe("DISABLED_NO_API_KEY");

    const pointRes = await getWeatherPointRoute(
      new NextRequest("http://localhost:3000/api/v1/weather/point?lat=51.5074&lon=-0.1278")
    );
    expect(pointRes.status).toBe(200);
    const pointJson = await pointRes.json();
    expect(pointJson.cached).toBe(true);
    expect(pointJson.freshness).toBe("CACHED");

    const aqRes = await getAirQualityRoute(
      new NextRequest("http://localhost:3000/api/v1/weather/air-quality?lat=51.5074&lon=-0.1278")
    );
    expect(aqRes.status).toBe(200);

    const radarRes = await getRadarTimelineRoute();
    expect(radarRes.status).toBe(200);

    const gsRes = await getGroundStationsRoute(
      new NextRequest("http://localhost:3000/api/v1/weather/ground-stations?lat=51.5074&lon=-0.1278")
    );
    expect(gsRes.status).toBe(200);
    expect((await gsRes.json()).status).toBe("DISABLED_NO_API_KEY");

    const locRes = await getLocationSearchRoute(
      new NextRequest("http://localhost:3000/api/v1/locations/search?q=London&count=5")
    );
    expect(locRes.status).toBe(200);
    const locJson = await locRes.json();
    expect(locJson.results[0].name).toBe("London");
  });
});

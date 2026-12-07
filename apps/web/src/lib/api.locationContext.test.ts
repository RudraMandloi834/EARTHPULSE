import { afterEach, describe, expect, it, vi } from "vitest";
import {
  fetchAirQualityPoint,
  fetchLocationContext,
  fetchRadarTimeline,
  fetchWeatherPoint,
  searchLocationsApi,
} from "./api";
import { searchRemoteGeocoding } from "@/features/search/geocodingService";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

describe("Same-origin weather and location client (Render-free)", () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it("requests weather context via same-origin /api/v1/weather/context without calling localhost:8080 or Render", async () => {
    const payload = {
      latitude: 28.6139,
      longitude: 77.209,
      weather: { current: { temperatureC: 24.5 } },
      airQuality: { current: { usAqi: 118 } },
      groundStations: null,
      radar: null,
      retrievedAt: "2026-12-07T10:00:00Z",
    };
    const fetchMock = vi.fn().mockResolvedValue(jsonResponse(payload));
    vi.stubGlobal("fetch", fetchMock);

    const result = await fetchLocationContext(28.6139, 77.209);

    expect(result).toEqual(payload);
    expect(fetchMock).toHaveBeenCalledTimes(1);
    const requestedUrl = String(fetchMock.mock.calls[0][0]);
    expect(requestedUrl).toBe("/api/v1/weather/context?lat=28.6139&lon=77.209");
    expect(requestedUrl).not.toContain("localhost:8080");
    expect(requestedUrl).not.toContain("onrender.com");
  });

  it("uses same-origin routes for point, air-quality, radar-timeline, and location search", async () => {
    const fetchMock = vi.fn().mockImplementation(() =>
      Promise.resolve(
        jsonResponse({
          query: "Tokyo",
          totalCount: 1,
          results: [
            {
              id: "geo-1850147",
              name: "Tokyo",
              latitude: 35.6895,
              longitude: 139.69171,
              country: "Japan",
              countryCode: "JP",
              admin1: "Tokyo",
              admin2: null,
              admin3: null,
              admin4: null,
              type: "city",
              featureCode: "PPLC",
              population: 9733276,
              elevation: 44,
              timezone: "Asia/Tokyo",
              source: "geocoding",
            },
          ],
          attribution: "Open-Meteo Geocoding API (GeoNames / Natural Earth)",
          attributionUrl: "https://open-meteo.com/en/docs/geocoding-api",
          retrievedAt: "2026-12-07T10:00:00Z",
          cached: false,
        })
      )
    );
    vi.stubGlobal("fetch", fetchMock);

    await fetchWeatherPoint(35.6895, 139.6917);
    await fetchAirQualityPoint(35.6895, 139.6917);
    await fetchRadarTimeline();
    await searchLocationsApi("Tokyo", 5);
    const geoResults = await searchRemoteGeocoding("Tokyo", undefined, 5);

    const calledUrls = fetchMock.mock.calls.map((c) => String(c[0]));
    expect(calledUrls).toEqual([
      "/api/v1/weather/point?lat=35.6895&lon=139.6917",
      "/api/v1/weather/air-quality?lat=35.6895&lon=139.6917",
      "/api/v1/weather/radar-timeline",
      "/api/v1/locations/search?q=Tokyo&count=5",
      "/api/v1/locations/search?q=Tokyo&count=5",
    ]);
    expect(calledUrls.every((u) => u.startsWith("/api/v1/"))).toBe(true);
    expect(geoResults[0]?.name).toBe("Tokyo");
    expect(geoResults[0]?.countryCode).toBe("JP");
  });

  it("surfaces a truthful diagnostic instead of silently returning null on HTTP failure", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(jsonResponse({ status: "UPSTREAM_UNAVAILABLE" }, 503))
    );

    await expect(fetchLocationContext(28.6139, 77.209)).rejects.toThrow(
      /HTTP 503[\s\S]*no synthetic fallback/i
    );
  });

  it("rejects an empty payload rather than rendering a blank weather card", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockResolvedValue(jsonResponse({ weather: null, airQuality: null }))
    );

    await expect(fetchLocationContext(0, 0)).rejects.toThrow(/empty payload/i);
  });

  it("explains when the same-origin telemetry route cannot be reached without mentioning Render", async () => {
    vi.stubGlobal("fetch", vi.fn().mockRejectedValue(new TypeError("fetch failed")));

    await expect(fetchLocationContext(28.6139, 77.209)).rejects.toThrow(
      /Unable to reach the same-origin atmospheric telemetry API/i
    );
  });

  it("stays silent for an aborted request so stale loads do not flash an error", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn().mockRejectedValue(new DOMException("The operation was aborted.", "AbortError"))
    );

    await expect(fetchLocationContext(28.6139, 77.209)).resolves.toBeNull();
  });
});

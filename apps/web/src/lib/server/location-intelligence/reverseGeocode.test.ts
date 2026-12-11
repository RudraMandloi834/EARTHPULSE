import { afterEach, describe, expect, it, vi } from "vitest";
import {
  clearReverseGeocodeCache,
  formatReverseGeocodeCacheKey,
  reverseGeocode,
} from "./reverseGeocode";
import { REVERSE_GEOCODE_CACHE_TTL_MS } from "./reverseGeocode";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

const NOMINATIM_DELHI = {
  lat: "28.6139094",
  lon: "77.2090007",
  display_name:
    "Kartavya Path, Raisina Hill, New Delhi, Delhi, 110001, India",
  name: "Kartavya Path",
  type: "secondary",
  address: {
    road: "Kartavya Path",
    suburb: "Raisina Hill",
    city: "New Delhi",
    state_district: "New Delhi",
    state: "Delhi",
    postcode: "110001",
    country: "India",
    country_code: "in",
  },
  extratags: { timezone: "Asia/Kolkata" },
};

function fetchByUrl(handlers: {
  nominatim?: () => Response | Promise<Response>;
  bigDataCloud?: () => Response | Promise<Response>;
}) {
  return vi.fn(async (input: string | URL) => {
    const url = String(input);
    if (url.includes("nominatim.openstreetmap.org")) {
      if (!handlers.nominatim) throw new Error("Nominatim unavailable");
      return handlers.nominatim();
    }
    if (url.includes("bigdatacloud.net")) {
      if (!handlers.bigDataCloud) throw new Error("BigDataCloud unavailable");
      return handlers.bigDataCloud();
    }
    throw new Error(`Unexpected URL: ${url}`);
  });
}

const BASE_OPTIONS = {
  minIntervalMs: 0,
  oceanProbe: true,
};

describe("reverse geocoding", () => {
  afterEach(() => {
    clearReverseGeocodeCache();
    vi.restoreAllMocks();
  });

  it("resolves the most specific verified place while preserving clicked coordinates", async () => {
    const fetchImpl = fetchByUrl({ nominatim: () => jsonResponse(NOMINATIM_DELHI) });
    const result = await reverseGeocode(28.6139, 77.209, {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: 1_800_000_000_000,
    });

    expect(result.status).toBe("OK");
    expect(result.locality).toBe("Kartavya Path");
    expect(result.localityKind).toBe("STREET");
    expect(result.district).toBe("New Delhi");
    expect(result.state).toBe("Delhi");
    expect(result.country).toBe("India");
    expect(result.countryCode).toBe("IN");
    expect(result.flag).toBe("🇮🇳");
    expect(result.timezone).toBe("Asia/Kolkata");
    expect(result.latitude).toBe(28.6139);
    expect(result.longitude).toBe(77.209);
    expect(result.provider).toContain("Nominatim");
    expect(result.warnings).toEqual([]);
  });

  it("returns COUNTRY_ONLY instead of inventing a locality", async () => {
    const fetchImpl = fetchByUrl({
      nominatim: () =>
        jsonResponse({
          lat: "46.8",
          lon: "103.8",
          display_name: "Mongolia",
          address: { country: "Mongolia", country_code: "mn" },
        }),
    });
    const result = await reverseGeocode(46.8, 103.8, {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: 1_800_000_000_000,
    });

    expect(result.status).toBe("COUNTRY_ONLY");
    expect(result.locality).toBeNull();
    expect(result.countryCode).toBe("MN");
    expect(result.warnings.join(" ")).toMatch(/country-level/i);
  });

  it("classifies open water without assigning a country or currency", async () => {
    const fetchImpl = fetchByUrl({
      nominatim: () => jsonResponse({ error: "Unable to geocode" }),
      bigDataCloud: () =>
        jsonResponse({
          latitude: 0,
          longitude: -140,
          countryCode: "",
          countryName: "",
          locality: "Polynesian Triangle",
          localityInfo: {
            informative: [
              {
                name: "Pacific Ocean",
                description: "ocean between Asia, Australia and the Americas",
                order: 1,
              },
            ],
          },
        }),
    });
    const result = await reverseGeocode(0, -140, {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: 1_800_000_000_000,
    });

    expect(result.status).toBe("OCEAN");
    expect(result.ocean).toBe("Pacific Ocean");
    expect(result.countryCode).toBeNull();
    expect(result.latitude).toBe(0);
    expect(result.longitude).toBe(-140);
  });

  it("does not attach a country or currency to a named sea feature", async () => {
    const fetchImpl = fetchByUrl({
      nominatim: () =>
        jsonResponse({
          lat: "15.0",
          lon: "65.0",
          display_name: "Arabian Sea",
          type: "sea",
          name: "Arabian Sea",
          address: { sea: "Arabian Sea", country: "India", country_code: "in" },
        }),
    });
    const result = await reverseGeocode(15, 65, {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: 1_800_000_000_000,
    });

    expect(result.status).toBe("OCEAN");
    expect(result.ocean).toBe("Arabian Sea");
    expect(result.country).toBeNull();
    expect(result.countryCode).toBeNull();
    expect(result.flag).toBeNull();
  });

  it("returns UNAVAILABLE when no provider can verify the point", async () => {
    const fetchImpl = fetchByUrl({
      nominatim: () => jsonResponse({ error: "Unable to geocode" }),
      bigDataCloud: () => jsonResponse({}),
    });
    const result = await reverseGeocode(12.34, 56.78, {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: 1_800_000_000_000,
    });

    expect(result.status).toBe("UNAVAILABLE");
    expect(result.provider).toMatch(/no verified/i);
    expect(result.latitude).toBe(12.34);
    expect(result.longitude).toBe(56.78);
    expect(result.warnings.length).toBeGreaterThan(0);
  });

  it("falls back to verified locality data when Nominatim is unreachable", async () => {
    const fetchImpl = fetchByUrl({
      bigDataCloud: () =>
        jsonResponse({
          latitude: 28.6139,
          longitude: 77.209,
          countryName: "India",
          countryCode: "IN",
          city: "New Delhi",
          principalSubdivision: "Delhi",
        }),
    });
    const result = await reverseGeocode(28.6139, 77.209, {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: 1_800_000_000_000,
    });

    expect(result.status).toBe("OK");
    expect(result.provider).toContain("BigDataCloud");
    expect(result.countryCode).toBe("IN");
    expect(result.locality).toBe("New Delhi");
    expect(result.warnings.join(" ")).toMatch(/street-level/i);
  });

  it("caches verified results by geographic precision and reuses them without a provider call", async () => {
    const nowMs = 1_800_000_000_000;
    const firstFetch = fetchByUrl({ nominatim: () => jsonResponse(NOMINATIM_DELHI) });
    const first = await reverseGeocode(28.61391, 77.20901, {
      ...BASE_OPTIONS,
      fetchImpl: firstFetch,
      nowMs,
    });
    expect(first.cached).toBe(false);

    const secondFetch = vi.fn(async () => {
      throw new Error("must not be called");
    });
    const second = await reverseGeocode(28.61394, 77.20897, {
      ...BASE_OPTIONS,
      fetchImpl: secondFetch,
      nowMs: nowMs + 60_000,
    });

    expect(secondFetch).not.toHaveBeenCalled();
    expect(second.cached).toBe(true);
    expect(second.stale).toBe(false);
    expect(second.locality).toBe(first.locality);
  });

  it("deduplicates concurrent requests for the same rounded coordinates", async () => {
    const deferred: { resolve: ((response: Response) => void) | null } = {
      resolve: null,
    };
    const fetchImpl = vi.fn(
      () =>
        new Promise<Response>((resolve) => {
          deferred.resolve = resolve;
        })
    );

    const firstPromise = reverseGeocode(28.6139, 77.209, {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: 1_800_000_000_000,
    });
    const secondPromise = reverseGeocode(28.61392, 77.20898, {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: 1_800_000_000_000,
    });

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    if (!deferred.resolve) throw new Error("fetch resolver was not created");
    deferred.resolve(jsonResponse(NOMINATIM_DELHI));

    const [first, second] = await Promise.all([firstPromise, secondPromise]);
    expect(first.status).toBe("OK");
    expect(second).toEqual(first);
  });

  it("serves the last verified result as STALE after a failed refresh", async () => {
    const nowMs = 1_800_000_000_000;
    await reverseGeocode(28.6139, 77.209, {
      ...BASE_OPTIONS,
      fetchImpl: fetchByUrl({ nominatim: () => jsonResponse(NOMINATIM_DELHI) }),
      nowMs,
    });

    const failingFetch = fetchByUrl({});
    const stale = await reverseGeocode(28.6139, 77.209, {
      ...BASE_OPTIONS,
      fetchImpl: failingFetch,
      nowMs: nowMs + REVERSE_GEOCODE_CACHE_TTL_MS + 60_000,
    });

    expect(stale.status).toBe("OK");
    expect(stale.cached).toBe(true);
    expect(stale.stale).toBe(true);
    expect(stale.warnings.join(" ")).toMatch(/last verified/i);
  });

  it("warns when the resolved feature is far from the clicked point but keeps the click", async () => {
    const fetchImpl = fetchByUrl({
      nominatim: () =>
        jsonResponse({
          lat: "1",
          lon: "1",
          display_name: "Remote Village, Exampleland",
          address: {
            village: "Remote Village",
            country: "Exampleland",
            country_code: "EX",
          },
        }),
    });
    const result = await reverseGeocode(0, 0, {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: 1_800_000_000_000,
    });

    expect(result.latitude).toBe(0);
    expect(result.longitude).toBe(0);
    expect(result.providerLatitude).toBe(1);
    expect(result.warnings.join(" ")).toMatch(/km from the clicked point/i);
  });

  it("rejects invalid coordinates", async () => {
    await expect(
      reverseGeocode(91, 0, { ...BASE_OPTIONS, fetchImpl: fetchByUrl({}) })
    ).rejects.toThrow();
  });

  it("rounds cache keys to approximately 110 m", () => {
    expect(formatReverseGeocodeCacheKey(28.61391, 77.20901)).toBe(
      formatReverseGeocodeCacheKey(28.61394, 77.20897)
    );
    expect(formatReverseGeocodeCacheKey(28.6139, 77.209)).not.toBe(
      formatReverseGeocodeCacheKey(28.62, 77.209)
    );
  });
});

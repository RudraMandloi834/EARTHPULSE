import { afterEach, describe, expect, it, vi } from "vitest";
import {
  clearLocationIntelligenceCaches,
  getLocationIntelligence,
} from "./locationIntelligenceService";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

const NOW_MS = 1_800_000_000_000;

function buildFetch(options?: { unresolved?: boolean }) {
  return vi.fn(async (input: string | URL) => {
    const url = String(input);
    if (url.includes("nominatim.openstreetmap.org")) {
      if (options?.unresolved) {
        return jsonResponse({ error: "Unable to geocode" });
      }
      return jsonResponse({
        lat: "28.6139",
        lon: "77.209",
        display_name: "New Delhi, Delhi, India",
        address: {
          city: "New Delhi",
          state: "Delhi",
          country: "India",
          country_code: "in",
        },
      });
    }
    if (url.includes("bigdatacloud.net")) {
      return jsonResponse({
        countryName: "",
        countryCode: "",
        localityInfo: {
          informative: [{ name: "Indian Ocean", description: "ocean" }],
        },
      });
    }
    if (url.includes("open.er-api.com")) {
      return jsonResponse({
        result: "success",
        base_code: "INR",
        time_last_update_unix: NOW_MS / 1000 - 3600,
        time_next_update_unix: NOW_MS / 1000 + 3600 * 23,
        rates: { INR: 1, USD: 0.01 },
      });
    }
    throw new Error(`Unexpected URL: ${url}`);
  });
}

describe("combined location intelligence", () => {
  afterEach(() => {
    clearLocationIntelligenceCaches();
    vi.restoreAllMocks();
  });

  it("composes reverse geocode, country currency, and an INR rate", async () => {
    const result = await getLocationIntelligence(28.6139, 77.209, {
      fetchImpl: buildFetch(),
      minIntervalMs: 0,
      nowMs: NOW_MS,
    });

    expect(result.latitude).toBe(28.6139);
    expect(result.location?.countryCode).toBe("IN");
    expect(result.countryCurrency?.primaryCurrency?.code).toBe("INR");
    expect(result.rate?.inrPerUnit).toBe(1);
    expect(result.rate?.status).toBe("LIVE");
    expect(result.warnings).toEqual([]);
  });

  it("never assigns a currency to an ocean point", async () => {
    const result = await getLocationIntelligence(0, -140, {
      fetchImpl: buildFetch({ unresolved: true }),
      minIntervalMs: 0,
      nowMs: NOW_MS,
    });

    expect(result.location?.status).toBe("OCEAN");
    expect(result.countryCurrency).toBeNull();
    expect(result.rate).toBeNull();
  });

  it("retains the exact clicked coordinates through the composition", async () => {
    const result = await getLocationIntelligence(-33.86882, 151.20929, {
      fetchImpl: buildFetch(),
      minIntervalMs: 0,
      nowMs: NOW_MS,
    });

    expect(result.latitude).toBe(-33.86882);
    expect(result.longitude).toBe(151.20929);
    expect(result.location?.latitude).toBe(-33.86882);
    expect(result.location?.longitude).toBe(151.20929);
  });

  it("rejects invalid coordinates", async () => {
    await expect(
      getLocationIntelligence(999, 0, {
        fetchImpl: buildFetch(),
        minIntervalMs: 0,
      })
    ).rejects.toThrow();
  });
});

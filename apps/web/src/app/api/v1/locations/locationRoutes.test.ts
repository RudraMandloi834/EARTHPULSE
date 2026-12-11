import { afterEach, describe, expect, it, vi } from "vitest";
import { NextRequest } from "next/server";
import { GET as getReverseGeocodeRoute } from "./reverse-geocode/route";
import { GET as getCurrencyRoute } from "./currency/route";
import { GET as getExchangeRateRoute } from "./exchange-rate/route";
import { GET as getIntelligenceRoute } from "./intelligence/route";
import { clearLocationIntelligenceCaches } from "@/lib/server/location-intelligence/locationIntelligenceService";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

describe("location intelligence API routes", () => {
  afterEach(() => {
    clearLocationIntelligenceCaches();
    vi.unstubAllGlobals();
  });

  it("returns 400 for invalid coordinates, country codes, and currency codes", async () => {
    const reverseRes = await getReverseGeocodeRoute(
      new NextRequest(
        "http://localhost:3000/api/v1/locations/reverse-geocode?lat=91&lon=0"
      )
    );
    expect(reverseRes.status).toBe(400);
    expect((await reverseRes.json()).status).toBe("INVALID_REQUEST");

    const intelligenceRes = await getIntelligenceRoute(
      new NextRequest(
        "http://localhost:3000/api/v1/locations/intelligence?lat=foo&lon=0"
      )
    );
    expect(intelligenceRes.status).toBe(400);

    const currencyRes = await getCurrencyRoute(
      new NextRequest(
        "http://localhost:3000/api/v1/locations/currency?countryCode=USA"
      )
    );
    expect(currencyRes.status).toBe(400);

    const rateRes = await getExchangeRateRoute(
      new NextRequest(
        "http://localhost:3000/api/v1/locations/exchange-rate?currency=US"
      )
    );
    expect(rateRes.status).toBe(400);
  });

  it("serves a verified country-currency mapping", async () => {
    const res = await getCurrencyRoute(
      new NextRequest(
        "http://localhost:3000/api/v1/locations/currency?countryCode=IN"
      )
    );
    expect(res.status).toBe(200);
    const body = await res.json();
    expect(body.countryCode).toBe("IN");
    expect(body.primaryCurrency.code).toBe("INR");
    expect(res.headers.get("X-EarthPulse-Location-Source")).toBe(
      "vercel-same-origin"
    );
  });

  it("serves the INR identity rate without an upstream call", async () => {
    const fetchSpy = vi.fn();
    vi.stubGlobal("fetch", fetchSpy);

    const res = await getExchangeRateRoute(
      new NextRequest(
        "http://localhost:3000/api/v1/locations/exchange-rate?currency=INR&countryCode=IN"
      )
    );
    expect(res.status).toBe(200);
    const body = await res.json();
    expect(body.status).toBe("LIVE");
    expect(body.inrPerUnit).toBe(1);
    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it("serves a combined intelligence payload with exact clicked coordinates", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async (input: string | URL) => {
        const url = String(input);
        if (url.includes("nominatim.openstreetmap.org")) {
          return jsonResponse({
            lat: "51.5074",
            lon: "-0.1278",
            display_name: "London, England, United Kingdom",
            address: {
              city: "London",
              state: "England",
              country: "United Kingdom",
              country_code: "gb",
            },
          });
        }
        if (url.includes("open.er-api.com")) {
          return jsonResponse({
            result: "success",
            base_code: "INR",
            time_last_update_unix: 1_799_996_400,
            time_next_update_unix: 1_800_082_800,
            rates: { INR: 1, GBP: 0.01 },
          });
        }
        throw new Error(`Unexpected URL: ${url}`);
      })
    );

    const res = await getIntelligenceRoute(
      new NextRequest(
        "http://localhost:3000/api/v1/locations/intelligence?lat=51.5074&lon=-0.1278"
      )
    );
    expect(res.status).toBe(200);
    const body = await res.json();
    expect(body.latitude).toBe(51.5074);
    expect(body.longitude).toBe(-0.1278);
    expect(body.location.countryCode).toBe("GB");
    expect(body.countryCurrency.primaryCurrency.code).toBe("GBP");
    expect(body.rate.status).toBe("DELAYED");
    expect(body.rate.inrPerUnit).toBeCloseTo(100, 8);
  });
});

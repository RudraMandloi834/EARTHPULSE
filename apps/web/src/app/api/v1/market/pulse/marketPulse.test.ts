import { describe, it, expect, beforeEach, afterEach } from "vitest";
import { NextRequest } from "next/server";
import fs from "node:fs";
import path from "node:path";
import { GET as getMarketPulseRoute } from "./route";
import {
  clearMarketPulseCaches,
  getMarketPulse,
  parseFranceFuelPayload,
  parseIndiaPetroleumCitiesPayload,
  parseIndiaPetroleumLatestPayload,
  parseNebulaCitiesPayload,
  parseNebulaGoldPayload,
  parseNebulaSilverPayload,
  parsePermittedRetailGoldPayload,
  resolveNebulaCityName,
  resolvePetroleumCitySlug,
  setMarketFetchImplForTest,
} from "@/lib/server/marketPulseService";
import {
  MARKET_COUNTRIES,
  filterMarketCountries,
  filterSupportedMarketCities,
  formatInrPrice,
  formatMarketCurrencyPrice,
  getCurrencySymbol,
  resolveHonestFreshnessLabel,
  resolveMarketCountry,
  selectDefaultMarketCity,
} from "@/features/market/marketPulseTypes";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

describe("Phase 15A — Live Market Pulse API, Caching, Provenance & City Filtering", () => {
  const originalKey = process.env.NEBULA_API_KEY;
  const originalRetailUrl = process.env.RETAIL_GOLD_FEED_URL;
  const originalRetailKey = process.env.RETAIL_GOLD_API_KEY;

  beforeEach(() => {
    clearMarketPulseCaches();
    setMarketFetchImplForTest(null);
    delete process.env.NEBULA_API_KEY;
    delete process.env.RETAIL_GOLD_FEED_URL;
    delete process.env.RETAIL_GOLD_API_KEY;
  });

  afterEach(() => {
    clearMarketPulseCaches();
    setMarketFetchImplForTest(null);
    if (originalKey === undefined) {
      delete process.env.NEBULA_API_KEY;
    } else {
      process.env.NEBULA_API_KEY = originalKey;
    }
    if (originalRetailUrl === undefined) {
      delete process.env.RETAIL_GOLD_FEED_URL;
    } else {
      process.env.RETAIL_GOLD_FEED_URL = originalRetailUrl;
    }
    if (originalRetailKey === undefined) {
      delete process.env.RETAIL_GOLD_API_KEY;
    } else {
      process.env.RETAIL_GOLD_API_KEY = originalRetailKey;
    }
  });

  it("defaults to Bengaluru only if supported by provider, otherwise picks first valid supported city", () => {
    expect(selectDefaultMarketCity(["Mumbai", "Bengaluru", "Chennai"])).toBe("Bengaluru");
    expect(selectDefaultMarketCity(["Mumbai", "Bangalore", "Delhi"])).toBe("Bangalore");
    expect(selectDefaultMarketCity(["Mumbai", "Pune", "Jaipur"])).toBe("Mumbai");
    expect(filterSupportedMarketCities(["Bengaluru", "Mumbai", "New Delhi"], "bangalore")).toEqual([
      "Bengaluru",
    ]);
    expect(formatInrPrice(102.45, 2)).toBe("102.45");
    expect(resolveHonestFreshnessLabel(new Date().toISOString(), false)).toBe("Latest rates");
    expect(resolveHonestFreshnessLabel(new Date().toISOString(), true)).toBe("Stale");
  });

  it("serves documented Nebula Metals city gold/silver + India Petroleum metro fuel separated cleanly from Gold-API global spot", async () => {
    process.env.NEBULA_API_KEY = "nbk_secret_server_only_key";
    const upstreamCalls: Array<{ url: string; apiKey: string | null }> = [];
    const spotIso = new Date(Date.now() - 20_000).toISOString();
    const fuelIso = new Date(Date.now() - 2 * 3_600_000).toISOString();
    const nebulaIso = new Date(Date.now() - 4 * 60_000).toISOString();

    setMarketFetchImplForTest(async (input, init) => {
      const url = String(input);
      const headers = new Headers(init?.headers);
      upstreamCalls.push({ url, apiKey: headers.get("x-api-key") });

      if (url.endsWith("/price/XAU/INR")) {
        return jsonResponse({
          currency: "INR",
          exchangeRate: 93.15,
          price: 311034.768, // exact ₹1,00,000 / 10g global spot
          updatedAt: spotIso,
        });
      }
      if (url.endsWith("/price/XAG/INR")) {
        return jsonResponse({
          currency: "INR",
          exchangeRate: 93.15,
          price: 4354.486752, // exact ₹1,40,000 / kg global spot
          updatedAt: spotIso,
        });
      }

      if (url === "https://workspace.nebulaapi.com/metals/cities") {
        return jsonResponse({
          count: 5,
          cities: ["Bangalore", "Chennai", "Greater Mumbai", "Kolkata", "New Delhi"],
        });
      }

      if (url.startsWith("https://workspace.nebulaapi.com/gold_price")) {
        if (url.includes("Greater%20Mumbai")) {
          return jsonResponse({
            success: true,
            date: new Date().toISOString().slice(0, 10),
            city: "Greater Mumbai",
            prices: {
              gold24k: { priceFor10g: 133250, currency: "INR" },
              gold22k: { priceFor10g: 122100, currency: "INR" },
            },
            metadata: {
              gst_included: true,
              confidence: "high",
              last_verified_against_market_iso: nebulaIso,
              source_details: { engine: { stale: false } },
            },
          });
        }
        if (url.includes("Bangalore")) {
          return jsonResponse({
            success: true,
            date: new Date().toISOString().slice(0, 10),
            city: "Bangalore",
            prices: {
              gold24k: { priceFor10g: 133100, currency: "INR" },
              gold22k: { priceFor10g: 121950, currency: "INR" },
            },
            metadata: {
              gst_included: true,
              confidence: "high",
              last_verified_against_market_iso: nebulaIso,
              source_details: { engine: { stale: false } },
            },
          });
        }
        if (url.includes("Kolkata")) {
          return jsonResponse({
            success: true,
            date: new Date().toISOString().slice(0, 10),
            city: "Kolkata",
            prices: {
              gold24k: { priceFor10g: 132900, currency: "INR" },
              gold22k: { priceFor10g: 121750, currency: "INR" },
            },
            metadata: {
              gst_included: true,
              confidence: "high",
              last_verified_against_market_iso: nebulaIso,
              source_details: { engine: { stale: false } },
            },
          });
        }
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: {
            gold24k: { priceFor10g: 132988, currency: "INR" },
            gold22k: { priceFor10g: 121818, currency: "INR" },
          },
          metadata: {
            gst_included: true,
            confidence: "high",
            last_verified_against_market_iso: nebulaIso,
            source_details: { engine: { stale: false } },
          },
        });
      }

      if (url.startsWith("https://workspace.nebulaapi.com/silver_price")) {
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: {
            silver: { pricePerGram: 163.05, pricePerKg: 163049, currency: "INR" },
          },
          metadata: {
            gst_included: true,
            confidence: "high",
            last_verified_against_market_iso: nebulaIso,
            source_details: { engine: { stale: false } },
          },
        });
      }

      if (url === "https://india-petroleum-api.vercel.app/v1/cities") {
        return jsonResponse({
          success: true,
          data: [
            { slug: "delhi", name: "Delhi" },
            { slug: "mumbai", name: "Mumbai" },
            { slug: "chennai", name: "Chennai" },
            { slug: "kolkata", name: "Kolkata" },
          ],
        });
      }

      if (url === "https://india-petroleum-api.vercel.app/v1/prices/latest") {
        return jsonResponse({
          success: true,
          data: {
            date: new Date().toISOString().slice(0, 10),
            petrol: { delhi: 102.12, mumbai: 111.21, chennai: 107.77, kolkata: 113.51 },
            diesel: { delhi: 95.2, mumbai: 97.83, chennai: 99.55, kolkata: 99.82 },
          },
          meta: {
            last_change: {
              petrol: { mumbai: { date: "2026-05-25", from: 110.0, to: 111.21 } },
              diesel: { mumbai: { date: "2026-05-25", from: 98.0, to: 97.83 } },
            },
            attribution: "Source: PPAC",
            source_posted_date: new Date().toISOString().slice(0, 10),
            latest_fetched_at: fuelIso,
          },
        });
      }

      return jsonResponse({ error: "unexpected" }, 500);
    });

    // 1. Default India request -> Delhi fuel + New Delhi Nebula gold/silver + Gold-API Global Spot
    const res1 = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse")
    );
    expect(res1.status).toBe(200);
    const body1 = await res1.json();

    expect(body1.status).toBe("OK");
    expect(body1.selectedCity).toBe("Delhi");
    // No location supplied: Delhi is the disclosed server default, not a user choice.
    expect(body1.defaultCity).toBe("Delhi");
    expect(body1.selectedCityIsDefault).toBe(true);
    expect(body1.supportedCities).toContain("Delhi");
    expect(body1.supportedCities).toContain("Mumbai");
    // Global Spot stays strictly Gold-API
    expect(body1.gold24k.price).toBe(100000);
    expect(body1.gold24k.providerName).toBe("Gold-API");
    expect(body1.gold24k.statusBadge).toBe("LIVE");
    expect(body1.gold24k.dataStatus).toBe("LIVE");
    expect(body1.gold24k.scope).toBe("NATIONAL_REFERENCE");
    // Nebula Metals city gold & silver (GST included, making charges excluded)
    expect(body1.retailGold24k.price).toBe(132988);
    expect(body1.retailGold24k.scope).toBe("CITY");
    expect(body1.retailGold24k.city).toBe("Delhi");
    expect(body1.retailGold24k.providerName).toBe("Nebula Metals");
    expect(body1.retailGold24k.gstIncluded).toBe(true);
    expect(body1.retailGold24k.makingChargesIncluded).toBe(false);
    expect(body1.retailGold24k.statusBadge).toBe("LATEST_PUBLISHED");
    expect(body1.retailGold22k.price).toBe(121818);
    expect(body1.retailSilver.price).toBe(163049);
    // India Petroleum metro fuel
    expect(body1.petrol.price).toBe(102.12);
    expect(body1.petrol.unitLabel).toBe("₹ / L");
    expect(body1.petrol.scope).toBe("CITY");
    expect(body1.petrol.providerName).toBe("India Petroleum API (PPAC-sourced)");
    expect(body1.petrol.statusBadge).toBe("LATEST_PUBLISHED");
    expect(body1.petrol.dataDate).toBe(new Date().toISOString().slice(0, 10));
    expect(body1.diesel.price).toBe(95.2);
    expect(body1.crudeOil).toBeNull();

    // Nebula requests must explicitly ask for retail; otherwise the provider returns a national benchmark.
    const nebulaUrls = upstreamCalls
      .map((c) => c.url)
      .filter((url) => url.includes("/gold_price") || url.includes("/silver_price"));
    expect(nebulaUrls.length).toBeGreaterThan(0);
    expect(nebulaUrls.every((url) => url.includes("level=retail"))).toBe(true);

    // Server key sent ONLY to authenticated Nebula Metals endpoints and never leaked
    const nebulaAuthCalls = upstreamCalls.filter(
      (c) => c.url.includes("workspace.nebulaapi.com/gold_price") || c.url.includes("workspace.nebulaapi.com/silver_price")
    );
    expect(nebulaAuthCalls.length).toBe(2);
    expect(nebulaAuthCalls.every((c) => c.apiKey === "nbk_secret_server_only_key")).toBe(true);
    expect(
      upstreamCalls.filter((c) => !c.url.includes("nebulaapi.com")).every((c) => !c.apiKey)
    ).toBe(true);
    expect(JSON.stringify(body1)).not.toContain("nbk_secret_server_only_key");

    // 2. Switch city to Mumbai -> maps to Greater Mumbai for Nebula & mumbai for Petroleum; reuses cached silver (national)
    const silverCallsBeforeMumbai = upstreamCalls.filter((c) => c.url.includes("/silver_price")).length;
    const res2 = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?city=Mumbai")
    );
    expect(res2.status).toBe(200);
    const body2 = await res2.json();
    expect(body2.selectedCity).toBe("Mumbai");
    expect(body2.selectedCityIsDefault).toBe(false);
    expect(body2.petrol.price).toBe(111.21);
    expect(body2.petrol.change).toBe(1.21);
    expect(body2.petrol.statusBadge).toBe("CACHED");
    expect(body2.petrol.dataStatus).toBe("CACHED");
    expect(body2.diesel.price).toBe(97.83);
    expect(body2.retailGold24k.price).toBe(133250);
    expect(body2.retailGold22k.price).toBe(122100);
    expect(body2.retailSilver.price).toBe(163049);
    expect(body2.retailSilver.statusBadge).toBe("CACHED");
    expect(upstreamCalls.filter((c) => c.url.includes("/silver_price")).length).toBe(
      silverCallsBeforeMumbai
    );

    // 3. Switch city to Kolkata -> metro fuel + Nebula gold work cleanly
    const resKol = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?city=Kolkata")
    );
    expect(resKol.status).toBe(200);
    const bodyKol = await resKol.json();
    expect(bodyKol.selectedCity).toBe("Kolkata");
    expect(bodyKol.petrol.price).toBe(113.51);
    expect(bodyKol.diesel.price).toBe(99.82);
    expect(bodyKol.retailGold24k.price).toBe(132900);

    // 4. Unsupported fuel city (Bengaluru) -> Nebula Gold returns real Bangalore rate while Petrol/Diesel show honest unavailable
    const resBlr = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?city=Bengaluru")
    );
    expect(resBlr.status).toBe(200);
    const bodyBlr = await resBlr.json();
    expect(bodyBlr.selectedCity).toBe("Bengaluru");
    expect(bodyBlr.retailGold24k.price).toBe(133100);
    expect(bodyBlr.petrol.price).toBeNull();
    expect(bodyBlr.petrol.scope).toBe("UNAVAILABLE");
    expect(bodyBlr.petrol.unavailableReason).toBe("Price unavailable for this city.");
    expect(bodyBlr.diesel.price).toBeNull();
    expect(bodyBlr.diesel.unavailableReason).toBe("Price unavailable for this city.");

    // 5. Repeat Mumbai request hits server cache cleanly, marks CACHED (never LIVE), without extra upstream calls
    const callsBeforeRepeat = upstreamCalls.length;
    const res3 = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?city=Mumbai")
    );
    expect(res3.status).toBe(200);
    expect(upstreamCalls.length).toBe(callsBeforeRepeat);
    const body3 = await res3.json();
    expect(body3.gold24k.statusBadge).toBe("CACHED");
    expect(body3.gold24k.dataStatus).toBe("CACHED");
    expect(body3.petrol.dataStatus).toBe("CACHED");
  });

  it("manual refresh within the 2-hour Nebula TTL reuses cached Gold/Silver rates without extra provider calls", async () => {
    process.env.NEBULA_API_KEY = "nbk_secret_server_only_key";
    const upstreamCalls: Array<{ url: string }> = [];
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url === "https://workspace.nebulaapi.com/metals/cities") {
        return jsonResponse({ count: 2, cities: ["New Delhi", "Greater Mumbai"] });
      }
      if (url.startsWith("https://workspace.nebulaapi.com/gold_price")) {
        upstreamCalls.push({ url });
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: {
            gold24k: { priceFor10g: 132988, currency: "INR" },
            gold22k: { priceFor10g: 121818, currency: "INR" },
          },
          metadata: { gst_included: true, confidence: "high", source_details: { engine: { stale: false } } },
        });
      }
      if (url.startsWith("https://workspace.nebulaapi.com/silver_price")) {
        upstreamCalls.push({ url });
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: { silver: { pricePerKg: 163049, pricePerGram: 163.049 } },
          metadata: { gst_included: true, confidence: "high", source_details: { engine: { stale: false } } },
        });
      }
      return jsonResponse({ error: "unexpected" }, 500);
    });

    const firstRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    expect(firstRes.status).toBe(200);
    const firstBody = await firstRes.json();
    expect(firstBody.retailGold24k.statusBadge).toBe("LATEST_PUBLISHED");
    expect(firstBody.retailGold24k.price).toBe(132988);
    expect(
      upstreamCalls.filter((c) => c.url.includes("/gold_price") || c.url.includes("/silver_price")).length
    ).toBe(2);

    // Age cached Nebula Gold/Silver entries beyond the 60s manual cooldown but inside the 2h data TTL
    const g = globalThis as unknown as {
      __earthpulseNebulaGoldCache?: Map<string, { checkedAtMs: number }>;
      __earthpulseNebulaSilverCache?: { checkedAtMs: number } | null;
      __earthpulseMarketCache?: Map<string, { cachedAtMs: number }>;
    };
    const goldMap = g.__earthpulseNebulaGoldCache;
    if (goldMap) {
      for (const entry of goldMap.values()) {
        entry.checkedAtMs = Date.now() - 120_000;
      }
    }
    if (g.__earthpulseNebulaSilverCache) {
      g.__earthpulseNebulaSilverCache.checkedAtMs = Date.now() - 120_000;
    }
    g.__earthpulseMarketCache?.forEach((v) => {
      v.cachedAtMs = Date.now() - 40_000; // >30s outer TTL and >5s manual cooldown -> manual refresh reaches Nebula layer
    });

    const manualRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi&refresh=1")
    );
    expect(manualRes.status).toBe(200);
    const manualBody = await manualRes.json();
    // Within the 2h TTL the manual refresh must reuse valid cached Nebula rates (no provider bypass)
    expect(manualBody.retailGold24k.statusBadge).toBe("CACHED");
    expect(manualBody.retailGold22k.statusBadge).toBe("CACHED");
    expect(manualBody.retailSilver.statusBadge).toBe("CACHED");
    expect(manualBody.retailGold24k.price).toBe(132988);
    expect(
      upstreamCalls.filter((c) => c.url.includes("/gold_price") || c.url.includes("/silver_price")).length
    ).toBe(2);
  });

  it("repeated page loads and 30-second polling reuse the market cache without extra Nebula calls", async () => {
    process.env.NEBULA_API_KEY = "nbk_secret_server_only_key";
    const upstreamCalls: Array<{ url: string }> = [];
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url === "https://workspace.nebulaapi.com/metals/cities") {
        return jsonResponse({ count: 2, cities: ["New Delhi", "Greater Mumbai"] });
      }
      if (url.startsWith("https://workspace.nebulaapi.com/gold_price")) {
        upstreamCalls.push({ url });
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: {
            gold24k: { priceFor10g: 132988, currency: "INR" },
            gold22k: { priceFor10g: 121818, currency: "INR" },
          },
          metadata: { gst_included: true, confidence: "high", source_details: { engine: { stale: false } } },
        });
      }
      if (url.startsWith("https://workspace.nebulaapi.com/silver_price")) {
        upstreamCalls.push({ url });
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: { silver: { pricePerKg: 163049, pricePerGram: 163.049 } },
          metadata: { gst_included: true, confidence: "high", source_details: { engine: { stale: false } } },
        });
      }
      return jsonResponse({ error: "unexpected" }, 500);
    });

    const countNebulaCredits = () =>
      upstreamCalls.filter((c) => c.url.includes("/gold_price") || c.url.includes("/silver_price")).length;

    // Initial page load -> one cold refresh (one Gold + one Silver request)
    const firstRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    expect(firstRes.status).toBe(200);
    expect(countNebulaCredits()).toBe(2);

    // Repeated page loads / 30s polling within cache TTL -> served from cache, zero extra provider calls
    for (let i = 0; i < 3; i += 1) {
      const pollRes = await getMarketPulseRoute(
        new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
      );
      expect(pollRes.status).toBe(200);
    }
    expect(countNebulaCredits()).toBe(2);
  });

  it("serves concurrent market pulse requests from a single shared Nebula Gold/Silver refresh", async () => {
    process.env.NEBULA_API_KEY = "nbk_secret_server_only_key";
    const upstreamCalls: Array<{ url: string }> = [];
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url === "https://workspace.nebulaapi.com/metals/cities") {
        return jsonResponse({ count: 2, cities: ["New Delhi", "Greater Mumbai"] });
      }
      if (url.startsWith("https://workspace.nebulaapi.com/gold_price")) {
        upstreamCalls.push({ url });
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: {
            gold24k: { priceFor10g: 132988, currency: "INR" },
            gold22k: { priceFor10g: 121818, currency: "INR" },
          },
          metadata: { gst_included: true, confidence: "high", source_details: { engine: { stale: false } } },
        });
      }
      if (url.startsWith("https://workspace.nebulaapi.com/silver_price")) {
        upstreamCalls.push({ url });
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: { silver: { pricePerKg: 163049, pricePerGram: 163.049 } },
          metadata: { gst_included: true, confidence: "high", source_details: { engine: { stale: false } } },
        });
      }
      return jsonResponse({ error: "unexpected" }, 500);
    });

    const results = await Promise.all(Array.from({ length: 5 }, () => getMarketPulse("Delhi", "IN")));
    for (const result of results) {
      expect(result.httpStatus).toBe(200);
    }
    const nebulaCalls = upstreamCalls.filter(
      (c) => c.url.includes("/gold_price") || c.url.includes("/silver_price")
    );
    expect(nebulaCalls.length).toBe(2); // one shared Gold + one shared Silver refresh for concurrent visitors
  });

  it("preserves last-good Gold/Silver data and reports stale status when Nebula returns insufficient credits", async () => {
    process.env.NEBULA_API_KEY = "nbk_secret_server_only_key";
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url === "https://workspace.nebulaapi.com/metals/cities") {
        return jsonResponse({ count: 2, cities: ["New Delhi", "Greater Mumbai"] });
      }
      if (url.startsWith("https://workspace.nebulaapi.com/gold_price")) {
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: {
            gold24k: { priceFor10g: 132988, currency: "INR" },
            gold22k: { priceFor10g: 121818, currency: "INR" },
          },
          metadata: { gst_included: true, confidence: "high", source_details: { engine: { stale: false } } },
        });
      }
      if (url.startsWith("https://workspace.nebulaapi.com/silver_price")) {
        return jsonResponse({
          success: true,
          date: new Date().toISOString().slice(0, 10),
          city: "New Delhi",
          prices: { silver: { pricePerKg: 163049, pricePerGram: 163.049 } },
          metadata: { gst_included: true, confidence: "high", source_details: { engine: { stale: false } } },
        });
      }
      return jsonResponse({ error: "unexpected" }, 500);
    });

    const firstRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    expect(firstRes.status).toBe(200);
    const firstBody = await firstRes.json();
    expect(firstBody.retailGold24k.statusBadge).toBe("LATEST_PUBLISHED");

    // Swap upstream to an exhausted-credit failure, then age caches so a refresh is triggered
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.includes("/gold_price") || url.includes("/silver_price")) {
        return jsonResponse(
          { statusCode: 403, message: "API usage limit exceeded. You only have 0 credits remaining.", error: "Forbidden" },
          403
        );
      }
      return jsonResponse({ error: "unexpected" }, 500);
    });
    const g2 = globalThis as unknown as {
      __earthpulseNebulaGoldCache?: Map<string, { checkedAtMs: number }>;
      __earthpulseNebulaSilverCache?: { checkedAtMs: number } | null;
      __earthpulseMarketCache?: Map<string, { cachedAtMs: number }>;
    };
    const goldMap2 = g2.__earthpulseNebulaGoldCache;
    if (goldMap2) {
      for (const entry of goldMap2.values()) {
        entry.checkedAtMs = Date.now() - 3 * 60 * 60_000;
      }
    }
    if (g2.__earthpulseNebulaSilverCache) {
      g2.__earthpulseNebulaSilverCache.checkedAtMs = Date.now() - 3 * 60 * 60_000;
    }
    g2.__earthpulseMarketCache?.forEach((v) => {
      v.cachedAtMs = Date.now() - 40 * 60_000;
    });

    const failRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    expect(failRes.status).toBe(200);
    const failBody = await failRes.json();
    // Last-good Gold/Silver data preserved with stale status on provider failure
    expect(failBody.retailGold24k.statusBadge).toBe("STALE");
    expect(failBody.retailGold24k.freshnessLabel).toBe("Stale");
    expect(failBody.retailGold24k.price).toBe(132988);
    expect(failBody.retailGold24k.updatedAt).toBeTruthy(); // last-updated time preserved and shown
  });

  it("uses keyless spot metals reference + mandatory ExchangeRate-API attribution cleanly when NEBULA_API_KEY is absent", async () => {
    const nowIso = new Date().toISOString();
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.includes("/price/XAU")) {
        return jsonResponse({ price: 3110.34768, updatedAt: nowIso }); // exact $100/g * 10 = $1000/10g
      }
      if (url.includes("/price/XAG")) {
        return jsonResponse({ price: 31.1034768, updatedAt: nowIso }); // exact $1/g = $1000/kg
      }
      if (url.includes("open.er-api.com")) {
        return jsonResponse({
          result: "success",
          time_last_update_utc: nowIso,
          rates: { INR: 85.0 },
        });
      }
      return jsonResponse({}, 404);
    });

    const res = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse")
    );
    expect(res.status).toBe(200);
    const body = await res.json();

    expect(body.status).toBe("PARTIAL");
    expect(body.gold24k.price).toBe(85000);
    expect(body.gold24k.scope).toBe("NATIONAL_REFERENCE");
    expect(body.gold22k.price).toBeCloseTo(77916.67, 1);
    expect(body.silver.price).toBe(85000);
    expect(body.gold24k.history).toEqual([]);
    expect(body.petrol.price).toBeNull();
    expect(body.petrol.scope).toBe("UNAVAILABLE");
    expect(body.attributions.some((a: { url: string }) => a.url === "https://www.exchangerate-api.com")).toBe(
      true
    );
  });

  it("serves stale cached market data gracefully when refresh fails after cache expiry, or 503 when uncached", async () => {
    const nowIso = new Date().toISOString();
    let failUpstream = false;

    setMarketFetchImplForTest(async (input) => {
      if (failUpstream) return jsonResponse({ error: "down" }, 503);
      const url = String(input);
      if (url.includes("/price/XAU")) return jsonResponse({ price: 3110.34768, updatedAt: nowIso });
      if (url.includes("/price/XAG")) return jsonResponse({ price: 31.1034768, updatedAt: nowIso });
      if (url.includes("open.er-api.com")) {
        return jsonResponse({ result: "success", time_last_update_utc: nowIso, rates: { INR: 85.0 } });
      }
      return jsonResponse({}, 404);
    });

    const okRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?city=Chennai")
    );
    expect(okRes.status).toBe(200);

    // Expire in-process cache TTL cleanly via global cache map while keeping stale entry
    const g = globalThis as unknown as {
      __earthpulseMarketCache?: Map<string, { data: unknown; cachedAtMs: number }>;
      __earthpulseSpotBaseCache?: { cachedAtMs: number } | null;
      __earthpulseSpotDirectCache?: Map<string, { cachedAtMs: number }>;
      __earthpulseSpotMetalsCache?: Map<string, { cachedAtMs: number }>;
      __earthpulseFxCache?: { cachedAtMs: number } | null;
    };
    const cachedEntry =
      g.__earthpulseMarketCache?.get("IN::INR::chennai") ??
      g.__earthpulseMarketCache?.get("IN::chennai") ??
      g.__earthpulseMarketCache?.get("chennai");
    if (cachedEntry) cachedEntry.cachedAtMs = Date.now() - 20 * 60_000;
    if (g.__earthpulseSpotBaseCache) g.__earthpulseSpotBaseCache.cachedAtMs = Date.now() - 20 * 60_000;
    g.__earthpulseSpotDirectCache?.forEach((entry) => {
      entry.cachedAtMs = Date.now() - 20 * 60_000;
    });
    g.__earthpulseSpotMetalsCache?.forEach((entry) => {
      entry.cachedAtMs = Date.now() - 20 * 60_000;
    });
    if (g.__earthpulseFxCache) g.__earthpulseFxCache.cachedAtMs = Date.now() - 120 * 60_000;

    failUpstream = true;
    // Spot-ref cache fallback still supplies metals stale cleanly OR route returns cached stale=true
    const staleRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?city=Chennai")
    );
    expect(staleRes.status).toBe(200);
    const staleBody = await staleRes.json();
    expect(staleBody.gold24k.price).toBe(85000);
    expect(staleBody.gold24k.freshnessLabel).toBe("Stale");
    expect(staleBody.gold24k.statusBadge).toBe("STALE");
    expect(staleBody.petrol.statusBadge).toBe("UNAVAILABLE");

    // Uncached total outage returns 503 UNAVAILABLE cleanly
    clearMarketPulseCaches();
    const res503 = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse")
    );
    expect(res503.status).toBe(503);
    expect(res503.headers.get("cache-control")).toBe("no-store");
    const body = await res503.json();
    expect(body.status).toBe("UNAVAILABLE");
    expect(body.gold24k.price).toBeNull();
    expect(body.petrol.price).toBeNull();
  });

  it("renders MarketPulseStrip below the carousel & CTA in normal flow (responsive: inline on mobile, original desktop overlay inside the globe stage) with holographic hide/show, attribution popover & globe-click isolation", () => {
    const stripSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/MarketPulseStrip.tsx"),
      "utf8"
    );
    const homeSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/CinematicHomepage.tsx"),
      "utf8"
    );

    const carouselIdx = homeSource.indexOf("<SportsSpotlightCarousel");
    const launchIdx = homeSource.indexOf('data-testid="launch-live-platform-btn"');
    const stageIdx = homeSource.indexOf('data-testid="homepage-globe-stage"');
    const marketIdx = homeSource.indexOf('<MarketPulseStrip layout="responsive"');
    expect(carouselIdx).toBeGreaterThan(-1);
    expect(launchIdx).toBeGreaterThan(-1);
    expect(stageIdx).toBeGreaterThan(-1);
    // Market data flows below the carousel and CTA, then the globe stage hosts
    // the strip (inline on mobile, absolute overlay restored on desktop).
    expect(marketIdx).toBeGreaterThan(carouselIdx);
    expect(marketIdx).toBeGreaterThan(launchIdx);
    expect(marketIdx).toBeGreaterThan(stageIdx);
    // Root keeps a natural mobile flow; on desktop the page itself scrolls
    // (no nested scroll container) and the globe column stays sticky.
    expect(homeSource).toContain("min-h-[100dvh]");
    expect(homeSource).toContain("md:h-auto md:flex-row md:overflow-visible");
    expect(homeSource).toContain("md:sticky md:top-0 md:h-[100dvh]");
    expect(homeSource).not.toContain("md:overflow-y-auto");

    // MarketPulseStrip retains its overlay layout for other hosts, adds inline
    // flow on mobile, and restores the original absolute desktop overlay.
    expect(stripSource).toContain('layout = "overlay"');
    expect(stripSource).toContain('data-layout={isInline ? "inline" : isResponsive ? "responsive" : "overlay"}');
    expect(stripSource).toContain('"relative flex w-full min-w-0 flex-col items-stretch gap-1.5"');
    expect(stripSource).toContain("md:absolute md:left-3 md:right-3 md:top-2.5");
    expect(stripSource).toContain("lg:max-w-[856px]");

    expect(stripSource).not.toContain("NEBULA_API_KEY");
    expect(stripSource).not.toContain("APIMITRA_API_KEY");
    expect(stripSource).not.toContain("GLOBAL SPOT");
    expect(stripSource).not.toContain("Global spot reference");
    expect(stripSource).not.toContain("market-retail-block-");
    expect(stripSource).not.toContain("Global Spot (");
    expect(stripSource).toContain("City Est.");
    expect(stripSource).toContain("Bullion Est.");
    expect(stripSource).toContain("Country Est.");
    expect(stripSource).toContain("MARKET EST.");
    expect(stripSource).toContain("market-fuel-unavailable-notice");
    expect(stripSource).toContain("market-country-unavailable-notice");
    expect(stripSource).toContain("market-toggle-visibility-btn");
    expect(stripSource).toContain("stopGlobePropagation");
    expect(stripSource).toContain("market-details-popover");
    expect(stripSource).toContain("market-pulse-unavailable");
    expect(stripSource).toContain("market-stale-badge");
    expect(stripSource).toContain("market-city-search");
    expect(stripSource).toContain("CLIENT_POLL_INTERVAL_MS = 30 * 1000");
    expect(stripSource).toContain("LATEST PUBLISHED");
    expect(stripSource).toContain("prevItem.price !== nextItem.price");
    expect(stripSource).toContain("Source updated");
    expect(stripSource).toContain("market-last-checked");
    expect(stripSource).toContain("market-status-");
    expect(stripSource).toContain("formatMarketCurrencyPrice");
    expect(stripSource).toContain("market-country-currency");
    expect(stripSource).toContain("DEFAULT_LOADING_PLACEHOLDERS");
    expect(stripSource).toContain("lastFetchMsRef.current = 0");
    // Single horizontal row across 5 local cards, country/city selector & race protection
    expect(stripSource).toContain('data-testid="market-row-single"');
    expect(stripSource).toContain("lg:grid-cols-5");
    expect(stripSource).toContain("flex-nowrap");
    expect(stripSource).toContain("requestSeqRef");
    expect(stripSource).toContain("expectedCountryRef");
    expect(stripSource).toContain("expectedCityRef");
    expect(stripSource).toContain("market-country-selector-btn");
    expect(stripSource).toContain("market-country-search");
    expect(stripSource).toContain("fuelSupportedForCountry");
    expect(stripSource).toContain("relative z-40");
    expect(stripSource).toContain("relative z-10");
    expect(stripSource).toContain("if (!isVisible) {\n                setIsVisible(true);\n                setCountryMenuOpen(true);");
    expect(stripSource).toContain("setIsVisible(true);");
  });

  it("Phase 15H: converts Gold 24K, Gold 22K, and Silver to INR, USD, GBP, AED and handles unsupported currencies without falling back to India", async () => {
    expect(getCurrencySymbol("USD")).toBe("$");
    expect(getCurrencySymbol("GBP")).toBe("£");
    expect(getCurrencySymbol("INR")).toBe("₹");
    expect(getCurrencySymbol("AED")).toBe("AED");
    expect(formatMarketCurrencyPrice(1000, "USD")).toBe("$1,000.00");
    expect(formatMarketCurrencyPrice(1000, "GBP")).toBe("£1,000.00");
    expect(formatMarketCurrencyPrice(1000, "AED")).toBe("AED 1,000.00");
    expect(formatMarketCurrencyPrice(113596, "INR")).toBe("₹1,13,596");

    const nowIso = new Date().toISOString();
    let xauCalls = 0;
    let xagCalls = 0;
    let fxCalls = 0;

    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU")) {
        xauCalls += 1;
        // $3110.34768/oz = exact $100.00/g = $1000.00/10g
        return jsonResponse({ price: 3110.34768, updatedAt: nowIso });
      }
      if (url.endsWith("/price/XAG")) {
        xagCalls += 1;
        // $31.1034768/oz = exact $1.00/g = $1000.00/kg
        return jsonResponse({ price: 31.1034768, updatedAt: nowIso });
      }
      if (url.includes("/price/XAU/") || url.includes("/price/XAG/")) {
        return jsonResponse({ error: "Currency not found" }, 404);
      }
      if (url.includes("open.er-api.com/v6/latest/USD")) {
        fxCalls += 1;
        return jsonResponse({
          result: "success",
          time_last_update_utc: "Sun, 06 Dec 2026 08:00:00 +0000",
          rates: { USD: 1, INR: 86, GBP: 0.8, AED: 3.6725 },
        });
      }
      throw new Error(`Unexpected URL: ${url}`);
    });

    // 1. India -> INR
    const inRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN")
    );
    const inBody = await inRes.json();
    expect(inBody.selectedCountryCode).toBe("IN");
    expect(inBody.selectedCurrencyCode).toBe("INR");
    expect(inBody.currencySupportedForCountry).toBe(true);
    expect(inBody.gold24k.currency).toBe("INR");
    expect(inBody.gold24k.price).toBe(86000);
    expect(inBody.gold22k.price).toBeCloseTo(86000 * (22 / 24), 2);
    expect(inBody.silver.price).toBe(86000);
    expect(inBody.petrol.price).toBeNull();
    expect(inBody.petrol.unavailableReason).toBe("India Petroleum API request failed or timed out");

    // 2. USA -> USD (reuses cached spot + fx catalog without extra upstream calls)
    const usRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=US")
    );
    const usBody = await usRes.json();
    expect(usBody.selectedCountryCode).toBe("US");
    expect(usBody.selectedCurrencyCode).toBe("USD");
    expect(usBody.gold24k.currency).toBe("USD");
    expect(usBody.gold24k.unitLabel).toBe("$ / 10g");
    expect(usBody.gold24k.subLabel).toContain("Global spot reference");
    expect(usBody.gold24k.price).toBe(1000);
    expect(usBody.gold22k.price).toBeCloseTo(916.67, 2);
    expect(usBody.silver.price).toBe(1000);
    expect(usBody.silver.unitLabel).toBe("$ / kg");

    // 3. UK -> GBP
    const gbRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=GB")
    );
    const gbBody = await gbRes.json();
    expect(gbBody.selectedCountryCode).toBe("GB");
    expect(gbBody.selectedCurrencyCode).toBe("GBP");
    expect(gbBody.gold24k.price).toBe(800);
    expect(gbBody.gold22k.price).toBeCloseTo(800 * (22 / 24), 2);
    expect(gbBody.silver.price).toBe(800);
    expect(gbBody.gold24k.unitLabel).toBe("£ / 10g");

    // 4. UAE -> AED
    const aeRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=AE")
    );
    const aeBody = await aeRes.json();
    expect(aeBody.selectedCountryCode).toBe("AE");
    expect(aeBody.selectedCurrencyCode).toBe("AED");
    expect(aeBody.gold24k.price).toBe(3672.5);
    expect(aeBody.gold22k.price).toBeCloseTo(3672.5 * (22 / 24), 2);
    expect(aeBody.silver.price).toBe(3672.5);
    expect(aeBody.gold24k.unitLabel).toBe("AED / 10g");

    // Raw XAU/XAG & FX fetched only once across all 4 country switches!
    expect(xauCalls).toBe(1);
    expect(xagCalls).toBe(1);
    expect(fxCalls).toBe(1);

    // 5. Unsupported / unrecognized country -> does NOT revert to India/INR
    const zzRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=ZZ")
    );
    expect(zzRes.status).toBe(200);
    const zzBody = await zzRes.json();
    expect(zzBody.selectedCountryCode).toBe("ZZ");
    expect(zzBody.selectedCurrencyCode).toBeNull();
    expect(zzBody.currencySupportedForCountry).toBe(false);
    expect(zzBody.gold24k.price).toBeNull();
    expect(zzBody.gold24k.unavailableReason).toContain("Currency mapping unavailable");
  });

  it("Phase 15G: resolves country-first defaults, skips Indian cities for unsupported countries, and preserves global spot metals", async () => {
    expect(resolveMarketCountry(undefined).code).toBe("IN");
    expect(resolveMarketCountry("us")).toMatchObject({
      code: "US",
      name: "United States",
      fuelSupported: false,
    });
    expect(filterMarketCountries(MARKET_COUNTRIES, "united").map((c) => c.code)).toContain("US");
    expect(filterMarketCountries(MARKET_COUNTRIES, "ind").map((c) => c.code)).toContain("IN");

    let indiaProviderCalls = 0;
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.includes("nebulaapi.com") || url.includes("india-petroleum-api.vercel.app")) {
        indiaProviderCalls += 1;
        return jsonResponse({ status: true, data: {} }, 200);
      }
      if (url.includes("api.gold-api.com/price/XAU")) {
        return jsonResponse({ price: 3000, updatedAt: "2026-12-06T08:00:00Z" });
      }
      if (url.includes("api.gold-api.com/price/XAG")) {
        return jsonResponse({ price: 32, updatedAt: "2026-12-06T08:00:00Z" });
      }
      if (url.includes("open.er-api.com/v6/latest/USD")) {
        return jsonResponse({
          result: "success",
          time_last_update_utc: "Sun, 06 Dec 2026 08:00:00 +0000",
          rates: { INR: 86 },
        });
      }
      throw new Error(`Unexpected URL: ${url}`);
    });

    const usRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=US&city=Mumbai")
    );
    expect(usRes.status).toBe(200);
    const usBody = await usRes.json();

    expect(indiaProviderCalls).toBe(0);
    expect(usBody.selectedCountryCode).toBe("US");
    expect(usBody.selectedCountryName).toBe("United States");
    expect(usBody.fuelSupportedForCountry).toBe(false);
    expect(usBody.selectedCity).toBeNull();
    expect(usBody.defaultCity).toBeNull();
    expect(usBody.supportedCities).toEqual([]);
    expect(usBody.supportedCountries.length).toBeGreaterThanOrEqual(5);
    expect(usBody.petrol.price).toBeNull();
    expect(usBody.petrol.unavailableReason).toBe("Fuel prices unavailable for this country");
    expect(usBody.diesel.price).toBeNull();
    expect(usBody.diesel.unavailableReason).toBe("Fuel prices unavailable for this country");
    expect(usBody.gold24k.scope).toBe("NATIONAL_REFERENCE");
    expect(usBody.gold24k.price).toBeGreaterThan(0);
    expect(usBody.silver.price).toBeGreaterThan(0);
  });

  it("Phase 15E & 15I & 15D: serves direct Gold-API INR spot, honest UNAVAILABLE when retail feed is unconfigured (zero IBJA/prohibited scraping), and verified retail rates with GST/making/scope metadata + manual refresh cooldown when configured", async () => {
    const parsedDirect10g = parsePermittedRetailGoldPayload({
      providerName: "Verified Partner Jeweller API",
      city: "Chennai",
      scope: "CITY",
      gold24kPer10g: 132100,
      gold22kPer10g: 121000,
      silverPerKg: 175000,
      gstIncluded: true,
      makingChargesIncluded: false,
      updatedAt: "2026-12-06T09:30:00.000Z",
    });
    expect(parsedDirect10g).toMatchObject({
      providerName: "Verified Partner Jeweller API",
      city: "Chennai",
      isCityScoped: true,
      gold24kPer10g: 132100,
      gold22kPer10g: 121000,
      silverPerKg: 175000,
      gstIncluded: true,
      makingChargesIncluded: false,
      updatedAtIso: "2026-12-06T09:30:00.000Z",
    });

    const parsedPerGram = parsePermittedRetailGoldPayload({
      jewellerName: "National Bullion Retail Feed",
      gold24kPerGram: 13150,
      gold22kPerGram: 12055,
      updated_at: "2026-12-06T08:00:00.000Z",
    });
    expect(parsedPerGram).toMatchObject({
      providerName: "National Bullion Retail Feed",
      city: null,
      isCityScoped: false,
      gold24kPer10g: 131500,
      gold22kPer10g: 120550,
      silverPerKg: null,
      makingChargesIncluded: false,
    });

    let spotTick = 0;
    let fxCalls = 0;
    let retailCalls = 0;
    let lastRetailApiKey: string | null = null;
    let failRetail = false;
    const calledUrls: string[] = [];

    const tickTimestamps = [
      new Date(Date.now() - 25_000).toISOString(),
      new Date(Date.now() - 5_000).toISOString(),
    ];

    setMarketFetchImplForTest(async (input, init) => {
      const url = String(input);
      calledUrls.push(url);
      if (url.endsWith("/price/XAU/INR")) {
        const price = spotTick === 0 ? 311034.768 : 312589.94184; // 1,00,000 -> 1,00,500 per 10g
        const ts = tickTimestamps[Math.min(spotTick, tickTimestamps.length - 1)]!;
        return jsonResponse({
          currency: "INR",
          exchangeRate: 93.1,
          price,
          updatedAt: ts,
        });
      }
      if (url.endsWith("/price/XAG/INR")) {
        const ts = tickTimestamps[Math.min(spotTick, tickTimestamps.length - 1)]!;
        return jsonResponse({
          currency: "INR",
          exchangeRate: 93.1,
          price: 4315.4274137,
          updatedAt: ts,
        });
      }
      if (url.includes("open.er-api.com")) {
        fxCalls += 1;
        return jsonResponse({ result: "success", rates: { INR: 80 } });
      }
      if (url.startsWith("https://retail-partner.example/v1/rates")) {
        retailCalls += 1;
        lastRetailApiKey = new Headers(init?.headers).get("x-api-key");
        if (failRetail) return new Response("Upstream Error", { status: 503 });
        return jsonResponse({
          providerName: "Verified Partner Jeweller API",
          city: "Chennai",
          scope: "CITY",
          gold24kPer10g: 132100,
          gold22kPer10g: 121000,
          silverPerKg: 175000,
          gstIncluded: true,
          makingChargesIncluded: false,
          updatedAt: tickTimestamps[0],
        });
      }
      throw new Error(`Unexpected or prohibited URL fetched: ${url}`);
    });

    // 1. Default unconfigured state: honest UNAVAILABLE with zero IBJA or prohibited jeweller fetches
    const unconfiguredRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN")
    );
    expect(unconfiguredRes.status).toBe(200);
    expect(unconfiguredRes.headers.get("cache-control")).toBe("no-store");
    const unconfiguredBody = await unconfiguredRes.json();

    expect(fxCalls).toBe(0);
    expect(retailCalls).toBe(0);
    expect(calledUrls.some((u) => /ibjarates|tanishq|goodreturns|grtjewels|kalyan|malabar|senco/i.test(u))).toBe(false);
    expect(unconfiguredBody.gold24k.price).toBe(100000);
    expect(unconfiguredBody.gold24k.statusBadge).toBe("LIVE");
    expect(unconfiguredBody.gold22k.price).toBeCloseTo(100000 * (22 / 24), 2);
    expect(unconfiguredBody.retailGold24k.price).toBeNull();
    expect(unconfiguredBody.retailGold24k.statusBadge).toBe("UNAVAILABLE");
    expect(unconfiguredBody.retailGold24k.unavailableReason).toBe("NEBULA_API_KEY not configured");
    expect(unconfiguredBody.retailGold24k.makingChargesIncluded).toBe(false);
    expect(unconfiguredBody.retailGold22k.price).toBeNull();
    expect(unconfiguredBody.retailSilver.price).toBeNull();
    expect(unconfiguredBody.groups.retailMetals.statusBadge).toBe("UNAVAILABLE");

    // 2. Configured permitted retail feed sends server-only key without leaking it and populates exact quote & flags
    clearMarketPulseCaches();
    process.env.RETAIL_GOLD_FEED_URL = "https://retail-partner.example/v1/rates";
    process.env.RETAIL_GOLD_API_KEY = "retail-super-secret";

    const configuredRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN")
    );
    const configuredText = await configuredRes.text();
    expect(configuredText).not.toContain("retail-super-secret");
    const body1 = JSON.parse(configuredText);

    expect(lastRetailApiKey).toBe("retail-super-secret");
    expect(retailCalls).toBe(1);
    expect(body1.retailGold24k.price).toBe(132100);
    expect(body1.retailGold24k.statusBadge).toBe("LATEST_PUBLISHED");
    expect(body1.retailGold24k.scope).toBe("CITY");
    expect(body1.retailGold24k.city).toBe("Chennai");
    expect(body1.retailGold24k.gstIncluded).toBe(true);
    expect(body1.retailGold24k.makingChargesIncluded).toBe(false);
    expect(body1.retailGold24k.updatedAt).toBe(tickTimestamps[0]);
    expect(body1.retailGold22k.price).toBe(121000);
    expect(body1.retailSilver.price).toBe(175000);
    expect(body1.groups.retailMetals.statusBadge).toBe("LATEST_PUBLISHED");

    // 3. Expire 30s Spot TTL -> refreshes Gold-API tick #2 while Retail stays cached (still 1 call)
    spotTick = 1;
    const g = globalThis as unknown as {
      __earthpulseMarketCache?: Map<string, { cachedAtMs: number }>;
      __earthpulseSpotDirectCache?: Map<string, { cachedAtMs: number }>;
      __earthpulseRetailCache?: { checkedAtMs: number } | null;
    };
    g.__earthpulseMarketCache?.forEach((v) => {
      v.cachedAtMs = Date.now() - 35_000;
    });
    g.__earthpulseSpotDirectCache?.forEach((v) => {
      v.cachedAtMs = Date.now() - 35_000;
    });

    const res2 = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN")
    );
    const body2 = await res2.json();
    expect(body2.gold24k.price).toBe(100500);
    expect(body2.gold24k.updatedAt).toBe(tickTimestamps[1]);
    expect(retailCalls).toBe(1);

    // 4. Expire retail check window & fail retail upstream -> retains cached quote marked STALE (never substitutes Global Spot)
    failRetail = true;
    g.__earthpulseMarketCache?.forEach((v) => {
      v.cachedAtMs = Date.now() - 35_000;
    });
    g.__earthpulseSpotDirectCache?.forEach((v) => {
      v.cachedAtMs = Date.now() - 35_000;
    });
    if (g.__earthpulseRetailCache) {
      g.__earthpulseRetailCache.checkedAtMs = Date.now() - 10 * 60_000;
    }
    const res3 = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN")
    );
    const body3 = await res3.json();
    expect(body3.retailGold24k.price).toBe(132100);
    expect(body3.retailGold24k.statusBadge).toBe("STALE");
    expect(body3.gold24k.statusBadge).toBe("LIVE");

    // 5. Phase 15D audit: manual ?refresh=1 respects 5s cooldown, then bypasses 30s cache when elapsed
    spotTick = 0;
    const rapidRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&refresh=1")
    );
    const rapidBody = await rapidRes.json();
    expect(rapidBody.gold24k.price).toBe(100500); // blocked within 5s cooldown

    g.__earthpulseMarketCache?.forEach((v) => {
      v.cachedAtMs = Date.now() - 8_000; // >5s cooldown, <30s cache TTL
    });
    g.__earthpulseSpotDirectCache?.forEach((v) => {
      v.cachedAtMs = Date.now() - 8_000;
    });
    const manualRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&refresh=1")
    );
    const manualBody = await manualRes.json();
    expect(manualBody.gold24k.price).toBe(100000); // genuine re-fetch returned updated tick!

    const stripSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/MarketPulseStrip.tsx"),
      "utf8"
    );
    expect(stripSource).not.toContain("GLOBAL SPOT");
    expect(stripSource).toContain("City Est.");
    expect(stripSource).toContain("prevItem.price !== nextItem.price");
    expect(stripSource).not.toContain("<Sparkles className=\"h-2.5 w-2.5 motion-safe:animate-pulse\"");
  });

  it("Nebula Metals & India Petroleum edge cases: city mapping, 401/403/429 backoff, malformed payloads, unsupported cities & secret safety", async () => {
    // 1. Parser & city resolution unit tests
    expect(
      parseNebulaCitiesPayload({
        count: 4,
        cities: ["New Delhi", "Greater Mumbai", "Bangalore", "Chennai"],
      })
    ).toEqual(["New Delhi", "Greater Mumbai", "Bangalore", "Chennai"]);

    expect(
      resolveNebulaCityName("Mumbai", ["New Delhi", "Greater Mumbai", "Bangalore", "Chennai"])
    ).toBe("Greater Mumbai");
    expect(
      resolveNebulaCityName("Delhi", ["New Delhi", "Greater Mumbai", "Bangalore", "Chennai"])
    ).toBe("New Delhi");
    expect(
      resolveNebulaCityName("Bengaluru", ["New Delhi", "Greater Mumbai", "Bangalore", "Chennai"])
    ).toBe("Bangalore");
    expect(
      resolveNebulaCityName("Atlantis", ["New Delhi", "Greater Mumbai", "Bangalore", "Chennai"])
    ).toBeNull();

    expect(resolvePetroleumCitySlug("Delhi")).toEqual({ slug: "delhi", label: "Delhi" });
    expect(resolvePetroleumCitySlug("New Delhi")).toEqual({ slug: "delhi", label: "Delhi" });
    expect(resolvePetroleumCitySlug("Mumbai")).toEqual({ slug: "mumbai", label: "Mumbai" });
    expect(resolvePetroleumCitySlug("Bengaluru")).toBeNull();
    expect(resolvePetroleumCitySlug("Pune")).toBeNull();

    const parsedGold = parseNebulaGoldPayload({
      success: true,
      level: "retail",
      date: new Date().toISOString().slice(0, 10),
      city: "Chennai",
      prices: {
        gold24k: { priceFor10g: 132988, pricePerGram: 13299 },
        gold22k: { priceFor10g: 121818, pricePerGram: 12182 },
      },
      metadata: {
        gst_included: true,
        confidence: "high",
        last_verified_against_market_iso: "2026-12-07T07:30:00.050Z",
        source_details: { engine: { stale: false } },
      },
    });
    expect(parsedGold).toMatchObject({
      city: "Chennai",
      level: "retail",
      isCityScoped: true,
      gold24kPer10g: 132988,
      gold22kPer10g: 121818,
      gstIncluded: true,
      engineStale: false,
    });

    const parsedSilver = parseNebulaSilverPayload({
      success: true,
      level: "retail",
      date: new Date().toISOString().slice(0, 10),
      city: "Chennai",
      prices: {
        silver: { pricePerGram: 163.05, pricePerKg: 163049 },
      },
      metadata: {
        gst_included: true,
        confidence: "high",
        last_verified_against_market_iso: "2026-12-07T07:30:01.949Z",
      },
    });
    expect(parsedSilver).toMatchObject({
      level: "retail",
      isCityScoped: true,
      silverPerKg: 163049,
      gstIncluded: true,
    });

    // A `level=benchmark` payload reports `city: null` and must never be labelled city-specific.
    const benchmarkGold = parseNebulaGoldPayload({
      success: true,
      level: "benchmark",
      date: "2026-12-07",
      city: null,
      prices: { gold24k: { priceFor10g: 128899 }, gold22k: { priceFor10g: 118181 } },
      metadata: { gst_included: true, confidence: "high" },
    });
    expect(benchmarkGold).toMatchObject({
      level: "benchmark",
      isCityScoped: false,
      gold24kPer10g: 128899,
    });
    const benchmarkSilver = parseNebulaSilverPayload({
      success: true,
      level: "benchmark",
      date: "2026-12-07",
      city: null,
      prices: { silver: { pricePerKg: 153264 } },
      metadata: { gst_included: true, confidence: "high" },
    });
    expect(benchmarkSilver).toMatchObject({
      level: "benchmark",
      isCityScoped: false,
      silverPerKg: 153264,
    });

    expect(
      parseIndiaPetroleumCitiesPayload({
        success: true,
        data: [
          { slug: "delhi", name: "Delhi" },
          { slug: "mumbai", name: "Mumbai" },
        ],
      })
    ).toEqual(["Delhi", "Mumbai"]);

    const parsedPet = parseIndiaPetroleumLatestPayload({
      success: true,
      data: {
        date: "2026-12-04",
        petrol: { delhi: 102.12, mumbai: 111.21, atlantis: 55.5 },
        diesel: { delhi: 95.2, mumbai: -5 },
      },
      meta: {
        last_change: {
          petrol: { delhi: { date: "2026-05-25", from: 99.51, to: 102.12 } },
        },
        latest_fetched_at: "2026-12-04T07:56:52.145Z",
      },
    });
    expect(parsedPet.supportedCities).toEqual(["Delhi", "Mumbai"]);
    expect(parsedPet.byCity.get("new delhi")?.petrolChange).toBe(2.61);
    expect(parsedPet.byCity.get("mumbai")?.diesel).toBeNull(); // negative rejected

    // 2. 401 invalid NEBULA_API_KEY -> zero retries, explicit safe error, key never exposed
    process.env.NEBULA_API_KEY = "bad-nebula-key-never-leak";
    let nebulaAuthAttempts = 0;
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU/INR")) return jsonResponse({ currency: "INR", price: 311034.768, updatedAt: new Date().toISOString() });
      if (url.endsWith("/price/XAG/INR")) return jsonResponse({ currency: "INR", price: 4354.486752, updatedAt: new Date().toISOString() });
      if (url.includes("/metals/cities")) return jsonResponse({ count: 2, cities: ["Greater Mumbai", "Chennai"] });
      if (url.includes("nebulaapi.com")) {
        nebulaAuthAttempts += 1;
        return jsonResponse({ statusCode: 401, message: "Invalid API key" }, 401);
      }
      if (url.includes("india-petroleum-api.vercel.app/v1/prices/latest")) {
        return jsonResponse({
          success: true,
          data: { date: "2026-12-04", petrol: { mumbai: 111.21 }, diesel: { mumbai: 97.83 } },
          meta: { latest_fetched_at: new Date().toISOString() },
        });
      }
      return jsonResponse({}, 404);
    });

    const authRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Mumbai")
    );
    const authText = await authRes.text();
    expect(authText).not.toContain("bad-nebula-key-never-leak");
    const authBody = JSON.parse(authText);
    expect(authBody.gold24k.price).toBe(100000);
    expect(authBody.petrol.price).toBe(111.21); // keyless fuel continues independently!
    expect(authBody.retailGold24k.statusBadge).toBe("UNAVAILABLE");
    expect(authBody.retailGold24k.unavailableReason).toContain("Nebula Metals authentication failed");
    expect(nebulaAuthAttempts).toBe(2); // 1 gold + 1 silver, zero transient retries on 401

    // 3. 429 rate-limit on Nebula & India Petroleum -> enters cooldown cleanly without re-hitting upstream
    clearMarketPulseCaches();
    process.env.NEBULA_API_KEY = "rate-limit-nebula-key";
    let upstream429Hits = 0;
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU/INR")) return jsonResponse({ currency: "INR", price: 311034.768, updatedAt: new Date().toISOString() });
      if (url.endsWith("/price/XAG/INR")) return jsonResponse({ currency: "INR", price: 4354.486752, updatedAt: new Date().toISOString() });
      if (url.includes("nebulaapi.com") || url.includes("india-petroleum-api.vercel.app")) {
        if (!url.includes("/cities")) upstream429Hits += 1;
        return new Response(JSON.stringify({ error: "rate_limited" }), {
          status: 429,
          headers: { "Retry-After": "120", "Content-Type": "application/json" },
        });
      }
      return jsonResponse({}, 404);
    });

    const rlRes1 = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Chennai")
    );
    const rlBody1 = await rlRes1.json();
    expect(rlBody1.petrol.unavailableReason).toContain("429");
    expect(rlBody1.retailGold24k.unavailableReason).toContain("429");
    const countAfterFirst = upstream429Hits;

    const rlRes2 = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Kolkata")
    );
    const rlBody2 = await rlRes2.json();
    expect(rlBody2.petrol.unavailableReason).toContain("429");
    expect(rlBody2.retailGold24k.unavailableReason).toContain("429");
    expect(upstream429Hits).toBe(countAfterFirst);

    // 4. Malformed non-JSON upstream payload -> safe UNAVAILABLE without throwing 500 or inventing numbers
    clearMarketPulseCaches();
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU/INR")) return jsonResponse({ currency: "INR", price: 311034.768, updatedAt: new Date().toISOString() });
      if (url.endsWith("/price/XAG/INR")) return jsonResponse({ currency: "INR", price: 4354.486752, updatedAt: new Date().toISOString() });
      if (url.includes("nebulaapi.com") || url.includes("india-petroleum-api.vercel.app")) {
        return new Response("<html>bad gateway</html>", { status: 200 });
      }
      return jsonResponse({}, 404);
    });

    const malformedRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Mumbai")
    );
    expect(malformedRes.status).toBe(200);
    const malformedBody = await malformedRes.json();
    expect(malformedBody.gold24k.price).toBe(100000);
    expect(malformedBody.petrol.statusBadge).toBe("UNAVAILABLE");
    expect(malformedBody.petrol.price).toBeNull();
    expect(malformedBody.retailGold24k.statusBadge).toBe("UNAVAILABLE");
    expect(malformedBody.retailGold24k.price).toBeNull();

    // 5. 403 out of Nebula prepaid credits -> safe error & cooldown without retry storm
    clearMarketPulseCaches();
    process.env.NEBULA_API_KEY = "empty-credit-nebula-key";
    let noCreditCalls = 0;
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU/INR")) return jsonResponse({ currency: "INR", price: 311034.768, updatedAt: new Date().toISOString() });
      if (url.endsWith("/price/XAG/INR")) return jsonResponse({ currency: "INR", price: 4354.486752, updatedAt: new Date().toISOString() });
      if (url.includes("/metals/cities")) return jsonResponse({ count: 2, cities: ["Greater Mumbai", "Chennai"] });
      if (url.includes("nebulaapi.com")) {
        noCreditCalls += 1;
        return jsonResponse(
          {
            statusCode: 403,
            message: "API usage limit exceeded. You only have 0 credits remaining.",
            error: "Forbidden",
          },
          403
        );
      }
      return jsonResponse({}, 404);
    });

    const creditRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Mumbai")
    );
    const creditText = await creditRes.text();
    expect(creditText).not.toContain("empty-credit-nebula-key");
    const creditBody = JSON.parse(creditText);
    expect(creditBody.retailGold24k.unavailableReason).toContain("credits exhausted");
    expect(noCreditCalls).toBe(2);

    await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Chennai")
    );
    expect(noCreditCalls).toBe(2);
  });

  it("International Markets: serves France official keyless EUR fuel + country gold/silver estimates without India fallback", async () => {
    const parsedFr = parseFranceFuelPayload({
      total_count: 9836,
      results: [
        {
          diesel_eur: 2.0459,
          sp95_eur: 1.9865,
          diesel_updated: "2026-12-07T10:39:42+00:00",
          petrol_updated: "2026-12-07T10:39:43+00:00",
        },
      ],
    });
    expect(parsedFr).toMatchObject({
      petrolEur: 1.99,
      dieselEur: 2.05,
    });

    const spotIso = new Date().toISOString();
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU/EUR")) {
        return jsonResponse({ currency: "EUR", price: 3110.34768, updatedAt: spotIso }); // €1,000.00 / 10g
      }
      if (url.endsWith("/price/XAG/EUR")) {
        return jsonResponse({ currency: "EUR", price: 31.1034768, updatedAt: spotIso }); // €1,000.00 / kg
      }
      if (url.includes("data.economie.gouv.fr")) {
        return jsonResponse({
          total_count: 9836,
          results: [
            {
              diesel_eur: 2.05,
              sp95_eur: 1.99,
              diesel_updated: "2026-12-07T10:39:42+00:00",
              petrol_updated: "2026-12-07T10:39:43+00:00",
            },
          ],
        });
      }
      throw new Error(`Unexpected upstream call for FR: ${url}`);
    });

    const frRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=FR")
    );
    expect(frRes.status).toBe(200);
    const frBody = await frRes.json();
    expect(frBody.status).toBe("OK");
    expect(frBody.selectedCountryCode).toBe("FR");
    expect(frBody.selectedCurrencyCode).toBe("EUR");
    expect(frBody.fuelSupportedForCountry).toBe(true);
    expect(frBody.supportedCities).toEqual([]);
    expect(frBody.retailGold24k).toBeNull(); // never shows India rates
    expect(frBody.gold24k.currency).toBe("EUR");
    expect(frBody.gold24k.price).toBe(1000);
    expect(frBody.gold22k.price).toBeCloseTo(916.67, 2);
    expect(frBody.silver.price).toBe(1000);
    expect(frBody.petrol.price).toBe(1.99);
    expect(frBody.petrol.unitLabel).toBe("€ / L");
    expect(frBody.petrol.providerName).toBe("Prix Carburants (France)");
    expect(frBody.petrol.scope).toBe("NATIONAL_REFERENCE");
    expect(frBody.diesel.price).toBe(2.05);
  });

  it("labels a benchmark-only Nebula response as a national reference, never as city retail", async () => {
    process.env.NEBULA_API_KEY = "benchmark-nebula-key";
    const spotIso = new Date().toISOString();
    const today = spotIso.slice(0, 10);
    const nebulaUrls: string[] = [];

    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU/INR")) {
        return jsonResponse({ currency: "INR", price: 311034.768, updatedAt: spotIso });
      }
      if (url.endsWith("/price/XAG/INR")) {
        return jsonResponse({ currency: "INR", exchangeRate: 93.15, price: 4354.486752, updatedAt: spotIso });
      }
      if (url === "https://workspace.nebulaapi.com/metals/cities") {
        return jsonResponse({ count: 1, cities: ["New Delhi"] });
      }
      if (url.includes("/gold_price")) {
        nebulaUrls.push(url);
        return jsonResponse({
          success: true,
          level: "benchmark",
          date: today,
          city: null,
          prices: { gold24k: { priceFor10g: 128899 }, gold22k: { priceFor10g: 118181 } },
          metadata: {
            gst_included: true,
            confidence: "high",
            last_verified_against_market_iso: spotIso,
            source_details: { engine: { stale: false } },
          },
        });
      }
      if (url.includes("/silver_price")) {
        nebulaUrls.push(url);
        return jsonResponse({
          success: true,
          level: "benchmark",
          date: today,
          city: null,
          prices: { silver: { pricePerKg: 153264 } },
          metadata: {
            gst_included: true,
            confidence: "high",
            last_verified_against_market_iso: spotIso,
            source_details: { engine: { stale: false } },
          },
        });
      }
      if (url.includes("india-petroleum-api.vercel.app")) {
        return jsonResponse({ success: false }, 200);
      }
      return jsonResponse({}, 404);
    });

    const res = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    const body = await res.json();
    expect(body.retailGold24k.price).toBe(128899);
    expect(body.retailGold24k.scope).toBe("RETAIL_REFERENCE");
    expect(body.retailGold24k.city).toBeNull();
    expect(body.retailGold24k.scopeLabel).toBe("India national est.");
    expect(body.retailGold24k.sourceNote).toContain("India retail estimate");
    expect(body.retailGold24k.dataStatus).toBe("LATEST_PUBLISHED");
    expect(body.retailSilver.scope).toBe("RETAIL_REFERENCE");
    expect(nebulaUrls.length).toBe(2);
    expect(nebulaUrls.every((url) => url.includes("level=retail"))).toBe(true);
  });

  it("keeps unchanged daily fuel prices but marks them STALE from publication/refresh age", async () => {
    process.env.NEBULA_API_KEY = "";
    const spotIso = new Date().toISOString();
    const staleSourceIso = new Date(Date.now() - 5 * 24 * 3_600_000).toISOString();
    const staleDate = staleSourceIso.slice(0, 10);

    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU/INR")) {
        return jsonResponse({ currency: "INR", price: 311034.768, updatedAt: spotIso });
      }
      if (url.endsWith("/price/XAG/INR")) {
        return jsonResponse({ currency: "INR", exchangeRate: 93.15, price: 4354.486752, updatedAt: spotIso });
      }
      if (url === "https://india-petroleum-api.vercel.app/v1/cities") {
        return jsonResponse({ success: true, data: [{ slug: "delhi", name: "Delhi" }] });
      }
      if (url === "https://india-petroleum-api.vercel.app/v1/prices/latest") {
        return jsonResponse({
          success: true,
          data: {
            date: staleDate,
            petrol: { delhi: 102.12 },
            diesel: { delhi: 95.2 },
          },
          meta: {
            last_change: {
              petrol: { delhi: { date: "2026-05-25", from: 102.12, to: 102.12 } },
              diesel: { delhi: { date: "2026-05-25", from: 95.2, to: 95.2 } },
            },
            source_posted_date: staleDate,
            latest_fetched_at: staleSourceIso,
          },
        });
      }
      return jsonResponse({}, 404);
    });

    const res = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    const body = await res.json();
    expect(body.petrol.price).toBe(102.12);
    expect(body.diesel.price).toBe(95.2);
    expect(body.petrol.statusBadge).toBe("STALE");
    expect(body.petrol.freshnessLabel).toBe("Stale");
    expect(body.petrol.dataDate).toBe(staleDate);
    // Zero change is valid data, and its revision date is surfaced separately from the data date.
    expect(body.petrol.change).toBe(0);
    expect(body.petrol.changeDate).toBe("2026-05-25");
    expect(body.petrol.providerName).toBe("India Petroleum API (PPAC-sourced)");
    expect(body.petrol.dataStatus).toBe("STALE");
    expect(body.groups.fuel.stale).toBe(true);
    expect(body.groups.fuel.dataStatus).toBe("STALE");
  });

  it("never labels a spot quote LIVE when its timestamp is missing or older than the spot threshold", async () => {
    process.env.NEBULA_API_KEY = "";
    const xauPrice = 311034.768;
    const xagPrice = 4354.486752;

    // 1. Successful response with no provider timestamp -> LATEST_PUBLISHED, not LIVE.
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU/INR")) {
        return jsonResponse({ currency: "INR", price: xauPrice });
      }
      if (url.endsWith("/price/XAG/INR")) {
        return jsonResponse({ currency: "INR", exchangeRate: 93.15, price: xagPrice });
      }
      return jsonResponse({}, 404);
    });

    const missingRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    const missingBody = await missingRes.json();
    expect(missingBody.gold24k.statusBadge).toBe("LATEST_PUBLISHED");
    expect(missingBody.gold24k.dataStatus).toBe("LATEST_PUBLISHED");
    expect(missingBody.silver.statusBadge).toBe("LATEST_PUBLISHED");
    expect(missingBody.groups.metals.statusBadge).toBe("LATEST_PUBLISHED");

    // 2. Timestamp older than the 15-minute spot threshold -> STALE.
    clearMarketPulseCaches();
    const oldSpotIso = new Date(Date.now() - 60 * 60_000).toISOString();
    setMarketFetchImplForTest(async (input) => {
      const url = String(input);
      if (url.endsWith("/price/XAU/INR")) {
        return jsonResponse({ currency: "INR", price: xauPrice, updatedAt: oldSpotIso });
      }
      if (url.endsWith("/price/XAG/INR")) {
        return jsonResponse({ currency: "INR", exchangeRate: 93.15, price: xagPrice, updatedAt: oldSpotIso });
      }
      return jsonResponse({}, 404);
    });

    const staleRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    const staleBody = await staleRes.json();
    expect(staleBody.gold24k.statusBadge).toBe("STALE");
    expect(staleBody.gold24k.freshnessLabel).toBe("Stale");
    expect(staleBody.silver.statusBadge).toBe("STALE");
  });

  it("never serves stale fallback fuel with a live badge after a total refresh failure", async () => {
    process.env.NEBULA_API_KEY = "";
    const nowIso = new Date().toISOString();
    let failUpstream = false;

    setMarketFetchImplForTest(async (input) => {
      if (failUpstream) return jsonResponse({ error: "down" }, 503);
      const url = String(input);
      if (url.endsWith("/price/XAU/INR")) {
        return jsonResponse({ currency: "INR", price: 311034.768, updatedAt: nowIso });
      }
      if (url.endsWith("/price/XAG/INR")) {
        return jsonResponse({ currency: "INR", exchangeRate: 93.15, price: 4354.486752, updatedAt: nowIso });
      }
      if (url === "https://india-petroleum-api.vercel.app/v1/cities") {
        return jsonResponse({ success: true, data: [{ slug: "delhi", name: "Delhi" }] });
      }
      if (url === "https://india-petroleum-api.vercel.app/v1/prices/latest") {
        return jsonResponse({
          success: true,
          data: {
            date: nowIso.slice(0, 10),
            petrol: { delhi: 102.12 },
            diesel: { delhi: 95.2 },
          },
          meta: {
            source_posted_date: nowIso.slice(0, 10),
            latest_fetched_at: nowIso,
          },
        });
      }
      return jsonResponse({}, 404);
    });

    const okRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    const okBody = await okRes.json();
    expect(okBody.petrol.price).toBe(102.12);
    expect(okBody.petrol.statusBadge).toBe("LATEST_PUBLISHED");

    // Expire only the outer market cache; clear every provider-level cache so the
    // refresh has nothing fresh to serve and must use the stale-fallback body.
    const g = globalThis as unknown as {
      __earthpulseMarketCache?: Map<string, { cachedAtMs: number }>;
      __earthpulseSpotBaseCache?: unknown;
      __earthpulseFxCache?: unknown;
      __earthpulseSpotDirectCache?: Map<string, unknown>;
      __earthpulseSpotMetalsCache?: Map<string, unknown>;
      __earthpulsePetroleumFuelCache?: unknown;
    };
    g.__earthpulseMarketCache?.forEach((entry) => {
      entry.cachedAtMs = Date.now() - 20 * 60_000;
    });
    g.__earthpulseSpotBaseCache = null;
    g.__earthpulseFxCache = null;
    g.__earthpulseSpotDirectCache?.clear();
    g.__earthpulseSpotMetalsCache?.clear();
    g.__earthpulsePetroleumFuelCache = null;

    failUpstream = true;
    const staleRes = await getMarketPulseRoute(
      new NextRequest("http://localhost:3000/api/v1/market/pulse?country=IN&city=Delhi")
    );
    expect(staleRes.status).toBe(200);
    const staleBody = await staleRes.json();
    expect(staleBody.stale).toBe(true);
    expect(staleBody.petrol.price).toBe(102.12);
    expect(staleBody.petrol.statusBadge).toBe("STALE");
    expect(staleBody.petrol.dataStatus).toBe("STALE");
    expect(staleBody.petrol.freshnessLabel).toBe("Stale");
    expect(staleBody.diesel.price).toBe(95.2);
    expect(staleBody.diesel.statusBadge).toBe("STALE");
    expect(staleBody.gold24k.statusBadge).toBe("STALE");
    expect(staleBody.groups.fuel.statusBadge).toBe("STALE");
  });
});

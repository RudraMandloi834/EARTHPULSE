import { afterEach, describe, expect, it, vi } from "vitest";
import {
  clearExchangeRateCaches,
  EXCHANGE_RATE_CACHE_TTL_MS,
  getCurrencyRate,
} from "./exchangeRates";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

const NOW_MS = 1_800_000_000_000;
const LAST_UPDATE_UNIX = NOW_MS / 1000 - 3600;
const NEXT_UPDATE_UNIX = LAST_UPDATE_UNIX + 24 * 60 * 60;

function providerPayload(rates: Record<string, number>) {
  return {
    result: "success",
    provider: "https://www.exchangerate-api.com",
    base_code: "INR",
    time_last_update_unix: LAST_UPDATE_UNIX,
    time_next_update_unix: NEXT_UPDATE_UNIX,
    rates: { INR: 1, ...rates },
  };
}

function providerFetch(payload: unknown) {
  return vi.fn(async () => jsonResponse(payload));
}

const BASE_OPTIONS = { nowMs: NOW_MS };

describe("INR exchange-rate intelligence", () => {
  afterEach(() => {
    clearExchangeRateCaches();
    vi.restoreAllMocks();
  });

  it("returns the exact INR identity without calling the provider", async () => {
    const fetchImpl = vi.fn(async () => {
      throw new Error("provider must not be called for INR");
    });
    const rate = await getCurrencyRate("inr", "IN", {
      ...BASE_OPTIONS,
      fetchImpl,
    });

    expect(fetchImpl).not.toHaveBeenCalled();
    expect(rate.status).toBe("LIVE");
    expect(rate.updateFrequency).toBe("IDENTITY");
    expect(rate.inrPerUnit).toBe(1);
    expect(rate.inrPer10).toBe(10);
    expect(rate.inrPer100).toBe(100);
    expect(rate.currency.code).toBe("INR");
  });

  it("derives INR per unit from the provider quote and labels daily data DELAYED", async () => {
    const fetchImpl = providerFetch(providerPayload({ USD: 0.01 }));
    const rate = await getCurrencyRate("USD", "US", {
      ...BASE_OPTIONS,
      fetchImpl,
    });

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    expect(rate.status).toBe("DELAYED");
    expect(rate.updateFrequency).toBe("DAILY");
    expect(rate.inrPerUnit).toBeCloseTo(100, 8);
    expect(rate.inrPer10).toBeCloseTo(1000, 8);
    expect(rate.inrPer100).toBeCloseTo(10000, 8);
    expect(rate.quoteTimestamp).toBe(
      new Date(LAST_UPDATE_UNIX * 1000).toISOString()
    );
    expect(rate.lastSuccessfulUpdate).toBe(new Date(NOW_MS).toISOString());
    expect(rate.provider).toContain("ExchangeRate-API");
    expect(rate.attribution).toMatch(/ExchangeRate-API/);
  });

  it("returns Rate Unavailable for a currency the provider does not quote", async () => {
    const fetchImpl = providerFetch(providerPayload({ USD: 0.01 }));
    const rate = await getCurrencyRate("KPW", "KP", {
      ...BASE_OPTIONS,
      fetchImpl,
    });

    expect(rate.status).toBe("UNAVAILABLE");
    expect(rate.inrPerUnit).toBeNull();
    expect(rate.warnings.join(" ")).toMatch(/does not publish a verified INR quote/i);
  });

  it("returns UNAVAILABLE when the provider fails and no verified cache exists", async () => {
    const fetchImpl = vi.fn(async () => {
      throw new Error("network down");
    });
    const rate = await getCurrencyRate("USD", "US", {
      ...BASE_OPTIONS,
      fetchImpl,
    });

    expect(rate.status).toBe("UNAVAILABLE");
    expect(rate.inrPerUnit).toBeNull();
    expect(rate.quoteTimestamp).toBeNull();
    expect(rate.warnings.join(" ")).toMatch(/no verified INR quote/i);
  });

  it("reuses a fresh shared snapshot across currency lookups", async () => {
    const fetchImpl = providerFetch(providerPayload({ USD: 0.01, JPY: 0.5 }));
    await getCurrencyRate("USD", "US", { ...BASE_OPTIONS, fetchImpl });
    const jpy = await getCurrencyRate("JPY", "JP", {
      ...BASE_OPTIONS,
      fetchImpl,
      nowMs: NOW_MS + 60_000,
    });

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    expect(jpy.inrPerUnit).toBeCloseTo(2, 8);
    expect(jpy.cached).toBe(true);
    expect(jpy.status).toBe("DELAYED");
  });

  it("computes previous-quote change only from verified snapshots", async () => {
    await getCurrencyRate("USD", "US", {
      ...BASE_OPTIONS,
      fetchImpl: providerFetch(providerPayload({ USD: 0.01 })),
    });

    const refreshed = await getCurrencyRate("USD", "US", {
      ...BASE_OPTIONS,
      fetchImpl: providerFetch(providerPayload({ USD: 0.0125 })),
      nowMs: NOW_MS + EXCHANGE_RATE_CACHE_TTL_MS + 60_000,
    });

    expect(refreshed.inrPerUnit).toBeCloseTo(80, 8);
    expect(refreshed.previousInrPerUnit).toBeCloseTo(100, 8);
    expect(refreshed.changeDirection).toBe("DOWN");
    expect(refreshed.changePercent).toBeCloseTo(-20, 8);
  });

  it("serves the last verified snapshot as STALE when a refresh fails", async () => {
    await getCurrencyRate("USD", "US", {
      ...BASE_OPTIONS,
      fetchImpl: providerFetch(providerPayload({ USD: 0.01 })),
    });

    const stale = await getCurrencyRate("USD", "US", {
      ...BASE_OPTIONS,
      fetchImpl: vi.fn(async () => {
        throw new Error("network down");
      }),
      nowMs: NOW_MS + EXCHANGE_RATE_CACHE_TTL_MS + 60_000,
    });

    expect(stale.status).toBe("STALE");
    expect(stale.cached).toBe(true);
    expect(stale.stale).toBe(true);
    expect(stale.inrPerUnit).toBeCloseTo(100, 8);
    expect(stale.warnings.join(" ")).toMatch(/last verified cached quote/i);
  });

  it("deduplicates concurrent requests into one provider call", async () => {
    const deferred: { resolve: ((response: Response) => void) | null } = {
      resolve: null,
    };
    const fetchImpl = vi.fn(
      () =>
        new Promise<Response>((resolve) => {
          deferred.resolve = resolve;
        })
    );

    const first = getCurrencyRate("USD", "US", { ...BASE_OPTIONS, fetchImpl });
    const second = getCurrencyRate("JPY", "JP", { ...BASE_OPTIONS, fetchImpl });

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    if (!deferred.resolve) throw new Error("fetch resolver was not created");
    deferred.resolve(jsonResponse(providerPayload({ USD: 0.01, JPY: 0.5 })));

    const [usd, jpy] = await Promise.all([first, second]);
    expect(usd.inrPerUnit).toBeCloseTo(100, 8);
    expect(jpy.inrPerUnit).toBeCloseTo(2, 8);
  });

  it("rejects a malformed provider payload without fabricating rates", async () => {
    const rate = await getCurrencyRate("USD", "US", {
      ...BASE_OPTIONS,
      fetchImpl: providerFetch({ result: "success", base_code: "INR" }),
    });

    expect(rate.status).toBe("UNAVAILABLE");
    expect(rate.inrPerUnit).toBeNull();
  });

  it("ignores non-finite or non-numeric provider values", async () => {
    const rate = await getCurrencyRate("USD", "US", {
      ...BASE_OPTIONS,
      fetchImpl: providerFetch({
        ...providerPayload({ USD: 0.01 }),
        rates: { INR: 1, USD: "0.01", JPY: Number.POSITIVE_INFINITY, EUR: 0.02 },
      }),
    });

    expect(rate.status).toBe("UNAVAILABLE");
    expect(rate.inrPerUnit).toBeNull();
  });
});

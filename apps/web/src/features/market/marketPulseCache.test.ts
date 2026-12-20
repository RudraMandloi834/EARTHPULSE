import { afterEach, beforeEach, describe, expect, it } from "vitest";
import {
  buildMarketScopeKey,
  clearMarketPulseSnapshotsForTest,
  MARKET_SNAPSHOT_STALE_AFTER_MS,
  MARKET_SNAPSHOT_STORAGE_PREFIX,
  MARKET_SNAPSHOT_TTL_MS,
  readMarketPulseSnapshot,
  writeMarketPulseSnapshot,
} from "./marketPulseCache";
import type { MarketPulseResponseDto } from "./marketPulseTypes";

class MemoryStorage implements Storage {
  private map = new Map<string, string>();
  get length() {
    return this.map.size;
  }
  clear() {
    this.map.clear();
  }
  getItem(key: string) {
    return this.map.has(key) ? this.map.get(key)! : null;
  }
  key(index: number) {
    return Array.from(this.map.keys())[index] ?? null;
  }
  removeItem(key: string) {
    this.map.delete(key);
  }
  setItem(key: string, value: string) {
    this.map.set(key, String(value));
  }
}

const item = (price: number, scope: "NATIONAL_REFERENCE" | "UNAVAILABLE" = "NATIONAL_REFERENCE") =>
  ({
    id: "gold_24k",
    label: "Gold 24K",
    subLabel: null,
    unitLabel: "/g",
    currency: "INR",
    price: scope === "UNAVAILABLE" ? null : price,
    change: null,
    changePercent: null,
    scope,
    city: null,
    updatedAt: null,
    freshnessLabel: scope === "UNAVAILABLE" ? "Unavailable" : "Latest rates",
    history: [],
    providerName: null,
  }) as MarketPulseResponseDto["gold24k"];

function makeResponse(overrides: Partial<MarketPulseResponseDto> = {}): MarketPulseResponseDto {
  return {
    status: "OK",
    selectedCountryCode: "IN",
    selectedCountryName: "India",
    selectedCurrencyCode: "INR",
    selectedCurrencySymbol: "₹",
    currencySupportedForCountry: true,
    fxRateFromUsd: 1,
    fxUpdatedAt: null,
    spotUpdatedAt: null,
    fuelSupportedForCountry: true,
    supportedCountries: [],
    selectedCity: null,
    defaultCity: "New Delhi",
    supportedCities: [],
    gold24k: item(7200),
    gold22k: item(6600),
    silver: item(90),
    retailGold24k: null,
    retailGold22k: null,
    retailSilver: null,
    petrol: item(95),
    diesel: item(88),
    crudeOil: null,
    groups: {
      metals: {
        updatedAt: null,
        freshnessLabel: "Latest rates",
        stale: false,
        providerName: "test",
        providerConfigured: true,
      },
      retailMetals: null,
      fuel: {
        updatedAt: null,
        freshnessLabel: "Latest rates",
        stale: false,
        providerName: "test",
        providerConfigured: true,
      },
    },
    attributions: [],
    stale: false,
    notice: null,
    generatedAt: "2026-12-20T10:00:00.000Z",
    ...overrides,
  };
}

describe("marketPulseCache", () => {
  let storage: MemoryStorage;

  beforeEach(() => {
    storage = new MemoryStorage();
    (globalThis as unknown as { window?: { sessionStorage: Storage } }).window = {
      sessionStorage: storage,
    };
    clearMarketPulseSnapshotsForTest();
  });

  afterEach(() => {
    clearMarketPulseSnapshotsForTest();
    delete (globalThis as unknown as { window?: unknown }).window;
  });

  it("normalizes scope keys and round-trips a fresh raw response", () => {
    expect(buildMarketScopeKey(" in ", "Bangalore")).toBe("IN::bengaluru");
    const now = 1_000_000;
    const response = makeResponse();
    writeMarketPulseSnapshot("IN", "", response, now);

    const restored = readMarketPulseSnapshot("in", "", now + 5_000);
    expect(restored).not.toBeNull();
    expect(restored!.stale).toBe(false);
    expect(restored!.ageMs).toBe(5_000);
    expect(restored!.data.gold24k.price).toBe(7200);
    expect(restored!.data.stale).toBe(false);
  });

  it("marks snapshots stale after the freshness window without mutating stored data", () => {
    const now = 2_000_000;
    writeMarketPulseSnapshot("IN", "", makeResponse(), now);

    const restored = readMarketPulseSnapshot(
      "IN",
      "",
      now + MARKET_SNAPSHOT_STALE_AFTER_MS + 1
    );
    expect(restored).not.toBeNull();
    expect(restored!.stale).toBe(true);
    expect(restored!.data.stale).toBe(true);

    const fresh = readMarketPulseSnapshot("IN", "", now + 1_000);
    expect(fresh!.data.stale).toBe(false);
  });

  it("drops snapshots older than the bounded TTL", () => {
    const now = 3_000_000;
    writeMarketPulseSnapshot("IN", "", makeResponse(), now);

    expect(
      readMarketPulseSnapshot("IN", "", now + MARKET_SNAPSHOT_TTL_MS + 1)
    ).toBeNull();
  });

  it("rejects malformed payloads and corrupt persisted entries", () => {
    writeMarketPulseSnapshot("IN", "", { broken: true } as unknown as MarketPulseResponseDto);
    expect(readMarketPulseSnapshot("IN", "")).toBeNull();

    const scopeKey = buildMarketScopeKey("IN", "");
    storage.setItem(`${MARKET_SNAPSHOT_STORAGE_PREFIX}${scopeKey}`, "{not-json");
    expect(readMarketPulseSnapshot("IN", "")).toBeNull();
  });

  it("restores a persisted snapshot from sessionStorage when memory is empty", () => {
    const now = 4_000_000;
    const scopeKey = buildMarketScopeKey("US", "New York");
    storage.setItem(
      `${MARKET_SNAPSHOT_STORAGE_PREFIX}${scopeKey}`,
      JSON.stringify({ savedAt: now, data: makeResponse({ selectedCountryCode: "US" }) })
    );

    const restored = readMarketPulseSnapshot("US", "New York", now + 1_000);
    expect(restored).not.toBeNull();
    expect(restored!.data.selectedCountryCode).toBe("US");
    expect(restored!.stale).toBe(false);
  });

  it("survives storage quota errors without losing the in-memory snapshot", () => {
    storage.setItem = () => {
      throw new Error("quota exceeded");
    };
    const now = 5_000_000;
    writeMarketPulseSnapshot("IN", "", makeResponse(), now);

    const restored = readMarketPulseSnapshot("IN", "", now + 1_000);
    expect(restored).not.toBeNull();
    expect(restored!.data.gold24k.price).toBe(7200);
  });
});

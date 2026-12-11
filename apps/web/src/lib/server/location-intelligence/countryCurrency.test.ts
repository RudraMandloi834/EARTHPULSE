import { describe, expect, it } from "vitest";
import {
  CURRENCIES,
  COUNTRY_CURRENCIES,
  getCountryName,
  getFlagEmoji,
  InvalidCountryCodeError,
  normalizeCountryCode,
  normalizeCurrencyCode,
  resolveCountryCurrency,
} from "./countryCurrency";

// Local helper kept in the test file to exercise the exported normalizer.
function bulkNormalizeForTest(codes: string[]): string[] {
  return codes.map((code) => normalizeCountryCode(code));
}

describe("country → ISO 4217 currency mapping", () => {
  it("maps major countries without inferring from proximity or language", () => {
    expect(resolveCountryCurrency("in").primaryCurrency).toMatchObject({
      code: "INR",
      name: "Indian Rupee",
      symbol: "₹",
    });
    expect(resolveCountryCurrency("US").primaryCurrency?.code).toBe("USD");
    expect(resolveCountryCurrency("gb").primaryCurrency?.code).toBe("GBP");
    expect(resolveCountryCurrency("JP").primaryCurrency?.code).toBe("JPY");
    expect(resolveCountryCurrency("de").primaryCurrency?.code).toBe("EUR");
  });

  it("returns country identity, flag, and primary currency", () => {
    const india = resolveCountryCurrency("IN");
    expect(india.status).toBe("OK");
    expect(india.countryName).toBe("India");
    expect(india.flag).toBe("🇮🇳");
    expect(india.ambiguous).toBe(false);
    expect(india.currencies).toHaveLength(1);
  });

  it("flags multi-currency countries and keeps every verified legal tender", () => {
    const bhutan = resolveCountryCurrency("BT");
    expect(bhutan.ambiguous).toBe(true);
    expect(bhutan.primaryCurrency?.code).toBe("BTN");
    expect(bhutan.currencies.map((currency) => currency.code)).toEqual(["BTN", "INR"]);
    expect(bhutan.note).toMatch(/legal tender/i);

    const panama = resolveCountryCurrency("PA");
    expect(panama.ambiguous).toBe(true);
    expect(panama.currencies.map((currency) => currency.code)).toEqual(["PAB", "USD"]);
  });

  it("reflects recent currency changes", () => {
    expect(resolveCountryCurrency("BG").primaryCurrency?.code).toBe("EUR");
    expect(resolveCountryCurrency("CW").primaryCurrency?.code).toBe("XCG");
    expect(resolveCountryCurrency("SX").primaryCurrency?.code).toBe("XCG");
    expect(resolveCountryCurrency("SL").primaryCurrency?.code).toBe("SLE");
    expect(resolveCountryCurrency("ZW").primaryCurrency?.code).toBe("ZWG");
    expect(resolveCountryCurrency("XK").primaryCurrency?.code).toBe("EUR");
  });

  it("returns UNSUPPORTED_COUNTRY instead of inventing a currency", () => {
    const antarctica = resolveCountryCurrency("AQ");
    expect(antarctica.status).toBe("UNSUPPORTED_COUNTRY");
    expect(antarctica.primaryCurrency).toBeNull();
    expect(antarctica.currencies).toHaveLength(0);
    expect(antarctica.note).toMatch(/no official currency/i);
  });

  it("rejects malformed country and currency codes", () => {
    expect(() => normalizeCountryCode("USA")).toThrow(InvalidCountryCodeError);
    expect(() => normalizeCountryCode("1X")).toThrow(InvalidCountryCodeError);
    expect(() => normalizeCountryCode(null)).toThrow(InvalidCountryCodeError);
    expect(() => normalizeCurrencyCode("US")).toThrow();
    expect(() => normalizeCurrencyCode("USDD")).toThrow();
  });

  it("every mapped country currency has a deterministic definition", () => {
    const missing: string[] = [];
    for (const codes of Object.values(COUNTRY_CURRENCIES)) {
      for (const code of codes) {
        if (!CURRENCIES[code]) missing.push(code);
      }
    }
    expect(missing).toEqual([]);
  });

  it("derives regional-indicator flags and country names safely", () => {
    expect(getFlagEmoji("IN")).toBe("🇮🇳");
    expect(getFlagEmoji("us")).toBe("🇺🇸");
    expect(getFlagEmoji("USA")).toBeNull();
    expect(getCountryName("IN")).toBe("India");
    expect(getCountryName("XK")).toBe("Kosovo");
  });

  it("accepts lowercase and whitespace around well-formed codes", () => {
    expect(bulkNormalizeForTest([" in ", "gb"])).toEqual(["IN", "GB"]);
  });
});

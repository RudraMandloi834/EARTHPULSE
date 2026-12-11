export type MarketInstrumentId =
  | "gold_24k"
  | "gold_22k"
  | "silver"
  | "gold_24k_retail"
  | "gold_22k_retail"
  | "silver_retail"
  | "petrol"
  | "diesel"
  | "crude_oil";

export type MarketPriceScope =
  | "CITY"
  | "NATIONAL_REFERENCE"
  | "RETAIL_REFERENCE"
  | "UNAVAILABLE";

export type MarketFreshnessLabel =
  | "Latest rates"
  | "Updated today"
  | "Stale"
  | "Unavailable";

export type MarketStatusBadge =
  | "LIVE"
  | "CACHED"
  | "LATEST_PUBLISHED"
  | "STALE"
  | "UNAVAILABLE";

export type MarketDataStatus =
  | "LIVE"
  | "CACHED"
  | "LATEST_PUBLISHED"
  | "STALE"
  | "UNAVAILABLE";

export interface MarketHistoryPoint {
  timestamp: string;
  price: number;
}

export interface MarketPriceItemDto {
  id: MarketInstrumentId;
  label: string;
  subLabel: string | null;
  unitLabel: string;
  unit?: string | null;
  currency: string;
  price: number | null;
  change: number | null;
  changePercent: number | null;
  scope: MarketPriceScope;
  city: string | null;
  updatedAt: string | null;
  dataDate?: string | null;
  /** Date of the last actual price revision, when the source exposes it (fuel). */
  changeDate?: string | null;
  freshnessLabel: MarketFreshnessLabel;
  statusBadge?: MarketStatusBadge;
  dataStatus?: MarketDataStatus;
  confidence?: string | null;
  purityNote?: string | null;
  sourceNote?: string | null;
  scopeLabel?: string | null;
  gstIncluded?: boolean | null;
  makingChargesIncluded?: boolean | null;
  history: MarketHistoryPoint[];
  providerName: string | null;
  source?: string | null;
  unavailableReason?: string | null;
}

export interface MarketGroupFreshnessDto {
  updatedAt: string | null;
  freshnessLabel: MarketFreshnessLabel;
  statusBadge?: MarketStatusBadge;
  dataStatus?: MarketDataStatus;
  stale: boolean;
  providerName: string;
  source?: string;
  providerConfigured: boolean;
}

export interface MarketAttributionLinkDto {
  name: string;
  url: string;
  note?: string;
}

export interface MarketCountryOption {
  code: string;
  name: string;
  currencyCode: string | null;
  currencySymbol: string | null;
  currencySupported: boolean;
  fuelSupported: boolean;
}

export const DEFAULT_MARKET_COUNTRY_CODE = "IN";

export const MARKET_COUNTRIES: MarketCountryOption[] = [
  { code: "IN", name: "India", currencyCode: "INR", currencySymbol: "₹", currencySupported: true, fuelSupported: true },
  { code: "US", name: "United States", currencyCode: "USD", currencySymbol: "$", currencySupported: true, fuelSupported: false },
  { code: "GB", name: "United Kingdom", currencyCode: "GBP", currencySymbol: "£", currencySupported: true, fuelSupported: false },
  { code: "AE", name: "United Arab Emirates", currencyCode: "AED", currencySymbol: "AED", currencySupported: true, fuelSupported: false },
  { code: "SG", name: "Singapore", currencyCode: "SGD", currencySymbol: "S$", currencySupported: true, fuelSupported: false },
  { code: "JP", name: "Japan", currencyCode: "JPY", currencySymbol: "¥", currencySupported: true, fuelSupported: false },
  { code: "DE", name: "Germany", currencyCode: "EUR", currencySymbol: "€", currencySupported: true, fuelSupported: false },
  { code: "AU", name: "Australia", currencyCode: "AUD", currencySymbol: "A$", currencySupported: true, fuelSupported: false },
  { code: "CA", name: "Canada", currencyCode: "CAD", currencySymbol: "C$", currencySupported: true, fuelSupported: false },
  { code: "FR", name: "France", currencyCode: "EUR", currencySymbol: "€", currencySupported: true, fuelSupported: true },
];

export interface MarketPulseResponseDto {
  status: "OK" | "PARTIAL" | "UNAVAILABLE";
  selectedCountryCode: string;
  selectedCountryName: string;
  selectedCurrencyCode: string | null;
  selectedCurrencySymbol: string | null;
  currencySupportedForCountry: boolean;
  fxRateFromUsd: number | null;
  fxUpdatedAt: string | null;
  spotUpdatedAt: string | null;
  fuelSupportedForCountry: boolean;
  supportedCountries: MarketCountryOption[];
  selectedCity: string | null;
  defaultCity: string | null;
  /** True when no location/city was supplied and `selectedCity` fell back to `defaultCity`. */
  selectedCityIsDefault?: boolean;
  supportedCities: string[];
  gold24k: MarketPriceItemDto;
  gold22k: MarketPriceItemDto;
  silver: MarketPriceItemDto;
  retailGold24k: MarketPriceItemDto | null;
  retailGold22k: MarketPriceItemDto | null;
  retailSilver: MarketPriceItemDto | null;
  petrol: MarketPriceItemDto;
  diesel: MarketPriceItemDto;
  crudeOil: MarketPriceItemDto | null;
  groups: {
    metals: MarketGroupFreshnessDto;
    retailMetals: MarketGroupFreshnessDto | null;
    fuel: MarketGroupFreshnessDto;
  };
  attributions: MarketAttributionLinkDto[];
  stale: boolean;
  notice: string | null;
  generatedAt: string;
}

/**
 * Resolves a requested country code or name against supported Market Pulse countries,
 * defaulting to India ("IN") when omitted and returning null for unrecognized codes.
 */
export function resolveMarketCountry(rawCountry?: string | null): MarketCountryOption {
  const cleaned = (rawCountry || "").trim();
  if (!cleaned) {
    return MARKET_COUNTRIES[0]!;
  }
  const upper = cleaned.toUpperCase();
  const byCode = MARKET_COUNTRIES.find((c) => c.code === upper);
  if (byCode) return byCode;

  const lower = cleaned.toLowerCase();
  const byName = MARKET_COUNTRIES.find((c) => c.name.toLowerCase() === lower);
  if (byName) return byName;

  if (lower === "uk" || lower === "britain") {
    return MARKET_COUNTRIES.find((c) => c.code === "GB")!;
  }
  if (lower === "usa" || lower === "u.s.") {
    return MARKET_COUNTRIES.find((c) => c.code === "US")!;
  }
  if (lower === "uae") {
    return MARKET_COUNTRIES.find((c) => c.code === "AE")!;
  }

  return {
    code: upper.slice(0, 8),
    name: cleaned,
    currencyCode: null,
    currencySymbol: null,
    currencySupported: false,
    fuelSupported: false,
  };
}

export function filterMarketCountries(
  countries: readonly MarketCountryOption[],
  query: string
): MarketCountryOption[] {
  const q = query.trim().toLowerCase();
  if (!q) return [...countries];
  return countries.filter(
    (c) =>
      c.name.toLowerCase().includes(q) ||
      c.code.toLowerCase().includes(q) ||
      (c.currencyCode ? c.currencyCode.toLowerCase().includes(q) : false)
  );
}

export const TROY_OUNCE_IN_GRAMS = 31.1034768;

/**
 * Frontend preference helper: selects Bengaluru (including common Bangalore alias) only when
 * present in the provider's valid supported city list; otherwise selects the first valid
 * supported city. Note: the server does NOT use this when no city is requested — it falls
 * back to its disclosed `defaultCity` (Delhi) and sets `selectedCityIsDefault`.
 */
export function selectDefaultMarketCity(supportedCities: readonly string[]): string {
  const cleaned = supportedCities
    .map((c) => c.trim())
    .filter((c) => c.length > 0);
  if (cleaned.length === 0) return "Bengaluru";

  const exactBengaluru = cleaned.find((c) => c.toLowerCase() === "bengaluru");
  if (exactBengaluru) return exactBengaluru;

  const aliasBangalore = cleaned.find((c) => c.toLowerCase() === "bangalore");
  if (aliasBangalore) return aliasBangalore;

  return cleaned[0]!;
}

/**
 * Resolves city-filter matches case-insensitively with Bengaluru <-> Bangalore equivalence.
 */
export function filterSupportedMarketCities(
  supportedCities: readonly string[],
  query: string
): string[] {
  const q = query.trim().toLowerCase();
  if (!q) return [...supportedCities];
  return supportedCities.filter((city) => {
    const lower = city.toLowerCase();
    if (lower.includes(q)) return true;
    if (lower === "bengaluru" && "bangalore".includes(q)) return true;
    if (lower === "bangalore" && "bengaluru".includes(q)) return true;
    return false;
  });
}

/**
 * Formats Indian Rupee prices cleanly without inventing decimals or currency symbols.
 */
export function formatInrPrice(
  value: number | null | undefined,
  fractionDigits = 2
): string {
  if (typeof value !== "number" || !Number.isFinite(value)) return "--";
  return new Intl.NumberFormat("en-IN", {
    minimumFractionDigits: fractionDigits,
    maximumFractionDigits: fractionDigits,
  }).format(value);
}

/**
 * Formats a numeric price cleanly according to the selected currency code & symbol.
 */
export function getCurrencySymbol(currencyCode?: string | null): string {
  const code = (currencyCode || "INR").trim().toUpperCase();
  const matched = MARKET_COUNTRIES.find((c) => c.currencyCode === code && c.currencySymbol);
  if (matched?.currencySymbol) return matched.currencySymbol;
  switch (code) {
    case "USD":
      return "$";
    case "GBP":
      return "£";
    case "EUR":
      return "€";
    case "JPY":
      return "¥";
    case "INR":
      return "₹";
    default:
      return `${code} `;
  }
}

export function formatMarketNumber(
  value: number | null | undefined,
  currencyCode?: string | null,
  fractionDigits?: number
): string {
  if (typeof value !== "number" || !Number.isFinite(value)) return "--";
  const code = (currencyCode || "INR").trim().toUpperCase();
  const digits =
    typeof fractionDigits === "number"
      ? fractionDigits
      : code === "INR" || code === "JPY"
        ? 0
        : 2;
  const locale = code === "INR" ? "en-IN" : "en-US";
  return new Intl.NumberFormat(locale, {
    minimumFractionDigits: digits,
    maximumFractionDigits: digits,
  }).format(value);
}

export function formatMarketCurrencyPrice(
  value: number | null | undefined,
  currencyCode?: string | null,
  fractionDigits?: number
): string {
  if (typeof value !== "number" || !Number.isFinite(value)) return "--";
  const symbol = getCurrencySymbol(currencyCode);
  const formatted = formatMarketNumber(value, currencyCode, fractionDigits);
  const needsSpace = /^[A-Z]{2,}$/.test(symbol.trim());
  return needsSpace ? `${symbol.trim()} ${formatted}` : `${symbol.trim()}${formatted}`;
}

/**
 * Labels freshness conservatively ("Latest rates" / "Updated today" / "Stale"),
 * never calling periodic feeds "real-time".
 */
export function resolveHonestFreshnessLabel(
  updatedAtIso?: string | null,
  stale = false,
  nowMs = Date.now()
): MarketFreshnessLabel {
  if (!updatedAtIso) return "Unavailable";
  const parsedMs = Date.parse(updatedAtIso);
  if (!Number.isFinite(parsedMs)) return "Unavailable";
  if (stale) return "Stale";

  const ageMs = Math.max(0, nowMs - parsedMs);
  if (ageMs <= 6 * 3_600_000) return "Latest rates";
  if (ageMs <= 24 * 3_600_000) return "Updated today";
  return "Stale";
}

"use client";

import React, { useState, useEffect, useCallback, useMemo, useRef } from "react";
import {
  AlertCircle,
  ChevronDown,
  ChevronUp,
  Eye,
  EyeOff,
  Fuel,
  Globe2,
  Info,
  MapPin,
  RefreshCw,
  Search,
  Sparkles,
  TrendingDown,
  TrendingUp,
} from "lucide-react";
import { fetchMarketPulse } from "@/lib/api";
import { useIsomorphicLayoutEffect } from "@/lib/useIsomorphicLayoutEffect";
import {
  readMarketPulseSnapshot,
  writeMarketPulseSnapshot,
} from "@/features/market/marketPulseCache";
import {
  DEFAULT_MARKET_COUNTRY_CODE,
  filterMarketCountries,
  filterSupportedMarketCities,
  formatMarketCurrencyPrice,
  MARKET_COUNTRIES,
  type MarketCountryOption,
  type MarketHistoryPoint,
  type MarketPriceItemDto,
  type MarketPulseResponseDto,
  type MarketStatusBadge,
} from "@/features/market/marketPulseTypes";

const CLIENT_POLL_INTERVAL_MS = 30 * 1000; // Matches fast server cache check cadence (server caches Nebula 10m & Fuel 5m)
const MIN_REFRESH_GAP_MS = 3000;

function formatSourceClockIst(iso?: string | null): string | null {
  if (!iso) return null;
  const parsedMs = Date.parse(iso);
  if (!Number.isFinite(parsedMs)) return null;
  try {
    return `${new Intl.DateTimeFormat("en-GB", {
      timeZone: "Asia/Kolkata",
      hour: "2-digit",
      minute: "2-digit",
      second: "2-digit",
      hour12: false,
    }).format(new Date(parsedMs))} IST`;
  } catch {
    return null;
  }
}

function getStatusBadgeMeta(
  badge?: MarketStatusBadge,
  isFuel = false,
  isEstimate = false
): { label: string; className: string } {
  switch (badge) {
    case "LIVE":
      return {
        label: isFuel ? "CITY LIVE" : isEstimate ? "MARKET EST." : "LIVE",
        className: "bg-[#10B981]/20 text-[#34D399]",
      };
    case "CACHED":
      return { label: "CACHED", className: "bg-[#38BDF8]/18 text-[#7DD3FC]" };
    case "LATEST_PUBLISHED":
      return { label: "LATEST PUBLISHED", className: "bg-[#F59E0B]/20 text-[#FCD34D]" };
    case "STALE":
      return { label: "STALE", className: "bg-[#F97316]/20 text-[#FDBA74]" };
    default:
      return { label: "UNAVAILABLE", className: "bg-[#1E293B]/80 text-[#94A3B8]" };
  }
}

function formatUpdatedAgo(iso?: string | null): string | null {
  if (!iso) return null;
  const parsedMs = Date.parse(iso);
  if (!Number.isFinite(parsedMs)) return null;
  const diffMs = Math.max(0, Date.now() - parsedMs);
  const mins = Math.floor(diffMs / 60_000);
  if (mins < 1) return "Just now";
  if (mins < 60) return `${mins}m ago`;
  const hrs = Math.floor(mins / 60);
  if (hrs < 24) return `${hrs}h ago`;
  const days = Math.floor(hrs / 24);
  return `${days}d ago`;
}

function normalizeCityToken(city?: string | null): string {
  const clean = (city || "").trim().toLowerCase().replace(/\s+/g, " ");
  if (clean === "bangalore") return "bengaluru";
  return clean;
}

function buildSparklinePoints(history: readonly MarketHistoryPoint[]): string | null {
  if (history.length < 2) return null;
  const width = 40;
  const height = 14;
  const padY = 2;
  const values = history.map((p) => p.price);
  const min = Math.min(...values);
  const max = Math.max(...values);
  const span = max - min || 1;

  return history
    .map((pt, idx) => {
      const x = (idx / (history.length - 1)) * width;
      const normalizedY = (pt.price - min) / span;
      const y = height - padY - normalizedY * (height - padY * 2);
      return `${x.toFixed(1)},${y.toFixed(1)}`;
    })
    .join(" ");
}

interface HolographicCardProps {
  item: MarketPriceItemDto;
  pulsing: boolean;
  loading?: boolean;
  onRetry?: () => void;
}

function formatCardUnit(unitLabel: string): string {
  const slashIdx = unitLabel.indexOf("/");
  if (slashIdx >= 0) {
    return `per ${unitLabel.slice(slashIdx + 1).trim()}`;
  }
  return unitLabel.trim();
}

function resolveDisplayAssetTitle(item: MarketPriceItemDto): string {
  switch (item.id) {
    case "gold_24k_retail":
      return "Gold 24K";
    case "gold_22k_retail":
      return "Gold 22K";
    case "silver_retail":
      return "Silver";
    default:
      return item.label;
  }
}

function HolographicMarketCard({
  item,
  pulsing,
  loading = false,
  onRetry,
}: HolographicCardProps) {
  const sparkPoints = useMemo(() => buildSparklinePoints(item.history), [item.history]);
  const isAvailable = item.price !== null && item.scope !== "UNAVAILABLE";
  const isPositive = (item.change ?? 0) > 0;
  const isNegative = (item.change ?? 0) < 0;
  const isFuel = item.id === "petrol" || item.id === "diesel";
  const isSilverEst = item.id === "silver_retail" || item.id === "silver";
  const isGold22kEst = item.id === "gold_22k_retail" || item.id === "gold_22k";
  const isCountryMarketEstimate =
    item.id === "gold_24k" || item.id === "gold_22k" || item.id === "silver";
  const updatedText = formatUpdatedAgo(item.updatedAt);
  const sourceClock = formatSourceClockIst(item.updatedAt);
  const displayTitle = resolveDisplayAssetTitle(item);

  const scopeTag =
    item.scope === "CITY"
      ? item.city || "City"
      : item.scope === "RETAIL_REFERENCE" || item.scope === "NATIONAL_REFERENCE"
        ? item.currency || "Market"
        : "N/A";

  const statusMeta = getStatusBadgeMeta(
    item.statusBadge ?? (isAvailable ? "LATEST_PUBLISHED" : "UNAVAILABLE"),
    isFuel,
    isCountryMarketEstimate
  );
  const isNebulaEstimate = item.providerName === "Nebula Metals";
  const kindLabel = isFuel
    ? item.scope === "NATIONAL_REFERENCE"
      ? "National Fuel"
      : "City Fuel"
    : isCountryMarketEstimate
      ? isGold22kEst
        ? "Market Est. 22K"
        : isSilverEst
          ? "Market Est."
          : "Country Est."
      : isSilverEst
        ? "Bullion Est."
        : isNebulaEstimate
          ? item.scope === "CITY"
            ? isGold22kEst
              ? "City 22K"
              : "City Est."
            : isGold22kEst
              ? "India 22K"
              : "India Est."
          : isGold22kEst
            ? "Retail 22K"
            : "Retail Est.";

  const metaLine = isAvailable
    ? isFuel
      ? [
          item.providerName || "India Petroleum API (PPAC-sourced)",
          // Separate the publication date from the actual price revision date: an unchanged
          // daily rate is fresh data, not a new revision.
          item.dataDate ? `Rates ${item.dataDate}` : null,
          item.changeDate ? `Revised ${item.changeDate}` : null,
          sourceClock || updatedText,
        ]
          .filter(Boolean)
          .join(" · ")
      : isCountryMarketEstimate
        ? `${item.providerName || "Gold-API"}${
            sourceClock ? ` · ${sourceClock}` : updatedText ? ` · ${updatedText}` : ""
          }`
        : [
            item.providerName || "Nebula Metals",
            item.scope === "CITY" && item.city
              ? item.city
              : item.scopeLabel || (item.scope === "RETAIL_REFERENCE" ? "India est." : null),
            item.gstIncluded === true
              ? "Incl. GST"
              : item.gstIncluded === false
                ? "Excl. GST"
                : null,
            item.makingChargesIncluded === true
              ? "Incl. making"
              : item.makingChargesIncluded === false
                ? "Excl. making"
                : null,
            // Retail gold/silver are indicative city/national estimates, not jeweller quotes.
            isNebulaEstimate ? "Indicative" : null,
            sourceClock || updatedText,
          ]
            .filter(Boolean)
            .join(" · ")
    : item.unavailableReason || "Not available for this country/provider";

  const titleDetail = `${displayTitle} · ${metaLine}`;

  return (
    <div
      data-testid={`market-card-${item.id}`}
      title={titleDetail}
      className={`ep-gradient-border group relative flex w-[138px] sm:w-[156px] shrink-0 snap-start lg:w-auto lg:min-w-0 flex-col justify-between gap-1 rounded-lg bg-[#080D18]/48 px-2 py-1.5 backdrop-blur-sm transition-colors duration-200 ${
        pulsing
          ? "ring-1 ring-[#38BDF8]/65 shadow-[0_0_10px_rgba(56,189,248,0.22)]"
          : "shadow-[0_2px_10px_rgba(2,6,20,0.28)] hover:bg-[#0D1422]/70"
      }`}
    >
      {/* Top row: Compact Asset Name + City/Scope badge */}
      <div className="flex items-center justify-between gap-1">
        <div className="flex items-center gap-1 min-w-0">
          {isFuel ? (
            <Fuel className="h-3 w-3 shrink-0 text-[#38BDF8]" />
          ) : (
            <Sparkles className="h-3 w-3 shrink-0 text-[#F472D0]" />
          )}
          <span className="truncate text-[11.5px] xl:text-xs font-semibold tracking-wide text-[#F4F7FF]">
            {displayTitle}
          </span>
        </div>

        <span
          data-testid={`market-scope-${item.id}`}
          className={`shrink-0 rounded px-1 py-0 text-[8.5px] font-medium uppercase tracking-wider ${
            item.scope === "CITY"
              ? "bg-[#38BDF8]/15 text-[#7DD3FC]"
              : item.scope === "RETAIL_REFERENCE" || item.scope === "NATIONAL_REFERENCE"
                ? "bg-[#8B5CF6]/18 text-[#DDD6FE]"
                : "bg-[#1E293B]/70 text-[#CBD5E1]"
          }`}
        >
          {scopeTag}
        </span>
      </div>

      {/* Primary Section: City Bullion Estimate or City Fuel */}
      <div className="flex flex-col gap-0.5">
        <div className="flex items-center justify-between gap-1">
          <span className="truncate text-[9px] font-medium uppercase tracking-wider text-[#FDE68A]/90">
            {kindLabel}
          </span>
          <span
            data-testid={`market-status-${item.id}`}
            className={`shrink-0 rounded px-1 py-0 text-[8px] font-semibold uppercase tracking-wider ${statusMeta.className}`}
          >
            {statusMeta.label}
          </span>
        </div>

        <div className="flex items-end justify-between gap-1">
          {loading ? (
            <div
              data-testid={`market-price-${item.id}`}
              className="h-4 w-20 animate-pulse rounded bg-[#1E293B]/75"
              aria-label={`Loading ${displayTitle}`}
            />
          ) : isAvailable ? (
            <div className="flex flex-wrap items-baseline gap-x-1 gap-y-0 min-w-0">
              <span
                data-testid={`market-price-${item.id}`}
                className="font-mono text-[13px] xl:text-[13.5px] font-semibold tabular-nums tracking-tight text-white transition-opacity duration-200"
              >
                {formatMarketCurrencyPrice(
                  item.price,
                  item.currency,
                  isFuel ? 2 : undefined
                )}
              </span>
              <span className="text-[9.5px] font-medium text-[#CBD5E1] whitespace-nowrap">
                {formatCardUnit(item.unitLabel)}
              </span>
            </div>
          ) : (
            <div className="flex items-center gap-1 min-w-0">
              <span
                data-testid={`market-price-${item.id}`}
                className="text-[11.5px] font-semibold text-[#CBD5E1]"
              >
                Unavailable
              </span>
              {onRetry && !isFuel && (
                <button
                  type="button"
                  onClick={onRetry}
                  className="text-[10px] font-medium text-[#38BDF8] hover:underline"
                >
                  Retry
                </button>
              )}
            </div>
          )}

          <div className="flex shrink-0 items-center gap-0.5">
            {!loading && item.changePercent !== null && (
              <span
                data-testid={`market-change-${item.id}`}
                className={`inline-flex items-center gap-0.5 text-[9.5px] font-medium tabular-nums ${
                  isPositive
                    ? "text-[#34D399]"
                    : isNegative
                      ? "text-[#F87171]"
                      : "text-[#CBD5E1]"
                }`}
              >
                {isPositive ? (
                  <TrendingUp className="h-2.5 w-2.5" />
                ) : isNegative ? (
                  <TrendingDown className="h-2.5 w-2.5" />
                ) : null}
                {isPositive ? "+" : ""}
                {item.changePercent.toFixed(1)}%
              </span>
            )}

            {!loading && sparkPoints ? (
              <svg
                data-testid={`market-sparkline-${item.id}`}
                viewBox="0 0 40 12"
                className="h-[12px] w-[28px] overflow-visible"
                aria-hidden="true"
              >
                <polyline
                  fill="none"
                  stroke={isNegative ? "#F87171" : isFuel ? "#38BDF8" : "#F472D0"}
                  strokeWidth="1.4"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  points={sparkPoints}
                />
              </svg>
            ) : null}
          </div>
        </div>

        <div
          data-testid={`market-meta-${item.id}`}
          className={`${
            isAvailable ? "truncate" : "line-clamp-2"
          } text-[9.5px] leading-tight text-[#94A3B8]`}
        >
          {loading ? "Updating..." : metaLine}
        </div>
      </div>
    </div>
  );
}

const DEFAULT_LOADING_PLACEHOLDERS: MarketPriceItemDto[] = [
  {
    id: "gold_24k_retail",
    label: "Gold 24K",
    subLabel: "City market estimate · INR",
    unitLabel: "₹ / 10g",
    currency: "INR",
    price: null,
    change: null,
    changePercent: null,
    scope: "CITY",
    city: "Delhi",
    updatedAt: null,
    freshnessLabel: "Latest rates",
    history: [],
    providerName: "Nebula Metals",
  },
  {
    id: "gold_22k_retail",
    label: "Gold 22K",
    subLabel: "City market estimate (22K) · INR",
    unitLabel: "₹ / 10g",
    currency: "INR",
    price: null,
    change: null,
    changePercent: null,
    scope: "CITY",
    city: "Delhi",
    updatedAt: null,
    freshnessLabel: "Latest rates",
    history: [],
    providerName: "Nebula Metals",
  },
  {
    id: "silver_retail",
    label: "Silver",
    subLabel: "India bullion estimate · INR",
    unitLabel: "₹ / kg",
    currency: "INR",
    price: null,
    change: null,
    changePercent: null,
    scope: "RETAIL_REFERENCE",
    city: null,
    updatedAt: null,
    freshnessLabel: "Latest rates",
    history: [],
    providerName: "Nebula Metals",
  },
  {
    id: "petrol",
    label: "Petrol",
    subLabel: null,
    unitLabel: "₹ / L",
    currency: "INR",
    price: null,
    change: null,
    changePercent: null,
    scope: "UNAVAILABLE",
    city: null,
    updatedAt: null,
    freshnessLabel: "Unavailable",
    history: [],
    providerName: null,
    unavailableReason: "City petrol rate",
  },
  {
    id: "diesel",
    label: "Diesel",
    subLabel: null,
    unitLabel: "₹ / L",
    currency: "INR",
    price: null,
    change: null,
    changePercent: null,
    scope: "UNAVAILABLE",
    city: null,
    updatedAt: null,
    freshnessLabel: "Unavailable",
    history: [],
    providerName: null,
    unavailableReason: "City diesel rate",
  },
];

export interface MarketPulseStripProps {
  /** When true on narrow mobile viewports, keeps the market strip cleanly collapsed without altering desktop layout. */
  forceCollapsed?: boolean;
  /** Notifies parent workspace when any country, currency, city, or info dropdown/popover is open. */
  onPopoverOpenChange?: (isOpen: boolean) => void;
  /**
   * `overlay` (default) keeps the historical absolute-positioned floating
   * overlay. `inline` renders the strip in normal document flow. `responsive`
   * flows inline on mobile (below the homepage CTA) and restores the original
   * absolute overlay + wide grid from the `md` breakpoint up.
   */
  layout?: "overlay" | "inline" | "responsive";
}

/**
 * Holographic glass Market Pulse panel.
 * - `layout="overlay"`: floating overlay anchored inside the globe viewport.
 * - `layout="inline"`: normal-flow panel placed below the homepage CTA.
 * - `layout="responsive"`: inline on mobile, original overlay/grid on desktop.
 * - Visible by default, collapsible to an unobtrusive reopen pill.
 */
export function MarketPulseStrip({
  forceCollapsed = false,
  onPopoverOpenChange,
  layout = "overlay",
}: MarketPulseStripProps = {}) {
  const [data, setData] = useState<MarketPulseResponseDto | null>(null);
  const [selectedCountryCode, setSelectedCountryCode] = useState<string>(DEFAULT_MARKET_COUNTRY_CODE);
  const [selectedCountryName, setSelectedCountryName] = useState<string>("India");
  const [selectedCurrencyCode, setSelectedCurrencyCode] = useState<string>("INR");
  const [selectedCity, setSelectedCity] = useState<string>("");
  const [cityExplicitlySelected, setCityExplicitlySelected] = useState(false);
  const [isLoading, setIsLoading] = useState(true);
  const [isFetchingScope, setIsFetchingScope] = useState(false);
  const [isFetchingCountry, setIsFetchingCountry] = useState(false);
  const [hasError, setHasError] = useState(false);

  const [isVisible, setIsVisible] = useState(true);
  const [countryMenuOpen, setCountryMenuOpen] = useState(false);
  const [cityMenuOpen, setCityMenuOpen] = useState(false);
  const [infoOpen, setInfoOpen] = useState(false);
  const [countrySearchQuery, setCountrySearchQuery] = useState("");
  const [citySearchQuery, setCitySearchQuery] = useState("");
  const [pulsingIds, setPulsingIds] = useState<Set<string>>(new Set());

  const abortRef = useRef<AbortController | null>(null);
  const requestSeqRef = useRef(0);
  const expectedCountryRef = useRef<string>(DEFAULT_MARKET_COUNTRY_CODE);
  const expectedCityRef = useRef<string>("");
  const lastFetchMsRef = useRef(0);
  const lastFetchedScopeRef = useRef<string>("");
  const consecutiveFailuresRef = useRef(0);
  const pollBackoffUntilRef = useRef(0);
  const dataRef = useRef<MarketPulseResponseDto | null>(null);
  dataRef.current = data;
  const countryDropdownRef = useRef<HTMLDivElement | null>(null);
  const dropdownRef = useRef<HTMLDivElement | null>(null);
  const infoRef = useRef<HTMLDivElement | null>(null);
  const countrySearchInputRef = useRef<HTMLInputElement | null>(null);
  const searchInputRef = useRef<HTMLInputElement | null>(null);

  const stopGlobePropagation = useCallback((e: React.SyntheticEvent) => {
    e.stopPropagation();
  }, []);

  const loadMarketData = useCallback(
    async (
      params?: { country?: string; city?: string },
      options?: { force?: boolean; quiet?: boolean; manualRefresh?: boolean }
    ) => {
      const targetCountry = (params?.country || DEFAULT_MARKET_COUNTRY_CODE).trim().toUpperCase();
      const targetCity = params?.city?.trim() || "";
      const scopeKey = `${targetCountry}::${normalizeCityToken(targetCity)}`;
      const nowMs = Date.now();
      if (
        !options?.force &&
        scopeKey === lastFetchedScopeRef.current &&
        nowMs - lastFetchMsRef.current < MIN_REFRESH_GAP_MS
      ) {
        return;
      }

      if (abortRef.current) {
        abortRef.current.abort();
      }
      const controller = new AbortController();
      abortRef.current = controller;
      const seq = ++requestSeqRef.current;
      expectedCountryRef.current = targetCountry;
      expectedCityRef.current = targetCity;
      lastFetchMsRef.current = nowMs;
      lastFetchedScopeRef.current = scopeKey;

      const isCountrySwitch =
        Boolean(dataRef.current) &&
        targetCountry !== dataRef.current?.selectedCountryCode.toUpperCase();

      if (!dataRef.current) {
        setIsLoading(true);
      } else if (!options?.quiet) {
        setIsFetchingScope(true);
        if (isCountrySwitch) {
          setIsFetchingCountry(true);
        }
      }

      const prevData = dataRef.current;
      const result = await fetchMarketPulse(
        {
          country: targetCountry,
          city: targetCity || undefined,
          refresh: Boolean(options?.manualRefresh),
        },
        controller.signal
      );

      if (controller.signal.aborted || seq !== requestSeqRef.current) {
        lastFetchMsRef.current = 0;
        return;
      }

      // Discard mismatched stale response if country or city already changed
      if (
        result &&
        (result.selectedCountryCode.toUpperCase() !== expectedCountryRef.current ||
          (result.fuelSupportedForCountry &&
            expectedCityRef.current &&
            normalizeCityToken(result.selectedCity) !== normalizeCityToken(expectedCityRef.current)))
      ) {
        return;
      }

      setIsLoading(false);
      setIsFetchingScope(false);
      setIsFetchingCountry(false);

      if (!result) {
        consecutiveFailuresRef.current += 1;
        pollBackoffUntilRef.current =
          Date.now() +
          Math.min(
            120_000,
            CLIENT_POLL_INTERVAL_MS * 2 ** Math.min(2, consecutiveFailuresRef.current - 1)
          );
        if (prevData) {
          // Refresh failed: preserved prices must never keep a LIVE/LATEST badge.
          const markStale = (
            item: MarketPriceItemDto | null
          ): MarketPriceItemDto | null =>
            item
              ? {
                  ...item,
                  freshnessLabel: item.price !== null ? "Stale" : item.freshnessLabel,
                  statusBadge: item.price !== null ? "STALE" : "UNAVAILABLE",
                  dataStatus: item.price !== null ? "STALE" : "UNAVAILABLE",
                }
              : item;
          setData({
            ...prevData,
            stale: true,
            selectedCountryCode: targetCountry,
            selectedCity: targetCity || null,
            ...(isCountrySwitch
              ? {
                  gold24k: {
                    ...prevData.gold24k,
                    price: null,
                    scope: "UNAVAILABLE",
                    freshnessLabel: "Unavailable",
                    statusBadge: "UNAVAILABLE",
                    unavailableReason: "Rates temporarily unavailable",
                  },
                  gold22k: {
                    ...prevData.gold22k,
                    price: null,
                    scope: "UNAVAILABLE",
                    freshnessLabel: "Unavailable",
                    statusBadge: "UNAVAILABLE",
                    unavailableReason: "Rates temporarily unavailable",
                  },
                  silver: {
                    ...prevData.silver,
                    price: null,
                    scope: "UNAVAILABLE",
                    freshnessLabel: "Unavailable",
                    statusBadge: "UNAVAILABLE",
                    unavailableReason: "Rates temporarily unavailable",
                  },
                  retailGold24k: null,
                  retailGold22k: null,
                  retailSilver: null,
                }
              : {
                  gold24k: markStale(prevData.gold24k)!,
                  gold22k: markStale(prevData.gold22k)!,
                  silver: markStale(prevData.silver)!,
                  retailGold24k: markStale(prevData.retailGold24k),
                  retailGold22k: markStale(prevData.retailGold22k),
                  retailSilver: markStale(prevData.retailSilver),
                }),
            petrol: {
              ...prevData.petrol,
              price: null,
              scope: "UNAVAILABLE",
              city: null,
              freshnessLabel: "Unavailable",
              unavailableReason: "Rates temporarily unavailable",
            },
            diesel: {
              ...prevData.diesel,
              price: null,
              scope: "UNAVAILABLE",
              city: null,
              freshnessLabel: "Unavailable",
              unavailableReason: "Rates temporarily unavailable",
            },
          });
        } else {
          setHasError(true);
        }
        return;
      }

      setHasError(
        result.status === "UNAVAILABLE" && result.currencySupportedForCountry !== false
      );
      if (result.status === "UNAVAILABLE") {
        consecutiveFailuresRef.current += 1;
        pollBackoffUntilRef.current = Date.now() + 60_000;
      } else {
        consecutiveFailuresRef.current = 0;
        pollBackoffUntilRef.current = 0;
      }
      if (result.status !== "UNAVAILABLE") {
        // Never replace a last-known-good snapshot with an unavailable payload.
        writeMarketPulseSnapshot(targetCountry, targetCity, result);
      }

      if (prevData) {
        const changed = new Set<string>();
        const pairs: Array<[MarketPriceItemDto | null, MarketPriceItemDto | null, string]> = [
          [prevData.gold24k, result.gold24k, result.gold24k.id],
          [prevData.gold22k, result.gold22k, result.gold22k.id],
          [prevData.silver, result.silver, result.silver.id],
          [prevData.retailGold24k, result.retailGold24k, result.retailGold24k?.id ?? "gold_24k_retail"],
          [prevData.retailGold22k, result.retailGold22k, result.retailGold22k?.id ?? "gold_22k_retail"],
          [prevData.retailSilver, result.retailSilver, result.retailSilver?.id ?? "silver_retail"],
          [prevData.petrol, result.petrol, result.petrol.id],
          [prevData.diesel, result.diesel, result.diesel.id],
          [prevData.crudeOil, result.crudeOil, result.crudeOil?.id ?? "crude_oil"],
        ];
        for (const [prevItem, nextItem, cardId] of pairs) {
          // Animate highlight only when numeric value or upstream source timestamp actually changes
          const priceChanged =
            prevItem &&
            nextItem &&
            prevItem.price !== null &&
            nextItem.price !== null &&
            prevItem.price !== nextItem.price;
          const timestampChanged =
            prevItem &&
            nextItem &&
            Boolean(prevItem.updatedAt && nextItem.updatedAt) &&
            prevItem.updatedAt !== nextItem.updatedAt;
          if (priceChanged || timestampChanged) {
            changed.add(cardId);
          }
        }
        if (changed.size > 0) {
          setPulsingIds(changed);
          window.setTimeout(() => setPulsingIds(new Set()), 950);
        }
      }

      setData(result);
      setSelectedCountryCode(result.selectedCountryCode);
      setSelectedCountryName(result.selectedCountryName);
      setSelectedCurrencyCode(result.selectedCurrencyCode ?? "---");
      setSelectedCity(result.selectedCity ?? "");
    },
    []
  );

  // Paint the last verified market snapshot before first paint on repeat
  // visits; the live refresh below still runs immediately in the background.
  useIsomorphicLayoutEffect(() => {
    const restored = readMarketPulseSnapshot(DEFAULT_MARKET_COUNTRY_CODE, "");
    if (!restored) return;
    dataRef.current = restored.data;
    setData(restored.data);
    setSelectedCountryCode(restored.data.selectedCountryCode);
    setSelectedCountryName(restored.data.selectedCountryName);
    setSelectedCurrencyCode(restored.data.selectedCurrencyCode ?? "---");
    setSelectedCity(restored.data.selectedCity ?? "");
    setIsLoading(false);
    setHasError(false);
  }, []);

  useEffect(() => {
    const restored = readMarketPulseSnapshot(DEFAULT_MARKET_COUNTRY_CODE, "");
    void loadMarketData(
      { country: DEFAULT_MARKET_COUNTRY_CODE },
      { quiet: Boolean(restored) }
    );
    const timer = window.setInterval(() => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") {
        return;
      }
      if (Date.now() < pollBackoffUntilRef.current) {
        return;
      }
      void loadMarketData(
        { country: expectedCountryRef.current, city: expectedCityRef.current || undefined },
        { force: true, quiet: true }
      );
    }, CLIENT_POLL_INTERVAL_MS);

    const handleVisibilityOrFocus = () => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") {
        return;
      }
      if (Date.now() < pollBackoffUntilRef.current) {
        return;
      }
      if (Date.now() - lastFetchMsRef.current < 15_000) {
        return;
      }
      void loadMarketData(
        { country: expectedCountryRef.current, city: expectedCityRef.current || undefined },
        { force: true, quiet: true }
      );
    };
    document.addEventListener("visibilitychange", handleVisibilityOrFocus);
    window.addEventListener("focus", handleVisibilityOrFocus);

    return () => {
      window.clearInterval(timer);
      document.removeEventListener("visibilitychange", handleVisibilityOrFocus);
      window.removeEventListener("focus", handleVisibilityOrFocus);
      if (abortRef.current) {
        abortRef.current.abort();
        lastFetchMsRef.current = 0;
      }
    };
  }, [loadMarketData]);

  const isAnyPopoverOpen = countryMenuOpen || cityMenuOpen || infoOpen;

  useEffect(() => {
    onPopoverOpenChange?.(isAnyPopoverOpen);
  }, [isAnyPopoverOpen, onPopoverOpenChange]);

  useEffect(() => {
    return () => {
      onPopoverOpenChange?.(false);
    };
  }, [onPopoverOpenChange]);

  useEffect(() => {
    if (!countryMenuOpen && !cityMenuOpen && !infoOpen) return;
    if (countryMenuOpen) countrySearchInputRef.current?.focus();
    if (cityMenuOpen) searchInputRef.current?.focus();

    const handlePointerDown = (e: PointerEvent) => {
      const target = e.target as Node;
      if (countryMenuOpen && countryDropdownRef.current && !countryDropdownRef.current.contains(target)) {
        setCountryMenuOpen(false);
      }
      if (cityMenuOpen && dropdownRef.current && !dropdownRef.current.contains(target)) {
        setCityMenuOpen(false);
      }
      if (infoOpen && infoRef.current && !infoRef.current.contains(target)) {
        setInfoOpen(false);
      }
    };
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setCountryMenuOpen(false);
        setCityMenuOpen(false);
        setInfoOpen(false);
      }
    };
    document.addEventListener("pointerdown", handlePointerDown, true);
    document.addEventListener("keydown", handleKey);
    return () => {
      document.removeEventListener("pointerdown", handlePointerDown, true);
      document.removeEventListener("keydown", handleKey);
    };
  }, [countryMenuOpen, cityMenuOpen, infoOpen]);

  const supportedCountries = useMemo(
    () => data?.supportedCountries ?? MARKET_COUNTRIES,
    [data?.supportedCountries]
  );
  const filteredCountries = useMemo(
    () => filterMarketCountries(supportedCountries, countrySearchQuery),
    [supportedCountries, countrySearchQuery]
  );

  const fuelSupportedForCountry = data?.fuelSupportedForCountry ?? false;
  const supportedCities = useMemo(() => data?.supportedCities ?? [], [data?.supportedCities]);
  const filteredCities = useMemo(
    () => filterSupportedMarketCities(supportedCities, citySearchQuery),
    [supportedCities, citySearchQuery]
  );

  const handleSelectCountry = useCallback(
    (country: MarketCountryOption) => {
      setCountryMenuOpen(false);
      setCityMenuOpen(false);
      setCountrySearchQuery("");
      setIsVisible(true);
      setSelectedCountryCode(country.code);
      setSelectedCountryName(country.name);
      setSelectedCurrencyCode(country.currencyCode ?? "---");
      setSelectedCity("");
      void loadMarketData({ country: country.code }, { force: true });
    },
    [loadMarketData]
  );

  const handleSelectCity = useCallback(
    (city: string) => {
      setCityMenuOpen(false);
      setCitySearchQuery("");
      setIsVisible(true);
      setCityExplicitlySelected(true);
      setSelectedCity(city);
      void loadMarketData({ country: selectedCountryCode, city }, { force: true });
    },
    [loadMarketData, selectedCountryCode]
  );

  const activeItems = useMemo(() => {
    if (!data) {
      return DEFAULT_LOADING_PLACEHOLDERS;
    }
    const list: MarketPriceItemDto[] = [];
    if (data.selectedCountryCode === "IN") {
      if (data.retailGold24k) list.push(data.retailGold24k);
      if (data.retailGold22k) list.push(data.retailGold22k);
      if (data.retailSilver) list.push(data.retailSilver);
      list.push(data.petrol);
      list.push(data.diesel);
    } else if (data.currencySupportedForCountry !== false) {
      if (data.gold24k.price !== null) list.push(data.gold24k);
      if (data.gold22k.price !== null) list.push(data.gold22k);
      if (data.silver.price !== null) list.push(data.silver);
      if (
        data.fuelSupportedForCountry &&
        (data.petrol.price !== null || data.diesel.price !== null)
      ) {
        list.push(data.petrol);
        list.push(data.diesel);
      }
    }
    if (data.crudeOil) list.push(data.crudeOil);
    return list;
  }, [data]);

  const isIndiaSelected = (data?.selectedCountryCode ?? selectedCountryCode) === "IN";
  // True while the shown city is the server default (no location chosen by the user).
  // The API flag covers the first response; the client-side check covers later polls,
  // which echo the defaulted city back as if it had been requested.
  const isDefaultCityShown = Boolean(
    data?.selectedCityIsDefault ||
      (data &&
        !cityExplicitlySelected &&
        data.selectedCity &&
        data.defaultCity &&
        data.selectedCity === data.defaultCity)
  );
  const retailGroup = data?.groups.retailMetals;
  const retailUpdatedAgo = formatUpdatedAgo(retailGroup?.updatedAt);
  const retailExactIst = formatSourceClockIst(retailGroup?.updatedAt);
  const countryMetalsUpdatedAgo = formatUpdatedAgo(data?.spotUpdatedAt ?? data?.groups.metals.updatedAt);
  const countryMetalsExactIst = formatSourceClockIst(data?.spotUpdatedAt ?? data?.groups.metals.updatedAt);
  const fxUpdatedAgo = formatUpdatedAgo(data?.fxUpdatedAt);
  const fuelUpdatedAgo = formatUpdatedAgo(data?.groups.fuel.updatedAt);
  const fuelExactIst = formatSourceClockIst(data?.groups.fuel.updatedAt);
  const lastCheckedAgo = formatUpdatedAgo(data?.generatedAt);
  const lastCheckedIst = formatSourceClockIst(data?.generatedAt);
  const visibleAttributions = useMemo(() => {
    const attrs = data?.attributions ?? [];
    if (isIndiaSelected) {
      return attrs.filter(
        (attr) =>
          !attr.url.includes("gold-api.com") &&
          !attr.url.includes("exchangerate-api.com")
      );
    }
    return attrs;
  }, [data?.attributions, isIndiaSelected]);
  const localMetalsGroup = retailGroup;
  const hasVisibleCards = activeItems.length > 0;
  const stripHasLocalUnavailable = hasError && !data;
  const isCountryUnsupportedForLocalRates = Boolean(
    data && !isLoading && !isFetchingCountry && !hasVisibleCards
  );
  const showNonIndiaFuelUnavailableNote = Boolean(
    data &&
      !isIndiaSelected &&
      hasVisibleCards &&
      !data.fuelSupportedForCountry
  );
  const marketIndicatorHealthy = isIndiaSelected
    ? (data?.retailGold24k?.price !== null && data?.retailGold24k !== null) ||
      data?.petrol.price !== null ||
      data?.diesel.price !== null
    : data?.gold24k.price !== null ||
      data?.petrol.price !== null ||
      data?.diesel.price !== null;

  const effectiveVisible = isVisible && !forceCollapsed;
  const isInline = layout === "inline";
  const isResponsive = layout === "responsive";
  const useFlowLayout = isInline || isResponsive;

  return (
    <aside
      aria-label={useFlowLayout ? "Market Pulse" : "Floating Market Pulse Overlay"}
      data-testid="market-pulse-strip"
      data-layout={isInline ? "inline" : isResponsive ? "responsive" : "overlay"}
      data-expanded={effectiveVisible ? "true" : "false"}
      data-popover-open={isAnyPopoverOpen ? "true" : "false"}
      data-fetching-city={isFetchingScope ? "true" : "false"}
      onPointerDown={stopGlobePropagation}
      onClick={stopGlobePropagation}
      onWheel={stopGlobePropagation}
      className={
        isInline
          ? "relative flex w-full min-w-0 flex-col items-stretch gap-1.5"
          : isResponsive
            ? `relative flex min-h-[128px] w-full min-w-0 flex-col items-stretch gap-1.5 md:min-h-[118px] md:pointer-events-none md:absolute md:left-3 md:right-3 md:top-2.5 ${
                isAnyPopoverOpen ? "md:z-40" : "md:z-20"
              } md:max-w-[calc(100%-16px)] md:items-start md:gap-1 lg:max-w-[856px]`
            : `pointer-events-none absolute left-2 right-2 top-2 ${
                isAnyPopoverOpen ? "z-40" : "z-20"
              } flex max-w-[calc(100%-16px)] flex-col items-start gap-1 md:left-3 md:right-3 md:top-2.5 lg:max-w-[856px]`
      }
    >
      {/* Compact Floating Holographic Control Pill (z-40 sits strictly above card grid z-10).
          Always a single horizontal row: labels shrink/truncate instead of wrapping,
          so the refresh action never drops onto its own line. */}
      <div className="relative z-40 pointer-events-auto inline-flex max-w-full self-start flex-nowrap items-center gap-0.5 sm:gap-1 rounded-full bg-[#080D18]/72 px-2 py-0.5 sm:px-2.5 backdrop-blur-sm ep-gradient-border shadow-[0_2px_12px_rgba(2,6,20,0.35)]">
        <button
          type="button"
          data-testid="market-toggle-visibility-btn"
          aria-expanded={effectiveVisible}
          aria-label={effectiveVisible ? "Hide Market Pulse overlay" : "Show Market Pulse overlay"}
          onClick={() => {
            setIsVisible((prev) => !prev);
            setCountryMenuOpen(false);
            setCityMenuOpen(false);
            setInfoOpen(false);
          }}
          className="inline-flex min-h-[34px] sm:min-h-0 shrink-0 items-center gap-1 rounded-full px-1 py-0.5 text-[10.5px] sm:text-[11px] font-semibold uppercase tracking-[0.1em] sm:tracking-[0.12em] text-[#F4F7FF] hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-1 focus:ring-[#38BDF8]"
        >
          <span
            className={`h-1.5 w-1.5 shrink-0 rounded-full ${
              marketIndicatorHealthy
                ? "bg-[#34D399]"
                : data?.stale
                  ? "bg-[#FBBF24]"
                  : "bg-[#64748B]"
            }`}
          />
          <span className="max-[360px]:hidden">Market</span>
          {effectiveVisible ? (
            <>
              <EyeOff className="hidden sm:inline h-3.5 w-3.5 text-[#CBD5E1]" />
              <ChevronUp className="h-3.5 w-3.5 text-[#CBD5E1]" />
            </>
          ) : (
            <>
              <Eye className="hidden sm:inline h-3.5 w-3.5 text-[#38BDF8]" />
              <ChevronDown className="h-3.5 w-3.5 text-[#38BDF8]" />
            </>
          )}
        </button>

        <span aria-hidden="true" className="h-3.5 w-px bg-[#26344A]" />

        {/* Country-First Searchable Picker (reveals Market Pulse if collapsed) */}
        <div ref={countryDropdownRef} className="relative z-50 min-w-0">
          <button
            type="button"
            data-testid="market-country-selector-btn"
            aria-expanded={countryMenuOpen}
            aria-haspopup="listbox"
            onClick={() => {
              setInfoOpen(false);
              setCityMenuOpen(false);
              if (!isVisible) {
                setIsVisible(true);
                setCountryMenuOpen(true);
              } else {
                setCountryMenuOpen((prev) => !prev);
              }
            }}
            className="inline-flex min-h-[34px] sm:min-h-0 items-center gap-1 rounded-full px-1.5 sm:px-2 py-0.5 text-[11.5px] sm:text-[13px] font-medium text-[#F1F5F9] hover:bg-[#121B2C]/75 hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-1 focus:ring-[#38BDF8]"
          >
            <Globe2 className="h-3.5 w-3.5 shrink-0 text-[#38BDF8]" />
            <span className="max-w-[68px] max-[380px]:max-w-[46px] sm:max-w-[130px] truncate">{selectedCountryName}</span>
            <span
              data-testid="market-country-currency"
              className="shrink-0 rounded bg-[#172238]/90 px-1 py-0.5 font-mono text-[10px] sm:text-[10.5px] font-semibold text-[#7DD3FC]"
            >
              {selectedCurrencyCode}
            </span>
            <ChevronDown className="h-3 w-3 sm:h-3.5 sm:w-3.5 shrink-0 text-[#94A3B8]" />
          </button>

          {countryMenuOpen && (
            <div
              data-testid="market-country-popover"
              className="ep-gradient-border absolute left-0 top-full z-50 mt-2 flex w-[min(15rem,calc(100vw-24px))] max-h-[min(17rem,calc(100dvh-160px))] flex-col overflow-hidden rounded-xl border border-[#26344A] bg-[#0D1422] p-2 shadow-2xl"
            >
              <div className="relative mb-1.5 shrink-0">
                <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[#94A3B8]" />
                <input
                  ref={countrySearchInputRef}
                  type="text"
                  value={countrySearchQuery}
                  onChange={(e) => setCountrySearchQuery(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === "Enter" && filteredCountries.length > 0) {
                      e.preventDefault();
                      handleSelectCountry(filteredCountries[0]!);
                    }
                  }}
                  placeholder="Search country..."
                  aria-label="Search market country"
                  data-testid="market-country-search"
                  className="w-full rounded-lg border border-[#26344A] bg-[#050711] py-1.5 pl-8 pr-2 text-xs text-[#F4F7FF] placeholder-[#7C8CA8] focus:border-[#38BDF8] focus:outline-none"
                />
              </div>
              <ul
                role="listbox"
                aria-label="Market countries"
                className="min-h-0 flex-1 max-h-52 overflow-y-auto bg-[#0D1422] space-y-0.5 text-xs"
              >
                {filteredCountries.length > 0 ? (
                  filteredCountries.map((country) => {
                    const isActive = country.code === selectedCountryCode;
                    return (
                      <li key={country.code}>
                        <button
                          type="button"
                          role="option"
                          aria-selected={isActive}
                          data-testid={`market-country-option-${country.code.toLowerCase()}`}
                          onClick={() => handleSelectCountry(country)}
                          className={`flex w-full items-center justify-between gap-2 rounded-lg px-2.5 py-1.5 text-left transition-colors ${
                            isActive
                              ? "bg-[#172238] text-[#38BDF8] font-medium"
                              : "text-[#CBD5E1] hover:bg-[#121B2C] hover:text-[#F4F7FF]"
                          }`}
                        >
                          <span className="truncate">{country.name}</span>
                          <span className="shrink-0 font-mono text-[10.5px] text-[#7DD3FC]">
                            {country.currencyCode ?? "N/A"}
                          </span>
                        </button>
                      </li>
                    );
                  })
                ) : (
                  <li className="px-2 py-2 text-center text-[11px] text-[#7C8CA8]">
                    No country matched
                  </li>
                )}
              </ul>
            </div>
          )}
        </div>

        {/* Secondary City Selector shown ONLY when the selected country supports city fuel rates */}
        {effectiveVisible && fuelSupportedForCountry && supportedCities.length > 0 && (
          <>
            <span aria-hidden="true" className="hidden sm:inline-block h-3.5 w-px bg-[#26344A]" />
            <div ref={dropdownRef} className="relative z-50 min-w-0">
              <button
                type="button"
                data-testid="market-city-selector-btn"
                title={
                  isDefaultCityShown
                    ? `Default city: ${data?.selectedCity ?? data?.defaultCity ?? "Delhi"} (no location selected)`
                    : undefined
                }
                aria-expanded={cityMenuOpen}
                aria-haspopup="listbox"
                onClick={() => {
                  setInfoOpen(false);
                  setCountryMenuOpen(false);
                  setCityMenuOpen((prev) => !prev);
                }}
                className="inline-flex min-h-[34px] sm:min-h-0 items-center gap-1 rounded-full px-1.5 sm:px-2 py-0.5 text-[11.5px] sm:text-[13px] font-medium text-[#E2E8F0] hover:bg-[#121B2C]/75 hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-1 focus:ring-[#38BDF8]"
              >
                <MapPin className="h-3 w-3 sm:h-3.5 sm:w-3.5 shrink-0 text-[#38BDF8]" />
                <span className="max-w-[62px] max-[380px]:max-w-[42px] sm:max-w-[115px] truncate">
                  {selectedCity || data?.selectedCity || "Delhi"}
                  {isDefaultCityShown ? " (default)" : ""}
                </span>
                <ChevronDown className="h-3 w-3 sm:h-3.5 sm:w-3.5 shrink-0 text-[#94A3B8]" />
              </button>

              {cityMenuOpen && (
                <div
                  data-testid="market-city-popover"
                  className="ep-gradient-border absolute right-0 sm:left-0 sm:right-auto top-full z-50 mt-2 flex w-[min(14rem,calc(100vw-24px))] max-h-[min(17rem,calc(100dvh-160px))] flex-col overflow-hidden rounded-xl border border-[#26344A] bg-[#0D1422] p-2 shadow-2xl"
                >
                  {isDefaultCityShown && (
                    <p className="mb-1.5 shrink-0 text-center text-[10px] leading-tight text-[#94A3B8]">
                      Default city: {data?.selectedCity ?? data?.defaultCity ?? "Delhi"} — select
                      your city
                    </p>
                  )}
                  <div className="relative mb-1.5 shrink-0">
                    <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-[#94A3B8]" />
                    <input
                      ref={searchInputRef}
                      type="text"
                      value={citySearchQuery}
                      onChange={(e) => setCitySearchQuery(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === "Enter" && filteredCities.length > 0) {
                          e.preventDefault();
                          handleSelectCity(filteredCities[0]!);
                        }
                      }}
                      placeholder="Search city..."
                      aria-label="Search market city"
                      data-testid="market-city-search"
                      className="w-full rounded-lg border border-[#26344A] bg-[#050711] py-1.5 pl-8 pr-2 text-xs text-[#F4F7FF] placeholder-[#7C8CA8] focus:border-[#38BDF8] focus:outline-none"
                    />
                  </div>
                  <ul
                    role="listbox"
                    aria-label="Supported market cities"
                    className="min-h-0 flex-1 max-h-48 overflow-y-auto bg-[#0D1422] space-y-0.5 text-xs"
                  >
                    {filteredCities.length > 0 ? (
                      filteredCities.map((city) => {
                        const isActive = city.toLowerCase() === selectedCity.toLowerCase();
                        return (
                          <li key={city}>
                            <button
                              type="button"
                              role="option"
                              aria-selected={isActive}
                              data-testid={`market-city-option-${city.toLowerCase().replace(/\s+/g, "-")}`}
                              onClick={() => handleSelectCity(city)}
                              className={`flex w-full items-center justify-between rounded-lg px-2.5 py-1.5 text-left transition-colors ${
                                isActive
                                  ? "bg-[#172238] text-[#38BDF8] font-medium"
                                  : "text-[#CBD5E1] hover:bg-[#121B2C] hover:text-[#F4F7FF]"
                              }`}
                            >
                              <span className="truncate">{city}</span>
                              {isActive && <span className="text-[10px]">Active</span>}
                            </button>
                          </li>
                        );
                      })
                    ) : (
                      <li className="px-2 py-2 text-center text-[11px] text-[#7C8CA8]">
                        No supported city
                      </li>
                    )}
                  </ul>
                </div>
              )}
            </div>
          </>
        )}

        {effectiveVisible && (
          <>
            {data?.stale && (
              <span
                data-testid="market-stale-badge"
                className="hidden sm:inline-flex rounded-full bg-[#FBBF24]/15 px-2 py-0.5 text-[10px] font-medium text-[#FBBF24]"
              >
                Stale
              </span>
            )}

            {/* Compact Source Attribution & Freshness Details Popover */}
            <div ref={infoRef} className="relative z-50 shrink-0">
              <button
                type="button"
                data-testid="market-info-btn"
                aria-expanded={infoOpen}
                aria-label="Market data sources and updated timestamps"
                onClick={() => {
                  setInfoOpen((prev) => !prev);
                  setCountryMenuOpen(false);
                  setCityMenuOpen(false);
                }}
                className="inline-flex min-h-[34px] min-w-[30px] sm:min-h-0 sm:h-6 sm:w-6 items-center justify-center rounded-full text-[#CBD5E1] hover:bg-[#121B2C]/70 hover:text-[#38BDF8] transition-colors"
              >
                <Info className="h-3.5 w-3.5" />
              </button>

              {infoOpen && (
                <div
                  data-testid="market-details-popover"
                  className="ep-gradient-border absolute right-0 top-full z-50 mt-2 w-[min(20rem,calc(100vw-24px))] rounded-xl border border-[#26344A] bg-[#0D1422] p-2.5 text-xs text-[#CBD5E1] shadow-2xl md:left-0 md:right-auto"
                >
                  <div className="space-y-1">
                    {isIndiaSelected && localMetalsGroup && (
                      <div>
                        <span className="text-[#94A3B8]">
                          {localMetalsGroup.providerName === "Nebula Metals"
                            ? "India City Estimate:"
                            : "India Retail Jeweller:"}
                        </span>{" "}
                        <span className="text-[#FDE68A]">
                          {localMetalsGroup.statusBadge === "UNAVAILABLE"
                            ? data?.retailGold24k?.unavailableReason || "Unavailable (API not configured)"
                            : `${localMetalsGroup.providerName} (${localMetalsGroup.statusBadge ?? "LATEST_PUBLISHED"})`}
                        </span>
                        {retailExactIst ? ` · Source updated ${retailExactIst}` : ""}
                        {retailUpdatedAgo ? ` (${retailUpdatedAgo})` : ""}
                      </div>
                    )}
                    {!isIndiaSelected && data?.currencySupportedForCountry !== false && (
                      <>
                        <div>
                          <span className="text-[#94A3B8]">
                            Country Market Estimate ({selectedCurrencyCode}):
                          </span>{" "}
                          <span className="text-[#FDE68A]">
                            {data?.groups.metals.providerName ?? "Gold-API"} (
                            {data?.groups.metals.statusBadge ?? "LIVE"})
                          </span>
                          {countryMetalsExactIst ? ` · Source updated ${countryMetalsExactIst}` : ""}
                          {countryMetalsUpdatedAgo ? ` (${countryMetalsUpdatedAgo})` : ""}
                        </div>
                        {data?.fxRateFromUsd != null && (
                          <div>
                            <span className="text-[#94A3B8]">FX rate:</span>{" "}
                            <span className="font-mono text-[#F4F7FF]">
                              1 USD = {data.fxRateFromUsd.toFixed(4)} {selectedCurrencyCode}
                            </span>
                            {fxUpdatedAgo ? ` (${fxUpdatedAgo})` : ""}
                          </div>
                        )}
                      </>
                    )}
                    <div>
                      <span className="text-[#94A3B8]">Fuel ({selectedCountryName}):</span>{" "}
                      <span className="text-[#F4F7FF]">
                        {data?.fuelSupportedForCountry
                          ? data.groups.fuel.providerName
                          : "Fuel prices unavailable for this country"}
                      </span>
                      {data?.fuelSupportedForCountry && fuelExactIst ? ` · Source updated ${fuelExactIst}` : ""}
                      {data?.fuelSupportedForCountry && fuelUpdatedAgo ? ` (${fuelUpdatedAgo})` : ""}
                    </div>
                    {lastCheckedIst && (
                      <div data-testid="market-last-checked">
                        <span className="text-[#94A3B8]">Last checked:</span>{" "}
                        <span className="font-mono text-[#CBD5E1]">
                          {lastCheckedIst}
                          {lastCheckedAgo ? ` (${lastCheckedAgo})` : ""}
                        </span>
                      </div>
                    )}
                  </div>
                  {visibleAttributions.length > 0 && (
                    <div
                      data-testid="market-attributions"
                      className="mt-2 border-t border-[#26344A]/70 pt-1.5 flex flex-wrap items-center gap-1.5 text-[11px]"
                    >
                      <span className="text-[#94A3B8]">Sources:</span>
                      {visibleAttributions.map((attr, idx) => (
                        <React.Fragment key={attr.url}>
                          {idx > 0 && <span aria-hidden="true">·</span>}
                          <a
                            href={attr.url}
                            target="_blank"
                            rel="noopener noreferrer"
                            className="text-[#7DD3FC] underline decoration-[#26344A] hover:text-[#F4F7FF]"
                          >
                            {attr.name}
                          </a>
                        </React.Fragment>
                      ))}
                    </div>
                  )}
                </div>
              )}
            </div>

            <button
              type="button"
              data-testid="market-refresh-btn"
              aria-label="Refresh market rates"
              disabled={isLoading || isFetchingScope}
              onClick={() =>
                void loadMarketData(
                  { country: selectedCountryCode, city: selectedCity || undefined },
                  { force: true, manualRefresh: true }
                )
              }
              className="inline-flex min-h-[34px] min-w-[30px] sm:min-h-0 sm:h-6 sm:w-6 shrink-0 items-center justify-center rounded-full text-[#CBD5E1] hover:bg-[#121B2C]/70 hover:text-[#38BDF8] disabled:opacity-40 transition-colors"
            >
              <RefreshCw className={`h-3.5 w-3.5 ${isLoading || isFetchingScope ? "animate-spin" : ""}`} />
            </button>
          </>
        )}
      </div>

      {/* Collapsible Floating Holographic Cards Cluster (z-10 strictly below pill popovers z-40/z-50) */}
      {effectiveVisible && (
        <div
          data-testid="market-cards-container"
          className="relative z-10 pointer-events-auto w-full max-w-full min-w-0 transition-all duration-200"
        >
          {stripHasLocalUnavailable ? (
            <div
              data-testid="market-pulse-unavailable"
              className="inline-flex items-center gap-2 rounded-xl bg-[#080D18]/65 px-3 py-2 text-xs text-[#E2E8F0] backdrop-blur-md ep-gradient-border"
            >
              <AlertCircle className="h-4 w-4 shrink-0 text-[#FBBF24]" />
              <span>Market rates unavailable</span>
              <button
                type="button"
                data-testid="market-retry-btn"
                onClick={() =>
                  void loadMarketData(
                    { country: selectedCountryCode, city: selectedCity || undefined },
                    { force: true }
                  )
                }
                className="rounded-md bg-[#121B2C]/85 px-2.5 py-1 text-xs font-medium text-[#38BDF8] hover:bg-[#172238]"
              >
                Retry
              </button>
            </div>
          ) : isCountryUnsupportedForLocalRates ? (
            <div
              data-testid="market-country-unavailable-notice"
              className="inline-flex items-center gap-2 rounded-xl bg-[#080D18]/58 px-3 py-1.5 text-xs text-[#CBD5E1] backdrop-blur-md ep-gradient-border"
            >
              <AlertCircle className="h-3.5 w-3.5 shrink-0 text-[#94A3B8]" />
              <span>Market estimates & fuel prices unavailable for {selectedCountryName}.</span>
            </div>
          ) : (
            <div className="flex w-full max-w-full min-w-0 flex-col items-start gap-1">
              <div
                data-testid="market-row-single"
                className={`flex w-full max-w-full min-w-0 flex-nowrap items-start gap-1.5 overflow-x-auto touch-pan-x snap-x snap-mandatory overscroll-x-contain no-scrollbar pb-0.5 ${
                  isInline
                    ? ""
                    : `lg:grid lg:items-start lg:gap-1.5 lg:overflow-visible lg:pb-0 ${
                        activeItems.length >= 6
                          ? "lg:grid-cols-6"
                          : activeItems.length === 5
                            ? "lg:grid-cols-5"
                            : activeItems.length === 3
                              ? "lg:grid-cols-3"
                              : activeItems.length === 2
                                ? "lg:grid-cols-2"
                                : "lg:grid-cols-5"
                      }`
                }`}
              >
                {activeItems.map((item) => {
                  const isFuel = item.id === "petrol" || item.id === "diesel";
                  return (
                    <HolographicMarketCard
                      key={item.id}
                      item={item}
                      pulsing={pulsingIds.has(item.id)}
                      loading={isLoading || isFetchingCountry || (isFetchingScope && isFuel)}
                      onRetry={() =>
                        void loadMarketData(
                          { country: selectedCountryCode, city: selectedCity || undefined },
                          { force: true }
                        )
                      }
                    />
                  );
                })}
              </div>
              {showNonIndiaFuelUnavailableNote && (
                <div
                  data-testid="market-fuel-unavailable-notice"
                  className="inline-flex items-center gap-1.5 rounded-full bg-[#080D18]/52 px-2.5 py-0.5 text-[10.5px] text-[#94A3B8] backdrop-blur-sm ep-gradient-border"
                >
                  <Fuel className="h-3 w-3 text-[#64748B]" />
                  <span>Fuel prices unavailable for {selectedCountryName}.</span>
                </div>
              )}
            </div>
          )}
        </div>
      )}
    </aside>
  );
}

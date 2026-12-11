"use client";

import React, { useCallback, useEffect, useRef, useState } from "react";
import {
  AlertTriangle,
  ArrowDownRight,
  ArrowUpRight,
  Banknote,
  Clock,
  Compass,
  ExternalLink,
  MapPin,
  Minus,
  RefreshCw,
  Waves,
} from "lucide-react";
import type {
  CountryCurrencyDto,
  CurrencyRateDto,
  LocationIntelligenceDto,
  LocalityKind,
  ReverseGeocodeLocationDto,
} from "@/lib/api";
import { fetchLocationIntelligence } from "@/lib/api";

export interface LocationIntelligenceSectionsProps {
  latitude: number;
  longitude: number;
  /** Accurate timezone from the existing weather context, used only when the resolver omits one. */
  timezoneFallback?: string | null;
  enabled?: boolean;
}

const STATUS_BADGE_CLASSES: Record<string, string> = {
  OK: "border-[var(--accent-cyan)]/40 bg-[var(--accent-cyan)]/10 text-[var(--accent-cyan)]",
  COUNTRY_ONLY: "border-[#FBBF24]/40 bg-[#FBBF24]/10 text-[#FBBF24]",
  OCEAN: "border-[#60A5FA]/40 bg-[#60A5FA]/10 text-[#60A5FA]",
  UNAVAILABLE: "border-[#F87171]/40 bg-[#F87171]/10 text-[#F87171]",
  LIVE: "border-[#34D399]/40 bg-[#34D399]/10 text-[#34D399]",
  DELAYED: "border-[#FBBF24]/40 bg-[#FBBF24]/10 text-[#FBBF24]",
  STALE: "border-[#FB923C]/40 bg-[#FB923C]/10 text-[#FB923C]",
};

export function formatCoordinatePair(lat: number, lon: number): string {
  const latLabel = `${Math.abs(lat).toFixed(5)}°${lat >= 0 ? "N" : "S"}`;
  const lonLabel = `${Math.abs(lon).toFixed(5)}°${lon >= 0 ? "E" : "W"}`;
  return `${latLabel}, ${lonLabel}`;
}

export function formatInrAmount(value: number | null | undefined): string {
  if (value == null || !Number.isFinite(value)) return "—";
  const abs = Math.abs(value);
  const maximumFractionDigits = abs >= 1 ? 2 : abs >= 0.01 ? 4 : 6;
  return `₹${new Intl.NumberFormat("en-IN", {
    minimumFractionDigits: 2,
    maximumFractionDigits,
  }).format(value)}`;
}

export function formatRateChange(percent: number | null | undefined): string {
  if (percent == null || !Number.isFinite(percent)) return "Not available";
  const sign = percent > 0 ? "+" : "";
  return `${sign}${percent.toFixed(2)}%`;
}

export function formatQuoteTimestamp(iso: string | null | undefined): string {
  if (!iso) return "Not available";
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return "Not available";
  try {
    return new Intl.DateTimeFormat("en-IN", {
      day: "2-digit",
      month: "short",
      year: "numeric",
      hour: "2-digit",
      minute: "2-digit",
      timeZone: "UTC",
      timeZoneName: "short",
    }).format(date);
  } catch {
    return date.toISOString();
  }
}

export function getLocationStatusLabel(
  status: ReverseGeocodeLocationDto["status"]
): string {
  switch (status) {
    case "OK":
      return "Verified";
    case "COUNTRY_ONLY":
      return "Country only";
    case "OCEAN":
      return "Open water";
    default:
      return "Unresolved";
  }
}

export function getLocalityKindLabel(kind: LocalityKind): string {
  switch (kind) {
    case "STREET":
      return "Street";
    case "NEIGHBOURHOOD":
      return "Neighbourhood";
    case "SUBURB":
      return "Suburb";
    case "VILLAGE":
      return "Village";
    case "TOWN":
      return "Town";
    case "CITY":
      return "City";
    case "MUNICIPALITY":
      return "Municipality";
    default:
      return "";
  }
}

export function buildLocationRows(
  location: ReverseGeocodeLocationDto,
  timezoneFallback?: string | null
): Array<{ label: string; value: string }> {
  const rows: Array<{ label: string; value: string }> = [];
  if (location.locality) {
    const kind = getLocalityKindLabel(location.localityKind);
    rows.push({
      label: kind || "Locality",
      value: location.locality,
    });
  }
  if (location.district) rows.push({ label: "District", value: location.district });
  if (location.state) rows.push({ label: "State / Province", value: location.state });
  if (location.country) {
    const code = location.countryCode ? ` (${location.countryCode})` : "";
    rows.push({ label: "Country", value: `${location.country}${code}` });
  }
  const timezone = location.timezone ?? timezoneFallback ?? null;
  if (timezone) rows.push({ label: "Time zone", value: timezone });
  return rows;
}

function SkeletonRows({ rows = 3 }: { rows?: number }) {
  return (
    <div className="space-y-2.5" aria-hidden="true">
      {Array.from({ length: rows }).map((_, index) => (
        <div key={index} className="flex items-center justify-between gap-3">
          <div className="h-2.5 w-20 animate-pulse rounded bg-[#1A2538]" />
          <div className="h-2.5 w-28 animate-pulse rounded bg-[#1A2538]" />
        </div>
      ))}
    </div>
  );
}

function SectionHeading({
  icon: Icon,
  title,
  action,
}: {
  icon: React.ComponentType<{ className?: string }>;
  title: string;
  action?: React.ReactNode;
}) {
  return (
    <div className="flex items-center justify-between gap-2">
      <h3 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-[var(--text-secondary)]">
        <Icon className="h-3.5 w-3.5 text-[var(--accent-cyan)]" />
        {title}
      </h3>
      {action}
    </div>
  );
}

function StatusBadge({ status, label }: { status: string; label: string }) {
  const classes =
    STATUS_BADGE_CLASSES[status] ??
    "border-[var(--border-glass)] bg-[var(--bg-card-inner)] text-[var(--text-secondary)]";
  return (
    <span
      className={`shrink-0 rounded-full border px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide ${classes}`}
    >
      {label}
    </span>
  );
}

function WarningList({ warnings }: { warnings: string[] }) {
  if (warnings.length === 0) return null;
  return (
    <ul className="space-y-1 text-[11px] leading-relaxed text-[#FBBF24]/85">
      {warnings.slice(0, 3).map((warning) => (
        <li key={warning} className="flex gap-1.5">
          <AlertTriangle className="mt-0.5 h-3 w-3 shrink-0" />
          <span>{warning}</span>
        </li>
      ))}
    </ul>
  );
}

function AttributionLine({
  label,
  url,
  prefix,
}: {
  label: string;
  url: string | null | undefined;
  prefix?: string;
}) {
  if (!url) {
    return (
      <p className="text-[10px] text-[var(--text-muted)]">
        {prefix ? `${prefix} ` : ""}
        {label}
      </p>
    );
  }
  return (
    <p className="text-[10px] text-[var(--text-muted)]">
      {prefix ? `${prefix} ` : ""}
      <a
        href={url}
        target="_blank"
        rel="noopener noreferrer"
        className="inline-flex items-center gap-0.5 underline decoration-[var(--text-muted)]/50 underline-offset-2 hover:text-[var(--accent-cyan)] transition-colors"
      >
        {label}
        <ExternalLink className="h-2.5 w-2.5" />
      </a>
    </p>
  );
}

function LocationSection({
  data,
  isLoading,
  error,
  onRetry,
  latitude,
  longitude,
  timezoneFallback,
}: {
  data: LocationIntelligenceDto | null;
  isLoading: boolean;
  error: string | null;
  onRetry: () => void;
  latitude: number;
  longitude: number;
  timezoneFallback?: string | null;
}) {
  const location = data?.location ?? null;
  const rows = location ? buildLocationRows(location, timezoneFallback) : [];

  return (
    <section
      className="rounded-2xl border border-[var(--border-glass)] bg-[#0D1422]/45 backdrop-blur-md p-4 space-y-3"
      data-testid="location-intelligence-section"
      aria-label="Location intelligence"
    >
      <SectionHeading
        icon={MapPin}
        title="Location Intelligence"
        action={
          location ? (
            <StatusBadge
              status={location.status}
              label={getLocationStatusLabel(location.status)}
            />
          ) : null
        }
      />

      {isLoading && !data ? <SkeletonRows rows={3} /> : null}

      {!isLoading && error ? (
        <div className="rounded-xl border border-[#F87171]/30 bg-[#F87171]/10 p-3 space-y-2">
          <div className="flex items-center gap-2 text-xs font-semibold text-[#F87171]">
            <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
            <span>Location resolution unavailable</span>
          </div>
          <p className="text-xs text-[var(--text-secondary)]">{error}</p>
          <button
            type="button"
            onClick={onRetry}
            className="min-h-[36px] rounded-lg bg-[#F87171]/20 px-3 text-xs font-medium text-[var(--text-primary)] hover:bg-[#F87171]/30 transition-colors"
          >
            Retry
          </button>
        </div>
      ) : null}

      {location ? (
        <>
          {location.status === "OCEAN" ? (
            <div className="flex items-start gap-2 rounded-xl border border-[#60A5FA]/30 bg-[#60A5FA]/10 p-3">
              <Waves className="mt-0.5 h-4 w-4 shrink-0 text-[#60A5FA]" />
              <div className="min-w-0">
                <p className="text-sm font-medium text-[var(--text-primary)]">
                  {location.ocean ?? "Open water / high seas"}
                </p>
                <p className="mt-0.5 text-[11px] text-[var(--text-secondary)]">
                  No country or currency is inferred for a marine point.
                </p>
              </div>
            </div>
          ) : null}

          {location.status === "UNAVAILABLE" ? (
            <div className="rounded-xl border border-[var(--border-glass)] bg-[#0D1422]/65 p-3">
              <p className="text-sm text-[var(--text-primary)]">
                No verified place could be resolved for this point.
              </p>
              <p className="mt-1 text-[11px] text-[var(--text-secondary)]">
                No nearest settlement is assumed. The exact clicked coordinates are
                retained below.
              </p>
            </div>
          ) : null}

          {location.status === "COUNTRY_ONLY" ? (
            <p className="text-[11px] text-[var(--text-secondary)]">
              Only country-level resolution was verified for this point.
            </p>
          ) : null}

          {rows.length > 0 ? (
            <dl className="space-y-1.5">
              {rows.map((row) => (
                <div
                  key={`${row.label}:${row.value}`}
                  className="flex items-start justify-between gap-3 text-xs"
                >
                  <dt className="shrink-0 text-[var(--text-secondary)]">{row.label}</dt>
                  <dd className="min-w-0 text-right font-medium text-[var(--text-primary)] break-words">
                    {row.label === "Country" && location.flag ? (
                      <span className="mr-1" aria-hidden="true">
                        {location.flag}
                      </span>
                    ) : null}
                    {row.value}
                  </dd>
                </div>
              ))}
            </dl>
          ) : null}

          <div className="border-t border-[var(--border-glass)] pt-2.5 space-y-1">
            <div className="flex items-start justify-between gap-3 text-[11px]">
              <span className="flex items-center gap-1 text-[var(--text-secondary)]">
                <Compass className="h-3 w-3" /> Selected point
              </span>
              <span
                className="text-right font-mono text-[var(--text-primary)]"
                title="Exact clicked coordinates"
                data-testid="location-intelligence-clicked-coords"
              >
                {formatCoordinatePair(latitude, longitude)}
              </span>
            </div>
            {location.providerLatitude != null &&
            location.providerLongitude != null &&
            (Math.abs(location.providerLatitude - latitude) > 0.0005 ||
              Math.abs(location.providerLongitude - longitude) > 0.0005) ? (
              <div className="flex items-start justify-between gap-3 text-[11px]">
                <span className="text-[var(--text-secondary)]">Resolved feature</span>
                <span className="text-right font-mono text-[var(--text-secondary)]">
                  {formatCoordinatePair(
                    location.providerLatitude,
                    location.providerLongitude
                  )}
                </span>
              </div>
            ) : null}
          </div>

          <WarningList warnings={location.warnings} />

          <AttributionLine
            label={location.attribution}
            url={location.attributionUrl}
            prefix={`Source: ${location.provider}.`}
          />
        </>
      ) : null}

      {!isLoading && !error && !location ? (
        <p className="text-xs text-[var(--text-secondary)]">
          Awaiting a verified location response.
        </p>
      ) : null}
    </section>
  );
}

function RateChangeLine({ rate }: { rate: CurrencyRateDto }) {
  if (rate.changePercent == null || rate.changeDirection == null) {
    return (
      <p className="text-[11px] text-[var(--text-muted)]">
        Previous quote comparison: not available
      </p>
    );
  }
  const isUp = rate.changeDirection === "UP";
  const isDown = rate.changeDirection === "DOWN";
  const Icon = isUp ? ArrowUpRight : isDown ? ArrowDownRight : Minus;
  const colorClass = isUp
    ? "text-[#34D399]"
    : isDown
    ? "text-[#F87171]"
    : "text-[var(--text-secondary)]";
  return (
    <p className="flex flex-wrap items-center gap-x-1.5 text-[11px] text-[var(--text-secondary)]">
      <span>
        Previous quote:{" "}
        <span className="font-mono text-[var(--text-primary)]">
          {formatInrAmount(rate.previousInrPerUnit)}
        </span>{" "}
        per 1 {rate.currency.code}
      </span>
      <span className={`inline-flex items-center gap-0.5 font-medium ${colorClass}`}>
        <Icon className="h-3 w-3" />
        {formatRateChange(rate.changePercent)}
      </span>
    </p>
  );
}

function ConversionRow({
  amount,
  rate,
}: {
  amount: number;
  rate: CurrencyRateDto;
}) {
  const value =
    amount === 1
      ? rate.inrPerUnit
      : amount === 10
      ? rate.inrPer10
      : rate.inrPer100;
  return (
    <div className="rounded-xl border border-[var(--border-glass)] bg-[#0D1422]/65 px-3 py-2">
      <span className="block text-[10px] font-medium uppercase tracking-wide text-[var(--text-secondary)]">
        {amount} {rate.currency.code}
      </span>
      <span className="mt-0.5 block text-sm font-semibold text-[var(--text-primary)] font-mono">
        {formatInrAmount(value)}
      </span>
    </div>
  );
}

function CurrencySection({
  data,
  isLoading,
  error,
  onRetry,
}: {
  data: LocationIntelligenceDto | null;
  isLoading: boolean;
  error: string | null;
  onRetry: () => void;
}) {
  const countryCurrency: CountryCurrencyDto | null = data?.countryCurrency ?? null;
  const rate = data?.rate ?? null;
  const location = data?.location ?? null;

  return (
    <section
      className="rounded-2xl border border-[var(--border-glass)] bg-[#0D1422]/45 backdrop-blur-md p-4 space-y-3"
      data-testid="currency-intelligence-section"
      aria-label="Currency intelligence"
    >
      <SectionHeading
        icon={Banknote}
        title="Currency Intelligence"
        action={rate ? <StatusBadge status={rate.status} label={rate.status} /> : null}
      />

      {isLoading && !data ? <SkeletonRows rows={3} /> : null}

      {!isLoading && error ? (
        <div className="rounded-xl border border-[#F87171]/30 bg-[#F87171]/10 p-3 space-y-2">
          <div className="flex items-center gap-2 text-xs font-semibold text-[#F87171]">
            <AlertTriangle className="h-3.5 w-3.5 shrink-0" />
            <span>Currency intelligence unavailable</span>
          </div>
          <p className="text-xs text-[var(--text-secondary)]">{error}</p>
          <button
            type="button"
            onClick={onRetry}
            className="min-h-[36px] rounded-lg bg-[#F87171]/20 px-3 text-xs font-medium text-[var(--text-primary)] hover:bg-[#F87171]/30 transition-colors"
          >
            Retry
          </button>
        </div>
      ) : null}

      {!isLoading && !error && location?.status === "OCEAN" ? (
        <p className="text-xs text-[var(--text-secondary)]">
          Open water — no country or currency is inferred.
        </p>
      ) : null}

      {!isLoading && !error && location && location.status !== "OCEAN" && !countryCurrency ? (
        <p className="text-xs text-[var(--text-secondary)]">
          Currency intelligence needs a verified country; none was resolved for this
          point.
        </p>
      ) : null}

      {countryCurrency ? (
        <>
          <div className="flex items-start justify-between gap-3">
            <div className="min-w-0">
              <p className="flex items-center gap-1.5 text-sm font-semibold text-[var(--text-primary)]">
                {countryCurrency.flag ? (
                  <span aria-hidden="true">{countryCurrency.flag}</span>
                ) : null}
                <span className="truncate">
                  {countryCurrency.countryName ?? countryCurrency.countryCode}
                </span>
                <span className="shrink-0 text-[10px] font-medium text-[var(--text-secondary)]">
                  {countryCurrency.countryCode}
                </span>
              </p>
              {countryCurrency.primaryCurrency ? (
                <p className="mt-0.5 text-xs text-[var(--text-secondary)]">
                  {countryCurrency.primaryCurrency.name}{" "}
                  <span className="font-mono text-[var(--text-primary)]">
                    {countryCurrency.primaryCurrency.code}
                  </span>{" "}
                  <span className="text-[var(--text-muted)]">
                    {countryCurrency.primaryCurrency.symbol}
                  </span>
                </p>
              ) : (
                <p className="mt-0.5 text-xs text-[#FBBF24]">Currency Unavailable</p>
              )}
            </div>
            {countryCurrency.primaryCurrency ? (
              <span className="shrink-0 rounded-lg border border-[var(--border-glass)] bg-[#0D1422]/65 px-2.5 py-1 text-sm font-semibold text-[var(--text-primary)]">
                {countryCurrency.primaryCurrency.symbol}
              </span>
            ) : null}
          </div>

          {countryCurrency.ambiguous ? (
            <div className="rounded-xl border border-[#FBBF24]/25 bg-[#FBBF24]/5 p-2.5 space-y-1">
              <p className="text-[11px] font-medium text-[#FBBF24]">
                Multiple legal-tender currencies
              </p>
              <p className="text-[11px] text-[var(--text-secondary)]">
                {countryCurrency.currencies
                  .map((currency) => `${currency.name} (${currency.code})`)
                  .join(" · ")}
              </p>
            </div>
          ) : null}

          {countryCurrency.note ? (
            <p className="text-[11px] leading-relaxed text-[var(--text-secondary)]">
              {countryCurrency.note}
            </p>
          ) : null}

          {rate && rate.status === "UNAVAILABLE" ? (
            <div
              className="rounded-xl border border-[#F87171]/30 bg-[#F87171]/10 p-3 space-y-1"
              data-testid="currency-rate-unavailable"
            >
              <p className="text-sm font-semibold text-[#F87171]">Rate Unavailable</p>
              <p className="text-[11px] text-[var(--text-secondary)]">
                No verified INR quote is available for {rate.currency.code}. No rate was
                inferred.
              </p>
            </div>
          ) : null}

          {rate && rate.status !== "UNAVAILABLE" ? (
            <>
              <div className="grid grid-cols-3 gap-2">
                <ConversionRow amount={1} rate={rate} />
                <ConversionRow amount={10} rate={rate} />
                <ConversionRow amount={100} rate={rate} />
              </div>

              <RateChangeLine rate={rate} />

              <div className="space-y-0.5 border-t border-[var(--border-glass)] pt-2 text-[10px] text-[var(--text-muted)]">
                <p className="flex items-center gap-1">
                  <Clock className="h-2.5 w-2.5" />
                  Quote time: {formatQuoteTimestamp(rate.quoteTimestamp)} ·{" "}
                  {rate.updateFrequency === "IDENTITY"
                    ? "fixed identity"
                    : `${rate.updateFrequency.toLowerCase()} provider updates`}
                </p>
                <p>
                  Last successful update:{" "}
                  {formatQuoteTimestamp(rate.lastSuccessfulUpdate)}
                </p>
                {rate.nextUpdate ? (
                  <p>Next provider update: {formatQuoteTimestamp(rate.nextUpdate)}</p>
                ) : null}
                {rate.cached ? (
                  <p>{rate.stale ? "Cached · stale" : "Cached quote"}</p>
                ) : null}
              </div>

              <WarningList warnings={rate.warnings} />

              <AttributionLine
                label={rate.attribution}
                url={rate.attributionUrl}
                prefix="Source:"
              />
            </>
          ) : null}

          {countryCurrency.primaryCurrency && !rate ? (
            <p className="text-[11px] text-[var(--text-secondary)]">
              Exchange-rate intelligence was not requested for this country.
            </p>
          ) : null}
        </>
      ) : null}

      {!isLoading && !error && !countryCurrency && !location ? (
        <p className="text-xs text-[var(--text-secondary)]">
          Awaiting a verified country before any currency is shown.
        </p>
      ) : null}
    </section>
  );
}

export function LocationIntelligenceSections({
  latitude,
  longitude,
  timezoneFallback,
  enabled = true,
}: LocationIntelligenceSectionsProps) {
  const [data, setData] = useState<LocationIntelligenceDto | null>(null);
  const [isLoading, setIsLoading] = useState<boolean>(enabled);
  const [error, setError] = useState<string | null>(null);
  const [refreshNonce, setRefreshNonce] = useState(0);
  const requestIdRef = useRef(0);
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const retry = useCallback(() => {
    setRefreshNonce((value) => value + 1);
  }, []);

  useEffect(() => {
    if (!enabled) {
      setData(null);
      setError(null);
      setIsLoading(false);
      return;
    }

    const requestId = requestIdRef.current + 1;
    requestIdRef.current = requestId;
    const controller = new AbortController();

    if (timerRef.current) {
      clearTimeout(timerRef.current);
      timerRef.current = null;
    }

    setData(null);
    setError(null);
    setIsLoading(true);

    fetchLocationIntelligence(latitude, longitude, controller.signal)
      .then((result) => {
        if (requestId !== requestIdRef.current || controller.signal.aborted) {
          return;
        }
        if (!result) {
          setError(
            "The location-intelligence service did not return a verified response. Nothing was invented."
          );
          setIsLoading(false);
          return;
        }
        setData(result);
        setError(null);
        setIsLoading(false);

        const delay = Math.min(
          24 * 60 * 60 * 1000,
          Math.max(5 * 60 * 1000, result.rate?.refreshAfterMs ?? 60 * 60 * 1000)
        );
        timerRef.current = setTimeout(() => {
          setRefreshNonce((value) => value + 1);
        }, delay);
      })
      .catch(() => {
        if (requestId !== requestIdRef.current || controller.signal.aborted) {
          return;
        }
        setError("The location-intelligence request failed. No values were invented.");
        setIsLoading(false);
      });

    return () => {
      controller.abort();
      if (timerRef.current) {
        clearTimeout(timerRef.current);
        timerRef.current = null;
      }
    };
  }, [enabled, latitude, longitude, refreshNonce]);

  if (!enabled) return null;

  return (
    <div className="space-y-4" data-testid="location-intelligence">
      <LocationSection
        data={data}
        isLoading={isLoading}
        error={error}
        onRetry={retry}
        latitude={latitude}
        longitude={longitude}
        timezoneFallback={timezoneFallback}
      />
      <CurrencySection
        data={data}
        isLoading={isLoading}
        error={error}
        onRetry={retry}
      />
    </div>
  );
}

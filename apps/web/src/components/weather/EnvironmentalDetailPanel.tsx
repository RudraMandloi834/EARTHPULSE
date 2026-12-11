"use client";

import React, { useState, useEffect, useRef, useCallback, useMemo } from "react";
import {
  X,
  Cloud,
  Sun,
  Moon,
  CloudSun,
  CloudMoon,
  CloudRain,
  CloudDrizzle,
  CloudSnow,
  CloudLightning,
  CloudFog,
  Wind,
  Gauge,
  AlertTriangle,
  Calendar,
  Clock,
  Newspaper,
  ExternalLink,
  AlertCircle,
  RefreshCw,
} from "lucide-react";
import { ResponsiveSheet } from "@/components/ui/ResponsiveSheet";
import { DarkSelect } from "@/components/ui/DarkSelect";
import { WeatherAtmosphere } from "@/components/weather/WeatherAtmosphere";
import { LocationIntelligenceSections } from "@/components/weather/LocationIntelligenceSections";
import type { LocationCardTab, MobileSheetDetent } from "@/features/layout/panelState";
import {
  sanitizeNewsText,
  extractPublisherSummary,
  sanitizeUserFacingErrorMessage,
} from "@/features/news/textSanitizer";
import { filterFeedItemsByPublishWindow } from "@/features/news/newsFeedQuery";
import { formatSolarTimeLabel, resolveTimeAndDayContext } from "@/features/weather/timeAndDayContext";
import {
  LocationContextDto,
  FirstPartyCollectionStatusDto,
  FirstPartyFeedResponse,
  PersonalizedArticleDto,
  fetchFirstPartyLocationNews,
} from "@/lib/api";
import {
  SelectedLocation,
  formatSelectedLocationHeading,
} from "@/features/search/locationTypes";
import {
  formatFreshnessAge,
  isValidCoordinates,
  isValidHttpUrl,
} from "@/components/news/NewsDrawer";
import {
  loadUserPreferences,
} from "@/features/news/userPreferences";
import {
  createLocationNewsRequestRuntime,
  executeLocationNewsFetch,
  formatLocationRefreshedLabel,
} from "./locationNewsRefresh";

interface EnvironmentalDetailPanelProps {
  location: { lat: number; lon: number; title?: string; subtitle?: string } | null;
  selectedLocation?: SelectedLocation | null;
  contextData: LocationContextDto | null;
  isLoading: boolean;
  error: string | null;
  onClose: () => void;
  onRetry?: () => void;
  onSelectCoordinates?: (coords: { lat: number; lon: number; heightKm: number; eventId?: string }) => void;
  activeTab?: LocationCardTab;
  onTabChange?: (tab: LocationCardTab) => void;
  mobileDetent?: MobileSheetDetent;
  onToggleDetent?: () => void;
}

/**
 * Returns the cardinal compass direction for a degree value (0-360).
 */
export function getWindDirectionCardinal(deg: number | null | undefined): string {
  if (deg == null || isNaN(deg)) return "—";
  const directions = [
    "N",
    "NNE",
    "NE",
    "ENE",
    "E",
    "ESE",
    "SE",
    "SSE",
    "S",
    "SSW",
    "SW",
    "WSW",
    "W",
    "WNW",
    "NW",
    "NNW",
  ];
  const index = Math.round(deg / 22.5) % 16;
  return `${directions[index]} (${Math.round(deg)}°)`;
}

/**
 * Formats a daily forecast date string ("2026-11-01") into weekday and day strings.
 * When a location timezone is provided, labels are derived in that timezone instead of
 * the browser timezone so Today/Tomorrow stay anchored to the selected location.
 */
export function formatDailyDate(
  dateStr: string,
  index: number,
  timeZone?: string
): { dayLabel: string; dateLabel: string } {
  if (index === 0) {
    return { dayLabel: "Today", dateLabel: "Now" };
  }
  try {
    const parts = dateStr.split("-").map(Number);
    if (parts.length >= 3 && parts[0] != null && parts[1] != null && parts[2] != null) {
      let dayLabel: string;
      let dateLabel: string;
      if (timeZone) {
        const formatter = new Intl.DateTimeFormat("en-US", {
          timeZone,
          weekday: "short",
          month: "short",
          day: "numeric",
        });
        const fparts = formatter.formatToParts(
          new Date(Date.UTC(parts[0], (parts[1] ?? 1) - 1, parts[2] ?? 1, 12))
        );
        const get = (type: string) => fparts.find((part) => part.type === type)?.value ?? "";
        dayLabel = get("weekday");
        dateLabel = `${get("month")} ${get("day")}`;
      } else {
        const date = new Date(parts[0], parts[1] - 1, parts[2]);
        dayLabel = date.toLocaleDateString("en-US", { weekday: "short" });
        dateLabel = date.toLocaleDateString("en-US", { month: "short", day: "numeric" });
      }
      return { dayLabel, dateLabel };
    }
    return { dayLabel: `Day ${index + 1}`, dateLabel: dateStr };
  } catch {
    return { dayLabel: `Day ${index + 1}`, dateLabel: dateStr };
  }
}

/**
 * Resolves appropriate weather icon component based on WMO code and day/night context.
 */
export function getWeatherIconComponent(
  code: number | null | undefined,
  isDay: number | null | undefined = 1
) {
  if (code == null) return Cloud;
  const isNight = isDay === 0;

  switch (code) {
    case 0:
    case 1:
      return isNight ? Moon : Sun;
    case 2:
      return isNight ? CloudMoon : CloudSun;
    case 3:
      return Cloud;
    case 45:
    case 48:
      return CloudFog;
    case 51:
    case 53:
    case 55:
    case 56:
    case 57:
      return CloudDrizzle;
    case 61:
    case 63:
    case 65:
    case 66:
    case 67:
    case 80:
    case 81:
    case 82:
      return CloudRain;
    case 71:
    case 73:
    case 75:
    case 77:
    case 85:
    case 86:
      return CloudSnow;
    case 95:
    case 96:
    case 99:
      return CloudLightning;
    default:
      return Cloud;
  }
}

/**
 * Categorizes US AQI with semantic badge variant and descriptive label.
 */
export function getAqiCategory(usAqi: number | null | undefined): {
  label: string;
  variant: "success" | "warning" | "critical" | "cyan";
} {
  if (usAqi == null) return { label: "Unavailable", variant: "cyan" };
  if (usAqi <= 50) return { label: "Good (0–50)", variant: "success" };
  if (usAqi <= 100) return { label: "Moderate (51–100)", variant: "warning" };
  if (usAqi <= 150)
    return { label: "Unhealthy for Sensitive Groups (101–150)", variant: "warning" };
  if (usAqi <= 200) return { label: "Unhealthy (151–200)", variant: "critical" };
  if (usAqi <= 300) return { label: "Very Unhealthy (201–300)", variant: "critical" };
  return { label: "Hazardous (300+)", variant: "critical" };
}

function formatNewsDate(dateString?: string | null): string {
  if (!dateString) return "Recent";
  try {
    const date = new Date(dateString);
    if (isNaN(date.getTime())) return "Recent";
    const now = new Date();
    const diffMs = now.getTime() - date.getTime();
    const diffHours = Math.floor(diffMs / (1000 * 60 * 60));
    if (diffHours < 1) {
      const diffMins = Math.max(1, Math.floor(diffMs / (1000 * 60)));
      return `${diffMins}m ago`;
    }
    if (diffHours < 24) {
      return `${diffHours}h ago`;
    }
    const diffDays = Math.floor(diffHours / 24);
    return `${diffDays}d ago`;
  } catch {
    return "Recent";
  }
}

export type LocationNewsUiState =
  | "LOADING"
  | "INVALID_FILTER"
  | "REQUEST_FAILED"
  | "EMPTY"
  | "NO_MATCHES"
  | "OK";

export const LOCATION_CATEGORY_OPTIONS: Array<{ value: string; label: string }> = [
  { value: "", label: "All Categories" },
  { value: "POLITICS_GOVERNMENT", label: "Politics & Govt" },
  { value: "BUSINESS_ECONOMY", label: "Business & Economy" },
  { value: "TECHNOLOGY_AI", label: "Technology & AI" },
  { value: "ENVIRONMENT_CLIMATE", label: "Climate & Environment" },
  { value: "DISASTERS_ACCIDENTS", label: "Disasters & Emergency" },
  { value: "GEOPOLITICS_DEFENSE", label: "Geopolitics & Defense" },
  { value: "HEALTH", label: "Public Health" },
  { value: "SCIENCE_SPACE", label: "Science & Space" },
];

export function getLocationNewsUiState(
  newsStatus: string,
  feed: FirstPartyFeedResponse | null,
  isLoading: boolean
): LocationNewsUiState {
  if (newsStatus === "INVALID_FILTER") return "INVALID_FILTER";
  if (newsStatus === "REQUEST_FAILED") return "REQUEST_FAILED";
  if (isLoading && (!feed || feed.items.length === 0)) return "LOADING";
  if (!feed) return "REQUEST_FAILED";
  if (feed.status === "EMPTY") return "EMPTY";
  if (feed.status === "NO_MATCHES" || feed.items.length === 0) {
    return (feed.collectionStatus?.totalProcessedArticles ?? 0) === 0 ? "EMPTY" : "NO_MATCHES";
  }
  return "OK";
}

export function getLocationProviderBadgeLabel(provider?: string | null): string {
  if (provider === "earthpulse-crawler") return "Permitted Crawl";
  return "First-Party RSS";
}

/**
 * Applies the same Global News publish windows to Location News:
 * - 1h  = 0 to 1 hour old
 * - 24h = 0 to 24 hours old
 * - 48h = 24 to 48 hours old (excludes newest 24h)
 * - 7d  = 48 hours to 7 days old (excludes newest 48h)
 * Eligible articles are ordered newest-to-oldest by real publication timestamp.
 */
export function selectLocationNewsFeed(
  feed: FirstPartyFeedResponse | null,
  timespan: "1h" | "24h" | "48h" | "7d",
  nowMs = Date.now()
): FirstPartyFeedResponse | null {
  if (!feed) return null;
  const items = filterFeedItemsByPublishWindow(feed.items, timespan, nowMs);
  return {
    ...feed,
    items,
    status: items.length === 0 ? "NO_MATCHES" : feed.status,
    totalElements: items.length,
    totalPages: items.length > 0 ? 1 : 0,
  };
}

export function EnvironmentalDetailPanel({
  location,
  selectedLocation,
  contextData,
  isLoading,
  error,
  onClose,
  onRetry,
  onSelectCoordinates,
  activeTab,
  onTabChange,
  mobileDetent = "collapsed",
  onToggleDetent,
}: EnvironmentalDetailPanelProps) {
  const [internalTab, setInternalTab] = useState<"weather" | "news">("weather");
  const activeMainTab = activeTab ?? internalTab;
  const setActiveMainTab = useCallback(
    (tab: "weather" | "news") => {
      if (onTabChange) {
        onTabChange(tab);
      } else {
        setInternalTab(tab);
      }
    },
    [onTabChange]
  );

  // Retain last snapshot briefly so closing transition fades smoothly without flashing blank text
  const snapshotRef = useRef<{
    location: NonNullable<EnvironmentalDetailPanelProps["location"]>;
    selectedLocation?: SelectedLocation | null;
  } | null>(null);
  if (location) {
    snapshotRef.current = { location, selectedLocation };
  }
  const activeSnapshot = location
    ? { location, selectedLocation }
    : snapshotRef.current;

  const displayLocation = activeSnapshot?.location ?? null;
  const displaySelectedLocation = activeSnapshot?.selectedLocation ?? null;

  const [forecastTab, setForecastTab] = useState<"daily" | "hourly">("daily");
  const [newsTimespan, setNewsTimespan] = useState<"24h" | "48h" | "7d">("48h");
  const [newsCategory, setNewsCategory] = useState<string>("");

  const [locationFeed, setLocationFeed] = useState<FirstPartyFeedResponse | null>(null);
  const [isNewsLoading, setIsNewsLoading] = useState<boolean>(false);
  const [newsStatus, setNewsStatus] = useState<string>("OK");
  const [refreshedAt, setRefreshedAt] = useState<string | null>(null);
  const [noNewerStories, setNoNewerStories] = useState<boolean>(false);
  const [refreshError, setRefreshError] = useState<string | null>(null);

  // Location-aware local clock: advances every minute without refetching weather.
  const [timeDayNowMs, setTimeDayNowMs] = useState(() => Date.now());
  useEffect(() => {
    const intervalId = setInterval(() => setTimeDayNowMs(Date.now()), 60_000);
    return () => clearInterval(intervalId);
  }, []);

  const locationFeedRef = useRef<FirstPartyFeedResponse | null>(locationFeed);
  locationFeedRef.current = locationFeed;
  const newsRuntimeRef = useRef(createLocationNewsRequestRuntime());

  const cityName = selectedLocation?.name || location?.title || "";
  const locRegion = selectedLocation?.region ?? undefined;
  const locCountry = selectedLocation?.country ?? undefined;
  const locCountryCode = selectedLocation?.countryCode ?? undefined;
  const locLat = selectedLocation?.lat ?? location?.lat;
  const locLon = selectedLocation?.lon ?? location?.lon;

  const loadLocationNews = useCallback(
    async (
      city: string,
      timespan: "24h" | "48h" | "7d",
      category: string,
      manualRefresh = false
    ) => {
      const currentPrefs = loadUserPreferences();
      await executeLocationNewsFetch({
        runtime: newsRuntimeRef.current,
        scope: { city, timespan, category },
        manualRefresh,
        getCurrentFeed: () => locationFeedRef.current,
        fetcher: (signal, isRefresh) =>
          fetchFirstPartyLocationNews(
            {
              city: city.trim(),
              region: locRegion,
              country: locCountry,
              countryCode: locCountryCode,
              timespan,
              category: category || undefined,
              interests: currentPrefs.interests.length > 0 ? currentPrefs.interests : undefined,
              personalized: currentPrefs.enabled,
              limit: 30,
              lat: locLat,
              lon: locLon,
              refresh: isRefresh,
            },
            signal
          ),
        onStateChange: (patch) => {
          if (patch.locationFeed !== undefined) setLocationFeed(patch.locationFeed);
          if (patch.newsStatus !== undefined) setNewsStatus(patch.newsStatus);
          if (patch.isNewsLoading !== undefined) setIsNewsLoading(patch.isNewsLoading);
          if (patch.refreshedAt !== undefined) setRefreshedAt(patch.refreshedAt);
          if (patch.noNewerStories !== undefined) setNoNewerStories(patch.noNewerStories);
          if (patch.refreshError !== undefined) setRefreshError(patch.refreshError);
        },
      });
    },
    [locRegion, locCountry, locCountryCode, locLat, locLon]
  );

  useEffect(() => {
    const runtime = newsRuntimeRef.current;
    if (cityName) {
      loadLocationNews(cityName, newsTimespan, newsCategory, false);
    } else {
      setLocationFeed(null);
      setRefreshError(null);
      setRefreshedAt(null);
      setNoNewerStories(false);
    }
    return () => {
      if (runtime.abortController) {
        runtime.abortController.abort();
      }
    };
  }, [cityName, newsTimespan, newsCategory, loadLocationNews]);

  // Location News uses the same publish windows as Global News: 48h and 7d exclude the
  // newest 24h, and eligible items render newest-to-oldest by real publication time.
  const displayLocationFeed = useMemo(
    () => selectLocationNewsFeed(locationFeed, newsTimespan),
    [locationFeed, newsTimespan]
  );

  const newsArticles: PersonalizedArticleDto[] = displayLocationFeed?.items ?? [];
  const collectionStatus: FirstPartyCollectionStatusDto | undefined = locationFeed?.collectionStatus;

  // Location-aware Time & Day Context: provider timezone + real solar times for the selected location.
  // Declared before the early return so hook ordering stays unconditional.
  const timeAndDayContext = useMemo(
    () =>
      resolveTimeAndDayContext({
        timezone: contextData?.weather?.timezone ?? null,
        timezoneAbbreviation: contextData?.weather?.timezoneAbbreviation ?? null,
        sunrise: contextData?.weather?.dailyForecast?.[0]?.sunrise ?? null,
        sunset: contextData?.weather?.dailyForecast?.[0]?.sunset ?? null,
        isDay: contextData?.weather?.current?.isDay ?? null,
        nowMs: timeDayNowMs,
      }),
    [contextData, timeDayNowMs]
  );

  if (!displayLocation) return null;

  const weather = contextData?.weather;
  const airQuality = contextData?.airQuality;
  const currentW = weather?.current;
  const currentAq = airQuality?.current;
  const isNight = currentW?.isDay === 0;

  const WeatherIcon = getWeatherIconComponent(currentW?.weatherCode, currentW?.isDay ?? 1);
  const aqiInfo = getAqiCategory(currentAq?.usAqi);
  const primaryHeading = displaySelectedLocation?.name || displayLocation.title || "Selected Location";
  const subtitleText =
    displayLocation.subtitle && displayLocation.subtitle !== primaryHeading
      ? displayLocation.subtitle
      : displaySelectedLocation?.country ||
        `${displayLocation.lat >= 0 ? `${displayLocation.lat.toFixed(2)}°N` : `${Math.abs(displayLocation.lat).toFixed(2)}°S`}, ${
          displayLocation.lon >= 0 ? `${displayLocation.lon.toFixed(2)}°E` : `${Math.abs(displayLocation.lon).toFixed(2)}°W`
        }`;

  return (
    <ResponsiveSheet
      isOpen={Boolean(location)}
      side="right"
      variant="card"
      detent={mobileDetent}
      onToggleDetent={onToggleDetent}
      ariaLabel={`Location details for ${primaryHeading}`}
      testId="location-detail-card"
    >
      {/* Stable Header & Sliding Pill Segmented Control (Never Flips) */}
      <div className="shrink-0 border-b border-[var(--border-glass)] bg-[#080D18]/90 px-4 pt-3.5 pb-3 md:px-5 md:pt-4 md:pb-3.5">
        <div className="flex items-start justify-between gap-2.5">
          <div className="min-w-0">
            <h2
              className="text-[19px] md:text-[21px] font-semibold tracking-tight text-[var(--text-primary)] leading-tight truncate"
              title={formatSelectedLocationHeading(displaySelectedLocation, displayLocation.title)}
              data-testid="location-panel-heading"
            >
              {primaryHeading}
            </h2>
            <p className="mt-0.5 text-xs text-[var(--text-secondary)] truncate" data-testid="location-panel-subtitle">
              {subtitleText}
            </p>
          </div>

          <button
            type="button"
            onClick={onClose}
            className="flex min-h-[38px] min-w-[38px] shrink-0 items-center justify-center rounded-xl border border-transparent text-[var(--text-secondary)] hover:border-[var(--border-glass)] hover:bg-[var(--bg-card-inner)] hover:text-[var(--text-primary)] transition-colors focus:outline-none focus:ring-2 focus:ring-[var(--accent-cyan)]"
            aria-label="Close location panel"
            data-testid="location-close-btn"
          >
            <X className="h-4 w-4" />
          </button>
        </div>

        {/* Accessible Segmented Control with Smooth Sliding Active Highlight */}
        <div
          className="relative mt-2.5 grid grid-cols-2 rounded-xl border border-[#26344A] bg-[#050711]/90 p-1"
          role="tablist"
          aria-label="Weather or News"
          data-testid="location-segmented-switch"
        >
          <span
            aria-hidden="true"
            className={`ep-gradient-border-active pointer-events-none absolute top-1 bottom-1 left-1 w-[calc(50%-4px)] rounded-lg bg-[#121B2C] shadow-sm transition-transform duration-300 ease-[cubic-bezier(0.22,1,0.36,1)] motion-reduce:transition-none ${
              activeMainTab === "news"
                ? "translate-x-full"
                : "translate-x-0"
            }`}
          />

          <button
            type="button"
            role="tab"
            aria-selected={activeMainTab === "weather"}
            onClick={() => setActiveMainTab("weather")}
            data-testid="tab-weather"
            className={`relative z-10 flex min-h-[36px] items-center justify-center gap-1.5 rounded-lg text-xs sm:text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-cyan)] ${
              activeMainTab === "weather"
                ? "text-[var(--accent-cyan)]"
                : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
            }`}
          >
            <CloudSun className="h-3.5 w-3.5 shrink-0" />
            <span>Weather</span>
          </button>

          <button
            type="button"
            role="tab"
            aria-selected={activeMainTab === "news"}
            onClick={() => setActiveMainTab("news")}
            data-testid="tab-location-news"
            className={`relative z-10 flex min-h-[36px] items-center justify-center gap-1.5 rounded-lg text-xs sm:text-sm font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[var(--accent-cyan)] ${
              activeMainTab === "news"
                ? "text-[var(--accent-violet)]"
                : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
            }`}
          >
            <Newspaper className="h-3.5 w-3.5 shrink-0" />
            <span>News</span>
            {newsArticles.length > 0 && (
              <span
                className={`rounded-full px-1.5 py-0.5 text-[10px] font-medium ${
                  activeMainTab === "news"
                    ? "bg-[var(--accent-violet)]/20 text-[var(--accent-violet)]"
                    : "bg-[var(--bg-card-inner)] text-[var(--text-secondary)]"
                }`}
              >
                {newsArticles.length}
              </span>
            )}
          </button>
        </div>
      </div>

      {/* 3D Y-Axis Flip Stage (Dimensions Locked Across Flip) */}
      <div className="relative flex-1 min-h-0 overflow-hidden ep-flip-stage">
        <div
          className="ep-flip-inner"
          data-face={activeMainTab}
          data-testid="location-flip-container"
        >
          {/* FRONT FACE: Calm Atmospheric Weather with Condition Backdrop */}
          <div
            className="ep-flip-face ep-flip-face-front overflow-hidden"
            data-active={activeMainTab === "weather" ? "true" : "false"}
            aria-hidden={activeMainTab !== "weather"}
            data-testid="location-face-weather"
          >
            <WeatherAtmosphere
              current={currentW}
              isLoading={isLoading}
              error={error}
              isActive={Boolean(location) && activeMainTab === "weather"}
            />

            <div className="relative z-10 h-full overflow-y-auto overflow-x-hidden px-5 py-5 md:px-7 md:py-6 space-y-5 no-scrollbar">
            <LocationIntelligenceSections
              latitude={displaySelectedLocation?.lat ?? displayLocation.lat}
              longitude={displaySelectedLocation?.lon ?? displayLocation.lon}
              timezoneFallback={contextData?.weather?.timezone ?? null}
              enabled={Boolean(location)}
            />

            {isLoading && (
              <div className="flex flex-col items-center justify-center py-12 text-center space-y-3">
                <div className="h-7 w-7 animate-spin rounded-full border-2 border-[var(--accent-cyan)] border-t-transparent" />
                <p className="text-sm text-[var(--text-secondary)]">Loading local weather...</p>
              </div>
            )}

            {!isLoading && error && (
              <div className="rounded-2xl border border-[#F87171]/35 bg-[#F87171]/10 p-4 space-y-3">
                <div className="flex items-center gap-2 text-sm font-semibold text-[#F87171]">
                  <AlertTriangle className="h-4 w-4 shrink-0" />
                  <span>Unable to load local weather</span>
                </div>
                <p className="text-sm text-[var(--text-secondary)]">{error}</p>
                {onRetry && (
                  <button
                    type="button"
                    onClick={onRetry}
                    className="min-h-[44px] md:min-h-[38px] rounded-xl bg-[#F87171]/20 px-4 text-sm font-medium text-[var(--text-primary)] hover:bg-[#F87171]/30 transition-colors"
                  >
                    Retry
                  </button>
                )}
              </div>
            )}

            {!isLoading && !error && (
              <>
                {currentW ? (
                  <section className="rounded-2xl border border-[var(--border-glass)] bg-[#0D1422]/45 backdrop-blur-md p-4 md:p-5 space-y-4">
                    <div className="flex items-center justify-between gap-4">
                      <div>
                        <span className="text-[48px] md:text-[52px] font-semibold tracking-tight leading-none text-[var(--text-primary)] block">
                          {currentW.temperatureC != null
                            ? `${Math.round(currentW.temperatureC)}°C`
                            : "N/A"}
                        </span>
                        <div className="mt-2 flex flex-wrap items-center gap-x-3 gap-y-1">
                          <p className="text-base font-medium text-[var(--accent-cyan)]">
                            {currentW.condition || "Clear"}
                          </p>
                          {weather?.dailyForecast?.[0] &&
                            weather.dailyForecast[0].maxTempC != null &&
                            weather.dailyForecast[0].minTempC != null && (
                              <span
                                className="text-xs font-medium text-[var(--text-secondary)] font-mono"
                                data-testid="weather-today-hilo"
                              >
                                H {Math.round(weather.dailyForecast[0].maxTempC)}° · L{" "}
                                {Math.round(weather.dailyForecast[0].minTempC)}°
                              </span>
                            )}
                        </div>
                      </div>

                      <div className="flex h-16 w-16 shrink-0 items-center justify-center rounded-2xl bg-[#0D1422]/55 border border-[var(--border-glass)]">
                        <WeatherIcon
                          className={`h-9 w-9 ep-weather-float motion-reduce:animate-none ${
                            isNight
                              ? "text-[var(--accent-cyan)]"
                              : currentW.weatherCode === 0
                              ? "text-[#FBBF24]"
                              : "text-[var(--accent-cyan-hover)]"
                          }`}
                        />
                      </div>
                    </div>

                    {/* Focused Two-Metric Row */}
                    <div className="grid grid-cols-2 gap-3 border-t border-[var(--border-glass)] pt-3.5 text-sm">
                      <div>
                        <span className="flex items-center gap-1.5 text-xs text-[var(--text-secondary)]">
                          <Gauge className="h-3.5 w-3.5 text-[var(--accent-cyan)]" /> Feels like
                        </span>
                        <span className="mt-1 block text-base font-medium text-[var(--text-primary)]">
                          {currentW.apparentTemperatureC != null
                            ? `${Math.round(currentW.apparentTemperatureC)}°C`
                            : "—"}
                        </span>
                      </div>
                      <div>
                        <span className="flex items-center gap-1.5 text-xs text-[var(--text-secondary)]">
                          <Wind className="h-3.5 w-3.5 text-[var(--accent-cyan)]" /> Wind
                        </span>
                        <span
                          className="mt-1 block text-base font-medium text-[var(--text-primary)] truncate"
                          title={getWindDirectionCardinal(currentW.windDirectionDeg)}
                        >
                          {currentW.windSpeedKmh != null
                            ? `${Math.round(currentW.windSpeedKmh)} km/h`
                            : "—"}
                        </span>
                      </div>
                    </div>
                  </section>
                ) : (
                  <div className="rounded-2xl border border-[var(--border-glass)] bg-[#0D1422]/55 p-4 text-sm text-[var(--text-secondary)]">
                    Weather conditions are currently unavailable for this location.
                  </div>
                )}

                {/* Compact Location Time & Day Context */}
                <section
                  className="rounded-2xl border border-[var(--border-glass)] bg-[#0D1422]/45 backdrop-blur-md p-3.5 md:p-4 space-y-2"
                  data-testid="time-day-context"
                  aria-label="Local time and day context"
                >
                  <div className="flex items-center justify-between gap-2">
                    <h3 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-[var(--text-secondary)]">
                      <Clock className="h-3.5 w-3.5 text-[var(--accent-cyan)]" />
                      Time &amp; Day Context
                    </h3>
                    {timeAndDayContext.isDay ? (
                      <Sun className="h-4 w-4 shrink-0 text-[#FBBF24]" />
                    ) : (
                      <Moon className="h-4 w-4 shrink-0 text-[var(--accent-cyan)]" />
                    )}
                  </div>

                  <div className="flex items-baseline justify-between gap-2">
                    <span
                      className="text-xl font-semibold tracking-tight text-[var(--text-primary)] font-mono"
                      data-testid="time-day-local-time"
                    >
                      {timeAndDayContext.localTimeLabel}
                    </span>
                    <span
                      className="text-xs text-[var(--text-secondary)] truncate text-right"
                      data-testid="time-day-local-date"
                    >
                      {timeAndDayContext.localDateLabel}
                    </span>
                  </div>

                  <div className="flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-[var(--text-secondary)]">
                    <span className="font-medium text-[var(--text-primary)]">
                      {timeAndDayContext.timeZoneAbbreviation || timeAndDayContext.timeZone || "—"}
                    </span>
                    {timeAndDayContext.utcOffsetMinutes != null && (
                      <span className="font-mono">
                        UTC
                        {timeAndDayContext.utcOffsetMinutes >= 0 ? "+" : "-"}
                        {String(Math.floor(Math.abs(timeAndDayContext.utcOffsetMinutes) / 60)).padStart(2, "0")}:
                        {String(Math.abs(timeAndDayContext.utcOffsetMinutes) % 60).padStart(2, "0")}
                      </span>
                    )}
                    <span>
                      Day period:{" "}
                      <span className="font-medium text-[var(--text-primary)]">
                        {timeAndDayContext.dayPeriod ?? "unavailable"}
                      </span>
                    </span>
                    <span>{timeAndDayContext.isDay ? "Daytime" : "Nighttime"}</span>
                  </div>

                  {timeAndDayContext.solarApproximate ? (
                    <p className="text-[11px] text-[var(--text-muted)]" data-testid="time-day-solar-fallback">
                      Solar times unavailable — day/night status approximate.
                    </p>
                  ) : (
                    <p className="text-[11px] text-[var(--text-muted)]" data-testid="time-day-solar-times">
                      Sunrise {formatSolarTimeLabel(timeAndDayContext.sunriseMs)} · Sunset{" "}
                      {formatSolarTimeLabel(timeAndDayContext.sunsetMs)}
                    </p>
                  )}
                </section>

                {/* Compact Forecast Preview */}
                {((weather?.dailyForecast && weather.dailyForecast.length > 0) ||
                  (weather?.hourlyForecast && weather.hourlyForecast.length > 0)) && (
                  <section className="rounded-2xl border border-[var(--border-glass)] bg-[#0D1422]/55 backdrop-blur-md p-4 space-y-3">
                    <div className="flex items-center justify-between">
                      <h3 className="text-sm font-semibold text-[var(--text-primary)]">
                        Forecast
                      </h3>
                      <div className="flex rounded-xl border border-[var(--border-glass)] bg-[#050711]/75 p-0.5 text-xs">
                        <button
                          type="button"
                          onClick={() => setForecastTab("daily")}
                          className={`flex min-h-[34px] items-center gap-1 rounded-lg px-2.5 font-medium transition-colors ${
                            forecastTab === "daily"
                              ? "bg-[var(--bg-card-inner)] text-[var(--accent-cyan)]"
                              : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
                          }`}
                        >
                          <Calendar className="h-3.5 w-3.5" /> 7-Day
                        </button>
                        <button
                          type="button"
                          onClick={() => setForecastTab("hourly")}
                          className={`flex min-h-[34px] items-center gap-1 rounded-lg px-2.5 font-medium transition-colors ${
                            forecastTab === "hourly"
                              ? "bg-[var(--bg-card-inner)] text-[var(--accent-cyan)]"
                              : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
                          }`}
                        >
                          <Clock className="h-3.5 w-3.5" /> Hourly
                        </button>
                      </div>
                    </div>

                    {forecastTab === "daily" && weather?.dailyForecast && (
                      <div className="space-y-1.5">
                        {weather.dailyForecast.slice(0, 5).map((d, idx) => {
                          const { dayLabel } = formatDailyDate(d.date, idx, timeAndDayContext.timeZone ?? undefined);
                          const DayIcon = getWeatherIconComponent(d.weatherCode, 1);
                          return (
                            <div
                              key={idx}
                              className="flex items-center justify-between rounded-xl bg-[#0D1422]/65 px-3 py-2 text-sm"
                            >
                              <span className="w-16 font-medium text-[var(--text-primary)]">
                                {dayLabel}
                              </span>
                              <div className="flex items-center gap-2 min-w-0 text-xs text-[var(--text-secondary)]">
                                <DayIcon className="h-4 w-4 text-[var(--accent-cyan)] shrink-0" />
                                <span className="truncate max-w-[115px]">{d.condition}</span>
                              </div>
                              <div className="flex items-center gap-2 shrink-0 font-mono text-sm">
                                <span className="font-semibold text-[var(--text-primary)]">
                                  {d.maxTempC != null ? `${Math.round(d.maxTempC)}°` : "—"}
                                </span>
                                <span className="text-[var(--text-muted)]">
                                  {d.minTempC != null ? `${Math.round(d.minTempC)}°` : "—"}
                                </span>
                              </div>
                            </div>
                          );
                        })}
                      </div>
                    )}

                    {forecastTab === "hourly" && weather?.hourlyForecast && (
                      <div className="flex gap-2 overflow-x-auto pb-1 no-scrollbar text-center">
                        {weather.hourlyForecast.slice(0, 12).map((h, idx) => {
                          const HourIcon = getWeatherIconComponent(h.weatherCode, 1);
                          return (
                            <div
                              key={idx}
                              className="shrink-0 rounded-xl border border-[var(--border-glass)] bg-[#0D1422]/75 px-3 py-2 min-w-[58px] space-y-1"
                            >
                              <span className="block text-xs font-mono text-[var(--text-secondary)]">
                                {h.time.split("T")[1]?.slice(0, 5) || h.time}
                              </span>
                              <HourIcon className="h-4 w-4 mx-auto text-[var(--accent-cyan)]" />
                              <span className="block text-sm font-semibold text-[var(--text-primary)] font-mono">
                                {h.temperatureC != null ? `${Math.round(h.temperatureC)}°` : "—"}
                              </span>
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </section>
                )}

                {/* Concise Single-Line Air Quality Note & Source */}
                <div className="flex flex-wrap items-center justify-between gap-2 px-1 text-xs text-[var(--text-muted)]">
                  {currentAq && currentAq.usAqi != null ? (
                    <span title={airQuality?.disclaimer || "CAMS atmospheric model estimate"}>
                      AQI {currentAq.usAqi} · {currentAq.airQualityCategory || aqiInfo.label} (Model estimate)
                    </span>
                  ) : (
                    <span>
                      {contextData?.stale || weather?.stale
                        ? "Cached weather telemetry (stale)"
                        : contextData?.cached || weather?.cached
                        ? "Cached weather telemetry"
                        : "Live weather telemetry"}
                    </span>
                  )}
                  <span>
                    {weather?.attribution || "Open-Meteo"}
                    {contextData?.stale || weather?.stale ? " · Stale cache" : ""}
                  </span>
                </div>
              </>
            )}
            </div>
          </div>

          {/* BACK FACE: Readable Content-Focused News (Pinned Filters + Independent Scroll List) */}
          <div
            className="ep-flip-face ep-flip-face-back flex flex-col overflow-hidden"
            data-active={activeMainTab === "news" ? "true" : "false"}
            aria-hidden={activeMainTab !== "news"}
            data-testid="location-news-first-party-panel"
          >
            {/* Pinned Filter Bar (Stays Visible While News List Scrolls) */}
            <div
              className="relative z-20 shrink-0 border-b border-[var(--border-glass)] bg-[#080D18]/85 px-3.5 py-2.5 md:px-4 md:py-2.5"
              data-testid="location-news-filter-bar"
            >
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex shrink-0 overflow-x-auto no-scrollbar rounded-xl border border-[var(--border-glass)] bg-[#050711]/85 p-0.5 text-xs">
                  {(["24h", "48h", "7d"] as const).map((ts) => (
                    <button
                      key={ts}
                      type="button"
                      onClick={() => setNewsTimespan(ts)}
                      data-testid={`timespan-${ts}`}
                      className={`min-h-[30px] shrink-0 whitespace-nowrap rounded-lg px-2.5 font-medium transition-colors ${
                        newsTimespan === ts
                          ? "bg-[var(--bg-card-inner)] text-[var(--accent-violet)]"
                          : "text-[var(--text-secondary)] hover:text-[var(--text-primary)]"
                      }`}
                    >
                      {ts}
                    </button>
                  ))}
                </div>

                <div className="flex flex-1 sm:flex-initial items-center justify-end gap-1.5 min-w-0">
                  <DarkSelect
                    value={newsCategory}
                    onChange={setNewsCategory}
                    options={LOCATION_CATEGORY_OPTIONS.map((opt) => ({
                      value: opt.value,
                      label: opt.label,
                    }))}
                    ariaLabel="Location News Category Filter"
                    testId="location-category-select"
                    menuAlign="right"
                    className="flex-1 sm:w-40 min-w-[120px]"
                  />
                  <button
                    type="button"
                    onClick={() => loadLocationNews(cityName, newsTimespan, newsCategory, true)}
                    disabled={isNewsLoading}
                    aria-busy={isNewsLoading}
                    title="Refresh location news"
                    aria-label="Refresh Location News"
                    data-testid="location-refresh-btn"
                    className="flex min-h-[34px] min-w-[34px] shrink-0 items-center justify-center rounded-xl border border-[var(--border-glass)] bg-[#080D18] text-[var(--text-secondary)] hover:text-[var(--text-primary)] hover:bg-[var(--bg-card-inner)] transition-colors disabled:opacity-50"
                  >
                    <RefreshCw
                      className={`h-3.5 w-3.5 ${isNewsLoading ? "animate-spin text-[var(--accent-cyan)]" : ""}`}
                    />
                  </button>
                </div>
              </div>

              {(isNewsLoading || refreshError || refreshedAt) && (
                <div
                  className="mt-1.5 flex items-center justify-between gap-2 text-[11px]"
                  data-testid="location-refresh-status"
                >
                  {isNewsLoading ? (
                    <span className="inline-flex items-center gap-1.5 text-[var(--accent-cyan)]">
                      <RefreshCw className="h-3 w-3 animate-spin" />
                      <span>Refreshing location news...</span>
                    </span>
                  ) : refreshError ? (
                    <span className="inline-flex items-center gap-1.5 text-[#F87171]" data-testid="location-refresh-error">
                      <AlertCircle className="h-3 w-3 shrink-0" />
                      <span className="truncate">{refreshError}</span>
                      <button
                        type="button"
                        onClick={() => loadLocationNews(cityName, newsTimespan, newsCategory, true)}
                        className="shrink-0 font-semibold underline hover:text-[var(--text-primary)]"
                      >
                        Retry
                      </button>
                    </span>
                  ) : (
                    <span className="text-[var(--text-muted)]" data-testid="location-refreshed-label">
                      {formatLocationRefreshedLabel(refreshedAt, noNewerStories)}
                    </span>
                  )}
                </div>
              )}
            </div>

            {/* Independently Scrollable News Articles Area */}
            <div
              className="flex-1 min-h-0 overflow-y-auto overflow-x-hidden px-3.5 pt-2.5 pb-4 md:px-4 md:pt-3 md:pb-5 space-y-2.5 no-scrollbar"
              data-testid="location-news-scroll-list"
            >

            {collectionStatus &&
              (collectionStatus.dataFreshness === "STALE" ||
                collectionStatus.dataFreshness === "DORMANT" ||
                collectionStatus.dataFreshness === "ERROR") && (
                <div
                  className="rounded-xl border border-[#FBBF24]/30 bg-[#FBBF24]/10 px-3 py-2 text-xs text-[#FBBF24] flex items-center gap-2"
                  data-testid="location-stale-banner"
                >
                  <AlertCircle className="h-4 w-4 shrink-0" />
                  <span>
                    {collectionStatus.lastCollectionError
                      ? sanitizeUserFacingErrorMessage(
                          collectionStatus.lastCollectionError,
                          "Live data temporarily unavailable"
                        )
                      : `Archive last updated ${formatFreshnessAge(
                          collectionStatus.latestArticleAgeMinutes,
                          collectionStatus.latestArticlePublishedAt
                        )}.`}
                  </span>
                </div>
              )}

            {(() => {
              const uiState = getLocationNewsUiState(newsStatus, displayLocationFeed, isNewsLoading);
              if (uiState === "LOADING") {
                return (
                  <div
                    className="flex flex-col items-center justify-center py-12 text-center text-[var(--text-secondary)]"
                    data-testid="location-loading-state"
                  >
                    <RefreshCw className="h-6 w-6 animate-spin text-[var(--accent-violet)] mb-2" />
                    <span className="text-sm">Finding stories for {cityName}...</span>
                  </div>
                );
              }
              if (uiState === "REQUEST_FAILED") {
                return (
                  <div
                    className="rounded-2xl border border-[#F87171]/35 bg-[#F87171]/10 p-4 space-y-3"
                    data-testid="location-request-failed-state"
                  >
                    <div className="flex items-center gap-2 text-sm font-semibold text-[#F87171]">
                      <AlertCircle className="h-4 w-4 shrink-0" />
                      <span>Live data temporarily unavailable</span>
                    </div>
                    <p className="text-sm text-[var(--text-secondary)] leading-relaxed">
                      Unable to load local news right now.
                    </p>
                    <button
                      type="button"
                      onClick={() => loadLocationNews(cityName, newsTimespan, newsCategory, true)}
                      disabled={isNewsLoading}
                      data-testid="retry-connection-btn"
                      className="inline-flex min-h-[40px] items-center gap-2 rounded-xl border border-[#F87171]/40 bg-[#F87171]/20 px-4 text-sm font-medium text-[var(--text-primary)] hover:bg-[#F87171]/30 transition-colors"
                    >
                      <RefreshCw className={`h-4 w-4 ${isNewsLoading ? "animate-spin" : ""}`} />
                      <span>Retry</span>
                    </button>
                  </div>
                );
              }
              if (uiState === "EMPTY" || uiState === "NO_MATCHES" || uiState === "INVALID_FILTER") {
                return (
                  <div
                    className="flex flex-col items-center justify-center py-12 text-center px-3 space-y-3"
                    data-testid="empty-news-state"
                  >
                    <Newspaper className="h-8 w-8 text-[var(--text-muted)]" />
                    <p className="text-sm font-medium text-[var(--text-primary)]">
                      No local or regional news found for this location.
                    </p>
                    <p className="text-xs text-[var(--text-secondary)] max-w-xs leading-relaxed">
                      No verified articles matched {cityName} in the {newsTimespan} window.
                    </p>
                    <div className="flex flex-wrap items-center justify-center gap-2">
                      {newsCategory && (
                        <button
                          type="button"
                          onClick={() => setNewsCategory("")}
                          className="min-h-[40px] rounded-xl border border-[var(--border-glass)] bg-[var(--bg-card-inner)] px-3.5 text-xs font-medium text-[var(--text-primary)] hover:border-[var(--accent-cyan)]/50 transition-colors"
                        >
                          Clear category
                        </button>
                      )}
                      {newsTimespan !== "7d" && (
                        <button
                          type="button"
                          onClick={() => setNewsTimespan("7d")}
                          className="min-h-[40px] rounded-xl border border-[var(--accent-cyan)]/40 bg-[var(--accent-cyan)]/15 px-3.5 text-xs font-medium text-[var(--accent-cyan-hover)] hover:bg-[var(--accent-cyan)]/25 transition-colors"
                        >
                          Try last 7 days
                        </button>
                      )}
                    </div>
                  </div>
                );
              }

              return (
                <div className="space-y-2.5">
                  {newsArticles.map((art) => {
                    const cleanTitle = sanitizeNewsText(art.title) || art.title;
                    const cleanSummary = extractPublisherSummary(art.summary, 140);
                    const scopeLabel =
                      art.geographicScope === "LOCAL"
                        ? "Local"
                        : art.geographicScope === "REGIONAL"
                        ? "Regional"
                        : art.geographicScope === "NATIONAL"
                        ? "National"
                        : "Related";

                    return (
                      <article
                        key={art.id}
                        data-testid="location-news-article"
                        className="rounded-xl ep-glass-inner p-3 md:p-3.5 transition-colors duration-150 hover:border-[var(--accent-violet)]/50"
                      >
                        <div className="flex flex-wrap items-center justify-between gap-1.5 text-[11px] md:text-[12px] text-[var(--text-secondary)]">
                          <div className="flex items-center gap-1.5 min-w-0">
                            <span
                              data-testid="location-article-publisher"
                              className="font-medium text-[var(--text-secondary)] truncate"
                            >
                              {art.publisherName || art.publisherDomain}
                            </span>
                            <span
                              data-testid="relevance-badge"
                              className={`rounded-full px-2 py-0.5 text-[10.5px] md:text-[11px] font-medium shrink-0 ${
                                art.geographicScope === "LOCAL"
                                  ? "bg-[var(--accent-cyan)]/15 text-[var(--accent-cyan)]"
                                  : art.geographicScope === "REGIONAL"
                                  ? "bg-[var(--accent-violet)]/18 text-[var(--accent-violet)]"
                                  : "bg-[#0D1422]/85 text-[var(--text-secondary)]"
                              }`}
                            >
                              {scopeLabel}
                            </span>
                          </div>
                          <span className="text-[11px] md:text-[12px] text-[var(--text-muted)] shrink-0">
                            {art.publishedAt
                              ? formatNewsDate(art.publishedAt)
                              : art.collectedAt
                              ? formatNewsDate(art.collectedAt)
                              : "Recent"}
                          </span>
                        </div>

                        <h4 className="mt-1.5 text-[15px] md:text-[16px] font-semibold leading-[1.4] text-[var(--text-primary)] line-clamp-2 break-words">
                          {cleanTitle}
                        </h4>

                        {cleanSummary && (
                          <p className="mt-1.5 text-[12.5px] md:text-[13px] leading-[1.5] text-[var(--text-secondary)] line-clamp-2 break-words">
                            {cleanSummary}
                          </p>
                        )}

                        {art.correlatedEvent && (
                          <div
                            className="mt-2 flex items-center justify-between gap-2 rounded-lg border border-[var(--border-glass)] bg-[#0D1422]/80 px-2.5 py-1.5 text-[11px] md:text-[12px]"
                            data-testid="correlated-event-card"
                          >
                            <span className="truncate text-[var(--text-secondary)]">
                              {art.correlatedEvent.eventTitle}
                            </span>
                            {isValidCoordinates(
                              art.correlatedEvent.eventLatitude,
                              art.correlatedEvent.eventLongitude
                            ) &&
                              onSelectCoordinates && (
                                <button
                                  type="button"
                                  onClick={() =>
                                    onSelectCoordinates({
                                      lat: art.correlatedEvent!.eventLatitude,
                                      lon: art.correlatedEvent!.eventLongitude,
                                      heightKm: 800,
                                      eventId: art.correlatedEvent!.eventId,
                                    })
                                  }
                                  data-testid="locate-event-btn"
                                  className="shrink-0 font-medium text-[var(--accent-cyan)] hover:text-[var(--accent-cyan-hover)]"
                                >
                                  Locate
                                </button>
                              )}
                          </div>
                        )}

                        <div className="mt-2 flex items-center justify-between gap-2 pt-2 border-t border-[var(--border-glass)] text-[11px] md:text-[12px] text-[var(--text-muted)]">
                          <span className="truncate">
                            {[
                              art.primaryCategoryDisplayName,
                              art.city || art.stateProvince || art.country,
                            ]
                              .filter(Boolean)
                              .join(" · ")}
                          </span>
                          {isValidHttpUrl(art.canonicalUrl) ? (
                            <a
                              href={art.canonicalUrl}
                              target="_blank"
                              rel="noopener noreferrer"
                              className="inline-flex min-h-[30px] shrink-0 items-center gap-1 rounded-lg px-2 py-0.5 text-[12px] font-medium text-[var(--accent-cyan)] hover:bg-[var(--accent-cyan)]/15 hover:text-[var(--accent-cyan-hover)] transition-colors"
                            >
                              <span>Read Article</span>
                              <ExternalLink className="h-3.5 w-3.5" />
                            </a>
                          ) : (
                            <span>Link unavailable</span>
                          )}
                        </div>
                      </article>
                    );
                  })}
                </div>
              );
            })()}
            </div>
          </div>
        </div>
      </div>
    </ResponsiveSheet>
  );
}

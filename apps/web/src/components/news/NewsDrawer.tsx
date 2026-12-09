"use client";

import React, { useState, useEffect, useRef, useCallback, useReducer, useMemo } from "react";
import {
  Newspaper,
  X,
  Search,
  RefreshCw,
  Flame,
  CloudRain,
  ShieldAlert,
  Cpu,
  HeartPulse,
  Layers,
  Globe2,
  AlertCircle,
  Sparkles,
  Landmark,
  Coins,
  Briefcase,
  Atom,
  SlidersHorizontal,
  Check,
  Database,
  Compass,
  ChevronDown,
  ChevronUp,
  ArrowLeft,
} from "lucide-react";
import { ResponsiveSheet } from "@/components/ui/ResponsiveSheet";
import { DarkSelect, type DarkSelectOption } from "@/components/ui/DarkSelect";
import type { MobileSheetDetent } from "@/features/layout/panelState";
import { HistoricalArchiveView } from "./HistoricalArchiveView";
import { GeographicIntelligenceView } from "../geo/GeographicIntelligenceView";
import { NewsArticleCard } from "./NewsArticleCard";
import { sanitizeUserFacingErrorMessage } from "@/features/news/textSanitizer";
import {
  fetchFirstPartyFeed,
  fetchSupportedCountries,
  DEFAULT_SUPPORTED_COUNTRIES,
  CountryDefinitionDto,
  PersonalizedArticleDto,
  FirstPartyFeedResponse,
} from "@/lib/api";
import {
  loadUserPreferences,
  saveUserPreferences,
  resetUserPreferences,
  subscribeUserPreferences,
  hasAnySavedPreferences,
  SUPPORTED_INTERESTS,
  CANONICAL_CATEGORIES,
  NewsInterest,
  ProcessingCategoryId,
  UserNewsPreferences,
} from "@/features/news/userPreferences";
import {
  newsFeedQueryReducer,
  INITIAL_NEWS_FEED_QUERY,
  NewsFeedQueryState,
  NewsFeedQueryAction,
  NewsFeedTimeRange,
  CANONICAL_FEED_CATEGORIES,
  FEED_TIME_RANGES,
  COUNTRY_QUICK_PICKS,
  serializeFeedScopeKey,
  buildFirstPartyFeedRequestParams,
  filterFeedItemsByPublishWindow,
} from "@/features/news/newsFeedQuery";

export interface MobileActiveFilterChip {
  key: string;
  label: string;
  action: NewsFeedQueryAction;
}

export function buildMobileActiveFilterChips(state: NewsFeedQueryState): MobileActiveFilterChip[] {
  const chips: MobileActiveFilterChip[] = [];
  if (state.category !== "ALL") {
    const categoryLabel =
      CANONICAL_FEED_CATEGORIES.find((cat) => cat.id === state.category)?.label ?? state.category;
    chips.push({
      key: "category",
      label: categoryLabel,
      action: { type: "SET_CATEGORY", category: "ALL" },
    });
  }
  if (state.timeRange !== "30d") {
    chips.push({
      key: "timeRange",
      label: state.timeRange,
      action: { type: "SET_TIME_RANGE", timeRange: "30d" },
    });
  }
  if (state.q.trim() !== "") {
    chips.push({
      key: "q",
      label: `"${state.q.trim()}"`,
      action: { type: "SET_SEARCH_QUERY", q: "" },
    });
  }
  if (state.isDiscoveryMode) {
    chips.push({
      key: "discovery",
      label: "For You",
      action: { type: "TOGGLE_DISCOVERY_MODE" },
    });
  }
  if (state.minCorroboration) {
    chips.push({
      key: "minCorroboration",
      label: "2+ Sources",
      action: { type: "TOGGLE_MULTI_SOURCE" },
    });
  }
  if (state.breakingOnly) {
    chips.push({
      key: "breakingOnly",
      label: "Breaking",
      action: { type: "TOGGLE_BREAKING_ONLY" },
    });
  }
  return chips;
}

export interface ExternalNewsFilterRequest {
  country?: string;
  category?: string;
  nonce: number;
}

export interface NewsDrawerProps {
  isOpen: boolean;
  onClose: () => void;
  onSelectCoordinates?: (coords: { lat: number; lon: number; heightKm: number; eventId?: string }) => void;
  activeCoordinates?: { lat: number; lon: number } | null;
  onOpenEventIntelligence?: (clusterId?: string) => void;
  requestedTab?: "live" | "archive" | "geo";
  mobileDetent?: MobileSheetDetent;
  onToggleDetent?: () => void;
  onFeedSync?: (articles: PersonalizedArticleDto[], scopeKey: string) => void;
  externalFilterRequest?: ExternalNewsFilterRequest | null;
}

export type NewsTopic =
  | "ALL"
  | "POLITICS"
  | "FINANCE"
  | "ECONOMY"
  | "TECH"
  | "GEOPOLITICS"
  | "DISASTER"
  | "ENVIRONMENT"
  | "SCIENCE"
  | "HEALTH";

export type NewsTimespan = "1h" | "24h" | "48h" | "7d" | "30d";
export type NewsSortBy = "ranked" | "latest";

export type FirstPartyUiState =
  | "LOADING"
  | "INVALID_FILTER"
  | "REQUEST_FAILED"
  | "EMPTY"
  | "NO_MATCHES"
  | "OK";

export function getFirstPartyUiState(
  newsStatus: string,
  feed: FirstPartyFeedResponse | null,
  isLoading: boolean
): FirstPartyUiState {
  if (newsStatus === "INVALID_FILTER") return "INVALID_FILTER";
  if (newsStatus === "REQUEST_FAILED") return "REQUEST_FAILED";
  if (isLoading && (!feed || feed.items.length === 0)) return "LOADING";
  if (!feed) return newsStatus === "EMPTY" ? "EMPTY" : "REQUEST_FAILED";
  if (feed.status === "EMPTY") return "EMPTY";
  if (feed.status === "NO_MATCHES" || feed.items.length === 0) {
    return (feed.collectionStatus?.totalProcessedArticles ?? 0) === 0 ? "EMPTY" : "NO_MATCHES";
  }
  return "OK";
}

export const AUTO_REFRESH_INTERVAL_MS = 60_000;
export const PROCESSING_DELAY_REFRESH_MS = 15_000;
export const FOCUS_REFRESH_STALE_MS = 30_000;

export function formatFreshnessAge(ageMinutes?: number | null, latestPublishedAt?: string | null): string {
  let mins = ageMinutes;
  if ((mins == null || Number.isNaN(mins)) && latestPublishedAt) {
    const parsed = Date.parse(latestPublishedAt);
    if (!Number.isNaN(parsed)) {
      mins = Math.max(0, Math.floor((Date.now() - parsed) / 60_000));
    }
  }
  if (mins == null || Number.isNaN(mins)) return "No articles";
  if (mins < 1) return "< 1m ago";
  if (mins < 60) return `${mins}m ago`;
  const hours = Math.floor(mins / 60);
  if (hours < 48) return `${hours}h ago`;
  return `${Math.floor(hours / 24)}d ago`;
}

export function getFreshnessBadgeClass(dataFreshness?: string | null): string {
  switch (dataFreshness) {
    case "FRESH":
      return "bg-emerald-500/15 text-emerald-300 border-emerald-400/40";
    case "RECENT":
      return "bg-pulse-cyan/15 text-pulse-cyan border-pulse-cyan/35";
    case "STALE":
    case "DORMANT":
      return "bg-amber-500/15 text-amber-300 border-amber-400/40";
    case "ERROR":
      return "bg-rose-500/15 text-rose-300 border-rose-400/45";
    default:
      return "bg-[#121B2C] text-[#A5B2C8] border-[#26344A]";
  }
}

export function getNextAutoRefreshDelayMs(
  autoRefreshEnabled: boolean,
  isOpen: boolean,
  activeTab: string,
  processingDelayed?: boolean
): number | null {
  if (!autoRefreshEnabled || !isOpen || activeTab !== "live") return null;
  return processingDelayed ? PROCESSING_DELAY_REFRESH_MS : AUTO_REFRESH_INTERVAL_MS;
}

export function shouldTriggerVisibilityRefresh(params: {
  autoRefreshEnabled: boolean;
  isOpen: boolean;
  activeTab: string;
  isHidden: boolean;
  isLoading: boolean;
  lastSyncedAtMs: number | null;
  nowMs: number;
}): boolean {
  if (!params.autoRefreshEnabled || !params.isOpen || params.activeTab !== "live" || params.isHidden || params.isLoading) {
    return false;
  }
  if (params.lastSyncedAtMs == null) return true;
  return params.nowMs - params.lastSyncedAtMs >= FOCUS_REFRESH_STALE_MS;
}

export const TOPIC_PRESETS: Array<{ id: NewsTopic; label: string; icon: React.ElementType }> = [
  { id: "ALL", label: "All Categories", icon: Layers },
  { id: "POLITICS", label: "Politics & Govt", icon: Landmark },
  { id: "FINANCE", label: "Finance & Banking", icon: Coins },
  { id: "ECONOMY", label: "Business & Economy", icon: Briefcase },
  { id: "TECH", label: "Technology & AI", icon: Cpu },
  { id: "GEOPOLITICS", label: "Geopolitics & Defense", icon: ShieldAlert },
  { id: "DISASTER", label: "Disasters & Emergency", icon: Flame },
  { id: "ENVIRONMENT", label: "Climate & Environment", icon: CloudRain },
  { id: "SCIENCE", label: "Science & Space", icon: Atom },
  { id: "HEALTH", label: "Public Health", icon: HeartPulse },
];

const COUNTRY_FLAGS: Record<string, string> = {
  IN: "🇮🇳",
  US: "🇺🇸",
  GB: "🇬🇧",
  CN: "🇨🇳",
  JP: "🇯🇵",
  DE: "🇩🇪",
  FR: "🇫🇷",
  RU: "🇷🇺",
  BR: "🇧🇷",
  CA: "🇨🇦",
  AU: "🇦🇺",
  KR: "🇰🇷",
  IT: "🇮🇹",
  ID: "🇮🇩",
  MX: "🇲🇽",
  SA: "🇸🇦",
  TR: "🇹🇷",
  ZA: "🇿🇦",
  NG: "🇳🇬",
  EG: "🇪🇬",
  PK: "🇵🇰",
  BD: "🇧🇩",
  UA: "🇺🇦",
  IR: "🇮🇷",
};

export function NewsDrawer({
  isOpen,
  onClose,
  onSelectCoordinates,
  activeCoordinates,
  onOpenEventIntelligence,
  requestedTab = "live",
  mobileDetent = "expanded",
  onToggleDetent,
  onFeedSync,
  externalFilterRequest,
}: NewsDrawerProps) {
  const [activeTab, setActiveTab] = useState<"live" | "archive" | "geo">(requestedTab);
  useEffect(() => {
    setActiveTab(requestedTab);
  }, [requestedTab]);

  const onFeedSyncRef = useRef(onFeedSync);
  onFeedSyncRef.current = onFeedSync;

  const [feedEnvelope, setFeedEnvelope] = useState<{
    scopeKey: string;
    data: FirstPartyFeedResponse;
  } | null>(null);
  const [queryState, dispatchQuery] = useReducer(newsFeedQueryReducer, INITIAL_NEWS_FEED_QUERY);
  const [debouncedSearchQuery, setDebouncedSearchQuery] = useState<string>("");
  const lastFetchedScopeKeyRef = useRef<string | null>(null);

  useEffect(() => {
    if (!externalFilterRequest) return;
    dispatchQuery({ type: "SET_COUNTRY", country: externalFilterRequest.country ?? "" });
    dispatchQuery({
      type: "SET_CATEGORY",
      category: externalFilterRequest.category || "ALL",
    });
  }, [externalFilterRequest]);

  const selectedCountry = queryState.country;
  const topic = queryState.category;
  const searchQuery = queryState.q;
  const timespan = queryState.timeRange;
  const sortBy = queryState.sortBy;
  const isDiscoveryMode = queryState.isDiscoveryMode;
  const discoveryPreset = queryState.discoveryPreset;
  const minCorroboration = queryState.minCorroboration ?? "";
  const breakingOnly = queryState.breakingOnly;
  const discoveryPage = queryState.page;

  const [showFiltersPanel, setShowFiltersPanel] = useState<boolean>(false);
  const [showDiagnostics, setShowDiagnostics] = useState<boolean>(false);
  const [isInterestsOpen, setIsInterestsOpen] = useState<boolean>(false);
  const [interestsTab, setInterestsTab] = useState<"topics" | "geo">("topics");
  const [customPlaceInput, setCustomPlaceInput] = useState<string>("");
  const [saveFeedback, setSaveFeedback] = useState<boolean>(false);

  const [supportedCountries, setSupportedCountries] = useState<CountryDefinitionDto[]>(DEFAULT_SUPPORTED_COUNTRIES);
  const [isLoading, setIsLoading] = useState<boolean>(false);
  const [newsStatus, setNewsStatus] = useState<string>("OK");
  const [autoRefreshEnabled, setAutoRefreshEnabled] = useState<boolean>(true);
  const [lastSyncedAt, setLastSyncedAt] = useState<string | null>(null);
  const lastSyncedAtMsRef = useRef<number | null>(null);

  const [preferences, setPreferences] = useState<UserNewsPreferences>(loadUserPreferences);

  useEffect(() => {
    const unsubscribe = subscribeUserPreferences((updated) => {
      setPreferences(updated);
    });
    return unsubscribe;
  }, []);

  const abortRef = useRef<AbortController | null>(null);
  const requestSeqRef = useRef<number>(0);
  const activeCoordinatesRef = useRef<{ lat: number; lon: number } | null | undefined>(activeCoordinates);
  activeCoordinatesRef.current = activeCoordinates;

  useEffect(() => {
    let isMounted = true;
    fetchSupportedCountries().then((list) => {
      if (isMounted && list && list.length > 0) {
        setSupportedCountries(list);
      }
    });
    return () => {
      isMounted = false;
    };
  }, []);

  const loadNews = useCallback(
    async (
      targetQuery: NewsFeedQueryState,
      coords?: { lat: number; lon: number } | null,
      silent?: boolean,
      prefsOverride?: UserNewsPreferences
    ) => {
      if (abortRef.current) {
        abortRef.current.abort();
      }
      const controller = new AbortController();
      abortRef.current = controller;
      const currentSeq = ++requestSeqRef.current;
      const currentPrefs = prefsOverride ?? loadUserPreferences();

      const scopeKey = serializeFeedScopeKey(targetQuery);
      if (!silent) {
        setIsLoading(true);
        setNewsStatus("OK");
      }
      try {
        const effectivePrefs =
          targetQuery.isDiscoveryMode && !currentPrefs.enabled
            ? { ...currentPrefs, enabled: true }
            : currentPrefs;
        const requestPayload = buildFirstPartyFeedRequestParams(targetQuery, effectivePrefs, coords);
        const res = await fetchFirstPartyFeed(requestPayload, controller.signal);

        if (currentSeq !== requestSeqRef.current || controller.signal.aborted) {
          return;
        }

        if (res) {
          setFeedEnvelope({ scopeKey, data: res });
          setNewsStatus(res.status);
          onFeedSyncRef.current?.(
            filterFeedItemsByPublishWindow(res.items ?? [], targetQuery.timeRange),
            scopeKey
          );
          const nowMs = Date.now();
          lastSyncedAtMsRef.current = nowMs;
          setLastSyncedAt(new Date(nowMs).toISOString());
        } else {
          setFeedEnvelope(null);
          setNewsStatus("REQUEST_FAILED");
        }
      } catch (err: unknown) {
        if (err instanceof Error && err.name === "AbortError") return;
        if (currentSeq !== requestSeqRef.current || controller.signal.aborted) return;
        setNewsStatus("REQUEST_FAILED");
        setFeedEnvelope(null);
      } finally {
        if (currentSeq === requestSeqRef.current && !controller.signal.aborted) {
          setIsLoading(false);
        }
      }
    },
    []
  );

  // Debounce ONLY free-text search; immediate clear when emptied.
  useEffect(() => {
    if (queryState.q === "") {
      setDebouncedSearchQuery("");
      return;
    }
    const timer = setTimeout(() => {
      setDebouncedSearchQuery(queryState.q);
    }, 300);
    return () => clearTimeout(timer);
  }, [queryState.q]);

  const effectiveQuery = useMemo<NewsFeedQueryState>(
    () => ({
      ...queryState,
      q: debouncedSearchQuery,
    }),
    [queryState, debouncedSearchQuery]
  );

  const activeScopeKey = useMemo(() => serializeFeedScopeKey(effectiveQuery), [effectiveQuery]);
  const feed = feedEnvelope && feedEnvelope.scopeKey === activeScopeKey ? feedEnvelope.data : null;
  const displayFeed = useMemo(() => {
    if (!feed) return null;
    const items = filterFeedItemsByPublishWindow(feed.items, effectiveQuery.timeRange);
    if (items.length === feed.items.length) {
      return { ...feed, items };
    }
    const totalPages = feed.size > 0 ? Math.ceil(items.length / feed.size) : 0;
    return {
      ...feed,
      items,
      status: items.length === 0 ? "NO_MATCHES" : feed.status,
      totalElements: items.length,
      totalPages,
      isLast: totalPages === 0 || feed.page + 1 >= totalPages,
    };
  }, [feed, effectiveQuery.timeRange]);
  const isScopeTransitionPending =
    isOpen &&
    activeTab === "live" &&
    feedEnvelope?.scopeKey !== activeScopeKey &&
    (lastFetchedScopeKeyRef.current !== activeScopeKey || newsStatus !== "REQUEST_FAILED");
  const effectiveLoading = isLoading || isScopeTransitionPending;

  const handleTogglePersonalization = () => {
    const nextEnabled = !preferences.enabled;
    const updated = { ...preferences, enabled: nextEnabled };
    setPreferences(updated);
    saveUserPreferences(updated);
    dispatchQuery({ type: "SET_PAGE", page: 0 });
    loadNews({ ...effectiveQuery, page: 0 }, activeCoordinates, false, updated);
  };

  const handleToggleInterest = (interestId: NewsInterest) => {
    const exists = preferences.interests.includes(interestId);
    const nextInterests = exists
      ? preferences.interests.filter((i) => i !== interestId)
      : [...preferences.interests, interestId];
    setPreferences((prev) => ({ ...prev, interests: nextInterests }));
  };

  const handleTogglePreferredCategory = (catId: ProcessingCategoryId) => {
    const prevList = preferences.preferredCategories ?? [];
    const nextList = prevList.includes(catId)
      ? prevList.filter((c) => c !== catId)
      : [...prevList, catId];
    setPreferences((prev) => ({ ...prev, preferredCategories: nextList }));
  };

  const handleTogglePreferredCountry = (code: string) => {
    const clean = code.toUpperCase();
    const prevList = preferences.preferredCountries ?? [];
    const nextList = prevList.includes(clean)
      ? prevList.filter((c) => c !== clean)
      : [...prevList, clean];
    setPreferences((prev) => ({ ...prev, preferredCountries: nextList }));
  };

  const handleAddPreferredPlace = () => {
    const clean = customPlaceInput.trim();
    if (clean.length < 2) return;
    const prevCities = preferences.preferredCities ?? [];
    if (!prevCities.some((c) => c.toLowerCase() === clean.toLowerCase())) {
      setPreferences((prev) => ({
        ...prev,
        preferredCities: [...prevCities, clean],
      }));
    }
    setCustomPlaceInput("");
  };

  const handleRemovePreferredCity = (city: string) => {
    const prevCities = preferences.preferredCities ?? [];
    setPreferences((prev) => ({
      ...prev,
      preferredCities: prevCities.filter((c) => c !== city),
    }));
  };

  const handleRemovePreferredRegion = (region: string) => {
    const prevRegions = preferences.preferredRegions ?? [];
    setPreferences((prev) => ({
      ...prev,
      preferredRegions: prevRegions.filter((r) => r !== region),
    }));
  };

  const handleSavePreferences = () => {
    const saved = saveUserPreferences(preferences);
    setPreferences(saved);
    setSaveFeedback(true);
    setTimeout(() => setSaveFeedback(false), 2000);
    dispatchQuery({ type: "SET_PAGE", page: 0 });
    loadNews({ ...effectiveQuery, page: 0 }, activeCoordinates, false, saved);
  };

  const handleResetPreferences = () => {
    const reset = resetUserPreferences();
    setPreferences(reset);
    dispatchQuery({ type: "SET_PAGE", page: 0 });
    loadNews({ ...effectiveQuery, page: 0 }, activeCoordinates, false, reset);
  };

  // Immediate fetch (0ms) on country, category, timeline, sort, or page changes.
  // Coordinates are read from ref so subtle globe auto-rotation never aborts active filter fetches.
  useEffect(() => {
    if (!isOpen || activeTab !== "live") return;
    lastFetchedScopeKeyRef.current = activeScopeKey;
    loadNews(effectiveQuery, activeCoordinatesRef.current);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isOpen, activeTab, activeScopeKey, loadNews]);

  useEffect(() => {
    const delayMs = getNextAutoRefreshDelayMs(
      autoRefreshEnabled,
      isOpen,
      activeTab,
      feed?.collectionStatus?.processingDelayed
    );
    if (delayMs == null) return;

    const triggerSilentRefresh = () => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
      loadNews(effectiveQuery, activeCoordinatesRef.current, true);
    };

    const intervalId = setInterval(triggerSilentRefresh, delayMs);
    const onVisibilityOrFocus = () => {
      if (typeof document === "undefined") return;
      if (
        shouldTriggerVisibilityRefresh({
          autoRefreshEnabled,
          isOpen,
          activeTab,
          isHidden: document.visibilityState === "hidden",
          isLoading,
          lastSyncedAtMs: lastSyncedAtMsRef.current,
          nowMs: Date.now(),
        })
      ) {
        triggerSilentRefresh();
      }
    };

    if (typeof document !== "undefined") {
      document.addEventListener("visibilitychange", onVisibilityOrFocus);
    }
    if (typeof window !== "undefined") {
      window.addEventListener("focus", onVisibilityOrFocus);
    }

    return () => {
      clearInterval(intervalId);
      if (typeof document !== "undefined") {
        document.removeEventListener("visibilitychange", onVisibilityOrFocus);
      }
      if (typeof window !== "undefined") {
        window.removeEventListener("focus", onVisibilityOrFocus);
      }
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [
    autoRefreshEnabled,
    isOpen,
    activeTab,
    feed?.collectionStatus?.processingDelayed,
    isLoading,
    activeScopeKey,
    loadNews,
  ]);

  useEffect(() => {
    return () => {
      if (abortRef.current) {
        abortRef.current.abort();
      }
    };
  }, []);

  const mobileFilterChips = useMemo(() => buildMobileActiveFilterChips(queryState), [queryState]);
  const mobileAdvancedFiltersCount = mobileFilterChips.length;

  const activeFiltersCount =
    (queryState.country !== "" ? 1 : 0) + mobileAdvancedFiltersCount;

  const countrySelectOptions = useMemo<DarkSelectOption[]>(
    () => [
      { value: "", label: "All Countries" },
      ...supportedCountries.map((c) => ({
        value: c.code,
        prefix: COUNTRY_FLAGS[c.code],
        label: c.name,
      })),
    ],
    [supportedCountries]
  );

  const categorySelectOptions = useMemo<DarkSelectOption[]>(
    () =>
      CANONICAL_FEED_CATEGORIES.map((cat) => ({
        value: cat.id,
        label: cat.label,
      })),
    []
  );

  const discoveryPresetOptions = useMemo<DarkSelectOption[]>(
    () => [
      { value: "top_stories", label: "For You Mix" },
      { value: "topics", label: "By Topics" },
      { value: "geographic", label: "By Regions" },
      { value: "events", label: "By Events" },
    ],
    []
  );

  const activeCountryName = selectedCountry
    ? supportedCountries.find((c) => c.code === selectedCountry)?.name ?? selectedCountry
    : "Global";

  const renderMyInterestsPanel = (scope: "desktop" | "mobile") => {
    const prefix = scope === "mobile" ? "mobile-" : "";
    return (
      <div
        className="space-y-2.5 border-t border-[#26344A] pt-3"
        data-testid={`${prefix}my-interests-panel`}
      >
        <div className="flex items-center justify-between">
          <span className="text-xs font-semibold text-[#F4F7FF]">Personalization</span>
          <button
            type="button"
            onClick={handleTogglePersonalization}
            data-testid={`${prefix}personalization-toggle-switch`}
            className={`min-h-[32px] rounded-full border px-3 text-xs font-medium ${
              preferences.enabled
                ? "border-[#38BDF8] bg-[#38BDF8]/15 text-[#38BDF8]"
                : "border-[#26344A] text-[#A5B2C8]"
            }`}
          >
            {preferences.enabled ? "Enabled" : "Disabled"}
          </button>
        </div>

        <div className="flex gap-2 text-xs">
          <button
            type="button"
            onClick={() => setInterestsTab("topics")}
            className={`rounded-lg px-2.5 py-1 ${
              interestsTab === "topics" ? "bg-[#121B2C] text-[#38BDF8]" : "text-[#A5B2C8]"
            }`}
          >
            Topics
          </button>
          <button
            type="button"
            onClick={() => setInterestsTab("geo")}
            className={`rounded-lg px-2.5 py-1 ${
              interestsTab === "geo" ? "bg-[#121B2C] text-[#38BDF8]" : "text-[#A5B2C8]"
            }`}
          >
            Places
          </button>
        </div>

        {interestsTab === "topics" ? (
          <div className="space-y-2">
            <div className="grid grid-cols-2 gap-1.5">
              {SUPPORTED_INTERESTS.map((interest) => {
                const selected = preferences.interests.includes(interest.id);
                return (
                  <button
                    key={interest.id}
                    type="button"
                    onClick={() => handleToggleInterest(interest.id)}
                    data-testid={`${prefix}interest-chip-${interest.id.toLowerCase()}`}
                    className={`flex min-h-[36px] items-center justify-between rounded-lg border px-2.5 text-xs ${
                      selected
                        ? "border-[#38BDF8]/50 bg-[#38BDF8]/15 text-[#38BDF8]"
                        : "border-[#26344A] text-[#A5B2C8]"
                    }`}
                  >
                    <span className="truncate">{interest.label}</span>
                    {selected && <Check className="h-3 w-3 shrink-0" />}
                  </button>
                );
              })}
            </div>
            <div className="flex flex-wrap gap-1.5">
              {CANONICAL_CATEGORIES.filter((cat) =>
                [
                  "ENERGY_INFRASTRUCTURE",
                  "EDUCATION",
                  "SPORTS",
                  "ENTERTAINMENT",
                  "CRIME_PUBLIC_SAFETY",
                ].includes(cat.id)
              ).map((cat) => {
                const active = (preferences.preferredCategories ?? []).includes(cat.id);
                return (
                  <button
                    key={cat.id}
                    type="button"
                    onClick={() => handleTogglePreferredCategory(cat.id)}
                    className={`rounded-lg border px-2 py-1 text-xs ${
                      active
                        ? "border-[#8B5CF6]/50 bg-[#8B5CF6]/15 text-[#8B5CF6]"
                        : "border-[#26344A] text-[#A5B2C8]"
                    }`}
                  >
                    {cat.label}
                  </button>
                );
              })}
            </div>
          </div>
        ) : (
          <div className="space-y-2">
            <div className="flex flex-wrap gap-1.5">
              {["IN", "US", "GB", "JP", "DE", "FR", "CN", "AU"].map((code) => {
                const active = (preferences.preferredCountries ?? []).includes(code);
                return (
                  <button
                    key={code}
                    type="button"
                    onClick={() => handleTogglePreferredCountry(code)}
                    className={`rounded-lg border px-2.5 py-1 text-xs ${
                      active
                        ? "border-[#38BDF8]/50 bg-[#38BDF8]/15 text-[#38BDF8]"
                        : "border-[#26344A] text-[#A5B2C8]"
                    }`}
                  >
                    {COUNTRY_FLAGS[code] ? `${COUNTRY_FLAGS[code]} ` : ""}
                    {code}
                  </button>
                );
              })}
            </div>
            <div className="flex gap-1.5">
              <input
                type="text"
                value={customPlaceInput}
                onChange={(e) => setCustomPlaceInput(e.target.value)}
                onKeyDown={(e) => {
                  if (e.key === "Enter") {
                    e.preventDefault();
                    handleAddPreferredPlace();
                  }
                }}
                placeholder="Add city or region..."
                data-testid={`${prefix}preferred-location-input`}
                className="flex-1 rounded-lg border border-[#26344A] bg-[#0D1422] px-2.5 py-1.5 text-xs text-[#F4F7FF]"
              />
              <button
                type="button"
                onClick={handleAddPreferredPlace}
                data-testid={`${prefix}add-preferred-location-btn`}
                className="rounded-lg border border-[#38BDF8]/40 bg-[#38BDF8]/15 px-3 text-xs font-medium text-[#38BDF8]"
              >
                Add
              </button>
            </div>
            {((preferences.preferredCities?.length ?? 0) > 0 ||
              (preferences.preferredRegions?.length ?? 0) > 0) && (
              <div className="flex flex-wrap gap-1.5 text-xs">
                {(preferences.preferredCities ?? []).map((city) => (
                  <span
                    key={`city-${city}`}
                    className="inline-flex items-center gap-1 rounded-full bg-[#34D399]/15 px-2.5 py-0.5 text-[#34D399]"
                  >
                    {city}
                    <button type="button" onClick={() => handleRemovePreferredCity(city)}>
                      ×
                    </button>
                  </span>
                ))}
                {(preferences.preferredRegions ?? []).map((reg) => (
                  <span
                    key={`reg-${reg}`}
                    className="inline-flex items-center gap-1 rounded-full bg-[#38BDF8]/15 px-2.5 py-0.5 text-[#38BDF8]"
                  >
                    {reg}
                    <button type="button" onClick={() => handleRemovePreferredRegion(reg)}>
                      ×
                    </button>
                  </span>
                ))}
              </div>
            )}
          </div>
        )}

        <div className="flex items-center justify-between pt-2 border-t border-[#26344A]/70 text-xs">
          <div className="flex items-center gap-2">
            <button
              type="button"
              onClick={handleSavePreferences}
              data-testid={`${prefix}save-preferences-btn`}
              className="ep-btn-primary min-h-[34px] rounded-xl px-3.5 font-semibold"
            >
              {saveFeedback ? "Saved" : "Save"}
            </button>
            <button
              type="button"
              onClick={handleResetPreferences}
              data-testid={`${prefix}reset-interests-btn`}
              className="min-h-[34px] rounded-lg px-2.5 text-[#A5B2C8] hover:text-[#F87171]"
            >
              Reset
            </button>
          </div>
          <button
            type="button"
            onClick={() => setAutoRefreshEnabled((prev) => !prev)}
            data-testid={`${prefix}auto-refresh-toggle-btn`}
            className="text-xs text-[#A5B2C8] hover:text-[#F4F7FF]"
          >
            Auto-refresh: {autoRefreshEnabled ? "On" : "Off"}
          </button>
        </div>
      </div>
    );
  };

  return (
    <ResponsiveSheet
      isOpen={isOpen}
      side="left"
      detent={mobileDetent}
      onToggleDetent={onToggleDetent}
      ariaLabel="Global News"
      testId="global-news-panel"
    >
      {/* Clean Header */}
      <div className="shrink-0 flex items-center justify-between gap-2 border-b border-[#26344A] bg-[#080D18]/90 px-3.5 py-2 md:px-5 md:py-3.5">
        <div className="flex items-center gap-2.5 md:gap-3 min-w-0">
          {activeTab !== "live" ? (
            <button
              type="button"
              onClick={() => setActiveTab("live")}
              className="flex min-h-[36px] items-center gap-1.5 rounded-lg text-sm font-medium text-[#38BDF8] hover:text-[#7DD3FC] transition-colors"
            >
              <ArrowLeft className="h-4 w-4" />
              <span>Global News</span>
            </button>
          ) : (
            <>
              <Newspaper className="h-5 w-5 text-[#38BDF8] shrink-0" />
              <div className="min-w-0">
                <h2 className="text-[17px] md:text-[20px] font-semibold tracking-tight text-[#F4F7FF] leading-tight truncate">
                  Global News
                </h2>
                <p
                  className="md:hidden text-[11px] font-medium text-[#A5B2C8] leading-tight truncate"
                  data-testid="mobile-reports-count-label"
                >
                  {`${activeCountryName} • ${
                    effectiveLoading && !displayFeed ? "Loading..." : `${displayFeed?.totalElements ?? 0} stories`
                  }`}
                </p>
              </div>
            </>
          )}
        </div>

        <div className="flex items-center gap-1.5">
          {activeTab === "live" && (
            <button
              type="button"
              onClick={() => loadNews(effectiveQuery, activeCoordinates)}
              disabled={isLoading}
              title="Refresh news"
              aria-label="Refresh News Feed"
              className="flex min-h-[44px] min-w-[44px] md:min-h-[36px] md:min-w-[36px] items-center justify-center rounded-xl text-[#A5B2C8] hover:text-[#F4F7FF] hover:bg-[#121B2C] transition-colors disabled:opacity-50"
            >
              <RefreshCw className={`h-4 w-4 ${isLoading ? "animate-spin text-[#38BDF8]" : ""}`} />
            </button>
          )}
          <button
            type="button"
            onClick={onClose}
            title="Close Global News"
            aria-label="Close Global News"
            data-testid="global-news-close-btn"
            className="flex min-h-[44px] min-w-[44px] md:min-h-[36px] md:min-w-[36px] items-center justify-center rounded-xl text-[#A5B2C8] hover:text-[#F4F7FF] hover:bg-[#121B2C] transition-colors"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      </div>

      {activeTab === "geo" ? (
        <div className="flex-1 overflow-hidden flex flex-col">
          <div className="border-b border-[#26344A] px-5 py-2.5 text-sm font-medium text-[#A5B2C8] flex items-center gap-2">
            <Compass className="h-4 w-4 text-[#8B5CF6]" />
            <span>Geographic &amp; Category Explorer</span>
          </div>
          <GeographicIntelligenceView onSelectCoordinates={onSelectCoordinates} />
        </div>
      ) : activeTab === "archive" ? (
        <div className="flex-1 overflow-hidden flex flex-col">
          <div className="border-b border-[#26344A] px-5 py-2.5 text-sm font-medium text-[#A5B2C8] flex items-center gap-2">
            <Database className="h-4 w-4 text-[#38BDF8]" />
            <span>Historical Archive</span>
          </div>
          <HistoricalArchiveView onSelectCoordinates={onSelectCoordinates} />
        </div>
      ) : (
        <>
          {/* Mobile Compact Reading Controls (< 768px): keeps cards starting near the top */}
          <div
            data-testid="mobile-news-controls"
            className="md:hidden relative z-20 shrink-0 border-b border-[#26344A] bg-[#080D18]/85 px-3 py-2.5 space-y-2"
          >
            <div className="flex items-center gap-1.5">
              <div className="flex-1 min-w-0">
                <DarkSelect
                  value={selectedCountry}
                  onChange={(val) => dispatchQuery({ type: "SET_COUNTRY", country: val })}
                  options={countrySelectOptions}
                  ariaLabel="Country Filter"
                  testId="mobile-country-filter-select"
                />
              </div>

              <div className="flex shrink-0 rounded-xl border border-[#26344A] bg-[#050711]/90 p-0.5 text-xs">
                <button
                  type="button"
                  onClick={() => dispatchQuery({ type: "SET_SORT_BY", sortBy: "ranked" })}
                  data-testid="mobile-sort-mode-ranked-btn"
                  aria-pressed={sortBy === "ranked"}
                  className={`min-h-[36px] rounded-lg px-2 font-medium transition-colors ${
                    sortBy === "ranked"
                      ? "bg-[#121B2C] text-[#38BDF8]"
                      : "text-[#A5B2C8] hover:text-[#F4F7FF]"
                  }`}
                >
                  Top
                </button>
                <button
                  type="button"
                  onClick={() => dispatchQuery({ type: "SET_SORT_BY", sortBy: "latest" })}
                  data-testid="mobile-sort-mode-latest-btn"
                  aria-pressed={sortBy === "latest"}
                  className={`min-h-[36px] rounded-lg px-2 font-medium transition-colors ${
                    sortBy === "latest"
                      ? "bg-[#121B2C] text-[#38BDF8]"
                      : "text-[#A5B2C8] hover:text-[#F4F7FF]"
                  }`}
                >
                  Latest
                </button>
              </div>

              <button
                type="button"
                onClick={() => setShowFiltersPanel(true)}
                data-testid="mobile-filters-toggle-btn"
                aria-expanded={showFiltersPanel}
                className={`flex min-h-[40px] shrink-0 items-center gap-1.5 rounded-xl border px-2.5 text-xs font-medium transition-colors ${
                  showFiltersPanel || mobileAdvancedFiltersCount > 0
                    ? "border-[#38BDF8]/50 bg-[#38BDF8]/15 text-[#38BDF8]"
                    : "border-[#26344A] bg-[#050711]/90 text-[#F4F7FF]"
                }`}
              >
                <SlidersHorizontal className="h-3.5 w-3.5 shrink-0" />
                <span>Filters</span>
                {mobileAdvancedFiltersCount > 0 && (
                  <span
                    data-testid="mobile-active-filters-count"
                    className="rounded-full bg-[#38BDF8]/25 px-1.5 text-[11px] font-semibold text-[#7DD3FC]"
                  >
                    {mobileAdvancedFiltersCount}
                  </span>
                )}
              </button>
            </div>

            {mobileFilterChips.length > 0 && (
              <div
                data-testid="mobile-active-filter-chips"
                className="flex flex-wrap items-center gap-1.5 pt-0.5"
              >
                {mobileFilterChips.map((chip) => (
                  <button
                    key={chip.key}
                    type="button"
                    onClick={() => dispatchQuery(chip.action)}
                    data-testid={`mobile-chip-remove-${chip.key}`}
                    className="inline-flex min-h-[28px] items-center gap-1 rounded-full border border-[#38BDF8]/35 bg-[#38BDF8]/12 px-2.5 text-[11px] font-medium text-[#7DD3FC]"
                  >
                    <span className="truncate max-w-[140px]">{chip.label}</span>
                    <X className="h-3 w-3 shrink-0" />
                  </button>
                ))}
                <button
                  type="button"
                  onClick={() => dispatchQuery({ type: "CLEAR_FILTERS" })}
                  data-testid="mobile-clear-chips-btn"
                  className="min-h-[28px] px-1.5 text-[11px] font-medium text-[#A5B2C8] hover:text-[#F4F7FF]"
                >
                  Clear all
                </button>
              </div>
            )}
          </div>

          {/* Mobile Advanced Filters Sheet */}
          {showFiltersPanel && (
            <div
              className="md:hidden fixed inset-0 z-40 flex flex-col justify-end bg-black/75"
              role="dialog"
              aria-modal="true"
              aria-label="Global News Filters"
            >
              <div
                className="flex max-h-[85dvh] flex-col rounded-t-[20px] border-t border-[#26344A] bg-[#080D18] shadow-2xl"
                data-testid="mobile-filters-sheet"
              >
                <div className="flex items-center justify-between border-b border-[#26344A] px-4 py-3">
                  <div>
                    <h3 className="text-base font-semibold text-[#F4F7FF]">News Filters</h3>
                    <p className="text-xs text-[#A5B2C8]">
                      {`${activeCountryName} • ${
                        effectiveLoading && !displayFeed ? "Updating..." : `${displayFeed?.totalElements ?? 0} stories`
                      }`}
                    </p>
                  </div>
                  <div className="flex items-center gap-1.5">
                    {activeFiltersCount > 0 && (
                      <button
                        type="button"
                        onClick={() => dispatchQuery({ type: "CLEAR_FILTERS" })}
                        data-testid="mobile-filters-clear-btn"
                        className="min-h-[36px] rounded-xl border border-[#26344A] bg-[#0D1422] px-2.5 text-xs font-medium text-[#A5B2C8] hover:text-[#F4F7FF]"
                      >
                        Reset
                      </button>
                    )}
                    <button
                      type="button"
                      onClick={() => setShowFiltersPanel(false)}
                      data-testid="mobile-filters-close-btn"
                      aria-label="Close News Filters"
                      className="flex min-h-[40px] min-w-[40px] items-center justify-center rounded-xl text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#F4F7FF]"
                    >
                      <X className="h-4 w-4" />
                    </button>
                  </div>
                </div>

                <div className="flex-1 overflow-y-auto px-4 py-4 space-y-4">
                  {/* Search inside filters sheet */}
                  <div className="space-y-1.5">
                    <label className="block text-xs font-medium uppercase tracking-wider text-[#A5B2C8]">
                      Keyword Search
                    </label>
                    <div className="relative">
                      <Search className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 h-4 w-4 text-[#A5B2C8]" />
                      <input
                        type="text"
                        value={searchQuery}
                        onChange={(e) => dispatchQuery({ type: "SET_SEARCH_QUERY", q: e.target.value })}
                        placeholder="Search headlines, topics, places..."
                        data-testid="mobile-news-search-input"
                        aria-label="Search news articles"
                        className="min-h-[42px] w-full rounded-xl border border-[#26344A] bg-[#0D1422] pl-9 pr-9 text-sm text-[#F4F7FF] placeholder:text-[#7C8CA8] focus:border-[#38BDF8] focus:outline-none"
                      />
                      {searchQuery && (
                        <button
                          type="button"
                          onClick={() => dispatchQuery({ type: "SET_SEARCH_QUERY", q: "" })}
                          aria-label="Clear search"
                          className="absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1.5 text-[#A5B2C8] hover:text-[#F4F7FF]"
                        >
                          <X className="h-3.5 w-3.5" />
                        </button>
                      )}
                    </div>
                  </div>

                  {/* Category / Topic */}
                  <div className="relative z-20 space-y-1.5">
                    <label className="block text-xs font-medium uppercase tracking-wider text-[#A5B2C8]">
                      Topic / Category
                    </label>
                    <DarkSelect
                      value={topic}
                      onChange={(val) => dispatchQuery({ type: "SET_CATEGORY", category: val })}
                      options={categorySelectOptions}
                      ariaLabel="Category Filter"
                      testId="mobile-category-filter-select"
                    />
                  </div>

                  {/* Timeline */}
                  <div className="space-y-1.5">
                    <label className="block text-xs font-medium uppercase tracking-wider text-[#A5B2C8]">
                      Time Window
                    </label>
                    <div
                      className="grid grid-cols-5 gap-1 rounded-xl border border-[#26344A] bg-[#0D1422] p-1 text-xs"
                      role="group"
                      aria-label="Time Range Filter"
                    >
                      {FEED_TIME_RANGES.map((range) => {
                        const isActive = timespan === range.id;
                        return (
                          <button
                            key={range.id}
                            type="button"
                            onClick={() =>
                              dispatchQuery({
                                type: "SET_TIME_RANGE",
                                timeRange: range.id as NewsFeedTimeRange,
                              })
                            }
                            data-testid={`mobile-timeline-pill-${range.id}`}
                            aria-pressed={isActive}
                            className={`min-h-[38px] rounded-lg font-medium transition-colors ${
                              isActive
                                ? "bg-[#121B2C] text-[#38BDF8]"
                                : "text-[#A5B2C8] hover:text-[#F4F7FF]"
                            }`}
                          >
                            {range.label}
                          </button>
                        );
                      })}
                    </div>
                  </div>

                  {/* Discovery & Quality Toggles */}
                  <div className="space-y-2">
                    <label className="block text-xs font-medium uppercase tracking-wider text-[#A5B2C8]">
                      Feed Options
                    </label>
                    <div className="flex flex-wrap items-center gap-2 text-xs">
                      <button
                        type="button"
                        onClick={() => dispatchQuery({ type: "TOGGLE_DISCOVERY_MODE" })}
                        data-testid="mobile-discovery-mode-toggle-btn"
                        className={`flex min-h-[38px] items-center gap-1.5 rounded-xl border px-3 font-medium ${
                          isDiscoveryMode
                            ? "border-[#34D399]/50 bg-[#34D399]/15 text-[#34D399]"
                            : "border-[#26344A] bg-[#0D1422] text-[#A5B2C8]"
                        }`}
                      >
                        <Sparkles className="h-3.5 w-3.5" />
                        <span>For You</span>
                      </button>
                      <button
                        type="button"
                        onClick={() => dispatchQuery({ type: "TOGGLE_MULTI_SOURCE" })}
                        data-testid="mobile-filter-multi-source-btn"
                        className={`min-h-[38px] rounded-xl border px-3 font-medium ${
                          Boolean(minCorroboration)
                            ? "border-[#34D399]/50 bg-[#34D399]/15 text-[#34D399]"
                            : "border-[#26344A] bg-[#0D1422] text-[#A5B2C8]"
                        }`}
                      >
                        2+ Sources
                      </button>
                      <button
                        type="button"
                        onClick={() => dispatchQuery({ type: "TOGGLE_BREAKING_ONLY" })}
                        data-testid="mobile-filter-breaking-btn"
                        className={`min-h-[38px] rounded-xl border px-3 font-medium ${
                          breakingOnly
                            ? "border-[#F87171]/50 bg-[#F87171]/15 text-[#F87171]"
                            : "border-[#26344A] bg-[#0D1422] text-[#A5B2C8]"
                        }`}
                      >
                        Breaking Only
                      </button>
                      <button
                        type="button"
                        onClick={() => setIsInterestsOpen((prev) => !prev)}
                        data-testid="mobile-my-interests-toggle-btn"
                        className={`min-h-[38px] rounded-xl border px-3 font-medium ${
                          isInterestsOpen || (preferences.enabled && hasAnySavedPreferences(preferences))
                            ? "border-[#38BDF8]/50 bg-[#38BDF8]/15 text-[#38BDF8]"
                            : "border-[#26344A] bg-[#0D1422] text-[#A5B2C8]"
                        }`}
                      >
                        My Interests
                      </button>
                    </div>

                    {isDiscoveryMode && (
                      <div className="pt-1">
                        <DarkSelect
                          value={discoveryPreset}
                          onChange={(val) =>
                            dispatchQuery({
                              type: "SET_DISCOVERY_PRESET",
                              preset: val as "top_stories" | "topics" | "geographic" | "events",
                            })
                          }
                          options={discoveryPresetOptions}
                          ariaLabel="For You Preset"
                          testId="mobile-discovery-preset-select"
                        />
                      </div>
                    )}

                    {isInterestsOpen && renderMyInterestsPanel("mobile")}
                  </div>
                </div>

                <div className="border-t border-[#26344A] bg-[#080D18] px-4 py-3 pb-[max(0.75rem,env(safe-area-inset-bottom))]">
                  <button
                    type="button"
                    onClick={() => setShowFiltersPanel(false)}
                    data-testid="mobile-filters-done-btn"
                    className="ep-btn-primary min-h-[44px] w-full rounded-xl px-4 text-sm font-semibold transition-colors"
                  >
                    {effectiveLoading && !feed
                      ? "Updating stories..."
                      : `Show ${displayFeed?.totalElements ?? 0} stories`}
                  </button>
                </div>
              </div>
            </div>
          )}

          {/* Desktop Controls (>= 768px): preserved desktop workflow with high-contrast dark selects */}
          <div className="hidden md:block relative z-20 shrink-0 border-b border-[#26344A] bg-[#080D18]/65 px-5 py-3 space-y-2.5">
            {/* Country Bar: Global | India | US | UK | All Countries */}
            <div className="flex flex-wrap items-center gap-2">
              <div className="flex rounded-xl border border-[#26344A] bg-[#050711]/80 p-1 text-xs">
                {COUNTRY_QUICK_PICKS.map((pick) => {
                  const isActive = selectedCountry === pick.code;
                  const testId =
                    pick.code === ""
                      ? "filter-global-btn"
                      : pick.code === "IN"
                        ? "filter-india-btn"
                        : `filter-${pick.code.toLowerCase()}-btn`;
                  return (
                    <button
                      key={pick.label}
                      type="button"
                      onClick={() => dispatchQuery({ type: "SET_COUNTRY", country: pick.code })}
                      data-testid={testId}
                      aria-pressed={isActive}
                      className={`flex min-h-[34px] items-center gap-1 rounded-lg px-2.5 font-medium transition-colors ${
                        isActive
                          ? pick.code === "IN"
                            ? "bg-[#121B2C] text-[#FBBF24]"
                            : "bg-[#121B2C] text-[#38BDF8]"
                          : "text-[#A5B2C8] hover:text-[#F4F7FF]"
                      }`}
                    >
                      {pick.code === "" && <Globe2 className="h-3.5 w-3.5" />}
                      <span>{pick.label}</span>
                    </button>
                  );
                })}
              </div>

              <div className="flex-1 min-w-[140px]">
                <DarkSelect
                  value={selectedCountry}
                  onChange={(val) => dispatchQuery({ type: "SET_COUNTRY", country: val })}
                  options={countrySelectOptions}
                  ariaLabel="Country Filter"
                  testId="country-filter-select"
                />
              </div>
            </div>

            {/* Category + Timeline Primary Controls */}
            <div className="flex flex-wrap items-center gap-2">
              <div className="flex-1 min-w-[160px]">
                <DarkSelect
                  value={topic}
                  onChange={(val) => dispatchQuery({ type: "SET_CATEGORY", category: val })}
                  options={categorySelectOptions}
                  ariaLabel="Category Filter"
                  testId="category-filter-select"
                />
              </div>

              <div
                className="flex rounded-xl border border-[#26344A] bg-[#050711]/80 p-0.5 text-xs"
                role="group"
                aria-label="Time Range Filter"
                data-testid="timeline-filter-strip"
              >
                {FEED_TIME_RANGES.map((range) => {
                  const isActive = timespan === range.id;
                  return (
                    <button
                      key={range.id}
                      type="button"
                      onClick={() =>
                        dispatchQuery({
                          type: "SET_TIME_RANGE",
                          timeRange: range.id as NewsFeedTimeRange,
                        })
                      }
                      data-testid={`timeline-pill-${range.id}`}
                      aria-pressed={isActive}
                      className={`min-h-[34px] rounded-lg px-2 font-medium transition-colors ${
                        isActive
                          ? "bg-[#121B2C] text-[#38BDF8]"
                          : "text-[#A5B2C8] hover:text-[#F4F7FF]"
                      }`}
                    >
                      {range.label}
                    </button>
                  );
                })}
              </div>
            </div>

            {/* Search + Filters Trigger */}
            <div className="flex items-center gap-2">
              <div className="relative flex-1 min-w-0">
                <Search className="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 h-4 w-4 text-[#A5B2C8]" />
                <input
                  type="text"
                  value={searchQuery}
                  onChange={(e) => dispatchQuery({ type: "SET_SEARCH_QUERY", q: e.target.value })}
                  placeholder="Search news..."
                  aria-label="Search news articles"
                  className="min-h-[40px] md:min-h-[36px] w-full rounded-xl border border-[#26344A] bg-[#050711]/80 pl-9 pr-8 text-sm text-[#F4F7FF] placeholder:text-[#7C8CA8] focus:border-[#38BDF8] focus:outline-none"
                />
                {searchQuery && (
                  <button
                    type="button"
                    onClick={() => dispatchQuery({ type: "SET_SEARCH_QUERY", q: "" })}
                    aria-label="Clear search"
                    className="absolute right-2 top-1/2 -translate-y-1/2 rounded-lg p-1 text-[#A5B2C8] hover:text-[#F4F7FF]"
                  >
                    <X className="h-3.5 w-3.5" />
                  </button>
                )}
              </div>

              {activeFiltersCount > 0 && (
                <button
                  type="button"
                  onClick={() => dispatchQuery({ type: "CLEAR_FILTERS" })}
                  data-testid="clear-filters-btn"
                  className="min-h-[40px] md:min-h-[36px] shrink-0 rounded-xl border border-[#26344A] bg-[#050711]/80 px-2.5 text-xs font-medium text-[#A5B2C8] hover:border-[#38BDF8]/40 hover:text-[#F4F7FF] transition-colors"
                >
                  Clear
                </button>
              )}

              <button
                type="button"
                onClick={() => setShowFiltersPanel((prev) => !prev)}
                data-testid="news-filters-toggle-btn"
                aria-expanded={showFiltersPanel}
                className={`flex min-h-[40px] md:min-h-[36px] shrink-0 items-center gap-1.5 rounded-xl border px-3 text-xs font-medium transition-colors ${
                  showFiltersPanel || isDiscoveryMode || Boolean(minCorroboration) || breakingOnly
                    ? "border-[#38BDF8]/50 bg-[#38BDF8]/15 text-[#38BDF8]"
                    : "border-[#26344A] bg-[#050711]/80 text-[#A5B2C8] hover:text-[#F4F7FF]"
                }`}
              >
                <SlidersHorizontal className="h-3.5 w-3.5" />
                <span>More</span>
                {activeFiltersCount > 0 && (
                  <span className="rounded-full bg-[#38BDF8]/20 px-1.5 text-[11px] font-semibold">
                    {activeFiltersCount}
                  </span>
                )}
              </button>
            </div>

            {/* Sort Strip: Top Stories | Latest | For You + Active Country/Count */}
            <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
              <div className="flex items-center gap-1.5">
                <div className="flex rounded-xl border border-[#26344A] bg-[#050711]/80 p-0.5">
                  <button
                    type="button"
                    onClick={() => dispatchQuery({ type: "SET_SORT_BY", sortBy: "ranked" })}
                    data-testid="sort-mode-ranked-btn"
                    className={`min-h-[34px] rounded-lg px-2.5 font-medium transition-colors ${
                      sortBy === "ranked"
                        ? "bg-[#121B2C] text-[#38BDF8]"
                        : "text-[#A5B2C8] hover:text-[#F4F7FF]"
                    }`}
                  >
                    Top Stories
                  </button>
                  <button
                    type="button"
                    onClick={() => dispatchQuery({ type: "SET_SORT_BY", sortBy: "latest" })}
                    data-testid="sort-mode-latest-btn"
                    className={`min-h-[34px] rounded-lg px-2.5 font-medium transition-colors ${
                      sortBy === "latest"
                        ? "bg-[#121B2C] text-[#38BDF8]"
                        : "text-[#A5B2C8] hover:text-[#F4F7FF]"
                    }`}
                  >
                    Latest
                  </button>
                </div>

                <button
                  type="button"
                  onClick={() => dispatchQuery({ type: "TOGGLE_DISCOVERY_MODE" })}
                  data-testid="discovery-mode-toggle-btn"
                  className={`flex min-h-[36px] items-center gap-1 rounded-xl border px-2.5 font-medium transition-colors ${
                    isDiscoveryMode
                      ? "border-[#34D399]/50 bg-[#34D399]/15 text-[#34D399]"
                      : "border-[#26344A] bg-[#050711]/80 text-[#A5B2C8] hover:text-[#F4F7FF]"
                  }`}
                >
                  <Sparkles className="h-3.5 w-3.5" />
                  <span>For You</span>
                </button>
              </div>

              <span className="text-xs text-[#A5B2C8]" data-testid="reports-count-label">
                {`${activeCountryName} • ${
                  effectiveLoading && !feed
                    ? "Loading..."
                    : `${displayFeed?.totalElements ?? 0} stories`
                }`}
              </span>
            </div>

            {/* Expandable Secondary Discovery & Interests */}
            {showFiltersPanel && (
              <div className="rounded-2xl border border-[#26344A] bg-[#050711]/90 p-3.5 space-y-3">
                {/* Discovery & Quality Toggles */}
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-1.5 text-xs">
                    <button
                      type="button"
                      onClick={() => dispatchQuery({ type: "TOGGLE_MULTI_SOURCE" })}
                      data-testid="filter-multi-source-btn"
                      className={`min-h-[34px] rounded-lg border px-2.5 ${
                        Boolean(minCorroboration)
                          ? "border-[#34D399]/50 bg-[#34D399]/15 text-[#34D399]"
                          : "border-[#26344A] text-[#A5B2C8] hover:text-[#F4F7FF]"
                      }`}
                    >
                      2+ Sources
                    </button>
                    <button
                      type="button"
                      onClick={() => dispatchQuery({ type: "TOGGLE_BREAKING_ONLY" })}
                      data-testid="filter-breaking-btn"
                      className={`min-h-[34px] rounded-lg border px-2.5 ${
                        breakingOnly
                          ? "border-[#F87171]/50 bg-[#F87171]/15 text-[#F87171]"
                          : "border-[#26344A] text-[#A5B2C8] hover:text-[#F4F7FF]"
                      }`}
                    >
                      Breaking Only
                    </button>
                    <button
                      type="button"
                      onClick={() => setIsInterestsOpen((prev) => !prev)}
                      data-testid="my-interests-toggle-btn"
                      className={`min-h-[34px] rounded-lg border px-2.5 font-medium ${
                        isInterestsOpen || (preferences.enabled && hasAnySavedPreferences(preferences))
                          ? "border-[#38BDF8]/50 bg-[#38BDF8]/15 text-[#38BDF8]"
                          : "border-[#26344A] text-[#A5B2C8] hover:text-[#F4F7FF]"
                      }`}
                    >
                      My Interests
                    </button>
                  </div>

                  {isDiscoveryMode && (
                    <div className="min-w-[140px]">
                      <DarkSelect
                        value={discoveryPreset}
                        onChange={(val) =>
                          dispatchQuery({
                            type: "SET_DISCOVERY_PRESET",
                            preset: val as "top_stories" | "topics" | "geographic" | "events",
                          })
                        }
                        options={discoveryPresetOptions}
                        ariaLabel="For You Preset"
                        menuAlign="right"
                      />
                    </div>
                  )}
                </div>

                {/* Inline My Interests Tray */}
                {isInterestsOpen && renderMyInterestsPanel("desktop")}
              </div>
            )}
          </div>

          {/* Reading Stream */}
          <div
            data-testid="global-news-scroll-list"
            className="flex-1 overflow-y-auto px-3.5 md:px-5 pt-3 pb-4 md:py-4 space-y-3 no-scrollbar"
          >
            {(() => {
              const uiState = getFirstPartyUiState(newsStatus, displayFeed, effectiveLoading);
              if (uiState === "LOADING") {
                return (
                  <div className="flex flex-col items-center justify-center py-16 text-center text-[#A5B2C8]">
                    <RefreshCw className="h-6 w-6 animate-spin text-[#38BDF8] mb-2" />
                    <span className="text-sm">Loading global news...</span>
                  </div>
                );
              }
              if (uiState === "REQUEST_FAILED") {
                return (
                  <div
                    className="rounded-2xl border border-[#F87171]/35 bg-[#F87171]/10 p-4 space-y-3"
                    data-testid="first-party-unavailable-state"
                  >
                    <div className="flex items-center gap-2 text-sm font-semibold text-[#F87171]">
                      <AlertCircle className="h-4 w-4 shrink-0" />
                      <span>Unable to load news. Retry.</span>
                    </div>
                    <p className="text-sm text-[#A5B2C8] leading-relaxed">
                      Unable to connect to EARTHPULSE&rsquo;s news archive service.
                    </p>
                    <button
                      type="button"
                      onClick={() => loadNews(effectiveQuery, activeCoordinates)}
                      disabled={isLoading}
                      data-testid="first-party-retry-btn"
                      className="inline-flex min-h-[40px] items-center gap-2 rounded-xl border border-[#F87171]/40 bg-[#F87171]/20 px-4 text-sm font-medium text-[#F4F7FF]"
                    >
                      <RefreshCw className={`h-4 w-4 ${isLoading ? "animate-spin" : ""}`} />
                      <span>Retry</span>
                    </button>
                  </div>
                );
              }
              if (uiState === "EMPTY") {
                return (
                  <div
                    className="flex flex-col items-center justify-center py-16 text-center px-3 space-y-2"
                    data-testid="first-party-empty-state"
                  >
                    <Database className="h-8 w-8 text-[#7C8CA8]" />
                    <span className="text-sm font-medium text-[#F4F7FF]">
                      No articles found for these filters.
                    </span>
                    <p className="text-xs text-[#A5B2C8] max-w-xs leading-relaxed">
                      {feed?.collectionStatus?.coverageNotice ||
                        "No processed first-party articles are currently stored."}
                    </p>
                  </div>
                );
              }
              if (uiState === "NO_MATCHES") {
                return (
                  <div
                    className="flex flex-col items-center justify-center py-16 text-center px-3 space-y-3"
                    data-testid="first-party-no-matches-state"
                  >
                    <Compass className="h-8 w-8 text-[#7C8CA8]" />
                    <span className="text-sm font-medium text-[#F4F7FF]">
                      No articles found for these filters.
                    </span>
                    <p className="text-xs text-[#A5B2C8] max-w-xs leading-relaxed">
                      Try clearing a filter or widening the time range to see more coverage.
                    </p>
                    {activeFiltersCount > 0 && (
                      <button
                        type="button"
                        onClick={() => dispatchQuery({ type: "CLEAR_FILTERS" })}
                        data-testid="empty-clear-filters-btn"
                        className="min-h-[36px] rounded-xl border border-[#26344A] bg-[#0D1422] px-3.5 text-xs font-medium text-[#38BDF8] hover:border-[#38BDF8]/50"
                      >
                        Clear filters
                      </button>
                    )}
                  </div>
                );
              }
              if (!displayFeed) return null;

              return (
                <>
                  {displayFeed.items.map((item: PersonalizedArticleDto) => (
                    <NewsArticleCard
                      key={item.id}
                      article={item}
                      formatTime={formatNewsDate}
                      canLinkUrl={isValidHttpUrl}
                      canLocateCoords={isValidCoordinates}
                      onLocate={onSelectCoordinates}
                      onOpenEventIntelligence={onOpenEventIntelligence}
                    />
                  ))}

                  {displayFeed.totalPages > 1 && (
                    <div className="flex items-center justify-between pt-2 text-xs text-[#A5B2C8]">
                      <button
                        type="button"
                        disabled={displayFeed.isFirst || isLoading}
                        onClick={() =>
                          dispatchQuery({ type: "SET_PAGE", page: Math.max(0, discoveryPage - 1) })
                        }
                        className="min-h-[38px] rounded-xl border border-[#26344A] px-3.5 hover:text-[#F4F7FF] disabled:opacity-40"
                      >
                        Previous
                      </button>
                      <span>
                        Page {displayFeed.page + 1} of {displayFeed.totalPages}
                      </span>
                      <button
                        type="button"
                        disabled={displayFeed.isLast || isLoading}
                        onClick={() => dispatchQuery({ type: "SET_PAGE", page: discoveryPage + 1 })}
                        className="min-h-[38px] rounded-xl border border-[#26344A] px-3.5 hover:text-[#F4F7FF] disabled:opacity-40"
                      >
                        Next
                      </button>
                    </div>
                  )}
                </>
              );
            })()}
          </div>

          {/* Quiet Expandable Collection Diagnostics Footer */}
          <div className="shrink-0 border-t border-[#26344A] bg-[#080D18]/90 px-5 py-2.5 text-xs text-[#A5B2C8]">
            <button
              type="button"
              onClick={() => setShowDiagnostics((prev) => !prev)}
              data-testid="toggle-diagnostics-btn"
              className="flex w-full items-center justify-between text-left hover:text-[#F4F7FF] transition-colors"
            >
              <span className="truncate">
                {feed?.collectionStatus
                  ? `${feed.collectionStatus.allowedPublishersCount} verified publishers · Latest story ${formatFreshnessAge(
                      feed.collectionStatus.latestArticleAgeMinutes,
                      feed.collectionStatus.latestArticlePublishedAt
                    )}`
                  : "EARTHPULSE First-Party News"}
              </span>
              {showDiagnostics ? (
                <ChevronDown className="h-3.5 w-3.5 shrink-0" />
              ) : (
                <ChevronUp className="h-3.5 w-3.5 shrink-0" />
              )}
            </button>

            {showDiagnostics && feed?.collectionStatus && (
              <div
                className="mt-2 space-y-1 border-t border-[#26344A]/70 pt-2 text-xs text-[#A5B2C8]"
                data-testid="first-party-collection-status-banner"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <span>
                    Status:{" "}
                    <strong className="text-[#F4F7FF]">{feed.collectionStatus.dataFreshness}</strong> ·{" "}
                    {feed.collectionStatus.totalProcessedArticles.toLocaleString()} archived
                  </span>
                  {lastSyncedAt && <span>Synced {formatNewsDate(lastSyncedAt)}</span>}
                </div>
                {feed.collectionStatus.lastSuccessfulSourceFetchAt && (
                  <div className="text-[#94A3B8]">
                    Source fetch {formatNewsDate(feed.collectionStatus.lastSuccessfulSourceFetchAt)}
                    {feed.collectionStatus.oldestArticlePublishedAt &&
                      ` · Archive span: ${formatNewsDate(feed.collectionStatus.oldestArticlePublishedAt)} – ${formatNewsDate(feed.collectionStatus.latestArticlePublishedAt)}`}
                  </div>
                )}
                {feed.collectionStatus.lastRunSourcesSucceeded != null && (
                  <div>
                    Sources: {feed.collectionStatus.lastRunSourcesSucceeded} ok /{" "}
                    {feed.collectionStatus.lastRunSourcesFailed ?? 0} failed
                    {feed.collectionStatus.recentMedianPublishToCollectSeconds != null &&
                      ` · Ingest lag ~${feed.collectionStatus.recentMedianPublishToCollectSeconds}s`}
                  </div>
                )}
                {feed.collectionStatus.alertState &&
                  feed.collectionStatus.alertState !== "OK" &&
                  (feed.collectionStatus.alertReasons?.length ?? 0) > 0 && (
                    <div className="text-[#FBBF24]" data-testid="collection-health-alert">
                      Alert ({feed.collectionStatus.alertState}):{" "}
                      {feed.collectionStatus.alertReasons![0]}
                    </div>
                  )}
                {feed.collectionStatus.processingDelayed &&
                  feed.collectionStatus.pendingProcessingCount > 0 && (
                    <div className="text-[#FBBF24]" data-testid="processing-delay-notice">
                      {feed.collectionStatus.pendingProcessingCount} newly collected articles queued for processing.
                    </div>
                  )}
                {feed.collectionStatus.lastCollectionError && (
                  <div className="text-[#F87171] truncate" data-testid="collection-error-notice">
                    {sanitizeUserFacingErrorMessage(
                      feed.collectionStatus.lastCollectionError,
                      "Live data temporarily unavailable"
                    )}
                  </div>
                )}
              </div>
            )}
          </div>
        </>
      )}
    </ResponsiveSheet>
  );
}

export function formatNewsDate(dateString?: string | null): string {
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

export function isValidHttpUrl(urlString?: string | null): boolean {
  if (!urlString || typeof urlString !== "string") return false;
  try {
    const trimmed = urlString.trim();
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return false;
    const url = new URL(trimmed);
    return (url.protocol === "http:" || url.protocol === "https:") && Boolean(url.hostname);
  } catch {
    return false;
  }
}

export function isValidCoordinates(lat?: number | null, lon?: number | null): boolean {
  if (lat == null || lon == null) return false;
  if (typeof lat !== "number" || typeof lon !== "number") return false;
  if (isNaN(lat) || isNaN(lon)) return false;
  if (!isFinite(lat) || !isFinite(lon)) return false;
  if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return false;
  if (lat === 0 && lon === 0) return false;
  return true;
}

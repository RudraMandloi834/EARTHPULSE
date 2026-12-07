import type { PersonalizedDiscoveryRequest } from "../../lib/api";
import {
  CANONICAL_CATEGORIES,
  type ProcessingCategoryId,
  type UserNewsPreferences,
} from "./userPreferences";

export type NewsFeedTimeRange = "1h" | "24h" | "48h" | "7d" | "30d";
export type NewsFeedSortBy = "ranked" | "latest";
export type DiscoveryPresetMode = "top_stories" | "topics" | "geographic" | "events";

export interface NewsFeedQueryState {
  country: string;
  category: string;
  timeRange: NewsFeedTimeRange;
  q: string;
  sortBy: NewsFeedSortBy;
  page: number;
  size: number;
  isDiscoveryMode: boolean;
  discoveryPreset: DiscoveryPresetMode;
  minCorroboration?: string;
  breakingOnly: boolean;
}

export const INITIAL_NEWS_FEED_QUERY: NewsFeedQueryState = {
  country: "",
  category: "ALL",
  timeRange: "30d",
  q: "",
  sortBy: "ranked",
  page: 0,
  size: 20,
  isDiscoveryMode: false,
  discoveryPreset: "top_stories",
  minCorroboration: undefined,
  breakingOnly: false,
};

export const FEED_TIME_RANGES: Array<{ id: NewsFeedTimeRange; label: string }> = [
  { id: "1h", label: "1h" },
  { id: "24h", label: "24h" },
  { id: "48h", label: "48h" },
  { id: "7d", label: "7d" },
  { id: "30d", label: "30d" },
];

const HOUR_MS = 60 * 60 * 1000;
const DAY_MS = 24 * HOUR_MS;

export interface FeedPublishWindow {
  /** Minimum age in milliseconds; for historical windows anything <= this age is excluded. */
  minAgeMs: number;
  /** Maximum age in milliseconds; anything older than this is excluded. */
  maxAgeMs: number;
}

/**
 * Publish windows shared by Global News and Location News.
 *
 * 48h and 7d are non-overlapping historical windows:
 * - 1h  = 0 to 1 hour old
 * - 24h = 0 to 24 hours old
 * - 48h = 24 to 48 hours old (excludes the newest 24 hours)
 * - 7d  = 48 hours to 7 days old (excludes the newest 48 hours)
 */
export function resolveFeedPublishWindow(timeRange: NewsFeedTimeRange): FeedPublishWindow {
  switch (timeRange) {
    case "1h":
      return { minAgeMs: 0, maxAgeMs: 1 * HOUR_MS };
    case "24h":
      return { minAgeMs: 0, maxAgeMs: 24 * HOUR_MS };
    case "48h":
      return { minAgeMs: 24 * HOUR_MS, maxAgeMs: 48 * HOUR_MS };
    case "7d":
      return { minAgeMs: 48 * HOUR_MS, maxAgeMs: 7 * DAY_MS };
    case "30d":
      return { minAgeMs: 0, maxAgeMs: 30 * DAY_MS };
  }
}

/**
 * Client-side guard for Global News and Location News. The server enforces the same SQL
 * bounds; this guard ensures cached or stale responses never leak missing, invalid, fallback,
 * future, or out-of-window articles and orders eligible items newest-to-oldest by real
 * publication timestamp.
 */
export function filterFeedItemsByPublishWindow<T extends {
  publishedAt?: string | null;
  publishedAtConfidence?: string | null;
}>(
  items: readonly T[],
  timeRange: NewsFeedTimeRange,
  nowMs = Date.now()
): T[] {
  const { minAgeMs, maxAgeMs } = resolveFeedPublishWindow(timeRange);
  const eligible: Array<{ item: T; publishedMs: number }> = [];

  for (const item of items) {
    const confidence = (item.publishedAtConfidence || "").toUpperCase();
    if (confidence === "FALLBACK" || confidence === "COLLECTED_AT_FALLBACK") continue;
    if (!item.publishedAt) continue;
    const publishedMs = Date.parse(item.publishedAt);
    if (!Number.isFinite(publishedMs) || publishedMs <= 0) continue;
    if (publishedMs > nowMs) continue;
    const ageMs = nowMs - publishedMs;
    if (minAgeMs > 0 ? ageMs <= minAgeMs : ageMs < 0) continue;
    if (ageMs > maxAgeMs) continue;
    eligible.push({ item, publishedMs });
  }

  eligible.sort((a, b) => b.publishedMs - a.publishedMs);
  return eligible.map(({ item }) => item);
}

export const COUNTRY_QUICK_PICKS: Array<{ code: string; label: string }> = [
  { code: "", label: "Global" },
  { code: "IN", label: "India" },
  { code: "US", label: "US" },
  { code: "GB", label: "UK" },
];

export interface FeedCategoryOption {
  id: "ALL" | ProcessingCategoryId;
  label: string;
}

export const CANONICAL_FEED_CATEGORIES: FeedCategoryOption[] = [
  { id: "ALL", label: "All Topics" },
  ...CANONICAL_CATEGORIES.map((category) => ({
    id: category.id,
    label: category.label,
  })),
];

const CATEGORY_ALIASES: Record<string, string> = {
  ALL: "ALL",
  FINANCE: "BANKING_FINANCE",
  TECH: "TECHNOLOGY_AI",
  TECHNOLOGY: "TECHNOLOGY_AI",
  CLIMATE: "ENVIRONMENT_CLIMATE",
  ENVIRONMENT: "ENVIRONMENT_CLIMATE",
  POLITICS: "POLITICS_GOVERNMENT",
  GOVERNMENT: "POLITICS_GOVERNMENT",
  ECONOMY: "BUSINESS_ECONOMY",
  BUSINESS: "BUSINESS_ECONOMY",
  SECURITY: "GEOPOLITICS_DEFENSE",
  GEOPOLITICS: "GEOPOLITICS_DEFENSE",
  DEFENSE: "GEOPOLITICS_DEFENSE",
  CONFLICT: "GEOPOLITICS_DEFENSE",
  DISASTERS: "DISASTERS_ACCIDENTS",
  SCIENCE: "SCIENCE_SPACE",
  SPACE: "SCIENCE_SPACE",
  ENERGY: "ENERGY_INFRASTRUCTURE",
  CRIME: "CRIME_PUBLIC_SAFETY",
};

export function normalizeCountryCode(rawCountry?: string | null): string {
  if (!rawCountry) return "";
  const cleaned = rawCountry.trim().toUpperCase();
  if (!cleaned || cleaned === "ALL" || cleaned === "GLOBAL") {
    return "";
  }
  if (cleaned === "UK") {
    return "GB";
  }
  return cleaned;
}

export function mapTopicOrCategoryToCanonical(rawCategory?: string | null): string {
  if (!rawCategory) return "ALL";
  const cleaned = rawCategory.trim().toUpperCase();
  if (!cleaned) return "ALL";
  return CATEGORY_ALIASES[cleaned] ?? cleaned;
}

export type NewsFeedQueryAction =
  | { type: "SET_COUNTRY"; country: string }
  | { type: "SET_CATEGORY"; category: string }
  | { type: "SET_TIME_RANGE"; timeRange: NewsFeedTimeRange }
  | { type: "SET_SEARCH_QUERY"; q: string }
  | { type: "SET_SORT_BY"; sortBy: NewsFeedSortBy }
  | { type: "SET_PAGE"; page: number }
  | { type: "TOGGLE_DISCOVERY_MODE" }
  | { type: "SET_DISCOVERY_PRESET"; preset: DiscoveryPresetMode }
  | { type: "TOGGLE_MULTI_SOURCE" }
  | { type: "TOGGLE_BREAKING_ONLY" }
  | { type: "CLEAR_FILTERS" };

export function newsFeedQueryReducer(
  state: NewsFeedQueryState,
  action: NewsFeedQueryAction
): NewsFeedQueryState {
  switch (action.type) {
    case "SET_COUNTRY": {
      const nextCountry = normalizeCountryCode(action.country);
      return {
        ...state,
        country: nextCountry,
        page: 0,
      };
    }
    case "SET_CATEGORY": {
      const nextCategory = mapTopicOrCategoryToCanonical(action.category);
      return {
        ...state,
        category: nextCategory,
        page: 0,
      };
    }
    case "SET_TIME_RANGE":
      return {
        ...state,
        timeRange: action.timeRange,
        page: 0,
      };
    case "SET_SEARCH_QUERY":
      return {
        ...state,
        q: action.q,
        page: 0,
      };
    case "SET_SORT_BY":
      return {
        ...state,
        sortBy: action.sortBy,
        page: 0,
      };
    case "SET_PAGE":
      return {
        ...state,
        page: Math.max(0, action.page),
      };
    case "TOGGLE_DISCOVERY_MODE": {
      const nextDiscoveryMode = !state.isDiscoveryMode;
      return {
        ...state,
        isDiscoveryMode: nextDiscoveryMode,
        sortBy: nextDiscoveryMode ? "ranked" : state.sortBy,
        page: 0,
      };
    }
    case "SET_DISCOVERY_PRESET":
      return {
        ...state,
        discoveryPreset: action.preset,
        sortBy: state.sortBy === "latest" ? "ranked" : state.sortBy,
        page: 0,
      };
    case "TOGGLE_MULTI_SOURCE":
      return {
        ...state,
        minCorroboration: state.minCorroboration ? undefined : "DEVELOPING",
        page: 0,
      };
    case "TOGGLE_BREAKING_ONLY":
      return {
        ...state,
        breakingOnly: !state.breakingOnly,
        page: 0,
      };
    case "CLEAR_FILTERS":
      return {
        ...state,
        country: "",
        category: "ALL",
        timeRange: "30d",
        q: "",
        page: 0,
        minCorroboration: undefined,
        breakingOnly: false,
      };
    default:
      return state;
  }
}

export function serializeFeedScopeKey(state: NewsFeedQueryState): string {
  return [
    normalizeCountryCode(state.country),
    mapTopicOrCategoryToCanonical(state.category),
    state.timeRange,
    state.q.trim(),
    state.sortBy,
    state.page,
    state.isDiscoveryMode ? state.discoveryPreset : "standard",
    state.minCorroboration ?? "",
    state.breakingOnly ? "1" : "0",
  ].join("|");
}

export function shouldClearFeedOnQueryChange(
  previous: NewsFeedQueryState,
  next: NewsFeedQueryState
): boolean {
  return (
    previous.country !== next.country ||
    previous.category !== next.category ||
    previous.timeRange !== next.timeRange ||
    previous.q.trim() !== next.q.trim() ||
    previous.sortBy !== next.sortBy ||
    previous.page !== next.page ||
    previous.isDiscoveryMode !== next.isDiscoveryMode ||
    previous.discoveryPreset !== next.discoveryPreset ||
    previous.minCorroboration !== next.minCorroboration ||
    previous.breakingOnly !== next.breakingOnly
  );
}

export function isNonZeroCoordinates(
  coordinates?: { lat: number; lon: number } | null
): coordinates is { lat: number; lon: number } {
  return Boolean(
    coordinates &&
      Number.isFinite(coordinates.lat) &&
      Number.isFinite(coordinates.lon) &&
      !(coordinates.lat === 0 && coordinates.lon === 0)
  );
}

export function buildFirstPartyFeedRequestParams(
  state: NewsFeedQueryState,
  preferences: UserNewsPreferences,
  coordinates?: { lat: number; lon: number } | null
): PersonalizedDiscoveryRequest {
  const cleanCountry = normalizeCountryCode(state.country);
  const cleanCategory = mapTopicOrCategoryToCanonical(state.category);
  const cleanSearch = state.q.trim();
  const validCoords = isNonZeroCoordinates(coordinates);

  const request: PersonalizedDiscoveryRequest = {
    country: cleanCountry || undefined,
    category: cleanCategory !== "ALL" ? cleanCategory : undefined,
    timeRange: state.timeRange,
    timespan: state.timeRange,
    q: cleanSearch || undefined,
    sortBy: state.sortBy,
    mode: state.isDiscoveryMode
      ? state.discoveryPreset
      : state.sortBy === "latest"
        ? "latest"
        : "top_stories",
    minCorroboration: state.minCorroboration,
    breakingOnly: state.breakingOnly ? true : undefined,
    personalized: preferences.enabled,
    interests: preferences.enabled ? preferences.interests : undefined,
    categories:
      preferences.enabled && (preferences.preferredCategories?.length ?? 0) > 0
        ? preferences.preferredCategories
        : undefined,
    countries:
      preferences.enabled && (preferences.preferredCountries?.length ?? 0) > 0
        ? preferences.preferredCountries
        : undefined,
    regions:
      preferences.enabled && (preferences.preferredRegions?.length ?? 0) > 0
        ? preferences.preferredRegions
        : undefined,
    cities:
      preferences.enabled && (preferences.preferredCities?.length ?? 0) > 0
        ? preferences.preferredCities
        : undefined,
    deduplicate: true,
    page: state.page,
    size: state.size,
  };

  if (validCoords) {
    request.contextLat = coordinates.lat;
    request.contextLon = coordinates.lon;
  }

  return request;
}

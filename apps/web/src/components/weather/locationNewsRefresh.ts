import type { FirstPartyFeedResponse } from "@/lib/api";

export interface LocationNewsScope {
  city: string;
  timespan: "24h" | "48h" | "7d";
  category: string;
}

export function buildLocationNewsScopeKey(scope: LocationNewsScope): string {
  return `${scope.city.trim().toLowerCase()}|${scope.timespan}|${scope.category.trim().toUpperCase()}`;
}

/**
 * Checks whether two location feed snapshots contain the exact same ordered stories.
 */
export function areLocationFeedsEquivalent(
  prevFeed: FirstPartyFeedResponse | null,
  nextFeed: FirstPartyFeedResponse | null
): boolean {
  if (!prevFeed || !nextFeed) return false;
  if (prevFeed.status !== nextFeed.status) return false;
  if (prevFeed.items.length !== nextFeed.items.length) return false;
  return prevFeed.items.every((item, idx) => {
    const nextItem = nextFeed.items[idx];
    return (
      nextItem != null &&
      item.id === nextItem.id &&
      item.canonicalUrl === nextItem.canonicalUrl &&
      item.title === nextItem.title
    );
  });
}

export function formatLocationRefreshedLabel(
  refreshedAtIso?: string | null,
  noNewerStories = false,
  nowMs = Date.now()
): string | null {
  if (!refreshedAtIso) return null;
  const ms = Date.parse(refreshedAtIso);
  if (!Number.isFinite(ms)) return null;
  const diffSec = Math.max(0, Math.floor((nowMs - ms) / 1000));
  if (diffSec < 45) {
    return noNewerStories
      ? "Updated just now — no newer stories"
      : "Updated just now";
  }
  const mins = Math.floor(diffSec / 60);
  if (mins < 60) {
    return noNewerStories
      ? `Updated ${mins}m ago — no newer stories`
      : `Updated ${mins}m ago`;
  }
  const hours = Math.floor(mins / 60);
  return `Updated ${hours}h ago`;
}

export interface LocationNewsRefreshControllerState {
  locationFeed: FirstPartyFeedResponse | null;
  newsStatus: string;
  isNewsLoading: boolean;
  refreshedAt: string | null;
  noNewerStories: boolean;
  refreshError: string | null;
}

export interface LocationNewsRequestRuntime {
  requestSeq: number;
  abortController: AbortController | null;
  inFlightKey: string | null;
  activeScopeKey: string;
}

export function createLocationNewsRequestRuntime(): LocationNewsRequestRuntime {
  return {
    requestSeq: 0,
    abortController: null,
    inFlightKey: null,
    activeScopeKey: "",
  };
}

/**
 * Coordinates location news loads and manual refreshes:
 * - Prevents duplicate simultaneous requests for the exact same location/filter/refresh call.
 * - Cancels prior in-flight requests when location or filters change so older responses never overwrite newer selection.
 * - Preserves existing valid articles and surfaces visible error state if a manual refresh fails.
 * - Updates refreshedAt even when articles are unchanged and distinguishes "Updated just now — no newer stories".
 */
export async function executeLocationNewsFetch(args: {
  runtime: LocationNewsRequestRuntime;
  scope: LocationNewsScope;
  manualRefresh?: boolean;
  getCurrentFeed: () => FirstPartyFeedResponse | null;
  fetcher: (signal: AbortSignal, manualRefresh: boolean) => Promise<FirstPartyFeedResponse | null>;
  onStateChange: (patch: Partial<LocationNewsRefreshControllerState>) => void;
  nowIso?: () => string;
}): Promise<boolean> {
  const { runtime, scope, manualRefresh = false, getCurrentFeed, fetcher, onStateChange } = args;
  const nowIso = args.nowIso ?? (() => new Date().toISOString());

  if (!scope.city || !scope.city.trim()) {
    if (runtime.abortController) {
      runtime.abortController.abort();
      runtime.abortController = null;
    }
    runtime.inFlightKey = null;
    runtime.activeScopeKey = "";
    onStateChange({
      locationFeed: null,
      newsStatus: "OK",
      isNewsLoading: false,
      refreshError: null,
      noNewerStories: false,
    });
    return false;
  }

  const scopeKey = buildLocationNewsScopeKey(scope);
  const requestKey = `${scopeKey}|refresh=${manualRefresh ? "1" : "0"}`;

  // Prevent duplicate simultaneous requests (e.g. rapid double-clicks on Refresh or identical trigger)
  if (runtime.inFlightKey === requestKey && runtime.abortController) {
    return false;
  }

  // Cancel any older request (e.g. changing city, timespan, or category)
  if (runtime.abortController) {
    runtime.abortController.abort();
  }

  const controller = new AbortController();
  runtime.abortController = controller;
  runtime.activeScopeKey = scopeKey;
  runtime.inFlightKey = requestKey;
  const seq = ++runtime.requestSeq;

  const prevFeedAtStart = getCurrentFeed();

  onStateChange({
    isNewsLoading: true,
    refreshError: null,
    ...(manualRefresh && prevFeedAtStart ? {} : { newsStatus: "OK" }),
  });

  try {
    const res = await fetcher(controller.signal, manualRefresh);

    if (seq !== runtime.requestSeq || controller.signal.aborted || runtime.activeScopeKey !== scopeKey) {
      return false;
    }

    if (res && res.status !== "INVALID_FILTER") {
      const sameArticles =
        manualRefresh &&
        prevFeedAtStart !== null &&
        areLocationFeedsEquivalent(prevFeedAtStart, res);
      const timestamp = res.generatedAt || nowIso();

      onStateChange({
        locationFeed: res,
        newsStatus: res.status,
        refreshedAt: timestamp,
        noNewerStories: sameArticles,
        refreshError: null,
      });
      return true;
    }

    if (res && res.status === "INVALID_FILTER") {
      onStateChange({
        locationFeed: res,
        newsStatus: res.status,
        refreshError: null,
        noNewerStories: false,
      });
      return false;
    }

    // Request failed (null returned)
    if (manualRefresh && prevFeedAtStart && prevFeedAtStart.items.length > 0) {
      onStateChange({
        refreshError: "Unable to refresh location news right now. Showing last verified stories.",
      });
    } else {
      onStateChange({
        locationFeed: null,
        newsStatus: "REQUEST_FAILED",
        refreshError: "Location news is temporarily unavailable",
      });
    }
    return false;
  } catch (err: unknown) {
    if (
      (err instanceof Error || (typeof DOMException !== "undefined" && err instanceof DOMException)) &&
      err.name === "AbortError"
    ) {
      return false;
    }
    if (seq !== runtime.requestSeq || runtime.activeScopeKey !== scopeKey) {
      return false;
    }

    if (manualRefresh && prevFeedAtStart && prevFeedAtStart.items.length > 0) {
      onStateChange({
        refreshError: "Unable to refresh location news right now. Showing last verified stories.",
      });
    } else {
      onStateChange({
        locationFeed: null,
        newsStatus: "REQUEST_FAILED",
        refreshError: "Location news is temporarily unavailable",
      });
    }
    return false;
  } finally {
    if (seq === runtime.requestSeq) {
      if (runtime.abortController === controller) {
        runtime.abortController = null;
      }
      runtime.inFlightKey = null;
      onStateChange({ isNewsLoading: false });
    }
  }
}

import {
  fetchFirstPartyFeed,
  type FirstPartyFeedResponse,
} from "@/lib/api";

/**
 * Kicks off the homepage's first (10h) feed window as soon as the route module
 * evaluates in the browser — i.e. in parallel with hydration — instead of
 * waiting for the mount effect. `resolveHomepageFeedWindows` consumes this
 * promise for the first window; later fallback windows still fetch on demand.
 *
 * Only one prefetch is kept, and it expires quickly so a stale in-flight
 * request can never delay a deliberate retry.
 */
const PREFETCH_TTL_MS = 15_000;

interface PrefetchedWindow {
  timeRange: string;
  startedAtMs: number;
  promise: Promise<FirstPartyFeedResponse | null>;
}

let prefetchedWindow: PrefetchedWindow | null = null;

export function prefetchHomepageFirstWindow(timeRange = "10h"): void {
  if (typeof window === "undefined" || prefetchedWindow) return;
  prefetchedWindow = {
    timeRange,
    startedAtMs: Date.now(),
    promise: fetchFirstPartyFeed({ size: 250, timeRange, sortBy: "ranked" }),
  };
}

export function consumePrefetchedFirstWindow(
  timeRange: string,
  nowMs: number = Date.now()
): Promise<FirstPartyFeedResponse | null> | null {
  if (!prefetchedWindow || prefetchedWindow.timeRange !== timeRange) return null;
  if (nowMs - prefetchedWindow.startedAtMs > PREFETCH_TTL_MS) {
    prefetchedWindow = null;
    return null;
  }
  const { promise } = prefetchedWindow;
  prefetchedWindow = null;
  return promise;
}

/** Test-only reset so specs do not share a prefetched promise. */
export function resetHomepageFeedPrefetchForTest(): void {
  prefetchedWindow = null;
}

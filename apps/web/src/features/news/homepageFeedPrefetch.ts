import {
  fetchFirstPartyFeed,
  type FirstPartyFeedResponse,
} from "@/lib/api";

/**
 * Starts the homepage's first (10h) feed window immediately before hydration
 * where an explicit caller requests it. `resolveHomepageFeedWindows` consumes
 * this single-use promise for the first window; later fallback windows still
 * fetch on demand. It is intentionally never called at module evaluation so a
 * route chunk loaded elsewhere cannot trigger homepage feed traffic.
 *
 * Only one prefetch is kept, and it expires quickly so a stale in-flight
 * request can never delay a deliberate retry.
 */
const PREFETCH_TTL_MS = 15_000;

/**
 * Homepage carousel renders at most 25 ranked stories per window and the
 * server deduplicates and ranks before paginating, so 120 records give ample
 * headroom for category/outlet diversity without shipping a 250-row payload.
 */
export const HOMEPAGE_FEED_PAGE_SIZE = 120;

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
    promise: fetchFirstPartyFeed({
      size: HOMEPAGE_FEED_PAGE_SIZE,
      timeRange,
      sortBy: "ranked",
    }),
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

import { unstable_noStore as noStore } from "next/cache";
import {
  CinematicHomepage,
  type HomepageInitialFeed,
} from "@/components/home/CinematicHomepage";
import { queryFirstPartyFeed } from "@/lib/server/firstPartyNewsService";
import {
  DEFAULT_MAX_CAROUSEL_STORIES,
  filterFreshArticles,
  HOME_STORY_MAX_AGE_MS,
} from "@/features/news/liveFeedReconciliation";
import { HOMEPAGE_FEED_PAGE_SIZE } from "@/features/news/homepageFeedPrefetch";

export const dynamic = "force-dynamic";

/**
 * Server-renders the first homepage story window so the headline and Top
 * Stories paint with the initial HTML on first visits (critical for mobile
 * LCP) instead of waiting for JS hydration plus a client API round-trip.
 * The server query shares the same 15s in-memory public cache as the feed
 * route, and the client still refreshes in the background immediately.
 * Any database error degrades gracefully to the client loading skeleton.
 */
async function loadInitialHomepageFeed(): Promise<HomepageInitialFeed | null> {
  try {
    const result = await queryFirstPartyFeed({
      size: HOMEPAGE_FEED_PAGE_SIZE,
      timeRange: "10h",
      sortBy: "ranked",
    });
    if (result.httpStatus >= 400) return null;
    const items = Array.isArray(result.response?.items) ? result.response.items : [];
    const freshItems = filterFreshArticles(items, Date.now(), HOME_STORY_MAX_AGE_MS).slice(
      0,
      DEFAULT_MAX_CAROUSEL_STORIES
    );
    if (freshItems.length === 0) return null;
    return {
      articles: freshItems,
      collectionStatus: result.response.collectionStatus ?? null,
      lastUpdatedAt: result.response.generatedAt ?? null,
      maxAgeMs: HOME_STORY_MAX_AGE_MS,
    };
  } catch {
    return null;
  }
}

export default async function HomePage() {
  noStore();
  const initialFeed = await loadInitialHomepageFeed();
  return <CinematicHomepage initialFeed={initialFeed} />;
}

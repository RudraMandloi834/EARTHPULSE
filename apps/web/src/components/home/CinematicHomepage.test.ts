import { describe, it, expect } from "vitest";
import fs from "node:fs";
import path from "node:path";
import type { PersonalizedArticleDto } from "@/lib/api";
import {
  formatSpotlightLocation,
  formatSpotlightTimeAgo,
  GLOBAL_PULSE_INTERVAL_MS,
  MAX_SPOTLIGHT_STORIES,
  nextSpotlightIndex,
  prevSpotlightIndex,
} from "./GlobalPulseSpotlight";
import {
  HOME_STORY_WINDOWS,
  HOMEPAGE_POLL_INTERVAL_MS,
  filterFreshArticles,
  resolveHomepageFeedWindows,
} from "@/features/news/liveFeedReconciliation";

function makeArticle(overrides: Partial<PersonalizedArticleDto> = {}): PersonalizedArticleDto {
  return {
    id: "art-100",
    title: "Bengaluru transit authority tests express airport corridor",
    summary: "Trial operations verified signaling along the corridor.",
    canonicalUrl: "https://thehindu.com/news/cities/bangalore/airport-corridor",
    publisherDomain: "thehindu.com",
    publisherName: "The Hindu",
    provider: "earthpulse-rss",
    publishedAt: new Date(Date.now() - 2 * 60 * 60 * 1000).toISOString(),
    publishedAtConfidence: "EXACT",
    collectedAt: new Date().toISOString(),
    sourceName: "National News",
    language: "en",
    primaryCategory: "ENERGY_INFRASTRUCTURE",
    primaryCategoryDisplayName: "Energy & Infrastructure",
    country: "India",
    countryCode: "IN",
    stateProvince: "Karnataka",
    city: "Bengaluru",
    latitude: 12.9716,
    longitude: 77.5946,
    geographicScope: "LOCAL",
    corroborationCount: 2,
    corroborationStrength: "DEVELOPING",
    publisherReliabilityScore: 90,
    breakingNewsState: "STABILIZING",
    isBreaking: false,
    clusterId: "cluster-1",
    clusterTitle: "Bengaluru transit authority tests express airport corridor",
    clusterEvolutionState: "STABILIZING",
    eventImpactScore: 55,
    deduplicatedWireCount: 2,
    relatedPublisherDomains: ["thehindu.com"],
    factualScore: 0.72,
    personalizationBoost: 0,
    personalizedScore: 0.72,
    matchedInterests: [],
    matchedCategories: [],
    matchedRegions: [],
    relevanceReasons: [],
    ...overrides,
  };
}

describe("Phase 14D-2 — Cinematic Split-Screen Homepage & Global Pulse Spotlight", () => {
  it("wraps spotlight next/previous indices safely across edge sizes", () => {
    expect(GLOBAL_PULSE_INTERVAL_MS).toBeGreaterThanOrEqual(5500);
    expect(GLOBAL_PULSE_INTERVAL_MS).toBeLessThanOrEqual(6500);
    expect(MAX_SPOTLIGHT_STORIES).toBeGreaterThanOrEqual(20);
    expect(MAX_SPOTLIGHT_STORIES).toBeLessThanOrEqual(30);
    expect(HOMEPAGE_POLL_INTERVAL_MS).toBe(30_000);

    expect(nextSpotlightIndex(0, 0)).toBe(0);
    expect(nextSpotlightIndex(0, 1)).toBe(0);
    expect(nextSpotlightIndex(0, 5)).toBe(1);
    expect(nextSpotlightIndex(4, 5)).toBe(0);

    expect(prevSpotlightIndex(0, 0)).toBe(0);
    expect(prevSpotlightIndex(0, 1)).toBe(0);
    expect(prevSpotlightIndex(0, 5)).toBe(4);
    expect(prevSpotlightIndex(3, 5)).toBe(2);
  });

  it("formats grounded location and relative timestamps cleanly without fabricating values", () => {
    expect(formatSpotlightLocation(makeArticle())).toBe("Bengaluru, India");
    expect(
      formatSpotlightLocation(makeArticle({ city: "Singapore", country: "Singapore" }))
    ).toBe("Singapore");
    expect(
      formatSpotlightLocation(makeArticle({ city: null, stateProvince: "Karnataka", country: null }))
    ).toBe("Karnataka");
    expect(
      formatSpotlightLocation(makeArticle({ city: null, stateProvince: null, country: null }))
    ).toBeNull();

    expect(formatSpotlightTimeAgo(null)).toBeNull();
    expect(formatSpotlightTimeAgo("invalid-date")).toBeNull();
    expect(formatSpotlightTimeAgo(new Date(Date.now() - 2 * 60 * 60 * 1000).toISOString())).toBe(
      "2h ago"
    );
  });

  it("places the unified Sports Spotlight between Top Stories and the Launch CTA, with Market Data below in normal flow", () => {
    const homeSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/CinematicHomepage.tsx"),
      "utf8"
    );
    const carouselSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/SportsSpotlightCarousel.tsx"),
      "utf8"
    );
    const spotlightSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/features/sports/cricketSpotlight.ts"),
      "utf8"
    );

    const storiesIndex = homeSource.indexOf("<GlobalPulseSpotlight");
    const carouselIndex = homeSource.indexOf("<SportsSpotlightCarousel");
    const launchIndex = homeSource.indexOf('data-testid="launch-live-platform-btn"');
    const marketIndex = homeSource.indexOf('<MarketPulseStrip layout="responsive"');

    expect(storiesIndex).toBeGreaterThan(-1);
    // One unified carousel sits below Top Stories and above the Launch CTA.
    expect(carouselIndex).toBeGreaterThan(storiesIndex);
    expect(launchIndex).toBeGreaterThan(carouselIndex);
    // Market Data is in normal flow BELOW the carousel and CTA on mobile and
    // restores the original desktop overlay inside the globe stage.
    expect(marketIndex).toBeGreaterThan(launchIndex);
    expect(homeSource).toContain('data-testid="homepage-globe-stage"');
    // The globe stage stacks market data then the globe on mobile.
    expect(homeSource).toContain("md:absolute md:inset-0");

    // The duplicate legacy sports cards are no longer mounted on the homepage.
    expect(homeSource).not.toContain("<FeaturedCricketCountdown");
    expect(homeSource).not.toContain("<SportsPulseStrip");

    // The carousel composes verified existing cricket data and news only.
    expect(carouselSource).toContain("fetchCricketLive");
    expect(carouselSource).toContain("fetchCricketMatches");
    expect(carouselSource).toContain("fetchFeaturedCricketMatch");
    expect(carouselSource).toContain("buildSportsSpotlightSlides");
    expect(carouselSource).toContain("useCricketEvents");
    expect(carouselSource).toContain("CRICKET_CENTRE_PATH");
    expect(carouselSource).not.toContain("cricketFixtures");
    expect(carouselSource).not.toContain("DEMO");
    expect(carouselSource).not.toContain("setTargetLocation");
    expect(carouselSource).not.toContain("MarketPulse");
    expect(carouselSource).not.toContain("GEODATA");

    // Selection logic never fabricates live states, scores or news metrics.
    expect(spotlightSource).not.toContain("DEMO");
    expect(spotlightSource).not.toContain("mock");
    expect(spotlightSource).toContain("resolveMatchStatus");
  });

  it("separates / homepage route cleanly from /platform live globe workspace", () => {
    const rootPage = fs.readFileSync(path.resolve(process.cwd(), "src/app/page.tsx"), "utf8");
    const platformPage = fs.readFileSync(
      path.resolve(process.cwd(), "src/app/platform/page.tsx"),
      "utf8"
    );
    const homeSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/CinematicHomepage.tsx"),
      "utf8"
    );
    const spotlightSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/GlobalPulseSpotlight.tsx"),
      "utf8"
    );

    expect(rootPage).toContain("CinematicHomepage");
    expect(platformPage).toContain("LivePlatformWorkspace");

    expect(homeSource).toContain('href="/platform"');
    expect(homeSource).toContain("Launch Live Platform");
    expect(homeSource).toContain("<GlobeContainer");
    expect(homeSource).not.toContain("new Cesium.Viewer");

    expect(spotlightSource).toContain("GLOBAL_PULSE_INTERVAL_MS");
    expect(spotlightSource).toContain("mergeAndReconcileCarouselStories");
    expect(spotlightSource).not.toContain("setTargetLocation");
    expect(homeSource).toContain("visibilitychange");
    expect(homeSource).toContain("HOMEPAGE_POLL_INTERVAL_MS");
    expect(homeSource).toContain("if (isBackground) return;");

    const headerSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/layout/Header.tsx"),
      "utf8"
    );
    expect(headerSource).toContain("<Link");
    expect(headerSource).toContain('href="/"');
    expect(headerSource).toContain('aria-label="EARTHPULSE home"');
  });

  it("synchronizes Top Stories carousel and Story Glow highlights cleanly with honest freshness and pause UX", () => {
    const homeSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/CinematicHomepage.tsx"),
      "utf8"
    );
    const spotlightSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/GlobalPulseSpotlight.tsx"),
      "utf8"
    );
    const globeLayersSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/globe/GlobeLayerControls.tsx"),
      "utf8"
    );
    const cesiumSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/globe/CesiumGlobe.tsx"),
      "utf8"
    );
    const marketSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/MarketPulseStrip.tsx"),
      "utf8"
    );

    // Phase 1 Explore Mode separates homepage globe cleanly from /platform intelligence markers
    expect(homeSource).toContain('globeMode="explore"');
    expect(homeSource).toContain("showStoryGlows: false");
    expect(homeSource).toContain("storyClusters={[]}");
    expect(homeSource).not.toContain("<FloatingStoryCard");
    expect(homeSource).toContain("onFocusStoryOnGlobe={handleFocusStoryOnGlobe}");
    expect(globeLayersSource).toContain('globeMode === "intelligence"');

    // Honest freshness timestamps, mobile collapsible toggle & safe error presentation
    expect(spotlightSource).toContain("Published ");
    expect(spotlightSource).toContain("Collected ");
    expect(spotlightSource).toContain("Resume");
    expect(spotlightSource).toContain("prefers-reduced-motion: reduce");
    expect(spotlightSource).toContain("spotlight-focus-globe-btn");
    expect(spotlightSource).toContain("spotlight-mobile-toggle-btn");
    expect(spotlightSource).toContain("Live data temporarily unavailable");

    // MarketPulseStrip keeps single-row mobile pill & horizontally scrollable market cards
    expect(marketSource).toContain("flex-nowrap items-center");
    expect(marketSource).toContain("overflow-x-auto touch-pan-x");
    expect(marketSource).toContain("w-[min(20rem,calc(100vw-24px))]");

    // Global Events blue dots removed cleanly across layer controls & globe
    expect(globeLayersSource).not.toContain("Global Events");
    expect(cesiumSource).not.toContain("getPinIcon");
    expect(cesiumSource).toContain("data-highlighted-cluster-id");
    expect(cesiumSource).toContain('globeMode = "intelligence"');

    // Escalating verified homepage time windows (10h -> 24h -> 48h -> 7d) prevent false empty states
    expect(HOME_STORY_WINDOWS.map((w) => w.timeRange)).toEqual(["10h", "24h", "48h", "7d"]);
    expect(homeSource).toContain("resolveHomepageFeedWindows");
    expect(spotlightSource).toContain("setDisplayedStories([]);");

    const nowMs = Date.UTC(2026, 11, 7, 2, 55, 0);
    const article15hOld = makeArticle({
      id: "art-15h",
      publishedAt: new Date(nowMs - 15.7 * 3_600_000).toISOString(),
      publishedAtConfidence: "EXACT",
    });
    const fallbackArticle = makeArticle({
      id: "art-fallback",
      publishedAt: new Date(nowMs - 2 * 3_600_000).toISOString(),
      publishedAtConfidence: "FALLBACK",
    });
    expect(filterFreshArticles([article15hOld, fallbackArticle], nowMs, HOME_STORY_WINDOWS[0].maxAgeMs)).toEqual([]);
    expect(
      filterFreshArticles([article15hOld, fallbackArticle], nowMs, HOME_STORY_WINDOWS[1].maxAgeMs).map((a) => a.id)
    ).toEqual(["art-15h"]);
  });

  it("preserves last verified stories on API/fallback failure and immediately promotes newly published articles without faking publishedAt", async () => {
    const nowMs = Date.UTC(2026, 11, 7, 3, 25, 0);
    const freshStory = makeArticle({
      id: "fresh-article-1",
      publishedAt: new Date(nowMs - 18 * 60_000).toISOString(),
      collectedAt: new Date(nowMs - 2 * 60_000).toISOString(),
      publishedAtConfidence: "EXACT",
    });
    const staleOldStory = makeArticle({
      id: "old-article-only-collected-now",
      publishedAt: new Date(nowMs - 36 * 3_600_000).toISOString(),
      collectedAt: new Date(nowMs - 1 * 60_000).toISOString(),
      publishedAtConfidence: "EXACT",
    });

    // 1. 10h returns empty NO_MATCHES and 24h fallback fails (null) -> ok=false so caller retains last verified stories + delayed banner
    const failureResult = await resolveHomepageFeedWindows(
      async (timeRange) => {
        if (timeRange === "10h") return { items: [] };
        return null;
      },
      { nowMs }
    );
    expect(failureResult.ok).toBe(false);

    // 2. Fresh article arrives with real recent publishedAt while stale story uses old publishedAt -> only genuine fresh story enters 10h pool
    const recoveredResult = await resolveHomepageFeedWindows(
      async (timeRange) => {
        if (timeRange === "10h") {
          return { items: [freshStory, staleOldStory] };
        }
        return { items: [] };
      },
      { nowMs }
    );
    expect(recoveredResult.ok).toBe(true);
    expect(recoveredResult.maxAgeMs).toBe(HOME_STORY_WINDOWS[0].maxAgeMs);
    expect(recoveredResult.items.map((a) => a.id)).toEqual(["fresh-article-1"]);
  });
});

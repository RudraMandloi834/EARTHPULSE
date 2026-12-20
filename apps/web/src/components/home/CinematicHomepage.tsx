"use client";

import React, { useState, useEffect, useCallback, useRef } from "react";
import Link from "next/link";
import { ArrowRight, Newspaper } from "lucide-react";
import { BrandLogo } from "@/components/brand/BrandLogo";
import { GlobeContainer } from "@/components/globe/GlobeContainer";
import { GlobalPulseSpotlight } from "./GlobalPulseSpotlight";
import { SportsSpotlightCarousel } from "./SportsSpotlightCarousel";
import { MarketPulseStrip } from "./MarketPulseStrip";
import type { EarthPulseEvent } from "@/features/events/demoEvents";
import type { LayerState } from "@/features/events/filterTypes";
import {
  fetchFirstPartyFeed,
  type FirstPartyCollectionStatusDto,
  type PersonalizedArticleDto,
} from "@/lib/api";
import {
  HOMEPAGE_POLL_INTERVAL_MS,
  HOME_STORY_MAX_AGE_MS,
  filterFreshArticles,
  resolveHomepageFeedWindows,
  type EnrichedCarouselArticle,
} from "@/features/news/liveFeedReconciliation";
import {
  readHomepageFeedSnapshot,
  writeHomepageFeedSnapshot,
} from "@/features/news/homepageFeedCache";
import {
  consumePrefetchedFirstWindow,
  HOMEPAGE_FEED_PAGE_SIZE,
} from "@/features/news/homepageFeedPrefetch";
import { useIsomorphicLayoutEffect } from "@/lib/useIsomorphicLayoutEffect";
import type { LocationType } from "@/features/search/locationTypes";

/**
 * Phase 14D-1 / 14D-2 Cinematic Split-Screen Homepage (`/`)
 *
 * - Left desktop rail (~36-38% width) / Compact top card on mobile:
 *   EARTHPULSE branding, auto-rotating Global Pulse spotlight powered by real processed
 *   articles, and the primary `Launch Live Platform` CTA routing to `/platform`.
 * - Right desktop viewport (~62-64% width) / Lower visible globe on mobile:
 *   Reuses the single interactive Cesium globe with Story Glows and FloatingStoryCard,
 *   never remounted or camera-jumped on headline rotation.
 *
 * Performance: no module-evaluation side effects and no eager route prefetching,
 * so loading this chunk on a non-homepage route cannot start feed/Cesium work.
 * Cached snapshots are restored before first paint; live refresh swaps in place.
 */
export interface HomepageInitialFeed {
  articles: PersonalizedArticleDto[];
  collectionStatus: FirstPartyCollectionStatusDto | null;
  lastUpdatedAt: string | null;
  maxAgeMs: number;
}

export function CinematicHomepage({
  initialFeed = null,
}: {
  initialFeed?: HomepageInitialFeed | null;
} = {}) {
  const initialArticles = initialFeed?.articles ?? [];
  const [articles, setArticles] = useState<PersonalizedArticleDto[]>(() => initialArticles);
  const [collectionStatus, setCollectionStatus] = useState<FirstPartyCollectionStatusDto | null>(
    () => initialFeed?.collectionStatus ?? null
  );
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(
    () => initialFeed?.lastUpdatedAt ?? null
  );
  const [rankingEpoch, setRankingEpoch] = useState(0);
  const [isLoadingFeed, setIsLoadingFeed] = useState(initialArticles.length === 0);
  const [isRefreshingFeed, setIsRefreshingFeed] = useState(false);
  const [feedError, setFeedError] = useState(false);
  const [refreshFailed, setRefreshFailed] = useState(false);

  const [selectedEvent, setSelectedEvent] = useState<EarthPulseEvent | null>(null);
  const [isLayersOpen, setIsLayersOpen] = useState(false);
  const [isMarketPopoverOpen, setIsMarketPopoverOpen] = useState(false);

  const [layerState, setLayerState] = useState<LayerState>({
    showEvents: false,
    showStoryGlows: false,
    showAirQualityOverlay: true,
    showWindVector: false,
    showCityLabels: true,
  });

  const [targetLocation, setTargetLocation] = useState<{
    lat: number;
    lon: number;
    heightKm?: number;
    type?: LocationType;
    forceReFly?: boolean;
    requestId?: number;
  } | null>(null);

  const abortRef = useRef<AbortController | null>(null);
  const inFlightRef = useRef(false);
  const lastAttemptMsRef = useRef(0);
  const hasArticlesRef = useRef(false);
  hasArticlesRef.current = articles.length > 0;
  const activeWindowMaxAgeRef = useRef(initialFeed?.maxAgeMs ?? HOME_STORY_MAX_AGE_MS);
  const pollTimerRef = useRef<number | null>(null);
  const transientRetryTimerRef = useRef<number | null>(null);

  const loadHomepageFeed = useCallback(
    async (options?: {
      background?: boolean;
      reason?: "initial" | "poll" | "visibility" | "focus" | "retry";
    }) => {
      const isBackground = options?.background === true;
      const reason = options?.reason ?? "initial";
      const nowMs = Date.now();

      if (isBackground && inFlightRef.current) {
        return;
      }
      if (
        (reason === "visibility" || reason === "focus") &&
        nowMs - lastAttemptMsRef.current < 800
      ) {
        return;
      }

      if (!isBackground && abortRef.current) {
        abortRef.current.abort();
      }

      const controller = new AbortController();
      abortRef.current = controller;
      inFlightRef.current = true;
      lastAttemptMsRef.current = nowMs;

      if (!isBackground) {
        setIsLoadingFeed(true);
        setFeedError(false);
      } else {
        setIsRefreshingFeed(true);
      }

      try {
        const windowResult = await resolveHomepageFeedWindows(
          (timeRange) =>
            consumePrefetchedFirstWindow(timeRange) ??
            fetchFirstPartyFeed(
              { size: HOMEPAGE_FEED_PAGE_SIZE, timeRange, sortBy: "ranked" },
              controller.signal
            ),
          {
            nowMs: Date.now(),
            isAborted: () => controller.signal.aborted,
          }
        );

        if (!controller.signal.aborted) {
          if (windowResult.ok && windowResult.feedRes) {
            activeWindowMaxAgeRef.current = windowResult.maxAgeMs;
            setCollectionStatus(windowResult.feedRes.collectionStatus ?? null);
            // "Last updated" reflects this successful retrieval, never the collection clock.
            setLastUpdatedAt(windowResult.feedRes.generatedAt ?? null);
            setRefreshFailed(false);
            setFeedError(false);
            setRankingEpoch((prev) => prev + 1);
            // Always replace the snapshot so expired stories cannot survive the cutoff.
            setArticles(windowResult.items);
            writeHomepageFeedSnapshot({
              articles: windowResult.items,
              collectionStatus: windowResult.feedRes.collectionStatus ?? null,
              lastUpdatedAt: windowResult.feedRes.generatedAt ?? null,
              maxAgeMs: windowResult.maxAgeMs,
            });
          } else if (hasArticlesRef.current) {
            // Preserve valid existing stories when a live refresh fails, but expire any
            // that have crossed the active publication cutoff in the meantime.
            if (windowResult.feedRes?.collectionStatus) {
              setCollectionStatus(windowResult.feedRes.collectionStatus);
            }
            setArticles((prev) =>
              filterFreshArticles(prev, Date.now(), activeWindowMaxAgeRef.current)
            );
            setRefreshFailed(true);
          } else {
            setArticles([]);
            setFeedError(true);
          }
        }
      } catch (err: unknown) {
        if (
          (err instanceof Error || (typeof DOMException !== "undefined" && err instanceof DOMException)) &&
          err.name === "AbortError"
        ) {
          return;
        }
        if (!controller.signal.aborted) {
          if (hasArticlesRef.current) {
            setArticles((prev) =>
              filterFreshArticles(prev, Date.now(), activeWindowMaxAgeRef.current)
            );
            setRefreshFailed(true);
          } else {
            setFeedError(true);
          }
        }
      } finally {
        if (abortRef.current === controller) {
          inFlightRef.current = false;
        }
        if (!controller.signal.aborted) {
          setIsLoadingFeed(false);
          setIsRefreshingFeed(false);
        }
      }

      if (isBackground) return;
    },
    []
  );

  // Restore the last-good snapshot before the browser paints so repeat visits
  // never flash a skeleton or shift layout while the background refresh runs.
  useIsomorphicLayoutEffect(() => {
    // A fresh server-rendered snapshot already painted with the first HTML;
    // only restore the client snapshot when SSR had no usable stories.
    if (initialArticles.length > 0) return;
    const cachedSnapshot = readHomepageFeedSnapshot();
    if (!cachedSnapshot) return;
    activeWindowMaxAgeRef.current = cachedSnapshot.maxAgeMs;
    setArticles(cachedSnapshot.articles);
    setCollectionStatus(cachedSnapshot.collectionStatus);
    setLastUpdatedAt(cachedSnapshot.lastUpdatedAt);
    setIsLoadingFeed(false);
    setFeedError(false);
  }, [initialArticles.length]);

  useEffect(() => {
    const clearPollTimer = () => {
      if (pollTimerRef.current !== null) {
        window.clearInterval(pollTimerRef.current);
        pollTimerRef.current = null;
      }
    };

    const ensurePollTimer = () => {
      clearPollTimer();
      if (typeof document !== "undefined" && document.visibilityState === "hidden") {
        return;
      }
      pollTimerRef.current = window.setInterval(() => {
        if (typeof document !== "undefined" && document.visibilityState === "hidden") {
          return;
        }
        void loadHomepageFeed({ background: true, reason: "poll" });
      }, HOMEPAGE_POLL_INTERVAL_MS);
    };

    // Server-rendered or restored stories paint immediately, so the first
    // client pass is a background revalidation that swaps in place.
    void loadHomepageFeed({
      background: hasArticlesRef.current,
      reason: "initial",
    });
    ensurePollTimer();

    const handleVisibilityChange = () => {
      if (document.visibilityState === "hidden") {
        clearPollTimer();
      } else {
        ensurePollTimer();
        void loadHomepageFeed({ background: true, reason: "visibility" });
      }
    };

    const handleWindowFocus = () => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") {
        return;
      }
      ensurePollTimer();
      void loadHomepageFeed({ background: true, reason: "focus" });
    };

    document.addEventListener("visibilitychange", handleVisibilityChange);
    window.addEventListener("focus", handleWindowFocus);

    return () => {
      clearPollTimer();
      if (transientRetryTimerRef.current !== null) {
        window.clearTimeout(transientRetryTimerRef.current);
        transientRetryTimerRef.current = null;
      }
      document.removeEventListener("visibilitychange", handleVisibilityChange);
      window.removeEventListener("focus", handleWindowFocus);
      if (abortRef.current) {
        abortRef.current.abort();
      }
    };
  }, [loadHomepageFeed]);

  // Recover quickly from temporary backend/database wakeups without treating initial 503s as permanent
  useEffect(() => {
    if (!feedError || articles.length > 0 || isLoadingFeed) return;
    if (typeof document !== "undefined" && document.visibilityState === "hidden") return;

    transientRetryTimerRef.current = window.setTimeout(() => {
      transientRetryTimerRef.current = null;
      void loadHomepageFeed({ background: true, reason: "poll" });
    }, 15_000);

    return () => {
      if (transientRetryTimerRef.current !== null) {
        window.clearTimeout(transientRetryTimerRef.current);
        transientRetryTimerRef.current = null;
      }
    };
  }, [feedError, articles.length, isLoadingFeed, loadHomepageFeed]);

  // Escape closes layers popover
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key !== "Escape") return;
      if (isLayersOpen) {
        setIsLayersOpen(false);
      }
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [isLayersOpen]);

  const handleLayerToggle = useCallback((layer: keyof LayerState) => {
    setLayerState((prev) => ({
      ...prev,
      [layer]: !prev[layer],
    }));
  }, []);

  const handleFocusStoryOnGlobe = useCallback((story: EnrichedCarouselArticle) => {
    if (
      story.locationPrecision !== "UNKNOWN" &&
      typeof story.latitude === "number" &&
      typeof story.longitude === "number"
    ) {
      const navType: LocationType =
        story.locationPrecision === "CITY"
          ? "city"
          : story.locationPrecision === "REGION"
          ? "region"
          : "country";
      setTargetLocation({
        lat: story.latitude,
        lon: story.longitude,
        type: navType,
        heightKm: navType === "city" ? 450 : navType === "region" ? 1200 : 2800,
        forceReFly: true,
        requestId: Date.now(),
      });
    }
  }, []);

  return (
    <div
      data-testid="cinematic-homepage"
      className="relative flex min-h-[100dvh] w-full flex-col bg-[#050711] text-[#F4F7FF] pb-[env(safe-area-inset-bottom)] md:h-auto md:flex-row md:overflow-visible md:pb-0"
    >
      {/* Subtle Neon Orbit Ambient Atmospheric Glow */}
      <div
        aria-hidden="true"
        className="pointer-events-none absolute inset-0 overflow-hidden"
      >
        <div className="absolute -left-24 top-1/4 h-96 w-96 rounded-full bg-[#3B82F6]/10 blur-[120px]" />
        <div className="absolute left-1/3 bottom-0 h-80 w-80 rounded-full bg-[#8B5CF6]/12 blur-[120px]" />
        <div className="absolute right-10 top-10 h-72 w-72 rounded-full bg-[#F472D0]/8 blur-[120px]" />
      </div>

      {/* LEFT RAIL — natural flow on every breakpoint (no nested scroll
          container, so the Sports Spotlight and the Launch CTA are never
          clipped behind an invisible inner scrollbar). */}
      <aside
        aria-label="EARTHPULSE Introduction and Global Pulse"
        data-testid="homepage-left-rail"
        className="relative z-20 flex w-full shrink-0 flex-col gap-3 border-b border-[#26344A]/80 bg-gradient-to-b from-[#050711] via-[#080D18]/95 to-[#050711]/92 px-3 pt-[max(0.5rem,env(safe-area-inset-top))] pb-3 sm:gap-3.5 sm:px-6 sm:py-4 md:w-[37%] md:min-w-[380px] md:max-w-[540px] md:overflow-visible md:border-b-0 md:border-r md:bg-gradient-to-r md:px-7 md:py-4 lg:px-9 no-scrollbar"
      >
        {/* 1. Clean EARTHPULSE Brand Header */}
        <header className="flex items-center justify-between gap-3">
          <BrandLogo
            idSuffix="homepage"
            markClassName="h-9 w-9 sm:h-10 sm:w-10"
            showTagline
            tagline="Global Intelligence"
          />

          <Link
            href="/platform?panel=news"
            prefetch={false}
            data-testid="home-quick-news-link"
            className="inline-flex min-h-[36px] items-center gap-1.5 rounded-full border border-[#26344A] bg-[#0D1422] px-3 text-xs font-medium text-[#A5B2C8] hover:border-[#8B5CF6]/60 hover:text-[#F4F7FF] transition-colors"
          >
            <Newspaper className="h-3.5 w-3.5 text-[#38BDF8]" />
            <span>Global Feed</span>
          </Link>
        </header>

        {/* 2. Auto-Rotating Global Pulse Spotlight (Real News) */}
        <div>
          <GlobalPulseSpotlight
            articles={articles}
            isLoading={isLoadingFeed}
            hasError={feedError}
            onRetry={() => loadHomepageFeed({ background: false, reason: "retry" })}
            lastUpdatedAt={lastUpdatedAt}
            collectionStatus={collectionStatus}
            isRefreshing={isRefreshingFeed}
            refreshFailed={refreshFailed}
            rankingEpoch={rankingEpoch}
            onFocusStoryOnGlobe={handleFocusStoryOnGlobe}
          />
        </div>

        {/* 3. Unified Sports Spotlight Carousel (verified live/upcoming/results/news only) */}
        <SportsSpotlightCarousel articles={articles} />

        {/* 4. Primary Launch Live Platform CTA — compact full-width premium action bar */}
        <div className="space-y-1.5 sm:space-y-2">
          <Link
            href="/platform"
            prefetch={false}
            data-testid="launch-live-platform-btn"
            className="ep-btn-primary ep-gradient-border-active group flex min-h-[44px] sm:min-h-[46px] w-full items-center justify-center gap-2.5 rounded-xl px-4 text-sm font-semibold tracking-wide transition-all focus:outline-none focus:ring-2 focus:ring-[#38BDF8] motion-reduce:transition-none"
          >
            <span>Launch Live Platform</span>
            <ArrowRight className="h-4 w-4 shrink-0 transition-transform group-hover:translate-x-0.5 motion-reduce:transform-none" />
          </Link>

          <p className="hidden md:block text-center text-[11px] text-[#7C8CA8]">
            Explore full search, weather telemetry, global news &amp; spatial layers
          </p>
        </div>
      </aside>

      {/* RIGHT / LOWER EARTH GLOBE — market data then globe in natural flow on
          mobile; original split overlay on desktop. On desktop the column is
          sticky and exactly one viewport tall, so the globe keeps its original
          size while the left rail scrolls with the page (no inner scroll
          container, no clipped CTA). */}
      <main
        aria-label="Interactive Global Earth Canvas"
        data-testid="homepage-globe-stage"
        className="relative flex w-full flex-col overflow-hidden pt-2 md:sticky md:top-0 md:h-[100dvh] md:min-h-[280px] md:flex-1 md:self-start md:pt-0"
      >
        {/* Subtle left atmospheric edge blend */}
        <div
          aria-hidden="true"
          className="pointer-events-none hidden md:block absolute inset-y-0 left-0 z-10 w-20 bg-gradient-to-r from-[#050711]/75 via-[#050711]/30 to-transparent"
        />

        {/* 5. Market Data — normal flow below the CTA on mobile; original
            desktop overlay width/proportions restored from the md breakpoint. */}
        <MarketPulseStrip layout="responsive" onPopoverOpenChange={setIsMarketPopoverOpen} />

        {/* 6. Interactive globe. On mobile the stage is sized to the globe's
            projected disc (≈1.5× the width, since Cesium's 60° FOV is vertical
            in portrait) so the globe fills the width with no dead bands; on
            desktop it fills the original split viewport. */}
        <div className="relative w-full aspect-[2/3] max-h-[85dvh] min-h-[280px] md:absolute md:inset-0 md:aspect-auto md:max-h-none md:min-h-0">
          <GlobeContainer
            globeMode="explore"
            selectedEvent={selectedEvent}
            onSelectEvent={setSelectedEvent}
            storyClusters={[]}
            selectedStoryCluster={null}
            highlightedClusterId={null}
            showStoryGlows={false}
            events={[]}
            showEvents={false}
            showWindVector={false}
            targetLocation={targetLocation}
            showCityLabels={layerState.showCityLabels ?? true}
            layerState={layerState}
            onLayerToggle={handleLayerToggle}
            isLayersOpen={isLayersOpen}
            onToggleLayers={() => setIsLayersOpen((prev) => !prev)}
            onCloseLayers={() => setIsLayersOpen(false)}
            hideMobileControls={isMarketPopoverOpen}
            onResetView={() => {
              setSelectedEvent(null);
              setTargetLocation(null);
            }}
          />
        </div>
      </main>
    </div>
  );
}

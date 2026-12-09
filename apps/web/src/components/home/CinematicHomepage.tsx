"use client";

import React, { useState, useEffect, useMemo, useCallback, useRef } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { ArrowRight, Globe, Newspaper } from "lucide-react";
import { GlobeContainer } from "@/components/globe/GlobeContainer";
import {
  FloatingStoryCard,
  type ScreenAnchorPoint,
} from "@/components/globe/FloatingStoryCard";
import { GlobalPulseSpotlight } from "./GlobalPulseSpotlight";
import { MarketPulseStrip } from "./MarketPulseStrip";
import type { EarthPulseEvent } from "@/features/events/demoEvents";
import type { LayerState } from "@/features/events/filterTypes";
import {
  checkBackendHealth,
  fetchEvents,
  fetchFirstPartyFeed,
  fetchIntelligenceClusters,
  type ClusterSummaryDto,
  type FirstPartyCollectionStatusDto,
  type PersonalizedArticleDto,
} from "@/lib/api";
import {
  DEFAULT_MAX_CAROUSEL_STORIES,
  HOMEPAGE_POLL_INTERVAL_MS,
  HOME_STORY_MAX_AGE_MS,
  filterFreshArticles,
  mergeAndReconcileCarouselStories,
  resolveHomepageFeedWindows,
  type EnrichedCarouselArticle,
} from "@/features/news/liveFeedReconciliation";
import {
  buildStoryClusters,
  findMatchingClusterForStory,
  findMatchingStoryIdForCluster,
  isStoryGlowEligible,
  reconcileSelectedStoryCluster,
  selectGlowStoryClusters,
  type StoryCluster,
} from "@/features/news/storyClusters";
import {
  readHomepageFeedSnapshot,
  writeHomepageFeedSnapshot,
} from "@/features/news/homepageFeedCache";
import {
  consumePrefetchedFirstWindow,
  prefetchHomepageFirstWindow,
} from "@/features/news/homepageFeedPrefetch";
import type { LocationType } from "@/features/search/locationTypes";

// Begin the first feed request while the page is still hydrating.
prefetchHomepageFirstWindow();

/**
 * Phase 14D-1 / 14D-2 Cinematic Split-Screen Homepage (`/`)
 *
 * - Left desktop rail (~36-38% width) / Compact top card on mobile:
 *   EARTHPULSE branding, auto-rotating Global Pulse spotlight powered by real processed
 *   articles, and the primary `Launch Live Platform` CTA routing to `/platform`.
 * - Right desktop viewport (~62-64% width) / Lower visible globe on mobile:
 *   Reuses the single interactive Cesium globe with Story Glows and FloatingStoryCard,
 *   never remounted or camera-jumped on headline rotation.
 */
export function CinematicHomepage() {
  const router = useRouter();

  const [articles, setArticles] = useState<PersonalizedArticleDto[]>([]);
  const [collectionStatus, setCollectionStatus] = useState<FirstPartyCollectionStatusDto | null>(null);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);
  const [rankingEpoch, setRankingEpoch] = useState(0);
  const [isLoadingFeed, setIsLoadingFeed] = useState(true);
  const [isRefreshingFeed, setIsRefreshingFeed] = useState(false);
  const [feedError, setFeedError] = useState(false);
  const [refreshFailed, setRefreshFailed] = useState(false);

  const [rawEvents, setRawEvents] = useState<EarthPulseEvent[]>([]);
  const [backendClusters, setBackendClusters] = useState<ClusterSummaryDto[]>([]);
  const [selectedEvent, setSelectedEvent] = useState<EarthPulseEvent | null>(null);
  const [selectedStoryCluster, setSelectedStoryCluster] = useState<StoryCluster | null>(null);
  const [selectedClusterAnchor, setSelectedClusterAnchor] = useState<ScreenAnchorPoint | null>(null);
  const [activeCarouselStory, setActiveCarouselStory] = useState<EnrichedCarouselArticle | null>(null);
  const [externalSelectedStoryId, setExternalSelectedStoryId] = useState<string | null>(null);
  const [isLayersOpen, setIsLayersOpen] = useState(false);

  const [layerState, setLayerState] = useState<LayerState>({
    showEvents: false,
    showStoryGlows: true,
    showAirQualityOverlay: true,
    showWindVector: false,
    showCityLabels: true,
  });

  const [cameraCoordinates, setCameraCoordinates] = useState<{
    lat: number;
    lon: number;
    heightKm: number;
  } | null>(null);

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
  const activeWindowMaxAgeRef = useRef(HOME_STORY_MAX_AGE_MS);
  const pollTimerRef = useRef<number | null>(null);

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
              { size: 250, timeRange, sortBy: "ranked" },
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

      // Skip Render spatial checks on automatic background refreshes to keep Vercel-to-Neon lightweight
      if (isBackground) return;

      // Load real spatial hazard events once on mount/retry when backend API is awake
      try {
        const healthy = await checkBackendHealth();
        if (healthy && !controller.signal.aborted) {
          const [eventsRes, clustersRes] = await Promise.all([
            fetchEvents({ size: 80 }, controller.signal),
            fetchIntelligenceClusters({ size: 30 }, controller.signal),
          ]);
          if (!controller.signal.aborted && eventsRes && eventsRes.content.length > 0) {
            setRawEvents(eventsRes.content);
          }
          if (!controller.signal.aborted && clustersRes?.content) {
            setBackendClusters(clustersRes.content);
          }
        }
      } catch {
        // Keep spatial demo layer cleanly on offline/cold-start
      }
    },
    []
  );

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

    const cachedSnapshot = readHomepageFeedSnapshot();
    if (cachedSnapshot) {
      // Paint last-good stories immediately; the initial refresh below still runs
      // in the background and replaces them as soon as live data arrives.
      activeWindowMaxAgeRef.current = cachedSnapshot.maxAgeMs;
      setArticles(cachedSnapshot.articles);
      setCollectionStatus(cachedSnapshot.collectionStatus);
      setLastUpdatedAt(cachedSnapshot.lastUpdatedAt);
    }

    void loadHomepageFeed({ background: false, reason: "initial" });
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
      document.removeEventListener("visibilitychange", handleVisibilityChange);
      window.removeEventListener("focus", handleWindowFocus);
      if (abortRef.current) {
        abortRef.current.abort();
      }
    };
  }, [loadHomepageFeed]);

  // Escape closes floating cluster card or layers popover
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key !== "Escape") return;
      if (selectedStoryCluster) {
        setSelectedStoryCluster(null);
        setSelectedClusterAnchor(null);
      } else if (isLayersOpen) {
        setIsLayersOpen(false);
      }
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [selectedStoryCluster, isLayersOpen]);

  const cameraAltitudeBucket = useMemo(() => {
    const h = cameraCoordinates?.heightKm ?? 18500;
    if (h <= 1000) return 500;
    if (h <= 5000) return 2500;
    return 18500;
  }, [cameraCoordinates?.heightKm]);

  const allStoryClusters = useMemo(
    () =>
      buildStoryClusters({
        articles,
        backendClusters,
        altitudeKm: cameraAltitudeBucket,
      }),
    [articles, backendClusters, cameraAltitudeBucket]
  );

  // Reconcile any open Story Glow card smoothly across background refreshes or altitude transitions
  useEffect(() => {
    setSelectedStoryCluster((prev) => reconcileSelectedStoryCluster(prev, allStoryClusters));
  }, [allStoryClusters]);

  const carouselPool = useMemo(
    () =>
      articles.length > 0
        ? mergeAndReconcileCarouselStories([], articles, {
            maxStories: DEFAULT_MAX_CAROUSEL_STORIES,
          }).stories
        : [],
    [articles]
  );

  const matchedCarouselCluster = useMemo(() => {
    const matched = findMatchingClusterForStory(activeCarouselStory, allStoryClusters);
    // Carousel stories without verified city/region precision may still navigate, but
    // they must not light up a national-centroid glow on the globe.
    return matched && isStoryGlowEligible(matched) ? matched : null;
  }, [activeCarouselStory, allStoryClusters]);

  const highlightedClusterId = matchedCarouselCluster?.id ?? null;

  const visibleStoryClusters = useMemo(() => {
    const base = selectGlowStoryClusters(
      allStoryClusters,
      cameraAltitudeBucket,
      selectedStoryCluster?.id ?? highlightedClusterId ?? null
    );
    if (
      highlightedClusterId &&
      matchedCarouselCluster &&
      !base.some((c) => c.id === highlightedClusterId)
    ) {
      return [...base, matchedCarouselCluster];
    }
    return base;
  }, [
    allStoryClusters,
    cameraAltitudeBucket,
    selectedStoryCluster?.id,
    highlightedClusterId,
    matchedCarouselCluster,
  ]);

  const handleLayerToggle = useCallback((layer: keyof LayerState) => {
    setLayerState((prev) => ({
      ...prev,
      [layer]: !prev[layer],
    }));
  }, []);

  const handleLocateCluster = useCallback((cluster: StoryCluster) => {
    const navType: LocationType =
      cluster.scope === "LOCAL" ? "city" : cluster.scope === "REGIONAL" ? "region" : "country";
    setTargetLocation({
      lat: cluster.latitude,
      lon: cluster.longitude,
      type: navType,
      heightKm:
        cluster.scope === "LOCAL" ? 45 : cluster.scope === "REGIONAL" ? 1000 : 2800,
      forceReFly: true,
      requestId: Date.now(),
    });
  }, []);

  const handleActiveStoryChange = useCallback(
    (story: EnrichedCarouselArticle | null) => {
      setActiveCarouselStory(story);
      if (story && externalSelectedStoryId && story.id !== externalSelectedStoryId) {
        setExternalSelectedStoryId(null);
      }
    },
    [externalSelectedStoryId]
  );

  const handleFocusStoryOnGlobe = useCallback(
    (story: EnrichedCarouselArticle) => {
      const matched = findMatchingClusterForStory(story, allStoryClusters);
      if (matched) {
        setSelectedStoryCluster(matched);
        handleLocateCluster(matched);
        return;
      }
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
    },
    [allStoryClusters, handleLocateCluster]
  );

  const handleGlobeSelectCluster = useCallback(
    (cluster: StoryCluster | null) => {
      if (!cluster) {
        setSelectedClusterAnchor(null);
        setSelectedStoryCluster(null);
        return;
      }
      setSelectedStoryCluster(cluster);
      const matchedId =
        findMatchingStoryIdForCluster(cluster, carouselPool) ??
        findMatchingStoryIdForCluster(cluster, articles);
      if (matchedId) {
        setExternalSelectedStoryId(matchedId);
      }
    },
    [carouselPool, articles]
  );

  const handleViewClusterStories = useCallback(
    (cluster: StoryCluster) => {
      const qs = new URLSearchParams({ panel: "news" });
      if (cluster.countryCode) qs.set("country", cluster.countryCode);
      if (cluster.primaryCategory) qs.set("category", cluster.primaryCategory);
      router.push(`/platform?${qs.toString()}`);
    },
    [router]
  );

  const handleOpenClusterIntelligence = useCallback(
    (clusterId: string) => {
      const qs = new URLSearchParams({ clusterId });
      router.push(`/platform?${qs.toString()}`);
    },
    [router]
  );

  return (
    <div
      data-testid="cinematic-homepage"
      className="relative flex h-[100dvh] w-full flex-col overflow-hidden bg-[#050711] text-[#F4F7FF] md:flex-row"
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

      {/* LEFT RAIL (Desktop ~37% / Compact Top Section on Mobile) */}
      <aside
        aria-label="EARTHPULSE Introduction and Global Pulse"
        data-testid="homepage-left-rail"
        className="relative z-20 flex w-full shrink-0 flex-col justify-between gap-2.5 border-b border-[#26344A]/80 bg-gradient-to-b from-[#050711] via-[#080D18]/95 to-[#050711]/92 px-4 py-3 sm:px-6 sm:py-4 md:h-full md:w-[37%] md:min-w-[380px] md:max-w-[540px] md:border-b-0 md:border-r md:bg-gradient-to-r md:px-8 md:py-7 lg:px-10"
      >
        {/* 1. Clean EARTHPULSE Brand Header */}
        <header className="flex items-center justify-between gap-3">
          <div className="flex items-center gap-2.5 sm:gap-3">
            <div className="ep-gradient-border flex h-9 w-9 sm:h-10 sm:w-10 items-center justify-center rounded-xl bg-[#0D1422] text-[#38BDF8] shadow-glow-violet">
              <Globe className="h-4 w-4 sm:h-5 sm:w-5" />
            </div>
            <div>
              <div className="text-sm sm:text-base font-semibold tracking-[0.22em] text-[#F4F7FF]">
                EARTHPULSE
              </div>
              <div className="hidden sm:block text-[11px] font-medium tracking-wider text-[#A5B2C8]">
                Global Intelligence &amp; Earth Observation
              </div>
            </div>
          </div>

          <Link
            href="/platform?panel=news"
            prefetch
            data-testid="home-quick-news-link"
            className="inline-flex min-h-[36px] items-center gap-1.5 rounded-full border border-[#26344A] bg-[#0D1422] px-3 text-xs font-medium text-[#A5B2C8] hover:border-[#8B5CF6]/60 hover:text-[#F4F7FF] transition-colors"
          >
            <Newspaper className="h-3.5 w-3.5 text-[#38BDF8]" />
            <span>Global Feed</span>
          </Link>
        </header>

        {/* 2. Auto-Rotating Global Pulse Spotlight (Real News) */}
        <div className="my-0 md:my-auto">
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
            externalSelectedStoryId={externalSelectedStoryId}
            onActiveStoryChange={handleActiveStoryChange}
            onFocusStoryOnGlobe={handleFocusStoryOnGlobe}
          />
        </div>

        {/* 3. Primary Launch Live Platform CTA */}
        <div className="space-y-1.5 sm:space-y-2 pt-0.5">
          <Link
            href="/platform"
            prefetch
            data-testid="launch-live-platform-btn"
            className="ep-btn-primary ep-gradient-border-active group flex min-h-[44px] sm:min-h-[48px] w-full items-center justify-center gap-2.5 rounded-xl px-5 text-sm font-semibold tracking-wide transition-all focus:outline-none focus:ring-2 focus:ring-[#38BDF8] motion-reduce:transition-none"
          >
            <span>Launch Live Platform</span>
            <ArrowRight className="h-4 w-4 shrink-0 transition-transform group-hover:translate-x-0.5 motion-reduce:transform-none" />
          </Link>

          <p className="hidden md:block text-center text-[11px] text-[#7C8CA8]">
            Explore full search, weather telemetry, global news &amp; spatial layers
          </p>
        </div>
      </aside>

      {/* RIGHT / LOWER INTERACTIVE EARTH GLOBE (~63% Desktop / >= 55% Mobile Height) */}
      <main
        aria-label="Interactive Global Earth Canvas"
        data-testid="homepage-globe-stage"
        className="relative flex min-h-0 flex-1 w-full overflow-hidden md:min-h-[280px] md:h-full"
      >
        {/* Subtle left atmospheric edge blend */}
        <div
          aria-hidden="true"
          className="pointer-events-none hidden md:block absolute inset-y-0 left-0 z-10 w-20 bg-gradient-to-r from-[#050711]/75 via-[#050711]/30 to-transparent"
        />

        <GlobeContainer
          selectedEvent={selectedEvent}
          onSelectEvent={setSelectedEvent}
          storyClusters={visibleStoryClusters}
          selectedStoryCluster={selectedStoryCluster}
          highlightedClusterId={highlightedClusterId}
          onSelectStoryCluster={handleGlobeSelectCluster}
          onSelectedClusterScreenPosition={setSelectedClusterAnchor}
          showStoryGlows={layerState.showStoryGlows ?? true}
          onCameraUpdate={setCameraCoordinates}
          events={rawEvents}
          showEvents={layerState.showEvents}
          showWindVector={false}
          targetLocation={targetLocation}
          showCityLabels={layerState.showCityLabels ?? true}
          layerState={layerState}
          onLayerToggle={handleLayerToggle}
          isLayersOpen={isLayersOpen}
          onToggleLayers={() => setIsLayersOpen((prev) => !prev)}
          onCloseLayers={() => setIsLayersOpen(false)}
          onResetView={() => {
            setSelectedEvent(null);
            setSelectedStoryCluster(null);
            setSelectedClusterAnchor(null);
          }}
        />

        {selectedStoryCluster && (
          <FloatingStoryCard
            cluster={selectedStoryCluster}
            anchor={selectedClusterAnchor}
            onClose={() => {
              setSelectedStoryCluster(null);
              setSelectedClusterAnchor(null);
            }}
            onLocateOnGlobe={handleLocateCluster}
            onViewStories={handleViewClusterStories}
            onOpenIntelligence={handleOpenClusterIntelligence}
          />
        )}

        {/* Holographic Floating Market Pulse Inside Globe Viewport */}
        <MarketPulseStrip />
      </main>
    </div>
  );
}

"use client";

import React, { useState, useEffect, useMemo, useCallback, useRef, useReducer } from "react";
import dynamic from "next/dynamic";
import { Header } from "@/components/layout/Header";
import { GlobeContainer } from "@/components/globe/GlobeContainer";
import { EventDetailPanel } from "@/components/events/EventDetailPanel";
import { TimeScrubberHUD } from "@/components/timeline/TimeScrubberHUD";
import { EnvironmentalDetailPanel } from "@/components/weather/EnvironmentalDetailPanel";
import type { ExternalNewsFilterRequest } from "@/components/news/NewsDrawer";
import {
  FloatingStoryCard,
  type ScreenAnchorPoint,
} from "@/components/globe/FloatingStoryCard";

import { EarthPulseEvent } from "@/features/events/demoEvents";
import {
  INITIAL_FILTER_STATE,
  EventFilterState,
  LayerState,
  applyEventFilters,
} from "@/features/events/filterTypes";
import {
  LocationType,
  SelectedLocation,
  VIEW_ALTITUDES_KM,
} from "@/features/search/locationTypes";
import {
  ClusterSummaryDto,
  fetchEvents,
  fetchFirstPartyFeed,
  fetchIntelligenceClusters,
  fetchLocationContext,
  LocationContextDto,
  PersonalizedArticleDto,
} from "@/lib/api";
import {
  buildStoryClusters,
  reconcileSelectedStoryCluster,
  selectGlowStoryClusters,
  type StoryCluster,
} from "@/features/news/storyClusters";
import {
  INITIAL_PANEL_STATE,
  panelReducer,
} from "@/features/layout/panelState";
import { sanitizeUserFacingErrorMessage } from "@/features/news/textSanitizer";

// Drawers start closed and are large (NewsDrawer alone is ~1.8k lines). Keeping
// them out of the initial platform route chunk shortens route navigation; the
// chunk is fetched the first time the user opens the drawer instead.
const NewsDrawer = dynamic(
  () => import("@/components/news/NewsDrawer").then((m) => m.NewsDrawer),
  { ssr: false, loading: () => null }
);
const EventIntelligenceDrawer = dynamic(
  () =>
    import("@/components/intelligence/EventIntelligenceDrawer").then(
      (m) => m.EventIntelligenceDrawer
    ),
  { ssr: false, loading: () => null }
);
const EventListDrawer = dynamic(
  () => import("@/components/events/EventListDrawer").then((m) => m.EventListDrawer),
  { ssr: false, loading: () => null }
);

export function LivePlatformWorkspace() {
  const [rawEvents, setRawEvents] = useState<EarthPulseEvent[]>([]);
  const [selectedEvent, setSelectedEvent] = useState<EarthPulseEvent | null>(null);
  const [selectedClusterId, setSelectedClusterId] = useState<string | null>(null);
  const [filterState, setFilterState] = useState<EventFilterState>(INITIAL_FILTER_STATE);

  const [panelState, dispatchPanel] = useReducer(panelReducer, INITIAL_PANEL_STATE);

  const [layerState, setLayerState] = useState<LayerState>({
    showEvents: false,
    showStoryGlows: true,
    showAirQualityOverlay: true,
    showWindVector: true,
    showCityLabels: true,
  });

  const [globeNewsArticles, setGlobeNewsArticles] = useState<PersonalizedArticleDto[]>([]);
  const [backendClusters, setBackendClusters] = useState<ClusterSummaryDto[]>([]);
  const [selectedStoryCluster, setSelectedStoryCluster] = useState<StoryCluster | null>(null);
  const selectedStoryClusterIdRef = useRef<string | null>(null);
  selectedStoryClusterIdRef.current = selectedStoryCluster?.id ?? null;
  const [selectedClusterAnchor, setSelectedClusterAnchor] = useState<ScreenAnchorPoint | null>(null);
  const [newsExternalFilter, setNewsExternalFilter] = useState<ExternalNewsFilterRequest | null>(null);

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

  const [selectedLocation, setSelectedLocation] = useState<SelectedLocation | null>(null);
  const [contextData, setContextData] = useState<LocationContextDto | null>(null);
  const [isContextLoading, setIsContextLoading] = useState<boolean>(false);
  const [contextError, setContextError] = useState<string | null>(null);
  const contextAbortRef = useRef<AbortController | null>(null);
  const abortControllerRef = useRef<AbortController | null>(null);

  const handleLayerToggle = useCallback((layer: keyof LayerState) => {
    setLayerState((prev) => ({
      ...prev,
      [layer]: !prev[layer],
    }));
  }, []);

  const loadEnvironmentalContext = useCallback(
    async (coords: { lat: number; lon: number } | null) => {
      if (contextAbortRef.current) {
        contextAbortRef.current.abort();
      }
      if (!coords) {
        setContextData(null);
        setContextError(null);
        setIsContextLoading(false);
        return;
      }

      const controller = new AbortController();
      contextAbortRef.current = controller;
      setIsContextLoading(true);
      setContextError(null);

      try {
        const res = await fetchLocationContext(coords.lat, coords.lon, controller.signal);
        if (!controller.signal.aborted) {
          if (res) {
            setContextData(res);
          } else {
            setContextError("Atmospheric telemetry service returned an empty response.");
          }
        }
      } catch (err: unknown) {
        if (!controller.signal.aborted) {
          const message =
            err instanceof Error ? err.message : "Failed to load weather and air quality.";
          console.warn(
            `[weather] Location context request failed for ${coords.lat.toFixed(4)},${coords.lon.toFixed(4)}: ${message}`
          );
          setContextError(
            sanitizeUserFacingErrorMessage(message, "Live data temporarily unavailable")
          );
        }
      } finally {
        if (!controller.signal.aborted) {
          setIsContextLoading(false);
        }
      }
    },
    []
  );

  // Honor deep-link intents from homepage transitions (?panel=news, ?clusterId=..., etc.)
  useEffect(() => {
    if (typeof window === "undefined") return;
    const sp = new URLSearchParams(window.location.search);
    const panelParam = sp.get("panel");
    const clusterParam = sp.get("clusterId");
    const countryParam = sp.get("country");
    const categoryParam = sp.get("category");

    if (clusterParam) {
      setSelectedClusterId(clusterParam);
      dispatchPanel({ type: "OPEN_SECONDARY", tool: "EVENT_INTEL" });
    } else if (panelParam === "news") {
      if (countryParam || categoryParam) {
        setNewsExternalFilter({
          country: countryParam || undefined,
          category: categoryParam || undefined,
          nonce: Date.now(),
        });
      }
      dispatchPanel({ type: "OPEN_GLOBAL_NEWS" });
    }
  }, []);

  // Close panels smoothly with Escape key
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key !== "Escape") return;
      if (panelState.secondaryTool !== "NONE") {
        dispatchPanel({ type: "CLOSE_SECONDARY" });
      }
      if (panelState.activePanel === "LOCATION") {
        setSelectedLocation(null);
        loadEnvironmentalContext(null);
      }
      if (panelState.activePanel === "STORY_CLUSTER") {
        setSelectedStoryCluster(null);
        setSelectedClusterAnchor(null);
      }
      if (panelState.activePanel !== "NONE") {
        dispatchPanel({ type: "CLOSE_PRIMARY" });
      } else if (selectedEvent) {
        setSelectedEvent(null);
      } else if (selectedStoryCluster) {
        setSelectedStoryCluster(null);
      }
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [
    panelState.activePanel,
    panelState.secondaryTool,
    selectedEvent,
    selectedStoryCluster,
    loadEnvironmentalContext,
  ]);

  const handleSelectLocation = useCallback(
    (location: SelectedLocation) => {
      setSelectedEvent(null);
      setSelectedLocation(location);
      dispatchPanel({ type: "OPEN_LOCATION" });
      setTargetLocation({
        lat: location.lat,
        lon: location.lon,
        heightKm:
          location.viewAltitudeKm ??
          (location.type === "country" ? VIEW_ALTITUDES_KM.country : VIEW_ALTITUDES_KM.city),
      });
      loadEnvironmentalContext({ lat: location.lat, lon: location.lon });
    },
    [loadEnvironmentalContext]
  );

  const handleSelectCityFromGlobe = useCallback(
    (cityLoc: SelectedLocation) => {
      setSelectedEvent(null);
      setSelectedLocation(cityLoc);
      dispatchPanel({ type: "OPEN_LOCATION" });
      loadEnvironmentalContext({ lat: cityLoc.lat, lon: cityLoc.lon });
    },
    [loadEnvironmentalContext]
  );

  const handleSelectEllipsoidPoint = useCallback(
    (coords: { lat: number; lon: number } | null) => {
      if (!coords) {
        setSelectedLocation(null);
        loadEnvironmentalContext(null);
        if (panelState.activePanel === "LOCATION") {
          dispatchPanel({ type: "CLOSE_PRIMARY" });
        }
        return;
      }

      setSelectedEvent(null);
      setSelectedLocation({
        id: `coord-${coords.lat.toFixed(2)}-${coords.lon.toFixed(2)}`,
        name: `${coords.lat >= 0 ? coords.lat.toFixed(2) + "°N" : Math.abs(coords.lat).toFixed(2) + "°S"}, ${
          coords.lon >= 0 ? coords.lon.toFixed(2) + "°E" : Math.abs(coords.lon).toFixed(2) + "°W"
        }`,
        country: "Geographic Coordinate",
        lat: coords.lat,
        lon: coords.lon,
        type: "point",
        viewAltitudeKm: 250,
        source: "globe_pick",
      });
      dispatchPanel({ type: "OPEN_LOCATION" });
      loadEnvironmentalContext(coords);
    },
    [loadEnvironmentalContext, panelState.activePanel]
  );

  const lastGlobeNewsFetchMsRef = useRef<number>(0);
  const PLATFORM_FEED_PAGE_SIZE = 120;

  const refreshFirstPartyGlobeFeed = useCallback(async (signal?: AbortSignal) => {
    lastGlobeNewsFetchMsRef.current = Date.now();
    try {
      const feedRes = await fetchFirstPartyFeed(
        {
          size: PLATFORM_FEED_PAGE_SIZE,
          timeRange: "30d",
          sortBy: "ranked",
          selection: "geo_balanced",
        },
        signal
      );
      if (!signal?.aborted && feedRes?.items) {
        setGlobeNewsArticles(feedRes.items);
      }
    } catch {
      // Ignore transient abort or connectivity error on background refresh
    }
  }, []);

  const loadData = useCallback(async () => {
    if (abortControllerRef.current) {
      abortControllerRef.current.abort();
    }
    const controller = new AbortController();
    abortControllerRef.current = controller;

    // 1. Load first-party news clusters directly via same-origin Vercel + Neon without awaiting Render
    void refreshFirstPartyGlobeFeed(controller.signal);

    // 2. Load physical hazard events & corroboration clusters in parallel. The
    // health probe is no longer a serial gate: a sleeping backend now fails
    // fast via the bounded request timeouts without delaying the other data.
    try {
      const [eventsRes, clustersRes] = await Promise.all([
        fetchEvents({ size: 100 }, controller.signal),
        fetchIntelligenceClusters({ size: 40 }, controller.signal),
      ]);
      if (!controller.signal.aborted && eventsRes && eventsRes.content.length > 0) {
        setRawEvents(eventsRes.content);
      }
      if (!controller.signal.aborted && clustersRes && clustersRes.content) {
        setBackendClusters(clustersRes.content);
      }
    } catch {
      // Never substitute simulated demo incidents for missing production telemetry.
      // Keep the last verified event set (or an empty globe) instead.
    }
  }, [refreshFirstPartyGlobeFeed]);

  useEffect(() => {
    loadData();

    const maybeRefreshGlobeNews = () => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
      if (Date.now() - lastGlobeNewsFetchMsRef.current < 60_000) return;
      void refreshFirstPartyGlobeFeed();
    };

    const intervalId = window.setInterval(maybeRefreshGlobeNews, 90_000);
    document.addEventListener("visibilitychange", maybeRefreshGlobeNews);
    window.addEventListener("focus", maybeRefreshGlobeNews);

    return () => {
      window.clearInterval(intervalId);
      document.removeEventListener("visibilitychange", maybeRefreshGlobeNews);
      window.removeEventListener("focus", maybeRefreshGlobeNews);
      if (abortControllerRef.current) {
        abortControllerRef.current.abort();
      }
    };
  }, [loadData, refreshFirstPartyGlobeFeed]);

  const filteredEvents = useMemo(() => {
    return applyEventFilters(rawEvents, filterState);
  }, [rawEvents, filterState]);

  const cameraAltitudeBucket = useMemo(() => {
    const h = cameraCoordinates?.heightKm ?? 18500;
    if (h <= 1000) return 500;
    if (h <= 5000) return 2500;
    return 18500;
  }, [cameraCoordinates?.heightKm]);

  const allStoryClusters = useMemo(
    () =>
      buildStoryClusters({
        articles: globeNewsArticles,
        backendClusters,
        altitudeKm: cameraAltitudeBucket,
      }),
    [globeNewsArticles, backendClusters, cameraAltitudeBucket]
  );

  const visibleStoryClusters = useMemo(
    () =>
      selectGlowStoryClusters(
        allStoryClusters,
        cameraAltitudeBucket,
        panelState.activePanel === "STORY_CLUSTER" ? selectedStoryCluster?.id : null
      ),
    [allStoryClusters, cameraAltitudeBucket, selectedStoryCluster?.id, panelState.activePanel]
  );

  // Clear or refresh selected story cluster cleanly when feed filters/clusters update
  useEffect(() => {
    if (!selectedStoryCluster) return;
    const reconciled = reconcileSelectedStoryCluster(selectedStoryCluster, allStoryClusters);
    if (!reconciled) {
      setSelectedStoryCluster(null);
      setSelectedClusterAnchor(null);
      dispatchPanel({ type: "CLOSE_STORY_CLUSTER" });
    } else if (reconciled !== selectedStoryCluster) {
      setSelectedStoryCluster(reconciled);
    }
  }, [allStoryClusters, selectedStoryCluster]);

  // Ensure active StoryCluster state never lingers hidden behind another panel
  useEffect(() => {
    if (panelState.activePanel !== "STORY_CLUSTER" && selectedStoryCluster !== null) {
      setSelectedStoryCluster(null);
      setSelectedClusterAnchor(null);
    }
  }, [panelState.activePanel, selectedStoryCluster]);

  const handleLocateStoryCluster = useCallback((cluster: StoryCluster) => {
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

  const handleSelectStoryCluster = useCallback(
    (cluster: StoryCluster | null) => {
      const prevId = selectedStoryClusterIdRef.current;
      if (!cluster || prevId !== cluster.id) {
        setSelectedClusterAnchor(null);
      }
      setSelectedStoryCluster(cluster);
      if (cluster) {
        setSelectedEvent(null);
        setSelectedLocation(null);
        dispatchPanel({ type: "OPEN_STORY_CLUSTER" });
        if (prevId !== cluster.id) {
          handleLocateStoryCluster(cluster);
        }
      } else {
        dispatchPanel({ type: "CLOSE_STORY_CLUSTER" });
      }
    },
    [handleLocateStoryCluster]
  );

  const handleViewClusterStories = useCallback((cluster: StoryCluster) => {
    setSelectedStoryCluster(null);
    setSelectedClusterAnchor(null);
    setNewsExternalFilter({
      country: cluster.countryCode || undefined,
      category: cluster.primaryCategory || undefined,
      nonce: Date.now(),
    });
    dispatchPanel({ type: "OPEN_GLOBAL_NEWS" });
  }, []);

  const handleNewsFeedSync = useCallback((articles: PersonalizedArticleDto[]) => {
    setGlobeNewsArticles(articles);
  }, []);

  const handleSelectEvent = useCallback((event: EarthPulseEvent | null) => {
    setSelectedEvent(event);
    if (event) {
      setSelectedLocation(null);
      setSelectedStoryCluster(null);
      setSelectedClusterAnchor(null);
      dispatchPanel({ type: "CLOSE_PRIMARY" });
      setTargetLocation({
        lat: event.latitude,
        lon: event.longitude,
        heightKm: event.category === "space" ? 1800 : 950,
      });
    }
  }, []);

  const handleCameraUpdate = useCallback(
    (coords: { lat: number; lon: number; heightKm: number }) => {
      setCameraCoordinates(coords);
    },
    []
  );

  const handleNavigateToCoordinates = useCallback(
    (coords: { lat: number; lon: number; heightKm?: number; eventId?: string }) => {
      if (coords.eventId) {
        const matchingEvent = rawEvents.find((e) => e.id === coords.eventId);
        if (matchingEvent) {
          handleSelectEvent(matchingEvent);
          return;
        }
      }
      setSelectedLocation(null);
      setTargetLocation({
        lat: coords.lat,
        lon: coords.lon,
        heightKm: coords.heightKm ?? 800,
      });
    },
    [rawEvents, handleSelectEvent]
  );

  const handleResetAll = useCallback(() => {
    setSelectedLocation(null);
    setSelectedEvent(null);
    setSelectedClusterId(null);
    setSelectedStoryCluster(null);
    setSelectedClusterAnchor(null);
    loadEnvironmentalContext(null);
    dispatchPanel({ type: "RESET_ALL" });
  }, [loadEnvironmentalContext]);

  const globalNewsRequestedTab =
    panelState.secondaryTool === "ARCHIVE"
      ? "archive"
      : panelState.secondaryTool === "GEO_CATEGORIES"
      ? "geo"
      : "live";

  const showLocationCard = panelState.activePanel === "LOCATION" && selectedLocation !== null;
  // Keep story/News glow dots clear of the selected city while its info card is open.
  // Composes with (does not override) the user's Story Glows layer preference.
  const showStoryDots = (layerState.showStoryGlows ?? true) && !showLocationCard;
  const showGlobalNews = panelState.activePanel === "GLOBAL_NEWS";
  const showStoryClusterCard =
    panelState.activePanel === "STORY_CLUSTER" && selectedStoryCluster !== null;

  return (
    <div
      data-testid="live-platform-workspace"
      className="flex h-[100dvh] w-full flex-col overflow-hidden bg-[#050711] text-[#F4F7FF]"
    >
      {/* Minimal Globe-First Navbar */}
      <Header
        events={filteredEvents}
        onSelectLocation={handleSelectLocation}
        onSelectEvent={handleSelectEvent}
        onToggleNewsDrawer={() => dispatchPanel({ type: "TOGGLE_GLOBAL_NEWS" })}
        isNewsDrawerOpen={showGlobalNews}
        onOpenEventsDrawer={() => dispatchPanel({ type: "OPEN_SECONDARY", tool: "EVENTS" })}
        onOpenIntelligenceDrawer={() =>
          dispatchPanel({ type: "OPEN_SECONDARY", tool: "EVENT_INTEL" })
        }
        onOpenHistoricalArchive={() =>
          dispatchPanel({ type: "OPEN_SECONDARY", tool: "ARCHIVE" })
        }
        onOpenGeoCategories={() =>
          dispatchPanel({ type: "OPEN_SECONDARY", tool: "GEO_CATEGORIES" })
        }
        onResetAll={handleResetAll}
        isMenuOpen={panelState.activePanel === "SECONDARY_MENU"}
        onToggleMenu={() => dispatchPanel({ type: "TOGGLE_SECONDARY_MENU" })}
        onCloseMenu={() => dispatchPanel({ type: "CLOSE_SECONDARY_MENU" })}
        isSearchOpen={panelState.activePanel === "LOCATION_SEARCH"}
        onSearchOpenChange={(open) =>
          dispatchPanel({ type: open ? "OPEN_LOCATION_SEARCH" : "CLOSE_LOCATION_SEARCH" })
        }
      />

      {/* Full-Canvas Globe Viewport */}
      <main
        className="relative min-h-0 flex-1 w-full overflow-hidden"
        role="main"
        aria-label="Earth Exploration Viewport"
      >
        <GlobeContainer
          globeMode="intelligence"
          selectedEvent={selectedEvent}
          onSelectEvent={handleSelectEvent}
          storyClusters={visibleStoryClusters}
          selectedStoryCluster={showStoryClusterCard ? selectedStoryCluster : null}
          onSelectStoryCluster={handleSelectStoryCluster}
          onSelectedClusterScreenPosition={setSelectedClusterAnchor}
          showStoryGlows={showStoryDots}
          onCameraUpdate={handleCameraUpdate}
          events={filteredEvents}
          showEvents={layerState.showEvents}
          showWindVector={layerState.showWindVector ?? true}
          selectedLocationWeather={contextData?.weather || null}
          onSelectLocation={handleSelectEllipsoidPoint}
          targetLocation={targetLocation}
          selectedLocation={selectedLocation}
          onSelectCity={handleSelectCityFromGlobe}
          showCityLabels={layerState.showCityLabels ?? true}
          layerState={layerState}
          onLayerToggle={handleLayerToggle}
          isLayersOpen={panelState.activePanel === "LAYERS"}
          onToggleLayers={() => dispatchPanel({ type: "TOGGLE_LAYERS" })}
          onCloseLayers={() => dispatchPanel({ type: "CLOSE_LAYERS" })}
          onResetView={handleResetAll}
          mobileSheetActive={showLocationCard || showGlobalNews || showStoryClusterCard}
        />

        {/* Subtle Coordinate Telemetry Pill on Desktop */}
        <TimeScrubberHUD cameraCoordinates={cameraCoordinates} />

        {/* Unified Contextual Location Card (Weather | News) */}
        <EnvironmentalDetailPanel
          location={
            showLocationCard && selectedLocation
              ? {
                  lat: selectedLocation.lat,
                  lon: selectedLocation.lon,
                  title: selectedLocation.name,
                  subtitle:
                    selectedLocation.region && selectedLocation.country
                      ? `${selectedLocation.region}, ${selectedLocation.country}`
                      : selectedLocation.country,
                }
              : null
          }
          selectedLocation={showLocationCard ? selectedLocation : null}
          contextData={contextData}
          isLoading={isContextLoading}
          error={contextError}
          activeTab={panelState.locationTab}
          onTabChange={(tab) => dispatchPanel({ type: "SET_LOCATION_TAB", tab })}
          mobileDetent={panelState.mobileSheetDetent}
          onToggleDetent={() => dispatchPanel({ type: "TOGGLE_MOBILE_DETENT" })}
          onClose={() => {
            setSelectedLocation(null);
            loadEnvironmentalContext(null);
            dispatchPanel({ type: "CLOSE_PRIMARY" });
          }}
          onRetry={() =>
            selectedLocation &&
            loadEnvironmentalContext({ lat: selectedLocation.lat, lon: selectedLocation.lon })
          }
          onSelectCoordinates={handleNavigateToCoordinates}
        />

        {/* Interactive Story Glow Floating Intelligence Card (Desktop anchored / Mobile compact sheet) */}
        {showStoryClusterCard && (
          <FloatingStoryCard
            cluster={selectedStoryCluster}
            anchor={selectedClusterAnchor}
            onClose={() => handleSelectStoryCluster(null)}
            onLocateOnGlobe={handleLocateStoryCluster}
            onViewStories={handleViewClusterStories}
            onOpenIntelligence={(clusterId) => {
              setSelectedStoryCluster(null);
              setSelectedClusterAnchor(null);
              setSelectedClusterId(clusterId);
              dispatchPanel({ type: "OPEN_SECONDARY", tool: "EVENT_INTEL" });
            }}
          />
        )}

        {/* Focused Global News Reading Mode */}
        <NewsDrawer
          isOpen={showGlobalNews}
          requestedTab={globalNewsRequestedTab}
          mobileDetent={panelState.mobileSheetDetent}
          onToggleDetent={() => dispatchPanel({ type: "TOGGLE_MOBILE_DETENT" })}
          onClose={() => {
            dispatchPanel({ type: "CLOSE_PRIMARY" });
            dispatchPanel({ type: "CLOSE_SECONDARY" });
          }}
          onSelectCoordinates={handleNavigateToCoordinates}
          activeCoordinates={
            selectedLocation
              ? { lat: selectedLocation.lat, lon: selectedLocation.lon }
              : cameraCoordinates
          }
          onFeedSync={handleNewsFeedSync}
          externalFilterRequest={newsExternalFilter}
          onOpenEventIntelligence={(clusterId) => {
            setSelectedClusterId(clusterId ?? null);
            dispatchPanel({ type: "OPEN_SECONDARY", tool: "EVENT_INTEL" });
          }}
        />

        {/* Secondary Tools Accessible via More Menu */}
        <EventListDrawer
          onSelectEvent={handleSelectEvent}
          selectedEventId={selectedEvent?.id}
          events={filteredEvents}
          isApiConnected={true}
          onRefresh={loadData}
          isRefreshing={false}
          filterState={filterState}
          onFilterChange={setFilterState}
          isOpen={panelState.secondaryTool === "EVENTS"}
          onToggleOpen={() => dispatchPanel({ type: "CLOSE_SECONDARY" })}
        />

        <EventIntelligenceDrawer
          isOpen={panelState.secondaryTool === "EVENT_INTEL"}
          onClose={() => {
            dispatchPanel({ type: "CLOSE_SECONDARY" });
            setSelectedClusterId(null);
          }}
          onSelectCoordinates={handleNavigateToCoordinates}
          initialClusterId={selectedClusterId}
        />

        <EventDetailPanel
          event={selectedEvent}
          onClose={() => setSelectedEvent(null)}
          onFlyTo={handleSelectEvent}
          onInspectEnvironment={handleSelectEllipsoidPoint}
        />
      </main>
    </div>
  );
}

export default LivePlatformWorkspace;

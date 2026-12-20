"use client";

import React, { useState, useEffect, useRef } from "react";
import dynamic from "next/dynamic";
import { EarthPulseEvent } from "@/features/events/demoEvents";
import { WebGLFallback } from "./WebGLFallback";
import { loadCesiumGlobe } from "./cesiumGlobeLoader";
import {
  GLOBE_IDLE_FALLBACK_MS,
  GLOBE_IDLE_TIMEOUT_MS,
  GLOBE_ROOT_MARGIN,
  resolveGlobeDeferral,
} from "./globeLoadPolicy";
import { Compass } from "lucide-react";

import { LocationType, SelectedLocation } from "@/features/search/locationTypes";
import { WeatherDto } from "@/lib/api";
import { LayerState } from "@/features/events/filterTypes";
import type { StoryCluster } from "@/features/news/storyClusters";
import type { ScreenAnchorPoint } from "./FloatingStoryCard";

// Dynamic import of CesiumGlobe ensuring no SSR execution. The chunk is not
// warmed at module evaluation: it is loaded only when the globe stage is near
// the viewport and the browser is idle, so first-party news/market/cricket data
// gets the initial bandwidth and main-thread budget.
const CesiumGlobe = dynamic(() => loadCesiumGlobe().then((m) => m.default), {
  ssr: false,
  loading: () => <GlobeLoadingPlaceholder />,
});

type IdleDeadline = { didTimeout: boolean; timeRemaining: () => number };
type RequestIdleCallback = (
  callback: (deadline: IdleDeadline) => void,
  options?: { timeout: number }
) => number;

function scheduleIdle(callback: () => void): () => void {
  const win = window as unknown as {
    requestIdleCallback?: RequestIdleCallback;
    cancelIdleCallback?: (id: number) => void;
  };
  if (typeof win.requestIdleCallback === "function") {
    const idleId = win.requestIdleCallback(
      () => callback(),
      { timeout: GLOBE_IDLE_TIMEOUT_MS }
    );
    return () => win.cancelIdleCallback?.(idleId);
  }
  const timeoutId = window.setTimeout(callback, GLOBE_IDLE_FALLBACK_MS);
  return () => window.clearTimeout(timeoutId);
}

function GlobeLoadingPlaceholder({
  manualLoad = false,
  onManualLoad,
}: {
  manualLoad?: boolean;
  onManualLoad?: () => void;
} = {}) {
  return (
    <div className="relative flex h-full w-full flex-col items-center justify-center bg-[#050711] overflow-hidden">
      {/* Ambient planetary pulse rings — lighter paint on low-end mobile and
          disabled entirely for visitors who prefer reduced motion. */}
      <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
        <div className="h-64 w-64 rounded-full bg-[#38BDF8]/8 blur-2xl animate-pulse motion-reduce:animate-none" />
        <div className="h-72 w-72 rounded-full border border-[#8B5CF6]/20 animate-spin duration-[25000ms] motion-reduce:hidden" />
      </div>

      <div className="relative z-10 flex flex-col items-center text-center px-4">
        <div className="ep-gradient-border mb-4 flex h-12 w-12 items-center justify-center rounded-2xl bg-[#0D1422] text-[#38BDF8] shadow-glow-violet">
          <Compass className="h-6 w-6 animate-pulse motion-reduce:animate-none" />
        </div>
        <h3 className="text-base font-semibold tracking-wide text-[#F4F7FF]">
          {manualLoad ? "Interactive globe paused for data saver" : "Initializing Earth Observation"}
        </h3>
        <p className="mt-1 text-xs text-[#A5B2C8]">
          {manualLoad
            ? "Tap below to load the 3D globe and satellite imagery."
            : "Loading global satellite imagery and active events..."}
        </p>
        {manualLoad && onManualLoad && (
          <button
            type="button"
            onClick={onManualLoad}
            data-testid="globe-manual-load-btn"
            className="mt-3 inline-flex min-h-[44px] items-center justify-center rounded-xl border border-[#38BDF8]/40 bg-[#0D1422] px-4 text-sm font-semibold text-[#F4F7FF] transition-colors hover:border-[#38BDF8] hover:bg-[#121B2C] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]"
          >
            Load interactive globe
          </button>
        )}
      </div>
    </div>
  );
}

// Check if browser environment supports WebGL
export function isWebGLAvailable(): boolean {
  if (typeof window === "undefined") return false;
  try {
    const canvas = document.createElement("canvas");
    return !!(
      window.WebGLRenderingContext &&
      (canvas.getContext("webgl") || canvas.getContext("experimental-webgl") || canvas.getContext("webgl2"))
    );
  } catch {
    return false;
  }
}

interface GlobeContainerProps {
  selectedEvent: EarthPulseEvent | null;
  onSelectEvent: (event: EarthPulseEvent | null) => void;
  storyClusters?: StoryCluster[];
  selectedStoryCluster?: StoryCluster | null;
  highlightedClusterId?: string | null;
  onSelectStoryCluster?: (cluster: StoryCluster | null) => void;
  onSelectedClusterScreenPosition?: (pos: ScreenAnchorPoint | null) => void;
  showStoryGlows?: boolean;
  onCameraUpdate?: (coords: { lat: number; lon: number; heightKm: number }) => void;
  events?: EarthPulseEvent[];
  showEvents?: boolean;
  showWindVector?: boolean;
  selectedLocationWeather?: WeatherDto | null;
  onSelectLocation?: (coords: { lat: number; lon: number } | null) => void;
  targetLocation?: {
    lat: number;
    lon: number;
    heightKm?: number;
    type?: LocationType;
    forceReFly?: boolean;
    requestId?: number;
  } | null;
  selectedLocation?: SelectedLocation | null;
  onSelectCity?: (location: SelectedLocation) => void;
  showCityLabels?: boolean;
  layerState?: LayerState;
  onLayerToggle?: (layer: keyof LayerState) => void;
  isLayersOpen?: boolean;
  onToggleLayers?: () => void;
  onCloseLayers?: () => void;
  onResetView?: () => void;
  mobileSheetActive?: boolean;
  hideMobileControls?: boolean;
  globeMode?: "explore" | "intelligence";
}

export function GlobeContainer({
  selectedEvent,
  onSelectEvent,
  storyClusters,
  selectedStoryCluster,
  highlightedClusterId = null,
  onSelectStoryCluster,
  onSelectedClusterScreenPosition,
  showStoryGlows = true,
  onCameraUpdate,
  events,
  showEvents,
  showWindVector,
  selectedLocationWeather,
  onSelectLocation,
  targetLocation,
  selectedLocation,
  onSelectCity,
  showCityLabels = true,
  layerState,
  onLayerToggle,
  isLayersOpen = false,
  onToggleLayers,
  onCloseLayers,
  onResetView,
  mobileSheetActive = false,
  hideMobileControls = false,
  globeMode = "intelligence",
}: GlobeContainerProps) {
  const [hasWebGL, setHasWebGL] = useState<boolean | null>(null);
  const [shouldMountGlobe, setShouldMountGlobe] = useState(false);
  const [requiresManualGlobeLoad, setRequiresManualGlobeLoad] = useState(false);
  const stageRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    setHasWebGL(isWebGLAvailable());
  }, []);

  // Defer the heavy Cesium chunk until the stage approaches the viewport and
  // the browser is idle. Mobile/slow-network visitors get an extra minimum
  // grace period so critical news/cricket/market requests finish before a
  // ~1 MB download and parse compete for bandwidth and main-thread time.
  useEffect(() => {
    if (hasWebGL !== true) return;
    let cancelled = false;
    let cancelIdle: (() => void) | null = null;
    let deferTimer: number | null = null;
    let observer: IntersectionObserver | null = null;
    const deferral = resolveGlobeDeferral();
    if (deferral.requiresManualLoad) {
      setRequiresManualGlobeLoad(true);
      return;
    }

    const scheduleMount = () => {
      if (cancelled) return;
      const startIdleWait = () => {
        if (cancelled) return;
        cancelIdle = scheduleIdle(() => {
          if (!cancelled) setShouldMountGlobe(true);
        });
      };
      if (deferral.delayMs > 0) {
        deferTimer = window.setTimeout(startIdleWait, deferral.delayMs);
      } else {
        startIdleWait();
      }
    };

    const element = stageRef.current;
    if (element && typeof IntersectionObserver !== "undefined") {
      observer = new IntersectionObserver(
        (entries) => {
          if (entries.some((entry) => entry.isIntersecting)) {
            observer?.disconnect();
            observer = null;
            scheduleMount();
          }
        },
        { rootMargin: GLOBE_ROOT_MARGIN }
      );
      observer.observe(element);
    } else {
      scheduleMount();
    }

    return () => {
      cancelled = true;
      observer?.disconnect();
      cancelIdle?.();
      if (deferTimer !== null) window.clearTimeout(deferTimer);
    };
  }, [hasWebGL]);

  return (
    <div ref={stageRef} className="relative h-full w-full">
      {hasWebGL === null ? (
        <GlobeLoadingPlaceholder />
      ) : !hasWebGL ? (
        <WebGLFallback
          onSelectEvent={onSelectEvent}
          selectedEventId={selectedEvent?.id}
          events={events}
        />
      ) : requiresManualGlobeLoad && !shouldMountGlobe ? (
        <GlobeLoadingPlaceholder
          manualLoad
          onManualLoad={() => {
            setRequiresManualGlobeLoad(false);
            setShouldMountGlobe(true);
          }}
        />
      ) : shouldMountGlobe ? (
        <CesiumGlobe
          selectedEvent={selectedEvent}
          onSelectEvent={onSelectEvent}
          storyClusters={storyClusters}
          selectedStoryCluster={selectedStoryCluster}
          highlightedClusterId={highlightedClusterId}
          onSelectStoryCluster={onSelectStoryCluster}
          onSelectedClusterScreenPosition={onSelectedClusterScreenPosition}
          showStoryGlows={showStoryGlows}
          onCameraUpdate={onCameraUpdate}
          events={events}
          showEvents={showEvents}
          showWindVector={showWindVector}
          selectedLocationWeather={selectedLocationWeather}
          onSelectLocation={onSelectLocation}
          targetLocation={targetLocation}
          selectedLocation={selectedLocation}
          onSelectCity={onSelectCity}
          showCityLabels={showCityLabels}
          layerState={layerState}
          onLayerToggle={onLayerToggle}
          isLayersOpen={isLayersOpen}
          onToggleLayers={onToggleLayers}
          onCloseLayers={onCloseLayers}
          onResetView={onResetView}
          mobileSheetActive={mobileSheetActive}
          hideMobileControls={hideMobileControls}
          globeMode={globeMode}
        />
      ) : (
        <GlobeLoadingPlaceholder />
      )}
    </div>
  );
}
export default GlobeContainer;

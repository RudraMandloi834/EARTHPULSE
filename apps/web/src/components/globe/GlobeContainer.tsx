"use client";

import React, { useState, useEffect } from "react";
import dynamic from "next/dynamic";
import { EarthPulseEvent } from "@/features/events/demoEvents";
import { WebGLFallback } from "./WebGLFallback";
import { loadCesiumGlobe, preloadCesiumGlobe } from "./cesiumGlobeLoader";
import { Compass, Sparkles } from "lucide-react";
import { Badge } from "@/components/ui/Badge";

import { LocationType, SelectedLocation } from "@/features/search/locationTypes";
import { WeatherDto } from "@/lib/api";
import { LayerState } from "@/features/events/filterTypes";
import type { StoryCluster } from "@/features/news/storyClusters";
import type { ScreenAnchorPoint } from "./FloatingStoryCard";

// Dynamic import of CesiumGlobe ensuring no SSR execution. The loader promise is
// shared, and the chunk is warmed as soon as this module evaluates in the browser.
const CesiumGlobe = dynamic(() => loadCesiumGlobe().then((m) => m.default), {
  ssr: false,
  loading: () => <GlobeLoadingPlaceholder />,
});
preloadCesiumGlobe();

function GlobeLoadingPlaceholder() {
  return (
    <div className="relative flex h-full w-full flex-col items-center justify-center bg-[#050711] overflow-hidden">
      {/* Ambient planetary pulse rings */}
      <div className="pointer-events-none absolute inset-0 flex items-center justify-center">
        <div className="h-64 w-64 rounded-full bg-[#38BDF8]/8 blur-3xl animate-pulse" />
        <div className="h-72 w-72 rounded-full border border-[#8B5CF6]/20 animate-spin duration-[25000ms]" />
      </div>

      <div className="relative z-10 flex flex-col items-center text-center">
        <div className="ep-gradient-border mb-4 flex h-12 w-12 items-center justify-center rounded-2xl bg-[#0D1422] text-[#38BDF8] shadow-glow-violet">
          <Compass className="h-6 w-6 animate-pulse" />
        </div>
        <h3 className="text-base font-semibold tracking-wide text-[#F4F7FF]">
          Initializing Earth Observation
        </h3>
        <p className="mt-1 text-xs text-[#A5B2C8]">
          Loading global satellite imagery and active events...
        </p>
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

  useEffect(() => {
    setHasWebGL(isWebGLAvailable());
  }, []);

  // Mounting state
  if (hasWebGL === null) {
    return <GlobeLoadingPlaceholder />;
  }

  // Graceful fallback if WebGL is unavailable
  if (!hasWebGL) {
    return (
      <WebGLFallback
        onSelectEvent={onSelectEvent}
        selectedEventId={selectedEvent?.id}
        events={events}
      />
    );
  }

  // Render 3D Cesium Globe
  return (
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
  );
}
export default GlobeContainer;

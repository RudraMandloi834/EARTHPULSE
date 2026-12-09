"use client";

import React, { useEffect, useRef } from "react";
import { Plus, Minus, RotateCcw, Layers } from "lucide-react";
import { LayerState } from "@/features/events/filterTypes";
import { GlobeLayerControls } from "./GlobeLayerControls";

interface GlobeControlsProps {
  onZoomIn: () => void;
  onZoomOut: () => void;
  onResetCamera: () => void;
  isRotating: boolean;
  onToggleRotation: () => void;
  lightingEnabled: boolean;
  onToggleLighting: () => void;
  atmosphereEnabled: boolean;
  onToggleAtmosphere: () => void;
  layerState?: LayerState;
  onLayerToggle?: (layer: keyof LayerState) => void;
  isLayersOpen?: boolean;
  onToggleLayers?: () => void;
  onCloseLayers?: () => void;
  mobileSheetActive?: boolean;
  hideMobileControls?: boolean;
  globeMode?: "explore" | "intelligence";
}

export function GlobeControls({
  onZoomIn,
  onZoomOut,
  onResetCamera,
  isRotating,
  onToggleRotation,
  lightingEnabled,
  onToggleLighting,
  atmosphereEnabled,
  onToggleAtmosphere,
  layerState,
  onLayerToggle,
  isLayersOpen = false,
  onToggleLayers,
  onCloseLayers,
  mobileSheetActive = false,
  hideMobileControls = false,
  globeMode = "intelligence",
}: GlobeControlsProps) {
  const containerRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!isLayersOpen || !onCloseLayers) return;

    const handlePointerDown = (e: PointerEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        onCloseLayers();
      }
    };

    window.addEventListener("pointerdown", handlePointerDown, true);
    return () => {
      window.removeEventListener("pointerdown", handlePointerDown, true);
    };
  }, [isLayersOpen, onCloseLayers]);

  return (
    <div
      ref={containerRef}
      data-testid="globe-controls-container"
      data-mobile-hidden={hideMobileControls ? "true" : "false"}
      className={`pointer-events-none absolute right-3 bottom-3 z-30 ${
        hideMobileControls ? "hidden md:flex" : "flex"
      } gap-2.5 md:bottom-6 md:right-6 md:gap-3 ${
        isLayersOpen ? "z-[35]" : "z-30"
      } ${
        mobileSheetActive ? "top-3 items-start md:top-auto md:items-end" : "items-end md:items-end"
      }`}
    >
      {/* Floating Layers Popover */}
      {isLayersOpen && layerState && onLayerToggle && (
        <div className="pointer-events-auto">
          <GlobeLayerControls
            layerState={layerState}
            onLayerToggle={onLayerToggle}
            globeMode={globeMode}
            isRotating={isRotating}
            onToggleRotation={onToggleRotation}
            lightingEnabled={lightingEnabled}
            onToggleLighting={onToggleLighting}
            atmosphereEnabled={atmosphereEnabled}
            onToggleAtmosphere={onToggleAtmosphere}
          />
        </div>
      )}

      {/* Minimal 4-Button Globe Toolbar */}
      <div
        className="pointer-events-auto flex flex-col items-center gap-1 rounded-2xl border border-[#26344A] bg-[#0D1422]/90 p-1.5 backdrop-blur-xl shadow-2xl"
        role="toolbar"
        aria-label="Globe navigation controls"
        data-testid="globe-controls-toolbar"
      >
        <button
          type="button"
          onClick={onZoomIn}
          title="Zoom In"
          aria-label="Zoom In"
          data-testid="globe-zoom-in-btn"
          className="flex min-h-[44px] min-w-[44px] md:min-h-[38px] md:min-w-[38px] items-center justify-center rounded-xl text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
        >
          <Plus className="h-4 w-4" />
        </button>

        <button
          type="button"
          onClick={onZoomOut}
          title="Zoom Out"
          aria-label="Zoom Out"
          data-testid="globe-zoom-out-btn"
          className="flex min-h-[44px] min-w-[44px] md:min-h-[38px] md:min-w-[38px] items-center justify-center rounded-xl text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
        >
          <Minus className="h-4 w-4" />
        </button>

        <div className="h-px w-6 bg-[#1B2638]" />

        <button
          type="button"
          onClick={onResetCamera}
          title="Reset View"
          aria-label="Reset View"
          data-testid="globe-reset-view-btn"
          className="flex min-h-[44px] min-w-[44px] md:min-h-[38px] md:min-w-[38px] items-center justify-center rounded-xl text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
        >
          <RotateCcw className="h-4 w-4" />
        </button>

        {onToggleLayers && (
          <button
            type="button"
            onClick={onToggleLayers}
            title="Layers"
            aria-label="Layers"
            aria-expanded={isLayersOpen}
            data-testid="globe-layers-btn"
            className={`flex min-h-[44px] min-w-[44px] md:min-h-[38px] md:min-w-[38px] items-center justify-center rounded-xl transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8] ${
              isLayersOpen
                ? "ep-gradient-border-active bg-[#121B2C] text-[#38BDF8]"
                : "text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#38BDF8]"
            }`}
          >
            <Layers className="h-4 w-4" />
          </button>
        )}
      </div>
    </div>
  );
}

"use client";

import React from "react";
import { Globe, Layers, Sparkles, Wind, Sun, Moon, RotateCw } from "lucide-react";
import { LayerState } from "@/features/events/filterTypes";

interface GlobeLayerPopoverProps {
  layerState: LayerState;
  onLayerToggle: (layer: keyof LayerState) => void;
  globeMode?: "explore" | "intelligence";
  isRotating?: boolean;
  onToggleRotation?: () => void;
  lightingEnabled?: boolean;
  onToggleLighting?: () => void;
  atmosphereEnabled?: boolean;
  onToggleAtmosphere?: () => void;
}

export function GlobeLayerControls({
  layerState,
  onLayerToggle,
  globeMode = "intelligence",
  isRotating,
  onToggleRotation,
  lightingEnabled,
  onToggleLighting,
  atmosphereEnabled,
  onToggleAtmosphere,
}: GlobeLayerPopoverProps) {
  const showCityLabels = layerState.showCityLabels ?? true;
  const showWindVector = layerState.showWindVector ?? true;
  const showStoryGlows = layerState.showStoryGlows ?? true;

  const primaryToggles: {
    key: keyof LayerState;
    label: string;
    active: boolean;
    icon: React.ReactNode;
  }[] = [
    ...(globeMode === "intelligence"
      ? [
          {
            key: "showStoryGlows" as const,
            label: "Story Glows",
            active: showStoryGlows,
            icon: <Sparkles className="h-4 w-4 text-[#38BDF8]" />,
          },
        ]
      : []),
    {
      key: "showCityLabels",
      label: "City Labels",
      active: showCityLabels,
      icon: <Globe className="h-4 w-4 text-[#8B5CF6]" />,
    },
    {
      key: "showWindVector",
      label: "Wind Vectors",
      active: showWindVector,
      icon: <Wind className="h-4 w-4 text-[#38BDF8]" />,
    },
  ];

  return (
    <div
      className="ep-gradient-border w-60 rounded-2xl border border-[#26344A] bg-[#0D1422]/96 p-3 shadow-2xl backdrop-blur-xl transition-all duration-200 ease-out motion-reduce:transition-none"
      role="dialog"
      aria-label="Globe Layers"
      data-testid="globe-layers-popover"
    >
      <div className="mb-2 flex items-center gap-2 border-b border-[#1B2638] pb-2 text-xs font-semibold uppercase tracking-wider text-[#A5B2C8]">
        <Layers className="h-3.5 w-3.5 text-[#38BDF8]" />
        <span>Map Layers</span>
      </div>

      <div className="space-y-1">
        {primaryToggles.map((item) => (
          <button
            key={item.key}
            type="button"
            onClick={() => onLayerToggle(item.key)}
            aria-pressed={item.active}
            className="flex min-h-[44px] md:min-h-[36px] w-full items-center justify-between rounded-xl px-2.5 py-1.5 text-sm text-[#F4F7FF] hover:bg-[#121B2C] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
          >
            <span className="flex items-center gap-2.5">
              {item.icon}
              <span>{item.label}</span>
            </span>
            <span
              className={`h-2.5 w-2.5 rounded-full transition-colors ${
                item.active
                  ? "bg-gradient-to-tr from-[#38BDF8] to-[#8B5CF6] shadow-[0_0_8px_rgba(56,189,248,0.65)]"
                  : "bg-[#26344A]"
              }`}
            />
          </button>
        ))}

        {onToggleAtmosphere && (
          <button
            type="button"
            onClick={onToggleAtmosphere}
            aria-pressed={Boolean(atmosphereEnabled)}
            className="flex min-h-[44px] md:min-h-[36px] w-full items-center justify-between rounded-xl px-2.5 py-1.5 text-sm text-[#F4F7FF] hover:bg-[#121B2C] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
          >
            <span className="flex items-center gap-2.5">
              <Sparkles className="h-4 w-4 text-[#8B5CF6]" />
              <span>Atmosphere</span>
            </span>
            <span
              className={`h-2.5 w-2.5 rounded-full transition-colors ${
                atmosphereEnabled
                  ? "bg-gradient-to-tr from-[#38BDF8] to-[#8B5CF6] shadow-[0_0_8px_rgba(56,189,248,0.65)]"
                  : "bg-[#26344A]"
              }`}
            />
          </button>
        )}
      </div>

      {(onToggleRotation || onToggleLighting) && (
        <div className="mt-2 space-y-1 border-t border-[#1B2638] pt-2">
          {onToggleRotation && (
            <button
              type="button"
              onClick={onToggleRotation}
              aria-pressed={Boolean(isRotating)}
              className="flex min-h-[44px] md:min-h-[36px] w-full items-center justify-between rounded-xl px-2.5 py-1.5 text-sm text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#F4F7FF] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <span className="flex items-center gap-2.5">
                <RotateCw className="h-4 w-4 text-[#A5B2C8]" />
                <span>Auto Rotate</span>
              </span>
              <span className="text-xs font-medium text-[#38BDF8]">
                {isRotating ? "On" : "Off"}
              </span>
            </button>
          )}
          {onToggleLighting && (
            <button
              type="button"
              onClick={onToggleLighting}
              aria-pressed={Boolean(lightingEnabled)}
              className="flex min-h-[44px] md:min-h-[36px] w-full items-center justify-between rounded-xl px-2.5 py-1.5 text-sm text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#F4F7FF] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <span className="flex items-center gap-2.5">
                {lightingEnabled ? (
                  <Sun className="h-4 w-4 text-[#FBBF24]" />
                ) : (
                  <Moon className="h-4 w-4 text-[#A5B2C8]" />
                )}
                <span>Day / Night</span>
              </span>
              <span className="text-xs font-medium text-[#38BDF8]">
                {lightingEnabled ? "Live" : "Off"}
              </span>
            </button>
          )}
        </div>
      )}
    </div>
  );
}

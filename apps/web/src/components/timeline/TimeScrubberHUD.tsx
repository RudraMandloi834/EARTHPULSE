"use client";

import React from "react";
import { Globe } from "lucide-react";

interface TimeScrubberHUDProps {
  cameraCoordinates?: { lat: number; lon: number; heightKm: number } | null;
}

/**
 * Unobtrusive Coordinate Telemetry Pill
 *
 * Displayed discreetly in the bottom-left corner on larger viewports when
 * exploring the globe, keeping mobile viewports 100% unobstructed.
 */
export function TimeScrubberHUD({ cameraCoordinates }: TimeScrubberHUDProps) {
  if (!cameraCoordinates) return null;

  return (
    <div
      className="pointer-events-none hidden lg:flex items-center gap-2 rounded-full border border-[#26344A] bg-[#080D18]/88 px-3 py-1.5 text-xs font-mono text-[#A5B2C8] backdrop-blur-md shadow-lg absolute bottom-6 left-6 z-20"
      role="status"
      aria-label="Camera coordinates"
    >
      <Globe className="h-3.5 w-3.5 text-[#38BDF8]" />
      <span>
        {cameraCoordinates.lat >= 0
          ? `${cameraCoordinates.lat.toFixed(1)}°N`
          : `${Math.abs(cameraCoordinates.lat).toFixed(1)}°S`}
        ,{" "}
        {cameraCoordinates.lon >= 0
          ? `${cameraCoordinates.lon.toFixed(1)}°E`
          : `${Math.abs(cameraCoordinates.lon).toFixed(1)}°W`}
      </span>
    </div>
  );
}

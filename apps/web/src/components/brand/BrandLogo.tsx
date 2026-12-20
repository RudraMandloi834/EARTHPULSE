import React from "react";
import { cn } from "@/lib/utils";

export interface BrandLogoProps {
  /** Unique suffix for SVG gradient ids when multiple marks share a document. */
  idSuffix?: string;
  className?: string;
  markClassName?: string;
  wordmarkClassName?: string;
  showWordmark?: boolean;
  showTagline?: boolean;
  tagline?: string;
}

/**
 * EARTHPULSE signature mark: an observing horizon crossed by a sharp global
 * pulse and connected signal node. Deliberately geometric (no generic globe
 * rings) and built from a rounded tile silhouette that stays legible from
 * favicon scale to desktop navigation.
 *
 * Pure presentational component with no hooks or client state so it can be
 * rendered from both server and client components.
 */
export function BrandLogo({
  idSuffix = "primary",
  className,
  markClassName,
  wordmarkClassName,
  showWordmark = true,
  showTagline = false,
  tagline = "Global Intelligence & Earth Observation",
}: BrandLogoProps) {
  const horizonId = `ep-brand-horizon-${idSuffix}`;
  const pulseId = `ep-brand-pulse-${idSuffix}`;

  return (
    <span className={cn("inline-flex min-w-0 items-center gap-2.5", className)}>
      <span
        aria-hidden="true"
        data-testid="brand-mark"
        className={cn(
          "relative inline-flex shrink-0 items-center justify-center overflow-hidden rounded-[30%] border border-[#38BDF8]/30",
          "bg-[linear-gradient(145deg,#0E1D31_0%,#081321_54%,#040A13_100%)]",
          "shadow-[0_10px_28px_-14px_rgba(56,189,248,0.65),inset_0_1px_0_rgba(255,255,255,0.1)]",
          markClassName ?? "h-9 w-9 sm:h-10 sm:w-10"
        )}
      >
        <span
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 bg-[radial-gradient(circle_at_28%_16%,rgba(125,211,252,0.28),transparent_52%)]"
        />
        <svg
          viewBox="0 0 40 40"
          fill="none"
          focusable="false"
          aria-hidden="true"
          className="relative h-[80%] w-[80%]"
        >
          <defs>
            <linearGradient id={horizonId} x1="5" y1="34" x2="35" y2="21" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stopColor="#38BDF8" />
              <stop offset="100%" stopColor="#3B82F6" />
            </linearGradient>
            <linearGradient id={pulseId} x1="4" y1="16" x2="36" y2="16" gradientUnits="userSpaceOnUse">
              <stop offset="0%" stopColor="#BAE6FD" />
              <stop offset="55%" stopColor="#7DD3FC" />
              <stop offset="100%" stopColor="#38BDF8" />
            </linearGradient>
          </defs>
          <path
            d="M5 33.5C5.4 26.7 11.6 21.4 20 21.4C28.4 21.4 34.6 26.7 35 33.5H29.2C28.8 29.4 24.9 26.6 20 26.6C15.1 26.6 11.2 29.4 10.8 33.5H5Z"
            fill={`url(#${horizonId})`}
          />
          <path
            d="M4.5 16.5H10.1L13.4 8.2L18.6 22.1L22.3 12.8L25.2 16.5H35.6"
            stroke={`url(#${pulseId})`}
            strokeWidth="2.7"
            strokeLinecap="round"
            strokeLinejoin="round"
          />
          <circle cx="35.6" cy="16.5" r="2.25" fill="#BAE6FD" />
          <circle cx="35.6" cy="16.5" r="0.95" fill="#0B1B2E" />
          <circle cx="4.6" cy="16.5" r="1.35" fill="#38BDF8" />
        </svg>
      </span>

      {showWordmark ? (
        <span className={cn("inline-flex min-w-0 flex-col", wordmarkClassName)}>
          <span className="whitespace-nowrap text-[14px] font-semibold leading-none tracking-[0.18em] text-[#F4F7FF] sm:text-[15px]">
            EARTH
            <span className="bg-gradient-to-r from-[#BAE6FD] via-[#7DD3FC] to-[#38BDF8] bg-clip-text text-transparent">
              PULSE
            </span>
          </span>
          {showTagline ? (
            <span className="mt-1.5 hidden max-w-full truncate whitespace-nowrap text-[9px] font-medium uppercase leading-none tracking-[0.16em] text-[#7C8CA8] sm:block">
              {tagline}
            </span>
          ) : null}
        </span>
      ) : null}
    </span>
  );
}

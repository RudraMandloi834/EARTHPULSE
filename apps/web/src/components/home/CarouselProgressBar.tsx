"use client";

import React from "react";
import { cn } from "@/lib/utils";

export interface CarouselProgressBarProps {
  /** Duration of one full rotation window (drives the CSS animation). */
  durationMs: number;
  /** The fill only animates while the carousel can actually rotate. */
  running: boolean;
  /** Freezes the fill in place without restarting it. */
  paused: boolean;
  /** Change this value to restart the fill from 0%. */
  restartKey: string | number;
  /** Fired when the fill reaches 100% (used as the rotation trigger). */
  onComplete?: () => void;
  trackTestId?: string;
  barTestId?: string;
  className?: string;
}

/**
 * Shared carousel progress bar.
 *
 * Extracted verbatim from the Top Stories spotlight progress indicator so the
 * Sports Spotlight reuses the *exact* same implementation instead of a
 * look-alike miniature line:
 *
 * - Track: `h-1 w-full overflow-hidden rounded-full bg-[#1B2638]`
 * - Fill:  `h-full w-full rounded-full bg-gradient-to-r from-[#38BDF8] via-[#8B5CF6] to-[#F472D0]`
 * - Motion: the shared `ep-pulse-progress` keyframes (scaleX 0 -> 1, left
 *   anchored) driven by `ep-pulse-bar-animate` with the duration supplied
 *   through the `--pulse-duration` custom property.
 * - Pause: `ep-pulse-bar-paused` freezes the fill in place
 *   (`animation-play-state: paused`) and resumes from the same offset.
 *
 * The fill is a pure CSS animation: it never triggers a React state update,
 * so the progress never re-renders the carousel.
 */
export function CarouselProgressBar({
  durationMs,
  running,
  paused,
  restartKey,
  onComplete,
  trackTestId = "pulse-progress-track",
  barTestId = "pulse-progress-bar",
  className,
}: CarouselProgressBarProps) {
  const handleAnimationEnd = (event: React.AnimationEvent<HTMLDivElement>) => {
    if (!running || paused) return;
    // Ignore animations bubbling up from descendants.
    if (event.target !== event.currentTarget) return;
    onComplete?.();
  };

  return (
    <div
      data-testid={trackTestId}
      className={cn("h-1 w-full overflow-hidden rounded-full bg-[#1B2638]", className)}
    >
      <div
        key={restartKey}
        data-testid={barTestId}
        style={{ "--pulse-duration": `${durationMs}ms` } as React.CSSProperties}
        onAnimationEnd={handleAnimationEnd}
        className={cn(
          "h-full w-full rounded-full bg-gradient-to-r from-[#38BDF8] via-[#8B5CF6] to-[#F472D0]",
          running ? "ep-pulse-bar-animate" : "",
          paused ? "ep-pulse-bar-paused" : ""
        )}
      />
    </div>
  );
}

export default CarouselProgressBar;

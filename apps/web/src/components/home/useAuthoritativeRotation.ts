"use client";

import { useEffect, useRef } from "react";
import { computeRemainingRotationMs } from "@/features/sports/sportsSpotlightTiming";

function nowMs(): number {
  return typeof performance !== "undefined" && typeof performance.now === "function"
    ? performance.now()
    : Date.now();
}

/**
 * Single deadline-based autoplay clock for the Sports Spotlight.
 *
 * - One timer exists at a time; every dependency change clears the previous
 *   handle before scheduling the next one.
 * - Pausing stores the remaining elapsed-time budget and clears the timer.
 *   Resuming schedules only that remainder, so the slide never jumps or
 *   advances immediately after returning from a hidden tab.
 * - Changing `restartKey` (slide change, manual next/prev) resets the full
 *   duration exactly once.
 * - The CSS progress bar is purely visual; this timer is the only automatic
 *   rotation trigger, so an `animationend` browser quirk cannot freeze,
 *   duplicate or skip a transition.
 */
export function useAuthoritativeRotation({
  restartKey,
  durationMs,
  running,
  paused,
  onComplete,
}: {
  restartKey: string | number;
  durationMs: number;
  running: boolean;
  paused: boolean;
  onComplete: () => void;
}): void {
  const onCompleteRef = useRef(onComplete);
  onCompleteRef.current = onComplete;

  const timerRef = useRef<number | null>(null);
  const deadlineRef = useRef<number | null>(null);
  const remainingRef = useRef(durationMs);
  const lastRestartKeyRef = useRef(restartKey);
  const lastDurationRef = useRef(durationMs);
  const liveRef = useRef(running && !paused);
  liveRef.current = running && !paused;

  useEffect(() => {
    const current = nowMs();

    if (
      lastRestartKeyRef.current !== restartKey ||
      lastDurationRef.current !== durationMs
    ) {
      lastRestartKeyRef.current = restartKey;
      lastDurationRef.current = durationMs;
      remainingRef.current = durationMs;
      deadlineRef.current = null;
    }

    if (timerRef.current !== null) {
      window.clearTimeout(timerRef.current);
      timerRef.current = null;
    }

    if (!running) {
      remainingRef.current = durationMs;
      deadlineRef.current = null;
      return;
    }

    if (paused) {
      if (deadlineRef.current !== null) {
        remainingRef.current = computeRemainingRotationMs(
          deadlineRef.current,
          current,
          durationMs
        );
        deadlineRef.current = null;
      }
      return;
    }

    const remaining = remainingRef.current;
    if (remaining <= 0) {
      deadlineRef.current = null;
      timerRef.current = window.setTimeout(() => {
        timerRef.current = null;
        remainingRef.current = durationMs;
        if (liveRef.current) onCompleteRef.current();
      }, 0);
      return () => {
        if (timerRef.current !== null) {
          window.clearTimeout(timerRef.current);
          timerRef.current = null;
        }
      };
    }

    deadlineRef.current = current + remaining;
    timerRef.current = window.setTimeout(() => {
      timerRef.current = null;
      deadlineRef.current = null;
      if (typeof document !== "undefined" && document.visibilityState === "hidden") {
        // The deadline elapsed while the tab was hidden. Keep the budget at 0
        // so the next visible tick advances exactly once instead of restarting
        // a full window or firing a burst of transitions.
        remainingRef.current = 0;
        return;
      }
      remainingRef.current = durationMs;
      if (liveRef.current) onCompleteRef.current();
    }, remaining);

    return () => {
      if (timerRef.current !== null) {
        window.clearTimeout(timerRef.current);
        timerRef.current = null;
      }
    };
  }, [restartKey, durationMs, running, paused]);
}

export default useAuthoritativeRotation;

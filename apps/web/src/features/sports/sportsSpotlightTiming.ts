/**
 * Small pure timing/backoff helpers for the Sports Spotlight carousel.
 *
 * The carousel uses a single deadline-based timer (not competing intervals)
 * and a bounded exponential retry for transient sports feed failures.
 * Keeping the arithmetic pure makes the edge cases (pause near completion,
 * background-tab resume, retry caps) directly testable.
 */

export const SPORTS_FEED_RETRY_MAX_ATTEMPTS = 3;
export const SPORTS_FEED_RETRY_BASE_MS = 1_500;
export const SPORTS_FEED_RETRY_MAX_MS = 6_000;

/** Bounded exponential retry delay: 1.5s, 3s, 6s, then capped at 6s. */
export function nextSportsRetryDelayMs(attempt: number): number {
  const safeAttempt = Math.max(0, Math.floor(Number.isFinite(attempt) ? attempt : 0));
  const delay = SPORTS_FEED_RETRY_BASE_MS * 2 ** Math.min(safeAttempt, 4);
  return Math.min(SPORTS_FEED_RETRY_MAX_MS, delay);
}

/**
 * Remaining active time for a deadline-based rotation.
 *
 * A null deadline means the timer is paused before it was ever scheduled, so
 * the full duration remains. Clamp to [0, duration] so a late timer callback
 * or a clock jump can never schedule a negative or unbounded delay.
 */
export function computeRemainingRotationMs(
  deadlineMs: number | null,
  nowMs: number,
  durationMs: number
): number {
  const duration = Math.max(0, durationMs);
  if (deadlineMs === null) return duration;
  const remaining = deadlineMs - nowMs;
  if (!Number.isFinite(remaining)) return duration;
  return Math.min(duration, Math.max(0, remaining));
}

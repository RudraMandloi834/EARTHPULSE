import type { CricketEventPayload, CricketFeaturedMatch, CricketMatchStatus } from "./cricketTypes";

/**
 * Featured-match rotation policy (Phase 5).
 *
 * The backend `FeaturedMatchRanker` / `FeaturedMatchService` remain the only
 * authority for *which* match is featured. This module only decides *when the
 * frontend may ask the backend again* — it never ranks, scores, compares start
 * times or picks a replacement.
 *
 * Rules encoded here:
 * - A refresh is only a question; the answer is always the backend selection.
 * - Material cricket events are relevant; score-only churn is not.
 * - Refreshes are coalesced behind a floor that mirrors the backend's 20 s soft
 *   featured cache, so a burst of events cannot produce a request loop.
 * - Loop-prone triggers (stale envelopes, streaming fallback) are additionally
 *   capped per featured match, so a flapping/stale backend can never create a
 *   rotation loop. Material lifecycle events are only floor-coalesced, because
 *   throttling them could postpone a legitimate rotation.
 * - Only a genuinely different backend selection replaces the displayed match.
 */

/** Mirrors `FeaturedMatchService.SOFT_TTL` (20 s) — refreshing faster cannot change the answer. */
export const ROTATION_MIN_REFRESH_INTERVAL_MS = 20_000;
/** A single featured match may be re-asked at most this many times automatically. */
export const ROTATION_MAX_AUTO_REFRESHES_PER_MATCH = 3;
/** Returning to a hidden tab re-checks only when the last check is older than this. */
export const ROTATION_VISIBILITY_REFRESH_AFTER_MS = 60_000;
/** Conservative fallback cadence when the SSE stream is unavailable. */
export const ROTATION_FALLBACK_POLL_MS = 30_000;
/** Bounded fallback polls, matching the SSE recovery budget. */
export const ROTATION_FALLBACK_MAX_POLLS = 5;

export type FeaturedRefreshReason =
  | "event"
  | "resync"
  | "visible"
  | "fallback"
  | "stale"
  | "terminal"
  | "zero"
  | "manual";

const TERMINAL_STATUSES: ReadonlySet<string> = new Set([
  "COMPLETED",
  "ABANDONED",
  "CANCELLED",
  "POSTPONED",
  "NO_RESULT",
]);

const FLOOR_MS: Record<FeaturedRefreshReason, number> = {
  event: ROTATION_MIN_REFRESH_INTERVAL_MS,
  resync: ROTATION_MIN_REFRESH_INTERVAL_MS,
  fallback: ROTATION_MIN_REFRESH_INTERVAL_MS,
  stale: ROTATION_MIN_REFRESH_INTERVAL_MS,
  visible: ROTATION_VISIBILITY_REFRESH_AFTER_MS,
  // A terminal payload or a zero countdown is a real local observation, not
  // ambient churn: ask promptly, still bounded per match.
  terminal: 0,
  zero: 0,
  manual: 0,
};

/** Trailing refresh is only queued for ambient reasons, never for user actions. */
function canQueueTrailing(reason: FeaturedRefreshReason): boolean {
  return reason === "event" || reason === "resync" || reason === "fallback" || reason === "stale";
}

export function isTerminalMatchStatus(status: CricketMatchStatus | null | undefined): boolean {
  return typeof status === "string" && TERMINAL_STATUSES.has(status);
}

/**
 * Does this SSE event justify asking the backend for the current selection?
 *
 * - `match.created`: a newly persisted fixture can legitimately outrank.
 * - `match.started`: a newly live match can outrank (LIVE priority is backend-owned).
 * - `match.updated`: only when it is the featured match itself, or when it
 *   reports a terminal status (which affects eligibility).
 * - `score.updated` / `scorecard.updated`: never — score churn cannot change
 *   the ranking inputs this endpoint uses.
 */
export function shouldRefreshForCricketEvent(
  eventName: string,
  payload: Pick<CricketEventPayload, "matchId" | "status"> | null,
  currentMatchId: string | null
): boolean {
  if (!payload) return false;
  switch (eventName) {
    case "match.created":
    case "match.started":
      return true;
    case "match.updated":
      return payload.matchId === currentMatchId || isTerminalMatchStatus(payload.status);
    default:
      return false;
  }
}

export interface RefreshPlanInput {
  reason: FeaturedRefreshReason;
  currentMatchId: string | null;
  /** Automatic refreshes already spent while this match has been featured. */
  attemptsForMatch: number;
  lastAttemptAtMs: number | null;
  nowMs: number;
}

export interface RefreshPlan {
  allowed: boolean;
  /** When not allowed, how long until the floor expires (null = do not retry). */
  waitMs: number | null;
  /** Whether this attempt counts against the per-match budget. */
  countsAsAuto: boolean;
}

/**
 * Pure gate in front of every automatic featured refresh.
 *
 * Cap semantics: only the loop-prone reasons (`stale`, `fallback`) spend the
 * per-match budget. Once it is exhausted the frontend stops re-asking for that
 * featured match, so a stale/degraded/flapping response cannot drive a loop,
 * while `match.created` / `match.started` / `match.updated` still rotate the
 * card when the backend legitimately selects something else.
 */
export function planFeaturedRefresh({
  reason,
  currentMatchId,
  attemptsForMatch,
  lastAttemptAtMs,
  nowMs,
}: RefreshPlanInput): RefreshPlan {
  if (reason === "manual") {
    return { allowed: true, waitMs: null, countsAsAuto: false };
  }

  const capScoped = reason === "stale" || reason === "fallback";
  if (capScoped && attemptsForMatch >= ROTATION_MAX_AUTO_REFRESHES_PER_MATCH) {
    return { allowed: false, waitMs: null, countsAsAuto: true };
  }

  const floorMs = FLOOR_MS[reason];
  const elapsedMs = lastAttemptAtMs === null ? Number.POSITIVE_INFINITY : nowMs - lastAttemptAtMs;
  if (elapsedMs < floorMs) {
    const waitMs = floorMs - elapsedMs;
    return {
      allowed: false,
      waitMs: canQueueTrailing(reason) ? Math.max(0, waitMs) : null,
      countsAsAuto: capScoped,
    };
  }

  return { allowed: true, waitMs: null, countsAsAuto: capScoped };
}

/**
 * True when two backend selections are display-identical, so the component can
 * keep the existing object (no state churn, no re-render of the countdown).
 */
export function isSameFeaturedSelection(
  previous: CricketFeaturedMatch | null,
  next: CricketFeaturedMatch | null
): boolean {
  if (previous === null || next === null) return previous === next;
  return (
    previous.matchId === next.matchId &&
    previous.lifecycleState === next.lifecycleState &&
    previous.matchStatus === next.matchStatus &&
    previous.scheduledAtUtc === next.scheduledAtUtc &&
    previous.venue === next.venue &&
    previous.seriesName === next.seriesName &&
    previous.format === next.format &&
    previous.ranking.score === next.ranking.score
  );
}

"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import { ArrowRight, CalendarClock, Clock3, MapPin } from "lucide-react";
import { cn } from "@/lib/utils";
import { CRICKET_CENTRE_PATH } from "@/features/sports/cricketConstants";
import { fetchFeaturedCricketMatch } from "@/features/sports/cricketApi";
import {
  computeCountdownParts,
  formatCountdownSchedule,
  isValidFeaturedPayload,
  resolveFeaturedViewState,
} from "@/features/sports/cricketFeatured";
import {
  isSameFeaturedSelection,
  planFeaturedRefresh,
  ROTATION_FALLBACK_MAX_POLLS,
  ROTATION_FALLBACK_POLL_MS,
  shouldRefreshForCricketEvent,
  type FeaturedRefreshReason,
} from "@/features/sports/cricketFeaturedRotation";
import { useCricketEvents } from "@/features/sports/useCricketEvents";
import type {
  CricketDataStatus,
  CricketFeaturedMatch,
  CricketMatch,
  CricketTeam,
} from "@/features/sports/cricketTypes";
import {
  describeCricketDataState,
  getTeamLabel,
} from "@/features/sports/cricketUtils";
import { TeamMonogram } from "@/components/sports/CricketMatchParts";
import { CricketFreshnessBadge } from "@/components/sports/CricketFreshnessBadge";
import { Skeleton } from "@/components/sports/Skeleton";

/** A previously verified fixture can be shown as a marked snapshot for at most this long. */
const STALE_RETENTION_MS = 5 * 60_000;
/** Bounded network retry backoff. No aggressive polling. */
const RETRY_DELAYS_MS = [3_000, 8_000, 20_000, 30_000];
/** One confirmation check when the countdown reaches zero. */
const ZERO_REVALIDATE_DELAY_MS = 3_500;
/** Gentle single revalidation when the envelope reports stale/pending data. */
const DEGRADED_REVALIDATE_DELAY_MS = 3_000;

export interface FeaturedCricketCountdownProps {
  onFeaturedMatchChange?: (matchId: string | null) => void;
}

interface RetainedSelection {
  payload: CricketFeaturedMatch;
  dataStatus: CricketDataStatus | null;
  savedAtMs: number;
}

function safeHexColor(color: string | null | undefined): string | null {
  return typeof color === "string" && /^#[0-9a-fA-F]{6}$/.test(color.trim())
    ? color.trim()
    : null;
}

function toCricketTeam(team: CricketFeaturedMatch["homeTeam"]): CricketTeam {
  return {
    name: team.name,
    shortName: team.shortName ?? "",
    color: safeHexColor(team.color),
    logoUrl: null,
  };
}

function CountdownUnit({ label, value }: { label: string; value: number }) {
  return (
    <div className="flex flex-col items-center rounded-lg border border-[#1E2C42] bg-[#070C17]/90 px-1.5 py-1">
      <span className="text-sm font-semibold leading-tight tabular-nums text-[#F4F7FF] sm:text-base">
        {String(value).padStart(2, "0")}
      </span>
      <span className="text-[9px] font-medium uppercase tracking-[0.14em] text-[#7C8CA8]">
        {label}
      </span>
    </div>
  );
}

function CompactTeamChip({ team, index }: { team: CricketTeam; index: number }) {
  const label = getTeamLabel(team) || "Team";
  const shortName = typeof team?.shortName === "string" ? team.shortName.trim() : "";
  const hex = safeHexColor(team?.color);

  return (
    <div
      className="flex min-w-0 items-center gap-2 rounded-lg border border-[#1B2638] bg-[#080E1A]/85 px-2 py-1"
      style={hex ? { borderColor: `${hex}55` } : undefined}
    >
      <TeamMonogram team={team} index={index} className="h-6 w-6 text-[9px]" />
      <span
        className="truncate text-xs font-semibold text-[#F4F7FF]"
        title={label}
      >
        {label}
      </span>
      {shortName && shortName.toLowerCase() !== label.toLowerCase() ? (
        <span className="hidden shrink-0 text-[10px] uppercase tracking-wider text-[#7C8CA8] xl:inline">
          {shortName}
        </span>
      ) : null}
    </div>
  );
}

export function FeaturedCricketCountdown({
  onFeaturedMatchChange,
}: FeaturedCricketCountdownProps) {
  const [payload, setPayload] = useState<CricketFeaturedMatch | null>(null);
  const [dataStatus, setDataStatus] = useState<CricketDataStatus | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [nowMs, setNowMs] = useState<number>(() => Date.now());

  const retainedRef = useRef<RetainedSelection | null>(null);
  const retryAttemptRef = useRef(0);
  const retryTimerRef = useRef<number | null>(null);
  const zeroRevalidatedMatchRef = useRef<string | null>(null);
  const terminalRevalidatedMatchRef = useRef<string | null>(null);
  const reloadRef = useRef<(options?: { manual?: boolean }) => void>(() => {});

  // --- Phase 5 rotation state -------------------------------------------
  /** Match id currently rendered (mirrors the retained selection). */
  const currentMatchIdRef = useRef<string | null>(null);
  /**
   * Last featured request attempt, used for the coalescing floor. Seeded with
   * the mount time so the initial load counts as an attempt: a focus or event
   * burst right after load re-asks no earlier than the backend's 20 s soft
   * cache could have changed its answer.
   */
  const lastRefreshAttemptRef = useRef<number | null>(Date.now());
  /** Automatic refresh budget per featured match (loop protection). */
  const autoRefreshCountRef = useRef<Map<string, number>>(new Map());
  /** Trailing refresh scheduled when an event lands inside the floor window. */
  const pendingRotationTimerRef = useRef<number | null>(null);
  /** Last match id reported to the homepage (dedupes Sports Pulse updates). */
  const notifiedSelectionRef = useRef<string | null | undefined>(undefined);
  const onFeaturedMatchChangeRef = useRef(onFeaturedMatchChange);
  onFeaturedMatchChangeRef.current = onFeaturedMatchChange;
  const requestRefreshRef = useRef<(reason: FeaturedRefreshReason) => void>(() => {});
  const fallbackPollsRef = useRef(0);
  const [sseFallbackExhausted, setSseFallbackExhausted] = useState(false);

  function notifySelection(matchId: string | null) {
    if (notifiedSelectionRef.current === matchId) return;
    notifiedSelectionRef.current = matchId;
    onFeaturedMatchChangeRef.current?.(matchId);
  }

  useEffect(() => {
    const controller = new AbortController();
    let disposed = false;

    const clearRetry = () => {
      if (retryTimerRef.current !== null) {
        window.clearTimeout(retryTimerRef.current);
        retryTimerRef.current = null;
      }
    };

    function scheduleRevalidate(delayMs: number, kind: "revalidate" | "stale" = "revalidate") {
      clearRetry();
      retryTimerRef.current = window.setTimeout(() => {
        retryTimerRef.current = null;
        if (disposed) return;
        if (kind === "stale") {
          // Stale/degraded envelopes re-check through the rotation gate so the
          // per-match budget (not the timer) bounds repeated re-checks.
          requestRefreshRef.current("stale");
          return;
        }
        void load("revalidate");
      }, delayMs);
    }

    function scheduleRetry() {
      const delay =
        RETRY_DELAYS_MS[Math.min(retryAttemptRef.current, RETRY_DELAYS_MS.length - 1)]!;
      retryAttemptRef.current += 1;
      scheduleRevalidate(delay);
    }

    async function load(kind: "initial" | "revalidate" | "manual") {
      clearRetry();
      const result = await fetchFeaturedCricketMatch(controller.signal, {
        force: kind !== "initial",
      });
      if (disposed) return;

      if (result.ok) {
        retryAttemptRef.current = 0;
        const status = result.response.dataStatus ?? null;
        const raw = result.response.data as unknown;

        if (raw && isValidFeaturedPayload(raw)) {
          const next = raw as CricketFeaturedMatch;
          retainedRef.current = { payload: next, dataStatus: status, savedAtMs: Date.now() };
          currentMatchIdRef.current = next.matchId;
          // Keep the existing object when the backend repeats the same
          // selection so the countdown does not restart on every refresh.
          setPayload((previous) => (isSameFeaturedSelection(previous, next) ? previous : next));
          setDataStatus(status);
          setFailed(false);
          setNowMs(Date.now());
          // Report synchronously with the state update so the Sports Pulse
          // exclusion always changes in the same commit as the card.
          notifySelection(next.matchId);
        } else {
          // EMPTY or an unusable payload: never render a partial / invented fixture.
          retainedRef.current = null;
          currentMatchIdRef.current = null;
          setPayload(null);
          setDataStatus(status);
          setFailed(false);
          notifySelection(null);
        }

        setIsLoading(false);

        if (kind !== "revalidate" && status && describeCricketDataState(status).shouldRevalidate) {
          // One gentle re-check for stale/degraded envelopes, not a poll loop.
          scheduleRevalidate(DEGRADED_REVALIDATE_DELAY_MS, "stale");
        }
        return;
      }

      if (result.code === "ABORTED") {
        return;
      }

      const retained = retainedRef.current;
      if (retained && Date.now() - retained.savedAtMs <= STALE_RETENTION_MS) {
        setPayload(retained.payload);
        setDataStatus(
          retained.dataStatus
            ? { ...retained.dataStatus, stale: true, dataFreshness: "STALE" }
            : null
        );
        setFailed(false);
      } else {
        retainedRef.current = null;
        currentMatchIdRef.current = null;
        setPayload(null);
        setFailed(true);
        notifySelection(null);
      }
      setIsLoading(false);
      // Bounded backoff: stop after RETRY_DELAYS_MS is exhausted. Manual retry resets it.
      if (retryAttemptRef.current < RETRY_DELAYS_MS.length) {
        scheduleRetry();
      }
    };

    void load("initial");
    reloadRef.current = (options?: { manual?: boolean }) => {
      if (disposed) return;
      if (options?.manual) {
        retryAttemptRef.current = 0;
      }
      void load(options?.manual ? "manual" : "revalidate");
    };
    return () => {
      disposed = true;
      reloadRef.current = () => {};
      clearRetry();
      controller.abort();
    };
  }, []);

  useEffect(() => {
    return () => {
      // Never report a load as "no featured match": only selections that were
      // actually settled are notified (see notifySelection above).
      if (notifiedSelectionRef.current === null || notifiedSelectionRef.current === undefined) {
        return;
      }
      notifiedSelectionRef.current = null;
      onFeaturedMatchChangeRef.current?.(null);
    };
  }, []);

  // ---------------------------------------------------------------------
  // Phase 5 — rotation trigger
  //
  // Every automatic re-check funnels through this gate. It only decides
  // *when to ask*; the backend selection is always accepted as-is.
  // ---------------------------------------------------------------------
  const requestRefresh = (reason: FeaturedRefreshReason) => {
    const currentMatchId = currentMatchIdRef.current;
    const attemptsKey = currentMatchId ?? "__none__";
    const attempts = autoRefreshCountRef.current.get(attemptsKey) ?? 0;
    const plan = planFeaturedRefresh({
      reason,
      currentMatchId,
      attemptsForMatch: attempts,
      lastAttemptAtMs: lastRefreshAttemptRef.current,
      nowMs: Date.now(),
    });

    if (!plan.allowed) {
      if (plan.waitMs !== null && pendingRotationTimerRef.current === null) {
        // Trailing edge: an event landed inside the coalescing floor. Ask once
        // when the floor expires instead of dropping the change entirely.
        pendingRotationTimerRef.current = window.setTimeout(() => {
          pendingRotationTimerRef.current = null;
          requestRefreshRef.current("event");
        }, plan.waitMs);
      }
      return;
    }

    if (pendingRotationTimerRef.current !== null) {
      window.clearTimeout(pendingRotationTimerRef.current);
      pendingRotationTimerRef.current = null;
    }
    lastRefreshAttemptRef.current = Date.now();
    if (plan.countsAsAuto) {
      autoRefreshCountRef.current.set(attemptsKey, attempts + 1);
    }
    reloadRef.current?.();
  };
  requestRefreshRef.current = requestRefresh;

  // Match-update events are the preferred rotation trigger; the connection is
  // closed automatically while the tab is hidden.
  const { status: sseStatus } = useCricketEvents({
    enabled: true,
    onEvent: (eventPayload, context) => {
      if (shouldRefreshForCricketEvent(context.name, eventPayload, currentMatchIdRef.current)) {
        requestRefreshRef.current("event");
      }
    },
    onResync: () => requestRefreshRef.current("resync"),
    onFallback: () => {
      fallbackPollsRef.current = 0;
      setSseFallbackExhausted(false);
      requestRefreshRef.current("fallback");
    },
  });

  // Bounded fallback polling only when the stream is genuinely unavailable.
  useEffect(() => {
    if (sseStatus !== "polling" || sseFallbackExhausted) return;
    const timer = window.setInterval(() => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
      fallbackPollsRef.current += 1;
      requestRefreshRef.current("fallback");
      if (fallbackPollsRef.current >= ROTATION_FALLBACK_MAX_POLLS) {
        setSseFallbackExhausted(true);
      }
    }, ROTATION_FALLBACK_POLL_MS);
    return () => window.clearInterval(timer);
  }, [sseStatus, sseFallbackExhausted]);

  // Returning to a hidden tab can have missed events; re-check conservatively.
  useEffect(() => {
    const handleRecovery = () => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
      requestRefreshRef.current("visible");
    };
    document.addEventListener("visibilitychange", handleRecovery);
    window.addEventListener("focus", handleRecovery);
    return () => {
      document.removeEventListener("visibilitychange", handleRecovery);
      window.removeEventListener("focus", handleRecovery);
    };
  }, []);

  useEffect(() => {
    return () => {
      if (pendingRotationTimerRef.current !== null) {
        window.clearTimeout(pendingRotationTimerRef.current);
        pendingRotationTimerRef.current = null;
      }
    };
  }, []);

  const view = useMemo(
    () =>
      resolveFeaturedViewState({
        payload,
        dataStatus,
        failure: failed,
        nowMs,
      }),
    [payload, dataStatus, failed, nowMs]
  );

  // Local once-per-second clock: no network traffic per tick.
  useEffect(() => {
    if (!payload || view.kind !== "match" || view.mode === "live") return;

    const syncClock = () => {
      setNowMs(Date.now());
    };
    syncClock();

    const interval = window.setInterval(() => {
      if (typeof document === "undefined" || document.visibilityState !== "hidden") {
        syncClock();
      }
    }, 1_000);

    const handleVisibility = () => {
      if (typeof document !== "undefined" && document.visibilityState === "visible") {
        syncClock();
      }
    };

    if (typeof document !== "undefined") {
      document.addEventListener("visibilitychange", handleVisibility);
    }
    if (typeof window !== "undefined") {
      window.addEventListener("focus", syncClock);
    }

    return () => {
      window.clearInterval(interval);
      if (typeof document !== "undefined") {
        document.removeEventListener("visibilitychange", handleVisibility);
      }
      if (typeof window !== "undefined") {
        window.removeEventListener("focus", syncClock);
      }
    };
  }, [payload, view.kind, view.mode]);

  // One bounded confirmation check when the countdown reaches zero: the match
  // is never marked live locally; the backend status remains the authority.
  useEffect(() => {
    if (!payload || view.mode !== "awaiting") return;
    if (payload.lifecycleState === "AWAITING_CONFIRMATION") return;
    if (zeroRevalidatedMatchRef.current === payload.matchId) return;
    zeroRevalidatedMatchRef.current = payload.matchId;
    const timer = window.setTimeout(() => {
      requestRefreshRef.current("zero");
    }, ZERO_REVALIDATE_DELAY_MS);
    return () => window.clearTimeout(timer);
  }, [payload, view.mode]);

  // Defensive: a stale payload that has since finished must never be presented
  // as the upcoming featured fixture; ask the backend once for the new selection.
  useEffect(() => {
    if (!view.terminal || !payload) return;
    if (terminalRevalidatedMatchRef.current === payload.matchId) return;
    terminalRevalidatedMatchRef.current = payload.matchId;
    const timer = window.setTimeout(() => {
      requestRefreshRef.current("terminal");
    }, DEGRADED_REVALIDATE_DELAY_MS);
    return () => window.clearTimeout(timer);
  }, [view.terminal, payload]);

  const countdown = useMemo(
    () => (payload ? computeCountdownParts(payload.scheduledAtUtc, nowMs) : null),
    [payload, nowMs]
  );
  const scheduleDisplay = useMemo(
    () => (payload ? formatCountdownSchedule(payload.scheduledAtUtc, "Asia/Kolkata") : null),
    [payload]
  );

  if (isLoading) {
    return (
      <section
        data-testid="featured-countdown-loading"
        aria-label="Loading featured upcoming cricket match"
        className="rounded-xl border border-[#26344A] bg-[#0D1422]/70 p-3"
      >
        <div className="flex items-center justify-between gap-2">
          <Skeleton className="h-3 w-28" />
          <Skeleton className="h-4 w-16 rounded-full" />
        </div>
        <Skeleton className="mt-2.5 h-5 w-4/5" />
        <div className="mt-2.5 grid grid-cols-4 gap-1.5">
          <Skeleton className="h-10 w-full" />
          <Skeleton className="h-10 w-full" />
          <Skeleton className="h-10 w-full" />
          <Skeleton className="h-10 w-full" />
        </div>
      </section>
    );
  }

  if (view.kind !== "match" || !payload || !countdown) {
    const unavailable = view.kind === "unavailable";
    const message = unavailable
      ? "Upcoming countdown is temporarily unavailable."
      : view.terminal
        ? "The featured fixture has ended. Open Cricket Centre for the latest verified matches."
        : dataStatus?.availability === "PENDING"
          ? "Updating upcoming cricket fixtures in the background."
          : "No upcoming match with a confirmed start time is available yet.";

    return (
      <section
        data-testid={unavailable ? "featured-countdown-unavailable" : "featured-countdown-empty"}
        aria-label="Featured upcoming cricket match"
        className="rounded-xl border border-[#26344A] bg-[#0D1422]/70 p-3"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-[0.16em] text-[#38BDF8]">
            <CalendarClock className="h-3.5 w-3.5" aria-hidden="true" />
            Next Big Match
          </h2>
          <div className="flex items-center gap-1">
            {unavailable ? (
              <button
                type="button"
                data-testid="featured-countdown-retry"
                onClick={() => reloadRef.current?.({ manual: true })}
                className="inline-flex min-h-[44px] items-center rounded-lg px-2 text-xs font-medium text-[#A5B2C8] transition-colors hover:bg-[#38BDF8]/10 hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none"
              >
                Retry
              </button>
            ) : null}
            <Link
              href={CRICKET_CENTRE_PATH}
              className="inline-flex min-h-[44px] items-center gap-1 rounded-lg px-2 text-xs font-medium text-[#38BDF8] hover:bg-[#38BDF8]/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
            >
              Cricket Centre
              <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
            </Link>
          </div>
        </div>
        <p className="mt-1.5 text-xs text-[#A5B2C8]">{message}</p>
      </section>
    );
  }

  const homeTeam = toCricketTeam(payload.homeTeam);
  const awayTeam = toCricketTeam(payload.awayTeam);
  const subtitleParts = [payload.format, payload.seriesName]
    .map((part) => (typeof part === "string" ? part.trim() : ""))
    .filter(Boolean);
  const venueText = typeof payload.venue === "string" ? payload.venue.trim() : "";
  const explanation = payload.ranking.explanation.trim();

  const statusChip =
    view.mode === "live"
      ? { label: "Live now", className: "border-[#10B981]/40 bg-[#10B981]/15 text-[#34D399]" }
      : view.mode === "awaiting"
        ? { label: "Awaiting confirmation", className: "border-[#FBBF24]/35 bg-[#FBBF24]/10 text-[#FCD34D]" }
        : payload.lifecycleState === "STARTING_SOON"
          ? { label: "Starting soon", className: "border-[#38BDF8]/30 bg-[#38BDF8]/10 text-[#7DD3FC]" }
          : { label: "Upcoming", className: "border-[#38BDF8]/30 bg-[#38BDF8]/10 text-[#7DD3FC]" };

  return (
    <section
      data-testid="featured-cricket-countdown"
      aria-label="Next Big Match countdown"
      className="rounded-xl border border-[#26344A] bg-[linear-gradient(160deg,rgba(13,20,34,0.88),rgba(8,13,24,0.92))] p-2.5 sm:p-3"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          <h2 className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.16em] text-[#38BDF8]">
            <CalendarClock className="h-3.5 w-3.5" aria-hidden="true" />
            Next Big Match
          </h2>
          {view.stale ? (
            <span
              data-testid="featured-countdown-stale"
              className="rounded-full border border-[#FBBF24]/40 bg-[#FBBF24]/10 px-2 py-0.5 text-[10px] font-medium text-[#FCD34D]"
            >
              Stale
            </span>
          ) : (
            <CricketFreshnessBadge
              domain={view.mode === "live" ? "live" : "schedule"}
              status={dataStatus}
              hasData={Boolean(payload)}
              testId="featured-countdown-freshness"
            />
          )}
          {view.degraded && !view.stale ? (
            <span
              data-testid="featured-countdown-degraded"
              title="One or more cricket providers are unavailable; the fixture itself is verified."
              className="rounded-full border border-[#FBBF24]/40 bg-[#FBBF24]/10 px-2 py-0.5 text-[10px] font-medium text-[#FCD34D]"
            >
              Partial data
            </span>
          ) : null}
        </div>
        <span
          data-testid="featured-countdown-status"
          className={cn("rounded-full border px-2 py-0.5 text-[10px] font-medium", statusChip.className)}
        >
          {statusChip.label}
        </span>
      </div>

      {subtitleParts.length > 0 ? (
        <p className="mt-1 truncate text-[11px] text-[#A5B2C8]">{subtitleParts.join(" · ")}</p>
      ) : null}

      <div className="mt-1.5 grid grid-cols-2 gap-1.5">
        <CompactTeamChip team={homeTeam} index={0} />
        <CompactTeamChip team={awayTeam} index={1} />
      </div>

      {explanation ? (
        <p
          data-testid="featured-countdown-explanation"
          className="mt-1.5 truncate text-[11px] text-[#7C8CA8]"
          title={explanation}
        >
          {explanation}
        </p>
      ) : null}

      {view.mode === "live" ? (
        <div
          data-testid="featured-countdown-live"
          role="status"
          aria-live="polite"
          className="mt-2 rounded-lg border border-[#10B981]/30 bg-[#10B981]/10 px-2.5 py-2"
        >
          <p className="text-xs font-semibold text-[#34D399]">Verified live</p>
          <p className="mt-0.5 text-[11px] text-[#A5B2C8]">
            Follow the match in Cricket Centre for verified scores.
          </p>
        </div>
      ) : view.mode === "awaiting" ? (
        <div
          data-testid="featured-countdown-awaiting"
          role="status"
          aria-live="polite"
          className="mt-2 rounded-lg border border-[#FBBF24]/30 bg-[#FBBF24]/10 px-2.5 py-2"
        >
          <p className="text-xs font-semibold text-[#FCD34D]">Awaiting live confirmation</p>
          <p className="mt-0.5 text-[11px] text-[#A5B2C8]">
            The start time has passed. The match is marked live only after a verified update.
          </p>
        </div>
      ) : (
        <div
          data-testid="featured-countdown-timer"
          role="timer"
          aria-live="off"
          aria-label={`${countdown.days} days ${countdown.hours} hours ${countdown.minutes} minutes ${countdown.seconds} seconds remaining`}
          className="mt-2 grid grid-cols-4 gap-1.5"
        >
          <CountdownUnit label="Days" value={countdown.days} />
          <CountdownUnit label="Hrs" value={countdown.hours} />
          <CountdownUnit label="Min" value={countdown.minutes} />
          <CountdownUnit label="Sec" value={countdown.seconds} />
        </div>
      )}

      <div className="mt-1.5 flex flex-wrap items-center gap-x-3 gap-y-0.5 text-[11px] text-[#7C8CA8]">
        {scheduleDisplay ? (
          <p
            data-testid="featured-countdown-schedule"
            className="flex flex-wrap items-center gap-x-1.5 gap-y-0.5 text-[#A5B2C8]"
          >
            <Clock3 className="h-3 w-3 shrink-0 text-[#38BDF8]" aria-hidden="true" />
            <span>{scheduleDisplay.istLabel}</span>
          </p>
        ) : null}

        {venueText ? (
          <p className="flex min-w-0 items-center gap-1 truncate">
            <MapPin className="h-3 w-3 shrink-0" aria-hidden="true" />
            <span className="truncate">{venueText}</span>
          </p>
        ) : null}
      </div>

      <div className="mt-1.5 flex items-center justify-between gap-2 border-t border-[#1B2638] pt-1">
        <Link
          href={`${CRICKET_CENTRE_PATH}/${payload.matchId}`}
          data-testid="featured-countdown-match-link"
          className="inline-flex min-h-[44px] items-center gap-1 rounded-lg px-2 text-xs font-medium text-[#7DD3FC] transition-colors hover:bg-[#38BDF8]/10 hover:text-[#E0F2FE] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none"
        >
          Open Match Centre
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
        <Link
          href={`${CRICKET_CENTRE_PATH}?tab=upcoming`}
          className="inline-flex min-h-[44px] items-center rounded-lg px-2 text-[11px] text-[#A5B2C8] transition-colors hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none"
        >
          Full schedule
        </Link>
      </div>
    </section>
  );
}

"use client";

import { useEffect, useRef, useState } from "react";
import Link from "next/link";
import { ArrowRight, Trophy } from "lucide-react";
import { cn } from "@/lib/utils";
import { CRICKET_CENTRE_PATH } from "@/features/sports/cricketConstants";
import { fetchCricketLive, fetchCricketMatches } from "@/features/sports/cricketApi";
import type { CricketDataStatus, CricketMatch } from "@/features/sports/cricketTypes";
import {
  describeCricketDataState,
  formatMatchDateTime,
  formatScoreLine,
  getLivePhaseLabel,
  getMatchTitle,
  getVerifiedResultText,
  isActiveCricketStatus,
  resolveMatchDisplayTimeOptions,
  resolveMatchStatus,
  selectSportsPulseMatch,
} from "@/features/sports/cricketUtils";
import { CricketFreshnessBadge } from "@/components/sports/CricketFreshnessBadge";
import { SportsPulseSkeleton } from "@/components/sports/Skeleton";

const STALE_RETENTION_MS = 5 * 60_000;

export interface SportsPulseStripProps {
  excludeMatchId?: string | null;
  /**
   * True while the homepage featured countdown has not yet reported its
   * selection. The strip shows its skeleton instead of fetching the upcoming
   * fallback, so the featured fixture can never appear twice.
   */
  featuredPending?: boolean;
}

/**
 * Compact homepage Sports Pulse.
 *
 * When a featured upcoming countdown match is already shown (`excludeMatchId`),
 * Sports Pulse displays a verified live match or else a compact Cricket Centre
 * entry point so two upcoming cards never duplicate on the homepage.
 */
export function SportsPulseStrip({
  excludeMatchId = null,
  featuredPending = false,
}: SportsPulseStripProps = {}) {
  const [match, setMatch] = useState<CricketMatch | null>(null);
  const [dataStatus, setDataStatus] = useState<CricketDataStatus | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [isRetainedStale, setIsRetainedStale] = useState(false);

  const retainedRef = useRef<{
    match: CricketMatch;
    dataStatus: CricketDataStatus;
    savedAtMs: number;
  } | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    let disposed = false;
    let recoveryTimer: number | null = null;

    // Wait for the featured countdown to report its selection. Fetching the
    // upcoming fallback here would race it and could render the featured
    // fixture a second time on the homepage.
    if (featuredPending) {
      setIsLoading(true);
      return () => controller.abort();
    }

    const load = async (allowRecovery: boolean) => {
      const liveResult = await fetchCricketLive(5, controller.signal, { force: !allowRecovery });
      if (disposed) return;

      const liveSelection = liveResult.ok
        ? selectSportsPulseMatch(liveResult.response.data, [], Date.now(), excludeMatchId)
        : null;
      if (liveResult.ok && liveSelection) {
        retainedRef.current = {
          match: liveSelection,
          dataStatus: liveResult.response.dataStatus,
          savedAtMs: Date.now(),
        };
        setMatch(liveSelection);
        setDataStatus(liveResult.response.dataStatus);
        setFailed(false);
        setIsRetainedStale(false);
        setIsLoading(false);
        if (allowRecovery && describeCricketDataState(liveResult.response.dataStatus).shouldRevalidate) {
          recoveryTimer = window.setTimeout(() => void load(false), 3_000);
        }
        return;
      }

      if (excludeMatchId) {
        if (liveResult.ok) {
          retainedRef.current = null;
          setMatch(null);
          setDataStatus(liveResult.response.dataStatus);
          setFailed(false);
          setIsRetainedStale(false);
        } else if (liveResult.code !== "ABORTED") {
          const retained = retainedRef.current;
          if (
            retained &&
            retained.match.id !== excludeMatchId &&
            Date.now() - retained.savedAtMs <= STALE_RETENTION_MS
          ) {
            setMatch(retained.match);
            setDataStatus({ ...retained.dataStatus, stale: true, dataFreshness: "STALE" });
            setIsRetainedStale(true);
            setFailed(false);
          } else {
            setMatch(null);
            setFailed(true);
            setIsRetainedStale(false);
          }
        }
        setIsLoading(false);
        return;
      }

      const upcomingResult = await fetchCricketMatches(
        "SCHEDULED",
        5,
        controller.signal,
        { force: !allowRecovery, excludeOverdue: true }
      );
      if (disposed) return;

      if (upcomingResult.ok) {
        const picked = selectSportsPulseMatch([], upcomingResult.response.data, Date.now(), excludeMatchId);
        if (picked) {
          retainedRef.current = {
            match: picked,
            dataStatus: upcomingResult.response.dataStatus,
            savedAtMs: Date.now(),
          };
        } else {
          retainedRef.current = null;
        }
        setMatch(picked);
        setDataStatus(upcomingResult.response.dataStatus);
        setFailed(false);
        setIsRetainedStale(false);
        if (allowRecovery && describeCricketDataState(upcomingResult.response.dataStatus).shouldRevalidate) {
          recoveryTimer = window.setTimeout(() => void load(false), 3_000);
        }
      } else if (upcomingResult.code !== "ABORTED") {
        const retained = retainedRef.current;
        if (retained && Date.now() - retained.savedAtMs <= STALE_RETENTION_MS) {
          setMatch(retained.match);
          setDataStatus({ ...retained.dataStatus, stale: true, dataFreshness: "STALE" });
          setIsRetainedStale(true);
          setFailed(false);
        } else {
          setFailed(true);
          setIsRetainedStale(false);
        }
      }
      setIsLoading(false);
    };

    void load(true);
    return () => {
      disposed = true;
      controller.abort();
      if (recoveryTimer !== null) {
        window.clearTimeout(recoveryTimer);
      }
    };
  }, [excludeMatchId, featuredPending]);

  if (isLoading) {
    return <SportsPulseSkeleton />;
  }

  // Never render the fixture that is already shown in the featured countdown,
  // even in the brief window before the excludeMatchId effect refetches.
  const visibleMatch = excludeMatchId && match?.id === excludeMatchId ? null : match;
  const stateMeta = dataStatus ? describeCricketDataState(dataStatus) : null;

  if (!visibleMatch) {
    return (
      <section
        data-testid="sports-pulse"
        className="rounded-xl border border-[#26344A] bg-[#0D1422]/70 p-3"
      >
        <div className="flex items-center justify-between gap-2">
          <p className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-[0.16em] text-[#38BDF8]">
            <Trophy className="h-3.5 w-3.5" aria-hidden="true" />
            Sports Pulse
          </p>
          <Link
            href={CRICKET_CENTRE_PATH}
            className="inline-flex min-h-[44px] items-center gap-1 rounded-lg px-2 text-xs font-medium text-[#38BDF8] hover:bg-[#38BDF8]/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
          >
            Cricket Centre
            <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
          </Link>
        </div>
        <p className="mt-1 text-xs text-[#A5B2C8]">
          {failed || stateMeta?.tone === "unavailable"
            ? "Cricket live feed is temporarily unavailable. Open Cricket Centre for stored schedules."
            : stateMeta?.tone === "pending"
            ? "Refreshing live cricket matches in the background..."
            : excludeMatchId
            ? "No verified match is live right now. Explore live scores, schedules & results."
            : "No verified live or upcoming cricket fixture is available right now."}
        </p>
      </section>
    );
  }

  const effectiveStatus = resolveMatchStatus(visibleMatch);
  const isActive = isActiveCricketStatus(effectiveStatus);
  const isStaleMatch = isRetainedStale || Boolean(dataStatus?.stale) || stateMeta?.tone === "stale";
  const phaseLabel = isActive && isStaleMatch ? "Stale live" : getLivePhaseLabel(visibleMatch);
  const scoreLine = formatScoreLine(visibleMatch.score, visibleMatch.teams);

  return (
    <section
      data-testid="sports-pulse"
      className="rounded-xl border border-[#26344A] bg-[#0D1422]/70 p-3"
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <p className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-[0.16em] text-[#38BDF8]">
            <Trophy className="h-3.5 w-3.5" aria-hidden="true" />
            Sports Pulse
          </p>
          <CricketFreshnessBadge
            domain={isActive ? "live" : "schedule"}
            status={dataStatus}
            hasData
            isActiveMatch={isActive && !isStaleMatch}
            testId="sports-pulse-freshness"
          />
        </div>
        <Link
          href={CRICKET_CENTRE_PATH}
          className="inline-flex min-h-[44px] items-center gap-1 rounded-lg px-2 text-xs font-medium text-[#38BDF8] hover:bg-[#38BDF8]/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          All cricket
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      </div>

      <Link
        href={`${CRICKET_CENTRE_PATH}/${visibleMatch.id}`}
        data-testid="sports-pulse-featured"
        className="mt-1.5 block rounded-lg focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
      >
        <div className="flex items-start justify-between gap-2">
          <p className="text-sm font-semibold text-[#F4F7FF]">{getMatchTitle(visibleMatch)}</p>
          <span
            className={cn(
              "shrink-0 rounded-full px-2 py-0.5 text-[10px] font-medium",
              isActive && isStaleMatch
                ? "bg-[#FBBF24]/20 text-[#FCD34D]"
                : isActive
                  ? "bg-[#10B981]/20 text-[#34D399]"
                  : "bg-[#38BDF8]/18 text-[#7DD3FC]"
            )}
          >
            {phaseLabel}
          </span>
        </div>
        <p className="mt-0.5 text-xs text-[#A5B2C8]">
          {scoreLine ?? formatMatchDateTime(visibleMatch.scheduledAt, resolveMatchDisplayTimeOptions(visibleMatch))}
          {isActive && getVerifiedResultText(visibleMatch)
            ? ` — ${getVerifiedResultText(visibleMatch)}`
            : ""}
        </p>
        {visibleMatch.series || isStaleMatch ? (
          <p className="mt-0.5 truncate text-[11px] text-[#7C8CA8]">
            {[visibleMatch.series, isStaleMatch ? "Stored snapshot" : null]
              .filter(Boolean)
              .join(" · ")}
          </p>
        ) : null}
      </Link>
    </section>
  );
}

"use client";

import { Clock, AlertTriangle, RefreshCw } from "lucide-react";
import { cn } from "@/lib/utils";
import type {
  CricketDataStatus,
  CricketFreshnessDomain,
  CricketScoreState,
  UnifiedCricketState,
} from "@/features/sports/cricketTypes";
import {
  formatMatchDateTime,
  formatRelativeAgeLabel,
  resolveUnifiedCricketDataState,
} from "@/features/sports/cricketUtils";

const STATE_TONES: Record<UnifiedCricketState, string> = {
  LIVE: "border-[#34D399]/40 bg-[#052E24]/80 text-[#6EE7B7]",
  AVAILABLE: "border-white/12 bg-white/[0.03] text-[#C8D2E2]",
  PARTIAL: "border-[#FBBF24]/35 bg-[#2A1E05]/75 text-[#FCD34D]",
  PENDING: "border-[#38BDF8]/35 bg-[#06202E]/75 text-[#7DD3FC]",
  STALE: "border-[#FBBF24]/40 bg-[#2A1E05]/85 text-[#FCD34D]",
  UNAVAILABLE: "border-[#F87171]/35 bg-[#2A0B0B]/75 text-[#FCA5A5]",
  ERROR: "border-[#F87171]/40 bg-[#2A0B0B]/85 text-[#FCA5A5]",
};

export interface CricketFreshnessBadgeProps {
  domain: CricketFreshnessDomain;
  status?: Partial<CricketDataStatus> | null;
  hasData?: boolean;
  isActiveMatch?: boolean;
  failure?: { code?: string; message?: string } | null;
  scoreStates?: CricketScoreState[] | null;
  variant?: "pill" | "inline" | "detail";
  testId?: string;
  className?: string;
}

/**
 * Reusable freshness and state presentation component that distinguishes
 * AVAILABLE, LIVE, STALE, PARTIAL, PENDING, UNAVAILABLE and ERROR across
 * cricket views while separating provider event time, backend fetch time, and
 * API check time.
 */
export function CricketFreshnessBadge({
  domain,
  status,
  hasData = false,
  isActiveMatch = false,
  failure = null,
  scoreStates = null,
  variant = "pill",
  testId,
  className,
}: CricketFreshnessBadgeProps) {
  const resolution = resolveUnifiedCricketDataState({
    domain,
    status,
    hasData,
    isActiveMatch,
    failure,
    scoreStates,
  });

  const toneClass = STATE_TONES[resolution.unifiedState];
  const ageLabel = formatRelativeAgeLabel(resolution.lastSuccessfulAt);
  const syncedText = resolution.lastSuccessfulAt
    ? formatMatchDateTime(resolution.lastSuccessfulAt)
    : null;

  if (variant === "inline") {
    return (
      <span
        data-testid={testId}
        data-unified-state={resolution.unifiedState}
        data-freshness-tier={resolution.freshnessTier}
        className={cn(
          "inline-flex flex-wrap items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-[10px] font-medium",
          toneClass,
          className
        )}
      >
        {resolution.unifiedState === "STALE" || resolution.unifiedState === "ERROR" || resolution.unifiedState === "PARTIAL" ? (
          <AlertTriangle className="h-3 w-3 shrink-0" aria-hidden="true" />
        ) : resolution.unifiedState === "PENDING" ? (
          <RefreshCw className="h-3 w-3 shrink-0 animate-spin" aria-hidden="true" />
        ) : (
          <Clock className="h-3 w-3 shrink-0" aria-hidden="true" />
        )}
        <span>{resolution.stateLabel}</span>
        {resolution.freshnessLabel && resolution.freshnessLabel !== resolution.stateLabel ? (
          <span className="opacity-85">· {resolution.freshnessLabel}</span>
        ) : null}
        {ageLabel ? <span className="opacity-80">· {ageLabel}</span> : null}
      </span>
    );
  }

  if (variant === "detail") {
    return (
      <div
        data-testid={testId}
        data-unified-state={resolution.unifiedState}
        data-freshness-tier={resolution.freshnessTier}
        className={cn(
          "inline-flex flex-wrap items-center gap-2 rounded-full border px-2.5 py-0.5 text-[10px] font-medium",
          toneClass,
          className
        )}
      >
        <span className="inline-flex items-center gap-1">
          <Clock className="h-3 w-3 shrink-0" aria-hidden="true" />
          <span>{resolution.stateLabel}</span>
          {resolution.freshnessLabel !== resolution.stateLabel ? (
            <span>· {resolution.freshnessLabel}</span>
          ) : null}
        </span>
        {syncedText ? (
          <span className="opacity-85">
            · Synced {syncedText}
            {ageLabel ? ` (${ageLabel})` : ""}
          </span>
        ) : null}
        {resolution.providerObservedAt && resolution.providerObservedAt !== resolution.syncedAt ? (
          <span className="opacity-75">
            · Observed {formatMatchDateTime(resolution.providerObservedAt)}
          </span>
        ) : null}
      </div>
    );
  }

  return (
    <span
      data-testid={testId}
      data-unified-state={resolution.unifiedState}
      data-freshness-tier={resolution.freshnessTier}
      className={cn(
        "inline-flex items-center gap-1.5 rounded-full border px-2.5 py-0.5 text-[10px] font-medium",
        toneClass,
        className
      )}
    >
      <Clock className="h-3 w-3 shrink-0" aria-hidden="true" />
      <span>{resolution.freshnessLabel}</span>
      {ageLabel ? <span className="opacity-80">· {ageLabel}</span> : null}
    </span>
  );
}

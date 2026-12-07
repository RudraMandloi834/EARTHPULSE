"use client";

import React, { useState } from "react";
import {
  Activity,
  Flame,
  AlertTriangle,
  ChevronDown,
  ChevronUp,
  ShieldCheck,
  Clock,
  Sparkles,
} from "lucide-react";
import { EventSummaryDto, SourceStatusDto } from "@/lib/api";
import { Badge } from "@/components/ui/Badge";

interface GlobalSituationSummaryProps {
  summary: EventSummaryDto | null;
  sources?: SourceStatusDto[] | null;
  isApiConnected?: boolean | null;
}

export function GlobalSituationSummary({
  summary,
  sources,
  isApiConnected,
}: GlobalSituationSummaryProps) {
  const [isExpanded, setIsExpanded] = useState<boolean>(false);

  if (!summary) return null;

  // Compute latest data sync time
  let lastSyncText = "Up to date";
  if (sources && sources.length > 0) {
    const successTimes = sources
      .map((s) => (s.lastSuccessAt ? new Date(s.lastSuccessAt).getTime() : 0))
      .filter((t) => t > 0);
    if (successTimes.length > 0) {
      const latestMs = Math.max(...successTimes);
      const diffMinutes = Math.floor((Date.now() - latestMs) / 60000);
      lastSyncText =
        diffMinutes <= 1
          ? "Just now"
          : diffMinutes < 60
          ? `${diffMinutes}m ago`
          : `${Math.floor(diffMinutes / 60)}h ago`;
    }
  }

  const hasCritical = summary.criticalCount > 0;
  const hasHigh = summary.highCount > 0;

  return (
    <div
      className="absolute top-3 left-1/2 -translate-x-1/2 z-20 w-auto max-w-2xl px-3 pointer-events-none"
      aria-label="Global Event Overview"
    >
      <div className="ep-gradient-border pointer-events-auto flex flex-col rounded-xl border border-[#26344A] bg-[#080D18]/90 backdrop-blur-md shadow-xl transition-all duration-300">
        {/* Compact Summary Bar */}
        <div className="flex items-center gap-2 sm:gap-3 px-3 py-1.5 text-xs">
          {/* Earthquakes past 24h */}
          <div
            className="flex items-center gap-1.5 text-[#F4F7FF]"
            title="M2.5+ Earthquakes in past 24 hours"
          >
            <Activity className="h-3.5 w-3.5 text-[#38BDF8]" />
            <span className="font-semibold text-[#F4F7FF]">{summary.earthquakes24hCount}</span>
            <span className="text-[11px] text-[#A5B2C8] hidden sm:inline">Earthquakes (24h)</span>
          </div>

          <span className="text-[#26344A]">·</span>

          {/* Active Disasters */}
          <div
            className="flex items-center gap-1.5 text-[#F4F7FF]"
            title="Active natural disasters and hazards"
          >
            <Flame className="h-3.5 w-3.5 text-[#FBBF24]" />
            <span className="font-semibold text-[#F4F7FF]">{summary.activeDisastersCount}</span>
            <span className="text-[11px] text-[#A5B2C8] hidden sm:inline">Hazards</span>
          </div>

          <span className="text-[#26344A]">·</span>

          {/* Highest Priority Alert */}
          <div className="flex items-center">
            {hasCritical ? (
              <Badge variant="critical" className="gap-1 text-[10px] px-2 py-0.5 normal-case font-medium">
                <span className="relative flex h-1.5 w-1.5">
                  <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-pulse-critical opacity-75"></span>
                  <span className="relative inline-flex rounded-full h-1.5 w-1.5 bg-pulse-critical"></span>
                </span>
                <span>{summary.criticalCount} Critical</span>
              </Badge>
            ) : hasHigh ? (
              <Badge variant="warning" className="gap-1 text-[10px] px-2 py-0.5 normal-case font-medium">
                <AlertTriangle className="h-3 w-3" />
                <span>{summary.highCount} High Priority</span>
              </Badge>
            ) : (
              <Badge variant="success" className="gap-1 text-[10px] px-2 py-0.5 normal-case font-medium">
                <ShieldCheck className="h-3 w-3" />
                <span className="hidden sm:inline">Normal Conditions</span>
              </Badge>
            )}
          </div>

          {/* Expand Details Button */}
          <button
            onClick={() => setIsExpanded(!isExpanded)}
            aria-expanded={isExpanded}
            aria-label={isExpanded ? "Collapse overview" : "Expand overview breakdown"}
            className="flex items-center gap-0.5 rounded p-0.5 text-slate-secondary hover:text-pulse-cyan hover:bg-midnight-elevated transition-colors ml-1 focus:outline-none"
          >
            {isExpanded ? <ChevronUp className="h-3.5 w-3.5" /> : <ChevronDown className="h-3.5 w-3.5" />}
          </button>
        </div>

        {/* Expandable Breakdown Drawer */}
        {isExpanded && (
          <div className="border-t border-midnight-subtle/80 p-3 transition-all duration-300">
            <div className="grid grid-cols-2 gap-2 sm:grid-cols-4 text-xs">
              <div className="flex flex-col rounded-lg border border-midnight-subtle bg-midnight-surface/60 p-2">
                <span className="text-[10px] text-slate-muted">Total Events</span>
                <span className="mt-0.5 font-mono text-sm font-bold text-slate-primary">
                  {summary.totalEvents}
                </span>
                <span className="text-[10px] text-slate-secondary">
                  {summary.realEventsCount} confirmed
                </span>
              </div>

              <div className="flex flex-col rounded-lg border border-midnight-subtle bg-midnight-surface/60 p-2">
                <span className="text-[10px] text-slate-muted">Priority Breakdown</span>
                <div className="mt-0.5 flex items-center gap-1 font-mono text-xs font-semibold">
                  <span className="text-pulse-critical">{summary.criticalCount}C</span>
                  <span className="text-slate-muted">/</span>
                  <span className="text-pulse-warning">{summary.highCount}H</span>
                  <span className="text-slate-muted">/</span>
                  <span className="text-pulse-cyan">{summary.mediumCount}M</span>
                  <span className="text-slate-muted">/</span>
                  <span className="text-slate-secondary">{summary.lowCount}L</span>
                </div>
                <span className="text-[10px] text-slate-secondary">
                  Critical to Low
                </span>
              </div>

              <div className="flex flex-col rounded-lg border border-midnight-subtle bg-midnight-surface/60 p-2">
                <span className="text-[10px] text-slate-muted">Latest Update</span>
                <span className="mt-0.5 font-mono text-[11px] font-medium text-slate-primary truncate">
                  {summary.latestEventTime
                    ? new Date(summary.latestEventTime).toLocaleDateString(undefined, {
                        month: "short",
                        day: "numeric",
                        hour: "2-digit",
                        minute: "2-digit",
                        timeZone: "UTC",
                      }) + " UTC"
                    : "Live"}
                </span>
                <span className="text-[10px] text-slate-secondary">Recorded time</span>
              </div>

              <div className="flex flex-col rounded-lg border border-midnight-subtle bg-midnight-surface/60 p-2">
                <span className="text-[10px] text-slate-muted">Source Feed Sync</span>
                <div className="mt-0.5 flex items-center gap-1 text-[11px] text-pulse-cyan font-mono">
                  <Clock className="h-3 w-3" />
                  <span>{lastSyncText}</span>
                </div>
                <span className="text-[10px] text-slate-secondary">
                  Authoritative feeds
                </span>
              </div>
            </div>
          </div>
        )}
      </div>
    </div>
  );
}

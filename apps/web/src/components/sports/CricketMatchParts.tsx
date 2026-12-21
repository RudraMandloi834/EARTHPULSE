"use client";

import { useState } from "react";
import { cn } from "@/lib/utils";
import type { CricketTeam } from "@/features/sports/cricketTypes";
import { getTeamLabel, isSafeHttpUrl } from "@/features/sports/cricketUtils";

/** Shared status treatments so the home hero and Match Centre agree. */
export const CRICKET_STATUS_STYLES: Record<string, string> = {
  LIVE: "border-[#34D399]/40 bg-[#052E24]/80 text-[#6EE7B7]",
  "Stale live": "border-[#FBBF24]/40 bg-[#2A1E05]/85 text-[#FCD34D]",
  "Innings break": "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
  "Rain delay": "border-[#38BDF8]/35 bg-[#06202E]/80 text-[#7DD3FC]",
  Delayed: "border-[#38BDF8]/35 bg-[#06202E]/80 text-[#7DD3FC]",
  Interrupted: "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
  Lunch: "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
  Tea: "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
  Stumps: "border-[#8B5CF6]/35 bg-[#1B1035]/80 text-[#C4B5FD]",
  Upcoming: "border-white/15 bg-black/45 text-[#DCE5F5]",
  "Awaiting provider update": "border-[#FBBF24]/35 bg-[#2A1E05]/85 text-[#FCD34D]",
  Result: "border-[#8B5CF6]/35 bg-[#16122E]/85 text-[#DDD6FE]",
  "No result": "border-white/20 bg-[#0F172A]/85 text-[#CBD5E1]",
  "No Result": "border-white/20 bg-[#0F172A]/85 text-[#CBD5E1]",
  Abandoned: "border-[#F87171]/35 bg-[#2A0B0B]/80 text-[#FCA5A5]",
  Cancelled: "border-[#F87171]/35 bg-[#2A0B0B]/80 text-[#FCA5A5]",
  Postponed: "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
  "Status unavailable": "border-white/15 bg-[#0F172A]/80 text-[#94A3B8]",
  STALE: "border-[#FBBF24]/35 bg-[#2A1E05]/85 text-[#FCD34D]",
};

export function MatchStatusPill({
  label,
  live = false,
  testId,
  className,
}: {
  label: string;
  live?: boolean;
  testId?: string;
  className?: string;
}) {
  return (
    <span
      data-testid={testId}
      className={cn(
        "inline-flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.14em] backdrop-blur",
        CRICKET_STATUS_STYLES[label] ?? "border-white/15 bg-black/40 text-[#DCE5F5]",
        className
      )}
    >
      {live ? (
        <span className="ep-live-dot h-1.5 w-1.5 rounded-full bg-current" aria-hidden="true" />
      ) : null}
      {label}
    </span>
  );
}

const MONOGRAM_STYLES = [
  "from-[#3B82F6]/25 to-[#1D4ED8]/5 text-[#BFDBFE]",
  "from-[#38BDF8]/25 to-[#0E7490]/5 text-[#BAE6FD]",
  "from-[#34D399]/20 to-[#047857]/5 text-[#A7F3D0]",
  "from-[#F472D0]/20 to-[#9D174D]/5 text-[#FBCFE8]",
  "from-[#FBBF24]/20 to-[#B45309]/5 text-[#FDE68A]",
  "from-[#F87171]/20 to-[#991B1B]/5 text-[#FECACA]",
];

export function TeamMonogram({
  team,
  index = 0,
  className,
}: {
  team: CricketTeam;
  index?: number;
  className?: string;
}) {
  const label = getTeamLabel(team);
  const shortName = typeof team?.shortName === "string" ? team.shortName.trim() : "";
  const source = shortName || label;
  const compact = source.replace(/[^a-zA-Z0-9]/g, "").toUpperCase();
  const initials = (compact || "?").slice(0, shortName ? 4 : 3);
  const rawColor = typeof team?.color === "string" ? team.color.trim() : "";
  const realColor = /^#[0-9a-fA-F]{6}$/.test(rawColor) ? rawColor : null;
  const safeLogo = isSafeHttpUrl(team?.logoUrl) ? (team.logoUrl as string) : null;
  const [logoFailed, setLogoFailed] = useState(false);

  return (
    <span
      aria-hidden="true"
      className={cn(
        "relative flex h-11 w-11 shrink-0 items-center justify-center overflow-hidden rounded-full border bg-gradient-to-br text-[11px] font-bold tracking-wide shadow-[inset_0_1px_0_rgba(255,255,255,0.08)]",
        MONOGRAM_STYLES[index % MONOGRAM_STYLES.length],
        className
      )}
      style={
        realColor
          ? {
              backgroundColor: `${realColor}24`,
              borderColor: `${realColor}66`,
              color: "#F4F7FF",
            }
          : undefined
      }
    >
      {safeLogo && !logoFailed ? (
        // Team logos render only when the normalized API genuinely provides a safe URL.
        // eslint-disable-next-line @next/next/no-img-element
        <img
          src={safeLogo}
          alt=""
          loading="lazy"
          decoding="async"
          className="h-full w-full object-contain p-1.5"
          onError={() => setLogoFailed(true)}
        />
      ) : (
        initials
      )}
    </span>
  );
}

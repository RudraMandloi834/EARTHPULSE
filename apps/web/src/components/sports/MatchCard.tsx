"use client";

import { memo, useEffect, useRef, useState } from "react";
import Link from "next/link";
import { ArrowUpRight, CalendarDays, MapPin } from "lucide-react";
import { cn } from "@/lib/utils";
import type { CricketMatch, CricketTeam } from "@/features/sports/cricketTypes";
import {
  formatMatchDate,
  formatMatchDateTime,
  formatMatchTime,
  formatVenueLocalDateTime,
  getAggregateScoreDisplay,
  getInningsScoreDisplay,
  getLivePhaseLabel,
  getMatchScorecardAvailabilityState,
  getMatchTitle,
  getTeamLabel,
  getVerifiedResultText,
  findTeamInnings,
  isActiveCricketStatus,
  isCompletedResultStatus,
  isOverdueScheduledMatch,
  isTerminalCricketStatus,
  resolveMatchDisplayTimeOptions,
  resolveMatchStatus,
} from "@/features/sports/cricketUtils";
import { CricketImageBackground } from "./CricketImageBackground";

const STATUS_BADGE_STYLES: Record<string, string> = {
  LIVE: "border-[#34D399]/40 bg-[#052E24]/80 text-[#6EE7B7]",
  "Innings break": "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
  "Rain delay": "border-[#38BDF8]/35 bg-[#06202E]/80 text-[#7DD3FC]",
  Delayed: "border-[#38BDF8]/35 bg-[#06202E]/80 text-[#7DD3FC]",
  Interrupted: "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
  Lunch: "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
  Tea: "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
  Stumps: "border-[#8B5CF6]/35 bg-[#1B1035]/80 text-[#C4B5FD]",
  Upcoming: "border-white/15 bg-black/45 text-[#DCE5F5]",
  "Awaiting provider update": "border-[#FBBF24]/35 bg-[#2A1E05]/85 text-[#FCD34D]",
  Result: "border-white/15 bg-black/45 text-[#DCE5F5]",
  Abandoned: "border-[#F87171]/35 bg-[#2A0B0B]/80 text-[#FCA5A5]",
  Cancelled: "border-[#F87171]/35 bg-[#2A0B0B]/80 text-[#FCA5A5]",
  Postponed: "border-[#FBBF24]/35 bg-[#2A1E05]/80 text-[#FCD34D]",
};

const TEAM_MARK_STYLES = [
  "from-[#3B82F6]/25 to-[#1D4ED8]/5 text-[#BFDBFE]",
  "from-[#38BDF8]/25 to-[#0E7490]/5 text-[#BAE6FD]",
  "from-[#34D399]/20 to-[#047857]/5 text-[#A7F3D0]",
  "from-[#F472D0]/20 to-[#9D174D]/5 text-[#FBCFE8]",
  "from-[#FBBF24]/20 to-[#B45309]/5 text-[#FDE68A]",
  "from-[#F87171]/20 to-[#991B1B]/5 text-[#FECACA]",
];

function safeText(value: unknown): string {
  return typeof value === "string" ? value.trim() : "";
}

function initialsFor(team: CricketTeam, label: string): string {
  const short = safeText(team?.shortName);
  const source = short || label;
  const compact = source.replace(/[^a-zA-Z0-9]/g, "").toUpperCase();
  return (compact || "—").slice(0, short ? 4 : 3);
}

function TeamMark({ team, index }: { team: CricketTeam; index: number }) {
  const label = getTeamLabel(team);
  const initials = initialsFor(team, label);
  const rawColor = safeText(team.color);
  const realColor = /^#[0-9a-fA-F]{6}$/.test(rawColor) ? rawColor : null;

  return (
    <span
      aria-hidden="true"
      className={cn(
        "flex h-10 w-10 shrink-0 items-center justify-center rounded-full border bg-gradient-to-br text-[11px] font-bold tracking-wide shadow-[inset_0_1px_0_rgba(255,255,255,0.08)]",
        TEAM_MARK_STYLES[index % TEAM_MARK_STYLES.length]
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
      {initials}
    </span>
  );
}

function TeamRow({
  match,
  team,
  index,
}: {
  match: CricketMatch;
  team: CricketTeam;
  index: number;
}) {
  const innings = findTeamInnings(match, team);
  const score = getInningsScoreDisplay(innings);
  const label = getTeamLabel(team);
  const shortName = safeText(team?.shortName);
  const showShortName = Boolean(shortName) && shortName.toLowerCase() !== label.toLowerCase();

  return (
    <div className="flex items-center gap-3 py-1.5">
      <TeamMark team={team} index={index} />
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-semibold text-[#F4F7FF]" title={label || undefined}>
          {label || "Team name unavailable"}
        </p>
        {showShortName ? (
          <p className="truncate text-[10px] font-medium uppercase tracking-[0.18em] text-[#7C8CA8]">
            {shortName}
          </p>
        ) : null}
      </div>
      {score ? (
        <div className="shrink-0 text-right">
          <p className="text-lg font-semibold tabular-nums leading-tight text-[#F4F7FF]">
            {score.main}
          </p>
          {score.detail ? (
            <p className="text-[10px] tabular-nums text-[#7C8CA8]">{score.detail}</p>
          ) : null}
        </div>
      ) : innings ? (
        <p className="shrink-0 text-[11px] font-medium text-[#7C8CA8]">Score n/a</p>
      ) : null}
    </div>
  );
}

function StatusPill({ label, live, testId }: { label: string; live: boolean; testId: string }) {
  return (
    <span
      data-testid={testId}
      className={cn(
        "inline-flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.14em] backdrop-blur",
        STATUS_BADGE_STYLES[label] ?? "border-white/15 bg-black/40 text-[#DCE5F5]"
      )}
    >
      {live ? (
        <span className="ep-live-dot h-1.5 w-1.5 rounded-full bg-current" aria-hidden="true" />
      ) : null}
      {label}
    </span>
  );
}

interface MatchCardProps {
  match: CricketMatch;
  scorecardDegraded?: boolean;
  isStale?: boolean;
}

function MatchCardComponent({
  match,
  scorecardDegraded = false,
  isStale = false,
}: MatchCardProps) {
  const phaseLabel = getLivePhaseLabel(match);
  const teams = (Array.isArray(match.teams) ? match.teams : []).filter(
    (team) => getTeamLabel(team).length > 0
  );
  const detailHref = `/sports/cricket/${match.id}`;
  const aggregateScore = getAggregateScoreDisplay(match.score, teams);
  const hasTeamScore = teams.some((team) =>
    Boolean(getInningsScoreDisplay(findTeamInnings(match, team)))
  );
  const resultText = getVerifiedResultText(match);
  const effectiveStatus = resolveMatchStatus(match);
  const isOverdue = isOverdueScheduledMatch(match);
  const timeOptions = resolveMatchDisplayTimeOptions(match);
  const scheduledDateLabel = formatMatchDate(match.scheduledAt, timeOptions);
  const scheduledTimeLabel = formatMatchTime(match.scheduledAt, timeOptions);
  const actualStartLabel = match.actualStartAt
    ? formatMatchDateTime(match.actualStartAt, timeOptions)
    : null;
  const hasActualStart = Boolean(actualStartLabel && actualStartLabel !== "Time not available");
  const venueLocalLabel = formatVenueLocalDateTime(
    match.actualStartAt ?? match.scheduledAt,
    match.venueTimezone
  );
  const isLive = isActiveCricketStatus(effectiveStatus);
  const isStaleLive = isLive && (isStale || scorecardDegraded);
  const badgeLabel = isOverdue
    ? "Awaiting provider update"
    : isStaleLive
      ? "Stale live"
      : phaseLabel;
  const isCompleted = isTerminalCricketStatus(effectiveStatus);
  const isResultOutcome = isCompletedResultStatus(effectiveStatus);
  const scorecardState = getMatchScorecardAvailabilityState(
    match,
    scorecardDegraded ? { degraded: true, unavailableProviders: ["upstream"] } : null
  );
  const format = safeText(match.format);
  const series = safeText(match.series) || "Cricket";

  // A genuine score change (SSE/poll) briefly highlights the scoreboard.
  const scoreKey = [
    safeText(match.score?.overs),
    match.score?.total,
    match.score?.wickets,
    match.score?.homeScore,
    match.score?.awayScore,
    ...(Array.isArray(match.innings) ? match.innings : []).map(
      (innings) => `${safeText(innings.teamName)}:${innings.runs}/${innings.wickets}:${safeText(innings.overs)}`
    ),
  ].join("|");
  const previousScoreKey = useRef(scoreKey);
  const [scoreFlash, setScoreFlash] = useState(false);

  useEffect(() => {
    if (previousScoreKey.current === scoreKey) return;
    previousScoreKey.current = scoreKey;
    if (!isLive) {
      setScoreFlash(false);
      return;
    }
    setScoreFlash(true);
    const timer = window.setTimeout(() => setScoreFlash(false), 1400);
    return () => window.clearTimeout(timer);
  }, [scoreKey, isLive]);

  const resultTone =
    effectiveStatus === "COMPLETED"
      ? "border-[#8B5CF6]/25 bg-[#8B5CF6]/[0.08] text-[#DDD6FE]"
      : isCompleted
        ? "border-[#F87171]/25 bg-[#F87171]/[0.07] text-[#FCA5A5]"
        : "border-[#34D399]/20 bg-[#34D399]/[0.06] text-[#D1FAE5]";

  return (
    <Link
      href={detailHref}
      data-testid={`match-card-${match.id}`}
      aria-label={`Open match centre for ${getMatchTitle(match)}`}
      className="group relative flex h-full flex-col overflow-hidden rounded-[22px] border border-white/[0.075] bg-[linear-gradient(162deg,#0B1220_0%,#080E19_60%,#070C15_100%)] shadow-[0_22px_60px_-46px_rgba(0,0,0,0.95)] transition-[transform,border-color,box-shadow] duration-300 hover:-translate-y-1 hover:border-[#38BDF8]/40 hover:shadow-[0_30px_74px_-38px_rgba(56,189,248,0.32)] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transform-none motion-reduce:transition-none"
    >
      <div className="relative h-[126px] shrink-0 overflow-hidden sm:h-[136px]">
        <CricketImageBackground
          seed={`match:${match.id}`}
          testId={`match-card-image-${match.id}`}
          className="scale-[1.03] opacity-[0.52] saturate-[0.8] transition-transform duration-700 group-hover:scale-[1.08] motion-reduce:transition-none"
        />
        <span
          aria-hidden="true"
          className="pointer-events-none absolute inset-0 bg-[linear-gradient(180deg,rgba(5,7,17,0.3)_0%,rgba(7,12,21,0.55)_52%,rgba(7,12,21,0.97)_100%)]"
        />
        <span
          aria-hidden="true"
          className="absolute inset-x-5 top-0 h-px bg-gradient-to-r from-transparent via-[#38BDF8]/55 to-transparent"
        />
        <div className="relative flex items-start justify-between gap-2 p-3.5">
          <div className="flex min-w-0 items-center gap-2">
            {format ? (
              <span className="shrink-0 rounded-md border border-white/15 bg-black/35 px-1.5 py-0.5 text-[9px] font-semibold uppercase tracking-[0.16em] text-[#DCE5F5] backdrop-blur">
                {format}
              </span>
            ) : null}
            <p className="truncate text-[10px] font-semibold uppercase tracking-[0.18em] text-[#A5B2C8]">
              {series}
            </p>
          </div>
          <StatusPill label={badgeLabel} live={isLive && !isStaleLive} testId={`match-card-status-${match.id}`} />
        </div>
      </div>

      <div className="relative flex flex-1 flex-col px-4 pb-3.5 pt-1 sm:px-5">
        {teams.length > 0 ? (
          <div className="divide-y divide-white/[0.055]">
            {teams.map((team, index) => (
              <TeamRow key={`${getTeamLabel(team)}-${index}`} match={match} team={team} index={index} />
            ))}
          </div>
        ) : (
          <p className="text-sm text-[#7C8CA8]">Team details are not available.</p>
        )}

        {aggregateScore && !hasTeamScore ? (
          <div
            data-testid={`match-card-score-${match.id}`}
            className={cn(
              "mt-3 rounded-2xl border border-white/[0.08] bg-white/[0.025] px-3.5 py-2.5",
              scoreFlash && "ep-score-flash"
            )}
          >
            <div className="flex items-baseline justify-between gap-2">
              <p className="text-2xl font-semibold tabular-nums tracking-tight text-[#BAE6FD]">
                {aggregateScore.main}
              </p>
              {aggregateScore.detail ? (
                <p className="text-[11px] tabular-nums text-[#A5B2C8]">{aggregateScore.detail}</p>
              ) : null}
            </div>
            {resultText ? (
              <p className="mt-1 line-clamp-2 text-xs leading-relaxed text-[#A5B2C8]">{resultText}</p>
            ) : null}
          </div>
        ) : hasTeamScore && resultText ? (
          <p
            className={cn(
              "mt-3 rounded-xl border px-3 py-2 text-xs leading-relaxed",
              resultTone,
              scoreFlash && "ep-score-flash"
            )}
          >
            {resultText}
          </p>
        ) : !aggregateScore && isOverdue ? (
          <p className="mt-2 text-xs text-[#FCD34D]/90" data-testid={`match-card-overdue-${match.id}`}>
            Status unconfirmed — awaiting provider update
          </p>
        ) : !aggregateScore && effectiveStatus === "SCHEDULED" ? (
          <p className="mt-2 text-xs text-[#7C8CA8]">Yet to begin</p>
        ) : !aggregateScore ? (
          <p className="mt-2 text-xs text-[#7C8CA8]">Score not available</p>
        ) : null}
      </div>

      <div className="relative mt-auto flex items-center justify-between gap-3 border-t border-white/[0.06] px-4 py-3 text-[11px] text-[#7C8CA8] sm:px-5">
        <div className="flex min-w-0 flex-wrap items-center gap-x-3 gap-y-1">
          <span className="inline-flex items-center gap-1">
            <CalendarDays className="h-3 w-3 shrink-0" aria-hidden="true" />
            {isCompleted
              ? scheduledDateLabel
              : `${scheduledDateLabel} · ${scheduledTimeLabel}`}
          </span>
          {hasActualStart ? (
            <span
              data-testid={`match-card-actual-start-${match.id}`}
              className="inline-flex items-center gap-1"
            >
              Started {actualStartLabel}
            </span>
          ) : null}
          {venueLocalLabel ? (
            <span
              data-testid={`match-card-venue-local-${match.id}`}
              className="inline-flex min-w-0 items-center gap-1"
            >
              {venueLocalLabel}
            </span>
          ) : null}
          {safeText(match.venue) ? (
            <span className="inline-flex min-w-0 items-center gap-1">
              <MapPin className="h-3 w-3 shrink-0" aria-hidden="true" />
              <span className="truncate">{safeText(match.venue)}</span>
            </span>
          ) : null}
          {isCompleted ? (
            <span
              data-testid={`match-card-scorecard-state-${match.id}`}
              className={cn(
                "text-[10px] font-medium",
                scorecardState.kind === "FULL"
                  ? "text-[#6EE7B7]"
                  : scorecardState.kind === "UPDATING"
                    ? "text-[#7DD3FC]"
                    : scorecardState.kind === "SUMMARY_ONLY"
                      ? "text-[#BAE6FD]"
                      : scorecardState.kind === "TEMPORARILY_UNAVAILABLE"
                        ? "text-[#FCD34D]"
                        : isResultOutcome
                          ? "text-[#7C8CA8]"
                          : "text-[#7C8CA8]"
              )}
            >
              {scorecardState.label}
            </span>
          ) : null}
        </div>
        <span
          data-testid={`match-card-link-${match.id}`}
          className="inline-flex shrink-0 items-center gap-1 rounded-full border border-white/12 px-2.5 py-1.5 text-[11px] font-semibold text-[#BAE6FD] transition-colors group-hover:border-[#38BDF8]/50 group-hover:bg-[#38BDF8]/10 group-hover:text-[#E0F2FE]"
        >
          Match centre
          <ArrowUpRight className="h-3 w-3" aria-hidden="true" />
        </span>
      </div>
    </Link>
  );
}

/**
 * Memoized so an SSE update for one match does not re-render every other card.
 * The parent only replaces the affected match object.
 */
export const MatchCard = memo(MatchCardComponent);

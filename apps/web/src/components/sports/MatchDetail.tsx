"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import {
  Activity,
  AlertTriangle,
  ArrowLeft,
  ArrowUpRight,
  CalendarDays,
  ClipboardList,
  MapPin,
  Radio,
  Trophy,
  Users,
  WifiOff,
} from "lucide-react";
import { cn } from "@/lib/utils";
import {
  CRICKET_CENTRE_PATH,
  CRICKET_COMMENTARY_UNAVAILABLE_TEXT,
  CRICKET_OVER_BY_OVER_UNAVAILABLE_TEXT,
  CRICKET_PLAYING_XI_UNAVAILABLE_TEXT,
  CRICKET_SCORECARD_DETAIL_GAP_TEXT,
  CRICKET_SCORECARD_UNAVAILABLE_TEXT,
  CRICKET_SCORE_GRAPH_UNAVAILABLE_TEXT,
} from "@/features/sports/cricketConstants";
import {
  fetchCricketMatch,
  fetchCricketPlayerSquads,
  fetchCricketScorecard,
} from "@/features/sports/cricketApi";
import type { CricketApiFailure } from "@/features/sports/cricketApi";
import type {
  CricketBattingEntry,
  CricketBowlingEntry,
  CricketDataStatus,
  CricketInnings,
  CricketMatch,
  CricketMatchDetail,
  CricketScoreState,
  CricketScorecard,
  CricketSquad,
  CricketSquadPlayer,
  CricketSquadTeam,
  CricketTeam,
  ScorecardAvailabilityKind,
} from "@/features/sports/cricketTypes";
import { applyCricketEvent } from "@/features/sports/cricketSse";
import { useCricketEvents } from "@/features/sports/useCricketEvents";
import {
  combineCricketDataStatus,
  describeCricketDataState,
  describeCricketFailure,
  extractMatchPlayerPerformances,
  extractMatchSquads,
  findTeamInnings,
  formatBattingStyle,
  formatBowlingStyle,
  formatMatchDateOrNull,
  formatMatchDateTimeOrNull,
  formatMatchTimeOrNull,
  formatVenueLocalDateTime,
  formatScoreLine,
  getAggregateScoreDisplay,
  getVerifiedResultText,
  getBattingRunBars,
  getBowlingWicketBars,
  getConfirmedOvers,
  getInningsOrdinal,
  getInningsScoreDisplay,
  getInningsTeamLabel,
  getInningsTotalBars,
  getLivePhaseLabel,
  getMatchScorecardAvailabilityState,
  getMatchTitle,
  getSquadSourceLabel,
  getTeamLabel,
  isActiveCricketStatus,
  isConfirmedPlayingXi,
  isOverdueScheduledMatch,
  isSafeHttpUrl,
  isScorecardAvailable,
  markRecoveredSseStatus,
  resolveMatchDisplayTimeOptions,
  resolveMatchStatus,
  resolveScorecardInnings,
  resolveUnifiedCricketDataState,
} from "@/features/sports/cricketUtils";
import type {
  MatchPlayerBar,
  MatchSquad,
  MatchSquadPlayer,
  TeamMatchPerformances,
} from "@/features/sports/cricketUtils";
import { MatchDetailSkeleton } from "./Skeleton";
import { SportsHeader } from "./SportsHeader";
import { CricketImageBackground } from "./CricketImageBackground";
import { MatchStatusPill, TeamMonogram } from "./CricketMatchParts";
import { CricketFreshnessBadge } from "./CricketFreshnessBadge";

type MatchSectionId =
  | "summary"
  | "live"
  | "scorecard"
  | "squads"
  | "overs"
  | "graphs"
  | "match-info"
  | "series";

const MATCH_SECTIONS: Array<{ id: MatchSectionId; label: string }> = [
  { id: "summary", label: "Overview" },
  { id: "live", label: "Live" },
  { id: "scorecard", label: "Scorecard" },
  { id: "squads", label: "Squads" },
  { id: "overs", label: "Overs" },
  { id: "graphs", label: "Graphs" },
  { id: "match-info", label: "Match Info" },
  { id: "series", label: "Series" },
];

interface MatchDetailProps {
  matchId: string;
}

function BackLink() {
  return (
    <Link
      href={CRICKET_CENTRE_PATH}
      data-testid="match-detail-back-link"
      className="inline-flex min-h-[44px] items-center gap-1.5 rounded-full px-2 text-sm font-medium text-[#7DD3FC] transition-colors hover:text-[#E0F2FE] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none"
    >
      <ArrowLeft className="h-4 w-4" aria-hidden="true" />
      Cricket Centre
    </Link>
  );
}

function safeTeamColor(value: string | null | undefined): string | null {
  return typeof value === "string" && /^#[0-9a-fA-F]{6}$/.test(value.trim()) ? value.trim() : null;
}

function safeText(value: unknown): string {
  return typeof value === "string" ? value.trim() : "";
}

function safeValue(value: string | number | null | undefined): string | null {
  if (value === null || value === undefined) return null;
  if (typeof value === "string") return value.trim().length > 0 ? value.trim() : null;
  return String(value);
}

function buildPlayerHref(
  playerName: string | null | undefined,
  playerId: string | null | undefined,
  matchId: string
): string | null {
  const cleanName = safeText(playerName);
  const cleanId = safeText(playerId);
  const identifier = cleanId || cleanName;
  if (!identifier) {
    return null;
  }
  const params = new URLSearchParams();
  if (safeText(matchId)) {
    params.set("matchId", safeText(matchId));
  }
  if (cleanName) {
    params.set("name", cleanName);
  }
  const query = params.toString();
  return `${CRICKET_CENTRE_PATH}/players/${encodeURIComponent(identifier)}${query ? `?${query}` : ""}`;
}

function PlayerNameLink({
  name,
  playerId,
  matchId,
  testId,
}: {
  name: string;
  playerId?: string | null;
  matchId: string;
  testId: string;
}) {
  const href = buildPlayerHref(name, playerId, matchId);
  if (!href) {
    return <span className="font-medium text-[#F4F7FF]">{name}</span>;
  }
  return (
    <Link
      href={href}
      data-testid={testId}
      className="inline-flex min-h-[28px] items-center rounded font-medium text-[#F4F7FF] underline decoration-white/20 underline-offset-4 transition-colors hover:text-[#7DD3FC] hover:decoration-[#38BDF8] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none"
    >
      {name}
    </Link>
  );
}

function formatInningsTotal(innings: CricketInnings): string | null {
  if (typeof innings.runs !== "number" || !Number.isFinite(innings.runs) || innings.runs < 0) {
    return null;
  }
  if (
    typeof innings.wickets === "number" &&
    Number.isFinite(innings.wickets) &&
    innings.wickets >= 0 &&
    innings.wickets <= 10
  ) {
    return `${innings.runs}/${innings.wickets}`;
  }
  return `${innings.runs}`;
}

function scrollBehavior(): ScrollBehavior {
  if (typeof window === "undefined" || !window.matchMedia) return "auto";
  return window.matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth";
}

function SectionHeading({
  id,
  eyebrow,
  title,
  description,
}: {
  id: MatchSectionId;
  eyebrow: string;
  title: string;
  description?: string;
}) {
  return (
    <div className="mb-4">
      <p className="text-[10px] font-semibold uppercase tracking-[0.26em] text-[#38BDF8]">
        {eyebrow}
      </p>
      <h2
        id={`match-heading-${id}`}
        className="mt-1 font-serif text-2xl font-normal tracking-tight text-[#F4F7FF] sm:text-3xl"
      >
        {title}
      </h2>
      {description ? (
        <p className="mt-1.5 max-w-2xl text-xs leading-relaxed text-[#7C8CA8]">{description}</p>
      ) : null}
    </div>
  );
}

function DetailSection({
  id,
  eyebrow,
  title,
  description,
  children,
  testId,
}: {
  id: MatchSectionId;
  eyebrow: string;
  title: string;
  description?: string;
  children: React.ReactNode;
  testId?: string;
}) {
  return (
    <section
      id={`match-section-${id}`}
      data-testid={testId}
      aria-labelledby={`match-heading-${id}`}
      className="scroll-mt-24 border-t border-white/[0.06] py-8 first:border-t-0 first:pt-2"
    >
      <SectionHeading id={id} title={title} eyebrow={eyebrow} description={description} />
      {children}
    </section>
  );
}

function AnchorNav({
  sections,
  active,
  onNavigate,
  sseStatus,
  onRetry,
}: {
  sections: Array<{ id: MatchSectionId; label: string }>;
  active: MatchSectionId;
  onNavigate: (id: MatchSectionId) => void;
  sseStatus: ReturnType<typeof useCricketEvents>["status"];
  onRetry: () => void;
}) {
  const connected = sseStatus === "connected";
  return (
    <nav
      data-testid="match-detail-tabs"
      aria-label="Match centre sections"
      className="sticky top-0 z-30 -mx-4 border-y border-white/[0.06] bg-[#050711]/92 px-4 backdrop-blur-xl sm:-mx-6 sm:px-6 xl:-mx-8 xl:px-8"
    >
      <div className="mx-auto flex max-w-[1400px] items-center gap-2 py-2">
        <ul className="no-scrollbar flex min-w-0 flex-1 gap-1 overflow-x-auto">
          {sections.map((section) => {
            const selected = section.id === active;
            return (
              <li key={section.id} className="shrink-0">
                <a
                  href={`#match-section-${section.id}`}
                  aria-current={selected ? "location" : undefined}
                  data-testid={`match-detail-anchor-${section.id}`}
                  onClick={() => onNavigate(section.id)}
                  className={cn(
                    "inline-flex min-h-[40px] items-center rounded-full px-3 text-[11px] font-semibold uppercase tracking-[0.12em] transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none sm:min-h-[36px]",
                    selected
                      ? "bg-[#38BDF8]/14 text-[#BAE6FD]"
                      : "text-[#8A99B2] hover:bg-white/[0.04] hover:text-[#E6EEFB]"
                  )}
                >
                  {section.label}
                </a>
              </li>
            );
          })}
        </ul>
        <span
          data-testid="match-detail-sse-status"
          role="status"
          aria-live="polite"
          className={cn(
            "hidden shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] font-medium lg:inline-flex",
            connected
              ? "border-[#10B981]/35 bg-[#10B981]/[0.08] text-[#6EE7B7]"
              : "border-[#FBBF24]/35 bg-[#FBBF24]/[0.07] text-[#FCD34D]"
          )}
        >
          {connected ? (
            <Radio className="h-3 w-3" aria-hidden="true" />
          ) : (
            <WifiOff className="h-3 w-3" aria-hidden="true" />
          )}
          {connected ? "Live updates" : "Reconnecting"}
          {sseStatus === "polling" || sseStatus === "unavailable" ? (
            <button
              type="button"
              onClick={onRetry}
              className="ml-1 rounded-full border border-current/40 px-1.5 text-[9px] uppercase tracking-wide focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
            >
              Retry
            </button>
          ) : null}
        </span>
      </div>
    </nav>
  );
}

function HeroTeam({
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
    <div className="flex items-center gap-3">
      <TeamMonogram team={team} index={index} className="h-12 w-12 text-xs" />
      <div className="min-w-0 flex-1">
        <p className="truncate text-base font-semibold text-[#F4F7FF]">{label}</p>
        {showShortName ? (
          <p className="truncate text-[10px] font-medium uppercase tracking-[0.18em] text-[#7C8CA8]">
            {shortName}
          </p>
        ) : null}
      </div>
      {score ? (
        <div className="shrink-0 text-right">
          <p className="text-2xl font-semibold leading-none tabular-nums text-[#F4F7FF] sm:text-3xl">
            {score.main}
          </p>
          {score.detail ? (
            <p className="mt-1 text-[10px] tabular-nums text-[#A5B2C8]">{score.detail}</p>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}

function InningsTotalRow({ innings, index }: { innings: CricketInnings; index: number }) {
  const overs = getConfirmedOvers(innings.overs);
  const total = formatInningsTotal(innings);
  if (!total && !overs) return null;
  return (
    <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/[0.06] py-3 first:border-t-0 first:pt-0">
      <div className="flex min-w-0 items-center gap-3">
        <span className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#7C8CA8]">
          Inns {getInningsOrdinal(innings, index)}
        </span>
        <span className="truncate text-sm font-semibold text-[#F4F7FF]">
          {getInningsTeamLabel(innings, index)}
        </span>
      </div>
      <p className="flex items-baseline gap-2 text-right">
        {total ? (
          <span className="text-lg font-semibold tabular-nums text-[#BAE6FD]">{total}</span>
        ) : null}
        {overs ? (
          <span className="text-[11px] tabular-nums text-[#7C8CA8]">{overs} ov</span>
        ) : null}
      </p>
    </div>
  );
}

export function LiveStateList({ states }: { states: CricketScoreState[] }) {
  if (states.length === 0) return null;
  return (
    <div
      data-testid="match-detail-live-state"
      className="rounded-2xl border border-white/[0.075] bg-white/[0.02] p-4 sm:p-5"
    >
      <h3 className="flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-[0.2em] text-[#7C8CA8]">
        <Activity className="h-3.5 w-3.5 text-[#34D399]" aria-hidden="true" />
        Match situation
      </h3>
      <ul className="mt-3 space-y-2 text-sm">
        {states.map((state, index) => {
          const ordinal =
            typeof state.inningsNumber === "number" &&
            Number.isFinite(state.inningsNumber) &&
            state.inningsNumber > 0
              ? state.inningsNumber
              : index + 1;
          const dlsTarget =
            typeof state.dlsTarget === "number" && Number.isFinite(state.dlsTarget)
              ? state.dlsTarget
              : null;
          const battingTeam = safeText(state.battingTeam);
          const resultMethod = safeText(state.resultMethod);
          const matchPhase = safeText(state.matchPhase);
          return (
            <li
              key={`${state.inningsId}-${index}`}
              className="flex flex-wrap items-center justify-between gap-2 border-t border-white/[0.06] pt-2 first:border-t-0 first:pt-0"
            >
              <span className="font-medium text-[#F4F7FF]">
                Innings {ordinal}:{" "}
                {state.runs === null ? (
                  <span className="text-[#A5B2C8]">Awaiting verified score</span>
                ) : (
                  <>
                    {state.wickets === null
                      ? `${state.runs}`
                      : `${state.runs}/${state.wickets}`}
                    {state.overs ? ` · ${state.overs} overs` : ""}
                    {battingTeam ? ` · ${battingTeam} batting` : ""}
                  </>
                )}
              </span>
              <span className="flex flex-wrap gap-2 text-xs text-[#A5B2C8]">
                {state.runRate ? (
                  <span className="rounded-full border border-white/10 px-2 py-0.5">
                    RR {state.runRate}
                  </span>
                ) : null}
                {state.target !== null ? (
                  <span className="rounded-full border border-white/10 px-2 py-0.5">
                    Target {state.target}
                  </span>
                ) : null}
                {dlsTarget !== null ? (
                  <span className="rounded-full border border-white/10 px-2 py-0.5">
                    DLS target {dlsTarget}
                  </span>
                ) : null}
                {state.requiredRunRate ? (
                  <span className="rounded-full border border-white/10 px-2 py-0.5">
                    Required RR {state.requiredRunRate}
                  </span>
                ) : null}
                {resultMethod ? (
                  <span className="rounded-full border border-white/10 px-2 py-0.5">
                    {resultMethod}
                  </span>
                ) : null}
                {matchPhase ? (
                  <span className="rounded-full border border-white/10 px-2 py-0.5">
                    Phase {matchPhase}
                  </span>
                ) : null}
              </span>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

function BattingTable({
  innings,
  index,
  matchId,
}: {
  innings: CricketInnings;
  index: number;
  matchId: string;
}) {
  const rows: CricketBattingEntry[] = Array.isArray(innings.batting) ? innings.batting : [];
  const overs = getConfirmedOvers(innings.overs);

  return (
    <article
      data-testid={`match-batting-innings-${index + 1}`}
      className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5"
    >
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h3 className="text-sm font-semibold text-[#F4F7FF]">
          {getInningsTeamLabel(innings, index)}
          <span className="ml-2 text-[10px] font-medium uppercase tracking-[0.16em] text-[#7C8CA8]">
            Innings {getInningsOrdinal(innings, index)}
          </span>
        </h3>
        <p className="text-xs tabular-nums text-[#7C8CA8]">
          {formatInningsTotal(innings)}
          {overs ? ` · ${overs} ov` : ""}
        </p>
      </div>

      {rows.length > 0 ? (
        <div className="mt-3 overflow-x-auto">
          <table className="w-full min-w-[680px] text-sm">
            <thead>
              <tr className="text-left text-[10px] uppercase tracking-[0.12em] text-[#7C8CA8]">
                <th scope="col" className="pb-2 pr-4 font-medium">Batter</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">R</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">B</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">4s</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">6s</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">SR</th>
                <th scope="col" className="pb-2 font-medium">Dismissal</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((entry, entryIndex) => (
                <tr key={`${entry.player}-${entryIndex}`} className="border-t border-white/[0.055]">
                  <td className="py-2.5 pr-4 font-medium text-[#F4F7FF]">
                    <PlayerNameLink
                      name={entry.player}
                      playerId={entry.playerId}
                      matchId={matchId}
                      testId="scorecard-batting-player-link"
                    />
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#F4F7FF]">
                    {safeValue(entry.runs)}
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#DCE5F5]">
                    {safeValue(entry.balls)}
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#DCE5F5]">
                    {safeValue(entry.fours)}
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#DCE5F5]">
                    {safeValue(entry.sixes)}
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#A5B2C8]">
                    {safeValue(entry.strikeRate)}
                  </td>
                  <td className="py-2.5 text-[#A5B2C8]">{safeValue(entry.dismissal)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p className="mt-3 text-xs text-[#7C8CA8]">
          No verified batting figures supplied for this innings.
        </p>
      )}
    </article>
  );
}

function BowlingTable({
  innings,
  index,
  matchId,
}: {
  innings: CricketInnings;
  index: number;
  matchId: string;
}) {
  const rows: CricketBowlingEntry[] = Array.isArray(innings.bowling) ? innings.bowling : [];

  return (
    <article
      data-testid={`match-bowling-innings-${index + 1}`}
      className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5"
    >
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h3 className="text-sm font-semibold text-[#F4F7FF]">
          {getInningsTeamLabel(innings, index)}
          <span className="ml-2 text-[10px] font-medium uppercase tracking-[0.16em] text-[#7C8CA8]">
            Innings {getInningsOrdinal(innings, index)}
          </span>
        </h3>
        <p className="text-[11px] uppercase tracking-[0.16em] text-[#7C8CA8]">Bowling figures</p>
      </div>

      {rows.length > 0 ? (
        <div className="mt-3 overflow-x-auto">
          <table className="w-full min-w-[640px] text-sm">
            <thead>
              <tr className="text-left text-[10px] uppercase tracking-[0.12em] text-[#7C8CA8]">
                <th scope="col" className="pb-2 pr-4 font-medium">Bowler</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">O</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">M</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">R</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">W</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">Econ</th>
                <th scope="col" className="pb-2 pr-4 text-right font-medium">Wd</th>
                <th scope="col" className="pb-2 text-right font-medium">Nb</th>
              </tr>
            </thead>
            <tbody>
              {rows.map((entry, entryIndex) => (
                <tr key={`${entry.player}-${entryIndex}`} className="border-t border-white/[0.055]">
                  <td className="py-2.5 pr-4 font-medium text-[#F4F7FF]">
                    <PlayerNameLink
                      name={entry.player}
                      playerId={entry.playerId}
                      matchId={matchId}
                      testId="scorecard-bowling-player-link"
                    />
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#DCE5F5]">
                    {safeValue(entry.overs)}
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#DCE5F5]">
                    {safeValue(entry.maidens)}
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#DCE5F5]">
                    {safeValue(entry.runs)}
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums font-semibold text-[#F4F7FF]">
                    {safeValue(entry.wickets)}
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#A5B2C8]">
                    {safeValue(entry.economy)}
                  </td>
                  <td className="py-2.5 pr-4 text-right tabular-nums text-[#A5B2C8]">
                    {safeValue(entry.wides)}
                  </td>
                  <td className="py-2.5 text-right tabular-nums text-[#A5B2C8]">
                    {safeValue(entry.noBalls)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ) : (
        <p className="mt-3 text-xs text-[#7C8CA8]">
          No verified bowling figures supplied for this innings.
        </p>
      )}
    </article>
  );
}

function ExtrasCard({ innings, index }: { innings: CricketInnings; index: number }) {
  const extras = innings.extras;
  const fow = Array.isArray(innings.fallOfWickets) ? innings.fallOfWickets : [];
  const partnerships = Array.isArray(innings.partnerships) ? innings.partnerships : [];
  const hasExtras = Boolean(extras) && typeof extras?.total === "number";
  const extraParts = extras
    ? ([
        ["b", extras.byes],
        ["lb", extras.legByes],
        ["w", extras.wides],
        ["nb", extras.noBalls],
        ["p", extras.penalty],
      ] as Array<[string, number | null | undefined]>)
        .map(([label, value]) => (safeValue(value) !== null ? `${label} ${value}` : null))
        .filter(Boolean)
    : [];
  const hasFow = fow.some(
    (item) => item && (safeValue(item.score) || safeText(item.player) || safeValue(item.overs))
  );
  const partnershipsRenderable = partnerships.filter(
    (partnership) =>
      partnership &&
      (safeText(partnership.batterOne) ||
        safeText(partnership.batterTwo) ||
        safeValue(partnership.runs) !== null)
  );
  if (!hasExtras && !hasFow && partnershipsRenderable.length === 0) return null;

  return (
    <article
      data-testid={`match-detail-innings-${index + 1}`}
      className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5"
    >
      <h3 className="text-sm font-semibold text-[#F4F7FF]">
        {getInningsTeamLabel(innings, index)} · Innings {getInningsOrdinal(innings, index)}
      </h3>

      {hasExtras && extras ? (
        <p className="mt-3 rounded-xl border border-white/[0.06] bg-white/[0.02] px-3 py-2 text-xs text-[#A5B2C8]">
          <span className="font-semibold text-[#F4F7FF]">Extras {extras.total}</span>
          {extraParts.length > 0 ? (
            <span className="ml-2">{extraParts.join(" · ")}</span>
          ) : null}
        </p>
      ) : null}

      {hasFow ? (
        <div className="mt-3">
          <h4 className="text-[10px] font-semibold uppercase tracking-[0.18em] text-[#7C8CA8]">
            Fall of wickets
          </h4>
          <p className="mt-1.5 text-xs leading-relaxed text-[#A5B2C8]">
            {fow
              .map((item, idx) => {
                if (!item) return null;
                const wk = item.wicketNumber ?? idx + 1;
                const sc = safeValue(item.score);
                const pl = safeText(item.player);
                const ov = safeText(item.overs);
                const detail = [pl, ov ? `${ov} ov` : null].filter(Boolean).join(", ");
                return `${wk}${sc ? `-${sc}` : ""}${detail ? ` (${detail})` : ""}`;
              })
              .filter(Boolean)
              .join(" · ")}
          </p>
        </div>
      ) : null}

      {partnershipsRenderable.length > 0 ? (
        <div className="mt-3">
          <h4 className="text-[10px] font-semibold uppercase tracking-[0.18em] text-[#7C8CA8]">
            Partnerships
          </h4>
          <ul className="mt-1.5 space-y-1 text-xs text-[#A5B2C8]">
            {partnershipsRenderable.map((partnership, idx) => {
              const b1 = safeText(partnership.batterOne);
              const b2 = safeText(partnership.batterTwo);
              const runs = safeValue(partnership.runs);
              const nameLine = [b1, b2].filter(Boolean).join(" & ");
              return (
                <li key={idx} className="flex flex-wrap justify-between gap-2">
                  {nameLine ? <span>{nameLine}</span> : <span />}
                  {runs !== null || typeof partnership.balls === "number" ? (
                    <span className="tabular-nums text-[#F4F7FF]">
                      {runs !== null ? `${runs} runs` : ""}
                      {typeof partnership.balls === "number"
                        ? `${runs !== null ? " " : ""}(${partnership.balls} balls)`
                        : ""}
                    </span>
                  ) : null}
                </li>
              );
            })}
          </ul>
        </div>
      ) : null}
    </article>
  );
}

function availabilityNote(
  kind: ScorecardAvailabilityKind,
  availability: CricketScorecard["availability"] | undefined
): string {
  if (availability === "NOT_STARTED") {
    return "This match has not started yet. Verified scorecard details will appear once play begins.";
  }
  switch (kind) {
    case "UPDATING":
      return "Detailed scorecard figures are still being updated by the connected cricket source.";
    case "TEMPORARILY_UNAVAILABLE":
      return "The detailed scorecard is temporarily unavailable. Any stored summary or cached data is shown safely.";
    case "UNSUPPORTED_PROVIDER":
      return "Detailed player batting and bowling figures are not provided by the available source for this fixture.";
    case "SUMMARY_ONLY":
      return CRICKET_SCORECARD_UNAVAILABLE_TEXT;
    default:
      return CRICKET_SCORECARD_UNAVAILABLE_TEXT;
  }
}

function scorecardStateTone(kind: ScorecardAvailabilityKind): string {
  switch (kind) {
    case "FULL":
      return "border-[#34D399]/35 bg-[#34D399]/10 text-[#6EE7B7]";
    case "UPDATING":
      return "border-[#38BDF8]/35 bg-[#38BDF8]/10 text-[#7DD3FC]";
    case "SUMMARY_ONLY":
      return "border-[#8B5CF6]/35 bg-[#8B5CF6]/10 text-[#DDD6FE]";
    case "TEMPORARILY_UNAVAILABLE":
      return "border-[#FBBF24]/35 bg-[#FBBF24]/10 text-[#FCD34D]";
    case "UNSUPPORTED_PROVIDER":
    default:
      return "border-white/15 bg-white/[0.04] text-[#A5B2C8]";
  }
}

function SectionPlaceholder({ children }: { children: React.ReactNode }) {
  return (
    <div className="rounded-[22px] border border-dashed border-white/10 bg-white/[0.02] px-5 py-6 text-sm text-[#A5B2C8]">
      {children}
    </div>
  );
}

function ScorecardSection({
  innings,
  available,
  availability,
  scorecardState,
  failure,
  summary,
  matchId,
  hasExtrasDetail,
}: {
  innings: CricketInnings[];
  available: boolean;
  availability?: CricketScorecard["availability"];
  scorecardState: { kind: ScorecardAvailabilityKind; label: string };
  failure: CricketApiFailure | null;
  summary?: string | null;
  matchId: string;
  hasExtrasDetail: boolean;
}) {
  if (!available) {
    const primaryNote = availabilityNote(scorecardState.kind, availability);
    return (
      <div
        data-testid="match-detail-scorecard-unavailable"
        className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-5 sm:p-6"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span
            data-testid="match-detail-scorecard-state-badge"
            className={cn(
              "inline-flex items-center rounded-full border px-2.5 py-0.5 text-[10px] font-semibold uppercase tracking-[0.14em]",
              scorecardStateTone(scorecardState.kind)
            )}
          >
            {scorecardState.label}
          </span>
        </div>
        {summary ? (
          <p
            data-testid="match-detail-scorecard-summary"
            className="mt-3 rounded-xl border border-[#38BDF8]/25 bg-[#38BDF8]/[0.07] px-3 py-2 text-sm text-[#DCE5F5]"
          >
            {summary}
          </p>
        ) : null}
        <p className="mt-3 text-sm text-[#A5B2C8]">{primaryNote}</p>
        {primaryNote !== CRICKET_SCORECARD_UNAVAILABLE_TEXT ? (
          <p className="sr-only">{CRICKET_SCORECARD_UNAVAILABLE_TEXT}</p>
        ) : null}
        {summary ? (
          <p className="mt-2 text-xs leading-relaxed text-[#7C8CA8]">
            Detailed batting and bowling figures are not available for this match. The team score
            and result above are shown exactly as supplied by the connected cricket data.
          </p>
        ) : null}
        {failure ? (
          <p className="mt-2 text-xs text-[#FBBF24]">
            {describeCricketFailure(failure.code, failure.message)}
          </p>
        ) : null}
      </div>
    );
  }

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <span
          data-testid="match-detail-scorecard-state-badge"
          className={cn(
            "inline-flex items-center rounded-full border px-2.5 py-0.5 text-[10px] font-semibold uppercase tracking-[0.14em]",
            scorecardStateTone(scorecardState.kind)
          )}
        >
          {scorecardState.label}
        </span>
      </div>
      {summary ? (
        <p
          data-testid="match-detail-scorecard-summary"
          className="rounded-xl border border-[#38BDF8]/25 bg-[#38BDF8]/[0.07] px-3 py-2 text-sm text-[#DCE5F5]"
        >
          {summary}
        </p>
      ) : null}
      <div className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5">
        <h3 className="flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-[0.2em] text-[#7C8CA8]">
          <ClipboardList className="h-3.5 w-3.5 text-[#38BDF8]" aria-hidden="true" />
          Innings totals
        </h3>
        <div className="mt-3">
          {innings.length > 0 ? (
            innings.map((item, index) => (
              <InningsTotalRow key={`${item.teamName}-${index}`} innings={item} index={index} />
            ))
          ) : (
            <p className="text-sm text-[#7C8CA8]">
              No verified innings totals supplied for this match.
            </p>
          )}
        </div>
      </div>

      {innings.length > 0 ? (
        <div className="space-y-4">
          {innings.map((item, index) => (
            <section
              key={`scorecard-${item.teamName}-${index}`}
              data-testid={`match-scorecard-innings-${index + 1}`}
              className="space-y-4"
            >
              <BattingTable innings={item} index={index} matchId={matchId} />
              <BowlingTable innings={item} index={index} matchId={matchId} />
              <ExtrasCard innings={item} index={index} />
            </section>
          ))}
        </div>
      ) : null}

      {!hasExtrasDetail ? (
        <p
          data-testid="match-scorecard-detail-gap"
          className="rounded-[22px] border border-dashed border-white/10 bg-white/[0.02] px-5 py-4 text-xs text-[#A5B2C8]"
        >
          {CRICKET_SCORECARD_DETAIL_GAP_TEXT}
        </p>
      ) : null}
    </div>
  );
}

function formatBattingCompact(entry: CricketBattingEntry | null): string | null {
  if (!entry) return null;
  const parts: string[] = [];
  if (typeof entry.runs === "number" && Number.isFinite(entry.runs)) {
    const ballsPart =
      typeof entry.balls === "number" && Number.isFinite(entry.balls) ? ` (${entry.balls}b)` : "";
    parts.push(`${entry.runs}${ballsPart}`);
  }
  const boundaries = [
    typeof entry.fours === "number" && Number.isFinite(entry.fours) ? `${entry.fours}×4` : null,
    typeof entry.sixes === "number" && Number.isFinite(entry.sixes) ? `${entry.sixes}×6` : null,
  ].filter(Boolean);
  if (boundaries.length > 0) parts.push(boundaries.join(", "));
  if (entry.strikeRate) parts.push(`SR ${entry.strikeRate}`);
  return parts.length > 0 ? parts.join(" · ") : null;
}

function formatBowlingCompact(entry: CricketBowlingEntry | null): string | null {
  if (!entry) return null;
  const hasWickets = typeof entry.wickets === "number" && Number.isFinite(entry.wickets);
  const hasRuns = typeof entry.runs === "number" && Number.isFinite(entry.runs);
  const parts: string[] = [];
  if (hasWickets && hasRuns) {
    parts.push(`${entry.wickets}/${entry.runs}`);
  } else if (hasWickets) {
    parts.push(`${entry.wickets} wkts`);
  }
  if (entry.overs) parts.push(`${entry.overs} ov`);
  if (entry.economy) parts.push(`Econ ${entry.economy}`);
  return parts.length > 0 ? parts.join(" · ") : null;
}

function PlayerPerformancesSection({
  squads,
  performances,
  matchId,
}: {
  squads: MatchSquad[];
  performances: TeamMatchPerformances[];
  matchId: string;
}) {
  const performanceFor = (team: string, playerName: string) => {
    const teamKey = safeText(team).toLowerCase();
    const nameKey = safeText(playerName).toLowerCase();
    for (const group of performances) {
      if (safeText(group.team).toLowerCase() !== teamKey) continue;
      const player = group.players.find((item) => safeText(item.name).toLowerCase() === nameKey);
      if (player) return player;
    }
    return null;
  };

  return (
    <div className="space-y-3">
      <p className="text-xs leading-relaxed text-[#7C8CA8]">
        Squads are derived only from participants listed in the verified scorecard. A confirmed
        playing XI is not published by the connected cricket data source.
      </p>
      <div className="grid gap-4 md:grid-cols-2">
        {squads.map((squad) => (
          <div
            key={squad.team || squad.players[0]?.name}
            data-testid={`match-squad-${safeText(squad.team).toLowerCase().replace(/[^a-z0-9]+/g, "-") || "team"}`}
            className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5"
          >
            <h3 className="flex items-center gap-1.5 text-sm font-semibold text-[#F4F7FF]">
              <Users className="h-3.5 w-3.5 text-[#38BDF8]" aria-hidden="true" />
              {safeText(squad.team)}
            </h3>
            <ul className="mt-3 divide-y divide-white/[0.055]">
              {squad.players.map((player: MatchSquadPlayer) => {
                const perf = performanceFor(squad.team, player.name);
                const batLine = formatBattingCompact(perf?.batting ?? null);
                const bowlLine = formatBowlingCompact(perf?.bowling ?? null);
                const perfParts = [
                  batLine ? `Bat ${batLine}` : null,
                  bowlLine ? `Bowl ${bowlLine}` : null,
                ].filter(Boolean);
                const roles = [
                  player.appearedAsBatter ? "Batting card" : null,
                  player.appearedAsBowler ? "Bowling card" : null,
                ].filter(Boolean);

                return (
                  <li
                    key={`${squad.team}-${player.playerId ?? player.name}`}
                    className="flex flex-wrap items-center justify-between gap-2 py-2.5 first:pt-0 last:pb-0"
                  >
                    <div className="min-w-0">
                      <PlayerNameLink
                        name={player.name}
                        playerId={player.playerId}
                        matchId={matchId}
                        testId="squad-player-link"
                      />
                      {perf?.batting?.dismissal ? (
                        <p className="text-[11px] text-[#7C8CA8]">{perf.batting.dismissal}</p>
                      ) : null}
                      {roles.length > 0 ? (
                        <p className="text-[10px] uppercase tracking-[0.12em] text-[#5F708C]">
                          {roles.join(" · ")}
                        </p>
                      ) : null}
                    </div>
                    {perfParts.length > 0 ? (
                      <p className="text-right text-xs tabular-nums text-[#C8D2E2]">
                        {perfParts.join(" · ")}
                      </p>
                    ) : null}
                  </li>
                );
              })}
            </ul>
          </div>
        ))}
      </div>
    </div>
  );
}

/**
 * Neutral player avatar.
 *
 * No connected cricket source publishes player photographs, so Earthpulse
 * renders a monogram instead of a fabricated portrait.
 */
function PlayerMonogram({ name }: { name: string }) {
  const parts = safeText(name)
    .split(/\s+/)
    .filter(Boolean);
  const firstInitial = parts[0]?.[0] ?? "";
  const lastInitial = parts.length >= 2 ? (parts[parts.length - 1]?.[0] ?? "") : "";
  const initials =
    parts.length >= 2 ? `${firstInitial}${lastInitial}` : (parts[0]?.slice(0, 2) ?? "?");
  return (
    <span
      aria-hidden="true"
      data-testid="squad-player-monogram"
      className="inline-flex h-9 w-9 shrink-0 items-center justify-center rounded-full border border-white/[0.09] bg-[#0D1422] text-[11px] font-semibold uppercase tracking-wide text-[#7DD3FC]"
    >
      {initials}
    </span>
  );
}

function SquadPlayerRow({
  player,
  matchId,
}: {
  player: CricketSquadPlayer;
  matchId: string;
}) {
  const roles = Array.isArray(player.roles)
    ? player.roles.filter((role): role is string => typeof role === "string" && role.trim().length > 0)
    : [];
  const battingStyles = (Array.isArray(player.battingStyles) ? player.battingStyles : [])
    .map(formatBattingStyle)
    .filter((style): style is string => Boolean(style));
  const bowlingStyles = (Array.isArray(player.bowlingStyles) ? player.bowlingStyles : [])
    .map(formatBowlingStyle)
    .filter((style): style is string => Boolean(style));
  const markers: string[] = [];
  if (player.captain === true) markers.push("Captain");
  if (player.wicketkeeper === true) markers.push("Wicketkeeper");
  const styleLine = [...battingStyles, ...bowlingStyles].join(" · ");

  return (
    <li
      data-testid="squad-player-row"
      className="flex items-start gap-3 py-2.5 first:pt-0 last:pb-0"
    >
      <PlayerMonogram name={player.name} />
      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
          <PlayerNameLink
            name={player.name}
            playerId={player.playerId ?? player.providerPlayerId}
            matchId={matchId}
            testId="squad-player-link"
          />
          {markers.map((marker) => (
            <span
              key={marker}
              data-testid={`squad-player-marker-${marker.toLowerCase()}`}
              className="rounded-md border border-[#38BDF8]/35 bg-[#38BDF8]/10 px-1.5 py-0.5 text-[9px] font-semibold uppercase tracking-[0.12em] text-[#7DD3FC]"
            >
              {marker}
            </span>
          ))}
        </div>
        {roles.length > 0 ? (
          <p className="mt-0.5 text-[10px] uppercase tracking-[0.12em] text-[#5F708C]">
            {roles.join(" · ")}
          </p>
        ) : null}
        {styleLine ? (
          <p className="mt-0.5 text-[11px] text-[#7C8CA8]">{styleLine}</p>
        ) : null}
      </div>
    </li>
  );
}

function SquadTeamPanel({ team, matchId }: { team: CricketSquadTeam; matchId: string }) {
  const players = (Array.isArray(team.players) ? team.players : []).filter(
    (player) => safeText(player?.name).length > 0
  );
  const title = safeText(team.name) || safeText(team.abbreviation);
  if (!title || players.length === 0) return null;
  const slug = title.toLowerCase().replace(/[^a-z0-9]+/g, "-") || "team";
  // Team logos are provider supplied; the monogram falls back to initials when
  // the logo is missing or cannot be loaded.
  const teamRef: CricketTeam = {
    name: title,
    shortName: safeText(team.abbreviation),
    color: null,
    logoUrl: isSafeHttpUrl(team.logo) ? team.logo : null,
  };
  return (
    <div
      data-testid={`match-squad-${slug}`}
      className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5"
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="flex items-center gap-2 text-sm font-semibold text-[#F4F7FF]">
          <TeamMonogram team={teamRef} className="h-8 w-8" />
          {title}
        </h3>
        {team.abbreviation ? (
          <span className="rounded-md border border-[#26344A] bg-[#050711]/60 px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide text-[#A5B2C8]">
            {team.abbreviation}
          </span>
        ) : null}
      </div>
      <p
        data-testid="match-squad-lineup-status"
        className="mt-1 text-[10px] uppercase tracking-[0.14em] text-[#5F708C]"
      >
        {getSquadSourceLabel(team.lineupStatus)}
      </p>
      <ul className="mt-3 divide-y divide-white/[0.055]">
        {players.map((player, index) => (
          <SquadPlayerRow
            key={`${player.playerId ?? player.providerPlayerId ?? player.name}-${index}`}
            player={player}
            matchId={matchId}
          />
        ))}
      </ul>
    </div>
  );
}

/**
 * Provider squads (the persisted match squad payload).
 *
 * The provider publishes the team squad but never splits it into a confirmed
 * playing XI and a bench, so the panel says "Match squad" and states that
 * difference instead of claiming a confirmed XI.
 */
function ProviderSquadSection({
  squad,
  matchId,
}: {
  squad: CricketSquad;
  matchId: string;
}) {
  const teams = (Array.isArray(squad.teams) ? squad.teams : []).filter(
    (team) =>
      (safeText(team?.name) || safeText(team?.abbreviation)) &&
      (Array.isArray(team?.players) ? team.players : []).some(
        (player) => safeText(player?.name).length > 0
      )
  );
  if (teams.length === 0) return null;
  const confirmed = isConfirmedPlayingXi(squad.source, squad.confirmedPlayingXi);
  return (
    <div className="space-y-3" data-testid="match-detail-provider-squads">
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-[#1B2638] bg-[#080D18]/70 px-3 py-2">
        <p className="text-[10px] uppercase tracking-[0.14em] text-[#7C8CA8]">
          <span data-testid="match-squad-source">{getSquadSourceLabel(squad.source)}</span>
          {confirmed ? " · Confirmed playing XI" : " · Playing XI not confirmed"}
        </p>
        {formatMatchDateOrNull(squad.updatedAt) ? (
          <p className="text-[10px] text-[#5F708C]">
            Squad updated {formatMatchDateOrNull(squad.updatedAt)}
          </p>
        ) : null}
      </div>
      {squad.note ? (
        <p className="text-xs leading-relaxed text-[#7C8CA8]">{squad.note}</p>
      ) : null}
      <div className="grid gap-4 md:grid-cols-2">
        {teams.map((team, index) => (
          <SquadTeamPanel
            key={`${team.teamId ?? team.name ?? "team"}-${index}`}
            team={team}
            matchId={matchId}
          />
        ))}
      </div>
    </div>
  );
}

/**
 * Squads section.
 *
 * Prefers the provider's persisted match squad. When the provider has none,
 * the scorecard-derived participants are shown and labelled honestly, and the
 * absence of a confirmed playing XI is explained.
 */
function SquadsSection({
  squad,
  squadStatus,
  squadFailure,
  fallbackSquads,
  performances,
  matchId,
}: {
  squad: CricketSquad | null;
  squadStatus: CricketDataStatus | null;
  squadFailure: CricketApiFailure | null;
  fallbackSquads: MatchSquad[];
  performances: TeamMatchPerformances[];
  matchId: string;
}) {
  const providerTeams =
    squad && Array.isArray(squad.teams)
      ? squad.teams.filter(
          (team) =>
            (safeText(team?.name) || safeText(team?.abbreviation)) &&
            (Array.isArray(team?.players) ? team.players : []).some(
              (player) => safeText(player?.name).length > 0
            )
        )
      : [];
  const hasProviderSquad = providerTeams.length > 0;
  const availability = squadStatus?.availability ?? squad?.availability ?? null;
  const isPending = !hasProviderSquad && availability === "PENDING";

  return (
    <div className="space-y-4">
      {hasProviderSquad && squad ? (
        <ProviderSquadSection squad={squad} matchId={matchId} />
      ) : fallbackSquads.length > 0 ? (
        <>
          <p
            data-testid="match-squad-unavailable-note"
            className="rounded-xl border border-[#FBBF24]/30 bg-[#FBBF24]/[0.06] px-3 py-2 text-xs leading-relaxed text-[#FCD34D]"
          >
            {isPending
              ? "The provider squad for this fixture is still being fetched."
              : `The provider has not published a squad for this fixture. The list below contains only the players who appeared in the verified scorecard. ${CRICKET_PLAYING_XI_UNAVAILABLE_TEXT}`}
          </p>
          <PlayerPerformancesSection
            squads={fallbackSquads}
            performances={performances}
            matchId={matchId}
          />
        </>
      ) : (
        <SectionPlaceholder>
          {squadFailure
            ? describeCricketFailure(squadFailure.code, squadFailure.message)
            : isPending
              ? "Squad data is being fetched from the cricket data source and is not available yet."
              : `No squad information is available for this fixture yet. ${CRICKET_PLAYING_XI_UNAVAILABLE_TEXT}`}
        </SectionPlaceholder>
      )}
    </div>
  );
}

function OversSection({ innings, matchId }: { innings: CricketInnings[]; matchId: string }) {
  return (
    <div className="space-y-4">
      <SectionPlaceholder>{CRICKET_OVER_BY_OVER_UNAVAILABLE_TEXT}</SectionPlaceholder>
      {innings.length === 0 ? (
        <SectionPlaceholder>
          No verified innings or bowler overs supplied for this match.
        </SectionPlaceholder>
      ) : (
        <div className="space-y-4">
          {innings.map((item, index) => {
            const inningsOvers = getConfirmedOvers(item.overs);
            const bowlers = (Array.isArray(item.bowling) ? item.bowling : []).filter(
              (entry) => typeof entry?.player === "string" && entry.player.trim().length > 0
            );
            return (
              <article
                key={`overs-${item.teamName}-${index}`}
                data-testid={`match-overs-innings-${index + 1}`}
                className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5"
              >
                <div className="flex flex-wrap items-baseline justify-between gap-2">
                  <h3 className="text-sm font-semibold text-[#F4F7FF]">
                    {getInningsTeamLabel(item, index)}
                    <span className="ml-2 text-[10px] font-medium uppercase tracking-[0.16em] text-[#7C8CA8]">
                      Innings {getInningsOrdinal(item, index)}
                    </span>
                  </h3>
                  {inningsOvers ? (
                    <p className="text-xs tabular-nums text-[#BAE6FD]">{inningsOvers} overs</p>
                  ) : null}
                </div>
                {bowlers.length > 0 ? (
                  <div className="mt-3 overflow-x-auto">
                    <table className="w-full min-w-[540px] text-sm">
                      <thead>
                        <tr className="text-left text-[10px] uppercase tracking-[0.12em] text-[#7C8CA8]">
                          <th scope="col" className="pb-2 pr-4 font-medium">Bowler</th>
                          <th scope="col" className="pb-2 pr-4 text-right font-medium">Overs</th>
                          <th scope="col" className="pb-2 pr-4 text-right font-medium">Maidens</th>
                          <th scope="col" className="pb-2 pr-4 text-right font-medium">Runs</th>
                          <th scope="col" className="pb-2 text-right font-medium">Wickets</th>
                        </tr>
                      </thead>
                      <tbody>
                        {bowlers.map((entry, entryIndex) => (
                          <tr
                            key={`${entry.player}-${entryIndex}`}
                            className="border-t border-white/[0.055]"
                          >
                            <td className="py-2.5 pr-4 font-medium text-[#F4F7FF]">
                              <PlayerNameLink
                                name={entry.player}
                                playerId={entry.playerId}
                                matchId={matchId}
                                testId="overs-bowler-name"
                              />
                            </td>
                            <td className="py-2.5 pr-4 text-right tabular-nums text-[#DCE5F5]">
                              {safeValue(getConfirmedOvers(entry.overs))}
                            </td>
                            <td className="py-2.5 pr-4 text-right tabular-nums text-[#DCE5F5]">
                              {safeValue(entry.maidens)}
                            </td>
                            <td className="py-2.5 pr-4 text-right tabular-nums text-[#DCE5F5]">
                              {safeValue(entry.runs)}
                            </td>
                            <td className="py-2.5 text-right tabular-nums font-semibold text-[#F4F7FF]">
                              {safeValue(entry.wickets)}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                ) : (
                  <p className="mt-3 text-xs text-[#7C8CA8]">
                    No verified bowler overs supplied for this innings.
                  </p>
                )}
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
}

function GraphBars({
  title,
  testId,
  rows,
  unit,
  matchId,
  linkTestId,
  linkPlayers = true,
}: {
  title: string;
  testId: string;
  rows: MatchPlayerBar[];
  unit: string;
  matchId: string;
  linkTestId: string;
  linkPlayers?: boolean;
}) {
  const max = Math.max(...rows.map((row) => row.value), 0);
  return (
    <div
      data-testid={testId}
      className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5"
    >
      <h3 className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#7C8CA8]">
        {title}
      </h3>
      <ul className="mt-3 space-y-2.5">
        {rows.map((row, index) => {
          const width = max > 0 ? Math.max(row.value > 0 ? 4 : 0, Math.round((row.value / max) * 100)) : 0;
          return (
            <li key={`${row.name}-${index}`} className="space-y-1">
              <div className="flex flex-wrap items-baseline justify-between gap-2 text-xs">
                <span className="min-w-0 font-medium text-[#F4F7FF]">
                  {linkPlayers ? (
                    <PlayerNameLink
                      name={row.name}
                      playerId={row.playerId}
                      matchId={matchId}
                      testId={linkTestId}
                    />
                  ) : (
                    <span>{row.name}</span>
                  )}
                  {row.team ? <span className="ml-2 text-[#7C8CA8]">{row.team}</span> : null}
                </span>
                <span className="tabular-nums text-[#BAE6FD]">
                  {row.value} {unit}
                </span>
              </div>
              <div
                aria-hidden="true"
                className="h-2 w-full overflow-hidden rounded-full bg-white/[0.05]"
              >
                <span
                  className="block h-full rounded-full bg-[linear-gradient(90deg,#38BDF8,#8B5CF6)] motion-reduce:transition-none"
                  style={{ width: `${width}%` }}
                />
              </div>
            </li>
          );
        })}
      </ul>
    </div>
  );
}

function GraphsSection({ innings, matchId }: { innings: CricketInnings[]; matchId: string }) {
  const totalBars = getInningsTotalBars(innings);
  const battingBars = getBattingRunBars(innings, 5);
  const bowlingBars = getBowlingWicketBars(innings, 5);
  const hasAny = totalBars.length > 0 || battingBars.length > 0 || bowlingBars.length > 0;

  if (!hasAny) {
    return <SectionPlaceholder>{CRICKET_SCORE_GRAPH_UNAVAILABLE_TEXT}</SectionPlaceholder>;
  }

  const inningsRows: MatchPlayerBar[] = totalBars.map((bar) => ({
    name: bar.label,
    playerId: null,
    value: bar.value,
    team: bar.detail,
  }));

  return (
    <div className="space-y-4">
      <p className="text-xs leading-relaxed text-[#7C8CA8]">
        Charts use only verified provider-confirmed figures. Missing values are omitted rather than
        estimated, and no projected scores are drawn.
      </p>
      {inningsRows.length > 0 ? (
        <GraphBars
          title="Innings totals (runs)"
          testId="match-graph-innings-totals"
          rows={inningsRows}
          unit="runs"
          matchId={matchId}
          linkTestId="graph-innings-label"
          linkPlayers={false}
        />
      ) : null}
      {battingBars.length > 0 ? (
        <GraphBars
          title="Top batting runs"
          testId="match-graph-batting"
          rows={battingBars}
          unit="runs"
          matchId={matchId}
          linkTestId="graph-batting-player-link"
        />
      ) : null}
      {bowlingBars.length > 0 ? (
        <GraphBars
          title="Top bowling wickets"
          testId="match-graph-bowling"
          rows={bowlingBars}
          unit="wickets"
          matchId={matchId}
          linkTestId="graph-bowling-player-link"
        />
      ) : null}
    </div>
  );
}

function ActivePlayers({
  activeInnings,
  activeBatters,
  activeBowler,
  matchId,
  testId,
}: {
  activeInnings: CricketInnings | null;
  activeBatters: CricketBattingEntry[];
  activeBowler: CricketBowlingEntry | null;
  matchId: string;
  testId: string;
}) {
  if (!activeInnings || (activeBatters.length === 0 && !activeBowler)) return null;
  return (
    <div
      data-testid={testId}
      className="mt-4 grid gap-3 border-t border-white/[0.06] pt-3 sm:grid-cols-2"
    >
      {activeBatters.length > 0 ? (
        <div>
          <p className="text-[10px] font-semibold uppercase tracking-[0.18em] text-[#7C8CA8]">
            Active batting
          </p>
          <ul className="mt-1.5 space-y-1 text-xs text-[#DCE5F5]">
            {activeBatters.map((batter, idx) => (
              <li key={`${batter.player}-${idx}`} className="flex justify-between gap-2">
                <PlayerNameLink
                  name={batter.player}
                  playerId={batter.playerId}
                  matchId={matchId}
                  testId="live-batting-player-link"
                />
                <span className="tabular-nums text-[#BAE6FD]">
                  {safeValue(batter.runs)}
                  {typeof batter.balls === "number" ? ` (${batter.balls}b)` : ""}
                </span>
              </li>
            ))}
          </ul>
        </div>
      ) : null}
      {activeBowler ? (
        <div>
          <p className="text-[10px] font-semibold uppercase tracking-[0.18em] text-[#7C8CA8]">
            Current bowling
          </p>
          <p className="mt-1.5 flex justify-between gap-2 text-xs text-[#DCE5F5]">
            <PlayerNameLink
              name={activeBowler.player}
              playerId={activeBowler.playerId}
              matchId={matchId}
              testId="live-bowling-player-link"
            />
            {(() => {
              const wickets = safeValue(activeBowler.wickets);
              const runs = safeValue(activeBowler.runs);
              const figures =
                wickets !== null && runs !== null
                  ? `${wickets}/${runs}`
                  : wickets !== null
                    ? `${wickets} wkts`
                    : null;
              if (!figures && !activeBowler.overs) return null;
              return (
                <span className="tabular-nums text-[#BAE6FD]">
                  {figures}
                  {activeBowler.overs ? `${figures ? " " : ""}(${activeBowler.overs} ov)` : ""}
                </span>
              );
            })()}
          </p>
        </div>
      ) : null}
    </div>
  );
}

function formatLinescore(value: CricketMatch["linescore"]): string | null {
  if (!value) return null;
  const home = Array.isArray(value.home) ? value.home.filter((n) => typeof n === "number") : [];
  const away = Array.isArray(value.away) ? value.away.filter((n) => typeof n === "number") : [];
  if (home.length === 0 && away.length === 0) return null;
  return [
    home.length > 0 ? `Home ${home.join(", ")}` : null,
    away.length > 0 ? `Away ${away.join(", ")}` : null,
  ]
    .filter(Boolean)
    .join(" · ");
}

export function MatchDetail({ matchId }: MatchDetailProps) {
  const [detail, setDetail] = useState<CricketMatchDetail | null>(null);
  const [scorecard, setScorecard] = useState<CricketScorecard | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [failure, setFailure] = useState<CricketApiFailure | null>(null);
  const [scorecardFailure, setScorecardFailure] = useState<CricketApiFailure | null>(null);
  const [detailStatus, setDetailStatus] = useState<CricketDataStatus | null>(null);
  const [scorecardStatus, setScorecardStatus] = useState<CricketDataStatus | null>(null);
  const [squad, setSquad] = useState<CricketSquad | null>(null);
  const [squadStatus, setSquadStatus] = useState<CricketDataStatus | null>(null);
  const [squadFailure, setSquadFailure] = useState<CricketApiFailure | null>(null);
  const [attempt, setAttempt] = useState(0);
  const [activeSection, setActiveSection] = useState<MatchSectionId>("summary");

  const detailRef = useRef<CricketMatchDetail | null>(null);
  detailRef.current = detail;
  const recoveryCountRef = useRef(0);
  const pendingSseRef = useRef<Parameters<typeof applyCricketEvent>[1] | null>(null);

  // The Match Centre renders the scorecard inline, so it is requested together
  // with the match. It stays a separate call so a slow scorecard never blocks
  // the hero or summary.
  const scorecardRequested = true;

  useEffect(() => {
    recoveryCountRef.current = 0;
    pendingSseRef.current = null;
  }, [matchId]);

  useEffect(() => {
    const controller = new AbortController();
    let disposed = false;
    let recoveryTimer: number | null = null;
    // Keep rendering the last known detail while a resync/retry refreshes it.
    setIsLoading(detailRef.current === null);
    if (detailRef.current === null) setFailure(null);

    const scheduleBoundedRecovery = (
      dStatus: CricketDataStatus | null,
      sStatus: CricketDataStatus | null
    ) => {
      if (disposed || recoveryCountRef.current >= 2) return;
      const shouldRecover =
        describeCricketDataState(dStatus).shouldRevalidate ||
        (sStatus !== null && describeCricketDataState(sStatus).shouldRevalidate);
      if (!shouldRecover) return;
      const delayMs = recoveryCountRef.current === 0 ? 2_500 : 6_000;
      recoveryCountRef.current += 1;
      recoveryTimer = window.setTimeout(() => {
        if (!disposed) {
          setAttempt((value) => value + 1);
        }
      }, delayMs);
    };

    void fetchCricketMatch(matchId, controller.signal, { force: attempt > 0 }).then(
      async (matchResult) => {
        if (disposed) return;

        let nextDetailStatus: CricketDataStatus | null = null;
        let shouldFetchScorecard = scorecardRequested;

        if (matchResult.ok) {
          let loadedDetail = matchResult.response.data;
          let loadedStatus = matchResult.response.dataStatus;
          const buffered = pendingSseRef.current;
          if (buffered && buffered.matchId === matchId) {
            pendingSseRef.current = null;
            const patchedMatch = applyCricketEvent([loadedDetail.match], buffered)[0] ?? loadedDetail.match;
            const patchedStates = buffered.liveState
              ? [
                  ...loadedDetail.liveState.filter((s) => s.inningsId !== buffered.liveState?.inningsId),
                  buffered.liveState,
                ]
              : loadedDetail.liveState;
            loadedDetail = { ...loadedDetail, match: patchedMatch, liveState: patchedStates };
            loadedStatus = markRecoveredSseStatus(loadedStatus, buffered.fetchedAt, buffered.fetchedAt);
          }
          const loadedMatch = loadedDetail.match;
          setDetail(loadedDetail);
          setDetailStatus(loadedStatus);
          nextDetailStatus = loadedStatus;
          setFailure(null);
          const effective = resolveMatchStatus(loadedMatch);
          if (
            isActiveCricketStatus(effective) ||
            loadedMatch.scorecardAvailable ||
            scorecardRequested
          ) {
            shouldFetchScorecard = true;
          }
        } else if (matchResult.code !== "ABORTED") {
          setFailure(matchResult);
        }

        setIsLoading(false);

        if (!shouldFetchScorecard) {
          scheduleBoundedRecovery(nextDetailStatus, null);
          return;
        }

        const scorecardResult = await fetchCricketScorecard(matchId, controller.signal, {
          force: attempt > 0,
        });
        if (disposed) return;

        let nextScorecardStatus: CricketDataStatus | null = null;
        if (scorecardResult.ok) {
          setScorecard(scorecardResult.response.data);
          setScorecardStatus(scorecardResult.response.dataStatus);
          nextScorecardStatus = scorecardResult.response.dataStatus;
          setScorecardFailure(null);
        } else if (scorecardResult.code !== "ABORTED") {
          setScorecardFailure(scorecardResult);
        }
        scheduleBoundedRecovery(nextDetailStatus, nextScorecardStatus);
      }
    );

    return () => {
      disposed = true;
      controller.abort();
      if (recoveryTimer !== null) {
        window.clearTimeout(recoveryTimer);
      }
    };
  }, [matchId, attempt, scorecardRequested]);

  // Squads come from a separate persisted endpoint so a slow or unavailable
  // squad never blocks the match hero, scorecard or live state.
  useEffect(() => {
    const controller = new AbortController();
    let disposed = false;

    void fetchCricketPlayerSquads(matchId, controller.signal, {
      force: attempt > 0,
    }).then((result) => {
      if (disposed) return;
      if (result.ok) {
        setSquad(result.response.data ?? null);
        setSquadStatus(result.response.dataStatus);
        setSquadFailure(null);
        return;
      }
      if (result.code !== "ABORTED") {
        setSquadFailure(result);
      }
    });

    return () => {
      disposed = true;
      controller.abort();
    };
  }, [matchId, attempt]);

  const handleEvent = useCallback(
    (payload: Parameters<typeof applyCricketEvent>[1]) => {
      if (payload.matchId !== matchId) return;
      if (detailRef.current === null) {
        pendingSseRef.current = payload;
        return;
      }
      setDetail((previous) => {
        if (!previous) return previous;
        const nextMatch = applyCricketEvent([previous.match], payload)[0];
        if (!nextMatch) return previous;
        const nextStates = payload.liveState
          ? [
              ...previous.liveState.filter((s) => s.inningsId !== payload.liveState?.inningsId),
              payload.liveState,
            ]
          : previous.liveState;
        return { ...previous, match: nextMatch, liveState: nextStates };
      });
      setFailure(null);
      setDetailStatus((previous) =>
        markRecoveredSseStatus(previous, payload.fetchedAt, payload.fetchedAt)
      );
      setScorecardStatus((previous) =>
        previous?.stale
          ? markRecoveredSseStatus(previous, payload.fetchedAt, payload.fetchedAt)
          : previous
      );
    },
    [matchId]
  );

  const { status: sseStatus, retryNow } = useCricketEvents({
    enabled: true,
    onEvent: handleEvent,
    onResync: () => setAttempt((value) => value + 1),
  });

  const combinedStatus = useMemo(
    () => combineCricketDataStatus([detailStatus, scorecardStatus]),
    [detailStatus, scorecardStatus]
  );

  const hasDetail = detail !== null;

  // Track the section currently in view so the sticky anchor nav stays honest.
  useEffect(() => {
    if (!hasDetail || typeof IntersectionObserver === "undefined") return;
    const nodes = MATCH_SECTIONS.map((section) =>
      document.getElementById(`match-section-${section.id}`)
    ).filter((node): node is HTMLElement => node !== null);
    if (nodes.length === 0) return;

    const observer = new IntersectionObserver(
      (entries) => {
        const visible = entries
          .filter((entry) => entry.isIntersecting)
          .sort((a, b) => a.boundingClientRect.top - b.boundingClientRect.top)[0];
        if (!visible) return;
        const id = visible.target.id.replace("match-section-", "") as MatchSectionId;
        setActiveSection(id);
      },
      { rootMargin: "-38% 0px -54% 0px", threshold: 0 }
    );
    nodes.forEach((node) => observer.observe(node));
    return () => observer.disconnect();
  }, [hasDetail]);

  if (isLoading) {
    return (
      <div className="min-h-screen bg-[#050711] text-[#F4F7FF]">
        <SportsHeader />
        <div
          data-testid="match-detail-loading"
          className="mx-auto w-full max-w-[1400px] px-4 pb-12 pt-4 sm:px-6 xl:px-8"
        >
          <BackLink />
          <div className="mt-4">
            <MatchDetailSkeleton />
          </div>
        </div>
      </div>
    );
  }

  if (!detail) {
    const notFound = failure?.code === "NOT_FOUND" || failure?.status === 404;
    return (
      <div className="min-h-screen bg-[#050711] text-[#F4F7FF]">
        <SportsHeader />
        <div className="mx-auto w-full max-w-[1400px] px-4 pb-12 pt-4 sm:px-6 xl:px-8">
          <BackLink />
          <div
            data-testid={notFound ? "match-detail-not-found" : "match-detail-error"}
            className="mt-4 rounded-[24px] border border-white/[0.075] bg-[#080E18] p-8 text-center"
          >
            <AlertTriangle className="mx-auto h-6 w-6 text-[#FBBF24]" aria-hidden="true" />
            <h2 className="mt-2 font-serif text-xl text-[#F4F7FF]">
              {notFound ? "Match not found" : "Match details are unavailable"}
            </h2>
            <p className="mx-auto mt-2 max-w-md text-sm text-[#A5B2C8]">
              {failure
                ? describeCricketFailure(failure.code, failure.message)
                : "No match data was returned by the backend."}
            </p>
            <div className="mt-4 flex flex-wrap justify-center gap-2">
              <button
                type="button"
                onClick={() => setAttempt((value) => value + 1)}
                data-testid="match-detail-retry-btn"
                className="min-h-[44px] rounded-full border border-[#38BDF8]/40 px-4 text-sm font-medium text-[#7DD3FC] transition-colors hover:bg-[#38BDF8]/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none"
              >
                Retry
              </button>
              <Link
                href={CRICKET_CENTRE_PATH}
                className="inline-flex min-h-[44px] items-center justify-center rounded-full border border-white/12 px-4 text-sm font-medium text-[#A5B2C8] transition-colors hover:text-[#F4F7FF] motion-reduce:transition-none"
              >
                Back to Cricket Centre
              </Link>
            </div>
          </div>
        </div>
      </div>
    );
  }

  const match: CricketMatch = detail.match;
  const teams = (Array.isArray(match.teams) ? match.teams : []).filter(
    (team) => getTeamLabel(team).length > 0
  );
  const phaseLabel = getLivePhaseLabel(match);
  const effectiveStatus = resolveMatchStatus(match);
  const isLive = isActiveCricketStatus(effectiveStatus);
  const isOverdue = isOverdueScheduledMatch(match);
  const badgeLabel = isOverdue ? "Awaiting provider update" : phaseLabel;
  const innings = resolveScorecardInnings(scorecard, match);
  const scorecardAvailable = isScorecardAvailable(scorecard, match);
  const scorecardState =
    scorecard?.availability === "NOT_STARTED"
      ? {
          kind:
            match.primaryProvider === "HIGHLIGHTLY"
              ? ("UNSUPPORTED_PROVIDER" as const)
              : ("UPDATING" as const),
          label:
            match.primaryProvider === "HIGHLIGHTLY"
              ? "Not provided by available provider"
              : "Awaiting match start",
        }
      : getMatchScorecardAvailabilityState(match, combinedStatus, scorecard);
  const heroMatch = innings.length > 0 ? { ...match, innings } : match;
  const effectiveStatusEnvelope = {
    ...combinedStatus,
    dataFreshness: detailStatus?.dataFreshness ?? scorecardStatus?.dataFreshness,
    availability: scorecardStatus?.availability ?? detailStatus?.availability,
  };
  const unifiedResolution = resolveUnifiedCricketDataState({
    domain: isLive ? "live" : "match",
    status: effectiveStatusEnvelope,
    hasData: Boolean(detail),
    isActiveMatch: isLive,
    failure: scorecardFailure ?? failure,
    scoreStates: detail.liveState,
  });
  const isPartialData = Boolean(detail && scorecardFailure) || unifiedResolution.isPartial;
  const lastUpdatedIso =
    unifiedResolution.lastSuccessfulAt ??
    detailStatus?.lastUpdatedAt ??
    scorecardStatus?.lastUpdatedAt ??
    combinedStatus.fetchedAt ??
    null;
  const scoreLine = formatScoreLine(match.score, match.teams);
  const aggregate = getAggregateScoreDisplay(match.score, teams);
  const hasPerTeamScore = teams.some((team) =>
    Boolean(getInningsScoreDisplay(findTeamInnings(heroMatch, team)))
  );
  const resultText = getVerifiedResultText(match) ?? "";
  const timeOptions = resolveMatchDisplayTimeOptions(match);
  const scheduledDateLabel = formatMatchDateOrNull(match.scheduledAt, timeOptions);
  const scheduledTimeLabel = formatMatchTimeOrNull(match.scheduledAt, timeOptions);
  const scheduledDateTimeLabel = formatMatchDateTimeOrNull(match.scheduledAt, timeOptions);
  const actualStartLabel = formatMatchDateTimeOrNull(match.actualStartAt, timeOptions);
  const venueLocalLabel = formatVenueLocalDateTime(
    match.actualStartAt ?? match.scheduledAt,
    match.venueTimezone
  );
  const scorecardSummary =
    [scoreLine ? `Team score: ${scoreLine}` : null, resultText || null]
      .filter(Boolean)
      .join(" · ") || null;

  const playerGroups = extractMatchPlayerPerformances(innings);
  const squads = extractMatchSquads(innings);

  const hasExtrasDetail = innings.some(
    (item) =>
      (item.extras && typeof item.extras.total === "number") ||
      (Array.isArray(item.fallOfWickets) && item.fallOfWickets.length > 0) ||
      (Array.isArray(item.partnerships) && item.partnerships.length > 0)
  );

  // Live batting & bowling excerpt (strictly from real returned innings when play is active).
  const activeInnings = isLive && innings.length > 0 ? (innings[innings.length - 1] ?? null) : null;
  const activeBatters = (activeInnings?.batting ?? [])
    .filter((entry) => typeof entry.dismissal !== "string" || /not out/i.test(entry.dismissal))
    .slice(0, 2);
  const activeBowler = (activeInnings?.bowling ?? []).slice(-1)[0] ?? null;

  const visibleSections = MATCH_SECTIONS.filter(
    (section) => section.id !== "series" || Boolean(safeText(match.series))
  );

  const handleNavigate = (id: MatchSectionId) => {
    setActiveSection(id);
    if (typeof document === "undefined") return;
    document.getElementById(`match-section-${id}`)?.scrollIntoView({
      behavior: scrollBehavior(),
      block: "start",
    });
  };

  return (
    <div data-testid="match-detail-page" className="min-h-screen bg-[#050711] text-[#F4F7FF]">
      <SportsHeader />

      <header className="relative isolate overflow-hidden border-b border-white/[0.06]">
        <div className="absolute inset-0 -z-10">
          <CricketImageBackground
            seed={`match-hero:${match.id}`}
            wide
            large
            priority
            sizes="100vw"
            quality={82}
            testId={`match-detail-header-image-${match.id}`}
            className="opacity-[0.55] saturate-[0.85]"
          />
          <span
            aria-hidden="true"
            className="absolute inset-0"
            style={{
              background:
                `linear-gradient(100deg, rgba(5,7,17,0.96) 0%, rgba(5,7,17,0.85) 48%, rgba(5,7,17,0.55) 100%),` +
                `radial-gradient(circle at 8% 0%, ${safeTeamColor(match.teams?.[0]?.color) ?? "#38BDF8"}22, transparent 46%),` +
                `radial-gradient(circle at 92% 100%, ${safeTeamColor(match.teams?.[1]?.color) ?? "#8B5CF6"}22, transparent 46%)`,
            }}
          />
          <span
            aria-hidden="true"
            className="absolute inset-x-0 bottom-0 h-24 bg-gradient-to-t from-[#050711] to-transparent"
          />
        </div>

        <div className="mx-auto w-full max-w-[1400px] px-4 pb-8 pt-4 sm:px-6 sm:pb-10 xl:px-8">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <BackLink />
            <div className="flex flex-wrap items-center gap-2 lg:hidden">
              <span
                role="status"
                aria-live="polite"
                className={cn(
                  "inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] font-medium",
                  sseStatus === "connected"
                    ? "border-[#10B981]/35 bg-[#10B981]/[0.08] text-[#6EE7B7]"
                    : "border-[#FBBF24]/35 bg-[#FBBF24]/[0.07] text-[#FCD34D]"
                )}
              >
                {sseStatus === "connected" ? (
                  <Radio className="h-3 w-3" aria-hidden="true" />
                ) : (
                  <WifiOff className="h-3 w-3" aria-hidden="true" />
                )}
                {sseStatus === "connected" ? "Live updates" : "Reconnecting"}
                {sseStatus === "polling" || sseStatus === "unavailable" ? (
                  <button
                    type="button"
                    onClick={retryNow}
                    className="ml-1 rounded-full border border-current/40 px-1.5 text-[9px] uppercase focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
                  >
                    Retry
                  </button>
                ) : null}
              </span>
            </div>
          </div>

          <div className="mt-5 grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(340px,420px)] lg:items-end">
            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-2">
                <p className="inline-flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-[0.26em] text-[#7DD3FC]">
                  <Trophy className="h-3 w-3" aria-hidden="true" />
                  {safeText(match.series) || "Cricket"}
                </p>
                {match.format ? (
                  <span className="rounded-full border border-white/12 bg-black/30 px-2 py-0.5 text-[9px] font-semibold uppercase tracking-[0.16em] text-[#C8D2E2] backdrop-blur">
                    {match.format}
                  </span>
                ) : null}
                {safeText(match.round) ? (
                  <span className="rounded-full border border-white/12 bg-black/30 px-2 py-0.5 text-[9px] font-semibold uppercase tracking-[0.16em] text-[#C8D2E2] backdrop-blur">
                    {safeText(match.round)}
                  </span>
                ) : null}
              </div>

              <h1
                data-testid="match-detail-title"
                className="mt-3 text-3xl font-semibold leading-[1.05] tracking-[-0.03em] text-[#F8FAFF] sm:text-4xl lg:text-5xl"
              >
                {getMatchTitle(match)}
              </h1>

              <div className="mt-3 flex flex-wrap items-center gap-2">
                <MatchStatusPill
                  label={badgeLabel}
                  live={isLive}
                  testId="match-detail-status-badge"
                />
                {combinedStatus.stale ? (
                  <MatchStatusPill label="STALE" testId="match-detail-stale-pill" />
                ) : null}
                {actualStartLabel ? (
                  <span className="inline-flex items-center gap-1.5 text-[11px] text-[#A5B2C8]">
                    <CalendarDays className="h-3 w-3" aria-hidden="true" />
                    {`Started ${actualStartLabel}`}
                  </span>
                ) : scheduledDateLabel || scheduledTimeLabel ? (
                  <span className="inline-flex items-center gap-1.5 text-[11px] text-[#A5B2C8]">
                    <CalendarDays className="h-3 w-3" aria-hidden="true" />
                    {`Scheduled ${scheduledDateLabel ?? ""}${
                      scheduledTimeLabel
                        ? `${scheduledDateLabel ? " · " : ""}${scheduledTimeLabel}`
                        : ""
                    }`}
                  </span>
                ) : null}
                {safeText(match.venue) ? (
                  <span className="inline-flex min-w-0 items-center gap-1.5 text-[11px] text-[#A5B2C8]">
                    <MapPin className="h-3 w-3 shrink-0" aria-hidden="true" />
                    <span className="truncate">{safeText(match.venue)}</span>
                  </span>
                ) : null}
                <CricketFreshnessBadge
                  domain={isLive ? "live" : "match"}
                  status={effectiveStatusEnvelope}
                  hasData={Boolean(detail)}
                  isActiveMatch={isLive && !combinedStatus.stale}
                  failure={scorecardFailure ?? failure}
                  scoreStates={detail.liveState}
                  variant="detail"
                  testId="match-detail-freshness"
                />
              </div>
            </div>

            <div className="rounded-[24px] border border-white/[0.12] bg-[#060B14]/72 p-4 shadow-[0_30px_90px_-46px_rgba(0,0,0,0.95)] backdrop-blur-xl sm:p-5">
              {teams.length > 0 ? (
                <div className="space-y-3">
                  {teams.slice(0, 2).map((team, index) => (
                    <HeroTeam key={`${getTeamLabel(team)}-${index}`} match={heroMatch} team={team} index={index} />
                  ))}
                </div>
              ) : null}

              {aggregate && !hasPerTeamScore ? (
                <p className="mt-3 flex items-baseline gap-2 border-t border-white/[0.07] pt-3">
                  <span className="text-2xl font-semibold tabular-nums tracking-tight text-[#BAE6FD]">
                    {aggregate.main}
                  </span>
                  {aggregate.detail ? (
                    <span className="text-[11px] tabular-nums text-[#7C8CA8]">
                      {aggregate.detail}
                    </span>
                  ) : null}
                </p>
              ) : null}

              {resultText ? (
                <p className="mt-3 border-t border-white/[0.07] pt-3 text-sm leading-relaxed text-[#DCE5F5]">
                  {resultText}
                </p>
              ) : (
                <p className="mt-3 border-t border-white/[0.07] pt-3 text-xs leading-relaxed text-[#7C8CA8]">
                  {isOverdue
                    ? "Kickoff time has passed and the connected source has not confirmed a result yet."
                    : effectiveStatus === "SCHEDULED"
                      ? "Yet to begin. Verified scores appear here once play starts."
                      : "No verified result text has been supplied for this match."}
                </p>
              )}
            </div>
          </div>
        </div>
      </header>

      <AnchorNav
        sections={visibleSections}
        active={activeSection}
        onNavigate={handleNavigate}
        sseStatus={sseStatus}
        onRetry={retryNow}
      />

      <main
        data-testid="match-detail"
        className="ep-safe-bottom mx-auto w-full max-w-[1400px] px-4 pb-12 sm:px-6 xl:px-8"
      >
        {combinedStatus.stale ? (
          <p
            role="status"
            data-testid="match-detail-stale-banner"
            className="mt-4 rounded-xl border border-[#FBBF24]/35 bg-[#FBBF24]/[0.07] px-3 py-2 text-xs text-[#FCD34D]"
          >
            Showing stored match data while live background refresh completes.
          </p>
        ) : scorecardStatus?.availability === "PENDING" ? (
          <p
            role="status"
            data-testid="match-detail-pending-banner"
            className="mt-4 rounded-xl border border-[#38BDF8]/30 bg-[#38BDF8]/[0.07] px-3 py-2 text-xs text-[#7DD3FC]"
          >
            Updating detailed scorecard in the background. New data will appear automatically.
          </p>
        ) : null}

        {failure ? (
          <p
            data-testid="match-detail-refresh-error"
            role="status"
            className="mt-3 rounded-xl border border-[#FBBF24]/35 bg-[#FBBF24]/[0.07] px-3 py-2 text-xs text-[#FCD34D]"
          >
            {describeCricketFailure(failure.code, failure.message)} Showing the last known match
            data.
          </p>
        ) : null}

        {isOverdue ? (
          <p
            role="status"
            data-testid="match-detail-overdue-banner"
            className="mt-3 rounded-xl border border-[#FBBF24]/35 bg-[#FBBF24]/[0.07] px-3 py-2 text-xs text-[#FCD34D]"
          >
            Status unconfirmed: kickoff time has passed and the connected cricket source has not
            confirmed a final result or postponement yet.
          </p>
        ) : null}

        <div className="mt-2">
          <DetailSection
            id="summary"
            eyebrow="Overview"
            title="Match summary"
            testId="match-detail-summary"
            description="Combined score, innings totals and live situation exactly as supplied by the connected cricket source."
          >
            <div className="grid gap-4 lg:grid-cols-[minmax(0,1.35fr)_minmax(0,1fr)]">
              <div className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5">
                <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#7C8CA8]">
                  Score
                </p>
                {scoreLine ? (
                  <p className="mt-1 text-3xl font-semibold tabular-nums tracking-tight text-[#BAE6FD] sm:text-4xl">
                    {scoreLine}
                  </p>
                ) : (
                  <p
                    data-testid="match-detail-score-empty"
                    className="mt-1 text-sm text-[#7C8CA8]"
                  >
                    No verified score supplied for this match.
                  </p>
                )}
                {resultText ? (
                  <p className="mt-2 max-w-2xl text-sm text-[#DCE5F5]">{resultText}</p>
                ) : null}

                {innings.length > 0 ? (
                  <div
                    data-testid="match-detail-innings-breakdown"
                    className="mt-4 border-t border-white/[0.06] pt-3"
                  >
                    {innings.map((item, index) => (
                      <InningsTotalRow key={`${item.teamName}-${index}`} innings={item} index={index} />
                    ))}
                  </div>
                ) : null}

                <ActivePlayers
                  activeInnings={activeInnings}
                  activeBatters={activeBatters}
                  activeBowler={activeBowler}
                  matchId={match.id}
                  testId="match-detail-live-players"
                />
              </div>

              <div className="space-y-4">
                <LiveStateList states={detail.liveState} />
                <div className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5">
                  <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#7C8CA8]">
                    At a glance
                  </p>
                  <dl className="mt-2 space-y-2 text-sm">
                    <div className="flex items-baseline justify-between gap-3">
                      <dt className="text-[#7C8CA8]">Status</dt>
                      <dd className="text-right font-medium text-[#F4F7FF]">{badgeLabel}</dd>
                    </div>
                    {safeText(match.format) ? (
                      <div className="flex items-baseline justify-between gap-3">
                        <dt className="text-[#7C8CA8]">Format</dt>
                        <dd className="text-right font-medium text-[#F4F7FF]">
                          {safeText(match.format)}
                        </dd>
                      </div>
                    ) : null}
                    <div className="flex items-baseline justify-between gap-3">
                      <dt className="text-[#7C8CA8]">Scorecard</dt>
                      <dd
                        data-testid="match-detail-scorecard-availability"
                        className="text-right font-medium text-[#F4F7FF]"
                      >
                        {scorecardState.label}
                      </dd>
                    </div>
                    <div className="flex items-baseline justify-between gap-3">
                      <dt className="text-[#7C8CA8]">Freshness</dt>
                      <dd className="text-right font-medium text-[#F4F7FF]">
                        {isPartialData ? "Partial data" : unifiedResolution.freshnessLabel}
                      </dd>
                    </div>
                    {lastUpdatedIso ? (
                      <div className="flex items-baseline justify-between gap-3">
                        <dt className="text-[#7C8CA8]">Last updated</dt>
                        <dd className="text-right text-xs font-medium text-[#A5B2C8]">
                          {formatMatchDateTimeOrNull(lastUpdatedIso)}
                        </dd>
                      </div>
                    ) : null}
                  </dl>
                </div>
              </div>
            </div>
          </DetailSection>

          <DetailSection
            id="live"
            eyebrow="Live"
            title="Live match situation"
            testId="match-detail-live-section"
            description="Current innings state, phase and active players supplied by the connected cricket source."
          >
            <div className="space-y-4">
              {detail.liveState.length > 0 ? (
                <LiveStateList states={detail.liveState} />
              ) : (
                <SectionPlaceholder>
                  No live innings state has been supplied for this match yet. No score or match
                  phase is estimated.
                </SectionPlaceholder>
              )}
              <div className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5">
                <dl className="grid grid-cols-1 gap-x-6 gap-y-3 text-sm sm:grid-cols-2">
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">
                      Match phase
                    </dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">{badgeLabel}</dd>
                  </div>
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">
                      Live status
                    </dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">
                      {isLive ? "Live / active" : isOverdue ? "Awaiting provider update" : "Not live"}
                    </dd>
                  </div>
                </dl>
                <ActivePlayers
                  activeInnings={activeInnings}
                  activeBatters={activeBatters}
                  activeBowler={activeBowler}
                  matchId={match.id}
                  testId="match-detail-live-section-players"
                />
                {!isLive ? (
                  <p className="mt-3 border-t border-white/[0.06] pt-3 text-xs text-[#7C8CA8]">
                    This match is not currently live. Completed and stored state is shown without
                    inferring live activity.
                  </p>
                ) : null}
              </div>
            </div>
          </DetailSection>

          <DetailSection
            id="scorecard"
            eyebrow="Full scorecard"
            title="Verified scorecard"
            description="All innings, batting and bowling figures returned by the provider. Missing values stay blank rather than estimated."
          >
            {scorecardStatus?.stale && scorecardAvailable ? (
              <p
                data-testid="match-detail-scorecard-stale"
                role="status"
                className="mb-3 rounded-xl border border-[#FBBF24]/35 bg-[#FBBF24]/[0.07] px-3 py-2 text-xs text-[#FCD34D]"
              >
                Showing stored scorecard snapshot while live refresh catches up.
              </p>
            ) : null}
            <ScorecardSection
              innings={innings}
              available={scorecardAvailable}
              availability={scorecard?.availability}
              scorecardState={scorecardState}
              failure={scorecardFailure}
              summary={scorecardSummary}
              matchId={match.id}
              hasExtrasDetail={hasExtrasDetail}
            />
          </DetailSection>

          <DetailSection
            id="squads"
            eyebrow="Squads"
            title="Team squads"
            testId="match-detail-players"
            description="Team squads exactly as published by the cricket data source. A confirmed playing XI is only shown when the provider itself marks one."
          >
            <SquadsSection
              squad={squad}
              squadStatus={squadStatus}
              squadFailure={squadFailure}
              fallbackSquads={squads}
              performances={playerGroups}
              matchId={match.id}
            />
          </DetailSection>

          <DetailSection
            id="overs"
            eyebrow="Overs"
            title="Confirmed overs"
            testId="match-detail-overs"
            description="Innings and bowler overs exactly as supplied. Ball-by-ball delivery data is not available on this data plan."
          >
            <OversSection innings={innings} matchId={match.id} />
          </DetailSection>

          <DetailSection
            id="graphs"
            eyebrow="Graphs"
            title="Verified match graphs"
            testId="match-detail-graphs"
            description="Charts drawn strictly from confirmed totals and scorecard figures; unavailable values are never interpolated."
          >
            <GraphsSection innings={innings} matchId={match.id} />
          </DetailSection>

          <DetailSection
            id="match-info"
            eyebrow="Match information"
            title="Fixture information & venue"
          >
            <div className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/80 p-4 sm:p-5">
              <dl className="grid grid-cols-1 gap-x-6 gap-y-3 text-sm sm:grid-cols-2">
                {safeText(match.series) ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">Competition</dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">{safeText(match.series)}</dd>
                  </div>
                ) : null}
                {safeText(match.format) ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">Format</dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">{safeText(match.format)}</dd>
                  </div>
                ) : null}
                {safeText(match.round) ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">Round</dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">{safeText(match.round)}</dd>
                  </div>
                ) : null}
                {safeText(match.venue) ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">Venue</dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">{safeText(match.venue)}</dd>
                  </div>
                ) : null}
                {scheduledDateTimeLabel ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">Scheduled</dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">{scheduledDateTimeLabel}</dd>
                  </div>
                ) : null}
                {actualStartLabel ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">
                      Actual start
                    </dt>
                    <dd className="mt-0.5 text-[#F4F7FF]" data-testid="match-detail-actual-start">
                      {actualStartLabel}
                    </dd>
                  </div>
                ) : null}
                {venueLocalLabel ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">
                      Venue local time
                    </dt>
                    <dd className="mt-0.5 text-[#F4F7FF]" data-testid="match-detail-venue-local">
                      {venueLocalLabel}
                    </dd>
                  </div>
                ) : null}
                <div>
                  <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">Status</dt>
                  <dd className="mt-0.5 text-[#F4F7FF]">{badgeLabel}</dd>
                </div>
                <div>
                  <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">Scorecard</dt>
                  <dd className="mt-0.5 text-[#F4F7FF]">{scorecardState.label}</dd>
                </div>
                <div>
                  <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">Data state</dt>
                  <dd className="mt-0.5 text-[#F4F7FF]">
                    {unifiedResolution.stateLabel} · {unifiedResolution.freshnessLabel}
                  </dd>
                </div>
                {lastUpdatedIso && formatMatchDateTimeOrNull(lastUpdatedIso) ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">Last synced</dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">
                      {formatMatchDateTimeOrNull(lastUpdatedIso)}
                    </dd>
                  </div>
                ) : null}
                {formatLinescore(match.linescore) ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">
                      Linescore
                    </dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">{formatLinescore(match.linescore)}</dd>
                  </div>
                ) : null}
                {unifiedResolution.providerObservedAt ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">
                      Provider observed
                    </dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">
                      {formatMatchDateTimeOrNull(unifiedResolution.providerObservedAt)}
                    </dd>
                  </div>
                ) : null}
                {unifiedResolution.checkedAt ? (
                  <div>
                    <dt className="text-[10px] uppercase tracking-[0.16em] text-[#7C8CA8]">
                      API checked
                    </dt>
                    <dd className="mt-0.5 text-[#F4F7FF]">
                      {formatMatchDateTimeOrNull(unifiedResolution.checkedAt)}
                    </dd>
                  </div>
                ) : null}
              </dl>
              <div className="mt-4 space-y-1.5 border-t border-white/[0.06] pt-3">
                <p className="text-xs text-[#7C8CA8]">{CRICKET_PLAYING_XI_UNAVAILABLE_TEXT}</p>
                <p className="text-xs text-[#7C8CA8]">{CRICKET_COMMENTARY_UNAVAILABLE_TEXT}</p>
              </div>
            </div>
          </DetailSection>

          {safeText(match.series) ? (
            <DetailSection
              id="series"
              eyebrow="Competition"
              title="Related series"
              testId="match-detail-related-series"
              description="Only the competition name supplied with this match is shown. No standings or season totals are inferred."
            >
              <Link
                href={`${CRICKET_CENTRE_PATH}?series=${encodeURIComponent(safeText(match.series))}`}
                className="group flex flex-col overflow-hidden rounded-[22px] border border-white/[0.075] bg-[#080E18] transition-colors hover:border-[#8B5CF6]/40 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 sm:flex-row"
              >
                <div className="relative h-28 shrink-0 overflow-hidden sm:h-auto sm:w-56">
                  <CricketImageBackground
                    seed={`competition:${safeText(match.series)}`}
                    className="opacity-50 saturate-[0.8] transition-transform duration-700 group-hover:scale-105 motion-reduce:transition-none"
                  />
                  <span
                    aria-hidden="true"
                    className="absolute inset-0 bg-[linear-gradient(180deg,rgba(5,7,17,0.2),rgba(8,14,24,0.9))] sm:bg-[linear-gradient(90deg,rgba(5,7,17,0.15),rgba(8,14,24,0.92))]"
                  />
                </div>
                <div className="flex flex-1 flex-wrap items-center justify-between gap-3 p-4 sm:p-5">
                  <div className="min-w-0">
                    {safeText(match.format) ? (
                      <p className="text-[10px] font-semibold uppercase tracking-[0.22em] text-[#A5B2C8]">
                        {safeText(match.format)}
                      </p>
                    ) : null}
                    <p className="mt-1 truncate text-lg font-semibold text-[#F4F7FF]">
                      {safeText(match.series)}
                    </p>
                    <p className="mt-1 text-xs text-[#7C8CA8]">
                      Open the Cricket Centre filtered to this competition.
                    </p>
                  </div>
                  <span className="inline-flex min-h-[40px] shrink-0 items-center gap-1.5 rounded-full border border-white/12 px-3.5 text-xs font-semibold text-[#BAE6FD] transition-colors group-hover:border-[#38BDF8]/45 group-hover:bg-[#38BDF8]/10">
                    View series
                    <ArrowUpRight className="h-3.5 w-3.5" aria-hidden="true" />
                  </span>
                </div>
              </Link>
            </DetailSection>
          ) : null}
        </div>
      </main>
    </div>
  );
}

"use client";

import Link from "next/link";
import React, { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  ArrowRight,
  CalendarClock,
  ChevronLeft,
  ChevronRight,
  Clock3,
  ExternalLink,
  MapPin,
  Newspaper,
  Pause,
  Play,
  Radio,
  RefreshCw,
  Trophy,
  Users,
} from "lucide-react";
import { cn } from "@/lib/utils";
import type { PersonalizedArticleDto } from "@/lib/api";
import { CRICKET_CENTRE_PATH } from "@/features/sports/cricketConstants";
import {
  fetchCricketLive,
  fetchCricketMatches,
  fetchFeaturedCricketMatch,
  type CricketApiResult,
} from "@/features/sports/cricketApi";
import {
  buildSportsSpotlightSlides,
  featuredToCricketMatch,
  resolveResultWinnerLabel,
  slideAnnouncementLabel,
  type SportsSpotlightSlide,
} from "@/features/sports/cricketSpotlight";
import {
  buildSportsIntelligenceSlides,
  createSportsSeenStore,
  resolveSportsImageUrl,
  sportsArticleSessionKey,
  sportsSlideAnnouncementLabel,
  type SportsIntelligenceSlide,
  type SportsSeenStore,
} from "@/features/sports/sportsIntelligenceSlides";
import {
  fetchSportsSpotlight,
  SPORTS_SPOTLIGHT_LIMIT,
  type SportsApiResult,
} from "@/features/sports/sportsIntelligenceApi";
import type {
  SportsNewsCard,
  SportsSpotlightFeedResponse,
} from "@/features/sports/sportsIntelligenceTypes";
import {
  combineCricketDataStatus,
  findTeamInnings,
  formatMatchDateTimeOrNull,
  formatVenueLocalDateTime,
  getAggregateScoreDisplay,
  getInningsScoreDisplay,
  getLivePhaseLabel,
  getMatchTitle,
  getProviderLabel,
  getTeamLabel,
  getVerifiedResultText,
  resolveMatchDisplayTimeOptions,
  resolveMatchStatus,
} from "@/features/sports/cricketUtils";
import {
  planFeaturedRefresh,
  ROTATION_FALLBACK_MAX_POLLS,
  ROTATION_FALLBACK_POLL_MS,
  shouldRefreshForCricketEvent,
  type FeaturedRefreshReason,
} from "@/features/sports/cricketFeaturedRotation";
import { useCricketEvents } from "@/features/sports/useCricketEvents";
import type {
  CricketBattingEntry,
  CricketBowlingEntry,
  CricketDataStatus,
  CricketFeaturedMatch,
  CricketMatch,
  CricketTeam,
} from "@/features/sports/cricketTypes";
import { CricketFreshnessBadge } from "@/components/sports/CricketFreshnessBadge";
import { CricketImageBackground } from "@/components/sports/CricketImageBackground";
import { TeamMonogram } from "@/components/sports/CricketMatchParts";
import { Skeleton } from "@/components/sports/Skeleton";
import { sanitizeNewsText } from "@/features/news/textSanitizer";
import {
  readSportsCricketSnapshot,
  readSportsFeedSnapshot,
  writeSportsCricketSnapshot,
  writeSportsFeedSnapshot,
} from "@/features/sports/sportsSpotlightCache";
import {
  nextSportsRetryDelayMs,
  SPORTS_FEED_RETRY_MAX_ATTEMPTS,
} from "@/features/sports/sportsSpotlightTiming";
import { CarouselProgressBar } from "./CarouselProgressBar";
import { useAuthoritativeRotation } from "./useAuthoritativeRotation";

/**
 * Unified homepage Sports Spotlight.
 *
 * Replaces the separate "Next Big Match" countdown and "Sports Pulse" cards
 * with a single premium carousel driven only by verified backend records:
 * live matches, the backend Featured Match selection, scheduled fixtures,
 * recent completed results, and first-party sports news already loaded by the
 * homepage.
 *
 * Data flow:
 * - `/api/v1/sports/spotlight` (ranked unified sports feed: breaking news,
 *   live matches, verified results, upcoming fixtures, trending stories)
 * - `/api/v1/cricket/matches/featured` (server-selected upcoming/live fixture)
 * - `/api/v1/cricket/live` (verified live matches)
 * - `/api/v1/cricket/matches?status=SCHEDULED` (verified upcoming fixtures)
 * - `/api/v1/cricket/matches?status=COMPLETED` (verified recent results)
 * - homepage `articles` as the fallback news source when the unified feed is
 *   unavailable
 *
 * No new external sports API is introduced, no provider request is made from
 * the browser, and there is no per-second network traffic: the countdown is a
 * local clock and cricket refreshes are event-driven and coalesced.
 */

export const SPORTS_SPOTLIGHT_ROTATION_MS = 8_000;
export const SPORTS_SPOTLIGHT_MIN_ROTATION_MS = 7_000;
export const SPORTS_SPOTLIGHT_MAX_ROTATION_MS = 9_000;

const LIVE_LIMIT = 6;
const UPCOMING_LIMIT = 6;
const RESULTS_LIMIT = 4;
const STALE_RETENTION_MS = 5 * 60_000;
const DEGRADED_REVALIDATE_DELAY_MS = 3_000;
/** Duration of the vertical-axis flip between two slides (450–650 ms). */
const SPORTS_SPOTLIGHT_Y_FLIP_MS = 550;

export interface SportsSpotlightCarouselProps {
  articles?: PersonalizedArticleDto[];
  /** Optional override for the automatic rotation cadence (7–9 seconds). */
  rotationIntervalMs?: number;
  className?: string;
}

/**
 * Every card the carousel can show: the legacy cricket slides (still used as
 * the graceful fallback) plus the five unified sports-intelligence card types
 * delivered by `/api/v1/sports/spotlight`.
 */
type SpotlightSlide = SportsSpotlightSlide | SportsIntelligenceSlide;

function clampRotationInterval(value: number | undefined): number {
  if (!Number.isFinite(value)) return SPORTS_SPOTLIGHT_ROTATION_MS;
  return Math.min(
    SPORTS_SPOTLIGHT_MAX_ROTATION_MS,
    Math.max(SPORTS_SPOTLIGHT_MIN_ROTATION_MS, value as number)
  );
}

function safeText(value: unknown): string {
  return typeof value === "string" ? value.trim() : "";
}

function statusLabel(match: CricketMatch): string {
  const resolved = resolveMatchStatus(match);
  if (resolved === "SCHEDULED") {
    return match.overdue === true ? "Awaiting provider update" : "Upcoming";
  }
  return getLivePhaseLabel(match);
}

function formatNewsTime(iso?: string | null): string | null {
  if (!iso) return null;
  const ms = Date.parse(iso);
  if (!Number.isFinite(ms)) return null;
  const diff = Date.now() - ms;
  if (diff < 60_000) return "Just now";
  const mins = Math.floor(diff / 60_000);
  if (mins < 60) return `${mins}m ago`;
  const hours = Math.floor(mins / 60);
  if (hours < 24) return `${hours}h ago`;
  const days = Math.floor(hours / 24);
  return `${days}d ago`;
}

/** Local clock only — never triggers network. Ticks independently of rotation. */
function CountdownTimer({
  scheduledAt,
  testId = "sports-spotlight-countdown",
}: {
  scheduledAt: string | null | undefined;
  testId?: string;
}) {
  const [nowMs, setNowMs] = useState<number>(() => Date.now());

  useEffect(() => {
    const tick = () => {
      if (typeof document === "undefined" || document.visibilityState !== "hidden") {
        setNowMs(Date.now());
      }
    };
    tick();
    const interval = window.setInterval(tick, 1_000);
    const onVisibility = () => {
      if (typeof document !== "undefined" && document.visibilityState === "visible") tick();
    };
    document.addEventListener("visibilitychange", onVisibility);
    window.addEventListener("focus", tick);
    return () => {
      window.clearInterval(interval);
      document.removeEventListener("visibilitychange", onVisibility);
      window.removeEventListener("focus", tick);
    };
  }, []);

  const parts = useMemo(() => {
    const targetMs = scheduledAt ? Date.parse(scheduledAt) : Number.NaN;
    if (!Number.isFinite(targetMs)) return null;
    const diffMs = targetMs - nowMs;
    if (diffMs <= 0) {
      return { days: 0, hours: 0, minutes: 0, seconds: 0, reachedZero: true };
    }
    const totalSeconds = diffMs < 1000 ? 1 : Math.floor(diffMs / 1000);
    return {
      days: Math.floor(totalSeconds / 86_400),
      hours: Math.floor((totalSeconds % 86_400) / 3_600),
      minutes: Math.floor((totalSeconds % 3_600) / 60),
      seconds: totalSeconds % 60,
      reachedZero: false,
    };
  }, [nowMs, scheduledAt]);

  if (!parts) {
    return null;
  }

  if (parts.reachedZero) {
    return (
      <p
        data-testid={`${testId}-awaiting`}
        className="rounded-lg border border-[#FBBF24]/35 bg-[#2A1E05]/75 px-2.5 py-1.5 text-xs font-semibold text-[#FCD34D]"
      >
        Awaiting verified live confirmation
      </p>
    );
  }

  const units = [
    { label: "Days", value: parts.days },
    { label: "Hrs", value: parts.hours },
    { label: "Min", value: parts.minutes },
    { label: "Sec", value: parts.seconds },
  ];

  return (
    <div
      data-testid={testId}
      role="timer"
      aria-label={`${parts.days} days ${parts.hours} hours ${parts.minutes} minutes ${parts.seconds} seconds remaining`}
      className="grid grid-cols-4 gap-1.5 sm:gap-2"
    >
      {units.map((unit) => (
        <div
          key={unit.label}
          className="flex min-w-0 flex-col items-center rounded-lg border border-white/10 bg-[#050711]/70 px-1.5 py-1 backdrop-blur-sm"
        >
          <span className="text-base font-semibold leading-none tabular-nums text-[#F4F7FF] sm:text-lg">
            {String(unit.value).padStart(2, "0")}
          </span>
          <span className="mt-0.5 text-[9px] font-medium uppercase tracking-[0.14em] text-[#7C8CA8]">
            {unit.label}
          </span>
        </div>
      ))}
    </div>
  );
}

function teamShortName(team: CricketTeam | null | undefined): string {
  return typeof team?.shortName === "string" ? team.shortName.trim() : "";
}

/** Provider-supplied per-team innings score, if the backend returned one. */
function teamInningsScore(match: CricketMatch, team: CricketTeam): string | null {
  const innings = findTeamInnings(match, team);
  const display = getInningsScoreDisplay(innings);
  return display ? display.main : null;
}

function teamOvers(match: CricketMatch, team: CricketTeam): string | null {
  const innings = findTeamInnings(match, team);
  const overs = innings && typeof innings.overs === "string" ? innings.overs.trim() : "";
  return overs || null;
}

/** A single team row with logo (only when the API supplies a safe URL) + name + optional verified score. */
function TeamRow({
  team,
  index,
  score,
  overs,
  emphasize = false,
}: {
  team: CricketTeam;
  index: number;
  score?: string | null;
  overs?: string | null;
  emphasize?: boolean;
}) {
  const name = safeText(getTeamLabel(team));
  if (!name) return null;
  const short = teamShortName(team);
  const showShort = Boolean(short) && short.toUpperCase() !== name.toUpperCase();
  return (
    <div
      data-testid={`sports-spotlight-team-row-${index}`}
      className={cn(
        "flex min-w-0 items-center gap-2.5 rounded-xl border px-2.5 py-1.5 backdrop-blur-sm",
        emphasize
          ? "border-[#38BDF8]/30 bg-[#06202E]/65"
          : "border-white/10 bg-[#050711]/55"
      )}
    >
      <TeamMonogram team={team} index={index} className="h-8 w-8 text-[11px] sm:h-9 sm:w-9" />
      <div className="min-w-0 flex-1">
        <p
          className="truncate text-sm font-semibold leading-tight text-[#F4F7FF]"
          title={name}
        >
          {name}
        </p>
        {showShort ? (
          <p className="truncate text-[10px] font-medium uppercase tracking-[0.18em] text-[#7C8CA8]">
            {short}
          </p>
        ) : null}
      </div>
      {score ? (
        <div className="shrink-0 text-right">
          <span className="font-mono text-base font-semibold leading-none tabular-nums text-[#F4F7FF] sm:text-lg">
            {score}
          </span>
          {overs ? (
            <span className="ml-1.5 align-middle text-[10px] font-medium text-[#A5B2C8]">
              {overs} ov
            </span>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}

function isWinningTeam(team: CricketTeam, winnerLabel: string | null): boolean {
  const winner = safeText(winnerLabel).toLowerCase();
  if (!winner) return false;
  return [safeText(team?.name), safeText(team?.shortName)].some(
    (label) => label.toLowerCase() === winner
  );
}

function SpotlightTeams({
  match,
  showScores = false,
  winnerLabel = null,
}: {
  match: CricketMatch;
  showScores?: boolean;
  winnerLabel?: string | null;
}) {
  const teams = (Array.isArray(match.teams) ? match.teams : [])
    .filter((team) => Boolean(safeText(getTeamLabel(team))))
    .slice(0, 2);
  if (teams.length === 0) return null;
  return (
    <div
      className={cn(
        "grid grid-cols-1 gap-1.5",
        teams.length > 1 ? "sm:grid-cols-2" : "grid-cols-1"
      )}
    >
      {teams.map((team: CricketTeam, index: number) => (
        <TeamRow
          key={`${safeText(team?.name) || safeText(team?.shortName) || "team"}-${index}`}
          team={team}
          index={index}
          score={showScores ? teamInningsScore(match, team) : null}
          overs={showScores ? teamOvers(match, team) : null}
          emphasize={isWinningTeam(team, winnerLabel)}
        />
      ))}
    </div>
  );
}

function SlideImage({ seed, className }: { seed: string; className?: string }) {
  return (
    <div aria-hidden="true" className={cn("ep-sports-slide-image absolute inset-0", className)}>
      {/* The active slide is visible straight away, so its backdrop is loaded
          eagerly (never lazy) and sized for the left rail to avoid a
          bandwidth spike or a late pop-in. */}
      <CricketImageBackground
        seed={seed}
        wide
        eager
        sizes="(max-width: 767px) 92vw, (max-width: 1439px) 40vw, 30vw"
        className="opacity-45"
      />
      <div className="absolute inset-0 bg-gradient-to-tr from-[#050711] via-[#050711]/86 to-[#0B1020]/50" />
      <div className="absolute inset-0 bg-gradient-to-t from-[#050711] via-[#050711]/40 to-transparent" />
      <div className="absolute inset-0 bg-[radial-gradient(120%_85%_at_15%_0%,rgba(56,189,248,0.14),transparent_60%)]" />
    </div>
  );
}

function slideImageSeed(slide: SpotlightSlide): string {
  if (slide.kind === "news") {
    return safeText(slide.article.clusterId) || safeText(slide.article.id) || "sports-news";
  }
  if (slide.kind === "breaking" || slide.kind === "trending") {
    return safeText(slide.news.clusterId) || safeText(slide.news.id) || "sports-news";
  }
  if (slide.kind === "other") return slide.key;
  return `match:${slide.match.id}`;
}

function SlideShell({
  slide,
  index,
  total,
  children,
}: {
  slide: SpotlightSlide;
  index: number;
  total: number;
  children: React.ReactNode;
}) {
  return (
    <article
      data-testid="sports-spotlight-slide"
      data-slide-kind={slide.kind}
      role="group"
      aria-roledescription="slide"
      aria-label={`${index + 1} of ${total}`}
      className="relative flex h-[360px] flex-col overflow-hidden rounded-2xl border border-[#26344A] bg-[#080D18] shadow-[0_26px_60px_-26px_rgba(2,6,20,0.95)] sm:h-[368px]"
    >
      <SlideImage seed={slideImageSeed(slide)} />
      <div
        aria-hidden="true"
        className="absolute inset-x-0 top-0 z-10 h-px bg-gradient-to-r from-transparent via-white/25 to-transparent"
      />
      <div className="ep-sports-slide-content relative z-10 flex h-full min-h-0 flex-1 flex-col justify-between gap-2.5 p-3.5 sm:p-5">
        {children}
      </div>
    </article>
  );
}

/**
 * Provider-supplied batters still at the crease (no dismissal recorded) from the
 * most recent innings that carries batting detail, plus that innings' batting
 * team name. Nothing is inferred: if the provider supplies no batting entries
 * the list stays empty.
 */
function currentBattingEntries(match: CricketMatch): {
  teamName: string;
  entries: CricketBattingEntry[];
} {
  const innings = Array.isArray(match.innings) ? match.innings : [];
  for (let i = innings.length - 1; i >= 0; i -= 1) {
    const batting = innings[i]?.batting;
    const list = Array.isArray(batting) ? batting : [];
    const atCrease = list.filter(
      (entry) =>
        entry &&
        typeof entry.runs === "number" &&
        Number.isFinite(entry.runs) &&
        safeText(entry.player).length > 0 &&
        !safeText(entry.dismissal)
    );
    if (atCrease.length > 0) {
      return { teamName: safeText(innings[i]?.teamName), entries: atCrease.slice(0, 2) };
    }
  }
  return { teamName: "", entries: [] };
}

/** Last provider-supplied bowling entry of the current innings, if any. */
function latestBowler(match: CricketMatch): CricketBowlingEntry | null {
  const innings = Array.isArray(match.innings) ? match.innings : [];
  for (let i = innings.length - 1; i >= 0; i -= 1) {
    const bowling = innings[i]?.bowling;
    const list = Array.isArray(bowling) ? bowling : [];
    const usable = list.filter(
      (entry) => entry && safeText(entry.player).length > 0 && safeText(entry.overs)
    );
    if (usable.length > 0) return usable[usable.length - 1] ?? null;
  }
  return null;
}

/** Score-first live card: badge + phase, prominent verified score, teams and live figures. */
export function LiveSlide({
  slide,
  index,
  total,
  status,
}: {
  slide: Extract<SportsSpotlightSlide, { kind: "live" }>;
  index: number;
  total: number;
  status: Partial<CricketDataStatus> | null;
}) {
  const { match, stale } = slide;
  const teams = (Array.isArray(match.teams) ? match.teams : []).filter((team) =>
    Boolean(safeText(getTeamLabel(team)))
  );
  const aggregate = getAggregateScoreDisplay(match.score, teams);
  const updatedAt = status?.lastUpdatedAt ?? status?.fetchedAt ?? null;
  const updatedLabel = formatMatchDateTimeOrNull(updatedAt);
  const overs = safeText(match.score?.overs);
  const resultText = getVerifiedResultText(match) ?? "";
  const series = safeText(match.series);
  const matchTitle = getMatchTitle(match);
  const { teamName: battingTeamName, entries: batters } = currentBattingEntries(match);
  const bowler = latestBowler(match);
  const hasTeamScores = teams.slice(0, 2).some((team) => Boolean(teamInningsScore(match, team)));
  const providerLabel = getProviderLabel(match.primaryProvider ?? null);
  const phaseLabel = statusLabel(match);

  const battingParts = batters
    .map((entry) => {
      const name = safeText(entry.player);
      if (!name) return null;
      const runs =
        typeof entry.runs === "number" && Number.isFinite(entry.runs)
          ? `${entry.runs}${typeof entry.balls === "number" ? ` (${entry.balls})` : ""}`
          : "";
      return [name, runs].filter(Boolean).join(" ");
    })
    .filter(Boolean);
  const battingLine =
    battingParts.length > 0
      ? `${battingTeamName ? `${battingTeamName}: ` : ""}${battingParts.join(" · ")}`
      : "";

  let bowlerLine = "";
  if (bowler) {
    const name = safeText(bowler.player);
    if (name) {
      let figures = "";
      if (typeof bowler.wickets === "number" && typeof bowler.runs === "number") {
        figures = `${bowler.wickets}/${bowler.runs}`;
      } else if (typeof bowler.wickets === "number") {
        figures = `${bowler.wickets} wkts`;
      }
      const oversText = safeText(bowler.overs);
      const details = [figures, oversText ? `(${oversText} ov)` : ""].filter(Boolean).join(" ");
      bowlerLine = [name, details].filter(Boolean).join(" ");
    }
  }

  return (
    <SlideShell slide={slide} index={index} total={total}>
      <div className="flex items-start justify-between gap-2">
        <span
          data-testid="sports-spotlight-live-badge"
          className={cn(
            "inline-flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.16em]",
            stale
              ? "border-[#FBBF24]/40 bg-[#2A1E05]/85 text-[#FCD34D]"
              : "border-[#34D399]/45 bg-[#052E24]/85 text-[#6EE7B7]"
          )}
        >
          {!stale ? (
            <span className="ep-live-dot h-1.5 w-1.5 rounded-full bg-current" aria-hidden="true" />
          ) : null}
          {stale ? "Stale live" : "Live"}
        </span>
        <span className="inline-flex min-w-0 items-center gap-1 rounded-full border border-white/12 bg-black/35 px-2 py-0.5 text-[10px] font-medium text-[#DCE5F5] backdrop-blur-sm">
          <Radio className="h-3 w-3 shrink-0 text-[#6EE7B7]" aria-hidden="true" />
          <span className="truncate">
            {phaseLabel}
            {overs ? ` · ${overs} ov` : ""}
          </span>
        </span>
      </div>

      <div className="flex min-h-0 flex-1 flex-col justify-between gap-2">
        <div className="min-w-0">
          <p
            className="truncate text-base font-semibold leading-snug text-[#F4F7FF] sm:text-lg"
            title={matchTitle}
          >
            {matchTitle}
          </p>
          {series ? (
            <p className="truncate text-[11px] text-[#A5B2C8]" title={series}>
              {series}
            </p>
          ) : null}
        </div>

        <div className="min-w-0 rounded-2xl border border-[#38BDF8]/25 bg-[#050711]/70 px-3 py-2 backdrop-blur-sm">
          {aggregate ? (
            <p
              data-testid="sports-spotlight-live-score"
              className="flex min-w-0 flex-wrap items-baseline gap-x-2 font-mono text-3xl font-semibold leading-none tracking-tight text-[#F4F7FF] tabular-nums sm:text-4xl"
            >
              <span>{aggregate.main}</span>
              {aggregate.detail ? (
                <span className="text-xs font-medium text-[#A5B2C8]">{aggregate.detail}</span>
              ) : null}
            </p>
          ) : (
            <p
              data-testid="sports-spotlight-live-score-unavailable"
              className="text-sm font-medium text-[#A5B2C8]"
            >
              Awaiting verified score update
            </p>
          )}
        </div>

        <SpotlightTeams match={match} showScores={hasTeamScores} />

        {battingLine || bowlerLine ? (
          <div className="flex min-w-0 flex-wrap gap-x-3 gap-y-0.5 text-[11px] text-[#C8D2E2]">
            {battingLine ? (
              <span className="inline-flex min-w-0 items-center gap-1">
                <Users className="h-3 w-3 shrink-0 text-[#7DD3FC]" aria-hidden="true" />
                <span className="truncate">{battingLine}</span>
              </span>
            ) : null}
            {bowlerLine ? (
              <span className="inline-flex min-w-0 items-center gap-1">
                <span
                  className="h-1.5 w-1.5 shrink-0 rounded-full bg-[#F472D0]"
                  aria-hidden="true"
                />
                <span className="truncate">{bowlerLine}</span>
              </span>
            ) : null}
          </div>
        ) : null}

        {resultText ? (
          <p
            data-testid="sports-spotlight-live-result"
            className="line-clamp-1 text-xs font-medium text-[#7DD3FC]"
            title={resultText}
          >
            {resultText}
          </p>
        ) : null}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-2">
        {updatedLabel || providerLabel ? (
          <span className="flex min-w-0 items-center gap-1 text-[11px] text-[#A5B2C8]">
            <Clock3 className="h-3 w-3 shrink-0" aria-hidden="true" />
            <span className="truncate">{updatedLabel ? `Updated ${updatedLabel}` : providerLabel}</span>
            {updatedLabel && providerLabel ? (
              <span className="hidden shrink-0 sm:inline">· {providerLabel}</span>
            ) : null}
          </span>
        ) : (
          <span />
        )}
        <Link
          href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(match.id)}`}
          data-testid="sports-spotlight-open-live"
          className="inline-flex min-h-[44px] items-center gap-1 rounded-lg border border-[#38BDF8]/35 bg-[#06202E]/70 px-2.5 text-xs font-semibold text-[#7DD3FC] transition-colors hover:bg-[#0B2A3A] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          Open Live Match
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      </div>
    </SlideShell>
  );
}

/** Schedule-first upcoming card: countdown, teams and clearly sourced start metadata. */
export function UpcomingSlide({
  slide,
  index,
  total,
}: {
  slide: Extract<SportsSpotlightSlide, { kind: "upcoming" }>;
  index: number;
  total: number;
}) {
  const { match, featured } = slide;
  const scheduleLine = [match.format, match.series].map(safeText).filter(Boolean).join(" · ");
  const stageLine = [safeText(match.round), safeText(match.venue)].filter(Boolean).join(" · ");
  const timeOptions = resolveMatchDisplayTimeOptions(match);
  const matchTitle = getMatchTitle(match);
  const actualStartLabel = formatMatchDateTimeOrNull(match.actualStartAt, timeOptions);
  const scheduledLabel = formatMatchDateTimeOrNull(match.scheduledAt, timeOptions);
  const displayTime = actualStartLabel
    ? `Started ${actualStartLabel}`
    : scheduledLabel
      ? `Scheduled ${scheduledLabel}`
      : null;
  const venueLocalTime = formatVenueLocalDateTime(
    match.actualStartAt ?? match.scheduledAt,
    match.venueTimezone
  );
  const footerTime = [displayTime, venueLocalTime].filter(Boolean).join(" · ");
  const upcomingBadge =
    match.overdue === true ? "Awaiting provider update" : featured ? "Featured upcoming" : "Upcoming";

  return (
    <SlideShell slide={slide} index={index} total={total}>
      <div className="flex items-start justify-between gap-2">
        <span
          className={cn(
            "inline-flex shrink-0 items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.16em]",
            match.overdue === true
              ? "border-[#FBBF24]/40 bg-[#2A1E05]/85 text-[#FCD34D]"
              : "border-[#38BDF8]/35 bg-[#06202E]/80 text-[#7DD3FC]"
          )}
        >
          {match.overdue === true ? (
            <Clock3 className="h-3 w-3" aria-hidden="true" />
          ) : (
            <Trophy className="h-3 w-3" aria-hidden="true" />
          )}
          {upcomingBadge}
        </span>
        {safeText(match.venue) ? (
          <span className="flex min-w-0 items-center gap-1 rounded-full border border-white/10 bg-black/35 px-2 py-0.5 text-[10px] text-[#C8D2E2]">
            <MapPin className="h-3 w-3 shrink-0 text-[#38BDF8]" aria-hidden="true" />
            <span className="max-w-[150px] truncate" title={safeText(match.venue)}>
              {safeText(match.venue)}
            </span>
          </span>
        ) : null}
      </div>

      <div className="flex min-h-0 flex-1 flex-col justify-between gap-2">
        <div className="min-w-0">
          <p
            className="truncate text-base font-semibold leading-snug text-[#F4F7FF] sm:text-lg"
            title={matchTitle}
          >
            {matchTitle}
          </p>
          {scheduleLine ? (
            <p className="truncate text-[11px] text-[#A5B2C8]" title={scheduleLine}>
              {scheduleLine}
            </p>
          ) : null}
          {stageLine ? (
            <p className="truncate text-[11px] text-[#8A99B5]" title={stageLine}>
              {stageLine}
            </p>
          ) : null}
        </div>
        <SpotlightTeams match={match} />
        {match.scheduledAt ? (
          <div className="rounded-2xl border border-[#38BDF8]/20 bg-[#050711]/65 px-2 py-2 backdrop-blur-sm">
            <CountdownTimer scheduledAt={match.scheduledAt} />
          </div>
        ) : null}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-2">
        {footerTime ? (
          <span className="flex min-w-0 items-center gap-1 text-[11px] text-[#A5B2C8]">
            <CalendarClock className="h-3 w-3 shrink-0" aria-hidden="true" />
            <span className="truncate" title={footerTime}>
              {footerTime}
            </span>
          </span>
        ) : (
          <span />
        )}
        <Link
          href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(match.id)}`}
          data-testid="sports-spotlight-open-match"
          className="inline-flex min-h-[44px] items-center gap-1 rounded-lg border border-[#38BDF8]/35 bg-[#06202E]/70 px-2.5 text-xs font-semibold text-[#7DD3FC] transition-colors hover:bg-[#0B2A3A] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          Open Match Centre
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      </div>
    </SlideShell>
  );
}

/** Result-first card: winner headline, verified score summary and result text when supplied. */
export function ResultSlide({
  slide,
  index,
  total,
}: {
  slide: Extract<SportsSpotlightSlide, { kind: "result" }>;
  index: number;
  total: number;
}) {
  const { match } = slide;
  const aggregate = getAggregateScoreDisplay(match.score, match.teams);
  const winner = resolveResultWinnerLabel(match);
  const resultText = getVerifiedResultText(match) ?? "";
  const timeOptions = resolveMatchDisplayTimeOptions(match);
  const teams = (Array.isArray(match.teams) ? match.teams : []).filter((team) =>
    Boolean(safeText(getTeamLabel(team)))
  );
  const hasTeamScores = teams.slice(0, 2).some((team) => Boolean(teamInningsScore(match, team)));
  const matchTitle = winner ? `${winner} won` : getMatchTitle(match);
  const dateLabel =
    formatMatchDateTimeOrNull(match.actualStartAt, timeOptions) ??
    formatMatchDateTimeOrNull(match.scheduledAt, timeOptions);

  return (
    <SlideShell slide={slide} index={index} total={total}>
      <div className="flex items-start justify-between gap-2">
        <span className="inline-flex shrink-0 items-center gap-1.5 rounded-full border border-[#8B5CF6]/45 bg-[#16122E]/85 px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.16em] text-[#C4B5FD]">
          Result
        </span>
        {safeText(match.series) ? (
          <span className="max-w-[55%] truncate rounded-full border border-white/10 bg-black/35 px-2 py-0.5 text-[10px] text-[#C8D2E2]">
            {safeText(match.series)}
          </span>
        ) : null}
      </div>

      <div className="flex min-h-0 flex-1 flex-col justify-between gap-2">
        <p
          className={cn(
            "truncate text-base font-semibold leading-snug sm:text-lg",
            winner ? "text-[#7DD3FC]" : "text-[#F4F7FF]"
          )}
          title={matchTitle}
        >
          {matchTitle}
        </p>
        <SpotlightTeams match={match} showScores={hasTeamScores} winnerLabel={winner} />
        {aggregate && !hasTeamScores ? (
          <p
            data-testid="sports-spotlight-result-score"
            className="flex min-w-0 flex-wrap items-baseline gap-x-2 font-mono text-2xl font-semibold leading-none tracking-tight text-[#F4F7FF] tabular-nums sm:text-3xl"
          >
            <span>{aggregate.main}</span>
            {aggregate.detail ? (
              <span className="text-xs font-medium text-[#A5B2C8]">{aggregate.detail}</span>
            ) : null}
          </p>
        ) : null}
        {resultText ? (
          <p
            data-testid="sports-spotlight-result-text"
            className="line-clamp-2 text-xs text-[#C8D2E2]"
            title={resultText}
          >
            {resultText}
          </p>
        ) : null}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-2">
        {dateLabel ? (
          <span className="flex min-w-0 items-center gap-1 text-[11px] text-[#A5B2C8]">
            <Clock3 className="h-3 w-3 shrink-0" aria-hidden="true" />
            <span className="truncate" title={dateLabel}>
              {dateLabel}
            </span>
          </span>
        ) : (
          <span />
        )}
        <Link
          href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(match.id)}`}
          data-testid="sports-spotlight-open-result"
          className="inline-flex min-h-[44px] items-center gap-1 rounded-lg border border-[#8B5CF6]/40 bg-[#16122E]/70 px-2.5 text-xs font-semibold text-[#C4B5FD] transition-colors hover:bg-[#1D1740] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#8B5CF6]/60"
        >
          Match Centre / Scorecard
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      </div>
    </SlideShell>
  );
}

function NewsSlide({
  slide,
  index,
  total,
}: {
  slide: Extract<SportsSpotlightSlide, { kind: "news" }>;
  index: number;
  total: number;
}) {
  const { article, cricket } = slide;
  const summary = sanitizeNewsText(article.summary ?? "");
  const timeLabel = formatNewsTime(article.publishedAt ?? article.collectedAt);

  return (
    <SlideShell slide={slide} index={index} total={total}>
      <div className="flex items-start justify-between gap-2">
        <span className="inline-flex items-center gap-1.5 rounded-full border border-[#F472D0]/40 bg-[#2A0B24]/70 px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.16em] text-[#FBCFE8]">
          <Newspaper className="h-3 w-3" aria-hidden="true" />
          {cricket ? "Cricket news" : "Sports update"}
        </span>
        <span className="max-w-[55%] truncate rounded-full border border-white/10 bg-black/35 px-2 py-0.5 text-[10px] text-[#C8D2E2]">
          {safeText(article.primaryCategoryDisplayName) ||
            safeText(article.primaryCategory) ||
            "Sports"}
        </span>
      </div>

      <div className="space-y-2">
        <p
          data-testid="sports-spotlight-news-headline"
          className="line-clamp-3 text-sm font-semibold leading-snug text-[#F4F7FF] sm:text-base"
        >
          {safeText(article.title)}
        </p>
        {summary ? (
          <p className="line-clamp-2 text-[11px] leading-snug text-[#A5B2C8]">{summary}</p>
        ) : null}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-2">
        <span className="truncate text-[11px] text-[#8A99B5]">
          {[safeText(article.publisherName) || safeText(article.publisherDomain), timeLabel]
            .filter(Boolean)
            .join(" · ")}
        </span>
        <a
          href={article.canonicalUrl}
          target="_blank"
          rel="noopener noreferrer"
          data-testid="sports-spotlight-read-story"
          className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-[#F472D0]/40 bg-[#2A0B24]/65 px-2.5 text-xs font-semibold text-[#FBCFE8] transition-colors hover:bg-[#3A1030] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#F472D0]/60"
        >
          Read Story
          <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
        </a>
      </div>
    </SlideShell>
  );
}

/**
 * Publisher-distributed sports image.
 *
 * The image only renders when the backend resolved a permitted publisher feed
 * URL (`http(s)` only). Any other case — and any load failure — falls back to
 * the local artwork, so the card never shows a broken or unlicensed image and
 * the layout never shifts.
 */
function SportsNewsImage({ news, testId }: { news: SportsNewsCard; testId: string }) {
  const [failed, setFailed] = useState(false);
  const imageUrl = resolveSportsImageUrl(news);
  const sportLabel = safeText(news.sportTopicLabel) || "Sports";

  if (!imageUrl || failed) {
    return (
      <div
        data-testid={`${testId}-fallback`}
        aria-hidden="true"
        className="flex h-20 w-full items-center justify-center gap-2 rounded-xl border border-white/10 bg-gradient-to-br from-[#0B1424] to-[#111C30] sm:h-24"
      >
        <Newspaper className="h-4 w-4 text-[#38BDF8]" aria-hidden="true" />
        <span className="text-[10px] font-semibold uppercase tracking-[0.18em] text-[#7C8CA8]">
          {sportLabel}
        </span>
      </div>
    );
  }

  return (
    // Publisher feed images live on arbitrary CDN hosts, so they are rendered
    // with a plain image element behind the same safe-URL guard.
    // eslint-disable-next-line @next/next/no-img-element
    <img
      src={imageUrl}
      alt=""
      loading="lazy"
      decoding="async"
      data-testid={testId}
      onError={() => setFailed(true)}
      className="h-20 w-full rounded-xl border border-white/10 object-cover sm:h-24"
    />
  );
}

/**
 * Shared renderer for the two news card types of the unified feed
 * (`BREAKING_NEWS` and `TRENDING_STORY`).
 *
 * Everything shown comes from the crawler record: headline, factual summary,
 * publisher, publication time and the canonical source URL. The optional
 * "why it matters" line explains the ranking evidence and never claims
 * measured popularity.
 */
function SportsNewsCardSlide({
  slide,
  index,
  total,
  variant,
}: {
  slide: Extract<SportsIntelligenceSlide, { kind: "breaking" | "trending" }>;
  index: number;
  total: number;
  variant: "breaking" | "trending";
}) {
  const { news } = slide;
  const summary = sanitizeNewsText(news.summary ?? "");
  const publishedLabel = formatNewsTime(news.publishedAt);
  const sourceLabel = safeText(news.sourceName) || safeText(news.publisherDomain);
  const sportLabel = safeText(news.sportTopicLabel) || "Sports";
  const isBreaking = variant === "breaking";

  return (
    <SlideShell slide={slide} index={index} total={total}>
      <div className="flex items-start justify-between gap-2">
        <span
          data-testid={
            isBreaking ? "sports-spotlight-breaking-badge" : "sports-spotlight-trending-badge"
          }
          className={cn(
            "inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.16em]",
            isBreaking
              ? "border-[#F87171]/45 bg-[#2A0B12]/85 text-[#FCA5A5]"
              : "border-[#A78BFA]/45 bg-[#16122E]/85 text-[#C4B5FD]"
          )}
        >
          {isBreaking ? (
            <Radio className="h-3 w-3" aria-hidden="true" />
          ) : (
            <Newspaper className="h-3 w-3" aria-hidden="true" />
          )}
          {isBreaking ? "Breaking sports news" : "Trending sports story"}
        </span>
        <span className="max-w-[55%] truncate rounded-full border border-white/10 bg-black/35 px-2 py-0.5 text-[10px] text-[#C8D2E2]">
          {sportLabel}
        </span>
      </div>

      <div className="space-y-2">
        <p
          data-testid={
            isBreaking
              ? "sports-spotlight-breaking-headline"
              : "sports-spotlight-trending-headline"
          }
          className="line-clamp-2 text-sm font-semibold leading-snug text-[#F4F7FF] sm:text-base"
        >
          {safeText(news.title)}
        </p>
        <SportsNewsImage news={news} testId="sports-spotlight-news-image" />
        {summary ? (
          <p
            data-testid="sports-spotlight-news-summary"
            className="line-clamp-2 text-[11px] leading-snug text-[#A5B2C8]"
          >
            {summary}
          </p>
        ) : null}
      </div>

      <div className="space-y-1.5 border-t border-white/10 pt-2">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span className="min-w-0 truncate text-[11px] text-[#8A99B5]">
            {[sourceLabel, publishedLabel ? `Published ${publishedLabel}` : null]
              .filter(Boolean)
              .join(" · ")}
          </span>
          <a
            href={news.url}
            target="_blank"
            rel="noopener noreferrer"
            data-testid="sports-spotlight-read-story"
            className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-[#38BDF8]/35 bg-[#06202E]/70 px-2.5 text-xs font-semibold text-[#7DD3FC] transition-colors hover:bg-[#0B2A3A] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
          >
            Read Story
            <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
          </a>
        </div>
        {safeText(slide.whyItMatters) ? (
          <p
            data-testid="sports-spotlight-why-it-matters"
            className="line-clamp-2 text-[10px] leading-snug text-[#7C8CA8]"
          >
            {safeText(slide.whyItMatters)}
          </p>
        ) : null}
      </div>
    </SlideShell>
  );
}

function OtherSportsSlide({
  slide,
  index,
  total,
}: {
  slide: Extract<SportsSpotlightSlide, { kind: "other" }>;
  index: number;
  total: number;
}) {
  return (
    <SlideShell slide={slide} index={index} total={total}>
      <p className="text-sm font-semibold text-[#F4F7FF]">{safeText(slide.title)}</p>
      {slide.subtitle ? <p className="text-xs text-[#A5B2C8]">{safeText(slide.subtitle)}</p> : null}
    </SlideShell>
  );
}

/**
 * Memoised slide renderer.
 *
 * The carousel re-renders on hover/focus/pause state changes; memoising keeps
 * the card DOM untouched in that case so only the progress indicator and the
 * controls react to interaction.
 */
const SlideRenderer = React.memo(function SlideRenderer({
  slide,
  index,
  total,
  status,
}: {
  slide: SpotlightSlide;
  index: number;
  total: number;
  status: Partial<CricketDataStatus> | null;
}) {
  switch (slide.kind) {
    case "live":
      return <LiveSlide slide={slide} index={index} total={total} status={status} />;
    case "upcoming":
      return <UpcomingSlide slide={slide} index={index} total={total} />;
    case "result":
      return <ResultSlide slide={slide} index={index} total={total} />;
    case "news":
      return <NewsSlide slide={slide} index={index} total={total} />;
    case "breaking":
    case "trending":
      return <SportsNewsCardSlide slide={slide} index={index} total={total} variant={slide.kind} />;
    case "other":
      return <OtherSportsSlide slide={slide} index={index} total={total} />;
  }
});

function SportsSpotlightSkeleton() {
  return (
    <div
      data-testid="sports-spotlight-skeleton"
      aria-label="Loading Sports Spotlight"
      aria-busy="true"
      className="mt-2.5"
    >
      <Skeleton className="h-4 w-4/5" />
      <Skeleton className="mt-3 min-h-[280px] w-full rounded-xl lg:min-h-[236px]" />
      <div className="mt-3 grid grid-cols-2 gap-2">
        <Skeleton className="h-9 w-full" />
        <Skeleton className="h-9 w-full" />
      </div>
      <div className="mt-3 grid grid-cols-4 gap-1.5">
        <Skeleton className="h-11 w-full" />
        <Skeleton className="h-11 w-full" />
        <Skeleton className="h-11 w-full" />
        <Skeleton className="h-11 w-full" />
      </div>
    </div>
  );
}

function usePrefersReducedMotion(): boolean {
  const [prefers, setPrefers] = useState(false);
  useEffect(() => {
    if (typeof window === "undefined" || typeof window.matchMedia !== "function") return;
    const query = window.matchMedia("(prefers-reduced-motion: reduce)");
    setPrefers(query.matches);
    const onChange = (event: MediaQueryListEvent) => setPrefers(event.matches);
    query.addEventListener?.("change", onChange);
    return () => query.removeEventListener?.("change", onChange);
  }, []);
  return prefers;
}

function spotlightDomain(slide: SpotlightSlide | null) {
  if (!slide) return "match" as const;
  if (slide.kind === "live") return "live" as const;
  if (slide.kind === "upcoming") return "schedule" as const;
  if (slide.kind === "result") return "results" as const;
  return "match" as const;
}

/** The cricket freshness badge only describes match data, never news. */
function isMatchSlide(slide: SpotlightSlide | null | undefined): boolean {
  if (!slide) return false;
  return slide.kind === "live" || slide.kind === "upcoming" || slide.kind === "result";
}

/** Announcement for the live region, covering both slide families. */
function spotlightAnnouncementLabel(slide: SpotlightSlide | null | undefined): string {
  if (!slide) return "";
  if (slide.kind === "breaking" || slide.kind === "trending") {
    return sportsSlideAnnouncementLabel(slide);
  }
  return slideAnnouncementLabel(slide);
}

/**
 * Keeps the backend Featured Match (and therefore the featured countdown) in
 * the rotation even when the unified feed did not include that fixture.
 * The match record is the backend's own verified selection — nothing is
 * synthesized here.
 */
function mergeFeaturedFixture(
  slides: SportsIntelligenceSlide[],
  featuredMatch: CricketFeaturedMatch | null | undefined
): SportsIntelligenceSlide[] {
  if (!featuredMatch) return slides;
  const featured = featuredToCricketMatch(featuredMatch);
  if (!featured) return slides;
  const alreadyPresent = slides.some(
    (slide) =>
      (slide.kind === "live" || slide.kind === "upcoming" || slide.kind === "result") &&
      slide.match.id === featured.id
  );
  if (alreadyPresent) return slides;
  const scheduledMs = featured.scheduledAt ? Date.parse(featured.scheduledAt) : Number.NaN;
  if (!Number.isFinite(scheduledMs) || scheduledMs <= Date.now()) return slides;

  const fixture: SportsIntelligenceSlide = {
    kind: "upcoming",
    key: `upcoming:featured:${featured.id}`,
    match: featured,
    featured: true,
  };
  let lastUpcomingIndex = -1;
  slides.forEach((slide, index) => {
    if (slide.kind === "upcoming") lastUpcomingIndex = index;
  });
  const insertAt = lastUpcomingIndex >= 0 ? lastUpcomingIndex + 1 : slides.length;
  const next = [...slides];
  next.splice(insertAt, 0, fixture);
  return next;
}

function sameJson(a: unknown, b: unknown): boolean {
  if (a === b) return true;
  try {
    return JSON.stringify(a) === JSON.stringify(b);
  } catch {
    return false;
  }
}

function hasAnySportsContent(
  feed: SportsSpotlightFeedResponse | null,
  liveMatches: CricketMatch[],
  upcomingMatches: CricketMatch[],
  recentResults: CricketMatch[],
  featuredMatch: CricketFeaturedMatch | null
): boolean {
  return (
    (feed?.items.length ?? 0) > 0 ||
    liveMatches.length > 0 ||
    upcomingMatches.length > 0 ||
    recentResults.length > 0 ||
    featuredMatch !== null
  );
}

export function SportsSpotlightCarousel({
  articles = [],
  rotationIntervalMs,
  className,
}: SportsSpotlightCarouselProps) {
  const intervalMs = clampRotationInterval(rotationIntervalMs);
  const prefersReducedMotion = usePrefersReducedMotion();

  const [liveMatches, setLiveMatches] = useState<CricketMatch[]>([]);
  const [upcomingMatches, setUpcomingMatches] = useState<CricketMatch[]>([]);
  const [recentResults, setRecentResults] = useState<CricketMatch[]>([]);
  const [featuredMatch, setFeaturedMatch] = useState<CricketFeaturedMatch | null>(null);
  const [dataStatus, setDataStatus] = useState<CricketDataStatus | null>(null);
  const [intelligenceFeed, setIntelligenceFeed] = useState<SportsSpotlightFeedResponse | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  const [isDocumentHidden, setIsDocumentHidden] = useState(false);
  const [feedStale, setFeedStale] = useState(false);
  const [cricketStale, setCricketStale] = useState(false);
  const [activeIndex, setActiveIndex] = useState(0);
  const [manualPaused, setManualPaused] = useState(false);
  const [sseFallbackExhausted, setSseFallbackExhausted] = useState(false);
  /** Session key of the article currently on screen (session de-duplication). */
  const [activeArticleKey, setActiveArticleKey] = useState<string | null>(null);

  const [flipTransition, setFlipTransition] = useState<{
    from: number;
    to: number;
    /** Snapshot of the outgoing slide so a data refresh cannot swap it mid-flip. */
    slide: SpotlightSlide | null;
  } | null>(null);

  useEffect(() => {
    if (flipTransition === null) return;
    const timer = window.setTimeout(() => setFlipTransition(null), SPORTS_SPOTLIGHT_Y_FLIP_MS);
    return () => window.clearTimeout(timer);
  }, [flipTransition]);

  const pointerStartXRef = useRef<number | null>(null);
  const retainedStatusRef = useRef<CricketDataStatus | null>(null);
  const recoveryTimerRef = useRef<number | null>(null);
  const reloadRef = useRef<(reason: FeaturedRefreshReason, force?: boolean) => void>(() => {});
  const loadRef = useRef<(force: boolean) => void>(() => {});
  const lastAttemptMsRef = useRef<number | null>(null);
  const autoRefreshCountRef = useRef(0);
  const pendingRefreshTimerRef = useRef<number | null>(null);
  const fallbackPollsRef = useRef(0);
  const mountedRef = useRef(true);
  const cricketControllerRef = useRef<AbortController | null>(null);
  const feedControllerRef = useRef<AbortController | null>(null);
  const feedRetryTimerRef = useRef<number | null>(null);
  const feedRetryAttemptRef = useRef(0);
  const degradedRetryCountRef = useRef(0);
  const refreshFeedOnlyRef = useRef<(force: boolean) => Promise<SportsApiResult | null>>(
    async () => null
  );
  const scheduleFeedRetryRef = useRef<() => void>(() => {});

  // `ref` mirrors keep cache writes, de-duplication checks and response
  // comparisons synchronous without adding state churn.
  const liveMatchesRef = useRef<CricketMatch[]>([]);
  const upcomingMatchesRef = useRef<CricketMatch[]>([]);
  const recentResultsRef = useRef<CricketMatch[]>([]);
  const featuredMatchRef = useRef<CricketFeaturedMatch | null>(null);
  const intelligenceFeedRef = useRef<SportsSpotlightFeedResponse | null>(null);
  const restoredCricketPendingRef = useRef(false);
  const hasImmediateContentRef = useRef(false);

  // Session memory of the articles already shown in this browser session.
  const seenStoreRef = useRef<SportsSeenStore | null>(null);
  if (seenStoreRef.current === null && typeof window !== "undefined") {
    seenStoreRef.current = createSportsSeenStore();
  }

  const applyStatus = useCallback((status: CricketDataStatus | null) => {
    if (!status) return;
    retainedStatusRef.current = status;
    setDataStatus((previous) => (sameJson(previous, status) ? previous : status));
  }, []);

  const clearFeedRetryTimer = useCallback(() => {
    if (feedRetryTimerRef.current !== null) {
      window.clearTimeout(feedRetryTimerRef.current);
      feedRetryTimerRef.current = null;
    }
  }, []);

  const applyFeedResult = useCallback((result: SportsApiResult) => {
    if (!result.ok) {
      if ((intelligenceFeedRef.current?.items.length ?? 0) > 0) {
        setFeedStale(true);
      }
      scheduleFeedRetryRef.current();
      return;
    }
    const feed = result.response;
    if (feed.items.length === 0) {
      feedRetryAttemptRef.current = 0;
      clearFeedRetryTimer();
      return;
    }

    if (!sameJson(intelligenceFeedRef.current, feed)) {
      intelligenceFeedRef.current = feed;
      setIntelligenceFeed(feed);
    }
    if (result.stale) {
      // Stale-while-revalidate response: render it honestly as stale and do
      // not refresh the snapshot timestamp until a fresh answer arrives.
      setFeedStale(true);
    } else {
      setFeedStale(false);
      feedRetryAttemptRef.current = 0;
      clearFeedRetryTimer();
      writeSportsFeedSnapshot(feed);
    }
    setFailed(false);
    setIsLoading(false);
  }, [clearFeedRetryTimer]);

  const refreshFeedOnly = useCallback(
    async (force: boolean): Promise<SportsApiResult | null> => {
      feedControllerRef.current?.abort();
      const controller = new AbortController();
      feedControllerRef.current = controller;
      try {
        const result = await fetchSportsSpotlight(SPORTS_SPOTLIGHT_LIMIT, controller.signal, {
          force,
        });
        if (controller.signal.aborted || !mountedRef.current) return null;
        if (!result.ok && result.code === "ABORTED") return null;
        applyFeedResult(result);
        if (result.ok && result.revalidating) {
          const fresh = await result.revalidating.catch(() => null);
          if (!fresh || controller.signal.aborted || !mountedRef.current) return result;
          if (fresh.ok || fresh.code !== "ABORTED") applyFeedResult(fresh);
        } else if (result.ok && result.stale) {
          // Stale-if-error fallback: keep showing the verified older feed but
          // still schedule a bounded retry for fresh data.
          scheduleFeedRetryRef.current();
        }
        return result;
      } finally {
        if (feedControllerRef.current === controller) {
          feedControllerRef.current = null;
        }
      }
    },
    [applyFeedResult]
  );

  const scheduleFeedRetry = useCallback(() => {
    if (
      !mountedRef.current ||
      feedRetryTimerRef.current !== null ||
      feedRetryAttemptRef.current >= SPORTS_FEED_RETRY_MAX_ATTEMPTS
    ) {
      return;
    }
    const attempt = feedRetryAttemptRef.current;
    feedRetryAttemptRef.current += 1;
    const delay = nextSportsRetryDelayMs(attempt);
    feedRetryTimerRef.current = window.setTimeout(() => {
      feedRetryTimerRef.current = null;
      if (!mountedRef.current) return;
      if (typeof document !== "undefined" && document.visibilityState === "hidden") {
        // Do not spend retry budget while the tab is hidden; the next visible
        // refresh or manual retry can try immediately.
        feedRetryAttemptRef.current = Math.max(0, feedRetryAttemptRef.current - 1);
        return;
      }
      void refreshFeedOnlyRef.current(false);
    }, delay);
  }, []);

  refreshFeedOnlyRef.current = refreshFeedOnly;
  scheduleFeedRetryRef.current = scheduleFeedRetry;

  const load = useCallback(
    (force: boolean) => {
      cricketControllerRef.current?.abort();
      const controller = new AbortController();
      cricketControllerRef.current = controller;

      if (recoveryTimerRef.current !== null) {
        window.clearTimeout(recoveryTimerRef.current);
        recoveryTimerRef.current = null;
      }
      if (pendingRefreshTimerRef.current !== null) {
        window.clearTimeout(pendingRefreshTimerRef.current);
        pendingRefreshTimerRef.current = null;
      }
      lastAttemptMsRef.current = Date.now();

      const okStatuses: CricketDataStatus[] = [];
      let cricketFailureCount = 0;
      let cricketSettled = 0;
      let feedSettled = false;
      let feedHadOk = false;
      let finished = false;

      const stillActive = () => !controller.signal.aborted && mountedRef.current;
      const hasContent = () =>
        hasAnySportsContent(
          intelligenceFeedRef.current,
          liveMatchesRef.current,
          upcomingMatchesRef.current,
          recentResultsRef.current,
          featuredMatchRef.current
        ) || hasImmediateContentRef.current;

      const recomputeCricketStatus = (): CricketDataStatus | null => {
        if (okStatuses.length === 0) return null;
        const combined = combineCricketDataStatus(okStatuses);
        const stale =
          combined.stale ||
          cricketFailureCount > 0 ||
          (cricketSettled < 4 && restoredCricketPendingRef.current);
        const combinedStatus: CricketDataStatus = {
          degraded: combined.degraded || cricketFailureCount > 0,
          stale,
          unavailableProviders: combined.unavailableProviders,
          fetchedAt: combined.fetchedAt,
          dataFreshness: stale ? "STALE" : combined.dataFreshness,
          lastUpdatedAt: combined.lastUpdatedAt,
          availability: combined.availability,
        };
        applyStatus(combinedStatus);
        return combinedStatus;
      };

      const persistCricketSnapshot = (status: CricketDataStatus | null) => {
        writeSportsCricketSnapshot({
          liveMatches: liveMatchesRef.current,
          upcomingMatches: upcomingMatchesRef.current,
          recentResults: recentResultsRef.current,
          featuredMatch: featuredMatchRef.current,
          dataStatus: status,
        });
      };

      const markReadyIfContent = () => {
        if (!stillActive() || !hasContent()) return;
        setIsLoading(false);
        setFailed(false);
      };

      const finalizeCricket = () => {
        restoredCricketPendingRef.current = false;
        if (okStatuses.length === 0) {
          const retained = retainedStatusRef.current;
          if (
            hasAnySportsContent(
              null,
              liveMatchesRef.current,
              upcomingMatchesRef.current,
              recentResultsRef.current,
              featuredMatchRef.current
            )
          ) {
            if (retained) {
              const staleStatus: CricketDataStatus = {
                ...retained,
                stale: true,
                dataFreshness: "STALE",
              };
              applyStatus(staleStatus);
            }
            setCricketStale(true);
          }
          return;
        }
        const status = recomputeCricketStatus();
        if (!status) return;
        setCricketStale(Boolean(status.stale));
        persistCricketSnapshot(status);
        if (!status.stale) {
          autoRefreshCountRef.current = 0;
        }
        if (describeShouldRevalidate(status)) {
          if (degradedRetryCountRef.current < SPORTS_FEED_RETRY_MAX_ATTEMPTS) {
            const delay = Math.min(
              30_000,
              DEGRADED_REVALIDATE_DELAY_MS * 2 ** degradedRetryCountRef.current
            );
            degradedRetryCountRef.current += 1;
            if (recoveryTimerRef.current === null) {
              recoveryTimerRef.current = window.setTimeout(() => {
                recoveryTimerRef.current = null;
                // Respect the short-lived client caches (15–30 s) so a
                // degraded status never turns into an unchanged request loop.
                loadRef.current(false);
              }, delay);
            }
          }
        } else {
          degradedRetryCountRef.current = 0;
        }
      };

      const maybeFinalizeLoad = () => {
        if (!stillActive() || finished) return;
        if (cricketSettled < 4 || !feedSettled) return;
        finished = true;
        setIsLoading(false);
        if (!hasContent()) {
          setFailed(okStatuses.length === 0 && !feedHadOk);
        } else {
          setFailed(false);
        }
      };

      const finishCricketTask = () => {
        if (!stillActive()) return;
        cricketSettled += 1;
        if (cricketSettled === 4) finalizeCricket();
        if (cricketSettled === 4) maybeFinalizeLoad();
      };

      const handleCricketResult = (
        result: CricketApiResult<unknown>,
        applyData: (data: unknown) => void
      ) => {
        if (!stillActive()) return;
        if (result.ok) {
          okStatuses.push(result.response.dataStatus);
          applyData(result.response.data);
          const status = recomputeCricketStatus();
          if (status) {
            setCricketStale(Boolean(status.stale));
            persistCricketSnapshot(status);
          }
          setFailed(false);
          markReadyIfContent();
        } else if (result.code !== "ABORTED") {
          cricketFailureCount += 1;
          const status = recomputeCricketStatus();
          if (status) {
            setCricketStale(Boolean(status.stale));
            persistCricketSnapshot(status);
          }
        }
        finishCricketTask();
      };

      const applyFeaturedData = (data: unknown) => {
        const next = (data as CricketFeaturedMatch | null) ?? null;
        if (sameJson(featuredMatchRef.current, next)) return;
        featuredMatchRef.current = next;
        setFeaturedMatch(next);
      };

      const applyListData =
        (
          targetRef: React.MutableRefObject<CricketMatch[]>,
          setter: React.Dispatch<React.SetStateAction<CricketMatch[]>>
        ) =>
        (data: unknown) => {
          const next = Array.isArray(data) ? (data as CricketMatch[]) : [];
          if (sameJson(targetRef.current, next)) return;
          targetRef.current = next;
          setter(next);
        };

      const networkFailure: CricketApiResult<never> = {
        ok: false,
        status: 0,
        code: "NETWORK_ERROR",
        message: "The cricket API is temporarily unreachable.",
      };

      const feedTask = refreshFeedOnly(force)
        .then((result) => {
          if (!stillActive()) return;
          feedHadOk = Boolean(result?.ok);
          feedSettled = true;
          if (result?.ok) markReadyIfContent();
          maybeFinalizeLoad();
        })
        .catch(() => {
          if (!stillActive()) return;
          feedSettled = true;
          maybeFinalizeLoad();
        });

      const tasks: Array<Promise<void>> = [
        fetchFeaturedCricketMatch(controller.signal, { force })
          .catch(() => networkFailure)
          .then((result) =>
            handleCricketResult(result as CricketApiResult<unknown>, applyFeaturedData)
          ),
        fetchCricketLive(LIVE_LIMIT, controller.signal, { force })
          .catch(() => networkFailure)
          .then((result) =>
            handleCricketResult(result as CricketApiResult<unknown>, applyListData(liveMatchesRef, setLiveMatches))
          ),
        fetchCricketMatches("SCHEDULED", UPCOMING_LIMIT, controller.signal, {
          force,
          excludeOverdue: true,
        })
          .catch(() => networkFailure)
          .then((result) =>
            handleCricketResult(
              result as CricketApiResult<unknown>,
              applyListData(upcomingMatchesRef, setUpcomingMatches)
            )
          ),
        fetchCricketMatches("COMPLETED", RESULTS_LIMIT, controller.signal, { force })
          .catch(() => networkFailure)
          .then((result) =>
            handleCricketResult(
              result as CricketApiResult<unknown>,
              applyListData(recentResultsRef, setRecentResults)
            )
          ),
      ];

      void Promise.all([feedTask, ...tasks]);
    },
    [applyStatus, refreshFeedOnly]
  );

  loadRef.current = load;

  // Restore a last-known-good snapshot immediately (after hydration so the
  // server markup stays deterministic), then revalidate in the background.
  useEffect(() => {
    const feedSnapshot = readSportsFeedSnapshot();
    if (feedSnapshot) {
      intelligenceFeedRef.current = feedSnapshot.feed;
      setIntelligenceFeed(feedSnapshot.feed);
      setFeedStale(feedSnapshot.stale);
      setIsLoading(false);
      setFailed(false);
    }
    const cricketSnapshot = readSportsCricketSnapshot();
    if (cricketSnapshot) {
      liveMatchesRef.current = cricketSnapshot.liveMatches;
      upcomingMatchesRef.current = cricketSnapshot.upcomingMatches;
      recentResultsRef.current = cricketSnapshot.recentResults;
      featuredMatchRef.current = cricketSnapshot.featuredMatch;
      restoredCricketPendingRef.current = true;
      setLiveMatches(cricketSnapshot.liveMatches);
      setUpcomingMatches(cricketSnapshot.upcomingMatches);
      setRecentResults(cricketSnapshot.recentResults);
      setFeaturedMatch(cricketSnapshot.featuredMatch);
      setDataStatus(cricketSnapshot.dataStatus);
      setCricketStale(cricketSnapshot.stale);
      retainedStatusRef.current = cricketSnapshot.dataStatus;
      setIsLoading(false);
      setFailed(false);
    }
  }, []);

  useEffect(() => {
    mountedRef.current = true;
    void load(false);
    return () => {
      mountedRef.current = false;
      cricketControllerRef.current?.abort();
      cricketControllerRef.current = null;
      feedControllerRef.current?.abort();
      feedControllerRef.current = null;
      if (recoveryTimerRef.current !== null) {
        window.clearTimeout(recoveryTimerRef.current);
        recoveryTimerRef.current = null;
      }
      if (pendingRefreshTimerRef.current !== null) {
        window.clearTimeout(pendingRefreshTimerRef.current);
        pendingRefreshTimerRef.current = null;
      }
      if (feedRetryTimerRef.current !== null) {
        window.clearTimeout(feedRetryTimerRef.current);
        feedRetryTimerRef.current = null;
      }
    };
  }, [load]);

  // ---------------------------------------------------------------------
  // Event-driven refresh: SSE first, bounded polling only if the stream dies.
  // ---------------------------------------------------------------------
  const requestReload = useCallback(
    (reason: FeaturedRefreshReason, force = true) => {
      if (reason === "manual") {
        feedRetryAttemptRef.current = 0;
        degradedRetryCountRef.current = 0;
        if (feedRetryTimerRef.current !== null) {
          window.clearTimeout(feedRetryTimerRef.current);
          feedRetryTimerRef.current = null;
        }
      }
      const plan = planFeaturedRefresh({
        reason,
        currentMatchId: "sports-spotlight",
        attemptsForMatch: autoRefreshCountRef.current,
        lastAttemptAtMs: lastAttemptMsRef.current,
        nowMs: Date.now(),
      });

      if (!plan.allowed) {
        if (plan.waitMs !== null && pendingRefreshTimerRef.current === null) {
          pendingRefreshTimerRef.current = window.setTimeout(() => {
            pendingRefreshTimerRef.current = null;
            requestReload("event", true);
          }, plan.waitMs);
        }
        return;
      }

      if (pendingRefreshTimerRef.current !== null) {
        window.clearTimeout(pendingRefreshTimerRef.current);
        pendingRefreshTimerRef.current = null;
      }
      lastAttemptMsRef.current = Date.now();
      if (plan.countsAsAuto) autoRefreshCountRef.current += 1;
      void load(force);
    },
    [load]
  );

  reloadRef.current = requestReload;

  const { status: sseStatus } = useCricketEvents({
    enabled: true,
    onEvent: (payload, context) => {
      const relevant =
        context.name === "score.updated" ||
        context.name === "scorecard.updated" ||
        shouldRefreshForCricketEvent(context.name, payload, null);
      if (relevant) requestReload("event", true);
    },
    onResync: () => requestReload("resync", true),
    onFallback: () => {
      fallbackPollsRef.current = 0;
      setSseFallbackExhausted(false);
      requestReload("fallback", true);
    },
  });

  useEffect(() => {
    if (sseStatus !== "polling" || sseFallbackExhausted) return;
    const timer = window.setInterval(() => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
      fallbackPollsRef.current += 1;
      requestReload("fallback", true);
      if (fallbackPollsRef.current >= ROTATION_FALLBACK_MAX_POLLS) {
        setSseFallbackExhausted(true);
      }
    }, ROTATION_FALLBACK_POLL_MS);
    return () => window.clearInterval(timer);
  }, [sseStatus, sseFallbackExhausted, requestReload]);

  useEffect(() => {
    const handleRecovery = () => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
      requestReload("visible", true);
    };
    document.addEventListener("visibilitychange", handleRecovery);
    window.addEventListener("focus", handleRecovery);
    return () => {
      document.removeEventListener("visibilitychange", handleRecovery);
      window.removeEventListener("focus", handleRecovery);
    };
  }, [requestReload]);

  useEffect(() => {
    if (typeof document === "undefined") return;
    const syncVisibility = () => setIsDocumentHidden(document.visibilityState === "hidden");
    syncVisibility();
    document.addEventListener("visibilitychange", syncVisibility);
    return () => document.removeEventListener("visibilitychange", syncVisibility);
  }, []);

  const legacySlides = useMemo(
    () =>
      buildSportsSpotlightSlides({
        liveMatches,
        upcomingMatches,
        recentResults,
        featuredMatch,
        articles,
        nowMs: Date.now(),
        stale: Boolean(dataStatus?.stale || cricketStale),
      }),
    [
      liveMatches,
      upcomingMatches,
      recentResults,
      featuredMatch,
      articles,
      dataStatus?.stale,
      cricketStale,
    ]
  );
  hasImmediateContentRef.current = legacySlides.length > 0;

  // The unified feed is the primary source; the legacy builder stays as the
  // graceful fallback when the sports API is unavailable.
  const intelligenceSlides = useMemo(() => {
    const built = buildSportsIntelligenceSlides(intelligenceFeed, {
      seenStore: seenStoreRef.current,
      markSeen: false,
      keepSessionKeys: activeArticleKey ? [activeArticleKey] : [],
    });
    if (!feedStale) return built;
    return built.map((slide) =>
      slide.kind === "live" ? { ...slide, stale: true } : slide
    );
  }, [intelligenceFeed, activeArticleKey, feedStale]);

  const slides = useMemo<SpotlightSlide[]>(() => {
    if (intelligenceSlides.length === 0) {
      return legacySlides;
    }
    return mergeFeaturedFixture(intelligenceSlides, featuredMatch);
  }, [intelligenceSlides, legacySlides, featuredMatch]);

  // The active card is kept stable by key when the feed refreshes, so a
  // background refresh never swaps the card that is currently on screen.
  const activeSlideKeyRef = useRef<string | null>(null);
  const keyedActiveIndex = activeSlideKeyRef.current
    ? slides.findIndex((slide) => slide.key === activeSlideKeyRef.current)
    : -1;
  const resolvedActiveIndex =
    keyedActiveIndex >= 0
      ? keyedActiveIndex
      : activeIndex >= slides.length
        ? 0
        : activeIndex;
  const activeSlide = slides[resolvedActiveIndex] ?? null;

  useEffect(() => {
    if (slides.length === 0) {
      activeSlideKeyRef.current = null;
      setActiveIndex(0);
      return;
    }
    const desiredKey = activeSlideKeyRef.current;
    if (desiredKey) {
      const index = slides.findIndex((slide) => slide.key === desiredKey);
      if (index >= 0) {
        setActiveIndex((previous) => (previous === index ? previous : index));
        return;
      }
    }
    const fallbackIndex = activeIndex >= slides.length ? 0 : activeIndex;
    activeSlideKeyRef.current = slides[fallbackIndex]?.key ?? null;
    setActiveIndex((previous) => (previous === fallbackIndex ? previous : fallbackIndex));
  }, [slides, activeIndex]);
  const total = slides.length;
  // Autoplay is paused only by intentional controls, reduced-motion, a hidden
  // tab or a non-rotatable list. Pointer, touch, scroll and focus interaction
  // must never be able to leave the carousel permanently frozen.
  const isPaused =
    manualPaused || prefersReducedMotion || isDocumentHidden || total <= 1;
  // The progress fill only animates while the carousel can actually rotate.
  // With reduced motion the fill stays static and no automatic advance is
  // scheduled, so the carousel never advances on its own.
  const canRotate = total > 1 && !prefersReducedMotion;
  const usingIntelligenceSlides = intelligenceSlides.length > 0;
  const activeSlideStale = (() => {
    if (!activeSlide) return false;
    if (usingIntelligenceSlides) {
      if (activeSlide.kind === "breaking" || activeSlide.kind === "trending") {
        return feedStale;
      }
      if (activeSlide.kind === "live") {
        return Boolean(activeSlide.stale) || feedStale;
      }
      if (
        activeSlide.kind === "upcoming" &&
        activeSlide.key.startsWith("upcoming:featured:") &&
        featuredMatch
      ) {
        return cricketStale || Boolean(dataStatus?.stale);
      }
      return feedStale;
    }
    if (isMatchSlide(activeSlide)) {
      return cricketStale || Boolean(dataStatus?.stale);
    }
    return false;
  })();
  const activeDataStatus: CricketDataStatus | null =
    dataStatus && activeSlideStale && !dataStatus.stale
      ? { ...dataStatus, stale: true, dataFreshness: "STALE" }
      : dataStatus;
  // Match cards already carry the dedicated cricket freshness badge (which
  // covers provider-stale and cached-stale data). The extra stale pill is for
  // news/feed cards or matches without any cricket status yet.
  const showFreshnessBadge = Boolean(
    activeSlide && activeDataStatus && isMatchSlide(activeSlide)
  );
  const showStaleCacheBadge = Boolean(activeSlide && activeSlideStale && !showFreshnessBadge);

  // Session de-duplication: an article is remembered once it has been on
  // screen, so the same story is not replayed later in the same session.
  useEffect(() => {
    if (!activeSlide) {
      setActiveArticleKey((previous) => (previous === null ? previous : null));
      return;
    }
    const key =
      activeSlide.kind === "breaking" || activeSlide.kind === "trending"
        ? sportsArticleSessionKey(activeSlide.news)
        : null;
    setActiveArticleKey((previous) => (previous === key ? previous : key));
    if (key) {
      seenStoreRef.current?.mark(key);
    }
  }, [activeSlide]);

  // The next card's publisher image is preloaded so the rotation never shows
  // an empty frame. Only a permitted publisher URL is ever preloaded.
  const nextImageUrl = useMemo(() => {
    const next = slides[(resolvedActiveIndex + 1) % Math.max(total, 1)];
    if (!next || (next.kind !== "breaking" && next.kind !== "trending")) return null;
    return resolveSportsImageUrl(next.news);
  }, [slides, resolvedActiveIndex, total]);

  const goTo = useCallback(
    (nextIndex: number) => {
      if (total <= 1) return;
      const normalized = ((nextIndex % total) + total) % total;
      // Kick off the Y-axis flip transition for the outgoing slide as soon
      // as the navigation is requested (no post-paint flash). The outgoing
      // card is always the slide that is currently on screen, so a rapid
      // second navigation never swaps the content without a flip.
      setFlipTransition({
        from: resolvedActiveIndex,
        to: normalized,
        slide: slides[resolvedActiveIndex] ?? null,
      });
      activeSlideKeyRef.current = slides[normalized]?.key ?? null;
      setActiveIndex(normalized);
    },
    [total, resolvedActiveIndex, slides]
  );

  const handleNext = useCallback(
    () => goTo(resolvedActiveIndex + 1),
    [resolvedActiveIndex, goTo]
  );
  const handlePrev = useCallback(
    () => goTo(resolvedActiveIndex - 1),
    [resolvedActiveIndex, goTo]
  );

  // The deadline-based timer is the single authoritative automatic rotation
  // trigger. The shared CSS progress bar mirrors the same interval visually
  // and keeps its pause/resume state, but animationend never advances slides.
  const handleRotationComplete = useCallback(() => {
    if (total <= 1) return;
    if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
    goTo(resolvedActiveIndex + 1);
  }, [total, resolvedActiveIndex, goTo]);

  useAuthoritativeRotation({
    restartKey: activeSlide?.key ?? "sports-spotlight-empty",
    durationMs: intervalMs,
    running: canRotate,
    paused: isPaused,
    onComplete: handleRotationComplete,
  });

  // Vertical-axis (Y) flip transition state: while `flipTransition` is set,
  // the outgoing slide (the previous index) is rendered with the
  // "ep-sports-y-outgoing" transform and the incoming slide (the new active
  // index) is wrapped in the "ep-sports-y-incoming" layer that rotates
  // into view. The pair is cleared after SPORTS_SPOTLIGHT_Y_FLIP_MS.
  const flipFrom = flipTransition !== null ? flipTransition.from : null;
  const flipTo = flipTransition !== null ? flipTransition.to : null;
  const showFlipOutgoing =
    flipTransition !== null && flipFrom !== null && flipFrom !== flipTo;
  const flipOutgoingSlide =
    showFlipOutgoing && flipTransition !== null && flipTransition.slide !== null
      ? { slide: flipTransition.slide, index: flipFrom as number }
      : null;

  const handlePointerDown = useCallback((event: React.PointerEvent<HTMLDivElement>) => {
    pointerStartXRef.current = event.clientX;
  }, []);

  const handlePointerUp = useCallback(
    (event: React.PointerEvent<HTMLDivElement>) => {
      const startX = pointerStartXRef.current;
      pointerStartXRef.current = null;
      if (startX !== null && Math.abs(event.clientX - startX) >= 40) {
        if (event.clientX < startX) handleNext();
        else handlePrev();
      }
    },
    [handleNext, handlePrev]
  );

  // Touch scrolling can cancel a pointer sequence without ever emitting
  // pointerup. Reset the gesture so autoplay and the progress indicator keep
  // running instead of remaining paused forever.
  const handlePointerCancel = useCallback(() => {
    pointerStartXRef.current = null;
  }, []);

  const handlePointerLeave = useCallback(() => {
    pointerStartXRef.current = null;
  }, []);

  const handleKeyDown = useCallback(
    (event: React.KeyboardEvent<HTMLDivElement>) => {
      if (event.key === "ArrowRight") {
        event.preventDefault();
        handleNext();
      } else if (event.key === "ArrowLeft") {
        event.preventDefault();
        handlePrev();
      }
    },
    [handleNext, handlePrev]
  );

  const showLoadingState = isLoading && !activeSlide;
  const showUnavailableState = !isLoading && failed && !activeSlide;
  const showEmptyState = !isLoading && !failed && !activeSlide;

  return (
    <section
      data-testid="sports-spotlight"
      aria-label="Sports Spotlight"
      aria-busy={showLoadingState ? true : undefined}
      className={cn(
        "relative overflow-hidden rounded-2xl border border-[#26344A] bg-[linear-gradient(160deg,rgba(13,20,34,0.92),rgba(8,13,24,0.94))] p-2.5 sm:p-3 min-h-[480px] md:min-h-[470px] lg:min-h-[430px]",
        className
      )}
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex min-w-0 flex-wrap items-center gap-2">
          <h2 className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.16em] text-[#38BDF8]">
            <Trophy className="h-3.5 w-3.5" aria-hidden="true" />
            Sports Spotlight
          </h2>
          {showFreshnessBadge && activeSlide && activeDataStatus ? (
            <CricketFreshnessBadge
              domain={spotlightDomain(activeSlide)}
              status={activeDataStatus}
              hasData={total > 0}
              isActiveMatch={activeSlide.kind === "live" && !activeDataStatus.stale}
              testId="sports-spotlight-freshness"
            />
          ) : null}
          {showStaleCacheBadge ? (
            <span
              data-testid="sports-spotlight-stale-cache"
              className="inline-flex items-center rounded-full border border-[#FBBF24]/40 bg-[#2A1E05]/85 px-2 py-0.5 text-[10px] font-medium text-[#FCD34D]"
            >
              Stale cached
            </span>
          ) : null}
        </div>

        {/* Preload the next card's publisher image so the rotation never shows
            an empty frame. Only a permitted publisher URL is preloaded. */}
        {nextImageUrl ? (
          <link rel="preload" as="image" href={nextImageUrl} data-testid="sports-spotlight-preload" />
        ) : null}

        <div className="flex shrink-0 items-center gap-1">
          <button
            type="button"
            data-testid="sports-spotlight-pause"
            aria-label={
              isPaused ? "Resume sports spotlight rotation" : "Pause sports spotlight rotation"
            }
            aria-pressed={manualPaused}
            onClick={() => setManualPaused((previous) => !previous)}
            className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-full border border-white/10 bg-black/25 text-[#A5B2C8] transition-colors hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 sm:min-h-[36px] sm:min-w-[36px]"
          >
            {manualPaused ? (
              <Play className="h-3.5 w-3.5" aria-hidden="true" />
            ) : (
              <Pause className="h-3.5 w-3.5" aria-hidden="true" />
            )}
          </button>
          <button
            type="button"
            data-testid="sports-spotlight-prev"
            aria-label="Previous sports slide"
            onClick={handlePrev}
            disabled={total <= 1}
            className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-full border border-white/10 bg-black/25 text-[#A5B2C8] transition-colors hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 disabled:opacity-40 sm:min-h-[36px] sm:min-w-[36px]"
          >
            <ChevronLeft className="h-4 w-4" aria-hidden="true" />
          </button>
          <button
            type="button"
            data-testid="sports-spotlight-next"
            aria-label="Next sports slide"
            onClick={handleNext}
            disabled={total <= 1}
            className="inline-flex min-h-[44px] min-w-[44px] items-center justify-center rounded-full border border-white/10 bg-black/25 text-[#A5B2C8] transition-colors hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 disabled:opacity-40 sm:min-h-[36px] sm:min-w-[36px]"
          >
            <ChevronRight className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      </div>

      {showLoadingState ? (
        <SportsSpotlightSkeleton />
      ) : showUnavailableState ? (
        <div data-testid="sports-spotlight-unavailable" className="mt-2.5">
          <p className="text-xs text-[#A5B2C8]">
            Sports updates are temporarily unavailable. Open Cricket Centre for stored schedules and
            results.
          </p>
          <div className="mt-2 flex flex-wrap items-center gap-2">
            <button
              type="button"
              data-testid="sports-spotlight-retry"
              onClick={() => reloadRef.current("manual", true)}
              className="inline-flex min-h-[36px] items-center gap-1.5 rounded-lg border border-[#38BDF8]/35 bg-[#06202E]/70 px-2.5 text-xs font-medium text-[#7DD3FC] transition-colors hover:bg-[#0B2A3A]"
            >
              <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
              Retry
            </button>
            <Link
              href={CRICKET_CENTRE_PATH}
              className="inline-flex min-h-[36px] items-center gap-1 rounded-lg px-2 text-xs font-medium text-[#38BDF8] hover:bg-[#38BDF8]/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
            >
              Cricket Centre
              <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
            </Link>
          </div>
        </div>
      ) : showEmptyState ? (
        <div data-testid="sports-spotlight-empty" className="mt-2.5">
          <p className="text-xs text-[#A5B2C8]">
            No verified live, upcoming, result, or sports news update is available right now.
          </p>
          <Link
            href={CRICKET_CENTRE_PATH}
            className="mt-2 inline-flex min-h-[36px] items-center gap-1 rounded-lg px-2 text-xs font-medium text-[#38BDF8] hover:bg-[#38BDF8]/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
          >
            Cricket Centre
            <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
          </Link>
        </div>
      ) : activeSlide ? (
        <>
          <div
            data-testid="sports-spotlight-stage"
            role="region"
            aria-roledescription="carousel"
            aria-label="Sports Spotlight slides"
            tabIndex={0}
            onPointerDown={handlePointerDown}
            onPointerUp={handlePointerUp}
            onPointerCancel={handlePointerCancel}
            onPointerLeave={handlePointerLeave}
            onKeyDown={handleKeyDown}
            className="relative ep-sports-y-stage mt-2.5 outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
          >
            <p className="sr-only" aria-live="polite">
              {spotlightAnnouncementLabel(activeSlide)}
            </p>
            {/* Vertical-axis flip: the outgoing slide rotates away while the
                incoming slide rotates into view around the same Y axis. */}
            {flipOutgoingSlide ? (
              <div className="ep-sports-y-outgoing" data-testid="sports-spotlight-y-outgoing">
                <SlideRenderer
                  slide={flipOutgoingSlide.slide}
                  index={flipOutgoingSlide.index}
                  total={total}
                  status={activeDataStatus}
                />
              </div>
            ) : null}
            <div
              key={activeSlide.key}
              className={cn(
                "ep-sports-y-incoming",
                showFlipOutgoing && "ep-sports-y-incoming--flip"
              )}
              data-testid="sports-spotlight-y-incoming"
            >
              <SlideRenderer
                slide={activeSlide}
                index={resolvedActiveIndex}
                total={total}
                status={activeDataStatus}
              />
            </div>
          </div>

          {/* Auto-Rotation Progress Bar — the exact shared Top Stories indicator
              (same track, fill, gradient and CSS animation mechanism). It is a
              purely visual mirror of the single deadline-based rotation clock,
              so pausing/resuming and transitions stay in sync. */}
          <CarouselProgressBar
            durationMs={intervalMs}
            running={canRotate}
            paused={isPaused}
            restartKey={activeSlide.key}
            trackTestId="sports-progress-track"
            barTestId="sports-progress-bar"
            className="mt-1.5"
          />

          <div className="mt-2.5 flex items-center justify-between gap-2">
            <div
              className="flex flex-wrap items-center gap-1.5"
              role="tablist"
              aria-label="Sports Spotlight slides"
            >
              {slides.map((slide, index) => (
                <button
                  key={slide.key}
                  type="button"
                  role="tab"
                  data-testid={`sports-spotlight-indicator-${index}`}
                  aria-label={`Show slide ${index + 1} of ${total}`}
                  aria-selected={index === resolvedActiveIndex}
                  aria-current={index === resolvedActiveIndex ? "true" : undefined}
                  onClick={() => goTo(index)}
                  className="group inline-flex min-h-[36px] min-w-[22px] items-center justify-center rounded-full transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
                >
                  <span
                    aria-hidden="true"
                    className={cn(
                      "block h-2 rounded-full transition-all",
                      index === resolvedActiveIndex
                        ? "w-6 bg-gradient-to-r from-[#38BDF8] to-[#8B5CF6]"
                        : "w-2 bg-[#26344A] group-hover:bg-[#3B4A66]"
                    )}
                  />
                </button>
              ))}
            </div>
            <Link
              href={CRICKET_CENTRE_PATH}
              className="inline-flex min-h-[36px] shrink-0 items-center gap-1 rounded-lg px-2 text-[11px] font-medium text-[#7DD3FC] transition-colors hover:bg-[#38BDF8]/10 hover:text-[#E0F2FE] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
            >
              Cricket Centre
              <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
            </Link>
          </div>
        </>
      ) : null}
    </section>
  );
}

/**
 * Local copy of the envelope freshness rule used for one gentle recovery check.
 * Kept inline so the carousel stays decoupled from any view component.
 */
function describeShouldRevalidate(status: CricketDataStatus | null | undefined): boolean {
  if (!status) return false;
  return (
    status.availability === "PENDING" ||
    status.stale === true ||
    status.dataFreshness === "STALE"
  );
}

export default SportsSpotlightCarousel;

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
} from "@/features/sports/sportsIntelligenceApi";
import type {
  SportsNewsCard,
  SportsSpotlightFeedResponse,
} from "@/features/sports/sportsIntelligenceTypes";
import {
  combineCricketDataStatus,
  findTeamInnings,
  formatMatchDateTime,
  getAggregateScoreDisplay,
  getInningsScoreDisplay,
  getLivePhaseLabel,
  getMatchTitle,
  getProviderLabel,
  getTeamLabel,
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
import { CarouselProgressBar } from "./CarouselProgressBar";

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
    return (
      <p data-testid={testId} className="text-sm font-semibold text-[#A5B2C8]">
        Start time unavailable
      </p>
    );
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
}: {
  team: CricketTeam;
  index: number;
  score?: string | null;
  overs?: string | null;
}) {
  const name = getTeamLabel(team) || "Team";
  const short = teamShortName(team);
  return (
    <div className="flex min-w-0 items-center gap-2.5 rounded-xl border border-white/10 bg-[#050711]/55 px-2.5 py-2 backdrop-blur-sm">
      <TeamMonogram team={team} index={index} className="h-8 w-8 text-[11px] sm:h-9 sm:w-9" />
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-semibold text-[#F4F7FF]">{name}</p>
        {short && short.toUpperCase() !== name.toUpperCase() ? (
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

function SpotlightTeams({
  match,
  showScores = false,
}: {
  match: CricketMatch;
  showScores?: boolean;
}) {
  const teams = Array.isArray(match.teams) ? match.teams : [];
  return (
    <div className="grid grid-cols-1 gap-1.5 sm:grid-cols-2">
      {teams.slice(0, 2).map((team: CricketTeam, index: number) => (
        <TeamRow
          key={`${safeText(team?.name) || "team"}-${index}`}
          team={team}
          index={index}
          score={showScores ? teamInningsScore(match, team) : null}
          overs={showScores ? teamOvers(match, team) : null}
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
      className="relative flex min-h-[272px] flex-col overflow-hidden rounded-2xl border border-[#26344A] bg-[#080D18] shadow-[0_26px_60px_-26px_rgba(2,6,20,0.95)] sm:min-h-[296px]"
    >
      <SlideImage seed={slideImageSeed(slide)} />
      <div
        aria-hidden="true"
        className="absolute inset-x-0 top-0 z-10 h-px bg-gradient-to-r from-transparent via-white/25 to-transparent"
      />
      <div className="ep-sports-slide-content relative z-10 flex h-full flex-1 flex-col justify-between gap-3 p-4 sm:p-5">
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
      (entry) => entry && typeof entry.runs === "number" && !safeText(entry.dismissal)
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
    const withOvers = list.filter((entry) => entry && safeText(entry.overs));
    if (withOvers.length > 0) return withOvers[withOvers.length - 1] ?? null;
  }
  return null;
}

function LiveSlide({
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
  const teams = Array.isArray(match.teams) ? match.teams : [];
  const aggregate = getAggregateScoreDisplay(match.score, teams);
  const updatedAt = status?.lastUpdatedAt ?? status?.fetchedAt ?? null;
  const overs = safeText(match.score?.overs);
  const resultText = safeText(match.score?.result);
  const series = safeText(match.series);
  const { teamName: battingTeamName, entries: batters } = currentBattingEntries(match);
  const bowler = latestBowler(match);
  const hasTeamScores = teams.slice(0, 2).some((team) => Boolean(teamInningsScore(match, team)));
  const providerLabel = getProviderLabel(match.primaryProvider ?? null);

  return (
    <SlideShell slide={slide} index={index} total={total}>
      <div className="flex items-start justify-between gap-2">
        <span
          data-testid="sports-spotlight-live-badge"
          className={cn(
            "inline-flex items-center gap-1.5 rounded-full border px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.16em]",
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
        <span className="inline-flex items-center gap-1 rounded-full border border-white/12 bg-black/35 px-2 py-0.5 text-[10px] font-medium text-[#DCE5F5] backdrop-blur-sm">
          <Radio className="h-3 w-3 shrink-0 text-[#6EE7B7]" aria-hidden="true" />
          {statusLabel(match)}
          {overs ? ` · ${overs} ov` : ""}
        </span>
      </div>

      <div className="space-y-2.5">
        <div className="min-w-0">
          <p className="truncate text-base font-semibold text-[#F4F7FF] sm:text-lg">
            {getMatchTitle(match)}
          </p>
          {series ? <p className="truncate text-[11px] text-[#A5B2C8]">{series}</p> : null}
        </div>

        <SpotlightTeams match={match} showScores={hasTeamScores} />

        <div className="flex flex-wrap items-end gap-x-3 gap-y-1">
          {aggregate ? (
            <p
              data-testid="sports-spotlight-live-score"
              className="font-mono text-3xl font-semibold leading-none tracking-tight text-[#F4F7FF] tabular-nums sm:text-4xl"
            >
              {aggregate.main}
              {aggregate.detail ? (
                <span className="ml-2 align-middle text-xs font-medium text-[#A5B2C8]">
                  {aggregate.detail}
                </span>
              ) : null}
            </p>
          ) : (
            <p
              data-testid="sports-spotlight-live-score-unavailable"
              className="text-sm font-medium text-[#A5B2C8]"
            >
              Score not supplied yet
            </p>
          )}
        </div>

        {batters.length > 0 || bowler ? (
          <div className="flex flex-wrap gap-x-3 gap-y-1 text-[11px] text-[#C8D2E2]">
            {batters.length > 0 ? (
              <span className="inline-flex min-w-0 items-center gap-1">
                <Users className="h-3 w-3 shrink-0 text-[#7DD3FC]" aria-hidden="true" />
                <span className="truncate">
                  {battingTeamName ? `${battingTeamName}: ` : ""}
                  {batters
                    .map((entry) =>
                      [
                        safeText(entry.player) || "Batter",
                        typeof entry.runs === "number"
                          ? `${entry.runs}${typeof entry.balls === "number" ? ` (${entry.balls})` : ""}`
                          : "",
                      ]
                        .filter(Boolean)
                        .join(" ")
                    )
                    .join(" · ")}
                </span>
              </span>
            ) : null}
            {bowler ? (
              <span className="inline-flex min-w-0 items-center gap-1">
                <span
                  className="h-1.5 w-1.5 shrink-0 rounded-full bg-[#F472D0]"
                  aria-hidden="true"
                />
                <span className="truncate">
                  {safeText(bowler.player) || "Bowler"}
                  {typeof bowler.wickets === "number"
                    ? ` ${bowler.wickets}/${typeof bowler.runs === "number" ? bowler.runs : "–"}`
                    : ""}
                  {safeText(bowler.overs) ? ` (${safeText(bowler.overs)} ov)` : ""}
                </span>
              </span>
            ) : null}
          </div>
        ) : null}

        {resultText ? (
          <p data-testid="sports-spotlight-live-result" className="text-xs font-medium text-[#7DD3FC]">
            {resultText}
          </p>
        ) : null}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-2">
        <span className="flex min-w-0 items-center gap-1 text-[11px] text-[#8A99B5]">
          <Clock3 className="h-3 w-3 shrink-0" aria-hidden="true" />
          <span className="truncate">
            {updatedAt ? `Updated ${formatMatchDateTime(updatedAt)}` : "Freshness pending"}
          </span>
          {providerLabel ? <span className="hidden shrink-0 sm:inline">· {providerLabel}</span> : null}
        </span>
        <Link
          href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(match.id)}`}
          data-testid="sports-spotlight-open-live"
          className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-[#38BDF8]/35 bg-[#06202E]/70 px-2.5 text-xs font-semibold text-[#7DD3FC] transition-colors hover:bg-[#0B2A3A] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          Open Live Match
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      </div>
    </SlideShell>
  );
}

function UpcomingSlide({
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
  const localTime = formatMatchDateTime(match.scheduledAt);

  return (
    <SlideShell slide={slide} index={index} total={total}>
      <div className="flex items-start justify-between gap-2">
        <span className="inline-flex items-center gap-1.5 rounded-full border border-[#38BDF8]/35 bg-[#06202E]/80 px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.16em] text-[#7DD3FC]">
          <Trophy className="h-3 w-3" aria-hidden="true" />
          {featured ? "Featured upcoming" : "Upcoming"}
        </span>
        {match.venue ? (
          <span className="flex min-w-0 items-center gap-1 rounded-full border border-white/10 bg-black/35 px-2 py-0.5 text-[10px] text-[#C8D2E2]">
            <MapPin className="h-3 w-3 shrink-0 text-[#38BDF8]" aria-hidden="true" />
            <span className="max-w-[150px] truncate">{safeText(match.venue)}</span>
          </span>
        ) : null}
      </div>

      <div className="space-y-2.5">
        <div className="min-w-0">
          <p className="truncate text-base font-semibold text-[#F4F7FF] sm:text-lg">
            {getMatchTitle(match)}
          </p>
          {scheduleLine ? <p className="truncate text-[11px] text-[#A5B2C8]">{scheduleLine}</p> : null}
          {stageLine ? <p className="truncate text-[11px] text-[#8A99B5]">{stageLine}</p> : null}
        </div>
        <SpotlightTeams match={match} />
        <CountdownTimer scheduledAt={match.scheduledAt} />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-2">
        <span className="flex min-w-0 items-center gap-1 text-[11px] text-[#8A99B5]">
          <CalendarClock className="h-3 w-3 shrink-0" aria-hidden="true" />
          <span className="truncate">{localTime || "Start time pending"}</span>
        </span>
        <Link
          href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(match.id)}`}
          data-testid="sports-spotlight-open-match"
          className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-[#38BDF8]/35 bg-[#06202E]/70 px-2.5 text-xs font-semibold text-[#7DD3FC] transition-colors hover:bg-[#0B2A3A] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          Open Match Centre
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </Link>
      </div>
    </SlideShell>
  );
}

function ResultSlide({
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
  const resultText = safeText(match.score?.result);
  const teams = Array.isArray(match.teams) ? match.teams : [];
  const hasTeamScores = teams.slice(0, 2).some((team) => Boolean(teamInningsScore(match, team)));

  return (
    <SlideShell slide={slide} index={index} total={total}>
      <div className="flex items-start justify-between gap-2">
        <span className="inline-flex items-center gap-1.5 rounded-full border border-[#8B5CF6]/45 bg-[#16122E]/85 px-2.5 py-1 text-[10px] font-semibold uppercase tracking-[0.16em] text-[#C4B5FD]">
          Result
        </span>
        {match.series ? (
          <span className="max-w-[55%] truncate rounded-full border border-white/10 bg-black/35 px-2 py-0.5 text-[10px] text-[#C8D2E2]">
            {safeText(match.series)}
          </span>
        ) : null}
      </div>

      <div className="space-y-2.5">
        <p className="truncate text-base font-semibold text-[#F4F7FF] sm:text-lg">
          {winner ? `${winner} won` : getMatchTitle(match)}
        </p>
        <SpotlightTeams match={match} showScores={hasTeamScores} />
        {aggregate && !hasTeamScores ? (
          <p
            data-testid="sports-spotlight-result-score"
            className="font-mono text-2xl font-semibold leading-none tracking-tight text-[#F4F7FF] tabular-nums sm:text-3xl"
          >
            {aggregate.main}
            {aggregate.detail ? (
              <span className="ml-2 align-middle text-xs font-medium text-[#A5B2C8]">
                {aggregate.detail}
              </span>
            ) : null}
          </p>
        ) : null}
        {resultText ? (
          <p data-testid="sports-spotlight-result-text" className="text-xs text-[#C8D2E2]">
            {resultText}
          </p>
        ) : (
          <p className="text-xs text-[#8A99B5]">Provider result summary not supplied.</p>
        )}
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 border-t border-white/10 pt-2">
        <span className="flex min-w-0 items-center gap-1 text-[11px] text-[#8A99B5]">
          <Clock3 className="h-3 w-3 shrink-0" aria-hidden="true" />
          <span className="truncate">{formatMatchDateTime(match.scheduledAt)}</span>
        </span>
        <Link
          href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(match.id)}`}
          data-testid="sports-spotlight-open-result"
          className="inline-flex min-h-[36px] items-center gap-1 rounded-lg border border-[#8B5CF6]/40 bg-[#16122E]/70 px-2.5 text-xs font-semibold text-[#C4B5FD] transition-colors hover:bg-[#1D1740] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#8B5CF6]/60"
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
    <section
      data-testid="sports-spotlight-skeleton"
      aria-label="Loading Sports Spotlight"
      aria-busy="true"
      className="overflow-hidden rounded-2xl border border-[#26344A] bg-[#0D1422]/70 p-3.5 min-h-[480px] md:min-h-[470px] lg:min-h-[430px]"
    >
      <div className="flex items-center justify-between gap-2">
        <Skeleton className="h-3 w-32" />
        <Skeleton className="h-5 w-20 rounded-full" />
      </div>
      <Skeleton className="mt-3 h-4 w-4/5" />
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
    </section>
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
  const [activeIndex, setActiveIndex] = useState(0);
  const [isInteracting, setIsInteracting] = useState(false);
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

  const interactingRef = useRef(false);
  const pointerStartXRef = useRef<number | null>(null);
  const retainedStatusRef = useRef<CricketDataStatus | null>(null);
  const retainedAtMsRef = useRef(0);
  const recoveryTimerRef = useRef<number | null>(null);
  const reloadRef = useRef<(reason: FeaturedRefreshReason, force?: boolean) => void>(() => {});
  const lastAttemptMsRef = useRef<number | null>(null);
  const autoRefreshCountRef = useRef(0);
  const pendingRefreshTimerRef = useRef<number | null>(null);
  const fallbackPollsRef = useRef(0);
  // Session memory of the articles already shown in this browser session.
  const seenStoreRef = useRef<SportsSeenStore | null>(null);
  if (seenStoreRef.current === null && typeof window !== "undefined") {
    seenStoreRef.current = createSportsSeenStore();
  }

  const applyStatus = useCallback((status: CricketDataStatus | null) => {
    if (!status) return;
    retainedStatusRef.current = status;
    retainedAtMsRef.current = Date.now();
    setDataStatus(status);
  }, []);

  const load = useCallback(
    async (force: boolean) => {
      const controller = new AbortController();
      let featuredRes: CricketApiResult<CricketFeaturedMatch | null> | undefined;
      let liveRes: CricketApiResult<CricketMatch[]> | undefined;
      let upcomingRes: CricketApiResult<CricketMatch[]> | undefined;
      let resultsRes: CricketApiResult<CricketMatch[]> | undefined;
      let intelligenceRes: Awaited<ReturnType<typeof fetchSportsSpotlight>> | undefined;

      try {
        [featuredRes, liveRes, upcomingRes, resultsRes, intelligenceRes] = await Promise.all([
          fetchFeaturedCricketMatch(controller.signal, { force }),
          fetchCricketLive(LIVE_LIMIT, controller.signal, { force }),
          fetchCricketMatches("SCHEDULED", UPCOMING_LIMIT, controller.signal, {
            force,
            excludeOverdue: true,
          }),
          fetchCricketMatches("COMPLETED", RESULTS_LIMIT, controller.signal, { force }),
          // The unified feed is server-cached and client-cached; it is read
          // at most once per refresh window and never once per carousel
          // rotation.
          fetchSportsSpotlight(SPORTS_SPOTLIGHT_LIMIT, controller.signal),
        ]);
      } catch {
        // Treated as a full failure below; retained snapshots may still apply.
      }

      const okStatuses: CricketDataStatus[] = [];
      if (featuredRes?.ok) okStatuses.push(featuredRes.response.dataStatus);
      if (liveRes?.ok) okStatuses.push(liveRes.response.dataStatus);
      if (upcomingRes?.ok) okStatuses.push(upcomingRes.response.dataStatus);
      if (resultsRes?.ok) okStatuses.push(resultsRes.response.dataStatus);

      if (okStatuses.length === 0) {
        const retained = retainedStatusRef.current;
        if (retained && Date.now() - retainedAtMsRef.current <= STALE_RETENTION_MS) {
          setDataStatus({ ...retained, stale: true, dataFreshness: "STALE" });
          setFailed(false);
        } else {
          setFailed(true);
        }
        setIsLoading(false);
        return;
      }

      if (featuredRes?.ok) {
        setFeaturedMatch(featuredRes.response.data ?? null);
      }
      if (liveRes?.ok) {
        setLiveMatches(Array.isArray(liveRes.response.data) ? liveRes.response.data : []);
      }
      if (upcomingRes?.ok) {
        setUpcomingMatches(
          Array.isArray(upcomingRes.response.data) ? upcomingRes.response.data : []
        );
      }
      if (resultsRes?.ok) {
        setRecentResults(Array.isArray(resultsRes.response.data) ? resultsRes.response.data : []);
      }
      // The unified feed is optional: when it is unavailable the carousel keeps
      // working with the verified cricket records and the homepage articles.
      if (intelligenceRes?.ok) {
        setIntelligenceFeed(intelligenceRes.response);
      }

      const combined = combineCricketDataStatus(okStatuses);
      const combinedStatus: CricketDataStatus = {
        degraded: combined.degraded,
        stale: combined.stale,
        unavailableProviders: combined.unavailableProviders,
        fetchedAt: combined.fetchedAt,
        dataFreshness: combined.dataFreshness,
        lastUpdatedAt: combined.lastUpdatedAt,
        availability: combined.availability,
      };
      applyStatus(combinedStatus);
      setFailed(false);
      setIsLoading(false);

      // A successful fresh load resets the loop-protection budget so a future
      // outage can use its own bounded recovery again.
      if (!combined.stale) {
        autoRefreshCountRef.current = 0;
      }

      const shouldRevalidate = okStatuses.some((status) => describeShouldRevalidate(status));
      if (shouldRevalidate && recoveryTimerRef.current === null) {
        recoveryTimerRef.current = window.setTimeout(() => {
          recoveryTimerRef.current = null;
          void load(true);
        }, DEGRADED_REVALIDATE_DELAY_MS);
      }
    },
    [applyStatus]
  );

  useEffect(() => {
    void load(false);
    return () => {
      if (recoveryTimerRef.current !== null) {
        window.clearTimeout(recoveryTimerRef.current);
        recoveryTimerRef.current = null;
      }
      if (pendingRefreshTimerRef.current !== null) {
        window.clearTimeout(pendingRefreshTimerRef.current);
        pendingRefreshTimerRef.current = null;
      }
    };
  }, [load]);

  // ---------------------------------------------------------------------
  // Event-driven refresh: SSE first, bounded polling only if the stream dies.
  // ---------------------------------------------------------------------
  const requestReload = useCallback(
    (reason: FeaturedRefreshReason, force = true) => {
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

  const legacySlides = useMemo(
    () =>
      buildSportsSpotlightSlides({
        liveMatches,
        upcomingMatches,
        recentResults,
        featuredMatch,
        articles,
        nowMs: Date.now(),
        stale: Boolean(dataStatus?.stale),
      }),
    [liveMatches, upcomingMatches, recentResults, featuredMatch, articles, dataStatus?.stale]
  );

  // The unified feed is the primary source; the legacy builder stays as the
  // graceful fallback when the sports API is unavailable.
  const intelligenceSlides = useMemo(
    () =>
      buildSportsIntelligenceSlides(intelligenceFeed, {
        seenStore: seenStoreRef.current,
        markSeen: false,
        keepSessionKeys: activeArticleKey ? [activeArticleKey] : [],
      }),
    [intelligenceFeed, activeArticleKey]
  );

  const slides = useMemo<SpotlightSlide[]>(() => {
    if (intelligenceSlides.length === 0) {
      return legacySlides;
    }
    return mergeFeaturedFixture(intelligenceSlides, featuredMatch);
  }, [intelligenceSlides, legacySlides, featuredMatch]);

  useEffect(() => {
    // The active card is kept stable by key when the feed refreshes, so a
    // background refresh never swaps the card that is currently on screen.
    setActiveIndex((previous) => {
      if (slides.length === 0) return 0;
      const currentKey = slides[previous]?.key;
      if (currentKey) {
        const index = slides.findIndex((slide) => slide.key === currentKey);
        if (index >= 0) return index;
      }
      return previous >= slides.length ? 0 : previous;
    });
  }, [slides]);

  const activeSlide = slides[activeIndex] ?? slides[0] ?? null;
  const total = slides.length;
  const isPaused = manualPaused || prefersReducedMotion || isInteracting || total <= 1;
  // The progress fill only animates while the carousel can actually rotate.
  // With reduced motion the fill stays static and no automatic advance is
  // scheduled, so the carousel never advances on its own.
  const canRotate = total > 1 && !prefersReducedMotion;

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
    const next = slides[(activeIndex + 1) % Math.max(total, 1)];
    if (!next || (next.kind !== "breaking" && next.kind !== "trending")) return null;
    return resolveSportsImageUrl(next.news);
  }, [slides, activeIndex, total]);

  const goTo = useCallback(
    (nextIndex: number) => {
      if (total <= 1) return;
      const normalized = ((nextIndex % total) + total) % total;
      // Kick off the Y-axis flip transition for the outgoing slide as soon
      // as the navigation is requested (no post-paint flash). The outgoing
      // card is always the slide that is currently on screen, so a rapid
      // second navigation never swaps the content without a flip.
      setFlipTransition({
        from: activeIndex,
        to: normalized,
        slide: slides[activeIndex] ?? null,
      });
      setActiveIndex(normalized);
    },
    [total, activeIndex, slides]
  );

  const handleNext = useCallback(() => goTo(activeIndex + 1), [activeIndex, goTo]);
  const handlePrev = useCallback(() => goTo(activeIndex - 1), [activeIndex, goTo]);

  // The progress line's CSS animation ends (100%) exactly when the automatic
  // rotation interval elapses; trigger the next slide then.
  const handleProgressComplete = useCallback(() => {
    if (total <= 1) return;
    goTo(activeIndex + 1);
  }, [total, activeIndex, goTo]);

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

  const handlePointerEnter = useCallback(() => {
    interactingRef.current = true;
    setIsInteracting(true);
  }, []);
  const handlePointerLeave = useCallback(() => {
    interactingRef.current = false;
    setIsInteracting(false);
    pointerStartXRef.current = null;
  }, []);
  const handleFocusCapture = useCallback(() => {
    interactingRef.current = true;
    setIsInteracting(true);
  }, []);
  const handleBlurCapture = useCallback((event: React.FocusEvent<HTMLElement>) => {
    const next = event.relatedTarget as Node | null;
    if (next && event.currentTarget.contains(next)) return;
    interactingRef.current = false;
    setIsInteracting(false);
  }, []);

  const handlePointerDown = useCallback((event: React.PointerEvent<HTMLDivElement>) => {
    interactingRef.current = true;
    setIsInteracting(true);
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
      interactingRef.current = false;
      setIsInteracting(false);
    },
    [handleNext, handlePrev]
  );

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

  if (isLoading) {
    return <SportsSpotlightSkeleton />;
  }

  if (failed && total === 0) {
    return (
      <section
        data-testid="sports-spotlight-unavailable"
        aria-label="Sports Spotlight"
        className="rounded-2xl border border-[#26344A] bg-[#0D1422]/70 p-3.5"
      >
        <div className="flex items-center justify-between gap-2">
          <h2 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-[0.16em] text-[#38BDF8]">
            <Trophy className="h-3.5 w-3.5" aria-hidden="true" />
            Sports Spotlight
          </h2>
          <Link
            href={CRICKET_CENTRE_PATH}
            className="inline-flex min-h-[36px] items-center gap-1 rounded-lg px-2 text-xs font-medium text-[#38BDF8] hover:bg-[#38BDF8]/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
          >
            Cricket Centre
            <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
          </Link>
        </div>
        <p className="mt-1.5 text-xs text-[#A5B2C8]">
          Sports updates are temporarily unavailable. Open Cricket Centre for stored schedules and
          results.
        </p>
        <button
          type="button"
          data-testid="sports-spotlight-retry"
          onClick={() => reloadRef.current("manual", true)}
          className="mt-2 inline-flex min-h-[36px] items-center gap-1.5 rounded-lg border border-[#38BDF8]/35 bg-[#06202E]/70 px-2.5 text-xs font-medium text-[#7DD3FC] transition-colors hover:bg-[#0B2A3A]"
        >
          <RefreshCw className="h-3.5 w-3.5" aria-hidden="true" />
          Retry
        </button>
      </section>
    );
  }

  if (total === 0 || !activeSlide) {
    return (
      <section
        data-testid="sports-spotlight-empty"
        aria-label="Sports Spotlight"
        className="rounded-2xl border border-[#26344A] bg-[#0D1422]/70 p-3.5"
      >
        <div className="flex items-center justify-between gap-2">
          <h2 className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-[0.16em] text-[#38BDF8]">
            <Trophy className="h-3.5 w-3.5" aria-hidden="true" />
            Sports Spotlight
          </h2>
          <Link
            href={CRICKET_CENTRE_PATH}
            className="inline-flex min-h-[36px] items-center gap-1 rounded-lg px-2 text-xs font-medium text-[#38BDF8] hover:bg-[#38BDF8]/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
          >
            Cricket Centre
            <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
          </Link>
        </div>
        <p className="mt-1.5 text-xs text-[#A5B2C8]">
          No verified live, upcoming, result, or sports news update is available right now.
        </p>
      </section>
    );
  }

  return (
    <section
      data-testid="sports-spotlight"
      aria-label="Sports Spotlight"
      className={cn(
        "relative overflow-hidden rounded-2xl border border-[#26344A] bg-[linear-gradient(160deg,rgba(13,20,34,0.92),rgba(8,13,24,0.94))] p-2.5 sm:p-3 min-h-[480px] md:min-h-[470px] lg:min-h-[430px]",
        className
      )}
    >
      <div className="flex items-center justify-between gap-2">
        <div className="flex min-w-0 items-center gap-2">
          <h2 className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.16em] text-[#38BDF8]">
            <Trophy className="h-3.5 w-3.5" aria-hidden="true" />
            Sports Spotlight
          </h2>
          {dataStatus && isMatchSlide(activeSlide) ? (
            <CricketFreshnessBadge
              domain={spotlightDomain(activeSlide)}
              status={dataStatus}
              hasData={total > 0}
              isActiveMatch={activeSlide.kind === "live" && !dataStatus.stale}
              testId="sports-spotlight-freshness"
            />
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
            className="inline-flex min-h-[32px] min-w-[32px] items-center justify-center rounded-full border border-white/10 bg-black/25 text-[#A5B2C8] transition-colors hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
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
            className="inline-flex min-h-[32px] min-w-[32px] items-center justify-center rounded-full border border-white/10 bg-black/25 text-[#A5B2C8] transition-colors hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 disabled:opacity-40"
          >
            <ChevronLeft className="h-4 w-4" aria-hidden="true" />
          </button>
          <button
            type="button"
            data-testid="sports-spotlight-next"
            aria-label="Next sports slide"
            onClick={handleNext}
            disabled={total <= 1}
            className="inline-flex min-h-[32px] min-w-[32px] items-center justify-center rounded-full border border-white/10 bg-black/25 text-[#A5B2C8] transition-colors hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 disabled:opacity-40"
          >
            <ChevronRight className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>
      </div>

      <div
        data-testid="sports-spotlight-stage"
        role="region"
        aria-roledescription="carousel"
        aria-label="Sports Spotlight slides"
        tabIndex={0}
        onMouseEnter={handlePointerEnter}
        onMouseLeave={handlePointerLeave}
        onFocusCapture={handleFocusCapture}
        onBlurCapture={handleBlurCapture}
        onPointerDown={handlePointerDown}
        onPointerUp={handlePointerUp}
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
              status={dataStatus}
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
            index={activeIndex}
            total={total}
            status={dataStatus}
          />
        </div>
      </div>

      {/* Auto-Rotation Progress Bar — the exact shared Top Stories indicator
          (same track, fill, gradient and CSS animation mechanism). The fill
          reaching 100% is the single authoritative rotation trigger, so the
          bar and the slide rotation can never drift apart. */}
      <CarouselProgressBar
        durationMs={intervalMs}
        running={canRotate}
        paused={isPaused}
        restartKey={activeSlide.key}
        onComplete={handleProgressComplete}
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
              aria-selected={index === activeIndex}
              aria-current={index === activeIndex ? "true" : undefined}
              onClick={() => goTo(index)}
              className={cn(
                "h-2 rounded-full transition-all focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60",
                index === activeIndex
                  ? "w-6 bg-gradient-to-r from-[#38BDF8] to-[#8B5CF6]"
                  : "w-2 bg-[#26344A] hover:bg-[#3B4A66]"
              )}
            />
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

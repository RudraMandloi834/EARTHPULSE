"use client";

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useIsomorphicLayoutEffect } from "@/lib/useIsomorphicLayoutEffect";
import Link from "next/link";
import {
  Activity,
  AlertTriangle,
  ArrowLeft,
  ArrowRight,
  CalendarDays,
  ChevronDown,
  FilterX,
  MapPin,
  Radio,
  RefreshCw,
  Search,
  SlidersHorizontal,
  Trophy,
  WifiOff,
  X,
} from "lucide-react";
import { cn } from "@/lib/utils";
import {
  CRICKET_CATEGORY_OPTIONS,
  CRICKET_CENTRE_PATH,
  CRICKET_INDIA_CATEGORY_OPTIONS,
  CRICKET_IST_DATE_PRESETS,
  CRICKET_QUICK_CATEGORY_OPTIONS,
  CRICKET_MATCH_STATUS_OPTIONS,
  CRICKET_RESULT_OUTCOME_OPTIONS,
  CRICKET_SCOPE_OPTIONS,
  CRICKET_UPCOMING_BUCKETS,
} from "@/features/sports/cricketConstants";
import {
  fetchCricketCompetitions,
  fetchCricketLive,
  fetchCricketMatchQuery,
  fetchCricketMatches,
  fetchCricketStandings,
} from "@/features/sports/cricketApi";
import type { CricketApiFailure, CricketApiResult } from "@/features/sports/cricketApi";
import type {
  CricketCompetition,
  CricketDataStatus,
  CricketFilterState,
  CricketIndiaCategory,
  CricketMatch,
  CricketMatchFormat,
  CricketMatchStatus,
  CricketPagination,
  CricketStanding,
  UpcomingTimeBucket,
} from "@/features/sports/cricketTypes";
import {
  applyCricketEventToBuckets,
  isSseDataStale,
  MAX_SSE_FALLBACK_POLLS,
  SSE_FALLBACK_POLL_MS,
  SSE_MATERIAL_STALE_MS,
} from "@/features/sports/cricketSse";
import { useCricketEvents } from "@/features/sports/useCricketEvents";
import { readCricketSnapshot, writeCricketSnapshot } from "@/features/sports/cricketSnapshot";
import {
  classifyUpcomingBucket,
  combineCricketDataStatus,
  countActiveCricketFilters,
  cricketFiltersFromSearchParams,
  cricketFiltersToSearchParams,
  dedupeMatchesById,
  describeCricketDataState,
  describeCricketFailure,
  EMPTY_CRICKET_FILTERS,
  filterCricketMatches,
  findTeamInnings,
  formatMatchDateTimeOrNull,
  getAggregateScoreDisplay,
  getInningsScoreDisplay,
  getIstDatePresetRange,
  getIstUpcomingBucketRange,
  getLivePhaseLabel,
  getMatchTitle,
  getSeriesOptions,
  getTeamLabel,
  getTeamOptions,
  getVenueOptions,
  getVerifiedResultText,
  hasActiveCricketFilters,
  hasVerifiedStandings,
  isActiveCricketStatus,
  isCompletedResultStatus,
  isOverdueScheduledMatch,
  markRecoveredSseStatus,
  patchForQuickCategory,
  resolveActiveQuickCategory,
  resolveMatchDisplayTimeOptions,
  resolveMatchStatus,
  selectFeaturedLiveMatch,
  serverFormatsForSelection,
  sortMatchesByRelevance,
  toggleIndiaFilterPatch,
} from "@/features/sports/cricketUtils";
import { MatchCard } from "./MatchCard";
import { HeroSkeleton, MatchGridSkeleton } from "./Skeleton";
import { CricketImageBackground } from "./CricketImageBackground";
import { MatchStatusPill, TeamMonogram } from "./CricketMatchParts";
import { CricketFreshnessBadge } from "./CricketFreshnessBadge";
import { SportsHeader } from "./SportsHeader";

interface CricketCollections {
  live: CricketMatch[];
  upcoming: CricketMatch[];
  results: CricketMatch[];
  competitions: CricketCompetition[];
}

type CollectionKey = keyof CricketCollections;
type PrimarySection = "live" | "upcoming" | "results" | "series";

const PRIMARY_TABS_SET = new Set<PrimarySection>(["live", "upcoming", "results", "series"]);

const EMPTY_COLLECTIONS: CricketCollections = {
  live: [],
  upcoming: [],
  results: [],
  competitions: [],
};

const EMPTY_PENDING: Record<CollectionKey, boolean> = {
  live: true,
  upcoming: true,
  results: true,
  competitions: true,
};

const SERVER_PAGE_SIZE = 24;
const PREVIEW_SIZE = 12;

const PRIMARY_SECTIONS: Array<{ id: PrimarySection; label: string }> = [
  { id: "live", label: "Live" },
  { id: "upcoming", label: "Upcoming" },
  { id: "results", label: "Results" },
  { id: "series", label: "Series" },
];

const PRIMARY_FORMAT_OPTIONS: Array<{ value: CricketMatchFormat | ""; label: string }> = [
  { value: "", label: "All" },
  { value: "Test", label: "Test" },
  { value: "ODI", label: "ODI" },
  { value: "T20", label: "T20" },
];

function mergeCollection(
  previous: CricketCollections,
  key: CollectionKey,
  data: CricketMatch[] | CricketCompetition[]
): CricketCollections {
  switch (key) {
    case "live":
      return { ...previous, live: data as CricketMatch[] };
    case "upcoming":
      return { ...previous, upcoming: data as CricketMatch[] };
    case "results":
      return { ...previous, results: data as CricketMatch[] };
    case "competitions":
      return { ...previous, competitions: data as CricketCompetition[] };
  }
}

function competitionLabel(competition: CricketCompetition): string {
  return typeof competition.name === "string" ? competition.name.trim() : "";
}

function safeText(value: unknown): string {
  return typeof value === "string" ? value.trim() : "";
}

function Notice({
  tone,
  title,
  children,
  onRetry,
  retryLabel = "Retry",
}: {
  tone: "info" | "warning" | "error";
  title: string;
  children: React.ReactNode;
  onRetry?: () => void;
  retryLabel?: string;
}) {
  const toneClasses =
    tone === "error"
      ? "border-[#F87171]/30 bg-[#F87171]/[0.07] text-[#FCA5A5]"
      : tone === "warning"
        ? "border-[#FBBF24]/30 bg-[#FBBF24]/[0.06] text-[#FCD34D]"
        : "border-[#38BDF8]/25 bg-[#38BDF8]/[0.05] text-[#7DD3FC]";

  return (
    <div
      data-testid={`cricket-notice-${tone}`}
      className={cn("rounded-2xl border px-4 py-3 text-sm", toneClasses)}
      role={tone === "error" ? "alert" : "status"}
    >
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div className="flex items-start gap-2">
          <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" aria-hidden="true" />
          <div>
            <p className="font-medium">{title}</p>
            <div className="mt-0.5 text-xs text-[#C8D2E2]">{children}</div>
          </div>
        </div>
        {onRetry ? (
          <button
            type="button"
            onClick={onRetry}
            className="min-h-[36px] rounded-full border border-current/40 px-3 text-xs font-medium focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
          >
            {retryLabel}
          </button>
        ) : null}
      </div>
    </div>
  );
}

function EmptyState({ message }: { message: string }) {
  return (
    <div
      data-testid="cricket-empty-state"
      className="rounded-[22px] border border-dashed border-white/10 bg-white/[0.02] px-6 py-10 text-center"
    >
      <Trophy className="mx-auto h-5 w-5 text-[#38BDF8]" aria-hidden="true" />
      <p className="mx-auto mt-2 max-w-md text-sm text-[#A5B2C8]">{message}</p>
    </div>
  );
}

function SectionHeading({
  eyebrow,
  title,
  count,
  action,
}: {
  eyebrow: string;
  title: string;
  count?: number;
  action?: React.ReactNode;
}) {
  return (
    <div className="mb-4 flex flex-wrap items-end justify-between gap-3">
      <div className="min-w-0">
        <p className="flex items-center gap-2 text-[10px] font-semibold uppercase tracking-[0.26em] text-[#38BDF8]">
          {eyebrow}
          {typeof count === "number" ? (
            <span className="rounded-full bg-[#38BDF8]/12 px-2 py-0.5 text-[10px] tracking-normal text-[#7DD3FC]">
              {count}
            </span>
          ) : null}
        </p>
        <h2 className="mt-1 font-serif text-2xl font-normal tracking-tight text-[#F4F7FF] sm:text-3xl">
          {title}
        </h2>
      </div>
      {action}
    </div>
  );
}

function EditorialSection({
  id,
  eyebrow,
  title,
  count,
  action,
  children,
}: {
  id: PrimarySection;
  eyebrow: string;
  title: string;
  count?: number;
  action?: React.ReactNode;
  children: React.ReactNode;
}) {
  return (
    <section
      id={`cricket-section-${id}`}
      role="tabpanel"
      aria-labelledby={`cricket-tab-${id}`}
      data-testid={`cricket-panel-${id}`}
      className="pt-2"
    >
      <SectionHeading eyebrow={eyebrow} title={title} count={count} action={action} />
      {children}
    </section>
  );
}

function SseStatus({
  status,
  reconnectCount,
  fallbackExhausted,
  onRetry,
}: {
  status: ReturnType<typeof useCricketEvents>["status"];
  reconnectCount: number;
  fallbackExhausted: boolean;
  onRetry: () => void;
}) {
  if (status === "idle") return null;

  const connected = status === "connected";
  const label = connected
    ? "Live updates connected"
    : status === "connecting"
      ? "Connecting live updates"
      : status === "reconnecting"
        ? `Reconnecting${reconnectCount > 0 ? ` (${reconnectCount})` : ""}`
        : status === "polling"
          ? fallbackExhausted
            ? "Live updates paused"
            : "Refreshing live updates"
          : "Live updates unavailable";

  return (
    <div
      data-testid="cricket-sse-status"
      className={cn(
        "inline-flex min-h-[30px] items-center gap-1.5 rounded-full border px-2.5 text-[11px] font-medium",
        connected
          ? "border-[#10B981]/35 bg-[#10B981]/[0.08] text-[#6EE7B7]"
          : "border-[#FBBF24]/35 bg-[#FBBF24]/[0.07] text-[#FCD34D]"
      )}
      role="status"
      aria-live="polite"
    >
      {connected ? (
        <Radio className="h-3.5 w-3.5" aria-hidden="true" />
      ) : (
        <WifiOff className="h-3.5 w-3.5" aria-hidden="true" />
      )}
      <span>{label}</span>
      {status === "polling" || status === "unavailable" ? (
        <button
          type="button"
          onClick={onRetry}
          data-testid="cricket-sse-retry-btn"
          className="ml-1 min-h-[26px] rounded-full border border-current/40 px-2 text-[10px] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          Retry
        </button>
      ) : null}
    </div>
  );
}

function HeroTeamLine({ match, team, index }: { match: CricketMatch; team: Parameters<typeof getTeamLabel>[0]; index: number }) {
  if (!team) return null;
  const innings = findTeamInnings(match, team);
  const score = getInningsScoreDisplay(innings);
  const label = getTeamLabel(team);
  const shortName = safeText(team?.shortName);
  const showShortName = Boolean(shortName) && shortName.toLowerCase() !== label.toLowerCase();

  return (
    <div className="flex items-center gap-3">
      <TeamMonogram team={team} index={index} />
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-semibold text-[#F4F7FF]">{label}</p>
        {showShortName ? (
          <p className="text-[10px] font-medium uppercase tracking-[0.18em] text-[#7C8CA8]">
            {shortName}
          </p>
        ) : null}
      </div>
      {score ? (
        <div className="shrink-0 text-right">
          <p className="text-2xl font-semibold tabular-nums leading-none text-[#F4F7FF]">
            {score.main}
          </p>
          {score.detail ? (
            <p className="mt-1 text-[10px] tabular-nums text-[#7C8CA8]">{score.detail}</p>
          ) : null}
        </div>
      ) : null}
    </div>
  );
}

function CricketHero({
  featured,
  filteredOut,
  isLoading,
}: {
  featured: CricketMatch | null;
  filteredOut: boolean;
  isLoading: boolean;
}) {
  const teams = (featured?.teams ?? []).filter((team) => getTeamLabel(team).length > 0);
  const aggregate = getAggregateScoreDisplay(featured?.score, teams);
  const hasPerTeamScore = teams.some((team) =>
    Boolean(getInningsScoreDisplay(findTeamInnings(featured as CricketMatch, team)))
  );
  const isLive = featured ? isActiveCricketStatus(resolveMatchStatus(featured)) : false;
  const phaseLabel = featured ? getLivePhaseLabel(featured) : null;
  const result = featured ? getVerifiedResultText(featured) ?? "" : "";
  const scheduledLabel = featured
    ? formatMatchDateTimeOrNull(
        featured.scheduledAt,
        resolveMatchDisplayTimeOptions(featured)
      )
    : null;

  return (
    <section
      data-testid="cricket-hero"
      aria-labelledby="cricket-hero-title"
      className="relative isolate overflow-hidden"
    >
      <div className="absolute inset-0 -z-10">
        <CricketImageBackground
          seed={featured ? `match-hero:${featured.id}` : "cricket:centre:hero"}
          large
          wide
          priority
          sizes="100vw"
          quality={82}
          testId="cricket-hero-image"
          className="opacity-[0.62] saturate-[0.85]"
        />
        <span
          aria-hidden="true"
          className="absolute inset-0 bg-[linear-gradient(100deg,rgba(5,7,17,0.97)_0%,rgba(5,7,17,0.82)_46%,rgba(5,7,17,0.42)_100%)]"
        />
        <span
          aria-hidden="true"
          className="absolute inset-x-0 bottom-0 h-32 bg-gradient-to-t from-[#050711] via-[#050711]/70 to-transparent"
        />
        <span
          aria-hidden="true"
          className="absolute inset-x-0 top-0 h-24 bg-gradient-to-b from-[#050711]/80 to-transparent"
        />
      </div>

      <div className="mx-auto grid w-full max-w-[1600px] gap-10 px-4 pb-12 pt-10 sm:px-6 sm:pb-16 sm:pt-14 lg:grid-cols-[minmax(0,1fr)_minmax(360px,430px)] lg:items-end lg:pb-20 lg:pt-20 xl:px-8">
        <div className="min-w-0">
          <p className="flex items-center gap-2 text-[10px] font-semibold uppercase tracking-[0.3em] text-[#7DD3FC]">
            <span className="h-1 w-1 rounded-full bg-[#38BDF8]" aria-hidden="true" />
            Earthpulse Cricket
          </p>
          <h1
            id="cricket-hero-title"
            className="mt-4 max-w-4xl bg-gradient-to-r from-[#F8FAFF] via-[#E0EEFF] to-[#8FD3F7] bg-clip-text font-serif text-[2.8rem] font-normal leading-[0.98] tracking-[-0.035em] text-transparent sm:text-6xl lg:text-7xl"
          >
            Cricket. Beyond the Score.
          </h1>
          <p className="mt-5 max-w-xl text-sm leading-relaxed text-[#C8D2E2] sm:text-base">
            Verified scores, fixtures and match intelligence — sourced from the connected
            cricket data providers, never invented.
          </p>

          {featured && isLive ? (
            <p
              data-testid="cricket-hero-live-summary"
              className="mt-5 inline-flex max-w-full items-center gap-2 rounded-full border border-[#34D399]/30 bg-[#052E24]/55 px-3 py-1.5 text-[11px] font-medium text-[#A7F3D0] backdrop-blur"
            >
              <span className="ep-live-dot h-1.5 w-1.5 shrink-0 rounded-full bg-[#34D399]" aria-hidden="true" />
              <span className="truncate">
                {phaseLabel} · {getMatchTitle(featured)}
                {aggregate ? ` · ${aggregate.main}` : ""}
              </span>
            </p>
          ) : null}
        </div>

        {featured ? (
          <article
            data-testid={`cricket-featured-${featured.id}`}
            className="relative min-h-[286px] overflow-hidden rounded-[26px] border border-white/[0.12] bg-[#060B14]/72 p-5 shadow-[0_30px_90px_-46px_rgba(0,0,0,0.95)] backdrop-blur-xl sm:p-6"
          >
            <span
              aria-hidden="true"
              className="absolute inset-x-6 top-0 h-px bg-gradient-to-r from-transparent via-[#38BDF8]/60 to-transparent"
            />
            <div className="flex flex-wrap items-center justify-between gap-2">
              <p className="text-[10px] font-semibold uppercase tracking-[0.22em] text-[#7C8CA8]">
                {isLive ? "Live match" : "Next fixture"}
              </p>
              <MatchStatusPill
                label={phaseLabel ?? "Upcoming"}
                live={isLive}
                testId={`cricket-featured-status-${featured.id}`}
              />
            </div>

            <p className="mt-3 truncate text-xs font-medium text-[#A5B2C8]">
              {[safeText(featured.format), safeText(featured.series)]
                .filter(Boolean)
                .join(" · ") || "Cricket"}
            </p>

            {teams.length > 0 ? (
              <div className="mt-4 space-y-3.5">
                {teams.slice(0, 2).map((team, index) => (
                  <HeroTeamLine key={`${getTeamLabel(team)}-${index}`} match={featured} team={team} index={index} />
                ))}
              </div>
            ) : null}

            {aggregate && !hasPerTeamScore ? (
              <p className="mt-4 flex items-baseline gap-2 border-t border-white/[0.07] pt-4">
                <span className="text-3xl font-semibold tabular-nums tracking-tight text-[#BAE6FD]">
                  {aggregate.main}
                </span>
                {aggregate.detail ? (
                  <span className="text-xs tabular-nums text-[#7C8CA8]">{aggregate.detail}</span>
                ) : null}
              </p>
            ) : null}

            {result ? (
              <p className="mt-3 text-xs leading-relaxed text-[#C8D2E2]">{result}</p>
            ) : null}

            <div className="mt-5 flex flex-wrap items-center justify-between gap-2">
              {scheduledLabel ? (
                <p className="inline-flex items-center gap-1.5 text-[11px] text-[#F4F7FF]">
                  <CalendarDays className="h-3 w-3" aria-hidden="true" />
                  {scheduledLabel}
                </p>
              ) : (
                <span />
              )}
              <Link
                href={`${CRICKET_CENTRE_PATH}/${featured.id}`}
                className="inline-flex min-h-[44px] items-center gap-1.5 rounded-full bg-[#38BDF8] px-4 text-sm font-semibold text-[#04121D] transition-colors hover:bg-[#7DD3FC] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none"
              >
                View match
                <ArrowRight className="h-4 w-4" aria-hidden="true" />
              </Link>
            </div>
          </article>
        ) : isLoading ? (
          <HeroSkeleton />
        ) : (
          <article className="relative min-h-[286px] overflow-hidden rounded-[26px] border border-white/[0.1] bg-[#060B14]/60 p-6 backdrop-blur-xl">
            <p className="text-[10px] font-semibold uppercase tracking-[0.22em] text-[#7C8CA8]">
              {filteredOut ? "No match in this filter" : "Awaiting the next fixture"}
            </p>
            <p className="mt-3 font-serif text-xl font-normal text-[#F4F7FF]">
              {filteredOut
                ? "Nothing matches the current filters."
                : "The next verified fixture will appear here."}
            </p>
            <p className="mt-2 text-xs leading-relaxed text-[#A5B2C8]">
              {filteredOut
                ? "Adjust or reset the filters below to see the live and upcoming collections."
                : "Earthpulse only features matches that the connected cricket data sources have supplied."}
            </p>
            {filteredOut ? (
              <a
                href="#cricket-section-live"
                className="mt-4 inline-flex min-h-[40px] items-center gap-1.5 rounded-full border border-[#38BDF8]/35 px-3.5 text-xs font-medium text-[#BAE6FD] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
              >
                Back to live cricket
                <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
              </a>
            ) : null}
          </article>
        )}
      </div>
    </section>
  );
}

function FilterBar({
  filters,
  teamOptions,
  seriesOptions,
  venueOptions,
  dateRangeInvalid,
  onChange,
  onClear,
  onClearField,
}: {
  filters: CricketFilterState;
  teamOptions: string[];
  seriesOptions: string[];
  venueOptions: string[];
  dateRangeInvalid: boolean;
  onChange: (patch: Partial<CricketFilterState>) => void;
  onClear: () => void;
  onClearField: (field: keyof CricketFilterState) => void;
}) {
  const activeCount = countActiveCricketFilters(filters);
  const [expanded, setExpanded] = useState(false);
  useEffect(() => {
    if (activeCount > 0) setExpanded(true);
  }, [activeCount]);

  const activePreset = useMemo(() => {
    for (const preset of CRICKET_IST_DATE_PRESETS) {
      const range = getIstDatePresetRange(preset.id);
      if (filters.from === range.from && filters.to === range.to) return preset.id;
    }
    return filters.from || filters.to ? "custom" : "";
  }, [filters.from, filters.to]);

  const chips: Array<{ label: string; field: keyof CricketFilterState }> = [];
  if (filters.query) chips.push({ label: `Search: ${filters.query}`, field: "query" });
  if (filters.format) chips.push({ label: filters.format === "T20" ? "T20 / T20I" : filters.format, field: "format" });
  if (filters.statusFilter) chips.push({ label: `State: ${filters.statusFilter}`, field: "statusFilter" });
  if (filters.from) chips.push({ label: `From ${filters.from} IST`, field: "from" });
  if (filters.to) chips.push({ label: `To ${filters.to} IST`, field: "to" });
  if (filters.series) chips.push({ label: filters.series, field: "series" });
  if (filters.venue) chips.push({ label: filters.venue, field: "venue" });
  if (filters.indiaOnly) chips.push({ label: "India matches", field: "indiaOnly" });
  if (filters.scope) {
    const scopeLabel =
      CRICKET_SCOPE_OPTIONS.find((item) => item.value === filters.scope)?.label ?? filters.scope;
    chips.push({ label: scopeLabel, field: "scope" });
  }
  if (filters.category) {
    const genderLabel =
      filters.category === "U19_INDIA_A"
        ? "U19 / India A"
        : filters.category === "NATIONAL_TEAMS"
          ? "National Teams"
          : CRICKET_CATEGORY_OPTIONS.find((item) => item.value === filters.category)?.label ??
            filters.category;
    chips.push({ label: genderLabel, field: "category" });
  }
  if (filters.indiaCategory) {
    const catLabel =
      filters.indiaCategory === "NATIONAL_TEAMS"
        ? "National Teams"
        : filters.indiaCategory === "U19_INDIA_A"
          ? "U19 / India A"
          : CRICKET_INDIA_CATEGORY_OPTIONS.find((item) => item.value === filters.indiaCategory)?.label ??
            filters.indiaCategory;
    chips.push({ label: catLabel, field: "indiaCategory" });
  }
  const activeQuickCategory = resolveActiveQuickCategory(filters);

  const inputClass =
    "min-h-[42px] w-full rounded-xl border border-white/10 bg-[#050B14]/80 px-3 text-sm text-[#F4F7FF] placeholder:text-[#6F7F99] focus:border-[#38BDF8]/60 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/40";

  const handleDateSelect = (value: string) => {
    if (value === "custom") {
      setExpanded(true);
      return;
    }
    if (!value) {
      onChange({ from: "", to: "" });
      return;
    }
    const preset = CRICKET_IST_DATE_PRESETS.find((item) => item.id === value);
    if (!preset) return;
    onChange(getIstDatePresetRange(preset.id));
  };

  return (
    <section
      data-testid="cricket-filters"
      aria-label="Cricket filters"
      className="rounded-[22px] border border-white/[0.075] bg-[#080E18]/70 px-3 py-3 shadow-[0_20px_60px_-50px_rgba(0,0,0,0.95)] backdrop-blur sm:px-4"
    >
      <div className="flex flex-wrap items-center gap-2.5">
        <button
          type="button"
          onClick={() => onChange(toggleIndiaFilterPatch(filters))}
          aria-pressed={filters.indiaOnly}
          data-testid="cricket-filter-india"
          className={cn(
            "inline-flex min-h-[38px] items-center gap-2 rounded-full border px-3.5 text-xs font-semibold transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60",
            filters.indiaOnly
              ? "border-[#38BDF8]/55 bg-[#38BDF8]/15 text-[#BAE6FD]"
              : "border-white/10 bg-white/[0.02] text-[#C8D2E2] hover:border-[#38BDF8]/40 hover:text-[#F4F7FF]"
          )}
        >
          <span
            aria-hidden="true"
            className={cn(
              "h-1.5 w-1.5 rounded-full",
              filters.indiaOnly ? "bg-[#38BDF8]" : "bg-[#7C8CA8]"
            )}
          />
          India matches
        </button>

        <div
          data-testid="cricket-filter-format"
          role="group"
          aria-label="Match format"
          className="inline-flex flex-wrap items-center gap-1 rounded-full border border-white/10 bg-white/[0.02] p-1"
        >
          {PRIMARY_FORMAT_OPTIONS.map((option) => {
            const selected = (filters.format || "") === option.value;
            return (
              <button
                key={option.value || "all"}
                type="button"
                aria-pressed={selected}
                data-testid={`cricket-filter-format-${option.value || "all"}`}
                onClick={() => onChange({ format: option.value })}
                className={cn(
                  "min-h-[32px] rounded-full px-3 text-[11px] font-semibold transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60",
                  selected
                    ? "bg-[#38BDF8]/18 text-[#BAE6FD]"
                    : "text-[#A5B2C8] hover:text-[#F4F7FF]"
                )}
              >
                {option.label}
              </button>
            );
          })}
        </div>

        <label className="relative inline-flex min-h-[38px] items-center">
          <CalendarDays className="pointer-events-none absolute left-3 h-3.5 w-3.5 text-[#7C8CA8]" aria-hidden="true" />
          <span className="sr-only">Date range</span>
          <select
            value={activePreset}
            onChange={(event) => handleDateSelect(event.target.value)}
            data-testid="cricket-filter-date"
            className="min-h-[38px] appearance-none rounded-full border border-white/10 bg-[#050B14]/80 pl-8 pr-8 text-xs font-medium text-[#DCE5F5] focus:border-[#38BDF8]/60 focus:outline-none"
          >
            <option value="">Any date</option>
            {CRICKET_IST_DATE_PRESETS.map((preset) => (
              <option key={preset.id} value={preset.id}>
                {preset.label}
              </option>
            ))}
            <option value="custom">Custom range</option>
          </select>
          <ChevronDown className="pointer-events-none absolute right-2.5 h-3.5 w-3.5 text-[#7C8CA8]" aria-hidden="true" />
        </label>

        <button
          type="button"
          onClick={() => setExpanded((value) => !value)}
          aria-expanded={expanded}
          aria-controls="cricket-filter-fields"
          data-testid="cricket-filter-toggle"
          className="inline-flex min-h-[38px] items-center gap-1.5 rounded-full border border-white/10 bg-white/[0.02] px-3.5 text-xs font-semibold text-[#DCE5F5] transition-colors hover:border-[#38BDF8]/40 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          <SlidersHorizontal className="h-3.5 w-3.5 text-[#38BDF8]" aria-hidden="true" />
          More filters
          {activeCount > 0 ? (
            <span className="rounded-full bg-[#38BDF8]/15 px-1.5 text-[10px] text-[#7DD3FC]">
              {activeCount}
            </span>
          ) : null}
          <ChevronDown
            className={cn(
              "h-3.5 w-3.5 text-[#7C8CA8] transition-transform motion-reduce:transition-none",
              expanded && "rotate-180"
            )}
            aria-hidden="true"
          />
        </button>

        {activeCount > 0 ? (
          <button
            type="button"
            onClick={onClear}
            data-testid="cricket-filter-clear"
            className="inline-flex min-h-[38px] items-center gap-1.5 rounded-full px-2.5 text-xs font-medium text-[#A5B2C8] hover:text-[#F4F7FF] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
          >
            <FilterX className="h-3.5 w-3.5" aria-hidden="true" />
            Reset
          </button>
        ) : null}
      </div>

      <div
        data-testid="cricket-quick-categories"
        role="group"
        aria-label="Category quick filters"
        className="mt-2.5 flex flex-wrap items-center gap-1.5 border-t border-white/[0.05] pt-2.5"
      >
        {CRICKET_QUICK_CATEGORY_OPTIONS.map((option) => {
          const selected = activeQuickCategory === option.id;
          return (
            <button
              key={option.testId}
              type="button"
              onClick={() => onChange(patchForQuickCategory(filters, option.id))}
              aria-pressed={selected}
              data-testid={`cricket-quick-cat-${option.testId}`}
              className={cn(
                "min-h-[36px] rounded-full border px-3 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60",
                selected
                  ? "border-[#38BDF8]/55 bg-[#38BDF8]/16 text-[#BAE6FD]"
                  : "border-white/10 bg-white/[0.02] text-[#A5B2C8] hover:border-[#38BDF8]/40 hover:text-[#F4F7FF]"
              )}
            >
              {option.label}
            </button>
          );
        })}
      </div>

      <div
        id="cricket-filter-fields"
        className={cn("mt-3 border-t border-white/[0.06] pt-3", expanded ? "block" : "hidden")}
      >
        {filters.indiaOnly || filters.indiaCategory ? (
          <div
            data-testid="cricket-india-subfilters"
            className="mb-3 flex flex-wrap items-center gap-1.5"
            aria-label="India cricket categories"
          >
            {CRICKET_INDIA_CATEGORY_OPTIONS.map((option) => {
              const selected = (filters.indiaCategory ?? "") === option.value;
              return (
                <button
                  key={option.value || "all-india"}
                  type="button"
                  onClick={() =>
                    onChange({
                      indiaOnly: true,
                      indiaCategory: option.value as CricketIndiaCategory | "",
                    })
                  }
                  aria-pressed={selected}
                  data-testid={`cricket-filter-india-category-${option.value || "all"}`}
                  className={cn(
                    "min-h-[32px] rounded-full border px-2.5 text-[11px] font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60",
                    selected
                      ? "border-[#38BDF8]/60 bg-[#38BDF8]/16 text-[#BAE6FD]"
                      : "border-white/10 bg-white/[0.02] text-[#A5B2C8] hover:border-[#38BDF8]/40 hover:text-[#F4F7FF]"
                  )}
                >
                  {option.label}
                </button>
              );
            })}
          </div>
        ) : null}

        <div className="grid grid-cols-1 gap-2.5 sm:grid-cols-2 xl:grid-cols-12">
          <label className="relative block xl:col-span-4">
            <span className="sr-only">Search by team, competition or venue</span>
            <Search
              className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-[#7C8CA8]"
              aria-hidden="true"
            />
            <input
              type="search"
              list="cricket-team-options"
              value={filters.query}
              onChange={(event) => onChange({ query: event.target.value })}
              placeholder="Team, competition or venue"
              data-testid="cricket-filter-search"
              className={cn(inputClass, "pl-9")}
            />
            <datalist id="cricket-team-options">
              {teamOptions.map((team) => (
                <option key={team} value={team} />
              ))}
            </datalist>
          </label>

          <label className="relative block xl:col-span-3">
            <span className="sr-only">Competition or series</span>
            <select
              value={filters.series}
              onChange={(event) => onChange({ series: event.target.value })}
              data-testid="cricket-filter-series"
              className={cn(inputClass, "appearance-none truncate pr-8")}
            >
              <option value="">All competitions</option>
              {seriesOptions.map((series) => (
                <option key={series} value={series}>
                  {series}
                </option>
              ))}
            </select>
            <ChevronDown
              className="pointer-events-none absolute right-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-[#7C8CA8]"
              aria-hidden="true"
            />
          </label>

          <label className="block xl:col-span-3">
            <span className="sr-only">Venue</span>
            <input
              type="text"
              list="cricket-venue-options"
              value={filters.venue}
              onChange={(event) => onChange({ venue: event.target.value })}
              placeholder="Venue"
              data-testid="cricket-filter-venue"
              className={inputClass}
            />
            <datalist id="cricket-venue-options">
              {venueOptions.map((venue) => (
                <option key={venue} value={venue} />
              ))}
            </datalist>
          </label>

          <label className="relative block xl:col-span-2">
            <span className="sr-only">Match state</span>
            <select
              value={filters.statusFilter ?? ""}
              onChange={(event) =>
                onChange({ statusFilter: event.target.value as CricketMatchStatus | "" })
              }
              aria-label="Match state"
              data-testid="cricket-filter-status"
              className={cn(inputClass, "appearance-none pr-8")}
            >
              {CRICKET_MATCH_STATUS_OPTIONS.map((option) => (
                <option key={option.value || "all"} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
            <ChevronDown
              className="pointer-events-none absolute right-2.5 top-1/2 h-4 w-4 -translate-y-1/2 text-[#7C8CA8]"
              aria-hidden="true"
            />
          </label>

          <label className="block xl:col-span-3">
            <span className="mb-1 block text-[10px] font-semibold uppercase tracking-wide text-[#7C8CA8]">
              From date (IST)
            </span>
            <input
              type="date"
              value={filters.from}
              max={filters.to || undefined}
              onChange={(event) => onChange({ from: event.target.value })}
              data-testid="cricket-filter-from"
              className={inputClass}
            />
          </label>

          <label className="block xl:col-span-3">
            <span className="mb-1 block text-[10px] font-semibold uppercase tracking-wide text-[#7C8CA8]">
              To date (IST)
            </span>
            <input
              type="date"
              value={filters.to}
              min={filters.from || undefined}
              onChange={(event) => onChange({ to: event.target.value })}
              data-testid="cricket-filter-to"
              className={inputClass}
            />
          </label>

          <label className="relative block xl:col-span-3">
            <span className="mb-1 block text-[10px] font-semibold uppercase tracking-wide text-[#7C8CA8]">
              Level
            </span>
            <select
              value={filters.scope ?? ""}
              onChange={(event) => onChange({ scope: event.target.value })}
              aria-label="Competition level"
              data-testid="cricket-filter-scope"
              className={cn(inputClass, "appearance-none pr-8")}
            >
              {CRICKET_SCOPE_OPTIONS.map((option) => (
                <option key={option.value || "all-scope"} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
            <ChevronDown
              className="pointer-events-none absolute bottom-3 right-2.5 h-4 w-4 text-[#7C8CA8]"
              aria-hidden="true"
            />
          </label>

          <label className="relative block xl:col-span-3">
            <span className="mb-1 block text-[10px] font-semibold uppercase tracking-wide text-[#7C8CA8]">
              Category
            </span>
            <select
              value={filters.category ?? ""}
              onChange={(event) => onChange({ category: event.target.value })}
              aria-label="Team category"
              data-testid="cricket-filter-category"
              className={cn(inputClass, "appearance-none pr-8")}
            >
              {CRICKET_CATEGORY_OPTIONS.map((option) => (
                <option key={option.value || "all-cat"} value={option.value}>
                  {option.label}
                </option>
              ))}
            </select>
            <ChevronDown
              className="pointer-events-none absolute bottom-3 right-2.5 h-4 w-4 text-[#7C8CA8]"
              aria-hidden="true"
            />
          </label>

          <div className="flex flex-wrap items-center gap-1.5 xl:col-span-6" aria-label="IST date presets">
            {CRICKET_IST_DATE_PRESETS.map((preset) => {
              const presetRange = getIstDatePresetRange(preset.id);
              const isSelected = filters.from === presetRange.from && filters.to === presetRange.to;
              return (
                <button
                  key={preset.id}
                  type="button"
                  onClick={() => onChange(isSelected ? { from: "", to: "" } : presetRange)}
                  aria-pressed={isSelected}
                  data-testid={`cricket-filter-preset-${preset.id}`}
                  className={cn(
                    "min-h-[32px] rounded-full border px-2.5 text-[11px] font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60",
                    isSelected
                      ? "border-[#8B5CF6]/55 bg-[#8B5CF6]/16 text-[#DDD6FE]"
                      : "border-white/10 bg-white/[0.02] text-[#A5B2C8] hover:border-[#38BDF8]/40"
                  )}
                >
                  {preset.label}
                </button>
              );
            })}
          </div>
        </div>

        {dateRangeInvalid ? (
          <p
            data-testid="cricket-filter-date-error"
            role="alert"
            className="mt-2 text-xs text-[#FCA5A5]"
          >
            The start date must be on or before the end date.
          </p>
        ) : null}
      </div>

      {chips.length > 0 ? (
        <ul className="mt-3 flex flex-wrap gap-1.5" aria-label="Selected filters">
          {chips.map((chip) => (
            <li key={`${chip.field}-${chip.label}`}>
              <button
                type="button"
                onClick={() => onClearField(chip.field)}
                data-testid={`cricket-filter-chip-${chip.field}`}
                className="inline-flex min-h-[30px] items-center gap-1 rounded-full border border-[#38BDF8]/25 bg-[#38BDF8]/[0.08] px-2.5 text-[11px] font-medium text-[#BAE6FD] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
              >
                {chip.label}
                <X className="h-3 w-3" aria-hidden="true" />
              </button>
            </li>
          ))}
        </ul>
      ) : null}
    </section>
  );
}

function StandingsTable({ standing }: { standing: CricketStanding }) {
  const rows = standing.standings.filter((row) => safeText(row.teamName).length > 0);
  if (rows.length === 0) return null;
  const hasNetRunRate = rows.some((row) => safeText(row.netRunRate).length > 0);
  return (
    <div data-testid={`cricket-standings-${standing.leagueId}`} className="mt-3 overflow-x-auto">
      <table className="w-full min-w-[420px] text-xs">
        <thead>
          <tr className="text-left text-[#7C8CA8]">
            <th scope="col" className="pb-1.5 pr-3 font-medium">Team</th>
            <th scope="col" className="pb-1.5 pr-3 font-medium">P</th>
            <th scope="col" className="pb-1.5 pr-3 font-medium">W</th>
            <th scope="col" className="pb-1.5 pr-3 font-medium">L</th>
            <th scope="col" className="pb-1.5 pr-3 font-medium">T</th>
            <th scope="col" className="pb-1.5 pr-3 font-medium">Pts</th>
            {hasNetRunRate ? <th scope="col" className="pb-1.5 font-medium">NRR</th> : null}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, index) => (
            <tr key={`${row.teamName}-${index}`} className="border-t border-white/[0.06]">
              <td className="py-1.5 pr-3 text-[#F4F7FF]">{row.teamName}</td>
              <td className="py-1.5 pr-3 tabular-nums text-[#DCE5F5]">{row.played}</td>
              <td className="py-1.5 pr-3 tabular-nums text-[#DCE5F5]">{row.won}</td>
              <td className="py-1.5 pr-3 tabular-nums text-[#DCE5F5]">{row.lost}</td>
              <td className="py-1.5 pr-3 tabular-nums text-[#DCE5F5]">{row.tied}</td>
              <td className="py-1.5 pr-3 tabular-nums font-semibold text-[#F4F7FF]">{row.points}</td>
              {hasNetRunRate ? (
                <td className="py-1.5 tabular-nums text-[#DCE5F5]">{safeText(row.netRunRate)}</td>
              ) : null}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function PaginationBar({
  pagination,
  page,
  isBusy,
  onPageChange,
  testId,
  itemLabel = "matches",
}: {
  pagination: CricketPagination | null;
  page: number;
  isBusy?: boolean;
  onPageChange: (nextPage: number) => void;
  testId: string;
  itemLabel?: string;
}) {
  if (!pagination || pagination.totalPages <= 1) return null;

  return (
    <nav
      aria-label="Pagination"
      data-testid={testId}
      className="mt-6 flex flex-wrap items-center justify-between gap-3 rounded-[20px] border border-white/[0.075] bg-[#080E18]/75 px-4 py-3 text-xs text-[#A5B2C8]"
    >
      <p data-testid={`${testId}-summary`} className="tabular-nums">
        Page <span className="font-semibold text-[#F4F7FF]">{pagination.page + 1}</span> of{" "}
        <span className="font-semibold text-[#F4F7FF]">{pagination.totalPages}</span> ·{" "}
        <span className="font-semibold text-[#F4F7FF]">{pagination.totalItems}</span> {itemLabel}
      </p>
      <div className="flex items-center gap-2">
        <button
          type="button"
          onClick={() => onPageChange(Math.max(0, page - 1))}
          disabled={!pagination.hasPrevious || isBusy}
          data-testid={`${testId}-prev`}
          className="inline-flex min-h-[44px] items-center gap-1.5 rounded-full border border-white/12 px-4 font-medium text-[#DCE5F5] transition-colors hover:border-[#38BDF8]/50 hover:text-[#F4F7FF] disabled:opacity-40 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
          Previous
        </button>
        <button
          type="button"
          onClick={() => onPageChange(page + 1)}
          disabled={!pagination.hasNext || isBusy}
          data-testid={`${testId}-next`}
          className="inline-flex min-h-[44px] items-center gap-1.5 rounded-full border border-[#38BDF8]/40 bg-[#38BDF8]/10 px-4 font-medium text-[#BAE6FD] transition-colors hover:bg-[#38BDF8]/20 disabled:opacity-40 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
        >
          Next
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </button>
      </div>
    </nav>
  );
}

function CompetitionCard({
  competition,
  onSelectSeries,
}: {
  competition: CricketCompetition;
  onSelectSeries: (competition: CricketCompetition) => void;
}) {
  const title = competitionLabel(competition);
  if (!title) return null;
  const counts = [
    competition.liveCount > 0 ? `${competition.liveCount} live` : null,
    competition.upcomingCount > 0 ? `${competition.upcomingCount} upcoming` : null,
    competition.completedCount > 0 ? `${competition.completedCount} completed` : null,
  ].filter(Boolean);
  const stats: Array<{ label: string; value: string; tone?: string }> = [];
  if (competition.season !== null && competition.season !== undefined) {
    stats.push({ label: "Season", value: String(competition.season) });
  }
  if (typeof competition.matchCount === "number" && Number.isFinite(competition.matchCount)) {
    stats.push({ label: "Matches", value: String(competition.matchCount) });
  }
  if (typeof competition.liveCount === "number" && Number.isFinite(competition.liveCount)) {
    stats.push({ label: "Live", value: String(competition.liveCount), tone: "text-[#6EE7B7]" });
  }

  return (
    <article
      data-testid={`cricket-series-card-${competition.id}`}
      className="group relative flex flex-col overflow-hidden rounded-[22px] border border-white/[0.075] bg-[linear-gradient(160deg,#0B1220,#080E19)] transition-colors hover:border-[#8B5CF6]/35"
    >
      <div className="relative h-[104px] shrink-0 overflow-hidden">
        <CricketImageBackground
          seed={`competition:${competition.id}`}
          testId={`cricket-series-image-${competition.id}`}
          className="opacity-45 saturate-[0.75] transition-transform duration-700 group-hover:scale-105 motion-reduce:transition-none"
        />
        <span
          aria-hidden="true"
          className="absolute inset-0 bg-[linear-gradient(180deg,rgba(5,7,17,0.35),rgba(8,14,25,0.96))]"
        />
        <span
          aria-hidden="true"
          className="absolute inset-x-5 top-0 h-px bg-gradient-to-r from-transparent via-[#8B5CF6]/55 to-transparent"
        />
        <div className="absolute inset-x-4 bottom-3 flex items-end justify-between gap-2">
          <h3 className="min-w-0 truncate text-base font-semibold leading-snug text-[#F4F7FF]" title={title}>
            {title}
          </h3>
          {competition.format ? (
            <span className="shrink-0 rounded-md border border-white/12 bg-black/40 px-2 py-0.5 text-[9px] font-semibold uppercase tracking-[0.14em] text-[#DCE5F5] backdrop-blur">
              {competition.format}
            </span>
          ) : null}
        </div>
      </div>

      <div className="flex flex-1 flex-col px-4 pb-4 pt-3 sm:px-5">
        {stats.length > 0 ? (
          <dl
            className={cn(
              "grid gap-2 text-sm",
              stats.length >= 3
                ? "grid-cols-3"
                : stats.length === 2
                  ? "grid-cols-2"
                  : "grid-cols-1"
            )}
          >
            {stats.map((stat) => (
              <div key={stat.label}>
                <dt className="text-[9px] uppercase tracking-[0.16em] text-[#7C8CA8]">
                  {stat.label}
                </dt>
                <dd className={cn("mt-0.5 tabular-nums text-[#F4F7FF]", stat.tone)}>
                  {stat.value}
                </dd>
              </div>
            ))}
          </dl>
        ) : null}
        {counts.length > 0 ? (
          <p className="mt-2 text-[11px] text-[#7C8CA8]">{counts.join(" · ")}</p>
        ) : null}

        <button
          type="button"
          onClick={() => onSelectSeries(competition)}
          data-testid={`cricket-series-matches-btn-${competition.id}`}
          className="mt-auto inline-flex min-h-[40px] items-center justify-center gap-1.5 rounded-full border border-[#38BDF8]/35 px-3 text-xs font-medium text-[#BAE6FD] transition-colors hover:border-[#38BDF8]/65 hover:bg-[#38BDF8]/[0.08] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none"
        >
          View series matches
          <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
        </button>
      </div>
    </article>
  );
}

function stripHlPrefix(id: string): string {
  return id.startsWith("hl-") ? id.slice(3) : id;
}

export function CricketCentre() {
  const [primarySection, setPrimarySection] = useState<PrimarySection>("live");
  const [filters, setFilters] = useState<CricketFilterState>(EMPTY_CRICKET_FILTERS);
  const [collections, setCollections] = useState<CricketCollections>(EMPTY_COLLECTIONS);
  const [isInitialLoading, setIsInitialLoading] = useState(true);
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [isTabLoading, setIsTabLoading] = useState(false);
  const [pendingKeys, setPendingKeys] = useState<Record<CollectionKey, boolean>>(EMPTY_PENDING);
  const [failures, setFailures] = useState<Partial<Record<CollectionKey, CricketApiFailure>>>({});
  const [statuses, setStatuses] = useState<Array<CricketDataStatus | null | undefined>>([]);
  const [fatalFailure, setFatalFailure] = useState<CricketApiFailure | null>(null);
  const [fallbackExhausted, setFallbackExhausted] = useState(false);
  const [seriesVisible, setSeriesVisible] = useState(PREVIEW_SIZE);
  const [serverPage, setServerPage] = useState(0);
  const [upcomingTotals, setUpcomingTotals] = useState<CricketPagination | null>(null);
  const [resultsTotals, setResultsTotals] = useState<CricketPagination | null>(null);
  const [serverMatches, setServerMatches] = useState<CricketMatch[] | null>(null);
  const [serverPagination, setServerPagination] = useState<CricketPagination | null>(null);
  const [serverStatus, setServerStatus] = useState<CricketDataStatus | null>(null);
  const [serverOverdueMatches, setServerOverdueMatches] = useState<CricketMatch[] | null>(null);
  const [overdueMatches, setOverdueMatches] = useState<CricketMatch[]>([]);
  const [focusedStanding, setFocusedStanding] = useState<CricketStanding | null>(null);
  const [urlReady, setUrlReady] = useState(false);
  const [snapshotRestored, setSnapshotRestored] = useState(false);

  const abortRef = useRef<AbortController | null>(null);
  const serverAbortRef = useRef<AbortController | null>(null);
  const standingAbortRef = useRef<AbortController | null>(null);
  const loadSeqRef = useRef(0);
  const lastNewMatchResyncRef = useRef(0);
  const knownIdsRef = useRef<Set<string>>(new Set());
  const hasDataRef = useRef(false);
  const fallbackPollCountRef = useRef(0);
  const recoveryAttemptsRef = useRef(0);
  const recoveryTimerRef = useRef<number | null>(null);
  const snapshotTimerRef = useRef<number | null>(null);
  const historyPushRef = useRef(false);

  hasDataRef.current =
    collections.live.length > 0 ||
    collections.upcoming.length > 0 ||
    collections.results.length > 0 ||
    collections.competitions.length > 0;

  knownIdsRef.current = new Set([
    ...collections.live.map((match) => match.id),
    ...collections.upcoming.map((match) => match.id),
    ...collections.results.map((match) => match.id),
  ]);

  const loadAll = useCallback(async (options?: { background?: boolean; force?: boolean }) => {
    const seq = ++loadSeqRef.current;

    if (!options?.background) {
      setIsInitialLoading(true);
    } else {
      setIsRefreshing(true);
    }

    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;

    const jobs: Array<{
      key: CollectionKey;
      request: () => Promise<CricketApiResult<CricketMatch[] | CricketCompetition[]>>;
    }> = [
      {
        key: "live",
        request: () => fetchCricketLive(50, controller.signal, { force: options?.force }),
      },
      {
        key: "upcoming",
        request: () =>
          fetchCricketMatches("SCHEDULED", 50, controller.signal, {
            force: options?.force,
            excludeOverdue: true,
          }),
      },
      {
        key: "results",
        request: () =>
          fetchCricketMatches("COMPLETED", 50, controller.signal, { force: options?.force }),
      },
      {
        key: "competitions",
        request: () => fetchCricketCompetitions(50, controller.signal, { force: options?.force }),
      },
    ];

    void fetchCricketMatches("SCHEDULED", 50, controller.signal, {
      force: options?.force,
      overdueOnly: true,
    }).then((res) => {
      if (controller.signal.aborted || seq !== loadSeqRef.current) return;
      if (res.ok) {
        setOverdueMatches(res.response.data);
      }
    });

    const settled = await Promise.all(
      jobs.map(async (job) => {
        const res = await job.request();
        if (controller.signal.aborted || seq !== loadSeqRef.current) {
          return { job, res };
        }

        if (res.ok) {
          setCollections((previous) => mergeCollection(previous, job.key, res.response.data));
          setSnapshotRestored(false);
        }

        setPendingKeys((previous) =>
          previous[job.key] ? { ...previous, [job.key]: false } : previous
        );
        setIsInitialLoading(false);
        return { job, res };
      })
    );

    if (controller.signal.aborted || seq !== loadSeqRef.current) {
      if (seq === loadSeqRef.current) {
        setIsRefreshing(false);
      }
      return;
    }

    const nextFailures: Partial<Record<CollectionKey, CricketApiFailure>> = {};
    const nextStatuses: Array<CricketDataStatus | null | undefined> = [];
    let successCount = 0;

    for (const { job, res } of settled) {
      if (res.ok) {
        successCount += 1;
        nextStatuses.push(res.response.dataStatus);
      } else if (res.code !== "ABORTED") {
        nextFailures[job.key] = res;
      }
    }

    const liveRes = settled[0]!.res as CricketApiResult<CricketMatch[]>;
    const upcomingRes = settled[1]!.res as CricketApiResult<CricketMatch[]>;
    const resultsRes = settled[2]!.res as CricketApiResult<CricketMatch[]>;
    const competitionsRes = settled[3]!.res as CricketApiResult<CricketCompetition[]>;

    setCollections((previous) => ({
      live: liveRes.ok ? liveRes.response.data : previous.live,
      upcoming: upcomingRes.ok ? upcomingRes.response.data : previous.upcoming,
      results: resultsRes.ok ? resultsRes.response.data : previous.results,
      competitions: competitionsRes.ok ? competitionsRes.response.data : previous.competitions,
    }));

    if (upcomingRes.ok && upcomingRes.response.pagination) {
      setUpcomingTotals(upcomingRes.response.pagination);
    }
    if (resultsRes.ok && resultsRes.response.pagination) {
      setResultsTotals(resultsRes.response.pagination);
    }

    setStatuses(nextStatuses);
    setFailures(nextFailures);
    setFatalFailure(
      successCount === 0 ? Object.values(nextFailures)[0] ?? null : null
    );
    setIsInitialLoading(false);
    setIsRefreshing(false);

    const shouldScheduleRecovery =
      recoveryAttemptsRef.current < 2 &&
      nextStatuses.some((status) => describeCricketDataState(status).shouldRevalidate);
    if (shouldScheduleRecovery && typeof window !== "undefined") {
      const delayMs = recoveryAttemptsRef.current === 0 ? 2_500 : 6_000;
      recoveryAttemptsRef.current += 1;
      if (recoveryTimerRef.current !== null) {
        window.clearTimeout(recoveryTimerRef.current);
      }
      recoveryTimerRef.current = window.setTimeout(() => {
        void loadAll({ background: true, force: true });
      }, delayMs);
    }
  }, []);

  // Restore the last verified snapshot before the browser paints so repeat
  // visits never flash the SSR skeleton or shift the hero; the background
  // revalidation effect below still refreshes every collection immediately.
  useIsomorphicLayoutEffect(() => {
    const snapshot = readCricketSnapshot();
    if (!snapshot) return;

    setCollections(snapshot.collections);
    setSnapshotRestored(true);
    setIsInitialLoading(false);
    setPendingKeys({
      live: snapshot.collections.live.length === 0,
      upcoming: snapshot.collections.upcoming.length === 0,
      results: snapshot.collections.results.length === 0,
      competitions: snapshot.collections.competitions.length === 0,
    });
  }, []);

  useEffect(() => {
    void loadAll();
    return () => {
      abortRef.current?.abort();
      serverAbortRef.current?.abort();
      standingAbortRef.current?.abort();
      if (recoveryTimerRef.current !== null) {
        window.clearTimeout(recoveryTimerRef.current);
      }
    };
  }, [loadAll]);

  useEffect(() => {
    if (!hasDataRef.current) return;
    if (snapshotTimerRef.current !== null) {
      window.clearTimeout(snapshotTimerRef.current);
    }
    snapshotTimerRef.current = window.setTimeout(() => {
      writeCricketSnapshot(collections);
    }, 800);
    return () => {
      if (snapshotTimerRef.current !== null) {
        window.clearTimeout(snapshotTimerRef.current);
      }
    };
  }, [collections]);

  const applyUrlSearchParams = useCallback((params: URLSearchParams) => {
    setFilters(cricketFiltersFromSearchParams(params));
    const requestedTab = params.get("tab") as PrimarySection | null;
    if (requestedTab && PRIMARY_TABS_SET.has(requestedTab)) {
      setPrimarySection(requestedTab);
    } else {
      setPrimarySection("live");
    }
    const rawPage = Number.parseInt(params.get("page") ?? "0", 10);
    setServerPage(Number.isFinite(rawPage) && rawPage > 0 ? rawPage : 0);
  }, []);

  useEffect(() => {
    if (typeof window === "undefined") return;
    applyUrlSearchParams(new URLSearchParams(window.location.search));
    setUrlReady(true);

    const handlePopState = () => {
      applyUrlSearchParams(new URLSearchParams(window.location.search));
    };
    window.addEventListener("popstate", handlePopState);
    return () => window.removeEventListener("popstate", handlePopState);
  }, [applyUrlSearchParams]);

  useEffect(() => {
    if (!urlReady || typeof window === "undefined") return;
    const params = cricketFiltersToSearchParams(filters);
    params.set("tab", primarySection);
    if (serverPage > 0) {
      params.set("page", String(serverPage));
    }
    const query = params.toString();
    const targetUrl = `${window.location.pathname}${query ? `?${query}` : ""}`;
    if (historyPushRef.current) {
      historyPushRef.current = false;
      window.history.pushState(null, "", targetUrl);
    } else {
      window.history.replaceState(null, "", targetUrl);
    }
  }, [filters, primarySection, serverPage, urlReady]);

  const dateRangeInvalid = Boolean(filters.from && filters.to && filters.from > filters.to);

  // Server-driven pagination and filtering for UPCOMING and RESULTS tabs, plus filtered LIVE.
  useEffect(() => {
    if (!urlReady) return;
    if (primarySection === "series") {
      setIsTabLoading(false);
      return;
    }
    if (primarySection === "live" && !hasActiveCricketFilters(filters)) {
      setIsTabLoading(false);
      setServerMatches(null);
      setServerPagination(null);
      setServerStatus(null);
      setServerOverdueMatches(null);
      return;
    }

    const controller = new AbortController();
    serverAbortRef.current?.abort();
    serverAbortRef.current = controller;
    setIsTabLoading(true);

    const formats = serverFormatsForSelection(filters.format);

    const timer = window.setTimeout(() => {
      const commonFilter = {
        from: dateRangeInvalid ? undefined : filters.from || undefined,
        to: dateRangeInvalid ? undefined : filters.to || undefined,
        tz: "Asia/Kolkata",
        series: filters.series || undefined,
        indiaOnly: filters.indiaOnly || undefined,
        indiaCategory: filters.indiaCategory || undefined,
        scope: filters.scope || undefined,
        category: filters.category || undefined,
        q: filters.query || undefined,
      };

      if (primarySection === "upcoming") {
        void fetchCricketMatchQuery(
          {
            ...commonFilter,
            status: "SCHEDULED",
            limit: SERVER_PAGE_SIZE,
            page: serverPage,
            format: formats.length > 1 ? formats : formats[0],
            excludeOverdue: true,
          },
          controller.signal
        ).then((result) => {
          if (controller.signal.aborted) return;
          setIsTabLoading(false);
          if (!result.ok) return;
          // One authoritative backend ranking + page: preserve the exact slice
          // (dedupe only guards against a repeated id, never re-orders).
          setServerMatches(dedupeMatchesById(result.response.data));
          const nextPagination = result.response.pagination ?? null;
          setServerPagination(nextPagination);
          if (nextPagination && !hasActiveCricketFilters(filters)) {
            setUpcomingTotals(nextPagination);
          }
          setServerStatus(result.response.dataStatus ?? null);
        });


        void fetchCricketMatchQuery(
          {
            ...commonFilter,
            status: "SCHEDULED",
            limit: 50,
            page: 0,
            overdueOnly: true,
          },
          controller.signal
        ).then((res) => {
          if (controller.signal.aborted) return;
          if (res.ok) setServerOverdueMatches(res.response.data);
        });
        return;
      }

      if (primarySection === "results") {
        const specificOutcome =
          filters.statusFilter && isCompletedResultStatus(filters.statusFilter)
            ? filters.statusFilter
            : null;
        // Every page uses the same full terminal-outcome set so pages after 0
        // still include ABANDONED/CANCELLED/NO_RESULT and the totals, page
        // count and rows all share one status criterion. LIVE/SCHEDULED are
        // never part of Results.
        const resultStatuses: CricketMatchStatus[] = specificOutcome
          ? [specificOutcome]
          : ["COMPLETED", "ABANDONED", "CANCELLED", "NO_RESULT"];

        void fetchCricketMatchQuery(
          {
            ...commonFilter,
            status: resultStatuses,
            limit: SERVER_PAGE_SIZE,
            page: serverPage,
            format: formats.length > 1 ? formats : formats[0],
          },
          controller.signal
        ).then((result) => {
          if (controller.signal.aborted) return;
          setIsTabLoading(false);
          if (!result.ok) return;
          // Keep only genuine terminal outcomes; never re-order the server slice.
          const rows = result.response.data.filter((match) =>
            isCompletedResultStatus(resolveMatchStatus(match))
          );
          setServerMatches(dedupeMatchesById(rows));
          const nextPagination = result.response.pagination ?? null;
          setServerPagination(nextPagination);
          if (nextPagination && !hasActiveCricketFilters(filters)) {
            setResultsTotals(nextPagination);
          }
          setServerStatus(result.response.dataStatus ?? null);
        });
        return;
      }

      // LIVE tab with active filters
      void fetchCricketMatchQuery(
        {
          ...commonFilter,
          status: "LIVE",
          limit: 50,
          page: 0,
          format: formats.length > 1 ? formats : formats[0],
        },
        controller.signal
      ).then((result) => {
        if (controller.signal.aborted) return;
        setIsTabLoading(false);
        if (!result.ok) return;
        setServerMatches(dedupeMatchesById(result.response.data));
        setServerPagination(null);
        setServerStatus(result.response.dataStatus ?? null);
      });
    }, filters.query ? 260 : 30);

    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [urlReady, primarySection, filters, serverPage, dateRangeInvalid]);

  const handleEvent = useCallback(
    (payload: Parameters<typeof applyCricketEventToBuckets>[1]) => {
      setCollections((previous) => {
        const next = applyCricketEventToBuckets(previous, payload);
        return next === previous ? previous : { ...previous, ...next };
      });
      setFailures((previous) => {
        if (!previous.live) return previous;
        const copy = { ...previous };
        delete copy.live;
        return copy;
      });
      setStatuses((previous) =>
        previous.length > 0
          ? previous.map((st, idx) =>
              idx === 0 ? markRecoveredSseStatus(st, payload.fetchedAt, payload.fetchedAt) : st
            )
          : [markRecoveredSseStatus(null, payload.fetchedAt, payload.fetchedAt)]
      );

      if (!knownIdsRef.current.has(payload.matchId)) {
        const now = Date.now();
        if (now - lastNewMatchResyncRef.current >= 10_000) {
          lastNewMatchResyncRef.current = now;
          void loadAll({ background: true, force: true });
        }
      }
      // A material event proves the stream is delivering fresh data, so pause
      // and re-arm the bounded fallback counter.
      fallbackPollCountRef.current = 0;
      setFallbackExhausted(false);
    },
    [loadAll]
  );

  const { status: sseStatus, reconnectCount, lastMaterialEventAt, retryNow } = useCricketEvents({
    enabled: true,
    onEvent: handleEvent,
    onResync: () => {
      void loadAll({ background: true, force: true });
    },
    onFallback: () => {
      fallbackPollCountRef.current = 0;
      setFallbackExhausted(false);
      void loadAll({ background: true, force: true });
    },
  });

  useEffect(() => {
    if (sseStatus !== "polling" || fallbackExhausted) return;
    const timer = window.setInterval(() => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
      fallbackPollCountRef.current += 1;
      void loadAll({ background: true, force: true });
      if (fallbackPollCountRef.current >= MAX_SSE_FALLBACK_POLLS) {
        setFallbackExhausted(true);
      }
    }, SSE_FALLBACK_POLL_MS);
    return () => window.clearInterval(timer);
  }, [sseStatus, fallbackExhausted, loadAll]);

  // SSE may stay "connected" (heartbeating) while delivering no material
  // events — for example when the producer is disabled or idle. A heartbeat is
  // not fresh data, so when the last material event is older than the stale
  // window we run a slow, bounded fallback poll instead of showing a frozen
  // snapshot. Any material event resets the counter and suspends this poll.
  useEffect(() => {
    if (sseStatus !== "connected") return;
    const timer = window.setInterval(() => {
      if (typeof document !== "undefined" && document.visibilityState === "hidden") return;
      if (fallbackExhausted) return;
      const lastMs = lastMaterialEventAt ? Date.parse(lastMaterialEventAt) : Number.NaN;
      if (!isSseDataStale("connected", lastMs, Date.now(), SSE_MATERIAL_STALE_MS)) return;
      fallbackPollCountRef.current += 1;
      void loadAll({ background: true, force: true });
      if (fallbackPollCountRef.current >= MAX_SSE_FALLBACK_POLLS) {
        setFallbackExhausted(true);
      }
    }, SSE_FALLBACK_POLL_MS);
    return () => window.clearInterval(timer);
  }, [sseStatus, lastMaterialEventAt, fallbackExhausted, loadAll]);

  const handleSseRetry = useCallback(() => {
    fallbackPollCountRef.current = 0;
    setFallbackExhausted(false);
    retryNow();
  }, [retryNow]);

  const allMatches = useMemo(() => {
    const byId = new Map<string, CricketMatch>();
    for (const match of [...collections.live, ...collections.upcoming, ...collections.results]) {
      byId.set(match.id, match);
    }
    return [...byId.values()].map((match) => ({
      ...match,
      status: resolveMatchStatus(match),
    }));
  }, [collections.live, collections.upcoming, collections.results]);

  const appliedFilters = useMemo(
    () => (dateRangeInvalid ? { ...filters, from: "", to: "" } : filters),
    [filters, dateRangeInvalid]
  );

  const filteredCompetitions = useMemo(() => {
    return collections.competitions.filter((competition) => {
      const competitionName =
        typeof competition.name === "string" ? competition.name.trim().toLowerCase() : "";
      if (!competitionName) return false;
      if (
        filters.format &&
        !(
          competition.format === filters.format ||
          (filters.format === "T20" &&
            (competition.format === "T20I" || competition.format === "Domestic T20"))
        )
      ) {
        return false;
      }
      if (filters.series && !competitionName.includes(filters.series.toLowerCase())) {
        return false;
      }
      if (filters.query && !competitionName.includes(filters.query.toLowerCase())) {
        return false;
      }
      return true;
    });
  }, [collections.competitions, filters.format, filters.series, filters.query]);

  // Only inspect standings when focused on a single verified Highlightly series in SERIES tab.
  useEffect(() => {
    standingAbortRef.current?.abort();
    if (primarySection !== "series" || !filters.series) {
      setFocusedStanding(null);
      return;
    }
    const exactMatch = filteredCompetitions.find(
      (comp) =>
        comp.id.startsWith("hl-") &&
        comp.name.trim().toLowerCase() === filters.series.trim().toLowerCase()
    );
    if (!exactMatch) {
      setFocusedStanding(null);
      return;
    }
    const controller = new AbortController();
    standingAbortRef.current = controller;
    void fetchCricketStandings(
      stripHlPrefix(exactMatch.id),
      exactMatch.season ?? undefined,
      controller.signal
    ).then((res) => {
      if (controller.signal.aborted) return;
      if (
        res.ok &&
        res.response.dataStatus?.availability === "AVAILABLE" &&
        hasVerifiedStandings(res.response.data)
      ) {
        setFocusedStanding(res.response.data);
      } else {
        setFocusedStanding(null);
      }
    });
    return () => controller.abort();
  }, [primarySection, filters.series, filteredCompetitions]);

  const liveMatches = useMemo(() => {
    const usingServer =
      primarySection === "live" && hasActiveCricketFilters(filters) && serverMatches !== null;
    const source = usingServer ? serverMatches : collections.live;
    const mapped = source.map((m) => ({ ...m, status: resolveMatchStatus(m) }));
    // Backend rows are already filtered by the authoritative server query;
    // re-filtering them client-side can only drop rows through semantic drift.
    const filtered = usingServer ? mapped : filterCricketMatches(mapped, appliedFilters);
    return dedupeMatchesById(
      filtered.filter((match) => isActiveCricketStatus(match.status))
    );
  }, [primarySection, filters, serverMatches, collections.live, appliedFilters]);

  const upcomingMatches = useMemo(() => {
    const usingServer = primarySection === "upcoming" && serverMatches !== null;
    const source = usingServer ? serverMatches : collections.upcoming;
    const mapped = source.map((m) => ({ ...m, status: resolveMatchStatus(m) }));
    const filtered = usingServer ? mapped : filterCricketMatches(mapped, appliedFilters);
    return dedupeMatchesById(
      filtered.filter(
        (match) => match.status === "SCHEDULED" && !isOverdueScheduledMatch(match)
      )
    );
  }, [primarySection, serverMatches, collections.upcoming, appliedFilters]);

  const resultsMatches = useMemo(() => {
    const usingServer = primarySection === "results" && serverMatches !== null;
    const source = usingServer ? serverMatches : collections.results;
    const mapped = source.map((m) => ({ ...m, status: resolveMatchStatus(m) }));
    let filtered: CricketMatch[];
    if (usingServer) {
      filtered = mapped;
    } else {
      const resultFilters =
        filters.statusFilter && !isCompletedResultStatus(filters.statusFilter)
          ? { ...appliedFilters, statusFilter: "" as const }
          : appliedFilters;
      filtered = filterCricketMatches(mapped, resultFilters);
    }
    return dedupeMatchesById(
      filtered.filter((match) => isCompletedResultStatus(match.status))
    );
  }, [primarySection, serverMatches, collections.results, appliedFilters, filters.statusFilter]);

  const overdueScheduledMatches = useMemo(() => {
    const usingServer = primarySection === "upcoming" && serverOverdueMatches !== null;
    const overduePool = usingServer ? serverOverdueMatches : overdueMatches;
    const clientFilters =
      usingServer && appliedFilters.query ? { ...appliedFilters, query: "" } : appliedFilters;
    const byId = new Map<string, CricketMatch>();
    for (const match of overduePool) {
      if (resolveMatchStatus(match) === "SCHEDULED" && isOverdueScheduledMatch(match)) {
        byId.set(match.id, match);
      }
    }
    return sortMatchesByRelevance(filterCricketMatches([...byId.values()], clientFilters));
  }, [primarySection, serverOverdueMatches, overdueMatches, appliedFilters]);

  const activeUpcomingBucket: UpcomingTimeBucket = useMemo(() => {
    if (!filters.from && !filters.to) return "all";
    for (const bucket of CRICKET_UPCOMING_BUCKETS) {
      if (bucket.id === "all") continue;
      const range = getIstUpcomingBucketRange(bucket.id);
      if (filters.from === range.from && (filters.to || "") === range.to) {
        return bucket.id;
      }
    }
    return "all";
  }, [filters.from, filters.to]);

  const groupedUpcoming = useMemo(() => {
    const buckets: Array<{ id: Exclude<UpcomingTimeBucket, "all">; label: string; matches: CricketMatch[] }> = [
      { id: "today", label: "Today (IST)", matches: [] },
      { id: "tomorrow", label: "Tomorrow (IST)", matches: [] },
      { id: "next7", label: "Next 7 days", matches: [] },
      { id: "later", label: "Later fixtures", matches: [] },
    ];
    const byId = new Map(buckets.map((b) => [b.id, b]));
    const seen = new Set<string>();
    for (const match of upcomingMatches) {
      if (seen.has(match.id)) continue;
      seen.add(match.id);
      const bucketKey = classifyUpcomingBucket(match.scheduledAt) ?? "later";
      byId.get(bucketKey)?.matches.push(match);
    }
    return buckets.filter((b) => b.matches.length > 0);
  }, [upcomingMatches]);

  const featured = useMemo(
    () =>
      selectFeaturedLiveMatch(liveMatches) ??
      upcomingMatches[0] ??
      resultsMatches[0] ??
      selectFeaturedLiveMatch(allMatches) ??
      null,
    [liveMatches, upcomingMatches, resultsMatches, allMatches]
  );

  const teamOptions = useMemo(() => getTeamOptions(allMatches), [allMatches]);
  const seriesOptions = useMemo(() => {
    const names = new Set(getSeriesOptions(allMatches));
    for (const competition of collections.competitions) {
      const name = typeof competition.name === "string" ? competition.name.trim() : "";
      if (name) names.add(name);
    }
    return [...names].sort((a, b) => a.localeCompare(b));
  }, [allMatches, collections.competitions]);
  const venueOptions = useMemo(() => getVenueOptions(allMatches), [allMatches]);

  const combinedStatus = useMemo(
    () => combineCricketDataStatus([...statuses, serverStatus]),
    [statuses, serverStatus]
  );
  const dataStatePresentation = useMemo(
    () => describeCricketDataState(combinedStatus),
    [combinedStatus]
  );
  const activeFailures = Object.entries(failures).filter(
    (entry): entry is [CollectionKey, CricketApiFailure] => Boolean(entry[1])
  );
  const showSkeleton = isInitialLoading && !hasDataRef.current;
  const showFatal = fatalFailure !== null && !hasDataRef.current;
  const activeTabFilteredOut =
    hasActiveCricketFilters(filters) &&
    ((primarySection === "live" && liveMatches.length === 0) ||
      (primarySection === "upcoming" && upcomingMatches.length === 0) ||
      (primarySection === "results" && resultsMatches.length === 0) ||
      (primarySection === "series" && filteredCompetitions.length === 0));
  const scorecardDegraded = Boolean(
    combinedStatus.degraded || combinedStatus.unavailableProviders.length > 0
  );

  const updateFilters = (patch: Partial<CricketFilterState>) => {
    setServerPage(0);
    setSeriesVisible(PREVIEW_SIZE);
    setFilters((previous) => ({ ...previous, ...patch }));
  };
  const clearFilters = () => {
    setServerPage(0);
    setSeriesVisible(PREVIEW_SIZE);
    setFilters(EMPTY_CRICKET_FILTERS);
  };
  const clearFilterField = (field: keyof CricketFilterState) => {
    setServerPage(0);
    setFilters((previous) => ({
      ...previous,
      [field]: field === "indiaOnly" ? false : "",
      ...(field === "indiaOnly" ? { indiaCategory: "" as const } : {}),
    }));
  };

  const switchTab = (section: PrimarySection) => {
    if (section === primarySection) return;
    historyPushRef.current = true;
    setServerPage(0);
    setPrimarySection(section);
  };

  const handleUpcomingBucketSelect = (bucketId: UpcomingTimeBucket) => {
    updateFilters(getIstUpcomingBucketRange(bucketId));
  };

  const handleSelectSeries = (competition: CricketCompetition) => {
    historyPushRef.current = true;
    setServerPage(0);
    setFilters((previous) => ({
      ...previous,
      series: competition.name,
      statusFilter: "",
    }));
    setPrimarySection(competition.upcomingCount > 0 ? "upcoming" : "results");
  };

  const handlePageChange = (nextPage: number) => {
    setServerPage(nextPage);
    if (typeof document !== "undefined") {
      document.getElementById("cricket-content")?.scrollIntoView({ behavior: "smooth", block: "start" });
    }
  };

  const sectionCounts: Record<PrimarySection, number> = {
    live: liveMatches.length,
    upcoming:
      primarySection === "upcoming" && serverPagination
        ? serverPagination.totalItems
        : upcomingTotals?.totalItems ?? upcomingMatches.length,
    results:
      primarySection === "results" && serverPagination
        ? serverPagination.totalItems
        : resultsTotals?.totalItems ?? resultsMatches.length,
    series: filteredCompetitions.length,
  };

  const sectionSkeleton = (count = 3) => <MatchGridSkeleton count={count} />;

  const renderMatchGrid = (matches: CricketMatch[], testId: string, isResultsGrid = false) =>
    matches.length > 0 ? (
      <div data-testid={testId} className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">
        {matches.map((match) => (
          <MatchCard
            key={match.id}
            match={match}
            scorecardDegraded={isResultsGrid ? scorecardDegraded : false}
            isStale={combinedStatus.stale}
          />
        ))}
      </div>
    ) : null;

  return (
    <div data-testid="cricket-centre" className="min-h-screen bg-[#050711] text-[#F4F7FF]">
      <SportsHeader />

      <CricketHero
        featured={featured}
        filteredOut={activeTabFilteredOut}
        isLoading={showSkeleton}
      />

      <main
        id="cricket-content"
        data-testid="cricket-content"
        className="ep-safe-bottom mx-auto w-full max-w-[1600px] px-4 pb-12 sm:px-6 xl:px-8"
      >
        <div className="flex flex-wrap items-center justify-between gap-3 border-y border-white/[0.06] py-3">
          <nav aria-label="Cricket collections" className="min-w-0 max-w-full overflow-x-auto no-scrollbar">
            <div
              role="tablist"
              aria-label="Match collections"
              data-testid="cricket-primary-nav"
              className="inline-flex min-w-max items-center gap-1 rounded-full border border-white/10 bg-white/[0.025] p-1"
            >
              {PRIMARY_SECTIONS.map((section, idx) => {
                const selected = primarySection === section.id;
                return (
                  <button
                    key={section.id}
                    id={`cricket-tab-${section.id}`}
                    type="button"
                    role="tab"
                    tabIndex={selected ? 0 : -1}
                    aria-selected={selected}
                    aria-controls={`cricket-section-${section.id}`}
                    data-testid={`cricket-tab-${section.id}`}
                    onClick={() => switchTab(section.id)}
                    onKeyDown={(event) => {
                      let nextIdx: number | null = null;
                      if (event.key === "ArrowRight") {
                        nextIdx = (idx + 1) % PRIMARY_SECTIONS.length;
                      } else if (event.key === "ArrowLeft") {
                        nextIdx = (idx - 1 + PRIMARY_SECTIONS.length) % PRIMARY_SECTIONS.length;
                      } else if (event.key === "Home") {
                        nextIdx = 0;
                      } else if (event.key === "End") {
                        nextIdx = PRIMARY_SECTIONS.length - 1;
                      }
                      if (nextIdx === null) return;
                      event.preventDefault();
                      const next = PRIMARY_SECTIONS[nextIdx];
                      if (next) {
                        switchTab(next.id);
                        document.getElementById(`cricket-tab-${next.id}`)?.focus();
                      }
                    }}
                    className={cn(
                      "inline-flex min-h-[42px] items-center gap-1.5 rounded-full px-3.5 text-xs font-semibold transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60 motion-reduce:transition-none sm:min-h-[38px] sm:px-4",
                      selected
                        ? "bg-[#38BDF8]/18 text-[#BAE6FD]"
                        : "text-[#A5B2C8] hover:text-[#F4F7FF]"
                    )}
                  >
                    {section.label}
                    <span
                      className={cn(
                        "text-[10px] tabular-nums",
                        selected ? "text-[#7DD3FC]" : "text-[#6F7F99]"
                      )}
                    >
                      {sectionCounts[section.id]}
                    </span>
                  </button>
                );
              })}
            </div>
          </nav>

          <div className="flex flex-wrap items-center gap-2">
            <SseStatus
              status={sseStatus}
              reconnectCount={reconnectCount}
              fallbackExhausted={fallbackExhausted}
              onRetry={handleSseRetry}
            />
            {snapshotRestored ? (
              <span
                data-testid="cricket-snapshot-status"
                className="inline-flex min-h-[30px] items-center gap-1.5 rounded-full border border-[#FBBF24]/30 bg-[#FBBF24]/[0.07] px-2.5 text-[11px] font-medium text-[#FCD34D]"
                role="status"
                aria-live="polite"
              >
                <RefreshCw className="h-3 w-3 animate-spin" aria-hidden="true" />
                Revalidating
              </span>
            ) : null}
            <button
              type="button"
              onClick={() => void loadAll({ background: true, force: true })}
              disabled={isRefreshing}
              data-testid="cricket-refresh-btn"
              aria-label="Refresh cricket data"
              className="inline-flex h-9 w-9 items-center justify-center rounded-full border border-white/10 text-[#A5B2C8] transition-colors hover:border-[#38BDF8]/40 hover:text-[#F4F7FF] disabled:opacity-60 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
            >
              <RefreshCw className={cn("h-3.5 w-3.5", isRefreshing && "animate-spin")} aria-hidden="true" />
            </button>
          </div>
        </div>

        <div className="pt-4">
          <FilterBar
            filters={filters}
            teamOptions={teamOptions}
            seriesOptions={seriesOptions}
            venueOptions={venueOptions}
            dateRangeInvalid={dateRangeInvalid}
            onChange={updateFilters}
            onClear={clearFilters}
            onClearField={clearFilterField}
          />
        </div>

        {combinedStatus.stale ? (
          <div className="mt-4">
            <Notice tone="warning" title="Showing last known good cricket data">
              A refresh did not complete. Scores and fixtures already stored by Earthpulse are
              shown.
            </Notice>
          </div>
        ) : null}

        {combinedStatus.degraded && combinedStatus.unavailableProviders.length > 0 ? (
          <div className="mt-4">
            <Notice tone="info" title="Some cricket data is temporarily unavailable">
              Stored matches and scores are shown where available. Live updates will resume
              automatically.
            </Notice>
          </div>
        ) : null}

        {activeFailures.length > 0 && hasDataRef.current ? (
          <div data-testid="cricket-tab-error" className="mt-4">
            <Notice
              tone="warning"
              title="Some cricket collections may be incomplete"
              onRetry={() => void loadAll({ background: true, force: true })}
            >
              {describeCricketFailure(activeFailures[0]![1].code, activeFailures[0]![1].message)}
            </Notice>
          </div>
        ) : null}

        {showFatal ? (
          <div data-testid="cricket-fatal-error" className="mt-5">
            <Notice
              tone="error"
              title="Cricket data is unavailable"
              onRetry={() => void loadAll({ force: true })}
            >
              {describeCricketFailure(fatalFailure.code, fatalFailure.message)}
            </Notice>
          </div>
        ) : showSkeleton ? (
          <section
            id={`cricket-section-${primarySection}`}
            role="tabpanel"
            aria-labelledby={`cricket-tab-${primarySection}`}
            data-testid={`cricket-panel-${primarySection}`}
            className="mt-6"
          >
            <MatchGridSkeleton />
          </section>
        ) : (
          <div className="mt-6">
            {primarySection === "live" ? (
              <EditorialSection
                id="live"
                eyebrow="Live now"
                title="In play"
                count={liveMatches.length}
                action={
                  <button
                    type="button"
                    onClick={() => switchTab("upcoming")}
                    className="inline-flex min-h-[36px] items-center gap-1 rounded-full border border-white/10 px-3 text-xs font-medium text-[#BAE6FD] hover:border-[#38BDF8]/40 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
                  >
                    Upcoming schedule
                    <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
                  </button>
                }
              >
                {(pendingKeys.live || isTabLoading) && liveMatches.length === 0 ? (
                  sectionSkeleton(3)
                ) : liveMatches.length > 0 ? (
                  renderMatchGrid(liveMatches, "cricket-match-grid-live")
                ) : (
                  <div className="space-y-4">
                    <EmptyState message="No verified live cricket matches match this view right now." />
                    <div className="flex justify-center">
                      <button
                        type="button"
                        onClick={() => switchTab("upcoming")}
                        className="inline-flex min-h-[44px] items-center gap-1.5 rounded-full border border-[#38BDF8]/40 bg-[#38BDF8]/10 px-5 text-xs font-semibold text-[#BAE6FD] hover:bg-[#38BDF8]/20 focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
                      >
                        Browse upcoming fixtures
                        <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
                      </button>
                    </div>
                  </div>
                )}
              </EditorialSection>
            ) : null}

            {primarySection === "upcoming" ? (
              <EditorialSection
                id="upcoming"
                eyebrow="Schedule calendar"
                title="Upcoming fixtures"
                count={serverPagination?.totalItems ?? upcomingTotals?.totalItems ?? upcomingMatches.length}
              >
                <div
                  data-testid="cricket-upcoming-buckets"
                  role="group"
                  aria-label="Upcoming schedule windows"
                  className="mb-5 flex flex-wrap items-center gap-1.5"
                >
                  {CRICKET_UPCOMING_BUCKETS.map((bucket) => {
                    const selected = activeUpcomingBucket === bucket.id;
                    return (
                      <button
                        key={bucket.id}
                        type="button"
                        aria-pressed={selected}
                        data-testid={`cricket-upcoming-bucket-${bucket.id}`}
                        onClick={() => handleUpcomingBucketSelect(bucket.id)}
                        className={cn(
                          "min-h-[36px] rounded-full border px-3 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60",
                          selected
                            ? "border-[#38BDF8]/55 bg-[#38BDF8]/16 text-[#BAE6FD]"
                            : "border-white/10 bg-white/[0.02] text-[#A5B2C8] hover:border-[#38BDF8]/40 hover:text-[#F4F7FF]"
                        )}
                      >
                        {bucket.label}
                      </button>
                    );
                  })}
                </div>

                {(pendingKeys.upcoming || isTabLoading) && upcomingMatches.length === 0 ? (
                  sectionSkeleton(6)
                ) : upcomingMatches.length > 0 ? (
                  <div className="space-y-8">
                    {groupedUpcoming.map((group) => (
                      <div key={group.id} data-testid={`cricket-upcoming-group-${group.id}`}>
                        <h3 className="mb-3 flex items-center gap-2 text-xs font-semibold uppercase tracking-[0.18em] text-[#7DD3FC]">
                          <span>{group.label}</span>
                          <span className="rounded-full bg-[#38BDF8]/12 px-2 py-0.5 text-[10px] tabular-nums text-[#BAE6FD]">
                            {group.matches.length}
                          </span>
                        </h3>
                        {renderMatchGrid(group.matches, `cricket-match-grid-upcoming-${group.id}`)}
                      </div>
                    ))}
                    <PaginationBar
                      pagination={serverPagination ?? upcomingTotals}
                      page={serverPage}
                      isBusy={isTabLoading}
                      onPageChange={handlePageChange}
                      testId="cricket-upcoming-pagination"
                      itemLabel="upcoming fixtures"
                    />
                  </div>
                ) : (
                  <EmptyState message="No upcoming cricket fixtures match these filters." />
                )}

                {overdueScheduledMatches.length > 0 ? (
                  <section
                    data-testid="cricket-overdue-section"
                    aria-label="Fixtures awaiting provider update"
                    className="mt-8 rounded-[22px] border border-[#FBBF24]/20 bg-[#FBBF24]/[0.035] p-4 sm:p-5"
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <p className="text-[10px] font-semibold uppercase tracking-[0.22em] text-[#FCD34D]">
                          Status unconfirmed
                        </p>
                        <h3 className="mt-1.5 font-serif text-xl font-normal text-[#F4F7FF]">
                          Awaiting provider update ({overdueScheduledMatches.length})
                        </h3>
                      </div>
                      <p className="max-w-xl text-xs leading-relaxed text-[#C8D2E2]">
                        Scheduled kickoff passed; awaiting a confirmed result, delay, or postponement.
                        These are never treated as ordinary upcoming fixtures.
                      </p>
                    </div>
                    <div className="mt-4">
                      {renderMatchGrid(
                        overdueScheduledMatches.slice(0, PREVIEW_SIZE),
                        "cricket-match-grid-overdue"
                      )}
                    </div>
                  </section>
                ) : null}
              </EditorialSection>
            ) : null}

            {primarySection === "results" ? (
              <EditorialSection
                id="results"
                eyebrow="Completed outcomes"
                title="Match results"
                count={serverPagination?.totalItems ?? resultsTotals?.totalItems ?? resultsMatches.length}
              >
                <div
                  data-testid="cricket-results-outcomes"
                  role="group"
                  aria-label="Result outcome filter"
                  className="mb-5 flex flex-wrap items-center gap-1.5"
                >
                  {CRICKET_RESULT_OUTCOME_OPTIONS.map((option) => {
                    const selected =
                      (isCompletedResultStatus((filters.statusFilter || "UNKNOWN") as CricketMatchStatus)
                        ? filters.statusFilter
                        : "") === option.value;
                    return (
                      <button
                        key={option.value || "all-outcomes"}
                        type="button"
                        aria-pressed={selected}
                        data-testid={`cricket-result-outcome-${option.value || "all"}`}
                        onClick={() => updateFilters({ statusFilter: option.value })}
                        className={cn(
                          "min-h-[36px] rounded-full border px-3 text-xs font-medium transition-colors focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60",
                          selected
                            ? "border-[#8B5CF6]/55 bg-[#8B5CF6]/18 text-[#DDD6FE]"
                            : "border-white/10 bg-white/[0.02] text-[#A5B2C8] hover:border-[#8B5CF6]/40 hover:text-[#F4F7FF]"
                        )}
                      >
                        {option.label}
                      </button>
                    );
                  })}
                </div>

                {(pendingKeys.results || isTabLoading) && resultsMatches.length === 0 ? (
                  sectionSkeleton(6)
                ) : resultsMatches.length > 0 ? (
                  <>
                    {renderMatchGrid(resultsMatches, "cricket-match-grid-results", true)}
                    <PaginationBar
                      pagination={serverPagination ?? resultsTotals}
                      page={serverPage}
                      isBusy={isTabLoading}
                      onPageChange={handlePageChange}
                      testId="cricket-results-pagination"
                      itemLabel="results"
                    />
                  </>
                ) : (
                  <EmptyState message="No completed or terminal cricket results match these filters." />
                )}
              </EditorialSection>
            ) : null}

            {primarySection === "series" ? (
              <EditorialSection
                id="series"
                eyebrow="Competitions"
                title="Active series & tournaments"
                count={filteredCompetitions.length}
                action={
                  filteredCompetitions.length > seriesVisible ? (
                    <button
                      type="button"
                      onClick={() => setSeriesVisible((count) => count + PREVIEW_SIZE)}
                      data-testid="cricket-show-more-competitions"
                      className="inline-flex min-h-[36px] items-center gap-1 rounded-full px-3 text-xs font-medium text-[#BAE6FD] hover:bg-[#38BDF8]/[0.08] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
                    >
                      Show more series
                      <ArrowRight className="h-3.5 w-3.5" aria-hidden="true" />
                    </button>
                  ) : null
                }
              >
                {focusedStanding && hasVerifiedStandings(focusedStanding) ? (
                  <div
                    data-testid="cricket-series-verified-standings"
                    className="mb-6 rounded-[22px] border border-[#38BDF8]/25 bg-[#080E18]/85 p-4 sm:p-5"
                  >
                    <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#38BDF8]">
                      Verified standings · {filters.series}
                    </p>
                    <StandingsTable standing={focusedStanding} />
                  </div>
                ) : null}

                {pendingKeys.competitions && filteredCompetitions.length === 0 ? (
                  sectionSkeleton(3)
                ) : filteredCompetitions.length > 0 ? (
                  <div className="grid grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3">
                    {filteredCompetitions.slice(0, seriesVisible).map((competition) => (
                      <CompetitionCard
                        key={competition.id}
                        competition={competition}
                        onSelectSeries={handleSelectSeries}
                      />
                    ))}
                  </div>
                ) : (
                  <EmptyState message="No cricket series match these filters." />
                )}
              </EditorialSection>
            ) : null}
          </div>
        )}

        {hasActiveCricketFilters(filters) ? (
          <div className="mt-8 flex flex-wrap items-center justify-between gap-2 border-t border-white/[0.06] pt-4 text-xs text-[#A5B2C8]">
            <span>
              Filtered view active
              {serverPagination
                ? ` · ${serverPagination.totalItems} matching database matches (IST)`
                : ""}
            </span>
            <button
              type="button"
              onClick={clearFilters}
              className="font-medium text-[#BAE6FD] hover:text-[#E0F2FE] focus:outline-none focus-visible:ring-2 focus-visible:ring-[#38BDF8]/60"
            >
              Clear filters
            </button>
          </div>
        ) : null}

        <div className="mt-6 flex flex-wrap items-center gap-2 border-t border-white/[0.06] pt-4 text-xs text-[#7C8CA8]">
          <CalendarDays className="h-3.5 w-3.5" aria-hidden="true" />
          <span>
            {formatMatchDateTimeOrNull(combinedStatus.fetchedAt)
              ? `Last synchronized ${formatMatchDateTimeOrNull(combinedStatus.fetchedAt)}`
              : "Awaiting the first cricket synchronization."}
          </span>
          <CricketFreshnessBadge
            domain={
              primarySection === "live"
                ? "live"
                : primarySection === "series"
                  ? "series"
                  : primarySection === "results"
                    ? "results"
                    : "schedule"
            }
            status={combinedStatus}
            hasData={hasDataRef.current}
            isActiveMatch={primarySection === "live" && liveMatches.length > 0}
            failure={activeFailures[0]?.[1] ?? null}
            variant="inline"
            testId="cricket-centre-freshness"
          />
          <span
            data-testid="cricket-data-state-label"
            className="rounded-full border border-white/10 px-2 py-0.5 text-[10px] text-[#A5B2C8]"
          >
            {dataStatePresentation.label}
          </span>
        </div>
      </main>

    </div>
  );
}

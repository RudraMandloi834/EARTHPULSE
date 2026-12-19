"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import Link from "next/link";
import {
  AlertTriangle,
  ArrowLeft,
  CalendarDays,
  ShieldCheck,
  Trophy,
  User,
} from "lucide-react";
import { cn } from "@/lib/utils";
import { CRICKET_CENTRE_PATH } from "@/features/sports/cricketConstants";
import { fetchCricketPlayer } from "@/features/sports/cricketApi";
import type { CricketApiFailure } from "@/features/sports/cricketApi";
import type {
  CricketDataStatus,
  CricketPlayer,
  PlayerFormatSummary,
  PlayerMatchPerformance,
  PlayerStat,
} from "@/features/sports/cricketTypes";
import {
  getFormatCareerAggregate,
  getFieldingAggregate,
  getFormatYearRows,
  getRunsBySeason,
  hasFieldingData,
} from "@/features/sports/cricketPlayerStats";
import {
  describeCricketFailure,
  formatBattingStyle,
  formatBowlingStyle,
  formatMatchDate,
  getPlayerCoverageItems,
  getPlayerCoverageNote,
  getPlayerCoverageScopeLabel,
  getPlayerFormatKey,
  getPlayerFormatLabel,
  getProviderLabel,
} from "@/features/sports/cricketUtils";
import { SportsHeader } from "./SportsHeader";
import { CricketImageBackground } from "./CricketImageBackground";
import { CricketFreshnessBadge } from "./CricketFreshnessBadge";
import { Skeleton } from "./Skeleton";

export interface PlayerProfileProps {
  playerId: string;
  matchId?: string;
  displayName?: string;
}

/** International formats first, then anything else the provider publishes. */
const FORMAT_ORDER = ["tests", "odis", "t20is", "test", "odi", "t20i"];

function asRecord(value: unknown): Record<string, unknown> | null {
  return typeof value === "object" && value !== null && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : null;
}

function pickString(record: Record<string, unknown> | null, keys: string[]): string | null {
  if (!record) return null;
  for (const key of keys) {
    const val = record[key];
    if (typeof val === "string" && val.trim().length > 0) {
      return val.trim();
    }
  }
  return null;
}

function pickStringList(value: unknown): string[] {
  if (!Array.isArray(value)) return [];
  return value
    .filter((item): item is string => typeof item === "string" && item.trim().length > 0)
    .map((item) => item.trim());
}

function pickTeamName(player: CricketPlayer | null, profile: Record<string, unknown> | null): string | null {
  if (player?.team && player.team.trim().length > 0) return player.team.trim();
  const teamField = profile?.team;
  if (typeof teamField === "string" && teamField.trim().length > 0) return teamField.trim();
  const teamObj = asRecord(teamField);
  return pickString(teamObj, ["name", "fullName", "shortName", "abbreviation"]);
}

/** Country / national side from the provider team list, when published. */
function pickCountry(profile: Record<string, unknown> | null): string | null {
  if (!profile) return null;
  const direct = pickString(profile, ["country", "nationality"]);
  if (direct) return direct;
  const teams = Array.isArray(profile.currentTeams) ? profile.currentTeams : [];
  for (const entry of teams) {
    const record = asRecord(entry);
    const name = pickString(record, ["country", "name", "fullName"]);
    if (name) return name;
  }
  return null;
}

/** Date of birth as published by the provider (epoch milliseconds or ISO). */
function pickDateOfBirth(profile: Record<string, unknown> | null): string | null {
  if (!profile) return null;
  const iso = pickString(profile, ["dateOfBirthIso"]);
  if (iso) return iso;
  const raw = profile.dateOfBirth;
  if (typeof raw === "number" && Number.isFinite(raw)) {
    return new Date(raw).toISOString();
  }
  if (typeof raw === "string" && raw.trim().length > 0) {
    return raw.trim();
  }
  return null;
}

function pickRole(profile: Record<string, unknown> | null): string | null {
  return pickString(profile, ["role", "playingRole", "position"]);
}

function pickBattingStyle(profile: Record<string, unknown> | null): string | null {
  const long = pickStringList(profile?.longBattingStyles)
    .map(formatBattingStyle)
    .filter((style): style is string => Boolean(style));
  if (long.length > 0) return long.join(" · ");
  const short = pickStringList(profile?.battingStyles)
    .map(formatBattingStyle)
    .filter((style): style is string => Boolean(style));
  if (short.length > 0) return short.join(" · ");
  return pickString(profile, ["batting_style", "battingStyle", "batStyle"]);
}

function pickBowlingStyle(profile: Record<string, unknown> | null): string | null {
  const long = pickStringList(profile?.longBowlingStyles)
    .map(formatBowlingStyle)
    .filter((style): style is string => Boolean(style));
  if (long.length > 0) return long.join(" · ");
  const short = pickStringList(profile?.bowlingStyles)
    .map(formatBowlingStyle)
    .filter((style): style is string => Boolean(style));
  if (short.length > 0) return short.join(" · ");
  return pickString(profile, ["bowling_style", "bowlingStyle", "bowlStyle"]);
}

function formatStatValue(val: unknown): string {
  if (val === null || val === undefined) return "—";
  if (typeof val === "number") return Number.isFinite(val) ? String(val) : "—";
  if (typeof val === "string" && val.trim().length > 0) return val.trim();
  return "—";
}

function StatRow({ label, value }: { label: string; value: unknown }) {
  return (
    <div className="flex items-center justify-between gap-3 border-t border-[#1B2638] py-2 first:border-t-0 first:pt-0">
      <dt className="text-xs text-[#7C8CA8]">{label}</dt>
      <dd className="text-sm font-medium tabular-nums text-[#F4F7FF]">{formatStatValue(value)}</dd>
    </div>
  );
}

/** Neutral avatar — the providers publish no player photographs. */
function PlayerMonogram({ name }: { name: string }) {
  const parts = name
    .trim()
    .split(/\s+/)
    .filter(Boolean);
  const firstInitial = parts[0]?.[0] ?? "";
  const lastInitial = parts.length >= 2 ? (parts[parts.length - 1]?.[0] ?? "") : "";
  const initials =
    parts.length >= 2 ? `${firstInitial}${lastInitial}` : (parts[0]?.slice(0, 2) ?? "?");
  return (
    <span
      aria-hidden="true"
      data-testid="player-monogram"
      className="inline-flex h-16 w-16 shrink-0 items-center justify-center rounded-2xl border border-white/[0.09] bg-[#0D1422] text-lg font-semibold uppercase tracking-wide text-[#7DD3FC]"
    >
      {initials}
    </span>
  );
}

function PlayerBreadcrumb({ matchId }: { matchId?: string }) {
  return (
    <nav aria-label="Player navigation" className="flex flex-wrap items-center gap-3 text-sm font-medium">
      <Link
        href={CRICKET_CENTRE_PATH}
        data-testid="player-back-cricket"
        className="inline-flex min-h-[44px] items-center gap-1.5 rounded-lg px-2 text-[#38BDF8] transition-colors hover:text-[#7DD3FC]"
      >
        <ArrowLeft className="h-4 w-4" aria-hidden="true" />
        Cricket Centre
      </Link>
      {matchId ? (
        <>
          <span className="text-[#26344A]" aria-hidden="true">
            /
          </span>
          <Link
            href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(matchId)}`}
            data-testid="player-back-match"
            className="inline-flex min-h-[44px] items-center gap-1.5 rounded-lg px-2 text-[#A5B2C8] transition-colors hover:text-[#F4F7FF]"
          >
            Back to match
          </Link>
        </>
      ) : null}
    </nav>
  );
}

function sortFormats(formats: PlayerFormatSummary[]): PlayerFormatSummary[] {
  return [...formats].sort((left, right) => {
    const leftKey = getPlayerFormatKey(left?.format);
    const rightKey = getPlayerFormatKey(right?.format);
    const leftIndex = FORMAT_ORDER.indexOf(leftKey);
    const rightIndex = FORMAT_ORDER.indexOf(rightKey);
    if (leftIndex !== -1 && rightIndex !== -1) return leftIndex - rightIndex;
    if (leftIndex !== -1) return -1;
    if (rightIndex !== -1) return 1;
    return leftKey.localeCompare(rightKey);
  });
}

function YearByYearTable({
  title,
  rows,
}: {
  title: string;
  rows: Array<{ year: number | null; label: string; statistics: PlayerStat[] }>;
}) {
  if (rows.length === 0) return null;
  const columns = rows[0]?.statistics ?? [];
  return (
    <div data-testid="player-year-by-year-table" className="rounded-xl border border-[#1B2638] bg-[#080D18]/70 p-3">
      <h3 className="text-[10px] font-semibold uppercase tracking-[0.18em] text-[#7C8CA8]">{title}</h3>
      <div className="mt-2 overflow-x-auto">
        <table className="w-full min-w-[320px] border-collapse text-left text-xs">
          <thead>
            <tr className="text-[10px] uppercase tracking-wide text-[#5F708C]">
              <th scope="col" className="py-1 pr-3 font-semibold">
                Season
              </th>
              {columns.map((stat, index) => (
                <th
                  key={`${stat.displayName}-${index}`}
                  scope="col"
                  className="whitespace-nowrap py-1 pr-3 text-right font-semibold"
                >
                  {stat.displayName}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {rows.map((row, rowIndex) => (
              <tr key={`${row.label}-${rowIndex}`} className="border-t border-white/[0.05]">
                <th scope="row" className="whitespace-nowrap py-1.5 pr-3 font-medium text-[#F4F7FF]">
                  {row.label}
                </th>
                {row.statistics.map((stat, statIndex) => (
                  <td
                    key={`${stat.displayName}-${statIndex}`}
                    className="whitespace-nowrap py-1.5 pr-3 text-right tabular-nums text-[#C8D2E2]"
                  >
                    {formatStatValue(stat.value)}
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </div>
  );
}

/** Runs per supplied season — drawn only when the provider supplied runs. */
function RunsBySeasonChart({ format }: { format: PlayerFormatSummary | null }) {
  const entries = getRunsBySeason(format);
  if (entries.length === 0) return null;
  const max = Math.max(...entries.map((entry) => entry.runs), 1);
  return (
    <div data-testid="player-runs-chart" className="rounded-xl border border-[#1B2638] bg-[#080D18]/70 p-3">
      <h3 className="text-[10px] font-semibold uppercase tracking-[0.18em] text-[#7C8CA8]">
        Runs per supplied season
      </h3>
      <ul className="mt-3 space-y-1.5">
        {entries.map((entry, index) => (
          <li key={`${entry.year ?? "season"}-${index}`} className="flex items-center gap-2">
            <span className="w-12 shrink-0 text-[11px] tabular-nums text-[#7C8CA8]">
              {entry.year ?? "—"}
            </span>
            <span className="h-2 flex-1 overflow-hidden rounded-full bg-[#131C2C]">
              <span
                className="block h-full rounded-full bg-[#38BDF8]/70"
                style={{ width: `${Math.max(2, Math.round((entry.runs / max) * 100))}%` }}
              />
            </span>
            <span className="w-12 shrink-0 text-right text-[11px] tabular-nums text-[#C8D2E2]">
              {entry.runs}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}

function MatchPerformanceSection({
  performance,
}: {
  performance: PlayerMatchPerformance | null | undefined;
}) {
  if (!performance) return null;
  const { batting, bowling } = performance;
  return (
    <section
      data-testid="player-match-performance"
      className="rounded-2xl border border-[#26344A] bg-[#0D1422]/80 p-5"
    >
      <h2 className="flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-[0.2em] text-[#38BDF8]">
        <ShieldCheck className="h-3.5 w-3.5" aria-hidden="true" />
        Match performance
      </h2>
      <p className="mt-1 text-xs text-[#7C8CA8]">
        Figures published for this match only. Missing values stay blank.
      </p>
      <div className="mt-4 grid grid-cols-1 gap-4 md:grid-cols-2">
        <div className="rounded-xl border border-[#1B2638] bg-[#080D18]/70 p-3">
          <h3 className="text-[10px] font-semibold uppercase tracking-[0.18em] text-[#7C8CA8]">Batting</h3>
          {batting ? (
            <dl className="mt-2">
              <StatRow label="Runs" value={batting.runs} />
              <StatRow label="Balls" value={batting.balls} />
              <StatRow label="4s" value={batting.fours} />
              <StatRow label="6s" value={batting.sixes} />
              <StatRow label="Strike rate" value={batting.strikeRate} />
              <StatRow label="Dismissal" value={batting.dismissal} />
            </dl>
          ) : (
            <p className="mt-2 text-xs text-[#7C8CA8]">No batting card was published for this match.</p>
          )}
        </div>
        <div className="rounded-xl border border-[#1B2638] bg-[#080D18]/70 p-3">
          <h3 className="text-[10px] font-semibold uppercase tracking-[0.18em] text-[#7C8CA8]">Bowling</h3>
          {bowling ? (
            <dl className="mt-2">
              <StatRow label="Overs" value={bowling.overs} />
              <StatRow label="Maidens" value={bowling.maidens} />
              <StatRow label="Wickets" value={bowling.wickets} />
              <StatRow label="Runs conceded" value={bowling.concededRuns} />
              <StatRow label="Economy" value={bowling.economy} />
            </dl>
          ) : (
            <p className="mt-2 text-xs text-[#7C8CA8]">No bowling card was published for this match.</p>
          )}
        </div>
      </div>
      <p className="mt-3 text-[11px] text-[#5F708C]">
        The provider publishes team fielding totals only, so no per-player fielding card is shown.
      </p>
    </section>
  );
}

export function PlayerProfile({ playerId, matchId, displayName }: PlayerProfileProps) {
  const [player, setPlayer] = useState<CricketPlayer | null>(null);
  const [dataStatus, setDataStatus] = useState<CricketDataStatus | null>(null);
  const [failure, setFailure] = useState<CricketApiFailure | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [attempt, setAttempt] = useState(0);
  const [activeFormatKey, setActiveFormatKey] = useState<string | null>(null);

  const retryScheduledRef = useRef(false);

  useEffect(() => {
    retryScheduledRef.current = false;
  }, [playerId]);

  useEffect(() => {
    const controller = new AbortController();
    let disposed = false;
    let recoveryTimer: number | null = null;
    setIsLoading(true);
    setFailure(null);

    void fetchCricketPlayer(playerId, undefined, controller.signal, {
      matchId: matchId ?? null,
      force: attempt > 0,
    }).then((result) => {
      if (disposed) return;

      if (result.ok) {
        const envelope = result.response;
        setPlayer(envelope.data ?? null);
        setDataStatus(envelope.dataStatus);
        setFailure(null);
        if (
          !envelope.data &&
          envelope.dataStatus?.availability === "PENDING" &&
          !retryScheduledRef.current
        ) {
          retryScheduledRef.current = true;
          recoveryTimer = window.setTimeout(() => {
            if (!disposed) setAttempt((n) => n + 1);
          }, 2_500);
        }
      } else if (result.code !== "ABORTED") {
        setFailure(result);
      }

      setIsLoading(false);
    });

    return () => {
      disposed = true;
      controller.abort();
      if (recoveryTimer !== null) {
        window.clearTimeout(recoveryTimer);
      }
    };
  }, [playerId, matchId, attempt]);

  const formats = useMemo(
    () => sortFormats(Array.isArray(player?.formats) ? (player?.formats ?? []) : []),
    [player?.formats]
  );

  useEffect(() => {
    if (formats.length === 0) {
      setActiveFormatKey(null);
      return;
    }
    setActiveFormatKey((current) => {
      if (current && formats.some((format) => getPlayerFormatKey(format.format) === current)) {
        return current;
      }
      return getPlayerFormatKey(formats[0]?.format ?? null);
    });
  }, [formats]);

  if (isLoading && !player) {
    return (
      <div className="min-h-screen bg-[#050711] text-[#F4F7FF]">
        <SportsHeader />
        <main
          data-testid="player-profile-loading"
          className="mx-auto w-full max-w-[1800px] px-4 pb-12 pt-4 sm:px-6 xl:px-8"
        >
          <PlayerBreadcrumb matchId={matchId} />
          <div className="mt-4 space-y-4">
            <Skeleton className="h-32 w-full" />
            <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
              <Skeleton className="h-48 w-full" />
              <Skeleton className="h-48 w-full" />
            </div>
          </div>
        </main>
      </div>
    );
  }

  const resolvedTitle =
    player?.name?.trim() || (displayName && displayName.trim()) || "Player profile";
  const availability = dataStatus?.availability ?? (player ? "AVAILABLE" : "UNAVAILABLE");
  const isPending = !player && availability === "PENDING";
  const hasProfileError = !player && !isPending && failure !== null;

  if (!player) {
    return (
      <div className="min-h-screen bg-[#050711] text-[#F4F7FF]">
        <SportsHeader />
        <main className="ep-safe-bottom mx-auto w-full max-w-[1800px] px-4 pb-12 pt-4 sm:px-6 xl:px-8">
          <PlayerBreadcrumb matchId={matchId} />

          <section
            data-testid={isPending ? "player-profile-pending" : "player-profile-unavailable"}
            className="mt-4 rounded-2xl border border-[#26344A] bg-[#0D1422]/85 p-6 sm:p-8"
          >
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div>
                <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#38BDF8]">
                  Player intelligence
                </p>
                <h1 className="mt-1 text-2xl font-semibold text-[#F4F7FF] sm:text-3xl">
                  {resolvedTitle}
                </h1>
              </div>
              <div className="flex flex-wrap items-center gap-2">
                <div data-testid="player-profile-freshness">
                  <CricketFreshnessBadge
                    domain="player"
                    status={dataStatus}
                    hasData={false}
                    failure={failure}
                    variant="pill"
                  />
                </div>
                <span
                  className={cn(
                    "rounded-full border px-2.5 py-1 text-[10px] font-semibold uppercase tracking-wide",
                    isPending
                      ? "border-[#38BDF8]/40 bg-[#38BDF8]/10 text-[#7DD3FC]"
                      : hasProfileError
                        ? "border-[#F87171]/40 bg-[#F87171]/10 text-[#FCA5A5]"
                        : "border-[#FBBF24]/40 bg-[#FBBF24]/10 text-[#FCD34D]"
                  )}
                >
                  {isPending ? "Updating" : hasProfileError ? "Error" : "Unavailable"}
                </span>
              </div>
            </div>

            <div className="mt-4 flex items-start gap-2.5 rounded-xl border border-[#1B2638] bg-[#080D18]/80 p-4 text-sm text-[#A5B2C8]">
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0 text-[#FBBF24]" aria-hidden="true" />
              <div>
                <p className="font-medium text-[#F4F7FF]">
                  {isPending
                    ? "Updating player profile in the background"
                    : hasProfileError
                      ? "Unable to load player profile right now"
                      : "Detailed player profile unavailable from connected source"}
                </p>
                <p className="mt-1 text-xs text-[#7C8CA8]">
                  {failure
                    ? describeCricketFailure(failure.code, failure.message)
                    : isPending
                    ? "Verified career batting and bowling figures are being fetched and will appear once stored."
                    : "Career statistics have not been supplied for this player yet. No career totals are fabricated."}
                </p>
              </div>
            </div>

            <div className="mt-5 flex flex-wrap gap-2">
              <button
                type="button"
                onClick={() => setAttempt((value) => value + 1)}
                data-testid="player-profile-retry-btn"
                className="min-h-[44px] rounded-lg border border-[#38BDF8]/40 px-4 py-2 text-sm font-medium text-[#38BDF8] transition-colors hover:bg-[#38BDF8]/10"
              >
                Refresh profile
              </button>
              {matchId ? (
                <Link
                  href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(matchId)}`}
                  className="inline-flex min-h-[44px] items-center rounded-lg border border-[#26344A] px-4 py-2 text-sm font-medium text-[#A5B2C8] hover:text-[#F4F7FF]"
                >
                  Back to match
                </Link>
              ) : null}
              <Link
                href={CRICKET_CENTRE_PATH}
                className="inline-flex min-h-[44px] items-center rounded-lg border border-[#26344A] px-4 py-2 text-sm font-medium text-[#A5B2C8] hover:text-[#F4F7FF]"
              >
                Cricket Centre
              </Link>
            </div>
          </section>
        </main>
      </div>
    );
  }

  const profile = asRecord(player.profile);
  const career = asRecord(profile?.career);
  const legacyBatting = asRecord(profile?.batting);
  const legacyBowling = asRecord(profile?.bowling);

  const teamName = pickTeamName(player, profile);
  const country = pickCountry(profile);
  const dateOfBirth = pickDateOfBirth(profile);
  const role = pickRole(profile);
  const battingStyle = pickBattingStyle(profile);
  const bowlingStyle = pickBowlingStyle(profile);
  const formatsRaw = Array.isArray(career?.formats)
    ? career.formats.filter((item): item is string => typeof item === "string" && item.trim().length > 0)
    : [];
  const firstMatch = pickString(career, ["first_match", "firstMatch"]);
  const lastMatch = pickString(career, ["last_match", "lastMatch"]);
  const summaryGroups = Array.isArray(player.summary) ? player.summary : [];

  const activeFormat =
    formats.find((format) => getPlayerFormatKey(format.format) === activeFormatKey) ?? formats[0] ?? null;
  const aggregate = getFormatCareerAggregate(activeFormat);
  const battingYears = getFormatYearRows(activeFormat, "batting");
  const bowlingYears = getFormatYearRows(activeFormat, "bowling");
  const fieldingYears = getFormatYearRows(activeFormat, "fielding");
  const fielding = getFieldingAggregate(activeFormat);
  const fieldingSupplied = hasFieldingData(activeFormat);

  return (
    <div className="min-h-screen bg-[#050711] text-[#F4F7FF]">
      <SportsHeader />
      <main
        data-testid="player-profile-main"
        className="ep-safe-bottom mx-auto w-full max-w-[1800px] space-y-6 px-4 pb-12 pt-4 sm:px-6 sm:pt-5 xl:px-8"
      >
        <div className="flex flex-wrap items-center justify-between gap-2">
          <PlayerBreadcrumb matchId={matchId} />
          <div data-testid="player-profile-freshness">
            <CricketFreshnessBadge
              domain="player"
              status={dataStatus}
              hasData
              failure={failure}
              variant="pill"
            />
          </div>
        </div>

        <section
          data-testid="player-profile-header"
          className="relative overflow-hidden rounded-2xl border border-[#26344A] bg-[linear-gradient(155deg,#0D1422_0%,#0B111D_58%,#080D18_100%)] p-5 sm:p-6"
        >
          <CricketImageBackground seed={`player:${player.id}`} className="opacity-20" />
          <span
            aria-hidden="true"
            className="pointer-events-none absolute inset-0 bg-[linear-gradient(180deg,rgba(5,7,17,0.8)_0%,rgba(8,13,24,0.96)_100%)]"
          />
          <div className="relative flex flex-wrap items-start justify-between gap-4">
            <div className="flex min-w-0 items-start gap-4">
              <PlayerMonogram name={player.name} />
              <div className="min-w-0">
                <p className="flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-[0.22em] text-[#38BDF8]">
                  <User className="h-3.5 w-3.5" aria-hidden="true" />
                  Player intelligence
                </p>
                <h1 className="mt-1.5 text-2xl font-semibold tracking-tight text-[#F4F7FF] sm:text-3xl">
                  {player.name}
                </h1>
                <p className="mt-1 text-sm text-[#A5B2C8]">{teamName ?? "Team not supplied"}</p>
              </div>
            </div>
            {formats.length > 0 ? (
              <div className="flex flex-wrap gap-1.5">
                {formats.map((format) => (
                  <span
                    key={getPlayerFormatKey(format.format)}
                    className="rounded-md border border-[#26344A] bg-[#050711]/60 px-2.5 py-1 text-[11px] font-semibold uppercase tracking-wide text-[#7DD3FC]"
                  >
                    {getPlayerFormatLabel(format.format)}
                  </span>
                ))}
              </div>
            ) : formatsRaw.length > 0 ? (
              <div className="flex flex-wrap gap-1.5">
                {formatsRaw.map((fmt) => (
                  <span
                    key={fmt}
                    className="rounded-md border border-[#26344A] bg-[#050711]/60 px-2.5 py-1 text-[11px] font-semibold uppercase tracking-wide text-[#7DD3FC]"
                  >
                    {fmt}
                  </span>
                ))}
              </div>
            ) : null}
          </div>

          <dl
            data-testid="player-profile-facts"
            className="relative mt-5 grid grid-cols-1 gap-x-6 gap-y-3 border-t border-[#26344A]/70 pt-4 text-sm sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-5"
          >
            <div>
              <dt className="text-[10px] uppercase tracking-wide text-[#7C8CA8]">Team</dt>
              <dd className="text-[#F4F7FF]">{teamName ?? "Not supplied"}</dd>
            </div>
            <div>
              <dt className="text-[10px] uppercase tracking-wide text-[#7C8CA8]">Country</dt>
              <dd className="text-[#F4F7FF]">{country ?? "Not supplied"}</dd>
            </div>
            <div>
              <dt className="text-[10px] uppercase tracking-wide text-[#7C8CA8]">Date of birth</dt>
              <dd className="text-[#F4F7FF]">
                {dateOfBirth ? formatMatchDate(dateOfBirth) : "Not supplied"}
              </dd>
            </div>
            <div>
              <dt className="text-[10px] uppercase tracking-wide text-[#7C8CA8]">Role</dt>
              <dd className="text-[#F4F7FF]">{role ?? "Not supplied"}</dd>
            </div>
            <div>
              <dt className="text-[10px] uppercase tracking-wide text-[#7C8CA8]">Batting style</dt>
              <dd className="text-[#F4F7FF]">{battingStyle ?? "Not supplied"}</dd>
            </div>
            <div>
              <dt className="text-[10px] uppercase tracking-wide text-[#7C8CA8]">Bowling style</dt>
              <dd className="text-[#F4F7FF]">{bowlingStyle ?? "Not supplied"}</dd>
            </div>
          </dl>

          {firstMatch || lastMatch ? (
            <p className="relative mt-3 flex flex-wrap items-center gap-2 text-xs text-[#7C8CA8]">
              <CalendarDays className="h-3.5 w-3.5" aria-hidden="true" />
              <span>
                First recorded match: {firstMatch ? formatMatchDate(firstMatch) : "Not supplied"} · Last recorded:{" "}
                {lastMatch ? formatMatchDate(lastMatch) : "Not supplied"}
              </span>
            </p>
          ) : null}
        </section>

        <section
          data-testid="player-coverage-provenance"
          className="rounded-2xl border border-[#26344A] bg-[#0D1422]/80 p-5"
        >
          <div className="flex flex-wrap items-start justify-between gap-3">
            <div>
              <h2 className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#38BDF8]">
                Statistics coverage & provenance
              </h2>
              <p className="mt-1 text-sm font-medium text-[#F4F7FF]">
                {getPlayerCoverageScopeLabel(player.coverage)}
              </p>
            </div>
            <span
              data-testid="player-coverage-provider"
              className="rounded-full border border-[#26344A] bg-[#050711]/60 px-2.5 py-1 text-[10px] font-semibold uppercase tracking-wide text-[#A5B2C8]"
            >
              Source: {player.provider ? getProviderLabel(player.provider) : "Not supplied"}
            </span>
          </div>
          <p className="mt-3 text-xs leading-relaxed text-[#A5B2C8]">
            {getPlayerCoverageNote(player.coverage)}
          </p>
          {player.coverage ? (
            <ul className="mt-4 grid grid-cols-1 gap-2 text-xs sm:grid-cols-2 lg:grid-cols-4">
              {getPlayerCoverageItems(player.coverage).map((item) => (
                <li
                  key={item.key}
                  className="flex items-center justify-between gap-2 rounded-xl border border-[#1B2638] bg-[#080D18]/70 px-3 py-2"
                >
                  <span className="text-[#A5B2C8]">{item.label}</span>
                  <span
                    className={cn(
                      "font-semibold uppercase tracking-wide",
                      item.available ? "text-[#6EE7B7]" : "text-[#7C8CA8]"
                    )}
                  >
                    {item.available ? "Supplied" : "Not supplied"}
                  </span>
                </li>
              ))}
            </ul>
          ) : null}
          {player.coverage?.updatedAt ? (
            <p className="mt-3 text-[11px] text-[#7C8CA8]">
              Coverage last updated: {formatMatchDate(player.coverage.updatedAt)}
            </p>
          ) : null}
          {player.coverage?.earthpulseMatchHistoryOnly ? (
            <p className="mt-2 text-[11px] text-[#FCD34D]">
              Figures reflect only Earthpulse-recorded match history, not a complete provider career
              aggregate.
            </p>
          ) : null}
        </section>

        {formats.length > 0 ? (
          <section data-testid="player-format-section" className="space-y-4">
            <div
              data-testid="player-format-selector"
              role="tablist"
              aria-label="Cricket format"
              className="flex flex-wrap gap-2"
            >
              {formats.map((format) => {
                const key = getPlayerFormatKey(format.format);
                const selected = key === getPlayerFormatKey(activeFormat?.format ?? null);
                return (
                  <button
                    key={key}
                    type="button"
                    role="tab"
                    aria-selected={selected}
                    data-testid={`player-format-tab-${key}`}
                    onClick={() => setActiveFormatKey(key)}
                    className={cn(
                      "min-h-[40px] rounded-lg border px-3.5 py-1.5 text-sm font-medium transition-colors",
                      selected
                        ? "border-[#38BDF8]/60 bg-[#38BDF8]/15 text-[#7DD3FC]"
                        : "border-[#26344A] bg-[#0D1422]/70 text-[#A5B2C8] hover:text-[#F4F7FF]"
                    )}
                  >
                    {getPlayerFormatLabel(format.format)}
                  </button>
                );
              })}
            </div>

            <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
              <section
                data-testid="player-career-batting"
                className="rounded-2xl border border-[#26344A] bg-[#0D1422]/80 p-5"
              >
                <h2 className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#38BDF8]">
                  {activeFormat ? `${getPlayerFormatLabel(activeFormat.format)} career batting` : "Career batting"}
                </h2>
                {aggregate.runs !== null || aggregate.innings !== null ? (
                  <>
                    <dl className="mt-3">
                      <StatRow label="Seasons supplied" value={aggregate.seasons || null} />
                      <StatRow label="Matches" value={aggregate.matches} />
                      <StatRow label="Innings" value={aggregate.innings} />
                      <StatRow label="Runs" value={aggregate.runs} />
                      <StatRow label="Balls faced" value={aggregate.ballsFaced} />
                      <StatRow label="High score" value={aggregate.highScore} />
                      <StatRow label="Average" value={aggregate.battingAverage} />
                      <StatRow label="Strike rate" value={aggregate.strikeRate} />
                      <StatRow label="50s / 100s" value={
                        aggregate.fifties !== null || aggregate.hundreds !== null
                          ? `${formatStatValue(aggregate.fifties)} / ${formatStatValue(aggregate.hundreds)}`
                          : null
                      } />
                      <StatRow label="4s / 6s" value={
                        aggregate.fours !== null || aggregate.sixes !== null
                          ? `${formatStatValue(aggregate.fours)} / ${formatStatValue(aggregate.sixes)}`
                          : null
                      } />
                      <StatRow label="Ducks / Not outs" value={
                        aggregate.ducks !== null || aggregate.notOuts !== null
                          ? `${formatStatValue(aggregate.ducks)} / ${formatStatValue(aggregate.notOuts)}`
                          : null
                      } />
                    </dl>
                    {aggregate.derived ? (
                      <p className="mt-2 text-[11px] text-[#5F708C]">
                        Average and strike rate are derived from the supplied runs, innings, not-outs and
                        balls faced.
                      </p>
                    ) : null}
                  </>
                ) : (
                  <p className="mt-3 text-xs text-[#7C8CA8]">
                    Career batting figures were not supplied for this player.
                  </p>
                )}
              </section>

              <section
                data-testid="player-career-bowling"
                className="rounded-2xl border border-[#26344A] bg-[#0D1422]/80 p-5"
              >
                <h2 className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#38BDF8]">
                  {activeFormat ? `${getPlayerFormatLabel(activeFormat.format)} career bowling` : "Career bowling"}
                </h2>
                {aggregate.wickets !== null || aggregate.overs !== null ? (
                  <>
                    <dl className="mt-3">
                      <StatRow label="Seasons supplied" value={aggregate.bowlingSeasons || null} />
                      <StatRow label="Overs" value={aggregate.overs} />
                      <StatRow label="Maidens" value={aggregate.maidens} />
                      <StatRow label="Runs conceded" value={aggregate.runsConceded} />
                      <StatRow label="Wickets" value={aggregate.wickets} />
                      <StatRow label="Average" value={aggregate.bowlingAverage} />
                      <StatRow label="Economy" value={aggregate.economy} />
                      <StatRow label="Best bowling" value={aggregate.bestBowling} />
                    </dl>
                    {aggregate.derived ? (
                      <p className="mt-2 text-[11px] text-[#5F708C]">
                        Average and economy are derived from the supplied runs conceded, wickets and overs.
                      </p>
                    ) : null}
                  </>
                ) : (
                  <p className="mt-3 text-xs text-[#7C8CA8]">
                    Career bowling figures were not supplied for this player.
                  </p>
                )}
              </section>
            </div>

            {fieldingSupplied ? (
              <section
                data-testid="player-career-fielding"
                className="rounded-2xl border border-[#26344A] bg-[#0D1422]/80 p-5"
              >
                <h2 className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#38BDF8]">
                  {activeFormat ? `${getPlayerFormatLabel(activeFormat.format)} fielding` : "Fielding"}
                </h2>
                <dl className="mt-3 grid grid-cols-1 gap-x-6 sm:grid-cols-3">
                  <StatRow label="Dismissals" value={fielding.dismissals} />
                  <StatRow label="Catches" value={fielding.catches} />
                  <StatRow label="Stumpings" value={fielding.stumpings} />
                </dl>
              </section>
            ) : null}

            <section data-testid="player-year-by-year" className="space-y-3">
              <h2 className="flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-[0.2em] text-[#7C8CA8]">
                <Trophy className="h-3.5 w-3.5 text-[#38BDF8]" aria-hidden="true" />
                Year-by-year record
              </h2>
              {battingYears.length === 0 && bowlingYears.length === 0 && fieldingYears.length === 0 ? (
                <p className="text-xs text-[#7C8CA8]">
                  Season-by-season figures were not supplied for this format.
                </p>
              ) : (
                <div className="grid grid-cols-1 gap-3 xl:grid-cols-2">
                  <YearByYearTable title="Batting by season" rows={battingYears} />
                  <YearByYearTable title="Bowling by season" rows={bowlingYears} />
                  <YearByYearTable title="Fielding by season" rows={fieldingYears} />
                  <RunsBySeasonChart format={activeFormat} />
                </div>
              )}
            </section>
          </section>
        ) : (
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <section
              data-testid="player-career-batting"
              className="rounded-2xl border border-[#26344A] bg-[#0D1422]/80 p-5"
            >
              <h2 className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#38BDF8]">
                Career batting
              </h2>
              {legacyBatting ? (
                <dl className="mt-3">
                  <StatRow label="Matches" value={career?.matches} />
                  <StatRow label="Innings" value={legacyBatting.innings} />
                  <StatRow label="Runs" value={legacyBatting.runs} />
                  <StatRow label="Average" value={legacyBatting.average} />
                  <StatRow label="Strike rate" value={legacyBatting.strike_rate ?? legacyBatting.strikeRate} />
                  <StatRow label="50s / 100s" value={
                    typeof legacyBatting.fifties === "number" || typeof legacyBatting.hundreds === "number"
                      ? `${formatStatValue(legacyBatting.fifties)} / ${formatStatValue(legacyBatting.hundreds)}`
                      : null
                  } />
                  <StatRow label="4s / 6s" value={
                    typeof legacyBatting.fours === "number" || typeof legacyBatting.sixes === "number"
                      ? `${formatStatValue(legacyBatting.fours)} / ${formatStatValue(legacyBatting.sixes)}`
                      : null
                  }/>
                  <StatRow label="Ducks" value={legacyBatting.ducks} />
                </dl>
              ) : (
                <p className="mt-3 text-xs text-[#7C8CA8]">
                  Career batting figures were not supplied for this player.
                </p>
              )}
            </section>

            <section
              data-testid="player-career-bowling"
              className="rounded-2xl border border-[#26344A] bg-[#0D1422]/80 p-5"
            >
              <h2 className="text-[10px] font-semibold uppercase tracking-[0.2em] text-[#38BDF8]">
                Career bowling
              </h2>
              {legacyBowling ? (
                <dl className="mt-3">
                  <StatRow label="Innings" value={legacyBowling.innings} />
                  <StatRow label="Overs" value={legacyBowling.overs} />
                  <StatRow label="Balls bowled" value={legacyBowling.balls_bowled ?? legacyBowling.ballsBowled} />
                  <StatRow label="Maidens" value={legacyBowling.maidens} />
                  <StatRow label="Runs conceded" value={legacyBowling.runs_conceded ?? legacyBowling.runsConceded} />
                  <StatRow label="Wickets" value={legacyBowling.wickets} />
                  <StatRow label="Economy" value={legacyBowling.economy} />
                  <StatRow label="Average" value={legacyBowling.average} />
                </dl>
              ) : (
                <p className="mt-3 text-xs text-[#7C8CA8]">
                  Career bowling figures were not supplied for this player.
                </p>
              )}
            </section>
          </div>
        )}

        <MatchPerformanceSection performance={player.matchPerformance} />

        {summaryGroups.length > 0 ? (
          <section
            data-testid="player-summary-stats"
            className="rounded-2xl border border-[#26344A] bg-[#0D1422]/80 p-5"
          >
            <h2 className="flex items-center gap-1.5 text-[10px] font-semibold uppercase tracking-[0.2em] text-[#7C8CA8]">
              <Trophy className="h-3.5 w-3.5 text-[#38BDF8]" aria-hidden="true" />
              Summary statistics
            </h2>
            <div className="mt-3 grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {summaryGroups.map((group, idx) => {
                const stats: PlayerStat[] = Array.isArray(group.statistics) ? group.statistics : [];
                return (
                  <div key={`${group.year ?? "career"}-${idx}`} className="rounded-xl border border-[#1B2638] p-3">
                    <p className="text-xs font-semibold text-[#F4F7FF]">
                      {group.year ? `Season ${group.year}` : "Career totals"}
                    </p>
                    <dl className="mt-2">
                      {stats.map((stat, sIdx) => (
                        <StatRow
                          key={`${stat.displayName}-${sIdx}`}
                          label={stat.displayName}
                          value={stat.value}
                        />
                      ))}
                    </dl>
                  </div>
                );
              })}
            </div>
          </section>
        ) : null}
      </main>
    </div>
  );
}

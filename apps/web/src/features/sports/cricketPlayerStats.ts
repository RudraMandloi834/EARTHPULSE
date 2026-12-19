/**
 * Earthpulse Cricket — player career statistics helpers.
 *
 * These helpers only ever combine figures that the provider actually
 * supplied. A statistic is aggregated only when *every* relevant season row
 * carries that statistic; otherwise the aggregate stays `null` so a missing
 * value is never rendered as a zero. Derived values (average, strike rate,
 * economy) are computed from the supplied components and are labelled as
 * derived in the UI.
 *
 * Mirrors the backend contract in
 * `com.earthpulse.api.cricket.model.PlayerFormatSummary`.
 */

import type { PlayerFormatSummary, PlayerSummary } from "./cricketTypes";

/** Statistic names published by the provider, in provider wording. */
const BATTING_STAT_NAMES = {
  matches: "Matches",
  innings: "Innings",
  runs: "Runs",
  ballsFaced: "Balls Faced",
  fours: "Fours",
  sixes: "Sixes",
  fifties: "Fifties",
  hundreds: "Hundreds",
  ducks: "Ducks",
  notOuts: "Not Outs",
  highScore: "High Score",
  battingAverage: "Batting Average",
  strikeRate: "Strike Rate",
} as const;

const BOWLING_STAT_NAMES = {
  matches: "Matches",
  innings: "Innings",
  overs: "Overs",
  runsConceded: "Runs Conceded",
  maidens: "Maidens",
  wickets: "Wickets",
  bowlingAverage: "Bowling Average",
  economy: "Economy Rate",
} as const;

const FIELDING_STAT_NAMES = {
  matches: "Matches",
  dismissals: "Dismissals",
  catches: "Catches",
  stumpings: "Stumpings",
} as const;

/** A single aggregated career figure for one format. */
export interface PlayerCareerAggregate {
  /** Season rows counted for the batting aggregate. */
  seasons: number;
  /** Season rows counted for the bowling aggregate. */
  bowlingSeasons: number;
  matches: number | null;
  innings: number | null;
  runs: number | null;
  ballsFaced: number | null;
  fours: number | null;
  sixes: number | null;
  fifties: number | null;
  hundreds: number | null;
  ducks: number | null;
  notOuts: number | null;
  highScore: number | null;
  battingAverage: number | null;
  strikeRate: number | null;
  wickets: number | null;
  maidens: number | null;
  runsConceded: number | null;
  overs: number | null;
  bowlingAverage: number | null;
  economy: number | null;
  /** Best bowling spell of the supplied seasons, for example `5/3`. */
  bestBowling: string | null;
  /** True when a derived average/strike rate/economy was computed. */
  derived: boolean;
}

function statValue(summary: PlayerSummary | null, name: string): unknown {
  if (!summary || !Array.isArray(summary.statistics)) return undefined;
  for (const stat of summary.statistics) {
    if (!stat || typeof stat.displayName !== "string") continue;
    if (stat.displayName.trim().toLowerCase() === name.toLowerCase()) {
      return stat.value;
    }
  }
  return undefined;
}

function toNumber(value: unknown): number | null {
  if (typeof value === "number") return Number.isFinite(value) ? value : null;
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  if (!trimmed) return null;
  const numeric = Number.parseFloat(trimmed.replace(/[^0-9.\-]/g, ""));
  return Number.isFinite(numeric) ? numeric : null;
}

/**
 * Parses cricket overs notation into decimal overs.
 *
 * `5.4` means 5 overs and 4 balls (5 + 4/6), `15` means 15 overs.
 */
export function parseOversToDecimal(value: unknown): number | null {
  if (typeof value === "number") return Number.isFinite(value) ? value : null;
  if (typeof value !== "string") return null;
  const trimmed = value.trim();
  if (!trimmed) return null;
  const match = /^(\d+)(?:\.(\d+))?$/.exec(trimmed);
  if (!match) return null;
  const overs = Number.parseInt(match[1] ?? "0", 10);
  const balls = match[2] ? Number.parseInt(match[2], 10) : 0;
  if (!Number.isFinite(overs) || !Number.isFinite(balls)) return null;
  return overs + balls / 6;
}

/** Sums a statistic across rows, but only when every row supplies it. */
function sumStat(rows: PlayerSummary[], name: string): number | null {
  if (rows.length === 0) return null;
  let total = 0;
  for (const row of rows) {
    const numeric = toNumber(statValue(row, name));
    if (numeric === null) return null;
    total += numeric;
  }
  return total;
}

/** True when a row carries any statistic of the given set. */
function hasAnyStat(row: PlayerSummary, names: readonly string[]): boolean {
  return names.some((name) => statValue(row, name) !== undefined);
}

const BATTING_ROW_KEYS = [
  BATTING_STAT_NAMES.innings,
  BATTING_STAT_NAMES.runs,
  BATTING_STAT_NAMES.ballsFaced,
  BATTING_STAT_NAMES.fours,
  BATTING_STAT_NAMES.sixes,
  BATTING_STAT_NAMES.fifties,
  BATTING_STAT_NAMES.hundreds,
  BATTING_STAT_NAMES.ducks,
  BATTING_STAT_NAMES.notOuts,
  BATTING_STAT_NAMES.highScore,
] as const;

const BOWLING_ROW_KEYS = [
  BOWLING_STAT_NAMES.innings,
  BOWLING_STAT_NAMES.overs,
  BOWLING_STAT_NAMES.runsConceded,
  BOWLING_STAT_NAMES.wickets,
  BOWLING_STAT_NAMES.maidens,
] as const;

/**
 * Season rows of a discipline.
 *
 * A row that only carries `Matches`/`Season` means the player did not
 * contribute in that discipline that season, so it is not counted as a zero —
 * it is excluded from the aggregate and the UI states how many seasons were
 * actually counted.
 */
function battingRows(format: PlayerFormatSummary | null): PlayerSummary[] {
  const rows = format && Array.isArray(format.batting) ? format.batting : [];
  return rows.filter((row) => row && hasAnyStat(row, BATTING_ROW_KEYS));
}

function bowlingRows(format: PlayerFormatSummary | null): PlayerSummary[] {
  const rows = format && Array.isArray(format.bowling) ? format.bowling : [];
  return rows.filter((row) => row && hasAnyStat(row, BOWLING_ROW_KEYS));
}

/**
 * True when a season row shows the player played the discipline but the
 * provider left the headline figure out. The aggregate then stays null
 * instead of silently under-counting.
 */
function hasMissingHeadline(
  rows: PlayerSummary[],
  headline: string,
  evidence: readonly string[]
): boolean {
  return rows.some((row) => {
    const evidenceValue = evidence
      .map((name) => toNumber(statValue(row, name)))
      .find((value) => value !== null && value !== undefined);
    if (evidenceValue === null || evidenceValue === undefined) return false;
    if (evidenceValue <= 0) return false;
    return toNumber(statValue(row, headline)) === null;
  });
}

/**
 * Aggregates one format into a career summary.
 *
 * Every returned figure is either supplied by the provider or derived from
 * supplied components. Nothing is defaulted to zero.
 */
export function getFormatCareerAggregate(
  format: PlayerFormatSummary | null | undefined
): PlayerCareerAggregate {
  const empty: PlayerCareerAggregate = {
    seasons: 0,
    bowlingSeasons: 0,
    matches: null,
    innings: null,
    runs: null,
    ballsFaced: null,
    fours: null,
    sixes: null,
    fifties: null,
    hundreds: null,
    ducks: null,
    notOuts: null,
    highScore: null,
    battingAverage: null,
    strikeRate: null,
    wickets: null,
    maidens: null,
    runsConceded: null,
    overs: null,
    bowlingAverage: null,
    economy: null,
    bestBowling: null,
    derived: false,
  };
  if (!format) return empty;

  const bat = battingRows(format);
  const bowl = bowlingRows(format);

  // A season row that shows the player batted or bowled but leaves the
  // headline figure out is missing data, not a zero: the aggregate then stays
  // null instead of silently under-counting.
  const battingRunsMissing = hasMissingHeadline(bat, BATTING_STAT_NAMES.runs, [
    BATTING_STAT_NAMES.innings,
  ]);
  const bowlingWicketsMissing = hasMissingHeadline(bowl, BOWLING_STAT_NAMES.wickets, [
    BOWLING_STAT_NAMES.overs,
    BOWLING_STAT_NAMES.runsConceded,
  ]);
  const runsConcededMissing = hasMissingHeadline(
    bowl,
    BOWLING_STAT_NAMES.runsConceded,
    [BOWLING_STAT_NAMES.overs]
  );

  const runs = battingRunsMissing ? null : sumStat(bat, BATTING_STAT_NAMES.runs);
  const innings = sumStat(bat, BATTING_STAT_NAMES.innings);
  const ballsFaced = sumStat(bat, BATTING_STAT_NAMES.ballsFaced);
  const notOuts = sumStat(bat, BATTING_STAT_NAMES.notOuts);
  const oversTotal = bowl.reduce<number | null>((acc, row) => {
    const value = parseOversToDecimal(statValue(row, BOWLING_STAT_NAMES.overs));
    if (value === null) return acc === null ? null : acc;
    return (acc ?? 0) + value;
  }, null);
  const runsConceded = runsConcededMissing
    ? null
    : sumStat(bowl, BOWLING_STAT_NAMES.runsConceded);
  const wickets = bowlingWicketsMissing ? null : sumStat(bowl, BOWLING_STAT_NAMES.wickets);

  // High score is the best supplied score, ignoring the not-out marker.
  let highScore: number | null = null;
  for (const row of bat) {
    const value = toNumber(statValue(row, BATTING_STAT_NAMES.highScore));
    if (value === null) continue;
    highScore = highScore === null ? value : Math.max(highScore, value);
  }

  // Best bowling is the season spell with the most wickets; ties are broken by
  // the fewest runs conceded.
  let bestBowling: string | null = null;
  let bestWickets: number | null = null;
  let bestRuns: number | null = null;
  for (const row of bowl) {
    const rowWickets = toNumber(statValue(row, BOWLING_STAT_NAMES.wickets));
    if (rowWickets === null) continue;
    const rowRuns = toNumber(statValue(row, BOWLING_STAT_NAMES.runsConceded));
    if (bestWickets === null || rowWickets > bestWickets) {
      bestWickets = rowWickets;
      bestRuns = rowRuns;
    } else if (rowWickets === bestWickets && rowRuns !== null) {
      if (bestRuns === null || rowRuns < bestRuns) {
        bestRuns = rowRuns;
      }
    }
  }
  if (bestWickets !== null) {
    bestBowling = bestRuns === null ? `${bestWickets}` : `${bestWickets}/${bestRuns}`;
  }

  let derived = false;
  let battingAverage: number | null = null;
  if (runs !== null && innings !== null && notOuts !== null) {
    const dismissals = innings - notOuts;
    if (dismissals > 0) {
      battingAverage = Math.round((runs / dismissals) * 100) / 100;
      derived = true;
    }
  }
  let strikeRate: number | null = null;
  if (runs !== null && ballsFaced !== null && ballsFaced > 0) {
    strikeRate = Math.round((runs / ballsFaced) * 10000) / 100;
    derived = true;
  }
  let bowlingAverage: number | null = null;
  if (runsConceded !== null && wickets !== null && wickets > 0) {
    bowlingAverage = Math.round((runsConceded / wickets) * 100) / 100;
    derived = true;
  }
  let economy: number | null = null;
  if (runsConceded !== null && oversTotal !== null && oversTotal > 0) {
    economy = Math.round((runsConceded / oversTotal) * 100) / 100;
    derived = true;
  }

  return {
    seasons: bat.length,
    bowlingSeasons: bowl.length,
    matches: sumStat(bat.length > 0 ? bat : bowl, BATTING_STAT_NAMES.matches),
    innings: innings ?? sumStat(bowl, BOWLING_STAT_NAMES.innings),
    runs,
    ballsFaced,
    fours: sumStat(bat, BATTING_STAT_NAMES.fours),
    sixes: sumStat(bat, BATTING_STAT_NAMES.sixes),
    fifties: sumStat(bat, BATTING_STAT_NAMES.fifties),
    hundreds: sumStat(bat, BATTING_STAT_NAMES.hundreds),
    ducks: sumStat(bat, BATTING_STAT_NAMES.ducks),
    notOuts,
    highScore,
    battingAverage,
    strikeRate,
    wickets,
    maidens: sumStat(bowl, BOWLING_STAT_NAMES.maidens),
    runsConceded,
    overs: oversTotal === null ? null : Math.round(oversTotal * 100) / 100,
    bowlingAverage,
    economy,
    bestBowling,
    derived,
  };
}

/** One row of a year-by-year table. */
export interface PlayerYearStatRow {
  year: number | null;
  label: string;
  statistics: PlayerSummary["statistics"];
}

/** Builds the year-by-year rows for one discipline of one format. */
export function getFormatYearRows(
  format: PlayerFormatSummary | null | undefined,
  discipline: "batting" | "bowling" | "fielding"
): PlayerYearStatRow[] {
  if (!format) return [];
  const rows = Array.isArray(format[discipline]) ? format[discipline] : [];
  return rows
    .filter((row) => row && Array.isArray(row.statistics))
    .map((row) => ({
      year: typeof row.year === "number" ? row.year : null,
      label: typeof row.year === "number" ? String(row.year) : "Season not supplied",
      statistics: row.statistics,
    }));
}

/** Runs scored per supplied season — used for the verified runs chart. */
export function getRunsBySeason(
  format: PlayerFormatSummary | null | undefined
): Array<{ year: number | null; runs: number }> {
  return getFormatYearRows(format, "batting")
    .map((row) => ({
      year: row.year,
      runs: toNumber(statValue({ year: row.year, statistics: row.statistics }, BATTING_STAT_NAMES.runs)),
    }))
    .filter((entry): entry is { year: number | null; runs: number } => entry.runs !== null);
}

/** True when the provider supplied any fielding detail for the format. */
export function hasFieldingData(format: PlayerFormatSummary | null | undefined): boolean {
  return getFormatYearRows(format, "fielding").some((row) => row.statistics.length > 0);
}

/** Fielding totals across the supplied seasons, or null when incomplete. */
export function getFieldingAggregate(
  format: PlayerFormatSummary | null | undefined
): { dismissals: number | null; catches: number | null; stumpings: number | null } {
  const rows = getFormatYearRows(format, "fielding").filter((row) => row.statistics.length > 0);
  const read = (name: string): number | null =>
    sumStat(
      rows.map((row) => ({ year: row.year, statistics: row.statistics })),
      name
    );
  return {
    dismissals: read(FIELDING_STAT_NAMES.dismissals),
    catches: read(FIELDING_STAT_NAMES.catches),
    stumpings: read(FIELDING_STAT_NAMES.stumpings),
  };
}

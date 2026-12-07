/**
 * Location-aware Time & Day Context resolution.
 *
 * Converts a selected location's real timezone (from the weather provider) plus
 * location solar times into a compact, timezone-aware local time context.
 *
 * Hard guarantees:
 * - The browser timezone is never used for a selected location.
 * - Only real provider timestamps are trusted; missing/fallback values degrade
 *   gracefully and are flagged as approximate.
 * - Day/night status prefers actual sunrise/sunset over fixed 6 AM/6 PM heuristics.
 */

export type DayPeriodLabel =
  | "Dawn"
  | "Morning"
  | "Noon"
  | "Afternoon"
  | "Evening"
  | "Night"
  | "Unknown";

export type DayNightStatus = "day" | "night" | "unknown";

export interface TimeAndDayContext {
  /** IANA timezone of the selected location (null when unavailable). */
  timeZone: string | null;
  timeZoneAbbreviation: string | null;
  /** UTC offset in minutes east of UTC (null when unavailable). */
  utcOffsetMinutes: number | null;
  /** 12-hour local wall-clock label, e.g. "4:35 PM". */
  localTimeLabel: string;
  /** Local date label, e.g. "Monday, 7 December". */
  localDateLabel: string;
  /** Classified day period from actual solar times; null when solar data is missing. */
  dayPeriod: DayPeriodLabel | null;
  sunriseMs: number | null;
  sunsetMs: number | null;
  /** Effective day/night flag for the selected location. */
  isDay: boolean;
  /** True when day/night could not be resolved from solar data and fell back. */
  solarApproximate: boolean;
  dayNightStatus: DayNightStatus;
}

export interface TimeAndDayContextInput {
  timezone?: string | null;
  timezoneAbbreviation?: string | null;
  sunrise?: string | Date | null;
  sunset?: string | Date | null;
  /** Provider-side day flag (current.isDay) used only when solar data is missing. */
  isDay?: number | boolean | null;
  nowMs?: number;
}

const MS_PER_DAY = 86_400_000;

function toEpochMs(value: string | Date | number | null | undefined): number | null {
  if (value == null) return null;
  if (value instanceof Date) {
    return Number.isNaN(value.getTime()) ? null : value.getTime();
  }
  if (typeof value === "number") {
    return Number.isFinite(value) && value > 0 ? value : null;
  }
  // Solar wall-times are location-local and must be interpreted as UTC wall values.
  const normalized = /(?:Z|[+-]\d{2}:\d{2})$/.test(value) ? value : `${value}Z`;
  const parsed = Date.parse(normalized);
  return Number.isNaN(parsed) ? null : parsed;
}

/**
 * Timezone-aware UTC offset in minutes east of UTC for a given IANA timezone.
 * Uses the IANA database via Intl, so daylight saving transitions are respected.
 */
export function getUtcOffsetMinutes(timeZone: string, nowMs: number = Date.now()): number | null {
  try {
    const part = new Intl.DateTimeFormat("en-US", { timeZone, timeZoneName: "longOffset" })
      .formatToParts(nowMs)
      .find((entry) => entry.type === "timeZoneName");
    const name = (part?.value ?? "").trim();
    const match = /^GMT([+-])(\d{1,2})(?::(\d{2}))?$/.exec(name);
    if (!match) return null;
    const sign = match[1] === "+" ? 1 : -1;
    const hours = Number(match[2]);
    const minutes = match[3] ? Number(match[3]) : 0;
    const offsetMinutes = sign * (hours * 60 + minutes);
    return Math.abs(offsetMinutes) <= 14 * 60 ? offsetMinutes : null;
  } catch {
    return null;
  }
}

export interface LocalWallTimeParts {
  year: number;
  month: string;
  day: number;
  weekday: string;
  hours: number;
  minutes: number;
  minutesOfDay: number;
  hour12Label: string;
  dateLabel: string;
}

/**
 * Resolves the local wall-clock date/time parts for an IANA timezone.
 * The browser timezone is never consulted.
 */
export function getLocationLocalWallTime(
  timeZone: string,
  nowMs: number = Date.now()
): LocalWallTimeParts | null {
  try {
    const formatter = new Intl.DateTimeFormat("en-US", {
      timeZone,
      hourCycle: "h23",
      weekday: "long",
      year: "numeric",
      month: "long",
      day: "numeric",
      hour: "2-digit",
      minute: "2-digit",
    });
    const parts = formatter.formatToParts(nowMs);
    const get = (type: string) => parts.find((part) => part.type === type)?.value ?? "";
    const hours = Number(get("hour"));
    const minutes = Number(get("minute"));
    const year = Number(get("year"));
    const day = Number(get("day"));
    const weekday = get("weekday");
    const month = get("month");
    const safeHours = Number.isFinite(hours) ? hours : 0;
    const safeMinutes = Number.isFinite(minutes) ? minutes : 0;
    const hour12 = safeHours % 12 === 0 ? 12 : safeHours % 12;
    const ampm = safeHours < 12 ? "AM" : "PM";
    const localTimeLabel = `${hour12}:${String(safeMinutes).padStart(2, "0")} ${ampm}`;
    return {
      year,
      month,
      day,
      weekday,
      hours: safeHours,
      minutes: safeMinutes,
      minutesOfDay: safeHours * 60 + safeMinutes,
      hour12Label: localTimeLabel,
      dateLabel: `${weekday}, ${day} ${month}`,
    };
  } catch {
    return null;
  }
}

/**
 * Classifies the day period from actual sunrise/sunset minutes-of-day.
 * - Dawn: pre-sunrise / approaching sunrise
 * - Morning: after dawn until ~11:00
 * - Noon: approximately 11:00-13:00
 * - Afternoon: after noon until approximately 17:00
 * - Evening: after approximately 17:00 or after sunset until approximately 20:00
 * - Night: late evening through pre-dawn
 */
export function resolveDayPeriod(minutesOfDay: number, sunriseMs: number, sunsetMs: number): DayPeriodLabel {
  const sunriseMinutes = Math.floor((((sunriseMs % MS_PER_DAY) + MS_PER_DAY) % MS_PER_DAY) / 60_000);
  const sunsetMinutes = Math.floor((((sunsetMs % MS_PER_DAY) + MS_PER_DAY) % MS_PER_DAY) / 60_000);
  if (!Number.isFinite(minutesOfDay) || !Number.isFinite(sunriseMinutes) || !Number.isFinite(sunsetMinutes)) {
    return "Unknown";
  }
  if (minutesOfDay < sunriseMinutes) {
    return "Dawn";
  }
  if (minutesOfDay < sunsetMinutes) {
    if (minutesOfDay < 11 * 60) return "Morning";
    if (minutesOfDay < 13 * 60) return "Noon";
    if (minutesOfDay < 17 * 60) return "Afternoon";
    return "Evening";
  }
  if (minutesOfDay < 20 * 60) return "Evening";
  return "Night";
}

/**
 * Formats a solar epoch (local wall-clock minutes) as a 12-hour label, e.g. "6:58 AM".
 */
export function formatSolarTimeLabel(sunriseMs: number | null, nowMs: number = Date.now()): string {
  if (sunriseMs == null) return "—";
  const hours = Math.floor(sunriseMs / 3_600_000) % 24;
  const minutes = Math.floor((sunriseMs % 3_600_000) / 60_000);
  const hour12 = hours % 12 === 0 ? 12 : hours % 12;
  const ampm = hours < 12 ? "AM" : "PM";
  return `${hour12}:${String(minutes).padStart(2, "0")} ${ampm}`;
}

/**
 * Builds the timezone-aware Time & Day Context for a selected location.
 * Uses the provider timezone (never the browser timezone), real solar times when
 * available, and degrades gracefully (approximate) when solar data is missing.
 */
export function resolveTimeAndDayContext(input: TimeAndDayContextInput): TimeAndDayContext {
  const nowMs = input.nowMs ?? Date.now();
  const timeZone = input.timezone?.trim() ? input.timezone.trim() : null;
  const wallTime = timeZone ? getLocationLocalWallTime(timeZone, nowMs) : getLocationLocalWallTime("UTC", nowMs);
  const utcOffsetMinutes = timeZone ? getUtcOffsetMinutes(timeZone, nowMs) : null;

  const sunriseMs = toEpochMs(input.sunrise);
  const sunsetMs = toEpochMs(input.sunset);
  const hasSolar = sunriseMs != null && sunsetMs != null && sunriseMs > 0 && sunsetMs > 0;

  let isDay: boolean;
  let dayPeriod: DayPeriodLabel | null;
  let dayNightStatus: DayNightStatus;

  if (hasSolar && wallTime) {
    // Compare wall-clock instants so half-hour / DST offsets are honored correctly.
    const localWallMs = nowMs + (utcOffsetMinutes ?? 0) * 60_000;
    isDay = localWallMs >= sunriseMs && localWallMs < sunsetMs;
    dayPeriod = resolveDayPeriod(wallTime.minutesOfDay, sunriseMs, sunsetMs);
    dayNightStatus = isDay ? "day" : "night";
  } else {
    const dayFlag = input.isDay;
    isDay = dayFlag != null && dayFlag !== 0 && dayFlag !== false;
    dayPeriod = null;
    dayNightStatus = isDay ? "day" : "night";
  }

  return {
    timeZone: timeZone && timeZone.length > 0 ? timeZone : null,
    timeZoneAbbreviation: input.timezoneAbbreviation?.trim() ? input.timezoneAbbreviation.trim() : null,
    utcOffsetMinutes,
    localTimeLabel: wallTime?.hour12Label ?? "",
    localDateLabel: wallTime?.dateLabel ?? "",
    dayPeriod,
    sunriseMs,
    sunsetMs,
    isDay,
    solarApproximate: !hasSolar,
    dayNightStatus,
  };
}

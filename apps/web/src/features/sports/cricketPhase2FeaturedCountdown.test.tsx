import fs from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import { renderToStaticMarkup } from "react-dom/server";
import { FeaturedCricketCountdown } from "@/components/home/FeaturedCricketCountdown";
import { SportsPulseStrip } from "@/components/home/SportsPulseStrip";
import { makeMatch, makeScore } from "./cricketTestData";
import type { CricketMatch } from "./cricketTypes";
import {
  computeCountdownParts,
  formatCountdownSchedule,
  getFeaturedUpcomingTier,
  parseScheduledTimestampMs,
  selectFeaturedUpcomingMatch,
} from "./cricketFeatured";
import { selectSportsPulseMatch } from "./cricketUtils";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

function makeUpcomingFixture(overrides: Partial<CricketMatch> = {}): CricketMatch {
  return makeMatch({
    headline: "Sydney Sixers vs Brisbane Heat",
    teams: [
      { name: "Sydney Sixers", shortName: "SIX", color: "#F472D0" },
      { name: "Brisbane Heat", shortName: "HEA", color: "#38BDF8" },
    ],
    format: "T20",
    series: "Big Bash League",
    status: "SCHEDULED",
    score: null,
    indiaMatch: false,
    category: "MENS",
    scope: "FRANCHISE",
    ...overrides,
  });
}

describe("Cricket Phase 2 — Featured Match Countdown & Sports Pulse", () => {
  const nowMs = Date.parse("2026-12-15T12:00:00Z");

  it("ranks upcoming matches across verified tiers and breaks ties chronologically", () => {
    const domesticLater = makeUpcomingFixture({
      id: "dom-1",
      format: "T20",
      series: "Big Bash League",
      scope: "FRANCHISE",
      scheduledAt: "2026-12-16T08:00:00Z",
    });
    const u19Intl = makeUpcomingFixture({
      id: "u19-1",
      headline: "India U19 vs Bangladesh U19",
      teams: [
        { name: "India U19", shortName: "INDU19", color: "#3B82F6" },
        { name: "Bangladesh U19", shortName: "BANU19", color: "#34D399" },
      ],
      format: "ODI",
      series: "ACC U19 Bilateral",
      category: "YOUTH",
      scope: "INTERNATIONAL",
      indiaMatch: true,
      indiaCategory: "YOUTH_U19",
      scheduledAt: "2026-12-16T05:00:00Z",
    });
    const womenIntl = makeUpcomingFixture({
      id: "w-1",
      headline: "Australia Women vs England Women",
      teams: [
        { name: "Australia Women", shortName: "AUSW", color: "#FBBF24" },
        { name: "England Women", shortName: "ENGW", color: "#38BDF8" },
      ],
      format: "ODI",
      series: "Women's Bilateral Series",
      category: "WOMENS",
      scope: "INTERNATIONAL",
      scheduledAt: "2026-12-16T04:00:00Z",
    });
    const finalKnockout = makeUpcomingFixture({
      id: "final-1",
      format: "T20",
      series: "International League T20",
      headline: "Dubai Capitals vs MI Emirates Final",
      scope: "FRANCHISE",
      scheduledAt: "2026-12-18T14:00:00Z",
    });
    const majorTournament = makeUpcomingFixture({
      id: "icc-1",
      format: "T20I",
      series: "ICC Men's T20 World Cup",
      headline: "Australia vs England",
      teams: [
        { name: "Australia", shortName: "AUS", color: "#FBBF24" },
        { name: "England", shortName: "ENG", color: "#3B82F6" },
      ],
      scope: "INTERNATIONAL",
      scheduledAt: "2026-12-19T14:00:00Z",
    });
    const indiaIntlLater = makeUpcomingFixture({
      id: "ind-later",
      format: "ODI",
      series: "Sri Lanka tour of India",
      headline: "India vs Sri Lanka",
      teams: [
        { name: "India", shortName: "IND", color: "#3B82F6" },
        { name: "Sri Lanka", shortName: "SL", color: "#38BDF8" },
      ],
      scope: "INTERNATIONAL",
      indiaMatch: true,
      indiaCategory: "MENS_INTERNATIONAL",
      scheduledAt: "2026-12-21T08:00:00Z",
    });
    const indiaIntlSooner = makeUpcomingFixture({
      id: "ind-sooner",
      format: "T20I",
      series: "South Africa tour of India",
      headline: "India vs South Africa",
      teams: [
        { name: "India", shortName: "IND", color: "#3B82F6" },
        { name: "South Africa", shortName: "SA", color: "#34D399" },
      ],
      scope: "INTERNATIONAL",
      indiaMatch: true,
      indiaCategory: "MENS_INTERNATIONAL",
      scheduledAt: "2026-12-17T13:30:00Z",
    });

    expect(getFeaturedUpcomingTier(indiaIntlSooner)).toBe(1);
    expect(getFeaturedUpcomingTier(majorTournament)).toBe(2);
    expect(getFeaturedUpcomingTier(finalKnockout)).toBe(3);
    expect(getFeaturedUpcomingTier(womenIntl)).toBe(4);
    expect(getFeaturedUpcomingTier(u19Intl)).toBe(5);
    expect(getFeaturedUpcomingTier(domesticLater)).toBe(6);

    const pool = [
      domesticLater,
      u19Intl,
      womenIntl,
      finalKnockout,
      majorTournament,
      indiaIntlLater,
      indiaIntlSooner,
    ];
    expect(selectFeaturedUpcomingMatch(pool, nowMs)?.id).toBe("ind-sooner");
    expect(
      selectFeaturedUpcomingMatch([domesticLater, u19Intl, womenIntl, finalKnockout, majorTournament], nowMs)?.id
    ).toBe("icc-1");
    expect(
      selectFeaturedUpcomingMatch([domesticLater, u19Intl, womenIntl, finalKnockout], nowMs)?.id
    ).toBe("final-1");
    expect(selectFeaturedUpcomingMatch([domesticLater, u19Intl, womenIntl], nowMs)?.id).toBe("w-1");
    expect(selectFeaturedUpcomingMatch([domesticLater, u19Intl], nowMs)?.id).toBe("u19-1");
  });

  it("excludes completed, cancelled, abandoned, postponed, overdue, stale-live, and invalid timestamp matches", () => {
    const valid = makeUpcomingFixture({
      id: "valid-1",
      scope: "DOMESTIC",
      scheduledAt: "2026-12-16T08:00:00Z",
    });
    const excluded = [
      makeUpcomingFixture({
        id: "comp",
        status: "COMPLETED",
        indiaMatch: true,
        scope: "INTERNATIONAL",
        scheduledAt: "2026-12-15T13:00:00Z",
      }),
      makeUpcomingFixture({
        id: "canc",
        status: "CANCELLED",
        indiaMatch: true,
        scope: "INTERNATIONAL",
        scheduledAt: "2026-12-15T13:00:00Z",
      }),
      makeUpcomingFixture({
        id: "aband",
        status: "ABANDONED",
        indiaMatch: true,
        scope: "INTERNATIONAL",
        scheduledAt: "2026-12-15T13:00:00Z",
      }),
      makeUpcomingFixture({
        id: "postp",
        status: "POSTPONED",
        indiaMatch: true,
        scope: "INTERNATIONAL",
        scheduledAt: "2026-12-15T13:00:00Z",
      }),
      makeUpcomingFixture({
        id: "overdue",
        status: "SCHEDULED",
        overdue: true,
        indiaMatch: true,
        scope: "INTERNATIONAL",
        scheduledAt: "2026-12-15T13:00:00Z",
      }),
      makeUpcomingFixture({
        id: "stale-live",
        status: "LIVE",
        indiaMatch: true,
        scope: "INTERNATIONAL",
        score: makeScore({ result: "India won by 20 runs" }),
        scheduledAt: "2026-12-15T13:00:00Z",
      }),
      makeUpcomingFixture({
        id: "invalid-ts",
        status: "SCHEDULED",
        indiaMatch: true,
        scope: "INTERNATIONAL",
        scheduledAt: "not-a-timestamp",
      }),
      makeUpcomingFixture({
        id: "missing-ts",
        status: "SCHEDULED",
        indiaMatch: true,
        scope: "INTERNATIONAL",
        scheduledAt: null,
      }),
      makeUpcomingFixture({
        id: "past-ts",
        status: "SCHEDULED",
        indiaMatch: true,
        scope: "INTERNATIONAL",
        scheduledAt: "2026-12-15T11:59:59Z",
      }),
    ];

    expect(selectFeaturedUpcomingMatch([...excluded, valid], nowMs)?.id).toBe("valid-1");
    expect(selectFeaturedUpcomingMatch(excluded, nowMs)).toBeNull();
  });

  it("computes days/hours/minutes/seconds accurately and marks zero without flipping to LIVE", () => {
    expect(parseScheduledTimestampMs(null)).toBeNull();
    expect(parseScheduledTimestampMs("")).toBeNull();
    expect(parseScheduledTimestampMs("invalid-date")).toBeNull();

    const targetIso = "2026-12-17T15:04:05Z";
    const parts = computeCountdownParts(targetIso, nowMs);
    expect(parts).toEqual({
      totalSeconds: 2 * 86_400 + 3 * 3_600 + 4 * 60 + 5,
      days: 2,
      hours: 3,
      minutes: 4,
      seconds: 5,
      reachedZero: false,
    });

    expect(computeCountdownParts("2026-12-15T12:00:00.500Z", nowMs)).toEqual({
      totalSeconds: 1,
      days: 0,
      hours: 0,
      minutes: 0,
      seconds: 1,
      reachedZero: false,
    });

    const zero = computeCountdownParts("2026-12-15T12:00:00Z", nowMs);
    expect(zero).toEqual({
      totalSeconds: 0,
      days: 0,
      hours: 0,
      minutes: 0,
      seconds: 0,
      reachedZero: true,
    });

    const source = readSource("src/components/home/FeaturedCricketCountdown.tsx");
    expect(source).toContain("Awaiting live confirmation");
    expect(source).not.toContain('"LIVE"');
    expect(source).not.toContain("Most Demanded Match");
    expect(source).toContain("Next Big Match");
    expect(source).toContain("visibilitychange");
    expect(source).toContain("focus");
    expect(source).toContain("STALE_RETENTION_MS");
  });

  it("formats canonical UTC kickoff timestamps into local timezone and IST without duplication", () => {
    const utcIso = "2026-12-17T13:30:00Z";
    const ist = formatCountdownSchedule(utcIso, "Asia/Kolkata");
    expect(ist).not.toBeNull();
    expect(ist?.sameZoneAsIst).toBe(true);
    expect(ist?.istLabel).toContain("19:00");
    expect(ist?.istLabel).toContain("IST");

    const london = formatCountdownSchedule(utcIso, "Europe/London");
    expect(london?.sameZoneAsIst).toBe(false);
    expect(london?.localLabel).toContain("13:30");
    expect(london?.istLabel).toContain("19:00");
    expect(london?.istLabel).toContain("IST");

    expect(formatCountdownSchedule("bad-date")).toBeNull();
    expect(formatCountdownSchedule(null)).toBeNull();
  });

  it("prevents duplicate match display between FeaturedCricketCountdown and SportsPulseStrip", () => {
    const featuredUpcoming = makeUpcomingFixture({
      id: "featured-upcoming-1",
      scheduledAt: "2026-12-17T13:30:00Z",
    });
    const secondUpcoming = makeUpcomingFixture({
      id: "other-upcoming-2",
      scheduledAt: "2026-12-18T13:30:00Z",
    });
    const liveMatch = makeMatch({
      id: "live-1",
      status: "LIVE",
      scheduledAt: "2026-12-15T11:00:00Z",
    });

    expect(
      selectSportsPulseMatch([liveMatch], [featuredUpcoming, secondUpcoming], nowMs, "featured-upcoming-1")?.id
    ).toBe("live-1");

    expect(
      selectSportsPulseMatch([], [featuredUpcoming, secondUpcoming], nowMs, "featured-upcoming-1")
    ).toBeNull();

    expect(
      selectSportsPulseMatch([], [featuredUpcoming, secondUpcoming], nowMs, null)?.id
    ).toBe("featured-upcoming-1");
  });

  it("renders FeaturedCricketCountdown and SportsPulseStrip loading states cleanly for desktop & mobile", () => {
    const countdownHtml = renderToStaticMarkup(<FeaturedCricketCountdown />);
    expect(countdownHtml).toContain('data-testid="featured-countdown-loading"');

    const pulseHtml = renderToStaticMarkup(<SportsPulseStrip excludeMatchId="featured-1" />);
    expect(pulseHtml).toContain('data-testid="sports-pulse-skeleton"');

    const countdownSrc = readSource("src/components/home/FeaturedCricketCountdown.tsx");
    expect(countdownSrc).toContain("grid-cols-4 gap-1.5");
    expect(countdownSrc).toContain("min-w-0");
    expect(countdownSrc).not.toContain("setInterval(() => void load");
  });
});

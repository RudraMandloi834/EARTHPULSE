import fs from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import { renderToStaticMarkup } from "react-dom/server";
import { MatchCard } from "@/components/sports/MatchCard";
import { makeMatch, makeScore } from "@/features/sports/cricketTestData";
import { featuredToCricketMatch } from "@/features/sports/cricketSpotlight";
import type { CricketFeaturedMatch } from "@/features/sports/cricketTypes";
import {
  formatMatchDate,
  formatMatchDateTime,
  formatMatchTime,
  formatScoreLine,
  formatVenueLocalDateTime,
  getAggregateScoreDisplay,
  getInningsScoreDisplay,
  getVerifiedResultText,
  resolveMatchDisplayTimeOptions,
  resolveMatchStatus,
  resolveVenueTimezone,
} from "@/features/sports/cricketUtils";

const MATCH_DETAIL_SOURCE = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/sports/MatchDetail.tsx"),
  "utf8"
);

describe("Phase 3 — explicit time contract, venue local time and score validation", () => {
  it("converts canonical UTC timestamps into the explicit display timezone with a zone label", () => {
    const ist = formatMatchDateTime("2026-12-14T13:30:00Z", {
      timeZone: "Asia/Kolkata",
      timeZoneLabel: "IST",
    });
    expect(ist).toContain("14 Dec 2026");
    expect(ist).toContain("19:00");
    expect(ist).toContain("IST");

    const london = formatMatchDateTime("2026-12-14T13:30:00Z", {
      timeZone: "Europe/London",
      timeZoneLabel: "GMT",
    });
    expect(london).toContain("13:30");
    expect(london).toContain("GMT");
    expect(london).not.toContain("19:00");

    expect(formatMatchTime("2026-12-14T13:30:00Z", { timeZone: "Asia/Kolkata", timeZoneLabel: "IST" })).toBe(
      "19:00 IST"
    );
    expect(formatMatchDate("2026-12-14T13:30:00Z", { timeZone: "Asia/Kolkata" })).toContain(
      "14 Dec 2026"
    );
    // Invalid display zones fall back to the explicit platform contract, not the browser zone.
    expect(formatMatchTime("2026-12-14T13:30:00Z", { timeZone: "Not/AZone" })).toBe("19:00 IST");
  });

  it("resolves match display timezone options from backend metadata with safe defaults", () => {
    expect(resolveMatchDisplayTimeOptions(makeMatch())).toEqual({
      timeZone: "Asia/Kolkata",
      timeZoneLabel: "IST",
    });
    expect(
      resolveMatchDisplayTimeOptions(
        makeMatch({ displayTimezone: "Europe/London", displayTimezoneLabel: "GMT" })
      )
    ).toEqual({ timeZone: "Europe/London", timeZoneLabel: "GMT" });
    expect(
      resolveMatchDisplayTimeOptions(
        makeMatch({ displayTimezone: "Not/AZone", displayTimezoneLabel: null })
      )
    ).toEqual({ timeZone: "Asia/Kolkata", timeZoneLabel: "IST" });
  });

  it("renders venue-local time only when a valid provider-backed venue timezone exists", () => {
    expect(resolveVenueTimezone("Asia/Kolkata")).toBe("Asia/Kolkata");
    expect(resolveVenueTimezone("Europe/London")).toBe("Europe/London");
    expect(resolveVenueTimezone("Kolkata")).toBeNull();
    expect(resolveVenueTimezone(null)).toBeNull();

    const venueIst = formatVenueLocalDateTime("2026-12-14T13:30:00Z", "Asia/Kolkata");
    expect(venueIst).toContain("Venue local (Asia/Kolkata)");
    expect(venueIst).toContain("19:00");
    expect(venueIst).toContain("IST");

    const venueLondon = formatVenueLocalDateTime("2026-12-14T13:30:00Z", "Europe/London");
    expect(venueLondon).toContain("Venue local (Europe/London)");
    expect(venueLondon).toContain("13:30");

    expect(formatVenueLocalDateTime("2026-12-14T13:30:00Z", null)).toBeNull();
    expect(formatVenueLocalDateTime("2026-12-14T13:30:00Z", "Kolkata")).toBeNull();
    expect(formatVenueLocalDateTime("not-a-date", "Asia/Kolkata")).toBeNull();
  });

  it("treats actual start as distinct from the scheduled timestamp and never fabricates one", () => {
    const withoutActual = makeMatch({
      scheduledAt: "2026-12-14T13:30:00Z",
      actualStartAt: null,
      venueTimezone: null,
    });
    const htmlWithout = renderToStaticMarkup(<MatchCard match={withoutActual} />);
    expect(htmlWithout).toContain("14 Dec 2026");
    expect(htmlWithout).toContain("19:00 IST");
    expect(htmlWithout).not.toContain("match-card-actual-start");
    expect(htmlWithout).not.toContain("match-card-venue-local");

    const withActual = makeMatch({
      scheduledAt: "2026-12-14T13:30:00Z",
      actualStartAt: "2026-12-14T13:45:00Z",
      venueTimezone: "Asia/Kolkata",
    });
    const htmlWith = renderToStaticMarkup(<MatchCard match={withActual} />);
    expect(htmlWith).toContain('data-testid="match-card-actual-start-match-1"');
    expect(htmlWith).toContain("Started");
    expect(htmlWith).toContain("19:15 IST");
    expect(htmlWith).toContain('data-testid="match-card-venue-local-match-1"');
    expect(htmlWith).toContain("Venue local (Asia/Kolkata)");
    expect(htmlWith).toContain("19:15");
  });

  it("MatchDetail exposes actual-start and venue-local rows and labels scheduled time explicitly", () => {
    expect(MATCH_DETAIL_SOURCE).toContain("Actual start");
    expect(MATCH_DETAIL_SOURCE).toContain("Venue local time");
    expect(MATCH_DETAIL_SOURCE).toContain("match-detail-actual-start");
    expect(MATCH_DETAIL_SOURCE).toContain("match-detail-venue-local");
    expect(MATCH_DETAIL_SOURCE).toContain("Scheduled ${scheduledDateLabel ?? \"\"}");
    expect(MATCH_DETAIL_SOURCE).toContain("formatVenueLocalDateTime");
  });

  it("sanitizes invalid provider scores and result text without inventing replacements", () => {
    expect(getVerifiedResultText(makeMatch({ score: makeScore({ result: "  India\twon\nby 6 runs  " }) }))).toBe(
      "India won by 6 runs"
    );
    expect(getVerifiedResultText(makeMatch({ score: makeScore({ result: " \u0000 " }) }))).toBeNull();
    expect(getVerifiedResultText(makeMatch({ score: null }))).toBeNull();

    expect(
      formatScoreLine(makeScore({ overs: "12.6", total: -5, wickets: 11, homeScore: -1, awayScore: null }))
    ).toBeNull();
    expect(formatScoreLine(makeScore({ overs: "12.3", total: 210, wickets: 12 }))).toBe("12.3 overs · 210");
    expect(
      getAggregateScoreDisplay(makeScore({ total: -2, homeScore: -1, awayScore: -3, overs: "10.0" }))
    ).toBeNull();
    expect(getInningsScoreDisplay({ ...makeInningsLike(), runs: -10, wickets: 4, overs: "4.0" })).toBeNull();
    expect(getInningsScoreDisplay({ ...makeInningsLike(), runs: 44, wickets: 11, overs: "4.6" })).toEqual({
      main: "44",
      detail: null,
    });
  });

  it("downgrades active statuses marked STALE/UNVERIFIED by freshness as well as statusVerification", () => {
    expect(resolveMatchStatus(makeMatch({ status: "LIVE", freshness: "STALE" }))).toBe("UNKNOWN");
    expect(resolveMatchStatus(makeMatch({ status: "STUMPS", freshness: "UNVERIFIED" }))).toBe("UNKNOWN");
    expect(resolveMatchStatus(makeMatch({ status: "LIVE", freshness: "FRESH" }))).toBe("LIVE");
  });

  it("preserves explicit display timezone metadata when converting a featured match", () => {
    const featured: CricketFeaturedMatch = {
      matchId: "feat-time-1",
      homeTeam: { id: null, name: "India", shortName: "IND", color: null, logoUrl: null },
      awayTeam: { id: null, name: "Australia", shortName: "AUS", color: null, logoUrl: null },
      format: "T20I",
      seriesName: "Series",
      seriesId: null,
      seriesSeason: 2026,
      venue: "Eden Gardens",
      scheduledAtUtc: "2026-12-17T13:30:00Z",
      displayTimezone: "Asia/Kolkata",
      displayTimezoneLabel: "IST",
      matchStatus: "SCHEDULED",
      matchPhase: "NOT_STARTED",
      lifecycleState: "UPCOMING",
      ranking: {
        tier: "TIER_1",
        tierWeight: 100,
        timingBonus: 0,
        score: 100,
        explanation: "fixture",
      },
    };
    const converted = featuredToCricketMatch(featured);
    expect(converted).not.toBeNull();
    expect(converted?.displayTimezone).toBe("Asia/Kolkata");
    expect(converted?.displayTimezoneLabel).toBe("IST");
    expect(converted?.actualStartAt).toBeUndefined();
    expect(converted?.venueTimezone).toBeUndefined();
  });
});

function makeInningsLike() {
  return {
    teamName: "India",
    overs: "4.0",
    runs: 44,
    wickets: 2,
    batting: [],
    bowling: [],
  };
}

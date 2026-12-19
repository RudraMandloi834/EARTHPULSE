import { readFileSync } from "node:fs";
import path from "node:path";
import { renderToStaticMarkup } from "react-dom/server";
import React from "react";
import { describe, expect, it } from "vitest";
import { MatchCard } from "@/components/sports/MatchCard";
import { makeMatch } from "@/features/sports/cricketTestData";
import {
  getLivePhaseLabel,
  isOverdueScheduledMatch,
  selectSportsPulseMatch,
} from "@/features/sports/cricketUtils";

describe("Phase 6.1 — Overdue scheduled fixtures & scorecard availability honesty", () => {
  it("flags past scheduled fixtures as overdue without inferring completed, and keeps them out of Sports Pulse", () => {
    const overdue = makeMatch({
      id: "overdue-1",
      headline: "Nepal vs India A",
      status: "SCHEDULED",
      scheduledAt: "2026-12-13T04:15:00Z",
      overdue: true,
    });
    const upcomingFuture = makeMatch({
      id: "up-future-1",
      headline: "India vs England",
      status: "SCHEDULED",
      scheduledAt: "2026-12-20T09:00:00Z",
    });

    const nowMs = new Date("2026-12-15T06:00:00Z").getTime();
    expect(isOverdueScheduledMatch(overdue, nowMs)).toBe(true);
    expect(isOverdueScheduledMatch(upcomingFuture, nowMs)).toBe(false);
    expect(getLivePhaseLabel(overdue)).toBe("Awaiting provider update");
    expect(getLivePhaseLabel(upcomingFuture)).toBe("Upcoming");

    // Sports Pulse skips overdue scheduled matches when selecting the next upcoming fixture
    expect(selectSportsPulseMatch([], [overdue, upcomingFuture], nowMs)?.id).toBe("up-future-1");
    expect(selectSportsPulseMatch([], [overdue], nowMs)).toBeNull();
  });

  it("renders 'Awaiting provider update' and 'Status unconfirmed' on overdue MatchCard instead of 'Upcoming'", () => {
    const html = renderToStaticMarkup(
      React.createElement(MatchCard, {
        match: makeMatch({
          id: "card-overdue",
          headline: "Nepal vs India A",
          status: "SCHEDULED",
          scheduledAt: "2026-12-13T04:15:00Z",
          score: null,
          overdue: true,
        }),
      })
    );

    expect(html).toContain("Awaiting provider update");
    expect(html).toContain("Status unconfirmed — awaiting provider update");
    expect(html).not.toContain(">Upcoming<");
    expect(html).not.toContain("Yet to begin");
  });

  it("preserves Postponed/Abandoned states cleanly and renders distinct scorecard readiness on MatchCards", () => {
    const postponedHtml = renderToStaticMarkup(
      React.createElement(MatchCard, {
        match: makeMatch({
          id: "card-postponed",
          status: "POSTPONED",
          primaryProvider: "HIGHLIGHTLY",
          score: null,
          scorecardAvailable: false,
        }),
      })
    );
    const completedReadyHtml = renderToStaticMarkup(
      React.createElement(MatchCard, {
        match: makeMatch({
          id: "card-sc-ready",
          status: "COMPLETED",
          scorecardAvailable: true,
        }),
      })
    );
    const completedSummaryOnlyHtml = renderToStaticMarkup(
      React.createElement(MatchCard, {
        match: makeMatch({
          id: "card-sc-summary",
          status: "COMPLETED",
          scorecardAvailable: false,
        }),
      })
    );
    const completedDegradedHtml = renderToStaticMarkup(
      React.createElement(MatchCard, {
        match: makeMatch({
          id: "card-sc-degraded",
          status: "COMPLETED",
          scorecardAvailable: false,
        }),
        scorecardDegraded: true,
      })
    );

    expect(postponedHtml).toContain("Postponed");
    expect(postponedHtml).toContain("Not provided by available provider");
    expect(completedReadyHtml).toContain("Full scorecard available");
    expect(completedSummaryOnlyHtml).toContain("Summary only");
    expect(completedDegradedHtml).toContain("Temporarily unavailable");
  });

  it("separates overdue scheduled fixtures out of normal Upcoming lists in CricketCentre and MatchDetail", () => {
    const centreSrc = readFileSync(
      path.resolve(__dirname, "../../components/sports/CricketCentre.tsx"),
      "utf8"
    );
    const detailSrc = readFileSync(
      path.resolve(__dirname, "../../components/sports/MatchDetail.tsx"),
      "utf8"
    );

    expect(centreSrc).toContain("isOverdueScheduledMatch");
    expect(centreSrc).toContain("cricket-overdue-section");
    expect(centreSrc).toContain("Awaiting provider update");
    expect(centreSrc).toContain("Status unconfirmed");

    expect(detailSrc).toContain("match-detail-overdue-banner");
    expect(detailSrc).toContain("match-detail-scorecard-availability");
    expect(detailSrc).toContain("Awaiting provider update");
  });
});

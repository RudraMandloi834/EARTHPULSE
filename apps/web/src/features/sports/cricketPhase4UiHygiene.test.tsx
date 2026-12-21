import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import { MatchCard } from "@/components/sports/MatchCard";
import { TeamMonogram } from "@/components/sports/CricketMatchParts";
import {
  formatMatchDateOrNull,
  formatMatchDateTimeOrNull,
  formatMatchTimeOrNull,
} from "./cricketUtils";
import { makeMatch } from "./cricketTestData";
import type { CricketTeam } from "./cricketTypes";

function readWebSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  return fs.readFileSync(
    fs.existsSync(fromCwd) ? fromCwd : path.resolve(process.cwd(), "apps/web", relativePath),
    "utf8"
  );
}

const UI_PLACEHOLDERS = [
  "Team name unavailable",
  "Team details are not available.",
  "Score n/a",
  "Score not available",
  "Score unavailable",
  "Date not available",
  "Time not available",
  "Start time unavailable",
  "Score not supplied yet",
  "Freshness pending",
  "Provider result summary not supplied.",
  "Competition name unavailable",
  "Team not supplied",
  "Not supplied",
  "overs n/a",
  "Innings overs not supplied",
  "No match counts supplied",
];

function assertNoPlaceholders(html: string) {
  for (const placeholder of UI_PLACEHOLDERS) {
    expect(html, `placeholder leaked: ${placeholder}`).not.toContain(placeholder);
  }
}

const namelessTeam = { name: null, shortName: null, color: null } as unknown as CricketTeam;

describe("Phase 4 UI hygiene — omit unavailable fields instead of placeholders", () => {
  it("MatchCard omits missing scores, dates, venue and nameless teams without rendering placeholders", () => {
    const html = renderToStaticMarkup(
      <MatchCard
        match={makeMatch({
          headline: "India vs Australia",
          teams: [{ name: "India", shortName: "IND", color: null }, namelessTeam],
          score: null,
          format: null,
          series: null,
          venue: null,
          scheduledAt: null,
          primaryProvider: null,
          scorecardAvailable: false,
        })}
      />
    );

    assertNoPlaceholders(html);
    expect(html).not.toContain("—");
    expect(html).toContain('data-testid="match-card-match-1"');
    expect(html).toContain("India");
  });

  it("MatchCard keeps an honest pre-match state without fabricating a score", () => {
    const html = renderToStaticMarkup(
      <MatchCard
        match={makeMatch({
          status: "SCHEDULED",
          score: null,
          scheduledAt: null,
        })}
      />
    );

    assertNoPlaceholders(html);
    expect(html).toContain("Yet to begin");
  });

  it("nullable date/time helpers return null instead of placeholder copy", () => {
    expect(formatMatchDateTimeOrNull(null)).toBeNull();
    expect(formatMatchDateOrNull("not-a-date")).toBeNull();
    expect(formatMatchTimeOrNull(undefined)).toBeNull();
    expect(formatMatchDateTimeOrNull("2026-12-14T13:30:00Z")).toContain("IST");
  });

  it("removes legacy placeholder strings from the sports UI sources", () => {
    const sources = [
      readWebSource("src/components/sports/MatchCard.tsx"),
      readWebSource("src/components/sports/MatchDetail.tsx"),
      readWebSource("src/components/sports/CricketCentre.tsx"),
      readWebSource("src/components/sports/PlayerProfile.tsx"),
      readWebSource("src/components/home/SportsSpotlightCarousel.tsx"),
    ].join("\n");

    for (const placeholder of UI_PLACEHOLDERS) {
      expect(sources, `source placeholder remained: ${placeholder}`).not.toContain(placeholder);
    }
    expect(sources).not.toMatch(/compact \|\| "—"/);
    expect(sources).not.toContain('"Batter"');
    expect(sources).not.toContain('"Bowler"');
  });

  it("TeamMonogram uses a neutral initial instead of a dash for an alphanumeric-free label", () => {
    const html = renderToStaticMarkup(
      <TeamMonogram
        team={{ name: "!!!", shortName: "!!!", color: null } as unknown as CricketTeam}
        index={0}
      />
    );
    expect(html).toContain("?");
    expect(html).not.toContain("—");
  });

  it("PlayerProfile gates optional facts, coverage items, career cards and summaries on supplied data", () => {
    const profileSource = readWebSource("src/components/sports/PlayerProfile.tsx");
    expect(profileSource).toContain("facts.length > 0");
    expect(profileSource).toContain("suppliedCoverageItems.length > 0");
    expect(profileSource).toContain("hasBattingAggregate");
    expect(profileSource).toContain("hasBowlingAggregate");
    expect(profileSource).toContain("summaryRenderableGroups.length > 0");
    expect(profileSource).toContain("if (formatted === null) return null;");
    expect(profileSource).not.toMatch(/return "—"/);
    expect(profileSource).not.toContain('?? "—"');
  });

  it("CricketCentre hides competitions without a verified name, omits empty counts and the absent NRR column", () => {
    const centreSource = readWebSource("src/components/sports/CricketCentre.tsx");
    expect(centreSource).toContain("if (!title) return null;");
    expect(centreSource).toContain("if (!competitionName) return false;");
    expect(centreSource).toContain("stats.length > 0");
    expect(centreSource).toContain("counts.length > 0");
    expect(centreSource).toContain("const hasNetRunRate");
    expect(centreSource).toContain("if (rows.length === 0) return null;");
    expect(centreSource).not.toContain('row.netRunRate ?? "—"');
    expect(centreSource).not.toContain("No match counts supplied");
    expect(centreSource).not.toContain("Competition name unavailable");
  });
});

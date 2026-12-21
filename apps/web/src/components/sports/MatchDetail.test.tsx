import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import { renderToStaticMarkup } from "react-dom/server";
import { MatchDetail } from "./MatchDetail";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

describe("Cricket Centre Phase 6 — Match Centre", () => {
  const source = readSource("src/components/sports/MatchDetail.tsx");

  it("loads the match and scorecard from the real endpoints", () => {
    expect(source).toContain("fetchCricketMatch");
    expect(source).toContain("fetchCricketScorecard");
    expect(source).toContain("resolveScorecardInnings");
    expect(source).toContain("isScorecardAvailable");
    expect(source).not.toContain("findCricketMatch");
    expect(source).not.toContain("DEMO");
  });

  it("renders a loading skeleton and a back link while fetching", () => {
    const html = renderToStaticMarkup(<MatchDetail matchId="match-1" />);

    expect(html).toContain("match-detail-loading");
    expect(html).toContain("match-detail-skeleton");
    expect(html).toContain("Cricket Centre");
    expect(html).toContain('href="/sports/cricket"');
  });

  it("offers a data-backed continuous section navigation instead of tabs", () => {
    expect(source).toContain("MATCH_SECTIONS");
    expect(source).toContain('id: "summary"');
    expect(source).toContain('id: "scorecard"');
    expect(source).toContain('id: "match-info"');
    expect(source).toContain('id: "series"');
    expect(source).toContain("match-detail-tabs");
    expect(source).toContain("match-detail-anchor-");
    expect(source).not.toContain('id: "commentary"');
    expect(source).not.toContain('id: "playingxi"');
    expect(source).not.toContain('role="tabpanel"');
  });

  it("renders detailed batting and bowling fields with honest missing values", () => {
    expect(source).toContain("entry.fours");
    expect(source).toContain("entry.sixes");
    expect(source).toContain("entry.dismissal");
    expect(source).toContain("entry.economy");
    expect(source).toContain("entry.wides");
    expect(source).toContain("entry.noBalls");
    expect(source).toContain("function safeValue");
    expect(source).toContain("No verified batting figures supplied for this innings.");
    expect(source).toContain("No verified bowling figures supplied for this innings.");
    expect(source).not.toContain("valueOrDash");
    expect(source).not.toContain("Batting details are not available");
    expect(source).not.toContain("Bowling details are not available");
    expect(source).toContain("CRICKET_SCORECARD_DETAIL_GAP_TEXT");
  });

  it("shows an honest unavailable scorecard message and provider failure detail", () => {
    expect(source).toContain("match-detail-scorecard-unavailable");
    expect(source).toContain("CRICKET_SCORECARD_UNAVAILABLE_TEXT");
    expect(source).toContain("scorecardFailure");
    expect(source).toContain("describeCricketFailure");
  });

  it("shows the verified team score and result when player figures are unavailable", () => {
    expect(source).toContain("match-detail-scorecard-summary");
    expect(source).toContain("Team score:");
    expect(source).toContain("Detailed batting and bowling figures are not available");
    expect(source).toContain("getVerifiedResultText(match)");
  });

  it("uses deterministic match imagery in the match centre header", () => {
    expect(source).toContain("CricketImageBackground");
    expect(source).toContain("match-detail-header-image-");
    expect(source).toContain("safeTeamColor");
  });

  it("handles a missing match separately from a provider failure and offers retry", () => {
    expect(source).toContain("match-detail-not-found");
    expect(source).toContain("match-detail-error");
    expect(source).toContain("NOT_FOUND");
    expect(source).toContain("match-detail-retry-btn");
    expect(source).toContain("setAttempt");
  });

  it("subscribes to live events for this match only", () => {
    expect(source).toContain("useCricketEvents");
    expect(source).toContain("payload.matchId !== matchId");
    expect(source).toContain("applyCricketEvent");
    expect(source).toContain("retryNow");
  });

  it("shows the match situation without exposing provider or internal identifiers", () => {
    expect(source).toContain("match-detail-live-state");
    expect(source).toContain("requiredRunRate");
    expect(source).toContain("Match situation");
    expect(source).not.toContain("getProviderLabel");
    expect(source).not.toContain("providerRecordedAt");
    expect(source).not.toContain("Big Balls");
    expect(source).not.toContain("Highlightly");
    expect(source).not.toContain("<dd className=\"break-all text-[#F4F7FF]\">{match.id}</dd>");
  });

  it("keeps accessible sections, responsive tables and reduced motion", () => {
    expect(source).toContain("<table");
    expect(source).toContain('scope="col"');
    expect(source).toContain("overflow-x-auto");
    expect(source).toContain("min-h-[44px]");
    expect(source).toContain("motion-reduce:");
    expect(source).toContain('aria-labelledby={`match-heading-${id}`}');
  });
});

import { describe, expect, it } from "vitest";
import { renderToStaticMarkup } from "react-dom/server";
import { MatchCard } from "./MatchCard";
import { makeInnings, makeMatch, makeScore } from "@/features/sports/cricketTestData";
import type { CricketInnings, CricketTeam } from "@/features/sports/cricketTypes";

function render(match = makeMatch()): string {
  return renderToStaticMarkup(<MatchCard match={match} />);
}

const nullNameTeam = { name: null, shortName: null, color: null } as unknown as CricketTeam;
const abbreviationOnlyTeam = {
  name: null,
  shortName: "AUS",
  color: null,
} as unknown as CricketTeam;
const nullHeadline = null as unknown as string;

describe("Cricket Centre Phase 6 — premium MatchCard", () => {
  it("renders real backend match fields, score and match-centre navigation", () => {
    const html = render();

    expect(html).toContain("India vs Australia");
    expect(html).toContain("T20");
    expect(html).toContain("ICC T20 World Cup 2026");
    expect(html).toContain("Eden Gardens, Kolkata");
    expect(html).toContain("210/4");
    expect(html).toContain("12.3 overs");
    expect(html).toContain("LIVE");
    expect(html).toContain("Match centre");
    expect(html).toContain('href="/sports/cricket/match-1"');
  });

  it("shows per-team innings totals only when innings are supplied", () => {
    const html = render(
      makeMatch({ innings: [makeInnings({ teamName: "India", runs: 210, wickets: 4 })] })
    );

    expect(html).toContain("210/4");
    expect(html).toContain("12.3 ov");
  });

  it("does not invent a score, date, provider or hidden technical field", () => {
    const html = render(
      makeMatch({
        score: null,
        format: null,
        series: null,
        venue: null,
        scheduledAt: null,
        primaryProvider: null,
        scorecardAvailable: false,
      })
    );

    expect(html).not.toContain("Score not available");
    expect(html).not.toContain("Date not available");
    expect(html).not.toContain("Time not available");
    expect(html).not.toContain("Score n/a");
    expect(html).not.toContain("Big Balls");
    expect(html).not.toContain("Highlightly");
    expect(html).not.toContain("DEMO");
    expect(html).not.toContain("primaryProvider");
  });

  it("uses the result text only when it is explicitly supplied", () => {
    const html = render(
      makeMatch({ score: makeScore({ result: "India won by 6 wickets" }) })
    );

    expect(html).toContain("India won by 6 wickets");
  });

  it("renders scheduled and completed labels from real status values", () => {
    expect(render(makeMatch({ status: "SCHEDULED", score: null }))).toContain("Upcoming");
    expect(render(makeMatch({ status: "COMPLETED" }))).toContain("Result");
  });

  it("exposes an accessible match link and no demo badge", () => {
    const html = render();

    expect(html).toContain("Match centre");
    expect(html).not.toContain("DEMO");
    expect(html).toContain('data-testid="match-card-match-1"');
    expect(html).toContain('data-testid="match-card-status-match-1"');
  });

  it("does not crash when a provider omits team names, abbreviations and the headline", () => {
    const html = render(
      makeMatch({
        headline: nullHeadline,
        teams: [nullNameTeam, abbreviationOnlyTeam],
        series: null,
        venue: null,
        innings: [makeInnings({ teamName: null as unknown as string, runs: 77, wickets: 3 })],
      })
    );

    expect(html).toContain("AUS");
    expect(html).toContain(">Cricket</p>");
    expect(html).not.toContain("null");
    expect(html).not.toContain("undefined");
    // A nameless team must not borrow a nameless innings score.
    expect(html).not.toContain("77/3");
  });

  it("falls back to a real abbreviation and matches its innings", () => {
    const html = render(
      makeMatch({
        teams: [abbreviationOnlyTeam, { name: "India", shortName: "IND", color: null }],
        innings: [makeInnings({ teamName: "AUS", runs: 148, wickets: 6 })],
      })
    );

    expect(html).toContain("AUS");
    expect(html).toContain("148/6");
    expect(html).not.toContain("Team name unavailable");
  });

  it("omits a blank team rather than inventing an identity", () => {
    const html = render(
      makeMatch({
        headline: nullHeadline,
        teams: [nullNameTeam, { name: "Australia", shortName: "", color: null }],
      })
    );

    expect(html).toContain("Australia");
    expect(html).not.toContain("Team name unavailable");
    expect(html).not.toContain("null");
  });

  it("tolerates missing innings arrays and malformed innings scores without fabricating totals", () => {
    const html = render(
      makeMatch({
        teams: [{ name: "India", shortName: "IND", color: null }],
        innings: null as unknown as CricketInnings[],
      })
    );
    expect(html).toContain("India");
    expect(html).not.toContain("undef");

    const malformed = render(
      makeMatch({
        teams: [{ name: "India", shortName: "IND", color: null }],
        innings: [
          makeInnings({
            teamName: "India",
            runs: null as unknown as number,
            wickets: null as unknown as number,
            overs: null,
          }),
        ],
      })
    );
    expect(malformed).not.toContain("Score n/a");
    expect(malformed).not.toContain("Score not available");
    expect(malformed).not.toContain("null/null");
  });

  it("never shows a LIVE badge for a completed result with a stale status", () => {
    const html = render(
      makeMatch({
        status: "LIVE",
        score: makeScore({ result: "Sri Lanka U19 won by 89 runs" }),
      })
    );

    expect(html).toContain("Result");
    expect(html).toContain("Sri Lanka U19 won by 89 runs");
    expect(html).not.toContain(">LIVE</span>");
  });

  it("renders deterministic match imagery behind the card content", () => {
    const html = render();
    const again = render();

    expect(html).toContain('data-testid="match-card-image-match-1"');
    const srcOf = (markup: string) => /src="([^"]+)"/.exec(markup)?.[1] ?? "";
    expect(srcOf(again)).toBe(srcOf(html));
  });

  it("uses display fallbacks for blank competition and venue text", () => {
    const html = render(makeMatch({ series: "   ", venue: "   " }));

    expect(html).toContain("Cricket");
    expect(html).not.toContain("   ");
  });

  it("displays team home/away totals when detailed wickets or scorecard are missing", () => {
    const html = render(
      makeMatch({
        status: "COMPLETED",
        score: makeScore({
          overs: null,
          total: null,
          wickets: null,
          homeScore: 294,
          awayScore: 292,
          result: "India won by 2 runs",
        }),
      })
    );

    expect(html).toContain("IND 294");
    expect(html).toContain("AUS 292");
    expect(html).toContain("India won by 2 runs");
  });
});

import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import {
  LiveSlide,
  ResultSlide,
  UpcomingSlide,
} from "@/components/home/SportsSpotlightCarousel";
import { makeInnings, makeMatch, makeScore } from "./cricketTestData";

const CAROUSEL_SOURCE = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/home/SportsSpotlightCarousel.tsx"),
  "utf8"
);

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
  "overs n/a",
];

function assertNoPlaceholders(html: string) {
  for (const placeholder of UI_PLACEHOLDERS) {
    expect(html, `placeholder leaked: ${placeholder}`).not.toContain(placeholder);
  }
}

describe("Phase 5 Sports Spotlight status-specific match cards", () => {
  it("uses one bounded card height, truncates long names and keeps navy/cyan identity", () => {
    expect(CAROUSEL_SOURCE).toContain("h-[360px]");
    expect(CAROUSEL_SOURCE).toContain("sm:h-[368px]");
    expect(CAROUSEL_SOURCE).toContain("overflow-hidden");
    expect(CAROUSEL_SOURCE).toContain("truncate");
    expect(CAROUSEL_SOURCE).toContain("#080D18");
    expect(CAROUSEL_SOURCE).toContain("#38BDF8");
    expect(CAROUSEL_SOURCE).toContain("SlideShell");
    expect(CAROUSEL_SOURCE).toContain("function TeamRow");
    expect(CAROUSEL_SOURCE).toContain("title={name}");
  });

  it("keeps accessible controls, touch targets, shared rotation and existing match routes", () => {
    expect(CAROUSEL_SOURCE).toContain("min-h-[44px] min-w-[44px]");
    expect(CAROUSEL_SOURCE).toContain("min-h-[44px] items-center gap-1");
    expect(CAROUSEL_SOURCE).toContain("min-h-[36px] min-w-[22px]");
    expect(CAROUSEL_SOURCE).toContain('data-testid="sports-spotlight-live-badge"');
    expect(CAROUSEL_SOURCE).toContain('data-testid="sports-spotlight-live-score"');
    expect(CAROUSEL_SOURCE).toContain('data-testid="sports-spotlight-open-live"');
    expect(CAROUSEL_SOURCE).toContain('data-testid="sports-spotlight-open-match"');
    expect(CAROUSEL_SOURCE).toContain('data-testid="sports-spotlight-open-result"');
    expect(CAROUSEL_SOURCE).toContain(
      'href={`${CRICKET_CENTRE_PATH}/${encodeURIComponent(match.id)}`}'
    );
    expect(CAROUSEL_SOURCE).toContain("useAuthoritativeRotation({");
    expect(CAROUSEL_SOURCE).toContain("<CarouselProgressBar");
  });

  it("LiveSlide prioritises the verified score and uses an honest awaiting state when absent", () => {
    const missing = renderToStaticMarkup(
      <LiveSlide
        slide={{
          kind: "live",
          key: "live:m",
          match: makeMatch({
            score: null,
            series: null,
            primaryProvider: null,
            innings: [],
          }),
          stale: false,
        }}
        index={0}
        total={1}
        status={null}
      />
    );

    assertNoPlaceholders(missing);
    expect(missing).toContain('data-testid="sports-spotlight-live-badge"');
    expect(missing).toContain('data-testid="sports-spotlight-live-score-unavailable"');
    expect(missing).toContain("Awaiting verified score update");
    expect(missing).not.toContain("Batter");
    expect(missing).not.toContain("Bowler");
    expect(missing).toContain('data-testid="sports-spotlight-open-live"');

    const scored = renderToStaticMarkup(
      <LiveSlide
        slide={{
          kind: "live",
          key: "live:m",
          match: makeMatch({
            score: makeScore({ total: 210, wickets: 4, overs: "12.3" }),
            innings: [
              makeInnings({ teamName: "India", runs: 210, wickets: 4, overs: "12.3" }),
            ],
          }),
          stale: false,
        }}
        index={0}
        total={1}
        status={{ fetchedAt: "2026-12-14T10:00:00Z" }}
      />
    );

    assertNoPlaceholders(scored);
    expect(scored).toContain('data-testid="sports-spotlight-live-score"');
    expect(scored).toContain("210/4");
    expect(scored).toContain("Updated");
    expect(scored).not.toContain("sports-spotlight-live-score-unavailable");

    const stale = renderToStaticMarkup(
      <LiveSlide
        slide={{
          kind: "live",
          key: "live:m",
          match: makeMatch({ score: null, innings: [] }),
          stale: true,
        }}
        index={0}
        total={1}
        status={null}
      />
    );
    expect(stale).toContain("Stale live");
    expect(stale).not.toContain("ep-live-dot");
  });

  it("LiveSlide omits incomplete player names and never renders a dash for missing bowler runs", () => {
    const html = renderToStaticMarkup(
      <LiveSlide
        slide={{
          kind: "live",
          key: "live:m",
          match: makeMatch({
            score: null,
            innings: [
              makeInnings({
                teamName: "India",
                batting: [
                  {
                    player: "",
                    runs: 10,
                    balls: 5,
                    strikeRate: "200.00",
                    fours: 1,
                    sixes: 1,
                    dismissal: "not out",
                  },
                ],
                bowling: [
                  {
                    player: "Verified Bowler",
                    overs: "3.0",
                    maidens: 0,
                    runs: null as unknown as number,
                    wickets: 2,
                    economy: null,
                    wides: null,
                    noBalls: null,
                  },
                ],
              }),
            ],
          }),
          stale: false,
        }}
        index={0}
        total={1}
        status={null}
      />
    );

    assertNoPlaceholders(html);
    expect(html).toContain("Verified Bowler 2 wkts (3.0 ov)");
    expect(html).not.toContain("–");
    expect(html).not.toContain("Bowler<");
  });

  it("UpcomingSlide is schedule-first, handles overdue honestly and omits missing timestamps", () => {
    const missing = renderToStaticMarkup(
      <UpcomingSlide
        slide={{
          kind: "upcoming",
          key: "upcoming:m",
          match: makeMatch({
            status: "SCHEDULED",
            scheduledAt: null,
            actualStartAt: null,
            venueTimezone: null,
            venue: null,
            score: null,
          }),
          featured: true,
        }}
        index={0}
        total={1}
      />
    );

    assertNoPlaceholders(missing);
    expect(missing).toContain("Featured upcoming");
    expect(missing).not.toContain('role="timer"');
    expect(missing).toContain('data-testid="sports-spotlight-open-match"');

    const scheduled = renderToStaticMarkup(
      <UpcomingSlide
        slide={{
          kind: "upcoming",
          key: "upcoming:m",
          match: makeMatch({
            status: "SCHEDULED",
            scheduledAt: "2099-12-14T13:30:00Z",
            score: null,
          }),
          featured: false,
        }}
        index={0}
        total={1}
      />
    );

    assertNoPlaceholders(scheduled);
    expect(scheduled).toContain('role="timer"');
    expect(scheduled).toContain("Scheduled");
    expect(scheduled).toContain("IST");

    const overdue = renderToStaticMarkup(
      <UpcomingSlide
        slide={{
          kind: "upcoming",
          key: "upcoming:overdue",
          match: makeMatch({
            status: "SCHEDULED",
            overdue: true,
            scheduledAt: "2026-12-17T00:30:00Z",
            score: null,
          }),
          featured: false,
        }}
        index={0}
        total={1}
      />
    );
    expect(overdue).toContain("Awaiting provider update");
  });

  it("ResultSlide emphasises the verified winner, omits absent summaries and keeps long names intact", () => {
    const missing = renderToStaticMarkup(
      <ResultSlide
        slide={{
          kind: "result",
          key: "result:m",
          match: makeMatch({
            status: "COMPLETED",
            score: null,
            series: null,
            scheduledAt: null,
          }),
        }}
        index={0}
        total={1}
      />
    );

    assertNoPlaceholders(missing);
    expect(missing).toContain("Result");
    expect(missing).toContain('data-testid="sports-spotlight-open-result"');

    const verified = renderToStaticMarkup(
      <ResultSlide
        slide={{
          kind: "result",
          key: "result:m",
          match: makeMatch({
            status: "COMPLETED",
            teams: [
              { name: "India", shortName: "IND", color: null },
              { name: "Australia", shortName: "AUS", color: null },
            ],
            score: makeScore({
              result: "Australia won by 5 wickets",
              total: 210,
              wickets: 4,
            }),
          }),
        }}
        index={0}
        total={1}
      />
    );

    assertNoPlaceholders(verified);
    expect(verified).toContain("Australia won");
    expect(verified).toContain('data-testid="sports-spotlight-result-text"');
    expect(verified).toContain("Australia won by 5 wickets");
    // Winner emphasis belongs to the winning team row, not blindly team index 0.
    expect(verified).toMatch(
      /data-testid="sports-spotlight-team-row-1"[^>]*border-\[#38BDF8\]\/30/
    );
    expect(verified).not.toMatch(
      /data-testid="sports-spotlight-team-row-0"[^>]*border-\[#38BDF8\]\/30/
    );

    const longName =
      "United States of America Women National Cricket Development XI";
    const longHtml = renderToStaticMarkup(
      <ResultSlide
        slide={{
          kind: "result",
          key: "result:long",
          match: makeMatch({
            status: "COMPLETED",
            teams: [
              { name: longName, shortName: null, color: null },
              { name: "Australia", shortName: "AUS", color: null },
            ],
            score: makeScore({ result: `${longName} won by 2 runs` }),
          }),
        }}
        index={0}
        total={1}
      />
    );
    expect(longHtml).toContain(`title="${longName}"`);
    expect(longHtml).toContain("truncate");
  });
});

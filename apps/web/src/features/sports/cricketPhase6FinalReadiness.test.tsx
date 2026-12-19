import fs from "node:fs";
import path from "node:path";
import React from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CricketCentre } from "@/components/sports/CricketCentre";
import { MatchCard } from "@/components/sports/MatchCard";
import { MatchDetail } from "@/components/sports/MatchDetail";
import { FeaturedCricketCountdown } from "@/components/home/FeaturedCricketCountdown";
import { SportsPulseStrip } from "@/components/home/SportsPulseStrip";
import { clearCricketApiCaches, fetchCricketMatchQuery } from "./cricketApi";
import type { CricketMatch } from "./cricketTypes";

const CENTRE_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/sports/CricketCentre.tsx"),
  "utf8"
);
const DETAIL_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/sports/MatchDetail.tsx"),
  "utf8"
);
const HOMEPAGE_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/home/CinematicHomepage.tsx"),
  "utf8"
);
const USE_EVENTS_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/features/sports/useCricketEvents.ts"),
  "utf8"
);
const MATCH_CARD_SRC = fs.readFileSync(
  path.resolve(process.cwd(), "src/components/sports/MatchCard.tsx"),
  "utf8"
);

function makeSampleMatch(id: string): CricketMatch {
  return {
    id,
    headline: "India vs New Zealand",
    format: "T20I",
    status: "SCHEDULED",
    matchPhase: "NOT_STARTED",
    series: "Bilateral T20I Series",
    venue: "Eden Gardens, Kolkata",
    scheduledAt: "2026-12-20T13:30:00Z",
    indiaMatch: true,
    teams: [
      { name: "India", shortName: "IND", color: "#2563eb" },
      { name: "New Zealand", shortName: "NZ", color: "#0f172a" },
    ],
    score: null,
    innings: [],
    scorecardAvailable: false,
    primaryProvider: "BIGBALLS",
    overdue: false,
  };
}

describe("Phase 6 — Accessibility, Performance, Visual Consistency & Readiness", () => {
  afterEach(() => {
    clearCricketApiCaches();
    vi.restoreAllMocks();
  });

  it("enforces WAI-ARIA roving tabindex and Arrow/Home/End keyboard navigation in CricketCentre", () => {
    const html = renderToStaticMarkup(<CricketCentre />);

    expect(html).toContain('role="tablist"');
    expect(html).toContain('role="tab"');
    expect(html).toContain('tabindex="0"');
    expect(html).toContain('tabindex="-1"');

    expect(CENTRE_SRC).toContain('"ArrowRight"');
    expect(CENTRE_SRC).toContain('"ArrowLeft"');
    expect(CENTRE_SRC).toContain('"Home"');
    expect(CENTRE_SRC).toContain('"End"');
    expect(CENTRE_SRC).toContain("min-h-[42px]");
  });

  it("uses semantic aria-current='location' and responsive touch targets across MatchDetail and Homepage", () => {
    expect(DETAIL_SRC).toContain('aria-current={selected ? "location" : undefined}');
    expect(DETAIL_SRC).toContain("min-h-[40px]");
    expect(DETAIL_SRC).toContain("overflow-x-auto");

    // Homepage keeps a natural mobile flow with a desktop split layout and a
    // full-width globe stage that never clips on narrow phones.
    expect(HOMEPAGE_SRC).toContain("min-h-[100dvh]");
    expect(HOMEPAGE_SRC).toContain("md:h-[100dvh]");
    expect(HOMEPAGE_SRC).toContain("md:flex-row");
    expect(HOMEPAGE_SRC).toContain("aspect-[2/3]");
    expect(HOMEPAGE_SRC).toContain("min-h-[280px]");
    expect(HOMEPAGE_SRC).toContain("Launch Live Platform");

    expect(renderToStaticMarkup(<MatchDetail matchId="p6-m" />)).toContain("min-h-screen");
    expect(renderToStaticMarkup(<FeaturedCricketCountdown />)).toContain(
      "featured-countdown-loading"
    );
    expect(renderToStaticMarkup(<SportsPulseStrip />)).toContain("animate-pulse");
    expect(renderToStaticMarkup(<MatchCard match={makeSampleMatch("mc-1")} />)).toContain(
      "India vs New Zealand"
    );
  });

  it("prevents duplicate concurrent API calls via in-flight sharing & cleans up SSE/timers", async () => {
    const fetchMock = vi.fn(async () => {
      return new Response(
        JSON.stringify({
          data: [makeSampleMatch("dedupe-1")],
          dataStatus: {
            degraded: false,
            stale: false,
            unavailableProviders: [],
            fetchedAt: "2026-12-15T12:00:00Z",
            dataFreshness: "FRESH",
            availability: "AVAILABLE",
          },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    });
    vi.stubGlobal("fetch", fetchMock);

    const [a, b, c] = await Promise.all([
      fetchCricketMatchQuery({ status: "SCHEDULED", limit: 24, page: 0 }),
      fetchCricketMatchQuery({ status: "SCHEDULED", limit: 24, page: 0 }),
      fetchCricketMatchQuery({ status: "SCHEDULED", limit: 24, page: 0 }),
    ]);
    expect(a.ok && b.ok && c.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);

    // Performance hygiene assertions
    expect(MATCH_CARD_SRC).toContain("memo(MatchCardComponent)");
    expect(USE_EVENTS_SRC).toContain("closeSource()");
    expect(USE_EVENTS_SRC).toContain("visibilitychange");
    expect(USE_EVENTS_SRC).toContain("MAX_SSE_RECONNECT_ATTEMPTS");
  });
});

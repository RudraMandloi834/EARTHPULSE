import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import { renderToStaticMarkup } from "react-dom/server";
import { CricketCentre } from "./CricketCentre";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

const NON_CRICKET_TERMS = [
  "Football",
  "Basketball",
  "Tennis",
  "Baseball",
  "Ice Hockey",
  "Boxing",
  "Formula 1",
  "All Sports",
  "multi-sport",
  "Coming Soon",
];

describe("Cricket Centre Phase 6 — cricket-only intelligence centre", () => {
  const source = readSource("src/components/sports/CricketCentre.tsx");

  it("loads only the real cricket collections and competition discovery", () => {
    expect(source).toContain("fetchCricketLive");
    expect(source).toContain('fetchCricketMatches("SCHEDULED"');
    expect(source).toContain('fetchCricketMatches("COMPLETED"');
    expect(source).toContain("fetchCricketCompetitions");
    expect(source).toContain("filterCricketMatches");
    expect(source).not.toContain("cricketFixtures");
    expect(source).not.toContain("CRICKET_MATCHES");
    expect(source).not.toContain("DEMO");
  });

  it("renders a genuine four-tab collection navigation with accessible tablist semantics", () => {
    const html = renderToStaticMarkup(<CricketCentre />);

    expect(html).toContain("cricket-primary-nav");
    expect(html).toContain('role="tablist"');
    expect(html).toContain('role="tab"');
    expect(html).toContain('aria-label="Match collections"');
    expect(html).toContain('aria-selected="true"');
    expect(html).toContain("Live");
    expect(html).toContain("Upcoming");
    expect(html).toContain("Results");
    expect(html).toContain("Series");
    expect(html).toContain("cricket-tab-live");
    expect(html).toContain("cricket-tab-upcoming");
    expect(html).toContain("cricket-tab-results");
    expect(html).toContain("cricket-tab-series");
    expect(html).not.toContain("cricket-tab-overview");
  });

  it("does not render or reference any other sport, selector or coming-soon module", () => {
    const html = renderToStaticMarkup(<CricketCentre />);

    for (const term of NON_CRICKET_TERMS) {
      expect(html).not.toContain(term);
      expect(source).not.toContain(term);
    }
    expect(source).not.toContain("sportSelector");
    expect(source).not.toContain("SportSelector");
    expect(source).not.toContain("ALL_SPORTS");
  });

  it("removes the oversized hero copy, image attribution and provider labels", () => {
    const html = renderToStaticMarkup(<CricketCentre />);

    expect(html).toContain("Cricket. Beyond the Score.");
    expect(html).not.toContain("Cricket, in real time.");
    expect(html).not.toContain("Synchronised");
    expect(html).not.toContain("cricket-stadium-floodlights.jpg");
    expect(html).not.toContain("CC BY-SA 4.0");
    expect(html).not.toContain("Javs1233");
    expect(source).not.toContain("next/image");
    expect(source).not.toContain("getProviderLabel");
    expect(html).not.toContain("Big Balls");
    expect(html).not.toContain("Highlightly");
  });

  it("renders real-data discovery filters with URL persistence and clear-all", () => {
    const html = renderToStaticMarkup(<CricketCentre />);

    expect(html).toContain("cricket-filters");
    expect(html).toContain("cricket-filter-search");
    expect(html).toContain("cricket-filter-format");
    expect(html).toContain("cricket-filter-from");
    expect(html).toContain("cricket-filter-to");
    expect(html).toContain("cricket-filter-series");
    expect(html).toContain("cricket-filter-venue");
    expect(html).toContain("cricket-filter-india");
    expect(source).toContain("cricketFiltersToSearchParams");
    expect(source).toContain("cricketFiltersFromSearchParams");
    expect(source).toContain("window.history.replaceState");
    expect(source).toContain("cricket-filter-clear");
    expect(source).toContain("cricket-filter-chip-");
  });

  it("supports real server-driven pagination beyond the initial 50 matches", () => {
    expect(source).toContain("SERVER_PAGE_SIZE");
    expect(source).toContain("PaginationBar");
    expect(source).toContain("cricket-upcoming-pagination");
    expect(source).toContain("cricket-results-pagination");
  });

  it("shows a loading skeleton before any cached data is available", () => {
    const html = renderToStaticMarkup(<CricketCentre />);

    expect(html).toContain("cricket-loading-skeleton");
    expect(source).toContain("showSkeleton");
  });

  it("renders honest stale, degraded, empty and error states without provider names", () => {
    expect(source).toContain("combinedStatus.stale");
    expect(source).toContain("combinedStatus.unavailableProviders");
    expect(source).toContain("cricket-empty-state");
    expect(source).toContain("cricket-fatal-error");
    expect(source).toContain("cricket-tab-error");
    expect(source).toContain("describeCricketFailure");
    expect(source).not.toContain("Unavailable right now:");
  });

  it("keeps failed collections at their last known good values", () => {
    expect(source).toContain("live: liveRes.ok ? liveRes.response.data : previous.live");
    expect(source).toContain(
      "upcoming: upcomingRes.ok ? upcomingRes.response.data : previous.upcoming"
    );
    expect(source).toContain(
      "results: resultsRes.ok ? resultsRes.response.data : previous.results"
    );
    expect(source).toContain(
      "competitions: competitionsRes.ok ? competitionsRes.response.data : previous.competitions"
    );
  });

  it("subscribes once to SSE and bounds reconnect plus polling fallback", () => {
    expect(source).toContain("useCricketEvents");
    expect(source).toContain("applyCricketEventToBuckets");
    expect(source).toContain("MAX_SSE_FALLBACK_POLLS");
    expect(source).toContain("fallbackPollCountRef");
    expect(source).toContain("fallbackExhausted");
    expect(source).not.toContain("setInterval(() => {\n      void fetchCricket");
  });

  it("loads competition standings only for verified backend-available rows and lets users open series matches", () => {
    expect(source).toContain("fetchCricketStandings");
    expect(source).toContain("hasVerifiedStandings");
    expect(source).toContain("cricket-series-matches-btn-");
    expect(source).toContain("cricket-series-verified-standings");
    expect(source).toContain("stripHlPrefix");
    expect(source).not.toContain("points: 0");
  });

  it("provides responsive layout, reduced motion and accessible touch targets", () => {
    expect(source).toContain("grid-cols-1 gap-4 md:grid-cols-2 xl:grid-cols-3");
    expect(source).toContain("overflow-x-auto");
    expect(source).toContain("min-h-[44px]");
    expect(source).toContain("motion-reduce:");
    expect(source).toContain('aria-live="polite"');
    expect(source).toContain("focus-visible:ring-2");
    expect(source).toContain("aria-pressed={filters.indiaOnly}");
  });
});

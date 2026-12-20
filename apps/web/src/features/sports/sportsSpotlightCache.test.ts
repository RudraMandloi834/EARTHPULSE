import { afterEach, describe, expect, it, vi } from "vitest";
import type { CricketDataStatus, CricketMatch } from "./cricketTypes";
import type { SportsSpotlightFeedResponse } from "./sportsIntelligenceTypes";
import {
  clearSportsSpotlightSnapshotsForTest,
  readSportsCricketSnapshot,
  readSportsFeedSnapshot,
  SPORTS_SNAPSHOT_STALE_AFTER_MS,
  SPORTS_SNAPSHOT_TTL_MS,
  writeSportsCricketSnapshot,
  writeSportsFeedSnapshot,
} from "./sportsSpotlightCache";

function match(id: string): CricketMatch {
  return {
    id,
    headline: "Team A vs Team B",
    teams: [],
    format: "T20I",
    series: "Series",
    venue: "Ground",
    scheduledAt: "2026-12-20T12:00:00Z",
    status: "LIVE",
    score: null,
    innings: [],
    scorecardAvailable: false,
    primaryProvider: null,
    matchPhase: "LIVE",
  } as CricketMatch;
}

function feed(): SportsSpotlightFeedResponse {
  return {
    status: "OK",
    generatedAt: "2026-12-20T12:00:00Z",
    cacheState: "FRESH",
    items: [
      {
        type: "BREAKING_NEWS",
        key: "news:1",
        sport: "CRICKET",
        sportLabel: "Cricket",
        eventGroupKey: null,
        score: 1,
        rankReasons: ["BREAKING"],
        match: null,
        news: {
          id: "news-1",
          title: "Verified headline",
          summary: "Summary",
          url: "https://example.com/story",
          imageUrl: null,
          sourceName: "Example",
          publisherDomain: "example.com",
          publishedAt: "2026-12-20T11:59:00Z",
          collectedAt: "2026-12-20T11:59:30Z",
          publishedAtConfidence: "EXACT",
          sportTopic: "CRICKET",
          sportTopicLabel: "Cricket",
          isBreaking: true,
          breakingNewsState: "BREAKING",
          corroborationCount: 2,
          corroborationStrength: "STRONG",
          publisherReliabilityScore: 80,
          eventImpactScore: 0.5,
          factualScore: 0.8,
        },
        stale: false,
        winnerLabel: null,
        competition: null,
        venue: null,
        startTime: null,
        whyItMatters: null,
      },
    ],
    meta: null,
  };
}

const status: CricketDataStatus = {
  degraded: false,
  stale: false,
  unavailableProviders: [],
  fetchedAt: "2026-12-20T12:00:00Z",
  dataFreshness: "FRESH",
  availability: "AVAILABLE",
};

afterEach(() => {
  clearSportsSpotlightSnapshotsForTest();
  vi.unstubAllGlobals();
});

describe("Sports Spotlight snapshot cache", () => {
  it("restores a last-good sports feed and marks it stale after the freshness window", () => {
    const now = 1_000_000;
    writeSportsFeedSnapshot(feed(), now);
    const fresh = readSportsFeedSnapshot(now + 10_000);
    expect(fresh?.feed.items[0]?.news?.title).toBe("Verified headline");
    expect(fresh?.stale).toBe(false);

    const stale = readSportsFeedSnapshot(now + SPORTS_SNAPSHOT_STALE_AFTER_MS + 1);
    expect(stale?.stale).toBe(true);
  });

  it("drops expired snapshots instead of reviving old content forever", () => {
    const now = 1_000_000;
    writeSportsFeedSnapshot(feed(), now);
    expect(readSportsFeedSnapshot(now + SPORTS_SNAPSHOT_TTL_MS + 1)).toBeNull();
  });

  it("never persists an empty feed or empty cricket payload", () => {
    writeSportsFeedSnapshot({ ...feed(), items: [] }, 1_000);
    expect(readSportsFeedSnapshot(2_000)).toBeNull();

    writeSportsCricketSnapshot(
      {
        liveMatches: [],
        upcomingMatches: [],
        recentResults: [],
        featuredMatch: null,
        dataStatus: status,
      },
      1_000
    );
    expect(readSportsCricketSnapshot(2_000)).toBeNull();
  });

  it("restores cricket collections and marks restored data stale honestly", () => {
    const now = 2_000_000;
    writeSportsCricketSnapshot(
      {
        liveMatches: [match("m-1")],
        upcomingMatches: [],
        recentResults: [],
        featuredMatch: null,
        dataStatus: status,
      },
      now
    );
    const restored = readSportsCricketSnapshot(now + 5_000);
    expect(restored?.liveMatches[0]?.id).toBe("m-1");
    expect(restored?.stale).toBe(false);
    expect(restored?.dataStatus?.stale).toBe(false);

    const stale = readSportsCricketSnapshot(now + SPORTS_SNAPSHOT_STALE_AFTER_MS + 100);
    expect(stale?.stale).toBe(true);
    expect(stale?.dataStatus?.stale).toBe(true);
    expect(stale?.dataStatus?.dataFreshness).toBe("STALE");
  });

  it("ignores corrupt stored JSON and malformed matches", () => {
    vi.stubGlobal("window", {
      sessionStorage: {
        getItem: () => "{bad json",
        setItem: () => undefined,
        removeItem: () => undefined,
      },
    });
    expect(readSportsFeedSnapshot(1_000)).toBeNull();
    expect(readSportsCricketSnapshot(1_000)).toBeNull();
  });
});

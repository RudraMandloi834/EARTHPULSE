import { describe, expect, it } from "vitest";
import type { PersonalizedArticleDto } from "@/lib/api";
import {
  buildSportsSpotlightSlides,
  featuredToCricketMatch,
  isCricketNewsArticle,
  isSportsNewsArticle,
  resolveResultWinnerLabel,
  selectSportsSpotlightNews,
  slideAnnouncementLabel,
} from "./cricketSpotlight";
import type { CricketFeaturedMatch } from "./cricketTypes";
import { makeMatch, makeScore } from "./cricketTestData";

const NOW_MS = Date.parse("2026-12-16T12:00:00Z");

function makeArticle(overrides: Partial<PersonalizedArticleDto> = {}): PersonalizedArticleDto {
  return {
    id: "art-1",
    title: "India seal series with dominant bowling display",
    summary: "The bowling unit restricted the hosts under the lights.",
    canonicalUrl: "https://example.com/cricket/story",
    publisherDomain: "example.com",
    publisherName: "Example Sports",
    provider: "earthpulse-rss",
    publishedAt: "2026-12-16T09:00:00Z",
    publishedAtConfidence: "EXACT",
    collectedAt: "2026-12-16T09:30:00Z",
    sourceName: "Sports",
    language: "en",
    primaryCategory: "SPORTS",
    primaryCategoryDisplayName: "Sports",
    country: "India",
    countryCode: "IN",
    stateProvince: null,
    city: null,
    latitude: null,
    longitude: null,
    geographicScope: "NATIONAL",
    corroborationCount: 1,
    corroborationStrength: "DEVELOPING",
    publisherReliabilityScore: 80,
    breakingNewsState: "STABLE",
    isBreaking: false,
    clusterId: "cluster-art-1",
    clusterTitle: "India seal series",
    clusterEvolutionState: "STABLE",
    eventImpactScore: 40,
    deduplicatedWireCount: 1,
    relatedPublisherDomains: ["example.com"],
    factualScore: 0.7,
    personalizationBoost: 0,
    personalizedScore: 0.7,
    matchedInterests: [],
    matchedCategories: [],
    matchedRegions: [],
    relevanceReasons: [],
    ...overrides,
  } as PersonalizedArticleDto;
}

function makeFeatured(overrides: Partial<CricketFeaturedMatch> = {}): CricketFeaturedMatch {
  return {
    matchId: "featured-sl-ind",
    homeTeam: { id: "team-lk", name: "Sri Lanka", shortName: "SL", color: "#1f4e79", logoUrl: null },
    awayTeam: { id: "team-in", name: "India", shortName: "IND", color: "#1c5fae", logoUrl: null },
    format: "ODI",
    seriesName: "Sri Lanka tour of India",
    seriesId: null,
    seriesSeason: null,
    venue: "M Chinnaswamy Stadium, Bengaluru",
    scheduledAtUtc: "2026-12-17T13:30:00Z",
    displayTimezone: "Asia/Kolkata",
    displayTimezoneLabel: "IST",
    matchStatus: "SCHEDULED",
    matchPhase: "NOT_STARTED",
    lifecycleState: "UPCOMING",
    ranking: {
      tier: "INDIA_SENIOR_INTERNATIONAL",
      tierWeight: 100,
      timingBonus: 9,
      score: 109,
      explanation: "India senior international — verified SCHEDULED",
    },
    ...overrides,
  };
}

describe("Sports Spotlight selection (verified data only)", () => {
  it("classifies sports and cricket news from supplied taxonomy/keywords only", () => {
    expect(isSportsNewsArticle(makeArticle())).toBe(true);
    expect(isCricketNewsArticle(makeArticle())).toBe(true);
    expect(
      isCricketNewsArticle(
        makeArticle({
          title: "Municipal body approves new metro line",
          summary: "Infrastructure board clears the corridor.",
          primaryCategory: "ENERGY_INFRASTRUCTURE",
          primaryCategoryDisplayName: "Energy & Infrastructure",
        })
      )
    ).toBe(false);
    // A SPORTS category without cricket vocabulary is a sports update, not cricket news.
    expect(
      isCricketNewsArticle(
        makeArticle({
          title: "League final moved to a new weekend",
          summary: "The governing body confirmed the schedule change.",
        })
      )
    ).toBe(false);
  });

  it("never invents a winner that the provider result text does not name", () => {
    const named = makeMatch({
      teams: [
        { name: "India", shortName: "IND", color: "#3B82F6" },
        { name: "Australia", shortName: "AUS", color: "#38BDF8" },
      ],
      score: makeScore({ result: "India won by 20 runs" }),
    });
    expect(resolveResultWinnerLabel(named)).toBe("India");

    const ambiguous = makeMatch({ score: makeScore({ result: "Match tied" }) });
    expect(resolveResultWinnerLabel(ambiguous)).toBeNull();
    expect(resolveResultWinnerLabel(makeMatch({ score: null }))).toBeNull();
  });

  it("drops repeated news stories and unsafe links", () => {
    const articles = [
      makeArticle({ id: "a1", clusterId: "c1" }),
      makeArticle({ id: "a1-wire", clusterId: "c1", title: "Duplicate wire copy" }),
      makeArticle({ id: "a2", clusterId: "c2", canonicalUrl: "javascript:alert(1)" }),
      makeArticle({ id: "a3", clusterId: "c3", title: "Second genuine story" }),
    ];
    const picked = selectSportsSpotlightNews(articles, 3);
    expect(picked.map((a) => a.id)).toEqual(["a1", "a3"]);
  });

  it("orders slides by smart priority: live > upcoming > news > results", () => {
    const live = makeMatch({ id: "live-1", status: "LIVE" });
    const upcoming = makeMatch({
      id: "up-1",
      status: "SCHEDULED",
      scheduledAt: "2026-12-17T13:30:00Z",
    });
    const result = makeMatch({
      id: "res-1",
      status: "COMPLETED",
      score: makeScore({ total: 180, result: "India won by 5 wickets" }),
    });

    const slides = buildSportsSpotlightSlides({
      liveMatches: [live],
      upcomingMatches: [upcoming],
      recentResults: [result],
      articles: [makeArticle()],
      nowMs: NOW_MS,
    });

    expect(slides.map((s) => s.kind)).toEqual(["live", "upcoming", "news", "result"]);
  });

  it("never repeats the same match id across live/upcoming/result slides", () => {
    const live = makeMatch({ id: "dup-1", status: "LIVE" });
    const slides = buildSportsSpotlightSlides({
      liveMatches: [live],
      upcomingMatches: [makeMatch({ id: "dup-1", status: "SCHEDULED", scheduledAt: "2026-12-17T13:30:00Z" })],
      recentResults: [makeMatch({ id: "dup-1", status: "COMPLETED" })],
      nowMs: NOW_MS,
    });
    expect(slides).toHaveLength(1);
    expect(slides[0]!.kind).toBe("live");
  });

  it("never badges a stale envelope as LIVE", () => {
    const slides = buildSportsSpotlightSlides({
      liveMatches: [makeMatch({ id: "live-1", status: "LIVE" })],
      nowMs: NOW_MS,
      stale: true,
    });
    const first = slides[0]!;
    expect(first.kind).toBe("live");
    if (first.kind === "live") {
      expect(first.stale).toBe(true);
    }
  });

  it("never places stale or unverified active matches in live slides", () => {
    const slides = buildSportsSpotlightSlides({
      liveMatches: [
        makeMatch({
          id: "stale-aus-nz",
          status: "STUMPS",
          statusVerification: "STALE",
          scheduledAt: "2026-12-17T00:30:00Z",
        }),
        makeMatch({ id: "unverified", status: "LIVE", statusVerification: "UNVERIFIED" }),
        makeMatch({ id: "confirmed", status: "LIVE", statusVerification: "CONFIRMED" }),
      ],
      nowMs: NOW_MS,
    });

    expect(slides.map((slide) => slide.key)).toEqual(["live:confirmed"]);
  });

  it("excludes overdue scheduled fixtures from the upcoming slides", () => {
    const slides = buildSportsSpotlightSlides({
      upcomingMatches: [
        makeMatch({ id: "past-scheduled", status: "SCHEDULED", scheduledAt: "2026-12-15T13:30:00Z" }),
      ],
      nowMs: NOW_MS,
    });
    expect(slides).toEqual([]);
  });

  it("leads upcoming slides with the backend featured fixture when it is scheduled", () => {
    const slides = buildSportsSpotlightSlides({
      featuredMatch: makeFeatured(),
      upcomingMatches: [makeMatch({ id: "up-1", status: "SCHEDULED", scheduledAt: "2026-12-18T13:30:00Z" })],
      nowMs: NOW_MS,
    });
    const first = slides[0]!;
    expect(first.kind).toBe("upcoming");
    if (first.kind === "upcoming") {
      expect(first.featured).toBe(true);
      expect(first.match.id).toBe("featured-sl-ind");
    }
  });

  it("maps the featured payload without inventing a score or result", () => {
    const match = featuredToCricketMatch(makeFeatured());
    expect(match?.id).toBe("featured-sl-ind");
    expect(match?.score).toBeNull();
    expect(match?.innings).toEqual([]);
    expect(match?.scorecardAvailable).toBe(false);
    expect(featuredToCricketMatch(null)).toBeNull();
  });

  it("produces a human-readable announcement for each slide kind", () => {
    const slides = buildSportsSpotlightSlides({
      liveMatches: [makeMatch({ id: "live-1", status: "LIVE" })],
      articles: [makeArticle()],
      nowMs: NOW_MS,
    });
    expect(slideAnnouncementLabel(slides[0])).toContain("Live match");
    expect(slideAnnouncementLabel(slides.find((s) => s.kind === "news") ?? null)).toContain(
      "Sports news"
    );
    expect(slideAnnouncementLabel(null)).toBe("");
  });
});

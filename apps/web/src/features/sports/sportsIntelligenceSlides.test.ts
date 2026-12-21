import { describe, expect, it } from "vitest";
import {
  buildSportsIntelligenceSlides,
  createSportsSeenStore,
  isSafeSportsImageUrl,
  resolveSportsImageUrl,
  sportsArticleSessionKey,
  sportsSlideAnnouncementLabel,
} from "./sportsIntelligenceSlides";
import type {
  SportsNewsCard,
  SportsSpotlightFeedResponse,
  SportsSpotlightItem,
} from "./sportsIntelligenceTypes";
import type { CricketMatch } from "./cricketTypes";

const NOW = "2026-12-18T12:00:00Z";

function match(overrides: Partial<CricketMatch> = {}): CricketMatch {
  return {
    id: "m-1",
    headline: "India vs Australia",
    teams: [
      { name: "India", shortName: "IND", color: null },
      { name: "Australia", shortName: "AUS", color: null },
    ],
    format: "Test",
    series: "World Test Championship",
    venue: "Wankhede Stadium",
    scheduledAt: "2026-12-18T11:00:00Z",
    status: "LIVE",
    score: { overs: "42.3", total: 250, wickets: 4, result: null, homeScore: 250, awayScore: 240 },
    innings: [],
    scorecardAvailable: true,
    primaryProvider: null,
    matchPhase: "LIVE",
    ...overrides,
  };
}

function news(overrides: Partial<SportsNewsCard> = {}): SportsNewsCard {
  return {
    id: "a-1",
    title: "Cricket World Cup final postponed by rain",
    summary: "The match was delayed after heavy rain in the city.",
    url: "https://news.example.com/a-1",
    imageUrl: "https://cdn.example.com/photo.jpg",
    sourceName: "Example Sports Desk",
    publisherDomain: "news.example.com",
    publishedAt: NOW,
    collectedAt: NOW,
    publishedAtConfidence: "EXACT",
    sportTopic: "CRICKET",
    sportTopicLabel: "Cricket",
    isBreaking: true,
    breakingNewsState: "BREAKING",
    corroborationCount: 4,
    corroborationStrength: "STRONG",
    publisherReliabilityScore: 82,
    eventImpactScore: 0.7,
    clusterId: null,
    relatedPublisherDomains: ["news.example.com"],
    factualScore: 0.8,
    ...overrides,
  };
}

function item(overrides: Partial<SportsSpotlightItem> = {}): SportsSpotlightItem {
  return {
    type: "BREAKING_NEWS",
    key: "news:a-1",
    sport: "CRICKET",
    sportLabel: "Cricket",
    eventGroupKey: "title:event",
    score: 9.4,
    rankReasons: ["BREAKING"],
    match: null,
    news: news(),
    stale: false,
    winnerLabel: null,
    competition: null,
    venue: null,
    startTime: null,
    whyItMatters: "Important cricket development: covered by 4 independent publishers.",
    ...overrides,
  };
}

function feed(items: SportsSpotlightItem[]): SportsSpotlightFeedResponse {
  return {
    status: "OK",
    generatedAt: NOW,
    cacheState: "FRESH",
    items,
    meta: {
      verifiedSportsArticlesAvailable: items.length,
      newsConsidered: items.length,
      newsCardsIncluded: items.length,
      matchesIncluded: items.length,
      candidatesWindow: 60,
      cricketAvailable: true,
      notice: "Ranking uses verified evidence only.",
    },
  };
}

describe("sports intelligence slides", () => {
  it("maps every supported card type from the ranked backend feed", () => {
    const slides = buildSportsIntelligenceSlides(
      feed([
        item({ type: "BREAKING_NEWS", key: "news:a-1" }),
        item({
          type: "LIVE_MATCH",
          key: "live_match:m-1",
          match: match(),
          news: null,
          stale: true,
        }),
        item({
          type: "MATCH_RESULT",
          key: "match_result:m-2",
          match: match({ id: "m-2", status: "COMPLETED" }),
          news: null,
          winnerLabel: "India",
        }),
        item({
          type: "UPCOMING_MATCH",
          key: "upcoming_match:m-3",
          match: match({ id: "m-3", status: "SCHEDULED", scheduledAt: "2026-12-19T12:00:00Z" }),
          news: null,
        }),
        item({
          type: "TRENDING_STORY",
          key: "news:a-2",
          news: news({ id: "a-2", title: "Football title race tightens", isBreaking: false }),
        }),
      ])
    );

    expect(slides.map((slide) => slide.kind)).toEqual([
      "breaking",
      "live",
      "result",
      "upcoming",
      "trending",
    ]);
    // The backend ranking order is preserved verbatim.
    expect(slides[0]?.key).toBe("news:a-1");
  });

  it("keeps the stale flag of a live snapshot so it is never badged as updating", () => {
    const slides = buildSportsIntelligenceSlides(
      feed([
        item({
          type: "LIVE_MATCH",
          key: "live_match:m-1",
          match: match(),
          news: null,
          stale: true,
        }),
      ])
    );

    expect(slides[0]).toMatchObject({ kind: "live", stale: true });
  });

  it("omits live cards whose status was downgraded as stale or unverified", () => {
    const slides = buildSportsIntelligenceSlides(
      feed([
        item({
          type: "LIVE_MATCH",
          key: "live_match:stale-aus-nz",
          match: match({
            id: "stale-aus-nz",
            status: "UNKNOWN",
            matchPhase: "STUMPS",
            statusVerification: "STALE",
          }),
          news: null,
          stale: true,
        }),
        item({
          type: "LIVE_MATCH",
          key: "live_match:unverified",
          match: match({ id: "unverified", status: "LIVE", statusVerification: "UNVERIFIED" }),
          news: null,
        }),
        item({
          type: "LIVE_MATCH",
          key: "live_match:confirmed",
          match: match({ id: "confirmed", status: "LIVE", statusVerification: "CONFIRMED" }),
          news: null,
        }),
      ])
    );

    expect(slides.map((slide) => slide.key)).toEqual(["live_match:confirmed"]);
  });

  it("suppresses an article already shown in this session", () => {
    const store = createSportsSeenStore("test.seen");
    const sessionKey = sportsArticleSessionKey(news());
    store.mark(sessionKey);

    const slides = buildSportsIntelligenceSlides(
      feed([
        item({ type: "BREAKING_NEWS", key: "news:a-1" }),
        item({
          type: "TRENDING_STORY",
          key: "news:a-2",
          news: news({ id: "a-2", title: "Football title race tightens" }),
        }),
      ]),
      { seenStore: store }
    );

    expect(slides.map((slide) => slide.key)).toEqual(["news:a-2"]);
  });

  it("keeps the article on screen even after it was marked as seen", () => {
    const store = createSportsSeenStore("test.seen");
    const sessionKey = sportsArticleSessionKey(news());
    store.mark(sessionKey);

    const slides = buildSportsIntelligenceSlides(feed([item({ type: "BREAKING_NEWS" })]), {
      seenStore: store,
      keepSessionKeys: [sessionKey],
    });

    expect(slides.map((slide) => slide.key)).toEqual(["news:a-1"]);
  });

  it("falls back to the freshest article when every candidate was already shown", () => {
    const store = createSportsSeenStore("test.seen");
    store.mark(sportsArticleSessionKey(news({ id: "a-1" })));
    store.mark(sportsArticleSessionKey(news({ id: "a-2" })));

    const slides = buildSportsIntelligenceSlides(
      feed([
        item({
          type: "BREAKING_NEWS",
          key: "news:a-1",
          news: news({ id: "a-1", publishedAt: "2026-12-18T10:00:00Z" }),
        }),
        item({
          type: "TRENDING_STORY",
          key: "news:a-2",
          news: news({ id: "a-2", publishedAt: "2026-12-18T11:00:00Z" }),
        }),
      ]),
      { seenStore: store }
    );

    expect(slides).toHaveLength(1);
    expect(slides[0]?.key).toBe("news:a-2");
  });

  it("rejects unsafe image URLs and resolves a missing image to null", () => {
    expect(isSafeSportsImageUrl("https://cdn.example.com/a.jpg")).toBe(true);
    expect(isSafeSportsImageUrl("http://cdn.example.com/a.jpg")).toBe(true);
    expect(isSafeSportsImageUrl("javascript:alert(1)")).toBe(false);
    expect(isSafeSportsImageUrl("//cdn.example.com/a.jpg")).toBe(false);
    expect(isSafeSportsImageUrl("")).toBe(false);
    expect(isSafeSportsImageUrl(null)).toBe(false);

    expect(resolveSportsImageUrl(news())).toBe("https://cdn.example.com/photo.jpg");
    expect(resolveSportsImageUrl(news({ imageUrl: null }))).toBeNull();
    expect(resolveSportsImageUrl(news({ imageUrl: "javascript:alert(1)" }))).toBeNull();
    expect(resolveSportsImageUrl(null)).toBeNull();
  });

  it("drops an unusable image URL instead of rendering it", () => {
    const slides = buildSportsIntelligenceSlides(
      feed([item({ news: news({ imageUrl: "data:text/html;base64,PHNjcmlwdD4=" }) })])
    );

    expect(slides[0]).toMatchObject({ kind: "breaking" });
    expect((slides[0] as { news: SportsNewsCard }).news.imageUrl).toBeNull();
  });

  it("ignores cards without a usable payload", () => {
    const slides = buildSportsIntelligenceSlides(
      feed([
        item({ type: "LIVE_MATCH", key: "live_match:missing", match: null, news: null }),
        item({ type: "BREAKING_NEWS", key: "news:missing", news: null, match: null }),
        item({ type: "UNKNOWN_CARD", key: "x:1", news: null, match: null }),
      ])
    );

    expect(slides).toHaveLength(0);
  });

  it("announces every card type for the live region", () => {
    const slides = buildSportsIntelligenceSlides(
      feed([
        item({ type: "BREAKING_NEWS", key: "news:a-1" }),
        item({ type: "TRENDING_STORY", key: "news:a-2", news: news({ id: "a-2" }) }),
      ])
    );

    expect(sportsSlideAnnouncementLabel(slides[0])).toContain("Breaking sports news");
    expect(sportsSlideAnnouncementLabel(slides[1])).toContain("Trending sports story");
    expect(sportsSlideAnnouncementLabel(null)).toBe("");
  });
});

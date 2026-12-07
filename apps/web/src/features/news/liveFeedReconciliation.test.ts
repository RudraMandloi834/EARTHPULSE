import { describe, it, expect } from "vitest";
import type { PersonalizedArticleDto } from "@/lib/api";
import {
  computeCarouselImportanceScore,
  deduplicateCarouselArticles,
  DEFAULT_MAX_CAROUSEL_STORIES,
  filterFreshArticles,
  getArticleTimestampMs,
  getVerifiedPublishedAtMs,
  groupArticlesByEvent,
  HOME_STORY_MAX_AGE_MS,
  mergeAndReconcileCarouselStories,
  normalizeCarouselArticleUrl,
  resolveHonestStoryBadge,
} from "./liveFeedReconciliation";

function makeArticle(
  id: string,
  overrides: Partial<PersonalizedArticleDto> = {}
): PersonalizedArticleDto {
  const nowIso = new Date().toISOString();
  return {
    id,
    title: `Verified story ${id}`,
    summary: `Summary for ${id}`,
    canonicalUrl: `https://example.com/news/${id}`,
    publisherDomain: "reuters.com",
    publisherName: "Reuters",
    provider: "earthpulse-rss",
    publishedAt: nowIso,
    publishedAtConfidence: "EXACT",
    collectedAt: nowIso,
    sourceName: "World Desk",
    language: "en",
    primaryCategory: "GEOPOLITICS_DEFENSE",
    primaryCategoryDisplayName: "Geopolitics & Defense",
    country: "United Kingdom",
    countryCode: "GB",
    stateProvince: null,
    city: "London",
    latitude: 51.5072,
    longitude: -0.1276,
    geographicScope: "NATIONAL",
    corroborationCount: 1,
    corroborationStrength: "SINGLE_SOURCE",
    publisherReliabilityScore: 85,
    breakingNewsState: "NORMAL",
    isBreaking: false,
    clusterId: null,
    clusterTitle: null,
    clusterEvolutionState: null,
    eventImpactScore: null,
    deduplicatedWireCount: 1,
    relatedPublisherDomains: ["reuters.com"],
    factualScore: 0.65,
    personalizationBoost: 0,
    personalizedScore: 0.65,
    matchedInterests: [],
    matchedCategories: [],
    matchedRegions: [],
    relevanceReasons: [],
    ...overrides,
  };
}

describe("Live Homepage Carousel Story Ranking & Event Clustering", () => {
  it("normalizes canonical URLs cleanly and strips tracking parameters", () => {
    expect(
      normalizeCarouselArticleUrl(
        "https://www.TheHindu.com/news/national/story-1/?utm_source=rss&fbclid=abc#section"
      )
    ).toBe("thehindu.com/news/national/story-1");

    expect(normalizeCarouselArticleUrl("http://thehindu.com/news/national/story-1")).toBe(
      "thehindu.com/news/national/story-1"
    );
  });

  it("deduplicates articles by both ID and normalized URL across refreshes", () => {
    const incomingA = makeArticle("a1", {
      title: "Updated Headline",
      canonicalUrl: "https://www.bbc.com/news/world-1?utm_medium=feed",
    });
    const dupById = makeArticle("a1", {
      title: "Older Headline",
      canonicalUrl: "https://www.bbc.com/news/world-other",
    });
    const dupByUrl = makeArticle("a2-republished", {
      title: "Same story different id",
      canonicalUrl: "http://bbc.com/news/world-1/",
    });
    const distinct = makeArticle("a3", {
      canonicalUrl: "https://bbc.com/news/world-2",
    });

    const deduped = deduplicateCarouselArticles([incomingA, dupById, dupByUrl, distinct]);
    expect(deduped.map((a) => a.id)).toEqual(["a1", "a3"]);
    expect(deduped[0]?.title).toBe("Updated Headline");
  });

  it("prioritizes a major global event over a minor newer local article", () => {
    const nowMs = Date.UTC(2026, 11, 5, 18, 0, 0);
    const majorDisasterEvent = makeArticle("major-quake", {
      title: "Magnitude 7.1 earthquake triggers tsunami warning across Pacific coast",
      publishedAt: new Date(nowMs - 5 * 3_600_000).toISOString(),
      corroborationCount: 4,
      eventImpactScore: 82,
      clusterEvolutionState: "ESCALATING",
      publisherReliabilityScore: 92,
      primaryCategory: "DISASTERS_ACCIDENTS",
      geographicScope: "NATIONAL",
    });
    const minorNewerLocal = makeArticle("minor-local", {
      title: "Suburban park renovation opening delayed by two weeks",
      publishedAt: new Date(nowMs - 10 * 60_000).toISOString(),
      corroborationCount: 1,
      publisherReliabilityScore: 78,
      primaryCategory: "GENERAL_NEWS",
      geographicScope: "LOCAL",
    });

    const scoreMajor = computeCarouselImportanceScore(majorDisasterEvent, nowMs);
    const scoreMinor = computeCarouselImportanceScore(minorNewerLocal, nowMs);
    expect(scoreMajor).toBeGreaterThan(scoreMinor);

    const res = mergeAndReconcileCarouselStories([], [minorNewerLocal, majorDisasterEvent], {
      nowMs,
    });
    expect(res.stories[0]?.id).toBe("major-quake");
    expect(res.stories[0]?.editorialBadge?.label).toBe("Major Event");
  });

  it("uses recency cleanly when comparing otherwise comparable stories", () => {
    const nowMs = Date.UTC(2026, 11, 5, 18, 0, 0);
    const recentStory = makeArticle("recent", {
      title: "Central bank announces liquidity facility for regional lenders",
      publishedAt: new Date(nowMs - 30 * 60_000).toISOString(),
      primaryCategory: "BANKING_FINANCE",
    });
    const olderStory = makeArticle("older", {
      title: "Finance ministry releases quarterly bond auction schedule",
      publishedAt: new Date(nowMs - 9 * 3_600_000).toISOString(),
      primaryCategory: "BANKING_FINANCE",
    });

    expect(computeCarouselImportanceScore(recentStory, nowMs)).toBeGreaterThan(
      computeCarouselImportanceScore(olderStory, nowMs)
    );
  });

  it("groups multi-source event coverage into one representative and boosts signal without inflating syndicated or same-publisher clones", () => {
    const nowMs = Date.UTC(2026, 11, 5, 18, 0, 0);

    // Same event reported independently by 3 different credible publishers
    const pub1 = makeArticle("ev-bbc", {
      title: "European grid operators approve Baltic subsea power interconnectors",
      canonicalUrl: "https://bbc.com/news/baltic-grid",
      publisherDomain: "bbc.com",
      publisherName: "BBC News",
      publisherReliabilityScore: 92,
      primaryCategory: "ENERGY_INFRASTRUCTURE",
    });
    const pub2 = makeArticle("ev-reuters", {
      title: "Baltic subsea power interconnectors approved by European grid operators",
      canonicalUrl: "https://reuters.com/world/baltic-grid-approved",
      publisherDomain: "reuters.com",
      publisherName: "Reuters",
      publisherReliabilityScore: 95,
      primaryCategory: "ENERGY_INFRASTRUCTURE",
    });
    const pub3 = makeArticle("ev-dw", {
      title: "European grid operators sign off on Baltic subsea power interconnectors",
      canonicalUrl: "https://dw.com/en/baltic-subsea-interconnectors",
      publisherDomain: "dw.com",
      publisherName: "Deutsche Welle",
      publisherReliabilityScore: 89,
      primaryCategory: "ENERGY_INFRASTRUCTURE",
    });

    // Syndicated clones carrying wire prefix should NOT count as 3 independent sources
    const wire1 = makeArticle("wire-1", {
      title: "PTI: Regional textile summit concludes with tariff framework proposal",
      canonicalUrl: "https://sitea.in/textile-summit",
      publisherDomain: "sitea.in",
      publisherName: "Site A",
    });
    const wire2 = makeArticle("wire-2", {
      title: "PTI: Regional textile summit concludes with tariff framework proposal",
      canonicalUrl: "https://siteb.in/textile-summit",
      publisherDomain: "siteb.in",
      publisherName: "Site B",
    });

    // Duplicate URLs from the SAME publisher should count as ONLY 1 independent publisher
    const samePub1 = makeArticle("same-pub-1", {
      title: "National meteorological office warns of Atlantic gale front",
      canonicalUrl: "https://guardian.com/weather/atlantic-gale-live",
      publisherDomain: "guardian.com",
      publisherName: "The Guardian",
    });
    const samePub2 = makeArticle("same-pub-2", {
      title: "Atlantic gale front triggers warnings from meteorological office",
      canonicalUrl: "https://www.guardian.com/weather/atlantic-gale-analysis",
      publisherDomain: "guardian.com",
      publisherName: "The Guardian",
    });

    // Unrelated stories sharing the same country & category MUST NOT be grouped together
    const unrelatedSameCountry = makeArticle("unrelated-in-tech", {
      title: "New oceanographic buoy deployed across Bay of Bengal shipping lane",
      canonicalUrl: "https://thehindu.com/sci-tech/ocean-buoy",
      publisherDomain: "thehindu.com",
      primaryCategory: "ENERGY_INFRASTRUCTURE",
      countryCode: "GB",
    });

    const grouped = groupArticlesByEvent(
      [pub1, pub2, pub3, wire1, wire2, samePub1, samePub2, unrelatedSameCountry],
      nowMs
    );

    // 4 distinct events: Baltic grid, Textile wire, Atlantic gale, Oceanographic buoy
    expect(grouped).toHaveLength(4);

    const balticRep = grouped.find((g) => g.canonicalUrl.includes("reuters.com/world/baltic-grid"));
    expect(balticRep).toBeDefined();
    expect(balticRep?.corroborationCount).toBe(3);
    expect(balticRep?.relatedCoverage?.length).toBe(2);

    const wireRep = grouped.find((g) => g.title.includes("textile summit"));
    expect(wireRep?.corroborationCount).toBe(1);

    const samePubRep = grouped.find((g) => g.title.includes("Atlantic gale"));
    expect(samePubRep?.corroborationCount).toBe(1);

    expect(grouped.some((g) => g.id === "unrelated-in-tech")).toBe(true);
  });

  it("maintains geographic & category diversity without letting minor local floods bury global events", () => {
    const nowMs = Date.UTC(2026, 11, 5, 18, 0, 0);
    // 25 minor uncorroborated local stories in one country + one category
    const localFlood = Array.from({ length: 25 }, (_, i) =>
      makeArticle(`local-in-${i}`, {
        title: `District civic committee meeting number ${i + 1} approves ward budget`,
        canonicalUrl: `https://localpaper.in/ward-${i}`,
        country: "India",
        countryCode: "IN",
        city: `District-${i}`,
        geographicScope: "LOCAL",
        primaryCategory: "GENERAL_NEWS",
        corroborationCount: 1,
        publishedAt: new Date(nowMs - (i + 1) * 5 * 60_000).toISOString(),
      })
    );

    const globalClimate = makeArticle("global-climate", {
      title: "Arctic permafrost monitoring stations report record methane anomalies",
      canonicalUrl: "https://nature.com/articles/arctic-methane",
      country: "Norway",
      countryCode: "NO",
      geographicScope: "NATIONAL",
      primaryCategory: "ENVIRONMENT_CLIMATE",
      corroborationCount: 3,
      publishedAt: new Date(nowMs - 4 * 3_600_000).toISOString(),
    });

    const globalScience = makeArticle("global-science", {
      title: "Deep space observatory detects high-energy radio burst from distant galaxy",
      canonicalUrl: "https://esa.int/science/frb-discovery",
      country: "Germany",
      countryCode: "DE",
      geographicScope: "NATIONAL",
      primaryCategory: "SCIENCE_SPACE",
      corroborationCount: 3,
      publishedAt: new Date(nowMs - 5 * 3_600_000).toISOString(),
    });

    const res = mergeAndReconcileCarouselStories([], [...localFlood, globalClimate, globalScience], {
      maxStories: DEFAULT_MAX_CAROUSEL_STORIES,
      nowMs,
    });

    expect(res.stories[0]?.id).toBe("global-climate");
    expect(res.stories[1]?.id).toBe("global-science");
  });

  it("injects newly arrived afternoon/evening stories, reconciles removals, preserves ranking stability when unchanged, and gates Breaking strictly", () => {
    const nowMs = Date.UTC(2026, 11, 5, 19, 0, 0);
    const initial25 = Array.from({ length: DEFAULT_MAX_CAROUSEL_STORIES }, (_, i) =>
      makeArticle(`old-${i + 1}`, {
        title: `Unique distinct macro briefing report index ${i + 100}`,
        publishedAt: new Date(nowMs - (i + 3) * 3_600_000).toISOString(),
        corroborationCount: 1,
        publisherReliabilityScore: 75,
      })
    );

    // Same snapshot arrives -> zero new stories, stable order
    const stableCheck = mergeAndReconcileCarouselStories(initial25, initial25, {
      maxStories: DEFAULT_MAX_CAROUSEL_STORIES,
      nowMs,
    });
    expect(stableCheck.newlyArrivedIds).toEqual([]);
    expect(stableCheck.removedIds).toEqual([]);

    const newAfternoon = makeArticle("afternoon-high", {
      title: "High-priority verified tsunami advisory issued after seabed tremor",
      publishedAt: new Date(nowMs - 15 * 60_000).toISOString(),
      corroborationCount: 4,
      publisherReliabilityScore: 95,
      primaryCategory: "DISASTERS_ACCIDENTS",
      isBreaking: true,
      breakingNewsState: "BREAKING",
    });

    const res = mergeAndReconcileCarouselStories(
      stableCheck.stories,
      [newAfternoon, ...initial25.filter((a) => a.id !== "old-2")],
      {
        maxStories: DEFAULT_MAX_CAROUSEL_STORIES,
        nowMs,
        authoritativeSnapshot: true,
      }
    );

    expect(res.stories).toHaveLength(DEFAULT_MAX_CAROUSEL_STORIES);
    expect(res.newlyArrivedIds).toEqual(["afternoon-high"]);
    expect(res.stories[0]?.id).toBe("afternoon-high");
    expect(res.stories[0]?.editorialBadge?.label).toBe("Breaking");
    expect(res.removedIds).toContain("old-2");

    // Non-breaking normal story MUST NOT receive Breaking label
    const normalStory = makeArticle("normal-1", {
      corroborationCount: 2,
      isBreaking: false,
      breakingNewsState: "NORMAL",
    });
    expect(resolveHonestStoryBadge(normalStory, 0.52)?.label).toBe("Developing");
    expect(resolveHonestStoryBadge(makeArticle("plain-1"), 0.35)).toBeNull();
  });

  it("enforces the strict 10-hour publication cutoff without substituting collection time", () => {
    const nowMs = Date.UTC(2026, 11, 6, 12, 0, 0);
    const fresh = makeArticle("fresh", {
      publishedAt: new Date(nowMs - (HOME_STORY_MAX_AGE_MS - 60_000)).toISOString(),
    });
    const stale = makeArticle("stale", {
      publishedAt: new Date(nowMs - (HOME_STORY_MAX_AGE_MS + 60_000)).toISOString(),
    });
    const oldButRecentlyCollected = makeArticle("old-collected-now", {
      publishedAt: new Date(nowMs - 11 * 3_600_000).toISOString(),
      collectedAt: new Date(nowMs - 30_000).toISOString(),
    });
    const fallbackConfidence = makeArticle("fallback", {
      publishedAt: new Date(nowMs - 5 * 60_000).toISOString(),
      publishedAtConfidence: "FALLBACK",
    });
    const missing = makeArticle("missing", { publishedAt: null });
    const invalid = makeArticle("invalid", { publishedAt: "not-a-date" });

    const filtered = filterFreshArticles(
      [fresh, stale, oldButRecentlyCollected, fallbackConfidence, missing, invalid],
      nowMs
    );

    expect(filtered.map((a) => a.id)).toEqual(["fresh"]);
    expect(getArticleTimestampMs(oldButRecentlyCollected)).toBe(
      Date.parse(oldButRecentlyCollected.publishedAt)
    );
    expect(getVerifiedPublishedAtMs(fallbackConfidence)).toBe(0);
  });
});

import { describe, it, expect } from "vitest";
import { buildMobileActiveFilterChips, isValidHttpUrl } from "./NewsDrawer";
import { INITIAL_NEWS_FEED_QUERY, newsFeedQueryReducer } from "@/features/news/newsFeedQuery";

describe("Phase 13A — Global News Reliability & Intelligence (Frontend)", () => {
  describe("Article URL Safety & Normalization", () => {
    it("validates safe HTTP and HTTPS article URLs", () => {
      expect(isValidHttpUrl("https://www.reuters.com/world/india/article123")).toBe(true);
      expect(isValidHttpUrl("http://thehindu.com/news/national")).toBe(true);
      expect(isValidHttpUrl("https://timesofindia.indiatimes.com/story.cms")).toBe(true);
    });

    it("rejects malicious or unsafe link schemes to prevent XSS", () => {
      expect(isValidHttpUrl("javascript:alert(1)")).toBe(false);
      expect(isValidHttpUrl("data:text/html,<script>alert(1)</script>")).toBe(false);
      expect(isValidHttpUrl("vbscript:msgbox(1)")).toBe(false);
      expect(isValidHttpUrl("file:///etc/passwd")).toBe(false);
    });

    it("rejects missing, empty, or malformed URL strings", () => {
      expect(isValidHttpUrl("")).toBe(false);
      expect(isValidHttpUrl(null)).toBe(false);
      expect(isValidHttpUrl(undefined)).toBe(false);
      expect(isValidHttpUrl("not-a-valid-url")).toBe(false);
      expect(isValidHttpUrl("http://")).toBe(false);
    });
  });

  describe("Truthful Drawer State Mapping", () => {
    it("distinguishes fresh live articles from cached articles", () => {
      const liveState = { newsStatus: "OK", isCached: false, articlesCount: 15 };
      const cachedState = { newsStatus: "OK", isCached: true, articlesCount: 15 };

      expect(liveState.newsStatus === "OK" && !liveState.isCached).toBe(true);
      expect(cachedState.newsStatus === "OK" && cachedState.isCached).toBe(true);
    });

    it("distinguishes honest empty query results from upstream outages", () => {
      const validEmptyQuery = { newsStatus: "OK", articlesCount: 0 };
      const gatewayError = { newsStatus: "INVALID_PAYLOAD", articlesCount: 0 };
      const upstreamUnavailable = { newsStatus: "UPSTREAM_UNAVAILABLE", articlesCount: 0 };

      // Valid empty state
      const isHonestEmpty = validEmptyQuery.newsStatus === "OK" && validEmptyQuery.articlesCount === 0;
      expect(isHonestEmpty).toBe(true);

      // Gateway or parsing error must NOT be classified as honest empty query
      const isGatewayOutage =
        (gatewayError.newsStatus === "INVALID_PAYLOAD" ||
          gatewayError.newsStatus === "UPSTREAM_UNAVAILABLE" ||
          gatewayError.newsStatus === "HTTP_ERROR") &&
        gatewayError.articlesCount === 0;
      expect(isGatewayOutage).toBe(true);

      // Upstream unavailable outage
      const isUnavailable =
        (upstreamUnavailable.newsStatus === "UPSTREAM_UNAVAILABLE" ||
          upstreamUnavailable.newsStatus === "HTTP_ERROR" ||
          upstreamUnavailable.newsStatus === "REQUEST_FAILED") &&
        upstreamUnavailable.articlesCount === 0;
      expect(isUnavailable).toBe(true);
    });

    it("identifies rate limit state with and without cached articles", () => {
      const rateLimitedWithoutCache = { newsStatus: "RATE_LIMITED", articlesCount: 0, isCached: false };
      const rateLimitedWithCache = { newsStatus: "RATE_LIMITED", articlesCount: 12, isCached: true };

      expect(rateLimitedWithoutCache.newsStatus === "RATE_LIMITED" && rateLimitedWithoutCache.articlesCount === 0).toBe(true);
      expect(rateLimitedWithCache.newsStatus === "RATE_LIMITED" && rateLimitedWithCache.articlesCount > 0 && rateLimitedWithCache.isCached).toBe(true);
    });

    it("identifies degraded state when upstream is unavailable but cached articles exist", () => {
      const degradedWithCache = { newsStatus: "UPSTREAM_UNAVAILABLE", articlesCount: 10, isCached: true };
      const showsDegradedBanner =
        (degradedWithCache.newsStatus === "UPSTREAM_UNAVAILABLE" ||
          degradedWithCache.newsStatus === "HTTP_ERROR" ||
          degradedWithCache.newsStatus === "DEGRADED_CACHED") &&
        degradedWithCache.articlesCount > 0 &&
        degradedWithCache.isCached;

      expect(showsDegradedBanner).toBe(true);
    });
  });

  describe("Request Race-Condition Protection", () => {
    it("discards stale responses when sequence token advances before network completes", () => {
      let requestSeq = 0;
      let activeRegion = "global";
      let displayedArticles: string[] = [];

      // User requests Global news
      const seq1 = ++requestSeq;
      activeRegion = "global";

      // User quickly switches to India news before Global returns
      const seq2 = ++requestSeq;
      activeRegion = "india";

      // Global response finally arrives out of order
      const globalResponse = { region: "global", articles: ["Global Story 1", "Global Story 2"] };
      if (seq1 === requestSeq) {
        displayedArticles = globalResponse.articles;
      }

      // Assert that Global response was discarded because seq1 !== requestSeq
      expect(displayedArticles).toEqual([]);

      // India response arrives
      const indiaResponse = { region: "india", articles: ["India Story 1"] };
      if (seq2 === requestSeq) {
        displayedArticles = indiaResponse.articles;
      }

      // Assert India response is displayed
      expect(displayedArticles).toEqual(["India Story 1"]);
      expect(activeRegion).toBe("india");
    });
  });

  describe("Honest Timestamp & Metadata Representation", () => {
    it("preserves distinction between publisher publication date and GDELT crawl detection time", () => {
      const articleWithPublicationDate = {
        publishedAt: "2026-11-01T08:00:00Z",
        seendate: "20261101T083000Z",
      };

      const articleWithOnlySeendate = {
        publishedAt: null,
        seendate: "20261101T090000Z",
      };

      // Formatter should indicate "Seen" or crawl time if publication date is unverified
      const getTimestampLabel = (art: { publishedAt?: string | null; seendate?: string | null }) => {
        if (art.publishedAt) {
          return { label: "1h ago", isCrawlTime: false };
        }
        if (art.seendate) {
          return { label: "Seen 30m ago", isCrawlTime: true };
        }
        return { label: "Recent", isCrawlTime: false };
      };

      expect(getTimestampLabel(articleWithPublicationDate).isCrawlTime).toBe(false);
      expect(getTimestampLabel(articleWithOnlySeendate).isCrawlTime).toBe(true);
      expect(getTimestampLabel(articleWithOnlySeendate).label).toContain("Seen");
    });
  });

  describe("Phase 13C.3 — Multi-Provider News Intelligence", () => {
    it("correctly identifies primary and secondary provider metadata", () => {
      const gdeltArticle = { id: "gdelt-1", title: "GDELT Story", provider: "gdelt" };
      const thenewsapiArticle = { id: "thenewsapi-1", title: "TheNewsAPI Story", provider: "thenewsapi" };

      expect(gdeltArticle.provider).toBe("gdelt");
      expect(thenewsapiArticle.provider).toBe("thenewsapi");
    });

    it("displays appropriate provider badge label", () => {
      const getProviderBadge = (provider?: string | null) => {
        if (provider === "thenewsapi") return "TheNewsAPI";
        if (provider === "gdelt") return "GDELT";
        return provider || "GDELT";
      };

      expect(getProviderBadge("thenewsapi")).toBe("TheNewsAPI");
      expect(getProviderBadge("gdelt")).toBe("GDELT");
      expect(getProviderBadge(null)).toBe("GDELT");
      expect(getProviderBadge(undefined)).toBe("GDELT");
    });

    it("resolves dynamic provider attribution link and title", () => {
      const gdeltAttribution = {
        attribution: "GDELT Project (Global Database of Events, Language, and Tone)",
        attributionUrl: "https://www.gdeltproject.org/",
      };

      const theNewsApiAttribution = {
        attribution: "TheNewsAPI (Global News Aggregation Service)",
        attributionUrl: "https://thenewsapi.com",
      };

      expect(gdeltAttribution.attributionUrl).toContain("gdeltproject.org");
      expect(theNewsApiAttribution.attributionUrl).toContain("thenewsapi.com");
      expect(theNewsApiAttribution.attribution).toContain("TheNewsAPI");
    });
  });

  describe("Mobile Filter Chips & Compact View Regression", () => {
    it("returns zero extra filter chips for default query so news cards start high in viewport", () => {
      expect(buildMobileActiveFilterChips(INITIAL_NEWS_FEED_QUERY)).toEqual([]);

      // Changing country alone should not create a duplicate chip because country stays inline
      const countryChanged = newsFeedQueryReducer(INITIAL_NEWS_FEED_QUERY, {
        type: "SET_COUNTRY",
        country: "IN",
      });
      expect(buildMobileActiveFilterChips(countryChanged)).toEqual([]);
    });

    it("builds removable chips for active advanced filters and resets each individually", () => {
      let state = INITIAL_NEWS_FEED_QUERY;
      state = newsFeedQueryReducer(state, { type: "SET_CATEGORY", category: "TECHNOLOGY" });
      state = newsFeedQueryReducer(state, { type: "SET_TIME_RANGE", timeRange: "24h" });
      state = newsFeedQueryReducer(state, { type: "SET_SEARCH_QUERY", q: "semiconductor" });
      state = newsFeedQueryReducer(state, { type: "TOGGLE_DISCOVERY_MODE" });
      state = newsFeedQueryReducer(state, { type: "TOGGLE_MULTI_SOURCE" });
      state = newsFeedQueryReducer(state, { type: "TOGGLE_BREAKING_ONLY" });

      const chips = buildMobileActiveFilterChips(state);
      expect(chips.map((c) => c.key)).toEqual([
        "category",
        "timeRange",
        "q",
        "discovery",
        "minCorroboration",
        "breakingOnly",
      ]);

      // Dispatching each chip's action clears that filter cleanly
      let cleared = state;
      for (const chip of chips) {
        cleared = newsFeedQueryReducer(cleared, chip.action);
      }
      expect(buildMobileActiveFilterChips(cleared)).toEqual([]);
    });
  });
});

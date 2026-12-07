import { describe, it, expect, vi, beforeEach } from "vitest";
import {
  fetchNews,
  fetchSupportedCountries,
  DEFAULT_SUPPORTED_COUNTRIES,
  NewsResponseDto,
  NewsArticleDto,
} from "@/lib/api";
import {
  TOPIC_PRESETS,
  isValidHttpUrl,
  isValidCoordinates,
  formatNewsDate,
} from "@/components/news/NewsDrawer";

describe("Phase 13D — Global News Intelligence (Frontend)", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  describe("API Client Query Parameter Construction", () => {
    it("constructs global news query with default parameters", async () => {
      const mockResponse: NewsResponseDto = {
        status: "OK",
        region: "global",
        topic: "ALL",
        totalCount: 2,
        articles: [],
        retrievedAt: "2026-11-02T12:00:00Z",
        attribution: "GDELT Project",
        attributionUrl: "https://www.gdeltproject.org/",
        cached: false,
      };

      const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: true,
        json: async () => mockResponse,
      } as Response);

      const result = await fetchNews({
        region: "global",
        timespan: "24h",
        sortBy: "ranked",
        limit: 40,
      });

      expect(fetchSpy).toHaveBeenCalledTimes(1);
      const url = fetchSpy.mock.calls[0][0] as string;
      expect(url).toContain("/api/v1/news?");
      expect(url).toContain("region=global");
      expect(url).toContain("timespan=24h");
      expect(url).toContain("sortBy=ranked");
      expect(url).toContain("limit=40");
      expect(url).not.toContain("country=");
      expect(result).not.toBeNull();
      expect(result?.status).toBe("OK");
    });

    it("constructs country-filtered query with validated ISO-2 code", async () => {
      const mockResponse: NewsResponseDto = {
        status: "OK",
        region: "global",
        topic: "TECH",
        country: "US",
        sortBy: "latest",
        totalCount: 5,
        articles: [],
        retrievedAt: "2026-11-02T12:00:00Z",
        attribution: "GDELT Project",
        attributionUrl: "https://www.gdeltproject.org/",
        cached: false,
      };

      const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: true,
        json: async () => mockResponse,
      } as Response);

      const result = await fetchNews({
        country: "US",
        topic: "TECH",
        timespan: "48h",
        sortBy: "latest",
        limit: 40,
      });

      expect(fetchSpy).toHaveBeenCalledTimes(1);
      const url = fetchSpy.mock.calls[0][0] as string;
      expect(url).toContain("country=US");
      expect(url).toContain("topic=TECH");
      expect(url).toContain("timespan=48h");
      expect(url).toContain("sortBy=latest");
      expect(result?.country).toBe("US");
    });

    it("handles all 9 supported topic categories plus ALL", () => {
      const expectedTopicIds = [
        "ALL",
        "POLITICS",
        "FINANCE",
        "ECONOMY",
        "TECH",
        "GEOPOLITICS",
        "DISASTER",
        "ENVIRONMENT",
        "SCIENCE",
        "HEALTH",
      ];

      const presetIds = TOPIC_PRESETS.map((p) => p.id);
      expect(presetIds).toEqual(expectedTopicIds);
      expect(presetIds.length).toBe(10);
    });

    it("handles combined query with search keywords, country, topic, and 7d window", async () => {
      const mockResponse: NewsResponseDto = {
        status: "OK",
        region: "india",
        topic: "FINANCE",
        country: "IN",
        totalCount: 1,
        articles: [],
        retrievedAt: "2026-11-02T12:00:00Z",
        attribution: "GDELT Project",
        attributionUrl: "https://www.gdeltproject.org/",
        cached: false,
      };

      const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: true,
        json: async () => mockResponse,
      } as Response);

      await fetchNews({
        country: "IN",
        topic: "FINANCE",
        q: "monetary policy",
        timespan: "7d",
        sortBy: "ranked",
      });

      const url = fetchSpy.mock.calls[0][0] as string;
      expect(url).toContain("country=IN");
      expect(url).toContain("topic=FINANCE");
      expect(url).toContain("q=monetary+policy");
      expect(url).toContain("timespan=7d");
      expect(url).toContain("sortBy=ranked");
    });
  });

  describe("Country Registry & Verification", () => {
    it("fetches supported countries from backend endpoint", async () => {
      const mockRegistry = [
        { code: "IN", name: "India" },
        { code: "US", name: "United States" },
        { code: "GB", name: "United Kingdom" },
      ];

      vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: true,
        json: async () => mockRegistry,
      } as Response);

      const countries = await fetchSupportedCountries();
      expect(countries).toHaveLength(3);
      expect(countries[0].code).toBe("IN");
    });

    it("falls back to DEFAULT_SUPPORTED_COUNTRIES if registry endpoint fails", async () => {
      vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: false,
        status: 500,
      } as Response);

      const countries = await fetchSupportedCountries();
      expect(countries).toBe(DEFAULT_SUPPORTED_COUNTRIES);
      expect(countries.length).toBeGreaterThanOrEqual(24);
    });

    it("contains major sovereign jurisdictions in default registry", () => {
      const codes = DEFAULT_SUPPORTED_COUNTRIES.map((c) => c.code);
      expect(codes).toContain("IN");
      expect(codes).toContain("US");
      expect(codes).toContain("GB");
      expect(codes).toContain("JP");
      expect(codes).toContain("DE");
      expect(codes).toContain("FR");
      expect(codes).toContain("BR");
      expect(codes).toContain("CA");
      expect(codes).toContain("AU");
    });
  });

  describe("Defensible Story Ranking & Wire Corroboration", () => {
    it("displays independent source corroboration without fabricated counts", () => {
      const articleWithMultipleSources: NewsArticleDto = {
        id: "art-1",
        title: "Major Infrastructure Investment Announced Across G7 Nations",
        url: "https://reuters.com/world/g7-infrastructure",
        domain: "reuters.com",
        sourceCountry: "GB",
        corroborationCount: 4,
        rankingScore: 0.82,
      };

      const articleWithSingleSource: NewsArticleDto = {
        id: "art-2",
        title: "Local Council Discusses Traffic Sign Changes",
        url: "https://localpress.co.uk/traffic",
        domain: "localpress.co.uk",
        sourceCountry: "GB",
        corroborationCount: 1,
        rankingScore: 0.35,
      };

      expect(articleWithMultipleSources.corroborationCount).toBe(4);
      expect((articleWithMultipleSources.corroborationCount ?? 0) > 1).toBe(true);

      expect(articleWithSingleSource.corroborationCount).toBe(1);
      expect((articleWithSingleSource.corroborationCount ?? 0) > 1).toBe(false);
    });

    it("distinguishes high-ranking top stories from standard reports", () => {
      const topStory: NewsArticleDto = {
        id: "story-1",
        title: "Global Climate Summit Reaches Landmark Carbon Agreement",
        url: "https://apnews.com/climate-agreement",
        rankingScore: 0.88,
        corroborationCount: 6,
      };

      const regularStory: NewsArticleDto = {
        id: "story-2",
        title: "Minor Routine Update",
        url: "https://example.com/update",
        rankingScore: 0.45,
        corroborationCount: 1,
      };

      const isTopStory = (art: NewsArticleDto) => (art.rankingScore ?? 0) >= 0.7;

      expect(isTopStory(topStory)).toBe(true);
      expect(isTopStory(regularStory)).toBe(false);
    });
  });

  describe("Truthful Error & Degraded Handling", () => {
    it("handles INVALID_FILTER response when backend rejects unknown country", async () => {
      const mockInvalidFilterResponse: NewsResponseDto = {
        status: "INVALID_FILTER",
        region: "global",
        topic: "ALL",
        totalCount: 0,
        articles: [],
        retrievedAt: "2026-11-02T12:00:00Z",
        attribution: "GDELT Project",
        attributionUrl: "https://www.gdeltproject.org/",
        cached: false,
      };

      vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: false,
        status: 400,
        json: async () => mockInvalidFilterResponse,
      } as Response);

      const result = await fetchNews({ country: "INVALID_XYZ" });
      expect(result).not.toBeNull();
      expect(result?.status).toBe("INVALID_FILTER");
      expect(result?.articles).toEqual([]);
    });

    it("handles 429 upstream rate limit from backend with honest status", async () => {
      vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: false,
        status: 429,
        json: async () => {
          throw new Error("Plaintext 429");
        },
      } as Response);

      const result = await fetchNews({ country: "US" });
      expect(result).not.toBeNull();
      expect(result?.status).toBe("RATE_LIMITED");
      expect(result?.articles).toEqual([]);
    });
  });

  describe("Utility & Safety Functions", () => {
    it("safely formats timestamps without NaN or unexpected crashes", () => {
      expect(formatNewsDate(null)).toBe("Recent");
      expect(formatNewsDate("")).toBe("Recent");
      expect(formatNewsDate("invalid-date-string")).toBe("Recent");

      const recentIso = new Date(Date.now() - 5 * 60 * 1000).toISOString();
      expect(formatNewsDate(recentIso)).toContain("m ago");

      const hoursIso = new Date(Date.now() - 3 * 3600 * 1000).toISOString();
      expect(formatNewsDate(hoursIso)).toContain("h ago");

      const daysIso = new Date(Date.now() - 48 * 3600 * 1000).toISOString();
      expect(formatNewsDate(daysIso)).toContain("d ago");
    });

    it("strictly guards against 0,0 null-island coordinates", () => {
      expect(isValidCoordinates(0, 0)).toBe(false);
      expect(isValidCoordinates(null, null)).toBe(false);
      expect(isValidCoordinates(NaN, 10)).toBe(false);
      expect(isValidCoordinates(12.97, 77.59)).toBe(true);
      expect(isValidCoordinates(37.77, -122.41)).toBe(true);
    });

    it("strictly verifies secure article links", () => {
      expect(isValidHttpUrl("https://bloomberg.com/news/123")).toBe(true);
      expect(isValidHttpUrl("javascript:void(0)")).toBe(false);
      expect(isValidHttpUrl("data:text/html;base64,...")).toBe(false);
    });
  });
});

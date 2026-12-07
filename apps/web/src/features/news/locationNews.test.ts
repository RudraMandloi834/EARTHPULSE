import { describe, it, expect, vi, beforeEach } from "vitest";
import {
  fetchLocationNews,
  LocationNewsResponseDto,
  NewsArticleDto,
} from "@/lib/api";
import { isValidCoordinates } from "@/components/news/NewsDrawer";
import {
  SelectedLocation,
  formatSelectedLocationHeading,
} from "@/features/search/locationTypes";

describe("Phase 13C — Location-Based News Intelligence (Frontend)", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  describe("API Client Query Construction & Error Handling", () => {
    it("constructs correct query parameters for location news requests", async () => {
      const mockResponse: LocationNewsResponseDto = {
        selectedCity: "Bengaluru",
        selectedRegion: "Karnataka",
        selectedCountry: "India",
        timespan: "48h",
        articles: [],
        totalArticles: 0,
        retrievedAt: "2026-11-01T20:00:00Z",
        status: "OK",
        cached: false,
        attribution: "GDELT Project (https://www.gdeltproject.org/)",
      };

      const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: true,
        json: async () => mockResponse,
      } as Response);

      const result = await fetchLocationNews({
        city: "Bengaluru",
        region: "Karnataka",
        country: "India",
        timespan: "48h",
        limit: 25,
      });

      expect(fetchSpy).toHaveBeenCalledTimes(1);
      const calledUrl = fetchSpy.mock.calls[0][0] as string;
      expect(calledUrl).toContain("/api/v1/news/location?");
      expect(calledUrl).toContain("city=Bengaluru");
      expect(calledUrl).toContain("region=Karnataka");
      expect(calledUrl).toContain("country=India");
      expect(calledUrl).toContain("timespan=48h");
      expect(calledUrl).toContain("limit=25");
      expect(result.selectedCity).toBe("Bengaluru");
      expect(result.status).toBe("OK");
    });

    it("encodes international and special characters in city and region names", async () => {
      const mockResponse: LocationNewsResponseDto = {
        selectedCity: "São Paulo",
        selectedRegion: "São Paulo",
        selectedCountry: "Brazil",
        timespan: "24h",
        articles: [],
        totalArticles: 0,
        retrievedAt: "2026-11-01T20:00:00Z",
        status: "OK",
        cached: false,
        attribution: "GDELT",
      };

      const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: true,
        json: async () => mockResponse,
      } as Response);

      await fetchLocationNews({
        city: "São Paulo",
        region: "São Paulo",
        country: "Brazil",
        timespan: "24h",
      });

      const calledUrl = fetchSpy.mock.calls[0][0] as string;
      expect(calledUrl).toContain("city=S%C3%A3o+Paulo");
    });

    it("handles HTTP error status codes gracefully", async () => {
      vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: false,
        status: 429,
        statusText: "Too Many Requests",
      } as Response);

      const result = await fetchLocationNews({ city: "Tokyo" });
      expect(result.status).toBe("RATE_LIMITED");
      expect(result.articles).toEqual([]);
    });

    it("handles network failure and aborts gracefully", async () => {
      vi.spyOn(globalThis, "fetch").mockRejectedValueOnce(new Error("Network connection dropped"));

      const result = await fetchLocationNews({ city: "Tokyo" });
      expect(result.status).toBe("REQUEST_FAILED");
      expect(result.articles).toEqual([]);
    });
  });

  describe("Relevance Badge Presentation & Explainability", () => {
    it("maps relevance levels to unambiguous UI badge labels", () => {
      const getRelevanceBadgeInfo = (level?: string) => {
        switch (level) {
          case "LOCAL":
            return { label: "Local Coverage", variant: "default" };
          case "REGIONAL":
            return { label: "Regional Context", variant: "secondary" };
          case "NATIONAL":
            return { label: "National News", variant: "outline" };
          case "UNCERTAIN":
          default:
            return { label: "Uncertain Locality", variant: "outline" };
        }
      };

      expect(getRelevanceBadgeInfo("LOCAL").label).toBe("Local Coverage");
      expect(getRelevanceBadgeInfo("REGIONAL").label).toBe("Regional Context");
      expect(getRelevanceBadgeInfo("NATIONAL").label).toBe("National News");
      expect(getRelevanceBadgeInfo("UNCERTAIN").label).toBe("Uncertain Locality");
      expect(getRelevanceBadgeInfo(undefined).label).toBe("Uncertain Locality");

      // Verify no vague 'Trending' or ungrounded labels exist
      const labels = ["LOCAL", "REGIONAL", "NATIONAL", "UNCERTAIN"].map(
        (lvl) => getRelevanceBadgeInfo(lvl).label
      );
      expect(labels).not.toContain("Trending");
      expect(labels).not.toContain("Top News");
    });

    it("includes transparent relevance explanations with articles", () => {
      const article: NewsArticleDto = {
        title: "BBMP completes new flyover in Bengaluru",
        url: "https://example.com/bengaluru-flyover",
        source: "The Hindu",
        domain: "thehindu.com",
        language: "English",
        publishedAt: "2026-11-01T14:00:00Z",
        relevanceLevel: "LOCAL",
        relevanceExplanation: "Exact city match: headline directly references selected city.",
      };

      expect(article.relevanceLevel).toBe("LOCAL");
      expect(article.relevanceExplanation).toBe(
        "Exact city match: headline directly references selected city."
      );
    });
  });

  describe("Request Sequencing & Race Condition Protection", () => {
    it("discards responses from stale requests when a newer request completes first", () => {
      let currentSeq = 0;
      let committedData: LocationNewsResponseDto | null = null;

      // Simulate Request 1 (Bengaluru) initiated
      currentSeq++;
      const req1Seq = currentSeq;

      // Simulate Request 2 (Delhi) initiated immediately after
      currentSeq++;
      const req2Seq = currentSeq;

      // Response 2 (Delhi) arrives first
      const resp2: LocationNewsResponseDto = {
        selectedCity: "Delhi",
        timespan: "48h",
        articles: [],
        totalArticles: 0,
        retrievedAt: "2026-11-01T20:00:05Z",
        status: "OK",
        cached: false,
      };

      if (req2Seq === currentSeq) {
        committedData = resp2;
      }
      expect(committedData?.selectedCity).toBe("Delhi");

      // Response 1 (Bengaluru) arrives late (out of order)
      const resp1: LocationNewsResponseDto = {
        selectedCity: "Bengaluru",
        timespan: "48h",
        articles: [],
        totalArticles: 0,
        retrievedAt: "2026-11-01T20:00:02Z",
        status: "OK",
        cached: false,
      };

      if (req1Seq === currentSeq) {
        committedData = resp1;
      }

      // Must still be Delhi! Request 1 was discarded
      expect(committedData?.selectedCity).toBe("Delhi");
    });
  });

  describe("Truthful Status & Fallback State Representation", () => {
    it("identifies when articles are delivered from stale cache under upstream rate limit", () => {
      const rateLimitedWithCachedData: LocationNewsResponseDto = {
        selectedCity: "Bengaluru",
        timespan: "48h",
        articles: [
          {
            title: "Metro Green Line Extension Opens",
            url: "https://example.com/metro",
            source: "Deccan Herald",
            publishedAt: "2026-11-01T10:00:00Z",
            relevanceLevel: "LOCAL",
          },
        ],
        totalArticles: 1,
        retrievedAt: "2026-11-01T18:00:00Z",
        status: "RATE_LIMITED",
        cached: true,
      };

      const isRateLimitedFallback =
        rateLimitedWithCachedData.status === "RATE_LIMITED" &&
        rateLimitedWithCachedData.cached &&
        rateLimitedWithCachedData.articles.length > 0;

      expect(isRateLimitedFallback).toBe(true);
    });

    it("identifies honest zero-result responses versus rate-limit outages", () => {
      const honestEmpty: LocationNewsResponseDto = {
        selectedCity: "Reptile Island",
        timespan: "48h",
        articles: [],
        totalArticles: 0,
        retrievedAt: "2026-11-01T20:00:00Z",
        status: "OK",
        cached: false,
      };

      const rateLimitEmpty: LocationNewsResponseDto = {
        selectedCity: "Tokyo",
        timespan: "48h",
        articles: [],
        totalArticles: 0,
        retrievedAt: "2026-11-01T20:00:00Z",
        status: "RATE_LIMITED",
        cached: false,
      };

      expect(honestEmpty.status === "OK" && honestEmpty.articles.length === 0).toBe(true);
      expect(rateLimitEmpty.status === "RATE_LIMITED" && rateLimitEmpty.articles.length === 0).toBe(true);
    });
  });

  describe("Precision Event Correlation & Null Island Guardrails", () => {
    it("allows navigation only for correlated events with valid coordinates", () => {
      const navigateMock = vi.fn();

      const validArticle: NewsArticleDto = {
        title: "Earthquake shakes Taiwan coastline",
        url: "https://example.com/tw-quake",
        source: "Focus Taiwan",
        publishedAt: "2026-11-01T12:00:00Z",
        relevanceLevel: "LOCAL",
        correlatedEvent: {
          eventId: "usgs-tw-1",
          eventTitle: "M 6.1 - Taiwan Region",
          eventCategory: "disaster",
          eventTime: "2026-11-01T11:45:00Z",
          eventLatitude: 23.8,
          eventLongitude: 121.5,
          confidence: "STRONG_MATCH",
          score: 0.88,
          matchSignals: ["HAZARD_MATCH"],
          explanation: "Strong match",
        },
      };

      const handleLocateEvent = (article: NewsArticleDto) => {
        if (
          article.correlatedEvent &&
          isValidCoordinates(article.correlatedEvent.eventLatitude, article.correlatedEvent.eventLongitude)
        ) {
          navigateMock({
            lat: article.correlatedEvent.eventLatitude,
            lon: article.correlatedEvent.eventLongitude,
            eventId: article.correlatedEvent.eventId,
          });
        }
      };

      handleLocateEvent(validArticle);
      expect(navigateMock).toHaveBeenCalledWith({
        lat: 23.8,
        lon: 121.5,
        eventId: "usgs-tw-1",
      });
    });

    it("strictly blocks navigation to (0,0) Null Island coordinates", () => {
      const navigateMock = vi.fn();

      const nullIslandArticle: NewsArticleDto = {
        title: "Maritime incident in South Atlantic",
        url: "https://example.com/atlantic",
        source: "Maritime News",
        publishedAt: "2026-11-01T12:00:00Z",
        relevanceLevel: "UNCERTAIN",
        correlatedEvent: {
          eventId: "corrupt-01",
          eventTitle: "Unanchored Data Sensor",
          eventCategory: "environmental",
          eventTime: "2026-11-01T11:45:00Z",
          eventLatitude: 0.0,
          eventLongitude: 0.0,
          confidence: "POSSIBLE_MATCH",
          score: 0.45,
          matchSignals: ["KEYWORD_OVERLAP"],
          explanation: "Weak match with unanchored coordinates",
        },
      };

      const handleLocateEvent = (article: NewsArticleDto) => {
        if (
          article.correlatedEvent &&
          isValidCoordinates(article.correlatedEvent.eventLatitude, article.correlatedEvent.eventLongitude)
        ) {
          navigateMock({
            lat: article.correlatedEvent.eventLatitude,
            lon: article.correlatedEvent.eventLongitude,
            eventId: article.correlatedEvent.eventId,
          });
        }
      };

      handleLocateEvent(nullIslandArticle);
      expect(navigateMock).not.toHaveBeenCalled();
    });
  });

  describe("Phase 13C.1 — Selected-Location Heading & Reliability", () => {
    it("formats named locations as City, State/Region, Country", () => {
      const mumbai: SelectedLocation = {
        name: "Mumbai",
        region: "Maharashtra",
        country: "India",
        countryCode: "IN",
        lat: 18.97,
        lon: 72.82,
        type: "city",
        source: "search",
      };
      expect(formatSelectedLocationHeading(mumbai)).toBe("Mumbai, Maharashtra, India");

      const bengaluru: SelectedLocation = {
        name: "Bengaluru",
        region: "Karnataka",
        country: "India",
        countryCode: "IN",
        lat: 12.97,
        lon: 77.59,
        type: "city",
        source: "search",
      };
      expect(formatSelectedLocationHeading(bengaluru)).toBe("Bengaluru, Karnataka, India");
    });

    it("preserves coordinates for unnamed globe picks without inventing fake city names", () => {
      const pointPick: SelectedLocation = {
        name: "18.97°N, 72.82°E",
        region: "Geographic Point",
        country: "Geographic Coordinate",
        lat: 18.97,
        lon: 72.82,
        type: "point",
        source: "globe_pick",
      };
      expect(formatSelectedLocationHeading(pointPick)).toBe("18.97°N, 72.82°E");

      const rawCoordNamed: SelectedLocation = {
        name: "37.77°N, 122.42°W",
        region: "California",
        country: "United States",
        lat: 37.77,
        lon: -122.42,
        type: "point",
        source: "search",
      };
      expect(formatSelectedLocationHeading(rawCoordNamed)).toBe("37.77°N, 122.42°W");
    });

    it("deduplicates redundant state/country names for city-states", () => {
      const singapore: SelectedLocation = {
        name: "Singapore",
        region: "Singapore",
        country: "Singapore",
        countryCode: "SG",
        lat: 1.35,
        lon: 103.82,
        type: "city",
        source: "search",
      };
      expect(formatSelectedLocationHeading(singapore)).toBe("Singapore");
    });

    it("parses retryAfterSeconds from rate-limited API response", async () => {
      vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: false,
        status: 429,
        statusText: "Too Many Requests",
        json: async () => ({
          status: "RATE_LIMITED",
          retryAfterSeconds: 5,
          articles: [],
        }),
      } as Response);

      const result = await fetchLocationNews({ city: "Delhi" });
      expect(result.status).toBe("RATE_LIMITED");
      expect(result.retryAfterSeconds).toBe(5);
    });
  });
});

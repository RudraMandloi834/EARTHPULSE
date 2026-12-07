import { describe, it, expect, beforeEach, vi } from "vitest";
import {
  matchesInterest,
  calculateInterestBoost,
  applyPersonalizedRanking,
  applyLocationPersonalization,
} from "./personalizedRanking";
import { UserNewsPreferences } from "./userPreferences";
import { NewsArticleDto, fetchNews, fetchLocationNews } from "@/lib/api";

describe("Phase 13E — Personalized News Intelligence (Frontend)", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  const createArticle = (
    id: string,
    title: string,
    publishedAt: string,
    rankingScore?: number,
    relevanceLevel?: "LOCAL" | "REGIONAL" | "NATIONAL" | "UNCERTAIN"
  ): NewsArticleDto => ({
    id,
    title,
    url: `https://example.com/${id}`,
    domain: "example.com",
    seendate: "20261102T120000Z",
    publishedAt,
    language: "English",
    sourceCountry: "US",
    topic: "ALL",
    rankingScore,
    relevanceLevel,
  });

  describe("Keyword Matching & Interest Boost Calculation", () => {
    it("accurately matches topic keywords in headlines", () => {
      expect(matchesInterest("Global artificial intelligence compute cluster unveiled", "TECH")).toBe(true);
      expect(matchesInterest("Federal reserve announces interest rates decision", "FINANCE")).toBe(true);
      expect(matchesInterest("Severe earthquake triggers emergency response in coastal region", "DISASTER")).toBe(true);
      expect(matchesInterest("Parliament debates election legislation", "POLITICS")).toBe(true);

      // Unrelated headline
      expect(matchesInterest("Local art gallery opens spring exhibition", "TECH")).toBe(false);
      expect(matchesInterest("Local art gallery opens spring exhibition", "FINANCE")).toBe(false);
    });

    it("awards 0.15 boost for single interest match in global mode", () => {
      const boost = calculateInterestBoost("Semiconductor manufacturing facility opens", ["TECH"]);
      expect(boost).toBe(0.15);
    });

    it("awards 0.20 multi-interest convergence boost for 2+ interest matches in global mode", () => {
      const boost = calculateInterestBoost(
        "Federal reserve evaluates artificial intelligence impacts on inflation",
        ["TECH", "FINANCE"]
      );
      expect(boost).toBe(0.20);
    });

    it("prevents double-counting when explicit topic filter aligns with interest", () => {
      // Explicit topic is TECH, user interest is TECH
      const boost = calculateInterestBoost(
        "Artificial intelligence software release",
        ["TECH"],
        "TECH"
      );
      expect(boost).toBe(0.05);

      // Explicit topic is TECH, but headline ALSO matches FINANCE
      const crossDomainBoost = calculateInterestBoost(
        "Artificial intelligence banking startup launches fintech service",
        ["TECH", "FINANCE"],
        "TECH"
      );
      expect(crossDomainBoost).toBe(0.15);
    });
  });

  describe("Personalized Ranking Engine (Global News)", () => {
    const now = new Date().toISOString();
    const oneHourAgo = new Date(Date.now() - 3600 * 1000).toISOString();
    const twoHoursAgo = new Date(Date.now() - 7200 * 1000).toISOString();

    it("boosts stories matching user interests when personalization is enabled", () => {
      const artTech = createArticle("art-tech", "Artificial intelligence processor breakthrough announced", twoHoursAgo, 0.45);
      const artSports = createArticle("art-sports", "City marathon participants finish annual route", oneHourAgo, 0.50);

      const prefs: UserNewsPreferences = {
        version: 1,
        enabled: true,
        interests: ["TECH"],
      };

      const ranked = applyPersonalizedRanking([artSports, artTech], prefs, "ranked");
      // Tech article receives +0.15 boost (0.45 + 0.15 = 0.60), surpassing the sports article (0.50)
      expect(ranked[0].id).toBe("art-tech");
      expect(ranked[1].id).toBe("art-sports");
    });

    it("restores exact default ranking when personalization is disabled", () => {
      const artTech = createArticle("art-tech", "Artificial intelligence processor breakthrough announced", twoHoursAgo, 0.45);
      const artSports = createArticle("art-sports", "City marathon participants finish annual route", oneHourAgo, 0.50);

      const prefsDisabled: UserNewsPreferences = {
        version: 1,
        enabled: false,
        interests: ["TECH"],
      };

      const ranked = applyPersonalizedRanking([artSports, artTech], prefsDisabled, "ranked");
      // Without personalization, 0.50 outranks 0.45
      expect(ranked[0].id).toBe("art-sports");
      expect(ranked[1].id).toBe("art-tech");
    });

    it("strictly preserves publication-time chronological order in Latest News mode", () => {
      const artTechOlder = createArticle("tech-old", "Artificial intelligence algorithm released", twoHoursAgo, 0.45);
      const artGeneralNewer = createArticle("gen-new", "Town hall announces public park renovation", oneHourAgo, 0.30);

      const prefs: UserNewsPreferences = {
        version: 1,
        enabled: true,
        interests: ["TECH"],
      };

      // Even though user loves TECH and personalization is enabled, Latest mode is chronological!
      const latest = applyPersonalizedRanking([artTechOlder, artGeneralNewer], prefs, "latest");
      expect(latest[0].id).toBe("gen-new");
      expect(latest[1].id).toBe("tech-old");
    });
  });

  describe("Location-Based News Personalization Invariants", () => {
    const now = new Date().toISOString();

    it("preserves strict geographic hierarchy: LOCAL outranks NATIONAL regardless of interest match", () => {
      // Local article about roads (no tech match)
      const localRoads = createArticle(
        "loc-roads",
        "Bengaluru municipal authority begins flyover construction",
        now,
        0.4,
        "LOCAL"
      );

      // National article about tech (matches TECH interest)
      const nationalTech = createArticle(
        "nat-tech",
        "National artificial intelligence semiconductor mission approved",
        now,
        0.9,
        "NATIONAL"
      );

      const prefs: UserNewsPreferences = {
        version: 1,
        enabled: true,
        interests: ["TECH"],
      };

      const result = applyLocationPersonalization([nationalTech, localRoads], prefs);
      // LOCAL MUST NEVER be demoted below NATIONAL because of an interest match
      expect(result[0].id).toBe("loc-roads");
      expect(result[0].relevanceLevel).toBe("LOCAL");
      expect(result[1].id).toBe("nat-tech");
      expect(result[1].relevanceLevel).toBe("NATIONAL");
    });

    it("promotes interest-matching articles within the same locality tier", () => {
      // Two LOCAL articles
      const localGeneral = createArticle(
        "loc-gen",
        "Bengaluru sanitation workers adopt new recycling guidelines",
        now,
        0.5,
        "LOCAL"
      );
      const localTech = createArticle(
        "loc-tech",
        "Bengaluru robotics technology hub expands campus in Whitefield",
        now,
        0.5,
        "LOCAL"
      );

      const prefs: UserNewsPreferences = {
        version: 1,
        enabled: true,
        interests: ["TECH"],
      };

      const result = applyLocationPersonalization([localGeneral, localTech], prefs);
      // Both are LOCAL: localTech is promoted ahead of localGeneral
      expect(result[0].id).toBe("loc-tech");
      expect(result[1].id).toBe("loc-gen");
    });
  });

  describe("API Client Parameter Composition", () => {
    it("constructs global news query passing interests and personalized flags", async () => {
      const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: true,
        json: async () => ({
          status: "OK",
          region: "global",
          topic: "ALL",
          totalCount: 0,
          articles: [],
          attribution: "GDELT",
          attributionUrl: "https://gdelt.org",
          retrievedAt: new Date().toISOString(),
          cached: false,
        }),
      } as Response);

      await fetchNews({
        region: "global",
        interests: "TECH,FINANCE",
        personalized: true,
        sortBy: "ranked",
      });

      expect(fetchSpy).toHaveBeenCalledTimes(1);
      const url = fetchSpy.mock.calls[0][0] as string;
      expect(url).toContain("interests=TECH%2CFINANCE");
      expect(url).toContain("personalized=true");
    });

    it("constructs location news query passing interests and personalized flags", async () => {
      const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: true,
        json: async () => ({
          status: "OK",
          selectedCity: "Bengaluru",
          timespan: "48h",
          totalArticles: 0,
          articles: [],
          attribution: "GDELT",
          retrievedAt: new Date().toISOString(),
          cached: false,
        }),
      } as Response);

      await fetchLocationNews({
        city: "Bengaluru",
        country: "India",
        interests: "TECH",
        personalized: true,
      });

      expect(fetchSpy).toHaveBeenCalledTimes(1);
      const url = fetchSpy.mock.calls[0][0] as string;
      expect(url).toContain("city=Bengaluru");
      expect(url).toContain("interests=TECH");
      expect(url).toContain("personalized=true");
    });
  });
});

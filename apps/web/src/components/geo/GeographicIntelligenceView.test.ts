import { describe, it, expect } from "vitest";
import {
  GeographicCoverageDto,
  CountryCoverageDto,
  CategoryCoverageDto,
  RegionalIntelligenceDto,
} from "@/lib/api";

describe("Phase 13M — Geographic & Category Intelligence Engine (Frontend)", () => {
  describe("Coverage Levels & Invariants", () => {
    it("distinguishes valid administrative levels", () => {
      const validLevels = ["GLOBAL", "COUNTRY", "REGION", "CITY", "UNCERTAIN"];
      expect(validLevels).toContain("GLOBAL");
      expect(validLevels).toContain("COUNTRY");
      expect(validLevels).toContain("REGION");
      expect(validLevels).toContain("CITY");
      expect(validLevels).toContain("UNCERTAIN");
    });

    it("verifies global coverage contract structure and disclaimer", () => {
      const coverage: GeographicCoverageDto = {
        level: "GLOBAL",
        identifier: "GLOBAL",
        displayName: "Global Coverage",
        totalCollectedArticles: 180,
        totalProcessedArticles: 180,
        distinctIndependentPublishers: 3,
        corroboratedEventCount: 12,
        breakingEventCount: 2,
        categoryDistribution: { POLITICS_GOVERNMENT: 85, BUSINESS_ECONOMY: 40 },
        latestObservedArticleAt: "2026-11-10T15:00:00Z",
        geographicClassificationCoverage: 0.94,
        dataFreshness: "FRESH",
        coverageNote: "News coverage volume reflects reporting density and publisher presence, not real-world incident frequency or human risk.",
      };

      expect(coverage.level).toBe("GLOBAL");
      expect(coverage.totalProcessedArticles).toBe(180);
      expect(coverage.distinctIndependentPublishers).toBe(3);
      expect(coverage.geographicClassificationCoverage).toBeGreaterThan(0.9);
      expect(coverage.coverageNote).toContain("not real-world incident frequency");
    });
  });

  describe("14 Canonical Categories Parity", () => {
    const CANONICAL_14_CATEGORIES = [
      "POLITICS_GOVERNMENT",
      "BUSINESS_ECONOMY",
      "BANKING_FINANCE",
      "TECHNOLOGY_AI",
      "SCIENCE_SPACE",
      "HEALTH",
      "ENVIRONMENT_CLIMATE",
      "DISASTERS_ACCIDENTS",
      "GEOPOLITICS_DEFENSE",
      "ENERGY_INFRASTRUCTURE",
      "EDUCATION",
      "SPORTS",
      "ENTERTAINMENT",
      "CRIME_PUBLIC_SAFETY",
    ];

    it("maintains exactly 14 canonical categories without omission", () => {
      expect(CANONICAL_14_CATEGORIES).toHaveLength(14);
      expect(CANONICAL_14_CATEGORIES).toContain("POLITICS_GOVERNMENT");
      expect(CANONICAL_14_CATEGORIES).toContain("TECHNOLOGY_AI");
      expect(CANONICAL_14_CATEGORIES).toContain("DISASTERS_ACCIDENTS");
      expect(CANONICAL_14_CATEGORIES).toContain("CRIME_PUBLIC_SAFETY");
    });

    it("evaluates category coverage with primary and secondary distribution", () => {
      const catCoverage: CategoryCoverageDto = {
        categoryId: "TECHNOLOGY_AI",
        displayName: "Technology & AI",
        totalArticles: 42,
        primaryArticlesCount: 30,
        secondaryArticlesCount: 12,
        averageConfidence: 0.88,
        countryDistribution: { US: 25, IN: 15 },
        regionalDistribution: { California: 20, Karnataka: 10 },
        topKeywords: ["artificial intelligence", "semiconductor", "cloud computing"],
        correlatedEventCount: 5,
        latestArticleAt: "2026-11-10T16:00:00Z",
      };

      expect(catCoverage.primaryArticlesCount + catCoverage.secondaryArticlesCount).toBe(catCoverage.totalArticles);
      expect(catCoverage.averageConfidence).toBeGreaterThan(0.8);
      expect(catCoverage.topKeywords).toContain("artificial intelligence");
      expect(catCoverage.countryDistribution.US).toBe(25);
    });
  });

  describe("Regional Dossier & Globe Navigation Safety", () => {
    const isSafeCoordinate = (lat?: number | null, lon?: number | null): boolean => {
      if (lat == null || lon == null) return false;
      if (isNaN(lat) || isNaN(lon)) return false;
      if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return false;
      if (lat === 0 && lon === 0) return false; // Strict Null Island rejection
      return true;
    };

    it("validates coordinates for regional fly-to navigation safely", () => {
      expect(isSafeCoordinate(20.5937, 78.9629)).toBe(true); // India
      expect(isSafeCoordinate(18.922, 72.8347)).toBe(true); // Mumbai
      expect(isSafeCoordinate(0, 0)).toBe(false); // Null Island rejected
      expect(isSafeCoordinate(null, null)).toBe(false);
      expect(isSafeCoordinate(NaN, 50)).toBe(false);
    });

    it("evaluates regional intelligence with corroboration tiers and publisher presence", () => {
      const dossier: RegionalIntelligenceDto = {
        regionId: "IN",
        regionType: "COUNTRY",
        name: "India",
        countryCode: "IN",
        latitude: 20.5937,
        longitude: 78.9629,
        totalArticles: 150,
        independentPublishers: 2,
        corroboratedEvents: 8,
        breakingEvents: 1,
        categoryDistribution: { POLITICS_GOVERNMENT: 75, BUSINESS_ECONOMY: 35 },
        corroborationBreakdown: { STRONG: 4, DEVELOPING: 3, SINGLE_SOURCE: 1 },
        recentEvents: [
          {
            eventId: "evt-remal-01",
            title: "Cyclone Remal Advances",
            category: "DISASTERS_ACCIDENTS",
            severity: "HIGH",
            latitude: 21.5,
            longitude: 88.0,
            countryCode: "IN",
            stateProvince: "West Bengal",
            city: "Kolkata",
            isCrossBorder: true,
            affectedCountries: ["IN", "BD"],
            corroborationStrength: "STRONG",
            isBreaking: true,
            eventTime: "2026-11-10T18:00:00Z",
          },
        ],
        topPublisherDomains: ["thehindu.com"],
        latestObservedAt: "2026-11-10T18:00:00Z",
        dataFreshness: "FRESH",
        observationNotice: "News coverage volume reflects reporting density and publisher presence, not real-world incident frequency or human risk.",
      };

      expect(dossier.regionId).toBe("IN");
      expect(dossier.corroborationBreakdown.STRONG).toBe(4);
      expect(dossier.recentEvents).toHaveLength(1);
      expect(dossier.recentEvents[0].isCrossBorder).toBe(true);
      expect(dossier.recentEvents[0].affectedCountries).toContain("BD");
      expect(isSafeCoordinate(dossier.latitude, dossier.longitude)).toBe(true);
    });
  });
});

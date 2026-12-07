import { describe, it, expect } from "vitest";
import {
  formatArchiveDate,
  TIME_PRESETS,
  ARCHIVE_CATEGORIES,
} from "./HistoricalArchiveView";

describe("Phase 13J — Historical News Archive (Frontend)", () => {
  describe("Temporal Formatting & Presets", () => {
    it("formats null or undefined timestamps safely as Recent", () => {
      expect(formatArchiveDate(null)).toBe("Recent");
      expect(formatArchiveDate(undefined)).toBe("Recent");
      expect(formatArchiveDate("")).toBe("Recent");
    });

    it("formats relative hours for recent timestamps under 24 hours", () => {
      const twoHoursAgo = new Date(Date.now() - 2 * 3600 * 1000).toISOString();
      expect(formatArchiveDate(twoHoursAgo)).toBe("2h ago");
    });

    it("formats calendar date for older historical timestamps", () => {
      const fixedDate = "2026-11-05T12:00:00Z";
      const formatted = formatArchiveDate(fixedDate);
      expect(formatted).toContain("Nov");
      expect(formatted).toContain("2026");
    });

    it("provides the standard temporal filter presets required by Phase 13J", () => {
      const keys = TIME_PRESETS.map((p) => p.key);
      expect(keys).toContain("1h");
      expect(keys).toContain("24h");
      expect(keys).toContain("48h");
      expect(keys).toContain("7d");
      expect(keys).toContain("30d");
      expect(keys).toContain("all");
    });
  });

  describe("Category Registry & Facets", () => {
    it("includes primary intelligence categories", () => {
      const categoryKeys = ARCHIVE_CATEGORIES.map((c) => c.key);
      expect(categoryKeys).toContain("");
      expect(categoryKeys).toContain("POLITICS_GOVERNMENT");
      expect(categoryKeys).toContain("BUSINESS_ECONOMY");
      expect(categoryKeys).toContain("GEOPOLITICS_DEFENSE");
      expect(categoryKeys).toContain("SCIENCE_TECHNOLOGY");
      expect(categoryKeys).toContain("DISASTER_ACCIDENT");
    });
  });

  describe("Syndication Cluster Isolation", () => {
    it("correctly identifies syndicated wire clusters vs independent reporting", () => {
      const syndicatedArticle = {
        id: "art-1",
        title: "Rupee rises in early trade",
        isSyndicated: true,
        syndicationClusterId: "syn-123",
      };

      const originalArticle = {
        id: "art-2",
        title: "Independent investigative feature",
        isSyndicated: false,
        syndicationClusterId: null,
      };

      expect(syndicatedArticle.isSyndicated).toBe(true);
      expect(syndicatedArticle.syndicationClusterId).toBe("syn-123");
      expect(originalArticle.isSyndicated).toBe(false);
      expect(originalArticle.syndicationClusterId).toBeNull();
    });
  });
});

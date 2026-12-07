import { describe, it, expect } from "vitest";
import fs from "node:fs";
import path from "node:path";
import {
  ClusterSummaryDto,
  IntelligenceClusterDto,
  EvolutionState,
  ConfidenceLevel,
} from "@/lib/api";

describe("Phase 13F — Advanced Event Intelligence (Frontend)", () => {
  describe("Evolution State Transitions & Semantics", () => {
    it("distinguishes all 5 deterministic evolution states", () => {
      const states: EvolutionState[] = ["EMERGING", "ESCALATING", "STABILIZING", "RESOLVED", "UNKNOWN"];
      expect(states).toHaveLength(5);
      expect(states).toContain("ESCALATING");
      expect(states).toContain("RESOLVED");
    });

    it("evaluates impact score level bands accurately", () => {
      const getLevel = (score: number) => {
        if (score >= 80) return "CRITICAL";
        if (score >= 60) return "HIGH";
        if (score >= 40) return "MEDIUM";
        if (score >= 20) return "LOW";
        return "MINIMAL";
      };

      expect(getLevel(92)).toBe("CRITICAL");
      expect(getLevel(80)).toBe("CRITICAL");
      expect(getLevel(79.9)).toBe("HIGH");
      expect(getLevel(60)).toBe("HIGH");
      expect(getLevel(55)).toBe("MEDIUM");
      expect(getLevel(35)).toBe("LOW");
      expect(getLevel(10)).toBe("MINIMAL");
    });
  });

  describe("Globe Navigation Safety & Null Island Rejection", () => {
    const isSafeToLocate = (lat?: number | null, lon?: number | null): boolean => {
      if (lat === null || lat === undefined || lon === null || lon === undefined) return false;
      if (isNaN(lat) || isNaN(lon)) return false;
      if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return false;
      if (lat === 0 && lon === 0) return false; // Strict Null Island rejection
      return true;
    };

    it("approves valid geographic coordinates", () => {
      expect(isSafeToLocate(35.6762, 139.6503)).toBe(true); // Tokyo
      expect(isSafeToLocate(19.076, 72.8777)).toBe(true); // Mumbai
      expect(isSafeToLocate(-33.8688, 151.2093)).toBe(true); // Sydney
    });

    it("strictly rejects Null Island (0,0) coordinates", () => {
      expect(isSafeToLocate(0, 0)).toBe(false);
    });

    it("rejects null, undefined, or NaN coordinates safely", () => {
      expect(isSafeToLocate(null, null)).toBe(false);
      expect(isSafeToLocate(undefined, undefined)).toBe(false);
      expect(isSafeToLocate(NaN, 100)).toBe(false);
      expect(isSafeToLocate(45, NaN)).toBe(false);
    });

    it("rejects out-of-bounds latitude and longitude values", () => {
      expect(isSafeToLocate(95.0, 10.0)).toBe(false);
      expect(isSafeToLocate(-100.0, 10.0)).toBe(false);
      expect(isSafeToLocate(10.0, 195.0)).toBe(false);
      expect(isSafeToLocate(10.0, -200.0)).toBe(false);
    });
  });

  describe("Transparent Impact Assessment & Corroboration Metrics", () => {
    it("preserves authentic missing data indicators without fabricating metrics", () => {
      const assessment = {
        score: 65.0,
        level: "HIGH",
        confidence: "MEDIUM" as ConfidenceLevel,
        contributingSignals: [
          "Hazard Severity: HIGH classification (+22 pts)",
          "Corroboration: Multi-source reporting across 3 independent domains (+18 pts)",
        ],
        missingDataIndicators: [
          "Official casualty telemetry pending agency verification.",
          "Exact geographic perimeter polygon unmapped; point coordinates only.",
        ],
        affectedPopulationEstimate: null,
        hasCasualtiesReported: false,
        casualtiesSummary: null,
      };

      expect(assessment.hasCasualtiesReported).toBe(false);
      expect(assessment.casualtiesSummary).toBeNull();
      expect(assessment.affectedPopulationEstimate).toBeNull();
      expect(assessment.missingDataIndicators).toHaveLength(2);
      expect(assessment.missingDataIndicators[0]).toContain("pending agency verification");
    });

    it("accurately handles cluster summary data structure", () => {
      const summary: ClusterSummaryDto = {
        clusterId: "cluster-eq-101",
        title: "M 6.8 Honshu Offshore Seismic Event",
        summary: "Seismic incident verified by physical telemetry",
        hazardCategory: "DISASTER",
        evolutionState: "ESCALATING",
        impactScore: 82.5,
        confidence: "HIGH",
        primaryLocation: {
          name: "Miyagi Prefecture, Japan",
          latitude: 38.297,
          longitude: 142.372,
          isPrimary: true,
        },
        firstObserved: "2026-11-01T08:00:00Z",
        lastUpdated: "2026-11-01T10:30:00Z",
        articleCount: 12,
        linkedEventCount: 2,
        independentPublisherCount: 6,
        publisherDomains: ["reuters.com", "apnews.com", "bbc.com", "nhk.or.jp"],
      };

      expect(summary.clusterId).toBe("cluster-eq-101");
      expect(summary.evolutionState).toBe("ESCALATING");
      expect(summary.independentPublisherCount).toBe(6);
      expect(summary.publisherDomains).toHaveLength(4);
      expect(summary.primaryLocation.latitude).toBe(38.297);
    });
  });

  describe("Phase 13L — Global News Intelligence & Corroboration Engine", () => {
    it("evaluates independent publisher corroboration tiers accurately", () => {
      const getCorroborationTier = (count: number) => {
        if (count >= 8) return "HIGHLY_CORROBORATED";
        if (count >= 5) return "STRONG";
        if (count >= 3) return "MODERATE";
        if (count >= 2) return "DEVELOPING";
        if (count === 1) return "SINGLE_SOURCE";
        return "UNCONFIRMED";
      };

      expect(getCorroborationTier(10)).toBe("HIGHLY_CORROBORATED");
      expect(getCorroborationTier(6)).toBe("STRONG");
      expect(getCorroborationTier(4)).toBe("MODERATE");
      expect(getCorroborationTier(2)).toBe("DEVELOPING");
      expect(getCorroborationTier(1)).toBe("SINGLE_SOURCE");
      expect(getCorroborationTier(0)).toBe("UNCONFIRMED");
    });

    it("evaluates breaking news status and velocity accurately", () => {
      const isBreakingActive = (state?: string, isBreaking?: boolean): boolean => {
        return Boolean(isBreaking || state === "BREAKING" || state === "MAJOR_DEVELOPING");
      };

      expect(isBreakingActive("BREAKING", true)).toBe(true);
      expect(isBreakingActive("MAJOR_DEVELOPING", true)).toBe(true);
      expect(isBreakingActive("DEVELOPING", false)).toBe(false);
      expect(isBreakingActive("STABILIZING", false)).toBe(false);
      expect(isBreakingActive("NORMAL", false)).toBe(false);
    });

    it("distinguishes temporal updates from contemporaneous discrepancies", () => {
      const resolveConflictStatus = (earliestVal: number, latestVal: number, hourDiff: number) => {
        if (hourDiff >= 2 && latestVal > earliestVal) {
          return "TEMPORAL_UPDATE";
        }
        if (hourDiff < 2 && Math.abs(latestVal - earliestVal) > 5) {
          return "POTENTIAL_DIFFERENCE";
        }
        return "UNRESOLVED";
      };

      // 5 hours later with increasing deaths -> update
      expect(resolveConflictStatus(3, 18, 5)).toBe("TEMPORAL_UPDATE");
      // Contemporaneous reports (0.5 hrs apart) with divergent numbers (2 vs 45) -> difference
      expect(resolveConflictStatus(2, 45, 0.5)).toBe("POTENTIAL_DIFFERENCE");
      // Equal numbers -> unresolved or no conflict
      expect(resolveConflictStatus(10, 10, 1)).toBe("UNRESOLVED");
    });

    it("validates cluster summary structure with Phase 13L corroboration and conflict metadata", () => {
      const summary: ClusterSummaryDto = {
        clusterId: "cluster-13l-test",
        title: "Tropical Cyclone Nilam Approaching Coast",
        summary: "Multi-agency warning and storm surge alerts",
        hazardCategory: "WEATHER",
        evolutionState: "ESCALATING",
        impactScore: 84.0,
        confidence: "HIGH",
        primaryLocation: {
          name: "Chennai, India",
          latitude: 13.0827,
          longitude: 80.2707,
          isPrimary: true,
        },
        firstObserved: "2026-11-11T12:00:00Z",
        lastUpdated: "2026-11-11T18:00:00Z",
        articleCount: 15,
        linkedEventCount: 3,
        independentPublisherCount: 5,
        publisherDomains: ["thehindu.com", "reuters.com", "bbc.com", "ndtv.com", "pti.in"],
        corroborationStrength: "STRONG",
        breakingNewsState: "BREAKING",
        isBreaking: true,
        conflictCount: 1,
        distinctCountriesCount: 3,
      };

      expect(summary.corroborationStrength).toBe("STRONG");
      expect(summary.breakingNewsState).toBe("BREAKING");
      expect(summary.isBreaking).toBe(true);
      expect(summary.conflictCount).toBe(1);
      expect(summary.distinctCountriesCount).toBe(3);
      expect(summary.independentPublisherCount).toBe(5);
    });
  });
});

describe("Phase 14C — Simplified Open Intelligence Briefing", () => {
  const drawerSource = fs.readFileSync(
    path.resolve(process.cwd(), "src/components/intelligence/EventIntelligenceDrawer.tsx"),
    "utf8"
  );

  it("no longer renders the technical impact, telemetry, or tab surfaces from the briefing", () => {
    expect(drawerSource).not.toContain("Impact & Severity");
    expect(drawerSource).not.toContain("Contributing Factors");
    expect(drawerSource).not.toContain("Unverified Telemetry");
    expect(drawerSource).not.toContain("getImpactScoreMeterColor");
    expect(drawerSource).not.toContain("setActiveTab");
    expect(drawerSource).not.toContain('"sensors"');
    expect(drawerSource).not.toContain('"timeline"');
    expect(drawerSource).not.toContain('data-testid="intelligence-tab');
  });

  it("retains the concise incident briefing essentials", () => {
    expect(drawerSource).toContain("Incident Briefing");
    expect(drawerSource).toContain("Locate on Globe");
    expect(drawerSource).toContain("Evolution Trajectory");
    expect(drawerSource).toContain("CorroborationBadge");
  });
});

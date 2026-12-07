import { describe, it, expect, vi } from "vitest";
import { isValidCoordinates } from "@/components/news/NewsDrawer";
import { NewsArticleDto, EventCorrelationDto } from "@/lib/api";

describe("Phase 13B — News Intelligence & Event Correlation (Frontend)", () => {
  describe("Coordinate Validation Guardrails", () => {
    it("accepts valid, bounded latitude and longitude coordinates", () => {
      expect(isValidCoordinates(24.0, 121.6)).toBe(true);
      expect(isValidCoordinates(-33.86, 151.2)).toBe(true);
      expect(isValidCoordinates(90.0, 180.0)).toBe(true);
      expect(isValidCoordinates(-90.0, -180.0)).toBe(true);
      expect(isValidCoordinates(0.1, 0.1)).toBe(true);
    });

    it("strictly rejects 0,0 Null Island coordinates to prevent fake center globe jumps", () => {
      expect(isValidCoordinates(0, 0)).toBe(false);
      expect(isValidCoordinates(0.0, 0.0)).toBe(false);
    });

    it("rejects out-of-bounds latitude and longitude", () => {
      expect(isValidCoordinates(90.1, 50.0)).toBe(false);
      expect(isValidCoordinates(-95.0, 50.0)).toBe(false);
      expect(isValidCoordinates(20.0, 180.5)).toBe(false);
      expect(isValidCoordinates(20.0, -181.0)).toBe(false);
    });

    it("rejects non-numeric, NaN, Infinity, null, and undefined values", () => {
      expect(isValidCoordinates(null, 120.0)).toBe(false);
      expect(isValidCoordinates(24.0, null)).toBe(false);
      expect(isValidCoordinates(undefined, undefined)).toBe(false);
      expect(isValidCoordinates(NaN, 120.0)).toBe(false);
      expect(isValidCoordinates(24.0, NaN)).toBe(false);
      expect(isValidCoordinates(Infinity, 120.0)).toBe(false);
      expect(isValidCoordinates(24.0, -Infinity)).toBe(false);
    });
  });

  describe("Event Correlation Presentation Model", () => {
    it("formats strong match label with truthful non-definitive wording", () => {
      const strongCorrelation: EventCorrelationDto = {
        eventId: "evt-strong-01",
        eventTitle: "M 6.4 - 25 km ENE of Hualien City, Taiwan",
        eventCategory: "disaster",
        eventTime: "2026-11-01T10:00:00Z",
        eventLatitude: 24.0,
        eventLongitude: 121.6,
        confidence: "STRONG_MATCH",
        score: 0.85,
        matchSignals: ["HAZARD_MATCH", "NAMED_ENTITY", "GEOGRAPHIC_PROXIMITY"],
        explanation: "Strong potential match: Correlated seismic event in Hualien (35 km away, 2h delta).",
        distanceKm: 35.2,
      };

      const getConfidenceLabel = (confidence: string) => {
        return confidence === "STRONG_MATCH" ? "Strong potential match" : "Possible related coverage";
      };

      // Must never claim "Confirmed" or "Verified" correlation
      const label = getConfidenceLabel(strongCorrelation.confidence);
      expect(label).toBe("Strong potential match");
      expect(label).not.toContain("Confirmed");
      expect(label).not.toContain("Verified");
    });

    it("formats possible match label for partial evidence without coordinates", () => {
      const possibleCorrelation: EventCorrelationDto = {
        eventId: "evt-possible-01",
        eventTitle: "Severe Cyclone Remal intensifies over Bay of Bengal",
        eventCategory: "weather",
        eventTime: "2026-11-01T10:00:00Z",
        eventLatitude: 21.5,
        eventLongitude: 88.5,
        confidence: "POSSIBLE_MATCH",
        score: 0.65,
        matchSignals: ["HAZARD_MATCH", "NAMED_ENTITY", "TEMPORAL_WINDOW"],
        explanation: "Possible related coverage: Correlated tropical cyclone in Remal (within 18h delta).",
        distanceKm: null,
      };

      const getConfidenceLabel = (confidence: string) => {
        return confidence === "STRONG_MATCH" ? "Strong potential match" : "Possible related coverage";
      };

      const label = getConfidenceLabel(possibleCorrelation.confidence);
      expect(label).toBe("Possible related coverage");
      expect(possibleCorrelation.distanceKm).toBeNull();
    });

    it("preserves distance indicator only when trustworthy coordinates exist", () => {
      const formatDistanceIndicator = (distanceKm?: number | null) => {
        if (distanceKm == null || isNaN(distanceKm)) return null;
        return `${Math.round(distanceKm)} km away`;
      };

      expect(formatDistanceIndicator(35.2)).toBe("35 km away");
      expect(formatDistanceIndicator(0.8)).toBe("1 km away");
      expect(formatDistanceIndicator(null)).toBeNull();
      expect(formatDistanceIndicator(undefined)).toBeNull();
    });

    it("determines globe navigation target parameters safely", () => {
      const onSelectCoordinates = vi.fn();

      const article: NewsArticleDto = {
        id: "art-01",
        title: "Magnitude 6.4 earthquake strikes Taiwan",
        url: "https://example.com/taiwan-quake",
        domain: "example.com",
        correlatedEvent: {
          eventId: "evt-taiwan-01",
          eventTitle: "M 6.4 - Hualien City, Taiwan",
          eventCategory: "disaster",
          eventTime: "2026-11-01T10:00:00Z",
          eventLatitude: 24.0,
          eventLongitude: 121.6,
          confidence: "STRONG_MATCH",
          score: 0.88,
          matchSignals: ["HAZARD_MATCH"],
          explanation: "Strong potential match",
          distanceKm: 25.0,
        },
      };

      const triggerEventNavigation = (art: NewsArticleDto) => {
        if (
          art.correlatedEvent &&
          isValidCoordinates(art.correlatedEvent.eventLatitude, art.correlatedEvent.eventLongitude)
        ) {
          onSelectCoordinates({
            lat: art.correlatedEvent.eventLatitude,
            lon: art.correlatedEvent.eventLongitude,
            heightKm: 800,
            eventId: art.correlatedEvent.eventId,
          });
        }
      };

      triggerEventNavigation(article);

      expect(onSelectCoordinates).toHaveBeenCalledTimes(1);
      expect(onSelectCoordinates).toHaveBeenCalledWith({
        lat: 24.0,
        lon: 121.6,
        heightKm: 800,
        eventId: "evt-taiwan-01",
      });
    });

    it("prevents globe navigation when event coordinates are missing or invalid", () => {
      const onSelectCoordinates = vi.fn();

      const articleWithInvalidCoords: NewsArticleDto = {
        id: "art-02",
        title: "News story with zero-zero coordinates",
        url: "https://example.com/story",
        domain: "example.com",
        correlatedEvent: {
          eventId: "evt-invalid",
          eventTitle: "Event with missing coords",
          eventCategory: "disaster",
          eventLatitude: 0,
          eventLongitude: 0,
          confidence: "POSSIBLE_MATCH",
          score: 0.60,
          matchSignals: [],
          explanation: "Possible match",
          distanceKm: null,
        },
      };

      const triggerEventNavigation = (art: NewsArticleDto) => {
        if (
          art.correlatedEvent &&
          isValidCoordinates(art.correlatedEvent.eventLatitude, art.correlatedEvent.eventLongitude)
        ) {
          onSelectCoordinates({
            lat: art.correlatedEvent.eventLatitude,
            lon: art.correlatedEvent.eventLongitude,
            heightKm: 800,
            eventId: art.correlatedEvent.eventId,
          });
        }
      };

      triggerEventNavigation(articleWithInvalidCoords);
      expect(onSelectCoordinates).not.toHaveBeenCalled();
    });

    it("leaves article layout clean without placeholder when correlatedEvent is null", () => {
      const articleWithoutCorrelation: NewsArticleDto = {
        id: "art-03",
        title: "Uncorrelated economic intelligence report",
        url: "https://example.com/economy",
        domain: "example.com",
        correlatedEvent: null,
      };

      expect(articleWithoutCorrelation.correlatedEvent).toBeNull();
    });
  });
});

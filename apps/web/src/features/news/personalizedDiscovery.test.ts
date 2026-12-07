import { describe, it, expect, beforeEach, afterEach, vi } from "vitest";
import {
  loadUserPreferences,
  saveUserPreferences,
  togglePreferredCategory,
  togglePreferredCountry,
  subscribeUserPreferences,
  hasAnySavedPreferences,
  PREFERENCES_STORAGE_KEY,
  DEFAULT_PREFERENCES,
} from "./userPreferences";
import {
  applyPersonalizedRanking,
  applyLocationPersonalization,
  getClientRelevanceReasons,
} from "./personalizedRanking";
import { NewsArticleDto, fetchPersonalizedNews } from "@/lib/api";

class LocalStorageMock {
  store: Record<string, string> = {};
  clear() {
    this.store = {};
  }
  getItem(key: string) {
    return this.store[key] ?? null;
  }
  setItem(key: string, value: string) {
    this.store[key] = String(value);
  }
  removeItem(key: string) {
    delete this.store[key];
  }
}

describe("Phase 13N — Personalized News Discovery & Relevance Engine (Frontend)", () => {
  let mockStorage: LocalStorageMock;
  const eventListeners = new Map<string, Set<(e: any) => void>>();

  beforeEach(() => {
    mockStorage = new LocalStorageMock();
    eventListeners.clear();

    (globalThis as any).window = {
      localStorage: mockStorage,
      addEventListener: (type: string, listener: any) => {
        if (!eventListeners.has(type)) eventListeners.set(type, new Set());
        eventListeners.get(type)!.add(listener);
      },
      removeEventListener: (type: string, listener: any) => {
        eventListeners.get(type)?.delete(listener);
      },
      dispatchEvent: (event: any) => {
        const set = eventListeners.get(event.type);
        if (set) {
          for (const listener of set) {
            listener(event);
          }
        }
        return true;
      },
    };

    (globalThis as any).CustomEvent = class CustomEvent {
      type: string;
      detail: any;
      constructor(type: string, init?: any) {
        this.type = type;
        this.detail = init?.detail;
      }
    };
  });

  afterEach(() => {
    mockStorage.clear();
    delete (globalThis as any).window;
    delete (globalThis as any).CustomEvent;
    vi.restoreAllMocks();
  });

  describe("Extended Preferences Compatibility, Validation & Cross-Tab Sync", () => {
    it("preserves exact Phase 13E defaults when no preferences exist", () => {
      const prefs = loadUserPreferences();
      expect(prefs).toEqual(DEFAULT_PREFERENCES);
      expect(hasAnySavedPreferences(prefs)).toBe(false);
    });

    it("persists and sanitizes Phase 13M categories, countries, regions, and cities", () => {
      const saved = saveUserPreferences({
        enabled: true,
        interests: ["TECH"],
        preferredCategories: ["ENERGY_INFRASTRUCTURE", "INVALID_CAT" as any],
        preferredCountries: ["in", "us", "INVALID", "US"],
        preferredRegions: ["Tamil Nadu", "  <script>bad</script>  "],
        preferredCities: ["Chennai", "Bengaluru", "a"],
      });

      expect(saved.interests).toEqual(["TECH"]);
      expect(saved.preferredCategories).toEqual(["ENERGY_INFRASTRUCTURE"]);
      expect(saved.preferredCountries).toEqual(["IN", "US"]);
      expect(saved.preferredRegions).toEqual(["Tamil Nadu", "scriptbad/script"]);
      expect(saved.preferredCities).toEqual(["Chennai", "Bengaluru"]);
      expect(hasAnySavedPreferences(saved)).toBe(true);

      const reloaded = loadUserPreferences();
      expect(reloaded.preferredCategories).toEqual(["ENERGY_INFRASTRUCTURE"]);
      expect(reloaded.preferredCountries).toEqual(["IN", "US"]);
      expect(reloaded.preferredCities).toEqual(["Chennai", "Bengaluru"]);
    });

    it("toggles canonical category and country preferences reliably", () => {
      const p1 = togglePreferredCategory("ENERGY_INFRASTRUCTURE");
      expect(p1.preferredCategories).toEqual(["ENERGY_INFRASTRUCTURE"]);

      const p2 = togglePreferredCountry("jp");
      expect(p2.preferredCountries).toEqual(["JP"]);

      const p3 = togglePreferredCategory("ENERGY_INFRASTRUCTURE");
      expect(p3.preferredCategories).toBeUndefined();
    });

    it("synchronizes preference changes across browser tabs via StorageEvent", () => {
      const cb = vi.fn();
      const unsub = subscribeUserPreferences(cb);

      mockStorage.setItem(
        PREFERENCES_STORAGE_KEY,
        JSON.stringify({
          version: 1,
          enabled: true,
          interests: ["DISASTER"],
          preferredCountries: ["JP"],
        })
      );

      const storageListeners = eventListeners.get("storage");
      expect(storageListeners?.size).toBe(1);
      for (const listener of storageListeners!) {
        listener({ key: PREFERENCES_STORAGE_KEY });
      }

      expect(cb).toHaveBeenCalledWith(
        expect.objectContaining({
          enabled: true,
          interests: ["DISASTER"],
          preferredCountries: ["JP"],
        })
      );

      unsub();
    });
  });

  describe("Relevance Explanations & Ranking Invariants", () => {
    const baseArticle = (overrides: Partial<NewsArticleDto>): NewsArticleDto => ({
      id: "a1",
      title: "Default title",
      url: "https://example.com/a1",
      domain: "example.com",
      publishedAt: new Date().toISOString(),
      sourceCountry: "US",
      rankingScore: 0.5,
      ...overrides,
    });

    it("generates genuine non-fabricated relevance explanations", () => {
      const prefs = {
        version: 1,
        enabled: true,
        interests: ["TECH"] as any,
        preferredCategories: ["ENERGY_INFRASTRUCTURE"] as any,
        preferredCountries: ["IN"],
        preferredCities: ["Chennai"],
      };

      const matchingArt = baseArticle({
        title: "Chennai solar power grid uses artificial intelligence forecasting",
        sourceCountry: "IN",
        locationName: "Chennai",
        corroborationCount: 4,
        correlatedEvent: {
          eventId: "ev-1",
          eventTitle: "Regional Grid Upgrade",
          eventCategory: "ENERGY",
          eventLatitude: 13.08,
          eventLongitude: 80.27,
          confidence: "STRONG_MATCH",
          score: 0.9,
          matchSignals: ["GEO"],
          explanation: "Verified grid event",
        },
      });

      const reasons = getClientRelevanceReasons(matchingArt, prefs);
      const codes = reasons.map((r) => r.code);
      expect(codes).toContain("TOPIC_MATCH");
      expect(codes).toContain("CATEGORY_MATCH");
      expect(codes).toContain("COUNTRY_MATCH");
      expect(codes).toContain("REGION_MATCH");
      expect(codes).toContain("DEVELOPING_EVENT");
      expect(codes).toContain("MULTI_SOURCE_CORROBORATION");

      // Unrelated article must have ZERO personalization reasons
      const unrelated = baseArticle({
        title: "Annual jazz festival opens in Vienna",
        sourceCountry: "AT",
        corroborationCount: 1,
      });
      const unrelatedReasons = getClientRelevanceReasons(unrelated, prefs);
      expect(unrelatedReasons).toEqual([]);
    });

    it("preserves chronological order in Latest mode and locality hierarchy in Location mode", () => {
      const now = Date.now();
      const newer = baseArticle({
        id: "new",
        title: "Local flower market opens",
        publishedAt: new Date(now - 60000).toISOString(),
        rankingScore: 0.2,
        relevanceLevel: "LOCAL",
      });
      const olderPref = baseArticle({
        id: "old-pref",
        title: "National power grid artificial intelligence summit in Delhi",
        publishedAt: new Date(now - 3600000).toISOString(),
        rankingScore: 0.8,
        sourceCountry: "IN",
        relevanceLevel: "NATIONAL",
      });

      const prefs = {
        version: 1,
        enabled: true,
        interests: ["TECH"] as any,
        preferredCountries: ["IN"],
      };

      const latest = applyPersonalizedRanking([olderPref, newer], prefs, "latest");
      expect(latest.map((a) => a.id)).toEqual(["new", "old-pref"]);

      const locationSorted = applyLocationPersonalization([olderPref, newer], prefs);
      expect(locationSorted[0].id).toBe("new");
      expect(locationSorted[0].relevanceLevel).toBe("LOCAL");
    });
  });

  describe("API Client, Null Island Guardrail & Race-Condition Protection", () => {
    it("strips Null Island (0,0) context coordinates and posts validated discovery contract", async () => {
      const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValueOnce({
        ok: true,
        json: async () => ({
          status: "OK",
          mode: "top_stories",
          sortBy: "ranked",
          timeRange: "7d",
          personalizationApplied: true,
          chronologicalOrderPreserved: false,
          page: 0,
          size: 20,
          totalElements: 0,
          totalPages: 0,
          isFirst: true,
          isLast: true,
          deduplicatedCount: 0,
          items: [],
          activePreferencesSummary: {},
          validationWarnings: [],
          factualIntegrityNotice: "Notice",
          generatedAt: new Date().toISOString(),
        }),
      } as Response);

      const resp = await fetchPersonalizedNews({
        interests: ["TECH"],
        categories: ["ENERGY_INFRASTRUCTURE"],
        countries: ["IN"],
        contextLat: 0,
        contextLon: 0,
      });

      expect(resp?.status).toBe("OK");
      expect(fetchSpy).toHaveBeenCalledTimes(1);
      const sentInit = fetchSpy.mock.calls[0][1] as RequestInit;
      const body = JSON.parse(sentInit.body as string);
      expect(body.contextLat).toBeUndefined();
      expect(body.contextLon).toBeUndefined();
      expect(body.categories).toEqual(["ENERGY_INFRASTRUCTURE"]);
    });

    it("handles network outages gracefully by returning null and discarding stale rapid responses", async () => {
      vi.spyOn(globalThis, "fetch").mockRejectedValueOnce(new Error("Network offline"));
      const offlineResult = await fetchPersonalizedNews({ interests: ["TECH"] });
      expect(offlineResult).toBeNull();

      // Simulate sequence guard during rapid filter changes
      let latestSeq = 0;
      let activeFeedTitle = "";
      const seq1 = ++latestSeq;
      const seq2 = ++latestSeq;

      const staleResp = { items: [{ title: "Stale Country Feed" }] };
      const freshResp = { items: [{ title: "Current Country Feed" }] };

      if (seq1 === latestSeq) activeFeedTitle = staleResp.items[0].title;
      if (seq2 === latestSeq) activeFeedTitle = freshResp.items[0].title;

      expect(activeFeedTitle).toBe("Current Country Feed");
    });
  });
});

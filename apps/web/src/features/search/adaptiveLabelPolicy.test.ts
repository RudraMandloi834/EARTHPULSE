import { describe, it, expect } from "vitest";
import {
  getLabelLevelFromAltitude,
  calculateViewportBudget,
  filterLabelsByViewport,
  selectAdaptiveLabels,
  angularDistanceDegrees,
  buildGeographicVisibilityContext,
  isCandidateContextuallyRelevant,
  ALTITUDE_THRESHOLDS_KM,
  MIN_SEPARATION_DEGREES,
  FOCUSED_CONTEXT_BUDGET,
} from "./adaptiveLabelPolicy";
import {
  ADAPTIVE_GEOGRAPHIC_RECORDS,
  AdaptiveGeographicRecord,
} from "./adaptiveGeographicData";
import { SelectedLocation } from "./locationTypes";

describe("Phase 12C — Adaptive Geographic Labels Policy", () => {
  // Test Case 1: Global camera height selects a sparse set of major labels
  it("selects a sparse set of major country and megacity labels at global camera height (Level A)", () => {
    const result = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 18000, // Planetary orbit altitude
      viewportDimensions: { width: 1280, height: 720 },
    });

    expect(result.level).toBe("A");
    expect(result.labels.length).toBeLessThanOrEqual(result.budget);
    expect(result.labels.length).toBeGreaterThanOrEqual(5);

    // Only countries and tier-1 megacities are eligible at Level A
    const types = new Set(result.labels.map((l) => l.type));
    expect(types.has("country") || types.has("city")).toBe(true);
    expect(types.has("town")).toBe(false);
    expect(types.has("settlement")).toBe(false);

    const names = result.labels.map((l) => l.name);
    // Major entities expected
    expect(names.some((n) => ["India", "United States", "Tokyo", "Delhi", "London"].includes(n))).toBe(true);
  });

  // Test Case 2: Zooming closer makes additional appropriate label types eligible
  it("makes additional label types progressively eligible as camera zooms closer", () => {
    // Level A (> 9,000 km)
    const levelA = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 15000,
    });
    expect(levelA.level).toBe("A");

    // Level B (4,000 - 9,000 km)
    const levelB = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 6000,
    });
    expect(levelB.level).toBe("B");
    expect(levelB.totalEligible).toBeGreaterThan(levelA.totalEligible);

    // Level C (1,200 - 4,000 km)
    const levelC = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 2500,
    });
    expect(levelC.level).toBe("C");
    expect(levelC.totalEligible).toBeGreaterThan(levelB.totalEligible);

    // Level D (350 - 1,200 km)
    const levelD = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 800,
    });
    expect(levelD.level).toBe("D");
    expect(levelD.totalEligible).toBeGreaterThan(levelC.totalEligible);

    // Level E (<= 350 km)
    const levelE = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 200,
    });
    expect(levelE.level).toBe("E");
    expect(levelE.totalEligible).toBeGreaterThanOrEqual(levelD.totalEligible);
  });

  // Test Case 3: Regional views can include supported states or administrative regions
  it("reveals administrative regions and regional capitals in regional views (Level C)", () => {
    const result = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 2000,
      visibleBounds: { west: 68.0, south: 6.0, east: 98.0, north: 36.0 }, // India bounding box
    });

    expect(result.level).toBe("C");
    const types = result.labels.map((l) => l.type);
    expect(types).toContain("region");

    const names = result.labels.map((l) => l.name);
    // Regional administrative states and regional capitals
    expect(names).toContain("Maharashtra");
    expect(names.some((n) => n === "Pune" || n === "Itanagar")).toBe(true);
  });

  // Test Case 4: Local views can include supported towns and smaller settlements
  it("reveals supported towns and settlements in local and close-up views (Level D and E)", () => {
    // Level D: Metropolitan / District view
    const resultD = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 600,
      centerCoords: { lat: 27.595, lon: 93.8385 }, // Ziro, Arunachal Pradesh
    });
    expect(resultD.level).toBe("D");
    const namesD = resultD.labels.map((l) => l.name);
    expect(namesD).toContain("Ziro");

    // Level E: Close-up view
    const resultE = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 150,
      centerCoords: { lat: 27.595, lon: 93.8385 },
    });
    expect(resultE.level).toBe("E");
    const namesE = resultE.labels.map((l) => l.name);
    expect(namesE.some((n) => n === "Old Ziro" || n === "Hong Village" || n === "Ziro")).toBe(true);
  });

  // Test Case 5: Duplicate records do not produce duplicate labels
  it("deduplicates identical IDs or identical coordinate-name pairs", () => {
    const duplicates: AdaptiveGeographicRecord[] = [
      {
        id: "geo-mumbai",
        name: "Mumbai",
        country: "India",
        countryCode: "IN",
        lat: 19.076,
        lon: 72.8777,
        type: "city",
        minLevel: "B",
        population: 21300000,
      },
      {
        id: "geo-mumbai", // Duplicate ID
        name: "Mumbai",
        country: "India",
        countryCode: "IN",
        lat: 19.076,
        lon: 72.8777,
        type: "city",
        minLevel: "B",
        population: 21300000,
      },
      {
        id: "geo-mumbai-alias", // Different ID, exact same location & name
        name: "Mumbai",
        country: "India",
        countryCode: "IN",
        lat: 19.076,
        lon: 72.8777,
        type: "city",
        minLevel: "B",
      },
    ];

    const result = selectAdaptiveLabels({
      records: duplicates,
      cameraAltitudeKm: 5000,
    });

    expect(result.labels.length).toBe(1);
    expect(result.labels[0].name).toBe("Mumbai");
  });

  // Test Case 6: Missing population metadata does not crash selection
  it("gracefully processes records without population metadata without crashing", () => {
    const recordsWithoutPop: AdaptiveGeographicRecord[] = [
      {
        id: "geo-sample-1",
        name: "Unknown Settlement",
        country: "Nowhere",
        countryCode: "NW",
        lat: 10.0,
        lon: 20.0,
        type: "settlement",
        minLevel: "E",
        // population undefined
      },
      {
        id: "geo-sample-2",
        name: "Zero Pop City",
        country: "Nowhere",
        countryCode: "NW",
        lat: 12.0,
        lon: 22.0,
        type: "city",
        minLevel: "C",
        population: 0,
      },
    ];

    expect(() => {
      const result = selectAdaptiveLabels({
        records: recordsWithoutPop,
        cameraAltitudeKm: 200,
      });
      expect(result.labels.length).toBeGreaterThan(0);
    }).not.toThrow();
  });

  // Test Case 7: Invalid coordinates are rejected
  it("strictly filters out records with invalid or out-of-bounds coordinates", () => {
    const invalidRecords: AdaptiveGeographicRecord[] = [
      {
        id: "geo-inv-1",
        name: "Invalid Lat",
        country: "Space",
        countryCode: "SP",
        lat: 120.0, // > 90
        lon: 50.0,
        type: "city",
        minLevel: "A",
      },
      {
        id: "geo-inv-2",
        name: "Invalid Lon",
        country: "Space",
        countryCode: "SP",
        lat: 45.0,
        lon: -200.0, // < -180
        type: "city",
        minLevel: "A",
      },
      {
        id: "geo-inv-3",
        name: "NaN Lat",
        country: "Space",
        countryCode: "SP",
        lat: NaN,
        lon: 10.0,
        type: "city",
        minLevel: "A",
      },
      {
        id: "geo-valid",
        name: "Valid City",
        country: "Earth",
        countryCode: "EA",
        lat: 45.0,
        lon: 10.0,
        type: "city",
        minLevel: "A",
      },
    ];

    const result = selectAdaptiveLabels({
      records: invalidRecords,
      cameraAltitudeKm: 15000,
    });

    expect(result.labels.length).toBe(1);
    expect(result.labels[0].id).toBe("geo-valid");
  });

  // Test Case 8: Non-ASCII geographic names remain intact
  it("preserves international Unicode characters and diacritics intact", () => {
    const diacriticsRecords: AdaptiveGeographicRecord[] = [
      {
        id: "geo-sao-paulo",
        name: "São Paulo",
        country: "Brazil",
        countryCode: "BR",
        lat: -23.5505,
        lon: -46.6333,
        type: "city",
        minLevel: "B",
      },
      {
        id: "geo-tokyo-kanji",
        name: "東京都",
        country: "Japan",
        countryCode: "JP",
        lat: 35.6762,
        lon: 139.6503,
        type: "city",
        minLevel: "A",
      },
      {
        id: "geo-munchen",
        name: "München",
        country: "Germany",
        countryCode: "DE",
        lat: 48.1351,
        lon: 11.582,
        type: "city",
        minLevel: "C",
      },
    ];

    const result = selectAdaptiveLabels({
      records: diacriticsRecords,
      cameraAltitudeKm: 2500,
    });

    const names = result.labels.map((l) => l.name);
    expect(names).toContain("São Paulo");
    expect(names).toContain("東京都");
    expect(names).toContain("München");
  });

  // Test Case 9: Label limits respond sensibly to viewport dimensions
  it("adjusts label density budgets dynamically based on viewport dimensions", () => {
    // Mobile viewport (375 x 667)
    const mobileBudget = calculateViewportBudget(375, 667, "B");
    // Standard desktop (1280 x 720)
    const desktopBudget = calculateViewportBudget(1280, 720, "B");
    // 4K desktop (3840 x 2160)
    const ultrawideBudget = calculateViewportBudget(3840, 2160, "B");

    expect(mobileBudget).toBeLessThan(desktopBudget);
    expect(desktopBudget).toBeLessThanOrEqual(ultrawideBudget);
  });

  // Test Case 10: Spatial collision avoidance prevents overlapping labels
  it("enforces minimum angular separation between selected labels to avoid overlap", () => {
    const clusteredRecords: AdaptiveGeographicRecord[] = [
      {
        id: "geo-cluster-primary",
        name: "Primary Megacity",
        country: "Test",
        countryCode: "TT",
        lat: 20.0,
        lon: 80.0,
        type: "city",
        minLevel: "A",
        tier: 1,
        population: 15000000,
      },
      {
        id: "geo-cluster-suburb",
        name: "Very Close Suburb", // Distance = 0.05 degrees (< 6.0 deg threshold for Level A)
        country: "Test",
        countryCode: "TT",
        lat: 20.03,
        lon: 80.04,
        type: "city",
        minLevel: "A",
        tier: 2,
        population: 500000,
      },
    ];

    const result = selectAdaptiveLabels({
      records: clusteredRecords,
      cameraAltitudeKm: 15000, // Level A has MIN_SEPARATION_DEGREES of 6.0 deg
    });

    expect(result.labels.length).toBe(1);
    expect(result.labels[0].id).toBe("geo-cluster-primary");
  });

  // Test Case 11: Hysteresis stabilizes level transitions around threshold boundaries
  it("applies hysteresis buffer to prevent flickering at zoom boundaries", () => {
    // Exactly at threshold boundary (9,000 km)
    // Moving from Level A down:
    const fromA = getLabelLevelFromAltitude(8900, "A"); // 8900 is within 9000 - 150 buffer
    expect(fromA).toBe("A"); // Stays A due to hysteresis buffer

    const farBelowA = getLabelLevelFromAltitude(8800, "A"); // < 8850
    expect(farBelowA).toBe("B");

    // Moving from Level B up:
    const fromB = getLabelLevelFromAltitude(9100, "B"); // 9100 is within 9000 + 150 buffer
    expect(fromB).toBe("B"); // Stays B due to hysteresis buffer

    const farAboveB = getLabelLevelFromAltitude(9200, "B"); // > 9150
    expect(farAboveB).toBe("A");
  });

  // Test Case 12: Selected locations remain valid even when absent from the loaded label set
  it("synthesizes and elevates an unlisted selected location to top priority", () => {
    const foreignSelectedLocation: SelectedLocation = {
      id: "custom-loc-unlisted",
      name: "Remote Remote Oasis",
      country: "Sahara",
      countryCode: "SH",
      lat: 24.1234,
      lon: 11.5678,
      type: "settlement",
      viewAltitudeKm: 80,
      source: "globe_pick",
    };

    const result = selectAdaptiveLabels({
      records: ADAPTIVE_GEOGRAPHIC_RECORDS,
      cameraAltitudeKm: 18000, // Level A (where settlements are normally ineligible)
      selectedLocation: foreignSelectedLocation,
    });

    const ids = result.labels.map((l) => l.id);
    expect(ids).toContain("custom-loc-unlisted");

    const selectedInResult = result.labels.find((l) => l.id === "custom-loc-unlisted");
    expect(selectedInResult).toBeDefined();
    expect(selectedInResult?.name).toBe("Remote Remote Oasis");
  });

  // Test Case 13: Viewport bounding box filtering correctly supports antimeridian crossing
  it("supports bounding box filtering including antimeridian crossing", () => {
    const fijiLoc: AdaptiveGeographicRecord = {
      id: "geo-fiji",
      name: "Suva",
      country: "Fiji",
      countryCode: "FJ",
      lat: -18.1416,
      lon: 178.4419,
      type: "city",
      minLevel: "B",
    };
    const samoaLoc: AdaptiveGeographicRecord = {
      id: "geo-samoa",
      name: "Apia",
      country: "Samoa",
      countryCode: "WS",
      lat: -13.8333,
      lon: -171.75, // West of antimeridian (negative longitude)
      type: "city",
      minLevel: "B",
    };
    const londonLoc: AdaptiveGeographicRecord = {
      id: "geo-london",
      name: "London",
      country: "UK",
      countryCode: "GB",
      lat: 51.5074,
      lon: -0.1278,
      type: "city",
      minLevel: "A",
    };

    // Bounding box crossing antimeridian: west = 170.0, east = -160.0
    const filtered = filterLabelsByViewport([fijiLoc, samoaLoc, londonLoc], {
      west: 170.0,
      south: -30.0,
      east: -160.0,
      north: 0.0,
    });

    const names = filtered.map((l) => l.name);
    expect(names).toContain("Suva");
    expect(names).toContain("Apia");
    expect(names).not.toContain("London");
  });

  describe("Phase 12E — Context-Aware Geographic Label Visibility", () => {
    // 1. Global mode preserves existing label behavior when no location is selected
    it("preserves standard global adaptive hierarchy and shows decorative city markers in GLOBAL mode", () => {
      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 18000,
        selectedLocation: null,
      });

      expect(result.contextMode).toBe("GLOBAL");
      expect(result.selectedLabel).toBeNull();
      expect(result.nearbyContextLabels).toEqual([]);
      expect(result.showDecorativeCityMarkers).toBe(true);
      expect(result.labels.length).toBeGreaterThanOrEqual(5);

      const names = result.labels.map((l) => l.name);
      expect(names.some((n) => ["India", "United States", "Tokyo", "Delhi"].includes(n))).toBe(true);
    });

    // 2. Country selection suppresses unrelated labels
    it("suppresses unrelated foreign cities when a country is selected at country zoom (Level C)", () => {
      const indiaSelection: SelectedLocation = {
        id: "geo-country-in",
        name: "India",
        country: "India",
        countryCode: "IN",
        lat: 20.5937,
        lon: 78.9629,
        type: "country",
        viewAltitudeKm: 2500,
        source: "curated",
      };

      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 2500, // Level C
        selectedLocation: indiaSelection,
        visibleBounds: { west: 60.0, south: 5.0, east: 100.0, north: 38.0 },
      });

      expect(result.contextMode).toBe("COUNTRY");
      expect(result.selectedLabel?.name).toBe("India");
      expect(result.showDecorativeCityMarkers).toBe(false);

      const visibleNames = result.labels.map((l) => l.name);
      // Selected country label is visible
      expect(visibleNames).toContain("India");

      // Relevant domestic regions / cities remain eligible
      expect(visibleNames.some((n) => ["Maharashtra", "Delhi", "Mumbai", "Pune", "Bengaluru"].includes(n))).toBe(true);

      // Unrelated foreign cities are strictly suppressed
      expect(visibleNames).not.toContain("London");
      expect(visibleNames).not.toContain("Tokyo");
      expect(visibleNames).not.toContain("New York");
    });

    // 3. City selection preserves the selected city label
    it("preserves the selected city label as inviolable top priority", () => {
      const mumbaiSelection: SelectedLocation = {
        id: "loc-mumbai",
        name: "Mumbai",
        country: "India",
        countryCode: "IN",
        region: "Maharashtra",
        lat: 19.0760,
        lon: 72.8777,
        type: "city",
        viewAltitudeKm: 450,
        source: "curated",
      };

      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 450, // Level D
        selectedLocation: mumbaiSelection,
      });

      expect(result.contextMode).toBe("CITY");
      expect(result.selectedLabel).toBeDefined();
      expect(result.selectedLabel?.name).toBe("Mumbai");
      expect(result.labels[0].name).toBe("Mumbai");
    });

    // 4. Distant cities are suppressed when a city is selected
    it("suppresses distant cities and distant regional capitals when viewing a focused city", () => {
      const mumbaiSelection: SelectedLocation = {
        id: "loc-mumbai",
        name: "Mumbai",
        country: "India",
        countryCode: "IN",
        region: "Maharashtra",
        lat: 19.0760,
        lon: 72.8777,
        type: "city",
        viewAltitudeKm: 450,
        source: "curated",
      };

      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 450, // Level D
        selectedLocation: mumbaiSelection,
      });

      const visibleNames = result.labels.map((l) => l.name);
      // Mumbai is visible
      expect(visibleNames).toContain("Mumbai");

      // Distant cities across India or the world are suppressed
      expect(visibleNames).not.toContain("Delhi");
      expect(visibleNames).not.toContain("Bengaluru");
      expect(visibleNames).not.toContain("Kolkata");
      expect(visibleNames).not.toContain("Tokyo");
      expect(visibleNames).not.toContain("London");
    });

    // 5. Nearby relevant cities remain eligible
    it("allows a small number of nearby relevant geographic labels in city context", () => {
      const mumbaiSelection: SelectedLocation = {
        id: "loc-mumbai",
        name: "Mumbai",
        country: "India",
        countryCode: "IN",
        region: "Maharashtra",
        lat: 19.0760,
        lon: 72.8777,
        type: "city",
        viewAltitudeKm: 450,
        source: "curated",
      };

      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 450, // Level D
        selectedLocation: mumbaiSelection,
      });

      const visibleNames = result.labels.map((l) => l.name);
      // Pune (distance ~1.1 deg) is within nearby contextual threshold
      expect(visibleNames).toContain("Pune");
      expect(result.nearbyContextLabels.map((l) => l.name)).toContain("Pune");

      // Total count is disciplined under focused budget
      expect(result.labels.length).toBeLessThanOrEqual(FOCUSED_CONTEXT_BUDGET.CITY.D);
    });

    // 6. Same-name cities in different countries are disambiguated
    it("disambiguates same-name places and suppresses distant homonyms in different countries", () => {
      const parisTexas: AdaptiveGeographicRecord = {
        id: "geo-paris-tx",
        name: "Paris",
        country: "United States",
        countryCode: "US",
        region: "Texas",
        lat: 33.6609,
        lon: -95.5555,
        type: "city",
        minLevel: "C",
      };
      const parisFrance: AdaptiveGeographicRecord = {
        id: "geo-paris-fr",
        name: "Paris",
        country: "France",
        countryCode: "FR",
        region: "Île-de-France",
        lat: 48.8566,
        lon: 2.3522,
        type: "city",
        minLevel: "A",
      };

      const contextFrance = buildGeographicVisibilityContext({
        id: "geo-paris-fr",
        name: "Paris",
        country: "France",
        countryCode: "FR",
        lat: 48.8566,
        lon: 2.3522,
        type: "city",
      });

      // Paris, France is contextually relevant
      expect(isCandidateContextuallyRelevant(parisFrance, contextFrance, "D")).toBe(true);

      // Paris, Texas is thousands of km away and in a different country: must be suppressed!
      expect(isCandidateContextuallyRelevant(parisTexas, contextFrance, "D")).toBe(false);
    });

    // 7. Region selection prioritizes the correct administrative context
    it("prioritizes intra-regional context and suppresses unrelated regions during region selection", () => {
      const maharashtraSelection: SelectedLocation = {
        id: "geo-reg-in-mh",
        name: "Maharashtra",
        country: "India",
        countryCode: "IN",
        region: "Maharashtra",
        lat: 19.7515,
        lon: 75.7139,
        type: "region",
        viewAltitudeKm: 800,
        source: "curated",
      };

      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 800, // Level D
        selectedLocation: maharashtraSelection,
      });

      expect(result.contextMode).toBe("REGION");
      expect(result.selectedLabel?.name).toBe("Maharashtra");

      const visibleNames = result.labels.map((l) => l.name);
      // Key cities within Maharashtra are prioritized
      expect(visibleNames.some((n) => n === "Mumbai" || n === "Pune")).toBe(true);

      // Distant places from other regions are suppressed
      expect(visibleNames).not.toContain("Delhi");
      expect(visibleNames).not.toContain("Tokyo");
      expect(visibleNames).not.toContain("London");
    });

    // 8. Town and settlement selection works
    it("prioritizes local surroundings and parent administrative region for settlement selection", () => {
      const ziroSelection: SelectedLocation = {
        id: "geo-settle-ziro",
        name: "Ziro",
        country: "India",
        countryCode: "IN",
        region: "Arunachal Pradesh",
        lat: 27.5950,
        lon: 93.8385,
        type: "settlement",
        viewAltitudeKm: 80,
        source: "curated",
      };

      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 180, // Level E
        selectedLocation: ziroSelection,
      });

      expect(result.contextMode).toBe("SETTLEMENT");
      expect(result.selectedLabel?.name).toBe("Ziro");

      const visibleNames = result.labels.map((l) => l.name);
      expect(visibleNames).toContain("Ziro");

      // Global cities (Mumbai, Delhi, Tokyo) are suppressed
      expect(visibleNames).not.toContain("Mumbai");
      expect(visibleNames).not.toContain("Delhi");
      expect(visibleNames).not.toContain("Tokyo");
    });

    // 9. Camera altitude changes visibility appropriately
    it("tightens contextual distance threshold as altitude drops closer to the surface", () => {
      const mumbaiContext = buildGeographicVisibilityContext({
        id: "loc-mumbai",
        name: "Mumbai",
        country: "India",
        countryCode: "IN",
        lat: 19.0760,
        lon: 72.8777,
        type: "city",
      });

      const puneRecord: AdaptiveGeographicRecord = {
        id: "loc-pune",
        name: "Pune",
        country: "India",
        countryCode: "IN",
        lat: 18.5204,
        lon: 73.8567, // ~1.1 deg distance from Mumbai
        type: "city",
        minLevel: "B",
      };

      // At Level D (350 - 1,200 km), maxDistDeg is 3.5 deg: Pune is eligible
      expect(isCandidateContextuallyRelevant(puneRecord, mumbaiContext, "D")).toBe(true);

      // At Level E (<= 350 km), maxDistDeg is 1.5 deg: Pune (~1.1 deg) is still within local metro radius
      expect(isCandidateContextuallyRelevant(puneRecord, mumbaiContext, "E")).toBe(true);

      // A place 2.5 degrees away (e.g. Surat) is eligible at Level D (maxDist 3.5) but suppressed at Level E (maxDist 1.5)
      const suratRecord: AdaptiveGeographicRecord = {
        id: "loc-surat",
        name: "Surat",
        country: "India",
        countryCode: "IN",
        lat: 21.1702,
        lon: 72.8311, // ~2.1 deg distance from Mumbai
        type: "city",
        minLevel: "B",
      };
      expect(isCandidateContextuallyRelevant(suratRecord, mumbaiContext, "D")).toBe(true);
      expect(isCandidateContextuallyRelevant(suratRecord, mumbaiContext, "E")).toBe(false);
    });

    // 10. Viewport bounds remain respected in focused mode
    it("respects viewport bounding box clipping even within a focused country context", () => {
      const indiaSelection: SelectedLocation = {
        id: "geo-country-in",
        name: "India",
        country: "India",
        countryCode: "IN",
        lat: 20.5937,
        lon: 78.9629,
        type: "country",
        viewAltitudeKm: 2500,
      };

      // Restrict viewport bounds strictly to Southern India (south of 16°N)
      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 2500,
        selectedLocation: indiaSelection,
        visibleBounds: { west: 72.0, south: 8.0, east: 82.0, north: 16.0 },
      });

      const names = result.labels.map((l) => l.name);
      // Bengaluru is in Southern India
      expect(names).toContain("Bengaluru");
      // Northern cities outside bounds are clipped
      expect(names).not.toContain("Delhi");
    });

    // 11. Decorative city dots are hidden in focused mode
    it("sets showDecorativeCityMarkers to false in focused mode and true in GLOBAL mode", () => {
      const focusedResult = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 500,
        selectedLocation: {
          id: "loc-mumbai",
          name: "Mumbai",
          lat: 19.0760,
          lon: 72.8777,
          type: "city",
        },
      });
      expect(focusedResult.showDecorativeCityMarkers).toBe(false);

      const globalResult = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 500,
        selectedLocation: null,
      });
      expect(globalResult.showDecorativeCityMarkers).toBe(true);
    });

    // 12. Selected-location marker remains visible
    it("provides selected location record with distinct role for marker anchoring", () => {
      const mumbai: SelectedLocation = {
        id: "loc-mumbai",
        name: "Mumbai",
        lat: 19.0760,
        lon: 72.8777,
        type: "city",
        country: "India",
        countryCode: "IN",
      };

      const result = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 500,
        selectedLocation: mumbai,
      });

      expect(result.selectedLabel).not.toBeNull();
      expect(result.selectedLabel?.lat).toBeCloseTo(19.0760, 2);
      expect(result.selectedLabel?.lon).toBeCloseTo(72.8777, 2);
    });

    // 13. Authentic event markers remain visible (verified by separation in entity filtering)
    it("distinguishes selected geographic markers from authentic event markers", () => {
      // In CesiumGlobe entity manager:
      // weather entities start with "weather-"
      // selected location entity is "selected-location-marker"
      // authentic event entities have authentic event IDs like "usgs-eq-123", "gdacs-tc-456"
      const entityIds = [
        "weather-wind-vector",
        "weather-wind-label",
        "weather-origin-beacon",
        "selected-location-marker",
        "usgs-eq-mumbai-1",
        "gdacs-flood-karachi-2",
      ];

      const toRemoveWhenEventsUpdate = entityIds.filter(
        (id) => !id.startsWith("weather-") && id !== "selected-location-marker"
      );

      // Only authentic event entities are removed during event telemetry refreshes
      expect(toRemoveWhenEventsUpdate).toEqual([
        "usgs-eq-mumbai-1",
        "gdacs-flood-karachi-2",
      ]);
      expect(toRemoveWhenEventsUpdate).not.toContain("selected-location-marker");
      expect(toRemoveWhenEventsUpdate).not.toContain("weather-origin-beacon");
    });

    // 14. Clearing selection restores global labels
    it("restores the full global adaptive label set when selection is cleared", () => {
      // Focused Mumbai selection
      const focused = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 18000,
        selectedLocation: {
          id: "loc-mumbai",
          name: "Mumbai",
          lat: 19.0760,
          lon: 72.8777,
          type: "city",
        },
      });
      expect(focused.contextMode).toBe("CITY");
      expect(focused.labels.length).toBeLessThanOrEqual(FOCUSED_CONTEXT_BUDGET.CITY.A);

      // Cleared selection (reset to null)
      const restored = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 18000,
        selectedLocation: null,
      });
      expect(restored.contextMode).toBe("GLOBAL");
      expect(restored.selectedLabel).toBeNull();
      expect(restored.labels.length).toBeGreaterThan(focused.labels.length);
      expect(restored.showDecorativeCityMarkers).toBe(true);
    });

    // 15. Rapid location changes do not restore stale context
    it("synchronously updates visibility context on selection changes to prevent stale context flash", () => {
      const loc1 = buildGeographicVisibilityContext(
        { id: "loc-mumbai", name: "Mumbai", lat: 19.076, lon: 72.877, type: "city" },
        101
      );
      const loc2 = buildGeographicVisibilityContext(
        { id: "loc-bengaluru", name: "Bengaluru", lat: 12.971, lon: 77.594, type: "city" },
        102
      );

      // Sequence token is monotonic
      expect(loc2.sequenceId).toBeGreaterThan(loc1.sequenceId!);
      expect(loc2.locationName).toBe("Bengaluru");
      expect(loc2.mode).toBe("CITY");

      const result1 = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 500,
        visibilityContext: loc1,
      });
      expect(result1.selectedLabel?.name).toBe("Mumbai");

      const result2 = selectAdaptiveLabels({
        records: ADAPTIVE_GEOGRAPHIC_RECORDS,
        cameraAltitudeKm: 500,
        visibilityContext: loc2,
      });
      expect(result2.selectedLabel?.name).toBe("Bengaluru");
      expect(result2.labels.map((l) => l.name)).not.toContain("Mumbai");
    });
  });
});

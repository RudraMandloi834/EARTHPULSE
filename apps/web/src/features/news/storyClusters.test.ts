import { describe, it, expect } from "vitest";
import type { ClusterSummaryDto, PersonalizedArticleDto } from "@/lib/api";
import {
  aggregateStoryClustersForZoom,
  buildStoryClusters,
  classifyStoryMarkerTone,
  classifyWorldRegion,
  findMatchingClusterForStory,
  findMatchingStoryIdForCluster,
  GLOBAL_CLUSTER_CAP,
  isStoryGlowEligible,
  isValidStoryCoordinate,
  reconcileSelectedStoryCluster,
  resolveAggregationCellDeg,
  resolveArticlePrecision,
  resolveStoryArticleIndex,
  selectGlowStoryClusters,
  selectVisibleStoryClusters,
  type StoryCluster,
} from "./storyClusters";

function makeArticle(overrides: Partial<PersonalizedArticleDto> = {}): PersonalizedArticleDto {
  return {
    id: "art-1",
    title: "Bengaluru metro phase opens across outer ring corridor",
    summary: "Transit authorities confirmed commuter service opened.",
    canonicalUrl: "https://thehindu.com/news/bangalore/metro-1",
    publisherDomain: "thehindu.com",
    publisherName: "The Hindu",
    provider: "earthpulse-rss",
    publishedAt: "2026-12-04T08:00:00Z",
    publishedAtConfidence: "EXACT",
    collectedAt: "2026-12-04T08:01:00Z",
    sourceName: "The Hindu RSS",
    language: "en",
    primaryCategory: "ENERGY_INFRASTRUCTURE",
    primaryCategoryDisplayName: "Energy & Infrastructure",
    country: "India",
    countryCode: "IN",
    stateProvince: "Karnataka",
    city: "Bengaluru",
    latitude: 12.9716,
    longitude: 77.5946,
    geographicScope: "LOCAL",
    corroborationCount: 1,
    corroborationStrength: "SINGLE_SOURCE",
    publisherReliabilityScore: 90,
    breakingNewsState: "NORMAL",
    isBreaking: false,
    clusterId: null,
    clusterTitle: null,
    clusterEvolutionState: null,
    eventImpactScore: null,
    correlatedEvent: null,
    deduplicatedWireCount: 1,
    relatedPublisherDomains: ["thehindu.com"],
    factualScore: 0.42,
    personalizationBoost: 0,
    personalizedScore: 0.42,
    matchedInterests: [],
    matchedCategories: [],
    matchedRegions: [],
    relevanceReasons: [],
    ...overrides,
  };
}

describe("Phase 14A — Story Glow Spatial Clustering & Intelligence Mapping", () => {
  it("validates coordinates strictly and rejects Null Island (0,0) and non-finite inputs", () => {
    expect(isValidStoryCoordinate(12.9716, 77.5946)).toBe(true);
    expect(isValidStoryCoordinate(-33.8688, 151.2093)).toBe(true);
    expect(isValidStoryCoordinate(0, 0)).toBe(false);
    expect(isValidStoryCoordinate(0.00001, -0.00001)).toBe(false);
    expect(isValidStoryCoordinate(NaN, 10)).toBe(false);
    expect(isValidStoryCoordinate(95, 10)).toBe(false);
    expect(isValidStoryCoordinate(10, 185)).toBe(false);
    expect(isValidStoryCoordinate(null, 77.5)).toBe(false);
  });

  it("deduplicates syndicated or near-identical headlines cleanly within a cluster", () => {
    const articles: PersonalizedArticleDto[] = [
      makeArticle({
        id: "a1",
        title: "Bengaluru metro corridor inaugurates outer ring stations",
        canonicalUrl: "https://thehindu.com/metro",
        publisherDomain: "thehindu.com",
        publisherName: "The Hindu",
        factualScore: 0.55,
      }),
      makeArticle({
        id: "a2",
        title: "Bengaluru metro corridor inaugurates outer ring stations",
        canonicalUrl: "https://deccanherald.com/metro-dup",
        publisherDomain: "deccanherald.com",
        publisherName: "Deccan Herald",
        factualScore: 0.4,
      }),
      makeArticle({
        id: "a3",
        title: "Whitefield commuter feeder bus routes expanded",
        canonicalUrl: "https://indianexpress.com/whitefield-bus",
        publisherDomain: "indianexpress.com",
        publisherName: "Indian Express",
        factualScore: 0.48,
      }),
    ];

    const clusters = buildStoryClusters({ articles, altitudeKm: 400 });
    expect(clusters).toHaveLength(1);
    expect(clusters[0]?.storyCount).toBe(2); // Dup headline collapsed cleanly
    expect(clusters[0]?.sourceCount).toBe(2); // Unique publishers of surviving stories
    expect(clusters[0]?.latitude).toBeCloseTo(12.9716, 3);
  });

  it("never lumps unrelated NATIONAL articles of the same country into one physical incident", () => {
    const articles: PersonalizedArticleDto[] = [
      makeArticle({
        id: "n-tech",
        title: "Semiconductor fabrication incentive rules revised",
        canonicalUrl: "https://example.com/tech",
        city: null,
        stateProvince: null,
        geographicScope: "NATIONAL",
        latitude: 20.5937,
        longitude: 78.9629,
        primaryCategory: "TECHNOLOGY_AI",
        primaryCategoryDisplayName: "Technology & AI",
      }),
      makeArticle({
        id: "n-health",
        title: "Public hospital immunization supply expanded across districts",
        canonicalUrl: "https://example.com/health",
        city: null,
        stateProvince: null,
        geographicScope: "NATIONAL",
        latitude: 20.5937,
        longitude: 78.9629,
        primaryCategory: "HEALTH",
        primaryCategoryDisplayName: "Health",
      }),
    ];

    const clusters = buildStoryClusters({ articles, altitudeKm: 18500 });
    expect(clusters).toHaveLength(2);
    expect(clusters.every((c) => c.scope === "NATIONAL")).toBe(true);
    expect(clusters.map((c) => c.primaryCategory).sort()).toEqual(["HEALTH", "TECHNOLOGY_AI"]);
    // Offsets should visually separate co-located national topic hubs without altering lat/lon
    expect(clusters[0]?.latitude).toBe(20.5937);
    expect(clusters[1]?.latitude).toBe(20.5937);
    const hasOffset = clusters.some((c) => c.pixelOffsetX !== 0 || c.pixelOffsetY !== 0);
    expect(hasOffset).toBe(true);
  });

  it("maps grounded intelligence scores and accents cleanly without treating volume as danger", () => {
    const breakingBackend: ClusterSummaryDto = {
      clusterId: "cluster-brk-1",
      title: "Severe cyclonic wind alert along coastal district",
      summary: "Verified meteorological warning.",
      hazardCategory: "DISASTERS_ACCIDENTS",
      evolutionState: "ESCALATING",
      impactScore: 82,
      confidence: "HIGH",
      primaryLocation: {
        name: "Bhubaneswar",
        country: "India",
        latitude: 20.2961,
        longitude: 85.8245,
      },
      firstObserved: "2026-12-04T06:00:00Z",
      lastUpdated: "2026-12-04T08:30:00Z",
      articleCount: 4,
      linkedEventCount: 1,
      independentPublisherCount: 4,
      publisherDomains: ["thehindu.com", "indianexpress.com", "reuters.com", "bbc.com"],
      corroborationStrength: "MODERATE",
      breakingNewsState: "BREAKING",
      isBreaking: true,
    };

    // Ordinary high-volume lifestyle/tech articles at one city should NOT receive amber danger accent
    const highVolumeCyan = Array.from({ length: 6 }, (_, i) =>
      makeArticle({
        id: `cyan-${i}`,
        title: `Unique festival exhibition event headline number ${i + 1} with distinct words`,
        canonicalUrl: `https://single-outlet.example/art-${i}`,
        publisherDomain: "single-outlet.example",
        city: "Jaipur",
        latitude: 26.9124,
        longitude: 75.7873,
        corroborationCount: 1,
        factualScore: 0.35,
      })
    );

    const clusters = buildStoryClusters({
      articles: highVolumeCyan,
      backendClusters: [breakingBackend],
      altitudeKm: 18500,
    });

    const brkCluster = clusters.find((c) => c.backendClusterId === "cluster-brk-1");
    const jaipurCluster = clusters.find((c) => c.city === "Jaipur");

    expect(brkCluster?.accentTone).toBe("amber");
    expect(brkCluster?.intensityTier).toBe(3);
    expect(jaipurCluster?.accentTone).toBe("cyan"); // High article count alone does NOT turn amber
    expect(jaipurCluster?.sourceCount).toBe(1);
  });

  it("caps global clusters adaptively at higher Phase 14C density while clearing stale selections cleanly", () => {
    const manyLocalArticles = Array.from({ length: 48 }, (_, i) =>
      makeArticle({
        id: `city-${i}`,
        title: `Municipal report from city ${i} regarding water pipeline`,
        canonicalUrl: `https://news.example/c-${i}`,
        city: `City${i}`,
        latitude: -50 + ((i * 19) % 110),
        longitude: -150 + ((i * 41) % 300),
      })
    );

    const allClusters = buildStoryClusters({ articles: manyLocalArticles, altitudeKm: 300 });
    expect(allClusters.length).toBe(48);

    const globalVisible = selectVisibleStoryClusters(allClusters, 18500);
    expect(globalVisible.length).toBe(GLOBAL_CLUSTER_CAP);
    expect(globalVisible.length).toBeGreaterThan(16);

    const cityVisible = selectVisibleStoryClusters(allClusters, 400);
    expect(cityVisible.length).toBe(48);
    expect(cityVisible.length).toBeGreaterThan(globalVisible.length);

    const selected = allClusters[0]!;
    expect(reconcileSelectedStoryCluster(selected, allClusters)?.id).toBe(selected.id);
    // Zooming in can split a cluster ID while retaining lead article -> stays smoothly attached
    const renamedCluster = { ...selected, id: "geo:zoomed-split-id" };
    expect(reconcileSelectedStoryCluster(selected, [renamedCluster])?.id).toBe(
      "geo:zoomed-split-id"
    );
    // Filter changes to unrelated subset -> clears stale selection cleanly
    expect(reconcileSelectedStoryCluster(selected, allClusters.slice(5))).toBeNull();
  });

  it("ensures balanced worldwide spread across continents without one dense country crowding out other regions", () => {
    // 20 articles concentrated in one country (India) + real hubs across other continents
    const indiaSpike = Array.from({ length: 20 }, (_, i) =>
      makeArticle({
        id: `in-city-${i}`,
        title: `Regional report ${i} from metro zone`,
        canonicalUrl: `https://india.example/${i}`,
        city: `Hub-${i}`,
        country: "India",
        countryCode: "IN",
        latitude: 10 + (i % 5) * 3.1,
        longitude: 74 + Math.floor(i / 5) * 2.2,
        factualScore: 0.72,
      })
    );

    const globalRegionSamples = [
      makeArticle({ id: "na", title: "Toronto transit expansion", canonicalUrl: "https://na.ex/1", city: "Toronto", country: "Canada", countryCode: "CA", latitude: 43.65, longitude: -79.38, factualScore: 0.48 }),
      makeArticle({ id: "sa", title: "Sao Paulo grid upgrade", canonicalUrl: "https://sa.ex/1", city: "Sao Paulo", country: "Brazil", countryCode: "BR", latitude: -23.55, longitude: -46.63, factualScore: 0.47 }),
      makeArticle({ id: "eu", title: "Berlin renewable storage", canonicalUrl: "https://eu.ex/1", city: "Berlin", country: "Germany", countryCode: "DE", latitude: 52.52, longitude: 13.4, factualScore: 0.46 }),
      makeArticle({ id: "af", title: "Nairobi solar microgrid", canonicalUrl: "https://af.ex/1", city: "Nairobi", country: "Kenya", countryCode: "KE", latitude: -1.29, longitude: 36.82, factualScore: 0.45 }),
      makeArticle({ id: "me", title: "Dubai desalination hub", canonicalUrl: "https://me.ex/1", city: "Dubai", country: "UAE", countryCode: "AE", latitude: 25.2, longitude: 55.27, factualScore: 0.44 }),
      makeArticle({ id: "ea", title: "Tokyo seismic sensor net", canonicalUrl: "https://ea.ex/1", city: "Tokyo", country: "Japan", countryCode: "JP", latitude: 35.67, longitude: 139.65, factualScore: 0.43 }),
      makeArticle({ id: "sea", title: "Jakarta port terminal", canonicalUrl: "https://sea.ex/1", city: "Jakarta", country: "Indonesia", countryCode: "ID", latitude: -6.2, longitude: 106.84, factualScore: 0.42 }),
      makeArticle({ id: "oc", title: "Sydney battery reserve", canonicalUrl: "https://oc.ex/1", city: "Sydney", country: "Australia", countryCode: "AU", latitude: -33.86, longitude: 151.2, factualScore: 0.41 }),
    ];

    const clusters = buildStoryClusters({
      articles: [...indiaSpike, ...globalRegionSamples],
      altitudeKm: 18500,
    });
    const visible = selectVisibleStoryClusters(clusters, 18500);
    const regionsRepresented = new Set(visible.map((c) => classifyWorldRegion(c)));

    expect(regionsRepresented.has("NORTH_AMERICA")).toBe(true);
    expect(regionsRepresented.has("SOUTH_AMERICA")).toBe(true);
    expect(regionsRepresented.has("EUROPE")).toBe(true);
    expect(regionsRepresented.has("AFRICA")).toBe(true);
    expect(regionsRepresented.has("MIDDLE_EAST")).toBe(true);
    expect(regionsRepresented.has("SOUTH_ASIA")).toBe(true);
    expect(regionsRepresented.has("EAST_ASIA")).toBe(true);
    expect(regionsRepresented.has("SOUTHEAST_ASIA")).toBe(true);
    expect(regionsRepresented.has("OCEANIA")).toBe(true);
  });

  it("preserves exact object reference on equivalent cluster refresh and tracks active article across reordering", () => {
    const articles = [
      makeArticle({ id: "s1", title: "Bengaluru metro alert update", canonicalUrl: "https://a.example/1" }),
      makeArticle({ id: "s2", title: "Bengaluru airport solar microgrid commissioned", canonicalUrl: "https://a.example/2" }),
    ];
    const [cluster] = buildStoryClusters({ articles, altitudeKm: 500 });
    expect(cluster).toBeDefined();

    // Clone with identical content -> must return exact reference to avoid React/Cesium churn
    const clonedEquivalent = {
      ...cluster!,
      articles: [...cluster!.articles],
    };
    const unchanged = reconcileSelectedStoryCluster(cluster!, [clonedEquivalent]);
    expect(unchanged).toBe(cluster);

    // Reordered list where an even higher-priority cluster appears first -> selects matching cluster by ID/overlap
    const otherCluster = buildStoryClusters({
      articles: [makeArticle({ id: "other", title: "Other coastal storm notice", city: "Chennai", latitude: 13.08, longitude: 80.27, canonicalUrl: "https://b.example/x" })],
      altitudeKm: 500,
    })[0]!;
    const updatedCluster = {
      ...cluster!,
      storyCount: cluster!.storyCount + 1,
      articles: [
        {
          id: "s0",
          title: "Fresh breaking metro announcement",
          canonicalUrl: "https://a.example/0",
          publisherName: "Deccan Herald",
          publisherDomain: "deccanherald.com",
          publishedAt: "2026-12-04T09:00:00Z",
          primaryCategory: "ENERGY_INFRASTRUCTURE",
          primaryCategoryDisplayName: "Energy & Infrastructure",
          country: "India",
          countryCode: "IN",
          city: "Bengaluru",
          corroborationCount: 1,
          factualScore: 0.6,
          isBreaking: false,
          clusterId: null,
        },
        ...cluster!.articles,
      ],
    };
    const reconciled = reconcileSelectedStoryCluster(cluster!, [otherCluster, updatedCluster]);
    expect(reconciled).toBe(updatedCluster);

    // Reader reading s2 (previously index 1, now shifted to index 2) stays on s2
    expect(resolveStoryArticleIndex(updatedCluster.articles, "s2", 1)).toBe(2);
    // Removed article clamps cleanly inside valid range
    expect(resolveStoryArticleIndex(updatedCluster.articles, "missing-id", 5)).toBe(2);
  });

  it("retains active selected cluster across global/regional density caps and reveals progressively by altitude", () => {
    const nationalCategories = ["TECHNOLOGY_AI", "HEALTH", "ENERGY_INFRASTRUCTURE", "CLIMATE_ENVIRONMENT"];
    const nationalArticles = nationalCategories.map((cat, idx) =>
      makeArticle({
        id: `nat-${idx}`,
        title: `National briefing topic ${cat} update`,
        canonicalUrl: `https://news.example/nat-${idx}`,
        city: null,
        stateProvince: null,
        geographicScope: "NATIONAL",
        latitude: 20.5937,
        longitude: 78.9629,
        primaryCategory: cat,
        primaryCategoryDisplayName: cat,
        factualScore: 0.7 - idx * 0.1,
      })
    );

    const allClusters = buildStoryClusters({ articles: nationalArticles, altitudeKm: 18500 });
    expect(allClusters).toHaveLength(4);

    // Without selection: global limits same-country national hubs to 2, regional allows 3, city reveals all 4
    expect(selectVisibleStoryClusters(allClusters, 18500)).toHaveLength(2);
    expect(selectVisibleStoryClusters(allClusters, 2500)).toHaveLength(3);
    expect(selectVisibleStoryClusters(allClusters, 500)).toHaveLength(4);

    // Selecting lowest-ranked national hub must STILL stay visible when zooming out to global overview
    const lowestCluster = allClusters[allClusters.length - 1]!;
    const globalWithSelection = selectVisibleStoryClusters(allClusters, 18500, lowestCluster.id);
    expect(globalWithSelection.some((c) => c.id === lowestCluster.id)).toBe(true);
  });

  it("ranks recent clusters higher transparently without promoting volume alone to amber", () => {
    const nowIso = new Date().toISOString();
    const staleIso = new Date(Date.now() - 10 * 86_400_000).toISOString();

    const [recentCluster, staleCluster] = buildStoryClusters({
      articles: [
        makeArticle({
          id: "rec-1",
          title: "Fresh transit disruption report in Bengaluru east corridor",
          canonicalUrl: "https://a.example/rec",
          publishedAt: nowIso,
          factualScore: 0.45,
          corroborationCount: 1,
        }),
        makeArticle({
          id: "stale-1",
          title: "Older archived port operations update in Kochi harbor",
          canonicalUrl: "https://a.example/stale",
          city: "Kochi",
          latitude: 9.9312,
          longitude: 76.2673,
          publishedAt: staleIso,
          factualScore: 0.45,
          corroborationCount: 1,
        }),
      ],
      altitudeKm: 500,
    });

    expect(recentCluster?.id).toContain("bengaluru");
    expect(recentCluster!.importanceScore).toBeGreaterThan(staleCluster!.importanceScore);
    expect(recentCluster!.accentTone).toBe("cyan");
  });

  it("enforces locationPrecision provenance and synchronizes carousel stories with clusters cleanly", () => {
    const cityArt = makeArticle({
      id: "city-1",
      title: "Pune transit line opens extension",
      canonicalUrl: "https://a.example/pune",
      city: "Pune",
      country: "India",
      countryCode: "IN",
      latitude: 18.5204,
      longitude: 73.8567,
      geographicScope: "LOCAL",
      clusterId: "clu-pune",
    });
    const regionArt = makeArticle({
      id: "reg-1",
      title: "California grid storage expansion announced",
      canonicalUrl: "https://a.example/ca",
      city: null,
      stateProvince: "California",
      country: "United States",
      countryCode: "US",
      latitude: 36.7783,
      longitude: -119.4179,
      geographicScope: "REGIONAL",
    });
    const countryArt = makeArticle({
      id: "nat-1",
      title: "Japan energy efficiency policy updated",
      canonicalUrl: "https://a.example/jp",
      city: null,
      stateProvince: null,
      country: "Japan",
      countryCode: "JP",
      latitude: 36.2048,
      longitude: 138.2529,
      geographicScope: "NATIONAL",
    });
    const unknownArt = makeArticle({
      id: "unk-1",
      title: "Global consortium issues standards memo",
      canonicalUrl: "https://a.example/unk",
      city: null,
      stateProvince: null,
      country: null,
      countryCode: null,
      latitude: 0,
      longitude: 0,
      locationPrecision: "UNKNOWN",
    });

    expect(resolveArticlePrecision(cityArt)).toBe("CITY");
    expect(resolveArticlePrecision(regionArt)).toBe("REGION");
    expect(resolveArticlePrecision(countryArt)).toBe("COUNTRY");
    expect(resolveArticlePrecision(unknownArt)).toBe("UNKNOWN");

    const clusters = buildStoryClusters({
      articles: [cityArt, regionArt, countryArt, unknownArt],
      altitudeKm: 18500,
    });
    // Unknown / (0,0) unanchored article must NEVER become a fabricated globe glow
    expect(clusters.some((c) => c.articles.some((a) => a.id === "unk-1"))).toBe(false);
    expect(clusters).toHaveLength(3);

    const matchedCluster = findMatchingClusterForStory(cityArt, clusters);
    expect(matchedCluster).not.toBeNull();
    expect(matchedCluster?.locationPrecision).toBe("CITY");
    expect(matchedCluster?.city).toBe("Pune");

    const matchedStoryId = findMatchingStoryIdForCluster(matchedCluster, [countryArt, cityArt]);
    expect(matchedStoryId).toBe("city-1");
  });

  it("plots verified country-precision markers at their national coordinate while omitting unknown precision", () => {
    const cityArt = makeArticle({
      id: "glow-city",
      title: "Verified city water main repair closes Bengaluru street",
      canonicalUrl: "https://a.example/glow-city",
      city: "Bengaluru",
      country: "India",
      countryCode: "IN",
      latitude: 12.9716,
      longitude: 77.5946,
      geographicScope: "LOCAL",
    });
    const regionArt = makeArticle({
      id: "glow-region",
      title: "California regional grid storage expansion approved",
      canonicalUrl: "https://a.example/glow-region",
      city: null,
      stateProvince: "California",
      country: "United States",
      countryCode: "US",
      latitude: 36.7783,
      longitude: -119.4179,
      geographicScope: "REGIONAL",
    });
    const countryArt = makeArticle({
      id: "glow-country",
      title: "Japan national energy efficiency framework updated",
      canonicalUrl: "https://a.example/glow-country",
      city: null,
      stateProvince: null,
      country: "Japan",
      countryCode: "JP",
      latitude: 36.2048,
      longitude: 138.2529,
      geographicScope: "NATIONAL",
    });
    const unknownArt = makeArticle({
      id: "glow-unknown",
      title: "International standards consortium publishes memo",
      canonicalUrl: "https://a.example/glow-unknown",
      city: null,
      stateProvince: null,
      country: null,
      countryCode: null,
      latitude: 0,
      longitude: 0,
      locationPrecision: "UNKNOWN",
    });

    const clusters = buildStoryClusters({
      articles: [cityArt, regionArt, countryArt, unknownArt],
      altitudeKm: 18500,
    });
    const glowClusters = selectGlowStoryClusters(clusters, 18500);
    const glowIds = new Set(glowClusters.map((cluster) => cluster.locationPrecision));

    // City, region, and verified country stories are all plottable; unknown precision is not.
    expect(glowIds.has("CITY")).toBe(true);
    expect(glowIds.has("REGION")).toBe(true);
    expect(glowIds.has("COUNTRY")).toBe(true);
    expect(glowIds.has("UNKNOWN")).toBe(false);
    expect(glowClusters.every((cluster) => isValidStoryCoordinate(cluster.latitude, cluster.longitude))).toBe(true);

    // A country story stays at its verified national coordinate and never borrows a city location.
    const countryCluster = glowClusters.find((cluster) => cluster.locationPrecision === "COUNTRY");
    expect(countryCluster).toBeDefined();
    expect(countryCluster!.latitude).toBeCloseTo(36.2048, 4);
    expect(countryCluster!.longitude).toBeCloseTo(138.2529, 4);
    expect(countryCluster!.city).toBeNull();

    // Selecting a country-level cluster keeps its verified marker available on the globe.
    expect(
      selectGlowStoryClusters(clusters, 18500, countryCluster!.id).some(
        (cluster) => cluster.id === countryCluster!.id
      )
    ).toBe(true);

    const cityCluster = glowClusters.find((cluster) => cluster.locationPrecision === "CITY");
    expect(cityCluster).toBeDefined();
    expect(findMatchingClusterForStory(cityArt, glowClusters)?.id).toBe(cityCluster!.id);
    expect(findMatchingStoryIdForCluster(cityCluster!, [cityArt, regionArt])).toBe(cityArt.id);
  });

  it("classifies marker tones deterministically from real metadata (orange emergency, purple political/regional, blue fallback)", () => {
    // Emergency categories and verified breaking/escalating signals are orange.
    expect(
      classifyStoryMarkerTone({ primaryCategory: "DISASTERS_ACCIDENTS", isBreaking: false, corroborationCount: 1, hasBackendCluster: false })
    ).toBe("amber");
    expect(
      classifyStoryMarkerTone({ primaryCategory: "CRIME_PUBLIC_SAFETY", isBreaking: false, corroborationCount: 1, hasBackendCluster: false })
    ).toBe("amber");
    expect(
      classifyStoryMarkerTone({ primaryCategory: "BUSINESS_ECONOMY", isBreaking: true, corroborationCount: 1, hasBackendCluster: false })
    ).toBe("amber");
    expect(
      classifyStoryMarkerTone({ primaryCategory: "BUSINESS_ECONOMY", isBreaking: false, impactScore: 85, corroborationCount: 1, hasBackendCluster: false })
    ).toBe("amber");

    // Regional / political / social stories are purple.
    expect(
      classifyStoryMarkerTone({ primaryCategory: "POLITICS_GOVERNMENT", isBreaking: false, corroborationCount: 1, hasBackendCluster: false })
    ).toBe("violet");
    expect(
      classifyStoryMarkerTone({ primaryCategory: "GEOPOLITICS_DEFENSE", isBreaking: false, corroborationCount: 1, hasBackendCluster: false })
    ).toBe("violet");
    expect(
      classifyStoryMarkerTone({ primaryCategory: "TECHNOLOGY_AI", isRegional: true, isBreaking: false, corroborationCount: 1, hasBackendCluster: false })
    ).toBe("violet");
    expect(
      classifyStoryMarkerTone({ primaryCategory: "SCIENCE_SPACE", isBreaking: false, corroborationCount: 3, hasBackendCluster: false })
    ).toBe("violet");

    // General trending/uncategorized stories consistently fall back to blue.
    expect(
      classifyStoryMarkerTone({ primaryCategory: "ENTERTAINMENT", isBreaking: false, corroborationCount: 1, hasBackendCluster: false })
    ).toBe("cyan");
    expect(
      classifyStoryMarkerTone({ primaryCategory: null, isBreaking: false, corroborationCount: 1, hasBackendCluster: false })
    ).toBe("cyan");
  });

  it("aggregates nearby markers at globe zoom into real representatives and reveals individual dots on zoom-in", () => {
    const makeCluster = (
      id: string,
      latitude: number,
      longitude: number,
      overrides: Partial<StoryCluster> = {}
    ): StoryCluster => ({
      id,
      backendClusterId: null,
      title: `Story ${id}`,
      locationName: `Location ${id}`,
      scope: "LOCAL",
      scopeLabel: "City Coverage",
      locationPrecision: "CITY",
      country: "India",
      countryCode: "IN",
      city: "City",
      primaryCategory: "BUSINESS_ECONOMY",
      primaryCategoryDisplayName: "Business & Economy",
      latitude,
      longitude,
      storyCount: 1,
      sourceCount: 1,
      importanceScore: 0.5,
      intensityTier: 1,
      accentTone: "cyan",
      isBreaking: false,
      evolutionState: null,
      corroborationStrength: "SINGLE_SOURCE",
      latestPublishedAt: "2026-12-05T08:00:00Z",
      pixelOffsetX: 0,
      pixelOffsetY: 0,
      articles: [],
      ...overrides,
    });

    // Three nearby city clusters + one country cluster + one distant city cluster.
    const clusters: StoryCluster[] = [
      makeCluster("near-a", 12.97, 77.59, { importanceScore: 0.8 }),
      makeCluster("near-b", 13.1, 77.7, { importanceScore: 0.45 }),
      makeCluster("near-c", 12.8, 77.4, { importanceScore: 0.3 }),
      makeCluster("distant", 40.71, -74.0, { importanceScore: 0.6 }),
      makeCluster("country-jp", 36.2, 138.25, {
        importanceScore: 0.9,
        locationPrecision: "COUNTRY",
        scope: "NATIONAL",
        country: "Japan",
        countryCode: "JP",
        city: null,
      }),
    ];

    // Global zoom (18500 km): nearby clusters collapse into the highest-importance representative.
    const globalAgg = aggregateStoryClustersForZoom(clusters, 18500);
    const nearRep = globalAgg.find((c) => c.id === "near-a");
    expect(nearRep).toBeDefined();
    expect(nearRep!.aggregatedClusterCount).toBe(3);
    expect(nearRep!.aggregatedStoryCount).toBe(3);
    expect(nearRep!.latitude).toBeCloseTo(12.97, 4);
    expect(globalAgg.some((c) => c.id === "near-b")).toBe(false);
    expect(globalAgg.some((c) => c.id === "near-c")).toBe(false);
    // Distant and country markers remain distinct.
    expect(globalAgg.some((c) => c.id === "distant")).toBe(true);
    expect(globalAgg.some((c) => c.id === "country-jp")).toBe(true);

    // City zoom (500 km): no spatial aggregation, every individual cluster is preserved.
    const cityAgg = aggregateStoryClustersForZoom(clusters, 500);
    expect(cityAgg).toHaveLength(clusters.length);
    expect(cityAgg.every((c) => c.aggregatedClusterCount === undefined)).toBe(true);

    // Public selector composes aggregation + density caps: globe zoom clusters, city zoom expands.
    const globalGlow = selectGlowStoryClusters(clusters, 18500);
    expect(globalGlow.find((c) => c.id === "near-a")?.aggregatedClusterCount).toBe(3);
    expect(globalGlow.some((c) => c.id === "near-b")).toBe(false);
    const cityGlow = selectGlowStoryClusters(clusters, 500);
    expect(cityGlow.some((c) => c.id === "near-a")).toBe(true);
    expect(cityGlow.some((c) => c.id === "near-b")).toBe(true);
    expect(cityGlow.some((c) => c.id === "near-c")).toBe(true);
    expect(cityGlow.some((c) => c.id === "country-jp")).toBe(true);

    // Country clusters never merge into a city group, even when co-located with city markers.
    const coLocated = [
      makeCluster("city-1", 36.2, 138.25),
      makeCluster("country-1", 36.2, 138.25, {
        locationPrecision: "COUNTRY",
        scope: "NATIONAL",
        country: "Japan",
        countryCode: "JP",
        city: null,
      }),
    ];
    const coLocatedAgg = aggregateStoryClustersForZoom(coLocated, 18500);
    expect(coLocatedAgg.map((c) => c.id).sort()).toEqual(["city-1", "country-1"]);

    // The active selection is always preserved as its own marker.
    const selectedAgg = aggregateStoryClustersForZoom(clusters, 18500, "near-b");
    expect(selectedAgg.some((c) => c.id === "near-b")).toBe(true);
    const repForA = selectedAgg.find((c) => c.id === "near-a");
    expect(repForA?.aggregatedClusterCount).toBe(2);

    // Cell size shrinks as the camera zooms in, then disappears at city zoom.
    expect(resolveAggregationCellDeg(18500)).toBe(8);
    expect(resolveAggregationCellDeg(2500)).toBe(3);
    expect(resolveAggregationCellDeg(500)).toBeNull();
  });

  it("glow eligibility only requires a real coordinate and verified city/region/country precision", () => {
    expect(isStoryGlowEligible({ locationPrecision: "CITY", latitude: 12.97, longitude: 77.59 })).toBe(true);
    expect(isStoryGlowEligible({ locationPrecision: "REGION", latitude: 36.78, longitude: -119.42 })).toBe(true);
    expect(isStoryGlowEligible({ locationPrecision: "COUNTRY", latitude: 36.2, longitude: 138.25 })).toBe(true);
    expect(isStoryGlowEligible({ locationPrecision: "UNKNOWN", latitude: 12.97, longitude: 77.59 })).toBe(false);
    expect(isStoryGlowEligible({ locationPrecision: "CITY", latitude: 0, longitude: 0 })).toBe(false);
    expect(isStoryGlowEligible({ locationPrecision: "CITY", latitude: Number.NaN, longitude: 77.59 })).toBe(false);
    expect(isStoryGlowEligible({ locationPrecision: "CITY", latitude: 120, longitude: 77.59 })).toBe(false);
  });
});

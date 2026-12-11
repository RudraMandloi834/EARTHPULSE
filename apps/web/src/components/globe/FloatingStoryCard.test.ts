import { describe, it, expect } from "vitest";
import fs from "node:fs";
import path from "node:path";
import {
  computeFloatingCardLayout,
  dedupeSourceArticles,
  resolveValidSourceArticles,
} from "./FloatingStoryCard";
import { getBreathingTransform } from "./storyGlowSprites";
import { isValidHttpUrl } from "@/components/news/NewsDrawer";
import type { StoryClusterItem } from "@/features/news/storyClusters";

const makeSourceArticle = (overrides: Partial<StoryClusterItem>): StoryClusterItem => ({
  id: "art-1",
  title: "Bihar To Become First State To Ratify Women's Reservation",
  canonicalUrl: "https://www.reuters.com/world/india/bihar-women-reservation",
  publisherName: "Reuters",
  publisherDomain: "reuters.com",
  publishedAt: "2026-12-05T08:30:00Z",
  collectedAt: "2026-12-05T08:52:00Z",
  primaryCategory: "POLITICS",
  primaryCategoryDisplayName: "Politics & Government",
  country: "India",
  countryCode: "IN",
  city: "Patna",
  locationPrecision: "CITY",
  corroborationCount: 3,
  factualScore: 0.8,
  isBreaking: false,
  clusterId: "bc-1",
  ...overrides,
});

describe("Phase 14A / 14C — Story Glow Animation, Marker Cleanup & Card Layout", () => {
  it("anchors desktop card safely inside viewport margins and avoids right zoom stack", () => {
    const layoutRight = computeFloatingCardLayout({ x: 300, y: 400, visible: true }, 1440, 900);
    expect(layoutRight.showTether).toBe(true);
    expect(layoutRight.left).toBeGreaterThan(300);
    expect(layoutRight.left + layoutRight.width).toBeLessThanOrEqual(1440 - 86);
    expect(layoutRight.top).toBeGreaterThanOrEqual(76);
    expect(layoutRight.tetherPath).toContain("M 300.0 400.0");

    // Near right edge flips card to left of anchor cleanly
    const layoutLeft = computeFloatingCardLayout({ x: 1320, y: 220, visible: true }, 1440, 900);
    expect(layoutLeft.showTether).toBe(true);
    expect(layoutLeft.left).toBeLessThan(1320);
  });

  it("hides tether cleanly when cluster rotates behind the globe horizon and avoids bottom HUD pill", () => {
    const behindHorizon = computeFloatingCardLayout(
      { x: 500, y: 400, visible: false },
      1440,
      900
    );
    expect(behindHorizon.showTether).toBe(false);
    expect(behindHorizon.tetherPath).toBe("");
    expect(behindHorizon.top).toBeGreaterThanOrEqual(76);
    // Leaves bottom 68px clear for TimeScrubberHUD even at tallest 3-line card height
    expect(behindHorizon.top + 292).toBeLessThanOrEqual(900 - 68);
  });

  it("tracks pan movement smoothly within desktop viewport margins", () => {
    const stepA = computeFloatingCardLayout({ x: 420, y: 310, visible: true }, 1440, 900);
    const stepB = computeFloatingCardLayout({ x: 424, y: 312, visible: true }, 1440, 900);
    expect(stepA.showTether).toBe(true);
    expect(stepB.showTether).toBe(true);
    expect(Math.abs(stepB.left - stepA.left)).toBe(4);
    expect(stepB.tetherPath).toContain("M 424.0 312.0");
  });

  it("disables sinusoidal breathing motion strictly when prefers-reduced-motion is enabled and differentiates importance tiers", () => {
    const t0 = getBreathingTransform(0, 1, true, false, false, { intensityTier: 2 });
    const t1 = getBreathingTransform(1.25, 1, true, false, false, { intensityTier: 2 });
    expect(t0).toEqual(t1);
    expect(t0.scale).toBe(1.02);

    // Major Tier 3 glow renders distinctly larger & brighter than ordinary Tier 1 glow
    const tier1Static = getBreathingTransform(0, 0, true, false, false, { intensityTier: 1 });
    const tier3Static = getBreathingTransform(0, 0, true, false, false, { intensityTier: 3 });
    expect(tier3Static.scale).toBeGreaterThan(tier1Static.scale);
    expect(tier3Static.alpha).toBeGreaterThan(tier1Static.alpha);

    // Selected static lift applies cleanly without animation
    const selectedStatic = getBreathingTransform(1.25, 1, true, true, false);
    expect(selectedStatic.scale).toBeGreaterThan(tier3Static.scale);
    expect(selectedStatic.alpha).toBe(1.0);

    // Distant background dims softly while nearby siblings retain higher intermediate emphasis when another is selected
    const distantDimmed = getBreathingTransform(1.0, 2, false, false, false, {
      intensityTier: 1,
      hasActiveSelection: true,
      isNearbyToSelection: false,
    });
    const nearbySubtle = getBreathingTransform(1.0, 2, false, false, false, {
      intensityTier: 2,
      hasActiveSelection: true,
      isNearbyToSelection: true,
    });
    expect(distantDimmed.alpha).toBeLessThan(nearbySubtle.alpha);
    expect(nearbySubtle.alpha).toBeLessThan(selectedStatic.alpha);

    // Animated transform varies smoothly within restrained bounds when motion allowed & phases differ
    const animA = getBreathingTransform(0, 0, false, false, false);
    const animB = getBreathingTransform(1.4, 0, false, false, false);
    const animOtherPhase = getBreathingTransform(1.4, 3, false, false, false);
    expect(animA.scale).not.toBe(animB.scale);
    expect(animB.scale).not.toBe(animOtherPhase.scale);
    expect(animB.scale).toBeGreaterThanOrEqual(0.85);
    expect(animB.scale).toBeLessThanOrEqual(1.3);
  });

  it("removes unwanted Global Events blue-dot layer rendering & toggle while keeping Story Glows enabled by default", () => {
    const globeSrc = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/globe/CesiumGlobe.tsx"),
      "utf8"
    );
    const layerSrc = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/globe/GlobeLayerControls.tsx"),
      "utf8"
    );
    const homeSrc = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/home/CinematicHomepage.tsx"),
      "utf8"
    );
    const platformSrc = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/platform/LivePlatformWorkspace.tsx"),
      "utf8"
    );

    expect(globeSrc).not.toContain("getPinIcon");
    expect(globeSrc).toContain("showStoryGlows = true");
    expect(layerSrc).not.toContain("Global Events");
    expect(layerSrc).toContain("Story Glows");
    expect(homeSrc).toContain("showStoryGlows: false");
    expect(homeSrc).toContain("showEvents: false");
    expect(platformSrc).toContain("showStoryGlows: true");
    expect(platformSrc).toContain("showEvents: false");
    expect(platformSrc).toContain('globeMode="intelligence"');
    expect(platformSrc).toContain("handleLocateStoryCluster(cluster);");
  });

  it("temporarily hides story glow dots only while the selected-location card is open and leaves other layers untouched", () => {
    const platformSrc = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/platform/LivePlatformWorkspace.tsx"),
      "utf8"
    );

    // The selected-location/card-open state is the single source of truth for city-focused mode.
    expect(platformSrc).toContain(
      'const showLocationCard = panelState.activePanel === "LOCATION" && selectedLocation !== null;'
    );
    // Dot visibility composes with the user's existing Story Glows layer preference.
    expect(platformSrc).toContain(
      "const showStoryDots = (layerState.showStoryGlows ?? true) && !showLocationCard;"
    );
    expect(platformSrc).toContain("showStoryGlows={showStoryDots}");
    // City labels and event markers keep their own independent visibility.
    expect(platformSrc).toContain("showCityLabels={layerState.showCityLabels ?? true}");
    expect(platformSrc).toContain("showEvents={layerState.showEvents}");
  });
});

describe("Phase 14C — Original Article & Multi-Source Story Actions", () => {
  it("deduplicates source articles by canonical original-article URL while preserving order", () => {
    const deduped = dedupeSourceArticles([
      makeSourceArticle({ id: "art-1", canonicalUrl: "https://reuters.com/a", publisherName: "Reuters" }),
      makeSourceArticle({ id: "art-1-dup", canonicalUrl: "https://reuters.com/a", publisherName: "Reuters" }),
      makeSourceArticle({ id: "art-2", canonicalUrl: "https://bbc.com/b", publisherName: "BBC" }),
    ]);

    expect(deduped).toHaveLength(2);
    expect(deduped[0]?.publisherName).toBe("Reuters");
    expect(deduped[1]?.publisherName).toBe("BBC");
  });

  it("resolves only sources carrying safe valid original URLs for the sources reader", () => {
    const sources = resolveValidSourceArticles([
      makeSourceArticle({ id: "art-1", canonicalUrl: "https://reuters.com/a", publisherName: "Reuters" }),
      makeSourceArticle({ id: "art-2", canonicalUrl: "https://bbc.com/b", publisherName: "BBC" }),
      makeSourceArticle({ id: "art-3", canonicalUrl: "javascript:alert(1)", publisherName: "Unsafe" }),
      makeSourceArticle({ id: "art-4", canonicalUrl: "", publisherName: "NoUrlSource" }),
    ]);

    expect(sources).toHaveLength(2);
    expect(sources[0]?.canonicalUrl).toBe("https://reuters.com/a");
    expect(sources[1]?.canonicalUrl).toBe("https://bbc.com/b");
  });

  it("returns an empty sources list for clusters without articles", () => {
    expect(resolveValidSourceArticles([])).toEqual([]);
  });

  it("validates safe HTTP/HTTPS original URLs and rejects unsafe or missing ones", () => {
    expect(isValidHttpUrl("https://www.reuters.com/world/article")).toBe(true);
    expect(isValidHttpUrl("http://www.bbc.co.uk/news/article")).toBe(true);
    expect(isValidHttpUrl("javascript:alert(1)")).toBe(false);
    expect(isValidHttpUrl("data:text/html,<script>alert(1)</script>")).toBe(false);
    expect(isValidHttpUrl("")).toBe(false);
    expect(isValidHttpUrl(null)).toBe(false);
  });

  it("keeps FloatingStoryCard and tether strictly bounded inside globe stage at all edges without crossing into left rail", () => {
    // 1. Pin right along left edge of a 900x900 homepage globe stage (beside homepage left divider)
    const leftEdge = computeFloatingCardLayout({ x: 24, y: 420, visible: true }, 900, 900);
    expect(leftEdge.showTether).toBe(true);
    expect(leftEdge.left).toBeGreaterThanOrEqual(16);
    expect(leftEdge.left).toBeGreaterThan(24);
    expect(leftEdge.left + leftEdge.width).toBeLessThanOrEqual(900 - 84);

    // 2. Pin near right edge -> flips to left of pin cleanly within globe stage bounds
    const rightEdge = computeFloatingCardLayout({ x: 860, y: 420, visible: true }, 900, 900);
    expect(rightEdge.showTether).toBe(true);
    expect(rightEdge.left).toBeGreaterThanOrEqual(16);
    expect(rightEdge.left + rightEdge.width).toBeLessThan(860);

    // 3. Narrow globe stage (tablet 388x760) where side placement doesn't fit -> places below/above pin cleanly
    const narrowStage = computeFloatingCardLayout({ x: 194, y: 200, visible: true }, 388, 760);
    expect(narrowStage.showTether).toBe(true);
    expect(narrowStage.left).toBeGreaterThanOrEqual(16);
    expect(narrowStage.left + narrowStage.width).toBeLessThanOrEqual(388 - 16);
    expect(narrowStage.top).toBeGreaterThanOrEqual(200);

    // 4. Component uses stage-relative absolute positioning (never fixed viewport coordinates)
    const cardSrc = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/globe/FloatingStoryCard.tsx"),
      "utf8"
    );
    expect(cardSrc).toContain('data-testid="floating-story-stage-overlay"');
    expect(cardSrc).toContain("pointer-events-none absolute inset-0 z-30 overflow-hidden");
    expect(cardSrc).toContain("max-h-[48dvh]");
    expect(cardSrc).toContain("min-h-[44px] min-w-[44px]");
    expect(cardSrc).not.toContain('fixed inset-0 z-20');
    expect(cardSrc).not.toContain('fixed z-30');
  });
});

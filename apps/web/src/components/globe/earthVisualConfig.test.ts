import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import {
  ATMOSPHERE_LIGHTING_CONFIG,
  CLOUD_LAYER_LIMITATION,
  EARTH_IMAGERY_SOURCES,
  getGlobePerformanceProfile,
  resolveNightLightsAlpha,
} from "./earthVisualConfig";

describe("Phase 2 — Realistic Earth Visual Config & Mobile Performance Profile", () => {
  it("uses verified keyless NASA GIBS VIIRS Black Marble night lights visible strictly on the night side", () => {
    expect(EARTH_IMAGERY_SOURCES.nightLights.url).toContain("gibs.earthdata.nasa.gov");
    expect(EARTH_IMAGERY_SOURCES.nightLights.url).toContain("VIIRS_Black_Marble");
    expect(EARTH_IMAGERY_SOURCES.nightLights.url).toContain("GoogleMapsCompatible_Level8");
    expect(EARTH_IMAGERY_SOURCES.nightLights.dayAlpha).toBe(0.0);
    expect(EARTH_IMAGERY_SOURCES.nightLights.nightAlpha).toBeGreaterThan(0.7);
    expect(EARTH_IMAGERY_SOURCES.nightLights.maximumLevel).toBe(8);

    expect(resolveNightLightsAlpha(true)).toEqual({ dayAlpha: 0.0, nightAlpha: 0.9 });
    expect(resolveNightLightsAlpha(false)).toEqual({ dayAlpha: 0.0, nightAlpha: 0.0 });
  });

  it("retains high-resolution satellite base imagery and bundled NaturalEarthII offline fallback", () => {
    expect(EARTH_IMAGERY_SOURCES.primarySatellite.url).toContain("World_Imagery");
    expect(EARTH_IMAGERY_SOURCES.primarySatellite.maximumLevel).toBe(18);
    expect(EARTH_IMAGERY_SOURCES.offlineFallback.url).toBe(
      "/cesium/Assets/Textures/NaturalEarthII"
    );
    expect(CLOUD_LAYER_LIMITATION.available).toBe(false);
  });

  it("tunes responsive GPU, DPR, and tile LOD settings safely for mobile (Redmi Note 8 Pro) vs desktop", () => {
    const redmiMobile = getGlobePerformanceProfile(393, 2.75);
    expect(redmiMobile.isMobile).toBe(true);
    expect(redmiMobile.useBrowserRecommendedResolution).toBe(true);
    expect(redmiMobile.resolutionScale).toBe(1.0);
    expect(redmiMobile.maximumScreenSpaceError).toBe(2.5);
    expect(redmiMobile.tileCacheSize).toBeLessThanOrEqual(120);
    expect(redmiMobile.perFragmentAtmosphere).toBe(false);
    expect(redmiMobile.msaaSamples).toBe(1);
    expect(redmiMobile.preloadSiblings).toBe(false);

    const desktopHiDpi = getGlobePerformanceProfile(1440, 2.0);
    expect(desktopHiDpi.isMobile).toBe(false);
    expect(desktopHiDpi.useBrowserRecommendedResolution).toBe(false);
    expect(desktopHiDpi.resolutionScale).toBeCloseTo(0.75, 4);
    expect(desktopHiDpi.maximumScreenSpaceError).toBe(1.75);
    expect(desktopHiDpi.perFragmentAtmosphere).toBe(true);
    expect(desktopHiDpi.msaaSamples).toBe(4);
  });

  it("wires dynamic atmosphere sunlight, VIIRS night lights, NaturalEarthII fallback, and attribution cleanly", () => {
    const cesiumSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/globe/CesiumGlobe.tsx"),
      "utf8"
    );
    const headerSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/layout/Header.tsx"),
      "utf8"
    );

    expect(ATMOSPHERE_LIGHTING_CONFIG.globe.dynamicAtmosphereLighting).toBe(true);
    expect(ATMOSPHERE_LIGHTING_CONFIG.globe.dynamicAtmosphereLightingFromSun).toBe(true);

    expect(cesiumSource).toContain("EARTH_IMAGERY_SOURCES");
    expect(cesiumSource).toContain("getGlobePerformanceProfile");
    expect(cesiumSource).toContain("nightLightsLayerRef");
    expect(cesiumSource).toContain("colorToAlpha");
    expect(cesiumSource).toContain("dynamicAtmosphereLightingFromSun");
    expect(cesiumSource).toContain("TileMapServiceImageryProvider.fromUrl");
    expect(cesiumSource).toContain("resolveNightLightsAlpha");
    expect(headerSource).toContain("NASA GIBS");
    expect(headerSource).toContain("VIIRS Black Marble");
  });
});

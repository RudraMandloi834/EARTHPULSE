import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import {
  ATMOSPHERE_LIGHTING_CONFIG,
  CLOUD_LAYER_LIMITATION,
  EARTH_IMAGERY_SOURCES,
  getGlobePerformanceProfile,
  resolveAltitudeScreenSpaceError,
  resolveNightLightsAlpha,
  resolveNightLightsForAltitude,
} from "./earthVisualConfig";

describe("Phase 2 & 3 — Earth Visual Config, Dynamic Lighting & Adaptive Performance", () => {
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

  it("attenuates coarse level-8 night lights smoothly below 1,800 km down to zero at city close-ups", () => {
    const orbital = resolveNightLightsForAltitude(true, 12_000_000);
    expect(orbital.dayAlpha).toBe(0.0);
    expect(orbital.nightAlpha).toBe(0.9);
    expect(orbital.brightness).toBe(EARTH_IMAGERY_SOURCES.nightLights.brightness);

    const midAltitude = resolveNightLightsForAltitude(true, 960_000);
    expect(midAltitude.dayAlpha).toBe(0.0);
    expect(midAltitude.nightAlpha).toBeGreaterThan(0.0);
    expect(midAltitude.nightAlpha).toBeLessThan(orbital.nightAlpha);
    expect(midAltitude.brightness).toBeGreaterThan(1.0);
    expect(midAltitude.brightness).toBeLessThan(orbital.brightness);

    const cityCloseUp = resolveNightLightsForAltitude(true, 20_000);
    expect(cityCloseUp).toEqual({ dayAlpha: 0.0, nightAlpha: 0.0, brightness: 1.0 });

    const lightingOff = resolveNightLightsForAltitude(false, 12_000_000);
    expect(lightingOff).toEqual({ dayAlpha: 0.0, nightAlpha: 0.0, brightness: 1.0 });
  });

  it("keeps globe sunlight fade active below surface radius so city zooms never flash to unshaded brightness", () => {
    const EARTH_MEAN_RADIUS_M = 6_371_000;
    expect(ATMOSPHERE_LIGHTING_CONFIG.globe.lightingFadeOutDistance).toBeLessThan(
      ATMOSPHERE_LIGHTING_CONFIG.globe.lightingFadeInDistance
    );
    expect(ATMOSPHERE_LIGHTING_CONFIG.globe.lightingFadeInDistance).toBeLessThan(
      EARTH_MEAN_RADIUS_M
    );
    expect(ATMOSPHERE_LIGHTING_CONFIG.globe.atmosphereLightIntensity).toBeLessThan(10.0);
    expect(ATMOSPHERE_LIGHTING_CONFIG.skyAtmosphere.brightnessShift).toBeLessThanOrEqual(0.0);
  });

  it("retains high-resolution satellite base imagery and bundled NaturalEarthII offline fallback", () => {
    expect(EARTH_IMAGERY_SOURCES.primarySatellite.url).toContain("World_Imagery");
    expect(EARTH_IMAGERY_SOURCES.primarySatellite.maximumLevel).toBe(18);
    expect(EARTH_IMAGERY_SOURCES.offlineFallback.url).toBe(
      "/cesium/Assets/Textures/NaturalEarthII"
    );
    expect(CLOUD_LAYER_LIMITATION.available).toBe(false);
  });

  it("scales GPU, DPR, anisotropy, and progressive tile LOD across low-end mobile, Redmi mobile, and desktop", () => {
    const lowEndMobile = getGlobePerformanceProfile(360, 2.5, {
      hardwareConcurrency: 4,
      deviceMemory: 3,
    });
    expect(lowEndMobile.isMobile).toBe(true);
    expect(lowEndMobile.qualityTier).toBe("low");
    expect(lowEndMobile.resolutionScale).toBeCloseTo(0.8, 4);
    expect(lowEndMobile.tileCacheSize).toBeLessThanOrEqual(80);
    expect(lowEndMobile.loadingDescendantLimit).toBeLessThanOrEqual(8);
    expect(lowEndMobile.maximumAnisotropy).toBe(1);
    expect(lowEndMobile.breathingIntervalMs).toBeGreaterThanOrEqual(45);

    const redmiMobile = getGlobePerformanceProfile(393, 2.75);
    expect(redmiMobile.isMobile).toBe(true);
    expect(redmiMobile.qualityTier).toBe("balanced");
    expect(redmiMobile.useBrowserRecommendedResolution).toBe(true);
    expect(redmiMobile.resolutionScale).toBe(1.0);
    expect(redmiMobile.maximumScreenSpaceError).toBe(2.5);
    expect(redmiMobile.tileCacheSize).toBeLessThanOrEqual(120);
    expect(redmiMobile.perFragmentAtmosphere).toBe(false);
    expect(redmiMobile.msaaSamples).toBe(1);
    expect(redmiMobile.preloadSiblings).toBe(false);

    const desktopHiDpi = getGlobePerformanceProfile(1440, 2.0, {
      hardwareConcurrency: 8,
      deviceMemory: 16,
    });
    expect(desktopHiDpi.isMobile).toBe(false);
    expect(desktopHiDpi.qualityTier).toBe("high");
    expect(desktopHiDpi.useBrowserRecommendedResolution).toBe(false);
    expect(desktopHiDpi.resolutionScale).toBeCloseTo(0.75, 4);
    expect(desktopHiDpi.maximumScreenSpaceError).toBe(1.75);
    expect(desktopHiDpi.perFragmentAtmosphere).toBe(true);
    expect(desktopHiDpi.msaaSamples).toBe(4);
    expect(desktopHiDpi.maximumAnisotropy).toBe(4);

    // Progressive zoom LOD refinement
    expect(resolveAltitudeScreenSpaceError(desktopHiDpi, 15_000_000)).toBe(1.75);
    expect(resolveAltitudeScreenSpaceError(desktopHiDpi, 1_000_000)).toBe(1.35);
    expect(resolveAltitudeScreenSpaceError(desktopHiDpi, 20_000)).toBe(1.1);

    expect(resolveAltitudeScreenSpaceError(redmiMobile, 12_200_000)).toBe(2.5);
    expect(resolveAltitudeScreenSpaceError(redmiMobile, 1_000_000)).toBe(1.9);
    expect(resolveAltitudeScreenSpaceError(redmiMobile, 20_000)).toBe(1.45);
  });

  it("wires live UTC lighting, altitude-aware night lights & LOD, hemisphere label culling, and attribution", () => {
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
    expect(cesiumSource).toContain("resolveAltitudeScreenSpaceError");
    expect(cesiumSource).toContain("resolveNightLightsForAltitude");
    expect(cesiumSource).toContain("viewer.clock.multiplier = 1.0");
    expect(cesiumSource).toContain("viewer.clock.shouldAnimate = true");
    expect(cesiumSource).toContain("viewer.camera.percentageChanged = 0.08");
    expect(cesiumSource).toContain("viewer.camera.moveEnd.addEventListener");
    expect(cesiumSource).toContain("frontFacingRecords");
    expect(cesiumSource).toContain("nightLightsLayerRef");
    expect(cesiumSource).toContain("colorToAlpha");
    expect(cesiumSource).toContain("dynamicAtmosphereLightingFromSun");
    expect(cesiumSource).toContain("TileMapServiceImageryProvider.fromUrl");
    expect(headerSource).toContain("NASA GIBS");
    expect(headerSource).toContain("VIIRS Black Marble");
  });
});

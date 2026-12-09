import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import * as Cesium from "cesium";
import {
  ATMOSPHERE_LIGHTING_CONFIG,
  CLOUD_LAYER_LIMITATION,
  EARTH_IMAGERY_SOURCES,
  STORY_MARKER_ZOOM_THRESHOLDS,
  getGlobePerformanceProfile,
  resolveAltitudeScreenSpaceError,
  resolveNightLightsAlpha,
  resolveNightLightsForAltitude,
  resolveStoryMarkerVisibility,
  type StoryMarkerCandidate,
} from "./earthVisualConfig";

describe("Phase 2, 3 & 4 — Earth Visual Config, Night City Lights & Zoom-Aware Story Markers", () => {
  it("uses verified keyless NASA GIBS VIIRS Black Marble night lights visible strictly on the night side", () => {
    expect(EARTH_IMAGERY_SOURCES.nightLights.url).toContain("gibs.earthdata.nasa.gov");
    expect(EARTH_IMAGERY_SOURCES.nightLights.url).toContain("VIIRS_Black_Marble");
    expect(EARTH_IMAGERY_SOURCES.nightLights.url).toContain("GoogleMapsCompatible_Level8");
    expect(EARTH_IMAGERY_SOURCES.nightLights.dayAlpha).toBe(0.0);
    expect(EARTH_IMAGERY_SOURCES.nightLights.nightAlpha).toBeGreaterThan(0.7);
    expect(EARTH_IMAGERY_SOURCES.nightLights.maximumLevel).toBe(8);
    expect(EARTH_IMAGERY_SOURCES.nightLights.colorToAlphaThreshold).toBeGreaterThanOrEqual(0.07);

    expect(resolveNightLightsAlpha(true)).toEqual({ dayAlpha: 0.0, nightAlpha: 0.9 });
    expect(resolveNightLightsAlpha(false)).toEqual({ dayAlpha: 0.0, nightAlpha: 0.0 });
  });

  it("tunes NASA VIIRS city illumination translucently across orbital, regional, and close city zoom without white blobs", () => {
    const orbital = resolveNightLightsForAltitude(true, 12_000_000);
    expect(orbital.dayAlpha).toBe(0.0);
    expect(orbital.nightAlpha).toBe(0.9);
    expect(orbital.brightness).toBe(EARTH_IMAGERY_SOURCES.nightLights.brightness);

    const regional = resolveNightLightsForAltitude(true, 960_000);
    expect(regional.dayAlpha).toBe(0.0);
    expect(regional.nightAlpha).toBeGreaterThan(0.5);
    expect(regional.nightAlpha).toBeLessThan(orbital.nightAlpha);
    expect(regional.shadeNightAlpha).toBeGreaterThan(orbital.shadeNightAlpha);
    expect(regional.shadeNightAlpha).toBeLessThan(0.48);
    expect(regional.brightness).toBeGreaterThan(orbital.brightness);
    expect(regional.brightness).toBeLessThanOrEqual(2.0);

    const cityApproach = resolveNightLightsForAltitude(true, 100_000);
    expect(cityApproach.dayAlpha).toBe(0.0);
    expect(cityApproach.nightAlpha).toBeGreaterThanOrEqual(0.38);
    expect(cityApproach.nightAlpha).toBeLessThanOrEqual(0.44);
    expect(cityApproach.shadeNightAlpha).toBeGreaterThanOrEqual(0.48);
    expect(cityApproach.shadeNightAlpha).toBeLessThanOrEqual(0.52);
    expect(cityApproach.brightness).toBeGreaterThanOrEqual(1.95);
    expect(cityApproach.brightness).toBeLessThanOrEqual(2.0);

    // At 20 km city zoom across any city worldwide, nocturnal surface tint (shadeNightAlpha ~0.52)
    // suppresses daytime green/brown tones while keeping streets clear under translucent VIIRS lights
    const cityCloseUp = resolveNightLightsForAltitude(true, 20_000);
    expect(cityCloseUp.dayAlpha).toBe(0.0);
    expect(cityCloseUp.nightAlpha).toBeGreaterThanOrEqual(0.38);
    expect(cityCloseUp.nightAlpha).toBeLessThanOrEqual(0.42);
    expect(cityCloseUp.shadeNightAlpha).toBeGreaterThanOrEqual(0.5);
    expect(cityCloseUp.brightness).toBeGreaterThanOrEqual(1.94);
    expect(cityCloseUp.brightness).toBeLessThanOrEqual(2.0);
    expect(cityCloseUp.gamma).toBeGreaterThan(1.1);

    const lightingOff = resolveNightLightsForAltitude(false, 12_000_000);
    expect(lightingOff).toEqual({
      dayAlpha: 0.0,
      nightAlpha: 0.0,
      shadeNightAlpha: 0.0,
      brightness: 1.0,
      contrast: 1.0,
      gamma: 1.0,
    });
  });

  it("adapts night-light visibility globally from UTC solar position across both hemispheres without city hardcoding", () => {
    const configSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/components/globe/earthVisualConfig.ts"),
      "utf8"
    );
    for (const cityName of ["Mumbai", "Delhi", "London", "Tokyo", "New York", "Sydney", "São Paulo"]) {
      expect(configSource).not.toContain(cityName);
    }

    const computeSunFixedDirection = (utcIso: string) => {
      const jd = Cesium.JulianDate.fromDate(new Date(utcIso));
      const sunInertial = Cesium.Simon1994PlanetaryPositions.computeSunPositionInEarthInertialFrame(jd);
      const rot = Cesium.Transforms.computeTemeToPseudoFixedMatrix(jd);
      const sunFixed = Cesium.Matrix3.multiplyByVector(rot, sunInertial, new Cesium.Cartesian3());
      return Cesium.Cartesian3.normalize(sunFixed, sunFixed);
    };

    const computeEffectiveNightAlpha = (
      lat: number,
      lon: number,
      sunDir: Cesium.Cartesian3,
      altitudeMeters: number
    ) => {
      const surfacePos = Cesium.Cartesian3.fromDegrees(lon, lat, 0);
      const surfaceNorm = Cesium.Cartesian3.normalize(surfacePos, new Cesium.Cartesian3());
      const lambert = Math.max(0, Cesium.Cartesian3.dot(sunDir, surfaceNorm));
      // Mirrors Cesium GlobeFS.glsl nightBlend = 1.0 - clamp(lambert * 5.0, 0.0, 1.0)
      const nightBlend = 1.0 - Math.min(1.0, Math.max(0.0, lambert * 5.0));
      const style = resolveNightLightsForAltitude(true, altitudeMeters);
      return {
        nightBlend,
        effectiveAlpha: Number((style.dayAlpha + (style.nightAlpha - style.dayAlpha) * nightBlend).toFixed(3)),
        effectiveShadeAlpha: Number((style.shadeNightAlpha * nightBlend).toFixed(3)),
      };
    };

    const cities = [
      { name: "Delhi", lat: 28.6139, lon: 77.209 },
      { name: "Mumbai", lat: 19.076, lon: 72.8777 },
      { name: "London", lat: 51.5074, lon: -0.1278 },
      { name: "Tokyo", lat: 35.6762, lon: 139.6503 },
      { name: "New York", lat: 40.7128, lon: -74.006 },
      { name: "Sydney", lat: -33.8688, lon: 151.2093 },
      { name: "São Paulo", lat: -23.5505, lon: -46.6333 },
    ];

    // 14:25 UTC: India/Tokyo/Sydney are in night; New York & São Paulo are in daylight
    const sun1425 = computeSunFixedDirection("2026-12-09T14:25:00Z");
    const byName1425 = Object.fromEntries(
      cities.map((c) => [c.name, computeEffectiveNightAlpha(c.lat, c.lon, sun1425, 20_000)])
    );
    expect(byName1425["Delhi"].effectiveAlpha).toBeGreaterThanOrEqual(0.38);
    expect(byName1425["Mumbai"].effectiveAlpha).toBeGreaterThanOrEqual(0.38);
    expect(byName1425["Mumbai"].effectiveShadeAlpha).toBeGreaterThanOrEqual(0.5);
    expect(byName1425["Tokyo"].effectiveAlpha).toBeGreaterThanOrEqual(0.38);
    expect(byName1425["Sydney"].effectiveAlpha).toBeGreaterThanOrEqual(0.38);
    expect(byName1425["London"].effectiveAlpha).toBeGreaterThan(0.0);
    expect(byName1425["London"].effectiveAlpha).toBeLessThan(0.38);
    expect(byName1425["New York"].effectiveAlpha).toBe(0);
    expect(byName1425["New York"].effectiveShadeAlpha).toBe(0);
    expect(byName1425["São Paulo"].effectiveAlpha).toBe(0);
    expect(byName1425["São Paulo"].effectiveShadeAlpha).toBe(0);

    // 02:25 UTC (12h shift): London/New York/São Paulo move into night; Tokyo/Sydney move into daylight
    const sun0225 = computeSunFixedDirection("2026-12-09T02:25:00Z");
    const byName0225 = Object.fromEntries(
      cities.map((c) => [c.name, computeEffectiveNightAlpha(c.lat, c.lon, sun0225, 20_000)])
    );
    expect(byName0225["London"].effectiveAlpha).toBeGreaterThanOrEqual(0.38);
    expect(byName0225["New York"].effectiveAlpha).toBeGreaterThanOrEqual(0.38);
    expect(byName0225["São Paulo"].effectiveAlpha).toBeGreaterThanOrEqual(0.38);
    expect(byName0225["São Paulo"].effectiveShadeAlpha).toBeGreaterThanOrEqual(0.5);
    expect(byName0225["Tokyo"].effectiveAlpha).toBe(0);
    expect(byName0225["Sydney"].effectiveAlpha).toBe(0);
  });

  it("hides story markers progressively at city zoom while preserving selected cluster and restoring on zoom out", () => {
    const sampleClusters: StoryMarkerCandidate[] = Array.from({ length: 30 }, (_, i) => ({
      id: `cluster-${i}`,
      intensityTier: i < 5 ? 3 : i < 16 ? 2 : 1,
      importanceScore: 100 - i,
      isBreaking: i === 2,
      storyCount: 5 + (i % 4),
    }));
    const selectedId = "cluster-24";

    // Orbital zoom (>= 4,500 km): capped at orbitalMaxMarkers, prioritizes major/selected clusters
    const orbital = resolveStoryMarkerVisibility(sampleClusters, 12_000_000, selectedId);
    expect(orbital.band).toBe("orbital");
    expect(orbital.hideCollection).toBe(false);
    expect(orbital.visibleIds.size).toBe(STORY_MARKER_ZOOM_THRESHOLDS.orbitalMaxMarkers);
    expect(orbital.visibleIds.has(selectedId)).toBe(true);
    expect(orbital.visibleIds.has("cluster-2")).toBe(true);

    // Regional zoom (250–4,500 km): controlled regional density up to regionalMaxMarkers
    const regional = resolveStoryMarkerVisibility(sampleClusters, 1_200_000, selectedId);
    expect(regional.band).toBe("regional");
    expect(regional.hideCollection).toBe(false);
    expect(regional.visibleIds.size).toBe(STORY_MARKER_ZOOM_THRESHOLDS.regionalMaxMarkers);
    expect(regional.visibleIds.has(selectedId)).toBe(true);

    // City zoom (65–250 km): ordinary story dots hidden completely; only active selected/highlighted marker stays
    const cityWithSel = resolveStoryMarkerVisibility(sampleClusters, 120_000, selectedId);
    expect(cityWithSel.band).toBe("city");
    expect(cityWithSel.hideCollection).toBe(false);
    expect(Array.from(cityWithSel.visibleIds)).toEqual([selectedId]);

    const cityWithoutSel = resolveStoryMarkerVisibility(sampleClusters, 120_000, null);
    expect(cityWithoutSel.band).toBe("city");
    expect(cityWithoutSel.hideCollection).toBe(true);
    expect(cityWithoutSel.visibleIds.size).toBe(0);

    // Close city/street zoom (< 65 km): hide all markers cleanly so downtown imagery is unobstructed
    const closeCity = resolveStoryMarkerVisibility(sampleClusters, 20_000, selectedId);
    expect(closeCity.band).toBe("close_city");
    expect(closeCity.hideCollection).toBe(true);
    expect(closeCity.visibleIds.size).toBe(0);

    // Zooming back out restores markers cleanly
    const restoredRegional = resolveStoryMarkerVisibility(sampleClusters, 1_200_000, selectedId);
    expect(restoredRegional.hideCollection).toBe(false);
    expect(restoredRegional.visibleIds.size).toBe(STORY_MARKER_ZOOM_THRESHOLDS.regionalMaxMarkers);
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

  it("wires live UTC lighting, altitude-aware night lights, zoom-aware story markers, and attribution", () => {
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
    expect(cesiumSource).toContain("nightShadeLayerRef");
    expect(cesiumSource).toContain("SingleTileImageryProvider.fromUrl");
    expect(cesiumSource).toContain("requestVertexNormals: false");
    expect(cesiumSource).toContain("resolveStoryMarkerVisibility");
    expect(cesiumSource).toContain("glowCollection.show = !hideCollection");
    expect(cesiumSource).toContain("if (!entry.billboard.show) continue;");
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

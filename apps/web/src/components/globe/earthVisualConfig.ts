/**
 * Phase 2 — Realistic Earth Visual Configuration & Mobile LOD Profile
 *
 * Centralizes verified imagery layer metadata, atmospheric scattering / sunlight
 * terminator parameters, fallback policies, and responsive WebGL budgets so the
 * globe stays vivid on desktop and smooth on mid-range mobile GPUs (e.g., Redmi Note 8 Pro).
 */

export interface GlobePerformanceProfile {
  isMobile: boolean;
  useBrowserRecommendedResolution: boolean;
  resolutionScale: number;
  maximumScreenSpaceError: number;
  tileCacheSize: number;
  loadingDescendantLimit: number;
  preloadAncestors: boolean;
  preloadSiblings: boolean;
  perFragmentAtmosphere: boolean;
  antialias: boolean;
  msaaSamples: number;
  highDynamicRange: boolean;
  requestWaterMask: boolean;
}

export const EARTH_IMAGERY_SOURCES = {
  primarySatellite: {
    name: "Esri World Imagery",
    url: "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
    credit: "Esri, Maxar, Earthstar Geographics",
    maximumLevel: 18,
    brightness: 1.0,
    contrast: 1.06,
    saturation: 1.08,
    gamma: 1.02,
  },
  nightLights: {
    name: "NASA GIBS VIIRS Black Marble",
    url: "https://gibs.earthdata.nasa.gov/wmts/epsg3857/best/VIIRS_Black_Marble/default/2016-01-01/GoogleMapsCompatible_Level8/{z}/{y}/{x}.png",
    credit:
      "Imagery provided by NASA GIBS (EOSDIS) · VIIRS Black Marble courtesy of NASA/NOAA",
    license: "U.S. Government Public Domain (keyless, CORS-enabled)",
    maximumLevel: 8,
    dayAlpha: 0.0,
    nightAlpha: 0.9,
    brightness: 1.85,
    contrast: 1.15,
    gamma: 1.05,
    colorToAlphaThreshold: 0.04,
  },
  offlineFallback: {
    name: "Natural Earth II",
    url: "/cesium/Assets/Textures/NaturalEarthII",
    credit: "Natural Earth II (Public Domain, bundled local fallback)",
    maximumLevel: 2,
  },
} as const;

/**
 * Reliable, free, CORS-enabled, real-time translucent white global cloud tiles
 * are not currently available from verified keyless public providers (NASA GIBS
 * provides scientific false-color/IR swaths or opaque RGB reflectance rather than
 * translucent global cloud maps). Synthetic/fake cloud noise is intentionally omitted.
 */
export const CLOUD_LAYER_LIMITATION = {
  available: false,
  reason:
    "No verified, keyless, CORS-enabled public global translucent cloud tile layer is currently available; synthetic cloud overlays are intentionally disabled.",
} as const;

export const ATMOSPHERE_LIGHTING_CONFIG = {
  globe: {
    enableLighting: true,
    showGroundAtmosphere: true,
    dynamicAtmosphereLighting: true,
    dynamicAtmosphereLightingFromSun: true,
    atmosphereLightIntensity: 12.0,
    lightingFadeInDistance: 14_000_000,
    lightingFadeOutDistance: 6_500_000,
    nightFadeInDistance: 35_000_000,
    nightFadeOutDistance: 9_000_000,
    atmosphereBrightnessShift: 0.0,
    atmosphereSaturationShift: 0.08,
    atmosphereHueShift: 0.0,
  },
  skyAtmosphere: {
    show: true,
    brightnessShift: 0.02,
    saturationShift: 0.08,
    hueShift: 0.0,
    atmosphereLightIntensity: 11.0,
  },
  fogDensity: 0.00012,
} as const;

/**
 * Computes responsive Cesium WebGL & tile LOD settings for mobile (< 768px) vs desktop.
 * Prevents 2.75x–3x DPR framebuffer oversampling and tile memory thrashing on mobile GPUs.
 */
export function getGlobePerformanceProfile(
  viewportWidth?: number | null,
  devicePixelRatio?: number | null
): GlobePerformanceProfile {
  const isMobile =
    typeof viewportWidth === "number" &&
    Number.isFinite(viewportWidth) &&
    viewportWidth > 0 &&
    viewportWidth < 768;

  const safeDpr =
    typeof devicePixelRatio === "number" &&
    Number.isFinite(devicePixelRatio) &&
    devicePixelRatio > 0
      ? devicePixelRatio
      : 1;

  // On desktop, clamp effective pixel scaling cleanly at 1.5x DPR for sharp rendering without 4K GPU spikes.
  const desktopResolutionScale = Math.min(safeDpr, 1.5) / safeDpr;

  return {
    isMobile,
    useBrowserRecommendedResolution: isMobile,
    resolutionScale: isMobile ? 1.0 : desktopResolutionScale,
    maximumScreenSpaceError: isMobile ? 2.5 : 1.75,
    tileCacheSize: isMobile ? 100 : 220,
    loadingDescendantLimit: isMobile ? 12 : 20,
    preloadAncestors: true,
    preloadSiblings: false,
    perFragmentAtmosphere: !isMobile,
    antialias: !isMobile,
    msaaSamples: isMobile ? 1 : 4,
    highDynamicRange: false,
    requestWaterMask: !isMobile,
  };
}

/**
 * Resolves the effective night-lights alpha when globe sun lighting is toggled.
 * Keeps city lights strictly absent on the daylight side and disabled when sun lighting is off.
 */
export function resolveNightLightsAlpha(lightingEnabled: boolean): {
  dayAlpha: number;
  nightAlpha: number;
} {
  return {
    dayAlpha: EARTH_IMAGERY_SOURCES.nightLights.dayAlpha,
    nightAlpha: lightingEnabled ? EARTH_IMAGERY_SOURCES.nightLights.nightAlpha : 0.0,
  };
}

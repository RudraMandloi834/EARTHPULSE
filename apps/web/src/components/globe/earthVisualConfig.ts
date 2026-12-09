/**
 * Phase 2 & 3 — Realistic Earth Visual Configuration, Dynamic Lighting & Adaptive Performance
 *
 * Centralizes verified imagery layer metadata, continuous UTC atmospheric scattering / sunlight
 * terminator parameters, altitude-aware night lights attenuation, fallback policies, and
 * hardware-adaptive WebGL budgets for smooth mobile and crisp desktop rendering.
 */

export type GlobeQualityTier = "low" | "balanced" | "high";

export interface GlobeHardwareHints {
  hardwareConcurrency?: number | null;
  deviceMemory?: number | null;
}

export interface GlobePerformanceProfile {
  isMobile: boolean;
  qualityTier: GlobeQualityTier;
  useBrowserRecommendedResolution: boolean;
  resolutionScale: number;
  maximumScreenSpaceError: number;
  regionalScreenSpaceError: number;
  closeZoomScreenSpaceError: number;
  tileCacheSize: number;
  loadingDescendantLimit: number;
  preloadAncestors: boolean;
  preloadSiblings: boolean;
  perFragmentAtmosphere: boolean;
  antialias: boolean;
  msaaSamples: number;
  maximumAnisotropy: number;
  highDynamicRange: boolean;
  requestWaterMask: boolean;
  breathingIntervalMs: number;
}

export const EARTH_IMAGERY_SOURCES = {
  primarySatellite: {
    name: "Esri World Imagery",
    url: "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}",
    credit: "Esri, Maxar, Earthstar Geographics",
    maximumLevel: 18,
    brightness: 0.98,
    contrast: 1.05,
    saturation: 1.06,
    gamma: 1.0,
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
    brightness: 1.48,
    contrast: 1.12,
    gamma: 1.02,
    colorToAlphaThreshold: 0.06,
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
    // Restrained solar scatter prevents chalky daylight overexposure
    atmosphereLightIntensity: 8.8,
    // Keep day/night diffuse shading active down to city altitude (6,371km center distance)
    // so flying into twilight or night cities never snaps diffuse lighting to 1.0.
    lightingFadeInDistance: 6_350_000,
    lightingFadeOutDistance: 5_800_000,
    nightFadeInDistance: 28_000_000,
    nightFadeOutDistance: 7_200_000,
    atmosphereBrightnessShift: -0.02,
    atmosphereSaturationShift: 0.06,
    atmosphereHueShift: 0.0,
  },
  skyAtmosphere: {
    show: true,
    brightnessShift: 0.0,
    saturationShift: 0.06,
    hueShift: 0.0,
    atmosphereLightIntensity: 9.5,
  },
  fogDensity: 0.00008,
  fogMinimumBrightness: 0.03,
  fogVisualDensityScalar: 0.12,
} as const;

/**
 * Computes responsive Cesium WebGL & tile LOD settings for mobile (< 768px) vs desktop,
 * scaling cleanly for lower-powered Android hardware without compromising capable desktops.
 */
export function getGlobePerformanceProfile(
  viewportWidth?: number | null,
  devicePixelRatio?: number | null,
  hardwareHints?: GlobeHardwareHints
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

  const cores =
    typeof hardwareHints?.hardwareConcurrency === "number" &&
    Number.isFinite(hardwareHints.hardwareConcurrency) &&
    hardwareHints.hardwareConcurrency > 0
      ? hardwareHints.hardwareConcurrency
      : null;

  const memoryGb =
    typeof hardwareHints?.deviceMemory === "number" &&
    Number.isFinite(hardwareHints.deviceMemory) &&
    hardwareHints.deviceMemory > 0
      ? hardwareHints.deviceMemory
      : null;

  const isLowEndHardware =
    (cores !== null && cores <= 4) || (memoryGb !== null && memoryGb <= 3);

  const qualityTier: GlobeQualityTier = isMobile
    ? isLowEndHardware
      ? "low"
      : "balanced"
    : isLowEndHardware
      ? "balanced"
      : "high";

  // On desktop, clamp effective pixel scaling cleanly at 1.5x DPR for sharp rendering without 4K GPU spikes.
  // On constrained mobile GPUs, cap slightly below native high-DPI overdraw if hardware hints indicate low memory/cores.
  const desktopResolutionScale = Math.min(safeDpr, 1.5) / safeDpr;
  const mobileResolutionScale =
    qualityTier === "low" && safeDpr > 2.0 ? Math.min(safeDpr, 2.0) / safeDpr : 1.0;

  return {
    isMobile,
    qualityTier,
    useBrowserRecommendedResolution: isMobile,
    resolutionScale: isMobile ? mobileResolutionScale : desktopResolutionScale,
    maximumScreenSpaceError: isMobile ? 2.5 : 1.75,
    regionalScreenSpaceError:
      qualityTier === "low" ? 2.15 : isMobile ? 1.9 : 1.35,
    closeZoomScreenSpaceError:
      qualityTier === "low" ? 1.75 : isMobile ? 1.45 : 1.1,
    tileCacheSize: qualityTier === "low" ? 80 : isMobile ? 100 : 220,
    loadingDescendantLimit: qualityTier === "low" ? 8 : isMobile ? 12 : 24,
    preloadAncestors: true,
    preloadSiblings: false,
    perFragmentAtmosphere: !isMobile,
    antialias: !isMobile,
    msaaSamples: isMobile ? 1 : 4,
    maximumAnisotropy: qualityTier === "high" ? 4 : qualityTier === "balanced" ? 2 : 1,
    highDynamicRange: false,
    requestWaterMask: !isMobile,
    breathingIntervalMs: qualityTier === "low" ? 50 : 33,
  };
}

/**
 * Progressively tightens `globe.maximumScreenSpaceError` as the camera zooms in
 * so high-resolution satellite tiles promote cleanly without blurring or orbital GPU spikes.
 */
export function resolveAltitudeScreenSpaceError(
  profile: GlobePerformanceProfile,
  cameraAltitudeMeters: number
): number {
  if (!Number.isFinite(cameraAltitudeMeters) || cameraAltitudeMeters < 0) {
    return profile.maximumScreenSpaceError;
  }
  if (cameraAltitudeMeters < 400_000) {
    return profile.closeZoomScreenSpaceError;
  }
  if (cameraAltitudeMeters < 3_000_000) {
    return profile.regionalScreenSpaceError;
  }
  return profile.maximumScreenSpaceError;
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

const NIGHT_LIGHTS_ORBITAL_ALTITUDE_M = 1_800_000;
const NIGHT_LIGHTS_CUTOFF_ALTITUDE_M = 120_000;

/**
 * Smoothly attenuates coarse level-8 VIIRS Black Marble night lights as the camera zooms
 * from orbital distance (< 1,800 km) down to city close-ups (< 120 km), preventing
 * 600 m/px urban light tiles from smearing as an overexposed white glowing patch over cities.
 */
export function resolveNightLightsForAltitude(
  lightingEnabled: boolean,
  cameraAltitudeMeters: number
): {
  dayAlpha: number;
  nightAlpha: number;
  brightness: number;
} {
  if (!lightingEnabled) {
    return {
      dayAlpha: EARTH_IMAGERY_SOURCES.nightLights.dayAlpha,
      nightAlpha: 0.0,
      brightness: 1.0,
    };
  }

  if (!Number.isFinite(cameraAltitudeMeters) || cameraAltitudeMeters >= NIGHT_LIGHTS_ORBITAL_ALTITUDE_M) {
    return {
      dayAlpha: EARTH_IMAGERY_SOURCES.nightLights.dayAlpha,
      nightAlpha: EARTH_IMAGERY_SOURCES.nightLights.nightAlpha,
      brightness: EARTH_IMAGERY_SOURCES.nightLights.brightness,
    };
  }

  if (cameraAltitudeMeters <= NIGHT_LIGHTS_CUTOFF_ALTITUDE_M) {
    return {
      dayAlpha: EARTH_IMAGERY_SOURCES.nightLights.dayAlpha,
      nightAlpha: 0.0,
      brightness: 1.0,
    };
  }

  const t =
    (cameraAltitudeMeters - NIGHT_LIGHTS_CUTOFF_ALTITUDE_M) /
    (NIGHT_LIGHTS_ORBITAL_ALTITUDE_M - NIGHT_LIGHTS_CUTOFF_ALTITUDE_M);
  // Smoothstep easing prevents abrupt visual pops while zooming to a city
  const smoothT = t * t * (3 - 2 * t);

  return {
    dayAlpha: EARTH_IMAGERY_SOURCES.nightLights.dayAlpha,
    nightAlpha: Number((EARTH_IMAGERY_SOURCES.nightLights.nightAlpha * smoothT).toFixed(3)),
    brightness: Number(
      (1.0 + (EARTH_IMAGERY_SOURCES.nightLights.brightness - 1.0) * smoothT).toFixed(3)
    ),
  };
}

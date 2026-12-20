"use client";

import React, { useEffect, useRef, useState, useCallback } from "react";
import * as Cesium from "cesium";
import "cesium/Build/Cesium/Widgets/widgets.css";
import { EarthPulseEvent } from "@/features/events/demoEvents";
import { GlobeControls } from "./GlobeControls";
import {
  LocationType,
  SelectedLocation,
  VIEW_ALTITUDES_KM,
  isValidCoordinate,
} from "@/features/search/locationTypes";
import { POPULAR_GLOBAL_LOCATIONS } from "@/features/search/globalLocations";
import { ADAPTIVE_GEOGRAPHIC_RECORDS, LabelLevel } from "@/features/search/adaptiveGeographicData";
import {
  selectAdaptiveLabels,
  buildGeographicVisibilityContext,
} from "@/features/search/adaptiveLabelPolicy";
import {
  GlobeNavigationController,
  computeAutoRotateStepRadians,
  getDefaultOrbitalAltitudeMeters,
  resolveOrbitalAltitudeForViewport,
} from "@/features/navigation/globeNavigationController";
import { LayerState } from "@/features/events/filterTypes";
import { calculateWindVectorEndpoint } from "@/features/weather/radarUtils";
import { getWindDirectionCardinal } from "@/components/weather/EnvironmentalDetailPanel";
import { WeatherDto } from "@/lib/api";
import type { StoryCluster } from "@/features/news/storyClusters";
import type { ScreenAnchorPoint } from "./FloatingStoryCard";
import { getBreathingTransform, getStoryGlowSprite } from "./storyGlowSprites";
import {
  isValidScreenPosition,
  safePickEllipsoid,
  safeScenePick,
} from "./cesiumPickUtils";
import {
  ATMOSPHERE_LIGHTING_CONFIG,
  EARTH_IMAGERY_SOURCES,
  getGlobePerformanceProfile,
  resolveAltitudeScreenSpaceError,
  resolveNightLightsForAltitude,
  resolveStoryMarkerVisibility,
} from "./earthVisualConfig";

interface CesiumGlobeProps {
  selectedEvent: EarthPulseEvent | null;
  onSelectEvent: (event: EarthPulseEvent | null) => void;
  storyClusters?: StoryCluster[];
  selectedStoryCluster?: StoryCluster | null;
  highlightedClusterId?: string | null;
  onSelectStoryCluster?: (cluster: StoryCluster | null) => void;
  onSelectedClusterScreenPosition?: (pos: ScreenAnchorPoint | null) => void;
  showStoryGlows?: boolean;
  onCameraUpdate?: (coords: { lat: number; lon: number; heightKm: number }) => void;
  events?: EarthPulseEvent[];
  showEvents?: boolean;
  showWindVector?: boolean;
  selectedLocationWeather?: WeatherDto | null;
  onSelectLocation?: (coords: { lat: number; lon: number } | null) => void;
  targetLocation?: {
    lat: number;
    lon: number;
    heightKm?: number;
    type?: LocationType;
    forceReFly?: boolean;
    requestId?: number;
  } | null;
  selectedLocation?: SelectedLocation | null;
  onSelectCity?: (location: SelectedLocation) => void;
  showCityLabels?: boolean;
  layerState?: LayerState;
  onLayerToggle?: (layer: keyof LayerState) => void;
  isLayersOpen?: boolean;
  onToggleLayers?: () => void;
  onCloseLayers?: () => void;
  onResetView?: () => void;
  mobileSheetActive?: boolean;
  hideMobileControls?: boolean;
  globeMode?: "explore" | "intelligence";
}

let selectedPinCache: string | null = null;

function getSelectedLocationPinIcon(): string {
  if (typeof document === "undefined") return "";
  if (selectedPinCache) return selectedPinCache;

  const canvas = document.createElement("canvas");
  const size = 48;
  canvas.width = size;
  canvas.height = size;
  const ctx = canvas.getContext("2d");
  if (!ctx) return "";

  const center = size / 2;
  const radius = 10;

  // 1. Soft restrained reticle halo (prevents white patch blowout over close city imagery)
  const glow = ctx.createRadialGradient(center, center, radius * 0.5, center, center, center * 0.92);
  glow.addColorStop(0, "rgba(56, 189, 248, 0.28)");
  glow.addColorStop(0.65, "rgba(139, 92, 246, 0.09)");
  glow.addColorStop(1, "rgba(5, 7, 17, 0)");
  ctx.fillStyle = glow;
  ctx.beginPath();
  ctx.arc(center, center, center * 0.92, 0, Math.PI * 2);
  ctx.fill();

  // 2. Deep Orbit Surface backing
  ctx.beginPath();
  ctx.arc(center, center, radius, 0, Math.PI * 2);
  ctx.fillStyle = "#050711";
  ctx.fill();

  // 3. Precision reticle outer ring
  ctx.beginPath();
  ctx.arc(center, center, radius, 0, Math.PI * 2);
  ctx.lineWidth = 2.5;
  ctx.strokeStyle = "#38BDF8";
  ctx.stroke();

  // 4. Center radar pip
  ctx.beginPath();
  ctx.arc(center, center, 4, 0, Math.PI * 2);
  ctx.fillStyle = "#38BDF8";
  ctx.fill();

  // 5. Crosshair pips
  ctx.strokeStyle = "#38BDF8";
  ctx.lineWidth = 2;
  ctx.beginPath();
  ctx.moveTo(center, center - radius - 5);
  ctx.lineTo(center, center - radius);
  ctx.moveTo(center, center + radius);
  ctx.lineTo(center, center + radius + 5);
  ctx.moveTo(center - radius - 5, center);
  ctx.lineTo(center - radius, center);
  ctx.moveTo(center + radius, center);
  ctx.lineTo(center + radius + 5, center);
  ctx.stroke();

  selectedPinCache = canvas.toDataURL();
  return selectedPinCache;
}

function computeStoryClusterScreenAnchor(
  viewer: Cesium.Viewer,
  cluster: StoryCluster
): ScreenAnchorPoint {
  try {
    const worldPos = Cesium.Cartesian3.fromDegrees(cluster.longitude, cluster.latitude, 2000);
    const surfNorm = Cesium.Cartesian3.normalize(worldPos, new Cesium.Cartesian3());
    const camNorm = Cesium.Cartesian3.normalize(viewer.camera.positionWC, new Cesium.Cartesian3());
    const frontFacing = Cesium.Cartesian3.dot(surfNorm, camNorm) > 0.14;
    if (!frontFacing) {
      return { x: 0, y: 0, visible: false };
    }
    const winCoord = Cesium.SceneTransforms.worldToWindowCoordinates(viewer.scene, worldPos);
    const canvasEl = viewer.scene.canvas;
    const canvasRect = canvasEl.getBoundingClientRect();
    if (
      winCoord &&
      Number.isFinite(winCoord.x) &&
      Number.isFinite(winCoord.y) &&
      canvasEl.clientWidth > 0 &&
      canvasEl.clientHeight > 0 &&
      winCoord.x >= 0 &&
      winCoord.x <= canvasEl.clientWidth &&
      winCoord.y >= 0 &&
      winCoord.y <= canvasEl.clientHeight
    ) {
      return {
        x: Math.round(canvasRect.left + winCoord.x + cluster.pixelOffsetX),
        y: Math.round(canvasRect.top + winCoord.y + cluster.pixelOffsetY),
        visible: true,
      };
    }
  } catch {
    // Graceful fallback when scene projection is initializing
  }
  return { x: 0, y: 0, visible: false };
}

export function CesiumGlobe({
  selectedEvent,
  onSelectEvent,
  storyClusters = [],
  selectedStoryCluster = null,
  highlightedClusterId = null,
  onSelectStoryCluster,
  onSelectedClusterScreenPosition,
  showStoryGlows = true,
  onCameraUpdate,
  events = [],
  showEvents = false,
  showWindVector = true,
  selectedLocationWeather,
  onSelectLocation,
  targetLocation,
  selectedLocation,
  onSelectCity,
  showCityLabels = true,
  layerState,
  onLayerToggle,
  isLayersOpen = false,
  onToggleLayers,
  onCloseLayers,
  onResetView,
  mobileSheetActive = false,
  hideMobileControls = false,
  globeMode = "intelligence",
}: CesiumGlobeProps) {
  const effectiveShowStoryGlows = globeMode === "explore" ? false : showStoryGlows;
  const containerRef = useRef<HTMLDivElement>(null);
  const viewerRef = useRef<Cesium.Viewer | null>(null);
  const navigationControllerRef = useRef<GlobeNavigationController>(new GlobeNavigationController());
  const cityLabelsRef = useRef<Cesium.LabelCollection | null>(null);
  const activeLabelsMapRef = useRef<Map<string, Cesium.Label>>(new Map());
  const currentLevelRef = useRef<LabelLevel>("A");
  const activeIdsRef = useRef<Set<string>>(new Set());
  const onSelectLocationRef = useRef(onSelectLocation);
  const onSelectCityRef = useRef(onSelectCity);
  const onSelectEventRef = useRef(onSelectEvent);
  const onCameraUpdateRef = useRef(onCameraUpdate);
  const onSelectStoryClusterRef = useRef(onSelectStoryCluster);
  const onSelectedClusterScreenPosRef = useRef(onSelectedClusterScreenPosition);
  const storyGlowsRef = useRef<Cesium.BillboardCollection | null>(null);
  const storyBillboardsMapRef = useRef<Map<string, { billboard: Cesium.Billboard; cluster: StoryCluster; index: number }>>(new Map());
  const storyClustersRef = useRef<StoryCluster[]>(storyClusters);
  const selectedStoryClusterRef = useRef<StoryCluster | null>(selectedStoryCluster);
  const highlightedClusterIdRef = useRef<string | null>(highlightedClusterId);
  const hoveredStoryIdRef = useRef<string | null>(null);
  const lastScreenAnchorRef = useRef<ScreenAnchorPoint | null>(null);
  const lastFocusedClusterIdRef = useRef<string | null>(null);
  const lastEmittedCamRef = useRef<{ lat: number; lon: number; heightKm: number } | null>(null);
  const handlerRef = useRef<Cesium.ScreenSpaceEventHandler | null>(null);
  const eventsRef = useRef<EarthPulseEvent[]>(events);
  const nightLightsLayerRef = useRef<Cesium.ImageryLayer | null>(null);
  const lightingEnabledRef = useRef<boolean>(true);
  const effectiveShowStoryGlowsRef = useRef<boolean>(effectiveShowStoryGlows);
  effectiveShowStoryGlowsRef.current = effectiveShowStoryGlows;
  const selectedEventRef = useRef<EarthPulseEvent | null>(selectedEvent);
  const selectedLocationRef = useRef<SelectedLocation | null | undefined>(selectedLocation);
  const autoReframeOrbitalRef = useRef<(() => void) | null>(null);
  const orbitalAltitudeRef = useRef<number>(getDefaultOrbitalAltitudeMeters(1280));
  const perfProfileRef = useRef(getGlobePerformanceProfile(1280, 1));
  const syncAltitudeVisualsRef = useRef<(() => void) | null>(null);
  const syncAdaptiveLabelsRef = useRef<(() => void) | null>(null);

  useEffect(() => {
    onSelectLocationRef.current = onSelectLocation;
  }, [onSelectLocation]);

  useEffect(() => {
    onSelectCityRef.current = onSelectCity;
  }, [onSelectCity]);

  useEffect(() => {
    onSelectEventRef.current = onSelectEvent;
  }, [onSelectEvent]);

  useEffect(() => {
    onCameraUpdateRef.current = onCameraUpdate;
  }, [onCameraUpdate]);

  useEffect(() => {
    onSelectStoryClusterRef.current = onSelectStoryCluster;
  }, [onSelectStoryCluster]);

  useEffect(() => {
    onSelectedClusterScreenPosRef.current = onSelectedClusterScreenPosition;
  }, [onSelectedClusterScreenPosition]);

  storyClustersRef.current = storyClusters;
  selectedStoryClusterRef.current = selectedStoryCluster;
  highlightedClusterIdRef.current = highlightedClusterId;
  selectedEventRef.current = selectedEvent;
  selectedLocationRef.current = selectedLocation;

  eventsRef.current = events ?? [];

  const [isRotating, setIsRotating] = useState<boolean>(true);
  const [lightingEnabled, setLightingEnabled] = useState<boolean>(true);
  const [atmosphereEnabled, setAtmosphereEnabled] = useState<boolean>(true);

  const rotationRef = useRef<boolean>(true);
  rotationRef.current = isRotating;
  const isPointerInteractingRef = useRef<boolean>(false);
  const isFlightActiveRef = useRef<boolean>(false);
  const interactionPausedUntilMsRef = useRef<number>(0);

  const INTERACTION_RESUME_DELAY_MS = 1600;
  const FLIGHT_RESUME_DELAY_MS = 1400;

  // Initial setup and viewer creation
  useEffect(() => {
    if (!containerRef.current) return;

    // Mobile browsers reserve gesture space for scroll/zoom overlays; the globe
    // owns all touch gestures (drag/pinch) via Cesium's ScreenSpaceEventHandler, so
    // pin the canvas to prevent accidental page scrolling during globe interaction.
    if (containerRef.current.style.touchAction !== "none") {
      containerRef.current.style.touchAction = "none";
    }

    // Viewer reuse policy: a Viewer owns its WebGL context, scene primitives and
    // pointer handlers. `/` and `/platform` mount different React trees with
    // different prop wiring, so transplanting a live Viewer between them would
    // leave stale handlers and risk GPU-context leaks. Instead the Cesium chunk is
    // warmed ahead of hydration (see cesiumGlobeLoader) and exactly one Viewer is
    // created per mounted globe.
    if (viewerRef.current && !viewerRef.current.isDestroyed()) return;

    // Set Cesium base URL to public assets directory
    if (typeof window !== "undefined") {
      (window as unknown as { CESIUM_BASE_URL: string }).CESIUM_BASE_URL = "/cesium";
    }

    // Configure optional Ion token if provided, without crashing if omitted
    const ionToken = process.env.NEXT_PUBLIC_CESIUM_ION_TOKEN;
    if (ionToken) {
      Cesium.Ion.defaultAccessToken = ionToken;
    }

    // Respect user's motion preferences
    const prefersReducedMotion =
      typeof window !== "undefined" &&
      window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (prefersReducedMotion) {
      setIsRotating(false);
      rotationRef.current = false;
    }

    const viewportWidth =
      typeof window !== "undefined"
        ? window.innerWidth
        : containerRef.current?.clientWidth;
    const viewportHeight =
      typeof window !== "undefined"
        ? window.innerHeight
        : containerRef.current?.clientHeight;
    const canvasWidth =
      containerRef.current?.clientWidth && containerRef.current.clientWidth > 0
        ? containerRef.current.clientWidth
        : viewportWidth;
    const canvasHeight =
      containerRef.current?.clientHeight && containerRef.current.clientHeight > 0
        ? containerRef.current.clientHeight
        : viewportHeight;
    const initialAltitude = resolveOrbitalAltitudeForViewport(canvasWidth, canvasHeight, {
      preferredAltitudeMeters: getDefaultOrbitalAltitudeMeters(viewportWidth),
    });
    orbitalAltitudeRef.current = initialAltitude;
    const devicePixelRatio =
      typeof window !== "undefined" ? window.devicePixelRatio : 1;
    const hardwareHints =
      typeof navigator !== "undefined"
        ? {
            hardwareConcurrency: navigator.hardwareConcurrency,
            deviceMemory: (navigator as Navigator & { deviceMemory?: number }).deviceMemory,
          }
        : undefined;
    const perfProfile = getGlobePerformanceProfile(
      viewportWidth,
      devicePixelRatio,
      hardwareHints
    );
    perfProfileRef.current = perfProfile;

    // Create primary high-resolution satellite imagery provider
    const baseImagery = new Cesium.UrlTemplateImageryProvider({
      url: EARTH_IMAGERY_SOURCES.primarySatellite.url,
      credit: EARTH_IMAGERY_SOURCES.primarySatellite.credit,
      maximumLevel: EARTH_IMAGERY_SOURCES.primarySatellite.maximumLevel,
    });
    const baseLayer = new Cesium.ImageryLayer(baseImagery, {
      minificationFilter: Cesium.TextureMinificationFilter.LINEAR,
      magnificationFilter: Cesium.TextureMagnificationFilter.LINEAR,
      maximumAnisotropy: perfProfile.maximumAnisotropy,
    });
    baseLayer.brightness = EARTH_IMAGERY_SOURCES.primarySatellite.brightness;
    baseLayer.contrast = EARTH_IMAGERY_SOURCES.primarySatellite.contrast;
    baseLayer.saturation = EARTH_IMAGERY_SOURCES.primarySatellite.saturation;
    baseLayer.gamma = EARTH_IMAGERY_SOURCES.primarySatellite.gamma;

    // Initialize Cesium Viewer with minimal HUD chrome and mobile-tuned WebGL settings
    const viewer = new Cesium.Viewer(containerRef.current, {
      baseLayer,
      animation: false,
      timeline: false,
      baseLayerPicker: false,
      geocoder: false,
      homeButton: false,
      sceneModePicker: false,
      navigationHelpButton: false,
      fullscreenButton: false,
      infoBox: false,
      selectionIndicator: false,
      useBrowserRecommendedResolution: perfProfile.useBrowserRecommendedResolution,
      msaaSamples: perfProfile.msaaSamples,
      skyBox: new Cesium.SkyBox({
        sources: {
          positiveX: "/cesium/Assets/Textures/SkyBox/tycho2t3_80_px.jpg",
          negativeX: "/cesium/Assets/Textures/SkyBox/tycho2t3_80_mx.jpg",
          positiveY: "/cesium/Assets/Textures/SkyBox/tycho2t3_80_py.jpg",
          negativeY: "/cesium/Assets/Textures/SkyBox/tycho2t3_80_my.jpg",
          positiveZ: "/cesium/Assets/Textures/SkyBox/tycho2t3_80_pz.jpg",
          negativeZ: "/cesium/Assets/Textures/SkyBox/tycho2t3_80_mz.jpg",
        },
      }),
      contextOptions: {
        webgl: {
          alpha: false,
          antialias: perfProfile.antialias,
          preserveDrawingBuffer: !perfProfile.isMobile,
        },
      },
    });

    viewerRef.current = viewer;
    viewer.resolutionScale = perfProfile.resolutionScale;
    navigationControllerRef.current.setViewer(viewer);

    // Track real-time UTC sun position continuously (1x real clock, zero React state churn)
    viewer.clock.currentTime = Cesium.JulianDate.now();
    viewer.clock.multiplier = 1.0;
    viewer.clock.shouldAnimate = true;

    const scene = viewer.scene;
    const globe = scene.globe;

    // Optional Ion World Terrain when explicitly configured with NEXT_PUBLIC_CESIUM_ION_TOKEN
    if (ionToken) {
      try {
        viewer.scene.setTerrain(
          Cesium.Terrain.fromWorldTerrain({
            // Keep false so Cesium preserves ENABLE_DAYNIGHT_SHADING & dayAlpha/nightAlpha masking worldwide
            requestVertexNormals: false,
            requestWaterMask: perfProfile.requestWaterMask,
          })
        );
      } catch {
        // Keep standard WGS84 ellipsoid gracefully when terrain setup is unavailable
      }
    }

    // Night-side city lights (NASA GIBS VIIRS Black Marble — strictly hidden on daylight hemisphere)
    let nightLayer: Cesium.ImageryLayer | null = null;
    let removeNightErrorListener: (() => void) | undefined;
    const initialNightStyle = resolveNightLightsForAltitude(
      lightingEnabledRef.current,
      initialAltitude
    );

    try {
      const nightProvider = new Cesium.UrlTemplateImageryProvider({
        url: EARTH_IMAGERY_SOURCES.nightLights.url,
        credit: EARTH_IMAGERY_SOURCES.nightLights.credit,
        maximumLevel: EARTH_IMAGERY_SOURCES.nightLights.maximumLevel,
      });
      nightLayer = viewer.imageryLayers.addImageryProvider(nightProvider);
      nightLayer.dayAlpha = initialNightStyle.dayAlpha;
      nightLayer.nightAlpha = initialNightStyle.nightAlpha;
      nightLayer.brightness = initialNightStyle.brightness;
      nightLayer.contrast = initialNightStyle.contrast;
      nightLayer.gamma = initialNightStyle.gamma;
      nightLayer.colorToAlpha = new Cesium.Color(0.0, 0.0, 0.0, 1.0);
      nightLayer.colorToAlphaThreshold =
        EARTH_IMAGERY_SOURCES.nightLights.colorToAlphaThreshold;
      nightLightsLayerRef.current = nightLayer;

      let nightTileErrorCount = 0;
      removeNightErrorListener = nightProvider.errorEvent.addEventListener(() => {
        nightTileErrorCount += 1;
        if (nightTileErrorCount >= 8 && nightLayer && !viewer.isDestroyed()) {
          nightLayer.show = false;
        }
      });
    } catch {
      nightLightsLayerRef.current = null;
    }

    // Graceful local NaturalEarthII fallback if external primary imagery tiles repeatedly fail
    let baseTileErrorCount = 0;
    let fallbackActivated = false;
    const removeBaseErrorListener = baseImagery.errorEvent.addEventListener(() => {
      baseTileErrorCount += 1;
      if (!fallbackActivated && baseTileErrorCount >= 8 && !viewer.isDestroyed()) {
        fallbackActivated = true;
        void Cesium.TileMapServiceImageryProvider.fromUrl(
          EARTH_IMAGERY_SOURCES.offlineFallback.url
        )
          .then((fallbackProvider) => {
            if (viewer.isDestroyed()) return;
            const fallbackLayer = viewer.imageryLayers.addImageryProvider(fallbackProvider, 0);
            fallbackLayer.brightness = 1.02;
            fallbackLayer.contrast = 1.05;
            if (nightLayer && viewer.imageryLayers.contains(nightLayer)) {
              viewer.imageryLayers.raiseToTop(nightLayer);
            }
          })
          .catch(() => {
            // Keep existing base layer safely if fallback fails
          });
      }
    });

    // Natural sunlight direction, smooth day/night terminator & subtle atmospheric scattering
    scene.sun = scene.sun || new Cesium.Sun();
    scene.sun.show = true;
    scene.highDynamicRange = perfProfile.highDynamicRange;
    scene.backgroundColor = Cesium.Color.fromCssColorString("#050711");
    if (scene.fog) {
      scene.fog.enabled = perfProfile.qualityTier !== "low";
      scene.fog.density = ATMOSPHERE_LIGHTING_CONFIG.fogDensity;
      scene.fog.minimumBrightness = ATMOSPHERE_LIGHTING_CONFIG.fogMinimumBrightness;
      scene.fog.visualDensityScalar = ATMOSPHERE_LIGHTING_CONFIG.fogVisualDensityScalar;
    }

    globe.enableLighting = ATMOSPHERE_LIGHTING_CONFIG.globe.enableLighting;
    globe.showGroundAtmosphere = ATMOSPHERE_LIGHTING_CONFIG.globe.showGroundAtmosphere;
    globe.dynamicAtmosphereLighting = ATMOSPHERE_LIGHTING_CONFIG.globe.dynamicAtmosphereLighting;
    globe.dynamicAtmosphereLightingFromSun =
      ATMOSPHERE_LIGHTING_CONFIG.globe.dynamicAtmosphereLightingFromSun;
    globe.atmosphereLightIntensity = ATMOSPHERE_LIGHTING_CONFIG.globe.atmosphereLightIntensity;
    globe.lightingFadeInDistance = ATMOSPHERE_LIGHTING_CONFIG.globe.lightingFadeInDistance;
    globe.lightingFadeOutDistance = ATMOSPHERE_LIGHTING_CONFIG.globe.lightingFadeOutDistance;
    globe.nightFadeInDistance = ATMOSPHERE_LIGHTING_CONFIG.globe.nightFadeInDistance;
    globe.nightFadeOutDistance = ATMOSPHERE_LIGHTING_CONFIG.globe.nightFadeOutDistance;
    globe.atmosphereBrightnessShift =
      ATMOSPHERE_LIGHTING_CONFIG.globe.atmosphereBrightnessShift;
    globe.atmosphereSaturationShift =
      ATMOSPHERE_LIGHTING_CONFIG.globe.atmosphereSaturationShift;
    globe.atmosphereHueShift = ATMOSPHERE_LIGHTING_CONFIG.globe.atmosphereHueShift;

    // Progressive loading & mobile-safe tile LOD budget
    globe.maximumScreenSpaceError = perfProfile.maximumScreenSpaceError;
    globe.tileCacheSize = perfProfile.tileCacheSize;
    globe.loadingDescendantLimit = perfProfile.loadingDescendantLimit;
    globe.preloadAncestors = perfProfile.preloadAncestors;
    globe.preloadSiblings = perfProfile.preloadSiblings;

    syncAltitudeVisualsRef.current = () => {
      if (isCleaningUp || viewer.isDestroyed()) return;
      const altMeters = viewer.camera?.positionCartographic?.height;
      if (!Number.isFinite(altMeters)) return;
      const nextSse = resolveAltitudeScreenSpaceError(perfProfile, altMeters);
      if (Math.abs(globe.maximumScreenSpaceError - nextSse) > 0.01) {
        globe.maximumScreenSpaceError = nextSse;
      }
      const nextNight = resolveNightLightsForAltitude(lightingEnabledRef.current, altMeters);
      if (nightLightsLayerRef.current) {
        if (Math.abs(nightLightsLayerRef.current.dayAlpha - nextNight.dayAlpha) > 0.005) {
          nightLightsLayerRef.current.dayAlpha = nextNight.dayAlpha;
        }
        if (Math.abs(nightLightsLayerRef.current.nightAlpha - nextNight.nightAlpha) > 0.01) {
          nightLightsLayerRef.current.nightAlpha = nextNight.nightAlpha;
        }
        if (Math.abs(nightLightsLayerRef.current.brightness - nextNight.brightness) > 0.01) {
          nightLightsLayerRef.current.brightness = nextNight.brightness;
        }
        if (Math.abs(nightLightsLayerRef.current.contrast - nextNight.contrast) > 0.01) {
          nightLightsLayerRef.current.contrast = nextNight.contrast;
        }
        if (Math.abs(nightLightsLayerRef.current.gamma - nextNight.gamma) > 0.01) {
          nightLightsLayerRef.current.gamma = nextNight.gamma;
        }
      }
      const glowCollection = storyGlowsRef.current;
      if (glowCollection) {
        if (!effectiveShowStoryGlowsRef.current || storyBillboardsMapRef.current.size === 0) {
          glowCollection.show = false;
        } else {
          const { visibleIds, hideCollection } = resolveStoryMarkerVisibility(
            storyClustersRef.current,
            altMeters,
            selectedStoryClusterRef.current?.id,
            highlightedClusterIdRef.current
          );
          glowCollection.show = !hideCollection;
          if (hideCollection) {
            hoveredStoryIdRef.current = null;
          } else {
            for (const [id, entry] of Array.from(storyBillboardsMapRef.current.entries())) {
              const shouldShow = visibleIds.has(id);
              if (entry.billboard.show !== shouldShow) {
                entry.billboard.show = shouldShow;
              }
              if (!shouldShow && hoveredStoryIdRef.current === id) {
                hoveredStoryIdRef.current = null;
              }
            }
          }
        }
      }
    };

    if (scene.skyAtmosphere) {
      scene.skyAtmosphere.show = ATMOSPHERE_LIGHTING_CONFIG.skyAtmosphere.show;
      scene.skyAtmosphere.perFragmentAtmosphere = perfProfile.perFragmentAtmosphere;
      scene.skyAtmosphere.brightnessShift =
        ATMOSPHERE_LIGHTING_CONFIG.skyAtmosphere.brightnessShift;
      scene.skyAtmosphere.saturationShift =
        ATMOSPHERE_LIGHTING_CONFIG.skyAtmosphere.saturationShift;
      scene.skyAtmosphere.hueShift = ATMOSPHERE_LIGHTING_CONFIG.skyAtmosphere.hueShift;
      scene.skyAtmosphere.atmosphereLightIntensity =
        ATMOSPHERE_LIGHTING_CONFIG.skyAtmosphere.atmosphereLightIntensity;
    }

    // Camera inertia, responsive zoom threshold & bounds
    viewer.camera.percentageChanged = 0.08;
    const cameraController = scene.screenSpaceCameraController;
    cameraController.minimumZoomDistance = 3000.0; // 3 km precision urban close-ups
    cameraController.maximumZoomDistance = 45000000.0; // 45,000 km
    cameraController.inertiaSpin = 0.85;
    cameraController.inertiaZoom = 0.8;

    // Initial aspect-aware orbital framing keeps the full Earth disc (and limb story markers)
    // inside portrait mobile and landscape canvases without clipping East/West stories.
    viewer.camera.setView({
      destination: Cesium.Cartesian3.fromDegrees(15.0, 25.0, initialAltitude),
      orientation: {
        heading: Cesium.Math.toRadians(0),
        pitch: Cesium.Math.toRadians(-89.5),
        roll: 0.0,
      },
    });

    // Screen Space Event Handler for Picking Pins (ensure single active handler per canvas)
    if (handlerRef.current && !handlerRef.current.isDestroyed()) {
      handlerRef.current.destroy();
    }
    const handler = new Cesium.ScreenSpaceEventHandler(scene.canvas);
    handlerRef.current = handler;
    let isCleaningUp = false;

    // Click handler to select pin, city label, or inspect geographic coordinate
    handler.setInputAction((movement: { position?: Cesium.Cartesian2 }) => {
      if (isCleaningUp || viewer.isDestroyed() || handler.isDestroyed()) return;
      const position = movement?.position;
      if (!isValidScreenPosition(position, scene.canvas)) return;

      const pickedObject = safeScenePick(viewer, position) as
        | { id?: string | { id?: string } }
        | undefined;
      if (Cesium.defined(pickedObject) && pickedObject?.id) {
        const rawId =
          typeof pickedObject.id === "string" ? pickedObject.id : pickedObject.id.id;

        // 1. Check if clicked object is a geographic label
        if (typeof rawId === "string" && (rawId.startsWith("city-") || rawId.startsWith("geo-"))) {
          const cleanId = rawId.replace(/^city-/, "");

          // Check adaptive geographic records first
          const foundRec = ADAPTIVE_GEOGRAPHIC_RECORDS.find(
            (c) => c.id === cleanId || c.id === rawId || `loc-${c.name.toLowerCase()}` === cleanId
          );
          if (foundRec) {
            const locObj: SelectedLocation = {
              id: foundRec.id,
              name: foundRec.name,
              country: foundRec.country,
              countryCode: foundRec.countryCode,
              region: foundRec.region || foundRec.admin1,
              admin1: foundRec.admin1,
              admin2: foundRec.admin2,
              lat: foundRec.lat,
              lon: foundRec.lon,
              type: foundRec.type,
              viewAltitudeKm: VIEW_ALTITUDES_KM[foundRec.type] || 450,
              population: foundRec.population,
              featureCode: foundRec.featureCode,
              source: "curated",
            };
            onSelectEventRef.current?.(null);
            onSelectCityRef.current?.(locObj);
            isFlightActiveRef.current = true;
            const started = navigationControllerRef.current.flyToLocation(
              {
                lat: locObj.lat,
                lon: locObj.lon,
                type: locObj.type,
                heightKm: locObj.viewAltitudeKm,
                name: locObj.name,
              },
              {
                forceReFly: true,
                onComplete: () => {
                  isFlightActiveRef.current = false;
                  interactionPausedUntilMsRef.current = performance.now() + FLIGHT_RESUME_DELAY_MS;
                },
                onCancel: () => {
                  isFlightActiveRef.current = false;
                  interactionPausedUntilMsRef.current = performance.now() + 900;
                },
              }
            );
            if (!started) {
              isFlightActiveRef.current = false;
            }
            return;
          }

          // Fallback to legacy POPULAR_GLOBAL_LOCATIONS
          const foundCity = POPULAR_GLOBAL_LOCATIONS.find(
            (c) => c.id === cleanId || `loc-${c.name.toLowerCase()}` === cleanId
          );
          if (foundCity) {
            const locObj: SelectedLocation = {
              id: foundCity.id,
              name: foundCity.name,
              country: foundCity.country,
              countryCode: foundCity.countryCode,
              region: foundCity.region,
              lat: foundCity.lat,
              lon: foundCity.lon,
              type: foundCity.type,
              viewAltitudeKm: foundCity.heightKm || VIEW_ALTITUDES_KM[foundCity.type],
              population: foundCity.population,
              source: "curated",
            };
            onSelectEventRef.current?.(null);
            onSelectCityRef.current?.(locObj);
            isFlightActiveRef.current = true;
            const started = navigationControllerRef.current.flyToLocation(
              {
                lat: locObj.lat,
                lon: locObj.lon,
                type: locObj.type,
                heightKm: locObj.viewAltitudeKm,
                name: locObj.name,
              },
              {
                forceReFly: true,
                onComplete: () => {
                  isFlightActiveRef.current = false;
                  interactionPausedUntilMsRef.current = performance.now() + FLIGHT_RESUME_DELAY_MS;
                },
                onCancel: () => {
                  isFlightActiveRef.current = false;
                  interactionPausedUntilMsRef.current = performance.now() + 900;
                },
              }
            );
            if (!started) {
              isFlightActiveRef.current = false;
            }
            return;
          }
        }

        // 2. Check if clicked object is a Story Glow cluster
        if (typeof rawId === "string" && rawId.startsWith("story-cluster::")) {
          const clusterId = rawId.slice("story-cluster::".length);
          const foundCluster = storyClustersRef.current.find((c) => c.id === clusterId);
          if (foundCluster) {
            onSelectEventRef.current?.(null);
            onSelectStoryClusterRef.current?.(foundCluster);
            return;
          }
        }
      }

      // 4. Clicked on empty space on globe ellipsoid: pick WGS84 coordinate
      const cartesian = safePickEllipsoid(viewer, position);
      if (cartesian) {
        const cartographic = Cesium.Cartographic.fromCartesian(cartesian);
        const lon = Cesium.Math.toDegrees(cartographic.longitude);
        const lat = Cesium.Math.toDegrees(cartographic.latitude);
        onSelectEventRef.current?.(null);
        onSelectStoryClusterRef.current?.(null);
        onSelectLocationRef.current?.({ lat, lon });
      } else {
        onSelectEventRef.current?.(null);
        onSelectStoryClusterRef.current?.(null);
        onSelectLocationRef.current?.(null);
      }
    }, Cesium.ScreenSpaceEventType.LEFT_CLICK);

    // Hover highlight for Story Glow clusters (throttled ~60ms with strict screen-coordinate validation)
    let lastHoverCheckMs = 0;
    const clearHoverHighlight = () => {
      const prevId = hoveredStoryIdRef.current;
      if (prevId) {
        hoveredStoryIdRef.current = null;
        const entry = storyBillboardsMapRef.current.get(prevId);
        if (entry) {
          const isSel =
            selectedStoryClusterRef.current?.id === prevId ||
            highlightedClusterIdRef.current === prevId;
          entry.billboard.image = getStoryGlowSprite(
            entry.cluster.accentTone,
            entry.cluster.intensityTier,
            isSel,
            false
          );
          entry.billboard.scale = isSel ? 1.15 : 1.0;
        }
      }
      if (!viewer.isDestroyed() && scene.canvas) {
        scene.canvas.style.cursor = "grab";
      }
    };

    handler.setInputAction((movement: { endPosition?: Cesium.Cartesian2 }) => {
      if (isCleaningUp || viewer.isDestroyed() || handler.isDestroyed()) return;

      const endPos = movement?.endPosition;
      if (!isValidScreenPosition(endPos, scene.canvas)) {
        clearHoverHighlight();
        return;
      }

      // Capture fresh coordinate snapshot before updating throttle gate
      const capturedPos = { x: endPos.x, y: endPos.y };
      const nowMs = performance.now();
      if (nowMs - lastHoverCheckMs < 60) return;
      lastHoverCheckMs = nowMs;

      const picked = safeScenePick(viewer, capturedPos) as
        | { id?: string | { id?: string } }
        | undefined;
      const rawHoverId =
        Cesium.defined(picked) && picked?.id
          ? typeof picked.id === "string"
            ? picked.id
            : picked.id.id
          : null;
      const nextHoverClusterId =
        typeof rawHoverId === "string" && rawHoverId.startsWith("story-cluster::")
          ? rawHoverId.slice("story-cluster::".length)
          : null;

      if (hoveredStoryIdRef.current !== nextHoverClusterId) {
        const prevId = hoveredStoryIdRef.current;
        hoveredStoryIdRef.current = nextHoverClusterId;

        const updateHoverSprite = (id: string | null, hovered: boolean) => {
          if (!id) return;
          const entry = storyBillboardsMapRef.current.get(id);
          if (!entry) return;
          const isSel =
            selectedStoryClusterRef.current?.id === id ||
            highlightedClusterIdRef.current === id;
          entry.billboard.image = getStoryGlowSprite(
            entry.cluster.accentTone,
            entry.cluster.intensityTier,
            isSel,
            hovered
          );
          entry.billboard.scale = isSel ? 1.15 : hovered ? 1.08 : 1.0;
        };

        updateHoverSprite(prevId, false);
        updateHoverSprite(nextHoverClusterId, true);
      }

      scene.canvas.style.cursor =
        typeof rawHoverId === "string" &&
        (rawHoverId.startsWith("story-cluster::") ||
          rawHoverId.startsWith("city-") ||
          rawHoverId.startsWith("geo-"))
          ? "pointer"
          : "grab";
    }, Cesium.ScreenSpaceEventType.MOUSE_MOVE);

    // Pause auto-rotation temporarily during active user drag/zoom/pinch, then resume cleanly after release
    const beginPointerInteraction = () => {
      isPointerInteractingRef.current = true;
      interactionPausedUntilMsRef.current = performance.now() + INTERACTION_RESUME_DELAY_MS;
    };
    const endPointerInteraction = () => {
      if (isPointerInteractingRef.current) {
        isPointerInteractingRef.current = false;
        interactionPausedUntilMsRef.current = performance.now() + INTERACTION_RESUME_DELAY_MS;
      }
    };
    const deferWheelInteraction = () => {
      interactionPausedUntilMsRef.current = performance.now() + INTERACTION_RESUME_DELAY_MS;
    };

    handler.setInputAction(beginPointerInteraction, Cesium.ScreenSpaceEventType.LEFT_DOWN);
    handler.setInputAction(beginPointerInteraction, Cesium.ScreenSpaceEventType.RIGHT_DOWN);
    handler.setInputAction(beginPointerInteraction, Cesium.ScreenSpaceEventType.MIDDLE_DOWN);
    handler.setInputAction(beginPointerInteraction, Cesium.ScreenSpaceEventType.PINCH_START);
    handler.setInputAction(endPointerInteraction, Cesium.ScreenSpaceEventType.LEFT_UP);
    handler.setInputAction(endPointerInteraction, Cesium.ScreenSpaceEventType.RIGHT_UP);
    handler.setInputAction(endPointerInteraction, Cesium.ScreenSpaceEventType.MIDDLE_UP);
    handler.setInputAction(endPointerInteraction, Cesium.ScreenSpaceEventType.PINCH_END);
    handler.setInputAction(deferWheelInteraction, Cesium.ScreenSpaceEventType.WHEEL);
    scene.canvas.addEventListener("mouseleave", clearHoverHighlight);
    window.addEventListener("pointerup", endPointerInteraction);
    window.addEventListener("pointercancel", endPointerInteraction);

    // Single Planetary Auto-Rotation, Clock Sync & Telemetry Loop attached to viewer.scene.postRender
    let lastRotateTickMs = performance.now();
    let lastClockSyncMs = lastRotateTickMs;
    const onPostRender = () => {
      const nowMs = performance.now();
      if (nowMs - lastClockSyncMs >= 30_000 && viewer && !viewer.isDestroyed()) {
        lastClockSyncMs = nowMs;
        const nowJulian = Cesium.JulianDate.now();
        if (Math.abs(Cesium.JulianDate.secondsDifference(nowJulian, viewer.clock.currentTime)) > 5) {
          viewer.clock.currentTime = nowJulian;
        }
      }
      const shouldRotate =
        rotationRef.current &&
        !isPointerInteractingRef.current &&
        !isFlightActiveRef.current &&
        nowMs >= interactionPausedUntilMsRef.current &&
        (typeof document === "undefined" || document.visibilityState === "visible");

      if (shouldRotate && viewer && !viewer.isDestroyed()) {
        const stepRad = computeAutoRotateStepRadians(
          nowMs - lastRotateTickMs,
          viewer.camera.positionCartographic.height
        );
        if (stepRad > 0) {
          viewer.scene.camera.rotate(Cesium.Cartesian3.UNIT_Z, -stepRad);
        }
      }
      lastRotateTickMs = nowMs;

      // Emit projected screen anchor only when a StoryCluster is selected and position meaningfully moves
      const activeCluster = selectedStoryClusterRef.current;
      const anchorCallback = onSelectedClusterScreenPosRef.current;
      if (activeCluster && anchorCallback && viewer && !viewer.isDestroyed()) {
        const nextAnchor = computeStoryClusterScreenAnchor(viewer, activeCluster);
        const prevAnchor = lastScreenAnchorRef.current;
        if (
          !prevAnchor ||
          prevAnchor.visible !== nextAnchor.visible ||
          Math.abs(prevAnchor.x - nextAnchor.x) >= 2 ||
          Math.abs(prevAnchor.y - nextAnchor.y) >= 2
        ) {
          lastScreenAnchorRef.current = nextAnchor;
          anchorCallback(nextAnchor);
        }
      } else if (!activeCluster && lastScreenAnchorRef.current !== null) {
        lastScreenAnchorRef.current = null;
        onSelectedClusterScreenPosRef.current?.(null);
      }

      // Throttled camera telemetry update (only when position meaningfully changes)
      const cameraUpdateCb = onCameraUpdateRef.current;
      if (cameraUpdateCb && viewer && !viewer.isDestroyed()) {
        const carto = viewer.camera.positionCartographic;
        const lat = Cesium.Math.toDegrees(carto.latitude);
        const lon = Cesium.Math.toDegrees(carto.longitude);
        const heightKm = carto.height / 1000;
        const prevCam = lastEmittedCamRef.current;
        if (
          !prevCam ||
          Math.abs(prevCam.lat - lat) >= 0.05 ||
          Math.abs(prevCam.lon - lon) >= 0.05 ||
          Math.abs(prevCam.heightKm - heightKm) / Math.max(1, prevCam.heightKm) >= 0.015
        ) {
          lastEmittedCamRef.current = { lat, lon, heightKm };
          cameraUpdateCb({ lat, lon, heightKm });
        }
      }
    };

    viewer.scene.postRender.addEventListener(onPostRender);

    // Keep Cesium WebGL viewport crisp across split-screen <-> full-platform container resizes
    // and re-fit orbital framing after orientation/aspect changes without recreating the Viewer.
    let resizeObserver: ResizeObserver | null = null;
    if (typeof ResizeObserver !== "undefined" && containerRef.current) {
      let lastWidth = containerRef.current.clientWidth;
      let lastHeight = containerRef.current.clientHeight;
      resizeObserver = new ResizeObserver((entries) => {
        if (isCleaningUp || !viewer || viewer.isDestroyed()) return;
        const rect = entries[0]?.contentRect;
        if (!rect || rect.width <= 0 || rect.height <= 0) return;
        const widthChanged = Math.round(rect.width) !== Math.round(lastWidth);
        const heightChanged = Math.round(rect.height) !== Math.round(lastHeight);
        if (!widthChanged && !heightChanged) return;
        lastWidth = rect.width;
        lastHeight = rect.height;
        viewer.resize();
        autoReframeOrbitalRef.current?.();
        syncAltitudeVisualsRef.current?.();
        syncAdaptiveLabelsRef.current?.();
      });
      resizeObserver.observe(containerRef.current);
    }

    autoReframeOrbitalRef.current = () => {
      if (isCleaningUp || !viewer || viewer.isDestroyed()) return;
      const el = containerRef.current;
      if (!el || el.clientWidth <= 0 || el.clientHeight <= 0) return;
      const currentHeight = viewer.camera.positionCartographic.height;
      const prevOrbital = orbitalAltitudeRef.current;
      const isOrbitalOverview =
        !isFlightActiveRef.current &&
        !isPointerInteractingRef.current &&
        !selectedStoryClusterRef.current &&
        !selectedEventRef.current &&
        !selectedLocationRef.current &&
        Math.abs(currentHeight - prevOrbital) / Math.max(1, prevOrbital) < 0.2;
      if (!isOrbitalOverview) return;

      const nextOrbital = resolveOrbitalAltitudeForViewport(el.clientWidth, el.clientHeight, {
        preferredAltitudeMeters: getDefaultOrbitalAltitudeMeters(
          typeof window !== "undefined" ? window.innerWidth : el.clientWidth
        ),
      });
      if (Math.abs(nextOrbital - prevOrbital) < 1000) return;

      const carto = viewer.camera.positionCartographic;
      const lon = Cesium.Math.toDegrees(carto.longitude);
      const lat = Cesium.Math.toDegrees(carto.latitude);
      viewer.camera.setView({
        destination: Cesium.Cartesian3.fromDegrees(lon, lat, nextOrbital),
        orientation: {
          heading: viewer.camera.heading,
          pitch: viewer.camera.pitch,
          roll: viewer.camera.roll,
        },
      });
      orbitalAltitudeRef.current = nextOrbital;
    };

    const activeLabelsMap = activeLabelsMapRef.current;
    const activeIds = activeIdsRef.current;
    const navigationController = navigationControllerRef.current;
    const storyBillboardsMap = storyBillboardsMapRef.current;

    // Cleanup resources on unmount
    return () => {
      isCleaningUp = true;
      removeBaseErrorListener?.();
      removeNightErrorListener?.();
      nightLightsLayerRef.current = null;
      autoReframeOrbitalRef.current = null;
      syncAltitudeVisualsRef.current = null;
      scene.canvas.removeEventListener("mouseleave", clearHoverHighlight);
      window.removeEventListener("pointerup", endPointerInteraction);
      window.removeEventListener("pointercancel", endPointerInteraction);
      hoveredStoryIdRef.current = null;
      isPointerInteractingRef.current = false;
      isFlightActiveRef.current = false;
      if (resizeObserver) {
        resizeObserver.disconnect();
      }
      if (!viewer.isDestroyed()) {
        viewer.scene.postRender.removeEventListener(onPostRender);
      }
      if (handler && !handler.isDestroyed()) {
        handler.destroy();
      }
      if (viewer && !viewer.isDestroyed()) {
        if (storyGlowsRef.current) {
          try {
            viewer.scene.primitives.remove(storyGlowsRef.current);
          } catch {
            // Ignore cleanup errors
          }
          storyGlowsRef.current = null;
          storyBillboardsMap.clear();
        }
        if (cityLabelsRef.current) {
          try {
            viewer.scene.primitives.remove(cityLabelsRef.current);
          } catch {
            // Ignore removal errors during destroy
          }
          cityLabelsRef.current = null;
          activeLabelsMap.clear();
          activeIds.clear();
        }
        navigationController.destroy();
        viewer.destroy();
      }
      viewerRef.current = null;
      handlerRef.current = null;
    };
  }, []);

  // Manage localized atmospheric wind vector and weather beacon on selected location
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;

    const weatherEntityIds = ["weather-wind-vector", "weather-wind-label", "weather-origin-beacon"];
    const removeWeatherEntities = () => {
      weatherEntityIds.forEach((id) => {
        const existing = viewer.entities.getById(id);
        if (existing) {
          viewer.entities.remove(existing);
        }
      });
    };

    removeWeatherEntities();

    if (!showWindVector || !selectedLocation || !selectedLocationWeather?.current) {
      return;
    }

    const currentW = selectedLocationWeather.current;
    const lat = selectedLocation.lat;
    const lon = selectedLocation.lon;
    const speed = currentW.windSpeedKmh;
    const dir = currentW.windDirectionDeg;

    if (speed == null || dir == null) return;

    try {
      const endPoint = calculateWindVectorEndpoint(lat, lon, dir, speed);
      const isStrongWind = speed > 40;
      const arrowColor = isStrongWind
        ? Cesium.Color.fromCssColorString("#F59E0B")
        : Cesium.Color.fromCssColorString("#38BDF8");

      // 1. Wind Flow Vector Polyline Arrow
      viewer.entities.add({
        id: "weather-wind-vector",
        name: `Atmospheric Wind Flow: ${Math.round(speed)} km/h`,
        polyline: {
          positions: Cesium.Cartesian3.fromDegreesArrayHeights([
            lon, lat, 2000,
            endPoint.lon, endPoint.lat, 2000,
          ]),
          width: 6,
          material: new Cesium.PolylineArrowMaterialProperty(arrowColor),
        },
      });

      // 2. Wind Speed & Direction Label at vector head
      viewer.entities.add({
        id: "weather-wind-label",
        position: Cesium.Cartesian3.fromDegrees(endPoint.lon, endPoint.lat, 3000),
        label: {
          text: `${Math.round(speed)} km/h ${getWindDirectionCardinal(dir)}`,
          font: "11px Inter, system-ui, sans-serif",
          fillColor: Cesium.Color.fromCssColorString("#FFFFFF"),
          outlineColor: Cesium.Color.fromCssColorString("#050711"),
          outlineWidth: 3,
          style: Cesium.LabelStyle.FILL_AND_OUTLINE,
          verticalOrigin: Cesium.VerticalOrigin.BOTTOM,
          horizontalOrigin: Cesium.HorizontalOrigin.CENTER,
          disableDepthTestDistance: Number.POSITIVE_INFINITY,
          distanceDisplayCondition: new Cesium.DistanceDisplayCondition(0.0, 5000000.0),
        },
      });

      // 3. Origin Weather Beacon with current temperature and condition
      if (currentW.temperatureC != null) {
        viewer.entities.add({
          id: "weather-origin-beacon",
          position: Cesium.Cartesian3.fromDegrees(lon, lat, 2500),
          label: {
            text: `${Math.round(currentW.temperatureC)}°C  ${currentW.condition || ""}`,
            font: "bold 12px Inter, system-ui, sans-serif",
            fillColor: Cesium.Color.fromCssColorString("#38BDF8"),
            outlineColor: Cesium.Color.fromCssColorString("#050711"),
            outlineWidth: 4,
            style: Cesium.LabelStyle.FILL_AND_OUTLINE,
            pixelOffset: new Cesium.Cartesian2(0, -18),
            verticalOrigin: Cesium.VerticalOrigin.BOTTOM,
            horizontalOrigin: Cesium.HorizontalOrigin.CENTER,
            disableDepthTestDistance: Number.POSITIVE_INFINITY,
            distanceDisplayCondition: new Cesium.DistanceDisplayCondition(0.0, 5000000.0),
          },
        });
      }
    } catch {
      // Graceful fallback
    }

    return () => {
      if (viewer && !viewer.isDestroyed()) {
        removeWeatherEntities();
      }
    };
  }, [showWindVector, selectedLocation, selectedLocationWeather]);

  // Manage dedicated selected location marker on the 3D globe
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;

    const existingMarker = viewer.entities.getById("selected-location-marker");
    if (existingMarker) {
      viewer.entities.remove(existingMarker);
    }

    if (!selectedLocation || !isValidCoordinate(selectedLocation.lat, selectedLocation.lon)) {
      return;
    }

    const pinImage = getSelectedLocationPinIcon();
    viewer.entities.add({
      id: "selected-location-marker",
      name: `Selected: ${selectedLocation.name}`,
      position: Cesium.Cartesian3.fromDegrees(selectedLocation.lon, selectedLocation.lat, 150.0),
      billboard: {
        image: pinImage,
        verticalOrigin: Cesium.VerticalOrigin.CENTER,
        horizontalOrigin: Cesium.HorizontalOrigin.CENTER,
        scaleByDistance: new Cesium.NearFarScalar(2e4, 0.85, 4e7, 0.65),
        disableDepthTestDistance: 250000.0,
        eyeOffset: new Cesium.Cartesian3(0.0, 0.0, -120.0),
      },
    });

    return () => {
      if (viewer && !viewer.isDestroyed()) {
        const marker = viewer.entities.getById("selected-location-marker");
        if (marker) viewer.entities.remove(marker);
      }
    };
  }, [selectedLocation]);

  // Global Events blue-dot markers are removed in Phase 14C: keep viewer.entities restricted to weather & selected-location pins
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;
    eventsRef.current = events;
    void selectedEvent;
    void showEvents;

    const staleEntities = viewer.entities.values.filter(
      (e) => !e.id.startsWith("weather-") && e.id !== "selected-location-marker"
    );
    staleEntities.forEach((e) => viewer.entities.remove(e));
  }, [events, selectedEvent, showEvents]);

  // Manage Story Glow Cluster Billboards in Cesium BillboardCollection (reuses primitives in place)
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;

    if (!storyGlowsRef.current) {
      storyGlowsRef.current = viewer.scene.primitives.add(new Cesium.BillboardCollection());
    }

    const collection = storyGlowsRef.current;
    if (!collection) return;
    const map = storyBillboardsMapRef.current;

    if (!effectiveShowStoryGlows || !storyClusters || storyClusters.length === 0) {
      collection.removeAll();
      map.clear();
      return;
    }

    const nextIds = new Set(storyClusters.map((c) => c.id));
    for (const [id, entry] of Array.from(map.entries())) {
      if (!nextIds.has(id)) {
        try {
          collection.remove(entry.billboard);
        } catch {
          // ignore removal failure
        }
        map.delete(id);
      }
    }

    storyClusters.forEach((cluster, index) => {
      const isSelected = selectedStoryCluster?.id === cluster.id;
      const isCarouselHighlighted = highlightedClusterId === cluster.id;
      const isEmphasized = isSelected || isCarouselHighlighted;
      const isHovered = hoveredStoryIdRef.current === cluster.id;
      const hasAnySel = Boolean(selectedStoryCluster);
      const isNearbyToSel = Boolean(
        selectedStoryCluster &&
          selectedStoryCluster.id !== cluster.id &&
          ((selectedStoryCluster.countryCode &&
            cluster.countryCode === selectedStoryCluster.countryCode) ||
            (Math.abs(cluster.latitude - selectedStoryCluster.latitude) <= 8 &&
              Math.abs(cluster.longitude - selectedStoryCluster.longitude) <= 8))
      );

      const sprite = getStoryGlowSprite(
        cluster.accentTone,
        cluster.intensityTier,
        isEmphasized,
        isHovered
      );
      const pos = Cesium.Cartesian3.fromDegrees(cluster.longitude, cluster.latitude, 2000);
      const pxOffset = new Cesium.Cartesian2(cluster.pixelOffsetX, cluster.pixelOffsetY);
      const eyeOffset = isEmphasized
        ? new Cesium.Cartesian3(0.0, 0.0, -800.0)
        : new Cesium.Cartesian3(0.0, 0.0, -250.0);
      const initialTransform = getBreathingTransform(0, index, true, isEmphasized, isHovered, {
        intensityTier: cluster.intensityTier,
        hasActiveSelection: hasAnySel,
        isNearbyToSelection: isNearbyToSel,
      });

      const existing = map.get(cluster.id);
      if (existing) {
        existing.cluster = cluster;
        existing.index = index;
        existing.billboard.position = pos;
        existing.billboard.image = sprite;
        existing.billboard.pixelOffset = pxOffset;
        existing.billboard.eyeOffset = eyeOffset;
        existing.billboard.scale = initialTransform.scale;
        existing.billboard.color = Cesium.Color.fromAlpha(Cesium.Color.WHITE, initialTransform.alpha);
      } else {
        const billboard = collection.add({
          id: `story-cluster::${cluster.id}`,
          position: pos,
          image: sprite,
          verticalOrigin: Cesium.VerticalOrigin.CENTER,
          horizontalOrigin: Cesium.HorizontalOrigin.CENTER,
          pixelOffset: pxOffset,
          scaleByDistance: new Cesium.NearFarScalar(2e5, 1.08, 4.0e7, 0.76),
          disableDepthTestDistance: Number.POSITIVE_INFINITY,
          eyeOffset,
          scale: initialTransform.scale,
          color: Cesium.Color.fromAlpha(Cesium.Color.WHITE, initialTransform.alpha),
        });
        map.set(cluster.id, { billboard, cluster, index });
      }
    });

    syncAltitudeVisualsRef.current?.();
  }, [storyClusters, selectedStoryCluster, highlightedClusterId, effectiveShowStoryGlows]);

  // Smooth breathing glow animation without React state churn; honors prefers-reduced-motion & pauses cleanly when tab is hidden
  useEffect(() => {
    if (typeof window === "undefined") return;
    if (!effectiveShowStoryGlows || storyClusters.length === 0) return;

    const mediaQuery = window.matchMedia("(prefers-reduced-motion: reduce)");
    let reduced = mediaQuery.matches;
    let rafId = 0;
    let lastTickMs = 0;
    const startMs = performance.now();

    const applyFrame = (nowMs: number) => {
      if (!storyGlowsRef.current || !storyGlowsRef.current.show) return;
      const elapsedSec = (nowMs - startMs) / 1000;
      const activeSel = selectedStoryClusterRef.current;
      const hasAnySel = Boolean(activeSel);
      for (const [id, entry] of Array.from(storyBillboardsMapRef.current.entries())) {
        if (!entry.billboard.show) continue;
        const isSel = activeSel?.id === id || highlightedClusterIdRef.current === id;
        const isHov = hoveredStoryIdRef.current === id;
        const isNearby = Boolean(
          activeSel &&
            !isSel &&
            ((activeSel.countryCode && entry.cluster.countryCode === activeSel.countryCode) ||
              (Math.abs(entry.cluster.latitude - activeSel.latitude) <= 8 &&
                Math.abs(entry.cluster.longitude - activeSel.longitude) <= 8))
        );
        const { scale, alpha } = getBreathingTransform(elapsedSec, entry.index, reduced, isSel, isHov, {
          intensityTier: entry.cluster.intensityTier,
          hasActiveSelection: hasAnySel,
          isNearbyToSelection: isNearby,
        });
        entry.billboard.scale = scale;
        entry.billboard.color = Cesium.Color.fromAlpha(Cesium.Color.WHITE, alpha);
      }
    };

    const stopRaf = () => {
      if (rafId) {
        cancelAnimationFrame(rafId);
        rafId = 0;
      }
    };

    const tick = (nowMs: number) => {
      rafId = 0;
      if (reduced || document.visibilityState !== "visible") return;
      const frameBudgetMs = perfProfileRef.current.breathingIntervalMs;
      if (nowMs - lastTickMs >= frameBudgetMs) {
        lastTickMs = nowMs;
        applyFrame(nowMs);
      }
      rafId = requestAnimationFrame(tick);
    };

    const startOrSettle = () => {
      if (reduced) {
        stopRaf();
        applyFrame(performance.now());
      } else if (document.visibilityState === "visible") {
        if (!rafId) rafId = requestAnimationFrame(tick);
      } else {
        stopRaf();
      }
    };

    const onMotionChange = () => {
      reduced = mediaQuery.matches;
      startOrSettle();
    };

    const onVisibilityChange = () => {
      startOrSettle();
    };

    startOrSettle();
    mediaQuery.addEventListener?.("change", onMotionChange);
    document.addEventListener("visibilitychange", onVisibilityChange);
    return () => {
      stopRaf();
      mediaQuery.removeEventListener?.("change", onMotionChange);
      document.removeEventListener("visibilitychange", onVisibilityChange);
    };
  }, [effectiveShowStoryGlows, storyClusters.length]);

  // Immediate screen anchor sync & smooth camera focus only when selecting a genuinely new cluster ID
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!selectedStoryCluster) {
      lastFocusedClusterIdRef.current = null;
      lastScreenAnchorRef.current = null;
      onSelectedClusterScreenPosRef.current?.(null);
      return;
    }

    if (!viewer || viewer.isDestroyed()) return;

    // Emit immediate projected position for the selected cluster so switching clusters never flashes stale coords
    const immediateAnchor = computeStoryClusterScreenAnchor(viewer, selectedStoryCluster);
    lastScreenAnchorRef.current = immediateAnchor;
    onSelectedClusterScreenPosRef.current?.(immediateAnchor);

    // Do not hijack/re-fly camera when reconcileSelectedStoryCluster updates counts on the same active cluster
    if (lastFocusedClusterIdRef.current === selectedStoryCluster.id) {
      return;
    }
    lastFocusedClusterIdRef.current = selectedStoryCluster.id;

    isPointerInteractingRef.current = false;
    isFlightActiveRef.current = true;

    const navType =
      selectedStoryCluster.scope === "LOCAL"
        ? "city"
        : selectedStoryCluster.scope === "REGIONAL"
          ? "region"
          : "country";

    const started = navigationControllerRef.current.flyToLocation(
      {
        lat: selectedStoryCluster.latitude,
        lon: selectedStoryCluster.longitude,
        type: navType,
        heightKm:
          selectedStoryCluster.scope === "LOCAL"
            ? 45
            : selectedStoryCluster.scope === "REGIONAL"
              ? 1000
              : 2800,
        name: selectedStoryCluster.locationName,
      },
      {
        onComplete: () => {
          isFlightActiveRef.current = false;
          interactionPausedUntilMsRef.current = performance.now() + FLIGHT_RESUME_DELAY_MS;
        },
        onCancel: () => {
          isFlightActiveRef.current = false;
          interactionPausedUntilMsRef.current = performance.now() + 900;
        },
      }
    );
    if (!started) {
      isFlightActiveRef.current = false;
    }
  }, [selectedStoryCluster]);

  // Synchronizes progressive adaptive labels directly into Cesium's LabelCollection
  const syncAdaptiveLabels = useCallback(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;

    if (!cityLabelsRef.current) {
      cityLabelsRef.current = viewer.scene.primitives.add(new Cesium.LabelCollection());
    }

    const labelCollection = cityLabelsRef.current;
    if (!labelCollection) return;

    if (showCityLabels === false) {
      labelCollection.removeAll();
      activeLabelsMapRef.current.clear();
      activeIdsRef.current.clear();
      return;
    }

    const carto = viewer.camera.positionCartographic;
    const altitudeKm = carto.height / 1000.0;
    const centerLat = Cesium.Math.toDegrees(carto.latitude);
    const centerLon = Cesium.Math.toDegrees(carto.longitude);

    const canvas = viewer.scene.canvas;
    const viewportDimensions = canvas
      ? { width: canvas.clientWidth, height: canvas.clientHeight }
      : undefined;

    // Filter out back-hemisphere labels so far-side cities never consume visible label budget
    const camNorm = Cesium.Cartesian3.normalize(viewer.camera.positionWC, new Cesium.Cartesian3());
    const scratchSurf = new Cesium.Cartesian3();
    const frontFacingRecords = ADAPTIVE_GEOGRAPHIC_RECORDS.filter((rec) => {
      if (!isValidCoordinate(rec.lat, rec.lon)) return false;
      Cesium.Cartesian3.fromDegrees(rec.lon, rec.lat, 0, undefined, scratchSurf);
      Cesium.Cartesian3.normalize(scratchSurf, scratchSurf);
      return Cesium.Cartesian3.dot(scratchSurf, camNorm) > 0.05;
    });

    let visibleBounds:
      | { west: number; south: number; east: number; north: number }
      | undefined;
    if (altitudeKm < 6500) {
      try {
        const rect = viewer.camera.computeViewRectangle(viewer.scene.globe.ellipsoid);
        if (rect) {
          const widthDeg = Cesium.Math.toDegrees(rect.width);
          const heightDeg = Cesium.Math.toDegrees(rect.height);
          if (widthDeg < 340 && heightDeg < 165) {
            visibleBounds = {
              west: Cesium.Math.toDegrees(rect.west),
              south: Cesium.Math.toDegrees(rect.south),
              east: Cesium.Math.toDegrees(rect.east),
              north: Cesium.Math.toDegrees(rect.north),
            };
          }
        }
      } catch {
        // Fallback smoothly to radial center proximity if horizon rectangle is unbounded
      }
    }

    // Execute pure deterministic adaptive selection policy
    const result = selectAdaptiveLabels({
      records: frontFacingRecords,
      cameraAltitudeKm: altitudeKm,
      viewportDimensions,
      visibleBounds,
      centerCoords: { lat: centerLat, lon: centerLon },
      selectedLocation,
      previousLevel: currentLevelRef.current,
      previousSelectedIds: activeIdsRef.current,
    });

    currentLevelRef.current = result.level;
    const nextIds = new Set(result.labels.map((l) => l.id));
    activeIdsRef.current = nextIds;

    const labelMap = activeLabelsMapRef.current;

    // 1. Remove labels that are no longer eligible
    for (const [id, label] of Array.from(labelMap.entries())) {
      if (!nextIds.has(id)) {
        try {
          labelCollection.remove(label);
        } catch {
          // ignore primitive removal errors
        }
        labelMap.delete(id);
      }
    }

    // 2. Add or update eligible labels in place to prevent memory churn
    for (const rec of result.labels) {
      const isSelected = result.selectedLabel ? result.selectedLabel.id === rec.id : false;
      const isNearbyContext = result.contextMode !== "GLOBAL" && !isSelected;

      // Restrained day/night readable typographic hierarchy adhering to Midnight Orbit 2.0
      let font = "11px -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif";
      let fillColor = Cesium.Color.fromCssColorString("#E2E8F0");
      const outlineColor = Cesium.Color.fromCssColorString("rgba(5, 7, 17, 0.92)");
      let outlineWidth = 2;
      let displayText = rec.name;
      let pixelOffset = new Cesium.Cartesian2(0, -6);
      let eyeOffset = Cesium.Cartesian3.ZERO;
      let showBackground = false;
      const backgroundColor = Cesium.Color.fromCssColorString("rgba(5, 7, 17, 0.66)");
      const backgroundPadding = new Cesium.Cartesian2(6, 3);
      const disableDepthTestDistance = isSelected ? 250000.0 : 0.0;

      if (isSelected) {
        font = "bold 12px -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif";
        fillColor = Cesium.Color.fromCssColorString("#38BDF8"); // Electric cyan highlight
        outlineWidth = 2;
        pixelOffset = new Cesium.Cartesian2(0, -10);
        eyeOffset = new Cesium.Cartesian3(0.0, 0.0, -80.0);
        showBackground = true;
      } else if (isNearbyContext) {
        font = "11px -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif";
        fillColor = Cesium.Color.fromCssColorString("#CBD5E1");
        outlineWidth = 2;
        pixelOffset = new Cesium.Cartesian2(0, -5);
      } else if (rec.type === "country") {
        font = "bold 10.5px -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif";
        fillColor = Cesium.Color.fromCssColorString("#B8C4D8");
        displayText = rec.name.toUpperCase();
        pixelOffset = new Cesium.Cartesian2(0, -4);
      } else if (rec.type === "region") {
        font = "italic 11px -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif";
        fillColor = Cesium.Color.fromCssColorString("#A5B4C8");
        pixelOffset = new Cesium.Cartesian2(0, -5);
      } else if (rec.type === "city" && (rec.tier === 1 || rec.isCapital)) {
        font = "600 11.5px -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif";
        fillColor = Cesium.Color.fromCssColorString("#F8FAFC");
        pixelOffset = new Cesium.Cartesian2(0, -6);
      } else if (rec.type === "settlement") {
        font = "10.5px -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif";
        fillColor = Cesium.Color.fromCssColorString("#CBD5E1");
        pixelOffset = new Cesium.Cartesian2(0, -5);
      }

      const existingLabel = labelMap.get(rec.id);
      if (existingLabel) {
        // Reuse primitive and update in place
        existingLabel.show = true;
        existingLabel.text = displayText;
        existingLabel.font = font;
        existingLabel.fillColor = fillColor;
        existingLabel.outlineColor = outlineColor;
        existingLabel.outlineWidth = outlineWidth;
        existingLabel.pixelOffset = pixelOffset;
        existingLabel.eyeOffset = eyeOffset;
        existingLabel.showBackground = showBackground;
        existingLabel.backgroundColor = backgroundColor;
        existingLabel.backgroundPadding = backgroundPadding;
        existingLabel.disableDepthTestDistance = disableDepthTestDistance;
      } else {
        // Add new label primitive
        const newLabel = labelCollection.add({
          id: `city-${rec.id}`,
          position: Cesium.Cartesian3.fromDegrees(rec.lon, rec.lat, 120.0),
          text: displayText,
          font,
          fillColor,
          outlineColor,
          outlineWidth,
          style: Cesium.LabelStyle.FILL_AND_OUTLINE,
          showBackground,
          backgroundColor,
          backgroundPadding,
          verticalOrigin: Cesium.VerticalOrigin.BOTTOM,
          horizontalOrigin: Cesium.HorizontalOrigin.CENTER,
          pixelOffset,
          scaleByDistance: new Cesium.NearFarScalar(5e4, 1.0, 2.2e7, 0.72),
          disableDepthTestDistance,
          eyeOffset,
        });
        labelMap.set(rec.id, newLabel);
      }
    }
  }, [showCityLabels, selectedLocation]);

  syncAdaptiveLabelsRef.current = syncAdaptiveLabels;

  // Camera event listener updating adaptive labels, tile LOD and night-lights attenuation on zoom and pan
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;

    let lastUpdateTime = 0;
    const THROTTLE_MS = 150;

    const onCameraChange = () => {
      const now = performance.now();
      if (now - lastUpdateTime < THROTTLE_MS) return;
      lastUpdateTime = now;
      syncAdaptiveLabels();
      syncAltitudeVisualsRef.current?.();
    };

    const onCameraMoveEnd = () => {
      syncAdaptiveLabels();
      syncAltitudeVisualsRef.current?.();
    };

    viewer.camera.changed.addEventListener(onCameraChange);
    viewer.camera.moveEnd.addEventListener(onCameraMoveEnd);
    // Initial sync
    syncAdaptiveLabels();
    syncAltitudeVisualsRef.current?.();

    return () => {
      if (viewer && !viewer.isDestroyed()) {
        try {
          viewer.camera.changed.removeEventListener(onCameraChange);
          viewer.camera.moveEnd.removeEventListener(onCameraMoveEnd);
        } catch {
          // ignore removal errors during unmount
        }
      }
    };
  }, [syncAdaptiveLabels]);

  // Handle selected event changes: Smooth camera flight to incident
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed() || !selectedEvent) return;

    isFlightActiveRef.current = true;

    const started = navigationControllerRef.current.flyToEvent(
      selectedEvent.latitude,
      selectedEvent.longitude,
      selectedEvent.category === "space",
      () => {
        isFlightActiveRef.current = false;
        interactionPausedUntilMsRef.current = performance.now() + FLIGHT_RESUME_DELAY_MS;
      },
      () => {
        isFlightActiveRef.current = false;
        interactionPausedUntilMsRef.current = performance.now() + 900;
      }
    );
    if (!started) {
      isFlightActiveRef.current = false;
    }
  }, [selectedEvent]);

  // Handle selected location changes: Precision camera flight to geographic target
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed() || !selectedLocation) return;

    // Direct globe clicks already position the cursor at the surface coordinate;
    // avoid triggering an unnecessary camera jump under the user's mouse
    if (selectedLocation.source === "globe_pick") return;

    isFlightActiveRef.current = true;

    const started = navigationControllerRef.current.flyToLocation(
      {
        lat: selectedLocation.lat,
        lon: selectedLocation.lon,
        type: selectedLocation.type,
        heightKm: selectedLocation.viewAltitudeKm,
        name: selectedLocation.name,
      },
      {
        onComplete: () => {
          isFlightActiveRef.current = false;
          interactionPausedUntilMsRef.current = performance.now() + FLIGHT_RESUME_DELAY_MS;
        },
        onCancel: () => {
          isFlightActiveRef.current = false;
          interactionPausedUntilMsRef.current = performance.now() + 900;
        },
      }
    );
    if (!started) {
      isFlightActiveRef.current = false;
    }
  }, [selectedLocation]);

  // Fallback camera flight when raw targetLocation coordinates or explicit locate requests change without selectedLocation
  useEffect(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed() || !targetLocation || selectedLocation) return;

    isFlightActiveRef.current = true;

    const started = navigationControllerRef.current.flyToLocation(
      {
        lat: targetLocation.lat,
        lon: targetLocation.lon,
        type: targetLocation.type,
        heightKm: targetLocation.heightKm,
      },
      {
        forceReFly: Boolean(targetLocation.forceReFly),
        onComplete: () => {
          isFlightActiveRef.current = false;
          interactionPausedUntilMsRef.current = performance.now() + FLIGHT_RESUME_DELAY_MS;
        },
        onCancel: () => {
          isFlightActiveRef.current = false;
          interactionPausedUntilMsRef.current = performance.now() + 900;
        },
      }
    );
    if (!started) {
      isFlightActiveRef.current = false;
    }
  }, [targetLocation, selectedLocation]);

  // Camera Zoom In
  const handleZoomIn = useCallback(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;
    interactionPausedUntilMsRef.current = performance.now() + INTERACTION_RESUME_DELAY_MS;
    viewer.camera.zoomIn(viewer.camera.positionCartographic.height * 0.4);
  }, []);

  // Camera Zoom Out
  const handleZoomOut = useCallback(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;
    interactionPausedUntilMsRef.current = performance.now() + INTERACTION_RESUME_DELAY_MS;
    viewer.camera.zoomOut(viewer.camera.positionCartographic.height * 0.5);
  }, []);

  // Reset Camera Framing to Orbital Overview and restore GLOBAL visibility mode
  const handleResetCamera = useCallback(() => {
    onSelectEvent(null);
    onSelectStoryClusterRef.current?.(null);
    onSelectLocationRef.current?.(null);
    onResetView?.();
    isPointerInteractingRef.current = false;
    isFlightActiveRef.current = true;
    setIsRotating(true);
    rotationRef.current = true;
    const width =
      containerRef.current?.clientWidth ??
      (typeof window !== "undefined" ? window.innerWidth : undefined);
    const height =
      containerRef.current?.clientHeight ??
      (typeof window !== "undefined" ? window.innerHeight : undefined);
    orbitalAltitudeRef.current = resolveOrbitalAltitudeForViewport(width, height, {
      preferredAltitudeMeters: getDefaultOrbitalAltitudeMeters(width),
    });
    navigationControllerRef.current.resetToOrbitalOverview(
      () => {
        isFlightActiveRef.current = false;
        interactionPausedUntilMsRef.current = 0;
      },
      () => {
        isFlightActiveRef.current = false;
      },
      width,
      height
    );
  }, [onSelectEvent, onResetView]);

  // Toggle Day/Night Sun Lighting & synchronized night-side city lights
  const handleToggleLighting = useCallback(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;
    const nextState = !lightingEnabled;
    viewer.scene.globe.enableLighting = nextState;
    lightingEnabledRef.current = nextState;
    syncAltitudeVisualsRef.current?.();
    setLightingEnabled(nextState);
  }, [lightingEnabled]);

  // Toggle Atmosphere Rim Lighting
  const handleToggleAtmosphere = useCallback(() => {
    const viewer = viewerRef.current;
    if (!viewer || viewer.isDestroyed()) return;
    const nextState = !atmosphereEnabled;
    if (viewer.scene.skyAtmosphere) {
      viewer.scene.skyAtmosphere.show = nextState;
    }
    viewer.scene.globe.showGroundAtmosphere = nextState;
    setAtmosphereEnabled(nextState);
  }, [atmosphereEnabled]);

  // Toggle Rotation
  const handleToggleRotation = useCallback(() => {
    const nextState = !isRotating;
    isPointerInteractingRef.current = false;
    isFlightActiveRef.current = false;
    interactionPausedUntilMsRef.current = 0;
    setIsRotating(nextState);
    rotationRef.current = nextState;
  }, [isRotating]);

  return (
    <div className="relative h-full w-full overflow-hidden bg-midnight">
      {/* Cesium canvas viewport container */}
      <div ref={containerRef} className="h-full w-full select-none" />

      {/* Keyboard-Accessible Story Cluster Selector (hidden visually unless focused via keyboard) */}
      {effectiveShowStoryGlows && storyClusters.length > 0 && (
        <nav
          aria-label="Story Glow Clusters on Globe"
          data-testid="globe-story-keyboard-nav"
          data-highlighted-cluster-id={highlightedClusterId ?? ""}
          className="sr-only focus-within:not-sr-only focus-within:fixed focus-within:left-4 focus-within:top-[76px] focus-within:z-40 focus-within:max-w-xs focus-within:rounded-2xl focus-within:border focus-within:border-[#26344A] focus-within:bg-[#080D18] focus-within:p-2 focus-within:shadow-2xl"
        >
          <p className="px-2 py-1 text-[11px] font-semibold uppercase tracking-wider text-[#A5B2C8]">
            Story Clusters ({storyClusters.length})
          </p>
          <ul className="max-h-60 overflow-y-auto space-y-1">
            {storyClusters.slice(0, 12).map((cluster) => (
              <li key={cluster.id}>
                <button
                  type="button"
                  onClick={(e) => {
                    onSelectEvent(null);
                    onSelectStoryClusterRef.current?.(cluster);
                    e.currentTarget.blur();
                  }}
                  aria-label={`Select story cluster: ${cluster.locationName}, ${cluster.storyCount} stories — ${cluster.title}`}
                  data-testid={`keyboard-cluster-btn-${cluster.id}`}
                  className="w-full rounded-xl px-2.5 py-2 text-left text-xs text-[#F4F7FF] hover:bg-[#121B2C] focus:bg-[#121B2C] focus:text-[#38BDF8] focus:outline-none"
                >
                  <span className="block font-medium text-[#38BDF8] truncate">
                    {cluster.locationName} · {cluster.storyCount} stories
                  </span>
                  <span className="block truncate text-[#A5B2C8]">{cluster.title}</span>
                </button>
              </li>
            ))}
          </ul>
        </nav>
      )}

      {/* HUD Navigation Controls */}
      <GlobeControls
        onZoomIn={handleZoomIn}
        onZoomOut={handleZoomOut}
        onResetCamera={handleResetCamera}
        isRotating={isRotating}
        onToggleRotation={handleToggleRotation}
        lightingEnabled={lightingEnabled}
        onToggleLighting={handleToggleLighting}
        atmosphereEnabled={atmosphereEnabled}
        onToggleAtmosphere={handleToggleAtmosphere}
        layerState={layerState}
        onLayerToggle={onLayerToggle}
        isLayersOpen={isLayersOpen}
        onToggleLayers={onToggleLayers}
        onCloseLayers={onCloseLayers}
        mobileSheetActive={mobileSheetActive}
        hideMobileControls={hideMobileControls}
        globeMode={globeMode}
      />
    </div>
  );
}
export default CesiumGlobe;

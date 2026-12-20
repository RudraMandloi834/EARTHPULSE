import { describe, it, expect, vi, beforeEach } from "vitest";
import {
  GlobeNavigationController,
  validateCoordinates,
  resolveNavigationParameters,
  calculateFlightDuration,
  calculateAngularDistance,
  computeAutoRotateStepRadians,
  getDefaultOrbitalAltitudeMeters,
  resolveOrbitalAltitudeForViewport,
  GLOBE_OVERVIEW_FILL_RATIO,
  EARTH_MEAN_RADIUS_METERS,
  ORBITAL_AUTO_ROTATE_RAD_PER_SEC,
  DESKTOP_ORBITAL_ALTITUDE_M,
  MOBILE_ORBITAL_ALTITUDE_M,
  PRECISION_NAV_ALTITUDES_KM,
  PRECISION_NAV_PITCH_DEGREES,
} from "./globeNavigationController";
import fs from "node:fs";
import path from "node:path";
import * as Cesium from "cesium";

describe("Phase 12D — Precision Globe Navigation", () => {
  describe("Coordinate Validation", () => {
    it("accepts valid positive and negative coordinates", () => {
      const res1 = validateCoordinates(19.076, 72.8777); // Mumbai
      expect(res1.valid).toBe(true);
      expect(res1.normalizedLat).toBe(19.076);
      expect(res1.normalizedLon).toBe(72.8777);

      const res2 = validateCoordinates(-23.5505, -46.6333); // São Paulo
      expect(res2.valid).toBe(true);
      expect(res2.normalizedLat).toBe(-23.5505);
      expect(res2.normalizedLon).toBe(-46.6333);
    });

    it("accepts coordinates at exact geographic boundaries", () => {
      expect(validateCoordinates(90, 0).valid).toBe(true); // North Pole
      expect(validateCoordinates(-90, 0).valid).toBe(true); // South Pole
      expect(validateCoordinates(0, 180).valid).toBe(true); // Antimeridian East
      expect(validateCoordinates(0, -180).valid).toBe(true); // Antimeridian West
      expect(validateCoordinates(0, 0).valid).toBe(true); // Null Island
    });

    it("rejects invalid latitudes exceeding [-90, 90]", () => {
      expect(validateCoordinates(90.1, 0).valid).toBe(false);
      expect(validateCoordinates(-90.1, 0).valid).toBe(false);
      expect(validateCoordinates(180, 0).valid).toBe(false);
      expect(validateCoordinates(-120, 50).valid).toBe(false);
    });

    it("normalizes out-of-range longitudes into [-180, 180]", () => {
      const wrappedEast = validateCoordinates(10, 190);
      expect(wrappedEast.valid).toBe(true);
      expect(wrappedEast.normalizedLon).toBe(-170);

      const wrappedWest = validateCoordinates(10, -195);
      expect(wrappedWest.valid).toBe(true);
      expect(wrappedWest.normalizedLon).toBe(165);
    });

    it("strictly rejects missing, non-numeric, null, and undefined coordinates", () => {
      expect(validateCoordinates(null, 50).valid).toBe(false);
      expect(validateCoordinates(50, null).valid).toBe(false);
      expect(validateCoordinates(undefined, 50).valid).toBe(false);
      expect(validateCoordinates(50, undefined).valid).toBe(false);
      expect(validateCoordinates("45", "10").valid).toBe(false);
    });

    it("strictly rejects NaN and infinite values", () => {
      expect(validateCoordinates(NaN, 50).valid).toBe(false);
      expect(validateCoordinates(50, NaN).valid).toBe(false);
      expect(validateCoordinates(Infinity, 50).valid).toBe(false);
      expect(validateCoordinates(-Infinity, 50).valid).toBe(false);
      expect(validateCoordinates(50, Infinity).valid).toBe(false);
    });
  });

  describe("Geographic Scale & Altitude Resolution", () => {
    it("targets approximately 20 km above the reference surface for city-level navigation", () => {
      const cityNav = resolveNavigationParameters({ lat: 19.076, lon: 72.8777, type: "city" });
      expect(cityNav.altitudeMeters).toBe(20000); // 20 km = 20,000 meters
      expect(cityNav.pitchDegrees).toBe(-55);
    });

    it("selects appropriate altitudes across all geographic scales", () => {
      // Country: broad territorial overview (~3,000 km)
      const countryNav = resolveNavigationParameters({ lat: 20.5937, lon: 78.9629, type: "country" });
      expect(countryNav.altitudeMeters).toBe(3000000);
      expect(countryNav.pitchDegrees).toBe(-75);

      // Region: state / provincial scale (~1,000 km)
      const regionNav = resolveNavigationParameters({ lat: 19.7515, lon: 75.7139, type: "region" });
      expect(regionNav.altitudeMeters).toBe(1000000);
      expect(regionNav.pitchDegrees).toBe(-65);

      // Town: close-up municipality (~12 km)
      const townNav = resolveNavigationParameters({ lat: 27.595, lon: 93.8385, type: "town" });
      expect(townNav.altitudeMeters).toBe(12000);
      expect(townNav.pitchDegrees).toBe(-50);

      // Settlement: intimate close-up with safe terrain clearance (~8 km)
      const settlementNav = resolveNavigationParameters({ lat: 27.6042, lon: 93.8291, type: "settlement" });
      expect(settlementNav.altitudeMeters).toBe(8000);
      expect(settlementNav.pitchDegrees).toBe(-45);

      // Point: geographic coordinate (~25 km)
      const pointNav = resolveNavigationParameters({ lat: 0, lon: 0, type: "point" });
      expect(pointNav.altitudeMeters).toBe(25000);
      expect(pointNav.pitchDegrees).toBe(-55);
    });

    it("defaults safely to city-level 20 km when geographic type is unknown or omitted", () => {
      const defaultNav = resolveNavigationParameters({ lat: 40.7128, lon: -74.006 });
      expect(defaultNav.altitudeMeters).toBe(20000);
      expect(defaultNav.pitchDegrees).toBe(-55);
    });
  });

  describe("Flight Duration & Distance Pacing", () => {
    it("allocates responsive duration for short movements and cinematic duration for global distances", () => {
      // Short movement within same state (< 5 degrees): 1.2s
      const shortDuration = calculateFlightDuration(19.076, 72.8777, 18.5204, 73.8567); // Mumbai to Pune (~120km)
      expect(shortDuration).toBe(1.2);

      // Medium continental movement (5 - 30 degrees): 1.8s
      const mediumDuration = calculateFlightDuration(19.076, 72.8777, 28.6139, 77.209); // Mumbai to Delhi (~1,150km)
      expect(mediumDuration).toBe(1.8);

      // Intercontinental movement (30 - 90 degrees): 2.4s
      const longDuration = calculateFlightDuration(19.076, 72.8777, 51.5074, -0.1278); // Mumbai to London (~7,200km)
      expect(longDuration).toBe(2.4);

      // Global antipodal movement (> 90 degrees): 2.8s
      const globalDuration = calculateFlightDuration(19.076, 72.8777, -23.5505, -46.6333); // Mumbai to São Paulo
      expect(globalDuration).toBe(2.8);
    });
  });

  describe("GlobeNavigationController Flight Lifecycle & Cancellation", () => {
    let mockFlyTo: ReturnType<typeof vi.fn>;
    let mockCancelFlight: ReturnType<typeof vi.fn>;
    let mockViewer: any;
    let controller: GlobeNavigationController;

    beforeEach(() => {
      mockFlyTo = vi.fn();
      mockCancelFlight = vi.fn();

      mockViewer = {
        isDestroyed: vi.fn(() => false),
        camera: {
          flyTo: mockFlyTo,
          cancelFlight: mockCancelFlight,
          positionCartographic: {
            latitude: Cesium.Math.toRadians(15.0),
            longitude: Cesium.Math.toRadians(25.0),
            height: 18500000.0,
          },
        },
      };

      controller = new GlobeNavigationController(mockViewer);
    });

    it("initiates smooth camera flight with exact destination coordinates", () => {
      const success = controller.flyToLocation({
        lat: 19.0728,
        lon: 72.8826,
        type: "city",
        name: "Mumbai",
      });

      expect(success).toBe(true);
      expect(mockFlyTo).toHaveBeenCalledTimes(1);

      const flyCall = mockFlyTo.mock.calls[0][0];
      expect(flyCall.duration).toBeGreaterThan(0);
      expect(flyCall.easingFunction).toBeDefined();

      // Check destination cartesian coordinates
      const expectedCartesian = Cesium.Cartesian3.fromDegrees(72.8826, 19.0728, 20000);
      expect(flyCall.destination.x).toBeCloseTo(expectedCartesian.x, 1);
      expect(flyCall.destination.y).toBeCloseTo(expectedCartesian.y, 1);
      expect(flyCall.destination.z).toBeCloseTo(expectedCartesian.z, 1);
    });

    it("cancels previous in-flight camera movement when a new target is rapidly selected", () => {
      // First selection: Mumbai
      controller.flyToLocation({ lat: 19.0728, lon: 72.8826, type: "city", name: "Mumbai" });
      expect(mockCancelFlight).toHaveBeenCalledTimes(1);

      // Second rapid selection: New York (while first flight is active)
      controller.flyToLocation({ lat: 40.7128, lon: -74.006, type: "city", name: "New York" });
      expect(mockCancelFlight).toHaveBeenCalledTimes(2);
      expect(mockFlyTo).toHaveBeenCalledTimes(2);

      // Third rapid selection: Tokyo
      controller.flyToLocation({ lat: 35.6762, lon: 139.6503, type: "city", name: "Tokyo" });
      expect(mockCancelFlight).toHaveBeenCalledTimes(3);
      expect(mockFlyTo).toHaveBeenCalledTimes(3);

      // The final flight call must target Tokyo
      const lastCall = mockFlyTo.mock.calls[2][0];
      const expectedTokyo = Cesium.Cartesian3.fromDegrees(139.6503, 35.6762, 20000);
      expect(lastCall.destination.x).toBeCloseTo(expectedTokyo.x, 1);
      expect(lastCall.destination.y).toBeCloseTo(expectedTokyo.y, 1);
      expect(lastCall.destination.z).toBeCloseTo(expectedTokyo.z, 1);
    });

    it("prevents stale asynchronous completion callbacks from overwriting newer flight state", () => {
      const staleCallback = vi.fn();
      const freshCallback = vi.fn();

      // Start flight 1
      controller.flyToLocation(
        { lat: 19.0728, lon: 72.8826, type: "city" },
        { onComplete: staleCallback }
      );
      const flight1Config = mockFlyTo.mock.calls[0][0];

      // Rapidly start flight 2
      controller.flyToLocation(
        { lat: 40.7128, lon: -74.006, type: "city" },
        { onComplete: freshCallback }
      );
      const flight2Config = mockFlyTo.mock.calls[1][0];

      // Simulate flight 1 finishing late
      flight1Config.complete();
      expect(staleCallback).not.toHaveBeenCalled(); // Ignored because flight 1 was superseded!

      // Simulate flight 2 completing
      flight2Config.complete();
      expect(freshCallback).toHaveBeenCalledTimes(1);
    });

    it("rejects invalid navigation inputs without navigating to (0,0) or fallback", () => {
      const invalidLat = controller.flyToLocation({ lat: 95.0, lon: 10.0 });
      expect(invalidLat).toBe(false);

      const nanLon = controller.flyToLocation({ lat: 20.0, lon: NaN });
      expect(nanLon).toBe(false);

      const infLat = controller.flyToLocation({ lat: Infinity, lon: 50.0 });
      expect(infLat).toBe(false);

      // Ensure camera.flyTo was never invoked for any invalid input
      expect(mockFlyTo).not.toHaveBeenCalled();
    });

    it("safely handles missing or destroyed viewer without crashing", () => {
      const nullViewerController = new GlobeNavigationController(null);
      expect(nullViewerController.flyToLocation({ lat: 20.0, lon: 30.0 })).toBe(false);

      mockViewer.isDestroyed.mockReturnValue(true);
      expect(controller.flyToLocation({ lat: 20.0, lon: 30.0 })).toBe(false);
      expect(controller.resetToOrbitalOverview()).toBeUndefined();
    });

    it("supports re-flying to the same location when forced", () => {
      controller.flyToLocation(
        { lat: 19.0728, lon: 72.8826, type: "city" },
        { forceReFly: true }
      );
      expect(mockFlyTo).toHaveBeenCalledTimes(1);

      controller.flyToLocation(
        { lat: 19.0728, lon: 72.8826, type: "city" },
        { forceReFly: true }
      );
      expect(mockFlyTo).toHaveBeenCalledTimes(2);
    });

    it("resets smoothly to orbital overview", () => {
      controller.resetToOrbitalOverview();
      expect(mockCancelFlight).toHaveBeenCalledTimes(1);
      expect(mockFlyTo).toHaveBeenCalledTimes(1);

      const resetCall = mockFlyTo.mock.calls[0][0];
      expect(resetCall.duration).toBe(2.0);
    });

    it("honors explicit country and region StoryCluster locate altitudes without collapsing to city 20 km", () => {
      const countryRes = resolveNavigationParameters({
        lat: 20.59,
        lon: 78.96,
        type: "country",
        heightKm: 2800,
      });
      expect(countryRes.altitudeMeters).toBe(2800000);

      const regionRes = resolveNavigationParameters({
        lat: 35.0,
        lon: 138.0,
        type: "region",
        heightKm: 1000,
      });
      expect(regionRes.altitudeMeters).toBe(1000000);
    });

    it("uses zero-duration immediate transitions when prefers-reduced-motion is enabled", () => {
      const origWindow = globalThis.window;
      Object.defineProperty(globalThis, "window", {
        configurable: true,
        value: {
          matchMedia: vi.fn().mockImplementation((q: string) => ({
            matches: q === "(prefers-reduced-motion: reduce)",
          })),
        },
      });
      try {
        controller.flyToLocation({ lat: 35.6762, lon: 139.6503, type: "city" });
        expect(mockFlyTo.mock.calls[0][0].duration).toBe(0);

        controller.resetToOrbitalOverview();
        expect(mockFlyTo.mock.calls[1][0].duration).toBe(0);
      } finally {
        if (origWindow === undefined) {
          // @ts-expect-error restoring test global
          delete globalThis.window;
        } else {
          Object.defineProperty(globalThis, "window", { configurable: true, value: origWindow });
        }
      }
    });
  });

  describe("Continuous Auto-Rotation & Lifecycle Guards", () => {
    it("computes smooth, clamped, altitude-scaled rotation steps without jitter or post-pause jumps", () => {
      expect(computeAutoRotateStepRadians(0, 18500000)).toBe(0);
      expect(computeAutoRotateStepRadians(-10, 18500000)).toBe(0);
      expect(computeAutoRotateStepRadians(Number.NaN, 18500000)).toBe(0);

      // 60fps orbital step (~16.67ms at 18,500 km) matches gentle ~1 deg/sec pace
      const frameStep = computeAutoRotateStepRadians(16.6667, 18500000);
      expect(frameStep).toBeCloseTo(ORBITAL_AUTO_ROTATE_RAD_PER_SEC * (16.6667 / 1000), 6);

      // Giant delta after tab switch / pause clamps strictly at <= 50ms
      const clampedStep = computeAutoRotateStepRadians(5000, 18500000);
      expect(clampedStep).toBeCloseTo(ORBITAL_AUTO_ROTATE_RAD_PER_SEC * 0.05, 6);

      // City close-up slows down angular sweep proportionally so surface view pans smoothly
      const cityStep = computeAutoRotateStepRadians(16.6667, 45000);
      expect(cityStep).toBeGreaterThan(0);
      expect(cityStep).toBeLessThan(frameStep * 0.1);
    });

    it("keeps CesiumGlobe auto-rotating by default with transient interaction pause & single cleaned postRender loop", () => {
      const globeSrc = fs.readFileSync(
        path.resolve(process.cwd(), "src/components/globe/CesiumGlobe.tsx"),
        "utf8"
      );
      expect(globeSrc).toContain("useState<boolean>(true)");
      expect(globeSrc).toContain("computeAutoRotateStepRadians");
      expect(globeSrc).toContain("viewer.scene.postRender.addEventListener(onPostRender)");
      expect(globeSrc).toContain("viewer.scene.postRender.removeEventListener(onPostRender)");
      expect(globeSrc).toContain('window.addEventListener("pointerup", endPointerInteraction)');
      expect(globeSrc).toContain('window.removeEventListener("pointerup", endPointerInteraction)');
      expect(globeSrc).toContain("isPointerInteractingRef");
      expect(globeSrc).toContain("isFlightActiveRef");
      expect(globeSrc).toContain("interactionPausedUntilMsRef");
      // Never permanently kills rotation via setIsRotating(false) on drag, wheel, or story selection
      expect(globeSrc).not.toContain("haltRotation");
      expect(globeSrc).toContain("getDefaultOrbitalAltitudeMeters");
    });

    it("selects zoomed-in responsive orbital altitude on mobile vs desktop without distorting aspect", () => {
      expect(getDefaultOrbitalAltitudeMeters(390)).toBe(MOBILE_ORBITAL_ALTITUDE_M);
      expect(getDefaultOrbitalAltitudeMeters(767)).toBe(MOBILE_ORBITAL_ALTITUDE_M);
      expect(getDefaultOrbitalAltitudeMeters(768)).toBe(DESKTOP_ORBITAL_ALTITUDE_M);
      expect(getDefaultOrbitalAltitudeMeters(1440)).toBe(DESKTOP_ORBITAL_ALTITUDE_M);
      expect(MOBILE_ORBITAL_ALTITUDE_M).toBeLessThan(DESKTOP_ORBITAL_ALTITUDE_M);
      // Verify 1.25x - 1.4x apparent angular zoom improvement on mobile vs legacy 18,500 km view
      const earthRadiusKm = 6371;
      const legacySin = earthRadiusKm / (earthRadiusKm + 18500);
      const mobileSin = earthRadiusKm / (earthRadiusKm + MOBILE_ORBITAL_ALTITUDE_M / 1000);
      const ratio = mobileSin / legacySin;
      expect(ratio).toBeGreaterThanOrEqual(1.25);
      expect(ratio).toBeLessThanOrEqual(1.4);
    });

    it("fits the full Earth disc inside portrait mobile, landscape and desktop canvases so limb story markers are never clipped", () => {
      const dimensions = [
        [360, 782],
        [390, 782],
        [440, 782],
        [844, 390],
        [1440, 834],
      ] as const;

      for (const [width, height] of dimensions) {
        const altitude = resolveOrbitalAltitudeForViewport(width, height);
        const aspect = width / height;
        const tanHalfFov = Math.tan((60 * Math.PI) / 360);
        const tanVerticalHalfFov = aspect <= 1 ? tanHalfFov : tanHalfFov / aspect;
        const tanHorizontalHalfFov = aspect <= 1 ? tanHalfFov * aspect : tanHalfFov;
        const limitingTan = Math.min(tanVerticalHalfFov, tanHorizontalHalfFov);

        const projectedRadiusTan =
          EARTH_MEAN_RADIUS_METERS /
          Math.sqrt(
            Math.pow(EARTH_MEAN_RADIUS_METERS + altitude, 2) -
              Math.pow(EARTH_MEAN_RADIUS_METERS, 2)
          );
        expect(projectedRadiusTan / limitingTan).toBeLessThanOrEqual(
          GLOBE_OVERVIEW_FILL_RATIO + 0.001
        );
        // Never zooms in closer than the breakpoint's preferred altitude.
        expect(altitude).toBeGreaterThanOrEqual(getDefaultOrbitalAltitudeMeters(width) - 1);
      }

      // Portrait phone must zoom out versus the legacy width-only 12,200 km framing,
      // otherwise the narrow horizontal FOV clips East/West story markers.
      expect(resolveOrbitalAltitudeForViewport(390, 782)).toBeGreaterThan(MOBILE_ORBITAL_ALTITUDE_M);
      expect(resolveOrbitalAltitudeForViewport(360, 782)).toBeGreaterThan(
        resolveOrbitalAltitudeForViewport(440, 782)
      );
      // Landscape orientation re-frames instead of leaving the globe vertically clipped.
      expect(resolveOrbitalAltitudeForViewport(844, 390)).toBeGreaterThan(
        resolveOrbitalAltitudeForViewport(1440, 834)
      );
    });

    it("falls back safely when viewport dimensions are missing or invalid", () => {
      expect(resolveOrbitalAltitudeForViewport(undefined, undefined)).toBe(
        DESKTOP_ORBITAL_ALTITUDE_M
      );
      expect(resolveOrbitalAltitudeForViewport(0, 800)).toBe(
        DESKTOP_ORBITAL_ALTITUDE_M
      );
      expect(resolveOrbitalAltitudeForViewport(390, Number.NaN)).toBe(
        MOBILE_ORBITAL_ALTITUDE_M
      );
      expect(
        resolveOrbitalAltitudeForViewport(390, 782, {
          preferredAltitudeMeters: 25_000_000,
        })
      ).toBe(25_000_000);
    });

    it("wires aspect-aware initial framing and orientation reframe into CesiumGlobe without recreating the Viewer", () => {
      const globeSrc = fs.readFileSync(
        path.resolve(process.cwd(), "src/components/globe/CesiumGlobe.tsx"),
        "utf8"
      );
      expect(globeSrc).toContain("resolveOrbitalAltitudeForViewport");
      expect(globeSrc).toContain("autoReframeOrbitalRef");
      expect(globeSrc).toContain("viewer.resize()");
      expect(globeSrc).toContain("lastWidth");
      expect(globeSrc).toContain("lastHeight");
      expect(globeSrc).toContain("syncAdaptiveLabelsRef");
    });
  });
});

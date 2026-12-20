import * as Cesium from "cesium";
import { LocationType, SelectedLocation, isValidCoordinate } from "../search/locationTypes";

/**
 * Precision camera altitudes (in kilometers) by geographic scale for Phase 12D.
 * - Country: 3,000 km broad territorial context.
 * - Region: 1,000 km state/province administrative context.
 * - City: 20 km close-up metropolitan view (as mandated by Phase 12D specification).
 * - Town: 12 km close-up district / municipality view.
 * - Settlement: 8 km local settlement view with guaranteed terrain clearance.
 * - Point: 25 km custom geographic coordinate view.
 */
export const PRECISION_NAV_ALTITUDES_KM: Record<LocationType, number> = {
  country: 3000,
  region: 1000,
  city: 20,
  town: 12,
  settlement: 8,
  point: 25,
};

/**
 * Camera pitch angles (in degrees) by geographic scale to provide
 * a natural, cinematic 3D horizon perspective.
 */
export const PRECISION_NAV_PITCH_DEGREES: Record<LocationType, number> = {
  country: -75,
  region: -65,
  city: -55,
  town: -50,
  settlement: -45,
  point: -55,
};

export const ORBITAL_AUTO_ROTATE_RAD_PER_SEC = 0.018;
export const AUTO_ROTATE_MAX_DT_MS = 50;
export const DESKTOP_ORBITAL_ALTITUDE_M = 15200000.0;
export const MOBILE_ORBITAL_ALTITUDE_M = 12200000.0;
export const MOBILE_VIEWPORT_BREAKPOINT_PX = 768;

/**
 * Returns responsive initial orbital altitude in meters:
 * - Mobile (< 768px): 12,200 km (~1.34x apparent diameter vs legacy 18,500 km view)
 * - Desktop (>= 768px): 15,200 km (cinematic framing keeping HUD chrome clear)
 */
export function getDefaultOrbitalAltitudeMeters(viewportWidth?: number): number {
  if (typeof viewportWidth === "number" && Number.isFinite(viewportWidth) && viewportWidth > 0) {
    return viewportWidth < MOBILE_VIEWPORT_BREAKPOINT_PX
      ? MOBILE_ORBITAL_ALTITUDE_M
      : DESKTOP_ORBITAL_ALTITUDE_M;
  }
  return DESKTOP_ORBITAL_ALTITUDE_M;
}

export const GLOBE_CAMERA_FOV_DEGREES = 60;
export const GLOBE_OVERVIEW_FILL_RATIO = 0.9;
export const EARTH_MEAN_RADIUS_METERS = 6_371_000;

/**
 * Resolves an orbital camera altitude that keeps the full Earth disc (and therefore
 * limb story markers) visible inside the current canvas aspect ratio.
 *
 * Cesium's 60° frustum FOV applies to the larger canvas dimension. On portrait phones
 * the horizontal FOV is much narrower than the vertical FOV, so a width-only altitude
 * pushes East/West story markers off-screen. This derives the exact altitude needed for
 * the projected globe radius to occupy `fillRatio` of the limiting half-FOV, never
 * zooming in closer than the preferred breakpoint altitude.
 */
export function resolveOrbitalAltitudeForViewport(
  viewportWidth?: number | null,
  viewportHeight?: number | null,
  options?: {
    fillRatio?: number;
    fovDegrees?: number;
    preferredAltitudeMeters?: number;
  }
): number {
  const preferred =
    options?.preferredAltitudeMeters ??
    getDefaultOrbitalAltitudeMeters(viewportWidth ?? undefined);
  if (
    typeof viewportWidth !== "number" ||
    typeof viewportHeight !== "number" ||
    !Number.isFinite(viewportWidth) ||
    !Number.isFinite(viewportHeight) ||
    viewportWidth <= 0 ||
    viewportHeight <= 0
  ) {
    return preferred;
  }

  const aspect = viewportWidth / viewportHeight;
  const fovDegrees =
    typeof options?.fovDegrees === "number" && Number.isFinite(options.fovDegrees) && options.fovDegrees > 0
      ? options.fovDegrees
      : GLOBE_CAMERA_FOV_DEGREES;
  const halfFovRad = (fovDegrees * Math.PI) / 360;
  const tanHalfFov = Math.tan(halfFovRad);
  const tanVerticalHalfFov = aspect <= 1 ? tanHalfFov : tanHalfFov / aspect;
  const tanHorizontalHalfFov = aspect <= 1 ? tanHalfFov * aspect : tanHalfFov;
  const limitingTan = Math.min(tanVerticalHalfFov, tanHorizontalHalfFov);
  const rawFill = options?.fillRatio ?? GLOBE_OVERVIEW_FILL_RATIO;
  const fillRatio = Math.min(
    0.98,
    Math.max(0.5, Number.isFinite(rawFill) ? rawFill : GLOBE_OVERVIEW_FILL_RATIO)
  );
  const projectedRadiusTan = limitingTan * fillRatio;
  if (!(projectedRadiusTan > 0)) return preferred;

  // Perspective projection of a sphere: screen radius = f * R / sqrt(d^2 - R^2).
  // Solving for the camera-centric distance d that yields the desired fill ratio.
  const distance =
    EARTH_MEAN_RADIUS_METERS *
    Math.sqrt(1 + 1 / (projectedRadiusTan * projectedRadiusTan));
  const altitude = distance - EARTH_MEAN_RADIUS_METERS;
  return Number.isFinite(altitude)
    ? Math.max(preferred, Math.round(altitude))
    : preferred;
}

/**
 * Computes a smooth, altitude-scaled, delta-time auto-rotation step in radians.
 * Clamps frame delta so tab visibility switches or frame pauses never cause jumps.
 */
export function computeAutoRotateStepRadians(
  dtMs: number,
  altitudeMeters: number
): number {
  if (!Number.isFinite(dtMs) || dtMs <= 0 || !Number.isFinite(altitudeMeters)) {
    return 0;
  }
  const clampedDtSec = Math.min(AUTO_ROTATE_MAX_DT_MS, Math.max(0, dtMs)) / 1000;
  const altitudeKm = Math.max(5, altitudeMeters / 1000);
  const altitudeScale = Math.min(1, Math.max(0.015, altitudeKm / 12000));
  return ORBITAL_AUTO_ROTATE_RAD_PER_SEC * altitudeScale * clampedDtSec;
}

export interface NavigationTarget {
  lat: number;
  lon: number;
  type?: LocationType;
  heightKm?: number;
  name?: string;
}

export interface NavigationOptions {
  durationSeconds?: number;
  pitchDegrees?: number;
  onComplete?: () => void;
  onCancel?: () => void;
  forceReFly?: boolean;
}

export interface CoordinateValidationResult {
  valid: boolean;
  normalizedLat?: number;
  normalizedLon?: number;
  error?: string;
}

/**
 * Validates and normalizes latitude and longitude coordinates.
 * Strictly rejects NaN, Infinity, null, undefined, and out-of-bounds coordinates.
 */
export function validateCoordinates(lat: unknown, lon: unknown): CoordinateValidationResult {
  if (typeof lat !== "number" || typeof lon !== "number") {
    return { valid: false, error: "Coordinates must be numeric values" };
  }

  if (isNaN(lat) || isNaN(lon)) {
    return { valid: false, error: "Coordinates cannot be NaN" };
  }

  if (!isFinite(lat) || !isFinite(lon)) {
    return { valid: false, error: "Coordinates cannot be infinite" };
  }

  if (lat < -90 || lat > 90) {
    return { valid: false, error: `Latitude ${lat} out of bounds [-90, 90]` };
  }

  // Normalize longitude into [-180, 180] range
  let normLon = lon;
  while (normLon > 180) normLon -= 360;
  while (normLon < -180) normLon += 360;

  return {
    valid: true,
    normalizedLat: lat,
    normalizedLon: normLon,
  };
}

export function isPrefersReducedMotionEnabled(): boolean {
  return (
    typeof window !== "undefined" &&
    typeof window.matchMedia === "function" &&
    window.matchMedia("(prefers-reduced-motion: reduce)").matches
  );
}

/**
 * Resolves precision camera altitude and pitch based on geographic scale and target parameters.
 * - Country: 3,000 km
 * - Region: 1,000 km
 * - City: 20 km (as mandated by Phase 12D specification)
 * - Town: 12 km
 * - Settlement: 8 km
 * - Point: 25 km
 */
export function resolveNavigationParameters(target: NavigationTarget): {
  altitudeMeters: number;
  pitchDegrees: number;
} {
  const type: LocationType = target.type || "city";

  // Honor explicit low-altitude closeups (< 50 km) or explicit non-city scale heights when provided
  let altitudeKm: number;
  if (
    typeof target.heightKm === "number" &&
    !isNaN(target.heightKm) &&
    isFinite(target.heightKm) &&
    target.heightKm > 0 &&
    (target.heightKm < 50 || (target.type !== undefined && target.type !== "city"))
  ) {
    altitudeKm = Math.max(5.0, target.heightKm);
  } else {
    altitudeKm = PRECISION_NAV_ALTITUDES_KM[type] ?? PRECISION_NAV_ALTITUDES_KM.city;
  }

  const pitchDegrees = PRECISION_NAV_PITCH_DEGREES[type] ?? PRECISION_NAV_PITCH_DEGREES.city;

  return {
    altitudeMeters: altitudeKm * 1000.0,
    pitchDegrees,
  };
}

/**
 * Calculates great-circle angular distance (in radians) between two geographic points.
 */
export function calculateAngularDistance(
  lat1Deg: number,
  lon1Deg: number,
  lat2Deg: number,
  lon2Deg: number
): number {
  const lat1 = Cesium.Math.toRadians(lat1Deg);
  const lon1 = Cesium.Math.toRadians(lon1Deg);
  const lat2 = Cesium.Math.toRadians(lat2Deg);
  const lon2 = Cesium.Math.toRadians(lon2Deg);

  const dLon = lon2 - lon1;
  const sinLat1 = Math.sin(lat1);
  const cosLat1 = Math.cos(lat1);
  const sinLat2 = Math.sin(lat2);
  const cosLat2 = Math.cos(lat2);

  const cosDistance = sinLat1 * sinLat2 + cosLat1 * cosLat2 * Math.cos(dLon);
  return Math.acos(Math.max(-1.0, Math.min(1.0, cosDistance)));
}

/**
 * Resolves distance-dependent flight duration for natural, cinematic pacing.
 * - Short local movement (< 500 km): 1.2s - 1.4s
 * - Continental flight (500 - 3,000 km): 1.8s - 2.0s
 * - Intercontinental flight (3,000 - 10,000 km): 2.4s
 * - Antipodal global flight (> 10,000 km): 2.8s
 */
export function calculateFlightDuration(
  currentLatDeg: number,
  currentLonDeg: number,
  targetLatDeg: number,
  targetLonDeg: number
): number {
  const angularDist = calculateAngularDistance(currentLatDeg, currentLonDeg, targetLatDeg, targetLonDeg);
  const degrees = Cesium.Math.toDegrees(angularDist);

  if (degrees < 5) return 1.2;
  if (degrees < 30) return 1.8;
  if (degrees < 90) return 2.4;
  return 2.8;
}

/**
 * Centralized Navigation Controller managing Cesium camera flights,
 * rapid-selection cancellation, and precision scale targeting.
 */
export class GlobeNavigationController {
  private viewer: Cesium.Viewer | null = null;
  private flightSequence = 0;
  private lastDestination: { lat: number; lon: number; altitude: number } | null = null;

  constructor(viewer?: Cesium.Viewer | null) {
    this.viewer = viewer || null;
  }

  public setViewer(viewer: Cesium.Viewer | null): void {
    this.viewer = viewer;
  }

  public getViewer(): Cesium.Viewer | null {
    return this.viewer;
  }

  /**
   * Cancels any active camera flight and invalidates in-flight sequence tokens.
   */
  public cancelActiveFlight(): void {
    this.flightSequence++;
    if (this.viewer && !this.viewer.isDestroyed()) {
      try {
        this.viewer.camera.cancelFlight();
      } catch {
        // Safe catch if cancelFlight is unavailable or viewer is in teardown
      }
    }
  }

  /**
   * Navigates smoothly to a target location with precision altitude,
   * cancelling any ongoing camera animation immediately.
   *
   * Returns true if flight was successfully initiated, false if rejected or skipped.
   */
  public flyToLocation(target: NavigationTarget, options: NavigationOptions = {}): boolean {
    if (!this.viewer || this.viewer.isDestroyed()) {
      return false;
    }

    // 1. Strict coordinate validation
    const validation = validateCoordinates(target.lat, target.lon);
    if (!validation.valid || validation.normalizedLat === undefined || validation.normalizedLon === undefined) {
      console.warn(`[GlobeNavigation] Navigation rejected: ${validation.error}`);
      return false;
    }

    const targetLat = validation.normalizedLat;
    const targetLon = validation.normalizedLon;

    // 2. Resolve altitude and orientation parameters
    const { altitudeMeters, pitchDegrees } = resolveNavigationParameters(target);

    // 3. Check if camera is already at this exact target
    const camera = this.viewer.camera;
    const currentCarto = camera.positionCartographic;
    const currentLat = Cesium.Math.toDegrees(currentCarto.latitude);
    const currentLon = Cesium.Math.toDegrees(currentCarto.longitude);
    const currentHeight = currentCarto.height;

    const latDelta = Math.abs(currentLat - targetLat);
    let lonDelta = Math.abs(currentLon - targetLon);
    if (lonDelta > 180) lonDelta = 360 - lonDelta;
    const heightRatio = Math.abs(currentHeight - altitudeMeters) / Math.max(1.0, altitudeMeters);

    // If within 0.001 degrees (~100m) and 5% altitude, and not forced, we are already positioned
    if (!options.forceReFly && latDelta < 0.001 && lonDelta < 0.001 && heightRatio < 0.05) {
      options.onComplete?.();
      return true;
    }

    // 4. Cancel active flight and record new sequence token
    this.cancelActiveFlight();
    const activeFlightId = this.flightSequence;

    // 5. Calculate distance-adaptive duration unless reduced-motion is preferred
    const duration =
      options.durationSeconds ??
      (isPrefersReducedMotionEnabled()
        ? 0
        : calculateFlightDuration(currentLat, currentLon, targetLat, targetLon));

    this.lastDestination = {
      lat: targetLat,
      lon: targetLon,
      altitude: altitudeMeters,
    };

    // 6. Execute smooth camera flight using native Cesium API
    try {
      camera.flyTo({
        destination: Cesium.Cartesian3.fromDegrees(targetLon, targetLat, altitudeMeters),
        duration,
        orientation: {
          heading: Cesium.Math.toRadians(0),
          pitch: Cesium.Math.toRadians(pitchDegrees),
          roll: 0.0,
        },
        easingFunction: Cesium.EasingFunction.QUADRATIC_IN_OUT,
        complete: () => {
          // Discard callback if a newer flight was dispatched in the interim
          if (activeFlightId !== this.flightSequence) return;
          options.onComplete?.();
        },
        cancel: () => {
          // Discard callback if superseded by a newer flight
          if (activeFlightId !== this.flightSequence) return;
          options.onCancel?.();
        },
      });
      return true;
    } catch (err) {
      console.error("[GlobeNavigation] Flight execution failed:", err);
      return false;
    }
  }

  /**
   * Resets the camera to default orbital planetary overview.
   */
  public resetToOrbitalOverview(
    onComplete?: () => void,
    onCancel?: () => void,
    viewportWidth?: number,
    viewportHeight?: number
  ): void {
    if (!this.viewer || this.viewer.isDestroyed()) return;

    const resolvedWidth =
      viewportWidth ??
      this.viewer.canvas?.clientWidth ??
      (typeof window !== "undefined" ? window.innerWidth : undefined);
    const resolvedHeight =
      viewportHeight ??
      this.viewer.canvas?.clientHeight ??
      (typeof window !== "undefined" ? window.innerHeight : undefined);
    const orbitalAltitude = resolveOrbitalAltitudeForViewport(resolvedWidth, resolvedHeight, {
      preferredAltitudeMeters: getDefaultOrbitalAltitudeMeters(resolvedWidth),
    });

    this.cancelActiveFlight();
    const activeFlightId = this.flightSequence;

    this.viewer.camera.flyTo({
      destination: Cesium.Cartesian3.fromDegrees(15.0, 25.0, orbitalAltitude),
      duration: isPrefersReducedMotionEnabled() ? 0 : 2.0,
      orientation: {
        heading: 0.0,
        pitch: Cesium.Math.toRadians(-89.5),
        roll: 0.0,
      },
      easingFunction: Cesium.EasingFunction.QUADRATIC_IN_OUT,
      complete: () => {
        if (activeFlightId !== this.flightSequence) return;
        onComplete?.();
      },
      cancel: () => {
        if (activeFlightId !== this.flightSequence) return;
        onCancel?.();
      },
    });
  }

  /**
   * Focuses on a planetary hazard event pin at an appropriate observation altitude.
   */
  public flyToEvent(
    lat: number,
    lon: number,
    isSpaceWeather: boolean,
    onComplete?: () => void,
    onCancel?: () => void
  ): boolean {
    if (!this.viewer || this.viewer.isDestroyed()) return false;

    const validation = validateCoordinates(lat, lon);
    if (!validation.valid || validation.normalizedLat === undefined || validation.normalizedLon === undefined) {
      return false;
    }

    const altitudeMeters = isSpaceWeather ? 1800000.0 : 950000.0;
    this.cancelActiveFlight();
    const activeFlightId = this.flightSequence;

    try {
      this.viewer.camera.flyTo({
        destination: Cesium.Cartesian3.fromDegrees(
          validation.normalizedLon,
          validation.normalizedLat,
          altitudeMeters
        ),
        duration: 2.2,
        orientation: {
          heading: 0.0,
          pitch: Cesium.Math.toRadians(-55),
          roll: 0.0,
        },
        easingFunction: Cesium.EasingFunction.QUADRATIC_IN_OUT,
        complete: () => {
          if (activeFlightId !== this.flightSequence) return;
          onComplete?.();
        },
        cancel: () => {
          if (activeFlightId !== this.flightSequence) return;
          onCancel?.();
        },
      });
      return true;
    } catch {
      return false;
    }
  }

  public destroy(): void {
    this.cancelActiveFlight();
    this.viewer = null;
    this.lastDestination = null;
  }
}

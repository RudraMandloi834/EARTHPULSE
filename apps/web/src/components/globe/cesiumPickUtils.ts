import * as Cesium from "cesium";

export interface ScreenPositionLike {
  x: number;
  y: number;
}

export interface PickCanvasLike {
  clientWidth: number;
  clientHeight: number;
}

export interface PickViewerLike {
  isDestroyed: () => boolean;
  scene?: {
    isDestroyed?: () => boolean;
    canvas?: PickCanvasLike | null;
    drawingBufferWidth?: number;
    drawingBufferHeight?: number;
    globe?: {
      ellipsoid?: Cesium.Ellipsoid;
    };
    camera?: {
      position?: { x: number; y: number; z: number } | null;
      pickEllipsoid?: (
        windowPosition: Cesium.Cartesian2,
        ellipsoid?: Cesium.Ellipsoid
      ) => Cesium.Cartesian3 | undefined;
    };
    pick?: (windowPosition: Cesium.Cartesian2) => unknown;
  } | null;
  camera?: {
    pickEllipsoid?: (
      windowPosition: Cesium.Cartesian2,
      ellipsoid?: Cesium.Ellipsoid
    ) => Cesium.Cartesian3 | undefined;
  } | null;
}

let lastPickWarningMs: number | null = null;
const PICK_WARNING_THROTTLE_MS = 5000;

export function resetPickDiagnosticsThrottle(): void {
  lastPickWarningMs = null;
}

/**
 * Validates that screen coordinates are finite numbers strictly inside non-zero canvas bounds.
 */
export function isValidScreenPosition(
  position: ScreenPositionLike | null | undefined,
  canvas: PickCanvasLike | null | undefined
): position is ScreenPositionLike {
  if (!position || !canvas) return false;
  const { x, y } = position;
  if (typeof x !== "number" || typeof y !== "number") return false;
  if (!Number.isFinite(x) || !Number.isFinite(y)) return false;

  const width = canvas.clientWidth;
  const height = canvas.clientHeight;
  if (!Number.isFinite(width) || !Number.isFinite(height) || width <= 0 || height <= 0) {
    return false;
  }

  return x >= 0 && x < width && y >= 0 && y < height;
}

/**
 * Verifies viewer, scene, WebGL drawing buffer, and camera state are alive and non-zero
 * before invoking any Cesium frustum/ray picking call.
 */
export function canScenePickSafely(viewer: PickViewerLike | null | undefined): boolean {
  if (!viewer || viewer.isDestroyed()) return false;
  const scene = viewer.scene;
  if (!scene || scene.isDestroyed?.()) return false;

  const canvas = scene.canvas;
  if (!canvas || canvas.clientWidth <= 0 || canvas.clientHeight <= 0) return false;

  const dbWidth = scene.drawingBufferWidth ?? canvas.clientWidth;
  const dbHeight = scene.drawingBufferHeight ?? canvas.clientHeight;
  if (!Number.isFinite(dbWidth) || !Number.isFinite(dbHeight) || dbWidth <= 0 || dbHeight <= 0) {
    return false;
  }

  const camPos = scene.camera?.position;
  if (camPos) {
    if (
      !Number.isFinite(camPos.x) ||
      !Number.isFinite(camPos.y) ||
      !Number.isFinite(camPos.z)
    ) {
      return false;
    }
  }

  return true;
}

function logRecoverablePickError(context: string, err: unknown): void {
  if (process.env.NODE_ENV === "production") return;
  const now = typeof performance !== "undefined" ? performance.now() : Date.now();
  if (lastPickWarningMs !== null && now - lastPickWarningMs < PICK_WARNING_THROTTLE_MS) return;
  lastPickWarningMs = now;
  const message = err instanceof Error ? err.message : String(err);
  console.warn(`[CesiumGlobe] Skipped ${context} due to transient Cesium pick state: ${message}`);
}

/**
 * Safely invokes scene.pick(position) only when viewer, canvas, drawing buffer, and coordinates
 * are valid and non-zero. Prevents "DeveloperError: normalized result is not a number".
 */
export function safeScenePick(
  viewer: PickViewerLike | null | undefined,
  position: Cesium.Cartesian2 | ScreenPositionLike | null | undefined
): unknown {
  if (!canScenePickSafely(viewer)) return undefined;
  const scene = viewer!.scene!;
  if (!isValidScreenPosition(position, scene.canvas) || typeof scene.pick !== "function") {
    return undefined;
  }

  try {
    return scene.pick(position as Cesium.Cartesian2);
  } catch (err: unknown) {
    logRecoverablePickError("scene.pick", err);
    return undefined;
  }
}

/**
 * Safely invokes camera.pickEllipsoid(position, ellipsoid) with matching bounds and lifecycle guards.
 */
export function safePickEllipsoid(
  viewer: PickViewerLike | null | undefined,
  position: Cesium.Cartesian2 | ScreenPositionLike | null | undefined
): Cesium.Cartesian3 | undefined {
  if (!canScenePickSafely(viewer)) return undefined;
  const scene = viewer!.scene!;
  if (!isValidScreenPosition(position, scene.canvas)) {
    return undefined;
  }

  const camera = viewer!.camera ?? scene.camera;
  if (!camera || typeof camera.pickEllipsoid !== "function") {
    return undefined;
  }

  try {
    return camera.pickEllipsoid(position as Cesium.Cartesian2, scene.globe?.ellipsoid);
  } catch (err: unknown) {
    logRecoverablePickError("camera.pickEllipsoid", err);
    return undefined;
  }
}

import { describe, expect, it, vi, beforeEach, afterEach } from "vitest";
import {
  canScenePickSafely,
  isValidScreenPosition,
  resetPickDiagnosticsThrottle,
  safePickEllipsoid,
  safeScenePick,
  type PickViewerLike,
} from "./cesiumPickUtils";

function createMockViewer(overrides: Partial<PickViewerLike> = {}): PickViewerLike {
  return {
    isDestroyed: () => false,
    scene: {
      isDestroyed: () => false,
      canvas: { clientWidth: 1024, clientHeight: 768 },
      drawingBufferWidth: 1024,
      drawingBufferHeight: 768,
      camera: { position: { x: 1, y: 2, z: 3 } },
      globe: {},
      pick: vi.fn(() => ({ id: "story-cluster::1" })),
    },
    camera: {
      pickEllipsoid: vi.fn(() => undefined),
    },
    ...overrides,
  };
}

describe("cesiumPickUtils", () => {
  beforeEach(() => {
    resetPickDiagnosticsThrottle();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it("rejects undefined, null, NaN, Infinity, negative, and out-of-canvas coordinates", () => {
    const canvas = { clientWidth: 800, clientHeight: 600 };

    expect(isValidScreenPosition(undefined, canvas)).toBe(false);
    expect(isValidScreenPosition(null, canvas)).toBe(false);
    expect(isValidScreenPosition({ x: Number.NaN, y: 100 }, canvas)).toBe(false);
    expect(isValidScreenPosition({ x: 100, y: Number.POSITIVE_INFINITY }, canvas)).toBe(false);
    expect(isValidScreenPosition({ x: Number.NEGATIVE_INFINITY, y: 10 }, canvas)).toBe(false);
    expect(isValidScreenPosition({ x: -1, y: 100 }, canvas)).toBe(false);
    expect(isValidScreenPosition({ x: 100, y: -0.1 }, canvas)).toBe(false);
    expect(isValidScreenPosition({ x: 800, y: 100 }, canvas)).toBe(false);
    expect(isValidScreenPosition({ x: 100, y: 600 }, canvas)).toBe(false);
    expect(isValidScreenPosition({ x: 100, y: 100 }, { clientWidth: 0, clientHeight: 600 })).toBe(false);
    expect(isValidScreenPosition({ x: 100, y: 100 }, { clientWidth: 800, clientHeight: 0 })).toBe(false);
    expect(isValidScreenPosition({ x: 0, y: 0 }, canvas)).toBe(true);
    expect(isValidScreenPosition({ x: 799.5, y: 599.5 }, canvas)).toBe(true);
  });

  it("skips scene.pick cleanly when coordinates are invalid or out of canvas bounds", () => {
    const viewer = createMockViewer();
    const pickSpy = viewer.scene!.pick!;

    expect(safeScenePick(viewer, undefined)).toBeUndefined();
    expect(safeScenePick(viewer, { x: Number.NaN, y: 50 })).toBeUndefined();
    expect(safeScenePick(viewer, { x: Number.POSITIVE_INFINITY, y: 50 })).toBeUndefined();
    expect(safeScenePick(viewer, { x: -5, y: 50 })).toBeUndefined();
    expect(safeScenePick(viewer, { x: 1200, y: 50 })).toBeUndefined();
    expect(pickSpy).not.toHaveBeenCalled();
  });

  it("skips scene.pick when canvas/drawingBuffer has zero size or viewer/scene is destroyed", () => {
    const destroyedViewer = createMockViewer({ isDestroyed: () => true });
    expect(canScenePickSafely(destroyedViewer)).toBe(false);
    expect(safeScenePick(destroyedViewer, { x: 100, y: 100 })).toBeUndefined();

    const zeroCanvasViewer = createMockViewer({
      scene: {
        isDestroyed: () => false,
        canvas: { clientWidth: 0, clientHeight: 600 },
        drawingBufferWidth: 0,
        drawingBufferHeight: 600,
        camera: { position: { x: 1, y: 2, z: 3 } },
        pick: vi.fn(),
      },
    });
    expect(safeScenePick(zeroCanvasViewer, { x: 10, y: 10 })).toBeUndefined();
    expect(zeroCanvasViewer.scene!.pick).not.toHaveBeenCalled();
  });

  it("executes scene.pick and pickEllipsoid for valid coordinates and catches transient Cesium DeveloperError without flooding logs", () => {
    const validViewer = createMockViewer();
    const picked = safeScenePick(validViewer, { x: 250, y: 300 });
    expect(picked).toEqual({ id: "story-cluster::1" });
    expect(validViewer.scene!.pick).toHaveBeenCalledTimes(1);

    safePickEllipsoid(validViewer, { x: 250, y: 300 });
    expect(validViewer.camera!.pickEllipsoid).toHaveBeenCalledTimes(1);

    const warnSpy = vi.spyOn(console, "warn").mockImplementation(() => {});
    const throwingViewer = createMockViewer({
      scene: {
        isDestroyed: () => false,
        canvas: { clientWidth: 800, clientHeight: 600 },
        drawingBufferWidth: 800,
        drawingBufferHeight: 600,
        camera: { position: { x: 1, y: 2, z: 3 } },
        pick: () => {
          throw new Error("DeveloperError: normalized result is not a number");
        },
      },
    });

    expect(safeScenePick(throwingViewer, { x: 100, y: 100 })).toBeUndefined();
    expect(safeScenePick(throwingViewer, { x: 110, y: 110 })).toBeUndefined();
    // Rate-limited to 1 warning inside 5s window
    expect(warnSpy).toHaveBeenCalledTimes(1);
  });
});

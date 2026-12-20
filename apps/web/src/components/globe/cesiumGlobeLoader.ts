/**
 * Loads the heavy Cesium globe chunk once and shares the promise.
 *
 * The chunk is only requested when `<GlobeContainer>` decides the stage is
 * near the viewport and idle; this avoids competing with first-party content
 * and API requests during initial hydration. The promise is shared so
 * remounts and strict-mode double effects never duplicate downloads.
 */
type CesiumGlobeModule = typeof import("./CesiumGlobe");

let globeModulePromise: Promise<CesiumGlobeModule> | null = null;

export function loadCesiumGlobe(): Promise<CesiumGlobeModule> {
  if (!globeModulePromise) {
    globeModulePromise = import("./CesiumGlobe").catch((error) => {
      globeModulePromise = null;
      throw error;
    });
  }
  return globeModulePromise;
}

/**
 * Optional explicit warm-up retained for callers that already know the globe
 * is interactive. It is intentionally never invoked at module evaluation.
 */
export function preloadCesiumGlobe(): void {
  if (typeof window === "undefined") return;
  void loadCesiumGlobe().catch(() => {
    globeModulePromise = null;
  });
}

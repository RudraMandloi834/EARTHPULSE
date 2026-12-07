/**
 * Loads the heavy Cesium globe chunk once and shares the promise.
 *
 * The chunk is kicked off as soon as a route that renders the globe evaluates
 * this module (before hydration), instead of waiting for the WebGL probe effect
 * to re-render `<GlobeContainer>`. This overlaps the Cesium download with
 * hydration/route-prefetch work and avoids duplicate downloads on remounts.
 */
type CesiumGlobeModule = typeof import("./CesiumGlobe");

let globeModulePromise: Promise<CesiumGlobeModule> | null = null;

export function loadCesiumGlobe(): Promise<CesiumGlobeModule> {
  if (!globeModulePromise) {
    globeModulePromise = import("./CesiumGlobe");
  }
  return globeModulePromise;
}

/** Best-effort warm-up; failures are retried by the next `loadCesiumGlobe`. */
export function preloadCesiumGlobe(): void {
  if (typeof window === "undefined") return;
  void loadCesiumGlobe().catch(() => {
    globeModulePromise = null;
  });
}

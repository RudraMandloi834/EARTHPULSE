import { useEffect, useLayoutEffect } from "react";

/**
 * Runs before paint in the browser and safely falls back to `useEffect` during
 * SSR, allowing cached snapshots to be restored without a visible skeleton
 * flash or hydration mismatch.
 */
export const useIsomorphicLayoutEffect =
  typeof window !== "undefined" ? useLayoutEffect : useEffect;

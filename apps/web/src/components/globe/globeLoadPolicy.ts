/**
 * Pure load-deferral policy for the heavy Cesium globe bundle.
 *
 * Mobile, slow-network and Save-Data visitors should receive critical
 * first-party content (news, cricket, markets) before a ~1 MB WebGL engine
 * competes for bandwidth and main-thread time. Save-Data opt in explicitly
 * through the placeholder button; other visitors load automatically after a
 * bounded grace period.
 */
export const GLOBE_IDLE_FALLBACK_MS = 900;
export const GLOBE_IDLE_TIMEOUT_MS = 1800;
export const GLOBE_ROOT_MARGIN = "64px";
export const GLOBE_MOBILE_MIN_DEFER_MS = 1500;
export const GLOBE_3G_MIN_DEFER_MS = 2400;
export const GLOBE_SLOW_CONNECTION_MIN_DEFER_MS = 3500;

export interface GlobeNetworkInformation {
  saveData?: boolean;
  effectiveType?: string;
}

export interface GlobeDeferralEnvironment {
  innerWidth?: number;
  connection?: GlobeNetworkInformation | null;
}

export interface GlobeDeferralPolicy {
  delayMs: number;
  requiresManualLoad: boolean;
}

export function resolveGlobeDeferral(
  environment?: GlobeDeferralEnvironment | null
): GlobeDeferralPolicy {
  let width = environment?.innerWidth;
  let connection = environment?.connection;

  if (!environment && typeof window !== "undefined") {
    width = window.innerWidth;
    const nav = navigator as Navigator & { connection?: GlobeNetworkInformation };
    connection = nav.connection ?? null;
  }

  if (connection?.saveData) {
    return { delayMs: 0, requiresManualLoad: true };
  }

  const effectiveType = connection?.effectiveType ?? "";
  if (effectiveType === "slow-2g" || effectiveType === "2g") {
    return { delayMs: GLOBE_SLOW_CONNECTION_MIN_DEFER_MS, requiresManualLoad: false };
  }
  if (effectiveType === "3g") {
    return { delayMs: GLOBE_3G_MIN_DEFER_MS, requiresManualLoad: false };
  }
  if (typeof width === "number" && Number.isFinite(width) && width > 0 && width < 768) {
    return { delayMs: GLOBE_MOBILE_MIN_DEFER_MS, requiresManualLoad: false };
  }
  return { delayMs: 0, requiresManualLoad: false };
}

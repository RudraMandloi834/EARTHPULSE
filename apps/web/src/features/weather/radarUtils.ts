/**
 * Weather & Radar Visualization Utilities for EARTHPULSE (Phase 10)
 */

export interface RadarColorLevel {
  label: string;
  dbz: string;
  colorHex: string;
  description: string;
}

/**
 * Standard RainViewer Universal Reflectivity Color Scheme (dBZ scale).
 * Reflects physical precipitation rates from drizzle to severe convective storms.
 */
export const RADAR_DBZ_LEVELS: RadarColorLevel[] = [
  { label: "Light", dbz: "15–30 dBZ", colorHex: "#38BDF8", description: "Light drizzle or intermittent rain" },
  { label: "Moderate", dbz: "30–40 dBZ", colorHex: "#22C55E", description: "Steady moderate rain" },
  { label: "Heavy", dbz: "40–50 dBZ", colorHex: "#EAB308", description: "Heavy downpour" },
  { label: "Intense", dbz: "50–60 dBZ", colorHex: "#EF4444", description: "Intense thunderstorm" },
  { label: "Severe", dbz: ">60 dBZ", colorHex: "#A855F7", description: "Severe storm or hail core" },
];

/**
 * Formats a radar frame's Unix epoch timestamp (in seconds) to a human-readable relative string.
 * Example: "Live", "-10 min", "-1h 20m".
 */
export function formatRadarRelativeTime(
  frameTimeSec: number,
  latestTimeSec: number
): string {
  if (!frameTimeSec || !latestTimeSec) return "—";
  const diffSec = latestTimeSec - frameTimeSec;
  if (diffSec <= 90 && diffSec >= -90) {
    return "Live / Latest";
  }
  if (diffSec < 0) {
    const futureMin = Math.round(Math.abs(diffSec) / 60);
    return `+${futureMin} min (Nowcast)`;
  }
  const min = Math.round(diffSec / 60);
  if (min < 60) {
    return `-${min} min`;
  }
  const hours = Math.floor(min / 60);
  const remMin = min % 60;
  return `-${hours}h ${remMin > 0 ? `${remMin}m` : ""}`.trim();
}

/**
 * Formats a radar Unix epoch timestamp into UTC clock time string (e.g., "14:30 UTC").
 */
export function formatRadarUtcTime(frameTimeSec: number): string {
  if (!frameTimeSec || isNaN(frameTimeSec)) return "—";
  try {
    const d = new Date(frameTimeSec * 1000);
    const hours = String(d.getUTCHours()).padStart(2, "0");
    const minutes = String(d.getUTCMinutes()).padStart(2, "0");
    return `${hours}:${minutes} UTC`;
  } catch {
    return "—";
  }
}

/**
 * Builds the Cesium XYZ UrlTemplate for a RainViewer radar frame path.
 * Schema: {host}{path}/256/{z}/{x}/{y}/2/1_1.png
 */
export function getRadarFrameTileUrl(host: string, path: string): string {
  const cleanHost = host.endsWith("/") ? host.slice(0, -1) : host;
  const cleanPath = path.startsWith("/") ? path : `/${path}`;
  return `${cleanHost}${cleanPath}/256/{z}/{x}/{y}/2/1_1.png`;
}

/**
 * Computes destination latitude & longitude following authentic wind vector flow.
 * Note: Wind direction in meteorology is the direction *from* which the wind blows.
 * Atmospheric displacement flows toward (direction + 180) degrees.
 */
export function calculateWindVectorEndpoint(
  lat: number,
  lon: number,
  windDirectionDeg: number,
  windSpeedKmh: number
): { lat: number; lon: number } {
  const R = 6371; // Earth mean radius in km
  const rad = Math.PI / 180;
  const deg = 180 / Math.PI;

  // Direction of flow (away from source bearing)
  const flowBearingDeg = (windDirectionDeg + 180) % 360;

  // Visual length scaled by speed (bounded between 50 km and 180 km for clear globe visibility)
  const distanceKm = Math.max(50, Math.min(180, (windSpeedKmh || 15) * 3));

  const phi1 = lat * rad;
  const lam1 = lon * rad;
  const theta = flowBearingDeg * rad;
  const delta = distanceKm / R;

  const phi2 = Math.asin(
    Math.sin(phi1) * Math.cos(delta) + Math.cos(phi1) * Math.sin(delta) * Math.cos(theta)
  );
  const lam2 =
    lam1 +
    Math.atan2(
      Math.sin(theta) * Math.sin(delta) * Math.cos(phi1),
      Math.cos(delta) - Math.sin(phi1) * Math.sin(phi2)
    );

  return {
    lat: phi2 * deg,
    lon: lam2 * deg,
  };
}

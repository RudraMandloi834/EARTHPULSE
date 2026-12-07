export type EventCategory = "disaster" | "weather" | "space" | "transport" | "security";
export type EventSeverity = "low" | "medium" | "high" | "critical";
export type VeracityTier = "confirmed" | "reported" | "unverified";

export interface EarthPulseEvent {
  id: string;
  title: string;
  category: EventCategory;
  severity: EventSeverity;
  veracity: VeracityTier;
  latitude: number;
  longitude: number;
  altitudeMeters?: number;
  timestamp: string;
  eventTime?: string;
  publishedAt?: string | null;
  retrievedAt?: string;
  summary: string;
  source: string;
  sourceName?: string;
  sourceUrl?: string | null;
  isSimulatedDemo: boolean;
  eventType?: string;
  lifecycleStatus?: string;
  validFrom?: string | null;
  validUntil?: string | null;
  scheduledTime?: string | null;
  rawSeverity?: string | null;
  measurementValue?: number | null;
  measurementUnit?: string | null;
}

/**
 * Curated DEMO dataset for Phase 1 visual verification.
 * IMPORTANT: All entries are simulated and do NOT represent actual real-time incidents.
 */
export const DEMO_EVENTS: EarthPulseEvent[] = [
  {
    id: "demo-evt-001",
    title: "Reykjanes Peninsula Volcanic Fissure",
    category: "disaster",
    severity: "critical",
    veracity: "confirmed",
    latitude: 63.88,
    longitude: -22.44,
    timestamp: "2026-10-31T11:45:00Z",
    summary:
      "Simulated fissure eruption with localized lava flows and seismic tremors along the Reykjanes ridge.",
    source: "Icelandic Met Office (Simulated Demo)",
    isSimulatedDemo: true,
    eventType: "volcano",
    lifecycleStatus: "ACTIVE",
    rawSeverity: "VEI 2",
  },
  {
    id: "demo-evt-002",
    title: "North Atlantic Cyclone 'Aero' Development",
    category: "weather",
    severity: "high",
    veracity: "reported",
    latitude: 29.5,
    longitude: -52.4,
    timestamp: "2026-10-31T10:20:00Z",
    summary:
      "Intensifying oceanic storm system generating 75-knot gale gusts and swell advisory for shipping corridors.",
    source: "NOAA Ocean Prediction Center (Simulated Demo)",
    isSimulatedDemo: true,
    eventType: "cyclone",
    lifecycleStatus: "ACTIVE",
    rawSeverity: "Category 1",
    measurementValue: 75,
    measurementUnit: "kts",
  },
  {
    id: "demo-evt-003",
    title: "Tokyo Bay Seismic Telemetry Cluster",
    category: "disaster",
    severity: "medium",
    veracity: "confirmed",
    latitude: 35.55,
    longitude: 139.75,
    timestamp: "2026-10-31T09:12:00Z",
    summary:
      "Minor Mw 4.6 submarine seismic event recorded off Kanagawa coast. No tsunami hazard detected.",
    source: "JMA Seismological Division (Simulated Demo)",
    isSimulatedDemo: true,
    eventType: "earthquake",
    lifecycleStatus: "OBSERVED",
    rawSeverity: "Mw 4.6",
    measurementValue: 4.6,
    measurementUnit: "magnitude",
  },
  {
    id: "demo-evt-004",
    title: "International Space Station Zenith Pass",
    category: "space",
    severity: "low",
    veracity: "confirmed",
    latitude: 14.8,
    longitude: 78.5,
    altitudeMeters: 418000,
    timestamp: "2026-10-31T12:00:00Z",
    summary:
      "Orbital altitude 418 km, orbital inclination 51.6 degrees. High-definition Earth observation stream active.",
    source: "NASA / ESA Orbital Telemetry (Simulated Demo)",
    isSimulatedDemo: true,
    eventType: "orbital_telemetry",
    lifecycleStatus: "ACTIVE",
    rawSeverity: "Nominal",
    measurementValue: 418,
    measurementUnit: "km",
  },
  {
    id: "demo-evt-005",
    title: "Strait of Malacca Maritime Congestion",
    category: "transport",
    severity: "medium",
    veracity: "reported",
    latitude: 1.45,
    longitude: 102.8,
    timestamp: "2026-10-31T08:30:00Z",
    summary:
      "Dense container vessel queuing observed near Singapore approaches following heavy monsoonal squall.",
    source: "Port Authority Telemetry (Simulated Demo)",
    isSimulatedDemo: true,
    eventType: "maritime_traffic",
    lifecycleStatus: "ACTIVE",
    rawSeverity: "Moderate",
  },
  {
    id: "demo-evt-006",
    title: "Trans-Saharan Atmospheric Aerosol Plume",
    category: "weather",
    severity: "low",
    veracity: "confirmed",
    latitude: 21.2,
    longitude: 11.5,
    timestamp: "2026-10-31T06:00:00Z",
    summary:
      "Extensive mineral dust corridor drifting westward across the Sahel towards the tropical Atlantic.",
    source: "Copernicus Atmosphere Monitoring (Simulated Demo)",
    isSimulatedDemo: true,
    eventType: "aerosol_plume",
    lifecycleStatus: "OBSERVED",
    rawSeverity: "Advisory",
  },
];

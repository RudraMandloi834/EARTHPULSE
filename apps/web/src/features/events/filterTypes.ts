import { EarthPulseEvent, EventCategory, EventSeverity } from "./demoEvents";

export type TimeRangeFilter = "all" | "24h" | "7d" | "30d";
export type DataTypeFilter = "all" | "real" | "simulated";
export type SourceFilter =
  | "all"
  | "usgs-earthquakes"
  | "gdacs-disasters"
  | "nasa-eonet"
  | "noaa-swpc"
  | "noaa-nws"
  | "demo";

export interface LayerState {
  showEvents?: boolean;
  showStoryGlows?: boolean;
  showAirQualityOverlay: boolean;
  showWindVector?: boolean;
  showCityLabels?: boolean;
}

export interface EventFilterState {
  search: string;
  category: EventCategory | "all";
  severity: EventSeverity | "all";
  timeRange: TimeRangeFilter;
  sourceId: SourceFilter;
  dataType: DataTypeFilter;
}

export const INITIAL_FILTER_STATE: EventFilterState = {
  search: "",
  category: "all",
  severity: "all",
  timeRange: "all",
  sourceId: "all",
  dataType: "all",
};

/**
 * Computes the epoch timestamp threshold in milliseconds for a time range filter.
 */
export function getTimeRangeThreshold(range: TimeRangeFilter, referenceTimeMs = Date.now()): number | null {
  switch (range) {
    case "24h":
      return referenceTimeMs - 24 * 60 * 60 * 1000;
    case "7d":
      return referenceTimeMs - 7 * 24 * 60 * 60 * 1000;
    case "30d":
      return referenceTimeMs - 30 * 24 * 60 * 60 * 1000;
    default:
      return null;
  }
}

/**
 * Pure client-side filtering function for instantaneous local filtering and fallback execution.
 */
export function applyEventFilters(
  events: EarthPulseEvent[],
  filters: EventFilterState,
  referenceTimeMs = Date.now()
): EarthPulseEvent[] {
  const threshold = getTimeRangeThreshold(filters.timeRange, referenceTimeMs);
  const searchLower = filters.search.trim().toLowerCase();

  return events.filter((event) => {
    // 1. Text Search Filter (Title, Summary, Source)
    if (searchLower) {
      const titleMatch = event.title.toLowerCase().includes(searchLower);
      const summaryMatch = event.summary.toLowerCase().includes(searchLower);
      const sourceMatch = (event.source || "").toLowerCase().includes(searchLower);
      if (!titleMatch && !summaryMatch && !sourceMatch) {
        return false;
      }
    }

    // 2. Category Filter
    if (filters.category !== "all" && event.category !== filters.category) {
      return false;
    }

    // 3. Severity Filter
    if (filters.severity !== "all" && event.severity !== filters.severity) {
      return false;
    }

    // 4. Data Type / Provenance Filter
    if (filters.dataType === "real" && event.isSimulatedDemo) {
      return false;
    }
    if (filters.dataType === "simulated" && !event.isSimulatedDemo) {
      return false;
    }

    // 5. Source Feed Filter
    if (filters.sourceId !== "all") {
      if (filters.sourceId === "demo" && !event.isSimulatedDemo) {
        return false;
      }
      const srcLower = (event.source || "").toLowerCase();
      if (filters.sourceId === "usgs-earthquakes") {
        if (!srcLower.includes("usgs") && !srcLower.includes("geological survey")) return false;
      }
      if (filters.sourceId === "gdacs-disasters") {
        if (!srcLower.includes("gdacs")) return false;
      }
      if (filters.sourceId === "nasa-eonet") {
        if (!srcLower.includes("eonet") && !srcLower.includes("nasa")) return false;
      }
      if (filters.sourceId === "noaa-swpc") {
        if (!srcLower.includes("swpc") && !srcLower.includes("space weather")) return false;
      }
      if (filters.sourceId === "noaa-nws") {
        if (!srcLower.includes("nws") && !srcLower.includes("national weather service")) return false;
      }
    }

    // 6. Time Range Filter
    if (threshold !== null) {
      const eventTimeMs = new Date(event.timestamp).getTime();
      if (isNaN(eventTimeMs) || eventTimeMs < threshold) {
        return false;
      }
    }

    return true;
  });
}

/**
 * Counts how many active non-default filters are set.
 */
export function countActiveFilters(filters: EventFilterState): number {
  let count = 0;
  if (filters.search.trim() !== "") count++;
  if (filters.category !== "all") count++;
  if (filters.severity !== "all") count++;
  if (filters.timeRange !== "all") count++;
  if (filters.sourceId !== "all") count++;
  if (filters.dataType !== "all") count++;
  return count;
}

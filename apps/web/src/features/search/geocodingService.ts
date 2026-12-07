import {
  SelectedLocation,
  LocationType,
  VIEW_ALTITUDES_KM,
  isValidCoordinate,
} from "./locationTypes";
import { POPULAR_GLOBAL_LOCATIONS, GlobalLocation } from "./globalLocations";
import { searchLocationsApi } from "@/lib/api";

export interface OpenMeteoGeocodingResult {
  id: number;
  name: string;
  latitude: number;
  longitude: number;
  elevation?: number;
  feature_code?: string;
  country_code?: string;
  country?: string;
  country_id?: number;
  timezone?: string;
  population?: number;
  admin1?: string;
  admin2?: string;
  admin3?: string;
  admin4?: string;
}

export interface OpenMeteoGeocodingResponse {
  results?: OpenMeteoGeocodingResult[];
  generationtime_ms?: number;
}

/**
 * Determines location hierarchy type from GeoNames feature code and population.
 */
export function determineLocationType(featureCode?: string, population?: number): LocationType {
  if (!featureCode) {
    if (population && population >= 100000) return "city";
    if (population && population >= 5000) return "town";
    return "settlement";
  }

  const code = featureCode.toUpperCase().trim();

  // Country
  if (code.startsWith("PCL")) {
    return "country";
  }

  // State / Province / First-order administrative division
  if (code.startsWith("ADM") || code === "TERR") {
    return "region";
  }

  // Major cities / Capitals / Administrative seats
  if (
    code === "PPLC" ||
    code === "PPLA" ||
    code === "PPLA2" ||
    code === "PPLA3" ||
    code === "PPLA4" ||
    code === "PPLG"
  ) {
    return "city";
  }

  // Populated places (villages, localities, towns, cities)
  if (code.startsWith("PPL")) {
    if (code === "PPLL" || code === "PPLW" || code === "PPLQ") {
      return "settlement";
    }
    if (population && population >= 100000) return "city";
    return "town";
  }

  if (population && population >= 100000) return "city";
  return "town";
}

/**
 * Normalizes an Open-Meteo geocoding raw record into a standard SelectedLocation.
 */
export function normalizeGeocodingResult(result: OpenMeteoGeocodingResult): SelectedLocation | null {
  if (!isValidCoordinate(result.latitude, result.longitude)) {
    return null;
  }

  const type = determineLocationType(result.feature_code, result.population);
  const viewAltitudeKm = VIEW_ALTITUDES_KM[type] || VIEW_ALTITUDES_KM.city;

  return {
    id: `geo-${result.id}`,
    name: result.name,
    country: result.country || "",
    countryCode: result.country_code,
    region: result.admin1,
    admin1: result.admin1,
    admin2: result.admin2,
    admin3: result.admin3,
    admin4: result.admin4,
    featureCode: result.feature_code,
    elevation: result.elevation,
    timezone: result.timezone,
    lat: result.latitude,
    lon: result.longitude,
    type,
    viewAltitudeKm,
    population: result.population,
    attribution: "Open-Meteo Geocoding API (GeoNames / Natural Earth)",
    source: "geocoding",
  };
}

/**
 * Normalizes a curated local location into a SelectedLocation.
 */
export function normalizeCuratedLocation(loc: GlobalLocation): SelectedLocation {
  return {
    id: loc.id,
    name: loc.name,
    country: loc.country,
    countryCode: loc.countryCode,
    region: loc.region,
    admin1: loc.region,
    lat: loc.lat,
    lon: loc.lon,
    type: loc.type,
    viewAltitudeKm: loc.heightKm || VIEW_ALTITUDES_KM[loc.type] || VIEW_ALTITUDES_KM.city,
    population: loc.population,
    source: "curated",
  };
}

/**
 * Performs fast local search on curated locations (case-insensitive & partial-name matching).
 */
export function searchCuratedLocations(query: string, limit = 5): SelectedLocation[] {
  const q = query.trim().toLowerCase();
  if (!q) return [];

  return POPULAR_GLOBAL_LOCATIONS.filter((loc) => {
    const nameMatch = loc.name.toLowerCase().includes(q);
    const countryMatch = loc.country.toLowerCase().includes(q);
    const regionMatch = loc.region ? loc.region.toLowerCase().includes(q) : false;
    return nameMatch || countryMatch || regionMatch;
  })
    .slice(0, limit)
    .map(normalizeCuratedLocation);
}

/**
 * Searches global locations via the same-origin Next.js geocoding API (backed by 24h server cache + Open-Meteo).
 * The browser never calls Render or external Open-Meteo geocoding directly.
 */
export async function searchRemoteGeocoding(
  query: string,
  signal?: AbortSignal,
  limit = 10
): Promise<SelectedLocation[]> {
  const trimmed = query.trim();
  if (trimmed.length < 2) return [];

  try {
    const backendData = await searchLocationsApi(trimmed, limit, signal);
    if (!backendData || !Array.isArray(backendData.results) || backendData.results.length === 0) {
      return [];
    }

    return backendData.results
      .filter((r) => isValidCoordinate(r.latitude, r.longitude))
      .map((r) => {
        const type =
          (r.type as LocationType) ||
          determineLocationType(r.featureCode || undefined, r.population || undefined);
        return {
          id: r.id,
          name: r.name,
          country: r.country || "",
          countryCode: r.countryCode || undefined,
          region: r.admin1 || undefined,
          admin1: r.admin1 || undefined,
          admin2: r.admin2 || undefined,
          admin3: r.admin3 || undefined,
          admin4: r.admin4 || undefined,
          featureCode: r.featureCode || undefined,
          elevation: r.elevation || undefined,
          timezone: r.timezone || undefined,
          lat: r.latitude,
          lon: r.longitude,
          type,
          viewAltitudeKm: VIEW_ALTITUDES_KM[type] || VIEW_ALTITUDES_KM.city,
          population: r.population || undefined,
          attribution: backendData.attribution,
          source: "geocoding",
        };
      });
  } catch {
    return [];
  }
}

/**
 * Merges local curated matches with remote geocoding results, deduplicating by proximity & administrative subdivisions
 * while preserving distinct settlements with identical names across different states or countries.
 */
export function mergeLocationResults(
  local: SelectedLocation[],
  remote: SelectedLocation[],
  query = ""
): SelectedLocation[] {
  const merged: SelectedLocation[] = [...local];

  for (const r of remote) {
    const isDuplicate = merged.some((m) => {
      const sameName = m.name.toLowerCase() === r.name.toLowerCase();
      const sameCountry =
        (m.countryCode || m.country).toLowerCase() === (r.countryCode || r.country).toLowerCase();
      const sameRegion = (m.region || m.admin1 || "").toLowerCase() === (r.region || r.admin1 || "").toLowerCase();
      const sameAdmin2 = (m.admin2 || "").toLowerCase() === (r.admin2 || "").toLowerCase();
      const closeCoord = Math.abs(m.lat - r.lat) < 0.12 && Math.abs(m.lon - r.lon) < 0.12;

      // Only treat as duplicate if same name, country, and administrative subdivision, or very close coordinates
      return (sameName && sameCountry && sameRegion && sameAdmin2) || closeCoord;
    });

    if (!isDuplicate) {
      merged.push(r);
    }
  }

  // Rank by exact query match, then prefix match, then population
  const normalizedQuery = query.toLowerCase().trim();
  if (normalizedQuery) {
    merged.sort((a, b) => {
      const aExact = a.name.toLowerCase() === normalizedQuery;
      const bExact = b.name.toLowerCase() === normalizedQuery;
      if (aExact !== bExact) return aExact ? -1 : 1;

      const aPrefix = a.name.toLowerCase().startsWith(normalizedQuery);
      const bPrefix = b.name.toLowerCase().startsWith(normalizedQuery);
      if (aPrefix !== bPrefix) return aPrefix ? -1 : 1;

      const aPop = a.population || 0;
      const bPop = b.population || 0;
      return bPop - aPop;
    });
  }

  return merged;
}

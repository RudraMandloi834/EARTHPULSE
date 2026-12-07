/**
 * Location Data Models and Types for EARTHPULSE
 */

export type LocationType = "country" | "region" | "city" | "town" | "settlement" | "point";

export interface SelectedLocation {
  id: string;
  name: string;
  country: string;
  countryCode?: string;
  region?: string; // State, province, or primary administrative division (admin1)
  admin1?: string;
  admin2?: string; // County, district, or secondary administrative division
  admin3?: string;
  admin4?: string;
  featureCode?: string;
  elevation?: number;
  timezone?: string;
  lat: number;
  lon: number;
  type: LocationType;
  viewAltitudeKm: number;
  population?: number;
  attribution?: string;
  source: "curated" | "geocoding" | "globe_pick";
}

/**
 * Tuned camera viewing altitudes (in kilometers) by geographic hierarchy.
 * Country: displays broad country scale.
 * Region: displays state / province administrative boundary scale.
 * City: displays metropolitan area and immediate surroundings.
 * Town: close zoom preserving local geographic context.
 * Settlement: intimate zoom for villages, hamlets, and localities.
 */
export const VIEW_ALTITUDES_KM: Record<LocationType, number> = {
  country: 3500,
  region: 1400,
  city: 450,
  town: 120,
  settlement: 80,
  point: 250,
};

/**
 * Validates that latitude and longitude conform to strict WGS84 bounds.
 */
export function isValidCoordinate(lat: number, lon: number): boolean {
  return (
    typeof lat === "number" &&
    typeof lon === "number" &&
    !isNaN(lat) &&
    !isNaN(lon) &&
    lat >= -90 &&
    lat <= 90 &&
    lon >= -180 &&
    lon <= 180
  );
}

/**
 * Formats the primary heading for a selected location.
 * When a named location is selected, displays: City, State/Region, Country (e.g. "Mumbai, Maharashtra, India").
 * For unnamed coordinates (e.g. clicked on ellipsoid / globe pick), preserves the coordinate-based display without inventing a fake city name.
 */
export function formatSelectedLocationHeading(
  selectedLocation?: SelectedLocation | null,
  fallbackTitle?: string | null
): string {
  if (!selectedLocation) {
    return fallbackTitle || "Selected Location";
  }

  // Preserve coordinate-based display for unnamed map picks or arbitrary points
  if (selectedLocation.source === "globe_pick" && selectedLocation.type === "point") {
    return selectedLocation.name;
  }

  // If the name is already a coordinate pattern (e.g. 18.97°N, 72.82°E), preserve as-is
  if (/^[-+]?[0-9]+(\.[0-9]+)?°[NS],\s*[-+]?[0-9]+(\.[0-9]+)?°[EW]$/.test(selectedLocation.name.trim())) {
    return selectedLocation.name;
  }

  // Named location: City, State/Region, Country
  const parts: string[] = [];
  const name = selectedLocation.name?.trim();
  if (name) {
    parts.push(name);
  }

  const primaryRegion = (selectedLocation.admin1 || selectedLocation.region || "").trim();
  if (
    primaryRegion &&
    primaryRegion.toLowerCase() !== name?.toLowerCase()
  ) {
    parts.push(primaryRegion);
  }

  const country = (selectedLocation.country || "").trim();
  if (
    country &&
    country !== "Geographic Coordinate" &&
    country.toLowerCase() !== name?.toLowerCase() &&
    country.toLowerCase() !== primaryRegion.toLowerCase()
  ) {
    parts.push(country);
  }

  return parts.length > 0 ? parts.join(", ") : fallbackTitle || "Selected Location";
}

/**
 * Formats a location's display title with administrative region and country for disambiguation.
 * Example: "Sangamon County, Illinois, United States" or "Maharashtra, India"
 */
export function formatLocationSubtitle(loc: {
  region?: string;
  admin1?: string;
  admin2?: string;
  country?: string;
  name?: string;
}): string {
  const parts: string[] = [];
  const primaryRegion = loc.admin1 || loc.region;

  if (loc.admin2 && loc.admin2 !== loc.name && loc.admin2 !== primaryRegion) {
    parts.push(loc.admin2);
  }
  if (primaryRegion) {
    parts.push(primaryRegion);
  }
  if (loc.country) {
    parts.push(loc.country);
  }
  return parts.join(", ");
}

/**
 * Formats population number into a human-readable compact string (e.g. 12.7M, 114k).
 */
export function formatPopulation(pop?: number | null): string | null {
  if (pop == null || pop <= 0) return null;
  if (pop >= 1_000_000) {
    return `${(pop / 1_000_000).toFixed(1).replace(/\.0$/, "")}M`;
  }
  if (pop >= 1_000) {
    return `${Math.round(pop / 1_000)}k`;
  }
  return pop.toLocaleString();
}

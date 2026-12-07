import { SelectedLocation, LocationType, isValidCoordinate } from "./locationTypes";
import { AdaptiveGeographicRecord, LabelLevel } from "./adaptiveGeographicData";

export interface BoundingBox {
  west: number;
  south: number;
  east: number;
  north: number;
}

export interface ViewportDimensions {
  width: number;
  height: number;
}

export type GeographicContextMode =
  | "GLOBAL"
  | "COUNTRY"
  | "REGION"
  | "CITY"
  | "TOWN"
  | "SETTLEMENT";

export interface GeographicVisibilityContext {
  mode: GeographicContextMode;
  locationName: string;
  locationType: LocationType;
  country?: string;
  countryCode?: string;
  region?: string;
  lat: number;
  lon: number;
  viewAltitudeKm?: number;
  sequenceId?: number;
}

/**
 * Builds a standardized visibility context from a selected location.
 * Falls back to "GLOBAL" mode when no location is selected.
 */
export function buildGeographicVisibilityContext(
  selectedLocation?: SelectedLocation | null,
  sequenceId?: number
): GeographicVisibilityContext {
  if (!selectedLocation || !isValidCoordinate(selectedLocation.lat, selectedLocation.lon)) {
    return {
      mode: "GLOBAL",
      locationName: "",
      locationType: "point",
      lat: 0,
      lon: 0,
      sequenceId,
    };
  }

  const type = selectedLocation.type || "city";
  let mode: GeographicContextMode = "CITY";
  if (type === "country") mode = "COUNTRY";
  else if (type === "region") mode = "REGION";
  else if (type === "city") mode = "CITY";
  else if (type === "town") mode = "TOWN";
  else if (type === "settlement" || type === "point") mode = "SETTLEMENT";

  return {
    mode,
    locationName: selectedLocation.name,
    locationType: type,
    country: selectedLocation.country,
    countryCode: selectedLocation.countryCode,
    region: selectedLocation.region || selectedLocation.admin1,
    lat: selectedLocation.lat,
    lon: selectedLocation.lon,
    viewAltitudeKm: selectedLocation.viewAltitudeKm,
    sequenceId,
  };
}

export interface AdaptiveLabelSelectionParams {
  records: AdaptiveGeographicRecord[];
  cameraAltitudeKm: number;
  viewportDimensions?: ViewportDimensions;
  visibleBounds?: BoundingBox;
  centerCoords?: { lat: number; lon: number };
  selectedLocation?: SelectedLocation | null;
  visibilityContext?: GeographicVisibilityContext | null;
  previousLevel?: LabelLevel;
  previousSelectedIds?: Set<string>;
}

export interface AdaptiveLabelSelectionResult {
  level: LabelLevel;
  labels: AdaptiveGeographicRecord[];
  budget: number;
  totalEligible: number;
  contextMode: GeographicContextMode;
  selectedLabel: AdaptiveGeographicRecord | null;
  nearbyContextLabels: AdaptiveGeographicRecord[];
  suppressedLabels: AdaptiveGeographicRecord[];
  showDecorativeCityMarkers: boolean;
}

/**
 * Camera altitude boundaries (in kilometers) defining progressive zoom levels.
 * Level A: Global planetary view (> 9,000 km)
 * Level B: Continental & large region view (4,000 - 9,000 km)
 * Level C: Country & regional state view (1,200 - 4,000 km)
 * Level D: Metropolitan & local district view (350 - 1,200 km)
 * Level E: Close-up settlement view (<= 350 km)
 */
export const ALTITUDE_THRESHOLDS_KM = {
  A_TO_B: 9000,
  B_TO_C: 4000,
  C_TO_D: 1200,
  D_TO_E: 350,
} as const;

/**
 * Hysteresis buffer in kilometers to prevent rapid flickering at threshold boundaries.
 */
const HYSTERESIS_KM = 150;

/**
 * Determines the zoom level from camera altitude above the ellipsoid.
 * Incorporates hysteresis when a previousLevel is provided.
 */
export function getLabelLevelFromAltitude(
  altitudeKm: number,
  previousLevel?: LabelLevel
): LabelLevel {
  const alt = Math.max(0, altitudeKm);

  if (!previousLevel) {
    if (alt > ALTITUDE_THRESHOLDS_KM.A_TO_B) return "A";
    if (alt > ALTITUDE_THRESHOLDS_KM.B_TO_C) return "B";
    if (alt > ALTITUDE_THRESHOLDS_KM.C_TO_D) return "C";
    if (alt > ALTITUDE_THRESHOLDS_KM.D_TO_E) return "D";
    return "E";
  }

  // Apply hysteresis band around threshold boundaries
  switch (previousLevel) {
    case "A":
      return alt <= ALTITUDE_THRESHOLDS_KM.A_TO_B - HYSTERESIS_KM ? "B" : "A";
    case "B":
      if (alt > ALTITUDE_THRESHOLDS_KM.A_TO_B + HYSTERESIS_KM) return "A";
      if (alt <= ALTITUDE_THRESHOLDS_KM.B_TO_C - HYSTERESIS_KM) return "C";
      return "B";
    case "C":
      if (alt > ALTITUDE_THRESHOLDS_KM.B_TO_C + HYSTERESIS_KM) return "B";
      if (alt <= ALTITUDE_THRESHOLDS_KM.C_TO_D - HYSTERESIS_KM) return "D";
      return "C";
    case "D":
      if (alt > ALTITUDE_THRESHOLDS_KM.C_TO_D + HYSTERESIS_KM) return "C";
      if (alt <= ALTITUDE_THRESHOLDS_KM.D_TO_E - HYSTERESIS_KM) return "E";
      return "D";
    case "E":
      return alt > ALTITUDE_THRESHOLDS_KM.D_TO_E + HYSTERESIS_KM ? "D" : "E";
    default:
      return "A";
  }
}

/**
 * Minimum angular distance (in degrees) required between any two visible labels
 * to prevent text collisions at different zoom levels.
 */
export const MIN_SEPARATION_DEGREES: Record<LabelLevel, number> = {
  A: 6.0,
  B: 3.5,
  C: 1.5,
  D: 0.5,
  E: 0.12,
};

/**
 * Base label density budget for a standard desktop viewport (1280x720).
 */
export const BASE_LEVEL_BUDGET: Record<LabelLevel, { min: number; target: number; max: number }> = {
  A: { min: 8, target: 18, max: 28 },
  B: { min: 14, target: 30, max: 48 },
  C: { min: 20, target: 40, max: 65 },
  D: { min: 25, target: 50, max: 80 },
  E: { min: 30, target: 60, max: 95 },
};

/**
 * Restrained label density budgets when a specific geographic context is selected.
 * Suppresses visual clutter while preserving relevant immediate context.
 */
export const FOCUSED_CONTEXT_BUDGET: Record<GeographicContextMode, Record<LabelLevel, number>> = {
  GLOBAL: { A: 18, B: 30, C: 40, D: 50, E: 60 },
  COUNTRY: { A: 10, B: 12, C: 14, D: 16, E: 18 },
  REGION: { A: 6, B: 8, C: 10, D: 10, E: 12 },
  CITY: { A: 4, B: 5, C: 6, D: 6, E: 7 },
  TOWN: { A: 3, B: 4, C: 5, D: 5, E: 6 },
  SETTLEMENT: { A: 2, B: 3, C: 4, D: 4, E: 5 },
};

/**
 * Computes the maximum allowed label count based on current viewport pixel dimensions.
 * Scales down gracefully on mobile viewports to prevent overcrowding.
 */
export function calculateViewportBudget(
  width: number,
  height: number,
  level: LabelLevel
): number {
  const { min, target, max } = BASE_LEVEL_BUDGET[level];
  if (!width || !height || width <= 0 || height <= 0) return target;

  const currentArea = width * height;
  const standardArea = 1280 * 720;
  const ratio = Math.sqrt(currentArea / standardArea);

  const scaled = Math.round(target * ratio);
  return Math.min(max, Math.max(min, scaled));
}

/**
 * Filters geographic records within a bounding box.
 * Correctly handles antimeridian crossing when west > east.
 */
export function filterLabelsByViewport(
  records: AdaptiveGeographicRecord[],
  bounds?: BoundingBox
): AdaptiveGeographicRecord[] {
  if (!bounds) return records;

  const { west, south, east, north } = bounds;

  return records.filter((rec) => {
    if (!isValidCoordinate(rec.lat, rec.lon)) return false;

    // Latitude check
    if (rec.lat < south || rec.lat > north) return false;

    // Longitude check (antimeridian crossing support)
    if (west <= east) {
      return rec.lon >= west && rec.lon <= east;
    } else {
      return rec.lon >= west || rec.lon <= east;
    }
  });
}

/**
 * Hierarchy eligibility lookup: checks whether a record's minLevel allows it
 * to be considered at the current camera level.
 */
const LEVEL_ORDER: Record<LabelLevel, number> = {
  A: 1,
  B: 2,
  C: 3,
  D: 4,
  E: 5,
};

export function isRecordEligibleForLevel(
  recordLevel: LabelLevel,
  currentLevel: LabelLevel
): boolean {
  return LEVEL_ORDER[recordLevel] <= LEVEL_ORDER[currentLevel];
}

/**
 * Computes angular distance (in degrees) between two points on the sphere.
 */
export function angularDistanceDegrees(
  lat1: number,
  lon1: number,
  lat2: number,
  lon2: number
): number {
  const dLat = Math.abs(lat1 - lat2);
  let dLon = Math.abs(lon1 - lon2);
  if (dLon > 180) dLon = 360 - dLon;
  // Pythogorean approximation in degrees (exact enough for spatial collision filtering)
  const avgLatRad = ((lat1 + lat2) / 2) * (Math.PI / 180);
  const x = dLon * Math.cos(avgLatRad);
  const y = dLat;
  return Math.sqrt(x * x + y * y);
}

/**
 * Calculates priority score for a record at a given zoom level.
 */
function scoreRecord(
  rec: AdaptiveGeographicRecord,
  level: LabelLevel,
  centerCoords?: { lat: number; lon: number },
  isPreviouslyRendered?: boolean
): number {
  let score = 0;

  // 1. Hierarchy & Type base scores by level
  switch (level) {
    case "A":
      if (rec.type === "country") score += 120;
      else if (rec.type === "city" && rec.tier === 1) score += 100;
      else score += 50;
      break;

    case "B":
      if (rec.isCapital) score += 130;
      else if (rec.type === "city" && rec.tier === 1) score += 110;
      else if (rec.type === "country") score += 90;
      else if (rec.type === "city") score += 80;
      else score += 40;
      break;

    case "C":
      if (rec.type === "region") score += 120;
      else if (rec.isCapital) score += 115;
      else if (rec.type === "city") score += 100;
      else if (rec.type === "town") score += 70;
      else if (rec.type === "country") score += 40; // Subdued in regional view
      else score += 30;
      break;

    case "D":
      if (rec.type === "town") score += 120;
      else if (rec.type === "city") score += 110;
      else if (rec.type === "region") score += 80;
      else if (rec.type === "settlement") score += 70;
      else score += 20;
      break;

    case "E":
      if (rec.type === "settlement") score += 130;
      else if (rec.type === "town") score += 110;
      else if (rec.type === "city") score += 90;
      else score += 30;
      break;
  }

  // 2. Population contribution (logarithmic scale)
  if (rec.population && rec.population > 0) {
    const popWeight = Math.min(8.0, Math.max(1.0, Math.log10(rec.population)));
    score += popWeight * 4;
  }

  // 3. Proximity to viewport center
  if (centerCoords) {
    const dist = angularDistanceDegrees(rec.lat, rec.lon, centerCoords.lat, centerCoords.lon);
    // Rewards features closer to current gaze point (up to +25 points)
    const proximityBonus = Math.max(0, 25 - dist * 0.5);
    score += proximityBonus;
  }

  // 4. Hysteresis / Stability bonus to prevent visual flickering near thresholds
  if (isPreviouslyRendered) {
    score += 15;
  }

  return score;
}

/**
 * Context-aware eligibility check for geographic candidates.
 * Evaluates candidates against the active geographic visibility context.
 * Suppresses unrelated labels when a specific country, region, city, town, or settlement is selected.
 */
export function isCandidateContextuallyRelevant(
  rec: AdaptiveGeographicRecord,
  context: GeographicVisibilityContext,
  level: LabelLevel
): boolean {
  if (context.mode === "GLOBAL") return true;

  // Exact selected match is always relevant
  const isSelectedMatch =
    (rec.name.toLowerCase() === context.locationName.toLowerCase() &&
      Math.abs(rec.lat - context.lat) < 0.1 &&
      Math.abs(rec.lon - context.lon) < 0.1) ||
    (context.locationType === rec.type &&
      rec.name.toLowerCase() === context.locationName.toLowerCase() &&
      (!context.countryCode || !rec.countryCode || context.countryCode.toUpperCase() === rec.countryCode.toUpperCase()));

  if (isSelectedMatch) return true;

  // Distance from selected location
  const dist = angularDistanceDegrees(rec.lat, rec.lon, context.lat, context.lon);

  // Mode: COUNTRY (e.g. India)
  if (context.mode === "COUNTRY") {
    const isSameCountry =
      (context.countryCode && rec.countryCode && rec.countryCode.toUpperCase() === context.countryCode.toUpperCase()) ||
      (context.country && rec.country && rec.country.toLowerCase() === context.country.toLowerCase()) ||
      (rec.name.toLowerCase() === context.locationName.toLowerCase());

    if (isSameCountry) {
      // Allow regions, cities, towns inside selected country based on zoom level
      if (rec.type === "region" && (level === "B" || level === "C" || level === "D")) return true;
      if (rec.type === "city" && (rec.tier === 1 || rec.isCapital || level === "C" || level === "D" || level === "E")) return true;
      if ((rec.type === "town" || rec.type === "settlement") && (level === "D" || level === "E")) return true;
      return true;
    }

    // Bordering/neighboring sovereign countries visible at continental altitude
    if (rec.type === "country" && (level === "A" || level === "B") && dist < 35.0) {
      return true;
    }

    // All unrelated foreign cities, towns, and settlements are strictly suppressed!
    return false;
  }

  // Mode: REGION (e.g. Maharashtra, California)
  if (context.mode === "REGION") {
    const isSameRegion =
      (context.region && rec.region && rec.region.toLowerCase() === context.region.toLowerCase()) ||
      (context.region && rec.admin1 && rec.admin1.toLowerCase() === context.region.toLowerCase()) ||
      (rec.type === "region" && rec.name.toLowerCase() === context.locationName.toLowerCase());

    if (isSameRegion) return true;

    // Parent country
    if (rec.type === "country" && context.countryCode && rec.countryCode && rec.countryCode.toUpperCase() === context.countryCode.toUpperCase()) {
      return level === "A" || level === "B" || level === "C";
    }

    // Immediate neighboring cities in adjacent regions within 4.5 degrees (~500 km)
    if (dist < 4.5 && (rec.type === "city" || rec.type === "region")) {
      const isSameCountry =
        context.countryCode && rec.countryCode && context.countryCode.toUpperCase() === rec.countryCode.toUpperCase();
      if (isSameCountry) return true;
    }

    return false;
  }

  // Mode: CITY (e.g. Mumbai, Bengaluru)
  if (context.mode === "CITY") {
    // Same-name check: if same name but located far away (different country/state), suppress!
    if (rec.name.toLowerCase() === context.locationName.toLowerCase() && dist > 0.5) {
      return false;
    }

    // Distance thresholds by camera altitude level
    let maxDistDeg = 3.5; // ~380 km default
    if (level === "E") maxDistDeg = 1.5; // ~160 km
    else if (level === "D") maxDistDeg = 3.5; // ~380 km
    else if (level === "C") maxDistDeg = 6.0; // ~650 km
    else if (level === "B" || level === "A") maxDistDeg = 9.0; // ~1,000 km

    if (dist > maxDistDeg) return false;

    // Disambiguation: Must share same country unless very close border city (< 1.2 deg)
    const isSameCountry =
      !context.countryCode ||
      !rec.countryCode ||
      context.countryCode.toUpperCase() === rec.countryCode.toUpperCase();

    if (!isSameCountry && dist > 1.2) {
      return false;
    }

    // In Level D/E, prefer places in same region or immediate neighbors
    if ((level === "D" || level === "E") && rec.type === "settlement" && dist > 1.2) {
      return false;
    }

    return true;
  }

  // Mode: TOWN or SETTLEMENT (e.g. Ziro, Itanagar)
  if (context.mode === "TOWN" || context.mode === "SETTLEMENT") {
    let maxDistDeg = 1.5; // ~160 km
    if (level === "E") maxDistDeg = 0.8; // ~85 km
    else if (level === "D") maxDistDeg = 1.8; // ~200 km
    else if (level === "C") maxDistDeg = 3.5; // ~380 km

    if (dist > maxDistDeg) return false;

    // Parent region
    if (rec.type === "region" && (context.region || context.locationName)) {
      const isParentRegion =
        rec.name.toLowerCase() === context.region?.toLowerCase() ||
        rec.name.toLowerCase() === context.locationName.toLowerCase();
      if (isParentRegion) return true;
    }

    const isSameCountry =
      !context.countryCode ||
      !rec.countryCode ||
      context.countryCode.toUpperCase() === rec.countryCode.toUpperCase();

    return isSameCountry;
  }

  return false;
}

/**
 * Pure, deterministic adaptive label selection policy.
 *
 * Evaluates candidate geographic records against camera altitude, viewport dimensions,
 * visible extents, and spatial collision boundaries. Supports context-aware filtering.
 */
export function selectAdaptiveLabels(
  params: AdaptiveLabelSelectionParams
): AdaptiveLabelSelectionResult {
  const {
    records,
    cameraAltitudeKm,
    viewportDimensions,
    visibleBounds,
    centerCoords,
    selectedLocation,
    visibilityContext,
    previousLevel,
    previousSelectedIds,
  } = params;

  // 1. Determine active hierarchy level
  const level = getLabelLevelFromAltitude(cameraAltitudeKm, previousLevel);

  // 2. Resolve geographic visibility context
  const effectiveContext = visibilityContext
    ? visibilityContext
    : buildGeographicVisibilityContext(selectedLocation);

  // 3. Determine label density budget (restrained budget when focused context is active)
  const budget = effectiveContext.mode !== "GLOBAL"
    ? FOCUSED_CONTEXT_BUDGET[effectiveContext.mode][level]
    : viewportDimensions
    ? calculateViewportBudget(viewportDimensions.width, viewportDimensions.height, level)
    : BASE_LEVEL_BUDGET[level].target;

  // 4. Deduplicate input records by ID or exact coordinates + name
  const seenIds = new Set<string>();
  const seenLocs = new Set<string>();
  const validRecords: AdaptiveGeographicRecord[] = [];

  for (const rec of records) {
    if (!rec || !isValidCoordinate(rec.lat, rec.lon)) continue;
    if (seenIds.has(rec.id)) continue;

    const locKey = `${rec.name.toLowerCase()}:${rec.lat.toFixed(4)}:${rec.lon.toFixed(4)}`;
    if (seenLocs.has(locKey)) continue;

    seenIds.add(rec.id);
    seenLocs.add(locKey);
    validRecords.push(rec);
  }

  // 5. Filter records eligible for current level
  let eligibleRecords = validRecords.filter((rec) =>
    isRecordEligibleForLevel(rec.minLevel, level)
  );

  // 6. Filter by visible bounds if provided
  if (visibleBounds) {
    eligibleRecords = filterLabelsByViewport(eligibleRecords, visibleBounds);
  }

  // 7. Context-aware filtering: When focused context is active, filter out unrelated labels
  if (effectiveContext.mode !== "GLOBAL") {
    eligibleRecords = eligibleRecords.filter((rec) =>
      isCandidateContextuallyRelevant(rec, effectiveContext, level)
    );
  }

  const totalEligible = eligibleRecords.length;

  // 8. Handle selected location: synthesize record if not present, and give inviolable priority
  let selectedRecord: AdaptiveGeographicRecord | null = null;
  const targetLocation =
    selectedLocation && isValidCoordinate(selectedLocation.lat, selectedLocation.lon)
      ? selectedLocation
      : effectiveContext.mode !== "GLOBAL" && isValidCoordinate(effectiveContext.lat, effectiveContext.lon)
      ? {
          id: `ctx-${effectiveContext.locationName.toLowerCase()}-${effectiveContext.lat}-${effectiveContext.lon}`,
          name: effectiveContext.locationName,
          country: effectiveContext.country || "",
          countryCode: effectiveContext.countryCode || "",
          region: effectiveContext.region,
          admin1: effectiveContext.region,
          admin2: undefined,
          lat: effectiveContext.lat,
          lon: effectiveContext.lon,
          type: effectiveContext.locationType,
          population: undefined,
          featureCode: undefined,
        }
      : null;

  if (targetLocation && isValidCoordinate(targetLocation.lat, targetLocation.lon)) {
    const existing = eligibleRecords.find(
      (r) =>
        r.id === targetLocation.id ||
        (r.name.toLowerCase() === targetLocation.name.toLowerCase() &&
          Math.abs(r.lat - targetLocation.lat) < 0.1 &&
          Math.abs(r.lon - targetLocation.lon) < 0.1)
    );

    if (existing) {
      selectedRecord = existing;
    } else {
      selectedRecord = {
        id: targetLocation.id || `selected-${targetLocation.lat}-${targetLocation.lon}`,
        name: targetLocation.name,
        country: targetLocation.country,
        countryCode: targetLocation.countryCode || "",
        region: targetLocation.region || targetLocation.admin1,
        admin1: targetLocation.admin1,
        admin2: targetLocation.admin2,
        lat: targetLocation.lat,
        lon: targetLocation.lon,
        type: targetLocation.type,
        minLevel: "A", // Always eligible
        population: targetLocation.population,
        featureCode: targetLocation.featureCode,
      };
      eligibleRecords.push(selectedRecord);
    }
  }

  // 9. Score and sort candidates
  const scored = eligibleRecords.map((rec) => {
    const isSelected = selectedRecord ? selectedRecord.id === rec.id : false;
    const isPrev = previousSelectedIds ? previousSelectedIds.has(rec.id) : false;

    let score: number;
    if (isSelected) {
      score = 1_000_000; // Inviolable priority for user's selected location
    } else if (effectiveContext.mode !== "GLOBAL") {
      // Proximity to selected location
      const distToSelected = angularDistanceDegrees(rec.lat, rec.lon, effectiveContext.lat, effectiveContext.lon);
      const proximityScore = Math.max(0, 1000 - distToSelected * 100);

      let hierarchyBonus = 0;
      if (effectiveContext.mode === "COUNTRY" && rec.isCapital) hierarchyBonus += 200;
      else if (effectiveContext.mode === "REGION" && rec.type === "city") hierarchyBonus += 150;
      else if (rec.type === "city" && (rec.tier === 1 || rec.isCapital)) hierarchyBonus += 100;

      if (
        effectiveContext.region &&
        (rec.region?.toLowerCase() === effectiveContext.region.toLowerCase() ||
          rec.admin1?.toLowerCase() === effectiveContext.region.toLowerCase())
      ) {
        hierarchyBonus += 150;
      }

      score = proximityScore + hierarchyBonus + (isPrev ? 20 : 0);
    } else {
      score = scoreRecord(rec, level, centerCoords, isPrev);
    }

    return { record: rec, score, isSelected };
  });

  scored.sort((a, b) => b.score - a.score);

  // 10. Spatial collision avoidance and budget fulfillment
  const minSeparation = MIN_SEPARATION_DEGREES[level];
  const selectedList: AdaptiveGeographicRecord[] = [];
  let selectedLabel: AdaptiveGeographicRecord | null = null;
  const nearbyContextLabels: AdaptiveGeographicRecord[] = [];

  for (const item of scored) {
    if (selectedList.length >= budget && !item.isSelected) break;

    // Spatial collision check
    if (!item.isSelected) {
      let collides = false;
      for (const chosen of selectedList) {
        const dist = angularDistanceDegrees(
          item.record.lat,
          item.record.lon,
          chosen.lat,
          chosen.lon
        );
        if (dist < minSeparation) {
          collides = true;
          break;
        }
      }
      if (collides) continue;
    }

    selectedList.push(item.record);
    if (item.isSelected) {
      selectedLabel = item.record;
    } else if (effectiveContext.mode !== "GLOBAL") {
      nearbyContextLabels.push(item.record);
    }
  }

  // Calculate suppressed labels (eligible at this level but excluded due to context or budget)
  const chosenIds = new Set(selectedList.map((r) => r.id));
  const suppressedLabels = validRecords.filter((r) => !chosenIds.has(r.id));

  return {
    level,
    labels: selectedList,
    budget,
    totalEligible,
    contextMode: effectiveContext.mode,
    selectedLabel,
    nearbyContextLabels,
    suppressedLabels,
    showDecorativeCityMarkers: effectiveContext.mode === "GLOBAL",
  };
}

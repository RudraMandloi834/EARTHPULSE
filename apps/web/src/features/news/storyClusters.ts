import type {
  ClusterSummaryDto,
  LocationPrecision,
  PersonalizedArticleDto,
} from "@/lib/api";

export type StoryAccentTone = "cyan" | "violet" | "amber";
export type StoryScope = "CLUSTER" | "LOCAL" | "REGIONAL" | "NATIONAL";

export interface StoryClusterItem {
  id: string;
  title: string;
  canonicalUrl: string;
  publisherName: string;
  publisherDomain: string;
  publishedAt: string | null;
  collectedAt?: string | null;
  primaryCategory: string;
  primaryCategoryDisplayName: string;
  country: string | null;
  countryCode: string | null;
  city: string | null;
  locationPrecision?: LocationPrecision;
  corroborationCount: number;
  factualScore: number;
  isBreaking: boolean;
  clusterId: string | null;
}

export interface StoryCluster {
  id: string;
  backendClusterId: string | null;
  title: string;
  locationName: string;
  scope: StoryScope;
  scopeLabel: string;
  locationPrecision: LocationPrecision;
  country: string | null;
  countryCode: string | null;
  city: string | null;
  primaryCategory: string;
  primaryCategoryDisplayName: string;
  latitude: number;
  longitude: number;
  storyCount: number;
  sourceCount: number;
  importanceScore: number;
  intensityTier: 1 | 2 | 3;
  accentTone: StoryAccentTone;
  isBreaking: boolean;
  evolutionState: string | null;
  corroborationStrength: string;
  latestPublishedAt: string | null;
  latestCollectedAt?: string | null;
  pixelOffsetX: number;
  pixelOffsetY: number;
  articles: StoryClusterItem[];
  /**
   * Set only when this cluster is the representative of a zoom-level aggregate
   * (see aggregateStoryClustersForZoom). The representative keeps its own real
   * coordinates/title/articles; these counts describe the nearby clusters it
   * stands in for at the current zoom. Absent when rendering individually.
   */
  aggregatedClusterCount?: number;
  aggregatedStoryCount?: number;
}

const STOP_WORDS = new Set([
  "the",
  "and",
  "for",
  "with",
  "from",
  "that",
  "this",
  "after",
  "says",
  "near",
  "over",
  "into",
  "about",
  "will",
  "have",
  "more",
  "been",
  "amid",
  "could",
  "would",
  "their",
  "said",
  "reports",
  "report",
  "news",
  "latest",
  "today",
  "update",
]);

/**
 * Validates that latitude/longitude form a finite non-Null-Island globe coordinate.
 */
export function isValidStoryCoordinate(
  lat?: number | null,
  lon?: number | null
): lat is number {
  if (typeof lat !== "number" || typeof lon !== "number") return false;
  if (!Number.isFinite(lat) || !Number.isFinite(lon)) return false;
  if (lat < -90 || lat > 90 || lon < -180 || lon > 180) return false;
  if (Math.abs(lat) < 0.0001 && Math.abs(lon) < 0.0001) return false;
  return true;
}

export function haversineDistanceKm(
  lat1: number,
  lon1: number,
  lat2: number,
  lon2: number
): number {
  const R = 6371;
  const toRad = (d: number) => (d * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const a =
    Math.sin(dLat / 2) * Math.sin(dLat / 2) +
    Math.cos(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
  return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
}

function normalizeUrlKey(url?: string | null): string {
  if (!url) return "";
  return url
    .trim()
    .toLowerCase()
    .replace(/^https?:\/\/(www\.)?/, "")
    .replace(/\/+$/, "");
}

function headlineTokenSet(title?: string | null): Set<string> {
  if (!title) return new Set();
  const tokens = title
    .toLowerCase()
    .replace(/[^a-z0-9\s]/g, " ")
    .split(/\s+/)
    .filter((w) => w.length >= 4 && !STOP_WORDS.has(w));
  return new Set(tokens);
}

function areTitlesDuplicate(a: Set<string>, b: Set<string>): boolean {
  if (a.size < 3 || b.size < 3) return false;
  let hits = 0;
  a.forEach((tok) => {
    if (b.has(tok)) hits++;
  });
  const jaccard = hits / (a.size + b.size - hits);
  return jaccard >= 0.6;
}

function deduplicateItems(items: StoryClusterItem[]): StoryClusterItem[] {
  const seenUrls = new Set<string>();
  const seenTokenSets: Set<string>[] = [];
  const unique: StoryClusterItem[] = [];

  for (const item of items) {
    const urlKey = normalizeUrlKey(item.canonicalUrl);
    if (urlKey && seenUrls.has(urlKey)) {
      continue;
    }
    const tokens = headlineTokenSet(item.title);
    if (seenTokenSets.some((prev) => areTitlesDuplicate(tokens, prev))) {
      continue;
    }
    if (urlKey) seenUrls.add(urlKey);
    if (tokens.size >= 3) seenTokenSets.push(tokens);
    unique.push(item);
  }

  return unique;
}

function toTimestamp(iso?: string | null): number {
  if (!iso) return 0;
  const t = Date.parse(iso);
  return Number.isFinite(t) ? t : 0;
}

function itemsNewestCollected(items: readonly StoryClusterItem[]): string | null {
  let best: string | null = null;
  let bestMs = 0;
  for (const item of items) {
    const ms = toTimestamp(item.collectedAt);
    if (ms > bestMs) {
      bestMs = ms;
      best = item.collectedAt ?? null;
    }
  }
  return best;
}

/** Categories treated as emergencies/significant developments for marker color. */
const EMERGENCY_MARKER_CATEGORIES = new Set(["DISASTERS_ACCIDENTS", "CRIME_PUBLIC_SAFETY"]);

/** Categories treated as regional/political/social stories for marker color. */
const POLITICAL_SOCIAL_MARKER_CATEGORIES = new Set([
  "POLITICS_GOVERNMENT",
  "GEOPOLITICS_DEFENSE",
]);

/**
 * Deterministic marker classification (never random):
 * - Orange ("amber" tone): high-priority emergencies and significant developments —
 *   breaking, ESCALATING impact clusters, impactScore >= 70, or emergency categories
 *   (disasters/accidents, crime/public safety).
 * - Purple ("violet" tone): regional, political, and social stories — political/
 *   geopolitical categories, regional-scope stories, multi-source corroborated or
 *   backend-tracked developing stories.
 * - Blue ("cyan" tone): the documented fallback for general trending news and any
 *   uncategorized story that meets none of the above.
 */
export function classifyStoryMarkerTone(params: {
  primaryCategory?: string | null;
  isRegional?: boolean;
  isBreaking: boolean;
  evolutionState?: string | null;
  impactScore?: number | null;
  corroborationCount: number;
  hasBackendCluster: boolean;
}): StoryAccentTone {
  const category = (params.primaryCategory || "").trim().toUpperCase();
  if (
    params.isBreaking ||
    params.evolutionState === "ESCALATING" ||
    (params.impactScore != null && Number.isFinite(params.impactScore) && params.impactScore >= 70) ||
    EMERGENCY_MARKER_CATEGORIES.has(category)
  ) {
    return "amber";
  }
  if (
    POLITICAL_SOCIAL_MARKER_CATEGORIES.has(category) ||
    params.isRegional ||
    params.corroborationCount >= 2 ||
    params.hasBackendCluster ||
    params.evolutionState === "EMERGING" ||
    params.evolutionState === "STABILIZING"
  ) {
    return "violet";
  }
  return "cyan";
}

function resolveAccentAndTier(params: {
  isBreaking: boolean;
  primaryCategory?: string | null;
  isRegional?: boolean;
  evolutionState?: string | null;
  impactScore?: number | null;
  corroborationCount: number;
  hasBackendCluster: boolean;
  factualScore: number;
  storyCount?: number;
  latestTimestampMs?: number;
  nowMs?: number;
}): {
  accentTone: StoryAccentTone;
  intensityTier: 1 | 2 | 3;
  importanceScore: number;
} {
  const normalizedImpact =
    params.impactScore != null && Number.isFinite(params.impactScore)
      ? Math.min(1, Math.max(0, params.impactScore / 100))
      : null;

  const corrBoost =
    params.corroborationCount >= 5
      ? 0.24
      : params.corroborationCount >= 3
        ? 0.17
        : params.corroborationCount >= 2
          ? 0.11
          : 0.0;

  const evoBoost =
    params.evolutionState === "ESCALATING"
      ? 0.2
      : params.evolutionState === "EMERGING"
        ? 0.12
        : 0;

  const storyCount = Math.max(1, params.storyCount ?? 1);
  const densityBoost = storyCount >= 6 ? 0.08 : storyCount >= 3 ? 0.04 : 0;

  let recencyBoost = 0;
  if (params.latestTimestampMs && params.latestTimestampMs > 0) {
    const refNow = params.nowMs ?? Date.now();
    const ageHours = Math.max(0, (refNow - params.latestTimestampMs) / 3_600_000);
    if (ageHours <= 6) recencyBoost = 0.1;
    else if (ageHours <= 24) recencyBoost = 0.06;
    else if (ageHours <= 72) recencyBoost = 0.03;
  }

  const baseScore = normalizedImpact ?? Math.min(1, Math.max(0, params.factualScore));
  const importanceScore =
    Math.round(
      Math.min(
        1,
        Math.max(
          0.15,
          baseScore * 0.64 + corrBoost + evoBoost + densityBoost + recencyBoost + (params.isBreaking ? 0.14 : 0)
        )
      ) * 100
    ) / 100;

  const accentTone = classifyStoryMarkerTone({
    primaryCategory: params.primaryCategory,
    isRegional: params.isRegional,
    isBreaking: params.isBreaking,
    evolutionState: params.evolutionState,
    impactScore: params.impactScore,
    corroborationCount: params.corroborationCount,
    hasBackendCluster: params.hasBackendCluster,
  });

  const intensityTier: 1 | 2 | 3 =
    accentTone === "amber" || importanceScore >= 0.7 || params.corroborationCount >= 4
      ? 3
      : accentTone === "violet" || importanceScore >= 0.45 || storyCount >= 3
        ? 2
        : 1;

  return { accentTone, intensityTier, importanceScore };
}

function toClusterItem(article: PersonalizedArticleDto): StoryClusterItem {
  return {
    id: article.id,
    title: article.title,
    canonicalUrl: article.canonicalUrl,
    publisherName: article.publisherName || article.publisherDomain,
    publisherDomain: article.publisherDomain,
    publishedAt: article.publishedAt,
    collectedAt: article.collectedAt ?? null,
    primaryCategory: article.primaryCategory,
    primaryCategoryDisplayName: article.primaryCategoryDisplayName || article.primaryCategory,
    country: article.country,
    countryCode: article.countryCode,
    city: article.city,
    locationPrecision: resolveArticlePrecision(article),
    corroborationCount: Math.max(1, article.corroborationCount || 1),
    factualScore: article.factualScore ?? 0.35,
    isBreaking: Boolean(article.isBreaking),
    clusterId: article.clusterId,
  };
}

export function resolveArticlePrecision(
  article: Pick<
    PersonalizedArticleDto,
    "locationPrecision" | "city" | "stateProvince" | "country" | "countryCode" | "geographicScope" | "latitude" | "longitude"
  >
): LocationPrecision {
  if (article.locationPrecision) return article.locationPrecision;
  if (!isValidStoryCoordinate(article.latitude, article.longitude)) return "UNKNOWN";
  if (article.city?.trim()) return "CITY";
  if (article.stateProvince?.trim() || (article.geographicScope || "").toUpperCase() === "REGIONAL") {
    return "REGION";
  }
  if (article.countryCode?.trim() || article.country?.trim()) {
    return "COUNTRY";
  }
  return "UNKNOWN";
}

/**
 * Separates co-located markers visually using pixel offsets on screen without fabricating geographic coordinates.
 */
function applyColocatedPixelOffsets(clusters: StoryCluster[]): StoryCluster[] {
  const buckets = new Map<string, number>();
  return clusters.map((cluster) => {
    const coordKey = `${cluster.latitude.toFixed(2)}:${cluster.longitude.toFixed(2)}`;
    const idx = buckets.get(coordKey) ?? 0;
    buckets.set(coordKey, idx + 1);
    if (idx === 0) {
      return { ...cluster, pixelOffsetX: 0, pixelOffsetY: 0 };
    }
    const angle = idx * 2.399963229728653; // Golden angle spread
    const radiusPx = 24 + Math.min(idx, 5) * 8;
    return {
      ...cluster,
      pixelOffsetX: Math.round(Math.cos(angle) * radiusPx),
      pixelOffsetY: Math.round(Math.sin(angle) * radiusPx),
    };
  });
}

export interface BuildStoryClustersInput {
  articles: PersonalizedArticleDto[];
  backendClusters?: ClusterSummaryDto[];
  altitudeKm?: number;
}

/**
 * Deterministically aggregates first-party articles and verified intelligence clusters into
 * non-conflating geographic StoryClusters with grounded importance & deduplicated story counts.
 */
export function buildStoryClusters({
  articles,
  backendClusters = [],
  altitudeKm = 18500,
}: BuildStoryClustersInput): StoryCluster[] {
  const rawClusters: StoryCluster[] = [];
  const consumedArticleUrls = new Set<string>();

  // 1. Prioritize grounded backend intelligence clusters when present
  for (const bc of backendClusters) {
    const lat = bc.primaryLocation?.latitude;
    const lon = bc.primaryLocation?.longitude;
    if (typeof lat !== "number" || typeof lon !== "number" || !isValidStoryCoordinate(lat, lon)) {
      continue;
    }

    const matchingArticles = articles
      .filter((a) => a.clusterId && a.clusterId === bc.clusterId)
      .map(toClusterItem);

    for (const ma of matchingArticles) {
      const uk = normalizeUrlKey(ma.canonicalUrl);
      if (uk) consumedArticleUrls.add(uk);
    }

    const dedupedItems = deduplicateItems(
      matchingArticles.length > 0
        ? matchingArticles
        : [
            {
              id: bc.clusterId,
              title: bc.title,
              canonicalUrl: "",
              publisherName: bc.publisherDomains?.[0] || "Corroborated Intelligence",
              publisherDomain: bc.publisherDomains?.[0] || "earthpulse.local",
              publishedAt: bc.lastUpdated || bc.firstObserved,
              primaryCategory: bc.hazardCategory,
              primaryCategoryDisplayName: bc.hazardCategory,
              country: null,
              countryCode: null,
              city: bc.primaryLocation?.name ?? null,
              corroborationCount: Math.max(1, bc.independentPublisherCount || 1),
              factualScore: Math.min(1, Math.max(0.3, (bc.impactScore ?? 45) / 100)),
              isBreaking: Boolean(bc.isBreaking),
              clusterId: bc.clusterId,
            },
          ]
    );

    const uniquePublishers = new Set<string>(
      (bc.publisherDomains ?? []).filter(Boolean)
    );
    dedupedItems.forEach((it) => it.publisherDomain && uniquePublishers.add(it.publisherDomain));

    const latestTs = Math.max(
      toTimestamp(bc.lastUpdated),
      toTimestamp(bc.firstObserved),
      ...dedupedItems.map((it) => toTimestamp(it.publishedAt))
    );

    const { accentTone, intensityTier, importanceScore } = resolveAccentAndTier({
      isBreaking: Boolean(bc.isBreaking),
      primaryCategory: bc.hazardCategory,
      evolutionState: bc.evolutionState,
      impactScore: bc.impactScore,
      corroborationCount: Math.max(bc.independentPublisherCount || 1, uniquePublishers.size),
      hasBackendCluster: true,
      factualScore: (bc.impactScore ?? 50) / 100,
      storyCount: Math.max(dedupedItems.length, bc.articleCount > 0 ? Math.min(dedupedItems.length + 1, bc.articleCount) : dedupedItems.length),
      latestTimestampMs: latestTs,
    });

    const bcLatestCollected = itemsNewestCollected(dedupedItems);
    const bcPrecision: LocationPrecision =
      matchingArticles[0]?.locationPrecision && matchingArticles[0].locationPrecision !== "UNKNOWN"
        ? matchingArticles[0].locationPrecision
        : bc.primaryLocation?.name
          ? "CITY"
          : "REGION";

    rawClusters.push({
      id: `cluster:${bc.clusterId}`,
      backendClusterId: bc.clusterId,
      title: bc.title,
      locationName:
        bc.primaryLocation?.name ||
        matchingArticles[0]?.city ||
        matchingArticles[0]?.country ||
        "Tracked Region",
      scope: "CLUSTER",
      scopeLabel: "Intelligence Cluster",
      locationPrecision: bcPrecision,
      country: matchingArticles[0]?.country ?? null,
      countryCode: matchingArticles[0]?.countryCode ?? null,
      city: bc.primaryLocation?.name ?? matchingArticles[0]?.city ?? null,
      primaryCategory: bc.hazardCategory,
      primaryCategoryDisplayName: bc.hazardCategory,
      latitude: lat,
      longitude: lon,
      storyCount: Math.max(dedupedItems.length, bc.articleCount > 0 && dedupedItems.length === 1 ? 1 : dedupedItems.length),
      sourceCount: Math.max(1, uniquePublishers.size),
      importanceScore,
      intensityTier,
      accentTone,
      isBreaking: Boolean(bc.isBreaking),
      evolutionState: bc.evolutionState ?? null,
      corroborationStrength: bc.corroborationStrength || "DEVELOPING",
      latestPublishedAt: bc.lastUpdated || bc.firstObserved || null,
      latestCollectedAt: bcLatestCollected,
      pixelOffsetX: 0,
      pixelOffsetY: 0,
      articles: dedupedItems,
    });
  }

  // 2. Group remaining articles without backend cluster assignment carefully:
  //    - LOCAL / REGIONAL spatial clustering within adaptive proximity radius
  //    - NATIONAL stories grouped separately by (countryCode + primaryCategory) so we NEVER treat an entire nation as one incident
  const localGroups: Array<{
    latSum: number;
    lonSum: number;
    count: number;
    scope: "LOCAL" | "REGIONAL";
    locationName: string;
    country: string | null;
    countryCode: string | null;
    city: string | null;
    articles: PersonalizedArticleDto[];
  }> = [];

  const nationalTopicBuckets = new Map<string, PersonalizedArticleDto[]>();
  const localRadiusKm = altitudeKm <= 1000 ? 35 : altitudeKm <= 5000 ? 75 : 120;

  for (const article of articles) {
    const lat = article.latitude;
    const lon = article.longitude;
    if (typeof lat !== "number" || typeof lon !== "number" || !isValidStoryCoordinate(lat, lon)) {
      continue;
    }
    const precision = resolveArticlePrecision(article);
    if (precision === "UNKNOWN") continue;
    const urlKey = normalizeUrlKey(article.canonicalUrl);
    if (urlKey && consumedArticleUrls.has(urlKey)) continue;

    const hasSpecificLocality =
      precision === "CITY" ||
      precision === "REGION" ||
      article.geographicScope === "LOCAL" ||
      article.geographicScope === "REGIONAL" ||
      Boolean(article.city) ||
      Boolean(article.stateProvince);

    if (!hasSpecificLocality) {
      const countryKey = (article.countryCode || article.country || "GLOBAL").toUpperCase();
      const catKey = (article.primaryCategory || "GENERAL_NEWS").toUpperCase();
      const key = `${countryKey}::${catKey}`;
      const existing = nationalTopicBuckets.get(key) ?? [];
      existing.push(article);
      nationalTopicBuckets.set(key, existing);
      continue;
    }

    let matchedGroup: (typeof localGroups)[number] | null = null;
    for (const grp of localGroups) {
      const centerLat = grp.latSum / grp.count;
      const centerLon = grp.lonSum / grp.count;
      if (haversineDistanceKm(centerLat, centerLon, lat, lon) <= localRadiusKm) {
        matchedGroup = grp;
        break;
      }
    }

    if (matchedGroup) {
      matchedGroup.latSum += lat;
      matchedGroup.lonSum += lon;
      matchedGroup.count += 1;
      matchedGroup.articles.push(article);
      if (!matchedGroup.city && article.city) {
        matchedGroup.city = article.city;
        matchedGroup.scope = "LOCAL";
        matchedGroup.locationName = article.country
          ? `${article.city}, ${article.country}`
          : article.city;
      }
    } else {
      const locLabel = article.city
        ? article.country
          ? `${article.city}, ${article.country}`
          : article.city
        : article.stateProvince
          ? article.country
            ? `${article.stateProvince}, ${article.country}`
            : article.stateProvince
          : article.country || "Regional Focus";

      localGroups.push({
        latSum: lat,
        lonSum: lon,
        count: 1,
        scope: article.city || article.geographicScope === "LOCAL" ? "LOCAL" : "REGIONAL",
        locationName: locLabel,
        country: article.country,
        countryCode: article.countryCode,
        city: article.city,
        articles: [article],
      });
    }
  }

  const finalizeGroupToCluster = (
    id: string,
    lat: number,
    lon: number,
    scope: StoryScope,
    scopeLabel: string,
    locationName: string,
    groupArticles: PersonalizedArticleDto[]
  ): StoryCluster => {
    const sortedInput = [...groupArticles].sort((a, b) => {
      const scoreDiff = (b.factualScore ?? 0) - (a.factualScore ?? 0);
      if (Math.abs(scoreDiff) > 0.02) return scoreDiff;
      return toTimestamp(b.publishedAt) - toTimestamp(a.publishedAt);
    });

    const items = deduplicateItems(sortedInput.map(toClusterItem));
    const lead = items[0] ?? toClusterItem(sortedInput[0]!);
    const publishers = new Set<string>(items.map((i) => i.publisherDomain).filter(Boolean));

    const maxCorr = Math.max(...items.map((i) => i.corroborationCount), publishers.size >= 2 && scope !== "NATIONAL" ? publishers.size : 1);
    const anyBreaking = items.some((i) => i.isBreaking);
    const topFactual = Math.max(...items.map((i) => i.factualScore));

    const latestPublishedAt = items.reduce<string | null>(
      (latest, cur) =>
        toTimestamp(cur.publishedAt) > toTimestamp(latest) ? cur.publishedAt : latest,
      lead.publishedAt
    );

    const { accentTone, intensityTier, importanceScore } = resolveAccentAndTier({
      isBreaking: anyBreaking,
      primaryCategory: lead.primaryCategory,
      isRegional: scope === "REGIONAL" || scope === "NATIONAL",
      evolutionState: sortedInput[0]?.clusterEvolutionState,
      impactScore: sortedInput[0]?.eventImpactScore,
      corroborationCount: maxCorr,
      hasBackendCluster: Boolean(lead.clusterId),
      factualScore: topFactual,
      storyCount: items.length,
      latestTimestampMs: toTimestamp(latestPublishedAt),
    });

    const latestCollectedAt = itemsNewestCollected(items);

    const clusterPrecision: LocationPrecision =
      scope === "LOCAL"
        ? "CITY"
        : scope === "REGIONAL"
          ? "REGION"
          : scope === "NATIONAL"
            ? "COUNTRY"
            : lead.locationPrecision ?? "UNKNOWN";

    return {
      id,
      backendClusterId: lead.clusterId ?? null,
      title: lead.title,
      locationName,
      scope,
      scopeLabel,
      locationPrecision: clusterPrecision,
      country: lead.country,
      countryCode: lead.countryCode,
      city: lead.city,
      primaryCategory: lead.primaryCategory,
      primaryCategoryDisplayName: lead.primaryCategoryDisplayName,
      latitude: lat,
      longitude: lon,
      storyCount: items.length,
      sourceCount: Math.max(1, publishers.size),
      importanceScore,
      intensityTier,
      accentTone,
      isBreaking: anyBreaking,
      evolutionState: sortedInput[0]?.clusterEvolutionState ?? null,
      corroborationStrength:
        maxCorr >= 3 ? "MODERATE" : maxCorr >= 2 ? "DEVELOPING" : "SINGLE_SOURCE",
      latestPublishedAt,
      latestCollectedAt,
      pixelOffsetX: 0,
      pixelOffsetY: 0,
      articles: items,
    };
  };

  for (const grp of localGroups) {
    const lat = grp.latSum / grp.count;
    const lon = grp.lonSum / grp.count;
    const keyPart = `${grp.locationName.toLowerCase().replace(/[^a-z0-9]+/g, "-")}-${lat.toFixed(1)}-${lon.toFixed(1)}`;
    rawClusters.push(
      finalizeGroupToCluster(
        `geo:${keyPart}`,
        lat,
        lon,
        grp.scope,
        grp.scope === "LOCAL" ? "City Coverage" : "Regional Focus",
        grp.locationName,
        grp.articles
      )
    );
  }

  for (const [key, bucketArticles] of Array.from(nationalTopicBuckets.entries())) {
    const anchor = bucketArticles[0];
    const anchorLat = anchor?.latitude;
    const anchorLon = anchor?.longitude;
    if (
      !anchor ||
      typeof anchorLat !== "number" ||
      typeof anchorLon !== "number" ||
      !isValidStoryCoordinate(anchorLat, anchorLon)
    ) {
      continue;
    }
    const catDisplay = anchor.primaryCategoryDisplayName || anchor.primaryCategory;
    const countryLabel = anchor.country || anchor.countryCode || "Global";
    rawClusters.push(
      finalizeGroupToCluster(
        `nat:${key}`,
        anchorLat,
        anchorLon,
        "NATIONAL",
        "National Topic Hub",
        `${countryLabel} · ${catDisplay}`,
        bucketArticles
      )
    );
  }

  // Sort globally highest importance first cleanly
  rawClusters.sort((a, b) => {
    if (b.importanceScore !== a.importanceScore) return b.importanceScore - a.importanceScore;
    if (b.sourceCount !== a.sourceCount) return b.sourceCount - a.sourceCount;
    return toTimestamp(b.latestPublishedAt) - toTimestamp(a.latestPublishedAt);
  });

  return applyColocatedPixelOffsets(rawClusters);
}

export type WorldRegion =
  | "NORTH_AMERICA"
  | "SOUTH_AMERICA"
  | "EUROPE"
  | "AFRICA"
  | "MIDDLE_EAST"
  | "SOUTH_ASIA"
  | "EAST_ASIA"
  | "SOUTHEAST_ASIA"
  | "OCEANIA"
  | "OTHER";

const COUNTRY_TO_REGION: Record<string, WorldRegion> = {
  US: "NORTH_AMERICA",
  CA: "NORTH_AMERICA",
  MX: "NORTH_AMERICA",
  CU: "NORTH_AMERICA",
  DO: "NORTH_AMERICA",
  GT: "NORTH_AMERICA",
  CR: "NORTH_AMERICA",
  PA: "NORTH_AMERICA",
  BR: "SOUTH_AMERICA",
  AR: "SOUTH_AMERICA",
  CL: "SOUTH_AMERICA",
  CO: "SOUTH_AMERICA",
  PE: "SOUTH_AMERICA",
  VE: "SOUTH_AMERICA",
  EC: "SOUTH_AMERICA",
  BO: "SOUTH_AMERICA",
  PY: "SOUTH_AMERICA",
  UY: "SOUTH_AMERICA",
  GB: "EUROPE",
  UK: "EUROPE",
  FR: "EUROPE",
  DE: "EUROPE",
  IT: "EUROPE",
  ES: "EUROPE",
  PT: "EUROPE",
  NL: "EUROPE",
  BE: "EUROPE",
  CH: "EUROPE",
  AT: "EUROPE",
  PL: "EUROPE",
  SE: "EUROPE",
  NO: "EUROPE",
  FI: "EUROPE",
  DK: "EUROPE",
  IE: "EUROPE",
  GR: "EUROPE",
  CZ: "EUROPE",
  RO: "EUROPE",
  HU: "EUROPE",
  UA: "EUROPE",
  ZA: "AFRICA",
  NG: "AFRICA",
  EG: "AFRICA",
  KE: "AFRICA",
  ET: "AFRICA",
  GH: "AFRICA",
  TZ: "AFRICA",
  MA: "AFRICA",
  DZ: "AFRICA",
  TN: "AFRICA",
  UG: "AFRICA",
  SD: "AFRICA",
  AO: "AFRICA",
  MZ: "AFRICA",
  ZM: "AFRICA",
  ZW: "AFRICA",
  SN: "AFRICA",
  CI: "AFRICA",
  CM: "AFRICA",
  CD: "AFRICA",
  IR: "MIDDLE_EAST",
  SA: "MIDDLE_EAST",
  AE: "MIDDLE_EAST",
  IL: "MIDDLE_EAST",
  TR: "MIDDLE_EAST",
  IQ: "MIDDLE_EAST",
  SY: "MIDDLE_EAST",
  JO: "MIDDLE_EAST",
  LB: "MIDDLE_EAST",
  OM: "MIDDLE_EAST",
  QA: "MIDDLE_EAST",
  KW: "MIDDLE_EAST",
  BH: "MIDDLE_EAST",
  YE: "MIDDLE_EAST",
  PS: "MIDDLE_EAST",
  IN: "SOUTH_ASIA",
  PK: "SOUTH_ASIA",
  BD: "SOUTH_ASIA",
  LK: "SOUTH_ASIA",
  NP: "SOUTH_ASIA",
  AF: "SOUTH_ASIA",
  BT: "SOUTH_ASIA",
  MV: "SOUTH_ASIA",
  CN: "EAST_ASIA",
  JP: "EAST_ASIA",
  KR: "EAST_ASIA",
  TW: "EAST_ASIA",
  KP: "EAST_ASIA",
  MN: "EAST_ASIA",
  HK: "EAST_ASIA",
  MO: "EAST_ASIA",
  ID: "SOUTHEAST_ASIA",
  SG: "SOUTHEAST_ASIA",
  MY: "SOUTHEAST_ASIA",
  TH: "SOUTHEAST_ASIA",
  VN: "SOUTHEAST_ASIA",
  PH: "SOUTHEAST_ASIA",
  MM: "SOUTHEAST_ASIA",
  KH: "SOUTHEAST_ASIA",
  LA: "SOUTHEAST_ASIA",
  BN: "SOUTHEAST_ASIA",
  AU: "OCEANIA",
  NZ: "OCEANIA",
  FJ: "OCEANIA",
  PG: "OCEANIA",
  WS: "OCEANIA",
};

/**
 * Classifies a valid-coordinate cluster into one of the world regions strictly using
 * trusted country code or real WGS84 geographic boundaries (never fabricating locations).
 */
export function classifyWorldRegion(
  cluster: Pick<StoryCluster, "countryCode" | "latitude" | "longitude">
): WorldRegion {
  const code = cluster.countryCode?.trim().toUpperCase();
  if (code && COUNTRY_TO_REGION[code]) {
    return COUNTRY_TO_REGION[code]!;
  }
  const { latitude: lat, longitude: lon } = cluster;
  if (lat >= 15 && lon >= -170 && lon <= -50) return "NORTH_AMERICA";
  if (lat >= -60 && lat < 15 && lon >= -90 && lon <= -30) return "SOUTH_AMERICA";
  if (lat >= 12 && lat <= 42 && lon >= 32 && lon <= 63) return "MIDDLE_EAST";
  if (lat >= 35 && lat <= 72 && lon >= -25 && lon < 60) return "EUROPE";
  if (lat >= -36 && lat < 35 && lon >= -20 && lon <= 52) return "AFRICA";
  if (lat >= 5 && lat <= 38 && lon > 63 && lon <= 95) return "SOUTH_ASIA";
  if (lat >= -12 && lat < 22 && lon > 92 && lon <= 145) return "SOUTHEAST_ASIA";
  if (lat >= 20 && lat <= 55 && lon > 95 && lon <= 150) return "EAST_ASIA";
  if (lat < -10 && (lon >= 110 || lon <= -150)) return "OCEANIA";
  return "OTHER";
}

/**
 * Altitude-aware spatial cell size (in degrees) used to merge nearby markers into a single
 * representative. Returns null at city zoom so individual dots are progressively revealed.
 * Country-precision clusters are always grouped per country (see aggregateStoryClustersForZoom)
 * regardless of zoom, because they share one verified national coordinate.
 */
export function resolveAggregationCellDeg(altitudeKm: number): number | null {
  if (!Number.isFinite(altitudeKm) || altitudeKm <= 0) return null;
  if (altitudeKm > 5000) return 8;
  if (altitudeKm > 1000) return 3;
  return null;
}

/**
 * Collapses nearby StoryClusters into real representatives so a globe-wide view stays readable
 * without hiding entire continents or fabricating coordinates:
 * - Only groups co-located clusters; the representative keeps its own verified coordinates,
 *   headline, category, and articles (clicking it opens that real story card).
 * - Country-precision clusters are never merged with city/region markers, so a national story
 *   is never displayed at an unrelated city. They collapse to one marker per country.
 * - `aggregatedClusterCount` / `aggregatedStoryCount` describe how many nearby clusters the
 *   representative stands in for at the current zoom; zooming in removes the aggregation.
 * - The currently selected cluster is always preserved as its own marker.
 */
export function aggregateStoryClustersForZoom(
  clusters: StoryCluster[],
  altitudeKm: number = 18500,
  selectedClusterId?: string | null
): StoryCluster[] {
  if (clusters.length <= 1) return clusters;

  const cellDeg = resolveAggregationCellDeg(altitudeKm);
  const groups = new Map<string, StoryCluster[]>();

  for (const cluster of clusters) {
    const precision = (cluster.locationPrecision || "UNKNOWN").toUpperCase();
    let key: string;

    if (selectedClusterId && cluster.id === selectedClusterId) {
      key = `selected:${cluster.id}`;
    } else if (precision === "COUNTRY") {
      const countryKey = (
        cluster.countryCode ||
        cluster.country ||
        `${cluster.latitude.toFixed(2)}:${cluster.longitude.toFixed(2)}`
      ).toUpperCase();
      key = `country:${countryKey}`;
    } else if (cellDeg != null) {
      const cellLat = Math.floor(cluster.latitude / cellDeg);
      const cellLon = Math.floor(cluster.longitude / cellDeg);
      key = `cell:${cellLat}:${cellLon}`;
    } else {
      key = `id:${cluster.id}`;
    }

    const existing = groups.get(key);
    if (existing) existing.push(cluster);
    else groups.set(key, [cluster]);
  }

  const representatives: StoryCluster[] = [];
  for (const group of groups.values()) {
    if (group.length === 1) {
      representatives.push(group[0]!);
      continue;
    }

    const representative = [...group].sort((a, b) => {
      if (b.importanceScore !== a.importanceScore) return b.importanceScore - a.importanceScore;
      if (b.sourceCount !== a.sourceCount) return b.sourceCount - a.sourceCount;
      return toTimestamp(b.latestPublishedAt) - toTimestamp(a.latestPublishedAt);
    })[0]!;

    representatives.push({
      ...representative,
      aggregatedClusterCount: group.length,
      aggregatedStoryCount: group.reduce((sum, c) => sum + Math.max(1, c.storyCount), 0),
    });
  }

  representatives.sort((a, b) => {
    if (b.importanceScore !== a.importanceScore) return b.importanceScore - a.importanceScore;
    if (b.sourceCount !== a.sourceCount) return b.sourceCount - a.sourceCount;
    return toTimestamp(b.latestPublishedAt) - toTimestamp(a.latestPublishedAt);
  });

  return representatives;
}

export const GLOBAL_CLUSTER_CAP = 40;
export const CONTINENTAL_CLUSTER_CAP = 56;
export const CITY_CLUSTER_CAP = 72;

/**
 * Applies altitude-aware density limits with round-robin regional balancing at global and
 * continental zoom so dense activity in one country never hides entire continents, while
 * city zoom unlocks granular individual story clusters.
 */
export function selectVisibleStoryClusters(
  clusters: StoryCluster[],
  altitudeKm: number = 18500,
  selectedClusterId?: string | null
): StoryCluster[] {
  if (clusters.length === 0) return [];

  const ensureSelectedRetained = (visible: StoryCluster[], maxCap: number): StoryCluster[] => {
    if (!selectedClusterId) return visible;
    if (visible.some((c) => c.id === selectedClusterId)) return visible;
    const selected = clusters.find((c) => c.id === selectedClusterId);
    if (!selected) return visible;
    if (visible.length >= maxCap && visible.length > 0) {
      return [...visible.slice(0, maxCap - 1), selected];
    }
    return [...visible, selected];
  };

  if (altitudeKm <= 1000) {
    return ensureSelectedRetained(clusters.slice(0, CITY_CLUSTER_CAP), CITY_CLUSTER_CAP);
  }

  const isGlobalZoom = altitudeKm > 5000;
  const maxCap = isGlobalZoom ? GLOBAL_CLUSTER_CAP : CONTINENTAL_CLUSTER_CAP;
  const maxPerCountry = isGlobalZoom ? 4 : 8;
  const maxNationalPerCountry = isGlobalZoom ? 2 : 3;
  const regionalSeedRounds = isGlobalZoom ? 2 : 3;

  const selected: StoryCluster[] = [];
  const selectedIds = new Set<string>();
  const countryTotalCounts = new Map<string, number>();
  const countryNationalCounts = new Map<string, number>();

  const trySelect = (cluster: StoryCluster, ignoreCountryCap = false): boolean => {
    if (selected.length >= maxCap || selectedIds.has(cluster.id)) return false;

    const cKey = (cluster.countryCode || cluster.country || "GLOBAL").toUpperCase();
    const isSelected = cluster.id === selectedClusterId;

    if (!isSelected && !ignoreCountryCap && cKey !== "GLOBAL") {
      if ((countryTotalCounts.get(cKey) ?? 0) >= maxPerCountry) {
        return false;
      }
    }
    if (!isSelected && cluster.scope === "NATIONAL" && cKey !== "GLOBAL") {
      if ((countryNationalCounts.get(cKey) ?? 0) >= maxNationalPerCountry) {
        return false;
      }
    }

    selected.push(cluster);
    selectedIds.add(cluster.id);
    countryTotalCounts.set(cKey, (countryTotalCounts.get(cKey) ?? 0) + 1);
    if (cluster.scope === "NATIONAL") {
      countryNationalCounts.set(cKey, (countryNationalCounts.get(cKey) ?? 0) + 1);
    }
    return true;
  };

  // Pass 1: Round-robin across every populated world region so no continent is starved
  const byRegion = new Map<WorldRegion, StoryCluster[]>();
  for (const cluster of clusters) {
    const region = classifyWorldRegion(cluster);
    const list = byRegion.get(region) ?? [];
    list.push(cluster);
    byRegion.set(region, list);
  }

  const activeRegions = Array.from(byRegion.keys());
  for (let round = 0; round < regionalSeedRounds && selected.length < maxCap; round++) {
    for (const region of activeRegions) {
      if (selected.length >= maxCap) break;
      const pool = byRegion.get(region) ?? [];
      for (const candidate of pool) {
        if (trySelect(candidate, false)) {
          break;
        }
      }
    }
  }

  // Pass 2: Fill remaining capacity globally by importance while keeping per-country balance
  for (const cluster of clusters) {
    if (selected.length >= maxCap) break;
    trySelect(cluster, false);
  }

  // Pass 3: If cap still has spare slots because every active cluster belongs to a single country, fill cleanly
  if (selected.length < Math.min(maxCap, clusters.length)) {
    for (const cluster of clusters) {
      if (selected.length >= maxCap) break;
      trySelect(cluster, true);
    }
  }

  return ensureSelectedRetained(selected, maxCap);
}

/**
 * Globe glows may represent any verified precision level: city, region, or country.
 * Country-level articles are plotted at their verified national coordinate (never at an
 * unrelated city). Null, out-of-bounds, and Null Island coordinates remain excluded, and
 * unknown precision is omitted rather than pinned at an arbitrary anchor.
 */
export function isStoryGlowEligible(
  cluster: Pick<StoryCluster, "locationPrecision" | "latitude" | "longitude">
): boolean {
  const precision = (cluster.locationPrecision || "UNKNOWN").toUpperCase();
  if (precision !== "CITY" && precision !== "REGION" && precision !== "COUNTRY") return false;
  return isValidStoryCoordinate(cluster.latitude, cluster.longitude);
}

/**
 * Density-capped glow set for the globe. Nearby clusters are first aggregated into real
 * representatives (zoom-aware) so broad worldwide coverage fits without overlap, then the
 * regional round-robin cap is applied. Selected clusters are only retained when they have
 * sufficient geographic precision; low-confidence selections stay closed.
 */
export function selectGlowStoryClusters(
  clusters: StoryCluster[],
  altitudeKm: number = 18500,
  selectedClusterId?: string | null
): StoryCluster[] {
  const eligible = clusters.filter(isStoryGlowEligible);
  const aggregated = aggregateStoryClustersForZoom(eligible, altitudeKm, selectedClusterId);
  return selectVisibleStoryClusters(aggregated, altitudeKm, selectedClusterId);
}

/**
 * Checks whether two StoryCluster snapshots represent the same cluster content, order, and metadata
 * so unchanged refreshes preserve object identity without triggering unnecessary re-renders.
 */
export function areStoryClustersEquivalent(a: StoryCluster, b: StoryCluster): boolean {
  if (a === b) return true;
  if (
    a.id !== b.id ||
    a.title !== b.title ||
    a.storyCount !== b.storyCount ||
    a.sourceCount !== b.sourceCount ||
    a.aggregatedClusterCount !== b.aggregatedClusterCount ||
    a.aggregatedStoryCount !== b.aggregatedStoryCount ||
    a.accentTone !== b.accentTone ||
    a.latestPublishedAt !== b.latestPublishedAt ||
    Math.abs(a.latitude - b.latitude) > 0.0001 ||
    Math.abs(a.longitude - b.longitude) > 0.0001 ||
    a.articles.length !== b.articles.length
  ) {
    return false;
  }

  for (let i = 0; i < a.articles.length; i++) {
    const left = a.articles[i];
    const right = b.articles[i];
    if (!left || !right || left.id !== right.id || left.canonicalUrl !== right.canonicalUrl) {
      return false;
    }
  }

  return true;
}

/**
 * Resolves the stable carousel article index across cluster refreshes by following the active
 * article's ID or canonical URL, clamping safely when that item is removed.
 */
export function resolveStoryArticleIndex(
  articles: StoryClusterItem[],
  activeArticleKey: string | null,
  currentIndex: number
): number {
  if (articles.length === 0) return 0;
  if (activeArticleKey) {
    const matchedIdx = articles.findIndex(
      (item) => (item.id && item.id === activeArticleKey) || item.canonicalUrl === activeArticleKey
    );
    if (matchedIdx >= 0) return matchedIdx;
  }
  return Math.max(0, Math.min(currentIndex, articles.length - 1));
}

/**
 * Reconciles a previously selected cluster against updated clusters so filter/timeline changes
 * update live counts seamlessly without identity drift and dismiss stale selections gracefully.
 */
export function reconcileSelectedStoryCluster(
  selected: StoryCluster | null,
  nextClusters: StoryCluster[]
): StoryCluster | null {
  if (!selected) return null;

  const exact = nextClusters.find((c) => c.id === selected.id);
  if (exact) {
    return areStoryClustersEquivalent(selected, exact) ? selected : exact;
  }

  if (selected.backendClusterId) {
    const byBackend = nextClusters.find((c) => c.backendClusterId === selected.backendClusterId);
    if (byBackend) {
      return areStoryClustersEquivalent(selected, byBackend) ? selected : byBackend;
    }
  }

  // Score candidate clusters by shared article IDs / URLs so zoom-level re-binning keeps the right story open
  const selectedKeys = new Set<string>();
  for (const article of selected.articles) {
    if (article.id) selectedKeys.add(`id:${article.id}`);
    const normUrl = normalizeUrlKey(article.canonicalUrl);
    if (normUrl) selectedKeys.add(`url:${normUrl}`);
  }

  if (selectedKeys.size > 0) {
    let bestCandidate: StoryCluster | null = null;
    let bestOverlap = 0;

    for (const candidate of nextClusters) {
      let overlap = 0;
      for (const article of candidate.articles) {
        if (article.id && selectedKeys.has(`id:${article.id}`)) overlap += 1;
        const normUrl = normalizeUrlKey(article.canonicalUrl);
        if (normUrl && selectedKeys.has(`url:${normUrl}`)) overlap += 1;
      }
      if (overlap > bestOverlap) {
        bestOverlap = overlap;
        bestCandidate = candidate;
      }
    }

    if (bestCandidate && bestOverlap > 0) {
      return areStoryClustersEquivalent(selected, bestCandidate) ? selected : bestCandidate;
    }
  }

  return null;
}

/**
 * Matches an active carousel story to its corresponding globe StoryCluster without mutating camera state.
 */
export function findMatchingClusterForStory(
  story: Pick<PersonalizedArticleDto, "id" | "canonicalUrl" | "clusterId" | "city" | "countryCode"> | null | undefined,
  clusters: readonly StoryCluster[]
): StoryCluster | null {
  if (!story || clusters.length === 0) return null;

  if (story.clusterId) {
    const byBackend = clusters.find((c) => c.backendClusterId === story.clusterId);
    if (byBackend) return byBackend;
  }

  const normUrl = normalizeUrlKey(story.canonicalUrl);
  const byArticle = clusters.find((c) =>
    c.articles.some(
      (a) => (story.id && a.id === story.id) || (normUrl !== "" && normalizeUrlKey(a.canonicalUrl) === normUrl)
    )
  );
  if (byArticle) return byArticle;

  if (story.city) {
    const targetCity = story.city.trim().toLowerCase();
    const byCity = clusters.find((c) => c.city && c.city.trim().toLowerCase() === targetCity);
    if (byCity) return byCity;
  }

  if (story.countryCode) {
    const targetCode = story.countryCode.trim().toUpperCase();
    const byCountry = clusters.find(
      (c) => c.countryCode && c.countryCode.trim().toUpperCase() === targetCode
    );
    if (byCountry) return byCountry;
  }

  return null;
}

/**
 * Matches a clicked globe StoryCluster back to a story in the carousel pool so globe selection syncs cleanly.
 */
export function findMatchingStoryIdForCluster(
  cluster: Pick<StoryCluster, "backendClusterId" | "articles" | "city" | "countryCode"> | null | undefined,
  stories: readonly PersonalizedArticleDto[]
): string | null {
  if (!cluster || stories.length === 0) return null;

  if (cluster.backendClusterId) {
    const byCluster = stories.find((s) => s.clusterId === cluster.backendClusterId);
    if (byCluster) return byCluster.id;
  }

  const clusterIds = new Set(cluster.articles.map((a) => a.id).filter(Boolean));
  const clusterUrls = new Set(cluster.articles.map((a) => normalizeUrlKey(a.canonicalUrl)).filter(Boolean));

  const direct = stories.find(
    (s) => clusterIds.has(s.id) || (s.canonicalUrl && clusterUrls.has(normalizeUrlKey(s.canonicalUrl)))
  );
  if (direct) return direct.id;

  if (cluster.city) {
    const targetCity = cluster.city.trim().toLowerCase();
    const byCity = stories.find((s) => s.city && s.city.trim().toLowerCase() === targetCity);
    if (byCity) return byCity.id;
  }

  if (cluster.countryCode) {
    const targetCode = cluster.countryCode.trim().toUpperCase();
    const byCountry = stories.find(
      (s) => s.countryCode && s.countryCode.trim().toUpperCase() === targetCode
    );
    if (byCountry) return byCountry.id;
  }

  return null;
}

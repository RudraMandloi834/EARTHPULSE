import type { PersonalizedArticleDto } from "@/lib/api";

export const DEFAULT_MAX_CAROUSEL_STORIES = 25;
/**
 * Background reconciliation cadence for the homepage feed. The server response
 * cache is 15s, so a 30s poll keeps the worst-case "new article" display delay
 * under ~45s without hammering the database (each poll is a sub-millisecond
 * indexed query).
 */
export const HOMEPAGE_POLL_INTERVAL_MS = 30_000;
/**
 * Homepage Top Stories and their globe glows share one strict freshness window.
 * Collection time must never extend this cutoff; only real publisher timestamps count.
 */
export const HOME_STORY_MAX_AGE_MS = 10 * 60 * 60 * 1000;
export const HOME_STORY_WINDOWS = [
  { timeRange: "10h", maxAgeMs: HOME_STORY_MAX_AGE_MS },
  { timeRange: "24h", maxAgeMs: 24 * 60 * 60 * 1000 },
  { timeRange: "48h", maxAgeMs: 48 * 60 * 60 * 1000 },
  { timeRange: "7d", maxAgeMs: 7 * 24 * 60 * 60 * 1000 },
] as const;
export const FUTURE_TIMESTAMP_TOLERANCE_MS = 2 * 60 * 60 * 1000;

const TRACKING_QUERY_PARAMS = new Set([
  "utm_source",
  "utm_medium",
  "utm_campaign",
  "utm_term",
  "utm_content",
  "fbclid",
  "gclid",
  "mc_cid",
  "mc_eid",
  "ref",
  "source",
  "igshid",
]);

const KNOWN_WIRE_PREFIXES = [
  "reuters:",
  "reuters -",
  "pti:",
  "pti -",
  "ani:",
  "ani -",
  "afp:",
  "afp -",
  "ap:",
  "associated press:",
  "bloomberg:",
  "xinhua:",
  "tass:",
  "upi:",
];

const EVENT_STOP_WORDS = new Set([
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
  "what",
  "when",
  "where",
  "which",
  "while",
  "under",
]);

const HIGH_SEVERITY_CATEGORIES = new Set([
  "DISASTERS_ACCIDENTS",
  "GEOPOLITICS_DEFENSE",
  "ENERGY_INFRASTRUCTURE",
  "HEALTH",
  "ENVIRONMENT_CLIMATE",
]);

const CORE_INTELLIGENCE_CATEGORIES = new Set([
  "BANKING_FINANCE",
  "BUSINESS_ECONOMY",
  "POLITICS_GOVERNMENT",
  "TECHNOLOGY_AI",
  "SCIENCE_SPACE",
]);

export interface CarouselRelatedCoverageItem {
  id: string;
  title: string;
  canonicalUrl: string;
  publisherName: string;
  publisherDomain: string;
}

export interface HonestStoryBadge {
  label: "Breaking" | "Major Event" | "Developing";
  tone: "amber" | "violet" | "cyan";
}

export interface EnrichedCarouselArticle extends PersonalizedArticleDto {
  /** Additional verified articles covering the same grouped event */
  relatedCoverage?: CarouselRelatedCoverageItem[];
  /** Grounded importance score derived strictly from observable evidence (not engagement) */
  importanceScore?: number;
  /** Honest editorial classification grounded in event & source metadata */
  editorialBadge?: HonestStoryBadge | null;
}

/**
 * Normalizes a canonical article URL for cross-poll & event deduplication.
 * Strips scheme variations, `www.`, fragments, trailing slashes, and tracking parameters.
 */
export function normalizeCarouselArticleUrl(rawUrl?: string | null): string {
  if (!rawUrl || !rawUrl.trim()) return "";
  const trimmed = rawUrl.trim();
  try {
    const parsed = new URL(trimmed);
    const host = parsed.hostname.toLowerCase().replace(/^www\./, "");
    const pathname = parsed.pathname.replace(/\/+$/, "") || "";
    const keptParams: Array<[string, string]> = [];
    parsed.searchParams.forEach((value, key) => {
      const lowerKey = key.toLowerCase();
      if (!lowerKey.startsWith("utm_") && !TRACKING_QUERY_PARAMS.has(lowerKey)) {
        keptParams.push([lowerKey, value]);
      }
    });
    keptParams.sort((a, b) => a[0].localeCompare(b[0]) || a[1].localeCompare(b[1]));
    const query = keptParams.length > 0 ? `?${new URLSearchParams(keptParams).toString()}` : "";
    return `${host}${pathname}${query}`;
  } catch {
    return trimmed
      .toLowerCase()
      .replace(/^https?:\/\/(www\.)?/, "")
      .replace(/#.*$/, "")
      .replace(/\/+$/, "");
  }
}

export function normalizePublisherKey(domain?: string | null, name?: string | null): string {
  const raw = (domain || name || "").trim().toLowerCase();
  return raw.replace(/^www\./, "");
}

export function isSyndicatedWireTitle(title?: string | null): boolean {
  if (!title || !title.trim()) return false;
  const lower = title.trim().toLowerCase();
  return (
    KNOWN_WIRE_PREFIXES.some((prefix) => lower.startsWith(prefix)) ||
    lower.includes("press trust of india") ||
    lower.includes("asian news international")
  );
}

function isSyndicatedCopy(article: PersonalizedArticleDto): boolean {
  if (isSyndicatedWireTitle(article.title)) return true;
  if (article.provider && article.provider.toLowerCase().includes("syndicat")) return true;
  return false;
}

export function extractEventHeadlineTokens(title?: string | null): Set<string> {
  if (!title || !title.trim()) return new Set();
  const normalized = title
    .toLowerCase()
    .replace(/^(reuters|pti|ani|afp|ap|associated press|bloomberg|xinhua|tass)\s*[:\-–]\s*/i, "")
    .replace(/[^a-z0-9.\s]/g, " ");
  const words = normalized
    .split(/\s+/)
    .map((w) => w.replace(/^\.+|\.+$/g, ""))
    .filter((w) => (w.length >= 4 || /^\d+(\.\d+)?$/.test(w)) && !EVENT_STOP_WORDS.has(w));
  return new Set(words);
}

function hasConflictingNumericTokens(aTokens: Set<string>, bTokens: Set<string>): boolean {
  const numsA = Array.from(aTokens).filter((t) => /^\d+(\.\d+)?$/.test(t));
  const numsB = Array.from(bTokens).filter((t) => /^\d+(\.\d+)?$/.test(t));
  if (numsA.length === 0 || numsB.length === 0) return false;
  const sharedNum = numsA.some((n) => bTokens.has(n));
  return !sharedNum;
}

function areTitlesSameEvent(aTokens: Set<string>, bTokens: Set<string>): boolean {
  if (aTokens.size < 3 || bTokens.size < 3) return false;
  if (hasConflictingNumericTokens(aTokens, bTokens)) return false;
  let overlap = 0;
  aTokens.forEach((tok) => {
    if (bTokens.has(tok)) overlap++;
  });
  if (overlap < 3) return false;
  const jaccard = overlap / (aTokens.size + bTokens.size - overlap);
  const containment = overlap / Math.min(aTokens.size, bTokens.size);
  return jaccard >= 0.45 || (overlap >= 3 && containment >= 0.55);
}

export function getArticleTimestampMs(
  article: Pick<PersonalizedArticleDto, "publishedAt" | "collectedAt">
): number {
  // Recency and ranking use the publisher's publication time only.
  // Falling back to collectedAt would make archive backfills look like breaking news.
  const raw = article.publishedAt;
  if (!raw) return 0;
  const ms = new Date(raw).getTime();
  return Number.isFinite(ms) ? ms : 0;
}

/**
 * Returns a publication timestamp only when the pipeline trusted it.
 * FALLBACK means the backend substituted collectedAt for a missing publisher date.
 */
export function getVerifiedPublishedAtMs(
  article: Pick<PersonalizedArticleDto, "publishedAt" | "collectedAt" | "publishedAtConfidence">
): number {
  const confidence = (article.publishedAtConfidence || "").toUpperCase();
  if (confidence === "FALLBACK" || confidence === "COLLECTED_AT_FALLBACK") return 0;
  return getArticleTimestampMs(article);
}

export function isArticleWithinFreshnessWindow(
  article: Pick<PersonalizedArticleDto, "publishedAt" | "collectedAt" | "publishedAtConfidence">,
  nowMs = Date.now(),
  maxAgeMs = HOME_STORY_MAX_AGE_MS
): boolean {
  const publishedMs = getVerifiedPublishedAtMs(article);
  if (publishedMs <= 0) return false;
  if (publishedMs > nowMs + FUTURE_TIMESTAMP_TOLERANCE_MS) return false;
  return nowMs - publishedMs <= maxAgeMs;
}

/**
 * Filters any article set to the strict homepage freshness window. Missing, invalid,
 * future-dated, fallback, and stale timestamps are all excluded instead of being
 * silently replaced with collection time.
 */
export function filterFreshArticles<T extends Pick<PersonalizedArticleDto, "publishedAt" | "collectedAt" | "publishedAtConfidence">>(
  articles: readonly T[],
  nowMs = Date.now(),
  maxAgeMs = HOME_STORY_MAX_AGE_MS
): T[] {
  return articles.filter((article) => isArticleWithinFreshnessWindow(article, nowMs, maxAgeMs));
}

function isMinorUncorroboratedLocal(
  article: PersonalizedArticleDto,
  effectiveCorroboration: number
): boolean {
  const scope = (article.geographicScope || "").toUpperCase();
  const cat = (article.primaryCategory || "").toUpperCase();
  const impact = article.eventImpactScore ?? 0;
  return (
    scope === "LOCAL" &&
    effectiveCorroboration <= 1 &&
    !article.clusterId &&
    !article.correlatedEvent &&
    !article.isBreaking &&
    impact < 40 &&
    !HIGH_SEVERITY_CATEGORIES.has(cat)
  );
}

export interface RankingPreferenceContext {
  preferredCountryCode?: string | null;
  preferredRegion?: string | null;
  preferredCity?: string | null;
}

/**
 * Deterministic evidence-based editorial importance score (0..1).
 * Uses ONLY observable metadata:
 * - Event importance / severity (correlated events, verified impact score, ESCALATING/BREAKING metadata)
 * - Recency and freshness
 * - Independent credible publisher coverage (non-syndicated domain count)
 * - Publisher reliability score
 * - Verified intelligence category classification
 * - Geographic relevance ONLY when caller supplies explicit user region focus
 *
 * Never fabricates click, view, share, or engagement popularity metrics.
 */
export function computeCarouselImportanceScore(
  article: PersonalizedArticleDto,
  nowMs = Date.now(),
  regionContext?: RankingPreferenceContext
): number {
  const pubMs = getArticleTimestampMs(article);
  const ageHours = pubMs > 0 ? Math.max(0, (nowMs - pubMs) / 3_600_000) : 999;

  // 1. Recency & freshness (0..0.34)
  let recency = 0.01;
  if (ageHours <= 1) recency = 0.34;
  else if (ageHours <= 2) recency = 0.31;
  else if (ageHours <= 4) recency = 0.27;
  else if (ageHours <= 6) recency = 0.24;
  else if (ageHours <= 12) recency = 0.2;
  else if (ageHours <= 24) recency = 0.15;
  else if (ageHours <= 48) recency = 0.1;
  else if (ageHours <= 72) recency = 0.06;
  else if (ageHours <= 168) recency = 0.03;

  // 2. Independent publisher corroboration signal (0.03..0.24)
  const corrCount = Math.max(1, article.corroborationCount ?? 1);
  const corroboration =
    corrCount >= 5
      ? 0.24
      : corrCount === 4
        ? 0.2
        : corrCount === 3
          ? 0.16
          : corrCount === 2
            ? 0.11
            : 0.03;

  // 3. Publisher reliability (0..0.14)
  const rawRel = article.publisherReliabilityScore ?? 60;
  const reliability = Math.min(0.14, Math.max(0, (rawRel / 100) * 0.14));

  // 4. Event severity, verified intelligence category, and grounded breaking/cluster signals (0..0.28)
  const primaryCat = (article.primaryCategory || "").trim().toUpperCase();
  const categorySeverity =
    primaryCat === "DISASTERS_ACCIDENTS"
      ? 0.09
      : primaryCat === "GEOPOLITICS_DEFENSE"
        ? 0.08
        : HIGH_SEVERITY_CATEGORIES.has(primaryCat)
          ? 0.06
          : CORE_INTELLIGENCE_CATEGORIES.has(primaryCat)
            ? 0.03
            : 0.0;

  const impactSignal =
    article.eventImpactScore != null && Number.isFinite(article.eventImpactScore) && article.eventImpactScore > 0
      ? Math.min(0.16, (article.eventImpactScore / 100) * 0.16)
      : article.correlatedEvent?.confidence === "STRONG_MATCH"
        ? 0.14
        : article.correlatedEvent?.confidence === "POSSIBLE_MATCH"
          ? 0.08
          : 0;

  const escalationBonus =
    article.isBreaking === true || article.breakingNewsState === "BREAKING"
      ? 0.1
      : article.clusterEvolutionState === "ESCALATING"
        ? 0.08
        : article.clusterEvolutionState === "EMERGING"
          ? 0.04
          : 0;

  // 5. Prevent minor single-source local stories from crowding out major global/national events
  const minorLocal = isMinorUncorroboratedLocal(article, corrCount);
  const scopeBonus = minorLocal
    ? -0.08
    : corrCount >= 2 ||
        article.clusterId != null ||
        (article.geographicScope || "").toUpperCase() === "NATIONAL"
      ? 0.05
      : 0.02;

  // 6. Optional explicit user geographic relevance
  let geoBoost = 0;
  if (regionContext) {
    if (
      regionContext.preferredCountryCode &&
      article.countryCode &&
      article.countryCode.toUpperCase() === regionContext.preferredCountryCode.toUpperCase()
    ) {
      geoBoost += 0.08;
    }
    if (
      regionContext.preferredCity &&
      article.city &&
      article.city.toLowerCase() === regionContext.preferredCity.toLowerCase()
    ) {
      geoBoost += 0.06;
    } else if (
      regionContext.preferredRegion &&
      article.stateProvince &&
      article.stateProvince.toLowerCase().includes(regionContext.preferredRegion.toLowerCase())
    ) {
      geoBoost += 0.04;
    }
  }

  const rawTotal =
    recency +
    corroboration +
    reliability +
    categorySeverity +
    impactSignal +
    escalationBonus +
    scopeBonus +
    geoBoost;

  return Math.round(Math.min(1, Math.max(0, rawTotal)) * 10_000) / 10_000;
}

/**
 * Determines an honest, grounded badge strictly from real article/event metadata.
 * Never outputs "Breaking" unless supported by metadata, and never fabricates popularity labels.
 */
export function resolveHonestStoryBadge(
  article: PersonalizedArticleDto,
  importanceScore: number
): HonestStoryBadge | null {
  if (article.isBreaking === true || article.breakingNewsState === "BREAKING") {
    return { label: "Breaking", tone: "amber" };
  }
  const corr = article.corroborationCount ?? 1;
  if (
    importanceScore >= 0.65 ||
    (article.eventImpactScore ?? 0) >= 65 ||
    article.correlatedEvent?.confidence === "STRONG_MATCH" ||
    corr >= 4
  ) {
    return { label: "Major Event", tone: "violet" };
  }
  const strength = (article.corroborationStrength || "").toUpperCase();
  if (
    corr >= 2 ||
    article.clusterEvolutionState === "EMERGING" ||
    article.clusterEvolutionState === "ESCALATING" ||
    strength === "DEVELOPING" ||
    strength === "MODERATE" ||
    strength === "STRONG"
  ) {
    return { label: "Developing", tone: "cyan" };
  }
  return null;
}

/**
 * Deduplicates an ordered article list by both article ID and normalized URL.
 * Preserves earlier entries first (allowing incoming fresher payloads to take precedence).
 */
export function deduplicateCarouselArticles(
  articles: readonly PersonalizedArticleDto[]
): PersonalizedArticleDto[] {
  const seenIds = new Set<string>();
  const seenUrls = new Set<string>();
  const unique: PersonalizedArticleDto[] = [];

  for (const art of articles) {
    if (!art || !art.id) continue;
    if (seenIds.has(art.id)) continue;

    const normUrl = normalizeCarouselArticleUrl(art.canonicalUrl);
    if (normUrl && seenUrls.has(normUrl)) continue;

    seenIds.add(art.id);
    if (normUrl) seenUrls.add(normUrl);
    unique.push(art);
  }

  return unique;
}

/**
 * Groups deduplicated articles covering the SAME event into one canonical representative,
 * computes non-inflated independent publisher coverage (excluding wire/syndicated clones and
 * duplicate same-publisher URLs), and attaches secondary links for user inspection.
 */
export function groupArticlesByEvent(
  articles: readonly PersonalizedArticleDto[],
  nowMs = Date.now(),
  regionContext?: RankingPreferenceContext
): EnrichedCarouselArticle[] {
  const deduped = deduplicateCarouselArticles(articles);

  interface EventGroup {
    clusterId: string | null;
    correlatedEventId: string | null;
    tokens: Set<string>;
    members: PersonalizedArticleDto[];
  }

  const groups: EventGroup[] = [];

  for (const art of deduped) {
    const tokens = extractEventHeadlineTokens(art.title);
    const artClusterId = art.clusterId?.trim() || null;
    const artEventId = art.correlatedEvent?.eventId?.trim() || null;

    let matchedGroup: EventGroup | null = null;
    for (const grp of groups) {
      if (artClusterId && grp.clusterId && artClusterId === grp.clusterId) {
        matchedGroup = grp;
        break;
      }
      if (artEventId && grp.correlatedEventId && artEventId === grp.correlatedEventId) {
        matchedGroup = grp;
        break;
      }
      if (areTitlesSameEvent(tokens, grp.tokens)) {
        matchedGroup = grp;
        break;
      }
    }

    if (matchedGroup) {
      matchedGroup.members.push(art);
      if (!matchedGroup.clusterId && artClusterId) matchedGroup.clusterId = artClusterId;
      if (!matchedGroup.correlatedEventId && artEventId) matchedGroup.correlatedEventId = artEventId;
    } else {
      groups.push({
        clusterId: artClusterId,
        correlatedEventId: artEventId,
        tokens,
        members: [art],
      });
    }
  }

  const eventReps: EnrichedCarouselArticle[] = [];

  for (const grp of groups) {
    // Pick best representative: original non-syndicated -> highest publisher reliability -> latest timestamp
    const orderedMembers = [...grp.members].sort((a, b) => {
      const synDiff = (isSyndicatedCopy(a) ? 1 : 0) - (isSyndicatedCopy(b) ? 1 : 0);
      if (synDiff !== 0) return synDiff;
      const relDiff = (b.publisherReliabilityScore ?? 60) - (a.publisherReliabilityScore ?? 60);
      if (relDiff !== 0) return relDiff;
      const tsDiff = getArticleTimestampMs(b) - getArticleTimestampMs(a);
      if (tsDiff !== 0) return tsDiff;
      return a.id.localeCompare(b.id);
    });

    const rep = orderedMembers[0]!;
    const independentDomains = new Set<string>();
    const relatedCoverage: CarouselRelatedCoverageItem[] = [];
    const seenRelatedDomains = new Set<string>();
    let hasAnySyndicatedCopy = false;

    for (const m of orderedMembers) {
      const pubKey = normalizePublisherKey(m.publisherDomain, m.publisherName);
      if (isSyndicatedCopy(m)) {
        hasAnySyndicatedCopy = true;
      } else if (pubKey) {
        independentDomains.add(pubKey);
      }

      if (m.id !== rep.id) {
        if (!pubKey || !seenRelatedDomains.has(pubKey)) {
          if (pubKey) seenRelatedDomains.add(pubKey);
          relatedCoverage.push({
            id: m.id,
            title: m.title,
            canonicalUrl: m.canonicalUrl,
            publisherName: m.publisherName || m.publisherDomain,
            publisherDomain: m.publisherDomain,
          });
        }
      }
    }

    // If the entire group consists only of wire clones, credit 1 origin source cleanly
    const groupedIndependentCount = Math.max(
      independentDomains.size > 0 ? independentDomains.size : hasAnySyndicatedCopy ? 1 : 1,
      rep.isBreaking || orderedMembers.length === 1 ? Math.max(1, rep.corroborationCount ?? 1) : 1
    );

    // Also inspect server-provided relatedPublisherDomains only when all non-wire
    const serverIndependent =
      !hasAnySyndicatedCopy && orderedMembers.length === 1
        ? Math.max(1, rep.corroborationCount ?? 1)
        : Math.max(groupedIndependentCount, ...orderedMembers.map((m) => (isSyndicatedCopy(m) ? 1 : m.corroborationCount ?? 1)));

    const effectiveCorroboration =
      orderedMembers.length > 1 && independentDomains.size > 0
        ? Math.max(independentDomains.size, ...orderedMembers.filter((m) => !isSyndicatedCopy(m)).map((m) => m.corroborationCount ?? 1))
        : orderedMembers.length > 1 && independentDomains.size === 0
          ? 1
          : serverIndependent;

    const maxImpactScore = orderedMembers.reduce<number | null>((acc, m) => {
      if (m.eventImpactScore == null) return acc;
      return acc == null ? m.eventImpactScore : Math.max(acc, m.eventImpactScore);
    }, rep.eventImpactScore ?? null);

    const anyBreaking = orderedMembers.some(
      (m) => m.isBreaking === true || m.breakingNewsState === "BREAKING"
    );

    const enriched: EnrichedCarouselArticle = {
      ...rep,
      corroborationCount: effectiveCorroboration,
      corroborationStrength:
        effectiveCorroboration >= 8
          ? "HIGHLY_CORROBORATED"
          : effectiveCorroboration >= 5
            ? "STRONG"
            : effectiveCorroboration >= 3
              ? "MODERATE"
              : effectiveCorroboration >= 2
                ? "DEVELOPING"
                : "SINGLE_SOURCE",
      eventImpactScore: maxImpactScore,
      isBreaking: anyBreaking,
      breakingNewsState: anyBreaking ? "BREAKING" : rep.breakingNewsState,
      relatedPublisherDomains: Array.from(
        new Set([
          ...(independentDomains.size > 0
            ? Array.from(independentDomains)
            : [rep.publisherDomain].filter(Boolean)),
        ])
      ),
      relatedCoverage,
    };

    const importanceScore = computeCarouselImportanceScore(enriched, nowMs, regionContext);
    enriched.importanceScore = importanceScore;
    enriched.editorialBadge = resolveHonestStoryBadge(enriched, importanceScore);
    eventReps.push(enriched);
  }

  return eventReps;
}

/**
 * Diversifies candidate stories into the final bounded carousel slice so:
 * - Major global/corroborated events stay at the top
 * - No single country or category monopolizes all 25 slots when global alternatives exist
 * - Minor single-source local items cannot crowd out higher-tier stories
 */
export function selectBalancedCarouselMix(
  candidates: readonly EnrichedCarouselArticle[],
  maxStories: number,
  nowMs = Date.now()
): EnrichedCarouselArticle[] {
  const scored = [...candidates].sort((a, b) => {
    const scoreA = a.importanceScore ?? computeCarouselImportanceScore(a, nowMs);
    const scoreB = b.importanceScore ?? computeCarouselImportanceScore(b, nowMs);
    if (Math.abs(scoreB - scoreA) > 1e-6) return scoreB - scoreA;
    const tsDiff = getArticleTimestampMs(b) - getArticleTimestampMs(a);
    if (tsDiff !== 0) return tsDiff;
    return a.id.localeCompare(b.id);
  });

  if (scored.length <= maxStories) {
    return scored;
  }

  const remaining = [...scored];
  const selected: EnrichedCarouselArticle[] = [];
  const countryCounts = new Map<string, number>();
  const categoryCounts = new Map<string, number>();
  let minorLocalSelected = 0;

  while (selected.length < maxStories && remaining.length > 0) {
    let bestIdx = 0;
    let bestAdjusted = -Infinity;

    for (let i = 0; i < remaining.length; i++) {
      const item = remaining[i]!;
      const baseScore = item.importanceScore ?? computeCarouselImportanceScore(item, nowMs);
      const isTopTierGlobal =
        baseScore >= 0.68 ||
        (item.corroborationCount ?? 1) >= 3 ||
        item.isBreaking === true;

      let penalty = 0;
      if (!isTopTierGlobal) {
        const cKey = (item.countryCode || item.country || "GLOBAL").toUpperCase();
        const catKey = (item.primaryCategory || "GENERAL_NEWS").toUpperCase();
        const cCount = countryCounts.get(cKey) ?? 0;
        const catCount = categoryCounts.get(catKey) ?? 0;

        if (cKey !== "GLOBAL" && cCount >= 3) {
          penalty += (cCount - 2) * 0.08;
        }
        if (catCount >= 4) {
          penalty += (catCount - 3) * 0.06;
        }
        if (
          minorLocalSelected >= 4 &&
          isMinorUncorroboratedLocal(item, item.corroborationCount ?? 1)
        ) {
          penalty += 0.12;
        }
      }

      const adjusted = baseScore - penalty;
      if (adjusted > bestAdjusted + 1e-6) {
        bestAdjusted = adjusted;
        bestIdx = i;
      }
    }

    const picked = remaining.splice(bestIdx, 1)[0]!;
    selected.push(picked);

    const cKey = (picked.countryCode || picked.country || "GLOBAL").toUpperCase();
    const catKey = (picked.primaryCategory || "GENERAL_NEWS").toUpperCase();
    countryCounts.set(cKey, (countryCounts.get(cKey) ?? 0) + 1);
    categoryCounts.set(catKey, (categoryCounts.get(catKey) ?? 0) + 1);
    if (isMinorUncorroboratedLocal(picked, picked.corroborationCount ?? 1)) {
      minorLocalSelected++;
    }
  }

  return selected;
}

export interface LiveReconcileOptions {
  maxStories?: number;
  nowMs?: number;
  /**
   * When true (default), incoming batch is an authoritative top-ranked feed response,
   * so retracted/deleted items absent from incoming are reconciled cleanly while
   * fresher higher-importance stories replace older lower-ranked stories beyond `maxStories`.
   */
  authoritativeSnapshot?: boolean;
  regionContext?: RankingPreferenceContext;
}

export interface LiveReconcileResult {
  stories: EnrichedCarouselArticle[];
  newlyArrivedIds: string[];
  removedIds: string[];
  updatedIds: string[];
  changed: boolean;
}

/**
 * End-to-end event grouping, deduplication, deterministic importance ranking,
 * geographic/category diversification, and safe carousel pool reconciliation.
 */
export function mergeAndReconcileCarouselStories(
  current: readonly PersonalizedArticleDto[],
  incoming: readonly PersonalizedArticleDto[],
  options: LiveReconcileOptions = {}
): LiveReconcileResult {
  const maxStories = Math.max(1, Math.min(50, options.maxStories ?? DEFAULT_MAX_CAROUSEL_STORIES));
  const nowMs = options.nowMs ?? Date.now();
  const authoritative = options.authoritativeSnapshot ?? true;

  const dedupIncoming = deduplicateCarouselArticles(incoming);
  const candidatePool = authoritative
    ? dedupIncoming
    : deduplicateCarouselArticles([...dedupIncoming, ...current]);

  const groupedEvents = groupArticlesByEvent(candidatePool, nowMs, options.regionContext);
  const nextStories = selectBalancedCarouselMix(groupedEvents, maxStories, nowMs);

  const prevById = new Map<string, PersonalizedArticleDto>();
  const prevUrlSet = new Set<string>();
  for (const prev of current) {
    prevById.set(prev.id, prev);
    const norm = normalizeCarouselArticleUrl(prev.canonicalUrl);
    if (norm) prevUrlSet.add(norm);
  }

  const nextIdSet = new Set(nextStories.map((s) => s.id));
  const nextUrlSet = new Set(
    nextStories.map((s) => normalizeCarouselArticleUrl(s.canonicalUrl)).filter(Boolean)
  );

  const newlyArrivedIds: string[] = [];
  const updatedIds: string[] = [];

  for (const item of nextStories) {
    const normUrl = normalizeCarouselArticleUrl(item.canonicalUrl);
    const matchedById = prevById.get(item.id);
    const matchedByUrl = Boolean(normUrl && prevUrlSet.has(normUrl));
    if (!matchedById && !matchedByUrl) {
      newlyArrivedIds.push(item.id);
    } else if (
      matchedById &&
      (matchedById.title !== item.title ||
        matchedById.summary !== item.summary ||
        matchedById.corroborationCount !== item.corroborationCount ||
        matchedById.isBreaking !== item.isBreaking)
    ) {
      updatedIds.push(item.id);
    }
  }

  const removedIds: string[] = [];
  for (const prev of current) {
    const norm = normalizeCarouselArticleUrl(prev.canonicalUrl);
    if (!nextIdSet.has(prev.id) && !(norm && nextUrlSet.has(norm))) {
      removedIds.push(prev.id);
    }
  }

  const orderChanged =
    current.length !== nextStories.length ||
    current.some((prev, idx) => prev.id !== nextStories[idx]?.id);

  return {
    stories: nextStories,
    newlyArrivedIds,
    removedIds,
    updatedIds,
    changed:
      newlyArrivedIds.length > 0 ||
      removedIds.length > 0 ||
      updatedIds.length > 0 ||
      orderChanged,
  };
}

export interface HomepageFeedWindowResult<TRes extends { items?: PersonalizedArticleDto[] | null }> {
  ok: boolean;
  feedRes: TRes | null;
  items: PersonalizedArticleDto[];
  maxAgeMs: number;
}

/**
 * Evaluates homepage freshness windows (10h -> 24h -> 48h -> 7d) safely.
 * Any network/API failure after an empty narrow window keeps `ok: false` so the caller
 * preserves last verified stories instead of wiping the carousel to empty.
 */
export async function resolveHomepageFeedWindows<
  TRes extends { items?: PersonalizedArticleDto[] | null }
>(
  fetchWindow: (timeRange: string) => Promise<TRes | null>,
  options: { nowMs?: number; isAborted?: () => boolean } = {}
): Promise<HomepageFeedWindowResult<TRes>> {
  const nowMs = options.nowMs ?? Date.now();
  let lastValidRes: TRes | null = null;
  let encounteredFailure = false;

  for (const win of HOME_STORY_WINDOWS) {
    const candidateRes = await fetchWindow(win.timeRange);
    if (options.isAborted?.()) {
      return { ok: false, feedRes: null, items: [], maxAgeMs: HOME_STORY_MAX_AGE_MS };
    }
    if (!candidateRes || !Array.isArray(candidateRes.items)) {
      encounteredFailure = true;
      break;
    }
    lastValidRes = candidateRes;
    const verifiedFresh = filterFreshArticles(
      candidateRes.items,
      nowMs,
      win.maxAgeMs
    );
    if (verifiedFresh.length > 0) {
      return {
        ok: true,
        feedRes: candidateRes,
        items: verifiedFresh,
        maxAgeMs: win.maxAgeMs,
      };
    }
  }

  if (encounteredFailure || !lastValidRes) {
    return {
      ok: false,
      feedRes: lastValidRes,
      items: [],
      maxAgeMs: HOME_STORY_MAX_AGE_MS,
    };
  }

  return {
    ok: true,
    feedRes: lastValidRes,
    items: [],
    maxAgeMs: HOME_STORY_WINDOWS[HOME_STORY_WINDOWS.length - 1]?.maxAgeMs ?? HOME_STORY_MAX_AGE_MS,
  };
}

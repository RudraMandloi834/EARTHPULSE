/**
 * Phase 13E — Personalized News Intelligence: Client-side Ranking & Scoring
 *
 * Implements deterministic interest evaluation, multi-factor score adjustment,
 * and location-based relevance tier preservation aligned with NewsRankingService.java.
 */

import { NewsArticleDto } from "@/lib/api";
import {
  CANONICAL_CATEGORIES,
  NewsInterest,
  ProcessingCategoryId,
  SUPPORTED_INTERESTS,
  UserNewsPreferences,
  hasAnySavedPreferences,
} from "./userPreferences";

export interface ClientRelevanceReason {
  code: string;
  label: string;
  signalType: "PERSONALIZATION" | "FACTUAL_INTELLIGENCE";
}

export const INTEREST_KEYWORDS: Record<NewsInterest, string[]> = {
  POLITICS: [
    "politics",
    "government",
    "parliament",
    "election",
    "legislation",
    "minister",
    "prime minister",
    "presidency",
    "supreme court",
    "senate",
    "congress",
  ],
  FINANCE: [
    "finance",
    "banking",
    "central bank",
    "interest rates",
    "federal reserve",
    "inflation",
    "stocks",
    "bonds",
    "fintech",
    "currency",
    "treasury",
    "yields",
  ],
  ECONOMY: [
    "economy",
    "inflation",
    "trade",
    "business",
    "gdp",
    "exports",
    "imports",
    "tariff",
    "manufacturing",
    "commerce",
    "employment",
    "jobs",
    "labor",
  ],
  TECH: [
    "artificial intelligence",
    "ai",
    "technology",
    "semiconductor",
    "cyber",
    "software",
    "robotics",
    "computing",
    "microchip",
    "llm",
    "neural",
  ],
  GEOPOLITICS: [
    "geopolitics",
    "diplomacy",
    "treaty",
    "summit",
    "sanctions",
    "conflict",
    "military",
    "defense",
    "nato",
    "united nations",
    "warfare",
    "peace",
  ],
  DISASTER: [
    "earthquake",
    "tsunami",
    "cyclone",
    "hurricane",
    "disaster",
    "landslide",
    "flood",
    "wildfire",
    "emergency response",
    "volcanic",
    "typhoon",
  ],
  ENVIRONMENT: [
    "climate",
    "environment",
    "emissions",
    "pollution",
    "renewable energy",
    "drought",
    "biodiversity",
    "conservation",
    "air quality",
    "warming",
    "carbon",
  ],
  SCIENCE: [
    "science",
    "space",
    "nasa",
    "esa",
    "satellite",
    "physics",
    "astronomy",
    "telescope",
    "genomics",
    "quantum",
    "aerospace",
    "orbit",
    "mars",
  ],
  HEALTH: [
    "health",
    "pandemic",
    "epidemic",
    "vaccine",
    "disease",
    "who",
    "medical",
    "hospital",
    "public health",
    "outbreak",
    "virus",
    "infection",
  ],
};

/**
 * Checks if an article title matches any keywords of a given interest category.
 */
export function matchesInterest(title: string | null | undefined, interest: NewsInterest): boolean {
  if (!title) return false;
  const keywords = INTEREST_KEYWORDS[interest];
  if (!keywords || keywords.length === 0) return false;

  const normalized = " " + title.toLowerCase().replace(/[^a-z0-9\s]/g, " ") + " ";
  for (const kw of keywords) {
    const target = " " + kw.toLowerCase() + " ";
    if (normalized.includes(target)) {
      return true;
    }
  }
  return false;
}

/**
 * Evaluates which of the user's selected interests match an article title.
 */
export function getMatchedInterests(
  title: string | null | undefined,
  interests: NewsInterest[]
): NewsInterest[] {
  if (!title || !interests || interests.length === 0) return [];
  return interests.filter((interest) => matchesInterest(title, interest));
}

const CATEGORY_KEYWORDS: Partial<Record<ProcessingCategoryId, string[]>> = {
  ENERGY_INFRASTRUCTURE: ["energy", "power grid", "oil", "gas", "pipeline", "railway", "solar", "nuclear", "infrastructure", "hydrogen", "electricity"],
  EDUCATION: ["education", "university", "college", "school", "students", "exam", "academic"],
  SPORTS: ["sports", "cricket", "football", "soccer", "olympics", "tournament", "championship"],
  ENTERTAINMENT: ["entertainment", "cinema", "film", "movie", "music", "concert", "theatre"],
  CRIME_PUBLIC_SAFETY: ["crime", "police", "arrest", "fraud", "custody", "court", "investigation"],
  POLITICS_GOVERNMENT: INTEREST_KEYWORDS.POLITICS,
  BANKING_FINANCE: INTEREST_KEYWORDS.FINANCE,
  BUSINESS_ECONOMY: INTEREST_KEYWORDS.ECONOMY,
  TECHNOLOGY_AI: INTEREST_KEYWORDS.TECH,
  GEOPOLITICS_DEFENSE: INTEREST_KEYWORDS.GEOPOLITICS,
  DISASTERS_ACCIDENTS: INTEREST_KEYWORDS.DISASTER,
  ENVIRONMENT_CLIMATE: INTEREST_KEYWORDS.ENVIRONMENT,
  SCIENCE_SPACE: INTEREST_KEYWORDS.SCIENCE,
  HEALTH: INTEREST_KEYWORDS.HEALTH,
};

/**
 * Computes deterministic interest-match boost for an article (topics, categories, regions).
 */
export function calculateInterestBoost(
  title: string | null | undefined,
  interests: NewsInterest[],
  selectedTopic?: string
): number {
  const matches = getMatchedInterests(title, interests);
  if (matches.length === 0) return 0.0;

  // When an explicit topic filter is active (e.g., TECH)
  if (selectedTopic && selectedTopic !== "ALL") {
    const matchedOther = matches.some((m) => m !== selectedTopic);
    return matchedOther ? 0.15 : 0.05;
  }

  // ALL topic / Global mode
  return matches.length >= 2 ? 0.20 : 0.15;
}

const COUNTRY_SUBJECT_TOKENS: Record<string, string[]> = {
  IN: ["india", "indian", "new delhi", "mumbai", "bengaluru", "chennai"],
  US: ["united states", "u.s.", "usa", "america", "washington"],
  GB: ["united kingdom", "britain", "british", "london", "england"],
  JP: ["japan", "japanese", "tokyo"],
  DE: ["germany", "german", "berlin"],
  FR: ["france", "french", "paris"],
  CN: ["china", "chinese", "beijing"],
  AU: ["australia", "australian", "sydney", "canberra"],
  CA: ["canada", "canadian", "ottawa"],
};

/**
 * Generates honest, non-fabricated relevance explanations for standard NewsArticleDto items.
 */
export function getClientRelevanceReasons(
  article: NewsArticleDto,
  preferences: UserNewsPreferences
): ClientRelevanceReason[] {
  const reasons: ClientRelevanceReason[] = [];
  if (!article) return reasons;

  if (preferences.enabled && hasAnySavedPreferences(preferences)) {
    const matchedTopics = getMatchedInterests(article.title, preferences.interests);
    for (const topicId of matchedTopics) {
      const def = SUPPORTED_INTERESTS.find((s) => s.id === topicId);
      reasons.push({
        code: "TOPIC_MATCH",
        label: `Matches topic: ${def?.label || topicId}`,
        signalType: "PERSONALIZATION",
      });
    }

    const titleLower = ` ${(article.title || "").toLowerCase()} `;
    if (preferences.preferredCategories && preferences.preferredCategories.length > 0) {
      for (const catId of preferences.preferredCategories) {
        const kws = CATEGORY_KEYWORDS[catId] || [];
        const matched =
          article.topic?.toUpperCase() === catId ||
          kws.some((k) => titleLower.includes(` ${k.toLowerCase()} `));
        if (matched) {
          const catDef = CANONICAL_CATEGORIES.find((c) => c.id === catId);
          const alreadyMentioned = reasons.some((r) => r.label.includes(catDef?.label || catId));
          if (!alreadyMentioned) {
            reasons.push({
              code: "CATEGORY_MATCH",
              label: `Category: ${catDef?.label || catId}`,
              signalType: "PERSONALIZATION",
            });
          }
        }
      }
    }

    if (preferences.preferredCountries && preferences.preferredCountries.length > 0) {
      for (const cCode of preferences.preferredCountries) {
        const upperCode = cCode.toUpperCase();
        const tokens = COUNTRY_SUBJECT_TOKENS[upperCode] || [];
        const matchesSourceCountry = article.sourceCountry?.toUpperCase() === upperCode;
        const matchesSubject = tokens.some((tok) => titleLower.includes(` ${tok} `));
        if (matchesSourceCountry || matchesSubject) {
          reasons.push({
            code: "COUNTRY_MATCH",
            label: `Preferred country: ${upperCode}`,
            signalType: "PERSONALIZATION",
          });
        }
      }
    }

    const placeCandidates = [
      ...(preferences.preferredCities || []),
      ...(preferences.preferredRegions || []),
    ];
    for (const place of placeCandidates) {
      const clean = place.trim().toLowerCase();
      if (
        clean &&
        (article.locationName?.toLowerCase().includes(clean) || titleLower.includes(clean))
      ) {
        reasons.push({
          code: "REGION_MATCH",
          label: `Matches region: ${place}`,
          signalType: "PERSONALIZATION",
        });
      }
    }
  }

  if (article.correlatedEvent) {
    reasons.push({
      code: "DEVELOPING_EVENT",
      label: "Part of a developing event",
      signalType: "FACTUAL_INTELLIGENCE",
    });
  }

  if (article.corroborationCount != null && article.corroborationCount >= 2) {
    reasons.push({
      code: "MULTI_SOURCE_CORROBORATION",
      label: `Covered by ${article.corroborationCount} sources`,
      signalType: "FACTUAL_INTELLIGENCE",
    });
  }

  return reasons;
}

function calculateFullPreferenceBoost(
  article: NewsArticleDto,
  preferences: UserNewsPreferences,
  selectedTopic: string = "ALL"
): number {
  let boost = calculateInterestBoost(article.title, preferences.interests, selectedTopic);
  const titleLower = ` ${(article.title || "").toLowerCase()} `;

  if (preferences.preferredCategories && preferences.preferredCategories.length > 0) {
    let catMatch = false;
    for (const catId of preferences.preferredCategories) {
      const kws = CATEGORY_KEYWORDS[catId] || [];
      if (article.topic?.toUpperCase() === catId || kws.some((k) => titleLower.includes(` ${k.toLowerCase()} `))) {
        catMatch = true;
        break;
      }
    }
    if (catMatch) {
      boost = Math.max(boost, 0.14);
    }
  }

  const countryMatch = preferences.preferredCountries?.some(
    (c) => article.sourceCountry?.toUpperCase() === c.toUpperCase()
  );
  const regionOrCityMatch = [...(preferences.preferredCities || []), ...(preferences.preferredRegions || [])].some(
    (p) => {
      const clean = p.trim().toLowerCase();
      return Boolean(clean && (article.locationName?.toLowerCase().includes(clean) || titleLower.includes(clean)));
    }
  );

  if (regionOrCityMatch) boost += 0.12;
  else if (countryMatch) boost += 0.08;

  return Math.min(0.30, boost);
}

/**
 * Applies personalized ranking to Global News articles.
 * - When personalization is enabled, boosts articles matching user interests, categories, or regions.
 * - In Latest News mode, strictly preserves chronological order.
 * - Normalizes total score into [0.0, 1.0].
 */
export function applyPersonalizedRanking(
  articles: NewsArticleDto[],
  preferences: UserNewsPreferences,
  sortBy: "ranked" | "latest" = "ranked",
  selectedTopic: string = "ALL"
): NewsArticleDto[] {
  if (!articles || articles.length === 0) return [];

  const copy = [...articles];
  const isPersonalized = preferences.enabled && hasAnySavedPreferences(preferences);

  // 1. In Latest News mode, sorting is strictly chronological regardless of personalization
  if (sortBy === "latest") {
    copy.sort((a, b) => {
      const timeA = a.publishedAt ? new Date(a.publishedAt).getTime() : 0;
      const timeB = b.publishedAt ? new Date(b.publishedAt).getTime() : 0;
      return timeB - timeA;
    });
    return copy;
  }

  // 2. In Ranked mode:
  // If personalization is inactive, preserve existing backend ranking scores
  if (!isPersonalized) {
    copy.sort((a, b) => {
      const scoreA = a.rankingScore ?? 0.0;
      const scoreB = b.rankingScore ?? 0.0;
      if (scoreB !== scoreA) {
        return scoreB - scoreA;
      }
      const timeA = a.publishedAt ? new Date(a.publishedAt).getTime() : 0;
      const timeB = b.publishedAt ? new Date(b.publishedAt).getTime() : 0;
      return timeB - timeA;
    });
    return copy;
  }

  // Personalization active: compute boosted score for sorting
  copy.sort((a, b) => {
    const baseScoreA = a.rankingScore ?? 0.3;
    const baseScoreB = b.rankingScore ?? 0.3;

    const boostA = calculateFullPreferenceBoost(a, preferences, selectedTopic);
    const boostB = calculateFullPreferenceBoost(b, preferences, selectedTopic);

    const totalA = Math.round(Math.min(1.0, baseScoreA + boostA) * 100) / 100;
    const totalB = Math.round(Math.min(1.0, baseScoreB + boostB) * 100) / 100;

    if (totalB !== totalA) {
      return totalB - totalA;
    }

    const timeA = a.publishedAt ? new Date(a.publishedAt).getTime() : 0;
    const timeB = b.publishedAt ? new Date(b.publishedAt).getTime() : 0;
    return timeB - timeA;
  });

  return copy;
}

const RELEVANCE_ORDER: Record<string, number> = {
  LOCAL: 1,
  REGIONAL: 2,
  NATIONAL: 3,
  UNCERTAIN: 4,
};

/**
 * Applies personalized ordering to Location News articles.
 *
 * Core invariant (Phase 13E Section 6):
 * - Preserves strict geographic hierarchy (LOCAL before REGIONAL before NATIONAL before UNCERTAIN).
 * - An unrelated national article matching an interest NEVER outranks an authentic local scoop.
 * - Within the same relevance tier, interest-matching articles appear first.
 */
export function applyLocationPersonalization(
  articles: NewsArticleDto[],
  preferences: UserNewsPreferences
): NewsArticleDto[] {
  if (!articles || articles.length === 0) return [];

  const copy = [...articles];
  const isPersonalized = preferences.enabled && preferences.interests.length > 0;

  copy.sort((a, b) => {
    const tierA = RELEVANCE_ORDER[a.relevanceLevel || "UNCERTAIN"] || 4;
    const tierB = RELEVANCE_ORDER[b.relevanceLevel || "UNCERTAIN"] || 4;

    // Strict geographic tier priority
    if (tierA !== tierB) {
      return tierA - tierB;
    }

    // Within same geographic tier: personal interest matching
    if (isPersonalized) {
      const matchA = preferences.interests.some((i) => matchesInterest(a.title, i));
      const matchB = preferences.interests.some((i) => matchesInterest(b.title, i));
      if (matchA !== matchB) {
        return matchA ? -1 : 1;
      }
    }

    // Secondary: publication time descending
    const timeA = a.publishedAt ? new Date(a.publishedAt).getTime() : 0;
    const timeB = b.publishedAt ? new Date(b.publishedAt).getTime() : 0;
    return timeB - timeA;
  });

  return copy;
}

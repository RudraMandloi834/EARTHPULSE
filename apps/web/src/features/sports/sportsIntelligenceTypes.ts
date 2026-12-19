import type { CricketMatch } from "./cricketTypes";

/**
 * Earthpulse Sports Intelligence — frontend contracts.
 *
 * These types mirror the unified Sports Spotlight API
 * (`services/api/src/main/java/com/earthpulse/api/sports/dto`). Every field is
 * nullable where the backend can legitimately return no value: nothing is
 * synthesized on the client, so a missing score, image or publication time is
 * rendered as "not supplied" rather than invented.
 */

export type SportsCardType =
  | "LIVE_MATCH"
  | "UPCOMING_MATCH"
  | "MATCH_RESULT"
  | "BREAKING_NEWS"
  | "TRENDING_STORY";

export const SPORTS_CARD_TYPES: readonly SportsCardType[] = [
  "LIVE_MATCH",
  "UPCOMING_MATCH",
  "MATCH_RESULT",
  "BREAKING_NEWS",
  "TRENDING_STORY",
];

/** Sport taxonomy applied by the backend classifier at read time. */
export type SportsTopic =
  | "CRICKET"
  | "FOOTBALL"
  | "TENNIS"
  | "BASKETBALL"
  | "MOTORSPORT"
  | "BADMINTON"
  | "HOCKEY"
  | "ATHLETICS"
  | "OTHER_SPORTS";

/** A crawler-verified sports article prepared for the carousel. */
export interface SportsNewsCard {
  id: string;
  title: string;
  summary: string | null;
  url: string;
  /** Publisher-distributed feed image; null when the publisher supplied none. */
  imageUrl: string | null;
  sourceName: string | null;
  publisherDomain: string | null;
  /** Publication time of the article (never the collection time). */
  publishedAt: string | null;
  /** Crawler collection time, kept separate from publication time. */
  collectedAt: string | null;
  publishedAtConfidence: string | null;
  sportTopic: SportsTopic | null;
  sportTopicLabel: string | null;
  isBreaking: boolean;
  breakingNewsState: string | null;
  corroborationCount: number;
  corroborationStrength: string | null;
  publisherReliabilityScore: number | null;
  eventImpactScore: number | null;
  clusterId?: string | null;
  relatedPublisherDomains?: string[] | null;
  /**
   * The crawler's own transparent factual score. This is not an engagement or
   * popularity metric — the platform measures neither.
   */
  factualScore: number | null;
}

/** One ranked card of the unified feed. */
export interface SportsSpotlightItem {
  type: SportsCardType | string;
  key: string;
  sport: string | null;
  sportLabel: string | null;
  /** Groups cards about the same event so they are never shown back to back. */
  eventGroupKey: string | null;
  score: number | null;
  rankReasons: string[] | null;
  match: CricketMatch | null;
  news: SportsNewsCard | null;
  /** True when a live snapshot is no longer actively updating. */
  stale: boolean;
  winnerLabel: string | null;
  competition: string | null;
  venue: string | null;
  startTime: string | null;
  /** Transparent explanation of the ranking evidence (never popularity). */
  whyItMatters: string | null;
}

export interface SportsSpotlightMeta {
  /** Crawler-verified sports articles considered for this window. */
  verifiedSportsArticlesAvailable: number;
  /** How many of those survived the sports classification gate. */
  newsConsidered: number;
  /** How many news cards the ranked feed actually carries. */
  newsCardsIncluded: number;
  matchesIncluded: number;
  candidatesWindow: number;
  cricketAvailable: boolean;
  notice: string | null;
}

export interface SportsSpotlightFeedResponse {
  status: string;
  generatedAt: string | null;
  /** FRESH on the first build, CACHED for the TTL window, STALE on degradation. */
  cacheState: string | null;
  items: SportsSpotlightItem[];
  meta: SportsSpotlightMeta | null;
}

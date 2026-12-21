import type { PersonalizedArticleDto } from "@/lib/api";
import type { CricketFeaturedMatch, CricketMatch } from "./cricketTypes";
import {
  getVerifiedResultText,
  isOverdueScheduledMatch,
  isSafeHttpUrl,
  isTerminalCricketStatus,
  resolveMatchStatus,
  sortMatchesByRelevance,
} from "./cricketUtils";

/**
 * Homepage Sports Spotlight data selection.
 *
 * This module is deliberately pure: it only arranges verified backend records
 * into carousel slides. It never invents scores, winners, live states,
 * popularity metrics, or news items, and it never calls a provider itself.
 */

export const SPORTS_SPOTLIGHT_SLIDE_KINDS = [
  "live",
  "upcoming",
  "news",
  "result",
  "other",
] as const;

export type SportsSpotlightSlideKind = (typeof SPORTS_SPOTLIGHT_SLIDE_KINDS)[number];

export type SportsSpotlightMatchSlide =
  | { kind: "live"; key: string; match: CricketMatch; stale: boolean }
  | { kind: "upcoming"; key: string; match: CricketMatch; featured: boolean }
  | { kind: "result"; key: string; match: CricketMatch };

export interface SportsSpotlightNewsSlide {
  kind: "news";
  key: string;
  article: PersonalizedArticleDto;
  cricket: boolean;
}

/**
 * Reserved extension point for verified non-cricket sports. No other-sport
 * provider is wired today, so this variant is never produced; keeping it in
 * the union documents where football/tennis updates would slot in without
 * fabricating fixtures or scores.
 */
export interface OtherSportsSpotlightSlide {
  kind: "other";
  key: string;
  title: string;
  subtitle?: string | null;
  href?: string | null;
}

export type SportsSpotlightSlide =
  | SportsSpotlightMatchSlide
  | SportsSpotlightNewsSlide
  | OtherSportsSpotlightSlide;

export interface SportsSpotlightInput {
  liveMatches?: readonly CricketMatch[] | null;
  upcomingMatches?: readonly CricketMatch[] | null;
  recentResults?: readonly CricketMatch[] | null;
  featuredMatch?: CricketFeaturedMatch | null;
  articles?: readonly PersonalizedArticleDto[] | null;
  nowMs?: number;
  /** True when the cricket envelope is stale; stale fixtures are never badged LIVE. */
  stale?: boolean;
  maxLive?: number;
  maxUpcoming?: number;
  maxNews?: number;
  maxResults?: number;
}

const DEFAULT_MAX_LIVE = 3;
const DEFAULT_MAX_UPCOMING = 3;
const DEFAULT_MAX_NEWS = 2;
const DEFAULT_MAX_RESULTS = 2;

/**
 * Conservative cricket/trending detection. A SPORTS category is always
 * accepted; otherwise the headline/summary/taxonomy must explicitly mention
 * cricket vocabulary. Generic words ("run", "match") are intentionally avoided.
 */
const CRICKET_NEWS_PATTERN =
  /\b(cricket|cricketer|icc|bcci|test\s+match|one-?day|odi|t20i?|ipl|bbl|psl|the\s+hundred|world\s+cup|ashes|wicket|wicketkeeper|batsman|batsmen|batting|bowler|bowling|all-?rounder|spin(?:ner)?|fast\s+bowler|run-?out|stumping)\b/i;

const SPORTS_NEWS_CATEGORY = "SPORTS";

function safeText(value: unknown): string {
  return typeof value === "string" ? value.trim() : "";
}

export function isCricketNewsArticle(article: PersonalizedArticleDto | null | undefined): boolean {
  if (!article) return false;
  const haystack = [
    article.title,
    article.summary,
    article.primaryCategory,
    article.primaryCategoryDisplayName,
  ]
    .map(safeText)
    .filter(Boolean)
    .join(" ");
  return CRICKET_NEWS_PATTERN.test(haystack);
}

export function isSportsNewsArticle(article: PersonalizedArticleDto | null | undefined): boolean {
  if (!article) return false;
  const category = safeText(article.primaryCategory).toUpperCase();
  if (category === SPORTS_NEWS_CATEGORY) return true;
  return isCricketNewsArticle(article);
}

function isUsableNewsArticle(article: PersonalizedArticleDto | null | undefined): boolean {
  if (!article) return false;
  if (!safeText(article.id) || !safeText(article.title)) return false;
  return isSafeHttpUrl(article.canonicalUrl);
}

/** Deduplicated, priority-preserving sports news selection. */
export function selectSportsSpotlightNews(
  articles: readonly PersonalizedArticleDto[] | null | undefined,
  max = DEFAULT_MAX_NEWS
): PersonalizedArticleDto[] {
  const seen = new Set<string>();
  const picked: PersonalizedArticleDto[] = [];
  for (const article of articles ?? []) {
    if (picked.length >= max) break;
    if (!isUsableNewsArticle(article) || !isSportsNewsArticle(article)) continue;
    const key = safeText(article.clusterId) || safeText(article.id);
    if (seen.has(key)) continue;
    seen.add(key);
    picked.push(article);
  }
  return picked;
}

export function featuredToCricketMatch(
  featured: CricketFeaturedMatch | null | undefined
): CricketMatch | null {
  if (!featured) return null;
  const matchId = safeText(featured.matchId);
  if (!matchId) return null;
  return {
    id: matchId,
    headline: [safeText(featured.homeTeam?.name), safeText(featured.awayTeam?.name)]
      .filter(Boolean)
      .join(" vs "),
    teams: [
      {
        name: safeText(featured.homeTeam?.name) || "Home team",
        shortName: safeText(featured.homeTeam?.shortName) || "",
        color: featured.homeTeam?.color ?? null,
        logoUrl: featured.homeTeam?.logoUrl ?? null,
      },
      {
        name: safeText(featured.awayTeam?.name) || "Away team",
        shortName: safeText(featured.awayTeam?.shortName) || "",
        color: featured.awayTeam?.color ?? null,
        logoUrl: featured.awayTeam?.logoUrl ?? null,
      },
    ],
    format: featured.format ?? null,
    series: featured.seriesName,
    venue: featured.venue,
    scheduledAt: featured.scheduledAtUtc,
    displayTimezone: featured.displayTimezone,
    displayTimezoneLabel: featured.displayTimezoneLabel,
    status: featured.matchStatus,
    score: null,
    innings: [],
    scorecardAvailable: false,
    primaryProvider: null,
    matchPhase: featured.matchPhase,
  };
}

function matchSortTime(match: CricketMatch): number {
  const parsed = match.scheduledAt ? new Date(match.scheduledAt).getTime() : Number.NaN;
  return Number.isFinite(parsed) ? parsed : Number.NEGATIVE_INFINITY;
}

function sortResultsNewestFirst(matches: readonly CricketMatch[]): CricketMatch[] {
  return [...matches].sort((a, b) => {
    const diff = matchSortTime(b) - matchSortTime(a);
    if (diff !== 0) return diff;
    return String(a.id).localeCompare(String(b.id));
  });
}

function isUpcomingCandidate(match: CricketMatch, nowMs: number): boolean {
  if (resolveMatchStatus(match) !== "SCHEDULED") return false;
  if (match.overdue === true || isOverdueScheduledMatch(match, nowMs)) return false;
  const scheduledMs = match.scheduledAt ? new Date(match.scheduledAt).getTime() : Number.NaN;
  return Number.isFinite(scheduledMs) && scheduledMs > nowMs;
}

/**
 * Converts verified cricket records into an ordered Sports Spotlight slide
 * list in the required smart priority order:
 *   1. live matches
 *   2. high-interest upcoming matches (backend Featured Match first)
 *   3. cricket / verified sports news
 *   4. recent results
 *
 * The same match id is never repeated across live/upcoming/results slides.
 */
export function buildSportsSpotlightSlides(
  input: SportsSpotlightInput = {}
): SportsSpotlightSlide[] {
  const nowMs = Number.isFinite(input.nowMs) ? (input.nowMs as number) : Date.now();
  const stale = input.stale === true;
  const maxLive = Math.max(0, input.maxLive ?? DEFAULT_MAX_LIVE);
  const maxUpcoming = Math.max(0, input.maxUpcoming ?? DEFAULT_MAX_UPCOMING);
  const maxNews = Math.max(0, input.maxNews ?? DEFAULT_MAX_NEWS);
  const maxResults = Math.max(0, input.maxResults ?? DEFAULT_MAX_RESULTS);

  const seenMatchIds = new Set<string>();
  const slides: SportsSpotlightSlide[] = [];

  const pushMatch = (match: CricketMatch | null | undefined): boolean => {
    const id = safeText(match?.id);
    if (!id || seenMatchIds.has(id)) return false;
    seenMatchIds.add(id);
    return true;
  };

  // 1. Live matches (highest priority). Backend status is the only authority.
  const liveMatches = sortMatchesByRelevance(
    (input.liveMatches ?? []).filter(
      (match) => match && resolveMatchStatus(match) === "LIVE"
    )
  );
  for (const match of liveMatches) {
    if (slides.filter((slide) => slide.kind === "live").length >= maxLive) break;
    if (!pushMatch(match)) continue;
    slides.push({ kind: "live", key: `live:${match.id}`, match, stale });
  }

  // The backend Featured Match may already be live but missing from /live; keep
  // its verified LIVE_NOW status as a live slide without inventing a score.
  const featuredAsMatch = featuredToCricketMatch(input.featuredMatch);
  if (featuredAsMatch) {
    const featuredStatus = resolveMatchStatus(featuredAsMatch);
    if (featuredStatus === "LIVE" && !seenMatchIds.has(featuredAsMatch.id)) {
      if (slides.filter((slide) => slide.kind === "live").length < maxLive) {
        pushMatch(featuredAsMatch);
        slides.push({ kind: "live", key: `live:${featuredAsMatch.id}`, match: featuredAsMatch, stale });
      }
    }
  }

  // 2. Upcoming high-interest fixtures. The backend Featured Match leads, then
  //    the remaining verified scheduled fixtures in backend relevance order.
  const upcomingSlides: SportsSpotlightMatchSlide[] = [];
  const pushUpcoming = (match: CricketMatch | null | undefined, featured: boolean) => {
    if (!match || upcomingSlides.length >= maxUpcoming) return;
    if (!isUpcomingCandidate(match, nowMs)) return;
    if (!pushMatch(match)) return;
    upcomingSlides.push({ kind: "upcoming", key: `upcoming:${match.id}`, match, featured });
  };

  if (featuredAsMatch && resolveMatchStatus(featuredAsMatch) === "SCHEDULED") {
    pushUpcoming(featuredAsMatch, true);
  }
  for (const match of sortMatchesByRelevance((input.upcomingMatches ?? []).slice())) {
    pushUpcoming(match, false);
  }
  slides.push(...upcomingSlides);

  // 3. Verified sports / cricket news. Never split a repeated story.
  const news = selectSportsSpotlightNews(input.articles, maxNews);
  for (const article of news) {
    slides.push({
      kind: "news",
      key: `news:${safeText(article.clusterId) || article.id}`,
      article,
      cricket: isCricketNewsArticle(article),
    });
  }

  // 4. Recent verified results.
  for (const match of sortResultsNewestFirst(input.recentResults ?? [])) {
    if (slides.filter((slide) => slide.kind === "result").length >= maxResults) break;
    if (!match || !isTerminalCricketStatus(resolveMatchStatus(match))) continue;
    if (!pushMatch(match)) continue;
    slides.push({ kind: "result", key: `result:${match.id}`, match });
  }

  return slides;
}

function escapeRegExp(value: string): string {
  return value.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
}

/**
 * Returns the winning team label only when the provider's own result text
 * explicitly names that team. Ambiguous or missing result text returns null;
 * the winner is never inferred from score totals.
 */
export function resolveResultWinnerLabel(match: CricketMatch | null | undefined): string | null {
  const result = getVerifiedResultText(match);
  if (!result || !match) return null;
  for (const team of match.teams ?? []) {
    const name = safeText(team?.name);
    const shortName = safeText(team?.shortName);
    if (name && new RegExp(`\\b${escapeRegExp(name)}\\b`, "i").test(result)) return name;
    if (shortName.length >= 2 && new RegExp(`\\b${escapeRegExp(shortName)}\\b`, "i").test(result)) {
      return name || shortName;
    }
  }
  return null;
}

export function slideAnnouncementLabel(slide: SportsSpotlightSlide | null | undefined): string {
  if (!slide) return "";
  switch (slide.kind) {
    case "live":
      return `Live match: ${safeText(slide.match.headline) || "Cricket match"}`;
    case "upcoming":
      return `Upcoming match: ${safeText(slide.match.headline) || "Cricket match"}`;
    case "news":
      return `Sports news: ${safeText(slide.article.title)}`;
    case "result":
      return `Recent result: ${safeText(slide.match.headline) || "Cricket match"}`;
    case "other":
      return `Sports update: ${safeText(slide.title)}`;
  }
}

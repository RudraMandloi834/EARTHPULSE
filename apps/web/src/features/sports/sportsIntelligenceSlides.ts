import type { CricketMatch } from "./cricketTypes";
import { isActiveCricketStatus, resolveMatchStatus } from "./cricketUtils";
import type {
  SportsNewsCard,
  SportsSpotlightFeedResponse,
  SportsSpotlightItem,
} from "./sportsIntelligenceTypes";

/**
 * Pure mapping of the unified Sports Spotlight feed into carousel slides.
 *
 * This module never fetches, never invents a score, result, image or summary,
 * and never ranks on its own: the backend already produced one ranked order.
 * It only enforces the client-side rules the backend cannot know about —
 * session de-duplication of articles, safe image URLs and a graceful fallback
 * when a card carries no usable payload.
 */

export type SportsIntelligenceSlide =
  | { kind: "live"; key: string; match: CricketMatch; stale: boolean }
  | { kind: "upcoming"; key: string; match: CricketMatch; featured: boolean }
  | { kind: "result"; key: string; match: CricketMatch; winnerLabel: string | null }
  | { kind: "breaking"; key: string; news: SportsNewsCard; whyItMatters: string | null }
  | { kind: "trending"; key: string; news: SportsNewsCard; whyItMatters: string | null };

/** The two news card types of the unified feed. */
export type SportsIntelligenceNewsSlide = Extract<
  SportsIntelligenceSlide,
  { kind: "breaking" | "trending" }
>;

/** An article stays out of the rotation for this long after it was shown. */
export const SPORTS_SEEN_WINDOW_MS = 45 * 60_000;

const MAX_SESSION_ENTRIES = 120;

export interface SportsSeenStore {
  seen(key: string): boolean;
  mark(key: string): void;
  size(): number;
}

function safeText(value: unknown): string {
  return typeof value === "string" ? value.trim() : "";
}

/** Only absolute http(s) URLs may reach an image element. */
export function isSafeSportsImageUrl(value: unknown): boolean {
  const url = safeText(value);
  if (!url) return false;
  try {
    const parsed = new URL(url);
    return parsed.protocol === "http:" || parsed.protocol === "https:";
  } catch {
    return false;
  }
}

/**
 * Resolves the displayable image for a news card. Cards without a permitted
 * publisher image resolve to `null`, and the card then renders its artwork
 * fallback instead of a broken image.
 */
export function resolveSportsImageUrl(news: SportsNewsCard | null | undefined): string | null {
  if (!news) return null;
  return isSafeSportsImageUrl(news.imageUrl) ? safeText(news.imageUrl) : null;
}

/** The canonical identity of an article for session de-duplication. */
export function sportsArticleSessionKey(news: SportsNewsCard | null | undefined): string {
  if (!news) return "";
  const id = safeText(news.id);
  if (id) return `article:${id}`;
  const cluster = safeText(news.clusterId);
  if (cluster) return `cluster:${cluster}`;
  return `url:${safeText(news.url)}`;
}

/**
 * In-memory session memory of shown articles, optionally persisted in
 * `sessionStorage` so a page reload in the same tab does not replay the same
 * stories. Storage failures (private mode, quota) are ignored.
 */
export function createSportsSeenStore(storageKey = "earthpulse.sports.seen"): SportsSeenStore {
  const entries = new Map<string, number>();
  let storage: Storage | null = null;
  try {
    if (typeof window !== "undefined" && window.sessionStorage) {
      storage = window.sessionStorage;
      const raw = storage.getItem(storageKey);
      if (raw) {
        const parsed = JSON.parse(raw) as unknown;
        if (Array.isArray(parsed)) {
          for (const item of parsed) {
            if (!Array.isArray(item) || item.length !== 2) continue;
            const [key, at] = item as [unknown, unknown];
            if (typeof key !== "string" || typeof at !== "number") continue;
            entries.set(key, at);
          }
        }
      }
    }
  } catch {
    storage = null;
  }

  const persist = () => {
    if (!storage) return;
    try {
      storage.setItem(storageKey, JSON.stringify(Array.from(entries.entries())));
    } catch {
      // A full or blocked storage must never break the carousel.
    }
  };

  const prune = (nowMs: number) => {
    for (const [key, at] of entries) {
      if (nowMs - at > SPORTS_SEEN_WINDOW_MS) entries.delete(key);
    }
    while (entries.size > MAX_SESSION_ENTRIES) {
      const oldest = entries.keys().next();
      if (oldest.done) break;
      entries.delete(oldest.value);
    }
  };

  return {
    seen(key: string): boolean {
      const normalized = safeText(key);
      if (!normalized) return false;
      const at = entries.get(normalized);
      if (at === undefined) return false;
      if (Date.now() - at > SPORTS_SEEN_WINDOW_MS) {
        entries.delete(normalized);
        return false;
      }
      return true;
    },
    mark(key: string): void {
      const normalized = safeText(key);
      if (!normalized) return;
      const now = Date.now();
      prune(now);
      entries.set(normalized, now);
      persist();
    },
    size(): number {
      return entries.size;
    },
  };
}

function matchOf(item: SportsSpotlightItem): CricketMatch | null {
  const match = item.match;
  if (!match || typeof match !== "object") return null;
  if (!safeText(match.id)) return null;
  return match;
}

function newsOf(item: SportsSpotlightItem): SportsNewsCard | null {
  const news = item.news;
  if (!news || typeof news !== "object") return null;
  if (!safeText(news.title) || !safeText(news.url)) return null;
  if (!isSafeSportsImageUrl(news.imageUrl) && safeText(news.imageUrl)) {
    // An unusable image URL is dropped rather than rendered.
    return { ...news, imageUrl: null };
  }
  return news;
}

function publishedMs(news: SportsNewsCard): number {
  const parsed = Date.parse(safeText(news.publishedAt));
  return Number.isFinite(parsed) ? parsed : 0;
}

/**
 * Builds the carousel slides from the ranked backend feed.
 *
 * Ordering is the backend's ranking. The client only drops unusable cards and
 * (optionally) articles already shown in this session.
 */
export function buildSportsIntelligenceSlides(
  feed: SportsSpotlightFeedResponse | null | undefined,
  options: {
    seenStore?: SportsSeenStore | null;
    /** Mark the included articles as shown (default true when a store exists). */
    markSeen?: boolean;
    /** Keep the freshest article when every candidate is already shown. */
    allowSeenFallback?: boolean;
    /** Session keys that must stay in the rotation (e.g. the visible card). */
    keepSessionKeys?: readonly string[];
    maxSlides?: number;
  } = {}
): SportsIntelligenceSlide[] {
  const items = Array.isArray(feed?.items) ? feed!.items : [];
  const seenStore = options.seenStore ?? null;
  const markSeen = options.markSeen !== false;
  const allowSeenFallback = options.allowSeenFallback !== false;
  const keepKeys = new Set(options.keepSessionKeys ?? []);

  const slides: SportsIntelligenceSlide[] = [];
  const newsCandidates: SportsIntelligenceNewsSlide[] = [];
  const seenKeys = new Set<string>();

  for (const item of items) {
    if (!item || typeof item !== "object") continue;
    const key = safeText(item.key);
    if (!key || seenKeys.has(key)) continue;

    switch (item.type) {
      case "LIVE_MATCH": {
        const match = matchOf(item);
        if (!match) break;
        // Defense in depth: a card may only remain a live card when the match
        // still resolves to an active status after provenance verification.
        if (
          match.statusVerification === "STALE" ||
          match.statusVerification === "UNVERIFIED" ||
          !isActiveCricketStatus(resolveMatchStatus(match))
        ) {
          break;
        }
        seenKeys.add(key);
        slides.push({ kind: "live", key, match, stale: item.stale === true });
        break;
      }
      case "UPCOMING_MATCH": {
        const match = matchOf(item);
        if (!match) break;
        seenKeys.add(key);
        slides.push({ kind: "upcoming", key, match, featured: false });
        break;
      }
      case "MATCH_RESULT": {
        const match = matchOf(item);
        if (!match) break;
        seenKeys.add(key);
        slides.push({
          kind: "result",
          key,
          match,
          winnerLabel: safeText(item.winnerLabel) || null,
        });
        break;
      }
      case "BREAKING_NEWS":
      case "TRENDING_STORY": {
        const news = newsOf(item);
        if (!news) break;
        seenKeys.add(key);
        const whyItMatters = safeText(item.whyItMatters) || null;
        newsCandidates.push(
          item.type === "BREAKING_NEWS"
            ? { kind: "breaking", key, news, whyItMatters }
            : { kind: "trending", key, news, whyItMatters }
        );
        break;
      }
      default:
        // Unknown card types are ignored rather than guessed at.
        break;
    }
  }

  const freshNews = newsCandidates.filter((slide) => {
    if (!seenStore) return true;
    const sessionKey = sportsArticleSessionKey(slide.news);
    if (keepKeys.has(sessionKey)) return true;
    return !seenStore.seen(sessionKey);
  });

  if (freshNews.length === 0 && allowSeenFallback && newsCandidates.length > 0) {
    // Every candidate was already shown in this session: keep the freshest one
    // so the carousel still carries verified news instead of going empty.
    const fallback = [...newsCandidates].sort(
      (a, b) => publishedMs(b.news) - publishedMs(a.news)
    )[0];
    if (fallback) freshNews.push(fallback);
  }

  if (seenStore && markSeen) {
    for (const slide of freshNews) {
      seenStore.mark(sportsArticleSessionKey(slide.news));
    }
  }

  // The backend order is authoritative for matches; news keeps its backend
  // position by merging on the original item order.
  const newsByKey = new Map(freshNews.map((slide) => [slide.key, slide]));
  const ordered: SportsIntelligenceSlide[] = [];
  for (const item of items) {
    const key = safeText(item?.key);
    if (!key) continue;
    const matchSlide = slides.find((slide) => slide.key === key);
    if (matchSlide) {
      ordered.push(matchSlide);
      continue;
    }
    const newsSlide = newsByKey.get(key);
    if (newsSlide) ordered.push(newsSlide);
  }

  const maxSlides = options.maxSlides;
  return typeof maxSlides === "number" && maxSlides > 0
    ? ordered.slice(0, maxSlides)
    : ordered;
}

/** Human-readable label for the live region announcement. */
export function sportsSlideAnnouncementLabel(
  slide: SportsIntelligenceSlide | null | undefined
): string {
  if (!slide) return "";
  switch (slide.kind) {
    case "live":
      return `Live match: ${safeText(slide.match.headline) || "Cricket match"}`;
    case "upcoming":
      return `Upcoming match: ${safeText(slide.match.headline) || "Cricket match"}`;
    case "result":
      return `Match result: ${safeText(slide.match.headline) || "Cricket match"}`;
    case "breaking":
      return `Breaking sports news: ${safeText(slide.news.title)}`;
    case "trending":
      return `Trending sports story: ${safeText(slide.news.title)}`;
  }
}

"use client";

import React, { useEffect, useState, useCallback, useRef } from "react";
import {
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronUp,
  Clock,
  Crosshair,
  ExternalLink,
  MapPin,
  Newspaper,
  Pause,
  Play,
  RefreshCw,
  AlertCircle,
} from "lucide-react";
import type { FirstPartyCollectionStatusDto, PersonalizedArticleDto } from "@/lib/api";
import {
  extractPublisherSummary,
  sanitizeNewsText,
  sanitizeUserFacingErrorMessage,
} from "@/features/news/textSanitizer";
import {
  DEFAULT_MAX_CAROUSEL_STORIES,
  mergeAndReconcileCarouselStories,
  type EnrichedCarouselArticle,
} from "@/features/news/liveFeedReconciliation";
import { CarouselProgressBar } from "./CarouselProgressBar";

export const GLOBAL_PULSE_INTERVAL_MS = 6000;
export const MAX_SPOTLIGHT_STORIES = DEFAULT_MAX_CAROUSEL_STORIES;
const MAX_VISIBLE_DOTS = 7;

export function nextSpotlightIndex(current: number, total: number): number {
  if (total <= 1) return 0;
  return (current + 1) % total;
}

export function prevSpotlightIndex(current: number, total: number): number {
  if (total <= 1) return 0;
  return (current - 1 + total) % total;
}

export function formatSpotlightLocation(article?: PersonalizedArticleDto | null): string | null {
  if (!article) return null;
  if (article.locationPrecision === "UNKNOWN") return null;
  const city = article.city?.trim();
  const region = article.stateProvince?.trim();
  const country = article.country?.trim();
  if (article.locationPrecision === "COUNTRY") {
    return country || article.countryCode?.trim() || null;
  }
  if (city && country && city.toLowerCase() !== country.toLowerCase()) {
    return `${city}, ${country}`;
  }
  return city || region || country || null;
}

export function formatSpotlightTimeAgo(dateString?: string | null): string | null {
  if (!dateString) return null;
  const parsed = new Date(dateString);
  if (Number.isNaN(parsed.getTime())) return null;
  const diffMs = Date.now() - parsed.getTime();
  if (diffMs < 0) return "Just now";
  const mins = Math.floor(diffMs / 60_000);
  if (mins < 1) return "Just now";
  if (mins < 60) return `${mins}m ago`;
  const hours = Math.floor(mins / 60);
  if (hours < 24) return `${hours}h ago`;
  const days = Math.floor(hours / 24);
  return `${days}d ago`;
}

function isSafeHttpUrl(raw?: string | null): boolean {
  if (!raw) return false;
  try {
    const parsed = new URL(raw);
    return parsed.protocol === "http:" || parsed.protocol === "https:";
  } catch {
    return false;
  }
}

export interface GlobalPulseSpotlightProps {
  articles: PersonalizedArticleDto[];
  isLoading: boolean;
  hasError: boolean;
  onRetry: () => void;
  lastUpdatedAt?: string | null;
  collectionStatus?: FirstPartyCollectionStatusDto | null;
  isRefreshing?: boolean;
  refreshFailed?: boolean;
  rankingEpoch?: number;
  externalSelectedStoryId?: string | null;
  onActiveStoryChange?: (story: EnrichedCarouselArticle | null) => void;
  onFocusStoryOnGlobe?: (story: EnrichedCarouselArticle) => void;
  isCollapsedOnMobile?: boolean;
  onToggleMobileCollapse?: () => void;
}

interface PendingQueueState {
  stories: EnrichedCarouselArticle[];
  newlyArrivedIds: string[];
}

/**
 * Interactive Top Stories & Trending Intelligence spotlight powered strictly by
 * verified first-party processed articles. Uses deterministic event grouping and
 * evidence-based importance ranking (severity, recency, publisher trust, and
 * independent coverage), never fabricated audience popularity metrics.
 * Stages newly arriving stories safely and injects them at the next transition
 * without interrupting reading or moving the globe camera.
 */
export function GlobalPulseSpotlight({
  articles,
  isLoading,
  hasError,
  onRetry,
  lastUpdatedAt = null,
  collectionStatus = null,
  isRefreshing = false,
  refreshFailed = false,
  rankingEpoch = 0,
  externalSelectedStoryId = null,
  onActiveStoryChange,
  onFocusStoryOnGlobe,
  isCollapsedOnMobile: controlledMobileCollapsed,
  onToggleMobileCollapse,
}: GlobalPulseSpotlightProps) {
  const [internalMobileCollapsed, setInternalMobileCollapsed] = useState(false);
  const mobileCollapsed =
    controlledMobileCollapsed !== undefined ? controlledMobileCollapsed : internalMobileCollapsed;
  const toggleMobileCollapsed = () => {
    if (onToggleMobileCollapse) {
      onToggleMobileCollapse();
    } else {
      setInternalMobileCollapsed((prev) => !prev);
    }
  };
  const [displayedStories, setDisplayedStories] = useState<EnrichedCarouselArticle[]>(() =>
    articles.length > 0
      ? mergeAndReconcileCarouselStories([], articles, { maxStories: MAX_SPOTLIGHT_STORIES }).stories
      : []
  );
  const [activeStoryId, setActiveStoryId] = useState<string | null>(() =>
    articles.length > 0
      ? mergeAndReconcileCarouselStories([], articles, { maxStories: MAX_SPOTLIGHT_STORIES })
          .stories[0]?.id ?? null
      : null
  );
  const [pendingQueue, setPendingQueue] = useState<PendingQueueState | null>(null);
  const [isPaused, setIsPaused] = useState<boolean>(() => {
    if (typeof window === "undefined") return false;
    return window.matchMedia?.("(prefers-reduced-motion: reduce)")?.matches ?? false;
  });
  const [showCoverage, setShowCoverage] = useState(false);

  const displayedRef = useRef(displayedStories);
  displayedRef.current = displayedStories;
  const activeIdRef = useRef(activeStoryId);
  activeIdRef.current = activeStoryId;
  const pendingRef = useRef(pendingQueue);
  pendingRef.current = pendingQueue;
  const onActiveStoryChangeRef = useRef(onActiveStoryChange);
  onActiveStoryChangeRef.current = onActiveStoryChange;

  // Pause rotation automatically whenever prefers-reduced-motion becomes enabled
  useEffect(() => {
    if (typeof window === "undefined" || !window.matchMedia) return;
    const mq = window.matchMedia("(prefers-reduced-motion: reduce)");
    if (mq.matches) {
      setIsPaused(true);
    }
    const onChange = (e: MediaQueryListEvent) => {
      if (e.matches) setIsPaused(true);
    };
    mq.addEventListener?.("change", onChange);
    return () => mq.removeEventListener?.("change", onChange);
  }, []);

  // Sync carousel selection smoothly when user selects a cluster on the globe
  useEffect(() => {
    if (!externalSelectedStoryId) return;
    const pendingMatch = pendingRef.current?.stories.some((s) => s.id === externalSelectedStoryId);
    if (pendingMatch && pendingRef.current) {
      setDisplayedStories(pendingRef.current.stories);
      setPendingQueue(null);
      setActiveStoryId(externalSelectedStoryId);
      setIsPaused(true);
      return;
    }
    if (displayedRef.current.some((s) => s.id === externalSelectedStoryId)) {
      setActiveStoryId(externalSelectedStoryId);
      setIsPaused(true);
    }
  }, [externalSelectedStoryId]);

  // Collapse inline secondary coverage panel whenever user advances to another story
  useEffect(() => {
    setShowCoverage(false);
  }, [activeStoryId]);

  // Reconcile incoming refreshed batches & periodic importance decay without interrupting reading
  useEffect(() => {
    if (!articles || articles.length === 0) {
      setDisplayedStories([]);
      setPendingQueue(null);
      setActiveStoryId(null);
      return;
    }

    const currentDisplayed = displayedRef.current;
    const result = mergeAndReconcileCarouselStories(currentDisplayed, articles, {
      maxStories: MAX_SPOTLIGHT_STORIES,
      authoritativeSnapshot: true,
    });

    if (currentDisplayed.length === 0) {
      setDisplayedStories(result.stories);
      setActiveStoryId(result.stories[0]?.id ?? null);
      setPendingQueue(null);
      return;
    }

    const currentActiveId = activeIdRef.current;
    const activeRemoved =
      currentActiveId != null && !result.stories.some((s) => s.id === currentActiveId);

    // Stage new high-priority stories cleanly without overriding the current headline mid-read
    if (result.newlyArrivedIds.length > 0 || activeRemoved) {
      setPendingQueue({
        stories: result.stories,
        newlyArrivedIds: result.newlyArrivedIds,
      });
      return;
    }

    // Silent update for re-ranked order / updated metadata when zero new stories arrived & active stays present
    if (result.changed) {
      setDisplayedStories(result.stories);
      setPendingQueue(null);
    }
  }, [articles, rankingEpoch]);

  const total = displayedStories.length;
  const resolvedIdx = activeStoryId
    ? displayedStories.findIndex((s) => s.id === activeStoryId)
    : -1;
  const safeIndex = total > 0 ? (resolvedIdx >= 0 ? resolvedIdx : 0) : 0;
  const currentStory = total > 0 ? (displayedStories[safeIndex] ?? null) : null;

  useEffect(() => {
    onActiveStoryChangeRef.current?.(currentStory);
  }, [currentStory]);

  const commitTransition = useCallback(
    (action: "next" | "prev" | { storyId: string }, fromUserInteraction = false) => {
      if (fromUserInteraction) {
        setIsPaused(true);
      }

      const pending = pendingRef.current;
      const currentList = displayedRef.current;
      const curId = activeIdRef.current;
      const curIdx = curId ? currentList.findIndex((s) => s.id === curId) : 0;
      const safeCurIdx = curIdx >= 0 ? curIdx : 0;

      if (pending && pending.stories.length > 0) {
        const nextList = pending.stories;
        let nextTargetId = nextList[0]?.id ?? null;

        if (typeof action === "object") {
          nextTargetId = nextList.some((s) => s.id === action.storyId)
            ? action.storyId
            : nextList[0]?.id ?? null;
        } else if (action === "next") {
          if (pending.newlyArrivedIds.length > 0) {
            const firstNew = pending.newlyArrivedIds.find((id) =>
              nextList.some((s) => s.id === id)
            );
            nextTargetId = firstNew ?? nextList[0]?.id ?? null;
          } else {
            const idx = nextSpotlightIndex(safeCurIdx, nextList.length);
            nextTargetId = nextList[idx]?.id ?? null;
          }
        } else {
          const idx = prevSpotlightIndex(safeCurIdx, nextList.length);
          nextTargetId = nextList[idx]?.id ?? null;
        }

        setDisplayedStories(nextList);
        setActiveStoryId(nextTargetId);
        setPendingQueue(null);
        return;
      }

      if (currentList.length <= 1) return;
      if (typeof action === "object") {
        setActiveStoryId(action.storyId);
      } else if (action === "next") {
        const nextIdx = nextSpotlightIndex(safeCurIdx, currentList.length);
        setActiveStoryId(currentList[nextIdx]?.id ?? null);
      } else {
        const prevIdx = prevSpotlightIndex(safeCurIdx, currentList.length);
        setActiveStoryId(currentList[prevIdx]?.id ?? null);
      }
    },
    []
  );

  const handleManualNext = useCallback(() => {
    commitTransition("next", true);
  }, [commitTransition]);

  const handleManualPrev = useCallback(() => {
    commitTransition("prev", true);
  }, [commitTransition]);

  const handleAutoNext = useCallback(() => {
    commitTransition("next", false);
  }, [commitTransition]);

  const togglePause = useCallback(() => {
    setIsPaused((prev) => !prev);
  }, []);

  const handleKeyDown = useCallback(
    (e: React.KeyboardEvent<HTMLElement>) => {
      if (e.key === "ArrowRight") {
        e.preventDefault();
        commitTransition("next", true);
      } else if (e.key === "ArrowLeft") {
        e.preventDefault();
        commitTransition("prev", true);
      }
    },
    [commitTransition]
  );

  const tickRef = useRef(handleAutoNext);
  tickRef.current = handleAutoNext;

  const canRotate = total > 1 || (pendingQueue?.stories.length ?? 0) > 1;

  useEffect(() => {
    if (isPaused || !canRotate) return;
    const timer = window.setInterval(() => {
      tickRef.current();
    }, GLOBAL_PULSE_INTERVAL_MS);
    return () => window.clearInterval(timer);
  }, [isPaused, canRotate]);

  if (isLoading && !currentStory) {
    return (
      <div
        data-testid="home-spotlight-loading"
        className="ep-gradient-border rounded-2xl border border-[#26344A] bg-[#0D1422]/90 p-4 sm:p-5 space-y-3 min-h-[244px] md:min-h-[430px]"
      >
        <div className="flex items-center justify-between text-xs text-[#A5B2C8]">
          <span className="inline-flex items-center gap-2 font-mono uppercase tracking-[0.18em] text-[#38BDF8]">
            <RefreshCw className="h-3.5 w-3.5 animate-spin" />
            <span>Top Stories</span>
          </span>
          <span className="text-[11px] font-mono text-[#7C8CA8]">SYNCING</span>
        </div>
        <div className="space-y-2 py-2">
          <div className="h-5 w-4/5 rounded-lg bg-[#121B2C] animate-pulse" />
          <div className="h-5 w-3/5 rounded-lg bg-[#121B2C] animate-pulse" />
          <div className="h-3.5 w-full rounded bg-[#121B2C]/80 animate-pulse mt-3" />
        </div>
        <p className="text-xs text-[#A5B2C8]">
          Connecting to EARTHPULSE first-party verified publisher feed…
        </p>
        <div className="hidden sm:block h-1 w-full rounded-full bg-[#121B2C]" aria-hidden="true" />
        <div className="flex items-center gap-1.5" aria-hidden="true">
          <div className="h-9 w-9 rounded-xl border border-[#26344A] bg-[#121B2C]/85" />
          <div className="h-9 w-9 rounded-xl border border-[#26344A] bg-[#121B2C]/85" />
        </div>
      </div>
    );
  }

  if (!currentStory) {
    return (
      <div
        data-testid="home-spotlight-fallback"
        className="ep-gradient-border rounded-2xl border border-[#26344A] bg-[#0D1422]/90 p-3.5 sm:p-5 space-y-2.5 sm:space-y-3 min-h-[244px] md:min-h-[430px]"
      >
        <div className="flex items-center gap-2 text-xs font-semibold uppercase tracking-[0.16em] text-[#F472D0]">
          <AlertCircle className="h-4 w-4 shrink-0" />
          <span>{hasError ? "Live data temporarily unavailable" : "Archive Indexing in Progress"}</span>
        </div>
        <h1
          data-testid="home-spotlight-headline"
          className="text-base sm:text-xl font-semibold leading-snug text-[#F4F7FF]"
        >
          Explore planetary weather, spatial events, and live atmospheric layers on the globe.
        </h1>
        <p className="text-xs sm:text-sm text-[#A5B2C8] leading-relaxed">
          {hasError
            ? "Live data temporarily unavailable. Interactive globe telemetry remains active."
            : "No processed headlines are currently queued for spotlight rotation."}
        </p>
        <button
          type="button"
          onClick={onRetry}
          data-testid="pulse-retry-btn"
          className="inline-flex min-h-[40px] items-center gap-2 rounded-xl border border-[#26344A] bg-[#121B2C] px-3.5 text-xs font-medium text-[#F4F7FF] hover:border-[#8B5CF6]/60 hover:bg-[#172238] transition-colors"
        >
          <RefreshCw className="h-3.5 w-3.5 text-[#38BDF8]" />
          <span>Retry Feed</span>
        </button>
      </div>
    );
  }

  const headline = sanitizeNewsText(currentStory.title) || currentStory.title;
  const summary = extractPublisherSummary(currentStory.summary, 180);
  const categoryLabel =
    currentStory.primaryCategoryDisplayName || currentStory.primaryCategory || "Global Intelligence";
  const locationLabel = formatSpotlightLocation(currentStory);
  const precisionBadge =
    currentStory.locationPrecision === "COUNTRY"
      ? "Country hub"
      : currentStory.locationPrecision === "REGION"
        ? "Region"
        : null;
  const publisherLabel =
    currentStory.publisherName || currentStory.publisherDomain || currentStory.sourceName || "First-Party Archive";

  // Distinguish article publication time from collector ingestion time honestly
  const publishedAgo = formatSpotlightTimeAgo(currentStory.publishedAt);
  const collectedAgo = formatSpotlightTimeAgo(currentStory.collectedAt);
  const storyTimestampLabel = publishedAgo
    ? `Published ${publishedAgo}`
    : collectedAgo
      ? `Collected ${collectedAgo}`
      : null;

  const editorialBadge = currentStory.editorialBadge ?? null;
  const relatedCoverage = currentStory.relatedCoverage ?? [];
  const outletCount = Math.max(1, currentStory.corroborationCount ?? 1);

  const feedCheckedAgo = formatSpotlightTimeAgo(lastUpdatedAt);
  const lastCollectionAgo = formatSpotlightTimeAgo(collectionStatus?.lastSuccessfulCollectionAt);
  const latestStoryAgo = formatSpotlightTimeAgo(collectionStatus?.latestArticlePublishedAt);
  // Distinguish the three clocks explicitly: publication time, last successful
  // collection, and the UI/API refresh. "Checked just now" must never imply that
  // the underlying archive itself is fresh.
  const freshnessFooterText = [
    latestStoryAgo ? `Latest story ${latestStoryAgo}` : null,
    lastCollectionAgo ? `Collected ${lastCollectionAgo}` : null,
    feedCheckedAgo ? `Checked ${feedCheckedAgo}` : null,
  ]
    .filter(Boolean)
    .join(" · ") || null;

  const lastCollectionMs = collectionStatus?.lastSuccessfulCollectionAt
    ? Date.parse(collectionStatus.lastSuccessfulCollectionAt)
    : Number.NaN;
  const collectionOverdue =
    (collectionStatus?.dueSourcesCount ?? 0) > 0 &&
    (!Number.isFinite(lastCollectionMs) || Date.now() - lastCollectionMs > 60 * 60_000);

  const isStaleOrDelayed =
    refreshFailed ||
    collectionOverdue ||
    collectionStatus?.dataFreshness === "STALE" ||
    collectionStatus?.dataFreshness === "ERROR" ||
    collectionStatus?.processingDelayed === true ||
    collectionStatus?.lastCollectionStatus === "FAILED" ||
    collectionStatus?.lastCollectionStatus === "TIMED_OUT";

  const staleNotice = refreshFailed
    ? "Live data temporarily unavailable — showing last verified stories."
    : collectionStatus?.lastCollectionError
      ? sanitizeUserFacingErrorMessage(
          collectionStatus.lastCollectionError,
          "Live data temporarily unavailable"
        )
      : collectionStatus?.processingDelayed
        ? "Article processing in progress — showing last verified archive."
        : collectionOverdue || collectionStatus?.dataFreshness === "STALE"
          ? lastCollectionAgo
            ? `Collection delayed (last synced ${lastCollectionAgo}) — showing last verified stories.`
            : "Collection delayed — showing last verified archive stories."
          : collectionStatus?.latestArticlePublishedAt
            ? `Latest archive story published ${formatSpotlightTimeAgo(collectionStatus.latestArticlePublishedAt) ?? "earlier"}.`
            : "Collection delayed — showing last verified archive stories.";

  const dotHalf = Math.floor(MAX_VISIBLE_DOTS / 2);
  let dotStart = Math.max(0, safeIndex - dotHalf);
  const dotEnd = Math.min(total, dotStart + MAX_VISIBLE_DOTS);
  if (dotEnd - dotStart < MAX_VISIBLE_DOTS) {
    dotStart = Math.max(0, dotEnd - MAX_VISIBLE_DOTS);
  }
  const visibleDots = displayedStories.slice(dotStart, dotEnd);
  const pendingNewCount = pendingQueue?.newlyArrivedIds.length ?? 0;

  return (
    <section
      aria-label="Global Pulse Top Stories"
      data-testid="home-spotlight-card"
      data-story-id={currentStory.id}
      data-pending-new-count={pendingNewCount}
      data-mobile-collapsed={mobileCollapsed ? "true" : "false"}
      onKeyDown={handleKeyDown}
      className="ep-gradient-border rounded-2xl border border-[#26344A] bg-[#0D1422]/90 backdrop-blur-xl p-3 sm:p-5 md:p-6 shadow-2xl space-y-2 sm:space-y-3.5 min-h-[244px] md:min-h-[430px]"
    >
      {/* Header Label + Honest Classification Badges + Counter */}
      <div className="flex items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5 sm:gap-2 min-w-0">
          <span
            title="Top Stories & Trending Intelligence ranked by event severity, recency, publisher trust, and independent coverage"
            className="inline-flex items-center gap-1.5 text-[10px] sm:text-[11px] font-mono font-semibold uppercase tracking-[0.16em] text-[#38BDF8]"
          >
            <span className="relative flex h-2 w-2">
              {!isPaused && (
                <span className="animate-ping motion-reduce:hidden absolute inline-flex h-full w-full rounded-full bg-[#F472D0] opacity-75" />
              )}
              <span
                className={`relative inline-flex h-2 w-2 rounded-full ${
                  isPaused ? "bg-[#A5B2C8]" : "bg-[#F472D0]"
                }`}
              />
            </span>
            <span>Top Stories</span>
          </span>

          {editorialBadge && (
            <span
              data-testid="home-spotlight-editorial-badge"
              className={`rounded-full px-2 py-0.5 text-[10px] font-semibold uppercase tracking-wide ${
                editorialBadge.tone === "amber"
                  ? "border border-[#FBBF24]/50 bg-[#FBBF24]/15 text-[#FBBF24]"
                  : editorialBadge.tone === "violet"
                    ? "border border-[#F472D0]/45 bg-[#F472D0]/15 text-[#F472D0]"
                    : "border border-[#38BDF8]/45 bg-[#38BDF8]/15 text-[#38BDF8]"
              }`}
            >
              {editorialBadge.label}
            </span>
          )}

          <span
            data-testid="home-spotlight-category"
            className="hidden sm:inline-flex rounded-full border border-[#8B5CF6]/45 bg-[#8B5CF6]/15 px-2 py-0.5 text-[10px] sm:text-[11px] font-medium text-[#C4B5FD] truncate max-w-[165px]"
          >
            {categoryLabel}
          </span>
        </div>

        <div className="flex items-center gap-1.5 shrink-0">
          <span
            data-testid="home-spotlight-counter"
            className="text-[11px] font-mono text-[#A5B2C8]"
          >
            {String(safeIndex + 1).padStart(2, "0")} / {String(total).padStart(2, "0")}
          </span>
          <button
            type="button"
            onClick={toggleMobileCollapsed}
            data-testid="spotlight-mobile-toggle-btn"
            aria-expanded={!mobileCollapsed}
            aria-label={mobileCollapsed ? "Expand top stories" : "Collapse top stories"}
            className="flex md:hidden min-h-[32px] min-w-[32px] items-center justify-center rounded-lg border border-[#26344A] bg-[#121B2C]/85 text-[#A5B2C8] hover:text-[#38BDF8] transition-colors"
          >
            {mobileCollapsed ? (
              <ChevronDown className="h-3.5 w-3.5" />
            ) : (
              <ChevronUp className="h-3.5 w-3.5" />
            )}
          </button>
        </div>
      </div>

      {/* Honest Stale / Delayed Feed Banner */}
      {isStaleOrDelayed && (
        <div
          data-testid="home-stale-banner"
          className={`${mobileCollapsed ? "hidden md:flex" : "flex"} items-center gap-2 rounded-xl border border-[#FBBF24]/30 bg-[#FBBF24]/10 px-2.5 py-1.5 text-[11px] text-[#FBBF24]`}
        >
          <AlertCircle className="h-3.5 w-3.5 shrink-0" />
          <span className="truncate">{staleNotice}</span>
        </div>
      )}

      {/* Smooth Transitioning Story Body */}
      <div
        key={currentStory.id}
        className={`${
          mobileCollapsed ? "hidden md:block" : "block"
        } space-y-1.5 sm:space-y-2.5 transition-opacity duration-300 motion-reduce:transition-none`}
      >
        {locationLabel && (
          <div className="flex flex-wrap items-center justify-between gap-2">
            <div
              data-testid="home-spotlight-location"
              className="inline-flex items-center gap-1 text-[11px] font-medium text-[#38BDF8] min-w-0"
            >
              <MapPin className="h-3 w-3 shrink-0" />
              <span className="truncate">{locationLabel}</span>
              {precisionBadge && (
                <span className="rounded border border-[#26344A] bg-[#121B2C] px-1.5 py-0.5 text-[9px] font-normal uppercase tracking-wide text-[#A5B2C8]">
                  {precisionBadge}
                </span>
              )}
            </div>

            {onFocusStoryOnGlobe &&
              typeof currentStory.latitude === "number" &&
              typeof currentStory.longitude === "number" && (
                <button
                  type="button"
                  onClick={() => {
                    setIsPaused(true);
                    onFocusStoryOnGlobe(currentStory);
                  }}
                  data-testid="spotlight-focus-globe-btn"
                  className="inline-flex items-center gap-1 rounded-lg px-1.5 py-0.5 text-[10px] font-medium text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#38BDF8] transition-colors"
                >
                  <Crosshair className="h-3 w-3" />
                  <span>Focus globe</span>
                </button>
              )}
          </div>
        )}

        <h1
          data-testid="home-spotlight-headline"
          className="text-[15px] sm:text-xl md:text-[1.45rem] lg:text-[1.65rem] font-semibold leading-snug tracking-tight text-[#F4F7FF] line-clamp-2 md:line-clamp-3 break-words min-h-[2.75em] md:min-h-[4.125em]"
        >
          {headline}
        </h1>

        {summary && (
          <p className="hidden sm:line-clamp-2 text-xs md:text-sm leading-relaxed text-[#A5B2C8]">
            {summary}
          </p>
        )}

        {/* Grounded Publisher Attribution & Published Timestamp */}
        <div className="flex flex-wrap items-center justify-between gap-2 pt-0.5 text-[11px] text-[#A5B2C8]">
          <div className="flex flex-wrap items-center gap-2 min-w-0">
            <span
              data-testid="home-spotlight-publisher"
              className="inline-flex items-center gap-1 font-medium text-[#F4F7FF] truncate max-w-[180px]"
            >
              <Newspaper className="h-3 w-3 text-[#38BDF8] shrink-0" />
              <span className="truncate">{publisherLabel}</span>
            </span>

            {storyTimestampLabel && (
              <>
                <span aria-hidden="true" className="text-[#26344A]">
                  ·
                </span>
                <span
                  data-testid="home-spotlight-time"
                  title={
                    collectedAgo
                      ? `Collected into EARTHPULSE archive ${collectedAgo}`
                      : undefined
                  }
                  className="inline-flex items-center gap-1"
                >
                  <Clock className="h-3 w-3 text-[#8B5CF6]" />
                  <span>{storyTimestampLabel}</span>
                </span>
              </>
            )}

            {outletCount > 1 &&
              (relatedCoverage.length > 0 ? (
                <button
                  type="button"
                  onClick={() => setShowCoverage((prev) => !prev)}
                  data-testid="spotlight-outlets-btn"
                  aria-expanded={showCoverage}
                  className="hidden sm:inline-flex items-center gap-1 rounded-full border border-[#26344A] bg-[#121B2C] px-2 py-0.5 text-[10px] text-[#38BDF8] hover:border-[#8B5CF6]/60 transition-colors"
                >
                  <span>{outletCount} outlets</span>
                </button>
              ) : (
                <span
                  data-testid="spotlight-outlets-badge"
                  className="hidden sm:inline-flex rounded-full border border-[#26344A] bg-[#121B2C] px-2 py-0.5 text-[10px] text-[#38BDF8]"
                >
                  {outletCount} outlets
                </span>
              ))}
          </div>

          {isSafeHttpUrl(currentStory.canonicalUrl) && (
            <a
              href={currentStory.canonicalUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="inline-flex items-center gap-1 text-[11px] font-medium text-[#38BDF8] hover:text-[#F472D0] transition-colors shrink-0"
            >
              <span>Read</span>
              <ExternalLink className="h-3 w-3" />
            </a>
          )}
        </div>

        {/* Access to Additional Verified Event Coverage When Available */}
        {showCoverage && relatedCoverage.length > 0 && (
          <div
            data-testid="spotlight-related-coverage"
            className="rounded-xl border border-[#26344A] bg-[#080D18]/90 px-3 py-2 space-y-1.5"
          >
            <div className="text-[10px] font-mono uppercase tracking-wider text-[#7C8CA8]">
              Additional verified coverage
            </div>
            {relatedCoverage.slice(0, 3).map((cov) => (
              <div key={cov.id} className="flex items-center justify-between gap-2 text-[11px]">
                <span className="truncate text-[#A5B2C8]">
                  <strong className="font-medium text-[#F4F7FF]">{cov.publisherName}:</strong>{" "}
                  {sanitizeNewsText(cov.title) || cov.title}
                </span>
                {isSafeHttpUrl(cov.canonicalUrl) && (
                  <a
                    href={cov.canonicalUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="shrink-0 text-[#38BDF8] hover:text-[#F472D0]"
                    aria-label={`Read from ${cov.publisherName}`}
                  >
                    <ExternalLink className="h-3 w-3" />
                  </a>
                )}
              </div>
            ))}
          </div>
        )}
      </div>

      {/* Auto-Rotation Progress Bar & Interactive Controls */}
      <div className={`${mobileCollapsed ? "hidden md:block" : "block"} pt-0.5 sm:pt-1 space-y-2`}>
        <CarouselProgressBar
          durationMs={GLOBAL_PULSE_INTERVAL_MS}
          running={canRotate}
          paused={isPaused}
          restartKey={`${safeIndex}-${currentStory.id}-${isPaused ? "paused" : "play"}`}
          trackTestId="pulse-progress-track"
          barTestId="pulse-progress-bar"
        />

        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-1.5">
            <button
              type="button"
              onClick={handleManualPrev}
              disabled={!canRotate}
              data-testid="pulse-prev-btn"
              aria-label="Previous story"
              className="flex min-h-[40px] min-w-[40px] sm:min-h-[36px] sm:min-w-[36px] items-center justify-center rounded-xl border border-[#26344A] bg-[#121B2C]/85 text-[#F4F7FF] hover:border-[#8B5CF6]/70 hover:bg-[#172238] disabled:opacity-40 transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <ChevronLeft className="h-4 w-4" />
            </button>

            <button
              type="button"
              onClick={togglePause}
              disabled={!canRotate}
              data-testid="pulse-play-pause-btn"
              aria-label={isPaused ? "Resume rotation" : "Pause rotation"}
              aria-pressed={isPaused}
              className={`flex min-h-[40px] sm:min-h-[36px] items-center justify-center gap-1.5 rounded-xl border border-[#26344A] bg-[#121B2C]/85 text-[#38BDF8] hover:border-[#F472D0]/65 hover:bg-[#172238] disabled:opacity-40 transition-colors focus:outline-none focus:ring-2 focus:ring-[#8B5CF6] ${
                isPaused ? "px-2.5 min-w-[40px] sm:min-w-[36px]" : "min-w-[40px] sm:min-w-[36px]"
              }`}
            >
              {isPaused ? (
                <>
                  <Play className="h-3.5 w-3.5" />
                  <span className="text-[11px] font-medium">Resume</span>
                </>
              ) : (
                <Pause className="h-3.5 w-3.5" />
              )}
            </button>

            <button
              type="button"
              onClick={handleManualNext}
              disabled={!canRotate}
              data-testid="pulse-next-btn"
              aria-label="Next story"
              className="flex min-h-[40px] min-w-[40px] sm:min-h-[36px] sm:min-w-[36px] items-center justify-center rounded-xl border border-[#26344A] bg-[#121B2C]/85 text-[#F4F7FF] hover:border-[#8B5CF6]/70 hover:bg-[#172238] disabled:opacity-40 transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <ChevronRight className="h-4 w-4" />
            </button>
          </div>

          <div className="flex items-center gap-1" role="tablist" aria-label="Spotlight story selector">
            {visibleDots.map((story, offset) => {
              const idx = dotStart + offset;
              return (
                <button
                  key={story.id}
                  type="button"
                  role="tab"
                  aria-selected={idx === safeIndex}
                  aria-label={`Show story ${idx + 1}`}
                  onClick={() => commitTransition({ storyId: story.id }, true)}
                  className={`${
                    offset >= 5 ? "hidden sm:inline-block" : "inline-block"
                  } h-1.5 rounded-full transition-all ${
                    idx === safeIndex
                      ? "w-4 sm:w-5 bg-gradient-to-r from-[#38BDF8] via-[#8B5CF6] to-[#F472D0]"
                      : "w-1.5 bg-[#26344A] hover:bg-[#A5B2C8]/60"
                  }`}
                />
              );
            })}
          </div>
        </div>

        {/* Truthful Server Freshness Metadata (Collection Time vs Feed Update Check) */}
        {freshnessFooterText && (
          <div className="flex items-center justify-between pt-0.5 text-[10px] sm:text-[11px] font-mono text-[#7C8CA8]">
            <span data-testid="home-feed-last-updated" className="truncate">
              {isRefreshing ? "Checking feed…" : freshnessFooterText}
            </span>
            {pendingNewCount > 0 && (
              <span className="shrink-0 text-[#38BDF8]">
                {pendingNewCount} new queued
              </span>
            )}
          </div>
        )}
      </div>
    </section>
  );
}

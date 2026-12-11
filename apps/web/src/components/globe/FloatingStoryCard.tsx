"use client";

import React, { useEffect, useLayoutEffect, useRef, useState } from "react";
import {
  ChevronLeft,
  ChevronRight,
  Crosshair,
  ExternalLink,
  Globe2,
  Newspaper,
  Sparkles,
  X,
} from "lucide-react";
import {
  resolveStoryArticleIndex,
  type StoryCluster,
  type StoryClusterItem,
} from "@/features/news/storyClusters";
import { isValidHttpUrl } from "@/components/news/NewsDrawer";
import { sanitizeNewsText } from "@/features/news/textSanitizer";

export interface ScreenAnchorPoint {
  x: number;
  y: number;
  visible: boolean;
}

export interface FloatingCardLayout {
  left: number;
  top: number;
  width: number;
  cardAnchorX: number;
  cardAnchorY: number;
  showTether: boolean;
  tetherPath: string;
}

/**
 * Computes non-occluding placement inside the globe stage container for FloatingStoryCard +
 * curved SVG tether anchored toward the selected StoryCluster stage-local screen point.
 * Guarantees the card remains strictly within [sideMargin, stageWidth - rightSafe] and
 * [topSafe, stageHeight - bottomMargin], never overlapping external homepage panels.
 */
export function computeFloatingCardLayout(
  anchor: ScreenAnchorPoint | null | undefined,
  stageWidth: number,
  stageHeight: number
): FloatingCardLayout {
  const safeW = Math.max(260, stageWidth);
  const safeH = Math.max(240, stageHeight);
  const sideMargin = 16;
  const rightControlSafe = safeW >= 560 ? 84 : sideMargin; // Avoid right-side GlobeControls zoom stack
  const maxAllowedWidth = Math.max(220, safeW - sideMargin - rightControlSafe);
  const width = Math.min(352, maxAllowedWidth, Math.max(248, Math.floor(safeW * 0.34)));
  const approxCardHeight = Math.min(292, Math.max(190, safeH - 96));
  const topSafe = Math.min(76, Math.max(16, Math.floor(safeH * 0.1)));
  const bottomSafe = 16;
  const minLeft = sideMargin;
  const maxLeft = Math.max(minLeft, safeW - width - rightControlSafe);
  const maxTop = Math.max(topSafe, safeH - approxCardHeight - bottomSafe);

  const clampLeft = (val: number) => Math.max(minLeft, Math.min(maxLeft, val));
  const clampTop = (val: number) => Math.max(topSafe, Math.min(maxTop, val));

  if (!anchor || !anchor.visible || !Number.isFinite(anchor.x) || !Number.isFinite(anchor.y)) {
    const fallbackLeft = clampLeft(24);
    // Clear bottom-left TimeScrubberHUD (~56px tall) cleanly when cluster rotates behind horizon
    const fallbackTop = Math.max(topSafe, Math.min(maxTop, safeH - approxCardHeight - 68));
    return {
      left: Math.round(fallbackLeft),
      top: Math.round(fallbackTop),
      width,
      cardAnchorX: fallbackLeft + width / 2,
      cardAnchorY: fallbackTop + approxCardHeight / 2,
      showTether: false,
      tetherPath: "",
    };
  }

  const gap = 36;
  const fitsRight = anchor.x + gap + width <= safeW - rightControlSafe;
  const fitsLeft = anchor.x - gap - width >= minLeft;

  let left: number;
  let top: number;

  if (fitsRight) {
    left = clampLeft(anchor.x + gap);
    top = clampTop(anchor.y - approxCardHeight * 0.42);
  } else if (fitsLeft) {
    left = clampLeft(anchor.x - gap - width);
    top = clampTop(anchor.y - approxCardHeight * 0.42);
  } else {
    // Narrow stage or corner pin: place cleanly below or above pin without covering the pin itself
    left = clampLeft(anchor.x - width / 2);
    const fitsBelow = anchor.y + gap + approxCardHeight <= safeH - bottomSafe;
    top = fitsBelow
      ? clampTop(anchor.y + gap)
      : clampTop(anchor.y - gap - approxCardHeight);
  }

  const clampedAnchorX = Math.max(0, Math.min(safeW, anchor.x));
  const clampedAnchorY = Math.max(0, Math.min(safeH, anchor.y));

  let cardAnchorX: number;
  let cardAnchorY: number;

  if (clampedAnchorX < left) {
    cardAnchorX = left;
    cardAnchorY = Math.max(top + 24, Math.min(top + approxCardHeight - 24, clampedAnchorY));
  } else if (clampedAnchorX > left + width) {
    cardAnchorX = left + width;
    cardAnchorY = Math.max(top + 24, Math.min(top + approxCardHeight - 24, clampedAnchorY));
  } else {
    cardAnchorX = Math.max(left + 24, Math.min(left + width - 24, clampedAnchorX));
    cardAnchorY = clampedAnchorY <= top ? top : top + approxCardHeight;
  }

  const midX = Math.round((clampedAnchorX + cardAnchorX) / 2);
  const tetherPath = `M ${clampedAnchorX.toFixed(1)} ${clampedAnchorY.toFixed(1)} Q ${midX} ${clampedAnchorY.toFixed(1)} ${cardAnchorX.toFixed(1)} ${cardAnchorY.toFixed(1)}`;

  return {
    left: Math.round(left),
    top: Math.round(top),
    width,
    cardAnchorX,
    cardAnchorY,
    showTether: true,
    tetherPath,
  };
}

/**
 * Deduplicates a cluster's source articles by canonical original-article URL while
 * preserving first-seen order so multi-source lists never repeat the same source.
 */
export function dedupeSourceArticles(articles: readonly StoryClusterItem[]): StoryClusterItem[] {
  const seen = new Set<string>();
  const deduped: StoryClusterItem[] = [];
  for (const article of articles) {
    const key = (article.canonicalUrl || `${article.publisherName}::${article.id}`).trim();
    if (seen.has(key)) continue;
    seen.add(key);
    deduped.push(article);
  }
  return deduped;
}

/**
 * Resolves the actionable source list for the floating story card: deduplicated articles
 * that carry a safe, valid original-article URL (http/https only).
 */
export function resolveValidSourceArticles(
  articles: readonly StoryClusterItem[]
): StoryClusterItem[] {
  const deduped = dedupeSourceArticles(articles);
  return deduped.filter((article) => isValidHttpUrl(article.canonicalUrl));
}

function formatCompactRelativeTime(iso?: string | null): string {
  if (!iso) return "Recent";
  const parsed = Date.parse(iso);
  if (!Number.isFinite(parsed)) return "Recent";
  const diffMin = Math.max(0, Math.floor((Date.now() - parsed) / 60_000));
  if (diffMin < 60) return `${Math.max(1, diffMin)}m ago`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}h ago`;
  return `${Math.floor(diffHr / 24)}d ago`;
}

export interface FloatingStoryCardProps {
  cluster: StoryCluster | null;
  anchor: ScreenAnchorPoint | null;
  onClose: () => void;
  onLocateOnGlobe: (cluster: StoryCluster) => void;
  onViewStories: (cluster: StoryCluster) => void;
  onOpenIntelligence?: (clusterId: string) => void;
}

export function FloatingStoryCard({
  cluster,
  anchor,
  onClose,
  onLocateOnGlobe,
  onViewStories,
  onOpenIntelligence,
}: FloatingStoryCardProps) {
  const [storyIndex, setStoryIndex] = useState(0);
  const [viewportWidth, setViewportWidth] = useState(1280);
  const [stageBounds, setStageBounds] = useState<{
    left: number;
    top: number;
    width: number;
    height: number;
  }>({ left: 0, top: 0, width: 900, height: 800 });
  const overlayRootRef = useRef<HTMLDivElement | null>(null);
  const prevClusterIdRef = useRef<string | null>(null);
  const activeArticleKeyRef = useRef<string | null>(null);
  const sourcesPanelRef = useRef<HTMLDivElement | null>(null);
  const [isSourcesOpen, setIsSourcesOpen] = useState(false);

  // Measure the enclosing globe stage so card & tether coordinates stay strictly inside it
  useLayoutEffect(() => {
    if (typeof window === "undefined") return;
    const measure = () => {
      setViewportWidth(window.innerWidth);
      const el = overlayRootRef.current;
      if (!el) return;
      const rect = el.getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) {
        setStageBounds({
          left: rect.left,
          top: rect.top,
          width: rect.width,
          height: rect.height,
        });
      }
    };
    measure();

    let ro: ResizeObserver | null = null;
    if (typeof ResizeObserver !== "undefined" && overlayRootRef.current) {
      ro = new ResizeObserver(measure);
      ro.observe(overlayRootRef.current);
    }
    window.addEventListener("resize", measure);
    return () => {
      window.removeEventListener("resize", measure);
      ro?.disconnect();
    };
  }, [cluster?.id]);

  // Preserve reading position when articles refresh within the same cluster; reset only on new cluster ID
  useEffect(() => {
    const nextClusterId = cluster?.id ?? null;
    if (prevClusterIdRef.current !== nextClusterId) {
      prevClusterIdRef.current = nextClusterId;
      activeArticleKeyRef.current = null;
      setStoryIndex(0);
      return;
    }
    if (!cluster) return;
    setStoryIndex((prevIdx) => {
      const resolved = resolveStoryArticleIndex(
        cluster.articles,
        activeArticleKeyRef.current,
        prevIdx
      );
      return resolved;
    });
  }, [cluster]);

  // Support Left / Right arrow story cycling when cluster card is focused/open
  useEffect(() => {
    if (!cluster || cluster.articles.length <= 1) return;
    const handleArrows = (e: KeyboardEvent) => {
      const activeTag = (document.activeElement as HTMLElement | null)?.tagName;
      if (activeTag === "INPUT" || activeTag === "TEXTAREA" || activeTag === "SELECT") return;
      if (e.key === "ArrowRight") {
        e.preventDefault();
        setStoryIndex((prev) => {
          const next = (prev + 1) % cluster.articles.length;
          const nextItem = cluster.articles[next];
          activeArticleKeyRef.current = nextItem?.id || nextItem?.canonicalUrl || null;
          return next;
        });
      } else if (e.key === "ArrowLeft") {
        e.preventDefault();
        setStoryIndex((prev) => {
          const next = (prev - 1 + cluster.articles.length) % cluster.articles.length;
          const nextItem = cluster.articles[next];
          activeArticleKeyRef.current = nextItem?.id || nextItem?.canonicalUrl || null;
          return next;
        });
      }
    };
    document.addEventListener("keydown", handleArrows);
    return () => document.removeEventListener("keydown", handleArrows);
  }, [cluster]);

  // Close the multi-source reader when the selected cluster changes
  useEffect(() => {
    setIsSourcesOpen(false);
  }, [cluster?.id]);

  // Scroll the sources panel into view inside the bounded floating card when opened
  useEffect(() => {
    if (!isSourcesOpen) return;
    const panelEl = sourcesPanelRef.current;
    if (panelEl) {
      panelEl.scrollIntoView({ block: "nearest" });
    }
  }, [isSourcesOpen]);

  // Close the multi-source reader with Escape for keyboard users
  useEffect(() => {
    if (!isSourcesOpen) return;
    const handleSourcesEscape = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.preventDefault();
        setIsSourcesOpen(false);
      }
    };
    document.addEventListener("keydown", handleSourcesEscape);
    return () => document.removeEventListener("keydown", handleSourcesEscape);
  }, [isSourcesOpen]);

  if (!cluster) return null;

  const articles = cluster.articles;
  const safeIdx = articles.length > 0 ? Math.min(storyIndex, articles.length - 1) : 0;
  const activeArticle: StoryClusterItem | undefined = articles[safeIdx];
  if (activeArticle) {
    activeArticleKeyRef.current = activeArticle.id || activeArticle.canonicalUrl || null;
  }
  const rawHeadline = activeArticle?.title || cluster.title;
  const headline = sanitizeNewsText(rawHeadline) || "Live story update";
  const publisherLabel = activeArticle?.publisherName || "Verified First-Party Source";
  const categoryLabel =
    activeArticle?.primaryCategoryDisplayName || cluster.primaryCategoryDisplayName;
  const pubRaw = activeArticle?.publishedAt || cluster.latestPublishedAt;
  const collRaw = activeArticle?.collectedAt || cluster.latestCollectedAt;
  const timeLabel = pubRaw
    ? `Published ${formatCompactRelativeTime(pubRaw)}`
    : collRaw
      ? `Collected ${formatCompactRelativeTime(collRaw)}`
      : "Recent";
  const precisionLabel =
    cluster.locationPrecision === "CITY"
      ? "City"
      : cluster.locationPrecision === "REGION"
        ? "Region"
        : cluster.locationPrecision === "COUNTRY"
          ? "Country hub"
          : null;
  const canOpenUrl = isValidHttpUrl(activeArticle?.canonicalUrl);
  const sources = resolveValidSourceArticles(articles);

  const isDesktop = viewportWidth >= 768;
  const stageLocalAnchor: ScreenAnchorPoint | null =
    anchor && Number.isFinite(anchor.x) && Number.isFinite(anchor.y)
      ? {
          x: anchor.x - stageBounds.left,
          y: anchor.y - stageBounds.top,
          visible: anchor.visible,
        }
      : null;
  const desktopLayout = computeFloatingCardLayout(
    stageLocalAnchor,
    stageBounds.width,
    stageBounds.height
  );

  const accentBadgeClass =
    cluster.accentTone === "amber"
      ? "border-[#F472D0]/50 bg-[#F472D0]/15 text-[#F9A8D4]"
      : cluster.accentTone === "violet"
        ? "border-[#8B5CF6]/50 bg-[#8B5CF6]/15 text-[#C4B5FD]"
        : "border-[#38BDF8]/45 bg-[#38BDF8]/12 text-[#7DD3FC]";

  const statusLabel = cluster.isBreaking
    ? "Breaking"
    : cluster.evolutionState
      ? cluster.evolutionState
      : cluster.sourceCount >= 2
        ? `${cluster.sourceCount} Sources`
        : "Verified Report";

  const handleHeadlineActivate = () => {
    if (canOpenUrl && activeArticle?.canonicalUrl) {
      window.open(activeArticle.canonicalUrl, "_blank", "noopener,noreferrer");
    } else {
      onViewStories(cluster);
    }
  };

  const renderCardBody = (isMobileLayout: boolean) => (
    <div className={isMobileLayout ? "space-y-2.5" : "space-y-3"}>
      {/* Top Status & Close Row */}
      <div className="flex items-start justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5 min-w-0">
          <span
            className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[11px] font-medium ${accentBadgeClass}`}
            data-testid="floating-story-status-badge"
          >
            <Sparkles className="h-3 w-3 shrink-0" />
            <span>{statusLabel}</span>
          </span>
          <span className="rounded-full border border-[#26344A] bg-[#121B2C] px-2 py-0.5 text-[11px] text-[#A5B2C8]">
            {cluster.scopeLabel}
          </span>
          <span className="text-[11px] text-[#A5B2C8]">
            {`${cluster.storyCount} ${cluster.storyCount === 1 ? "story" : "stories"} · ${cluster.sourceCount} ${
              cluster.sourceCount === 1 ? "source" : "sources"
            }`}
          </span>
        </div>

        <button
          type="button"
          onClick={onClose}
          aria-label="Close Story Card"
          data-testid="floating-story-close-btn"
          className="flex min-h-[44px] min-w-[44px] md:min-h-[36px] md:min-w-[36px] shrink-0 items-center justify-center rounded-xl text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#F4F7FF] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
        >
          <X className="h-4 w-4" />
        </button>
      </div>

      {/* Location & Carousel Pager */}
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-1.5 min-w-0">
          <p
            className="text-xs font-medium text-[#38BDF8] truncate"
            data-testid="floating-story-location"
          >
            {cluster.locationName}
          </p>
          {precisionLabel && (
            <span
              data-testid="floating-story-precision"
              className="shrink-0 rounded border border-[#26344A] bg-[#0D1422] px-1.5 py-0.5 text-[10px] text-[#7C8CA8]"
            >
              {precisionLabel}
            </span>
          )}
          {(cluster.aggregatedClusterCount ?? 0) > 1 && (
            <span
              data-testid="floating-story-aggregate"
              title="This marker groups nearby stories at the current zoom level"
              className="shrink-0 rounded border border-[#26344A] bg-[#0D1422] px-1.5 py-0.5 text-[10px] text-[#FB923C]"
            >
              {`+${cluster.aggregatedClusterCount! - 1} nearby`}
            </span>
          )}
        </div>

        {articles.length > 1 && (
          <div className="flex shrink-0 items-center gap-1 text-xs text-[#A5B2C8]">
            <button
              type="button"
              onClick={() =>
                setStoryIndex((prev) => {
                  const next = (prev - 1 + articles.length) % articles.length;
                  const nextItem = articles[next];
                  activeArticleKeyRef.current = nextItem?.id || nextItem?.canonicalUrl || null;
                  return next;
                })
              }
              aria-label="Previous story"
              data-testid="floating-story-prev-btn"
              className="flex min-h-[36px] min-w-[36px] items-center justify-center rounded-lg border border-[#26344A] bg-[#121B2C] text-[#F4F7FF] hover:border-[#38BDF8]/50 hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <ChevronLeft className="h-3.5 w-3.5" />
            </button>
            <span className="px-1.5 font-mono text-[11px]" data-testid="floating-story-pager">
              {safeIdx + 1}/{articles.length}
            </span>
            <button
              type="button"
              onClick={() =>
                setStoryIndex((prev) => {
                  const next = (prev + 1) % articles.length;
                  const nextItem = articles[next];
                  activeArticleKeyRef.current = nextItem?.id || nextItem?.canonicalUrl || null;
                  return next;
                })
              }
              aria-label="Next story"
              data-testid="floating-story-next-btn"
              className="flex min-h-[36px] min-w-[36px] items-center justify-center rounded-lg border border-[#26344A] bg-[#121B2C] text-[#F4F7FF] hover:border-[#38BDF8]/50 hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <ChevronRight className="h-3.5 w-3.5" />
            </button>
          </div>
        )}
      </div>

      {/* Clickable Headline & Grounded Provenance */}
      <div className="space-y-1.5">
        <button
          type="button"
          onClick={handleHeadlineActivate}
          data-testid="floating-story-headline-btn"
          className="group w-full text-left focus:outline-none"
        >
          <h3
            className={`${
              isMobileLayout ? "text-[16px]" : "text-[16px]"
            } font-semibold leading-snug text-[#F4F7FF] group-hover:text-[#38BDF8] transition-colors line-clamp-3`}
          >
            {headline}
            {canOpenUrl && (
              <ExternalLink className="ml-1.5 inline h-3.5 w-3.5 text-[#38BDF8] opacity-80 group-hover:opacity-100" />
            )}
          </h3>
        </button>

        <div className="flex flex-wrap items-center gap-1.5 text-xs text-[#A5B2C8]">
          <span className="font-medium text-[#F4F7FF]">{publisherLabel}</span>
          <span>·</span>
          <span>{timeLabel}</span>
          <span>·</span>
          <span className="truncate max-w-[160px]">{categoryLabel}</span>
        </div>
      </div>

      {/* Actions */}
      <div className="flex flex-wrap items-center gap-2 pt-1 border-t border-[#1B2638]">
        {cluster.backendClusterId && onOpenIntelligence ? (
          <button
            type="button"
            onClick={() => onOpenIntelligence(cluster.backendClusterId!)}
            data-testid="floating-story-intel-btn"
            className="ep-btn-primary flex min-h-[40px] flex-1 items-center justify-center gap-1.5 rounded-xl px-3 text-xs font-semibold transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
          >
            <Sparkles className="h-3.5 w-3.5" />
            <span>Open Intelligence</span>
          </button>
        ) : (
          <button
            type="button"
            onClick={() => onViewStories(cluster)}
            data-testid="floating-story-view-btn"
            className="ep-btn-primary flex min-h-[40px] flex-1 items-center justify-center gap-1.5 rounded-xl px-3 text-xs font-semibold transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
          >
            <Newspaper className="h-3.5 w-3.5" />
            <span>View Stories</span>
          </button>
        )}

        {canOpenUrl && activeArticle?.canonicalUrl && (
          <a
            href={activeArticle.canonicalUrl}
            target="_blank"
            rel="noopener noreferrer"
            data-testid="floating-story-read-original-btn"
            className="flex min-h-[40px] items-center justify-center gap-1.5 rounded-xl border border-[#38BDF8]/50 bg-[#38BDF8]/10 px-3 text-xs font-semibold text-[#38BDF8] transition-colors hover:bg-[#38BDF8]/20 focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
          >
            <ExternalLink className="h-3.5 w-3.5" />
            <span>Read Original Article</span>
          </a>
        )}

        {cluster.backendClusterId && (
          <button
            type="button"
            onClick={() => onViewStories(cluster)}
            data-testid="floating-story-view-btn"
            className="flex min-h-[40px] items-center justify-center gap-1.5 rounded-xl border border-[#26344A] bg-[#121B2C] px-3 text-xs font-medium text-[#F4F7FF] hover:border-[#38BDF8]/50 hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
          >
            <Newspaper className="h-3.5 w-3.5" />
            <span>Feed</span>
          </button>
        )}

        {sources.length > 1 && (
          <button
            type="button"
            onClick={() => setIsSourcesOpen(true)}
            aria-expanded={isSourcesOpen}
            aria-controls="floating-story-sources-list"
            data-testid="floating-story-sources-btn"
            className="flex min-h-[40px] items-center justify-center gap-1.5 rounded-xl border border-[#26344A] bg-[#121B2C] px-3 text-xs font-medium text-[#F4F7FF] hover:border-[#38BDF8]/50 hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
          >
            <Globe2 className="h-3.5 w-3.5" />
            <span>Sources ({sources.length})</span>
          </button>
        )}

        <button
          type="button"
          onClick={() => onLocateOnGlobe(cluster)}
          data-testid="floating-story-locate-btn"
          title="Locate cluster on globe"
          className="flex min-h-[40px] items-center justify-center gap-1.5 rounded-xl border border-[#26344A] bg-[#121B2C] px-3 text-xs font-medium text-[#A5B2C8] hover:border-[#38BDF8]/50 hover:text-[#F4F7FF] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
        >
          <Crosshair className="h-3.5 w-3.5" />
          <span>Locate</span>
        </button>
      </div>

      {/* Multi-Source Reader Panel */}
      {isSourcesOpen && sources.length > 0 && (
        <div
          ref={sourcesPanelRef}
          data-testid="floating-story-sources"
          onClick={(e) => e.stopPropagation()}
          className="space-y-2 rounded-xl border border-[#26344A] bg-[#0D1422] p-3"
        >
          <div className="flex items-center justify-between">
            <span className="text-[11px] font-semibold uppercase tracking-wider text-[#A5B2C8]">
              Sources ({sources.length})
            </span>
            <button
              type="button"
              onClick={() => setIsSourcesOpen(false)}
              aria-label="Close sources"
              data-testid="floating-story-sources-close-btn"
              className="flex min-h-[32px] min-w-[32px] items-center justify-center rounded-lg text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#F4F7FF] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <X className="h-3.5 w-3.5" />
            </button>
          </div>

          <ul
            id="floating-story-sources-list"
            data-testid="floating-story-sources-list"
            className="max-h-[220px] space-y-2 overflow-y-auto"
          >
            {sources.map((source) => (
              <li
                key={source.id || source.canonicalUrl}
                className="space-y-1 rounded-lg border border-[#1B2638] bg-[#0A0F1A] p-2"
              >
                <p className="truncate text-[11px] font-semibold text-[#F4F7FF]">{source.publisherName}</p>
                <p className="line-clamp-2 text-[10px] leading-snug text-[#A5B2C8]">{source.title}</p>
                <div className="flex items-center justify-between gap-2">
                  <span className="truncate text-[10px] text-[#7C8CA8]">
                    {source.publishedAt ? `Published ${formatCompactRelativeTime(source.publishedAt)}` : "Published recently"}
                  </span>
                  {isValidHttpUrl(source.canonicalUrl) && (
                    <a
                      href={source.canonicalUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                      data-testid="floating-story-source-read-btn"
                      className="inline-flex shrink-0 items-center gap-1 rounded-lg border border-[#38BDF8]/40 bg-[#38BDF8]/10 px-2 py-1 text-[10px] font-semibold text-[#38BDF8] transition-colors hover:bg-[#38BDF8]/20 focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
                    >
                      <span>Read Article</span>
                      <ExternalLink className="h-2.5 w-2.5" />
                    </a>
                  )}
                </div>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );

  return (
    <div
      ref={overlayRootRef}
      data-testid="floating-story-stage-overlay"
      className="pointer-events-none absolute inset-0 z-30 overflow-hidden"
    >
      {/* Desktop: Stage-Anchored Floating Glass Card + Subtle Animated SVG Tether */}
      {isDesktop && (
        <div className="hidden md:block">
          {desktopLayout.showTether && stageLocalAnchor && (
            <svg
              className="pointer-events-none absolute inset-0 z-20 h-full w-full"
              aria-hidden="true"
              data-testid="floating-story-tether"
            >
              <defs>
                <linearGradient id="story-tether-grad" x1="0%" y1="0%" x2="100%" y2="0%">
                  <stop offset="0%" stopColor="#38BDF8" stopOpacity="0.9" />
                  <stop offset="55%" stopColor="#8B5CF6" stopOpacity="0.7" />
                  <stop offset="100%" stopColor="#F472D0" stopOpacity="0.55" />
                </linearGradient>
              </defs>
              <path
                d={desktopLayout.tetherPath}
                fill="none"
                stroke="url(#story-tether-grad)"
                strokeWidth="1.5"
                strokeDasharray="4 4"
              />
              <circle
                cx={stageLocalAnchor.x}
                cy={stageLocalAnchor.y}
                r="4"
                fill="#38BDF8"
                className="animate-pulse motion-reduce:animate-none"
              />
            </svg>
          )}

          <aside
            role="dialog"
            aria-label={`Story cluster details for ${cluster.locationName}`}
            data-testid="floating-story-card"
            onPointerDown={(e) => e.stopPropagation()}
            onWheel={(e) => e.stopPropagation()}
            style={{
              left: `${desktopLayout.left}px`,
              top: `${desktopLayout.top}px`,
              width: `${desktopLayout.width}px`,
              maxHeight: `${Math.max(180, stageBounds.height - desktopLayout.top - 16)}px`,
            }}
            className="ep-gradient-border pointer-events-auto absolute z-30 rounded-2xl border border-[#26344A] bg-[#0D1422]/95 backdrop-blur-xl p-4 shadow-2xl transition-[opacity,box-shadow,border-color] duration-150 ease-out motion-reduce:transition-none overflow-y-auto"
          >
            {renderCardBody(false)}
          </aside>
        </div>
      )}

      {/* Mobile (< 768px): Compact Docked Bottom Card scoped cleanly inside globe stage */}
      {!isDesktop && (
        <aside
          role="dialog"
          aria-label={`Story cluster details for ${cluster.locationName}`}
          data-testid="floating-story-card-mobile"
          onPointerDown={(e) => e.stopPropagation()}
          onWheel={(e) => e.stopPropagation()}
          className="ep-gradient-border pointer-events-auto md:hidden absolute inset-x-3 bottom-[max(0.75rem,env(safe-area-inset-bottom))] z-30 max-h-[48dvh] overflow-y-auto rounded-2xl border border-[#26344A] bg-[#0D1422]/95 backdrop-blur-xl p-3.5 shadow-2xl transition-opacity duration-150 ease-out motion-reduce:transition-none"
        >
          {renderCardBody(true)}
        </aside>
      )}
    </div>
  );
}

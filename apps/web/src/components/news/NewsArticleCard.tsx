"use client";

import React from "react";
import {
  ExternalLink,
  Flame,
  Layers,
  MapPin,
  ShieldAlert,
} from "lucide-react";
import { PersonalizedArticleDto } from "@/lib/api";
import { sanitizeNewsText, extractPublisherSummary } from "@/features/news/textSanitizer";

interface NewsArticleCardProps {
  article: PersonalizedArticleDto;
  formatTime: (dateString?: string | null) => string;
  canLinkUrl: (url?: string | null) => boolean;
  canLocateCoords: (lat?: number | null, lon?: number | null) => boolean;
  onLocate?: (coords: { lat: number; lon: number; heightKm: number; eventId?: string }) => void;
  onOpenEventIntelligence?: (clusterId?: string) => void;
}

export function NewsArticleCard({
  article,
  formatTime,
  canLinkUrl,
  canLocateCoords,
  onLocate,
  onOpenEventIntelligence,
}: NewsArticleCardProps) {
  const cleanTitle = sanitizeNewsText(article.title) || article.title;
  const cleanSummary = extractPublisherSummary(article.summary, 210);
  const locationLabel = [article.city, article.countryCode || article.country]
    .filter(Boolean)
    .slice(0, 2)
    .join(", ");

  return (
    <article
      data-testid="personalized-article-card"
      className="rounded-2xl border border-[#26344A] bg-[#0D1422]/85 p-4 transition-colors hover:border-[#38BDF8]/50 hover:bg-[#121B2C]/90"
    >
      {/* Publisher, Geo, Subtle Signal & Time */}
      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[#A5B2C8]">
        <div className="flex flex-wrap items-center gap-2 min-w-0">
          <span className="font-medium text-[#38BDF8] truncate">
            {article.publisherName || article.publisherDomain}
          </span>
          {locationLabel && (
            <span className="rounded-full bg-[#080D18] px-2 py-0.5 text-xs text-[#A5B2C8] border border-[#26344A]">
              {locationLabel}
            </span>
          )}
          {article.isBreaking && (
            <span className="inline-flex items-center gap-1 rounded-full bg-[#F87171]/15 border border-[#F87171]/35 px-2 py-0.5 text-xs font-medium text-[#F87171]">
              <Flame className="h-3 w-3" /> Breaking
            </span>
          )}
          {article.corroborationCount > 1 && (
            <span
              data-testid="article-corroboration-badge"
              className="inline-flex items-center gap-1 rounded-full bg-[#8B5CF6]/15 border border-[#8B5CF6]/35 px-2 py-0.5 text-xs font-medium text-[#C4B5FD]"
              title={`Reported by ${article.corroborationCount} independent sources`}
            >
              <Layers className="h-3 w-3" />
              <span>{article.corroborationCount} sources</span>
            </span>
          )}
        </div>

        <span
          className="text-xs text-[#A5B2C8] shrink-0"
          title={`Published: ${article.publishedAt || "Recent"}`}
        >
          {formatTime(article.publishedAt || article.collectedAt)}
        </span>
      </div>

      {/* Readable Headline */}
      <h4 className="mt-2.5 text-[17px] sm:text-[18px] md:text-[19px] font-semibold leading-snug text-[#F4F7FF] break-words">
        {cleanTitle}
      </h4>

      {/* Clean Publisher Excerpt */}
      {cleanSummary && (
        <p className="mt-2 text-[15px] md:text-sm leading-relaxed text-[#A5B2C8] line-clamp-3 break-words">
          {cleanSummary}
        </p>
      )}

      {/* Correlated Event Context (if matched) */}
      {article.correlatedEvent && (
        <div
          data-testid="correlated-event-card"
          className="mt-3 flex items-center justify-between gap-2 rounded-xl border border-[#26344A] bg-[#080D18]/80 px-3 py-2 text-xs text-[#A5B2C8]"
        >
          <span className="truncate font-medium text-[#F4F7FF]">
            {article.correlatedEvent.eventTitle}
          </span>
          <span className="shrink-0 uppercase text-[#38BDF8]">
            {article.correlatedEvent.eventCategory}
          </span>
        </div>
      )}

      {/* Calm Action Footer */}
      <div className="mt-3 flex flex-wrap items-center justify-between gap-2 pt-2.5 border-t border-[#1B2638] text-xs">
        <span className="text-[#A5B2C8] truncate max-w-[160px] sm:max-w-[200px]">
          {article.primaryCategoryDisplayName || article.sourceName || ""}
        </span>

        <div className="flex items-center gap-1.5 sm:gap-2">
          {canLocateCoords(article.latitude, article.longitude) && onLocate && (
            <button
              type="button"
              onClick={() =>
                onLocate({
                  lat: article.latitude!,
                  lon: article.longitude!,
                  heightKm: 500,
                })
              }
              className="inline-flex min-h-[40px] items-center gap-1 rounded-lg px-2.5 font-medium text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#38BDF8] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <MapPin className="h-3.5 w-3.5 text-[#38BDF8]" />
              <span>Locate</span>
            </button>
          )}
          {(article.clusterId || article.correlatedEvent) && onOpenEventIntelligence && (
            <button
              type="button"
              onClick={() => onOpenEventIntelligence(article.clusterId || undefined)}
              data-testid="open-event-intel-btn"
              className="inline-flex min-h-[40px] items-center gap-1 rounded-lg px-2.5 font-medium text-[#FBBF24] hover:bg-[#121B2C] transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <ShieldAlert className="h-3.5 w-3.5" />
              <span>Incident</span>
            </button>
          )}
          {canLinkUrl(article.canonicalUrl) && (
            <a
              href={article.canonicalUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="ep-btn-primary inline-flex min-h-[40px] items-center gap-1.5 rounded-lg px-3 font-medium transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]"
            >
              <span>Read</span>
              <ExternalLink className="h-3.5 w-3.5" />
            </a>
          )}
        </div>
      </div>
    </article>
  );
}

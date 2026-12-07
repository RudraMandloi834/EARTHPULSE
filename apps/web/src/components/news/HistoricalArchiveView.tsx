"use client";

import React, { useState, useEffect, useRef, useCallback } from "react";
import {
  Database,
  Search,
  RefreshCw,
  ExternalLink,
  Layers,
  Clock,
  MapPin,
  GitFork,
  ChevronLeft,
  ChevronRight,
  Filter,
  CheckCircle2,
  Building2,
  Globe2,
  AlertCircle,
} from "lucide-react";
import { Badge } from "@/components/ui/Badge";
import {
  ArchiveArticleDto,
  ArchiveStatsDto,
  fetchArchiveArticles,
  fetchArchiveStats,
  fetchArchiveSyndication,
} from "@/lib/api";
import { isValidHttpUrl, isValidCoordinates } from "./NewsDrawer";
import { DarkSelect } from "@/components/ui/DarkSelect";

export interface HistoricalArchiveViewProps {
  onSelectCoordinates?: (coords: { lat: number; lon: number; heightKm: number; eventId?: string }) => void;
}

export const ARCHIVE_CATEGORIES: Array<{ key: string; label: string }> = [
  { key: "", label: "All Categories" },
  { key: "POLITICS_GOVERNMENT", label: "Politics & Government" },
  { key: "BUSINESS_ECONOMY", label: "Business & Economy" },
  { key: "GEOPOLITICS_DEFENSE", label: "Geopolitics & Defense" },
  { key: "SCIENCE_TECHNOLOGY", label: "Science & Technology" },
  { key: "ENERGY_INFRASTRUCTURE", label: "Energy & Infrastructure" },
  { key: "BANKING_FINANCE", label: "Banking & Finance" },
  { key: "EDUCATION", label: "Education" },
  { key: "CRIME_PUBLIC_SAFETY", label: "Crime & Safety" },
  { key: "TECHNOLOGY_AI", label: "Technology & AI" },
  { key: "HEALTH", label: "Health & Medicine" },
  { key: "DISASTER_ACCIDENT", label: "Disasters & Emergency" },
  { key: "CLIMATE_ENVIRONMENT", label: "Climate & Environment" },
];

export const TIME_PRESETS: Array<{ key: string; label: string }> = [
  { key: "1h", label: "1h" },
  { key: "24h", label: "24h" },
  { key: "48h", label: "48h" },
  { key: "7d", label: "7d" },
  { key: "30d", label: "30d" },
  { key: "all", label: "All Time" },
];

export function HistoricalArchiveView({ onSelectCoordinates }: HistoricalArchiveViewProps) {
  const [stats, setStats] = useState<ArchiveStatsDto | null>(null);
  const [articles, setArticles] = useState<ArchiveArticleDto[]>([]);
  const [isLoading, setIsLoading] = useState<boolean>(false);
  const [timePreset, setTimePreset] = useState<string>("all");
  const [category, setCategory] = useState<string>("");
  const [countryCode, setCountryCode] = useState<string>("");
  const [keyword, setKeyword] = useState<string>("");
  const [syndicatedOnly, setSyndicatedOnly] = useState<boolean>(false);
  const [activeClusterId, setActiveClusterId] = useState<string | null>(null);
  const [page, setPage] = useState<number>(0);
  const [totalPages, setTotalPages] = useState<number>(1);
  const [totalElements, setTotalElements] = useState<number>(0);

  const abortRef = useRef<AbortController | null>(null);
  const debounceRef = useRef<NodeJS.Timeout | null>(null);

  // Load telemetry stats
  const loadStats = useCallback(async () => {
    try {
      const data = await fetchArchiveStats();
      if (data) setStats(data);
    } catch {
      // ignore
    }
  }, []);

  useEffect(() => {
    loadStats();
  }, [loadStats]);

  // Load archive articles
  const loadArticles = useCallback(
    async (
      preset: string,
      cat: string,
      cCode: string,
      kw: string,
      synOnly: boolean,
      clusterId: string | null,
      pageNum: number
    ) => {
      if (abortRef.current) abortRef.current.abort();
      const controller = new AbortController();
      abortRef.current = controller;

      setIsLoading(true);
      try {
        if (clusterId) {
          const list = await fetchArchiveSyndication(clusterId, controller.signal);
          setArticles(list || []);
          setTotalPages(1);
          setTotalElements(list?.length || 0);
        } else {
          const res = await fetchArchiveArticles(
            {
              timePreset: preset || undefined,
              category: cat || undefined,
              countryCode: cCode || undefined,
              keyword: kw.trim() || undefined,
              syndicated: synOnly ? true : undefined,
              page: pageNum,
              size: 15,
              sortBy: "publishedAt",
              sortDirection: "DESC",
            },
            controller.signal
          );
          if (res && res.content) {
            setArticles(res.content);
            setTotalPages(res.totalPages || 1);
            setTotalElements(res.totalElements || 0);
          } else {
            setArticles([]);
            setTotalPages(1);
            setTotalElements(0);
          }
        }
      } catch (err: unknown) {
        if (err instanceof DOMException && err.name === "AbortError") return;
        setArticles([]);
      } finally {
        setIsLoading(false);
      }
    },
    []
  );

  useEffect(() => {
    if (debounceRef.current) clearTimeout(debounceRef.current);
    debounceRef.current = setTimeout(() => {
      loadArticles(timePreset, category, countryCode, keyword, syndicatedOnly, activeClusterId, page);
    }, 300);

    return () => {
      if (debounceRef.current) clearTimeout(debounceRef.current);
    };
  }, [timePreset, category, countryCode, keyword, syndicatedOnly, activeClusterId, page, loadArticles]);

  const handleClearCluster = () => {
    setActiveClusterId(null);
    setPage(0);
  };

  const handleSelectCluster = (clusterId: string) => {
    setActiveClusterId(clusterId);
    setPage(0);
  };

  return (
    <div className="flex flex-1 flex-col overflow-hidden bg-[#0D1422]" data-testid="historical-archive-view">
      {/* Real-time Telemetry Stats Ribbon */}
      <div className="border-b border-[#26344A] bg-[#080D18]/90 px-4 py-2.5">
        <div className="flex items-center justify-between text-[11px] mb-1.5">
          <div className="flex items-center gap-1.5 font-semibold text-[#F4F7FF]">
            <Database className="h-3.5 w-3.5 text-[#38BDF8]" />
            <span>Archive Operational Telemetry</span>
          </div>
          <button
            onClick={() => {
              loadStats();
              loadArticles(timePreset, category, countryCode, keyword, syndicatedOnly, activeClusterId, page);
            }}
            disabled={isLoading}
            className="flex items-center gap-1 text-[10px] text-slate-muted hover:text-pulse-cyan transition-colors"
          >
            <RefreshCw className={`h-2.5 w-2.5 ${isLoading ? "animate-spin text-pulse-cyan" : ""}`} />
            <span>Sync</span>
          </button>
        </div>

        <div className="grid grid-cols-4 gap-2 text-center">
          <div className="rounded-lg bg-midnight-elevated/40 border border-midnight-subtle p-1.5">
            <div className="text-[10px] text-slate-muted">Collected</div>
            <div className="text-xs font-bold text-pulse-cyan font-mono" data-testid="stat-total-collected">
              {stats?.totalCollectedArticles ?? 0}
            </div>
          </div>
          <div className="rounded-lg bg-midnight-elevated/40 border border-midnight-subtle p-1.5">
            <div className="text-[10px] text-slate-muted">Processed</div>
            <div className="text-xs font-bold text-emerald-400 font-mono" data-testid="stat-total-processed">
              {stats?.totalProcessedArticles ?? 0}
            </div>
          </div>
          <div className="rounded-lg bg-midnight-elevated/40 border border-midnight-subtle p-1.5">
            <div className="text-[10px] text-slate-muted">Syndicated</div>
            <div className="text-xs font-bold text-purple-400 font-mono" data-testid="stat-syndication-rate">
              {stats ? `${((stats.syndicationRate || 0) * 100).toFixed(1)}%` : "0.0%"}
            </div>
          </div>
          <div className="rounded-lg bg-midnight-elevated/40 border border-midnight-subtle p-1.5">
            <div className="text-[10px] text-slate-muted">Publishers</div>
            <div className="text-xs font-bold text-amber-400 font-mono" data-testid="stat-publisher-count">
              {stats?.articlesByPublisher?.length ?? 0}
            </div>
          </div>
        </div>
      </div>

      {/* Faceted Filters Header */}
      <div className="border-b border-midnight-subtle/80 bg-midnight-elevated/20 p-3 space-y-2">
        {/* Active Syndication Cluster Banner */}
        {activeClusterId && (
          <div className="flex items-center justify-between rounded-lg bg-purple-500/15 border border-purple-500/30 px-2.5 py-1.5 text-xs text-purple-300">
            <div className="flex items-center gap-1.5">
              <GitFork className="h-3.5 w-3.5 text-purple-400" />
              <span>Syndication Cluster: <span className="font-mono font-semibold">{activeClusterId}</span></span>
            </div>
            <button
              onClick={handleClearCluster}
              className="text-[10px] uppercase font-bold text-purple-400 hover:underline"
            >
              Reset
            </button>
          </div>
        )}

        {/* Keyword Search */}
        <div className="relative">
          <Search className="absolute left-2.5 top-2.5 h-3.5 w-3.5 text-slate-muted" />
          <input
            type="text"
            value={keyword}
            onChange={(e) => {
              setKeyword(e.target.value);
              setPage(0);
            }}
            placeholder="Search archive titles, summary & topics..."
            className="w-full rounded-lg bg-[#050711] border border-[#26344A] pl-8 pr-3 py-1.5 text-xs text-[#F4F7FF] placeholder-[#7C8CA8] focus:border-[#8B5CF6] focus:outline-none"
            data-testid="archive-keyword-input"
          />
        </div>

        {/* Time Presets */}
        <div className="flex items-center gap-1 overflow-x-auto no-scrollbar py-0.5">
          <Clock className="h-3 w-3 text-[#7C8CA8] shrink-0 mr-1" />
          {TIME_PRESETS.map((p) => (
            <button
              key={p.key}
              onClick={() => {
                setTimePreset(p.key);
                setPage(0);
              }}
              data-testid={`archive-preset-${p.key}`}
              className={`rounded px-2 py-1 text-[10px] font-medium transition-colors shrink-0 ${
                timePreset === p.key
                  ? "ep-btn-primary text-[#F4F7FF] font-semibold"
                  : "bg-[#050711] border border-[#26344A] text-[#A5B2C8] hover:text-[#F4F7FF]"
              }`}
            >
              {p.label}
            </button>
          ))}
        </div>

        {/* Dropdowns Row: Category, Country & Syndication */}
        <div className="grid grid-cols-2 gap-2 text-xs">
          <DarkSelect
            value={category}
            onChange={(next) => {
              setCategory(next);
              setPage(0);
            }}
            options={ARCHIVE_CATEGORIES.map((c) => ({ value: c.key, label: c.label }))}
            ariaLabel="Archive Category Filter"
            testId="archive-category-select"
            className="w-full"
          />

          <button
            onClick={() => {
              setSyndicatedOnly(!syndicatedOnly);
              setPage(0);
            }}
            data-testid="archive-syndicated-toggle"
            className={`flex items-center justify-center gap-1.5 rounded border px-2 py-1.5 text-[11px] font-medium transition-colors ${
              syndicatedOnly
                ? "bg-purple-500/20 text-purple-300 border-purple-500/40"
                : "bg-midnight text-slate-secondary border-midnight-subtle hover:text-slate-primary"
            }`}
          >
            <GitFork className="h-3 w-3" />
            <span>Wire Syndication</span>
          </button>
        </div>
      </div>

      {/* Article List Container */}
      <div className="flex-1 overflow-y-auto p-3 space-y-2.5">
        {isLoading ? (
          <div className="flex flex-col items-center justify-center py-20 text-center text-slate-muted">
            <RefreshCw className="h-6 w-6 animate-spin text-pulse-cyan mb-2" />
            <span className="text-xs">Querying PostgreSQL Archive...</span>
          </div>
        ) : articles.length === 0 ? (
          <div className="flex flex-col items-center justify-center py-20 text-center text-slate-muted">
            <Database className="h-8 w-8 text-slate-muted/40 mb-2" />
            <span className="text-xs font-semibold text-slate-secondary">No historical articles found</span>
            <p className="text-[11px] text-slate-muted mt-1 max-w-xs">
              No archive records matched the specified filters. Try expanding the timespan or clearing filters.
            </p>
          </div>
        ) : (
          articles.map((art) => (
            <article
              key={art.id}
              className="rounded-xl border border-[#26344A] bg-[#121B2C]/55 p-3 transition-all hover:border-[#8B5CF6]/55 hover:bg-[#121B2C]/85"
              data-testid="archive-article-card"
            >
              {/* Publisher Provenance & Verification */}
              <div className="flex items-center justify-between text-[10px] text-slate-muted mb-1.5 flex-wrap gap-1">
                <div className="flex items-center gap-1.5 flex-wrap">
                  <span className="font-semibold text-pulse-cyan">{art.publisherName || "Curated Publisher"}</span>
                  {art.publisherDomain && (
                    <span className="text-slate-muted/70 font-mono text-[9px]">({art.publisherDomain})</span>
                  )}
                  <span className="inline-flex items-center gap-0.5 rounded bg-emerald-500/10 px-1 py-0.2 text-[8px] font-semibold text-emerald-400 border border-emerald-500/20">
                    <CheckCircle2 className="h-2 w-2" />
                    <span>Verified</span>
                  </span>
                  {art.country && (
                    <span className="rounded bg-midnight px-1 py-0.2 text-[9px] text-slate-secondary border border-midnight-subtle">
                      {art.country}
                    </span>
                  )}
                </div>

                {/* Published & Collected Timestamps */}
                <div className="flex items-center gap-1 text-[9px] text-slate-muted">
                  <Clock className="h-2.5 w-2.5" />
                  <span>{formatArchiveDate(art.normalizedPublishedAt)}</span>
                </div>
              </div>

              {/* Title & Link */}
              <h4 className="text-xs font-medium text-slate-primary leading-snug hover:text-pulse-cyan transition-colors mb-1">
                {art.title}
              </h4>

              {/* Summary if present */}
              {art.summary && (
                <p className="text-[11px] text-slate-secondary/90 line-clamp-2 mb-2 leading-relaxed">
                  {art.summary}
                </p>
              )}

              {/* Metadata Badges & Spatial Locator */}
              <div className="flex items-center justify-between border-t border-midnight-subtle/50 pt-2 mt-2 flex-wrap gap-1.5">
                <div className="flex items-center gap-1.5 flex-wrap">
                  {/* Category Badge */}
                  <Badge variant="cyan" className="text-[8px] font-mono uppercase px-1.5 py-0">
                    {art.primaryCategoryDisplayName || art.primaryCategory}
                  </Badge>

                  {/* Syndication Indicator */}
                  {art.isSyndicated && art.syndicationClusterId && (
                    <button
                      onClick={() => handleSelectCluster(art.syndicationClusterId!)}
                      title={`Syndicated story cluster ${art.syndicationClusterId}. Click to view coverage.`}
                      className="inline-flex items-center gap-1 rounded bg-purple-500/15 border border-purple-500/30 px-1.5 py-0.2 text-[8px] font-semibold text-purple-300 hover:bg-purple-500/25 transition-colors"
                      data-testid="article-syndication-pill"
                    >
                      <GitFork className="h-2 w-2" />
                      <span>Wire Cluster</span>
                    </button>
                  )}

                  {/* Location Pin */}
                  {isValidCoordinates(art.latitude, art.longitude) && (
                    <button
                      onClick={() =>
                        onSelectCoordinates?.({
                          lat: art.latitude!,
                          lon: art.longitude!,
                          heightKm: 800,
                        })
                      }
                      title={`Locate ${art.city || art.stateProvince || art.country} on 3D globe`}
                      className="flex items-center gap-1 text-[9px] text-pulse-cyan hover:underline"
                    >
                      <MapPin className="h-2.5 w-2.5" />
                      <span>{art.city || art.stateProvince || "Locate"}</span>
                    </button>
                  )}
                </div>

                {/* Direct Canonical Link */}
                {isValidHttpUrl(art.canonicalUrl) ? (
                  <a
                    href={art.canonicalUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="inline-flex items-center gap-1 rounded px-2 py-0.5 text-[9px] font-semibold text-[#38BDF8] bg-[#8B5CF6]/15 hover:bg-[#8B5CF6]/25 border border-[#8B5CF6]/40 transition-colors"
                  >
                    <span>Original Source</span>
                    <ExternalLink className="h-2.5 w-2.5" />
                  </a>
                ) : (
                  <span className="text-[9px] text-slate-muted italic">Direct link</span>
                )}
              </div>
            </article>
          ))
        )}
      </div>

      {/* Pagination Footer */}
      <div className="border-t border-midnight-subtle/80 bg-midnight/90 px-3 py-2 flex items-center justify-between text-[11px] text-slate-muted">
        <div>
          <span>Page <span className="font-semibold text-slate-primary">{page + 1}</span> of <span className="font-semibold text-slate-primary">{Math.max(1, totalPages)}</span></span>
          <span className="text-slate-muted/60 ml-1.5">({totalElements} articles)</span>
        </div>

        <div className="flex items-center gap-1">
          <button
            onClick={() => setPage((p) => Math.max(0, p - 1))}
            disabled={page <= 0 || isLoading}
            className="flex h-6 w-6 items-center justify-center rounded border border-midnight-subtle bg-midnight-elevated text-slate-secondary hover:text-slate-primary disabled:opacity-40"
            data-testid="archive-prev-page"
          >
            <ChevronLeft className="h-3.5 w-3.5" />
          </button>
          <button
            onClick={() => setPage((p) => Math.min(totalPages - 1, p + 1))}
            disabled={page >= totalPages - 1 || isLoading}
            className="flex h-6 w-6 items-center justify-center rounded border border-midnight-subtle bg-midnight-elevated text-slate-secondary hover:text-slate-primary disabled:opacity-40"
            data-testid="archive-next-page"
          >
            <ChevronRight className="h-3.5 w-3.5" />
          </button>
        </div>
      </div>
    </div>
  );
}

export function formatArchiveDate(dateStr?: string | null): string {
  if (!dateStr) return "Recent";
  try {
    const d = new Date(dateStr);
    if (isNaN(d.getTime())) return "Recent";
    const now = new Date();
    const diffHours = (now.getTime() - d.getTime()) / (1000 * 60 * 60);
    if (diffHours < 24 && diffHours >= 0) {
      const h = Math.floor(diffHours);
      return h === 0 ? "Just now" : `${h}h ago`;
    }
    return d.toLocaleDateString("en-US", {
      month: "short",
      day: "numeric",
      year: "numeric",
      timeZone: "UTC",
    });
  } catch {
    return "Recent";
  }
}

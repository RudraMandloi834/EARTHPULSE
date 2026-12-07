"use client";

import React, { useState, useEffect, useRef, useCallback } from "react";
import {
  ShieldAlert,
  X,
  RefreshCw,
  Clock,
  Globe2,
  MapPin,
  AlertCircle,
  CheckCircle2,
  Crosshair,
  ChevronLeft,
  Radio,
  AlertTriangle,
  Zap,
} from "lucide-react";
import { Badge } from "@/components/ui/Badge";
import { DarkSelect } from "@/components/ui/DarkSelect";
import {
  fetchIntelligenceClusters,
  fetchClusterDetails,
  ClusterSummaryDto,
  IntelligenceClusterDto,
  EvolutionState,
} from "@/lib/api";

export interface EventIntelligenceDrawerProps {
  isOpen: boolean;
  onClose: () => void;
  onSelectCoordinates?: (coords: { lat: number; lon: number; heightKm?: number; eventId?: string }) => void;
  initialClusterId?: string | null;
}

const EVOLUTION_STATES: Array<{ id: string; label: string; color: string }> = [
  { id: "ALL", label: "All Trajectories", color: "text-[#F4F7FF]" },
  { id: "ESCALATING", label: "Escalating", color: "text-rose-400" },
  { id: "EMERGING", label: "Emerging", color: "text-amber-400" },
  { id: "STABILIZING", label: "Stabilizing", color: "text-emerald-400" },
  { id: "RESOLVED", label: "Resolved", color: "text-[#38BDF8]" },
];

const HAZARD_CATEGORIES: Array<{ id: string; label: string }> = [
  { id: "ALL", label: "All Hazards" },
  { id: "DISASTER", label: "Disasters" },
  { id: "WEATHER", label: "Extreme Weather" },
  { id: "SPACE", label: "Space Phenomena" },
  { id: "TRANSPORT", label: "Transport" },
  { id: "SECURITY", label: "Security" },
];

const IMPACT_TIERS = [
  { label: "Any Impact", min: 0 },
  { label: "40+ Moderate", min: 40 },
  { label: "60+ High", min: 60 },
  { label: "80+ Critical", min: 80 },
];

export function EventIntelligenceDrawer({
  isOpen,
  onClose,
  onSelectCoordinates,
  initialClusterId,
}: EventIntelligenceDrawerProps) {
  const [clusters, setClusters] = useState<ClusterSummaryDto[]>([]);
  const [selectedCluster, setSelectedCluster] = useState<IntelligenceClusterDto | null>(null);
  const [isLoadingList, setIsLoadingList] = useState(false);
  const [isLoadingDetails, setIsLoadingDetails] = useState(false);
  const [statusFilter, setStatusFilter] = useState<string>("ALL");
  const [categoryFilter, setCategoryFilter] = useState<string>("ALL");
  const [timespanFilter, setTimespanFilter] = useState<string>("48h");
  const [minImpactFilter, setMinImpactFilter] = useState<number>(0);
  const [breakingOnlyFilter, setBreakingOnlyFilter] = useState<boolean>(false);

  const abortControllerRef = useRef<AbortController | null>(null);

  const loadClusters = useCallback(async () => {
    if (abortControllerRef.current) {
      abortControllerRef.current.abort();
    }
    const controller = new AbortController();
    abortControllerRef.current = controller;

    setIsLoadingList(true);
    try {
      const response = await fetchIntelligenceClusters(
        {
          status: statusFilter,
          category: categoryFilter,
          timespan: timespanFilter,
          minImpact: minImpactFilter > 0 ? minImpactFilter : undefined,
          isBreaking: breakingOnlyFilter ? true : undefined,
          page: 0,
          size: 50,
        },
        controller.signal
      );
      if (response && response.content) {
        setClusters(response.content);
      } else {
        setClusters([]);
      }
    } catch {
      // Aborted or error handled
    } finally {
      setIsLoadingList(false);
    }
  }, [statusFilter, categoryFilter, timespanFilter, minImpactFilter, breakingOnlyFilter]);

  useEffect(() => {
    if (isOpen) {
      loadClusters();
    }
  }, [isOpen, loadClusters]);

  useEffect(() => {
    if (!isOpen || !initialClusterId) return;
    let active = true;
    setIsLoadingDetails(true);
    fetchClusterDetails(initialClusterId)
      .then((fullCluster) => {
        if (active && fullCluster) {
          setSelectedCluster(fullCluster);
        }
      })
      .finally(() => {
        if (active) setIsLoadingDetails(false);
      });
    return () => {
      active = false;
    };
  }, [isOpen, initialClusterId]);

  const handleSelectCluster = async (summary: ClusterSummaryDto) => {
    setIsLoadingDetails(true);
    try {
      const fullCluster = await fetchClusterDetails(summary.clusterId);
      if (fullCluster) {
        setSelectedCluster(fullCluster);
      }
    } catch {
      // Details load error
    } finally {
      setIsLoadingDetails(false);
    }
  };

  const handleBackToList = () => {
    setSelectedCluster(null);
  };

  const handleLocateLocation = (lat?: number | null, lon?: number | null, eventId?: string) => {
    if (
      lat !== null &&
      lat !== undefined &&
      lon !== null &&
      lon !== undefined &&
      !isNaN(lat) &&
      !isNaN(lon) &&
      !(lat === 0 && lon === 0)
    ) {
      onSelectCoordinates?.({ lat, lon, heightKm: 850, eventId });
    }
  };

  if (!isOpen) return null;

  return (
    <div
      className="fixed inset-y-0 right-0 z-50 flex w-full max-w-xl flex-col bg-midnight/95 backdrop-blur-xl border-l border-midnight-subtle shadow-2xl animate-in slide-in-from-right duration-300"
      role="dialog"
      aria-modal="true"
      aria-label="Incident Intelligence Drawer"
    >
      {/* Header */}
      <div className="flex items-center justify-between border-b border-midnight-subtle px-5 py-3.5 bg-midnight-surface/80">
        <div className="flex items-center gap-3">
          {selectedCluster ? (
            <button
              onClick={handleBackToList}
              className="flex items-center gap-1.5 rounded-lg px-2.5 py-1 text-xs font-medium text-slate-secondary hover:text-slate-primary hover:bg-midnight-elevated transition-colors border border-midnight-subtle"
            >
              <ChevronLeft className="h-4 w-4" />
              <span>All Incidents</span>
            </button>
          ) : (
            <div className="flex h-8 w-8 items-center justify-center rounded-lg border border-rose-500/30 bg-rose-500/10 text-rose-400 shadow-glow-rose">
              <ShieldAlert className="h-4 w-4" />
            </div>
          )}
          <div>
            <h2 className="text-sm font-semibold tracking-wide text-slate-primary flex items-center gap-2">
              <span>{selectedCluster ? "Incident Briefing" : "Event Intelligence & Corroboration"}</span>
              {!selectedCluster && clusters.length > 0 && (
                <span className="rounded-full bg-pulse-cyan/15 px-2 py-0.5 text-[10px] font-bold text-pulse-cyan">
                  {clusters.length}
                </span>
              )}
            </h2>
            <p className="text-[11px] text-slate-muted">
              {selectedCluster
                ? selectedCluster.primaryLocation.name
                : "Multisource publisher corroboration & conflict analysis"}
            </p>
          </div>
        </div>

        <div className="flex items-center gap-2">
          {!selectedCluster && (
            <button
              onClick={loadClusters}
              disabled={isLoadingList}
              title="Refresh Clusters"
              className="rounded-lg p-1.5 text-slate-secondary hover:text-slate-primary hover:bg-midnight-elevated transition-colors disabled:opacity-50"
            >
              <RefreshCw className={`h-4 w-4 ${isLoadingList ? "animate-spin text-pulse-cyan" : ""}`} />
            </button>
          )}
          <button
            onClick={onClose}
            className="rounded-lg p-1.5 text-slate-secondary hover:text-slate-primary hover:bg-midnight-elevated transition-colors"
            aria-label="Close drawer"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      </div>

      {/* Main Content Area */}
      <div className="flex-1 overflow-y-auto">
        {selectedCluster ? (
          /* ======================================================== */
          /* DETAILED INCIDENT CLUSTER VIEW                            */
          /* ======================================================== */
          <div className="p-5 space-y-5">
            {/* Top Incident Summary Bar */}
            <div className="rounded-2xl border border-midnight-subtle bg-midnight-elevated/40 p-4 space-y-3">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex flex-wrap items-center gap-2">
                  <EvolutionStateBadge state={selectedCluster.evolutionState} />
                  <span className="rounded-md border border-midnight-subtle bg-midnight-surface px-2 py-0.5 text-[11px] font-medium text-slate-muted uppercase">
                    {selectedCluster.hazardCategory}
                  </span>
                  <BreakingBadge
                    isBreaking={selectedCluster.breakingNews?.isBreaking}
                    state={selectedCluster.breakingNews?.state}
                  />
                  <CorroborationBadge
                    strength={selectedCluster.corroboration?.corroborationStrength}
                    count={selectedCluster.independentPublisherCount}
                  />
                </div>

                {/* Locate on Globe Action */}
                {selectedCluster.primaryLocation.latitude !== null &&
                selectedCluster.primaryLocation.longitude !== null ? (
                  <button
                    onClick={() =>
                      handleLocateLocation(
                        selectedCluster.primaryLocation.latitude,
                        selectedCluster.primaryLocation.longitude
                      )
                    }
                    className="flex items-center gap-1.5 rounded-lg border border-pulse-cyan/40 bg-pulse-cyan/15 px-3 py-1 text-xs font-semibold text-pulse-cyan hover:bg-pulse-cyan/25 transition-all shadow-glow-cyan"
                  >
                    <Crosshair className="h-3.5 w-3.5" />
                    <span>Locate on Globe</span>
                  </button>
                ) : (
                  <span className="text-[11px] text-slate-muted italic">Regional context</span>
                )}
              </div>

              <h1 className="text-base font-bold text-slate-primary leading-snug">
                {selectedCluster.title}
              </h1>

              <p className="text-xs text-slate-secondary leading-relaxed">
                {selectedCluster.summary}
              </p>

              <div className="flex flex-wrap items-center gap-x-4 gap-y-1.5 pt-2 border-t border-midnight-subtle/60 text-[11px] text-slate-muted">
                <div className="flex items-center gap-1">
                  <MapPin className="h-3.5 w-3.5 text-pulse-cyan" />
                  <span>{selectedCluster.primaryLocation.name}</span>
                </div>
                <div className="flex items-center gap-1">
                  <Clock className="h-3.5 w-3.5 text-slate-muted" />
                  <span>Observed {formatRelativeTime(selectedCluster.firstObserved)}</span>
                </div>
                <div className="flex items-center gap-1">
                  <Radio className="h-3.5 w-3.5 text-slate-muted" />
                  <span>{selectedCluster.independentPublisherCount} independent publishers</span>
                </div>
                {selectedCluster.corroboration && (
                  <div className="flex items-center gap-1">
                    <Globe2 className="h-3.5 w-3.5 text-slate-muted" />
                    <span>{selectedCluster.corroboration.distinctCountriesCount} countries</span>
                  </div>
                )}
              </div>
            </div>

            {/* Evolution State & Rationale */}
            <div className="rounded-2xl border border-midnight-subtle bg-midnight-surface p-4 space-y-2">
              <div className="flex items-center justify-between">
                <span className="text-xs font-semibold uppercase tracking-wider text-slate-muted">
                  Evolution Trajectory
                </span>
                <EvolutionStateBadge state={selectedCluster.evolutionState} />
              </div>
              <p className="text-xs text-slate-primary leading-relaxed bg-midnight/40 rounded-xl p-3 border border-midnight-subtle/50">
                {selectedCluster.evolutionReasoning}
              </p>
            </div>

          </div>
        ) : (
          /* ======================================================== */
          /* CLUSTER LIST VIEW                                         */
          /* ======================================================== */
          <div className="p-4 space-y-4">
            {/* Filter Bar */}
            <div className="space-y-2.5 pb-2 border-b border-midnight-subtle/60">
              {/* Evolution State Pills */}
              <div className="flex items-center gap-1.5 overflow-x-auto pb-1 scrollbar-none">
                {EVOLUTION_STATES.map((state) => (
                  <button
                    key={state.id}
                    onClick={() => setStatusFilter(state.id)}
                    className={`rounded-full px-3 py-1 text-xs font-semibold transition-all whitespace-nowrap ${
                      statusFilter === state.id
                        ? "ep-btn-primary text-[#F4F7FF]"
                        : "bg-[#121B2C]/80 border border-[#26344A] text-[#A5B2C8] hover:text-[#F4F7FF] hover:bg-[#121B2C]"
                    }`}
                  >
                    {state.label}
                  </button>
                ))}
              </div>

              {/* Hazard Category & Breaking News Filter */}
              <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
                <div className="flex items-center gap-1.5">
                  <DarkSelect
                    value={categoryFilter}
                    onChange={setCategoryFilter}
                    options={HAZARD_CATEGORIES.map((cat) => ({
                      value: cat.id,
                      label: cat.label,
                    }))}
                    ariaLabel="Event category filter"
                    testId="intel-category-select"
                    className="w-40"
                  />

                  <DarkSelect
                    value={timespanFilter}
                    onChange={setTimespanFilter}
                    options={[
                      { value: "24h", label: "Past 24 Hours" },
                      { value: "48h", label: "Past 48 Hours" },
                      { value: "7d", label: "Past 7 Days" },
                    ]}
                    ariaLabel="Event timespan filter"
                    testId="intel-timespan-select"
                    className="w-36"
                  />

                  <button
                    onClick={() => setBreakingOnlyFilter(!breakingOnlyFilter)}
                    className={`flex items-center gap-1 px-2.5 py-1 rounded-lg text-xs font-semibold border transition-all ${
                      breakingOnlyFilter
                        ? "border-rose-500 bg-rose-500/20 text-rose-300 shadow-glow-rose"
                        : "border-midnight-subtle bg-midnight-surface text-slate-muted hover:text-slate-secondary"
                    }`}
                  >
                    <Zap className="h-3 w-3" />
                    <span>Breaking Only</span>
                  </button>
                </div>

                <div className="flex items-center gap-1">
                  {IMPACT_TIERS.map((tier) => (
                    <button
                      key={tier.min}
                      onClick={() => setMinImpactFilter(tier.min)}
                      className={`rounded-md px-2 py-0.5 text-[10px] font-medium transition-colors ${
                        minImpactFilter === tier.min
                          ? "bg-rose-500/20 text-rose-300 border border-rose-500/40"
                          : "text-slate-muted hover:text-slate-secondary"
                      }`}
                    >
                      {tier.label}
                    </button>
                  ))}
                </div>
              </div>
            </div>

            {/* Clusters List */}
            {isLoadingList ? (
              <div className="space-y-3 py-6 text-center">
                <RefreshCw className="h-6 w-6 animate-spin text-pulse-cyan mx-auto" />
                <p className="text-xs text-slate-muted">Synthesizing incident intelligence clusters...</p>
              </div>
            ) : clusters.length === 0 ? (
              <div className="rounded-2xl border border-midnight-subtle bg-midnight-surface p-8 text-center space-y-2">
                <AlertCircle className="h-8 w-8 text-slate-muted mx-auto" />
                <h3 className="text-sm font-semibold text-slate-primary">No Incident Clusters Found</h3>
                <p className="text-xs text-slate-muted max-w-sm mx-auto">
                  No events match the selected evolution or corroboration filters.
                </p>
              </div>
            ) : (
              <div className="space-y-3">
                {clusters.map((cluster) => (
                  <button
                    key={cluster.clusterId}
                    onClick={() => handleSelectCluster(cluster)}
                    className="w-full text-left rounded-2xl border border-[#26344A] bg-[#0D1422] p-4 space-y-2.5 hover:border-[#8B5CF6]/60 hover:bg-[#121B2C]/65 transition-all group"
                  >
                    {/* Top Row: Category, State & Badges */}
                    <div className="flex items-center justify-between gap-2">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <EvolutionStateBadge state={cluster.evolutionState} />
                        <span className="rounded bg-midnight-elevated px-1.5 py-0.5 text-[10px] font-medium text-slate-muted uppercase">
                          {cluster.hazardCategory}
                        </span>
                        <BreakingBadge isBreaking={cluster.isBreaking} state={cluster.breakingNewsState} />
                        <CorroborationBadge
                          strength={cluster.corroborationStrength}
                          count={cluster.independentPublisherCount}
                        />
                        {cluster.conflictCount !== undefined && cluster.conflictCount > 0 && (
                          <span className="inline-flex items-center gap-1 rounded-full border border-amber-500/40 bg-amber-500/15 px-2 py-0.5 text-[10px] font-semibold text-amber-300">
                            <AlertTriangle className="h-2.5 w-2.5" />
                            <span>{cluster.conflictCount} Diff</span>
                          </span>
                        )}
                      </div>

                      <div className="flex items-center gap-1 shrink-0">
                        <span className={`text-xs font-bold ${getImpactScoreTextColor(cluster.impactScore)}`}>
                          {Math.round(cluster.impactScore)}
                        </span>
                        <span className="text-[10px] text-slate-muted">/100</span>
                      </div>
                    </div>

                    {/* Title */}
                    <h3 className="text-xs font-semibold text-slate-primary group-hover:text-pulse-cyan transition-colors line-clamp-2 leading-snug">
                      {cluster.title}
                    </h3>

                    {/* Summary */}
                    <p className="text-[11px] text-slate-secondary line-clamp-2 leading-relaxed">
                      {cluster.summary}
                    </p>

                    {/* Meta Footer */}
                    <div className="flex flex-wrap items-center justify-between gap-2 pt-2 border-t border-midnight-subtle/50 text-[10px] text-slate-muted">
                      <div className="flex items-center gap-1 truncate max-w-[200px]">
                        <MapPin className="h-3 w-3 text-pulse-cyan shrink-0" />
                        <span className="truncate">{cluster.primaryLocation.name}</span>
                      </div>

                      <div className="flex items-center gap-3 shrink-0">
                        <span>{cluster.independentPublisherCount} publishers</span>
                        <span>{formatRelativeTime(cluster.lastUpdated)}</span>
                      </div>
                    </div>
                  </button>
                ))}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}

function EvolutionStateBadge({ state }: { state: EvolutionState }) {
  switch (state) {
    case "ESCALATING":
      return (
        <span className="inline-flex items-center gap-1.5 rounded-full border border-rose-500/40 bg-rose-500/15 px-2.5 py-0.5 text-[10px] font-bold text-rose-300">
          <span className="relative flex h-1.5 w-1.5">
            <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
            <span className="relative inline-flex rounded-full h-1.5 w-1.5 bg-rose-500"></span>
          </span>
          <span>ESCALATING</span>
        </span>
      );
    case "EMERGING":
      return (
        <span className="inline-flex items-center gap-1 rounded-full border border-amber-500/40 bg-amber-500/15 px-2.5 py-0.5 text-[10px] font-bold text-amber-300">
          <span className="h-1.5 w-1.5 rounded-full bg-amber-400"></span>
          <span>EMERGING</span>
        </span>
      );
    case "STABILIZING":
      return (
        <span className="inline-flex items-center gap-1 rounded-full border border-emerald-500/40 bg-emerald-500/15 px-2.5 py-0.5 text-[10px] font-bold text-emerald-300">
          <span className="h-1.5 w-1.5 rounded-full bg-emerald-400"></span>
          <span>STABILIZING</span>
        </span>
      );
    case "RESOLVED":
      return (
        <span className="inline-flex items-center gap-1 rounded-full border border-[#38BDF8]/40 bg-[#38BDF8]/15 px-2.5 py-0.5 text-[10px] font-bold text-[#38BDF8]">
          <CheckCircle2 className="h-2.5 w-2.5" />
          <span>RESOLVED</span>
        </span>
      );
    default:
      return (
        <span className="inline-flex items-center gap-1 rounded-full border border-[#26344A] bg-[#121B2C]/80 px-2.5 py-0.5 text-[10px] font-medium text-[#A5B2C8]">
          <span>UNKNOWN</span>
        </span>
      );
  }
}

function CorroborationBadge({ strength, count }: { strength?: string; count: number }) {
  const s = strength?.toUpperCase() || "UNCONFIRMED";
  let color = "text-[#A5B2C8] border-[#26344A] bg-[#121B2C]/80";
  let label = `${count} Publisher${count === 1 ? "" : "s"}`;

  if (s === "HIGHLY_CORROBORATED") {
    color = "text-emerald-400 border-emerald-500/40 bg-emerald-500/15";
    label = `${count} Sources • Highly Corroborated`;
  } else if (s === "STRONG") {
    color = "text-emerald-300 border-emerald-500/30 bg-emerald-500/10";
    label = `${count} Sources • Strong`;
  } else if (s === "MODERATE") {
    color = "text-[#38BDF8] border-[#38BDF8]/35 bg-[#38BDF8]/12";
    label = `${count} Sources • Moderate`;
  } else if (s === "DEVELOPING") {
    color = "text-amber-300 border-amber-500/30 bg-amber-500/10";
    label = `${count} Sources • Developing`;
  } else if (s === "SINGLE_SOURCE") {
    color = "text-[#A5B2C8] border-[#26344A] bg-[#121B2C]/60";
    label = "Single Source";
  }

  return (
    <span className={`inline-flex items-center gap-1 rounded-full border px-2 py-0.5 text-[10px] font-semibold ${color}`}>
      <Radio className="h-2.5 w-2.5" />
      <span>{label}</span>
    </span>
  );
}

function BreakingBadge({ isBreaking, state }: { isBreaking?: boolean; state?: string }) {
  if (!isBreaking && state !== "BREAKING" && state !== "MAJOR_DEVELOPING") return null;
  const isMajor = state === "MAJOR_DEVELOPING";
  return (
    <span className="inline-flex items-center gap-1 rounded-full border border-rose-500/50 bg-rose-500/20 px-2 py-0.5 text-[10px] font-bold text-rose-300 shadow-glow-rose">
      <span className="relative flex h-1.5 w-1.5">
        <span className="animate-ping absolute inline-flex h-full w-full rounded-full bg-rose-400 opacity-75"></span>
        <span className="relative inline-flex rounded-full h-1.5 w-1.5 bg-rose-500"></span>
      </span>
      <span>{isMajor ? "MAJOR DEVELOPING" : "BREAKING"}</span>
    </span>
  );
}

function getImpactScoreTextColor(score: number): string {
  if (score >= 80) return "text-rose-400";
  if (score >= 60) return "text-amber-400";
  if (score >= 40) return "text-yellow-400";
  return "text-pulse-cyan";
}

function formatRelativeTime(isoString: string): string {
  try {
    const date = new Date(isoString);
    const now = new Date();
    const diffMs = now.getTime() - date.getTime();
    const diffMins = Math.floor(diffMs / (1000 * 60));
    if (diffMins < 60) return `${Math.max(1, diffMins)}m ago`;
    const diffHours = Math.floor(diffMins / 60);
    if (diffHours < 24) return `${diffHours}h ago`;
    const diffDays = Math.floor(diffHours / 24);
    return `${diffDays}d ago`;
  } catch {
    return "Recent";
  }
}

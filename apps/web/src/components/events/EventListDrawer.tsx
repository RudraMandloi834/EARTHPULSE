"use client";

import React, { useState } from "react";
import { EarthPulseEvent, EventCategory, EventSeverity } from "@/features/events/demoEvents";
import {
  EventFilterState,
  SourceFilter,
  DataTypeFilter,
  countActiveFilters,
} from "@/features/events/filterTypes";
import { Badge } from "@/components/ui/Badge";
import {
  Compass,
  Flame,
  CloudRain,
  Rocket,
  Ship,
  ShieldAlert,
  RefreshCw,
  Search,
  X,
  SlidersHorizontal,
  RotateCcw,
} from "lucide-react";

interface EventListDrawerProps {
  onSelectEvent: (event: EarthPulseEvent) => void;
  selectedEventId?: string | null;
  events: EarthPulseEvent[];
  isApiConnected?: boolean | null;
  onRefresh?: () => void;
  isRefreshing?: boolean;
  filterState: EventFilterState;
  onFilterChange: (filters: EventFilterState) => void;
  isOpen?: boolean;
  onToggleOpen?: () => void;
}

export function EventListDrawer({
  onSelectEvent,
  selectedEventId,
  events,
  isApiConnected = null,
  onRefresh,
  isRefreshing = false,
  filterState,
  onFilterChange,
  isOpen: controlledIsOpen,
  onToggleOpen: controlledOnToggleOpen,
}: EventListDrawerProps) {
  const [internalIsOpen, setInternalIsOpen] = useState(false);
  const [showAdvancedFilters, setShowAdvancedFilters] = useState(false);

  const isDrawerOpen = controlledIsOpen !== undefined ? controlledIsOpen : internalIsOpen;
  const toggleDrawer = () => {
    if (controlledOnToggleOpen) {
      controlledOnToggleOpen();
    } else {
      setInternalIsOpen(!internalIsOpen);
    }
  };

  const activeFilterCount = countActiveFilters(filterState);

  const getCategoryIcon = (category: EventCategory) => {
    switch (category) {
      case "disaster":
        return <Flame className="h-3.5 w-3.5 text-pulse-critical shrink-0" />;
      case "weather":
        return <CloudRain className="h-3.5 w-3.5 text-pulse-cyan shrink-0" />;
      case "space":
        return <Rocket className="h-3.5 w-3.5 text-pulse-violet shrink-0" />;
      case "transport":
        return <Ship className="h-3.5 w-3.5 text-pulse-warning shrink-0" />;
      case "security":
        return <ShieldAlert className="h-3.5 w-3.5 text-emerald-400 shrink-0" />;
      default:
        return <Compass className="h-3.5 w-3.5 text-slate-secondary shrink-0" />;
    }
  };

  const handleResetFilters = () => {
    onFilterChange({
      search: "",
      category: "all",
      severity: "all",
      timeRange: "all",
      sourceId: "all",
      dataType: "all",
    });
  };

  if (!isDrawerOpen) return null;

  return (
    <>
      {/* Slide-out drawer panel (opened via More menu) */}
      <aside
          className="ep-gradient-border absolute left-4 top-4 z-30 flex max-h-[calc(100vh-116px)] w-84 sm:w-96 flex-col rounded-2xl border border-[#26344A] bg-[#0D1422]/96 backdrop-blur-xl shadow-2xl sm:left-6 duration-200"
          role="region"
          aria-label="Global Events List and Filters"
        >
          {/* Header bar */}
          <div className="flex items-center justify-between border-b border-[#26344A] p-3.5 bg-[#080D18]/80 rounded-t-2xl">
            <div className="flex items-center gap-2">
              <span className="text-xs font-semibold uppercase tracking-wider text-[#F4F7FF]">
                Global Events
              </span>
              <span className="rounded-full bg-[#121B2C] px-2 py-0.5 text-[11px] font-mono text-[#38BDF8] border border-[#26344A]">
                {events.length}
              </span>
            </div>
            <div className="flex items-center gap-1">
              <button
                onClick={() => setShowAdvancedFilters(!showAdvancedFilters)}
                className={`rounded-lg p-1.5 transition-colors ${
                  showAdvancedFilters || activeFilterCount > 0
                    ? "text-pulse-cyan bg-midnight-elevated"
                    : "text-slate-secondary hover:text-slate-primary hover:bg-midnight-elevated"
                }`}
                title="Filter options"
                aria-label="Toggle filter controls"
              >
                <SlidersHorizontal className="h-3.5 w-3.5" />
              </button>

              {onRefresh && (
                <button
                  onClick={(e) => {
                    e.stopPropagation();
                    onRefresh();
                  }}
                  disabled={isRefreshing}
                  title="Refresh event feeds"
                  aria-label="Refresh event feeds"
                  className="rounded-lg p-1.5 text-slate-secondary hover:text-pulse-cyan hover:bg-midnight-elevated transition-colors"
                >
                  <RefreshCw
                    className={`h-3.5 w-3.5 ${isRefreshing ? "animate-spin text-pulse-cyan" : ""}`}
                  />
                </button>
              )}

              <button
                onClick={toggleDrawer}
                className="rounded-lg p-1.5 text-slate-secondary hover:text-slate-primary hover:bg-midnight-elevated transition-colors ml-0.5"
                aria-label="Close events drawer"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
          </div>

          {/* Quick Filter Search Box */}
          <div className="p-2.5 border-b border-midnight-subtle">
            <div className="relative flex items-center">
              <Search className="absolute left-2.5 h-3.5 w-3.5 text-slate-secondary pointer-events-none" />
              <input
                type="text"
                placeholder="Filter events by title or location..."
                value={filterState.search}
                onChange={(e) =>
                  onFilterChange({ ...filterState, search: e.target.value })
                }
                className="w-full rounded-lg border border-midnight-subtle bg-midnight/80 py-1.5 pl-8 pr-8 text-xs text-slate-primary placeholder-slate-secondary/70 focus:border-pulse-cyan/50 focus:outline-none focus:ring-1 focus:ring-pulse-cyan/40 transition-colors"
              />
              {filterState.search && (
                <button
                  onClick={() => onFilterChange({ ...filterState, search: "" })}
                  className="absolute right-2 text-slate-secondary hover:text-slate-primary"
                  aria-label="Clear search text"
                >
                  <X className="h-3.5 w-3.5" />
                </button>
              )}
            </div>
          </div>

          {/* Category Filter Pills */}
          <div className="flex gap-1 overflow-x-auto p-2 border-b border-midnight-subtle text-[11px] no-scrollbar">
            {(["all", "disaster", "weather", "space", "transport", "security"] as const).map(
              (cat) => (
                <button
                  key={cat}
                  onClick={() => onFilterChange({ ...filterState, category: cat })}
                  className={`rounded-md px-2.5 py-1 capitalize transition-colors shrink-0 ${
                    filterState.category === cat
                      ? "bg-[#8B5CF6]/20 text-[#38BDF8] font-medium border border-[#8B5CF6]/50"
                      : "text-[#A5B2C8] hover:text-[#F4F7FF] hover:bg-[#121B2C]"
                  }`}
                >
                  {cat}
                </button>
              )
            )}
          </div>

          {/* Advanced Multi-Dimension Filter Panel */}
          {showAdvancedFilters && (
            <div className="border-b border-midnight-subtle bg-midnight-elevated/40 p-3 space-y-3 text-xs">
              {/* Severity Selector */}
              <div>
                <span className="text-[10px] uppercase font-medium text-slate-secondary block mb-1">
                  Severity
                </span>
                <div className="flex gap-1 flex-wrap">
                  {(["all", "critical", "high", "medium", "low"] as const).map((sev) => (
                    <button
                      key={sev}
                      onClick={() => onFilterChange({ ...filterState, severity: sev })}
                      className={`rounded px-2 py-0.5 capitalize text-[10px] transition-colors ${
                        filterState.severity === sev
                          ? "ep-btn-primary text-[#F4F7FF] font-semibold"
                          : "border border-[#26344A] bg-[#080D18] text-[#A5B2C8] hover:text-[#F4F7FF]"
                      }`}
                    >
                      {sev}
                    </button>
                  ))}
                </div>
              </div>

              {/* Data Provenance Selector */}
              <div>
                <span className="text-[10px] uppercase font-medium text-slate-secondary block mb-1">
                  Data Status
                </span>
                <div className="flex gap-1 flex-wrap">
                  {(
                    [
                      { key: "all", label: "All" },
                      { key: "real", label: "Confirmed Live" },
                      { key: "simulated", label: "Sample Data" },
                    ] as const
                  ).map((item) => (
                    <button
                      key={item.key}
                      onClick={() =>
                        onFilterChange({ ...filterState, dataType: item.key as DataTypeFilter })
                      }
                      className={`rounded px-2 py-0.5 text-[10px] transition-colors ${
                        filterState.dataType === item.key
                          ? "ep-btn-primary text-[#F4F7FF] font-semibold"
                          : "border border-[#26344A] bg-[#080D18] text-[#A5B2C8] hover:text-[#F4F7FF]"
                      }`}
                    >
                      {item.label}
                    </button>
                  ))}
                </div>
              </div>

              {/* Feed Source Selector */}
              <div>
                <span className="text-[10px] uppercase font-medium text-slate-secondary block mb-1">
                  Source Feed
                </span>
                <div className="flex gap-1 flex-wrap">
                  {(
                    [
                      { key: "all", label: "All Sources" },
                      { key: "usgs-earthquakes", label: "USGS Quakes" },
                      { key: "gdacs-disasters", label: "GDACS Alerts" },
                      { key: "nasa-eonet", label: "NASA EONET" },
                      { key: "noaa-swpc", label: "NOAA SWPC" },
                      { key: "noaa-nws", label: "NWS Alerts" },
                    ] as const
                  ).map((src) => (
                    <button
                      key={src.key}
                      onClick={() =>
                        onFilterChange({ ...filterState, sourceId: src.key as SourceFilter })
                      }
                      className={`rounded px-2 py-0.5 text-[10px] transition-colors ${
                        filterState.sourceId === src.key
                          ? "ep-btn-primary text-[#F4F7FF] font-semibold"
                          : "border border-[#26344A] bg-[#080D18] text-[#A5B2C8] hover:text-[#F4F7FF]"
                      }`}
                    >
                      {src.label}
                    </button>
                  ))}
                </div>
              </div>

              {/* Reset active filters button */}
              {activeFilterCount > 0 && (
                <div className="pt-1 flex justify-end">
                  <button
                    onClick={handleResetFilters}
                    className="flex items-center gap-1 text-[10px] text-pulse-warning hover:underline"
                  >
                    <RotateCcw className="h-3 w-3" />
                    Reset all filters ({activeFilterCount})
                  </button>
                </div>
              )}
            </div>
          )}

          {/* Event items list */}
          <div className="overflow-y-auto p-2 space-y-1.5 flex-1 no-scrollbar">
            {events.length === 0 ? (
              <div className="py-8 text-center text-xs text-slate-secondary space-y-2">
                <p>No events match your current filters.</p>
                <button
                  onClick={handleResetFilters}
                  className="text-pulse-cyan hover:underline font-medium"
                >
                  Clear all filters
                </button>
              </div>
            ) : (
              events.map((event) => {
                const isSelected = selectedEventId === event.id;
                const occurredDate = new Date(event.eventTime || event.timestamp);
                const timeAgo = formatTimeAgo(occurredDate);

                return (
                  <div
                    key={event.id}
                    onClick={() => onSelectEvent(event)}
                    role="button"
                    tabIndex={0}
                    onKeyDown={(e) => {
                      if (e.key === "Enter" || e.key === " ") {
                        e.preventDefault();
                        onSelectEvent(event);
                      }
                    }}
                    className={`group flex cursor-pointer flex-col rounded-xl p-2.5 transition-all text-xs border focus:outline-none focus:ring-1 focus:ring-[#8B5CF6] ${
                      isSelected
                        ? "ep-gradient-border-active border-transparent bg-[#121B2C] shadow-glow-violet"
                        : "border-[#1B2638] bg-[#121B2C]/35 hover:border-[#26344A] hover:bg-[#121B2C]/75"
                    }`}
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div className="flex items-center gap-1.5 min-w-0">
                        {getCategoryIcon(event.category)}
                        <span className="font-medium text-slate-primary truncate group-hover:text-pulse-cyan transition-colors">
                          {event.title}
                        </span>
                      </div>
                      <Badge
                        variant={
                          event.severity === "critical"
                            ? "critical"
                            : event.severity === "high"
                            ? "warning"
                            : "cyan"
                        }
                        className="shrink-0 text-[9px] px-1.5 py-0 normal-case font-medium"
                      >
                        {event.severity}
                      </Badge>
                    </div>

                    <div className="mt-1.5 flex items-center justify-between text-[10px] text-slate-secondary">
                      <span className="truncate pr-2">
                        {event.latitude.toFixed(2)}°, {event.longitude.toFixed(2)}°
                      </span>
                      <div className="flex items-center gap-1.5 shrink-0">
                        <span>{timeAgo}</span>
                        {event.isSimulatedDemo && (
                          <span className="text-pulse-warning text-[9px] border border-pulse-warning/30 px-1 rounded">
                            Sample
                          </span>
                        )}
                      </div>
                    </div>
                  </div>
                );
              })
            )}
          </div>
        </aside>
    </>
  );
}

function formatTimeAgo(date: Date): string {
  const diffMs = Date.now() - date.getTime();
  if (isNaN(diffMs) || diffMs < 0) return "Recent";
  const mins = Math.floor(diffMs / 60000);
  if (mins < 60) return `${mins}m ago`;
  const hours = Math.floor(mins / 60);
  if (hours < 24) return `${hours}h ago`;
  const days = Math.floor(hours / 24);
  if (days < 30) return `${days}d ago`;
  return date.toLocaleDateString(undefined, { month: "short", day: "numeric" });
}

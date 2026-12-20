"use client";

import React, { useState, useRef, useEffect, useMemo, useCallback } from "react";
import {
  Search,
  MapPin,
  Flame,
  CloudRain,
  Rocket,
  Ship,
  ShieldAlert,
  X,
  Globe,
  Loader2,
  Building2,
  Compass,
} from "lucide-react";
import {
  SelectedLocation,
  formatLocationSubtitle,
  formatPopulation,
} from "@/features/search/locationTypes";
import {
  searchCuratedLocations,
  searchRemoteGeocoding,
  mergeLocationResults,
} from "@/features/search/geocodingService";
import { EarthPulseEvent } from "@/features/events/demoEvents";

interface LocationSearchProps {
  onSelectLocation: (location: SelectedLocation) => void;
  onSelectEvent?: (event: EarthPulseEvent) => void;
  events?: EarthPulseEvent[];
  placeholder?: string;
  isOpen?: boolean;
  onOpenChange?: (open: boolean) => void;
}

export function LocationSearch({
  onSelectLocation,
  onSelectEvent,
  events = [],
  placeholder = "Search a city or country...",
  isOpen: controlledOpen,
  onOpenChange,
}: LocationSearchProps) {
  const [query, setQuery] = useState("");
  const [internalOpen, setInternalOpen] = useState(false);
  const isOpen = controlledOpen !== undefined ? controlledOpen : internalOpen;
  const setOpen = useCallback(
    (next: boolean) => {
      if (controlledOpen === undefined) {
        setInternalOpen(next);
      }
      onOpenChange?.(next);
    },
    [controlledOpen, onOpenChange]
  );
  const [selectedIndex, setSelectedIndex] = useState(0);
  const [isLoading, setIsLoading] = useState(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [remoteLocations, setRemoteLocations] = useState<SelectedLocation[]>([]);

  const containerRef = useRef<HTMLDivElement>(null);
  const inputRef = useRef<HTMLInputElement>(null);
  const abortControllerRef = useRef<AbortController | null>(null);
  const debounceTimerRef = useRef<NodeJS.Timeout | null>(null);

  // Close dropdown on click outside
  useEffect(() => {
    if (!isOpen) return;
    const handleClickOutside = (e: PointerEvent) => {
      if (containerRef.current && !containerRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    window.addEventListener("pointerdown", handleClickOutside, true);
    return () => window.removeEventListener("pointerdown", handleClickOutside, true);
  }, [isOpen, setOpen]);

  // Instant curated local results
  const curatedLocations = useMemo(() => {
    return searchCuratedLocations(query, 5);
  }, [query]);

  // Debounced remote geocoding search
  const performRemoteSearch = useCallback((searchTerm: string) => {
    if (abortControllerRef.current) {
      abortControllerRef.current.abort();
    }

    const trimmed = searchTerm.trim();
    if (trimmed.length < 2) {
      setRemoteLocations([]);
      setIsLoading(false);
      setSearchError(null);
      return;
    }

    setIsLoading(true);
    setSearchError(null);
    const controller = new AbortController();
    abortControllerRef.current = controller;

    searchRemoteGeocoding(trimmed, controller.signal, 10)
      .then((results) => {
        if (!controller.signal.aborted) {
          setRemoteLocations(results);
          setIsLoading(false);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setRemoteLocations([]);
          setIsLoading(false);
          setSearchError("Unable to fetch location suggestions. Check connection.");
        }
      });
  }, []);

  // Query change handler with debouncing
  const handleQueryChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const val = e.target.value;
    setQuery(val);
    setOpen(val.trim().length > 0);
    setSelectedIndex(0);
    setSearchError(null);

    if (debounceTimerRef.current) {
      clearTimeout(debounceTimerRef.current);
    }

    if (val.trim().length >= 2) {
      debounceTimerRef.current = setTimeout(() => {
        performRemoteSearch(val);
      }, 300);
    } else {
      setRemoteLocations([]);
      setIsLoading(false);
    }
  };

  // Cleanup on unmount
  useEffect(() => {
    return () => {
      if (debounceTimerRef.current) clearTimeout(debounceTimerRef.current);
      if (abortControllerRef.current) abortControllerRef.current.abort();
    };
  }, []);

  // Combined and deduplicated locations with smart relevance ranking
  const combinedLocations = useMemo(() => {
    return mergeLocationResults(curatedLocations, remoteLocations, query).slice(0, 10);
  }, [curatedLocations, remoteLocations, query]);

  // Filter matching events by title, summary, or category
  const matchingEvents = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q || !events.length) return [];
    return events
      .filter(
        (evt) =>
          evt.title.toLowerCase().includes(q) ||
          evt.summary.toLowerCase().includes(q) ||
          evt.category.toLowerCase().includes(q)
      )
      .slice(0, 4);
  }, [query, events]);

  const allResultsCount = combinedLocations.length + matchingEvents.length;

  const handleSelectLoc = (loc: SelectedLocation) => {
    onSelectLocation(loc);
    setQuery("");
    setOpen(false);
  };

  const handleSelectEventItem = (event: EarthPulseEvent) => {
    if (onSelectEvent) {
      onSelectEvent(event);
    }
    setQuery("");
    setOpen(false);
  };

  // Keyboard navigation
  const handleKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === "Escape") {
      e.preventDefault();
      e.stopPropagation();
      setOpen(false);
      inputRef.current?.blur();
    } else if (e.key === "ArrowDown") {
      e.preventDefault();
      setSelectedIndex((prev) => (allResultsCount > 0 ? (prev + 1) % allResultsCount : 0));
    } else if (e.key === "ArrowUp") {
      e.preventDefault();
      setSelectedIndex((prev) =>
        allResultsCount > 0 ? (prev - 1 + allResultsCount) % allResultsCount : 0
      );
    } else if (e.key === "Enter" && allResultsCount > 0) {
      e.preventDefault();
      if (selectedIndex < combinedLocations.length) {
        const targetLoc = combinedLocations[selectedIndex];
        if (targetLoc) {
          handleSelectLoc(targetLoc);
        }
      } else {
        const eventIdx = selectedIndex - combinedLocations.length;
        const targetEvt = matchingEvents[eventIdx];
        if (targetEvt) {
          handleSelectEventItem(targetEvt);
        }
      }
    }
  };

  const getEventCategoryIcon = (category: string) => {
    switch (category) {
      case "disaster":
        return <Flame className="h-3.5 w-3.5 text-pulse-critical shrink-0" />;
      case "weather":
        return <CloudRain className="h-3.5 w-3.5 text-pulse-cyan shrink-0" />;
      case "space":
        return <Rocket className="h-3.5 w-3.5 text-pulse-violet shrink-0" />;
      case "transport":
        return <Ship className="h-3.5 w-3.5 text-pulse-warning shrink-0" />;
      default:
        return <ShieldAlert className="h-3.5 w-3.5 text-emerald-400 shrink-0" />;
    }
  };

  return (
    <div ref={containerRef} className="relative w-full">
      <div className="relative flex items-center">
        {isLoading ? (
          <Loader2 className="pointer-events-none absolute left-3.5 h-4 w-4 animate-spin text-[#38BDF8]" />
        ) : (
          <Search className="pointer-events-none absolute left-3.5 h-4 w-4 text-[#A5B2C8]" />
        )}
        <input
          ref={inputRef}
          type="text"
          value={query}
          onChange={handleQueryChange}
          onFocus={() => {
            if (query.trim().length > 0) setOpen(true);
          }}
          onKeyDown={handleKeyDown}
          placeholder={placeholder}
          className={`min-h-[44px] min-w-0 md:h-10 md:min-h-0 w-full rounded-full border border-[#26344A] bg-[#0D1422] pl-8 sm:pl-10 ${
            query ? "pr-10" : "pr-3"
          } text-sm text-[#F4F7FF] placeholder-[#A5B2C8] transition-colors focus:border-[#8B5CF6]/75 focus:bg-[#121B2C] focus:outline-none focus:ring-2 focus:ring-[#8B5CF6]/35`}
          aria-label="Search a city or country"
          role="combobox"
          aria-autocomplete="list"
          aria-expanded={isOpen && allResultsCount > 0}
          aria-controls="location-search-listbox"
        />
        {query && (
          <button
            type="button"
            onClick={() => {
              setQuery("");
              setRemoteLocations([]);
              setOpen(false);
              inputRef.current?.focus();
            }}
            className="absolute right-1.5 flex h-9 w-9 items-center justify-center rounded-full text-[#A5B2C8] hover:text-[#F4F7FF]"
            aria-label="Clear search query"
          >
            <X className="h-4 w-4" />
          </button>
        )}
      </div>

      {/* Autocomplete Dropdown (Full-width viewport-aligned on mobile, input-aligned on desktop) */}
      {isOpen && query.trim().length > 0 && (
        <div
          id="location-search-listbox"
          data-testid="location-search-listbox"
          className="ep-gradient-border fixed left-2.5 right-2.5 top-[64px] sm:absolute sm:left-0 sm:right-0 sm:top-12 z-50 overflow-hidden rounded-2xl border border-[#26344A] bg-[#080D18]/98 backdrop-blur-xl shadow-2xl transition-all duration-200 ease-out motion-reduce:transition-none"
          role="listbox"
        >
          {searchError && (
            <div className="px-4 py-2 text-xs text-[#FBBF24] bg-[#FBBF24]/10 border-b border-[#FBBF24]/25">
              {searchError}
            </div>
          )}

          {allResultsCount === 0 && !isLoading ? (
            <div className="px-4 py-5 text-center text-sm text-[#A5B2C8]">
              No matching cities, countries, or events found for &ldquo;{query}&rdquo;.
            </div>
          ) : (
            <div className="max-h-[min(60dvh,380px)] sm:max-h-80 overflow-y-auto overscroll-contain py-1.5">
              {/* Cities, States & Countries */}
              {combinedLocations.length > 0 && (
                <div>
                  <div className="flex items-center justify-between px-4 py-1.5 text-[11px] font-semibold uppercase tracking-wider text-[#A5B2C8]">
                    <span>Locations</span>
                    {isLoading && <span className="text-[#38BDF8] font-normal lowercase">searching...</span>}
                  </div>
                  {combinedLocations.map((loc, idx) => {
                    const isSelected = selectedIndex === idx;
                    const subtitle = formatLocationSubtitle(loc);

                    return (
                      <button
                        key={loc.id}
                        type="button"
                        onClick={() => handleSelectLoc(loc)}
                        onMouseEnter={() => setSelectedIndex(idx)}
                        className={`flex min-h-[48px] w-full items-start sm:items-center justify-between gap-2 px-4 py-3 text-left text-sm transition-colors ${
                          isSelected
                            ? "bg-[#121B2C] text-[#38BDF8]"
                            : "bg-[#080D18] text-[#F4F7FF] hover:bg-[#121B2C]"
                        }`}
                        role="option"
                        aria-selected={isSelected}
                      >
                        <div className="flex items-start sm:items-center gap-2.5 min-w-0 flex-1">
                          {loc.type === "country" ? (
                            <Globe className="mt-0.5 sm:mt-0 h-4 w-4 text-[#38BDF8] shrink-0" />
                          ) : loc.type === "region" ? (
                            <Compass className="mt-0.5 sm:mt-0 h-4 w-4 text-[#8B5CF6] shrink-0" />
                          ) : loc.type === "city" ? (
                            <Building2 className="mt-0.5 sm:mt-0 h-4 w-4 text-[#38BDF8] shrink-0" />
                          ) : (
                            <MapPin className="mt-0.5 sm:mt-0 h-4 w-4 text-[#38BDF8] shrink-0" />
                          )}
                          <div className="min-w-0 flex-1">
                            <span className="font-medium text-[#F4F7FF] leading-snug break-words block">
                              {loc.name}
                            </span>
                            {subtitle && (
                              <span className="mt-0.5 text-xs text-[#A5B2C8] leading-snug break-words block">
                                {subtitle}
                              </span>
                            )}
                          </div>
                        </div>

                        <div className="flex items-center gap-1.5 shrink-0 pt-0.5 sm:pt-0">
                          {loc.population != null && loc.population > 0 && (
                            <span
                              className="hidden sm:inline text-[11px] text-[#A5B2C8] font-mono"
                              title={`Population: ${loc.population.toLocaleString()}`}
                            >
                              {formatPopulation(loc.population)}
                            </span>
                          )}
                          <span className="rounded-md bg-[#121B2C] px-2 py-0.5 text-[10px] uppercase font-mono text-[#F4F7FF] border border-[#26344A]">
                            {loc.type}
                          </span>
                        </div>
                      </button>
                    );
                  })}
                </div>
              )}

              {/* Global Events */}
              {matchingEvents.length > 0 && (
                <div
                  className={
                    combinedLocations.length > 0 ? "border-t border-[#1B2638] mt-1 pt-1" : ""
                  }
                >
                  <div className="px-4 py-1.5 text-[11px] font-semibold uppercase tracking-wider text-[#A5B2C8]">
                    Global Events
                  </div>
                  {matchingEvents.map((evt, idx) => {
                    const globalIdx = combinedLocations.length + idx;
                    const isSelected = selectedIndex === globalIdx;
                    return (
                      <button
                        key={evt.id}
                        type="button"
                        onClick={() => handleSelectEventItem(evt)}
                        onMouseEnter={() => setSelectedIndex(globalIdx)}
                        className={`flex min-h-[44px] w-full items-center justify-between gap-2 px-4 py-2.5 text-left text-xs transition-colors ${
                          isSelected
                            ? "bg-[#121B2C] text-[#38BDF8]"
                            : "bg-[#080D18] text-[#F4F7FF] hover:bg-[#121B2C]"
                        }`}
                        role="option"
                        aria-selected={isSelected}
                      >
                        <div className="flex items-center gap-2 min-w-0 flex-1">
                          {getEventCategoryIcon(evt.category)}
                          <span className="font-medium leading-snug break-words">{evt.title}</span>
                        </div>
                        <span className="text-[11px] text-[#A5B2C8] shrink-0 capitalize">
                          {evt.category}
                        </span>
                      </button>
                    );
                  })}
                </div>
              )}
            </div>
          )}
        </div>
      )}
    </div>
  );
}

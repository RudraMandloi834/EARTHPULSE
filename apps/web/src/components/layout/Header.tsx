"use client";

import React, { useState, useRef, useEffect, useCallback } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import {
  Newspaper,
  MoreHorizontal,
  Activity,
  Database,
  Compass,
  Flame,
  Info,
  X,
  Home,
  Trophy,
} from "lucide-react";
import { BrandLogo } from "@/components/brand/BrandLogo";
import { LocationSearch } from "./LocationSearch";
import { SelectedLocation } from "@/features/search/locationTypes";
import { EarthPulseEvent } from "@/features/events/demoEvents";

interface HeaderProps {
  events?: EarthPulseEvent[];
  onSelectLocation: (location: SelectedLocation) => void;
  onSelectEvent?: (event: EarthPulseEvent) => void;
  onToggleNewsDrawer: () => void;
  isNewsDrawerOpen: boolean;
  onOpenEventsDrawer: () => void;
  onOpenIntelligenceDrawer: () => void;
  onOpenHistoricalArchive: () => void;
  onOpenGeoCategories: () => void;
  onResetAll?: () => void;
  isMenuOpen?: boolean;
  onToggleMenu?: () => void;
  onCloseMenu?: () => void;
  isSearchOpen?: boolean;
  onSearchOpenChange?: (open: boolean) => void;
}

/**
 * Calm, brand-led top navbar.
 *
 * Three clear zones on every breakpoint:
 * - Left: EARTHPULSE signature mark (wordmark appears when space allows)
 * - Center: Responsive Location Search
 * - Right: Global News + direct Cricket Centre link
 *
 * Mobile intentionally has no overflow menu; secondary workspace views stay
 * available through the desktop-only menu and their own panels.
 */
export function Header({
  events = [],
  onSelectLocation,
  onSelectEvent,
  onToggleNewsDrawer,
  isNewsDrawerOpen,
  onOpenEventsDrawer,
  onOpenIntelligenceDrawer,
  onOpenHistoricalArchive,
  onOpenGeoCategories,
  onResetAll,
  isMenuOpen: controlledMenuOpen,
  onToggleMenu,
  onCloseMenu,
  isSearchOpen,
  onSearchOpenChange,
}: HeaderProps) {
  const [internalMenuOpen, setInternalMenuOpen] = useState(false);
  const [showAttributionModal, setShowAttributionModal] = useState(false);
  const desktopMenuRef = useRef<HTMLDivElement>(null);
  const pathname = usePathname();
  const isCricketRoute = pathname?.startsWith("/sports/cricket") ?? false;

  const showMoreMenu = controlledMenuOpen !== undefined ? controlledMenuOpen : internalMenuOpen;
  const closeMenu = useCallback(() => {
    if (controlledMenuOpen === undefined) {
      setInternalMenuOpen(false);
    }
    onCloseMenu?.();
  }, [controlledMenuOpen, onCloseMenu]);
  const toggleMoreMenu = () => {
    if (onToggleMenu) {
      onToggleMenu();
    } else {
      setInternalMenuOpen((prev) => !prev);
    }
  };

  useEffect(() => {
    if (!showMoreMenu) return;

    const handlePointerDown = (e: PointerEvent) => {
      const target = e.target as HTMLElement | null;
      if (desktopMenuRef.current && !desktopMenuRef.current.contains(target)) {
        closeMenu();
      }
    };

    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.preventDefault();
        e.stopPropagation();
        closeMenu();
      }
    };

    window.addEventListener("pointerdown", handlePointerDown, true);
    document.addEventListener("keydown", handleKeyDown, true);
    return () => {
      window.removeEventListener("pointerdown", handlePointerDown, true);
      document.removeEventListener("keydown", handleKeyDown, true);
    };
  }, [showMoreMenu, closeMenu]);

  useEffect(() => {
    if (!showAttributionModal) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        setShowAttributionModal(false);
      }
    };
    document.addEventListener("keydown", handleKeyDown);
    return () => document.removeEventListener("keydown", handleKeyDown);
  }, [showAttributionModal]);

  const renderDesktopMenuItems = () => (
    <>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          onOpenEventsDrawer();
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#F4F7FF] transition-colors hover:bg-[#121B2C]"
      >
        <Flame className="h-4 w-4 shrink-0 text-[#FBBF24]" />
        <span>Live Events</span>
      </button>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          onOpenIntelligenceDrawer();
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#F4F7FF] transition-colors hover:bg-[#121B2C]"
      >
        <Activity className="h-4 w-4 shrink-0 text-[#8B5CF6]" />
        <span>Event Intelligence</span>
      </button>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          onOpenHistoricalArchive();
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#F4F7FF] transition-colors hover:bg-[#121B2C]"
      >
        <Database className="h-4 w-4 shrink-0 text-[#38BDF8]" />
        <span>Historical Archive</span>
      </button>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          onOpenGeoCategories();
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#F4F7FF] transition-colors hover:bg-[#121B2C]"
      >
        <Compass className="h-4 w-4 shrink-0 text-[#8B5CF6]" />
        <span>Geo &amp; Categories</span>
      </button>
      <div className="my-1.5 h-px bg-[#1B2638]" />
      <Link
        href="/"
        role="menuitem"
        prefetch={false}
        onClick={closeMenu}
        data-testid="menu-home-link"
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#A5B2C8] transition-colors hover:bg-[#121B2C] hover:text-[#F4F7FF]"
      >
        <Home className="h-4 w-4 shrink-0 text-[#38BDF8]" />
        <span>Overview Home</span>
      </Link>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          setShowAttributionModal(true);
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#A5B2C8] transition-colors hover:bg-[#121B2C] hover:text-[#F4F7FF]"
      >
        <Info className="h-4 w-4 shrink-0 text-[#F472D0]" />
        <span>Data Sources</span>
      </button>
    </>
  );

  return (
    <>
      <header
        className="relative z-40 shrink-0 border-b border-[#26344A]/80 bg-[#050711]/92 backdrop-blur-xl"
        role="banner"
      >
        <div className="mx-auto flex w-full max-w-[1600px] items-center gap-1.5 px-2 py-2 sm:gap-3 sm:px-5 sm:py-2.5">
          {/* Left: EARTHPULSE signature brand linking back to Homepage */}
          <Link
            href="/"
            prefetch={false}
            onClick={onResetAll}
            data-testid="navbar-brand-home-link"
            className="group flex min-h-[44px] min-w-[44px] shrink-0 items-center gap-2.5 rounded-xl px-1 text-left transition-colors hover:bg-[#0D1422] focus:outline-none focus:ring-2 focus:ring-[#38BDF8]/50 sm:min-w-0 sm:px-1.5"
            aria-label="EARTHPULSE home"
          >
            <BrandLogo
              idSuffix="header"
              markClassName="h-9 w-9 sm:h-10 sm:w-10"
              wordmarkClassName="hidden sm:inline-flex"
            />
          </Link>

          {/* Center: Prominent Unobstructed Search */}
          <div className="min-w-0 flex-1 sm:mx-1 sm:max-w-md">
            <LocationSearch
              onSelectLocation={onSelectLocation}
              onSelectEvent={onSelectEvent}
              events={events}
              placeholder="Search..."
              isOpen={isSearchOpen}
              onOpenChange={onSearchOpenChange}
            />
          </div>

          {/* Right: Global News + direct Cricket Centre navigation */}
          <div className="flex shrink-0 items-center gap-1 sm:gap-2">
            <button
              type="button"
              onClick={onToggleNewsDrawer}
              data-testid="navbar-global-news-btn"
              aria-pressed={isNewsDrawerOpen}
              className={`flex min-h-[44px] items-center gap-1 whitespace-nowrap rounded-full border border-transparent px-2 text-[11px] font-medium transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]/50 sm:gap-1.5 sm:px-3.5 sm:text-sm md:min-h-[38px] ${
                isNewsDrawerOpen
                  ? "ep-gradient-border-active bg-[#121B2C] text-[#F4F7FF]"
                  : "ep-gradient-border bg-[#0D1422] text-[#F4F7FF] hover:bg-[#121B2C]"
              }`}
            >
              <Newspaper className="h-3.5 w-3.5 shrink-0 text-[#38BDF8] sm:h-4 sm:w-4" />
              <span className="sm:hidden">News</span>
              <span className="hidden sm:inline">Global News</span>
            </button>

            <Link
              href="/sports/cricket"
              prefetch={false}
              data-testid="navbar-cricket-btn"
              aria-label="Cricket Centre"
              aria-current={isCricketRoute ? "page" : undefined}
              className={`inline-flex min-h-[44px] items-center gap-1 whitespace-nowrap rounded-full border px-2 text-[11px] font-medium transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]/50 sm:gap-2 sm:px-3.5 sm:text-sm md:min-h-[38px] ${
                isCricketRoute
                  ? "ep-gradient-border-active bg-[#121B2C] text-[#F4F7FF]"
                  : "ep-gradient-border bg-[#0D1422] text-[#F4F7FF] hover:bg-[#121B2C]"
              }`}
            >
              <Trophy className="h-3.5 w-3.5 shrink-0 text-[#38BDF8] sm:h-4 sm:w-4" />
              <span>Cricket Centre</span>
            </Link>

            {/* Desktop-only secondary views menu; mobile has no overflow menu */}
            <div className="relative hidden md:block" ref={desktopMenuRef}>
              <button
                type="button"
                onClick={toggleMoreMenu}
                data-testid="navbar-more-btn"
                aria-haspopup="menu"
                aria-expanded={showMoreMenu}
                aria-label="More views and sources"
                className={`flex min-h-[38px] min-w-[38px] items-center justify-center rounded-full border transition-colors focus:outline-none focus:ring-2 focus:ring-[#38BDF8]/50 ${
                  showMoreMenu
                    ? "ep-gradient-border-active border-transparent bg-[#121B2C] text-[#38BDF8]"
                    : "border-[#26344A] bg-[#0D1422] text-[#A5B2C8] hover:border-[#38BDF8]/50 hover:bg-[#121B2C] hover:text-[#F4F7FF]"
                }`}
              >
                <MoreHorizontal className="h-4 w-4" aria-hidden="true" />
              </button>

              {showMoreMenu && (
                <div
                  role="menu"
                  aria-label="Additional views"
                  data-testid="navbar-more-menu"
                  className="ep-gradient-border absolute right-0 top-12 z-50 hidden w-64 rounded-2xl border border-[#26344A] bg-[#080D18]/98 p-2 shadow-2xl backdrop-blur-xl md:block"
                >
                  {renderDesktopMenuItems()}
                </div>
              )}
            </div>
          </div>
        </div>
        <div
          aria-hidden="true"
          className="h-px w-full bg-gradient-to-r from-[#38BDF8]/30 via-[#3B82F6]/45 to-[#38BDF8]/20"
        />
      </header>

      {/* Data Attribution & Sources Modal */}
      {showAttributionModal && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-[#050711]/85 p-4 backdrop-blur-sm"
          role="dialog"
          aria-modal="true"
          aria-labelledby="sources-title"
          onClick={() => setShowAttributionModal(false)}
        >
          <div
            className="ep-gradient-border w-full max-w-lg rounded-2xl border border-[#26344A] bg-[#0D1422] p-6 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="mb-4 flex items-center justify-between border-b border-[#26344A] pb-3">
              <div className="flex items-center gap-2.5">
                <BrandLogo
                  idSuffix="sources-modal"
                  showWordmark={false}
                  markClassName="h-7 w-7"
                />
                <h3 id="sources-title" className="text-base font-semibold text-[#F4F7FF]">
                  Data Sources &amp; Attribution
                </h3>
              </div>
              <button
                type="button"
                onClick={() => setShowAttributionModal(false)}
                className="flex min-h-[44px] min-w-[44px] items-center justify-center rounded-xl text-[#A5B2C8] transition-colors hover:bg-[#121B2C] hover:text-[#F4F7FF]"
                aria-label="Close modal"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <p className="mb-4 text-sm leading-relaxed text-[#A5B2C8]">
              EARTHPULSE synthesizes verified global journalism alongside open environmental and hazard institutions:
            </p>

            <div className="max-h-72 space-y-2.5 overflow-y-auto pr-1 text-sm">
              <div className="rounded-xl border border-[#1B2638] bg-[#121B2C]/75 p-3">
                <div className="font-medium text-[#F4F7FF]">EARTHPULSE First-Party News Publishers</div>
                <div className="mt-0.5 text-xs text-[#A5B2C8]">
                  Verified RSS and compliant publisher ingestion with explicit source attribution.
                </div>
              </div>
              <div className="rounded-xl border border-[#1B2638] bg-[#121B2C]/75 p-3">
                <div className="font-medium text-[#F4F7FF]">Open-Meteo &amp; Copernicus CAMS</div>
                <div className="mt-0.5 text-xs text-[#A5B2C8]">
                  Live weather conditions, 7-day forecasts, and atmospheric air quality estimates.
                </div>
              </div>
              <div className="rounded-xl border border-[#1B2638] bg-[#121B2C]/75 p-3">
                <div className="font-medium text-[#F4F7FF]">USGS, GDACS &amp; NASA EONET</div>
                <div className="mt-0.5 text-xs text-[#A5B2C8]">
                  Global seismic telemetry, natural disasters, and environmental hazard events.
                </div>
              </div>
              <div className="rounded-xl border border-[#1B2638] bg-[#121B2C]/75 p-3">
                <div className="font-medium text-[#F4F7FF]">
                  NASA GIBS (VIIRS Black Marble), Esri &amp; Natural Earth
                </div>
                <div className="mt-0.5 text-xs text-[#A5B2C8]">
                  Earth satellite surface imagery, NASA/NOAA VIIRS Black Marble night-side city lights, and Natural Earth fallback.
                </div>
              </div>
            </div>
          </div>
        </div>
      )}
    </>
  );
}

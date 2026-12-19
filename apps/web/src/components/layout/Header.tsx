"use client";

import React, { useState, useRef, useEffect } from "react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import {
  Globe,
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
 * Minimal Globe-First Top Navbar
 *
 * Strictly 3 calm zones:
 * - Left: EARTHPULSE brand mark
 * - Center: Responsive Location Search
 * - Right: Global News primary CTA + More button (desktop dropdown / mobile bottom menu sheet)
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
  const setShowMoreMenu = (next: boolean) => {
    if (controlledMenuOpen === undefined) {
      setInternalMenuOpen(next);
    }
    if (!next) {
      onCloseMenu?.();
    } else if (!showMoreMenu) {
      onToggleMenu?.();
    }
  };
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
      if (target?.closest('[data-testid="mobile-more-menu-sheet"]')) {
        return;
      }
      if (desktopMenuRef.current && !desktopMenuRef.current.contains(target)) {
        if (onCloseMenu) {
          onCloseMenu();
        } else {
          setInternalMenuOpen(false);
        }
      }
    };

    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === "Escape") {
        e.preventDefault();
        e.stopPropagation();
        if (onCloseMenu) {
          onCloseMenu();
        } else {
          setInternalMenuOpen(false);
        }
      }
    };

    window.addEventListener("pointerdown", handlePointerDown, true);
    document.addEventListener("keydown", handleKeyDown, true);
    return () => {
      window.removeEventListener("pointerdown", handlePointerDown, true);
      document.removeEventListener("keydown", handleKeyDown, true);
    };
  }, [showMoreMenu, onCloseMenu]);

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

  const closeMenu = () => setShowMoreMenu(false);

  const renderMenuItems = () => (
    <>
      <Link
        href="/sports/cricket"
        role="menuitem"
        onClick={closeMenu}
        data-testid="menu-cricket-link"
        aria-current={isCricketRoute ? "page" : undefined}
        className={`flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium transition-colors ${
          isCricketRoute
            ? "bg-[#121B2C] text-[#38BDF8]"
            : "text-[#F4F7FF] hover:bg-[#121B2C]"
        }`}
      >
        <Trophy className="h-4 w-4 text-[#38BDF8] shrink-0" />
        <span>Cricket Centre</span>
      </Link>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          onOpenEventsDrawer();
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#F4F7FF] hover:bg-[#121B2C] transition-colors"
      >
        <Flame className="h-4 w-4 text-[#FBBF24] shrink-0" />
        <span>Live Events</span>
      </button>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          onOpenIntelligenceDrawer();
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#F4F7FF] hover:bg-[#121B2C] transition-colors"
      >
        <Activity className="h-4 w-4 text-[#8B5CF6] shrink-0" />
        <span>Event Intelligence</span>
      </button>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          onOpenHistoricalArchive();
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#F4F7FF] hover:bg-[#121B2C] transition-colors"
      >
        <Database className="h-4 w-4 text-[#38BDF8] shrink-0" />
        <span>Historical Archive</span>
      </button>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          onOpenGeoCategories();
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm font-medium text-[#F4F7FF] hover:bg-[#121B2C] transition-colors"
      >
        <Compass className="h-4 w-4 text-[#8B5CF6] shrink-0" />
        <span>Geo &amp; Categories</span>
      </button>
      <div className="my-1.5 h-px bg-[#1B2638]" />
      <Link
        href="/"
        role="menuitem"
        onClick={closeMenu}
        data-testid="menu-home-link"
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#F4F7FF] transition-colors"
      >
        <Home className="h-4 w-4 text-[#38BDF8] shrink-0" />
        <span>Overview Home</span>
      </Link>
      <button
        type="button"
        role="menuitem"
        onClick={() => {
          closeMenu();
          setShowAttributionModal(true);
        }}
        className="flex min-h-[46px] w-full items-center gap-3 rounded-xl px-3.5 py-2.5 text-left text-sm text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#F4F7FF] transition-colors"
      >
        <Info className="h-4 w-4 text-[#F472D0] shrink-0" />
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
        <div className="mx-auto flex max-w-[1600px] items-center justify-between gap-1.5 px-2.5 py-2 sm:gap-4 sm:px-5 sm:py-2.5">
          {/* Left: Clean Brand Identity linking back to Homepage */}
          <Link
            href="/"
            onClick={onResetAll}
            data-testid="navbar-brand-home-link"
            className="flex min-h-[44px] min-w-[44px] sm:min-w-0 md:min-h-[38px] shrink-0 items-center justify-center gap-2.5 rounded-xl px-1 sm:px-1.5 text-left transition-colors hover:bg-[#0D1422] focus:outline-none focus:ring-2 focus:ring-[#8B5CF6]/60"
            aria-label="EARTHPULSE home"
          >
            <div className="ep-gradient-border flex h-8 w-8 items-center justify-center rounded-xl bg-[#0D1422] text-[#38BDF8] shadow-glow-violet">
              <Globe className="h-4 w-4" />
            </div>
            <span className="hidden sm:inline text-[15px] font-semibold tracking-tight text-[#F4F7FF]">
              EARTHPULSE
            </span>
          </Link>

          {/* Center: Prominent Unobstructed Search */}
          <div className="flex-1 max-w-md min-w-0">
            <LocationSearch
              onSelectLocation={onSelectLocation}
              onSelectEvent={onSelectEvent}
              events={events}
              placeholder="Search..."
              isOpen={isSearchOpen}
              onOpenChange={onSearchOpenChange}
            />
          </div>

          {/* Right: Global News & Secondary More Menu */}
          <div className="flex shrink-0 items-center gap-1.5 sm:gap-2">
            <button
              type="button"
              onClick={() => {
                closeMenu();
                onToggleNewsDrawer();
              }}
              data-testid="navbar-global-news-btn"
              aria-pressed={isNewsDrawerOpen}
              className={`flex min-h-[44px] md:min-h-[38px] items-center gap-1.5 sm:gap-2 rounded-full border border-transparent px-2.5 sm:px-3.5 text-xs sm:text-sm font-medium transition-colors focus:outline-none focus:ring-2 focus:ring-[#8B5CF6]/60 ${
                isNewsDrawerOpen
                  ? "ep-gradient-border-active bg-[#121B2C] text-[#F4F7FF]"
                  : "ep-gradient-border bg-[#0D1422] text-[#F4F7FF] hover:bg-[#121B2C]"
              }`}
            >
              <Newspaper className="h-4 w-4 text-[#38BDF8] shrink-0" />
              <span className="hidden sm:inline">Global News</span>
              <span className="sm:hidden">News</span>
            </button>

            <Link
              href="/sports/cricket"
              data-testid="navbar-cricket-btn"
              aria-label="Cricket Centre"
              aria-current={isCricketRoute ? "page" : undefined}
              className={`hidden md:inline-flex min-h-[38px] items-center gap-2 rounded-full border px-3.5 text-sm font-medium transition-colors focus:outline-none focus:ring-2 focus:ring-[#8B5CF6]/60 ${
                isCricketRoute
                  ? "ep-gradient-border-active bg-[#121B2C] text-[#F4F7FF]"
                  : "ep-gradient-border bg-[#0D1422] text-[#F4F7FF] hover:bg-[#121B2C]"
              }`}
            >
              <Trophy className="h-4 w-4 text-[#38BDF8] shrink-0" />
              <span>Cricket</span>
            </Link>

            <div className="relative" ref={desktopMenuRef}>
              <button
                type="button"
                onClick={toggleMoreMenu}
                data-testid="navbar-more-btn"
                aria-haspopup="menu"
                aria-expanded={showMoreMenu}
                aria-label="More views and sources"
                className={`flex min-h-[44px] min-w-[44px] md:min-h-[38px] md:min-w-[38px] items-center justify-center rounded-full border transition-colors focus:outline-none focus:ring-2 focus:ring-[#8B5CF6]/60 ${
                  showMoreMenu
                    ? "ep-gradient-border-active border-transparent bg-[#121B2C] text-[#38BDF8]"
                    : "border-[#26344A] bg-[#0D1422] text-[#A5B2C8] hover:border-[#8B5CF6]/50 hover:text-[#F4F7FF] hover:bg-[#121B2C]"
                }`}
              >
                <MoreHorizontal className="h-4 w-4" />
              </button>

              {/* Desktop Dropdown Menu */}
              {showMoreMenu && (
                <div
                  role="menu"
                  aria-label="Additional views"
                  data-testid="navbar-more-menu"
                  className="ep-gradient-border hidden md:block absolute right-0 top-12 z-50 w-64 rounded-2xl border border-[#26344A] bg-[#080D18]/98 backdrop-blur-xl p-2 shadow-2xl"
                >
                  {renderMenuItems()}
                </div>
              )}
            </div>
          </div>
        </div>
        <div
          aria-hidden="true"
          className="h-px w-full bg-gradient-to-r from-[#38BDF8]/30 via-[#8B5CF6]/55 to-[#F472D0]/30"
        />
      </header>

      {/* Mobile Secondary Menu Bottom Sheet (Outside <header> so viewport fixed bounds work cleanly) */}
      {showMoreMenu && (
        <div className="md:hidden">
          <div
            className="fixed inset-0 z-50 bg-[#050711]/80 backdrop-blur-sm"
            onClick={closeMenu}
            aria-hidden="true"
            data-testid="mobile-more-menu-backdrop"
          />
          <div
            role="menu"
            aria-label="Additional views"
            data-testid="mobile-more-menu-sheet"
            className="ep-gradient-border fixed inset-x-3 bottom-[max(0.75rem,env(safe-area-inset-bottom))] z-50 rounded-2xl border border-[#26344A] bg-[#080D18] p-3.5 shadow-2xl space-y-1"
          >
            <div className="flex items-center justify-between border-b border-[#1B2638] pb-2.5 mb-2 px-1">
              <span className="text-sm font-semibold text-[#F4F7FF]">Explore Views</span>
              <button
                type="button"
                onClick={closeMenu}
                aria-label="Close menu"
                data-testid="mobile-more-menu-close-btn"
                className="flex min-h-[44px] min-w-[44px] items-center justify-center rounded-xl text-[#A5B2C8] hover:bg-[#121B2C] hover:text-[#F4F7FF]"
              >
                <X className="h-4 w-4" />
              </button>
            </div>
            {renderMenuItems()}
          </div>
        </div>
      )}

      {/* Data Attribution & Sources Modal */}
      {showAttributionModal && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-[#050711]/85 backdrop-blur-sm p-4"
          role="dialog"
          aria-modal="true"
          aria-labelledby="sources-title"
          onClick={() => setShowAttributionModal(false)}
        >
          <div
            className="ep-gradient-border w-full max-w-lg rounded-2xl border border-[#26344A] bg-[#0D1422] p-6 shadow-2xl"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-center justify-between border-b border-[#26344A] pb-3 mb-4">
              <div className="flex items-center gap-2">
                <Globe className="h-5 w-5 text-[#38BDF8]" />
                <h3 id="sources-title" className="text-base font-semibold text-[#F4F7FF]">
                  Data Sources &amp; Attribution
                </h3>
              </div>
              <button
                type="button"
                onClick={() => setShowAttributionModal(false)}
                className="flex min-h-[44px] min-w-[44px] items-center justify-center rounded-xl text-[#A5B2C8] hover:text-[#F4F7FF] hover:bg-[#121B2C] transition-colors"
                aria-label="Close modal"
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <p className="text-sm text-[#A5B2C8] mb-4 leading-relaxed">
              EARTHPULSE synthesizes verified global journalism alongside open environmental and hazard institutions:
            </p>

            <div className="space-y-2.5 max-h-72 overflow-y-auto pr-1 text-sm">
              <div className="rounded-xl border border-[#1B2638] bg-[#121B2C]/75 p-3">
                <div className="font-medium text-[#F4F7FF]">EARTHPULSE First-Party News Publishers</div>
                <div className="text-xs text-[#A5B2C8] mt-0.5">
                  Verified RSS and compliant publisher ingestion with explicit source attribution.
                </div>
              </div>
              <div className="rounded-xl border border-[#1B2638] bg-[#121B2C]/75 p-3">
                <div className="font-medium text-[#F4F7FF]">Open-Meteo &amp; Copernicus CAMS</div>
                <div className="text-xs text-[#A5B2C8] mt-0.5">
                  Live weather conditions, 7-day forecasts, and atmospheric air quality estimates.
                </div>
              </div>
              <div className="rounded-xl border border-[#1B2638] bg-[#121B2C]/75 p-3">
                <div className="font-medium text-[#F4F7FF]">USGS, GDACS &amp; NASA EONET</div>
                <div className="text-xs text-[#A5B2C8] mt-0.5">
                  Global seismic telemetry, natural disasters, and environmental hazard events.
                </div>
              </div>
              <div className="rounded-xl border border-[#1B2638] bg-[#121B2C]/75 p-3">
                <div className="font-medium text-[#F4F7FF]">
                  NASA GIBS (VIIRS Black Marble), Esri &amp; Natural Earth
                </div>
                <div className="text-xs text-[#A5B2C8] mt-0.5">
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

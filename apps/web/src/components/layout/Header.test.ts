import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

describe("Cricket Centre Phase 5 — navigation integration", () => {
  const source = readSource("src/components/layout/Header.tsx");
  const workspaceSource = readSource("src/components/platform/LivePlatformWorkspace.tsx");

  it("exposes Cricket Centre directly in the navbar on every breakpoint", () => {
    const newsIndex = source.indexOf('data-testid="navbar-global-news-btn"');
    const cricketIndex = source.indexOf('data-testid="navbar-cricket-btn"');
    const moreIndex = source.indexOf('data-testid="navbar-more-btn"');

    expect(newsIndex).toBeGreaterThan(-1);
    expect(cricketIndex).toBeGreaterThan(newsIndex);
    expect(moreIndex).toBeGreaterThan(cricketIndex);
    expect(source).toContain('href="/sports/cricket"');
    expect(source).toContain('aria-label="Cricket Centre"');
    expect(source).toContain("<span>Cricket Centre</span>");
    // The single Cricket link is visible at all breakpoints, not desktop-only.
    expect(source).not.toContain("hidden md:inline-flex");
    expect(source.match(/href="\/sports\/cricket"/g)).toHaveLength(1);
    expect(source).not.toContain('data-testid="menu-cricket-link"');
  });

  it("removes the mobile three-dot menu and Explore Views sheet completely", () => {
    expect(source).not.toContain("mobile-more-menu-sheet");
    expect(source).not.toContain("mobile-more-menu-backdrop");
    expect(source).not.toContain("mobile-more-menu-close-btn");
    expect(source).not.toContain("Explore Views");
    expect(source).not.toContain("hamburger");
    // The only remaining overflow control is scoped to desktop via hidden md:block.
    expect(source).toContain('className="relative hidden md:block"');
    expect(source).toContain('className="ep-gradient-border absolute right-0 top-12 z-50 hidden w-64');
    expect(source).not.toContain("bottom-nav");
  });

  it("preserves desktop views, home and data sources without duplicating Cricket", () => {
    for (const label of [
      "Live Events",
      "Event Intelligence",
      "Historical Archive",
      "Geo &amp; Categories",
      "Overview Home",
      "Data Sources",
    ]) {
      expect(source).toContain(label);
    }
    expect(source).toContain("onOpenEventsDrawer");
    expect(source).toContain("onOpenIntelligenceDrawer");
    expect(source).toContain("onOpenHistoricalArchive");
    expect(source).toContain("onOpenGeoCategories");
    expect(workspaceSource).toContain('dispatchPanel({ type: "OPEN_SECONDARY", tool: "EVENTS" })');
    expect(workspaceSource).toContain('dispatchPanel({ type: "OPEN_SECONDARY", tool: "EVENT_INTEL" })');
    expect(workspaceSource).toContain('dispatchPanel({ type: "OPEN_SECONDARY", tool: "ARCHIVE" })');
    expect(workspaceSource).toContain('dispatchPanel({ type: "OPEN_SECONDARY", tool: "GEO_CATEGORIES" })');
    expect(source).toContain('data-testid="menu-home-link"');
    expect(source).toContain('href="/"');
  });

  it("highlights the active cricket route and keeps accessible touch targets", () => {
    expect(source).toContain("usePathname");
    expect(source).toContain('pathname?.startsWith("/sports/cricket")');
    expect(source).toContain('aria-current={isCricketRoute ? "page" : undefined}');
    expect(source).toContain("ep-gradient-border-active");
    expect(source).toContain("min-h-[44px]");
    expect(source).toContain('focus:outline-none focus:ring-2 focus:ring-[#38BDF8]/50');
  });

  it("uses the shared EARTHPULSE brand mark and keeps mobile widths shrink-safe", () => {
    expect(source).toContain('import { BrandLogo } from "@/components/brand/BrandLogo"');
    expect(source).toContain("<BrandLogo");
    expect(source).not.toContain("Globe");
    expect(source).toContain('data-testid="navbar-brand-home-link"');
    expect(source).toContain('aria-label="EARTHPULSE home"');
    expect(source).toContain("min-w-0 flex-1");
    expect(source).toContain("shrink-0");
    expect(source).toContain('wordmarkClassName="hidden sm:inline-flex"');
    expect(source).toContain("whitespace-nowrap");
  });
});

describe("EARTHPULSE brand consistency across logo placements", () => {
  it("uses BrandLogo in header, homepage and Cricket Centre shell", () => {
    const header = readSource("src/components/layout/Header.tsx");
    const homepage = readSource("src/components/home/CinematicHomepage.tsx");
    const sportsHeader = readSource("src/components/sports/SportsHeader.tsx");
    const icon = readSource("src/app/icon.svg");

    expect(header).toContain("<BrandLogo");
    expect(homepage).toContain('import { BrandLogo } from "@/components/brand/BrandLogo"');
    expect(homepage).toContain("<BrandLogo");
    expect(homepage).not.toContain("<Globe className");
    expect(sportsHeader).toContain('import { BrandLogo } from "@/components/brand/BrandLogo"');
    expect(sportsHeader).toContain("<BrandLogo");
    expect(sportsHeader).not.toContain("<svg");
    expect(icon).toContain("epHorizon");
    expect(icon).toContain("epPulse");
    expect(icon).not.toContain("#8B5CF6");
  });
});

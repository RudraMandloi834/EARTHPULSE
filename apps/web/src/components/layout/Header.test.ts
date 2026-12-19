import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";

describe("Cricket Centre Phase 5 — navigation integration", () => {
  const source = fs.readFileSync(
    path.resolve(process.cwd(), "src/components/layout/Header.tsx"),
    "utf8"
  );

  it("adds a desktop Cricket link beside Global News", () => {
    const newsIndex = source.indexOf('data-testid="navbar-global-news-btn"');
    const cricketIndex = source.indexOf('data-testid="navbar-cricket-btn"');
    const moreIndex = source.indexOf('data-testid="navbar-more-btn"');

    expect(newsIndex).toBeGreaterThan(-1);
    expect(cricketIndex).toBeGreaterThan(newsIndex);
    expect(moreIndex).toBeGreaterThan(cricketIndex);
    expect(source).toContain('href="/sports/cricket"');
    expect(source).toContain('aria-label="Cricket Centre"');
    expect(source).toContain("hidden md:inline-flex");
  });

  it("adds Cricket Centre inside the existing overflow menu, not a new bottom navigation", () => {
    const menuIndex = source.indexOf("const renderMenuItems = () => (");
    const cricketIndex = source.indexOf('data-testid="menu-cricket-link"');
    const eventsIndex = source.indexOf(">Live Events<");

    expect(menuIndex).toBeGreaterThan(-1);
    expect(cricketIndex).toBeGreaterThan(menuIndex);
    expect(eventsIndex).toBeGreaterThan(cricketIndex);
    expect(source).toContain("<span>Cricket Centre</span>");
    expect(source).not.toContain("bottom-nav");
  });

  it("preserves every existing navigation item", () => {
    for (const label of [
      "Global News",
      "Live Events",
      "Event Intelligence",
      "Historical Archive",
      "Geo &amp; Categories",
      "Overview Home",
      "Data Sources",
    ]) {
      expect(source).toContain(label);
    }
  });

  it("highlights the active cricket route and keeps accessible touch targets", () => {
    expect(source).toContain("usePathname");
    expect(source).toContain('pathname?.startsWith("/sports/cricket")');
    expect(source).toContain('aria-current={isCricketRoute ? "page" : undefined}');
    expect(source).toContain("ep-gradient-border-active");
    expect(source).toContain("min-h-[46px]");
    expect(source).toContain('focus:outline-none focus:ring-2');
  });
});

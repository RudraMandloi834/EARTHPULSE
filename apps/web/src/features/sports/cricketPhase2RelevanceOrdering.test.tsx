import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import { renderToStaticMarkup } from "react-dom/server";
import { CricketCentre } from "@/components/sports/CricketCentre";
import { CRICKET_QUICK_CATEGORY_OPTIONS } from "@/features/sports/cricketConstants";
import { makeMatch } from "@/features/sports/cricketTestData";
import {
  cricketFiltersFromSearchParams,
  cricketFiltersToSearchParams,
  cricketMatchRelevanceTier,
  dedupeMatchesById,
  EMPTY_CRICKET_FILTERS,
  filterCricketMatches,
  patchForQuickCategory,
  resolveActiveQuickCategory,
  selectFeaturedLiveMatch,
  sortMatchesByRelevance,
  toggleIndiaFilterPatch,
} from "@/features/sports/cricketUtils";
import type { CricketFilterState, CricketMatch } from "@/features/sports/cricketTypes";

function readSource(relativePath: string): string {
  const fromCwd = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

describe("Cricket Phase 2 — international match relevance & quick category filters", () => {
  it("ranks Sri Lanka vs India senior ODI and India Women above earlier Vijay Hazare domestic matches", () => {
    const vijayHazare = makeMatch({
      id: "dom-1",
      headline: "Tripura vs Puducherry",
      status: "LIVE",
      format: "ODI",
      category: "MENS",
      scope: "DOMESTIC",
      indiaMatch: true,
      indiaCategory: "DOMESTIC_INDIA",
      scheduledAt: "2026-12-16T03:15:00Z",
    });
    const domesticWomen = makeMatch({
      id: "dom-w",
      headline: "Bengal Women vs Mumbai Women",
      status: "LIVE",
      format: "ODI",
      category: "WOMENS",
      scope: "DOMESTIC",
      indiaMatch: true,
      indiaCategory: "DOMESTIC_INDIA",
      scheduledAt: "2026-12-16T03:00:00Z",
    });
    const franchise = makeMatch({
      id: "fran-1",
      headline: "Mumbai Indians vs CSK",
      status: "LIVE",
      format: "T20",
      category: "MENS",
      scope: "FRANCHISE",
      indiaMatch: true,
      indiaCategory: "FRANCHISE_INDIA",
      scheduledAt: "2026-12-16T05:00:00Z",
    });
    const u19 = makeMatch({
      id: "u19-1",
      headline: "India U19 vs Sri Lanka U19",
      status: "LIVE",
      format: "ODI",
      category: "YOUTH",
      scope: "INTERNATIONAL",
      indiaMatch: true,
      indiaCategory: "YOUTH_U19",
      scheduledAt: "2026-12-16T04:00:00Z",
    });
    const otherIntl = makeMatch({
      id: "icc-1",
      headline: "Scotland vs Namibia",
      status: "LIVE",
      format: "ODI",
      category: "UNKNOWN",
      scope: "INTERNATIONAL",
      indiaMatch: false,
      indiaCategory: null,
      scheduledAt: "2026-12-16T06:00:00Z",
    });
    const indiaWomen = makeMatch({
      id: "w-ind",
      headline: "South Africa Women vs India Women",
      status: "LIVE",
      format: "ODI",
      category: "WOMENS",
      scope: "INTERNATIONAL",
      indiaMatch: true,
      indiaCategory: "WOMENS_INTERNATIONAL",
      scheduledAt: "2026-12-16T08:00:00Z",
    });
    const slVsInd = makeMatch({
      id: "sl-ind",
      headline: "Sri Lanka vs India",
      status: "LIVE",
      format: "ODI",
      category: "MENS",
      scope: "INTERNATIONAL",
      indiaMatch: true,
      indiaCategory: "MENS_INTERNATIONAL",
      scheduledAt: "2026-12-16T08:30:00Z",
    });

    const sorted = sortMatchesByRelevance([
      domesticWomen,
      vijayHazare,
      franchise,
      u19,
      otherIntl,
      indiaWomen,
      slVsInd,
    ]);

    expect(sorted.map((m) => m.id)).toEqual([
      "sl-ind",
      "w-ind",
      "icc-1",
      "u19-1",
      "fran-1",
      "dom-w",
      "dom-1",
    ]);
    expect(selectFeaturedLiveMatch([vijayHazare, indiaWomen, slVsInd])?.id).toBe("sl-ind");
  });

  it("uses canonical fields for tiering rather than matching team-name strings", () => {
    const domesticWithIndiaWord = makeMatch({
      id: "dom-name",
      headline: "India XI vs Sri Lanka XI",
      indiaMatch: true,
      indiaCategory: "DOMESTIC_INDIA",
      scope: "DOMESTIC",
      category: "MENS",
    });
    const canonicalIntl = makeMatch({
      id: "intl-canon",
      headline: "Team Alpha vs Team Beta",
      indiaMatch: false,
      indiaCategory: null,
      scope: "INTERNATIONAL",
      category: "MENS",
    });

    expect(cricketMatchRelevanceTier(canonicalIntl)).toBeLessThan(
      cricketMatchRelevanceTier(domesticWithIndiaWord)
    );
  });

  it("supports National Teams, Men's Int'l, Women's Int'l, U19 / India A, Domestic and Franchise quick filters cleanly", () => {
    const indiaMens = makeMatch({
      id: "ind-m",
      indiaMatch: true,
      indiaCategory: "MENS_INTERNATIONAL",
      scope: "INTERNATIONAL",
      category: "MENS",
    });
    const indiaWomens = makeMatch({
      id: "ind-w",
      indiaMatch: true,
      indiaCategory: "WOMENS_INTERNATIONAL",
      scope: "INTERNATIONAL",
      category: "WOMENS",
    });
    const indiaU19 = makeMatch({
      id: "ind-u19",
      indiaMatch: true,
      indiaCategory: "YOUTH_U19",
      scope: "INTERNATIONAL",
      category: "YOUTH",
    });
    const indiaA = makeMatch({
      id: "ind-a",
      indiaMatch: true,
      indiaCategory: "INDIA_A",
      scope: "INTERNATIONAL",
      category: "MENS",
    });
    const indiaDomestic = makeMatch({
      id: "ind-dom",
      indiaMatch: true,
      indiaCategory: "DOMESTIC_INDIA",
      scope: "DOMESTIC",
      category: "MENS",
    });
    const indiaFranchise = makeMatch({
      id: "ind-fran",
      indiaMatch: true,
      indiaCategory: "FRANCHISE_INDIA",
      scope: "FRANCHISE",
      category: "MENS",
    });
    const ausDomestic = makeMatch({
      id: "aus-dom",
      indiaMatch: false,
      indiaCategory: null,
      scope: "DOMESTIC",
      category: "MENS",
    });

    const pool: CricketMatch[] = [
      indiaMens,
      indiaWomens,
      indiaU19,
      indiaA,
      indiaDomestic,
      indiaFranchise,
      ausDomestic,
    ];

    const indiaFilters: CricketFilterState = { ...EMPTY_CRICKET_FILTERS, indiaOnly: true };

    const nationalState = { ...indiaFilters, ...patchForQuickCategory(indiaFilters, "NATIONAL_TEAMS") };
    expect(filterCricketMatches(pool, nationalState).map((m) => m.id)).toEqual([
      "ind-m",
      "ind-w",
      "ind-u19",
      "ind-a",
    ]);

    const mensIntlState = { ...indiaFilters, ...patchForQuickCategory(indiaFilters, "MENS_INTERNATIONAL") };
    expect(filterCricketMatches(pool, mensIntlState).map((m) => m.id)).toEqual(["ind-m"]);

    const womensIntlState = { ...indiaFilters, ...patchForQuickCategory(indiaFilters, "WOMENS_INTERNATIONAL") };
    expect(filterCricketMatches(pool, womensIntlState).map((m) => m.id)).toEqual(["ind-w"]);

    const u19AState = { ...indiaFilters, ...patchForQuickCategory(indiaFilters, "U19_INDIA_A") };
    expect(filterCricketMatches(pool, u19AState).map((m) => m.id)).toEqual(["ind-u19", "ind-a"]);

    const domesticIndiaState = { ...indiaFilters, ...patchForQuickCategory(indiaFilters, "DOMESTIC") };
    expect(filterCricketMatches(pool, domesticIndiaState).map((m) => m.id)).toEqual(["ind-dom"]);
    expect(resolveActiveQuickCategory(domesticIndiaState)).toBe("DOMESTIC");

    // Switching India filter OFF preserves the user's selected Domestic category globally
    const globalDomesticState = { ...domesticIndiaState, ...toggleIndiaFilterPatch(domesticIndiaState) };
    expect(globalDomesticState.indiaOnly).toBe(false);
    expect(globalDomesticState.scope).toBe("DOMESTIC");
    expect(filterCricketMatches(pool, globalDomesticState).map((m) => m.id)).toEqual([
      "ind-dom",
      "aus-dom",
    ]);

    // Franchise global filter matches all franchises
    const franchiseGlobalState = {
      ...EMPTY_CRICKET_FILTERS,
      ...patchForQuickCategory(EMPTY_CRICKET_FILTERS, "FRANCHISE"),
    };
    expect(filterCricketMatches(pool, franchiseGlobalState).map((m) => m.id)).toEqual(["ind-fran"]);
  });

  it("round-trips NATIONAL_TEAMS and U19_INDIA_A filters safely in URL search params", () => {
    const params = cricketFiltersToSearchParams({
      ...EMPTY_CRICKET_FILTERS,
      indiaOnly: true,
      indiaCategory: "NATIONAL_TEAMS",
    });
    expect(params.get("india")).toBe("1");
    expect(params.get("indiaCategory")).toBe("NATIONAL_TEAMS");
    const parsed = cricketFiltersFromSearchParams(params);
    expect(parsed.indiaOnly).toBe(true);
    expect(parsed.indiaCategory).toBe("NATIONAL_TEAMS");
  });

  it("deduplicates match arrays without dropping server ordering", () => {
    const first = makeMatch({ id: "m-1", scheduledAt: "2026-12-16T08:30:00Z" });
    const dup = makeMatch({ id: "m-1", scheduledAt: "2026-12-16T08:30:00Z" });
    const second = makeMatch({ id: "m-2", scheduledAt: "2026-12-16T03:15:00Z" });
    expect(dedupeMatchesById([first, second, dup]).map((m) => m.id)).toEqual(["m-1", "m-2"]);
  });

  it("renders visible quick category filters in CricketCentre and removes unconditional chronological sorting", () => {
    const html = renderToStaticMarkup(<CricketCentre />);
    const decodedHtml = html.replace(/&#x27;/g, "'");
    const source = readSource("src/components/sports/CricketCentre.tsx");

    expect(html).toContain("cricket-quick-categories");
    for (const option of CRICKET_QUICK_CATEGORY_OPTIONS) {
      expect(html).toContain(`cricket-quick-cat-${option.testId}`);
      expect(decodedHtml).toContain(option.label);
    }

    // Must not unconditionally re-sort server LIVE / UPCOMING / RESULTS arrays chronologically
    expect(source).not.toContain("sortMatchesChronologically");
    expect(source).toContain("dedupeMatchesById");
    expect(source).toContain("sortMatchesByRelevance");
    // Switching tabs must not reset filters
    expect(source).toMatch(/const switchTab = \(section: PrimarySection\) => \{\s*if \(section === primarySection\) return;\s*historyPushRef\.current = true;\s*setServerPage\(0\);\s*setPrimarySection\(section\);\s*\};/);
    // Responsive layout across 320px/390px/tablet/desktop viewports uses flex-wrap with safe touch targets
    expect(html).toContain('data-testid="cricket-quick-categories"');
    expect(source).toContain("flex-wrap items-center gap-1.5");
  });
});

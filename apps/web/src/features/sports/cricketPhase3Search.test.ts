import fs from "node:fs";
import path from "node:path";
import { describe, expect, it } from "vitest";
import { makeFilters, makeMatch } from "./cricketTestData";
import { filterCricketMatches, matchesCricketSearchQuery } from "./cricketUtils";

function readCentreSource(): string {
  const rel = "src/components/sports/CricketCentre.tsx";
  const fromCwd = path.resolve(process.cwd(), rel);
  if (fs.existsSync(fromCwd)) {
    return fs.readFileSync(fromCwd, "utf8");
  }
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", rel), "utf8");
}

describe("Cricket Phase 3 — alias-aware and token-aware search", () => {
  const slVsInd = makeMatch({
    id: "ind-sl",
    headline: "Sri Lanka vs India",
    series: "Sri Lanka tour of India",
    teams: [
      { name: "Sri Lanka", shortName: "SL", color: "#3B82F6" },
      { name: "India", shortName: "IND", color: "#38BDF8" },
    ],
    indiaMatch: true,
    indiaCategory: "MENS_INTERNATIONAL",
    scope: "INTERNATIONAL",
    category: "MENS",
  });

  const indW = makeMatch({
    id: "ind-w",
    headline: "Australia Women vs India Women",
    series: "India Women tour of Australia",
    teams: [
      { name: "Australia Women", shortName: "AUS-W", color: "#38BDF8" },
      { name: "India Women", shortName: "IND-W", color: "#3B82F6" },
    ],
    indiaMatch: true,
    indiaCategory: "WOMENS_INTERNATIONAL",
    scope: "INTERNATIONAL",
    category: "WOMENS",
  });

  const windies = makeMatch({
    id: "wi",
    headline: "Windies vs England",
    series: "Windies Tour",
    teams: [
      { name: "Windies", shortName: "WI", color: "#7F1D1D" },
      { name: "England", shortName: "ENG", color: "#1D4ED8" },
    ],
    indiaMatch: false,
    indiaCategory: null,
    scope: "INTERNATIONAL",
    category: "MENS",
  });

  const indonesia = makeMatch({
    id: "idn",
    headline: "Indonesia vs Malaysia",
    series: "Asia Sub-Regional",
    teams: [
      { name: "Indonesia", shortName: "IDN", color: "#DC2626" },
      { name: "Malaysia", shortName: "MAS", color: "#FACC15" },
    ],
    indiaMatch: false,
    indiaCategory: null,
    scope: "INTERNATIONAL",
    category: "MENS",
  });

  const iplRcb = makeMatch({
    id: "ipl-rcb",
    headline: "Royal Challengers Bengaluru vs Mumbai Indians",
    series: "Indian Premier League",
    teams: [
      { name: "Royal Challengers Bengaluru", shortName: "RCB", color: "#DC2626" },
      { name: "Mumbai Indians", shortName: "MI", color: "#2563EB" },
    ],
    format: "T20",
    indiaMatch: true,
    indiaCategory: "FRANCHISE_INDIA",
    scope: "FRANCHISE",
    category: "MENS",
  });

  const vht = makeMatch({
    id: "vht-dom",
    headline: "Mumbai vs Baroda",
    series: "Vijay Hazare Trophy",
    teams: [
      { name: "Mumbai", shortName: "MUM", color: "#2563EB" },
      { name: "Baroda", shortName: "BDA", color: "#4F46E5" },
    ],
    format: "List A",
    indiaMatch: true,
    indiaCategory: "DOMESTIC_INDIA",
    scope: "DOMESTIC",
    category: "MENS",
  });

  it("matches reversed matchups and short codes cleanly", () => {
    for (const q of ["India vs Sri Lanka", "Sri Lanka vs India", "IND vs SL", "SL vs IND"]) {
      expect(matchesCricketSearchQuery(slVsInd, q)).toBe(true);
      expect(matchesCricketSearchQuery(indW, q)).toBe(false);
      expect(matchesCricketSearchQuery(windies, q)).toBe(false);
    }
  });

  it("does not allow short code IND to match Windies, Indonesia or Mumbai Indians", () => {
    expect(matchesCricketSearchQuery(slVsInd, "IND")).toBe(true);
    expect(matchesCricketSearchQuery(indW, "IND")).toBe(true);
    expect(matchesCricketSearchQuery(windies, "IND")).toBe(false);
    expect(matchesCricketSearchQuery(indonesia, "IND")).toBe(false);
    expect(matchesCricketSearchQuery(iplRcb, "IND")).toBe(false);
  });

  it("supports league, franchise, city spelling, and domestic aliases", () => {
    expect(matchesCricketSearchQuery(iplRcb, "IPL")).toBe(true);
    expect(matchesCricketSearchQuery(iplRcb, "Royal Challengers Bangalore")).toBe(true);
    expect(matchesCricketSearchQuery(vht, "VHT")).toBe(true);
    expect(matchesCricketSearchQuery(indW, "India Women")).toBe(true);
    expect(matchesCricketSearchQuery(indW, "IND-W")).toBe(true);
    expect(matchesCricketSearchQuery(slVsInd, "India Women")).toBe(false);
  });

  it("preserves category and status filters alongside alias-aware query filtering", () => {
    const pool = [slVsInd, indW, windies, indonesia, iplRcb, vht];
    const filtered = filterCricketMatches(
      pool,
      makeFilters({ query: "IND", indiaCategory: "MENS_INTERNATIONAL" })
    );
    expect(filtered.map((m) => m.id)).toEqual(["ind-sl"]);
  });

  it("debounces search input and avoids re-filtering away server DB-alias matches", () => {
    const source = readCentreSource();
    expect(source).toContain("filters.query ? 260 : 30");
    expect(source).toContain('usingServer && appliedFilters.query ? { ...appliedFilters, query: "" } : appliedFilters');
  });
});

import { readFileSync } from "node:fs";
import path from "node:path";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  clearCricketApiCaches,
  fetchCricketMatchQuery,
} from "@/features/sports/cricketApi";
import {
  CRICKET_FORMATS,
  CRICKET_INDIA_CATEGORY_OPTIONS,
  CRICKET_IST_DATE_PRESETS,
  CRICKET_MATCH_STATUS_OPTIONS,
} from "@/features/sports/cricketConstants";
import { makeEnvelope, makeMatch, OK_STATUS } from "@/features/sports/cricketTestData";
import {
  cricketFiltersFromSearchParams,
  cricketFiltersToSearchParams,
  describeCricketDataState,
  EMPTY_CRICKET_FILTERS,
  filterCricketMatches,
  getIstDatePresetRange,
  isIndiaMatch,
  matchDateKey,
} from "@/features/sports/cricketUtils";

const SPORTS_COMPONENTS_DIR = path.resolve(
  __dirname,
  "../../components/sports"
);
const HOME_COMPONENTS_DIR = path.resolve(__dirname, "../../components/home");

describe("Phase 5: India intelligence, IST date boundaries & state honesty", () => {
  afterEach(() => {
    clearCricketApiCaches();
    vi.unstubAllGlobals();
  });

  it("exposes structured India sub-category, verified format, status, and IST preset catalogs", () => {
    expect(CRICKET_INDIA_CATEGORY_OPTIONS.map((o) => o.value)).toEqual([
      "",
      "MENS_INTERNATIONAL",
      "WOMENS_INTERNATIONAL",
      "YOUTH_U19",
      "INDIA_A",
      "DOMESTIC_INDIA",
      "FRANCHISE_INDIA",
    ]);
    expect(CRICKET_FORMATS).toContain("Domestic T20");
    expect(CRICKET_FORMATS).toContain("First-Class");
    expect(CRICKET_FORMATS).toContain("List A");
    expect(CRICKET_MATCH_STATUS_OPTIONS.map((s) => s.value)).toEqual(
      expect.arrayContaining(["LIVE", "SCHEDULED", "COMPLETED", "ABANDONED", "POSTPONED"])
    );
    expect(CRICKET_IST_DATE_PRESETS.map((p) => p.id)).toEqual([
      "today",
      "tomorrow",
      "next7",
      "last7",
    ]);
  });

  it("classifies genuine India hierarchies cleanly and rejects Indonesia / West Indies / Windies false positives", () => {
    const indMen = makeMatch({
      id: "in-m",
      indiaMatch: true,
      indiaCategory: "MENS_INTERNATIONAL",
      teams: [
        { name: "India", shortName: "IND", color: null },
        { name: "Australia", shortName: "AUS", color: null },
      ],
      headline: "India vs Australia",
      series: "Border-Gavaskar Trophy",
    });
    const indWomen = makeMatch({
      id: "in-w",
      indiaMatch: true,
      indiaCategory: "WOMENS_INTERNATIONAL",
      teams: [
        { name: "India Women", shortName: "IND-W", color: null },
        { name: "England Women", shortName: "ENG-W", color: null },
      ],
      headline: "India Women vs England Women",
    });
    const indU19 = makeMatch({
      id: "in-u19",
      indiaMatch: true,
      indiaCategory: "YOUTH_U19",
      teams: [
        { name: "India U19", shortName: "IND19", color: null },
        { name: "South Africa U19", shortName: "SA19", color: null },
      ],
      headline: "India U19 vs South Africa U19",
    });
    const indA = makeMatch({
      id: "in-a",
      indiaMatch: true,
      indiaCategory: "INDIA_A",
      teams: [
        { name: "India A", shortName: "IND-A", color: null },
        { name: "England Lions", shortName: "LIONS", color: null },
      ],
      headline: "India A vs England Lions",
    });
    const ranji = makeMatch({
      id: "in-dom",
      indiaMatch: true,
      indiaCategory: "DOMESTIC_INDIA",
      teams: [
        { name: "Mumbai", shortName: "MUM", color: null },
        { name: "Karnataka", shortName: "KAR", color: null },
      ],
      headline: "Mumbai vs Karnataka",
      series: "Ranji Trophy",
    });
    const ipl = makeMatch({
      id: "in-ipl",
      indiaMatch: true,
      indiaCategory: "FRANCHISE_INDIA",
      teams: [
        { name: "Mumbai Indians", shortName: "MI", color: null },
        { name: "Chennai Super Kings", shortName: "CSK", color: null },
      ],
      headline: "Mumbai Indians vs Chennai Super Kings",
      series: "IPL",
    });
    const indonesia = makeMatch({
      id: "fp-idn",
      indiaMatch: false,
      teams: [
        { name: "Indonesia", shortName: "IDN", color: null },
        { name: "West Indies", shortName: "WI", color: null },
      ],
      headline: "Indonesia vs West Indies",
      series: "Global T20",
    });
    const windies = makeMatch({
      id: "fp-wi",
      teams: [
        { name: "Windies", shortName: "WI", color: null },
        { name: "Ireland", shortName: "IRE", color: null },
      ],
      headline: "Windies vs Ireland",
      series: "Tri-Series",
    });

    for (const genuine of [indMen, indWomen, indU19, indA, ranji, ipl]) {
      expect(isIndiaMatch(genuine)).toBe(true);
    }
    expect(isIndiaMatch(indonesia)).toBe(false);
    expect(isIndiaMatch(windies)).toBe(false);

    const womenOnly = filterCricketMatches(
      [indMen, indWomen, indU19, indA, ranji, ipl, indonesia],
      {
        ...EMPTY_CRICKET_FILTERS,
        indiaOnly: true,
        indiaCategory: "WOMENS_INTERNATIONAL",
      }
    );
    expect(womenOnly.map((m) => m.id)).toEqual(["in-w"]);
  });

  it("computes IST Asia/Kolkata date keys and presets accurately across UTC midnight boundaries", () => {
    // 2026-03-10T20:00:00Z is 2026-03-11 01:30 IST
    expect(matchDateKey(makeMatch({ scheduledAt: "2026-03-10T20:00:00Z" }))).toBe("2026-03-11");

    const now = new Date("2026-03-10T20:00:00Z"); // 2026-03-11 IST
    expect(getIstDatePresetRange("today", now)).toEqual({
      from: "2026-03-11",
      to: "2026-03-11",
    });
    expect(getIstDatePresetRange("tomorrow", now)).toEqual({
      from: "2026-03-12",
      to: "2026-03-12",
    });
    expect(getIstDatePresetRange("next7", now)).toEqual({
      from: "2026-03-11",
      to: "2026-03-17",
    });
    expect(getIstDatePresetRange("last7", now)).toEqual({
      from: "2026-03-05",
      to: "2026-03-11",
    });
  });

  it("round-trips indiaCategory and status URL parameters cleanly", () => {
    const params = cricketFiltersToSearchParams({
      ...EMPTY_CRICKET_FILTERS,
      indiaOnly: true,
      indiaCategory: "WOMENS_INTERNATIONAL",
      statusFilter: "ABANDONED",
      format: "Domestic T20",
    });
    expect(params.get("indiaCategory")).toBe("WOMENS_INTERNATIONAL");
    expect(params.get("status")).toBe("ABANDONED");
    expect(params.get("format")).toBe("Domestic T20");

    const parsed = cricketFiltersFromSearchParams(params);
    expect(parsed.indiaOnly).toBe(true);
    expect(parsed.indiaCategory).toBe("WOMENS_INTERNATIONAL");
    expect(parsed.statusFilter).toBe("ABANDONED");
    expect(parsed.format).toBe("Domestic T20");
  });

  it("distinguishes FRESH, CACHED, PENDING, STALE, and UNAVAILABLE states honestly", () => {
    expect(
      describeCricketDataState({ ...OK_STATUS, dataFreshness: "FRESH", availability: "AVAILABLE" })
        .tone
    ).toBe("fresh");
    expect(
      describeCricketDataState({ ...OK_STATUS, dataFreshness: "CACHED", availability: "AVAILABLE" })
        .tone
    ).toBe("cached");

    const pending = describeCricketDataState({
      ...OK_STATUS,
      degraded: true,
      stale: false,
      dataFreshness: "CACHED",
      availability: "PENDING",
    });
    expect(pending.tone).toBe("pending");
    expect(pending.shouldRevalidate).toBe(true);

    const stale = describeCricketDataState({
      ...OK_STATUS,
      degraded: true,
      stale: true,
      dataFreshness: "STALE",
      availability: "AVAILABLE",
    });
    expect(stale.tone).toBe("stale");
    expect(stale.shouldRevalidate).toBe(true);

    const unavailable = describeCricketDataState({
      ...OK_STATUS,
      degraded: true,
      stale: true,
      dataFreshness: "UNAVAILABLE",
      availability: "UNAVAILABLE",
    });
    expect(unavailable.tone).toBe("unavailable");
    expect(unavailable.shouldRevalidate).toBe(false);
  });

  it("forwards server-side India/IST/pagination query params and never caches PENDING responses", async () => {
    const urls: string[] = [];
    let callCount = 0;
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      urls.push(String(input));
      callCount += 1;
      const body =
        callCount === 1
          ? makeEnvelope([], {
              degraded: true,
              dataFreshness: "CACHED",
              availability: "PENDING",
            })
          : makeEnvelope([makeMatch({ id: "synced-after-pending" })]);
      return new Response(JSON.stringify(body), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    const first = await fetchCricketMatchQuery({
      status: "SCHEDULED",
      indiaOnly: true,
      indiaCategory: "YOUTH_U19",
      from: "2026-03-11",
      to: "2026-03-17",
      tz: "Asia/Kolkata",
      page: 1,
      limit: 40,
    });
    expect(first.ok).toBe(true);
    if (!first.ok) return;
    expect(first.response.dataStatus.availability).toBe("PENDING");
    expect(urls[0]).toContain("indiaCategory=YOUTH_U19");
    expect(urls[0]).toContain("tz=Asia%2FKolkata");
    expect(urls[0]).toContain("page=1");

    // Second call must hit network again instead of returning stale PENDING from client cache
    const second = await fetchCricketMatchQuery({
      status: "SCHEDULED",
      indiaOnly: true,
      indiaCategory: "YOUTH_U19",
      from: "2026-03-11",
      to: "2026-03-17",
      tz: "Asia/Kolkata",
      page: 1,
      limit: 40,
    });
    expect(fetchMock).toHaveBeenCalledTimes(2);
    expect(second.ok).toBe(true);
    if (!second.ok) return;
    expect(second.response.data.map((m) => m.id)).toEqual(["synced-after-pending"]);
  });

  it("keeps lazy scorecards, bounded auto-recovery, and server pagination wired in UI components", () => {
    const centreSrc = readFileSync(
      path.join(SPORTS_COMPONENTS_DIR, "CricketCentre.tsx"),
      "utf8"
    );
    const detailSrc = readFileSync(
      path.join(SPORTS_COMPONENTS_DIR, "MatchDetail.tsx"),
      "utf8"
    );
    const pulseSrc = readFileSync(
      path.join(HOME_COMPONENTS_DIR, "SportsPulseStrip.tsx"),
      "utf8"
    );

    expect(centreSrc).toContain("fetchCricketMatchQuery");
    expect(centreSrc).toContain("CRICKET_INDIA_CATEGORY_OPTIONS");
    expect(centreSrc).toContain("CRICKET_IST_DATE_PRESETS");
    expect(centreSrc).toContain("PaginationBar");
    expect(centreSrc).toContain("SERVER_PAGE_SIZE");

    expect(detailSrc).toContain("scorecardRequested");
    expect(detailSrc).toContain("describeCricketDataState");
    expect(detailSrc).toContain("match-detail-tabs");

    expect(pulseSrc).toContain("describeCricketDataState");
  });
});

import { readFileSync } from "node:fs";
import path from "node:path";
import { renderToStaticMarkup } from "react-dom/server";
import React from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SportsPulseStrip } from "@/components/home/SportsPulseStrip";
import { CricketCentre } from "@/components/sports/CricketCentre";
import { MatchDetail } from "@/components/sports/MatchDetail";
import {
  clearCricketApiCaches,
  fetchCricketMatch,
  fetchCricketMatchQuery,
  fetchCricketPlayer,
  fetchCricketScorecard,
  fetchCricketSeries,
  fetchCricketStandings,
} from "@/features/sports/cricketApi";
import {
  CRICKET_IST_DATE_PRESETS,
  CRICKET_STANDINGS_UNAVAILABLE_TEXT,
} from "@/features/sports/cricketConstants";
import {
  applyCricketEvent,
  applyCricketEventToBuckets,
  buildCricketEventsUrl,
  createEventDeduplicator,
  MAX_SSE_FALLBACK_POLLS,
  MAX_SSE_RECONNECT_ATTEMPTS,
  nextReconnectDelay,
  parseCricketEventPayload,
} from "@/features/sports/cricketSse";
import {
  makeEnvelope,
  makeEventPayload,
  makeMatch,
  makeScore,
  makeScorecard,
  OK_STATUS,
} from "@/features/sports/cricketTestData";
import {
  combineCricketDataStatus,
  describeCricketDataState,
  getIstDatePresetRange,
  hasVerifiedStandings,
  isScorecardAvailable,
  resolveScorecardInnings,
  selectSportsPulseMatch,
} from "@/features/sports/cricketUtils";

describe("Phase 6 E2E Cricket Product Completeness & Frontend Journeys", () => {
  afterEach(() => {
    clearCricketApiCaches();
    vi.unstubAllGlobals();
  });

  it("renders Homepage Sports Pulse strip, Cricket Centre shell, and MatchDetail cleanly without demo content", () => {
    const pulseHtml = renderToStaticMarkup(React.createElement(SportsPulseStrip));
    const centreHtml = renderToStaticMarkup(React.createElement(CricketCentre));
    const detailHtml = renderToStaticMarkup(
      React.createElement(MatchDetail, { matchId: "match-e2e-1" })
    );

    expect(pulseHtml).toContain("sports-pulse-skeleton");
    expect(centreHtml).toContain("cricket-primary-nav");
    expect(centreHtml).toContain("cricket-tab-live");
    expect(centreHtml).toContain("cricket-tab-upcoming");
    expect(centreHtml).toContain("cricket-tab-results");
    expect(centreHtml).toContain("cricket-tab-series");
    expect(centreHtml).not.toContain("cricket-tab-overview");
    expect(detailHtml).toContain("match-detail");

    for (const rendered of [pulseHtml, centreHtml, detailHtml]) {
      expect(rendered).not.toContain("Big Balls");
      expect(rendered).not.toContain("Highlightly");
    }
  });

  it("prioritizes live over upcoming in Homepage Sports Pulse without fabricating unavailable matches", () => {
    const live = makeMatch({ id: "live-1", status: "LIVE", scheduledAt: "2026-12-15T12:00:00Z" });
    const upcoming = makeMatch({
      id: "up-1",
      status: "SCHEDULED",
      scheduledAt: "2026-12-15T14:00:00Z",
    });

    expect(selectSportsPulseMatch([live], [upcoming])?.id).toBe("live-1");
    expect(selectSportsPulseMatch([], [upcoming])?.id).toBe("up-1");
    expect(selectSportsPulseMatch([], [])).toBeNull();
  });

  it("drives India sub-category, IST presets, and paginated database archive requests sequentially", async () => {
    const urls: string[] = [];
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      urls.push(url);
      if (url.includes("page=0")) {
        return new Response(
          JSON.stringify({
            ...makeEnvelope([makeMatch({ id: "ind-p0", indiaMatch: true, indiaCategory: "MENS_INTERNATIONAL" })]),
            pagination: {
              page: 0,
              limit: 20,
              totalItems: 2,
              totalPages: 2,
              hasNext: true,
              hasPrevious: false,
            },
          }),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      return new Response(
        JSON.stringify({
          ...makeEnvelope([makeMatch({ id: "ind-p1", indiaMatch: true, indiaCategory: "MENS_INTERNATIONAL" })]),
          pagination: {
            page: 1,
            limit: 20,
            totalItems: 2,
            totalPages: 2,
            hasNext: false,
            hasPrevious: true,
          },
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    });
    vi.stubGlobal("fetch", fetchMock);

    const istRange = getIstDatePresetRange("today", new Date("2026-12-15T06:00:00Z"));
    expect(CRICKET_IST_DATE_PRESETS.some((p) => p.id === "today")).toBe(true);

    const page0 = await fetchCricketMatchQuery({
      indiaOnly: true,
      indiaCategory: "MENS_INTERNATIONAL",
      from: istRange.from,
      to: istRange.to,
      tz: "Asia/Kolkata",
      page: 0,
      limit: 20,
    });
    const page1 = await fetchCricketMatchQuery({
      indiaOnly: true,
      indiaCategory: "MENS_INTERNATIONAL",
      from: istRange.from,
      to: istRange.to,
      tz: "Asia/Kolkata",
      page: 1,
      limit: 20,
    });

    expect(page0.ok && page0.response.pagination?.hasNext).toBe(true);
    expect(page1.ok && page1.response.pagination?.hasNext).toBe(false);
    expect(urls[0]).toContain("indiaOnly=true");
    expect(urls[0]).toContain("indiaCategory=MENS_INTERNATIONAL");
    expect(urls[0]).toContain("tz=Asia%2FKolkata");
    expect(urls[0]).toContain("page=0");
    expect(urls[1]).toContain("page=1");
  });

  it("recovers PENDING -> FRESH and STALE -> FRESH automatically and halts on UNAVAILABLE", async () => {
    let call = 0;
    const fetchMock = vi.fn(async () => {
      call += 1;
      if (call === 1) {
        return new Response(
          JSON.stringify(
            makeEnvelope([], { degraded: true, dataFreshness: "CACHED", availability: "PENDING" })
          ),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      if (call === 2) {
        return new Response(
          JSON.stringify(
            makeEnvelope([makeMatch({ id: "m-stale" })], {
              degraded: true,
              stale: true,
              dataFreshness: "STALE",
              availability: "AVAILABLE",
            })
          ),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      return new Response(
        JSON.stringify(
          makeEnvelope([makeMatch({ id: "m-fresh" })], {
            ...OK_STATUS,
            dataFreshness: "FRESH",
            availability: "AVAILABLE",
          })
        ),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    });
    vi.stubGlobal("fetch", fetchMock);

    const step1 = await fetchCricketMatchQuery({ status: "SCHEDULED", limit: 10 });
    expect(step1.ok).toBe(true);
    if (!step1.ok) return;
    expect(describeCricketDataState(step1.response.dataStatus).shouldRevalidate).toBe(true);

    // PENDING is never cached, so background revalidation immediately reaches step2 without manual force
    const step2 = await fetchCricketMatchQuery({ status: "SCHEDULED", limit: 10 });
    expect(step2.ok).toBe(true);
    if (!step2.ok) return;
    expect(describeCricketDataState(step2.response.dataStatus).tone).toBe("stale");
    expect(describeCricketDataState(step2.response.dataStatus).shouldRevalidate).toBe(true);

    // Explicit force retry transitions STALE -> FRESH
    const step3 = await fetchCricketMatchQuery(
      { status: "SCHEDULED", limit: 10 },
      undefined,
      { force: true }
    );
    expect(step3.ok).toBe(true);
    if (!step3.ok) return;
    expect(describeCricketDataState(step3.response.dataStatus).tone).toBe("fresh");
    expect(step3.response.data[0]?.id).toBe("m-fresh");

    const unavailableState = describeCricketDataState({
      ...OK_STATUS,
      degraded: true,
      stale: true,
      dataFreshness: "UNAVAILABLE",
      availability: "UNAVAILABLE",
    });
    expect(unavailableState.tone).toBe("unavailable");
    expect(unavailableState.shouldRevalidate).toBe(false);
  });

  it("validates match detail, scorecard, series/standings, and player null preservation", async () => {
    const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith("/matches/m-real")) {
        return new Response(
          JSON.stringify(
            makeEnvelope({
              match: makeMatch({ id: "m-real", status: "COMPLETED", scorecardAvailable: true }),
              liveState: [],
            })
          ),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      if (url.endsWith("/matches/m-real/scorecard")) {
        return new Response(
          JSON.stringify(makeEnvelope(makeScorecard({ matchId: "m-real", availability: "AVAILABLE" }))),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      if (url.includes("/series")) {
        return new Response(
          JSON.stringify(
            makeEnvelope([{ id: "s-1", name: "Quaid-e-Azam Trophy", format: "First-Class", season: 2026 }])
          ),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      if (url.includes("/standings")) {
        return new Response(
          JSON.stringify(
            makeEnvelope(
              { leagueId: "54638607", season: 2026, standings: [] },
              { degraded: true, dataFreshness: "UNAVAILABLE", availability: "UNAVAILABLE" }
            )
          ),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      if (url.includes("/players/")) {
        return new Response(
          JSON.stringify(
            makeEnvelope({
              id: "p-real",
              name: "Shah Abrar Hussain",
              team: null,
              profile: null,
              summary: [{ year: null, statistics: [] }],
            })
          ),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      return new Response(JSON.stringify(makeEnvelope([])), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    });
    vi.stubGlobal("fetch", fetchMock);

    const detail = await fetchCricketMatch("m-real");
    const card = await fetchCricketScorecard("m-real");
    const series = await fetchCricketSeries(10);
    const standings = await fetchCricketStandings("54638607", 2026);
    const player = await fetchCricketPlayer("p-real", "BIGBALLS");

    expect(detail.ok && detail.response.data.match.id === "m-real").toBe(true);
    expect(
      card.ok && detail.ok && isScorecardAvailable(card.response.data, detail.response.data.match)
    ).toBe(true);
    expect(
      card.ok && detail.ok && resolveScorecardInnings(card.response.data, detail.response.data.match).length
    ).toBeGreaterThan(0);
    expect(series.ok && series.response.data.length).toBe(1);
    expect(standings.ok && hasVerifiedStandings(standings.response.data)).toBe(false);
    expect(CRICKET_STANDINGS_UNAVAILABLE_TEXT).toContain("standings");
    expect(player.ok && player.response.data.summary[0]?.statistics).toEqual([]);

    const combined = combineCricketDataStatus([
      detail.ok ? detail.response.dataStatus : null,
      standings.ok ? standings.response.dataStatus : null,
    ]);
    expect(combined.degraded).toBe(true);
  });

  it("processes SSE updates, reconnect Last-Event-ID replay, deduplication, and bounded fallback cleanly", () => {
    expect(buildCricketEventsUrl("evt-41")).toBe("/api/v1/cricket/events?lastEventId=evt-41");
    expect(MAX_SSE_RECONNECT_ATTEMPTS).toBeGreaterThan(0);
    expect(MAX_SSE_RECONNECT_ATTEMPTS).toBeLessThanOrEqual(10);
    expect(MAX_SSE_FALLBACK_POLLS).toBeLessThanOrEqual(10);
    expect(nextReconnectDelay(3, () => 0.5)).toBeGreaterThan(0);

    const dedupe = createEventDeduplicator(10);
    expect(dedupe.accept("evt-42")).toBe(true);
    expect(dedupe.accept("evt-42")).toBe(false);

    const parsed = parseCricketEventPayload(
      JSON.stringify(
        makeEventPayload({
          matchId: "m-live-sse",
          status: "LIVE",
          score: makeScore({ total: 145, wickets: 3, overs: "16.2" }),
        })
      )
    );
    expect(parsed?.score?.total).toBe(145);

    const buckets = applyCricketEventToBuckets(
      {
        live: [],
        upcoming: [makeMatch({ id: "m-live-sse", status: "SCHEDULED" })],
        results: [],
      },
      parsed!
    );
    expect(buckets.upcoming).toHaveLength(0);
    expect(buckets.live.map((m) => m.id)).toEqual(["m-live-sse"]);

    const updated = applyCricketEvent(
      buckets.live,
      makeEventPayload({
        matchId: "m-live-sse",
        status: "COMPLETED",
        score: makeScore({ total: 189, wickets: 6, overs: "20.0", result: "India won by 22 runs" }),
      })
    );
    expect(updated[0]?.status).toBe("COMPLETED");
    expect(updated[0]?.score?.result).toContain("won");

    // Verify bounded background recovery caps exist in components (never infinite intervals)
    const centreSrc = readFileSync(
      path.resolve(__dirname, "../../components/sports/CricketCentre.tsx"),
      "utf8"
    );
    const detailSrc = readFileSync(
      path.resolve(__dirname, "../../components/sports/MatchDetail.tsx"),
      "utf8"
    );
    expect(centreSrc).toContain("recoveryAttemptsRef");
    expect(detailSrc).toContain("recoveryCountRef");
  });
});

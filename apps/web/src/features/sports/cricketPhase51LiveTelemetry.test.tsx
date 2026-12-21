import { renderToStaticMarkup } from "react-dom/server";
import { describe, expect, it } from "vitest";
import { LiveStateList } from "@/components/sports/MatchDetail";
import { parseCricketEventPayload } from "./cricketSse";
import type { CricketScoreState } from "./cricketTypes";
import { resolveUnifiedCricketDataState } from "./cricketUtils";

function makeScoreState(overrides: Partial<CricketScoreState> = {}): CricketScoreState {
  return {
    inningsId: "1",
    runs: 142,
    wickets: null,
    overs: "16.4",
    runRate: "8.52",
    target: 181,
    requiredRunRate: "7.50",
    matchStatus: "LIVE",
    provider: "BIGBALLS",
    providerRecordedAt: "2026-12-17T09:00:00Z",
    earthpulseFetchedAt: "2026-12-17T09:00:00Z",
    earthpulseUpdatedAt: "2026-12-17T11:59:00Z",
    dataAvailability: "AVAILABLE",
    ...overrides,
  };
}

describe("Phase 5.1 — Live telemetry nullability, SSE parsing and freshness", () => {
  it("keeps missing runs/wickets null in SSE live state instead of coercing to zero", () => {
    const missingWickets = parseCricketEventPayload(
      JSON.stringify({
        matchId: "m-1",
        status: "LIVE",
        liveState: {
          inningsId: "1",
          runs: 142,
          dataAvailability: "AVAILABLE",
          matchStatus: "LIVE",
          provider: "BIGBALLS",
          earthpulseFetchedAt: "2026-12-17T09:00:00Z",
          earthpulseUpdatedAt: "2026-12-17T09:00:10Z",
        },
      })
    );

    expect(missingWickets?.liveState).toMatchObject({
      inningsId: "1",
      runs: 142,
      wickets: null,
      providerRecordedAt: null,
      earthpulseFetchedAt: "2026-12-17T09:00:00Z",
      earthpulseUpdatedAt: "2026-12-17T09:00:10Z",
    });

    const missingRuns = parseCricketEventPayload(
      JSON.stringify({
        matchId: "m-1",
        status: "LIVE",
        liveState: {
          inningsId: "2",
          wickets: 3,
          dataAvailability: "AVAILABLE",
          matchStatus: "LIVE",
        },
      })
    );

    expect(missingRuns?.liveState).toMatchObject({
      inningsId: "2",
      runs: null,
      wickets: 3,
      providerRecordedAt: null,
    });
  });

  it("uses the live-state fetched timestamp over newer maintenance/updated timestamps", () => {
    const nowMs = Date.parse("2026-12-17T12:00:00Z");
    const resolution = resolveUnifiedCricketDataState({
      domain: "live",
      status: {
        degraded: false,
        stale: false,
        unavailableProviders: [],
        fetchedAt: "2026-12-17T11:59:50Z",
        lastUpdatedAt: "2026-12-17T11:59:00Z",
        dataFreshness: "FRESH",
        availability: "AVAILABLE",
      },
      hasData: true,
      isActiveMatch: true,
      scoreStates: [makeScoreState()],
      nowMs,
    });

    expect(resolution.syncedAt).toBe("2026-12-17T09:00:00Z");
    expect(resolution.freshnessTier).toBe("stale");
    expect(resolution.unifiedState).toBe("STALE");
  });

  it("renders honest unknown scores in MatchDetail without fabricating zero wickets", () => {
    const html = renderToStaticMarkup(
      <LiveStateList
        states={[
          makeScoreState(),
          makeScoreState({ inningsId: "2", runs: null, wickets: null, overs: null }),
          makeScoreState({ inningsId: "3", runs: 181, wickets: 6, overs: "20.0" }),
        ]}
      />
    );

    expect(html).toContain("match-detail-live-state");
    expect(html).toContain("Match situation");
    expect(html).toContain("142");
    expect(html).toContain("Awaiting verified score");
    expect(html).toContain("181/6");
    expect(html).not.toContain("142/");
    expect(html).not.toContain("142/null");
    expect(html).not.toContain("0/0");
    expect(html).not.toContain("Awaiting verified score ·");
  });
});

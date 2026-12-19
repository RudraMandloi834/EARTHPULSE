import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  clearCricketApiCaches,
  fetchCricketCompetitions,
  fetchCricketLive,
  fetchCricketMatch,
  fetchCricketMatches,
  fetchCricketMatchQuery,
  fetchCricketPlayer,
  fetchCricketScorecard,
  fetchCricketSeries,
  fetchCricketStandings,
} from "./cricketApi";
import {
  makeEnvelope,
  makeMatch,
  makeScorecard,
  makeSeries,
} from "./cricketTestData";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

describe("Cricket Centre Phase 5 — normalized API client", () => {
  let fetchMock: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    clearCricketApiCaches();
    fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    clearCricketApiCaches();
  });

  it("parses the CricketResponse envelope and calls the same-origin live endpoint", async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(makeEnvelope([makeMatch()])));

    const result = await fetchCricketLive(5);

    expect(result.ok).toBe(true);
    if (!result.ok) return;
    expect(result.response.data[0]?.id).toBe("match-1");
    expect(result.response.dataStatus.fetchedAt).toBe("2026-12-14T10:00:00Z");
    expect(String(fetchMock.mock.calls[0]![0])).toBe("/api/v1/cricket/live?limit=5");
    const init = fetchMock.mock.calls[0]![1] as RequestInit;
    expect(init.headers).toEqual({ Accept: "application/json" });
    expect(JSON.stringify(init)).not.toContain("apiKey");
    expect(JSON.stringify(init)).not.toContain("Authorization");
  });

  it("uses the actual status and limit parameters for matches", async () => {
    fetchMock.mockImplementation(async () => jsonResponse(makeEnvelope([makeMatch()])));

    await fetchCricketMatches("SCHEDULED", 50);
    await fetchCricketMatches("COMPLETED", 25);

    expect(String(fetchMock.mock.calls[0]![0])).toBe(
      "/api/v1/cricket/matches?status=SCHEDULED&limit=50"
    );
    expect(String(fetchMock.mock.calls[1]![0])).toBe(
      "/api/v1/cricket/matches?status=COMPLETED&limit=25"
    );
  });

  it("supports the additive server-side discovery query and competitions endpoint", async () => {
    fetchMock.mockImplementation(async () => jsonResponse(makeEnvelope([])));

    await fetchCricketMatchQuery({
      status: "SCHEDULED",
      limit: 20,
      format: "ODI",
      from: "2026-12-01",
      to: "2026-12-31",
      series: "Champions Trophy",
      q: "India",
    });
    await fetchCricketCompetitions(10);

    expect(String(fetchMock.mock.calls[0]![0])).toBe(
      "/api/v1/cricket/matches?status=SCHEDULED&limit=20&format=ODI&from=2026-12-01&to=2026-12-31&series=Champions+Trophy&q=India"
    );
    expect(String(fetchMock.mock.calls[1]![0])).toBe("/api/v1/cricket/competitions?limit=10");
  });

  it("connects the match detail, scorecard, series, standings and player endpoints", async () => {
    fetchMock.mockImplementation(async (url: string) => {
      if (String(url).includes("/scorecard")) return jsonResponse(makeEnvelope(makeScorecard()));
      if (String(url).includes("/series")) return jsonResponse(makeEnvelope([makeSeries()]));
      if (String(url).includes("/standings")) {
        return jsonResponse(makeEnvelope({ leagueId: "series-1", season: 2026, standings: [] }));
      }
      if (String(url).includes("/players")) {
        return jsonResponse(makeEnvelope({ id: "p1", name: "Player", team: "IND", profile: {}, summary: [] }));
      }
      return jsonResponse(
        makeEnvelope({ match: makeMatch(), liveState: [] })
      );
    });

    await fetchCricketMatch("match-1");
    await fetchCricketScorecard("match-1");
    await fetchCricketSeries(10);
    await fetchCricketStandings("series-1", 2026);
    await fetchCricketPlayer("p1", "BIGBALLS");

    const urls = fetchMock.mock.calls.map((call) => String(call[0]));
    expect(urls).toEqual([
      "/api/v1/cricket/matches/match-1",
      "/api/v1/cricket/matches/match-1/scorecard",
      "/api/v1/cricket/series?limit=10",
      "/api/v1/cricket/standings?leagueId=series-1&season=2026",
      "/api/v1/cricket/players/p1?provider=BIGBALLS",
    ]);
  });

  it("surfaces structured provider errors without inventing data", async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse(
        {
          error: "CRICKET_PROVIDER_ERROR",
          message: "BIGBALLS provider request failed (HTTP 429)",
          status: 503,
        },
        503
      )
    );

    const result = await fetchCricketLive(5);

    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.code).toBe("CRICKET_PROVIDER_ERROR");
    expect(result.status).toBe(503);
    expect(result.message).toContain("429");
  });

  it("maps a missing match to NOT_FOUND", async () => {
    fetchMock.mockResolvedValueOnce(
      jsonResponse({ error: "NOT_FOUND", message: "Cricket match not found: x", status: 404 }, 404)
    );

    const result = await fetchCricketMatch("x");

    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.code).toBe("NOT_FOUND");
    expect(result.status).toBe(404);
  });

  it("rejects malformed envelopes instead of treating arbitrary JSON as cricket data", async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse({ rows: [] }));

    const result = await fetchCricketLive(5);

    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.code).toBe("INVALID_RESPONSE");
  });

  it("returns a bounded network failure when fetch throws", async () => {
    fetchMock.mockRejectedValueOnce(new TypeError("fetch failed"));

    const result = await fetchCricketLive(5);

    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.code).toBe("NETWORK_ERROR");
    expect(result.status).toBe(0);
  });

  it("does not issue a request when the caller signal is already aborted", async () => {
    const controller = new AbortController();
    controller.abort();

    const result = await fetchCricketLive(5, controller.signal);

    expect(result.ok).toBe(false);
    if (result.ok) return;
    expect(result.code).toBe("ABORTED");
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("reuses a short-lived cache instead of issuing duplicate page-load requests", async () => {
    fetchMock.mockResolvedValue(jsonResponse(makeEnvelope([makeMatch()])));

    await fetchCricketLive(50);
    await fetchCricketLive(50);

    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("deduplicates concurrent identical requests", async () => {
    let resolveFetch: (value: Response) => void = () => {};
    fetchMock.mockImplementation(
      () => new Promise<Response>((resolve) => {
        resolveFetch = resolve;
      })
    );

    const first = fetchCricketSeries(10);
    const second = fetchCricketSeries(10);
    resolveFetch(jsonResponse(makeEnvelope([makeSeries()])));

    const [a, b] = await Promise.all([first, second]);
    expect(a.ok).toBe(true);
    expect(b.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("force bypasses the cache for an explicit user retry", async () => {
    fetchMock.mockImplementation(async () => jsonResponse(makeEnvelope([makeMatch()])));

    await fetchCricketLive(5);
    await fetchCricketLive(5, undefined, { force: true });

    expect(fetchMock).toHaveBeenCalledTimes(2);
  });
});

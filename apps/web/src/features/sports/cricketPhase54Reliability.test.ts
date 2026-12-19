import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { clearCricketApiCaches, fetchCricketMatchQuery } from "./cricketApi";
import { dedupeMatchesById } from "./cricketUtils";
import { isSseDataStale, SSE_MATERIAL_STALE_MS } from "./cricketSse";
import { makeEnvelope, makeMatch } from "./cricketTestData";

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

/**
 * Phase 5.4 reliability regression guards:
 *  - the backend is a single ranking + pagination authority (repeated params,
 *    not client-side fan-out/re-sort),
 *  - Results requests carry the full terminal-outcome set on every page,
 *  - SSE freshness is driven by material events, never heartbeats.
 */
describe("Cricket Phase 5.4 — reliability regression guards", () => {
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

  it("sends every terminal outcome as a repeated status param for Results pages", async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(makeEnvelope([makeMatch()])));

    await fetchCricketMatchQuery({
      status: ["COMPLETED", "ABANDONED", "CANCELLED", "NO_RESULT"],
      limit: 24,
      page: 3,
    });

    const url = String(fetchMock.mock.calls[0]![0]);
    expect(url).toBe(
      "/api/v1/cricket/matches?status=COMPLETED&status=ABANDONED&status=CANCELLED&status=NO_RESULT&limit=24&page=3"
    );
    // LIVE / SCHEDULED must never be part of the Results status set.
    expect(url).not.toContain("status=LIVE");
    expect(url).not.toContain("status=SCHEDULED");
  });

  it("sends a multi-format selection as repeated format params in one request", async () => {
    fetchMock.mockResolvedValueOnce(jsonResponse(makeEnvelope([makeMatch()])));

    await fetchCricketMatchQuery({
      status: "SCHEDULED",
      limit: 24,
      page: 0,
      format: ["T20", "T20I", "Domestic T20", "The Hundred", "T10"],
    });

    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(String(fetchMock.mock.calls[0]![0])).toBe(
      "/api/v1/cricket/matches?status=SCHEDULED&limit=24&page=0&format=T20&format=T20I&format=Domestic+T20&format=The+Hundred&format=T10"
    );
  });

  it("preserves backend row order when guarding against duplicate ids", () => {
    const first = { ...makeMatch(), id: "a" };
    const second = { ...makeMatch(), id: "b" };
    const duplicateOfFirst = { ...makeMatch(), id: "a" };

    const result = dedupeMatchesById([first, second, duplicateOfFirst]);

    expect(result.map((match) => match.id)).toEqual(["a", "b"]);
  });

  it("treats a heartbeat-only connected stream as stale (heartbeats are not fresh data)", () => {
    const now = Date.parse("2026-12-17T10:00:00Z");
    expect(isSseDataStale("connected", null, now)).toBe(true);
  });

  it("is fresh while material events keep arriving within the stale window", () => {
    const now = Date.parse("2026-12-17T10:00:00Z");
    const fresh = now - (SSE_MATERIAL_STALE_MS - 1_000);
    expect(isSseDataStale("connected", fresh, now)).toBe(false);

    const stale = now - (SSE_MATERIAL_STALE_MS + 1_000);
    expect(isSseDataStale("connected", stale, now)).toBe(true);
  });

  it("never reports stale when the socket is not connected", () => {
    const now = Date.parse("2026-12-17T10:00:00Z");
    for (const status of ["idle", "connecting", "reconnecting", "polling", "unavailable"] as const) {
      expect(isSseDataStale(status, null, now)).toBe(false);
    }
  });
});

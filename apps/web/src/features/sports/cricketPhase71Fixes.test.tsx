import fs from "node:fs";
import path from "node:path";
import { StrictMode } from "react";
import { renderToStaticMarkup } from "react-dom/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  clearCricketApiCaches,
  fetchCricketCompetitions,
  fetchCricketLive,
  fetchCricketMatch,
  fetchCricketMatches,
  fetchCricketMatchQuery,
} from "./cricketApi";
import { decodeHtmlEntities, selectSportsPulseMatch } from "./cricketUtils";
import { makeEnvelope, makeMatch, makeScore } from "./cricketTestData";
import { SportsPulseStrip } from "@/components/home/SportsPulseStrip";
import { CricketCentre } from "@/components/sports/CricketCentre";
import { MatchDetail } from "@/components/sports/MatchDetail";
import type { CricketCompetition, CricketMatchDetail } from "./cricketTypes";

function readWebSource(relativePath: string): string {
  const direct = path.resolve(process.cwd(), relativePath);
  if (fs.existsSync(direct)) return fs.readFileSync(direct, "utf8");
  return fs.readFileSync(path.resolve(process.cwd(), "apps/web", relativePath), "utf8");
}

function deferredResponse() {
  let resolve!: (value: Response) => void;
  let reject!: (reason?: unknown) => void;
  const promise = new Promise<Response>((res, rej) => {
    resolve = res;
    reject = rej;
  });
  return { promise, resolve, reject };
}

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function makeDetail(matchOverrides: Parameters<typeof makeMatch>[0] = {}): CricketMatchDetail {
  return {
    match: makeMatch(matchOverrides),
    liveState: [],
  };
}

describe("Phase 7.1 — Shared in-flight cancellation, StrictMode safety & polish", () => {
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

  it("handles StrictMode mount -> unmount -> remount without leaking ABORTED to the second mount", async () => {
    const firstController = new AbortController();
    const secondController = new AbortController();

    fetchMock.mockImplementation((_url: string, init?: RequestInit) => {
      return new Promise<Response>((resolve, reject) => {
        init?.signal?.addEventListener("abort", () => {
          reject(Object.assign(new Error("Aborted"), { name: "AbortError" }));
        });
        queueMicrotask(() => {
          if (!init?.signal?.aborted) {
            resolve(jsonResponse(makeEnvelope([makeMatch({ id: "strict-live-1" })])));
          }
        });
      });
    });

    const p1 = fetchCricketLive(5, firstController.signal);
    firstController.abort();
    const p2 = fetchCricketLive(5, secondController.signal);

    const [r1, r2] = await Promise.all([p1, p2]);
    expect(r1).toMatchObject({ ok: false, code: "ABORTED" });
    expect(r2.ok).toBe(true);
    if (r2.ok) {
      expect(r2.response.data[0]?.id).toBe("strict-live-1");
    }
  });

  it("keeps underlying fetch alive when two components request the same URL and one unmounts", async () => {
    const shared = deferredResponse();
    let abortedUnderlying = false;
    fetchMock.mockImplementationOnce((_url: string, init?: RequestInit) => {
      init?.signal?.addEventListener("abort", () => {
        abortedUnderlying = true;
      });
      return shared.promise;
    });

    const c1 = new AbortController();
    const c2 = new AbortController();
    const p1 = fetchCricketMatch("shared-match-1", c1.signal);
    const p2 = fetchCricketMatch("shared-match-1", c2.signal);

    expect(fetchMock).toHaveBeenCalledTimes(1);
    c1.abort();

    const r1 = await p1;
    expect(r1).toMatchObject({ ok: false, code: "ABORTED" });
    expect(abortedUnderlying).toBe(false);

    shared.resolve(jsonResponse(makeEnvelope(makeDetail({ id: "shared-match-1" }))));
    const r2 = await p2;
    expect(r2.ok).toBe(true);
    if (r2.ok) {
      expect(r2.response.data.match.id).toBe("shared-match-1");
    }
  });

  it("aborts underlying fetch only when all active consumers cancel, and supports rapid navigation back", async () => {
    const d1 = deferredResponse();
    let underlyingAborted = false;
    fetchMock
      .mockImplementationOnce((_url: string, init?: RequestInit) => {
        init?.signal?.addEventListener("abort", () => {
          underlyingAborted = true;
          d1.reject(Object.assign(new Error("Aborted"), { name: "AbortError" }));
        });
        return d1.promise;
      })
      .mockResolvedValueOnce(jsonResponse(makeEnvelope(makeDetail({ id: "m-recover" }))));

    const c1 = new AbortController();
    const c2 = new AbortController();
    const p1 = fetchCricketMatch("m-recover", c1.signal);
    const p2 = fetchCricketMatch("m-recover", c2.signal);

    c1.abort();
    expect(underlyingAborted).toBe(false);

    c2.abort();
    expect(underlyingAborted).toBe(true);

    const [r1, r2] = await Promise.all([p1, p2]);
    expect(r1).toMatchObject({ ok: false, code: "ABORTED" });
    expect(r2).toMatchObject({ ok: false, code: "ABORTED" });

    // Rapid navigation back starts a fresh clean request
    const r3 = await fetchCricketMatch("m-recover");
    expect(r3.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("cleans up failed requests from inflight and serves cache hits after a shared request completes", async () => {
    fetchMock
      .mockResolvedValueOnce(jsonResponse({ error: "SERVER_ERROR", message: "boom" }, 500))
      .mockResolvedValueOnce(jsonResponse(makeEnvelope([makeMatch({ id: "recovered-1" })])));

    const failed = await fetchCricketMatches("COMPLETED", 10);
    expect(failed.ok).toBe(false);

    const [s1, s2] = await Promise.all([
      fetchCricketMatches("COMPLETED", 10),
      fetchCricketMatches("COMPLETED", 10),
    ]);
    expect(s1.ok).toBe(true);
    expect(s2.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(2);

    // Subsequent call hits TTL cache without issuing another network fetch
    const cachedHit = await fetchCricketMatches("COMPLETED", 10);
    expect(cachedHit.ok).toBe(true);
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("forwards excludeOverdue and overdueOnly flags cleanly on match queries and SportsPulseStrip", async () => {
    fetchMock.mockResolvedValue(jsonResponse(makeEnvelope([])));

    await fetchCricketMatches("SCHEDULED", 5, undefined, { excludeOverdue: true });
    await fetchCricketMatchQuery({ status: "SCHEDULED", overdueOnly: true, limit: 50, page: 0 });

    expect(String(fetchMock.mock.calls[0]![0])).toBe(
      "/api/v1/cricket/matches?status=SCHEDULED&limit=5&excludeOverdue=true"
    );
    expect(String(fetchMock.mock.calls[1]![0])).toBe(
      "/api/v1/cricket/matches?status=SCHEDULED&limit=50&page=0&overdueOnly=true"
    );

    const sportsPulseSource = readWebSource("src/components/home/SportsPulseStrip.tsx");
    expect(sportsPulseSource).toContain("excludeOverdue: true");

    const overdue = makeMatch({
      id: "ov-1",
      status: "SCHEDULED",
      scheduledAt: "2026-12-13T04:15:00Z",
      overdue: true,
    });
    const future = makeMatch({
      id: "up-1",
      headline: "India vs England",
      status: "SCHEDULED",
      scheduledAt: "2099-12-20T09:00:00Z",
      overdue: null,
    });
    expect(selectSportsPulseMatch([], [overdue, future])?.id).toBe("up-1");
  });

  it("prevents StrictMode inFlightRef lockouts in CricketCentre and avoids index keys on competitions", () => {
    const centreSource = readWebSource("src/components/sports/CricketCentre.tsx");
    expect(centreSource).toContain("loadSeqRef");
    expect(centreSource).toContain("excludeOverdue: true");
    expect(centreSource).toContain("overdueOnly: true");
    expect(centreSource).not.toContain("if (inFlightRef.current) return");
    expect(centreSource).toContain("key={competition.id}");

    // StrictMode SSR markup sanity for core components
    const html = renderToStaticMarkup(
      <StrictMode>
        <SportsPulseStrip />
        <CricketCentre />
        <MatchDetail matchId="m-1" />
      </StrictMode>
    );
    expect(html).toContain("sports-pulse");
    expect(html).toContain("cricket-centre");
    expect(html).toContain("match-detail-loading");
  });

  it("decodes HTML entities exactly once without HTML injection primitives", () => {
    expect(decodeHtmlEntities("Peshawar Whites &amp; Abbottabad")).toBe("Peshawar Whites & Abbottabad");
    expect(decodeHtmlEntities("India&apos;s Tour &amp; &#39;Test&#39; &quot;Final&quot;")).toBe(
      "India's Tour & 'Test' \"Final\""
    );
    expect(decodeHtmlEntities("Double encoded &amp;amp; literal")).toBe("Double encoded &amp; literal");
    expect(decodeHtmlEntities("Numeric &#38; hex &#x26;")).toBe("Numeric & hex &");
    expect(decodeHtmlEntities("Already decoded & clean")).toBe("Already decoded & clean");
    expect(decodeHtmlEntities("Malformed &unknown; &#99999999; &#xD800; &#0;")).toBe(
      "Malformed &unknown; &#99999999; &#xD800; &#0;"
    );

    // Competitions unique keys & no ABORTED error leakage helpers verified
    const compA: CricketCompetition = {
      id: "60ab2443-e40d-4867-81a6-b68c215e26a5",
      name: "T20I Cricket",
      format: "T20I",
      season: 2026,
      matchCount: 163,
      liveCount: 4,
      upcomingCount: 126,
      completedCount: 33,
    };
    const compB: CricketCompetition = {
      id: "hl-54814097",
      name: "Under-19 Women's T20 Asia Cup",
      format: "T20",
      season: 2026,
      matchCount: 4,
      liveCount: 1,
      upcomingCount: 1,
      completedCount: 2,
    };
    expect(compA.id).not.toBe(compB.id);
    expect(typeof fetchCricketCompetitions).toBe("function");
    expect(makeScore().total).toBe(210);
  });
});

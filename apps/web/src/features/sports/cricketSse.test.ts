import { describe, expect, it } from "vitest";
import fs from "node:fs";
import path from "node:path";
import {
  applyCricketEvent,
  applyCricketEventToBuckets,
  buildCricketEventsUrl,
  createEventDeduplicator,
  eventMatchesStatus,
  MAX_SSE_FALLBACK_POLLS,
  MAX_SSE_RECONNECT_ATTEMPTS,
  nextReconnectDelay,
  parseConnectedEvent,
  parseCricketEventPayload,
  parseHeartbeatEvent,
  parseResyncEvent,
  SSE_MAX_SEEN_IDS,
  SSE_RECONNECT_MAX_MS,
  SSE_STABLE_CONNECTION_MS,
} from "./cricketSse";
import { makeEventPayload, makeMatch, makeScore } from "./cricketTestData";

describe("Cricket Centre Phase 5 — SSE parsing, dedupe and reconnect policy", () => {
  it("parses the backend connected event", () => {
    const parsed = parseConnectedEvent(
      JSON.stringify({
        status: "connected",
        clientId: "client-1",
        timestamp: "2026-12-14T10:00:00Z",
        heartbeatMs: 15000,
      })
    );

    expect(parsed).toEqual({
      status: "connected",
      clientId: "client-1",
      timestamp: "2026-12-14T10:00:00Z",
      heartbeatMs: 15000,
    });
    expect(parseHeartbeatEvent(JSON.stringify({ timestamp: "2026-12-14T10:00:15Z" }))).toBe(
      "2026-12-14T10:00:15Z"
    );
    expect(parseResyncEvent(JSON.stringify({ reason: "event buffer expired" }))).toBe(
      "event buffer expired"
    );
  });

  it("ignores malformed SSE payloads instead of fabricating a score update", () => {
    expect(parseCricketEventPayload("{not-json")).toBeNull();
    expect(parseCricketEventPayload(JSON.stringify({ headline: "No match id" }))).toBeNull();
    expect(
      parseCricketEventPayload(JSON.stringify({ matchId: "m1", status: "BOGUS_STATUS" }))
    ).toBeNull();
    expect(
      parseCricketEventPayload(JSON.stringify({ matchId: "m1", status: "CANCELLED" }))?.status
    ).toBe("CANCELLED");
  });

  it("parses a real compact event payload and preserves provider/Earthpulse timestamps", () => {
    const payload = makeEventPayload();

    const parsed = parseCricketEventPayload(JSON.stringify(payload));

    expect(parsed).not.toBeNull();
    expect(parsed?.matchId).toBe("match-1");
    expect(parsed?.status).toBe("LIVE");
    expect(parsed?.score?.total).toBe(210);
    expect(parsed?.providerRecordedAt).toBe("2026-12-14T09:59:30Z");
    expect(parsed?.fetchedAt).toBe("2026-12-14T10:00:00Z");
  });

  it("parses additive live-state match-centre fields without inventing missing values", () => {
    const parsed = parseCricketEventPayload(
      JSON.stringify({
        ...makeEventPayload({ matchId: "match-live-fields", status: "LIVE" }),
        liveState: {
          inningsId: "2",
          runs: 120,
          wickets: 4,
          overs: "15.2",
          runRate: "7.83",
          target: 181,
          requiredRunRate: "8.20",
          provider: "BIGBALLS",
          providerRecordedAt: "2026-12-18T10:00:00Z",
          fetchedAt: "2026-12-18T10:00:02Z",
          updatedAt: "2026-12-18T10:00:02Z",
          dataAvailability: "AVAILABLE",
          battingTeam: "Australia",
          dlsTarget: 190,
          resultMethod: "DLS",
          inningsNumber: 2,
          matchPhase: "LIVE",
          unexpected: "ignored",
        },
      })
    );

    expect(parsed?.liveState).toMatchObject({
      inningsId: "2",
      runs: 120,
      wickets: 4,
      overs: "15.2",
      target: 181,
      provider: "BIGBALLS",
      battingTeam: "Australia",
      dlsTarget: 190,
      resultMethod: "DLS",
      inningsNumber: 2,
      matchPhase: "LIVE",
    });
    expect(parsed?.liveState).not.toHaveProperty("unexpected");

    const minimal = parseCricketEventPayload(
      JSON.stringify({
        ...makeEventPayload({ matchId: "match-live-minimal", status: "LIVE" }),
        liveState: { inningsId: "1", runs: 10 },
      })
    );
    expect(minimal?.liveState?.battingTeam).toBeNull();
    expect(minimal?.liveState?.dlsTarget).toBeNull();
    expect(minimal?.liveState?.resultMethod).toBeNull();
    expect(minimal?.liveState?.inningsNumber).toBeNull();
  });

  it("suppresses duplicate event ids within a bounded window", () => {
    const dedupe = createEventDeduplicator(2);

    expect(dedupe.accept("event-1")).toBe(true);
    expect(dedupe.accept("event-1")).toBe(false);
    expect(dedupe.accept("event-2")).toBe(true);
    expect(dedupe.accept("event-3")).toBe(true);
    // event-1 was evicted from the bounded window.
    expect(dedupe.accept("event-1")).toBe(true);
    expect(dedupe.size()).toBeLessThanOrEqual(2);
    expect(SSE_MAX_SEEN_IDS).toBeGreaterThanOrEqual(64);
  });

  it("returns bounded exponential reconnect delays with jitter", () => {
    expect(nextReconnectDelay(0, () => 0)).toBeGreaterThanOrEqual(800);
    expect(nextReconnectDelay(10, () => 0)).toBeLessThanOrEqual(SSE_RECONNECT_MAX_MS);
    expect(nextReconnectDelay(10, () => 1)).toBeLessThanOrEqual(SSE_RECONNECT_MAX_MS);
    expect(nextReconnectDelay(2, () => 0.5)).toBeGreaterThan(nextReconnectDelay(1, () => 0.5));
    expect(MAX_SSE_RECONNECT_ATTEMPTS).toBeGreaterThan(0);
    expect(MAX_SSE_RECONNECT_ATTEMPTS).toBeLessThanOrEqual(10);
  });

  it("builds the same-origin events URL with a safe Last-Event-ID query fallback", () => {
    expect(buildCricketEventsUrl(null)).toBe("/api/v1/cricket/events");
    expect(buildCricketEventsUrl("42 1")).toBe("/api/v1/cricket/events?lastEventId=42%201");
  });

  it("updates only the affected match and keeps memoized records stable", () => {
    const first = makeMatch({ id: "match-1" });
    const second = makeMatch({ id: "match-2", headline: "England vs New Zealand" });
    const matches = [first, second];

    const updated = applyCricketEvent(
      matches,
      makeEventPayload({ matchId: "match-1", score: makeScore({ total: 220 }) })
    );

    expect(updated).not.toBe(matches);
    expect(updated[0]).not.toBe(first);
    expect(updated[0]?.score?.total).toBe(220);
    expect(updated[1]).toBe(second);
  });

  it("does not replace a last-known-good score with a null score event", () => {
    const match = makeMatch({ score: makeScore({ total: 210 }) });

    const updated = applyCricketEvent(
      [match],
      makeEventPayload({ matchId: "match-1", score: null, status: "SCHEDULED" })
    );

    expect(updated[0]?.score?.total).toBe(210);
    expect(updated[0]?.status).toBe("SCHEDULED");
  });

  it("ignores events for matches that are not in the current collection", () => {
    const matches = [makeMatch({ id: "match-1" })];
    const result = applyCricketEvent(
      matches,
      makeEventPayload({ matchId: "unknown-match" })
    );

    expect(result).toBe(matches);
  });

  it("matches events to the correct tab status", () => {
    expect(eventMatchesStatus(makeEventPayload({ status: "LIVE" }), "LIVE")).toBe(true);
    expect(eventMatchesStatus(makeEventPayload({ status: "LIVE" }), "COMPLETED")).toBe(false);
  });

  it("moves a match between status buckets on a transition without duplicating it", () => {
    const scheduled = makeMatch({ id: "match-1", status: "SCHEDULED" });
    const otherLive = makeMatch({ id: "match-2", status: "LIVE" });
    const buckets = { live: [otherLive], upcoming: [scheduled], results: [] };

    const liveBuckets = applyCricketEventToBuckets(
      buckets,
      makeEventPayload({ matchId: "match-1", status: "LIVE" })
    );

    expect(liveBuckets.live.map((m) => m.id).sort()).toEqual(["match-1", "match-2"]);
    expect(liveBuckets.upcoming).toEqual([]);
    expect(liveBuckets.results).toEqual([]);

    const completedBuckets = applyCricketEventToBuckets(
      liveBuckets,
      makeEventPayload({ matchId: "match-1", status: "COMPLETED" })
    );

    expect(completedBuckets.live.map((m) => m.id)).toEqual(["match-2"]);
    expect(completedBuckets.results.map((m) => m.id)).toEqual(["match-1"]);
    expect(completedBuckets.upcoming).toEqual([]);

    const noResultBuckets = applyCricketEventToBuckets(
      completedBuckets,
      makeEventPayload({ matchId: "match-2", status: "NO_RESULT" })
    );
    expect(noResultBuckets.live).toEqual([]);
    expect(noResultBuckets.results.map((m) => m.id).sort()).toEqual(["match-1", "match-2"]);
  });

  it("leaves buckets untouched for an unknown match that needs a list re-sync", () => {
    const buckets = { live: [], upcoming: [makeMatch()], results: [] };
    const next = applyCricketEventToBuckets(
      buckets,
      makeEventPayload({ matchId: "unknown", status: "LIVE" })
    );

    expect(next).toBe(buckets);
  });

  it("keeps reconnect, stable-connection and fallback polling budgets bounded", () => {
    expect(MAX_SSE_RECONNECT_ATTEMPTS).toBeLessThanOrEqual(10);
    expect(MAX_SSE_FALLBACK_POLLS).toBeGreaterThan(0);
    expect(MAX_SSE_FALLBACK_POLLS).toBeLessThanOrEqual(10);
    expect(SSE_STABLE_CONNECTION_MS).toBeGreaterThanOrEqual(10_000);
  });

  it("wires one browser EventSource with Last-Event-ID, cleanup and no native infinite retry", () => {
    const hookSource = fs.readFileSync(
      path.resolve(process.cwd(), "src/features/sports/useCricketEvents.ts"),
      "utf8"
    );

    expect(hookSource).toContain("new EventSource(buildCricketEventsUrl(lastIdRef.current))");
    expect(hookSource).toContain('addEventListener("connected"');
    expect(hookSource).toContain('addEventListener("error"');
    expect(hookSource).toContain("source.close()");
    expect(hookSource).toContain("clearRetryTimer()");
    expect(hookSource).toContain("visibilitychange");
    expect(hookSource).toContain("MAX_SSE_RECONNECT_ATTEMPTS");
    expect(hookSource).toContain("lastIdRef.current = null");
    expect(hookSource).not.toContain("setInterval");
    expect(hookSource).not.toContain("fetch(");
  });
});

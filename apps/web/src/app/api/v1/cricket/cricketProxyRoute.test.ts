import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { NextRequest } from "next/server";
import { GET } from "./[...path]/route";

function makeRequest(path: string, headers?: Record<string, string>) {
  return new NextRequest(`https://earthpulse.test${path}`, { method: "GET", headers });
}

describe("Cricket Centre Phase 6 — same-origin cricket proxy", () => {
  beforeEach(() => {
    vi.stubEnv("BACKEND_API_URL", "https://api.earthpulse.test/api/v1");
  });

  afterEach(() => {
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  it("streams an allowed cricket endpoint with no browser credentials", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response(JSON.stringify({ data: [], dataStatus: {} }), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      })
    );

    const res = await GET(makeRequest("/api/v1/cricket/matches?status=LIVE&limit=10"), {
      params: { path: ["matches"] },
    });

    expect(res.status).toBe(200);
    expect(fetchSpy).toHaveBeenCalledTimes(1);
    expect(String(fetchSpy.mock.calls[0]![0])).toBe(
      "https://api.earthpulse.test/api/v1/cricket/matches?status=LIVE&limit=10"
    );
    const init = fetchSpy.mock.calls[0]![1] as RequestInit;
    expect(init.headers).toEqual({ Accept: "application/json" });
    expect(JSON.stringify(init)).not.toMatch(/apiKey|Authorization|providerKey/i);
  });

  it("supports competition discovery through the same allow-list", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response(JSON.stringify({ data: [], dataStatus: {} }), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      })
    );

    const res = await GET(makeRequest("/api/v1/cricket/competitions?limit=50"), {
      params: { path: ["competitions"] },
    });

    expect(res.status).toBe(200);
    expect(String(fetchSpy.mock.calls[0]![0])).toBe(
      "https://api.earthpulse.test/api/v1/cricket/competitions?limit=50"
    );
  });

  it("forwards the standard Last-Event-ID header to the SSE upstream", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response("connected", {
        status: 200,
        headers: { "Content-Type": "text/event-stream" },
      })
    );

    const res = await GET(makeRequest("/api/v1/cricket/events", { "Last-Event-ID": "evt-42" }), {
      params: { path: ["events"] },
    });

    const init = fetchSpy.mock.calls[0]![1] as RequestInit;
    expect(init.headers).toMatchObject({ "Last-Event-ID": "evt-42" });
    expect(res.headers.get("Content-Type")).toBe("text/event-stream");
    expect(res.headers.get("Cache-Control")).toBe("no-cache, no-transform");
    expect(res.headers.get("X-Accel-Buffering")).toBe("no");
    expect(res.headers.get("Connection")).toBe("keep-alive");
  });

  it("supports the query-param Last-Event-ID fallback used by browser EventSource", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response("connected", {
        status: 200,
        headers: { "Content-Type": "text/event-stream" },
      })
    );

    await GET(makeRequest("/api/v1/cricket/events?lastEventId=evt-9"), {
      params: { path: ["events"] },
    });

    const init = fetchSpy.mock.calls[0]![1] as RequestInit;
    expect(init.headers).toMatchObject({ "Last-Event-ID": "evt-9" });
  });

  it("rejects unknown cricket paths before contacting the backend", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch");

    const res = await GET(makeRequest("/api/v1/cricket/admin/secret"), {
      params: { path: ["admin", "secret"] },
    });

    expect(res.status).toBe(404);
    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it("rejects traversal segments instead of letting them escape the cricket prefix", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch");

    for (const path of [
      ["matches", "..", "..", "admin"],
      ["matches", ".."],
      ["matches", "", "scorecard"],
      ["matches", "a/b", "scorecard"],
    ]) {
      const res = await GET(makeRequest("/api/v1/cricket/matches"), { params: { path } });
      expect(res.status).toBe(404);
    }
    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it("returns a sanitized 502 when the backend is unreachable", async () => {
    vi.spyOn(globalThis, "fetch").mockRejectedValue(new TypeError("fetch failed"));

    const res = await GET(makeRequest("/api/v1/cricket/live"), {
      params: { path: ["live"] },
    });

    expect(res.status).toBe(502);
    const body = (await res.json()) as { status: string; message: string };
    expect(body.status).toBe("BACKEND_UNAVAILABLE");
    expect(body.message).not.toContain("fetch failed");
  });
});

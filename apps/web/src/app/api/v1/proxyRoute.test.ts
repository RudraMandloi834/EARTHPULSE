import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { NextRequest } from "next/server";
import { GET } from "./[...path]/route";
import { GET as backendFallbackGET } from "./backend/[...path]/route";

function makeRequest(path: string, init?: { method?: string; headers?: Record<string, string>; body?: string }) {
  return new NextRequest(`https://earthpulse.test${path}`, {
    method: init?.method ?? "GET",
    headers: init?.headers,
    body: init?.body,
  });
}

describe("backend proxy /api/v1/[...path]", () => {
  beforeEach(() => {
    vi.stubEnv("BACKEND_API_URL", "https://api.earthpulse.test/api/v1");
  });

  afterEach(() => {
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  it("proxies an allowed backend path server-side and preserves query parameters", async () => {
    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(new Response(JSON.stringify({ content: [] }), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }));

    const res = await GET(makeRequest("/api/v1/events?size=100"), {
      params: { path: ["events"] },
    });

    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ content: [] });
    expect(fetchSpy).toHaveBeenCalledTimes(1);
    expect(String(fetchSpy.mock.calls[0]![0])).toBe(
      "https://api.earthpulse.test/api/v1/events?size=100"
    );
    expect(res.headers.get("x-earthpulse-proxy")).toBe("render");
  });

  it("forwards the caller Authorization header to admin-protected mutations", async () => {
    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(new Response("{}", { status: 202 }));

    const res = await GET(makeRequest("/api/v1/collection/run", {
      method: "POST",
      headers: { Authorization: "Bearer test-admin-key", "Content-Type": "application/json" },
      body: JSON.stringify({ batchSize: 5 }),
    }), { params: { path: ["collection", "run"] } });

    expect(res.status).toBe(202);
    const init = fetchSpy.mock.calls[0]![1] as RequestInit;
    expect((init.headers as Record<string, string>).Authorization).toBe("Bearer test-admin-key");
    expect(init.body).toBe(JSON.stringify({ batchSize: 5 }));
  });

  it("rejects non-allow-listed paths without contacting the backend", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch");
    const res = await GET(makeRequest("/api/v1/internal/secrets"), {
      params: { path: ["internal", "secrets"] },
    });

    expect(res.status).toBe(404);
    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it("returns a safe 502 when the backend is unreachable", async () => {
    vi.spyOn(globalThis, "fetch").mockRejectedValue(new TypeError("fetch failed"));
    const res = await GET(makeRequest("/api/v1/events"), { params: { path: ["events"] } });

    expect(res.status).toBe(502);
    const body = await res.json();
    expect(body.status).toBe("BACKEND_UNAVAILABLE");
    expect(JSON.stringify(body)).not.toContain("fetch failed");
  });

  it("forwards the explicit database-fallback path even when it overlaps a Next.js data route", async () => {
    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(new Response(JSON.stringify({ status: "OK" }), { status: 200 }));

    const res = await backendFallbackGET(
      makeRequest("/api/v1/backend/news/feed/location?city=Bengaluru"),
      { params: { path: ["news", "feed", "location"] } }
    );

    expect(res.status).toBe(200);
    expect(String(fetchSpy.mock.calls[0]![0])).toBe(
      "https://api.earthpulse.test/api/v1/news/feed/location?city=Bengaluru"
    );
  });
});

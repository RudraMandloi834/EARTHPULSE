import { afterEach, describe, expect, it, vi } from "vitest";
import { NextRequest } from "next/server";
import { GET } from "./route";

function request(path = "spotlight?limit=12"): NextRequest {
  return new NextRequest(`http://localhost:3000/api/v1/sports/${path}`);
}

const context = { params: { path: ["spotlight"] } };

afterEach(() => {
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

describe("sports proxy route resilience", () => {
  it("rejects unknown sports paths without touching the upstream", async () => {
    const fetchMock = vi.fn();
    vi.stubGlobal("fetch", fetchMock);
    const response = await GET(request("admin"), { params: { path: ["admin"] } });
    expect(response.status).toBe(404);
    expect(fetchMock).not.toHaveBeenCalled();
  });

  it("returns 504 BACKEND_TIMEOUT when the upstream stalls", async () => {
    vi.useFakeTimers();
    let aborted = false;
    vi.stubGlobal(
      "fetch",
      vi.fn((_url: RequestInfo | URL, init?: RequestInit) => {
        return new Promise((_resolve, reject) => {
          init?.signal?.addEventListener("abort", () => {
            aborted = true;
            reject(Object.assign(new Error("aborted"), { name: "AbortError" }));
          });
        });
      })
    );

    const pending = GET(request(), context);
    await vi.advanceTimersByTimeAsync(5_100);
    const response = await pending;

    expect(aborted).toBe(true);
    expect(response.status).toBe(504);
    expect(response.headers.get("cache-control")).toBe("no-store");
    expect((await response.json()).status).toBe("BACKEND_TIMEOUT");
  });

  it("returns 502 BACKEND_UNAVAILABLE when the upstream network fails", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => {
        throw new Error("connection refused");
      })
    );
    const response = await GET(request(), context);
    expect(response.status).toBe(502);
    expect((await response.json()).status).toBe("BACKEND_UNAVAILABLE");
  });

  it("proxies a valid upstream response with the sports proxy headers", async () => {
    const upstreamBody = JSON.stringify({ status: "OK", items: [] });
    vi.stubGlobal(
      "fetch",
      vi.fn(async () =>
        new Response(upstreamBody, {
          status: 200,
          headers: { "Content-Type": "application/json" },
        })
      )
    );
    const response = await GET(request(), context);
    expect(response.status).toBe(200);
    expect(response.headers.get("x-earthpulse-proxy")).toBe("sports");
    expect(response.headers.get("cache-control")).toContain("stale-while-revalidate");
    expect(await response.text()).toBe(upstreamBody);
  });
});

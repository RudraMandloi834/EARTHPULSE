import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { NextRequest } from "next/server";
import { GET, POST } from "./route";

const URL = "https://earthpulse.test/api/v1/ops/collector/trigger";

function makeRequest(secret?: string): NextRequest {
  return new NextRequest(URL, {
    method: "POST",
    headers: secret ? { authorization: `Bearer ${secret}` } : {},
  });
}

describe("POST /api/v1/ops/collector/trigger", () => {
  beforeEach(() => {
    vi.stubEnv("COLLECTOR_TRIGGER_SECRET", "trigger-secret");
    vi.stubEnv("GITHUB_DISPATCH_TOKEN", "ghp_test_token");
    vi.stubEnv("GITHUB_REPOSITORY", "RudraMandloi834/EARTHPULSE");
    vi.stubEnv("GITHUB_DISPATCH_REF", "main");
  });

  afterEach(() => {
    vi.unstubAllEnvs();
    vi.restoreAllMocks();
  });

  it("returns 503 when the trigger secret is not configured", async () => {
    vi.stubEnv("COLLECTOR_TRIGGER_SECRET", "");
    const res = await POST(makeRequest("anything"));
    expect(res.status).toBe(503);
    const body = await res.json();
    expect(body.status).toBe("TRIGGER_NOT_CONFIGURED");
  });

  it("returns 503 when the GitHub dispatch token is not configured", async () => {
    vi.stubEnv("GITHUB_DISPATCH_TOKEN", "");
    const res = await POST(makeRequest("trigger-secret"));
    expect(res.status).toBe(503);
    const body = await res.json();
    expect(body.status).toBe("DISPATCH_NOT_CONFIGURED");
  });

  it("rejects a missing or incorrect secret without calling GitHub", async () => {
    const fetchSpy = vi.spyOn(globalThis, "fetch");
    const res = await POST(makeRequest("wrong-secret"));
    expect(res.status).toBe(401);
    const body = await res.json();
    expect(body.status).toBe("UNAUTHORIZED");
    expect(fetchSpy).not.toHaveBeenCalled();
  });

  it("dispatches the existing news collector workflow with a valid secret", async () => {
    const fetchSpy = vi
      .spyOn(globalThis, "fetch")
      .mockResolvedValue(new Response(null, { status: 204 }));

    const res = await POST(makeRequest("trigger-secret"));
    expect(res.status).toBe(202);
    const body = await res.json();
    expect(body.status).toBe("DISPATCHED");
    expect(body.workflow).toBe("news-collector.yml");
    expect(body.ref).toBe("main");

    expect(fetchSpy).toHaveBeenCalledTimes(1);
    const [calledUrl, init] = fetchSpy.mock.calls[0]!;
    expect(calledUrl).toBe(
      "https://api.github.com/repos/RudraMandloi834/EARTHPULSE/actions/workflows/news-collector.yml/dispatches"
    );
    expect(init?.method).toBe("POST");
    expect(JSON.parse(String(init?.body))).toEqual({ ref: "main" });
    const headers = init?.headers as Record<string, string>;
    expect(headers.Authorization).toBe("Bearer ghp_test_token");
  });

  it("surfaces a GitHub dispatch failure without leaking the token", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(
      new Response("bad credentials", { status: 401 })
    );

    const res = await POST(makeRequest("trigger-secret"));
    expect(res.status).toBe(502);
    const body = await res.json();
    expect(body.status).toBe("DISPATCH_FAILED");
    expect(JSON.stringify(body)).not.toContain("ghp_test_token");
  });

  it("accepts GET for schedulers that only support GET requests", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(null, { status: 204 }));
    const res = await GET(makeRequest("trigger-secret"));
    expect(res.status).toBe(202);
  });
});

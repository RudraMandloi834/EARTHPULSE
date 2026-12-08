import { NextRequest, NextResponse } from "next/server";
import { timingSafeEqual } from "crypto";

/**
 * Server-only trigger for the GitHub Actions news collector.
 *
 * GitHub's own `schedule` cron is best-effort and can be delayed for long
 * periods on free/public repositories. An external scheduler (for example
 * cron-job.org) can POST here on a fixed cadence; this route validates a
 * shared secret and dispatches the existing `news-collector.yml` workflow
 * via the GitHub REST API.
 *
 * Required server-side environment variables (never NEXT_PUBLIC_*):
 *   COLLECTOR_TRIGGER_SECRET  shared secret expected from the scheduler
 *   GITHUB_DISPATCH_TOKEN     fine-grained PAT with Actions: write on this repo
 *   GITHUB_REPOSITORY         optional, defaults to RudraMandloi834/EARTHPULSE
 *   GITHUB_DISPATCH_REF       optional, defaults to main
 */

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

const GITHUB_API = "https://api.github.com";
const WORKFLOW_FILE = "news-collector.yml";
const DEFAULT_REPOSITORY = "RudraMandloi834/EARTHPULSE";

function safeEqual(provided: string, expected: string): boolean {
  const providedBuf = Buffer.from(provided, "utf8");
  const expectedBuf = Buffer.from(expected, "utf8");
  if (providedBuf.length !== expectedBuf.length) {
    return false;
  }
  return timingSafeEqual(providedBuf, expectedBuf);
}

function readProvidedSecret(request: NextRequest): string | null {
  const auth = request.headers.get("authorization");
  if (auth && /^Bearer\s+/i.test(auth)) {
    return auth.replace(/^Bearer\s+/i, "").trim();
  }
  const headerSecret = request.headers.get("x-collector-secret");
  return headerSecret ? headerSecret.trim() : null;
}

function jsonError(status: number, code: string, message: string): NextResponse {
  return NextResponse.json(
    { status: code, message },
    { status, headers: { "Cache-Control": "no-store" } }
  );
}

async function handle(request: NextRequest): Promise<NextResponse> {
  const expectedSecret = process.env.COLLECTOR_TRIGGER_SECRET?.trim();
  const token = process.env.GITHUB_DISPATCH_TOKEN?.trim();
  const repository = process.env.GITHUB_REPOSITORY?.trim() || DEFAULT_REPOSITORY;
  const ref = process.env.GITHUB_DISPATCH_REF?.trim() || "main";

  // Configuration errors are reported without ever echoing secret values.
  if (!expectedSecret) {
    return jsonError(
      503,
      "TRIGGER_NOT_CONFIGURED",
      "COLLECTOR_TRIGGER_SECRET is not configured on the server."
    );
  }
  if (!token) {
    return jsonError(
      503,
      "DISPATCH_NOT_CONFIGURED",
      "GITHUB_DISPATCH_TOKEN is not configured on the server."
    );
  }

  const providedSecret = readProvidedSecret(request);
  if (!providedSecret || !safeEqual(providedSecret, expectedSecret)) {
    return jsonError(401, "UNAUTHORIZED", "Missing or invalid collector trigger secret.");
  }

  const response = await fetch(
    `${GITHUB_API}/repos/${repository}/actions/workflows/${WORKFLOW_FILE}/dispatches`,
    {
      method: "POST",
      headers: {
        Accept: "application/vnd.github+json",
        Authorization: `Bearer ${token}`,
        "X-GitHub-Api-Version": "2022-11-28",
        "Content-Type": "application/json",
        "User-Agent": "EARTHPULSE-collector-trigger",
      },
      body: JSON.stringify({ ref }),
      cache: "no-store",
    }
  );

  if (response.status === 204) {
    return NextResponse.json(
      {
        status: "DISPATCHED",
        workflow: WORKFLOW_FILE,
        ref,
        dispatchedAt: new Date().toISOString(),
      },
      { status: 202, headers: { "Cache-Control": "no-store" } }
    );
  }

  return jsonError(
    502,
    "DISPATCH_FAILED",
    `GitHub workflow dispatch failed with HTTP ${response.status}.`
  );
}

export async function POST(request: NextRequest): Promise<NextResponse> {
  try {
    return await handle(request);
  } catch {
    return jsonError(500, "INTERNAL_ERROR", "Unexpected error dispatching collector workflow.");
  }
}

export async function GET(request: NextRequest): Promise<NextResponse> {
  return POST(request);
}

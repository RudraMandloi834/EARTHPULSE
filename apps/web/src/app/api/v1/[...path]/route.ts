import { NextRequest, NextResponse } from "next/server";
import { proxyBackendRequest } from "@/lib/server/backendProxy";

/**
 * Same-origin server-side proxy for backend-owned REST paths.
 *
 * The Vercel deployment may not have NEXT_PUBLIC_API_BASE_URL configured, and the
 * Render backend's CORS allow-list may not include every preview/production origin.
 * Calling Render directly from the browser therefore fails (localhost fallback or
 * CORS 403). This route forwards only an explicit allow-list of read/mutation
 * prefixes to the backend, server-to-server, preserving the caller's Authorization
 * header for admin-protected endpoints.
 *
 * Existing explicit Next.js route handlers (news, weather, market, locations)
 * remain higher-priority and are never proxied.
 */
export const runtime = "nodejs";
export const dynamic = "force-dynamic";

const ALLOWED_PREFIXES = new Set([
  "events",
  "categories",
  "news",
  "intelligence",
  "publishers",
  "archive",
  "geographic-intelligence",
  "ingestion",
  "processing",
  "collection",
  "locations",
  "health",
]);

type RouteContext = { params: { path: string[] } };

async function handle(request: NextRequest, context: RouteContext): Promise<NextResponse> {
  const segments = context.params.path ?? [];
  if (segments.length === 0 || !ALLOWED_PREFIXES.has(segments[0]!)) {
    return NextResponse.json(
      { status: "NOT_FOUND", message: "Unknown backend proxy path." },
      { status: 404, headers: { "Cache-Control": "no-store" } }
    );
  }
  return proxyBackendRequest(request, segments);
}

export async function GET(request: NextRequest, context: RouteContext): Promise<NextResponse> {
  return handle(request, context);
}

export async function POST(request: NextRequest, context: RouteContext): Promise<NextResponse> {
  return handle(request, context);
}

export async function PUT(request: NextRequest, context: RouteContext): Promise<NextResponse> {
  return handle(request, context);
}

export async function PATCH(request: NextRequest, context: RouteContext): Promise<NextResponse> {
  return handle(request, context);
}

export async function DELETE(request: NextRequest, context: RouteContext): Promise<NextResponse> {
  return handle(request, context);
}

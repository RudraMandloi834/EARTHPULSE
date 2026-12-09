import { NextRequest, NextResponse } from "next/server";
import { proxyBackendRequest } from "@/lib/server/backendProxy";

/**
 * Explicit fallback proxy used only when a same-origin Next.js data route reports
 * DATABASE_NOT_CONFIGURED (for example a Vercel deployment without NEON_DATABASE_URL).
 *
 * It is intentionally separate from `/api/v1/[...path]` because explicit Next.js
 * routes such as `/api/v1/news/feed/location` take priority over catch-all routes.
 * Routing the fallback through the server keeps Render's origin server-only and
 * avoids browser CORS failures.
 */
export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type RouteContext = { params: { path: string[] } };

async function handle(request: NextRequest, context: RouteContext): Promise<NextResponse> {
  return proxyBackendRequest(request, context.params.path ?? []);
}

export async function GET(request: NextRequest, context: RouteContext): Promise<NextResponse> {
  return handle(request, context);
}

export async function POST(request: NextRequest, context: RouteContext): Promise<NextResponse> {
  return handle(request, context);
}

import { NextRequest, NextResponse } from "next/server";
import { resolveBackendBase } from "@/lib/server/backendProxy";
import { buildSportsBackendUrl, isAllowedSportsPath } from "@/lib/server/sportsProxy";
import {
  acceptsGzip,
  gzipBody,
  JSON_COMPRESSION_THRESHOLD_BYTES,
} from "@/lib/server/httpCompression";

/**
 * Same-origin proxy for the unified Sports Spotlight API.
 *
 * This is intentionally separate from `/api/v1/[...path]` so the news/ingestion
 * allow-list is not touched. Only the read-only spotlight endpoint is exposed,
 * and the backend origin (plus any provider credentials) stays server-side.
 */
export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type RouteContext = { params: { path: string[] } };

export async function GET(request: NextRequest, context: RouteContext): Promise<Response> {
  const segments = context.params.path ?? [];
  if (!isAllowedSportsPath(segments)) {
    return NextResponse.json(
      { status: "NOT_FOUND", message: "Unknown sports API path." },
      { status: 404, headers: { "Cache-Control": "no-store" } }
    );
  }

  try {
    const upstream = await fetch(
      buildSportsBackendUrl(resolveBackendBase(), segments, request.nextUrl.search),
      {
        method: "GET",
        headers: { Accept: request.headers.get("accept") ?? "application/json" },
        cache: "no-store",
        signal: request.signal,
      }
    );

    const responseHeaders = new Headers();
    responseHeaders.set(
      "Content-Type",
      upstream.headers.get("content-type") ?? "application/json"
    );
    // The backend already caches the assembled feed; the browser may reuse it
    // for a short window instead of rebuilding on every mount.
    responseHeaders.set("Cache-Control", "public, max-age=15, stale-while-revalidate=30");
    responseHeaders.set("X-EarthPulse-Proxy", "sports");
    responseHeaders.set("Vary", "Accept-Encoding");

    if (acceptsGzip(request.headers.get("accept-encoding"))) {
      const raw = await upstream.text();
      if (Buffer.byteLength(raw, "utf8") >= JSON_COMPRESSION_THRESHOLD_BYTES) {
        const compressed = gzipBody(raw);
        responseHeaders.set("Content-Encoding", "gzip");
        responseHeaders.set("Content-Length", String(compressed.byteLength));
        return new Response(compressed, {
          status: upstream.status,
          headers: responseHeaders,
        });
      }
      return new Response(raw, {
        status: upstream.status,
        headers: responseHeaders,
      });
    }

    return new Response(upstream.body, {
      status: upstream.status,
      headers: responseHeaders,
    });
  } catch {
    return NextResponse.json(
      {
        status: "BACKEND_UNAVAILABLE",
        message: "The sports intelligence API is temporarily unreachable.",
      },
      { status: 502, headers: { "Cache-Control": "no-store" } }
    );
  }
}

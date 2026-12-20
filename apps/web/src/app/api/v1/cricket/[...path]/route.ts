import { NextRequest, NextResponse } from "next/server";
import { resolveBackendBase } from "@/lib/server/backendProxy";
import { buildCricketBackendUrl, isAllowedCricketPath } from "@/lib/server/cricketProxy";
import {
  acceptsGzip,
  gzipBody,
  JSON_COMPRESSION_THRESHOLD_BYTES,
} from "@/lib/server/httpCompression";

/**
 * Same-origin proxy for the normalized cricket API.
 *
 * This is intentionally separate from `/api/v1/[...path]` so the news/ingestion
 * allow-list is not touched. The response body is streamed (not buffered) so
 * `GET /api/v1/cricket/events` remains a live SSE stream through Vercel/Next.js.
 * Provider credentials stay server-side in the Spring Boot backend.
 */
export const runtime = "nodejs";
export const dynamic = "force-dynamic";

type RouteContext = { params: { path: string[] } };

export async function GET(request: NextRequest, context: RouteContext): Promise<Response> {
  const segments = context.params.path ?? [];
  if (!isAllowedCricketPath(segments)) {
    return NextResponse.json(
      { status: "NOT_FOUND", message: "Unknown cricket API path." },
      { status: 404, headers: { "Cache-Control": "no-store" } }
    );
  }

  const isEvents = segments[0] === "events";
  const headers: Record<string, string> = {
    Accept: request.headers.get("accept") ?? (isEvents ? "text/event-stream" : "application/json"),
  };

  // EventSource cannot set custom headers, so the client may pass the replay id
  // as a query parameter through this proxy; native reconnects still send the
  // standard header, which is forwarded unchanged.
  const lastEventId =
    request.headers.get("last-event-id") ?? request.nextUrl.searchParams.get("lastEventId");
  if (lastEventId) headers["Last-Event-ID"] = lastEventId;

  try {
    const upstream = await fetch(
      buildCricketBackendUrl(resolveBackendBase(), segments, request.nextUrl.search),
      {
        method: "GET",
        headers,
        cache: "no-store",
        signal: request.signal,
      }
    );

    const responseHeaders = new Headers();
    responseHeaders.set(
      "Content-Type",
      upstream.headers.get("content-type") ?? (isEvents ? "text/event-stream" : "application/json")
    );
    responseHeaders.set("Cache-Control", isEvents ? "no-cache, no-transform" : "no-store");
    responseHeaders.set("X-EarthPulse-Proxy", "cricket");
    if (isEvents) {
      responseHeaders.set("X-Accel-Buffering", "no");
      responseHeaders.set("Connection", "keep-alive");
      return new Response(upstream.body, {
        status: upstream.status,
        headers: responseHeaders,
      });
    }

    // JSON responses (matches, live, featured, standings) are buffered so they
    // can be gzip-compressed for mobile clients. SSE keeps streaming above.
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
        message: "The cricket backend API is temporarily unreachable.",
      },
      { status: 502, headers: { "Cache-Control": "no-store" } }
    );
  }
}

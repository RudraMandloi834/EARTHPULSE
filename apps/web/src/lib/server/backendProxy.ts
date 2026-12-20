import { NextRequest, NextResponse } from "next/server";
import {
  acceptsGzip,
  appendVary,
  gzipBody,
  JSON_COMPRESSION_THRESHOLD_BYTES,
} from "./httpCompression";

/**
 * Shared server-side proxy to the Spring Boot backend (Render).
 *
 * Browser traffic stays same-origin, so Vercel deployments never depend on a
 * public build-time API URL and never hit browser CORS restrictions. The
 * backend origin stays server-only.
 */

export const DEFAULT_PROD_BACKEND = "https://earthpulse-a46u.onrender.com/api/v1";
export const DEFAULT_DEV_BACKEND = "http://127.0.0.1:8080/api/v1";

export function resolveBackendBase(): string {
  const configured = process.env.BACKEND_API_URL?.trim();
  const fallback =
    process.env.NODE_ENV === "production" ? DEFAULT_PROD_BACKEND : DEFAULT_DEV_BACKEND;
  return (configured || fallback).replace(/\/+$/, "");
}

function buildTargetUrl(segments: string[], search: string): string {
  const safePath = segments.map((segment) => encodeURIComponent(segment)).join("/");
  return `${resolveBackendBase()}/${safePath}${search}`;
}

export async function proxyBackendRequest(
  request: NextRequest,
  segments: string[]
): Promise<NextResponse> {
  if (segments.length === 0) {
    return NextResponse.json(
      { status: "NOT_FOUND", message: "Unknown backend proxy path." },
      { status: 404, headers: { "Cache-Control": "no-store" } }
    );
  }

  const targetUrl = buildTargetUrl(segments, request.nextUrl.search);
  const method = request.method.toUpperCase();
  const headers: Record<string, string> = {
    Accept: request.headers.get("accept") ?? "application/json",
    "User-Agent": "EARTHPULSE-web-proxy",
  };
  const contentType = request.headers.get("content-type");
  if (contentType) headers["Content-Type"] = contentType;
  const authorization = request.headers.get("authorization");
  if (authorization) headers.Authorization = authorization;

  const body = method === "GET" || method === "HEAD" ? undefined : await request.text();

  try {
    const upstream = await fetch(targetUrl, {
      method,
      headers,
      body: body && body.length > 0 ? body : undefined,
      cache: "no-store",
      signal: AbortSignal.timeout(25_000),
    });

    const responseHeaders = new Headers();
    const upstreamContentType = upstream.headers.get("content-type");
    if (upstreamContentType) responseHeaders.set("Content-Type", upstreamContentType);
    responseHeaders.set("Cache-Control", "no-store");
    responseHeaders.set("X-EarthPulse-Proxy", "render");

    const payload = await upstream.text();
    const contentType = upstreamContentType ?? "";
    const isCompressibleBody =
      (contentType.includes("application/json") || contentType.startsWith("text/")) &&
      !contentType.includes("text/event-stream");
    const isLargeCompressibleBody =
      isCompressibleBody &&
      Buffer.byteLength(payload, "utf8") >= JSON_COMPRESSION_THRESHOLD_BYTES;
    if (isLargeCompressibleBody) {
      appendVary(responseHeaders, "Accept-Encoding");
    }
    if (
      isLargeCompressibleBody &&
      acceptsGzip(request.headers.get("accept-encoding"))
    ) {
      const compressed = gzipBody(payload);
      responseHeaders.set("Content-Encoding", "gzip");
      responseHeaders.set("Content-Length", String(compressed.byteLength));
      return new NextResponse(compressed, {
        status: upstream.status,
        headers: responseHeaders,
      });
    }
    return new NextResponse(payload, {
      status: upstream.status,
      headers: responseHeaders,
    });
  } catch {
    return NextResponse.json(
      { status: "BACKEND_UNAVAILABLE", message: "The backend API is temporarily unreachable." },
      { status: 502, headers: { "Cache-Control": "no-store" } }
    );
  }
}

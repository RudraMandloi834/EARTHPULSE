import { NextResponse } from "next/server";
import { gzipSync } from "node:zlib";

/** Compress JSON payloads only when they are large enough to benefit. */
export const JSON_COMPRESSION_THRESHOLD_BYTES = 1024;

/**
 * Parses `Accept-Encoding` conservatively: gzip (or wildcard) with a non-zero
 * quality value. Identity is always an acceptable fallback in HTTP, so a
 * missing/unrecognized header simply returns uncompressed JSON.
 */
export function acceptsGzip(acceptEncoding: string | null | undefined): boolean {
  if (!acceptEncoding) return false;
  for (const part of acceptEncoding.split(",")) {
    const [rawCoding, ...rawParams] = part.trim().toLowerCase().split(";");
    const coding = rawCoding?.trim();
    if (coding !== "gzip" && coding !== "*") continue;
    const qParam = rawParams.map((p) => p.trim()).find((p) => p.startsWith("q="));
    if (!qParam) return true;
    const q = Number.parseFloat(qParam.slice(2));
    return Number.isFinite(q) ? q > 0 : true;
  }
  return false;
}

export function gzipText(text: string): Uint8Array {
  return gzipSync(Buffer.from(text, "utf8"), { level: 6 });
}

/** Copies compressed bytes into an ArrayBuffer accepted by fetch Response bodies. */
export function gzipBody(text: string): ArrayBuffer {
  const compressed = gzipText(text);
  const copy = new Uint8Array(compressed.byteLength);
  copy.set(compressed);
  return copy.buffer;
}

export function appendVary(headers: Headers, value: string): void {
  const existing = headers.get("Vary");
  if (!existing) {
    headers.set("Vary", value);
    return;
  }
  const tokens = existing
    .split(",")
    .map((token) => token.trim().toLowerCase())
    .filter(Boolean);
  if (!tokens.includes(value.toLowerCase())) {
    headers.set("Vary", `${existing}, ${value}`);
  }
}

export function buildJsonResponse(
  body: unknown,
  options: {
    status?: number;
    headers?: HeadersInit;
    acceptEncoding?: string | null;
  } = {}
): NextResponse {
  const headers = new Headers(options.headers);
  headers.set("Content-Type", "application/json; charset=utf-8");
  const raw = JSON.stringify(body);
  const isCompressible =
    Buffer.byteLength(raw, "utf8") >= JSON_COMPRESSION_THRESHOLD_BYTES;
  // Even an identity response needs Vary so a shared cache never serves a
  // compressed body to a client that did not advertise gzip support.
  if (isCompressible) {
    appendVary(headers, "Accept-Encoding");
  }
  if (isCompressible && acceptsGzip(options.acceptEncoding)) {
    const compressed = gzipBody(raw);
    headers.set("Content-Encoding", "gzip");
    headers.set("Content-Length", String(compressed.byteLength));
    return new NextResponse(compressed, {
      status: options.status ?? 200,
      headers,
    });
  }
  return new NextResponse(raw, {
    status: options.status ?? 200,
    headers,
  });
}

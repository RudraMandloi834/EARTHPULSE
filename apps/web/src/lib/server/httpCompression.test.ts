import { describe, expect, it } from "vitest";
import { gunzipSync } from "node:zlib";
import {
  acceptsGzip,
  buildJsonResponse,
  gzipText,
  JSON_COMPRESSION_THRESHOLD_BYTES,
} from "./httpCompression";

describe("server JSON compression", () => {
  it("parses Accept-Encoding conservatively", () => {
    expect(acceptsGzip("gzip, deflate, br")).toBe(true);
    expect(acceptsGzip("br, gzip;q=0.8")).toBe(true);
    expect(acceptsGzip("gzip;q=0")).toBe(false);
    expect(acceptsGzip("br, deflate")).toBe(false);
    expect(acceptsGzip(null)).toBe(false);
  });

  it("gzip-compresses large JSON when allowed and sets Vary", async () => {
    const body = { items: Array.from({ length: 200 }, (_, i) => ({ id: i, title: "Earthpulse item" })) };
    const res = buildJsonResponse(body, { acceptEncoding: "gzip, br" });
    expect(res.headers.get("Content-Encoding")).toBe("gzip");
    expect(res.headers.get("Vary")).toContain("Accept-Encoding");
    const bytes = new Uint8Array(await res.arrayBuffer());
    const decoded = JSON.parse(gunzipSync(Buffer.from(bytes)).toString("utf8"));
    expect(decoded).toEqual(body);
  });

  it("leaves small or non-gzip responses uncompressed", () => {
    const small = buildJsonResponse({ ok: true }, { acceptEncoding: "gzip" });
    expect(small.headers.get("Content-Encoding")).toBeNull();
    const plain = buildJsonResponse(
      { items: "x".repeat(JSON_COMPRESSION_THRESHOLD_BYTES * 2) },
      { acceptEncoding: "identity" }
    );
    expect(plain.headers.get("Content-Encoding")).toBeNull();
    // Shared caches must still vary on Accept-Encoding even for the identity
    // representation of a payload large enough to compress.
    expect(plain.headers.get("Vary")).toContain("Accept-Encoding");
  });

  it("round-trips gzipText", () => {
    const input = JSON.stringify({ hello: "world" });
    expect(gunzipSync(Buffer.from(gzipText(input))).toString("utf8")).toBe(input);
  });
});

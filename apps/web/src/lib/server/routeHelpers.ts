import { NextResponse } from "next/server";
import type { PersonalizedDiscoveryRequest } from "@/lib/api";
import { buildJsonResponse } from "./httpCompression";
import { NeonConfigurationError, NeonQueryError } from "./neonDb";
import type { ServerFeedExecutionResult } from "./firstPartyNewsService";

export function splitCommaParam(raw?: string | null): string[] | undefined {
  if (!raw || !raw.trim()) return undefined;
  const parts = raw
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);
  return parts.length > 0 ? parts : undefined;
}

export function parseOptionalInt(
  raw: string | null,
  fallback: number,
  min: number,
  max: number
): number {
  if (!raw || !raw.trim()) return fallback;
  const parsed = Number(raw);
  if (!Number.isFinite(parsed)) return fallback;
  return Math.min(max, Math.max(min, Math.trunc(parsed)));
}

export function parseOptionalNumber(raw: string | null): number | null {
  if (!raw || !raw.trim()) return null;
  const parsed = Number(raw);
  return Number.isFinite(parsed) ? parsed : Number.NaN;
}

export function parseOptionalBoolean(raw: string | null): boolean | undefined {
  if (!raw || !raw.trim()) return undefined;
  const lower = raw.trim().toLowerCase();
  if (lower === "true" || lower === "1") return true;
  if (lower === "false" || lower === "0") return false;
  return undefined;
}

export function parseFeedSearchParams(searchParams: URLSearchParams): PersonalizedDiscoveryRequest {
  const effectiveTimeRange =
    searchParams.get("timeRange")?.trim() ||
    searchParams.get("timespan")?.trim() ||
    "30d";

  const effectiveTopic =
    searchParams.get("topic")?.trim() ||
    searchParams.get("category")?.trim() ||
    undefined;

  const latVal = parseOptionalNumber(searchParams.get("lat"));
  const lonVal = parseOptionalNumber(searchParams.get("lon"));
  const selectionRaw = searchParams.get("selection")?.trim().toLowerCase();
  const selection =
    selectionRaw === "geo_balanced" ? ("geo_balanced" as const) : undefined;

  return {
    interests: splitCommaParam(searchParams.get("interests")),
    categories: splitCommaParam(searchParams.get("categories")),
    countries: splitCommaParam(searchParams.get("countries")),
    regions: splitCommaParam(searchParams.get("regions")),
    cities: splitCommaParam(searchParams.get("cities")),
    country: searchParams.get("country") || undefined,
    region: searchParams.get("region") || undefined,
    city: searchParams.get("city") || undefined,
    topic: effectiveTopic,
    q: searchParams.get("q") || undefined,
    timeRange: effectiveTimeRange,
    minCorroboration: searchParams.get("minCorroboration") || undefined,
    breakingOnly: parseOptionalBoolean(searchParams.get("breakingOnly")),
    developingOnly: parseOptionalBoolean(searchParams.get("developingOnly")),
    sortBy: (searchParams.get("sortBy") as "ranked" | "latest" | null) || "ranked",
    mode: searchParams.get("mode") || "top_stories",
    selection,
    personalized: parseOptionalBoolean(searchParams.get("personalized")) ?? false,
    deduplicate: parseOptionalBoolean(searchParams.get("deduplicate")) ?? true,
    contextLat: latVal === null ? undefined : latVal,
    contextLon: lonVal === null ? undefined : lonVal,
    page: parseOptionalInt(searchParams.get("page"), 0, 0, 1000),
    size: parseOptionalInt(searchParams.get("size"), 20, 1, 250),
  };
}

export function buildFeedJsonResponse(
  result: ServerFeedExecutionResult,
  acceptEncoding?: string | null
): NextResponse {
  return buildJsonResponse(result.response, {
    status: result.httpStatus,
    acceptEncoding,
    headers: {
      "Cache-Control": result.cacheControl,
      "X-EarthPulse-News-Source": "vercel-neon-direct",
      "X-EarthPulse-Cache": result.cacheHit ? "HIT" : result.isPersonalized ? "BYPASS_PERSONALIZED" : "MISS",
      "X-EarthPulse-Queries": String(result.queriesExecuted),
    },
  });
}

/**
 * Returns a clean, secret-free error JSON response when DB env is missing or unreachable.
 */
export function buildSafeDatabaseErrorResponse(err: unknown): NextResponse {
  if (err instanceof NeonConfigurationError) {
    return NextResponse.json(
      {
        status: "DATABASE_NOT_CONFIGURED",
        message: "Server database configuration is missing. Set DATABASE_URL (or legacy NEON_DATABASE_URL) in server environment variables.",
      },
      {
        status: 503,
        headers: {
          "Cache-Control": "no-store",
          "X-EarthPulse-News-Source": "vercel-neon-direct",
        },
      }
    );
  }
  if (err instanceof NeonQueryError) {
    return NextResponse.json(
      {
        status: "DATABASE_UNAVAILABLE",
        message: "First-party news database is temporarily unreachable.",
      },
      {
        status: 503,
        headers: {
          "Cache-Control": "no-store",
          "X-EarthPulse-News-Source": "vercel-neon-direct",
        },
      }
    );
  }
  return NextResponse.json(
    {
      status: "INTERNAL_ERROR",
      message: "Unexpected error serving first-party news feed.",
    },
    {
      status: 500,
      headers: {
        "Cache-Control": "no-store",
        "X-EarthPulse-News-Source": "vercel-neon-direct",
      },
    }
  );
}

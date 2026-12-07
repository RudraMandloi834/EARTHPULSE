import { NextResponse } from "next/server";
import { UpstreamHttpError } from "./httpClient";
import type { WeatherFreshnessState } from "./weatherCache";
import {
  InvalidCoordinateError,
  InvalidQueryError,
  TelemetryUnavailableError,
} from "./weatherService";

export function buildWeatherJsonResponse<
  T extends { freshness?: WeatherFreshnessState; cached?: boolean; stale?: boolean }
>(payload: T, cacheControl = "no-store"): NextResponse {
  const freshness = payload.freshness ?? (payload.stale ? "STALE" : payload.cached ? "CACHED" : "LIVE");
  return NextResponse.json(payload, {
    status: 200,
    headers: {
      "Cache-Control": cacheControl,
      "X-EarthPulse-Weather-Source": "vercel-same-origin",
      "X-EarthPulse-Freshness": freshness,
    },
  });
}

export function buildSafeWeatherErrorResponse(err: unknown): NextResponse {
  if (err instanceof InvalidCoordinateError || err instanceof InvalidQueryError) {
    return NextResponse.json(
      {
        status: "INVALID_REQUEST",
        message: err.message,
      },
      {
        status: 400,
        headers: {
          "Cache-Control": "no-store",
          "X-EarthPulse-Weather-Source": "vercel-same-origin",
        },
      }
    );
  }

  if (err instanceof TelemetryUnavailableError) {
    return NextResponse.json(
      {
        status: "TELEMETRY_UNAVAILABLE",
        message: err.message,
      },
      {
        status: 503,
        headers: {
          "Cache-Control": "no-store",
          "X-EarthPulse-Weather-Source": "vercel-same-origin",
        },
      }
    );
  }

  if (err instanceof UpstreamHttpError) {
    return NextResponse.json(
      {
        status: "UPSTREAM_UNAVAILABLE",
        message: "External weather telemetry provider is temporarily unavailable.",
      },
      {
        status: 503,
        headers: {
          "Cache-Control": "no-store",
          "X-EarthPulse-Weather-Source": "vercel-same-origin",
        },
      }
    );
  }

  return NextResponse.json(
    {
      status: "UPSTREAM_UNAVAILABLE",
      message: "Weather telemetry is temporarily unavailable.",
    },
    {
      status: 503,
      headers: {
        "Cache-Control": "no-store",
        "X-EarthPulse-Weather-Source": "vercel-same-origin",
      },
    }
  );
}

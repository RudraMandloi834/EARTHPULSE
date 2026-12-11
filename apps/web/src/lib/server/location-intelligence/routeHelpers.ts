import { NextResponse } from "next/server";
import { UpstreamHttpError } from "@/lib/server/weather/httpClient";
import { InvalidCoordinateError } from "@/lib/server/weather/weatherService";
import {
  InvalidCountryCodeError,
  InvalidCurrencyCodeError,
} from "./countryCurrency";

export function buildLocationJsonResponse<T>(
  payload: T,
  cacheControl = "no-store"
): NextResponse {
  return NextResponse.json(payload, {
    status: 200,
    headers: {
      "Cache-Control": cacheControl,
      "X-EarthPulse-Location-Source": "vercel-same-origin",
    },
  });
}

export function buildSafeLocationErrorResponse(err: unknown): NextResponse {
  if (
    err instanceof InvalidCoordinateError ||
    err instanceof InvalidCountryCodeError ||
    err instanceof InvalidCurrencyCodeError
  ) {
    return NextResponse.json(
      {
        status: "INVALID_REQUEST",
        message: err.message,
      },
      {
        status: 400,
        headers: {
          "Cache-Control": "no-store",
          "X-EarthPulse-Location-Source": "vercel-same-origin",
        },
      }
    );
  }

  if (err instanceof UpstreamHttpError) {
    return NextResponse.json(
      {
        status: "UPSTREAM_UNAVAILABLE",
        message:
          "A location-intelligence provider is temporarily unavailable. No values were invented.",
      },
      {
        status: 503,
        headers: {
          "Cache-Control": "no-store",
          "X-EarthPulse-Location-Source": "vercel-same-origin",
        },
      }
    );
  }

  return NextResponse.json(
    {
      status: "LOCATION_INTELLIGENCE_UNAVAILABLE",
      message:
        "Location intelligence is temporarily unavailable. No values were invented.",
    },
    {
      status: 503,
      headers: {
        "Cache-Control": "no-store",
        "X-EarthPulse-Location-Source": "vercel-same-origin",
      },
    }
  );
}

import { NextRequest } from "next/server";
import { reverseGeocode } from "@/lib/server/location-intelligence/reverseGeocode";
import {
  buildLocationJsonResponse,
  buildSafeLocationErrorResponse,
} from "@/lib/server/location-intelligence/routeHelpers";
import { validateAndParseCoordinates } from "@/lib/server/weather/weatherService";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export const maxDuration = 30;

export async function GET(request: NextRequest) {
  try {
    const { lat, lon } = validateAndParseCoordinates(
      request.nextUrl.searchParams.get("lat"),
      request.nextUrl.searchParams.get("lon")
    );
    const location = await reverseGeocode(lat, lon);
    return buildLocationJsonResponse(location);
  } catch (err: unknown) {
    return buildSafeLocationErrorResponse(err);
  }
}

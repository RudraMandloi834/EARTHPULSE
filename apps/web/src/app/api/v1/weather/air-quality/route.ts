import { NextRequest } from "next/server";
import {
  buildSafeWeatherErrorResponse,
  buildWeatherJsonResponse,
} from "@/lib/server/weather/routeHelpers";
import {
  getAirQualityPoint,
  validateAndParseCoordinates,
} from "@/lib/server/weather/weatherService";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  try {
    const { lat, lon } = validateAndParseCoordinates(
      request.nextUrl.searchParams.get("lat"),
      request.nextUrl.searchParams.get("lon")
    );
    const airQuality = await getAirQualityPoint(lat, lon);
    return buildWeatherJsonResponse(airQuality);
  } catch (err: unknown) {
    return buildSafeWeatherErrorResponse(err);
  }
}

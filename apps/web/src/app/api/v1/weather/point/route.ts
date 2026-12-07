import { NextRequest } from "next/server";
import {
  buildSafeWeatherErrorResponse,
  buildWeatherJsonResponse,
} from "@/lib/server/weather/routeHelpers";
import {
  getWeatherPoint,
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
    const weather = await getWeatherPoint(lat, lon);
    return buildWeatherJsonResponse(weather);
  } catch (err: unknown) {
    return buildSafeWeatherErrorResponse(err);
  }
}

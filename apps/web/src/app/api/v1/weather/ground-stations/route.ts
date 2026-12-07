import { NextRequest } from "next/server";
import {
  buildSafeWeatherErrorResponse,
  buildWeatherJsonResponse,
} from "@/lib/server/weather/routeHelpers";
import {
  getGroundStations,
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
    const rawRadius = request.nextUrl.searchParams.get("radiusKm");
    const parsedRadius = rawRadius ? Number(rawRadius) : 25;
    const stations = await getGroundStations(lat, lon, parsedRadius);
    return buildWeatherJsonResponse(stations);
  } catch (err: unknown) {
    return buildSafeWeatherErrorResponse(err);
  }
}

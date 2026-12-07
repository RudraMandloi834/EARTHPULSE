import { NextRequest } from "next/server";
import {
  buildSafeWeatherErrorResponse,
  buildWeatherJsonResponse,
} from "@/lib/server/weather/routeHelpers";
import { searchLocations } from "@/lib/server/weather/weatherService";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  try {
    const q = request.nextUrl.searchParams.get("q") ?? "";
    const countRaw = request.nextUrl.searchParams.get("count");
    const count = countRaw ? Number(countRaw) : 10;
    const response = await searchLocations(q, Number.isFinite(count) ? count : 10);
    return buildWeatherJsonResponse(response);
  } catch (err: unknown) {
    return buildSafeWeatherErrorResponse(err);
  }
}

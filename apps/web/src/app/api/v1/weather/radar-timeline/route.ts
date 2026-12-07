import {
  buildSafeWeatherErrorResponse,
  buildWeatherJsonResponse,
} from "@/lib/server/weather/routeHelpers";
import { getRadarTimeline } from "@/lib/server/weather/weatherService";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET() {
  try {
    const radar = await getRadarTimeline();
    return buildWeatherJsonResponse(radar);
  } catch (err: unknown) {
    return buildSafeWeatherErrorResponse(err);
  }
}

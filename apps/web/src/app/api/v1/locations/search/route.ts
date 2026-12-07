import { NextRequest } from "next/server";
import { GET as handleWeatherGeocode } from "../../weather/geocode/route";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  return handleWeatherGeocode(request);
}

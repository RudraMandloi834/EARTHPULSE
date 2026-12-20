import { NextRequest, NextResponse } from "next/server";
import { buildJsonResponse } from "@/lib/server/httpCompression";
import { getMarketPulse } from "@/lib/server/marketPulseService";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  const country = request.nextUrl.searchParams.get("country")?.trim() || undefined;
  const city = request.nextUrl.searchParams.get("city")?.trim() || undefined;
  const manualRefresh = request.nextUrl.searchParams.get("refresh") === "1";
  const result = await getMarketPulse(city, country, { manualRefresh });

  return buildJsonResponse(result.body, {
    status: result.httpStatus,
    acceptEncoding: request.headers.get("accept-encoding"),
    headers: {
      "Cache-Control": result.cacheControl,
      "X-EarthPulse-Market-Status": result.body.status,
    },
  });
}

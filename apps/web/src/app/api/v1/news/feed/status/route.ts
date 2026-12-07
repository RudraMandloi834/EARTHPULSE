import { NextRequest, NextResponse } from "next/server";
import { getServerCollectionStatus } from "@/lib/server/firstPartyNewsService";
import { buildSafeDatabaseErrorResponse } from "@/lib/server/routeHelpers";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  try {
    const result = await getServerCollectionStatus();
    const strictHealthCheck = request.nextUrl.searchParams.get("strict") === "1";
    const alertState = result.status.alertState ?? "OK";
    const httpStatus = strictHealthCheck && alertState === "CRITICAL" ? 503 : 200;

    return NextResponse.json(result.status, {
      status: httpStatus,
      headers: {
        "Cache-Control": result.cacheControl,
        "X-EarthPulse-News-Source": "vercel-neon-direct",
        "X-EarthPulse-Cache": result.cacheHit ? "HIT" : "MISS",
        "X-EarthPulse-Queries": String(result.queriesExecuted),
        "X-EarthPulse-Health-Alert": alertState,
      },
    });
  } catch (err: unknown) {
    return buildSafeDatabaseErrorResponse(err);
  }
}

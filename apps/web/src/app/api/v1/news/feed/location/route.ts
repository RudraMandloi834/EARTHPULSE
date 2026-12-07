import { NextRequest } from "next/server";
import { queryFirstPartyLocationFeed } from "@/lib/server/firstPartyNewsService";
import {
  buildFeedJsonResponse,
  buildSafeDatabaseErrorResponse,
  parseOptionalBoolean,
  parseOptionalInt,
  parseOptionalNumber,
  splitCommaParam,
} from "@/lib/server/routeHelpers";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  try {
    const sp = request.nextUrl.searchParams;
    const city = sp.get("city")?.trim() || sp.get("location")?.trim() || "";
    const timeRange = sp.get("timeRange")?.trim() || sp.get("timespan")?.trim() || "48h";
    const topic = sp.get("topic")?.trim() || sp.get("category")?.trim() || undefined;
    const sizeParam = sp.has("size")
      ? parseOptionalInt(sp.get("size"), 30, 1, 100)
      : parseOptionalInt(sp.get("limit"), 30, 1, 100);
    const lat = parseOptionalNumber(sp.get("lat"));
    const lon = parseOptionalNumber(sp.get("lon"));
    const radiusKm = parseOptionalNumber(sp.get("radiusKm"));

    const manualRefresh = sp.get("refresh") === "1";

    const result = await queryFirstPartyLocationFeed({
      city,
      region: sp.get("region"),
      country: sp.get("country"),
      countryCode: sp.get("countryCode"),
      lat,
      lon,
      radiusKm,
      timeRange,
      topic,
      interests: splitCommaParam(sp.get("interests")),
      personalized: parseOptionalBoolean(sp.get("personalized")) ?? false,
      page: parseOptionalInt(sp.get("page"), 0, 0, 1000),
      size: sizeParam,
      manualRefresh,
    });

    return buildFeedJsonResponse(result);
  } catch (err: unknown) {
    return buildSafeDatabaseErrorResponse(err);
  }
}

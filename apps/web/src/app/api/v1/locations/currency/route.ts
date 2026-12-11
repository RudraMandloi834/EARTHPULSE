import { NextRequest } from "next/server";
import { resolveCountryCurrency } from "@/lib/server/location-intelligence/countryCurrency";
import {
  buildLocationJsonResponse,
  buildSafeLocationErrorResponse,
} from "@/lib/server/location-intelligence/routeHelpers";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export const maxDuration = 30;

export async function GET(request: NextRequest) {
  try {
    const countryCode = request.nextUrl.searchParams.get("countryCode") ?? "";
    const countryCurrency = resolveCountryCurrency(countryCode);
    return buildLocationJsonResponse(countryCurrency);
  } catch (err: unknown) {
    return buildSafeLocationErrorResponse(err);
  }
}

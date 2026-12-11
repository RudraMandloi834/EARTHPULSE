import { NextRequest } from "next/server";
import { normalizeCountryCode } from "@/lib/server/location-intelligence/countryCurrency";
import { getCurrencyRate } from "@/lib/server/location-intelligence/exchangeRates";
import {
  buildLocationJsonResponse,
  buildSafeLocationErrorResponse,
} from "@/lib/server/location-intelligence/routeHelpers";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";
export const maxDuration = 30;

export async function GET(request: NextRequest) {
  try {
    const currency = request.nextUrl.searchParams.get("currency") ?? "";
    const countryCodeRaw = request.nextUrl.searchParams.get("countryCode");
    const countryCode = countryCodeRaw ? normalizeCountryCode(countryCodeRaw) : null;
    const rate = await getCurrencyRate(currency, countryCode);
    return buildLocationJsonResponse(rate);
  } catch (err: unknown) {
    return buildSafeLocationErrorResponse(err);
  }
}

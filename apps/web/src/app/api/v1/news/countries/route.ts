import { NextResponse } from "next/server";
import { REGISTERED_COUNTRIES } from "@/lib/server/newsRegistry";

export const runtime = "nodejs";
export const dynamic = "force-static";

export async function GET() {
  return NextResponse.json(REGISTERED_COUNTRIES, {
    status: 200,
    headers: {
      "Cache-Control": "public, max-age=3600, s-maxage=86400, stale-while-revalidate=86400",
      "X-EarthPulse-News-Source": "vercel-registry",
    },
  });
}

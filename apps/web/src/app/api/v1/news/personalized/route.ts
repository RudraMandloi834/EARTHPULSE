import { NextRequest, NextResponse } from "next/server";
import type { PersonalizedDiscoveryRequest } from "@/lib/api";
import { queryFirstPartyFeed, sanitizeStringList } from "@/lib/server/firstPartyNewsService";
import { buildSafeDatabaseErrorResponse } from "@/lib/server/routeHelpers";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function POST(request: NextRequest) {
  try {
    let body: PersonalizedDiscoveryRequest = {};
    try {
      const raw = await request.text();
      if (raw.trim()) {
        const parsed = JSON.parse(raw);
        if (parsed && typeof parsed === "object" && !Array.isArray(parsed)) {
          body = parsed as PersonalizedDiscoveryRequest;
        }
      }
    } catch {
      body = {};
    }

    const result = await queryFirstPartyFeed({
      ...body,
      personalized: body.personalized ?? true,
      timeRange: body.timeRange?.trim() || body.timespan?.trim() || "7d",
      topic: body.topic?.trim() || body.category?.trim() || undefined,
    });

    return NextResponse.json(
      {
        ...result.response,
        activePreferencesSummary: {
          personalizationEnabled: result.response.personalizationApplied,
          interestCount: sanitizeStringList(body.interests).length,
          categoryCount: sanitizeStringList(body.categories).length,
          countryCount: sanitizeStringList(body.countries).length,
          regionCount: sanitizeStringList(body.regions).length,
          cityCount: sanitizeStringList(body.cities).length,
        },
      },
      {
        status: result.httpStatus,
        headers: {
          "Cache-Control": "private, no-store, max-age=0",
          "X-EarthPulse-News-Source": "vercel-neon-direct",
          "X-EarthPulse-Queries": String(result.queriesExecuted),
        },
      }
    );
  } catch (err: unknown) {
    return buildSafeDatabaseErrorResponse(err);
  }
}

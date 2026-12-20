import { NextRequest } from "next/server";
import type { PersonalizedDiscoveryRequest } from "@/lib/api";
import { queryFirstPartyFeed } from "@/lib/server/firstPartyNewsService";
import {
  buildFeedJsonResponse,
  buildSafeDatabaseErrorResponse,
  parseFeedSearchParams,
} from "@/lib/server/routeHelpers";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: NextRequest) {
  try {
    const parsed = parseFeedSearchParams(request.nextUrl.searchParams);
    const result = await queryFirstPartyFeed(parsed);
    return buildFeedJsonResponse(result, request.headers.get("accept-encoding"));
  } catch (err: unknown) {
    return buildSafeDatabaseErrorResponse(err);
  }
}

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
      timeRange: body.timeRange?.trim() || body.timespan?.trim() || "30d",
      topic: body.topic?.trim() || body.category?.trim() || undefined,
    });
    return buildFeedJsonResponse(result, request.headers.get("accept-encoding"));
  } catch (err: unknown) {
    return buildSafeDatabaseErrorResponse(err);
  }
}

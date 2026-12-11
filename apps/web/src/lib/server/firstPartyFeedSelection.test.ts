import { afterEach, describe, expect, it } from "vitest";
import type { PersonalizedDiscoveryRequest } from "@/lib/api";
import { buildFirstPartyFeedSearchParams } from "@/lib/api";
import { setTestSqlExecutor } from "./neonDb";
import {
  buildPublicCacheKey,
  queryFirstPartyFeed,
  sanitizeSelection,
} from "./firstPartyNewsService";
import { parseFeedSearchParams } from "./routeHelpers";

const STATUS_ROW = {
  active_publishers_count: 1,
  allowed_publishers_count: 1,
  healthy_sources_count: 1,
  total_sources_count: 1,
  allowed_active_rss_sources_count: 1,
  total_collected_articles: 1,
  total_processed_articles: 1,
  pending_processing_count: 0,
  failed_processing_count: 0,
  due_sources_count: 0,
  oldest_article_published_at: new Date(Date.now() - 86_400_000).toISOString(),
  latest_article_published_at: new Date().toISOString(),
  latest_processed_at: new Date().toISOString(),
  last_coll_status: "COMPLETED",
  per_source_failures: [],
};

afterEach(() => {
  setTestSqlExecutor(null);
});

describe("feed selection strategy", () => {
  it("sanitizes selection to the two supported strategies", () => {
    expect(sanitizeSelection(undefined)).toBe("default");
    expect(sanitizeSelection("")).toBe("default");
    expect(sanitizeSelection("default")).toBe("default");
    expect(sanitizeSelection("geo_balanced")).toBe("geo_balanced");
    expect(sanitizeSelection("  GEO_BALANCED  ")).toBe("geo_balanced");
    expect(sanitizeSelection("unknown")).toBe("default");
  });

  it("includes selection in the public cache key so strategies never collide", () => {
    const base = { route: "feed", timeRange: "30d", page: 0, size: 250 };
    const defaultKey = buildPublicCacheKey({ ...base, selection: "default" });
    const geoKey = buildPublicCacheKey({ ...base, selection: "geo_balanced" });
    expect(defaultKey).not.toBe(geoKey);
    expect(defaultKey).toContain("selection=default");
    expect(geoKey).toContain("selection=geo_balanced");
  });

  it("parses selection from route search params and ignores unknown values", () => {
    const geo = parseFeedSearchParams(
      new URLSearchParams("selection=geo_balanced&size=250&timeRange=30d")
    );
    expect(geo.selection).toBe("geo_balanced");

    const unknown = parseFeedSearchParams(new URLSearchParams("selection=bogus"));
    expect(unknown.selection).toBeUndefined();

    const absent = parseFeedSearchParams(new URLSearchParams("size=20"));
    expect(absent.selection).toBeUndefined();
  });

  it("serializes selection only when explicitly requested (News Feed stays default)", () => {
    const globe = buildFirstPartyFeedSearchParams({
      size: 250,
      timeRange: "30d",
      sortBy: "ranked",
      selection: "geo_balanced",
    });
    expect(globe.get("selection")).toBe("geo_balanced");

    const newsFeed = buildFirstPartyFeedSearchParams({ country: "GB", size: 20 });
    expect(newsFeed.get("selection")).toBeNull();
  });

  it("uses the geo_balanced candidate SQL and keeps a separate cache entry", async () => {
    const articleSqls: string[] = [];
    setTestSqlExecutor(async (sql) => {
      if (sql.includes("active_publishers_count")) {
        return { rows: [STATUS_ROW] } as never;
      }
      if (sql.includes("p.id::text AS id")) {
        articleSqls.push(sql);
        return { rows: [] } as never;
      }
      return { rows: [] } as never;
    });

    const defaultRequest: PersonalizedDiscoveryRequest = {
      size: 250,
      timeRange: "30d",
      sortBy: "ranked",
    };
    const geoRequest: PersonalizedDiscoveryRequest = {
      ...defaultRequest,
      selection: "geo_balanced",
    };

    const firstDefault = await queryFirstPartyFeed(defaultRequest);
    expect(firstDefault.cacheHit).toBe(false);

    const secondDefault = await queryFirstPartyFeed(defaultRequest);
    expect(secondDefault.cacheHit).toBe(true);

    const firstGeo = await queryFirstPartyFeed(geoRequest);
    expect(firstGeo.cacheHit).toBe(false);

    const secondGeo = await queryFirstPartyFeed(geoRequest);
    expect(secondGeo.cacheHit).toBe(true);

    expect(articleSqls).toHaveLength(2);
    const defaultSql = articleSqls.find((sql) => !sql.includes("WITH base AS"));
    const geoSql = articleSqls.find((sql) => sql.includes("WITH base AS"));

    expect(defaultSql).toBeDefined();
    expect(defaultSql).toContain("LIMIT 500");
    expect(defaultSql).not.toContain("rn_global");

    expect(geoSql).toBeDefined();
    expect(geoSql).toContain("PARTITION BY base.country_code");
    expect(geoSql).toContain("ranked.rn_global <= 200");
    expect(geoSql).toContain("ranked.rn_country <= 25");
    expect(geoSql).toContain("LIMIT 1000");
    expect(geoSql).not.toContain("LIMIT 500");
  });
});

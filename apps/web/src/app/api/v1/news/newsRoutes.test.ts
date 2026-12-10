import { describe, it, expect, beforeEach, afterEach } from "vitest";
import { NextRequest } from "next/server";
import { GET as getFeed, POST as postFeed } from "./feed/route";
import { GET as getLocationFeed } from "./feed/location/route";
import { GET as getStatus } from "./feed/status/route";
import { GET as getCountries } from "./countries/route";
import {
  clearServerFeedCaches,
  resolveCutoffIso,
  resolveNewestAgeBoundaryIso,
  resolveVerifiedArticleLocation,
} from "@/lib/server/firstPartyNewsService";
import {
  NeonConfigurationError,
  NeonQueryError,
  setTestSqlExecutor,
} from "@/lib/server/neonDb";

interface RecordedSqlCall {
  sql: string;
  params: readonly unknown[];
}

function makeStatusRow(totalProcessed = 12) {
  const nowIso = new Date().toISOString();
  return {
    active_publishers_count: "17",
    allowed_publishers_count: "17",
    healthy_sources_count: "29",
    total_sources_count: "39",
    total_collected_articles: String(totalProcessed),
    total_processed_articles: String(totalProcessed),
    pending_processing_count: "0",
    failed_processing_count: "0",
    due_sources_count: "0",
    latest_article_published_at: nowIso,
    latest_processed_at: nowIso,
    last_workflow_executed_at: nowIso,
    last_coll_status: "COMPLETED",
    last_coll_mode: "SCHEDULED",
    last_coll_worker_id: "gha-runner",
    last_coll_succeeded: 28,
    last_coll_failed: 0,
    last_coll_error: null,
    last_ok_coll_finished_at: nowIso,
    last_ok_coll_started_at: nowIso,
    last_ok_coll_duration_ms: "4200",
    last_proc_finished_at: nowIso,
    last_proc_started_at: nowIso,
    last_proc_duration_ms: "1100",
    median_pub_to_collect_sec: "95",
  };
}

function makeArticleRow(overrides: Record<string, unknown> = {}) {
  const nowIso = new Date().toISOString();
  return {
    id: "11111111-1111-1111-1111-111111111111",
    title: "Bengaluru metro corridor opens new station near Whitefield",
    summary: "Civic transit authorities inaugurated the commuter rail link.",
    canonical_url: "https://thehindu.com/news/cities/bangalore/metro-1",
    publisher_domain: "thehindu.com",
    publisher_name: "The Hindu",
    publisher_country_code: "IN",
    publisher_trust_score: 0.92,
    source_name: "The Hindu Bengaluru RSS",
    source_type: "RSS",
    collected_at: nowIso,
    normalized_published_at: nowIso,
    created_at: nowIso,
    published_at_confidence: "EXACT",
    language: "en",
    primary_category: "ENERGY_INFRASTRUCTURE",
    matched_categories: [],
    country: "India",
    country_code: "IN",
    state_province: "Karnataka",
    city: "Bengaluru",
    latitude: 12.9716,
    longitude: 77.5946,
    geographic_scope: "LOCAL",
    is_syndicated: false,
    syndication_cluster_id: null,
    syndicated_source_count: 1,
    distance_meters: 1200,
    ...overrides,
  };
}

describe("Phase 13T-B — Vercel + Neon News Route Handlers", () => {
  let recordedCalls: RecordedSqlCall[];
  let mockArticleRows: Record<string, unknown>[];
  let mockStatusTotalProcessed: number;

  beforeEach(() => {
    clearServerFeedCaches();
    recordedCalls = [];
    mockStatusTotalProcessed = 12;
    mockArticleRows = [makeArticleRow()];

    setTestSqlExecutor(async <T>(sql: string, params: readonly unknown[] = []) => {
      recordedCalls.push({ sql, params });
      if (sql.includes("FROM (SELECT 1) dummy")) {
        return { rows: [makeStatusRow(mockStatusTotalProcessed)] as unknown as T[] };
      }
      if (sql.includes("AS cnt") && sql.includes("AS latest_proc")) {
        return {
          rows: [
            {
              cnt: String(mockStatusTotalProcessed),
              latest_proc: makeStatusRow(mockStatusTotalProcessed).latest_processed_at,
              latest_run: makeStatusRow(mockStatusTotalProcessed).last_workflow_executed_at,
            },
          ] as unknown as T[],
        };
      }
      return { rows: mockArticleRows as unknown as T[] };
    });
  });

  afterEach(() => {
    setTestSqlExecutor(null);
    clearServerFeedCaches();
  });

  it("uses parameterized SQL for all filters and never concatenates malicious user input", async () => {
    const evilCity = "London'; DROP TABLE processed_articles;--";
    const evilSearch = "chip%' OR '1'='1";

    const feedReq = new NextRequest(
      `http://localhost:3000/api/v1/news/feed?country=IN&category=TECHNOLOGY_AI&timeRange=24h&q=${encodeURIComponent(evilSearch)}`
    );
    await getFeed(feedReq);

    const locReq = new NextRequest(
      `http://localhost:3000/api/v1/news/feed/location?city=${encodeURIComponent(evilCity)}&timespan=7d`
    );
    await getLocationFeed(locReq);

    const articleSqlCalls = recordedCalls.filter((c) => c.sql.includes("LEFT JOIN news_publishers pub"));
    expect(articleSqlCalls.length).toBe(2);

    // Raw user payloads MUST only appear inside parameter bind values, never interpolated into SQL
    for (const call of articleSqlCalls) {
      expect(call.sql).not.toContain("DROP TABLE");
      expect(call.sql).not.toContain("'1'='1");
      expect(call.sql).toContain("$1::timestamptz");
    }
    expect(JSON.stringify(articleSqlCalls[0]?.params)).toContain("TECHNOLOGY_AI");
    expect(JSON.stringify(articleSqlCalls[1]?.params)).toContain("drop table");
  });

  it("prevents explicit category leakage into unrelated concrete categories", async () => {
    mockArticleRows = [
      makeArticleRow({
        id: "tech-1",
        title: "Semiconductor plant approved in Gujarat",
        canonical_url: "https://example.com/tech",
        primary_category: "TECHNOLOGY_AI",
      }),
      makeArticleRow({
        id: "sports-1",
        title: "Cricket stadium match schedules announced",
        canonical_url: "https://example.com/sports",
        primary_category: "SPORTS",
      }),
      makeArticleRow({
        id: "gen-unrelated",
        title: "Local flower market opens early on Sunday",
        canonical_url: "https://example.com/flowers",
        primary_category: "GENERAL_NEWS",
      }),
    ];

    const res = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?category=TECHNOLOGY_AI&timeRange=7d")
    );
    expect(res.status).toBe(200);
    const body = await res.json();
    expect(body.items).toHaveLength(1);
    expect(body.items[0].id).toBe("tech-1");
  });

  it("validates country filter and rejects unrecognized country codes cleanly with 400 INVALID_FILTER", async () => {
    const res = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?country=ZZ_INVALID")
    );
    expect(res.status).toBe(400);
    expect(res.headers.get("cache-control")).toBe("no-store");
    const body = await res.json();
    expect(body.status).toBe("INVALID_FILTER");
  });

  it("rejects blank city and invalid/Null-Island (0,0) coordinates safely on location feed", async () => {
    const blankRes = await getLocationFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed/location?city=%20%20")
    );
    expect(blankRes.status).toBe(400);
    expect((await blankRes.json()).status).toBe("INVALID_FILTER");

    const nullIslandRes = await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Bengaluru&lat=0&lon=0&timespan=48h"
      )
    );
    expect(nullIslandRes.status).toBe(200);
    const body = await nullIslandRes.json();
    expect(body.status).toBe("OK");
    expect(body.validationWarnings).toContain("Ignored invalid or Null Island location coordinates.");

    // Should also reject NaN/out-of-range lat/lon without crashing PostGIS query
    const invalidCoordsRes = await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Oslo&lat=190&lon=-500&timespan=48h"
      )
    );
    expect(invalidCoordsRes.status).toBe(200);
    const body2 = await invalidCoordsRes.json();
    expect(body2.validationWarnings).toContain("Ignored invalid or Null Island location coordinates.");
  });

  it("isolates public caches across country/category/timeline scopes", async () => {
    const reqIn = new NextRequest(
      "http://localhost:3000/api/v1/news/feed?country=IN&timeRange=24h"
    );
    const reqUs = new NextRequest(
      "http://localhost:3000/api/v1/news/feed?country=US&timeRange=24h"
    );

    const resIn1 = await getFeed(reqIn);
    expect(resIn1.headers.get("x-earthpulse-cache")).toBe("MISS");
    expect(resIn1.headers.get("cache-control")).toContain("public");

    // Different country MUST NOT hit India's cache entry
    const resUs = await getFeed(reqUs);
    expect(resUs.headers.get("x-earthpulse-cache")).toBe("MISS");

    // Repeat identical India query hits public neutral cache with zero extra feed SQL
    const resIn2 = await getFeed(reqIn);
    expect(resIn2.headers.get("x-earthpulse-cache")).toBe("HIT");
    expect(resIn2.headers.get("cache-control")).toBe("public, max-age=0, s-maxage=15, must-revalidate");
  });

  it("invalidates public feed cache cleanly when new articles are processed into Neon", async () => {
    const req = new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=7d&size=40");
    const res1 = await getFeed(req);
    expect(res1.headers.get("x-earthpulse-cache")).toBe("MISS");
    expect((await res1.json()).items).toHaveLength(1);

    // Second immediate poll hits in-process cache while DB count unchanged
    const res2 = await getFeed(req);
    expect(res2.headers.get("x-earthpulse-cache")).toBe("HIT");

    // Simulate newly processed article committed to Neon -> clear cache watermark via incremented totalProcessed
    mockStatusTotalProcessed = 13;
    mockArticleRows = [
      makeArticleRow({
        id: "22222222-2222-2222-2222-222222222222",
        title: "Newly processed afternoon story injected cleanly",
        canonical_url: "https://reuters.com/world/afternoon-story",
      }),
      ...mockArticleRows,
    ];
    clearServerFeedCaches();

    const res3 = await getFeed(req);
    expect(res3.headers.get("x-earthpulse-cache")).toBe("MISS");
    const body3 = await res3.json();
    expect(body3.items).toHaveLength(2);
    expect(body3.items[0].id).toBe("22222222-2222-2222-2222-222222222222");
  });

  it("never shares or caches personalized responses and sets Cache-Control: private, no-store", async () => {
    mockArticleRows = [
      makeArticleRow({
        id: "tech-story",
        title: "Semiconductor AI chip lab launches",
        canonical_url: "https://example.com/chip",
        primary_category: "TECHNOLOGY_AI",
      }),
      makeArticleRow({
        id: "health-story",
        title: "Hospital vaccine research milestone announced",
        canonical_url: "https://example.com/health",
        primary_category: "HEALTH",
      }),
    ];

    // User A prefers TECH
    const resUserA = await postFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed", {
        method: "POST",
        body: JSON.stringify({
          personalized: true,
          interests: ["TECH"],
          timeRange: "7d",
        }),
      })
    );
    expect(resUserA.status).toBe(200);
    expect(resUserA.headers.get("cache-control")).toBe("private, no-store, max-age=0");
    expect(resUserA.headers.get("x-earthpulse-cache")).toBe("BYPASS_PERSONALIZED");
    const bodyA = await resUserA.json();
    expect(bodyA.personalizationApplied).toBe(true);
    expect(bodyA.items[0].id).toBe("tech-story");

    // User B prefers HEALTH with same base scope -> must NOT see User A's ranking
    const resUserB = await postFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed", {
        method: "POST",
        body: JSON.stringify({
          personalized: true,
          interests: ["HEALTH"],
          timeRange: "7d",
        }),
      })
    );
    expect(resUserB.headers.get("cache-control")).toBe("private, no-store, max-age=0");
    const bodyB = await resUserB.json();
    expect(bodyB.items[0].id).toBe("health-story");
    expect(bodyB.items[0].matchedInterests).toContain("HEALTH");
    expect(bodyB.items[0].matchedInterests).not.toContain("TECH");

    // Unpersonalized user C still sees neutral Cache-Control & personalizationApplied=false
    const resPublic = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=7d")
    );
    const bodyPublic = await resPublic.json();
    expect(bodyPublic.personalizationApplied).toBe(false);
    expect(bodyPublic.items[0].personalizationBoost).toBe(0);
  });

  it("distinguishes EMPTY archive vs NO_MATCHES honestly", async () => {
    mockArticleRows = [];
    mockStatusTotalProcessed = 0;

    const emptyRes = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=24h")
    );
    expect((await emptyRes.json()).status).toBe("EMPTY");

    clearServerFeedCaches();
    mockStatusTotalProcessed = 450;
    const noMatchRes = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?q=zzzznonexistent")
    );
    expect((await noMatchRes.json()).status).toBe("NO_MATCHES");
  });

  it("returns safe 503 JSON without credentials when DB config is missing or unavailable", async () => {
    setTestSqlExecutor(async () => {
      throw new NeonConfigurationError("Missing NEON_DATABASE_URL");
    });

    const unconfiguredRes = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed")
    );
    expect(unconfiguredRes.status).toBe(503);
    expect(unconfiguredRes.headers.get("cache-control")).toBe("no-store");
    const body1 = await unconfiguredRes.json();
    expect(body1.status).toBe("DATABASE_NOT_CONFIGURED");

    clearServerFeedCaches();
    setTestSqlExecutor(async () => {
      throw new NeonQueryError("Connection terminated unexpectedly");
    });

    const downStatusRes = await getStatus(new NextRequest("http://localhost:3000/api/v1/news/feed/status"));
    expect(downStatusRes.status).toBe(503);
    const body2 = await downStatusRes.json();
    expect(body2.status).toBe("DATABASE_UNAVAILABLE");
  });

  it("serves countries registry directly without Render or DB", async () => {
    setTestSqlExecutor(null);
    const res = await getCountries();
    expect(res.status).toBe(200);
    const countries = (await res.json()) as Array<{ code: string; name: string }>;
    expect(countries.length).toBeGreaterThanOrEqual(24);
    expect(countries.some((c) => c.code === "IN" && c.name === "India")).toBe(true);
  });

  it("verifies article coordinate provenance and distinguishes CITY, REGION, COUNTRY, and UNKNOWN precision", () => {
    // Known city with wildly mismatched centroid (>250 km off) snaps to verified city coords
    const snappedCity = resolveVerifiedArticleLocation({
      city: "Tokyo",
      country: "Japan",
      countryCode: "JP",
      latitude: 20.0,
      longitude: 100.0,
    });
    expect(snappedCity.locationPrecision).toBe("CITY");
    expect(snappedCity.city).toBe("Tokyo");
    expect(snappedCity.latitude).toBeCloseTo(35.6762, 1);

    // Missing city field but headline explicitly mentions a trusted city in same country
    const headlineCity = resolveVerifiedArticleLocation({
      city: null,
      country: "India",
      countryCode: "IN",
      title: "Hyderabad semiconductor testing center inaugurates cleanroom",
      latitude: 20.5937,
      longitude: 78.9629,
      geographicScope: "NATIONAL",
    });
    expect(headlineCity.locationPrecision).toBe("CITY");
    expect(headlineCity.city).toBe("Hyderabad");

    // Country-level news marks COUNTRY without fabricating a city
    const countryLevel = resolveVerifiedArticleLocation({
      city: null,
      stateProvince: null,
      country: "Germany",
      countryCode: "DE",
      title: "Federal cabinet approves industrial grid modernization",
      latitude: 51.1657,
      longitude: 10.4515,
      geographicScope: "NATIONAL",
    });
    expect(countryLevel.locationPrecision).toBe("COUNTRY");
    expect(countryLevel.city).toBeNull();

    // Null Island / NaN with no verified geography resolves cleanly to UNKNOWN (null coords)
    const unknownLoc = resolveVerifiedArticleLocation({
      city: null,
      stateProvince: null,
      country: null,
      countryCode: null,
      title: "International maritime protocol takes effect",
      latitude: 0,
      longitude: 0,
    });
    expect(unknownLoc.locationPrecision).toBe("UNKNOWN");
    expect(unknownLoc.latitude).toBeNull();
    expect(unknownLoc.longitude).toBeNull();

    // Publisher-origin fallback (old 0.4 confidence) must never plot a country centroid
    const publisherOriginFallback = resolveVerifiedArticleLocation({
      city: null,
      stateProvince: null,
      country: "India",
      countryCode: "IN",
      title: "Researchers publish new battery chemistry findings",
      latitude: 20.5937,
      longitude: 78.9629,
      geographicScope: "NATIONAL",
      geographicConfidence: 0.4,
    });
    expect(publisherOriginFallback.locationPrecision).toBe("UNKNOWN");
    expect(publisherOriginFallback.latitude).toBeNull();
    expect(publisherOriginFallback.longitude).toBeNull();
  });

  it("supports the strict 10-hour homepage window and filters on real publication timestamps only", async () => {
    const nowMs = Date.UTC(2026, 11, 6, 12, 0, 0);
    expect(resolveCutoffIso("10h", nowMs)).toBe(new Date(nowMs - 10 * 3_600_000).toISOString());
    expect(resolveCutoffIso("1h", nowMs)).toBe(new Date(nowMs - 3_600_000).toISOString());

    const res = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=10h&sortBy=latest")
    );
    expect(res.status).toBe(200);

    const articleSql = recordedCalls.find((call) => call.sql.includes("FROM processed_articles p"));
    expect(articleSql).toBeDefined();
    expect(articleSql!.sql).toContain("p.published_at_confidence");
    expect(articleSql!.sql).toContain("<> 'FALLBACK'");
    expect(articleSql!.sql).toContain("p.normalized_published_at >= $1::timestamptz");
    expect(articleSql!.sql).toContain("ORDER BY p.normalized_published_at DESC");
    expect(articleSql!.sql).not.toContain("NULLS LAST");
    expect(articleSql!.sql).not.toContain("COALESCE(p.normalized_published_at, p.created_at)");
    expect(
      Math.abs(Date.parse(String(articleSql!.params[0])) - (Date.now() - 10 * 3_600_000))
    ).toBeLessThan(5_000);
  });

  it("never maps created_at into publishedAt when a publication timestamp is missing", async () => {
    const createdIso = new Date().toISOString();
    mockArticleRows = [
      makeArticleRow({
        id: "fallback-row",
        normalized_published_at: null,
        created_at: createdIso,
        collected_at: createdIso,
        published_at_confidence: "FALLBACK",
      }),
    ];

    const res = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=all")
    );
    const body = await res.json();
    expect(body.items).toHaveLength(1);
    expect(body.items[0].publishedAt).toBeNull();
    expect(body.items[0].publishedAtConfidence).toBe("FALLBACK");
    expect(body.items[0].collectedAt).toBe(createdIso);
  });

  it("enforces exact age bounds server-side for 1h, 24h, 48h (24h-48h), and 7d (48h-7d) in Global and Location feeds", async () => {
    const nowMs = Date.UTC(2026, 11, 6, 12, 0, 0);
    expect(resolveNewestAgeBoundaryIso("48h", nowMs)).toBe(
      new Date(nowMs - 24 * 3_600_000).toISOString()
    );
    expect(resolveNewestAgeBoundaryIso("7d", nowMs)).toBe(
      new Date(nowMs - 48 * 3_600_000).toISOString()
    );
    expect(resolveNewestAgeBoundaryIso("24h", nowMs)).toBeNull();
    expect(resolveNewestAgeBoundaryIso("1h", nowMs)).toBeNull();

    const lastSqlCall = (marker: string) =>
      recordedCalls.filter((call) => call.sql.includes(marker)).at(-1);

    clearServerFeedCaches();
    await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=48h&sortBy=latest")
    );
    const feed48 = lastSqlCall("LIMIT 500");
    expect(feed48).toBeDefined();
    expect(feed48!.sql).toContain("p.normalized_published_at < $2::timestamptz");
    expect(feed48!.sql).not.toContain("p.created_at DESC");
    expect(Math.abs(Date.parse(String(feed48!.params[0])) - (Date.now() - 48 * 3_600_000))).toBeLessThan(5_000);
    expect(Math.abs(Date.parse(String(feed48!.params[1])) - (Date.now() - 24 * 3_600_000))).toBeLessThan(5_000);

    clearServerFeedCaches();
    await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=7d&sortBy=latest")
    );
    const feed7d = lastSqlCall("LIMIT 500");
    expect(feed7d).toBeDefined();
    expect(feed7d!.sql).toContain("p.normalized_published_at < $2::timestamptz");
    expect(Math.abs(Date.parse(String(feed7d!.params[0])) - (Date.now() - 7 * 86_400_000))).toBeLessThan(5_000);
    expect(Math.abs(Date.parse(String(feed7d!.params[1])) - (Date.now() - 48 * 3_600_000))).toBeLessThan(5_000);

    clearServerFeedCaches();
    await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=24h&sortBy=latest")
    );
    const feed24 = lastSqlCall("LIMIT 500");
    expect(feed24).toBeDefined();
    expect(feed24!.sql).not.toContain("p.normalized_published_at < $");
    expect(feed24!.sql).toContain("p.normalized_published_at <= $2::timestamptz");
    expect(Math.abs(Date.parse(String(feed24!.params[1])) - Date.now())).toBeLessThan(5_000);

    clearServerFeedCaches();
    await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Bengaluru&timespan=24h"
      )
    );
    const loc24 = lastSqlCall("LIMIT 350");
    expect(loc24).toBeDefined();
    expect(loc24!.sql).toContain("p.normalized_published_at >= $1::timestamptz");
    expect(loc24!.sql).toContain("p.normalized_published_at <= $2::timestamptz");
    expect(loc24!.sql).not.toContain("p.created_at DESC");

    clearServerFeedCaches();
    await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Bengaluru&timespan=48h"
      )
    );
    const loc48 = lastSqlCall("LIMIT 350");
    expect(loc48).toBeDefined();
    expect(loc48!.sql).toContain("p.normalized_published_at < $2::timestamptz");
    expect(Math.abs(Date.parse(String(loc48!.params[0])) - (Date.now() - 48 * 3_600_000))).toBeLessThan(5_000);
    expect(Math.abs(Date.parse(String(loc48!.params[1])) - (Date.now() - 24 * 3_600_000))).toBeLessThan(5_000);

    clearServerFeedCaches();
    await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Bengaluru&timespan=7d"
      )
    );
    const loc7d = lastSqlCall("LIMIT 350");
    expect(loc7d).toBeDefined();
    expect(loc7d!.sql).toContain("p.normalized_published_at >= $1::timestamptz");
    expect(loc7d!.sql).toContain("p.normalized_published_at < $2::timestamptz");
    expect(Math.abs(Date.parse(String(loc7d!.params[0])) - (Date.now() - 7 * 86_400_000))).toBeLessThan(5_000);
    expect(Math.abs(Date.parse(String(loc7d!.params[1])) - (Date.now() - 48 * 3_600_000))).toBeLessThan(5_000);
  });

  it("reports STALE when collector is overdue with due sources, and immediately serves newly ingested articles cleanly without faking publishedAt", async () => {
    clearServerFeedCaches();
    const sixteenHoursAgoIso = new Date(Date.now() - 16 * 3_600_000).toISOString();
    let collectorHealthy = false;
    let totalCount = 3813;
    const freshPubIso = new Date(Date.now() - 12 * 60_000).toISOString();

    setTestSqlExecutor(async <T>(sql: string) => {
      if (sql.includes("FROM (SELECT 1) dummy")) {
        return {
          rows: [
            {
              ...makeStatusRow(totalCount),
              due_sources_count: collectorHealthy ? "0" : "28",
              last_ok_coll_finished_at: collectorHealthy ? new Date().toISOString() : sixteenHoursAgoIso,
              last_ok_coll_started_at: collectorHealthy ? new Date().toISOString() : sixteenHoursAgoIso,
              last_workflow_executed_at: collectorHealthy ? new Date().toISOString() : sixteenHoursAgoIso,
              last_proc_finished_at: collectorHealthy ? new Date().toISOString() : sixteenHoursAgoIso,
              last_article_published_at: collectorHealthy ? freshPubIso : sixteenHoursAgoIso,
              latest_processed_at: collectorHealthy ? new Date().toISOString() : sixteenHoursAgoIso,
            },
          ] as unknown as T[],
        };
      }
      if (sql.includes("AS cnt") && sql.includes("AS latest_proc")) {
        return {
          rows: [
            {
              cnt: String(totalCount),
              latest_proc: collectorHealthy ? new Date().toISOString() : sixteenHoursAgoIso,
              latest_run: collectorHealthy ? new Date().toISOString() : sixteenHoursAgoIso,
            },
          ] as unknown as T[],
        };
      }
      return {
        rows: collectorHealthy
          ? [
              makeArticleRow({
                id: "fresh-live-article",
                title: "Newly published verified dispatch enters live archive",
                normalized_published_at: freshPubIso,
                collected_at: new Date().toISOString(),
                published_at_confidence: "EXACT",
              }),
            ]
          : ([] as unknown as T[]),
      };
    });

    // 1. Overdue collector (>2h with due sources) reports STALE even when old article is < 24h old
    const staleStatusRes = await getStatus(new NextRequest("http://localhost:3000/api/v1/news/feed/status"));
    const staleStatus = await staleStatusRes.json();
    expect(staleStatus.dataFreshness).toBe("STALE");
    expect(staleStatus.dueSourcesCount).toBe(28);

    // Populate 10h feed cache in stale empty state
    const staleFeedRes = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=10h&sortBy=latest")
    );
    const staleFeedBody = await staleFeedRes.json();
    expect(staleFeedBody.items).toHaveLength(0);

    // 2. Collector runs and ingests + processes a newly published story -> cache busts immediately and status flips to FRESH
    collectorHealthy = true;
    totalCount = 3814;
    clearServerFeedCaches();
    const freshFeedRes = await getFeed(
      new NextRequest("http://localhost:3000/api/v1/news/feed?timeRange=10h&sortBy=latest")
    );
    const freshFeedBody = await freshFeedRes.json();
    expect(freshFeedBody.items).toHaveLength(1);
    expect(freshFeedBody.items[0].id).toBe("fresh-live-article");
    expect(freshFeedBody.items[0].publishedAt).toBe(freshPubIso);
    expect(freshFeedBody.collectionStatus.dataFreshness).toBe("FRESH");
  });

  it("exposes health metadata (oldest/newest published, source fetch, per-source failures, generatedAt) and CRITICAL strict alerts", async () => {
    const nowIso = new Date().toISOString();
    const oldestIso = "2026-11-10T00:00:00.000Z";

    setTestSqlExecutor(async <T>(sql: string) => {
      if (sql.includes("FROM (SELECT 1) dummy")) {
        return {
          rows: [
            {
              ...makeStatusRow(5401),
              allowed_active_rss_sources_count: "0",
              oldest_article_published_at: oldestIso,
              last_successful_source_fetch_at: nowIso,
              consecutive_failed_runs: "4",
              last_coll_status: "FAILED",
              per_source_failures: [
                {
                  sourceName: "BBC World",
                  publisherDomain: "bbc.co.uk",
                  healthStatus: "DEGRADED",
                  eligibilityStatus: "ALLOWED",
                  failureCount: 3,
                  lastHttpStatus: null,
                  lastAttemptAt: nowIso,
                  lastSuccessAt: oldestIso,
                  nextFetchAt: nowIso,
                },
              ],
            },
          ] as unknown as T[],
        };
      }
      return { rows: [] as unknown as T[] };
    });

    const normalRes = await getStatus(new NextRequest("http://localhost:3000/api/v1/news/feed/status"));
    expect(normalRes.status).toBe(200);
    expect(normalRes.headers.get("X-EarthPulse-Health-Alert")).toBe("CRITICAL");
    const statusBody = await normalRes.json();
    expect(statusBody.dataFreshness).toBe("ERROR");
    expect(statusBody.alertState).toBe("CRITICAL");
    expect(statusBody.consecutiveFailedRuns).toBe(4);
    expect(statusBody.oldestArticlePublishedAt).toBe(oldestIso);
    expect(statusBody.lastSuccessfulSourceFetchAt).toBe(nowIso);
    expect(statusBody.perSourceFailures).toHaveLength(1);
    expect(statusBody.perSourceFailures[0].sourceName).toBe("BBC World");
    expect(statusBody.generatedAt).toBeTruthy();

    const strictRes = await getStatus(new NextRequest("http://localhost:3000/api/v1/news/feed/status?strict=1"));
    expect(strictRes.status).toBe(503);
    expect(strictRes.headers.get("X-EarthPulse-Health-Alert")).toBe("CRITICAL");
  });

  it("bypasses server and CDN cache when location news receives refresh=1 while preserving normal caching", async () => {
    const reqNormal = new NextRequest(
      "http://localhost:3000/api/v1/news/feed/location?city=Delhi&countryCode=IN&timespan=48h"
    );
    const first = await getLocationFeed(reqNormal);
    expect(first.status).toBe(200);
    expect(first.headers.get("Cache-Control")).toContain("s-maxage=15");
    expect(first.headers.get("X-EarthPulse-Cache")).toBe("MISS");

    const cached = await getLocationFeed(reqNormal);
    expect(cached.status).toBe(200);
    expect(cached.headers.get("X-EarthPulse-Cache")).toBe("HIT");

    const reqRefresh = new NextRequest(
      "http://localhost:3000/api/v1/news/feed/location?city=Delhi&countryCode=IN&timespan=48h&refresh=1"
    );
    const refreshed = await getLocationFeed(reqRefresh);
    expect(refreshed.status).toBe(200);
    expect(refreshed.headers.get("Cache-Control")).toBe("no-store, max-age=0");
    expect(refreshed.headers.get("X-EarthPulse-Cache")).toBe("MISS");
  });

  it("enforces strict 4-tier global city location-relevance rules without wrong-city, state, national, or publisher HQ leaks", async () => {
    clearServerFeedCaches();
    mockArticleRows = [
      makeArticleRow({
        id: "mumbai-exact",
        title: "Mumbai suburban railway upgrades signal control across Western Line",
        summary: "Commuter rail capacity expands across central suburbs.",
        canonical_url: "https://example.com/mumbai-rail",
        city: "Mumbai",
        state_province: "Maharashtra",
        country: "India",
        country_code: "IN",
        latitude: 18.922,
        longitude: 72.8347,
        geographic_scope: "LOCAL",
        geographic_confidence: 0.95,
        distance_meters: 1500,
      }),
      makeArticleRow({
        id: "navi-mumbai-metro",
        title: "Navi Mumbai airport expressway ramps open for commuter trials",
        canonical_url: "https://example.com/navi-mumbai",
        city: "Navi Mumbai",
        state_province: "Maharashtra",
        country: "India",
        country_code: "IN",
        latitude: 19.033,
        longitude: 73.0297,
        geographic_scope: "LOCAL",
        geographic_confidence: 0.9,
        distance_meters: 23000,
      }),
      makeArticleRow({
        id: "delhi-in-wrong-city",
        title: "Delhi schools announce winter schedule changes amid fog",
        summary: "Meanwhile travellers flying out of Mumbai experienced minor delays.",
        canonical_url: "https://example.com/delhi-schools",
        city: "Delhi",
        state_province: "Delhi",
        country: "India",
        country_code: "IN",
        latitude: 28.6139,
        longitude: 77.209,
        geographic_scope: "LOCAL",
        geographic_confidence: 0.95,
        distance_meters: 1150000,
      }),
      makeArticleRow({
        id: "pune-same-state",
        title: "Pune civic body approves IT park water recycling plant",
        canonical_url: "https://example.com/pune-civic",
        city: "Pune",
        state_province: "Maharashtra",
        country: "India",
        country_code: "IN",
        latitude: 18.5204,
        longitude: 73.8567,
        geographic_scope: "LOCAL",
        geographic_confidence: 0.9,
        distance_meters: 120000,
      }),
      makeArticleRow({
        id: "maharashtra-regional-only",
        title: "Maharashtra cabinet clears rural irrigation package across Marathwada",
        canonical_url: "https://example.com/mh-irrigation",
        city: null,
        state_province: "Maharashtra",
        country: "India",
        country_code: "IN",
        latitude: 19.0,
        longitude: 73.0,
        geographic_scope: "REGIONAL",
        geographic_confidence: 0.85,
        distance_meters: 19000,
      }),
      makeArticleRow({
        id: "national-no-mumbai",
        title: "Parliament debates digital public infrastructure standards",
        canonical_url: "https://example.com/national-parliament",
        city: null,
        state_province: null,
        country: "India",
        country_code: "IN",
        latitude: 20.5937,
        longitude: 78.9629,
        geographic_scope: "NATIONAL",
        geographic_confidence: 0.85,
        distance_meters: 680000,
      }),
      makeArticleRow({
        id: "national-mumbai-impact",
        title: "Reserve Bank announces new Mumbai cross-border fintech settlement sandbox",
        canonical_url: "https://example.com/rbi-mumbai-hub",
        city: null,
        state_province: null,
        country: "India",
        country_code: "IN",
        latitude: 20.5937,
        longitude: 78.9629,
        geographic_scope: "NATIONAL",
        geographic_confidence: 0.85,
        distance_meters: 680000,
      }),
      makeArticleRow({
        id: "unknown-low-confidence",
        title: "Marine battery efficiency reaches new commercial milestone",
        canonical_url: "https://example.com/unknown-battery",
        city: null,
        state_province: null,
        country: null,
        country_code: null,
        publisher_country_code: "IN",
        latitude: null,
        longitude: null,
        geographic_scope: "UNCERTAIN",
        geographic_confidence: 0.25,
        distance_meters: null,
      }),
    ];

    const mumbaiRes = await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Mumbai&region=Maharashtra&countryCode=IN&lat=18.922&lon=72.8347&timespan=48h"
      )
    );
    expect(mumbaiRes.status).toBe(200);
    const mumbaiBody = await mumbaiRes.json();
    const mumbaiIds = mumbaiBody.items.map((i: { id: string }) => i.id);
    // Exact Mumbai -> Navi Mumbai metro -> Verified national city impact; ordered STRICTLY by relevance tier
    expect(mumbaiIds).toEqual(["mumbai-exact", "navi-mumbai-metro", "national-mumbai-impact"]);
    expect(mumbaiBody.items[0].geographicScope).toBe("LOCAL");
    expect(mumbaiBody.items[1].geographicScope).toBe("LOCAL");
    expect(mumbaiBody.items[2].geographicScope).toBe("NATIONAL");
    // Ensure wrong-city (Delhi), same-state (Pune/Maharashtra regional), unrelated national, and unknown/HQ rows never appear
    expect(mumbaiIds).not.toContain("delhi-in-wrong-city");
    expect(mumbaiIds).not.toContain("pune-same-state");
    expect(mumbaiIds).not.toContain("maharashtra-regional-only");
    expect(mumbaiIds).not.toContain("national-no-mumbai");
    expect(mumbaiIds).not.toContain("unknown-low-confidence");

    // Bhopal selection with Lucknow + Bhopal + MP state centroid stories
    clearServerFeedCaches();
    mockArticleRows = [
      makeArticleRow({
        id: "bhopal-local",
        title: "Bhopal smart transit corridor adds electric feeder buses",
        canonical_url: "https://example.com/bhopal-bus",
        city: "Bhopal",
        state_province: "Madhya Pradesh",
        country: "India",
        country_code: "IN",
        latitude: 23.2599,
        longitude: 77.4126,
        geographic_scope: "LOCAL",
        geographic_confidence: 0.92,
        distance_meters: 800,
      }),
      makeArticleRow({
        id: "lucknow-wrong-city",
        title: "Lucknow metro expands night maintenance schedule",
        canonical_url: "https://example.com/lucknow-metro",
        city: "Lucknow",
        state_province: "Uttar Pradesh",
        country: "India",
        country_code: "IN",
        latitude: 26.8467,
        longitude: 80.9462,
        geographic_scope: "LOCAL",
        geographic_confidence: 0.92,
        distance_meters: 510000,
      }),
      makeArticleRow({
        id: "mp-state-centroid",
        title: "Madhya Pradesh forest department updates wildlife patrol guidelines",
        canonical_url: "https://example.com/mp-forest",
        city: null,
        state_province: "Madhya Pradesh",
        country: "India",
        country_code: "IN",
        latitude: 23.2599,
        longitude: 77.4126,
        geographic_scope: "REGIONAL",
        geographic_confidence: 0.85,
        distance_meters: 0,
      }),
    ];

    const bhopalRes = await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Bhopal&region=Madhya%20Pradesh&countryCode=IN&lat=23.2599&lon=77.4126&timespan=48h"
      )
    );
    const bhopalBody = await bhopalRes.json();
    expect(bhopalBody.items.map((i: { id: string }) => i.id)).toEqual(["bhopal-local"]);

    // Aliases & diacritic normalization (Bangalore -> Bengaluru, Sao Paulo -> São Paulo), plus honest empty state
    clearServerFeedCaches();
    mockArticleRows = [
      makeArticleRow({
        id: "bangalore-alias",
        title: "Bangalore Tech Summit opens civic mobility track",
        canonical_url: "https://example.com/blr-alias",
        city: "Bangalore",
        state_province: "Karnataka",
        country: "India",
        country_code: "IN",
        latitude: 12.9716,
        longitude: 77.5946,
        geographic_scope: "LOCAL",
        geographic_confidence: 0.95,
        distance_meters: 500,
      }),
      makeArticleRow({
        id: "sao-paulo-diacritic",
        title: "Sao Paulo expands bus corridor electrification program",
        canonical_url: "https://example.com/sp-bus",
        city: "São Paulo",
        state_province: "São Paulo",
        country: "Brazil",
        country_code: "BR",
        latitude: -23.5505,
        longitude: -46.6333,
        geographic_scope: "LOCAL",
        geographic_confidence: 0.95,
        distance_meters: 400,
      }),
    ];

    const blrRes = await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Bengaluru&countryCode=IN&timespan=48h"
      )
    );
    expect((await blrRes.json()).items.map((i: { id: string }) => i.id)).toEqual(["bangalore-alias"]);

    const spRes = await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Sao%20Paulo&countryCode=BR&timespan=48h"
      )
    );
    expect((await spRes.json()).items.map((i: { id: string }) => i.id)).toEqual(["sao-paulo-diacritic"]);

    // City with zero matching stories must NOT silently fall back to unrelated city articles
    const tokyoEmptyRes = await getLocationFeed(
      new NextRequest(
        "http://localhost:3000/api/v1/news/feed/location?city=Tokyo&countryCode=JP&timespan=48h"
      )
    );
    const tokyoBody = await tokyoEmptyRes.json();
    expect(tokyoBody.status).toBe("NO_MATCHES");
    expect(tokyoBody.items).toEqual([]);
  });
});

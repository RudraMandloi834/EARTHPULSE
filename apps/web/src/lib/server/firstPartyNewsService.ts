import type {
  FirstPartyCollectionStatusDto,
  FirstPartyFeedResponse,
  LocationPrecision,
  PersonalizedArticleDto,
  PersonalizedDiscoveryRequest,
} from "@/lib/api";
import { queryNeon } from "./neonDb";
import {
  canonicalizeCategoryToken,
  containsWord,
  escapeSqlLike,
  getCategoryDef,
  getCategoryDisplayName,
  getCityAliases,
  haversineKm,
  isValidCoordinatePair,
  KNOWN_CITIES,
  lookupKnownCity,
  normalizeGeoText,
  PROCESSING_CATEGORIES,
  resolveRegisteredCountry,
} from "./newsRegistry";

const ATTRIBUTION_FIRST_PARTY = "EARTHPULSE First-Party News Collection & Intelligence Archive";
const DEFAULT_INTEGRITY_NOTICE =
  "Personalization influences discovery order and highlights relevant signals only. " +
  "Factual corroboration counts, publisher reliability, breaking status, and event impact remain unaltered. " +
  "News volume reflects reporting density, not real-world incident frequency.";

const STATUS_CACHE_TTL_MS = 10_000;
const STATUS_WATERMARK_INTERVAL_MS = 5_000;
const PUBLIC_RESPONSE_CACHE_TTL_MS = 15_000;
const PUBLIC_CACHE_MAX_ENTRIES = 64;
const PUBLIC_FEED_CACHE_CONTROL = "public, max-age=0, s-maxage=15, must-revalidate";
const PUBLIC_STATUS_CACHE_CONTROL = "public, max-age=0, s-maxage=10, must-revalidate";

const KNOWN_WIRE_PREFIXES = [
  "reuters:",
  "reuters -",
  "pti:",
  "pti -",
  "ani:",
  "ani -",
  "afp:",
  "afp -",
  "ap:",
  "associated press:",
  "bloomberg:",
  "xinhua:",
  "tass:",
  "upi:",
];

const STOP_WORDS = new Set([
  "the",
  "and",
  "for",
  "with",
  "from",
  "that",
  "this",
  "after",
  "says",
  "near",
  "over",
  "into",
  "about",
  "will",
  "have",
  "more",
  "been",
  "amid",
  "could",
  "would",
  "their",
  "said",
  "reports",
  "report",
  "news",
  "latest",
  "today",
  "update",
]);

const VALID_TIME_RANGES = new Set(["1h", "10h", "24h", "48h", "7d", "30d", "all"]);
const VALID_MODES = new Set(["top_stories", "latest", "topics", "geographic", "events"]);

const TOPIC_TO_PROCESSING_MAP: Record<string, string> = {
  POLITICS: "POLITICS_GOVERNMENT",
  FINANCE: "BANKING_FINANCE",
  ECONOMY: "BUSINESS_ECONOMY",
  TECH: "TECHNOLOGY_AI",
  GEOPOLITICS: "GEOPOLITICS_DEFENSE",
  DISASTER: "DISASTERS_ACCIDENTS",
  ENVIRONMENT: "ENVIRONMENT_CLIMATE",
  SCIENCE: "SCIENCE_SPACE",
  HEALTH: "HEALTH",
};

interface ProcessedArticleRow {
  id: string;
  title: string;
  summary: string | null;
  canonical_url: string;
  publisher_domain: string | null;
  publisher_name: string | null;
  publisher_country_code: string | null;
  publisher_trust_score: number | null;
  source_name: string | null;
  source_type: string | null;
  collected_at: Date | string | null;
  normalized_published_at: Date | string | null;
  created_at: Date | string;
  published_at_confidence: string | null;
  language: string | null;
  primary_category: string | null;
  matched_categories: unknown;
  country: string | null;
  country_code: string | null;
  state_province: string | null;
  city: string | null;
  latitude: number | null;
  longitude: number | null;
  geographic_scope: string | null;
  geographic_confidence?: number | null;
  is_syndicated: boolean | null;
  syndication_cluster_id: string | null;
  syndicated_source_count: number | null;
  distance_meters?: number | null;
}

interface CollectionStatusQueryRow {
  active_publishers_count: string | number;
  allowed_publishers_count: string | number;
  healthy_sources_count: string | number;
  total_sources_count: string | number;
  allowed_active_rss_sources_count?: string | number | null;
  total_collected_articles: string | number;
  total_processed_articles: string | number;
  pending_processing_count: string | number;
  failed_processing_count: string | number;
  due_sources_count: string | number;
  oldest_article_published_at?: Date | string | null;
  latest_article_published_at: Date | string | null;
  latest_processed_at: Date | string | null;
  last_workflow_executed_at: Date | string | null;
  last_coll_status: string | null;
  last_coll_mode: string | null;
  last_coll_worker_id: string | null;
  last_coll_succeeded: number | null;
  last_coll_failed: number | null;
  last_coll_accepted?: number | null;
  last_coll_error: string | null;
  last_ok_coll_finished_at: Date | string | null;
  last_ok_coll_started_at: Date | string | null;
  last_ok_coll_duration_ms: string | number | null;
  last_successful_source_fetch_at?: Date | string | null;
  last_proc_finished_at: Date | string | null;
  last_proc_started_at: Date | string | null;
  last_proc_duration_ms: string | number | null;
  median_pub_to_collect_sec: string | number | null;
  consecutive_failed_runs?: string | number | null;
  per_source_failures?: unknown;
}

interface CachedStatusEntry {
  status: FirstPartyCollectionStatusDto;
  cachedAtMs: number;
  checkedAtMs: number;
  latestProcessedIso: string | null;
}

interface CachedPublicFeedEntry {
  response: FirstPartyFeedResponse;
  cachedAtMs: number;
  watermarkCount: number;
  watermarkLatestProcIso: string | null;
}

export interface ServerFeedExecutionResult {
  response: FirstPartyFeedResponse;
  httpStatus: number;
  cacheControl: string;
  isPersonalized: boolean;
  cacheHit: boolean;
  queriesExecuted: number;
}

export interface ServerStatusExecutionResult {
  status: FirstPartyCollectionStatusDto;
  cacheControl: string;
  cacheHit: boolean;
  queriesExecuted: number;
}

export interface LocationFeedRequestParams {
  city?: string | null;
  region?: string | null;
  country?: string | null;
  countryCode?: string | null;
  lat?: number | null;
  lon?: number | null;
  radiusKm?: number | null;
  timeRange?: string | null;
  topic?: string | null;
  interests?: string[] | null;
  personalized?: boolean;
  page?: number;
  size?: number;
  manualRefresh?: boolean;
}

const globalCache = globalThis as unknown as {
  __earthpulseStatusCache?: CachedStatusEntry | null;
  __earthpulsePublicFeedCache?: Map<string, CachedPublicFeedEntry>;
};

function getPublicFeedCache(): Map<string, CachedPublicFeedEntry> {
  if (!globalCache.__earthpulsePublicFeedCache) {
    globalCache.__earthpulsePublicFeedCache = new Map<string, CachedPublicFeedEntry>();
  }
  return globalCache.__earthpulsePublicFeedCache;
}

/**
 * Clears in-memory status and neutral feed caches (primarily for deterministic testing).
 */
export function clearServerFeedCaches(): void {
  globalCache.__earthpulseStatusCache = null;
  globalCache.__earthpulsePublicFeedCache?.clear();
}

function toIsoStringOrNull(value: Date | string | null | undefined): string | null {
  if (!value) return null;
  const d = value instanceof Date ? value : new Date(value);
  return Number.isNaN(d.getTime()) ? null : d.toISOString();
}

function toTimestampMs(value: Date | string | null | undefined): number {
  if (!value) return 0;
  const d = value instanceof Date ? value : new Date(value);
  return Number.isNaN(d.getTime()) ? 0 : d.getTime();
}

function toNumber(val: string | number | null | undefined, fallback = 0): number {
  if (val == null) return fallback;
  const n = typeof val === "number" ? val : Number(val);
  return Number.isFinite(n) ? n : fallback;
}

function round2(n: number): number {
  return Math.round(n * 100) / 100;
}

export function sanitizeTimeRange(raw?: string | null, defaultValue = "30d"): string {
  if (!raw || !raw.trim()) return defaultValue;
  const lower = raw.trim().toLowerCase();
  return VALID_TIME_RANGES.has(lower) ? lower : "all";
}

export function sanitizeMode(raw?: string | null): string {
  if (!raw || !raw.trim()) return "top_stories";
  const lower = raw.trim().toLowerCase();
  return VALID_MODES.has(lower) ? lower : "top_stories";
}

/**
 * Candidate-selection strategy for the first-party feed.
 * Defaults to the legacy latest-first window; "geo_balanced" is opt-in for the globe.
 */
export function sanitizeSelection(raw?: string | null): "default" | "geo_balanced" {
  if (!raw || !raw.trim()) return "default";
  return raw.trim().toLowerCase() === "geo_balanced" ? "geo_balanced" : "default";
}

export function resolveCutoffIso(timeRange: string, nowMs = Date.now()): string | null {
  const hourMs = 3_600_000;
  const dayMs = 86_400_000;
  switch (timeRange) {
    case "1h":
      return new Date(nowMs - 1 * hourMs).toISOString();
    case "10h":
      return new Date(nowMs - 10 * hourMs).toISOString();
    case "24h":
      return new Date(nowMs - 24 * hourMs).toISOString();
    case "48h":
      return new Date(nowMs - 48 * hourMs).toISOString();
    case "7d":
      return new Date(nowMs - 7 * dayMs).toISOString();
    case "30d":
      return new Date(nowMs - 30 * dayMs).toISOString();
    default:
      return null;
  }
}

/**
 * Historical windows exclude newer stories so each bucket represents a distinct age band:
 * - 48h = 24h to 48h old (excludes < 24h)
 * - 7d  = 48h to 7d old  (excludes < 48h)
 */
export function resolveNewestAgeBoundaryIso(
  timeRange: string,
  nowMs = Date.now()
): string | null {
  const hourMs = 3_600_000;
  switch (timeRange) {
    case "48h":
      return new Date(nowMs - 24 * hourMs).toISOString();
    case "7d":
      return new Date(nowMs - 48 * hourMs).toISOString();
    default:
      return null;
  }
}

/**
 * Shared parameterized SQL time-window clauses for Global News and Location News.
 * Enforces real non-fallback publication timestamps and rejects future rows.
 */
function appendPublishedWindowClauses(
  timeRange: string,
  nowMs: number,
  params: unknown[],
  clauses: string[]
): void {
  clauses.push(`COALESCE(p.published_at_confidence, 'EXACT') <> 'FALLBACK'`);
  clauses.push(`COALESCE(p.published_at_confidence, 'EXACT') <> 'COLLECTED_AT_FALLBACK'`);
  clauses.push(`p.normalized_published_at IS NOT NULL`);

  const cutoffIso = resolveCutoffIso(timeRange, nowMs);
  if (cutoffIso) {
    params.push(cutoffIso);
    clauses.push(`p.normalized_published_at >= $${params.length}::timestamptz`);
  }

  const newestAgeBoundaryIso = resolveNewestAgeBoundaryIso(timeRange, nowMs);
  if (newestAgeBoundaryIso) {
    params.push(newestAgeBoundaryIso);
    clauses.push(`p.normalized_published_at < $${params.length}::timestamptz`);
  } else {
    params.push(new Date(nowMs).toISOString());
    clauses.push(`p.normalized_published_at <= $${params.length}::timestamptz`);
  }
}

export function sanitizeStringList(raw?: readonly string[] | null, maxItems = 25): string[] {
  if (!raw || raw.length === 0) return [];
  const out: string[] = [];
  const seen = new Set<string>();
  for (const item of raw) {
    if (out.length >= maxItems) break;
    const clean = item?.trim();
    if (!clean || clean.length > 80) continue;
    const key = clean.toLowerCase();
    if (!seen.has(key)) {
      seen.add(key);
      out.push(clean);
    }
  }
  return out;
}

export function hasUserPersonalizationContext(req: {
  personalized?: boolean;
  interests?: readonly string[] | null;
  categories?: readonly string[] | null;
  countries?: readonly string[] | null;
  regions?: readonly string[] | null;
  cities?: readonly string[] | null;
  contextLat?: number | null;
  contextLon?: number | null;
}): boolean {
  if (req.personalized === true) return true;
  if (req.interests && req.interests.length > 0) return true;
  if (req.categories && req.categories.length > 0) return true;
  if (req.countries && req.countries.length > 0) return true;
  if (req.regions && req.regions.length > 0) return true;
  if (req.cities && req.cities.length > 0) return true;
  if (isValidCoordinatePair(req.contextLat, req.contextLon)) return true;
  return false;
}

export function buildPublicCacheKey(parts: Record<string, string | number | boolean | null | undefined>): string {
  const orderedKeys = Object.keys(parts).sort();
  return orderedKeys.map((k) => `${k}=${parts[k] ?? ""}`).join("|");
}

const STALE_COLLECTION_THRESHOLD_MS = 2 * 3_600_000;

function computeFreshness(
  latestPubIso: string | null,
  totalProcessed: number,
  failedProcessing: number,
  lastCollStatus: string,
  nowMs: number,
  lastCollAtIso: string | null = null,
  dueSources = 0,
  allowedActiveRssSources: number | null = null,
  consecutiveFailedRuns = 0
): string {
  const latestErrored =
    lastCollStatus === "FAILED" ||
    lastCollStatus === "TIMED_OUT" ||
    lastCollStatus === "TELEMETRY_WARN";
  if (totalProcessed === 0 || !latestPubIso) {
    return latestErrored ? "ERROR" : "UNOBSERVED";
  }
  if (failedProcessing > 0 && failedProcessing >= totalProcessed) {
    return "ERROR";
  }
  if (allowedActiveRssSources !== null && allowedActiveRssSources === 0) {
    return "ERROR";
  }
  if (consecutiveFailedRuns >= 3 || (lastCollStatus === "FAILED" && dueSources > 0)) {
    return "ERROR";
  }
  if (
    dueSources > 0 &&
    (lastCollAtIso == null || Math.max(0, nowMs - toTimestampMs(lastCollAtIso)) >= STALE_COLLECTION_THRESHOLD_MS)
  ) {
    return latestErrored ? "ERROR" : "STALE";
  }
  const ageHours = Math.max(0, (nowMs - toTimestampMs(latestPubIso)) / 3_600_000);
  if (ageHours < 24) return "FRESH";
  if (ageHours < 72) return "RECENT";
  return latestErrored ? "ERROR" : "STALE";
}

function parsePerSourceFailures(raw: unknown): NonNullable<FirstPartyCollectionStatusDto["perSourceFailures"]> {
  let list: unknown[] = [];
  if (Array.isArray(raw)) {
    list = raw;
  } else if (typeof raw === "string" && raw.trim()) {
    try {
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed)) list = parsed;
    } catch {
      return [];
    }
  }
  const out: NonNullable<FirstPartyCollectionStatusDto["perSourceFailures"]> = [];
  for (const entry of list) {
    if (!entry || typeof entry !== "object") continue;
    const obj = entry as Record<string, unknown>;
    out.push({
      sourceName: String(obj.sourceName ?? obj.source_name ?? "Unknown Source"),
      publisherDomain: obj.publisherDomain != null ? String(obj.publisherDomain) : null,
      healthStatus: String(obj.healthStatus ?? "UNKNOWN"),
      eligibilityStatus: String(obj.eligibilityStatus ?? "UNKNOWN"),
      failureCount: toNumber(obj.failureCount as number | string | null | undefined, 0),
      lastHttpStatus: obj.lastHttpStatus != null ? toNumber(obj.lastHttpStatus as number | string, 0) : null,
      lastAttemptAt: toIsoStringOrNull(obj.lastAttemptAt as string | Date | null | undefined),
      lastSuccessAt: toIsoStringOrNull(obj.lastSuccessAt as string | Date | null | undefined),
      nextFetchAt: toIsoStringOrNull(obj.nextFetchAt as string | Date | null | undefined),
    });
  }
  return out;
}

/**
 * Queries collection pipeline & publisher health telemetry using 1 consolidated parameterized SQL query,
 * cached for up to 15s with 5s cross-process watermark invalidation.
 */
export async function getServerCollectionStatus(
  options: { bypassCache?: boolean } = {}
): Promise<ServerStatusExecutionResult> {
  const nowMs = Date.now();
  const cached = globalCache.__earthpulseStatusCache;
  let queriesExecuted = 0;

  if (!options.bypassCache && cached && nowMs - cached.cachedAtMs < STATUS_CACHE_TTL_MS) {
    if (nowMs - cached.checkedAtMs < STATUS_WATERMARK_INTERVAL_MS) {
      return {
        status: cached.status,
        cacheControl: PUBLIC_STATUS_CACHE_CONTROL,
        cacheHit: true,
        queriesExecuted: 0,
      };
    }

    // Lightweight watermark probe after 5s
    queriesExecuted += 1;
    const wm = await queryNeon<{
      cnt: string | number;
      latest_proc: Date | string | null;
      latest_run: Date | string | null;
    }>(
      `SELECT
        (SELECT COUNT(*) FROM processed_articles) AS cnt,
        (SELECT MAX(processed_at) FROM processed_articles) AS latest_proc,
        (SELECT MAX(started_at) FROM collection_runs) AS latest_run`
    );
    const row = wm.rows[0];
    const dbCount = toNumber(row?.cnt, cached.status.totalProcessedArticles);
    const dbLatestProc = toIsoStringOrNull(row?.latest_proc);
    const dbLatestRun = toIsoStringOrNull(row?.latest_run);

    const unchanged =
      dbCount === cached.status.totalProcessedArticles &&
      dbLatestProc === cached.latestProcessedIso &&
      dbLatestRun === cached.status.lastWorkflowExecutedAt;

    if (unchanged) {
      cached.checkedAtMs = nowMs;
      return {
        status: cached.status,
        cacheControl: PUBLIC_STATUS_CACHE_CONTROL,
        cacheHit: true,
        queriesExecuted,
      };
    }
  }

  queriesExecuted += 1;
  const nowIso = new Date(nowMs).toISOString();
  const sixHoursAgoIso = new Date(nowMs - 6 * 3_600_000).toISOString();

  const result = await queryNeon<CollectionStatusQueryRow>(
    `SELECT
      (SELECT COUNT(*) FROM news_publishers WHERE active = true) AS active_publishers_count,
      (SELECT COUNT(*) FROM news_publishers WHERE eligibility_status = 'ALLOWED') AS allowed_publishers_count,
      (SELECT COUNT(*) FROM publisher_sources WHERE health_status = 'HEALTHY') AS healthy_sources_count,
      (SELECT COUNT(*) FROM publisher_sources) AS total_sources_count,
      (SELECT COUNT(*) FROM publisher_sources ps_rss
        JOIN news_publishers pub_rss ON pub_rss.id = ps_rss.publisher_id
        WHERE ps_rss.active = true
          AND pub_rss.active = true
          AND ps_rss.eligibility_status = 'ALLOWED'
          AND pub_rss.eligibility_status = 'ALLOWED'
          AND ps_rss.source_type <> 'PERMITTED_HTML'
      ) AS allowed_active_rss_sources_count,
      (SELECT COUNT(*) FROM collected_articles) AS total_collected_articles,
      (SELECT COUNT(*) FROM processed_articles) AS total_processed_articles,
      (SELECT COUNT(*) FROM collected_articles
        WHERE processing_status IN ('PENDING', 'FAILED')
          AND (processing_lease_expires_at IS NULL OR processing_lease_expires_at < $1::timestamptz)
      ) AS pending_processing_count,
      (SELECT COUNT(*) FROM processed_articles WHERE processing_status = 'FAILED') AS failed_processing_count,
      (SELECT COUNT(*) FROM publisher_sources
        WHERE active = true
          AND eligibility_status = 'ALLOWED'
          AND source_type <> 'PERMITTED_HTML'
          AND (next_fetch_at IS NULL OR next_fetch_at <= $1::timestamptz)
          AND (cooldown_until IS NULL OR cooldown_until <= $1::timestamptz)
          AND (lease_expires_at IS NULL OR lease_expires_at < $1::timestamptz)
      ) AS due_sources_count,
      (SELECT MIN(normalized_published_at) FROM processed_articles
        WHERE normalized_published_at IS NOT NULL
      ) AS oldest_article_published_at,
      (SELECT MAX(normalized_published_at) FROM processed_articles
        WHERE COALESCE(published_at_confidence, 'EXACT') NOT IN ('FALLBACK', 'COLLECTED_AT_FALLBACK')
      ) AS latest_article_published_at,
      (SELECT MAX(processed_at) FROM processed_articles) AS latest_processed_at,
      (SELECT MAX(last_success_at) FROM publisher_sources) AS last_successful_source_fetch_at,
      cr_latest.started_at AS last_workflow_executed_at,
      cr_latest.status AS last_coll_status,
      cr_latest.execution_mode AS last_coll_mode,
      cr_latest.worker_id AS last_coll_worker_id,
      cr_latest.sources_succeeded AS last_coll_succeeded,
      cr_latest.sources_failed AS last_coll_failed,
      cr_latest.articles_accepted AS last_coll_accepted,
      cr_latest.error_summary AS last_coll_error,
      cr_ok.finished_at AS last_ok_coll_finished_at,
      cr_ok.started_at AS last_ok_coll_started_at,
      cr_ok.duration_ms AS last_ok_coll_duration_ms,
      pr_latest.finished_at AS last_proc_finished_at,
      pr_latest.started_at AS last_proc_started_at,
      pr_latest.duration_ms AS last_proc_duration_ms,
      (SELECT COUNT(*) FROM collection_runs _cr_recent
        WHERE _cr_recent.execution_mode = 'SCHEDULED'
          AND _cr_recent.started_at > COALESCE(
          (SELECT MAX(started_at) FROM collection_runs
           WHERE execution_mode = 'SCHEDULED'
             AND status = 'COMPLETED'
             AND (COALESCE(sources_succeeded, 0) > 0 OR COALESCE(sources_not_modified, 0) > 0)),
          '-infinity'::timestamptz
        )
        AND (
          _cr_recent.status = 'FAILED'
          OR (_cr_recent.sources_attempted > 0
              AND COALESCE(_cr_recent.sources_succeeded, 0) = 0
              AND COALESCE(_cr_recent.sources_not_modified, 0) = 0
              AND COALESCE(_cr_recent.sources_failed, 0) > 0)
        )
      ) AS consecutive_failed_runs,
      COALESCE((
        SELECT jsonb_agg(jsonb_build_object(
          'sourceName', ps_fail.source_name,
          'publisherDomain', pub_fail.canonical_domain,
          'healthStatus', ps_fail.health_status,
          'eligibilityStatus', ps_fail.eligibility_status,
          'failureCount', ps_fail.failure_count,
          'lastHttpStatus', ps_fail.last_http_status,
          'lastAttemptAt', ps_fail.last_attempt_at,
          'lastSuccessAt', ps_fail.last_success_at,
          'nextFetchAt', ps_fail.next_fetch_at
        ) ORDER BY ps_fail.failure_count DESC, ps_fail.last_attempt_at DESC NULLS LAST)
        FROM (
          SELECT ps_inner.*
          FROM publisher_sources ps_inner
          JOIN news_publishers pub_inner ON pub_inner.id = ps_inner.publisher_id
          WHERE ps_inner.active = true
            AND pub_inner.active = true
            AND pub_inner.eligibility_status = 'ALLOWED'
            AND (ps_inner.health_status <> 'HEALTHY' OR ps_inner.eligibility_status <> 'ALLOWED')
          ORDER BY ps_inner.failure_count DESC, ps_inner.last_attempt_at DESC NULLS LAST
          LIMIT 25
        ) ps_fail
        JOIN news_publishers pub_fail ON pub_fail.id = ps_fail.publisher_id
      ), '[]'::jsonb) AS per_source_failures,
      (SELECT PERCENTILE_CONT(0.5) WITHIN GROUP (
          ORDER BY EXTRACT(EPOCH FROM (ca2.collected_at - pa2.normalized_published_at))
        )
        FROM processed_articles pa2
        JOIN collected_articles ca2 ON ca2.id = pa2.collected_article_id
        WHERE pa2.is_exact_duplicate = false
          AND pa2.published_at_confidence = 'EXACT'
          AND pa2.normalized_published_at IS NOT NULL
          AND ca2.collected_at >= pa2.normalized_published_at
          AND COALESCE(pa2.normalized_published_at, pa2.created_at) >= $2::timestamptz
      ) AS median_pub_to_collect_sec
    FROM (SELECT 1) dummy
    LEFT JOIN LATERAL (
      SELECT started_at, status, execution_mode, worker_id, sources_succeeded, sources_failed, articles_accepted, error_summary
      FROM collection_runs
      WHERE execution_mode = 'SCHEDULED'
      ORDER BY started_at DESC LIMIT 1
    ) cr_latest ON true
    LEFT JOIN LATERAL (
      SELECT finished_at, started_at, duration_ms
      FROM collection_runs
      WHERE execution_mode = 'SCHEDULED'
        AND status = 'COMPLETED'
        AND (COALESCE(sources_succeeded, 0) > 0 OR COALESCE(sources_not_modified, 0) > 0)
      ORDER BY started_at DESC LIMIT 1
    ) cr_ok ON true
    LEFT JOIN LATERAL (
      SELECT finished_at, started_at, duration_ms
      FROM processing_runs ORDER BY started_at DESC LIMIT 1
    ) pr_latest ON true`,
    [nowIso, sixHoursAgoIso]
  );

  const row = result.rows[0];
  const activePublishers = toNumber(row?.active_publishers_count);
  const allowedPublishers = toNumber(row?.allowed_publishers_count);
  const healthySources = toNumber(row?.healthy_sources_count);
  const totalSources = toNumber(row?.total_sources_count);
  const allowedActiveRssSources =
    row?.allowed_active_rss_sources_count != null
      ? toNumber(row.allowed_active_rss_sources_count)
      : null;
  const totalCollected = toNumber(row?.total_collected_articles);
  const totalProcessed = toNumber(row?.total_processed_articles);
  const pendingProcessing = toNumber(row?.pending_processing_count);
  const failedProcessing = toNumber(row?.failed_processing_count);
  const dueSources = toNumber(row?.due_sources_count);
  const oldestPubIso = toIsoStringOrNull(row?.oldest_article_published_at);
  const latestPubIso = toIsoStringOrNull(row?.latest_article_published_at);
  const latestProcIso = toIsoStringOrNull(row?.latest_processed_at);
  const lastWorkflowIso = toIsoStringOrNull(row?.last_workflow_executed_at);
  const lastSuccessfulSourceFetchAt = toIsoStringOrNull(row?.last_successful_source_fetch_at);
  const lastCollStatus = row?.last_coll_status || "NEVER_RUN";
  const lastCollAtIso =
    toIsoStringOrNull(row?.last_ok_coll_finished_at) ??
    toIsoStringOrNull(row?.last_ok_coll_started_at);
  const lastCollDurationMs =
    row?.last_ok_coll_duration_ms != null ? toNumber(row.last_ok_coll_duration_ms) : null;
  const lastProcAtIso =
    toIsoStringOrNull(row?.last_proc_finished_at) ?? toIsoStringOrNull(row?.last_proc_started_at);
  const consecutiveFailedRuns = toNumber(row?.consecutive_failed_runs, 0);
  const perSourceFailures = parsePerSourceFailures(row?.per_source_failures);
  let lastProcLatencySeconds: number | null =
    row?.last_proc_duration_ms != null
      ? Math.max(0, Math.floor(toNumber(row.last_proc_duration_ms) / 1000))
      : null;

  if (lastProcLatencySeconds == null && lastCollAtIso && lastProcAtIso) {
    const diffSec = Math.floor((toTimestampMs(lastProcAtIso) - toTimestampMs(lastCollAtIso)) / 1000);
    if (diffSec >= 0) {
      lastProcLatencySeconds = diffSec;
    }
  }

  const latestArticleAgeMinutes =
    latestPubIso != null
      ? Math.max(0, Math.floor((nowMs - toTimestampMs(latestPubIso)) / 60_000))
      : null;
  const recentMedianPubToCollectSeconds =
    row?.median_pub_to_collect_sec != null
      ? Math.max(0, Math.round(toNumber(row.median_pub_to_collect_sec)))
      : null;

  const dataFreshness = computeFreshness(
    latestPubIso,
    totalProcessed,
    failedProcessing,
    lastCollStatus,
    nowMs,
    lastCollAtIso,
    dueSources,
    allowedActiveRssSources,
    consecutiveFailedRuns
  );

  const alertReasons: string[] = [];
  if (allowedActiveRssSources !== null && allowedActiveRssSources === 0) {
    alertReasons.push("Zero active ALLOWED RSS/API sources are eligible for collection.");
  }
  if (consecutiveFailedRuns >= 3) {
    alertReasons.push(`${consecutiveFailedRuns} of the last 5 collection runs failed completely.`);
  } else if (consecutiveFailedRuns >= 1) {
    alertReasons.push(`${consecutiveFailedRuns} recent collection run(s) failed all attempted sources.`);
  }
  if (dueSources > 0 && (lastCollAtIso == null || nowMs - toTimestampMs(lastCollAtIso) >= STALE_COLLECTION_THRESHOLD_MS)) {
    alertReasons.push("Due news sources have not completed a successful collection within the last 2 hours.");
  }
  if (perSourceFailures.length > 0) {
    alertReasons.push(`${perSourceFailures.length} active publisher source(s) reported failures or cooldowns.`);
  }

  const alertState: "OK" | "WARN" | "CRITICAL" =
    (allowedActiveRssSources !== null && allowedActiveRssSources === 0) ||
    consecutiveFailedRuns >= 3 ||
    dataFreshness === "ERROR"
      ? "CRITICAL"
      : alertReasons.length > 0 || dataFreshness === "STALE"
        ? "WARN"
        : "OK";

  const dto: FirstPartyCollectionStatusDto = {
    activePublishersCount: activePublishers,
    allowedPublishersCount: allowedPublishers,
    healthySourcesCount: healthySources,
    totalSourcesCount: totalSources,
    ...(allowedActiveRssSources != null ? { allowedActiveRssSourcesCount: allowedActiveRssSources } : {}),
    totalCollectedArticles: totalCollected,
    totalProcessedArticles: totalProcessed,
    pendingProcessingCount: pendingProcessing,
    failedProcessingCount: failedProcessing,
    lastWorkflowExecutedAt: lastWorkflowIso,
    lastSuccessfulCollectionAt: lastCollAtIso,
    lastSuccessfulSourceFetchAt,
    lastSuccessfulProcessingAt: lastProcAtIso,
    oldestArticlePublishedAt: oldestPubIso,
    latestArticlePublishedAt: latestPubIso,
    dataFreshness,
    lastCollectionStatus: lastCollStatus,
    lastCollectionExecutionMode: row?.last_coll_mode ?? null,
    lastCollectionWorkerId: row?.last_coll_worker_id ?? null,
    lastRunSourcesSucceeded: row?.last_coll_succeeded ?? 0,
    lastRunSourcesFailed: row?.last_coll_failed ?? 0,
    lastRunArticlesAccepted:
      row?.last_coll_accepted != null ? toNumber(row.last_coll_accepted) : 0,
    dueSourcesCount: dueSources,
    lastCollectionError: row?.last_coll_error ?? null,
    collectionInProgress: false,
    processingDelayed: pendingProcessing > 0,
    coverageNotice: `${allowedPublishers} policy-verified (ALLOWED) publishers actively polled out of ${activePublishers} registered sources; coverage reflects configured sources, not all global media.`,
    latestArticleAgeMinutes,
    lastCollectionDurationMs: lastCollDurationMs,
    lastProcessingLatencySeconds: lastProcLatencySeconds,
    recentMedianPublishToCollectSeconds: recentMedianPubToCollectSeconds,
    perSourceFailures,
    consecutiveFailedRuns,
    alertState,
    alertReasons,
    generatedAt: nowIso,
  };

  globalCache.__earthpulseStatusCache = {
    status: dto,
    cachedAtMs: nowMs,
    checkedAtMs: nowMs,
    latestProcessedIso: latestProcIso,
  };

  return {
    status: dto,
    cacheControl: PUBLIC_STATUS_CACHE_CONTROL,
    cacheHit: false,
    queriesExecuted,
  };
}

function extractSecondaryCategories(rawMatched: unknown, primaryCat: string | null): string[] {
  let list: unknown[] = [];
  if (Array.isArray(rawMatched)) {
    list = rawMatched;
  } else if (typeof rawMatched === "string" && rawMatched.trim()) {
    try {
      const parsed = JSON.parse(rawMatched);
      if (Array.isArray(parsed)) list = parsed;
    } catch {
      return [];
    }
  }
  const primaryUpper = (primaryCat || "").toUpperCase();
  const out: string[] = [];
  for (const entry of list) {
    if (entry && typeof entry === "object" && "category" in entry) {
      const catStr = String((entry as { category?: unknown }).category || "").trim();
      if (catStr && catStr.toUpperCase() !== primaryUpper && !out.includes(catStr)) {
        out.push(catStr);
      }
    }
  }
  return out;
}

function normalizeUrlForDedup(rawUrl?: string | null): string | null {
  if (!rawUrl || !rawUrl.trim()) return null;
  let clean = rawUrl.trim().toLowerCase().replace(/\/+$/, "");
  clean = clean.replace(/^https?:\/\/(www\.)?/, "");
  return clean;
}

function extractSignificantTokens(title?: string | null): Set<string> {
  if (!title || !title.trim()) return new Set();
  const cleaned = title.toLowerCase().replace(/[^a-z0-9\s]/g, " ");
  const out = new Set<string>();
  for (const w of cleaned.split(/\s+/)) {
    if (w.length >= 4 && !STOP_WORDS.has(w)) {
      out.add(w);
    }
  }
  return out;
}

function areHeadlinesSimilar(a: Set<string>, b: Set<string>): boolean {
  if (a.size < 3 || b.size < 3) return false;
  let overlap = 0;
  a.forEach((tok) => {
    if (b.has(tok)) overlap++;
  });
  const jaccard = overlap / (a.size + b.size - overlap);
  return jaccard >= 0.58 || (overlap >= 4 && overlap / Math.min(a.size, b.size) >= 0.65);
}

function isKnownWireHeadline(title?: string | null): boolean {
  if (!title || !title.trim()) return false;
  const lower = title.trim().toLowerCase();
  return (
    KNOWN_WIRE_PREFIXES.some((prefix) => lower.startsWith(prefix)) ||
    lower.includes("press trust of india") ||
    lower.includes("asian news international")
  );
}

function matchesCategoryStrict(
  row: ProcessedArticleRow,
  secondaryCategories: string[],
  canonicalTarget: string
): boolean {
  const primaryCanonical = canonicalizeCategoryToken(row.primary_category);
  if (primaryCanonical === canonicalTarget) {
    return true;
  }
  for (const sc of secondaryCategories) {
    if (canonicalizeCategoryToken(sc) === canonicalTarget) {
      return true;
    }
  }

  // Never leak articles with another concrete primary category (e.g., SPORTS -> TECHNOLOGY_AI)
  const rawPrimaryUpper = (row.primary_category || "").trim().toUpperCase();
  const hasConcretePrimary = rawPrimaryUpper !== "" && rawPrimaryUpper !== "GENERAL_NEWS";
  if (hasConcretePrimary) {
    return false;
  }

  // Only match GENERAL_NEWS / null if article keywords genuinely belong to target category
  const catDef = getCategoryDef(canonicalTarget);
  if (!catDef) return false;
  const searchable = ` ${(row.title || "").toLowerCase()} ${(row.summary || "").toLowerCase()} `;
  return catDef.keywords.some((kw) => searchable.includes(` ${kw} `) || searchable.includes(kw));
}

function matchesArticleCountry(
  row: ProcessedArticleRow,
  countryCode: string,
  countryName?: string | null,
  subjectTokens: string[] = []
): boolean {
  const targetUpper = countryCode.toUpperCase();
  // Publisher origin is provenance ONLY; never treat publisher_country_code as article location
  const artCode = (row.country_code || "").toUpperCase();
  if (artCode === targetUpper) return true;
  if (row.country && countryName && normalizeGeoText(row.country) === normalizeGeoText(countryName)) {
    return true;
  }
  if (!row.country_code) {
    const titleLower = normalizeGeoText(row.title);
    for (const tok of subjectTokens) {
      if (containsWord(titleLower, tok)) return true;
    }
  }
  return false;
}

/**
 * Validates and refines article coordinates + locationPrecision strictly from trusted metadata:
 * - Prefers verified article-level city coordinates (replacing mismatched country centroids for known cities)
 * - Identifies trusted cities explicitly named in headlines when aligned with article country
 * - Rejects null, (0,0) Null Island, NaN, out-of-bounds, or unanchored coordinates
 * - Never invents random coordinates or places country/global stories at unrelated cities
 */
export function resolveVerifiedArticleLocation(params: {
  city?: string | null;
  stateProvince?: string | null;
  country?: string | null;
  countryCode?: string | null;
  title?: string | null;
  latitude?: number | null;
  longitude?: number | null;
  geographicScope?: string | null;
  geographicConfidence?: number | null;
}): {
  city: string | null;
  latitude: number | null;
  longitude: number | null;
  locationPrecision: LocationPrecision;
} {
  const rawLatValid =
    (params.geographicConfidence == null || params.geographicConfidence >= 0.5) &&
    isValidCoordinatePair(params.latitude, params.longitude);
  const rawCity = params.city?.trim() || null;
  const articleCountryUpper =
    (params.geographicConfidence == null || params.geographicConfidence >= 0.5) && params.countryCode
      ? params.countryCode.trim().toUpperCase() || null
      : null;

  if (rawCity) {
    const trustedCity = lookupKnownCity(rawCity);
    if (trustedCity && (!articleCountryUpper || articleCountryUpper === trustedCity.countryCode)) {
      if (!rawLatValid || haversineKm(params.latitude!, params.longitude!, trustedCity.lat, trustedCity.lon) > 250) {
        return {
          city: trustedCity.name,
          latitude: trustedCity.lat,
          longitude: trustedCity.lon,
          locationPrecision: "CITY",
        };
      }
      return {
        city: rawCity,
        latitude: params.latitude!,
        longitude: params.longitude!,
        locationPrecision: "CITY",
      };
    }
    if (rawLatValid) {
      return {
        city: rawCity,
        latitude: params.latitude!,
        longitude: params.longitude!,
        locationPrecision: "CITY",
      };
    }
  }

  // Check if headline explicitly identifies a known trusted city consistent with article country
  const cleanTitle = params.title?.trim() || "";
  if (cleanTitle) {
    for (const candidateCity of KNOWN_CITIES) {
      if (articleCountryUpper && articleCountryUpper !== candidateCity.countryCode) {
        continue;
      }
      if (
        containsWord(cleanTitle, candidateCity.name) ||
        candidateCity.aliases.some((alias) => alias.length >= 4 && containsWord(cleanTitle, alias))
      ) {
        return {
          city: candidateCity.name,
          latitude: candidateCity.lat,
          longitude: candidateCity.lon,
          locationPrecision: "CITY",
        };
      }
    }
  }

  if (rawLatValid) {
    const scopeUpper = (params.geographicScope || "").toUpperCase();
    if (scopeUpper === "REGIONAL" || Boolean(params.stateProvince?.trim())) {
      return {
        city: null,
        latitude: params.latitude!,
        longitude: params.longitude!,
        locationPrecision: "REGION",
      };
    }
    if (articleCountryUpper || Boolean(params.country?.trim())) {
      return {
        city: null,
        latitude: params.latitude!,
        longitude: params.longitude!,
        locationPrecision: "COUNTRY",
      };
    }
  }

  return {
    city: rawCity,
    latitude: null,
    longitude: null,
    locationPrecision: "UNKNOWN",
  };
}

function computeFactualScore(
  publishedMs: number,
  corroborationCount: number,
  reliabilityScore: number,
  nowMs: number
): number {
  const ageHours = Math.max(0, (nowMs - publishedMs) / 3_600_000);
  let recency = 0.08;
  if (ageHours <= 2) recency = 0.35;
  else if (ageHours <= 6) recency = 0.31;
  else if (ageHours <= 12) recency = 0.27;
  else if (ageHours <= 24) recency = 0.22;
  else if (ageHours <= 48) recency = 0.16;
  else if (ageHours <= 168) recency = 0.11;

  const corr = corroborationCount >= 5 ? 0.25 : corroborationCount >= 3 ? 0.19 : corroborationCount >= 2 ? 0.13 : 0.05;
  const pubRel = round2(Math.min(0.15, Math.max(0, (reliabilityScore / 100) * 0.15)));
  return round2(Math.min(1.0, Math.max(0.0, recency + corr + pubRel)));
}

const NATIONAL_POLICY_HEADLINE_TOKENS = [
  "prime minister",
  "union minister",
  "union cabinet",
  "union budget",
  "parliament",
  "supreme court",
  "central government",
  "reserve bank",
  "federal reserve",
  "white house",
  "nationwide",
  "countrywide",
  "across india",
  "across the country",
  "defence ministry",
  "defense ministry",
  "foreign ministry",
  "parliamentary",
];

const LOCAL_CIVIC_HEADLINE_TOKENS = [
  "civic",
  "municipal",
  "bmc",
  "bbmp",
  "traffic",
  "metro",
  "waterlogging",
  "flyover",
  "commuter",
  "commuters",
  "ward",
  "local",
  "suburban",
  "police",
  "mayor",
  "airport",
  "bus",
  "railway station",
  "school",
  "schools",
  "hospital",
];

export interface CityArticleRelevanceResult {
  includeInCityFeed: boolean;
  tier: 1 | 2 | 3 | 4 | 0;
  effectiveScope: "LOCAL" | "REGIONAL" | "NATIONAL" | "UNCERTAIN";
  geoRank: number;
  reason: {
    signalType: "GEOGRAPHIC_RELEVANCE";
    code: string;
    label: string;
    detail: string;
  } | null;
}

/**
 * Deterministic, global 4-tier city location-relevance classifier:
 * - Tier 1 (LOCAL, rank 4): Normalized exact city / alias match (structured or verified headline locus).
 * - Tier 2 (LOCAL, rank 3): Metro/nearby locality within metroRadiusKm (default 45 km) with LOCAL coordinates.
 * - Tier 3 (REGIONAL, excluded): Same state/province alone NEVER qualifies as city-local news.
 * - Tier 4 (NATIONAL, rank 1): Included ONLY when headline has a verified meaningful connection to target city.
 * - Unknown / Low Confidence / Other City / Publisher HQ Only: Strictly excluded (tier 0).
 */
export function classifyCityArticleRelevance(params: {
  articleCity?: string | null;
  resolvedCity?: string | null;
  stateProvince?: string | null;
  country?: string | null;
  countryCode?: string | null;
  title?: string | null;
  geographicScope?: string | null;
  geographicConfidence?: number | null;
  articleLat?: number | null;
  articleLon?: number | null;
  distanceMeters?: number | null;
  targetCity: string;
  targetRegion?: string | null;
  targetCountryName?: string | null;
  targetCountryCode?: string | null;
  targetLat?: number | null;
  targetLon?: number | null;
  metroRadiusKm?: number;
}): CityArticleRelevanceResult {
  const targetCityNorm = normalizeGeoText(params.targetCity);
  if (!targetCityNorm) {
    return { includeInCityFeed: false, tier: 0, effectiveScope: "UNCERTAIN", geoRank: 0, reason: null };
  }

  const targetAliases = getCityAliases(params.targetCity);
  const metroKm = params.metroRadiusKm ?? 45;
  const rawScopeUpper = (params.geographicScope || "").toUpperCase();
  const lowConfidence =
    params.geographicConfidence != null && params.geographicConfidence < 0.5;

  const articleCountryCodeUpper = params.countryCode?.trim().toUpperCase() || null;
  const targetCountryCodeUpper = params.targetCountryCode?.trim().toUpperCase() || null;
  const countryConflict = Boolean(
    targetCountryCodeUpper &&
      articleCountryCodeUpper &&
      articleCountryCodeUpper !== targetCountryCodeUpper
  );

  const rawCity = params.articleCity?.trim() || params.resolvedCity?.trim() || "";
  const rawCityNorm = normalizeGeoText(rawCity);
  const headline = params.title?.trim() || "";
  const headlineNorm = normalizeGeoText(headline);

  // Check if structured city field matches target city using normalized exact equality or same alias group
  const structuredCityMatchesTarget =
    !countryConflict &&
    rawCityNorm !== "" &&
    (targetAliases.includes(rawCityNorm) ||
      getCityAliases(rawCityNorm).some((a) => targetAliases.includes(a)));

  const hasExplicitDifferentStructuredCity = rawCityNorm !== "" && !structuredCityMatchesTarget;

  // Check headline mention strictly in article headline (never casual body/summary text)
  const headlineCityMention =
    headlineNorm !== "" && targetAliases.some((alias) => containsWord(headlineNorm, alias));

  // Count distinct known cities mentioned in headline to spot national multi-city roundups
  let distinctHeadlineCities = 0;
  if (headlineNorm !== "") {
    const matchedGroups = new Set<string>();
    for (const cityEntry of KNOWN_CITIES) {
      const canonicalNorm = normalizeGeoText(cityEntry.name);
      const groupAliases = getCityAliases(canonicalNorm);
      if (groupAliases.some((a) => containsWord(headlineNorm, a))) {
        matchedGroups.add(canonicalNorm);
      }
    }
    distinctHeadlineCities = matchedGroups.size;
  }

  const hasNationalPolicyToken =
    headlineNorm !== "" &&
    NATIONAL_POLICY_HEADLINE_TOKENS.some((tok) => containsWord(headlineNorm, tok));
  const hasCivicToken =
    headlineNorm !== "" &&
    LOCAL_CIVIC_HEADLINE_TOKENS.some((tok) => containsWord(headlineNorm, tok));

  const isDatelineNational =
    headlineNorm !== "" &&
    hasNationalPolicyToken &&
    !hasCivicToken &&
    targetAliases.some(
      (alias) =>
        headlineNorm.startsWith(`${alias}:`) ||
        headlineNorm.startsWith(`${alias} -`) ||
        headlineNorm.startsWith(`${alias} (`)
    );

  // Compute true metro distance (km) when coordinates are valid and not marked as state/country centroids
  let metroDistanceKm: number | null = null;
  if (params.distanceMeters != null && Number.isFinite(params.distanceMeters)) {
    metroDistanceKm = params.distanceMeters / 1000.0;
  } else if (
    isValidCoordinatePair(params.targetLat, params.targetLon) &&
    isValidCoordinatePair(params.articleLat, params.articleLon)
  ) {
    metroDistanceKm = haversineKm(
      params.targetLat!,
      params.targetLon!,
      params.articleLat!,
      params.articleLon!
    );
  } else if (
    isValidCoordinatePair(params.targetLat, params.targetLon) &&
    rawCityNorm !== ""
  ) {
    const knownOther = lookupKnownCity(rawCityNorm);
    if (knownOther && (!articleCountryCodeUpper || articleCountryCodeUpper === knownOther.countryCode)) {
      metroDistanceKm = haversineKm(
        params.targetLat!,
        params.targetLon!,
        knownOther.lat,
        knownOther.lon
      );
    }
  }

  if (countryConflict) {
    return { includeInCityFeed: false, tier: 0, effectiveScope: "UNCERTAIN", geoRank: 0, reason: null };
  }

  // Tier 1: Exact normalized structured city match
  if (structuredCityMatchesTarget) {
    if (isDatelineNational || rawScopeUpper === "NATIONAL" && hasNationalPolicyToken && !hasCivicToken) {
      return {
        includeInCityFeed: true,
        tier: 4,
        effectiveScope: "NATIONAL",
        geoRank: 1,
        reason: {
          signalType: "GEOGRAPHIC_RELEVANCE",
          code: "NATIONAL_CITY_IMPACT",
          label: `National news connected to ${params.targetCity}`,
          detail: "National-scope reporting that directly impacts or references the selected city.",
        },
      };
    }
    return {
      includeInCityFeed: true,
      tier: 1,
      effectiveScope: "LOCAL",
      geoRank: 4,
      reason: {
        signalType: "GEOGRAPHIC_RELEVANCE",
        code: "EXACT_CITY_MATCH",
        label: `Local to ${params.targetCity}`,
        detail: "Verified exact city match via normalized city metadata.",
      },
    };
  }

  // Explicitly tagged different city (e.g. Delhi / Lucknow when Mumbai / Bhopal is selected)
  if (hasExplicitDifferentStructuredCity) {
    // Tier 2 exception ONLY for genuine nearby metro localities within boundary (e.g. Navi Mumbai/Thane -> Mumbai)
    if (
      metroDistanceKm != null &&
      metroDistanceKm <= metroKm &&
      rawScopeUpper !== "REGIONAL" &&
      rawScopeUpper !== "NATIONAL"
    ) {
      return {
        includeInCityFeed: true,
        tier: 2,
        effectiveScope: "LOCAL",
        geoRank: 3,
        reason: {
          signalType: "GEOGRAPHIC_RELEVANCE",
          code: "METRO_AREA_LOCALITY",
          label: `Metro area (${Math.round(metroDistanceKm)} km)`,
          detail: `${rawCity} lies within the ${params.targetCity} metro boundary.`,
        },
      };
    }

    // Tier 4 exception ONLY if headline itself establishes direct connection (e.g. "Mumbai-Ahmedabad rail")
    if (headlineCityMention && distinctHeadlineCities <= 2) {
      return {
        includeInCityFeed: true,
        tier: 4,
        effectiveScope: "NATIONAL",
        geoRank: 1,
        reason: {
          signalType: "GEOGRAPHIC_RELEVANCE",
          code: "VERIFIED_CITY_CONNECTION",
          label: `Connected to ${params.targetCity}`,
          detail: `Primary location is ${rawCity}, with verified direct reference in the headline.`,
        },
      };
    }

    return { includeInCityFeed: false, tier: 0, effectiveScope: "UNCERTAIN", geoRank: 0, reason: null };
  }

  // No structured city: reject low-confidence geography unless headline clearly names the target city unambiguously
  if (lowConfidence && !headlineCityMention) {
    return { includeInCityFeed: false, tier: 0, effectiveScope: "UNCERTAIN", geoRank: 0, reason: null };
  }

  if (headlineCityMention) {
    if (distinctHeadlineCities >= 3) {
      // Multi-city national roundup: never label LOCAL; include only if strictly <= 2 or exclude generic roundup
      return { includeInCityFeed: false, tier: 4, effectiveScope: "NATIONAL", geoRank: 0, reason: null };
    }
    if (rawScopeUpper === "NATIONAL" || hasNationalPolicyToken || isDatelineNational) {
      return {
        includeInCityFeed: true,
        tier: 4,
        effectiveScope: "NATIONAL",
        geoRank: 1,
        reason: {
          signalType: "GEOGRAPHIC_RELEVANCE",
          code: "NATIONAL_CITY_IMPACT",
          label: `National news connected to ${params.targetCity}`,
          detail: "National-scope story with direct impact/reference in headline.",
        },
      };
    }
    return {
      includeInCityFeed: true,
      tier: 1,
      effectiveScope: "LOCAL",
      geoRank: 4,
      reason: {
        signalType: "GEOGRAPHIC_RELEVANCE",
        code: "HEADLINE_CITY_MATCH",
        label: `Local to ${params.targetCity}`,
        detail: "Headline directly identifies the selected city.",
      },
    };
  }

  // Tier 2 coordinate proximity ONLY for LOCAL-precision coordinates (never REGIONAL state or NATIONAL centroids)
  if (
    !lowConfidence &&
    rawScopeUpper !== "REGIONAL" &&
    rawScopeUpper !== "NATIONAL" &&
    metroDistanceKm != null &&
    metroDistanceKm <= metroKm
  ) {
    return {
      includeInCityFeed: true,
      tier: 2,
      effectiveScope: "LOCAL",
      geoRank: 3,
      reason: {
        signalType: "GEOGRAPHIC_RELEVANCE",
        code: "METRO_COORDINATE_PROXIMITY",
        label: `Nearby locality (${Math.round(metroDistanceKm)} km)`,
        detail: `Verified local coordinates within ${metroKm} km of ${params.targetCity}.`,
      },
    };
  }

  // Tier 3: Same state/province alone MUST NOT qualify as city-local news
  const regionNorm = normalizeGeoText(params.targetRegion);
  const artStateNorm = normalizeGeoText(params.stateProvince);
  if (
    regionNorm !== "" &&
    regionNorm !== targetCityNorm &&
    ((artStateNorm !== "" && (artStateNorm === regionNorm || containsWord(artStateNorm, regionNorm))) ||
      (headlineNorm !== "" && containsWord(headlineNorm, regionNorm)))
  ) {
    return { includeInCityFeed: false, tier: 3, effectiveScope: "REGIONAL", geoRank: 0, reason: null };
  }

  // Tier 4 without verified city connection: excluded from city feed
  const countryMatch =
    (targetCountryCodeUpper != null &&
      articleCountryCodeUpper != null &&
      articleCountryCodeUpper === targetCountryCodeUpper) ||
    (params.targetCountryName != null &&
      params.country != null &&
      normalizeGeoText(params.country) === normalizeGeoText(params.targetCountryName));

  if (countryMatch) {
    return { includeInCityFeed: false, tier: 4, effectiveScope: "NATIONAL", geoRank: 0, reason: null };
  }

  return { includeInCityFeed: false, tier: 0, effectiveScope: "UNCERTAIN", geoRank: 0, reason: null };
}

function mapAndRankRows(
  rows: ProcessedArticleRow[],
  options: {
    sortBy: "ranked" | "latest";
    mode: string;
    deduplicate: boolean;
    personalized: boolean;
    interests: string[];
    categories: string[];
    countries: string[];
    regions: string[];
    cities: string[];
    explicitTopicCanonical: string | null;
    breakingOnly: boolean;
    developingOnly: boolean;
    minCorroborationCount: number;
    targetCity?: string | null;
    targetRegion?: string | null;
    targetCountryName?: string | null;
    targetCountryCode?: string | null;
    targetLat?: number | null;
    targetLon?: number | null;
    metroRadiusKm?: number;
    contextLat?: number | null;
    contextLon?: number | null;
    nowMs: number;
  }
): {
  items: PersonalizedArticleDto[];
  deduplicatedCount: number;
  personalizationApplied: boolean;
} {
  // Filter rows in TS for strict category non-leakage & optional quality thresholds
  const filteredRows = rows.filter((row) => {
    const secondaryCats = extractSecondaryCategories(row.matched_categories, row.primary_category);
    if (options.explicitTopicCanonical) {
      if (!matchesCategoryStrict(row, secondaryCats, options.explicitTopicCanonical)) {
        return false;
      }
    }
    if (options.breakingOnly) {
      return false; // First-party read-only feed preserves strict factual threshold without fabricated breaking labels
    }
    if (options.developingOnly && (row.syndicated_source_count ?? 1) < 2) {
      return false;
    }
    return true;
  });

  // Sort deterministically before deduplicating so higher reliability / non-syndicated originals become representatives
  const preOrdered = [...filteredRows].sort((a, b) => {
    const synA = a.is_syndicated ? 1 : 0;
    const synB = b.is_syndicated ? 1 : 0;
    if (synA !== synB) return synA - synB;
    const relA = a.publisher_trust_score ?? 0.6;
    const relB = b.publisher_trust_score ?? 0.6;
    if (relA !== relB) return relB - relA;
    const tA = toTimestampMs(a.normalized_published_at);
    const tB = toTimestampMs(b.normalized_published_at);
    return tB - tA;
  });

  interface RepEntry {
    row: ProcessedArticleRow;
    tokens: Set<string>;
    domains: string[];
    collapsed: number;
    independentDomains: Set<string>;
  }

  const reps: RepEntry[] = [];
  const seenUrls = new Set<string>();
  const seenSyndication = new Map<string, number>();
  let deduplicatedCount = 0;

  if (options.deduplicate) {
    for (const row of preOrdered) {
      const normUrl = normalizeUrlForDedup(row.canonical_url);
      if (normUrl && seenUrls.has(normUrl)) {
        deduplicatedCount++;
        continue;
      }
      if (normUrl) seenUrls.add(normUrl);

      let matchIdx: number | undefined;
      if (row.syndication_cluster_id) {
        matchIdx = seenSyndication.get(row.syndication_cluster_id);
      }
      const tokens = extractSignificantTokens(row.title);
      if (matchIdx === undefined) {
        for (let i = 0; i < reps.length; i++) {
          const repCandidate = reps[i];
          if (repCandidate && areHeadlinesSimilar(tokens, repCandidate.tokens)) {
            matchIdx = i;
            break;
          }
        }
      }

      const domain = row.publisher_domain || "news";
      const matchedRep = matchIdx !== undefined ? reps[matchIdx] : undefined;
      if (matchedRep) {
        if (!matchedRep.domains.includes(domain)) matchedRep.domains.push(domain);
        if (!row.is_syndicated && !isKnownWireHeadline(row.title)) {
          matchedRep.independentDomains.add(domain);
        }
        matchedRep.collapsed++;
        deduplicatedCount++;
      } else {
        const newIdx = reps.length;
        const ind = new Set<string>();
        if (!row.is_syndicated && !isKnownWireHeadline(row.title)) {
          ind.add(domain);
        }
        reps.push({
          row,
          tokens,
          domains: [domain],
          collapsed: 1,
          independentDomains: ind,
        });
        if (row.syndication_cluster_id) {
          seenSyndication.set(row.syndication_cluster_id, newIdx);
        }
      }
    }
  } else {
    for (const row of preOrdered) {
      const domain = row.publisher_domain || "news";
      reps.push({
        row,
        tokens: extractSignificantTokens(row.title),
        domains: [domain],
        collapsed: 1,
        independentDomains: new Set([domain]),
      });
    }
  }

  const isLatest = options.sortBy === "latest" || options.mode === "latest";
  const hasPrefs =
    options.interests.length > 0 ||
    options.categories.length > 0 ||
    options.countries.length > 0 ||
    options.regions.length > 0 ||
    options.cities.length > 0 ||
    isValidCoordinatePair(options.contextLat, options.contextLon);
  const personalizationApplied = options.personalized && hasPrefs && !isLatest;

  const scored: Array<{ dto: PersonalizedArticleDto; geoRank: number; pubMs: number }> = [];

  for (const rep of reps) {
    const r = rep.row;
    const domain = r.publisher_domain || "news";
    const pubName = r.publisher_name || domain;
    const sourceName = r.source_name || pubName;
    const provider = r.source_type === "PERMITTED_HTML" ? "earthpulse-crawler" : "earthpulse-rss";
    const pubIso = toIsoStringOrNull(r.normalized_published_at);
    const pubMs = toTimestampMs(r.normalized_published_at);
    const collectedIso = toIsoStringOrNull(r.collected_at ?? r.created_at);
    const reliability = round2((r.publisher_trust_score ?? 0.6) * 100);
    const primaryCat = r.primary_category || "GENERAL_NEWS";
    const primaryCatDisplayName = getCategoryDisplayName(primaryCat);
    const secondaryCats = extractSecondaryCategories(r.matched_categories, primaryCat);
    // Strict provenance rule: publisher_country_code belongs to publisher HQ, never article geography
    const countryCode = r.country_code || null;

    const pureWire = r.is_syndicated || isKnownWireHeadline(r.title);
    const corrCount = pureWire ? 1 : Math.max(1, rep.independentDomains.size);
    const corrStrength =
      corrCount >= 8
        ? "HIGHLY_CORROBORATED"
        : corrCount >= 5
          ? "STRONG"
          : corrCount >= 3
            ? "MODERATE"
            : corrCount >= 2
              ? "DEVELOPING"
              : "SINGLE_SOURCE";

    if (options.minCorroborationCount > 0 && corrCount < options.minCorroborationCount) {
      continue;
    }

    const resolvedGeo = resolveVerifiedArticleLocation({
      city: r.city,
      stateProvince: r.state_province,
      country: r.country,
      countryCode,
      title: r.title,
      latitude: r.latitude,
      longitude: r.longitude,
      geographicScope: r.geographic_scope,
      geographicConfidence: r.geographic_confidence,
    });
    const validArtLat = resolvedGeo.latitude;
    const validArtLon = resolvedGeo.longitude;
    const effectiveCity = resolvedGeo.city;
    const locationPrecision = resolvedGeo.locationPrecision;

    // Evaluate strict global city-relevance rules when serving a selected city feed
    let effectiveGeoScope = r.geographic_scope || "UNCERTAIN";
    let geoRank = 0;
    let cityRelevanceReason: PersonalizedArticleDto["relevanceReasons"][number] | null = null;

    if (options.targetCity) {
      const cityEval = classifyCityArticleRelevance({
        articleCity: r.city,
        resolvedCity: effectiveCity,
        stateProvince: r.state_province,
        country: r.country,
        countryCode,
        title: r.title,
        geographicScope: r.geographic_scope,
        geographicConfidence: r.geographic_confidence,
        articleLat: validArtLat,
        articleLon: validArtLon,
        distanceMeters: r.distance_meters,
        targetCity: options.targetCity,
        targetRegion: options.targetRegion,
        targetCountryName: options.targetCountryName,
        targetCountryCode: options.targetCountryCode,
        targetLat: options.targetLat,
        targetLon: options.targetLon,
        metroRadiusKm: options.metroRadiusKm ?? 45,
      });
      if (!cityEval.includeInCityFeed) {
        continue;
      }
      effectiveGeoScope = cityEval.effectiveScope;
      geoRank = cityEval.geoRank;
      cityRelevanceReason = cityEval.reason;
    }

    const factualScore = computeFactualScore(pubMs, corrCount, reliability, options.nowMs);
    let personalizationBoost = 0;
    const matchedInterests: string[] = [];
    const matchedCategories: string[] = [];
    const matchedRegions: string[] = [];
    const relevanceReasons: PersonalizedArticleDto["relevanceReasons"] = [];
    if (cityRelevanceReason) {
      relevanceReasons.push(cityRelevanceReason);
    }

    if (personalizationApplied) {
      const searchText = `${r.title || ""} ${r.summary || ""}`.toLowerCase();
      const artCatCanon = canonicalizeCategoryToken(primaryCat);
      const matchedDomains = new Set<string>();

      for (const rawInt of options.interests) {
        const up = rawInt.toUpperCase();
        const mappedCat = TOPIC_TO_PROCESSING_MAP[up] ?? canonicalizeCategoryToken(up);
        const catDef = PROCESSING_CATEGORIES.find((c) => c.id === mappedCat);
        const catMatch =
          (artCatCanon != null && artCatCanon === mappedCat) ||
          secondaryCats.some((sc) => canonicalizeCategoryToken(sc) === mappedCat);
        const kwMatch = catDef ? catDef.keywords.some((kw) => searchText.includes(kw)) : false;

        if (catMatch || kwMatch) {
          matchedInterests.push(up);
          if (mappedCat) matchedDomains.add(mappedCat);
          relevanceReasons.push({
            signalType: "PERSONALIZATION",
            code: "TOPIC_MATCH",
            label: `Matches topic: ${catDef?.displayName ?? up}`,
            detail: "Aligns with your selected topic preferences.",
          });
        }
      }

      for (const rawCat of options.categories) {
        const canon = canonicalizeCategoryToken(rawCat);
        if (!canon) continue;
        const catMatch =
          artCatCanon === canon || secondaryCats.some((sc) => canonicalizeCategoryToken(sc) === canon);
        if (catMatch) {
          matchedCategories.push(canon);
          matchedDomains.add(canon);
          relevanceReasons.push({
            signalType: "PERSONALIZATION",
            code: "CATEGORY_MATCH",
            label: `Preferred category: ${getCategoryDisplayName(canon)}`,
            detail: `Categorized under ${getCategoryDisplayName(canon)}.`,
          });
        }
      }

      if (matchedDomains.size > 0) {
        personalizationBoost += matchedDomains.size >= 2 ? 0.15 : 0.12;
      }

      for (const prefCity of options.cities) {
        const aliases = getCityAliases(prefCity);
        if (
          aliases.some(
            (a) =>
              (r.city && r.city.toLowerCase().includes(a)) || containsWord(searchText, a)
          )
        ) {
          matchedRegions.push(prefCity);
          personalizationBoost += 0.14;
          relevanceReasons.push({
            signalType: "PERSONALIZATION",
            code: "CITY_MATCH",
            label: `Relevant to ${prefCity}`,
            detail: `Story references ${prefCity}.`,
          });
          break;
        }
      }

      for (const prefRegion of options.regions) {
        if (
          (r.state_province && r.state_province.toLowerCase().includes(prefRegion.toLowerCase())) ||
          containsWord(searchText, prefRegion)
        ) {
          if (!matchedRegions.includes(prefRegion)) matchedRegions.push(prefRegion);
          personalizationBoost += 0.11;
          break;
        }
      }

      for (const prefCountry of options.countries) {
        const def = resolveRegisteredCountry(prefCountry);
        const code = def?.code ?? prefCountry.toUpperCase();
        if (
          matchesArticleCountry(r, code, def?.name, def?.subjectTokens ?? [])
        ) {
          if (!matchedRegions.includes(code)) matchedRegions.push(code);
          personalizationBoost += 0.08;
          break;
        }
      }

      if (
        isValidCoordinatePair(options.contextLat, options.contextLon) &&
        isValidCoordinatePair(validArtLat, validArtLon)
      ) {
        const dist = haversineKm(options.contextLat!, options.contextLon!, validArtLat!, validArtLon!);
        if (dist <= 250) {
          personalizationBoost += 0.06;
          relevanceReasons.push({
            signalType: "PERSONALIZATION",
            code: "LOCAL_GEO_CONTEXT",
            label: "Near active map view",
            detail: `Geotagged ${Math.round(dist)} km from active focus.`,
          });
        }
      }
    }

    if (corrCount >= 2) {
      relevanceReasons.push({
        signalType: "FACTUAL_INTELLIGENCE",
        code: "MULTI_SOURCE_CORROBORATION",
        label: `Covered by ${corrCount} independent publishers`,
        detail: "Verified multi-publisher reporting within collection archive.",
      });
    }

    const cleanBoost = round2(personalizationBoost);
    const personalizedScore = round2(factualScore + cleanBoost);

    scored.push({
      geoRank,
      pubMs,
      dto: {
        id: r.id,
        title: r.title,
        summary: r.summary,
        canonicalUrl: r.canonical_url,
        publisherDomain: domain,
        publisherName: pubName,
        provider,
        publishedAt: pubIso,
        publishedAtConfidence: r.published_at_confidence || "EXACT",
        collectedAt: collectedIso,
        sourceName,
        language: r.language || "en",
        primaryCategory: primaryCat,
        primaryCategoryDisplayName: primaryCatDisplayName,
        country: r.country,
        countryCode,
        stateProvince: r.state_province,
        city: effectiveCity,
        latitude: validArtLat,
        longitude: validArtLon,
        locationPrecision,
        geographicScope: effectiveGeoScope,
        corroborationCount: corrCount,
        corroborationStrength: corrStrength,
        publisherReliabilityScore: reliability,
        breakingNewsState: "NORMAL",
        isBreaking: false,
        clusterId: null,
        clusterTitle: null,
        clusterEvolutionState: null,
        eventImpactScore: null,
        correlatedEvent: null,
        deduplicatedWireCount: rep.collapsed,
        relatedPublisherDomains: rep.domains,
        factualScore,
        personalizationBoost: cleanBoost,
        personalizedScore,
        matchedInterests,
        matchedCategories,
        matchedRegions,
        relevanceReasons,
      },
    });
  }

  scored.sort((a, b) => {
    if (options.targetCity && a.geoRank !== b.geoRank) {
      return b.geoRank - a.geoRank;
    }
    if (isLatest) {
      return b.pubMs - a.pubMs;
    }
    if (b.dto.personalizedScore !== a.dto.personalizedScore) {
      return b.dto.personalizedScore - a.dto.personalizedScore;
    }
    if (b.dto.factualScore !== a.dto.factualScore) {
      return b.dto.factualScore - a.dto.factualScore;
    }
    return b.pubMs - a.pubMs;
  });

  return {
    items: scored.map((s) => s.dto),
    deduplicatedCount,
    personalizationApplied,
  };
}

function paginateItems<T>(
  items: T[],
  page: number,
  size: number
): {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  isFirst: boolean;
  isLast: boolean;
} {
  const totalElements = items.length;
  const totalPages = size > 0 ? Math.ceil(totalElements / size) : 0;
  const from = Math.min(page * size, totalElements);
  const to = Math.min(from + size, totalElements);
  return {
    content: items.slice(from, to),
    page,
    size,
    totalElements,
    totalPages,
    isFirst: page === 0,
    isLast: totalPages === 0 || page + 1 >= totalPages,
  };
}

/**
 * Executes Global / Country / Category / Search feed directly against Neon PostgreSQL.
 * Cache policy:
 *  - Shared in-process + CDN cache ONLY for unpersonalized public queries (exact filter key).
 *  - `Cache-Control: private, no-store` for personalized responses.
 */
export async function queryFirstPartyFeed(
  req: PersonalizedDiscoveryRequest = {}
): Promise<ServerFeedExecutionResult> {
  const nowMs = Date.now();
  const timeRange = sanitizeTimeRange(req.timeRange ?? req.timespan, "30d");
  const mode = sanitizeMode(req.mode);
  const sortBy: "ranked" | "latest" =
    req.sortBy?.toLowerCase() === "latest" || mode === "latest" ? "latest" : "ranked";
  const selection = sanitizeSelection(req.selection);
  const page = Math.max(0, Math.floor(req.page ?? 0));
  const size = Math.min(250, Math.max(1, Math.floor(req.size ?? 20)));
  const deduplicate = req.deduplicate !== false;
  const breakingOnly = req.breakingOnly === true;
  const developingOnly = req.developingOnly === true;

  const interests = sanitizeStringList(req.interests);
  const categories = sanitizeStringList(req.categories);
  const countries = sanitizeStringList(req.countries);
  const regions = sanitizeStringList(req.regions);
  const cities = sanitizeStringList(req.cities);
  const warnings: string[] = [];

  // Country filter validation
  let safeCountryCode: string | null = null;
  let safeCountryName: string | null = null;
  let subjectTokens: string[] = [];
  if (req.country && req.country.trim()) {
    const resolved = resolveRegisteredCountry(req.country);
    if (!resolved) {
      const emptyStatus = (await getServerCollectionStatus()).status;
      return {
        httpStatus: 400,
        cacheControl: "no-store",
        isPersonalized: false,
        cacheHit: false,
        queriesExecuted: 1,
        response: {
          status: "INVALID_FILTER",
          sourceAttribution: ATTRIBUTION_FIRST_PARTY,
          mode,
          sortBy,
          timeRange,
          personalizationApplied: false,
          chronologicalOrderPreserved: sortBy === "latest",
          page,
          size,
          totalElements: 0,
          totalPages: 0,
          isFirst: true,
          isLast: true,
          deduplicatedCount: 0,
          items: [],
          collectionStatus: emptyStatus,
          validationWarnings: [`Unrecognized country filter: ${req.country.trim()}`],
          factualIntegrityNotice: DEFAULT_INTEGRITY_NOTICE,
          generatedAt: new Date(nowMs).toISOString(),
        },
      };
    }
    safeCountryCode = resolved.code;
    safeCountryName = resolved.name;
    subjectTokens = resolved.subjectTokens;
  }

  let validContextLat: number | null = null;
  let validContextLon: number | null = null;
  if (isValidCoordinatePair(req.contextLat, req.contextLon)) {
    validContextLat = req.contextLat;
    validContextLon = req.contextLon ?? null;
  } else if (req.contextLat != null || req.contextLon != null) {
    warnings.push("Ignored invalid or Null Island context coordinates.");
  }

  const rawTopic = (req.topic && req.topic.trim()) || (req.category && req.category.trim()) || null;
  const canonicalCategory = canonicalizeCategoryToken(rawTopic);
  const searchQuery = req.q && req.q.trim() ? req.q.trim() : null;

  let minCorrCount = 0;
  if (req.minCorroboration && req.minCorroboration.trim()) {
    const map: Record<string, number> = {
      HIGHLY_CORROBORATED: 8,
      STRONG: 5,
      MODERATE: 3,
      DEVELOPING: 2,
      SINGLE_SOURCE: 1,
    };
    minCorrCount = map[req.minCorroboration.trim().toUpperCase()] ?? 0;
  }

  const isPersonalizedReq = hasUserPersonalizationContext({
    personalized: req.personalized,
    interests,
    categories,
    countries,
    regions,
    cities,
    contextLat: validContextLat,
    contextLon: validContextLon,
  });

  const publicCacheKey = !isPersonalizedReq
    ? buildPublicCacheKey({
        route: "feed",
        country: safeCountryCode,
        category: canonicalCategory ?? "ALL",
        timeRange,
        q: searchQuery?.toLowerCase(),
        mode,
        sortBy,
        selection,
        minCorr: minCorrCount,
        breakingOnly,
        developingOnly,
        deduplicate,
        page,
        size,
      })
    : null;

  if (publicCacheKey) {
    const cachedEntry = getPublicFeedCache().get(publicCacheKey);
    if (cachedEntry && nowMs - cachedEntry.cachedAtMs < PUBLIC_RESPONSE_CACHE_TTL_MS) {
      const statusRes = await getServerCollectionStatus();
      if (
        cachedEntry.watermarkCount === statusRes.status.totalProcessedArticles &&
        cachedEntry.watermarkLatestProcIso === statusRes.status.lastSuccessfulProcessingAt &&
        cachedEntry.response.collectionStatus.latestArticlePublishedAt ===
          statusRes.status.latestArticlePublishedAt
      ) {
        return {
          response: cachedEntry.response,
          httpStatus: 200,
          cacheControl: PUBLIC_FEED_CACHE_CONTROL,
          isPersonalized: false,
          cacheHit: true,
          queriesExecuted: statusRes.queriesExecuted,
        };
      }
      getPublicFeedCache().delete(publicCacheKey);
    }
  }

  // Build parameterized SQL WHERE clauses
  const params: unknown[] = [];
  const clauses: string[] = ["p.is_exact_duplicate = false"];
  appendPublishedWindowClauses(timeRange, nowMs, params, clauses);

  if (safeCountryCode) {
    params.push(safeCountryCode);
    const codeIdx = params.length;
    params.push((safeCountryName || "").toLowerCase());
    const nameIdx = params.length;
    const tokenLikes = subjectTokens.map((t) => `%${escapeSqlLike(t.toLowerCase())}%`);
    params.push(tokenLikes);
    const tokensIdx = params.length;
    clauses.push(
      `(
        p.country_code = $${codeIdx}
        OR (p.country_code IS NOT NULL AND UPPER(p.country_code) = $${codeIdx})
        OR (p.country_code IS NULL AND UPPER(COALESCE(pub.country_code, '')) = $${codeIdx})
        OR (p.country_code IS NULL AND LOWER(COALESCE(p.country, '')) = $${nameIdx})
        OR (
          p.country_code IS NULL AND EXISTS (
            SELECT 1 FROM unnest($${tokensIdx}::text[]) AS _tok(pat)
            WHERE LOWER(p.title) LIKE _tok.pat ESCAPE '\\'
          )
        )
      )`
    );
  }

  let categoryOrderPrefix = "";
  let categoryOrderPrefixRanked = "";
  if (canonicalCategory) {
    params.push(canonicalCategory);
    const catIdx = params.length;
    clauses.push(
      `(
        UPPER(COALESCE(p.primary_category, '')) = $${catIdx}
        OR EXISTS (
          SELECT 1 FROM jsonb_array_elements(COALESCE(p.matched_categories, '[]'::jsonb)) elem
          WHERE UPPER(elem->>'category') = $${catIdx}
        )
        OR p.primary_category IS NULL
        OR UPPER(p.primary_category) = 'GENERAL_NEWS'
      )`
    );
    categoryOrderPrefix = `CASE WHEN UPPER(COALESCE(p.primary_category, '')) = $${catIdx} THEN 0 ELSE 1 END, `;
    categoryOrderPrefixRanked = `CASE WHEN UPPER(COALESCE(ranked.primary_category, '')) = $${catIdx} THEN 0 ELSE 1 END, `;
  }

  if (searchQuery) {
    params.push(`%${escapeSqlLike(searchQuery.toLowerCase())}%`);
    const qIdx = params.length;
    clauses.push(
      `(
        LOWER(p.title) LIKE $${qIdx} ESCAPE '\\'
        OR LOWER(COALESCE(p.summary, '')) LIKE $${qIdx} ESCAPE '\\'
        OR LOWER(COALESCE(pub.name, '')) LIKE $${qIdx} ESCAPE '\\'
        OR LOWER(COALESCE(p.country, '')) LIKE $${qIdx} ESCAPE '\\'
      )`
    );
  }

  // Keep the projected column order identical for both candidate strategies.
  const feedColumns = [
    ["id", "p.id::text"],
    ["title", "p.title"],
    ["summary", "p.summary"],
    ["canonical_url", "p.canonical_url"],
    ["publisher_domain", "pub.canonical_domain"],
    ["publisher_name", "pub.name"],
    ["publisher_country_code", "pub.country_code"],
    ["publisher_trust_score", "pub.trust_score"],
    ["source_name", "src.source_name"],
    ["source_type", "src.source_type"],
    ["collected_at", "ca.collected_at"],
    ["normalized_published_at", "p.normalized_published_at"],
    ["created_at", "p.created_at"],
    ["published_at_confidence", "p.published_at_confidence"],
    ["language", "p.language"],
    ["primary_category", "p.primary_category"],
    ["matched_categories", "p.matched_categories"],
    ["country", "p.country"],
    ["country_code", "p.country_code"],
    ["state_province", "p.state_province"],
    ["city", "p.city"],
    ["latitude", "p.latitude"],
    ["longitude", "p.longitude"],
    ["geographic_scope", "p.geographic_scope"],
    ["geographic_confidence", "p.geographic_confidence"],
    ["is_syndicated", "p.is_syndicated"],
    ["syndication_cluster_id", "p.syndication_cluster_id"],
    ["syndicated_source_count", "p.syndicated_source_count"],
  ] as const;
  const feedSelectSql = feedColumns
    .map(([name, expression]) => `${expression} AS ${name}`)
    .join(",\n      ");
  const feedOutputSql = feedColumns.map(([name]) => name).join(", ");
  const feedWhereSql = clauses.join(" AND ");

  // Default selection preserves the legacy latest-first candidate window (same
  // columns, joins, WHERE clauses, ordering, and LIMIT 500).
  // geo_balanced (opt-in globe selection) keeps the newest global slice plus a
  // recency-ranked slice per country so older international stories stay eligible.
  const sql =
    selection === "geo_balanced"
      ? `
    WITH base AS (
      SELECT
        ${feedSelectSql}
      FROM processed_articles p
      LEFT JOIN news_publishers pub ON pub.id = p.publisher_id
      LEFT JOIN publisher_sources src ON src.id = p.source_id
      LEFT JOIN collected_articles ca ON ca.id = p.collected_article_id
      WHERE ${feedWhereSql}
    ),
    ranked AS (
      SELECT
        base.*,
        ROW_NUMBER() OVER (
          ORDER BY base.normalized_published_at DESC
        ) AS rn_global,
        ROW_NUMBER() OVER (
          PARTITION BY base.country_code
          ORDER BY base.normalized_published_at DESC
        ) AS rn_country
      FROM base
    )
    SELECT ${feedOutputSql}
    FROM ranked
    WHERE ranked.rn_global <= 200
       OR (ranked.country_code IS NOT NULL AND ranked.rn_country <= 25)
    ORDER BY ${categoryOrderPrefixRanked}ranked.normalized_published_at DESC
    LIMIT 1000`
      : `
    SELECT
      ${feedSelectSql}
    FROM processed_articles p
    LEFT JOIN news_publishers pub ON pub.id = p.publisher_id
    LEFT JOIN publisher_sources src ON src.id = p.source_id
    LEFT JOIN collected_articles ca ON ca.id = p.collected_article_id
    WHERE ${feedWhereSql}
    ORDER BY ${categoryOrderPrefix}p.normalized_published_at DESC
    LIMIT 500`;

  const [feedRowsResult, statusRes] = await Promise.all([
    queryNeon<ProcessedArticleRow>(sql, params),
    getServerCollectionStatus(),
  ]);

  const queriesExecuted = 1 + statusRes.queriesExecuted;

  const ranked = mapAndRankRows(feedRowsResult.rows, {
    sortBy,
    mode,
    deduplicate,
    personalized: isPersonalizedReq && req.personalized !== false,
    interests,
    categories,
    countries,
    regions,
    cities,
    explicitTopicCanonical: canonicalCategory,
    breakingOnly,
    developingOnly,
    minCorroborationCount: minCorrCount,
    contextLat: validContextLat,
    contextLon: validContextLon,
    nowMs,
  });

  const paged = paginateItems(ranked.items, page, size);
  let feedStatus = paged.content.length === 0 ? "EMPTY" : "OK";
  if (feedStatus === "EMPTY" && statusRes.status.totalProcessedArticles > 0) {
    feedStatus = "NO_MATCHES";
  }

  const response: FirstPartyFeedResponse = {
    status: feedStatus,
    sourceAttribution: ATTRIBUTION_FIRST_PARTY,
    mode,
    sortBy,
    timeRange,
    personalizationApplied: ranked.personalizationApplied,
    chronologicalOrderPreserved: sortBy === "latest",
    page: paged.page,
    size: paged.size,
    totalElements: paged.totalElements,
    totalPages: paged.totalPages,
    isFirst: paged.isFirst,
    isLast: paged.isLast,
    deduplicatedCount: ranked.deduplicatedCount,
    items: paged.content,
    collectionStatus: statusRes.status,
    validationWarnings: warnings,
    factualIntegrityNotice: DEFAULT_INTEGRITY_NOTICE,
    generatedAt: new Date(nowMs).toISOString(),
  };

  if (publicCacheKey) {
    const cache = getPublicFeedCache();
    if (cache.size >= PUBLIC_CACHE_MAX_ENTRIES) {
      const oldestKey = cache.keys().next().value;
      if (oldestKey) cache.delete(oldestKey);
    }
    cache.set(publicCacheKey, {
      response,
      cachedAtMs: nowMs,
      watermarkCount: statusRes.status.totalProcessedArticles,
      watermarkLatestProcIso: statusRes.status.lastSuccessfulProcessingAt,
    });
  }

  return {
    response,
    httpStatus: 200,
    cacheControl: isPersonalizedReq
      ? "private, no-store, max-age=0"
      : PUBLIC_FEED_CACHE_CONTROL,
    isPersonalized: isPersonalizedReq,
    cacheHit: false,
    queriesExecuted,
  };
}

/**
 * Executes City/Location News feed directly against Neon PostgreSQL + PostGIS.
 * Validates coordinates (rejects invalid / Null Island 0,0), supports LOCAL > REGIONAL > NATIONAL ranking,
 * and never triggers GDELT or live crawlers.
 */
export async function queryFirstPartyLocationFeed(
  paramsInput: LocationFeedRequestParams
): Promise<ServerFeedExecutionResult> {
  const nowMs = Date.now();
  const timeRange = sanitizeTimeRange(paramsInput.timeRange ?? "48h", "48h");
  const page = Math.max(0, Math.floor(paramsInput.page ?? 0));
  const size = Math.min(100, Math.max(1, Math.floor(paramsInput.size ?? 30)));
  const interests = sanitizeStringList(paramsInput.interests);
  const warnings: string[] = [];

  if (!paramsInput.city || !paramsInput.city.trim()) {
    const statusRes = await getServerCollectionStatus();
    return {
      httpStatus: 400,
      cacheControl: "no-store",
      isPersonalized: false,
      cacheHit: false,
      queriesExecuted: statusRes.queriesExecuted,
      response: {
        status: "INVALID_FILTER",
        sourceAttribution: ATTRIBUTION_FIRST_PARTY,
        mode: "geographic",
        sortBy: "ranked",
        timeRange,
        personalizationApplied: false,
        chronologicalOrderPreserved: false,
        page,
        size,
        totalElements: 0,
        totalPages: 0,
        isFirst: true,
        isLast: true,
        deduplicatedCount: 0,
        items: [],
        collectionStatus: statusRes.status,
        validationWarnings: ["Selected location name cannot be blank."],
        factualIntegrityNotice: DEFAULT_INTEGRITY_NOTICE,
        generatedAt: new Date(nowMs).toISOString(),
      },
    };
  }

  const cleanCity = paramsInput.city.trim();
  const cleanRegion = paramsInput.region?.trim() || null;

  // Flexible country resolution
  const regCountry =
    resolveRegisteredCountry(paramsInput.countryCode) ??
    resolveRegisteredCountry(paramsInput.country) ??
    null;
  const knownCityEntry = lookupKnownCity(cleanCity);

  const resolvedCountryCode =
    regCountry?.code ??
    (paramsInput.countryCode && paramsInput.countryCode.trim().length === 2
      ? paramsInput.countryCode.trim().toUpperCase()
      : knownCityEntry?.countryCode ?? null);

  const resolvedCountryName =
    paramsInput.country?.trim() || regCountry?.name || knownCityEntry?.country || null;

  // Validate coordinates, reject Null Island / invalid coords, fallback to verified city centroid
  let validLat: number | null = null;
  let validLon: number | null = null;
  if (isValidCoordinatePair(paramsInput.lat, paramsInput.lon)) {
    validLat = paramsInput.lat;
    validLon = paramsInput.lon ?? null;
  } else if (paramsInput.lat != null || paramsInput.lon != null) {
    warnings.push("Ignored invalid or Null Island location coordinates.");
  }

  if (validLat == null || validLon == null) {
    if (knownCityEntry && isValidCoordinatePair(knownCityEntry.lat, knownCityEntry.lon)) {
      validLat = knownCityEntry.lat;
      validLon = knownCityEntry.lon;
    }
  }

  const rawRadius = paramsInput.radiusKm;
  const safeRadiusKm =
    rawRadius != null && Number.isFinite(rawRadius)
      ? Math.min(120, Math.max(10, rawRadius))
      : 45;

  const canonicalCategory = canonicalizeCategoryToken(paramsInput.topic);
  const isPersonalizedReq = paramsInput.personalized === true || interests.length > 0;

  const latBucket = validLat != null ? validLat.toFixed(2) : "NA";
  const lonBucket = validLon != null ? validLon.toFixed(2) : "NA";
  const publicCacheKey = !isPersonalizedReq
    ? buildPublicCacheKey({
        route: "location",
        city: cleanCity.toLowerCase(),
        region: cleanRegion?.toLowerCase() ?? "NONE",
        countryCode: resolvedCountryCode ?? resolvedCountryName ?? "ANY",
        latBucket,
        lonBucket,
        radiusKm: Math.round(safeRadiusKm),
        category: canonicalCategory ?? "ALL",
        timeRange,
        page,
        size,
      })
    : null;

  const manualRefresh = paramsInput.manualRefresh === true;

  if (!manualRefresh && publicCacheKey) {
    const cachedEntry = getPublicFeedCache().get(publicCacheKey);
    if (cachedEntry && nowMs - cachedEntry.cachedAtMs < PUBLIC_RESPONSE_CACHE_TTL_MS) {
      const statusRes = await getServerCollectionStatus();
      if (
        cachedEntry.watermarkCount === statusRes.status.totalProcessedArticles &&
        cachedEntry.watermarkLatestProcIso === statusRes.status.lastSuccessfulProcessingAt &&
        cachedEntry.response.collectionStatus.latestArticlePublishedAt ===
          statusRes.status.latestArticlePublishedAt
      ) {
        return {
          response: cachedEntry.response,
          httpStatus: 200,
          cacheControl: PUBLIC_FEED_CACHE_CONTROL,
          isPersonalized: false,
          cacheHit: true,
          queriesExecuted: statusRes.queriesExecuted,
        };
      }
      getPublicFeedCache().delete(publicCacheKey);
    }
  }

  const aliases = getCityAliases(cleanCity);
  const cleanCityNorm = normalizeGeoText(cleanCity);
  const cityColumnLikes = Array.from(
    new Set([cleanCity.toLowerCase(), cleanCityNorm, ...aliases].filter(Boolean))
  ).map((a) => `%${escapeSqlLike(a)}%`);

  // Guard short aliases (<= 3 chars like "ncr", "nyc") from substring LIKE traps like "%ncr%" matching "increase"
  const titleAliasLikes = Array.from(
    new Set([cleanCity.toLowerCase(), cleanCityNorm, ...aliases].filter((a) => a.length >= 4))
  ).map((a) => `%${escapeSqlLike(a)}%`);

  const sqlParams: unknown[] = [];
  const recencyClauses: string[] = [];
  appendPublishedWindowClauses(timeRange, nowMs, sqlParams, recencyClauses);

  sqlParams.push(cityColumnLikes);
  const cityColIdx = sqlParams.length;
  const geoMatchClauses: string[] = [
    `EXISTS (SELECT 1 FROM unnest($${cityColIdx}::text[]) AS _city(pat) WHERE LOWER(COALESCE(p.city, '')) LIKE _city.pat ESCAPE '\\')`,
  ];

  if (titleAliasLikes.length > 0) {
    sqlParams.push(titleAliasLikes);
    const titleAliasIdx = sqlParams.length;
    geoMatchClauses.push(
      `EXISTS (SELECT 1 FROM unnest($${titleAliasIdx}::text[]) AS _cityt(pat) WHERE LOWER(p.title) LIKE _cityt.pat ESCAPE '\\')`
    );
  }

  let distanceSelect = "NULL::double precision AS distance_meters";
  if (validLat != null && validLon != null) {
    sqlParams.push(validLon);
    const lonIdx = sqlParams.length;
    sqlParams.push(validLat);
    const latIdx = sqlParams.length;
    sqlParams.push(safeRadiusKm * 1000.0);
    const radIdx = sqlParams.length;

    geoMatchClauses.push(
      `(p.location IS NOT NULL AND UPPER(COALESCE(p.geographic_scope, '')) NOT IN ('REGIONAL', 'NATIONAL') AND ST_DWithin(p.location::geography, ST_SetSRID(ST_MakePoint($${lonIdx}, $${latIdx}), 4326)::geography, $${radIdx}))`
    );
    distanceSelect = `CASE WHEN p.location IS NOT NULL THEN ST_Distance(p.location::geography, ST_SetSRID(ST_MakePoint($${lonIdx}, $${latIdx}), 4326)::geography) ELSE NULL END AS distance_meters`;
  }

  const categoryClauses: string[] = [];
  if (canonicalCategory) {
    sqlParams.push(canonicalCategory);
    const catIdx = sqlParams.length;
    categoryClauses.push(
      `AND (
        UPPER(COALESCE(p.primary_category, '')) = $${catIdx}
        OR EXISTS (
          SELECT 1 FROM jsonb_array_elements(COALESCE(p.matched_categories, '[]'::jsonb)) elem
          WHERE UPPER(elem->>'category') = $${catIdx}
        )
        OR p.primary_category IS NULL
        OR UPPER(p.primary_category) = 'GENERAL_NEWS'
      )`
    );
  }

  const sql = `
    SELECT
      p.id::text AS id,
      p.title,
      p.summary,
      p.canonical_url,
      pub.canonical_domain AS publisher_domain,
      pub.name AS publisher_name,
      pub.country_code AS publisher_country_code,
      pub.trust_score AS publisher_trust_score,
      src.source_name,
      src.source_type,
      ca.collected_at,
      p.normalized_published_at,
      p.created_at,
      p.published_at_confidence,
      p.language,
      p.primary_category,
      p.matched_categories,
      p.country,
      p.country_code,
      p.state_province,
      p.city,
      p.latitude,
      p.longitude,
      p.geographic_scope,
      p.geographic_confidence,
      p.is_syndicated,
      p.syndication_cluster_id,
      p.syndicated_source_count,
      ${distanceSelect}
    FROM processed_articles p
    LEFT JOIN news_publishers pub ON pub.id = p.publisher_id
    LEFT JOIN publisher_sources src ON src.id = p.source_id
    LEFT JOIN collected_articles ca ON ca.id = p.collected_article_id
    WHERE p.is_exact_duplicate = false
      AND ${recencyClauses.join(" AND ")}
      AND (${geoMatchClauses.join(" OR ")})
      ${categoryClauses.join(" ")}
    ORDER BY p.normalized_published_at DESC
    LIMIT 350`;

  const [locationRowsResult, statusRes] = await Promise.all([
    queryNeon<ProcessedArticleRow>(sql, sqlParams),
    getServerCollectionStatus({ bypassCache: manualRefresh }),
  ]);

  const queriesExecuted = 1 + statusRes.queriesExecuted;

  const ranked = mapAndRankRows(locationRowsResult.rows, {
    sortBy: "ranked",
    mode: "geographic",
    deduplicate: true,
    personalized: isPersonalizedReq,
    interests,
    categories: [],
    countries: [],
    regions: [],
    cities: [],
    explicitTopicCanonical: canonicalCategory,
    breakingOnly: false,
    developingOnly: false,
    minCorroborationCount: 0,
    targetCity: cleanCity,
    targetRegion: cleanRegion,
    targetCountryName: resolvedCountryName,
    targetCountryCode: resolvedCountryCode,
    targetLat: validLat,
    targetLon: validLon,
    metroRadiusKm: safeRadiusKm,
    contextLat: validLat,
    contextLon: validLon,
    nowMs,
  });

  const paged = paginateItems(ranked.items, page, size);
  let feedStatus = paged.content.length === 0 ? "EMPTY" : "OK";
  if (feedStatus === "EMPTY" && statusRes.status.totalProcessedArticles > 0) {
    feedStatus = "NO_MATCHES";
  }

  const response: FirstPartyFeedResponse = {
    status: feedStatus,
    sourceAttribution: ATTRIBUTION_FIRST_PARTY,
    mode: "geographic",
    sortBy: "ranked",
    timeRange,
    personalizationApplied: ranked.personalizationApplied,
    chronologicalOrderPreserved: false,
    page: paged.page,
    size: paged.size,
    totalElements: paged.totalElements,
    totalPages: paged.totalPages,
    isFirst: paged.isFirst,
    isLast: paged.isLast,
    deduplicatedCount: ranked.deduplicatedCount,
    items: paged.content,
    collectionStatus: statusRes.status,
    validationWarnings: warnings,
    factualIntegrityNotice: DEFAULT_INTEGRITY_NOTICE,
    generatedAt: new Date(nowMs).toISOString(),
  };

  if (publicCacheKey) {
    const cache = getPublicFeedCache();
    if (cache.size >= PUBLIC_CACHE_MAX_ENTRIES) {
      const oldestKey = cache.keys().next().value;
      if (oldestKey) cache.delete(oldestKey);
    }
    cache.set(publicCacheKey, {
      response,
      cachedAtMs: nowMs,
      watermarkCount: statusRes.status.totalProcessedArticles,
      watermarkLatestProcIso: statusRes.status.lastSuccessfulProcessingAt,
    });
  }

  return {
    response,
    httpStatus: 200,
    cacheControl:
      manualRefresh || isPersonalizedReq
        ? "no-store, max-age=0"
        : PUBLIC_FEED_CACHE_CONTROL,
    isPersonalized: isPersonalizedReq,
    cacheHit: false,
    queriesExecuted,
  };
}

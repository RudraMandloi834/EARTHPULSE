import { Pool, type PoolConfig, type QueryResultRow } from "pg";

export class NeonConfigurationError extends Error {
  constructor(message = "First-party news database is not configured cleanly.") {
    super(message);
    this.name = "NeonConfigurationError";
  }
}

export class NeonQueryError extends Error {
  constructor(message = "First-party news database query failed.") {
    super(message);
    this.name = "NeonQueryError";
  }
}

export interface ResolvedNeonConnectionConfig {
  connectionString: string;
  hostname: string;
  database: string;
  isLocalhost: boolean;
  isPooled: boolean;
  sslEnabled: boolean;
  fingerprint: string;
}

const LOCAL_HOSTS = new Set(["localhost", "127.0.0.1", "::1"]);

export type SqlExecutor = <T extends QueryResultRow = QueryResultRow>(
  sql: string,
  params?: readonly unknown[]
) => Promise<{ rows: T[] }>;

interface GlobalNeonCache {
  pool?: Pool;
  fingerprint?: string;
}

const globalForNeon = globalThis as unknown as {
  __earthpulseNeonCache?: GlobalNeonCache;
  __earthpulseTestSqlExecutor?: SqlExecutor | null;
};

/**
 * Allows deterministic SQL execution injection inside unit tests without live sockets.
 */
export function setTestSqlExecutor(executor: SqlExecutor | null): void {
  globalForNeon.__earthpulseTestSqlExecutor = executor;
}

/**
 * Redacts userinfo/password segments from a Postgres URI for safe telemetry or test diagnostics.
 */
export function redactDatabaseUrl(rawUrl: string): string {
  try {
    const normalized = rawUrl.trim().replace(/^jdbc:/i, "");
    const parsed = new URL(normalized);
    if (parsed.password) {
      parsed.password = "***";
    }
    if (parsed.username) {
      parsed.username = "***";
    }
    return parsed.toString();
  } catch {
    return "[redacted-invalid-url]";
  }
}

/**
 * Normalizes postgres://, postgresql://, or jdbc:postgresql:// URIs and injects
 * separate username/password env vars when absent from the URI itself.
 */
function normalizeServerDatabaseUrl(
  rawUrl: string,
  username?: string,
  password?: string
): string {
  const unquoted = rawUrl.replace(/^(['"])(.*)\1$/, "$2").trim();
  const normalizedUrl = unquoted.replace(/^jdbc:postgresql:\/\//i, "postgresql://");

  const parsed = new URL(normalizedUrl);
  if (parsed.protocol !== "postgresql:" && parsed.protocol !== "postgres:") {
    return normalizedUrl;
  }

  if (!parsed.username && username?.trim()) {
    parsed.username = username.trim();
    if (password !== undefined) {
      parsed.password = password;
    }
    return parsed.toString();
  }

  return normalizedUrl;
}

/**
 * Reads and validates strictly server-side Neon/PostgreSQL connection configuration.
 * Never reads NEXT_PUBLIC_* environment variables.
 */
export function resolveNeonConnectionConfig(
  env: Record<string, string | undefined> = process.env
): ResolvedNeonConnectionConfig {
  let rawCandidate =
    env.NEON_DATABASE_URL?.trim() ||
    env.DATABASE_URL?.trim() ||
    env.SPRING_DATASOURCE_URL?.trim() ||
    "";

  if (
    !rawCandidate &&
    env.POSTGRES_DB?.trim() &&
    env.POSTGRES_USER?.trim() &&
    env.POSTGRES_PASSWORD?.trim()
  ) {
    const pgHost = env.POSTGRES_HOST?.trim() || "127.0.0.1";
    const pgPort = env.POSTGRES_PORT?.trim() || "5432";
    const pgDb = env.POSTGRES_DB.trim();
    rawCandidate = `postgresql://${encodeURIComponent(env.POSTGRES_USER.trim())}:${encodeURIComponent(env.POSTGRES_PASSWORD.trim())}@${pgHost}:${pgPort}/${encodeURIComponent(pgDb)}`;
  }

  if (!rawCandidate) {
    throw new NeonConfigurationError(
      "Missing server-side database URL: configure NEON_DATABASE_URL (recommended pooled Neon URI) in server environment variables."
    );
  }

  let parsed: URL;
  let normalizedUrl: string;
  try {
    normalizedUrl = normalizeServerDatabaseUrl(
      rawCandidate,
      env.SPRING_DATASOURCE_USERNAME || env.POSTGRES_USER,
      env.SPRING_DATASOURCE_PASSWORD || env.POSTGRES_PASSWORD
    );
    parsed = new URL(normalizedUrl);
  } catch {
    throw new NeonConfigurationError(
      "Invalid NEON_DATABASE_URL format. Expected a valid postgresql:// or postgres:// URI."
    );
  }

  if (parsed.protocol !== "postgresql:" && parsed.protocol !== "postgres:") {
    throw new NeonConfigurationError(
      "Unsupported NEON_DATABASE_URL protocol. Expected postgresql:// or postgres://."
    );
  }

  const hostname = parsed.hostname.toLowerCase();
  const database = parsed.pathname.replace(/^\/+/, "") || "neondb";
  const isLocalhost = LOCAL_HOSTS.has(hostname);
  const isPooled = hostname.includes("-pooler");
  const sslMode = (parsed.searchParams.get("sslmode") || "").toLowerCase();

  let sslEnabled = !isLocalhost;
  if (sslMode === "disable") {
    sslEnabled = !isLocalhost; // Refuse disabling TLS for remote cloud hosts like Neon
  } else if (
    sslMode === "require" ||
    sslMode === "verify-ca" ||
    sslMode === "verify-full" ||
    sslMode === "prefer"
  ) {
    sslEnabled = true;
  }

  const cleanPort = parsed.port || "5432";
  // Fingerprint uses non-secret endpoint metadata so env switches invalidate stale pools safely
  const fingerprint = `${hostname}:${cleanPort}/${database}:ssl=${sslEnabled}:len=${normalizedUrl.length}`;

  return {
    connectionString: normalizedUrl,
    hostname,
    database,
    isLocalhost,
    isPooled,
    sslEnabled,
    fingerprint,
  };
}

/**
 * Returns a bounded, serverless-safe singleton pg.Pool reused across warm invocations.
 */
export function getNeonPool(): Pool {
  const config = resolveNeonConnectionConfig();
  const cache = globalForNeon.__earthpulseNeonCache ?? {};

  if (cache.pool && cache.fingerprint === config.fingerprint) {
    return cache.pool;
  }

  if (cache.pool) {
    void cache.pool.end().catch(() => {});
  }

  const poolConfig: PoolConfig = {
    connectionString: config.connectionString,
    max: 5,
    min: 0,
    idleTimeoutMillis: 15_000,
    connectionTimeoutMillis: 10_000,
    allowExitOnIdle: true,
    ssl: config.sslEnabled ? { rejectUnauthorized: true } : false,
  };

  const pool = new Pool(poolConfig);
  pool.on("error", () => {
    // Discard broken idle client on next checkout without leaking pool secrets
  });

  globalForNeon.__earthpulseNeonCache = {
    pool,
    fingerprint: config.fingerprint,
  };
  return pool;
}

/**
 * Closes any cached pool cleanly (used during graceful shutdown/tests).
 */
export async function closeNeonPool(): Promise<void> {
  const cache = globalForNeon.__earthpulseNeonCache;
  if (cache?.pool) {
    try {
      await cache.pool.end();
    } finally {
      globalForNeon.__earthpulseNeonCache = undefined;
    }
  }
}

const TRANSIENT_PG_CODES = new Set([
  "ECONNRESET",
  "ECONNREFUSED",
  "ETIMEDOUT",
  "EPIPE",
  "ENOTFOUND",
  "57P01", // admin_shutdown
  "57P02", // crash_shutdown
  "57P03", // cannot_connect_now
  "08000", // connection_exception
  "08003", // connection_does_not_exist
  "08006", // connection_failure
]);

function sanitizeErrorMessage(raw?: string): string {
  if (!raw) return "Unknown database error";
  return raw
    .replace(/postgres(?:ql)?:\/\/[^\s]+/gi, "[REDACTED_URI]")
    .replace(/password\s*=\s*[^\s;]+/gi, "password=***")
    .slice(0, 240);
}

function isTransientConnectionError(err: unknown): boolean {
  if (!err || typeof err !== "object") return false;
  const code = String((err as { code?: unknown }).code ?? "").toUpperCase();
  if (TRANSIENT_PG_CODES.has(code)) return true;
  const msg = String((err as { message?: unknown }).message ?? "").toLowerCase();
  return (
    msg.includes("connection terminated") ||
    msg.includes("timeout expired") ||
    msg.includes("econnreset") ||
    msg.includes("etimedout")
  );
}

/**
 * Executes a strictly parameterized PostgreSQL query with safe redacted diagnostics,
 * stale-pool eviction on connection drops, and a single bounded transient retry.
 */
export async function queryNeon<T extends QueryResultRow = QueryResultRow>(
  sql: string,
  params: readonly unknown[] = []
): Promise<{ rows: T[] }> {
  if (globalForNeon.__earthpulseTestSqlExecutor) {
    return globalForNeon.__earthpulseTestSqlExecutor<T>(sql, params);
  }

  let lastErr: unknown;
  for (let attempt = 1; attempt <= 2; attempt++) {
    const pool = getNeonPool();
    try {
      const res = await pool.query<T>(sql, [...params]);
      return { rows: res.rows };
    } catch (err: unknown) {
      if (err instanceof NeonConfigurationError) {
        throw err;
      }
      lastErr = err;
      const errCode =
        err && typeof err === "object" && "code" in err
          ? String((err as { code?: unknown }).code ?? "")
          : "";
      const errMsg = sanitizeErrorMessage(err instanceof Error ? err.message : String(err));
      const transient = isTransientConnectionError(err);

      let host = "unknown";
      let isPooled = false;
      try {
        const cfg = resolveNeonConnectionConfig();
        host = cfg.hostname;
        isPooled = cfg.isPooled;
      } catch {
        // ignore config re-read failure during error logging
      }

      console.error("[earthpulse] neon_query_error", {
        attempt,
        transient,
        code: errCode || null,
        host,
        isPooled,
        message: errMsg,
      });

      if (transient) {
        await closeNeonPool();
        if (attempt === 1) {
          await new Promise((resolve) => setTimeout(resolve, 350));
          continue;
        }
      }
      break;
    }
  }

  void lastErr;
  throw new NeonQueryError("First-party news database is temporarily unavailable.");
}

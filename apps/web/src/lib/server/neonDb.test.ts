import { describe, it, expect, afterEach } from "vitest";
import { Client } from "pg";
import {
  NeonConfigurationError,
  closeNeonPool,
  getNeonPool,
  redactDatabaseUrl,
  resolveDatabaseSslCa,
  resolveNeonConnectionConfig,
} from "./neonDb";

const AIVEN_SAMPLE_PEM = [
  "-----BEGIN CERTIFICATE-----",
  "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAtest",
  "-----END CERTIFICATE-----",
].join("\n");

/**
 * Reads the SSL config pg actually uses after its connection-string merge.
 * `connectionParameters` is not in @types/pg, so the shape is asserted locally.
 */
function effectiveClientSsl(pool: ReturnType<typeof getNeonPool>) {
  const client = new Client(pool.options);
  return (
    client as unknown as {
      connectionParameters: {
        ssl?: { ca?: string; rejectUnauthorized?: boolean };
      };
    }
  ).connectionParameters.ssl;
}

describe("Phase 13T-B — Server-Side Neon PostgreSQL Configuration", () => {
  it("resolves pooled Neon connection string with strict TLS and ignores NEXT_PUBLIC_* vars", () => {
    const cfg = resolveNeonConnectionConfig({
      NEON_DATABASE_URL:
        "postgresql://ep_reader:supersecret@ep-cool-rain-123456-pooler.us-east-2.aws.neon.tech/earthpulse?sslmode=require",
      NEXT_PUBLIC_API_BASE_URL: "https://api.example.com/api/v1",
    });

    expect(cfg.hostname).toBe("ep-cool-rain-123456-pooler.us-east-2.aws.neon.tech");
    expect(cfg.database).toBe("earthpulse");
    expect(cfg.isPooled).toBe(true);
    expect(cfg.isLocalhost).toBe(false);
    expect(cfg.sslEnabled).toBe(true);
    expect(cfg.fingerprint).not.toContain("supersecret");
    expect(cfg.fingerprint).not.toContain("ep_reader");
  });

  it("forces TLS on remote hosts even if sslmode=disable is mistakenly supplied", () => {
    const cfg = resolveNeonConnectionConfig({
      NEON_DATABASE_URL:
        "postgresql://user:pass@ep-demo-pooler.ap-southeast-1.aws.neon.tech/earthpulse?sslmode=disable",
    });
    expect(cfg.sslEnabled).toBe(true);
  });

  it("allows non-TLS local Docker Postgres without breaking local dev", () => {
    const cfg = resolveNeonConnectionConfig({
      NEON_DATABASE_URL: "postgresql://earthpulse_admin:localpass@127.0.0.1:5433/earthpulse",
    });
    expect(cfg.isLocalhost).toBe(true);
    expect(cfg.sslEnabled).toBe(false);
  });

  it("supports SPRING_DATASOURCE_* and POSTGRES_* server fallbacks when NEON_DATABASE_URL is absent", () => {
    const springCfg = resolveNeonConnectionConfig({
      SPRING_DATASOURCE_URL: "jdbc:postgresql://127.0.0.1:5433/earthpulse",
      SPRING_DATASOURCE_USERNAME: "earthpulse_admin",
      SPRING_DATASOURCE_PASSWORD: "secret",
    });
    expect(springCfg.isLocalhost).toBe(true);
    expect(springCfg.database).toBe("earthpulse");
    expect(springCfg.connectionString).toContain("earthpulse_admin:secret@127.0.0.1:5433/earthpulse");

    const pgCfg = resolveNeonConnectionConfig({
      POSTGRES_HOST: "127.0.0.1",
      POSTGRES_PORT: "5433",
      POSTGRES_DB: "earthpulse",
      POSTGRES_USER: "earthpulse_admin",
      POSTGRES_PASSWORD: "secret",
    });
    expect(pgCfg.isLocalhost).toBe(true);
    expect(pgCfg.database).toBe("earthpulse");
  });

  it("throws safe configuration error without reading NEXT_PUBLIC_NEON_DATABASE_URL", () => {
    expect(() =>
      resolveNeonConnectionConfig({
        NEXT_PUBLIC_NEON_DATABASE_URL: "postgresql://leak:leak@host/db",
      })
    ).toThrow(NeonConfigurationError);

    try {
      resolveNeonConnectionConfig({});
    } catch (err) {
      expect(err).toBeInstanceOf(NeonConfigurationError);
      expect((err as Error).message).toContain("NEON_DATABASE_URL");
      expect((err as Error).message).not.toContain("postgresql://");
    }
  });

  it("redacts userinfo cleanly from URIs", () => {
    const redacted = redactDatabaseUrl(
      "postgresql://admin:topSecret99@ep-pooler.aws.neon.tech/earthpulse?sslmode=require"
    );
    expect(redacted).not.toContain("topSecret99");
    expect(redacted).not.toContain("admin:");
    expect(redacted).toContain("ep-pooler.aws.neon.tech/earthpulse");
  });

  afterEach(async () => {
    await closeNeonPool();
  });

  it("supports Aiven PostgreSQL URIs with custom port and DATABASE_SSL_CA certificate", async () => {
    const samplePem =
      "-----BEGIN CERTIFICATE-----\\nMIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAtest\\n-----END CERTIFICATE-----";
    const cfg = resolveNeonConnectionConfig({
      DATABASE_URL:
        "postgres://avnadmin:secretpw@pg-4946392-demo.a.aivencloud.com:24680/defaultdb?sslmode=require",
      DATABASE_SSL_CA: samplePem,
    });

    expect(cfg.hostname).toBe("pg-4946392-demo.a.aivencloud.com");
    expect(cfg.database).toBe("defaultdb");
    expect(cfg.isLocalhost).toBe(false);
    expect(cfg.sslEnabled).toBe(true);
    expect(cfg.sslCa).toContain("-----BEGIN CERTIFICATE-----\n");
    expect(cfg.sslCa).not.toContain("\\n");

    const origUrl = process.env.DATABASE_URL;
    const origCa = process.env.DATABASE_SSL_CA;
    process.env.DATABASE_URL =
      "postgres://avnadmin:secretpw@pg-4946392-demo.a.aivencloud.com:24680/defaultdb?sslmode=require";
    process.env.DATABASE_SSL_CA = samplePem;
    try {
      const pool = getNeonPool();
      expect(pool.options.max).toBe(2);
      expect(pool.options.ssl).toEqual({
        rejectUnauthorized: true,
        ca: cfg.sslCa,
      });
    } finally {
      if (origUrl === undefined) delete process.env.DATABASE_URL;
      else process.env.DATABASE_URL = origUrl;
      if (origCa === undefined) delete process.env.DATABASE_SSL_CA;
      else process.env.DATABASE_SSL_CA = origCa;
    }
  });

  it("passes the Aiven CA through to the effective pg TLS config even when the URL contains sslmode", () => {
    const origUrl = process.env.DATABASE_URL;
    const origCa = process.env.DATABASE_SSL_CA;
    process.env.DATABASE_URL =
      "postgres://avnadmin:secretpw@pg-4946392-demo.a.aivencloud.com:24680/defaultdb?sslmode=require";
    process.env.DATABASE_SSL_CA = AIVEN_SAMPLE_PEM;
    try {
      const pool = getNeonPool();

      // Shallow layer: the config we hand to pg.
      expect(pool.options.ssl).toEqual({
        rejectUnauthorized: true,
        ca: AIVEN_SAMPLE_PEM,
      });
      // Effective layer: pg reparses connectionString, so this is what actually
      // reaches tls.connect. Regression guard for SELF_SIGNED_CERT_IN_CHAIN.
      const effectiveSsl = effectiveClientSsl(pool);
      expect(effectiveSsl?.ca).toBe(AIVEN_SAMPLE_PEM);
      expect(effectiveSsl?.rejectUnauthorized).toBe(true);
      expect(pool.options.connectionString).not.toContain("sslmode");
    } finally {
      if (origUrl === undefined) delete process.env.DATABASE_URL;
      else process.env.DATABASE_URL = origUrl;
      if (origCa === undefined) delete process.env.DATABASE_SSL_CA;
      else process.env.DATABASE_SSL_CA = origCa;
    }
  });

  it("strips only TLS query parameters while preserving non-TLS parameters", () => {
    const cfg = resolveNeonConnectionConfig({
      DATABASE_URL:
        "postgres://avnadmin:secretpw@pg-4946392-demo.a.aivencloud.com:24680/defaultdb" +
        "?sslmode=require&ssl=true&channel_binding=require&application_name=earthpulse" +
        "&sslcert=%2Ftmp%2Fnope.pem&sslrootcert=%2Ftmp%2Fnope-ca.pem&sslnegotiation=postgres",
      DATABASE_SSL_CA: AIVEN_SAMPLE_PEM,
    });

    expect(cfg.sslEnabled).toBe(true);
    expect(cfg.connectionString).not.toContain("sslmode");
    expect(cfg.connectionString).not.toContain("ssl=");
    expect(cfg.connectionString).not.toContain("sslcert");
    expect(cfg.connectionString).not.toContain("sslrootcert");
    expect(cfg.connectionString).not.toContain("sslnegotiation");
    expect(cfg.connectionString).toContain("channel_binding=require");
    expect(cfg.connectionString).toContain("application_name=earthpulse");
    expect(cfg.connectionString).toContain("avnadmin:secretpw@pg-4946392-demo.a.aivencloud.com:24680/defaultdb");
  });

  it("decodes Base64-encoded DATABASE_SSL_CA and rejects invalid CA config safely", () => {
    const rawPem = "-----BEGIN CERTIFICATE-----\nTEST\n-----END CERTIFICATE-----";
    const b64 = Buffer.from(rawPem, "utf8").toString("base64");
    expect(resolveDatabaseSslCa({ DATABASE_SSL_CA: b64 })).toBe(rawPem);

    expect(() =>
      resolveDatabaseSslCa({ DATABASE_SSL_CA: "not-a-valid-cert-or-path" })
    ).toThrow(NeonConfigurationError);
  });
});

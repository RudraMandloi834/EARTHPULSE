import { describe, it, expect } from "vitest";
import {
  NeonConfigurationError,
  redactDatabaseUrl,
  resolveNeonConnectionConfig,
} from "./neonDb";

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
});

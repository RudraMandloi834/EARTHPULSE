# EARTHPULSE — Pre-Deployment Audit Report

**Status:** Read-only audit. No files were modified, no deployments performed, no pushes made.
**Date:** 2026-12-07
**Scope:** Vercel (Next.js), Render (Spring Boot), Neon (PostgreSQL), GitHub Actions

---

## 1. Readiness Verdict

| Tier | Verdict | Blocking for deploy? |
|------|---------|----------------------|
| Backend (Spring Boot, Render) | **CONDITIONAL — deployable with fixes** | Critical auth/CORS findings must be fixed first |
| Frontend (Next.js, Vercel) | **CONDITIONAL — deployable with fixes** | Dependency advisories + missing engines/vercel config |
| Crawler (GitHub Actions) | **CONDITIONAL — deployable with fixes** | Missing `permissions:` block + cron risks |
| Neon (PostgreSQL/PostGIS) | **Requires dashboard verification** | Plan/connection limits not inspected live |

**Overall:** NOT yet safe to deploy without addressing the **Critical blockers** below. The codebase is well-structured and well-tested, but unauthenticated mutation endpoints, a CORS wildcard override, and missing platform configuration will cause security exposure or runtime failure on first deploy.

---

## 2. Confirmed Test & Build Results (executed, exit codes recorded)

| Check | Command | Result | Exit |
|-------|---------|--------|------|
| Backend unit/integration tests | `./mvnw -B test` (services/api) | **465 tests, 0 failures/errors, BUILD SUCCESS** | 0 |
| Frontend ESLint | `next lint` (apps/web) | **No warnings or errors** | 0 |
| Frontend Vitest | `vitest run` (apps/web) | **402 tests passed, 37 files** | 0 |
| Frontend production build | `next build` (isolated copy at /tmp/opencode/audit-web) | **Compiled successfully** | 0 |
| Crawler pytest | `python -m pytest tests` (services/crawler) | **52 tests passed** | 0 |
| Docker Compose config | `docker compose --env-file .env.example config` | **Valid** | 0 |

Note: Backend integration tests use Testcontainers/PostGIS and require Docker locally. Neon is a remote managed DB and is NOT part of the default suite.

---

## 3. Critical Blockers (must fix before deploy)

### C-1. Unauthenticated mutation endpoints — no authentication/authorization
**Severity:** Critical | **Exploitability:** High | **Layer:** Backend

The Spring Boot API has **no Spring Security dependency**. All mutation endpoints are publicly reachable:
- `POST /api/v1/collection/trigger` — `CollectionController.java:87`
- `POST /api/v1/processing/trigger` — `ProcessingController.java:103`
- `POST /api/v1/ingestion/sources/{sourceId}/trigger` — `IngestionController.java:37`
- `POST /api/v1/publishers/discover` — `PublisherController.java`
- `POST /api/v1/publishers/{id}/recheck` — `PublisherController.java`
- `POST /api/v1/publishers/{id}/disable` — `PublisherController.java`

Any attacker can trigger data collection, processing, publisher discovery/recheck/disable, potentially corrupting data or exhausting provider rate limits.

**Exact fix:** Add Spring Security (`spring-boot-starter-security`) or an API-key middleware guard on all mutation endpoints. Require a bearer/API key (`EARTHPULSE_API_KEY`) validated by a filter/interceptor before any `POST/PUT/DELETE/PATCH` on `/api/v1/**`.

### C-2. CORS wildcard override on `GeographicIntelligenceController`
**Severity:** Critical | **Exploitability:** High | **Layer:** Backend

`services/api/src/main/java/com/earthpulse/api/geo_category/controller/GeographicIntelligenceController.java:22`:
```java
@CrossOrigin(origins = "*")
```
This class-level annotation **overrides** the global CORS config in `WebConfig.java` (which uses `allowedOriginPatterns` with no wildcard by default). Any origin can call geographic-intelligence endpoints.

**Exact fix:** Remove `@CrossOrigin(origins = "*")` from `GeographicIntelligenceController.java`. Rely on the global `WebConfig` CORS mapping (`/api/**`) and set `CORS_ALLOWED_ORIGINS` to the Vercel production URL only (e.g. `https://<app>.vercel.app`).

### C-3. Processing trigger does not clamp `batchSize`/`maxDurationSeconds`
**Severity:** Critical | **Exploitability:** Medium | **Layer:** Backend

`services/api/src/main/java/com/earthpulse/api/processing/controller/ProcessingController.java:104-112`:
```java
int effectiveBatchSize = (batchSize != null && batchSize > 0) ? batchSize : properties.getBatchSize();
int effectiveDuration = (maxDurationSeconds != null && maxDurationSeconds > 0) ? maxDurationSeconds : properties.getMaxExecutionDurationSeconds();
```
Only a `> 0` check — no upper bound. `CollectionController.java:88-90` correctly clamps to `1–50` and `5–300`. An attacker could pass `batchSize=1000000` to exhaust memory/CPU/DB connections.

**Exact fix:** Mirror `CollectionController` clamping:
```java
int effectiveBatchSize = batchSize != null ? Math.min(50, Math.max(1, batchSize)) : properties.getBatchSize();
int effectiveDuration = maxDurationSeconds != null ? Math.min(300, Math.max(5, maxDurationSeconds)) : properties.getMaxExecutionDurationSeconds();
```

---

## 4. High Issues

### H-1. No `render.yaml` / `vercel.json` / `Procfile` — platform config implicit
**Severity:** High | **Layer:** Deployment

No platform-specific config files exist (verified: `find` returned none). Render and Vercel settings must be configured entirely via dashboard env vars, which is error-prone and not version-controlled.

**Exact fix:** Add `render.yaml` (service type: web, runtime: docker, healthCheckPath: `/api/v1/health/ready`, env vars) and `vercel.json` (build command: `npm run build`, output: `.next`, framework: nextjs). Commit them.

### H-2. No `engines` field in `apps/web/package.json`
**Severity:** High | **Layer:** Frontend

Vercel may default to an older Node version. Next.js 14 requires Node 18.17+. No `engines` field is set (verified in `package.json` scripts output).

**Exact fix:** Add to `apps/web/package.json`:
```json
"engines": { "node": ">=18.17.0" }
```

### H-3. `next.config.mjs` has no security headers, `swcMinify: false`
**Severity:** High | **Layer:** Frontend

`apps/web/next.config.mjs`:
- No `headers()` block → no `Content-Security-Policy`, `X-Frame-Options: DENY`, `Referrer-Policy`, `X-Content-Type-Options: nosniff`.
- `swcMinify: false` → slower builds, larger output; SWC minifier is available in Next 14.
- No `standalone` output → larger Docker/Vercel deployment payload.

**Exact fix:** Add a `headers()` security-headers block; re-enable `swcMinify` (remove `false`); consider `output: "standalone"` if containerizing.

### H-4. `npm audit` — 3 vulnerabilities (1 critical, 2 high)
**Severity:** High | **Layer:** Frontend dependencies

`npm audit --omit=dev`:
- `next@14.2.35` — **critical** advisory (range `<=16.3.0-preview.10`, fix `next@16.5.1`). Exploitability tied to `next/image` (NOT used) and Windows-hosted servers; Next 14 is EOL. Still upgrade because Next 14 is end-of-life and the dependency is flagged.
- Bundled `postcss@8.4.31` — high.
- `dompurify@3.4.17` via Cesium — high, fixable via `overrides` to `>=3.4.19`.

**Exact fix:** Add `overrides` to `package.json`:
```json
"overrides": { "dompurify": ">=3.4.19" }
```
Then run `npm install` and re-audit. Plan a major Next.js upgrade (Next 14 → 15+) as follow-up work. Note: this is a semver-major change, test thoroughly.

### H-5. Local `.env` uses `//` comments (breaks `docker compose`)
**Severity:** High | **Layer:** Local ops

`.env` (untracked) has **4 lines starting with `//`** and 25 starting with `#`. `docker compose --env-file` does not understand `//` comments and will fail to parse the file.

**Exact fix:** Replace all `//` comment lines with `#` in the local `.env` (untracked, safe to edit). Do not commit `.env`.

### H-6. Duplicate `PORT` key in root `.env.example`
**Severity:** High | **Layer:** Config

`grep` found `PORT` listed twice in `.env.example`. Duplicate keys cause undefined behavior in shell sourcing and some compose parsers.

**Exact fix:** Remove the duplicate `PORT=` line from `.env.example`.

---

## 5. Medium Issues

### M-1. No `permissions:` block in GitHub Actions workflows
**Severity:** Medium | **Layer:** CI/CD

`.github/workflows/ci.yml` and `news-collector.yml` have **no explicit `permissions:` block** (verified: `grep '^permissions:'` returned none). Jobs inherit the default `GITHUB_TOKEN` permissions, which may be broader than needed. Scheduled workflows can be auto-disabled after 60 days of repo inactivity.

**Exact fix:** Add at workflow/job level:
```yaml
permissions:
  contents: read
  id-token: write   # only if OIDC needed; otherwise omit
```
For `news-collector.yml` (scheduled), ensure it only needs `contents: read`.

### M-2. `news-collector.yml` scheduled every 10 minutes with 12-minute timeout
**Severity:** Medium | **Layer:** CI/CD

Cron `*/10 * * * *` with a 12-minute `timeout-minutes`. If a run overruns, concurrent runs could queue (concurrency guard exists but is not group-scoped to cancel in-flight). Runs every 10 min may exhaust provider rate limits (NewsAPI, OpenAQ, Nebula).

**Exact fix:** Add `concurrency: { group: news-collector, cancel-in-progress: true }` (already present — confirm scope) and consider reducing frequency to `*/30 * * * *` or adding rate-limit backoff. Verify provider rate limits can sustain 6 runs/hour.

### M-3. Render free-tier sleep affects first load of Render-backed features
**Severity:** Medium | **Layer:** Render / UX

Render free-tier services spin down after inactivity. First request to Render (events/archive/intelligence/collection) waits ~30s for cold start. Homepage news/weather/market do NOT depend on Render (served by Next.js route handlers), so homepage is unaffected.

**Exact fix:** Document in README; consider upgrading Render plan or adding a lightweight ping keep-alive (not recommended on free tier — may violate ToS).

### M-4. No `robots.txt` / `sitemap.xml` for the Next.js app
**Severity:** Medium | **Layer:** SEO / Crawler

No `robots.txt` or `sitemap.xml` found in `apps/web/src/app`. Search engines and the EARTHPULSE crawler itself lack discovery guidance.

**Exact fix:** Add `apps/web/src/app/robots.ts` route and `sitemap.ts` (Next.js 14 App Router route handlers), or static files in `public/`.

### M-5. Crawler API auth is conditional on `EARTHPULSE_CRAWLER_API_KEY`
**Severity:** Medium | **Layer:** Crawler

`services/crawler/crawler/api/server.py:106-110`: `X-Crawler-Key` is required **only if** `EARTHPULSE_CRAWLER_API_KEY` is set. If unset, the API at `127.0.0.1:8090` (default bind) is unauthenticated. Since it binds to loopback by default, external exposure is limited, but if `EARTHPULSE_CRAWLER_API_HOST` is changed to `0.0.0.0`, it becomes open.

**Exact fix:** Always require `X-Crawler-Key` when the API is exposed beyond loopback; default-bind remains `127.0.0.1`. Document that `EARTHPULSE_CRAWLER_API_KEY` must be set in production.

### M-6. No SQL-injection finding, but `LIKE` escaping depends on `escapeSqlLike`
**Severity:** Medium | **Layer:** Frontend (defense-in-depth)

`apps/web/src/lib/server/firstPartyNewsService.ts` uses parameterized queries (`pg`) and `escapeSqlLike()` for `LIKE` patterns (lines 1645, 1682, 1949, 1953, 1956). Verified safe. No injection found. Keep the helper and add unit tests for edge cases (e.g., backslash, percent, underscore).

**Exact fix:** Add unit tests for `escapeSqlLike` covering `%`, `_`, `\`, quotes, and empty input.

---

## 6. Low Issues

### L-1. `target="_blank"` without `rel="noopener noreferrer"` in several components
**Severity:** Low | **Layer:** Frontend

Found in `NewsArticleCard.tsx:143`, `EventDetailPanel.tsx:264`, `HistoricalArchiveView.tsx:411`, `FloatingStoryCard.tsx:524/614`, `GlobalPulseSpotlight.tsx:647/675`, `MarketPulseStrip.tsx:1186`, `EnvironmentalDetailPanel.tsx:1174`. `href` values come from provider data (`canonicalUrl`, `sourceUrl`) — partial tabnabbing risk.

**Exact fix:** Add `rel="noopener noreferrer"` to every `target="_blank"` anchor.

### L-2. No custom error page / 404 for Next.js
**Severity:** Low | **Layer:** Frontend

No `apps/web/src/app/not-found.tsx` or `error.tsx` found. Default Next.js error UI is used.

**Exact fix:** Add `not-found.tsx` and `error.tsx` route segments.

### L-3. `application-prod.yml` `seed-demo-data: false` — fresh DB serves empty news
**Severity:** Low (documentation) | **Layer:** Data / Render

Production data flow depends on GitHub Actions (`news-collector.yml`) populating `processed_articles`. With `EARTHPULSE_COLLECTION_MODE=NONE` / `PROCESSING_MODE=NONE` on Render, a fresh DB serves empty news until the first Action run (~10 min).

**Exact fix:** Document this in README and DEPLOYMENT.md; optionally run `workflow_dispatch` immediately after deploy to seed data.

---

## 7. Security Findings

### S-1. No hardcoded secrets in tracked tree (confirmed)
No secret patterns found outside `.venv`/`node_modules`. No tracked `.env`. Only `.env.example` + `apps/web/.env.example` exist. **Do not commit `.env`.** Recommend rotating any secret that was ever committed (Git history persists secrets even after file deletion).

### S-2. `NEXT_PUBLIC_*` variables are exposed to the browser (intentional)
Confirmed `NEXT_PUBLIC` refs in tree:
- `NEXT_PUBLIC_API_BASE_URL` — `apps/web/src/lib/api.ts:8` (client API base, defaults `http://localhost:8080/api/v1`)
- `NEXT_PUBLIC_CESIUM_ION_TOKEN` — `apps/web/src/components/globe/CesiumGlobe.tsx:286`
- `NEXT_PUBLIC_NEON_DATABASE_URL` — referenced **only in test** `neonDb.test.ts:62-65` as a negative case ("throws safe configuration error without reading NEXT_PUBLIC_NEON_DATABASE_URL"). **Not read by production code.**

`neonDb.ts` enforces server-only env, reads `NEON_DATABASE_URL` → `DATABASE_URL` → `SPRING_DATASOURCE_URL` → `POSTGRES_*`, never `NEXT_PUBLIC_*`, refuses to disable TLS for remote hosts, `ssl.rejectUnauthorized: true`, pool `max:5`. **Good.**

**Risk:** `NEXT_PUBLIC_API_BASE_URL` and `NEXT_PUBLIC_CESIUM_ION_TOKEN` are intentionally public. `NEXT_PUBLIC_NEON_DATABASE_URL` must NOT be set on Vercel (it would be exposed to the browser and `neonDb.ts` ignores it anyway, but the env var itself leaks).

### S-3. Global exception handler leaks nothing to client, logs server-side
`GlobalExceptionHandler` returns generic `INTERNAL_ERROR` envelope to clients, logs full exception server-side. **Good.** Verify logs are not forwarded to an external service that could capture credentials.

### S-4. SSRF risk low in web tier; crawler + Java clients have protections
- Web: no user-controlled URL fetching found; provider URLs hardcoded to HTTPS; env overrides server-side only.
- Crawler: `settings.py` `ssrf_protection_enabled=true`, `allowed_schemes=["http","https"]`, `allowed_ports=[80,443]`, `max_response_bytes=5MB` (line 92-97).
- Java: `SafeUrlValidator` blocks `localhost`, `169.254.169.254`, `metadata.google.internal`, `169.254.170.2`, `instance-data`; `PublisherSourceFetcher` uses `Redirect.NEVER`.

### S-5. Credentials never logged (confirmed)
`grep` for log statements with `password|secret|apiKey|token|datasource|jdbc` returned none.

### S-6. Dependency vulnerabilities (see H-4)
Next.js critical advisory is the most serious. `dompurify` fixable via overrides.

---

## 8. Environment Variables (placeholders — never print real values)

### Vercel (Next.js `apps/web`)
| Variable | Required? | Placeholder | Notes |
|----------|-----------|-------------|-------|
| `NEON_DATABASE_URL` | Yes | `postgresql://user:pass@<neon-host>.neon.tech/dbname?sslmode=require` | **Server-only. Never set `NEXT_PUBLIC_NEON_DATABASE_URL`.** |
| `NEXT_PUBLIC_API_BASE_URL` | Yes | `https://<render-service>.onrender.com/api/v1` | Public; points to Render API. |
| `NEXT_PUBLIC_CESIUM_ION_TOKEN` | Optional | `cesium-ion-token` | Public; Cesium globe tiles. |
| `OPENAQ_API_KEY` | Optional | `openaq-key` | Air quality provider. |
| `NEBULA_API_KEY` | Optional | `nebula-key` | Market gold/silver provider. |
| `RETAIL_GOLD_API_KEY` | Optional | `retail-gold-key` | Retail gold feed. |

### Render (Spring Boot `services/api`)
| Variable | Required? | Placeholder | Notes |
|----------|-----------|-------------|-------|
| `SPRING_PROFILES_ACTIVE` | Yes | `prod` | Activates `application-prod.yml`. |
| `SPRING_DATASOURCE_URL` | Yes | `jdbc:postgresql://<neon-host>.neon.tech/dbname?sslmode=require` | Neon JDBC URL. |
| `SPRING_DATASOURCE_USERNAME` | Yes | `dbuser` | |
| `SPRING_DATASOURCE_PASSWORD` | Yes | `dbpass` | |
| `CORS_ALLOWED_ORIGINS` | Yes | `https://<app>.vercel.app` | No wildcard. |
| `EARTHPULSE_COLLECTION_MODE` | Yes | `NONE` | Render does not collect; Actions does. |
| `EARTHPULSE_PROCESSING_MODE` | Yes | `NONE` | Render does not process; Actions does. |
| `SEED_DEMO_DATA` | Yes | `false` | Production seed off. |
| `PORT` | No (Render sets) | `8080` | Dockerfile respects `${PORT}`. |
| `EARTHPULSE_CRAWLER_API_KEY` | Optional | `crawler-key` | If set, enforces `X-Crawler-Key`. |

### GitHub Actions (`news-collector.yml`)
| Secret | Required? | Notes |
|--------|-----------|-------|
| `SPRING_DATASOURCE_URL` / `DATABASE_URL` | Yes | Neon JDBC for collection run. Masked in logs (verified). |
| `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` | Yes | |
| `EARTHPULSE_CRAWLER_API_KEY` | Optional | Crawler API auth. |
| Provider keys (`NEBULA_API_KEY`, `OPENAQ_API_KEY`, `RETAIL_GOLD_API_KEY`, `THENEWSAPI_API_KEY`) | Optional per provider | |

---

## 9. Deployment Order

1. **Neon:** Create PostgreSQL + PostGIS database. Note `DATABASE_URL` (Neon connection string) and JDBC form. Verify connection limit plan suffices (max pool: backend 5 Hikari + Next.js 5 `neonDb` + crawler — confirm against plan).
2. **Render:** Create web service from Docker (`services/api/Dockerfile`). Set all Render env vars above. Set `SPRING_PROFILES_ACTIVE=prod`. Health check: `GET http://localhost:${PORT}/api/v1/health/ready` (Dockerfile `HEALTHCHECK` already configured).
3. **Verify Render health:** `curl https://<render>.onrender.com/api/v1/health/ready` returns 200.
4. **Vercel:** Import `apps/web` as Next.js project. Build command: `npm run build` (NOT raw `next build` — `prebuild` copies Cesium). Set all Vercel env vars above. **Do NOT set `NEXT_PUBLIC_NEON_DATABASE_URL`.**
5. **GitHub Actions:** Add repository secrets. Enable `news-collector.yml` cron (`*/10 * * * *`). Run `workflow_dispatch` once to seed initial data into Neon.
6. **Smoke test:** See section 11.

---

## 10. Crawler / Scheduled Ingestion Audit

| Area | Finding | Risk |
|------|---------|------|
| Scheduling | `news-collector.yml` cron `*/10 * * * *`, 3 stages, concurrency guard | Medium — overruns possible with 12-min timeout |
| Dedupe | Publisher checkpointing + source locks (`reset_source_locks` on `workflow_dispatch`) | OK |
| Retries | Provider clients have cooldown/backoff (`THENEWSAPI_COOLDOWN_MS`, etc.) | OK |
| Stale data | Market cache TTL + cooldown; weather cache TTL | OK |
| Credentials | Secrets masked in Actions logs | OK |
| Actions permissions | **No `permissions:` block** | Medium |
| Cron/timezone | UTC cron, no timezone specified | Low — acceptable |
| Public trigger exposure | `workflow_dispatch` with `reset_source_locks` input | Low — manual only |
| Independent deployability | Crawler has own Dockerfile + settings.py | OK |

**Recommended simplest reliable runtime:** Keep `news-collector.yml` on GitHub Actions (already working, masked secrets, concurrency guard). Do **not** add a separate scheduler service. Reduce cron to `*/30 * * * *` if provider rate limits are tight.

---

## 11. External Provider Audit

| Provider | Key | Rate limit | Timeout/retry | Cache | Outage fallback | Attribution |
|----------|-----|------------|---------------|-------|-----------------|-------------|
| Open-Meteo (weather/geocoding/air quality) | None (public) | Public limits | Connect/read timeouts configured | TTL cache | Stale cache → 503 if uncached | "Open-Meteo" (UI panel) |
| OpenAQ | `OPENAQ_API_KEY` | Provider limits | Timeouts configured | TTL cache | Graceful degradation | In attribution modal |
| Nebula Metals (gold/silver) | `NEBULA_API_KEY` | Provider limits | Timeouts; 10-min TTL | Shared cache | Last-good data + "stale" status | In attribution modal |
| Retail Gold API | `RETAIL_GOLD_API_KEY` | Provider limits | Timeouts configured | — | Graceful | — |
| The News API | `THENEWSAPI_API_KEY` | Provider limits | Connect/read timeouts; cooldown | — | — | Source attribution |
| Crawler (publishers) | None (public sites) | robots.txt + 3s delay + concurrency 1 | — | — | — | Honest UA; only policy-permitted domains |

All provider URLs hardcoded to HTTPS; env overrides server-side only; no user-controlled URL fetching → **low SSRF risk**.

**Recommendation:** Add provider attribution links in the UI attribution modal (already has a modal; verify all providers listed). Add terms-of-service links for crawled publishers.

---

## 12. Smoke-Test Checklist (run after deploy)

1. `GET https://<render>.onrender.com/api/v1/health/ready` → 200
2. `GET https://<vercel>.vercel.app/api/v1/news` → 200, JSON envelope (may be empty until first Action run)
3. `GET https://<vercel>.vercel.app/api/v1/weather?lat=...&lon=...` → 200
4. `GET https://<vercel>.vercel.app/api/v1/market/pulse` → 200 with gold/silver rates
5. Globe loads Cesium tiles (no CORS errors in browser console)
6. `POST /api/v1/collection/trigger` on Render → **401/403** (after auth fix) — confirms unauthenticated access is blocked
7. `POST /api/v1/processing/trigger` → **401/403** (after auth fix)
8. Browser console: no 403 CORS errors from Vercel → Render
9. Neon: `processed_articles` table has rows after first `news-collector` run
10. `.env` locally uses `#` comments (not `//`) — `docker compose config` valid

---

## 13. Dashboard-Verification Items (not inspected live — do not assume)

| Item | Where to verify |
|------|-----------------|
| Render service type (web vs worker), region, plan (free vs paid), sleep behavior | Render dashboard |
| Render health-check path and auto-deploy on push | Render dashboard |
| Neon plan, connection limit, concurrent connections, backup retention | Neon dashboard |
| Vercel project build command (`npm run build`), Node version, env var scoping (Production vs Preview vs Development) | Vercel dashboard |
| GitHub Actions secret names match code expectations | GitHub repo Settings → Secrets and variables → Actions |

---

## 14. Prioritized Pre-Deployment Checklist

### P0 — Do not deploy until fixed
- [ ] Add Spring Security or API-key guard on all mutation endpoints (C-1)
- [ ] Remove `@CrossOrigin(origins = "*")` from `GeographicIntelligenceController` (C-2)
- [ ] Clamp `batchSize`/`maxDurationSeconds` in `ProcessingController.trigger` to match `CollectionController` (C-3)

### P1 — Fix before or immediately after first deploy
- [ ] Add `render.yaml` and `vercel.json` (H-1)
- [ ] Add `engines.node` to `apps/web/package.json` (H-2)
- [ ] Add security headers to `next.config.mjs`; re-enable `swcMinify` (H-3)
- [ ] `npm install` + `overrides` for `dompurify`; plan Next.js major upgrade (H-4)
- [ ] Fix local `.env` `//` → `#` comments (H-5, untracked only)
- [ ] Remove duplicate `PORT` from root `.env.example` (H-6)
- [ ] Add `permissions:` block to GitHub Actions workflows (M-1)
- [ ] Set `X-Crawler-Key` always or document loopback-only binding (M-5)

### P2 — Fix before production traffic
- [ ] Add `rel="noopener noreferrer"` to all `target="_blank"` (L-1)
- [ ] Add Next.js `not-found.tsx` / `error.tsx` (L-2)
- [ ] Add `robots.ts` / `sitemap.ts` route handlers (M-4)
- [ ] Add unit tests for `escapeSqlLike` (M-6)
- [ ] Run `workflow_dispatch` to seed initial data after Render + Neon are up (L-3)

### P3 — Verify via dashboards (do not assume)
- [ ] Confirm Render plan/region/sleep; confirm health check passes
- [ ] Confirm Neon connection limit ≥ expected pool (backend 5 + web 5 + crawler)
- [ ] Confirm Vercel build command is `npm run build`, not `next build`
- [ ] Confirm no `NEXT_PUBLIC_NEON_DATABASE_URL` set on Vercel
- [ ] Confirm GitHub Actions secrets are set and masked

### P4 — Post-deploy smoke tests
- [ ] Run section 11 smoke-test checklist
- [ ] Confirm `news-collector.yml` first run populates Neon
- [ ] Confirm homepage loads without Render dependency (news/weather/market)

---

**End of report.** This is a read-only audit; no files were modified. All test/build results above were executed and exit codes recorded (0 = success).
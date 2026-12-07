# EARTHPULSE Phase 13T-A — Free-Tier Cloud Deployment Architecture Audit

**Phase:** 13T-A — Free-Tier Cloud Deployment Architecture Audit & Preparation  
**Date:** 2026-12-04  
**Base Branch:** `main` (`8ce24a6`)  
**Hosted Deployment Status:** **NOT DEPLOYED IN THIS ENVIRONMENT** (Audit and repository preparation completed and verified locally; hosted GitHub/Neon/Render/Vercel setup requires external cloud accounts and secrets.)

---

## 1. Current Architecture & Verified Code Findings

Inspection of the full stack across `.github/workflows/news-collector.yml`, `services/api`, `services/crawler`, `apps/web`, and Flyway `V1`–`V9` confirms:

1. **Scheduled Collection & Processing Are Already Decoupled From Web Traffic**:
   - [`.github/workflows/news-collector.yml`](../.github/workflows/news-collector.yml) runs on cron `'7,37 * * * *'` (`workflow_dispatch` also supported) with `concurrency` protection (`earthpulse-news-collector`) and executes cleanly without an online Spring Web server:
     - **`db-config` step**: Normalizes `SPRING_DATASOURCE_URL` / `DATABASE_URL` (`postgres://`, `postgresql://`, or `jdbc:postgresql://`), strips embedded `user:pass@` into `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` for JDBC compatibility, reconstructs `py_url` for Scrapy, masks all secret values (`::add-mask::`), and preserves SSL query parameters (`?sslmode=require`).
     - **Stage 1 (`rss-collect`)**: Runs `java -jar ... --spring.main.web-application-type=none --earthpulse.collection.mode=SCHEDULED` (`CollectionRunner`), applying Flyway `V1`–`V9`, bootstrapping seeded publishers if the database is empty, and collecting due RSS feeds within `240s`.
     - **Stage 2 (`scrapy-crawl`)**: Runs `python -m crawler.scheduling.runner --mode ALL --max-articles 15 --timeout 90` (`services/crawler`, `psycopg` v3), honoring `robots.txt`, crawl delays, SSRF protections, and `ALLOWED` source policy (`continue-on-error: true`).
     - **Stage 3 (`process-drain`)**: Runs `java -jar ... --spring.main.web-application-type=none --earthpulse.processing.mode=SCHEDULED` (`ProcessingRunner`), draining pending RSS and Scrapy items into `processed_articles`.
2. **PostGIS & Flyway `V1`–`V9` Compatibility With Neon PostgreSQL**:
   - [`V1__init_spatial_schema.sql`](../services/api/src/main/resources/db/migration/V1__init_spatial_schema.sql) calls `CREATE EXTENSION IF NOT EXISTS postgis;`. (`postgis_topology` exists only in local Docker [`init.sql`](../infrastructure/docker/init.sql), not in Flyway migrations.)
   - `V4`–`V8` use standard PostgreSQL `gen_random_uuid()`, `JSONB`, B-tree, GIN (`idx_processed_articles_fts`), and GiST (`idx_processed_articles_location`) indexes plus the `trg_processed_articles_location` coordinate trigger (`V7`).
   - [`V9__phase_13r_publisher_expansion.sql`](../services/api/src/main/resources/db/migration/V9__phase_13r_publisher_expansion.sql) idempotently populates the 17 `ALLOWED` publishers and keeps HTTP 403 / robots-restricted publishers inactive (`active = false`).
   - All `V1`–`V9` statements use managed-Postgres/Neon-compatible SQL without superuser-only syntax.
3. **Crawler Runtime Requirements (`services/crawler`)**:
   - Python 3.13 + Scrapy `>=2.11.0`, `pydantic-settings`, `psycopg[binary]` v3. `config/settings.py` already normalizes `postgres://`, `postgresql://`, and `jdbc:postgresql://` env vars (`EARTHPULSE_CRAWLER_DATABASE_URL`, `DATABASE_URL`, or `SPRING_DATASOURCE_URL`).
   - No continuous crawler worker is required because Stage 2 runs bounded batches inside GitHub Actions.
4. **Frontend Configuration (`apps/web`)**:
   - [`apps/web/src/lib/api.ts`](../apps/web/src/lib/api.ts) reads `NEXT_PUBLIC_API_BASE_URL` (defaulting to `http://localhost:8080/api/v1` for local development) at Next.js build time.
   - `NewsDrawer` (`GET /api/v1/news/feed`) and `EnvironmentalDetailPanel` (`GET /api/v1/news/feed/location`) read exclusively from PostgreSQL-backed first-party endpoints; GDELT is neither primary nor fallback in active news UI views.
   - Cross-process cache invalidation (`CROSS_PROCESS_WATERMARK_INTERVAL`, 5s count/timestamp check in `PersonalizedDiscoveryService` and `FirstPartyFeedService`) prevents stale in-JVM caches when GitHub Actions commits new articles into shared PostgreSQL.
5. **Cloud Readiness Gaps Discovered Before Remediation**:
   - `services/api` lacked a `Dockerfile` (needed for Java 21 hosting on Render Free) and a `prod` Spring profile disabling demo fixture seeding (`SEED_DEMO_DATA` previously defaulted to `true` in `application.yml`).
   - `server.port` in `application.yml` read only `SERVER_PORT`, ignoring Render's injected `PORT` variable.
   - `services/api` had no JVM `EnvironmentPostProcessor` to parse raw `DATABASE_URL=postgresql://user:pass@host/db` directly if deployed on Render without a wrapper script, and lacked Hikari `idle-timeout`/`max-lifetime`/`keepalive-time` settings friendly to Neon's 5-minute compute suspend.
   - `WebConfig` used `.allowedOrigins(...)`, rejecting wildcard preview patterns like `https://*.vercel.app` in `CORS_ALLOWED_ORIGINS`.
   - `/api/v1/health` returned static `"UP"` without verifying PostgreSQL connectivity (only `/actuator/health` probed DB).
   - No `apps/web/.env.example` existed for Vercel configuration guidance.

---

## 2. Exact Cause of City-News Loading Delay

Tracing `apps/web/src/app/page.tsx`, `EnvironmentalDetailPanel.tsx`, and `services/api`:

1. **Endpoints Called When a Location / City Opens**:
   - Selecting a location triggers two concurrent frontend requests to `NEXT_PUBLIC_API_BASE_URL`:
     1. `GET /api/v1/weather/context?lat={lat}&lon={lon}` (`WeatherController` → `WeatherService.getLocationContext`), which makes sequential external HTTP calls on cache miss to Open-Meteo Forecast, Open-Meteo Air Quality, OpenAQ (if configured), and RainViewer (up to `5–10s` timeouts each when uncached).
     2. Immediately on mount inside `EnvironmentalDetailPanel` (`useEffect`), `GET /api/v1/news/feed/location?city=...&region=...&country=...&countryCode=...&timespan=48h...` (`FirstPartyFeedController.getLocationFeed` → `FirstPartyFeedService.getLocationFeed` → `PersonalizedDiscoveryService.discoverLocationFeed`).
2. **Are City-News Results Already Stored & Queryable Without Live Crawling or GDELT?**:
   - **Yes.** `discoverLocationFeed` executes **zero live publisher HTTP crawls and zero GDELT calls**. All articles, publishers, locations, categories, and PostGIS `location` points already reside in `processed_articles`.
3. **Database Queries Inside `GET /api/v1/news/feed/location`**:
   - On an uncached city/timespan key (`loc:<timeRange>:<city>:...`), `discoverLocationFeed` runs:
     - `ProcessedArticleRepository.findLocationMatchedWithPublisherAfter(...)` (JPQL `LIKE` matching city/alias/region/country with `LEFT JOIN FETCH`, capped at `300` rows).
     - `ProcessedArticleRepository.findIdsWithinRadiusAfter(...)` + `findWithPublisherByIdIn(...)` (native PostGIS `ST_DWithin` + `ST_Distance` using GiST `idx_processed_articles_location`, capped at `150` rows).
     - `snapshotRepository.findAllByOrderByCalculatedAtDesc(PageRequest.of(0, 50))` and `correlationService.findCandidateEvents()`.
     - `FirstPartyFeedService.getCollectionStatus()` (aggregate telemetry counts/timestamps cached for `15s`).
   - Once Spring Boot and PostgreSQL are warm, these queries execute cleanly against existing indexes; on cold start, `getCollectionStatus()` + Flyway check + `PublisherRegistryService.@PostConstruct` count query + external weather HTTP calls + PostGIS warm-up run concurrently.
4. **Root User-Facing Bottleneck**:
   - The multi-decade-feeling delay (`~30–60+ seconds`) after idle periods comes from **waking a sleeping Render Free container** (JVM 21 startup + Spring Boot + Hibernate ORM/Spatial metamodel initialization + Hikari pool initialization + Flyway schema validation), compounded briefly by **Neon Free compute wake-up** (~`0.5–2s` after 5 min idle). Because city news currently routes through Render Free just like weather and intelligence APIs, users cannot read already-collected PostgreSQL news until the sleeping Render JVM finishes booting.

---

## 3. Free-Tier Architecture Evaluation & Recommendation

### Alternative A — Vercel Frontend → Render Free Spring API → Neon (+ GitHub Actions Collector → Neon)
- **Pros:**
  - Zero business logic duplication: reuses `PersonalizedDiscoveryService`, `PersonalizedRelevanceEngine`, `GeographicKnowledgeRegistry`, deduplication, breaking-news corroboration, weather proxy caching, USGS/GDACS ingestion, and archive endpoints directly in Java.
  - Deployable immediately using existing code, [Dockerfile](../services/api/Dockerfile), and `application-prod.yml`.
- **Cons:**
  - Render Free spins down web services after ~15 minutes of inactivity. First visitor (on homepage `/api/v1/health`, `/api/v1/events`, or location popup `/api/v1/news/feed/location`) waits ~`30–60+` seconds for cold boot.
  - Render Free 512MB RAM limit requires bounded JVM flags (`-XX:MaxRAMPercentage=75.0 -XX:+UseSerialGC`) and small Hikari pools.

### Alternative B — Vercel Frontend → Secure Vercel Server-Side Feed Routes → Neon (for News Read Paths), With Render Free for Other Backend Functions (+ GitHub Actions Collector → Neon)
- **Pros:**
  - Serverless Next.js Route Handlers (`/api/news/feed`, `/api/news/feed/location`, `/api/news/feed/status`) boot in sub-second time and query pre-processed `processed_articles` directly from Neon's PgBouncer `-pooler` endpoint without waking a sleeping Render Free JVM.
  - News latency becomes purely Neon compute wake (`~0.5–2s` if suspended) + indexed PostgreSQL query execution (`<200ms` warm).
  - Keeps `DATABASE_URL` strictly server-side in Vercel runtime environment variables (never exposed to browser `NEXT_PUBLIC_*`).
- **Cons / Free-Tier Constraints:**
  - `apps/web/package.json` currently contains zero SQL drivers (`@neondatabase/serverless` or `pg`).
  - `PersonalizedRelevanceEngine` + `PersonalizedDiscoveryService` (~1,150+ lines) implement complex deduplication, wire-group collapse, 100+ city geolocation alias matching, breaking velocity heuristics, and preference boosting. Re-implementing only a read-focused SQL/TypeScript projection on Vercel risks subtle ranking divergence unless scoped strictly to read-only feed/location SQL projections using `processed_articles` + `news_publishers` + `publisher_sources` while delegating complex analytics/archive/weather/ingestion to Render.
  - Requires Neon pooled connection string (`-pooler` hostname) to avoid exhausting PostgreSQL connections across concurrent Vercel serverless invocations.
  - Render Free still experiences cold starts on `/api/v1/weather/context`, `/api/v1/locations/search`, `/api/v1/events`, and `/api/v1/archive/*`.

### Alternative C — Always-On Free VM / Alternative Container Host (Oracle Always Free / Fly / Koyeb)
- Evaluated against existing repository support: not configured or verified in repo, adds platform-specific ops/networking outside target Vercel + Neon + GitHub Actions (+ optional Render Free) architecture.

### Phase 13T-A Recommendation
- **Immediate Deployment Baseline:** **Alternative A** works out of the box with the preparation hardening added in this phase (`services/api/Dockerfile`, `application-prod.yml`, `DatabaseUrlEnvironmentPostProcessor`, `/api/v1/health/ready`, CORS patterns), accepting Render Free's ~`30–60s` cold-start trade-off.
- **Recommended Architecture for Fast News Retrieval (Next Implementation Phase 13T-B):** Adopt **Alternative B cleanly scoped for read-only news delivery**: introduce server-side Next.js API routes in `apps/web/src/app/api/news/**` querying `processed_articles` + `news_publishers` + `publisher_sources` via Neon's `-pooler` TLS connection (`DATABASE_URL` server-only), leaving collection/processing on GitHub Actions (`news-collector.yml`) and weather/events/corroboration/archive on Render Free. This eliminates Render cold-start latency on city-news and Global News reads without introducing paid tiers or paid workers.

---

## 4. Preparation Changes Made in Phase 13T-A

All changes preserve existing local Docker development (`127.0.0.1:5433`, `http://localhost:8080/api/v1`, `http://localhost:3000`):

1. **Cloud Database URI Normalization (`DatabaseUrlEnvironmentPostProcessor`)**:
   - Added [`DatabaseUrlEnvironmentPostProcessor.java`](../services/api/src/main/java/com/earthpulse/api/config/DatabaseUrlEnvironmentPostProcessor.java) and registered via [`spring.factories`](../services/api/src/main/resources/META-INF/spring.factories).
   - Converts raw `postgres://` or `postgresql://user:pass@host/db` (`DATABASE_URL` or `SPRING_DATASOURCE_URL`) into clean `jdbc:postgresql://host[:port]/db?...`, injects TLS `?sslmode=require` for non-local hosts when absent, extracts credentials into `spring.datasource.username`/`password` without embedding secrets in JDBC URLs or logging passwords, and skips local `localhost`/`127.0.0.1` JDBC setups.
   - Covered by [`DatabaseUrlEnvironmentPostProcessorTest.java`](../services/api/src/test/java/com/earthpulse/api/config/DatabaseUrlEnvironmentPostProcessorTest.java) (3 unit tests).
2. **DB-Aware Readiness Check (`/api/v1/health/ready`)**:
   - Extended [`HealthController.java`](../services/api/src/main/java/com/earthpulse/api/health/HealthController.java) with `GET /api/v1/health/ready` verifying live PostgreSQL connectivity (`SELECT 1`), returning `200 OK` (`status: "READY", database: "UP"`) or `503 SERVICE_UNAVAILABLE` (`status: "NOT_READY", database: "DOWN"`), while keeping fast `GET /api/v1/health` intact.
   - Added MockMvc verification in [`HealthControllerTest.java`](../services/api/src/test/java/com/earthpulse/api/health/HealthControllerTest.java).
3. **Render Port, Hikari Neon Pooling, Production Profile & Container Build**:
   - Updated [`application.yml`](../services/api/src/main/resources/application.yml) (`server.port: ${PORT:${SERVER_PORT:8080}}`, configurable Hikari `maximum-pool-size`, `minimum-idle`, `idle-timeout`, `max-lifetime`, `keepalive-time`).
   - Added [`application-prod.yml`](../services/api/src/main/resources/application-prod.yml) (`SPRING_PROFILES_ACTIVE=prod`: disables demo data seeding `SEED_DEMO_DATA:false`, keeps collection/processing `NONE`, caps default Hikari pool at `5` max / `1` min idle for Neon Free).
   - Added [`services/api/Dockerfile`](../services/api/Dockerfile) (multi-stage Eclipse Temurin 21 JDK/JRE non-root build tuned with `-XX:MaxRAMPercentage=75.0 -XX:+UseSerialGC` and readiness `HEALTHCHECK`).
4. **CORS Origin Patterns for Cloud Previews**:
   - Updated [`WebConfig.java`](../services/api/src/main/java/com/earthpulse/api/config/WebConfig.java) from `.allowedOrigins(...)` to `.allowedOriginPatterns(...)` so `CORS_ALLOWED_ORIGINS` supports comma-separated exact URLs and wildcard patterns (e.g., `https://*.vercel.app`).
5. **Cloud Environment Templates (Zero Secrets)**:
   - Updated root [`.env.example`](../.env.example) with Render `PORT`, Neon pooled `DATABASE_URL` usage notes, Hikari parameters, and production profile settings.
   - Created [`apps/web/.env.example`](../apps/web/.env.example) documenting Vercel `NEXT_PUBLIC_API_BASE_URL` and explicit prohibitions against `NEXT_PUBLIC_*` private credentials.

---

## 5. Manual Cloud Setup Still Required

Hosted cloud services cannot be provisioned or triggered from this local workspace (`git remote -v` is unconfigured). Complete these manual steps when deploying:

1. **Neon PostgreSQL + PostGIS**:
   - Provision a Neon free project (`PostgreSQL 16`) and verify PostGIS works cleanly (`CREATE EXTENSION IF NOT EXISTS postgis;` runs on Flyway V1).
   - Copy both **direct** connection string (for Flyway migrations / collector DDL) and **pooled (`-pooler`)** `?sslmode=require` connection string (for serverless/web connections).
2. **GitHub Repository & Scheduled Collector Secrets**:
   - Attach remote origin, push `main`, and add GitHub Actions **Secrets** (never Variables):
     - `DATABASE_URL` (Neon connection string with `?sslmode=require`; or `SPRING_DATASOURCE_URL` + `SPRING_DATASOURCE_USERNAME` + `SPRING_DATASOURCE_PASSWORD`).
   - Run **Actions → EARTHPULSE News Collection Engine → Run workflow** manually first to initialize Flyway `V1`–`V9` and seed initial articles.
3. **Render Free Web Service (`services/api`)**:
   - Create a Docker Web Service pointing to root directory `services/api` (`services/api/Dockerfile`).
   - Set environment variables: `SPRING_PROFILES_ACTIVE=prod`, `DATABASE_URL` (secret), `CORS_ALLOWED_ORIGINS=https://<your-vercel-domain>,https://*.vercel.app` (or exact preview URLs), `INGESTION_SCHEDULER_ENABLED=false` (recommended on sleeping free dyno unless needed while awake).
   - Configure Render Health Check Path to `/api/v1/health/ready`.
4. **Vercel Frontend (`apps/web`)**:
   - Create a Vercel project with Root Directory `apps/web`.
   - Set `NEXT_PUBLIC_API_BASE_URL=https://<your-render-app>.onrender.com/api/v1` (redeploy after setting so static client bundles inline the Render URL).

---

## 6. Free-Tier Limitations & Honest Operational Caveats

- **Render Free Spin-Down & Cold Start**: Free Web Services sleep after ~15 minutes without inbound traffic; initial requests experience ~`30–60+` seconds JVM wake-up delay. Free instances also cap memory (~512MB RAM).
- **Neon Free Scale-to-Zero & Connection Limits**: Idle compute suspends after 5 minutes (adding ~`0.5–2s` first-query resume delay) and enforces strict free storage/compute-hour/connection limits (`maximum-pool-size=5` in `application-prod.yml` avoids connection exhaustion).
- **GitHub Actions Cron Budget & Drift**:
  - `.github/workflows/news-collector.yml` schedule `'7,37 * * * *'` triggers ~`48 runs/day` (~`1,440 runs/month`). On a **public** repository, standard Ubuntu runners are free/unlimited; on a **private** repository (GitHub Free quota: `2,000` minutes/month), `~2.5 min/run × 1,440 runs ≈ 3,600 min/month` would exceed private free minutes unless widened (e.g., hourly `'7 * * * *'`).
  - GitHub cron schedules may experience queuing jitter (often `5–20+` minutes during peak UTC hours); zero-delay or exact-minute ingestion is not guaranteed.
- **No Hosted Cloud Smoke Executed Here**: All verification below ran cleanly against local Docker PostgreSQL (`earthpulse-postgres` on `127.0.0.1:5433`), local JUnit/MockMvc/SpringBootTest, local pytest, and local Next.js build tooling.

---

## 7. Verification Results (Post-Final Edit)

| Check | Command | Observed Output |
|---|---|---|
| Backend Maven Suite (includes PostgreSQL + PostGIS integration tests, `DatabaseUrlEnvironmentPostProcessorTest`, `HealthControllerTest`) | `mvn -f services/api/pom.xml test -o` | **459 tests run, 0 failures, 0 errors, 0 skipped** (`BUILD SUCCESS`) |
| Python Crawler Suite | `services/crawler/.venv/bin/pytest services/crawler/tests` | **51 passed in 1.33s** |
| Frontend Vitest Suite | `npm --prefix apps/web test -- --run` | **20 test files passed, 261 tests passed** |
| Frontend ESLint | `npm --prefix apps/web run lint` | **No ESLint warnings or errors** |
| Frontend Production Build | `npm --prefix apps/web run build` | **Compiled, type-checked, 4/4 static pages generated (`exit 0`)** |
| Secret Scan (`git grep` + modified/untracked `grep`) | Secret pattern regex across tracked & new files (excluding untracked local `.env`) | **Clean** (no hardcoded credentials, tokens, or real passwords) |

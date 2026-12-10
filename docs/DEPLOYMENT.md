# EARTHPULSE — Deployment Guide

> This guide describes a deployment topology supported by the repository's code and Dockerfiles. **No live deployment was performed while preparing this documentation.** Verify every provider setting in your own accounts.

---

## 1. Target topology

```mermaid
flowchart LR
    Browser["Browser"] -->|HTTPS| Vercel["Vercel<br/>Next.js UI + /api/v1 routes"]
    Vercel -->|TLS SQL| Neon[("Neon<br/>PostgreSQL + PostGIS")]
    Browser -->|HTTPS| Render["Render<br/>Spring Boot API container"]
    Render -->|TLS SQL| Neon
    GHA["GitHub Actions<br/>cron + external trigger"] --> Neon
    GHA --> Java["Java collector / processor"]
    GHA --> Crawler["Python Scrapy crawler"]
```

| Tier | Suggested host | Artifact |
| :--- | :--- | :--- |
| Web UI + same-origin data routes | Vercel | `apps/web` (Next.js 14) |
| Database | Neon | Managed PostgreSQL 16 + PostGIS |
| Deep API | Render (Docker) | `services/api/Dockerfile` |
| Scheduled ingestion/processing | GitHub Actions | `.github/workflows/news-collector.yml` |
| Optional crawler service | Render/container | `services/crawler/Dockerfile` |

The web tier and Actions share the same database. This is what makes first-party news visible without routing reads through the Java API.

---

## 2. Prerequisites

- A GitHub repository with Actions enabled.
- A Neon project with PostGIS enabled.
- A Vercel project connected to `apps/web`.
- A Render web service (or any container host) for the Spring Boot API.
- Provider keys only if you want optional features (Cesium Ion, OpenAQ, Nebula, TheNewsAPI).

---

## 3. Database (Neon)

1. Create a Neon project (PostgreSQL 16).
2. Enable PostGIS:

   ```sql
   CREATE EXTENSION IF NOT EXISTS postgis;
   ```

3. Collect two connection strings:
   - **Pooled** (`-pooler` host, `sslmode=require`) for serverless Next.js.
   - **Direct** (or pooled) for Flyway/Actions, depending on your Neon plan.
4. Keep credentials server-side. Never place them in `NEXT_PUBLIC_*`.

Flyway runs automatically when the Spring Boot API or the Action's Java process starts. The Action's first stage also applies schema/migrations. `ddl-auto: validate` ensures the code never silently changes the schema.

> If you run the crawler before the API has migrated the schema, start the API (or run the Action) first.

---

## 4. Vercel (web tier)

### 4.1 Project settings

- **Root directory:** `apps/web`
- **Framework preset:** Next.js
- **Build command:** `npm run build` (the `prebuild` step copies Cesium assets)
- **Install command:** `npm ci` (or `npm install`; a lockfile is committed)

### 4.2 Environment variables

| Variable | Required | Notes |
| :--- | :--- | :--- |
| `NEON_DATABASE_URL` | yes | Server-only pooled Neon URL with TLS. |
| `BACKEND_API_URL` | optional | Server-only Spring API base for the same-origin proxy, e.g. `https://<api>.onrender.com/api/v1`. Defaults to the production Render URL when unset. |
| `NEXT_PUBLIC_API_BASE_URL` | deprecated | No longer required by the frontend; kept only for older deployments. |
| `NEXT_PUBLIC_CESIUM_ION_TOKEN` | optional | Public imagery token; falls back to token-free imagery. |
| `OPEN_METEO_WEATHER_URL`, `OPEN_METEO_AQ_URL`, `OPEN_METEO_GEOCODING_URL` | optional | Defaults are built in. |
| `RAIN_VIEWER_URL`, `RAIN_VIEWER_ENABLED` | optional | Defaults are built in. |
| `OPENAQ_API_KEY` | optional | Enables ground stations; empty = disabled. |
| `NEBULA_API_KEY` | optional | India retail metals; empty = spot only. |
| `RETAIL_GOLD_FEED_URL`, `RETAIL_GOLD_API_KEY` | optional | Permitted retail jeweller feed. |
| `DATABASE_URL` | optional | Fallback if `NEON_DATABASE_URL` is absent. |

Do **not** add `SPRING_DATASOURCE_PASSWORD` or any other backend secret to Vercel client-exposed variables.

### 4.3 Verify

```bash
curl -s https://<web-host>/api/v1/news/countries
curl -s "https://<web-host>/api/v1/news/feed?timeRange=24h&size=5"
curl -s "https://<web-host>/api/v1/weather/point?lat=19.07&lon=72.88"
curl -s "https://<web-host>/api/v1/market/pulse?country=IN"
```

A `503`/safe error with a clear message is acceptable when the DB or a provider is unavailable; a fabricated payload is not.

---

## 5. Render (Spring Boot API)

### 5.1 Service

- **Environment:** Docker
- **Dockerfile path:** `services/api/Dockerfile`
- **Health check path:** `/api/v1/health/ready`
- **Port:** Render provides `PORT`; the image respects it.
- **Instance size:** the image is tuned for a 512 MB free-tier container (`-XX:MaxRAMPercentage=75`, serial GC).

### 5.2 Environment variables

| Variable | Required | Notes |
| :--- | :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | yes | `prod` |
| `SPRING_DATASOURCE_URL` | yes | JDBC URL (`jdbc:postgresql://…?sslmode=require`). |
| `SPRING_DATASOURCE_USERNAME` | yes | DB user. |
| `SPRING_DATASOURCE_PASSWORD` | yes | DB password. |
| `CORS_ALLOWED_ORIGINS` | yes | Your Vercel origin(s), comma-separated. |
| `EARTHPULSE_COLLECTION_MODE` | yes | `NONE` on the web service (Actions collects). |
| `EARTHPULSE_PROCESSING_MODE` | yes | `NONE` on the web service. |
| `SEED_DEMO_DATA` | yes | `false` in production. |
| `INGESTION_SCHEDULER_ENABLED` | optional | `true` if you want the API to poll hazard feeds; otherwise Actions/another worker. |
| `THENEWSAPI_API_KEY` | optional | Secondary news provider. |
| `OPENAQ_API_KEY` | optional | Ground stations. |
| `DB_POOL_MAX_SIZE` | optional | Default 5 in `prod`. |

`application-prod.yml` disables demo seeding and sets collection/processing to `NONE` by default.

### 5.3 Verify

```bash
curl -s https://<api-host>/api/v1/health
curl -s https://<api-host>/actuator/health
curl -s "https://<api-host>/api/v1/news/feed?timeRange=24h&size=5"
```

---

## 6. GitHub Actions (collection and processing)

### 6.1 Repository secrets

| Secret | Required | Notes |
| :--- | :--- | :--- |
| `SPRING_DATASOURCE_URL` | one of these | JDBC or `postgresql://`; the workflow normalizes it. |
| `DATABASE_URL` | one of these | Alternative to the above. |
| `SPRING_DATASOURCE_USERNAME` | yes* | Can be embedded in the URL instead. |
| `SPRING_DATASOURCE_PASSWORD` | yes* | Can be embedded in the URL instead. |

\* The workflow errors if it cannot resolve a username/password from either the secrets or the URL.

The workflow masks normalized URLs and credentials with `::add-mask::`.

### 6.2 Schedule and behavior

- Cron: `*/10 * * * *` (UTC).
- Manual dispatch inputs: `batch_size`, `max_duration_seconds`, `run_crawler`, `reset_source_locks`.
- Stages: Java SCHEDULED collection → bounded Scrapy crawl → Java processing drain.
- Concurrency group prevents overlapping runs.
- Publishes a job summary with counters and health alerts.

### 6.3 Verify a run

Open the Action run and check:

- Stage outcomes.
- `ALERT` lines for zero allowed sources or repeated complete failures.
- Archive totals and latest publication timestamp.
- `docs/operations-backup-recovery.md` for recovery procedures.

### 6.4 Reliable external trigger (recommended)

GitHub's `schedule` cron is best-effort: on free/public repositories it can be delayed for
hours, which makes the archive look stale even when every stage is healthy. Keep the cron as a
baseline, and add an external scheduler that dispatches the **same** workflow through a
server-only Vercel route.

1. Create a fine-grained GitHub PAT scoped to `RudraMandloi834/EARTHPULSE` with
   **Actions: write** (and **Actions: read** for run status). Store it in Vercel as
   `GITHUB_DISPATCH_TOKEN` (server-side, **not** `NEXT_PUBLIC_*`).
2. Generate a shared secret (`openssl rand -hex 32`) and store it in Vercel as
   `COLLECTOR_TRIGGER_SECRET`.
3. Optionally set `GITHUB_REPOSITORY` and `GITHUB_DISPATCH_REF` (defaults:
   `RudraMandloi834/EARTHPULSE`, `main`).
4. In the external scheduler (for example cron-job.org, free tier), create a job every
   10 minutes that calls:
   - URL: `https://<web-host>/api/v1/ops/collector/trigger`
   - Method: `POST` (GET is also accepted)
   - Header: `Authorization: Bearer <COLLECTOR_TRIGGER_SECRET>`
5. Redeploy Vercel after adding the variables.

The route only dispatches `news-collector.yml`; it never duplicates collection logic. The
workflow's `concurrency` group serializes runs, and the Java collector additionally uses
database leases with `FOR UPDATE SKIP LOCKED`, so a delayed or repeated trigger cannot collect
the same source twice concurrently.

Verify:

```bash
curl -s -o /dev/null -w "%{http_code}\n" \
  -X POST -H "Authorization: Bearer $COLLECTOR_TRIGGER_SECRET" \
  https://<web-host>/api/v1/ops/collector/trigger
# 202 = dispatched, 401 = wrong secret, 503 = server env not configured
```

A `503` means the Vercel environment variables above are missing; the response never echoes
their values.

### 6.5 Freshness budget (collection → screen)

Once a source is fetched, "time to screen" is the sum of four independent delays. Knowing the
bound of each one is the only way to reason about a stale homepage.

| Layer | Bound | Where |
| --- | --- | --- |
| Collection cadence | GitHub `schedule` is best-effort; an external trigger every 2–5 min is the reliable baseline (the workflow `concurrency` group runs one job at a time and keeps one queued). | `.github/workflows/news-collector.yml` |
| In-run stage order | Stage 1 drains processing for its own RSS/API batch (30 s cap) before Stage 2 starts, so those articles are visible without waiting for the ~90 s crawl. Stage 3 then drains the Scrapy results and any backlog. | `CollectionRunner`, Stage 1 `PROCESSING_MAX_DURATION_SECONDS` |
| Server cache | Feed responses are cached 15 s; the status cache re-probes a 3-aggregate watermark after 5 s. | `firstPartyNewsService.ts`, `PUBLIC_RESPONSE_CACHE_TTL_MS` / `STATUS_CACHE_TTL_MS` |
| Browser refresh | Homepage and news drawer poll every 30 s, and focus/visibility refreshes fire when data is ≥15 s old. | `liveFeedReconciliation.ts`, `NewsDrawer.tsx`, `homepageFeedPrefetch.ts` |

Consequences:

- Worst-case display lag after a row becomes visible in SQL is ≈ 45 s (15 s cache + 30 s poll).
- The homepage 10 h window only shows rows with a non-fallback `normalized_published_at`, so a
  processed row can still be hidden until its timestamp is trustworthy. This is intentional.
- **End-to-end 1–2 min freshness is not achievable with an every-10-minutes cron.** It requires
  either the external trigger above (2–5 min cadence) or an always-on worker running
  `EARTHPULSE_COLLECTION_MODE=CONTINUOUS` with `EARTHPULSE_PROCESSING_MODE=CONTINUOUS`, which is
  an approved production configuration change (Render currently runs both as `NONE`).

---

## 7. Optional crawler container

```bash
docker build -t earthpulse-crawler services/crawler
docker run --rm -p 8090:8090 \
  -e EARTHPULSE_CRAWLER_DATABASE_URL="postgresql://…" \
  -e EARTHPULSE_CRAWLER_WORKER_ID="crawler-prod-1" \
  earthpulse-crawler
```

- The container exposes port 8090 and health-checks `/health`.
- Set `EARTHPULSE_CRAWLER_API_KEY` if the port is reachable beyond localhost.
- Prefer running it as a scheduled job rather than an always-on service.

---

## 8. Build and run locally (production mode)

```bash
# Web
cd apps/web
npm ci
npm run build
npm start

# API
cd services/api
./mvnw clean package -DskipTests
java -jar target/earthpulse-api-0.1.0-SNAPSHOT.jar

# Crawler
cd services/crawler
pip install -r requirements.txt
python crawler/api/server.py
```

---

## 9. Database migrations

- Location: `services/api/src/main/resources/db/migration/V1`–`V10`.
- Applied automatically by Flyway on API/Action startup.
- **Never edit an applied migration.** Add a new `V{n}__description.sql`.
- Back up before large migrations. See [`operations-backup-recovery.md`](operations-backup-recovery.md).

---

## 10. Post-deploy checklist

- [ ] `/api/v1/health` returns `200`.
- [ ] `/api/v1/news/feed/status` shows a valid database and recent collection.
- [ ] `/api/v1/news/feed?timeRange=10h` returns real items with publisher timestamps.
- [ ] Homepage renders skeleton and globe; no console errors.
- [ ] `/api/v1/weather/point` and `/api/v1/market/pulse` return `OK`/`PARTIAL` (not fabricated).
- [ ] CORS allows only the intended web origin.
- [ ] No secret appears in the browser bundle (`NEXT_PUBLIC_*` review).
- [ ] Actions run completes and publishes a summary.
- [ ] Optional providers show disabled/unavailable states cleanly when keys are absent.

---

## 11. Rollback

1. **Vercel** — promote the previous deployment.
2. **Render** — redeploy the previous image/commit.
3. **Database** — Flyway is forward-only; roll back schema only with a tested manual migration or restore from backup. Do not delete migrations.
4. **Actions** — disable the workflow or revert the workflow commit; scheduled runs will stop.

Document any manual SQL used during rollback.

---

## 12. Deployment limitations

- **No shared cache.** Multiple web instances duplicate provider calls and cold starts begin empty.
- **Serverless time limits.** Long provider calls or heavy queries may time out; keep route handlers bounded.
- **Free-tier cold starts** add latency to the first request.
- **The crawler/Actions require DB reachability**; private databases need network access or a runner with connectivity.
- **No built-in app authentication.** Administrative endpoints must be protected externally.
- **Provider quotas** can change; monitor logs and status endpoints.
- **No verified production deployment exists in this repository.** Treat this as a runbook, not a claim of a running service.

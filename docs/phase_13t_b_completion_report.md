# EARTHPULSE — Phase 13T-B Completion Report: Instant News Feed via Vercel + Neon

**Phase:** 13T-B — Serverless Vercel + Neon First-Party News Read Path  
**Date:** 2026-12-04  
**Base Commit:** `af56ec0` (`main`)  
**Hosted Cloud Status:** Verified end-to-end locally against PostgreSQL + PostGIS (`earthpulse-postgres`, `2,324` processed articles) with Render/Spring Boot (`:8080`) completely blocked in Playwright; live Vercel/Neon provisioning requires external cloud credentials.

---

## 1. Architecture Implemented

Ordinary news browsing now flows cleanly through same-origin Next.js Route Handlers running on the **Vercel Node.js Serverless Runtime**, querying PostgreSQL + PostGIS directly without waking or depending on the Render Free Spring Boot service:

- **Global News, Country, Category, Timeline, Search, Sort & Personalization** → `GET` / `POST /api/v1/news/feed` (`apps/web/src/app/api/v1/news/feed/route.ts`)
- **City / Location News (Hybrid PostGIS Spatial + Text/Alias)** → `GET /api/v1/news/feed/location` (`apps/web/src/app/api/v1/news/feed/location/route.ts`)
- **Collection Freshness & Publisher Coverage Telemetry** → `GET /api/v1/news/feed/status` (`apps/web/src/app/api/v1/news/feed/status/route.ts`)
- **Country Registry** → `GET /api/v1/news/countries` (`apps/web/src/app/api/v1/news/countries/route.ts`)
- **Personalized Feed Compatibility Endpoint** → `POST /api/v1/news/personalized` (`apps/web/src/app/api/v1/news/personalized/route.ts`)

Non-news endpoints (Open-Meteo weather telemetry proxying, spatial earthquake/disaster feeds, historical archive analytics, and ingestion schedulers) remain in `services/api` and GitHub Actions (`.github/workflows/news-collector.yml`). GDELT and on-demand scraping are neither called nor used as fallbacks when opening Global News or any city.

In addition, Playwright network inspection surfaced a pre-existing React hook dependency bug in [`apps/web/src/components/weather/EnvironmentalDetailPanel.tsx`](../apps/web/src/components/weather/EnvironmentalDetailPanel.tsx): inline `location` object recreation triggered duplicate location-news fetches when opening a city. Extracting scalar coordinate/name/region dependencies reduced location opening fetches from 7 down to **1 request**.

---

## 2. Files Changed & Routes Added

### Added Server & Route Modules
- [`apps/web/src/lib/server/neonDb.ts`](../apps/web/src/lib/server/neonDb.ts) — Server-only pooled `pg.Pool` manager (`NEON_DATABASE_URL`, TLS enforcement, bounded `max: 5` pool, credential redaction, safe `NeonConfigurationError`/`NeonQueryError`).
- [`apps/web/src/lib/server/newsRegistry.ts`](../apps/web/src/lib/server/newsRegistry.ts) — Country registry (24 registered nations + aliases), 14 canonical category lexicons/aliases, city aliases & verified centroids, Null Island/coordinate validation, and LIKE wildcards escaping.
- [`apps/web/src/lib/server/firstPartyNewsService.ts`](../apps/web/src/lib/server/firstPartyNewsService.ts) — Parameterized SQL query execution, PostGIS radius/distance lookup, strict non-leaking category matching, wire-cluster deduplication, factual + isolated stateless personalization scoring, watermark-invalidated neutral cache.
- [`apps/web/src/lib/server/routeHelpers.ts`](../apps/web/src/lib/server/routeHelpers.ts) — Query parameter parsing, response headers, and secret-free error mapping.
- [`apps/web/src/app/api/v1/news/feed/route.ts`](../apps/web/src/app/api/v1/news/feed/route.ts)
- [`apps/web/src/app/api/v1/news/feed/location/route.ts`](../apps/web/src/app/api/v1/news/feed/location/route.ts)
- [`apps/web/src/app/api/v1/news/feed/status/route.ts`](../apps/web/src/app/api/v1/news/feed/status/route.ts)
- [`apps/web/src/app/api/v1/news/countries/route.ts`](../apps/web/src/app/api/v1/news/countries/route.ts)
- [`apps/web/src/app/api/v1/news/personalized/route.ts`](../apps/web/src/app/api/v1/news/personalized/route.ts)

### Updated Frontend, Configuration & Tests
- [`apps/web/package.json`](../apps/web/package.json) & [`apps/web/package-lock.json`](../apps/web/package-lock.json) — Added `pg` and `@types/pg` (compatible with both Vercel Serverless Neon `-pooler` over TLS and local Docker PostgreSQL).
- [`apps/web/src/lib/api.ts`](../apps/web/src/lib/api.ts) — Switched `fetchSupportedCountries`, `fetchPersonalizedNews`, `fetchFirstPartyFeed`, `fetchFirstPartyFeedStatus`, and `fetchFirstPartyLocationNews` to same-origin `/api/v1/news/*`.
- [`apps/web/src/components/weather/EnvironmentalDetailPanel.tsx`](../apps/web/src/components/weather/EnvironmentalDetailPanel.tsx) — Stabilized `loadLocationNews` callback dependencies using scalar primitives.
- [`apps/web/src/lib/server/neonDb.test.ts`](../apps/web/src/lib/server/neonDb.test.ts) — Config resolution, TLS forcing on cloud hosts, credential redaction, and `NEXT_PUBLIC_*` exclusion tests.
- [`apps/web/src/app/api/v1/news/newsRoutes.test.ts`](../apps/web/src/app/api/v1/news/newsRoutes.test.ts) — Route handler, SQL parameterization, category isolation, Null Island/invalid coordinate rejection, public vs personalized cache isolation, empty vs `NO_MATCHES`, and 503 DB outage tests.
- [`apps/web/src/components/news/FirstPartyFeed.test.ts`](../apps/web/src/components/news/FirstPartyFeed.test.ts) — Verified same-origin `/api/v1/news/*` client calls with zero Render host dependency.
- [`apps/web/.env.example`](../apps/web/.env.example), [`.env.example`](../.env.example), and [`.gitignore`](../.gitignore).

---

## 3. Database Query Strategy

- **Driver (`pg`):** Standard `node-postgres` (`pg.Pool` cached across warm serverless invocations with `max: 5`, `idleTimeoutMillis: 15000`, `connectionTimeoutMillis: 10000`, `allowExitOnIdle: true`). Works cleanly with both Neon's `-pooler` PgBouncer endpoints over TLS (`ssl: { rejectUnauthorized: true }`) and local Docker PostgreSQL (`127.0.0.1:5433`).
- **Consolidated Queries Per Request:**
  - **Collection Status (`/status`):** Single parameterized query aggregating `news_publishers`, `publisher_sources`, `collected_articles`, `processed_articles`, `collection_runs`, `processing_runs`, and `PERCENTILE_CONT(0.5)` median publish-to-collect lag. Cached in-process for `15s` with a `5s` count/`MAX(processed_at)`/`MAX(started_at)` watermark check.
  - **Global Feed (`/feed`):** `1` parameterized SQL query joining `processed_articles p`, `news_publishers pub`, `publisher_sources src`, and `collected_articles ca` (`LIMIT 300`), using SQL pushdowns for `is_exact_duplicate = false`, timeline cutoff (`COALESCE(normalized_published_at, created_at) >= $n`), country code/title tokens, category/JSONB `matched_categories`, and escaped `LIKE` search (`q`). Runs alongside cached/1-query status (`1` SQL query when status is warm; `2` parallel queries on cold status; `0` DB feed queries on public cache hit after watermark check).
  - **City/Location Feed (`/feed/location`):** Combines structured city/alias/region/country `LIKE` clauses with native PostGIS spatial radius matching (`ST_DWithin(p.location::geography, ST_SetSRID(ST_MakePoint($lon, $lat), 4326)::geography, $radiusMeters)` + `ST_Distance(...)`) in `1` parameterized query (`LIMIT 350`), then enforces strict `LOCAL > REGIONAL > NATIONAL > UNCERTAIN` ordering.
- **Category Leakage Prevention:** Concrete unrelated categories (e.g., `SPORTS` or unrelated `GENERAL_NEWS`) never leak into explicit category queries (`TECHNOLOGY_AI`, etc.): `GENERAL_NEWS` candidates only pass if verified category keywords match.

---

## 4. Security & Caching Measures

- **Credential Isolation:** Server database URL is read strictly from `NEON_DATABASE_URL` (with fallback to `DATABASE_URL`). `NEXT_PUBLIC_*` is never read on the server DB layer. Client bundle scan across `.next/static` (`grep -rn "NEON_DATABASE_URL\|DATABASE_URL\|earthpulse_admin\|POSTGRES_PASSWORD" apps/web/.next/static`) confirmed **0** secret occurrences.
- **TLS & Parameterized SQL:** Remote hosts always require TLS (`rejectUnauthorized: true`, refusing `sslmode=disable` on remote hosts). Every filter value (city, country, category, timestamps, coordinates, `q`) is bound via `$1, $2, ...` parameters; zero SQL string concatenation of user input.
- **Safe Error Handling:** Missing or unreachable database config returns clean `503` JSON (`DATABASE_NOT_CONFIGURED` / `DATABASE_UNAVAILABLE`) with `Cache-Control: no-store` and no URI/credential/SQL exposure.
- **Caching & Personalization Isolation:**
  - **Unpersonalized Public Feeds (`personalized=false`, no preference arrays):** Cached up to `20s` in-process keyed by the exact normalized filter tuple (`route`, `country`, `region`, `city`, `latBucket`, `lonBucket`, `radiusKm`, `category`, `timeRange`, `q`, `sortBy`, `mode`, `minCorroboration`, `breakingOnly`, `developingOnly`, `deduplicate`, `page`, `size`) with HTTP `Cache-Control: public, max-age=15, s-maxage=30, stale-while-revalidate=60` and DB watermark invalidation.
  - **Personalized Requests:** Completely bypass shared public caches and emit `Cache-Control: private, no-store, max-age=0` (`X-EarthPulse-Cache: BYPASS_PERSONALIZED`) so user preferences never leak across requests or CDN edges.

---

## 5. Verification, Latency Benchmarks & Render-Independence Results

### 5.1 Automated Test Suites & Build Gates (Post-Final Edit)
| Check | Scope / Command | Result |
|---|---|---|
| Backend Maven Suite | `mvn -f services/api/pom.xml test -o` | **459 tests run, 0 failures, 0 errors, 0 skipped** (`BUILD SUCCESS`) |
| Frontend Vitest Suite | `npm --prefix apps/web test` | **22 test files passed, 279 tests passed** (`0` failures) |
| Frontend ESLint | `npm --prefix apps/web run lint` | **Passed** (`No ESLint warnings or errors`) |
| Frontend Production Build | `npm --prefix apps/web run build` | **Compiled, type-checked cleanly (`exit 0`, all 5 new `/api/v1/news/*` routes active)** |
| Python Crawler Suite | `services/crawler/.venv/bin/pytest services/crawler/tests` | **51 passed in 0.76s** |
| Client Bundle Secret Scan | `grep` across `apps/web/.next/static` | **Clean** (`0` credential matches) |

### 5.2 Measured Route Performance (Live `next start -p 3001` vs Local `earthpulse-postgres` with `2,324` Articles)
Note: Local PostgreSQL runs without network RTT or Neon autosuspend spin-up; hosted Neon Free adds regional network latency plus `~0.5–2s` resume time when a compute endpoint wakes from 5-minute idle suspend.

| Scenario / Route Call | HTTP Status | Measured Time | DB Queries Executed | Cache Status & `Cache-Control` Header |
|---|---|---|---|---|
| Global News initial (`30d`, cold pool + cold status) | `200` | **147.44 ms** | `2` (feed + status) | `MISS` · `public, max-age=15, s-maxage=30, stale-while-revalidate=60` |
| Global News repeat (`30d`, warm cache) | `200` | **6.02 ms** | `0` (feed cache hit) | `HIT` · `public, max-age=15, s-maxage=30, stale-while-revalidate=60` |
| Country filter (`country=IN`, `30d`) | `200` | **37.36 ms** | `1` | `MISS` · `public, max-age=15, s-maxage=30, stale-while-revalidate=60` |
| Category filter (`category=TECHNOLOGY_AI`, `30d`) | `200` | **36.33 ms** | `1` | `MISS` · `public, max-age=15, s-maxage=30, stale-while-revalidate=60` |
| Timeline filter (`timeRange=24h`) | `200` | **11.52 ms** | `1` | `MISS` · `public, max-age=15, s-maxage=30, stale-while-revalidate=60` |
| Search query (`q=Rupee`, `30d`) | `200` | **15.49 ms** | `1` | `MISS` · `public, max-age=15, s-maxage=30, stale-while-revalidate=60` |
| City news (`London`, `48h`, PostGIS + text) | `200` | **65.51 ms** | `1` | `MISS` · `public, max-age=15, s-maxage=30, stale-while-revalidate=60` |
| City news repeat (`London`, cache hit) | `200` | **3.04 ms** | `0` | `HIT` · `public, max-age=15, s-maxage=30, stale-while-revalidate=60` |
| City news (`Bengaluru`, `7d`) | `200` | **39.57 ms** | `1` | `MISS` · `public, max-age=15, s-maxage=30, stale-while-revalidate=60` |
| City news Null Island (`Bengaluru`, `lat=0&lon=0`) | `200` | **42.39 ms** | `1` | Ignored `(0,0)` with explicit warning; fell back to verified centroid |
| Personalized feed (`TECH`) | `200` | **32.58 ms** | `1` | `BYPASS_PERSONALIZED` · `private, no-store, max-age=0` |
| Personalized feed (`HEALTH`) | `200` | **28.82 ms** | `1` | `BYPASS_PERSONALIZED` · `private, no-store, max-age=0` |
| Feed status (`warm`) | `200` | **2.96 ms** | `0` | `HIT` · `public, max-age=10, s-maxage=15, stale-while-revalidate=30` |

### 5.3 Render-Independence Playwright Browser Check
Executed against rebuilt `http://localhost:3001` while Playwright aborted (`connectionrefused`) **every** request targeting `:8080`, `onrender.com`, `gdeltproject.org`, and `thenewsapi.com`:
- Opening Global News, switching to India, searching `"Rupee"`, testing empty query `"zzzznonexistent999"`, and opening London Location News all succeeded cleanly (`status: "RENDER_INDEPENDENT_PASS"`).
- Browser issued **6** same-origin requests (`/api/v1/news/countries`, `4× /api/v1/news/feed`, `1× /api/v1/news/feed/location`), **0** Render `/news` requests, **0** GDELT/external news requests, and **0** page errors. (Only non-news calls `/health`, `/locations/search`, `/weather/context` attempted `:8080` as expected.)

---

## 6. Vercel + Neon Deployment Setup & Remaining Limitations

1. **Neon Pooled Connection Setup:**
   - In Neon Console, copy the **Pooled connection string** (host contains `-pooler`, e.g., `postgresql://<user>:<password>@ep-...-pooler.<region>.aws.neon.tech/earthpulse?sslmode=require`).
   - Add `NEON_DATABASE_URL` cleanly in **Vercel → Project Settings → Environment Variables** (Production & Preview; do NOT prefix with `NEXT_PUBLIC_`).
   - Keep `NEXT_PUBLIC_API_BASE_URL=https://<your-render-app>.onrender.com/api/v1` for Weather, Events, and Archive routes.
   - Keep `DATABASE_URL` in GitHub Actions Secrets & Render for Flyway migrations and scheduled RSS/Scrapy ingestion.
2. **Honest Limitations:**
   - **Neon Free Cold Start:** After 5 minutes of database inactivity, Neon Free scales compute to zero; the first news query after suspension waits `~0.5–2s` (or slightly longer across regions) for Postgres wake-up before executing cleanly without waking Render.
   - **Breaking / Corroboration Snapshots & Event Correlation on Light Serverless Read:** The lightweight Vercel + Neon SQL projection preserves wire/headline deduplication, reliability weighting, PostGIS spatial city matching, and isolated personalization directly from `processed_articles` + `news_publishers` + `publisher_sources` + `collected_articles`, without computing in-memory Spring event-cluster velocity heuristics (`isBreaking = false` / `correlatedEvent = null` unless queried from Render Intelligence).
   - **Non-News Features Still Use Render Free:** Weather telemetry, Open-Meteo proxy, physical event overlays, and historical archive analytics still call `NEXT_PUBLIC_API_BASE_URL` on Render Free and remain subject to Render Free cold starts when invoked.

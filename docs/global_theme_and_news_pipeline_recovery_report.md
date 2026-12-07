# Global Neon Orbit Theme Completion & News Pipeline Recovery Report

**Date:** 2026-12-05  
**Branch:** `main` (`fe935d2` baseline)  
**Scope:** News pipeline diagnosis & recovery (Part A), Global Neon Orbit UI completion across remaining panels/controls without changing homepage layout (Part B), and full regression verification (Part C).  
**Out of Scope (Deferred):** Cinematic split-screen homepage layout implementation and production deployment.

---

## 1. Exact News Pipeline Failure Stages & Evidence

All 8 pipeline stages were audited sequentially using HTTP probes, PostgreSQL queries (`127.0.0.1:5433/earthpulse`), live crawler runs, and application logs:

| Stage | Status Before Fix | Exact Evidence Observed |
|---|---|---|
| 1. Feed Reachability | Working | Live probes returned `HTTP 200` for `thehindu.com/sitemap/googlenews/all/all.xml` (`401,796 B`, `515` entries), `thehindu.com/news/national/` (`219,934 B`), `deccanherald.com/stories.rss`, `feeds.bbci.co.uk/news/world/rss.xml`, and `thehindu.com/news/national/feeder/default.rss`. All `28` active `ALLOWED` sources showed `HEALTHY` (`last_http_status = 200`). |
| 2. Feed / HTML Parsing | Working | Scrapy XML/JSON-LD/OpenGraph extraction parsed `4/4` items cleanly (`test_spiders.py` & live `thehindu.com` test). |
| 3. Collection / Crawler Scheduling & Budget | **Failing / Starved** | (a) Local `collection_runs` showed a `~42h` gap since `2026-12-03T14:01:34Z` because `earthpulse.collection.mode` and `earthpulse.processing.mode` default to `NONE` (scheduled execution runs via `.github/workflows/news-collector.yml` or explicit CLI runs).<br>(b) In `services/crawler/config/publishers.yaml`, `thehindu.com` had `max_pages_per_run: 5`. Because `BaseNewsSpider.check_crawl_limits()` counts both the sitemap XML (`1`) and article pages (`4`), runs terminated on `max_pages_reached (5/5)` before `max_articles_per_run: 15`.<br>(c) `NewsSitemapSpider.parse_sitemap()` scheduled URLs in sitemap order without sorting newest-first or skipping already-ingested `normalized_url_hash` entries — e.g., run `bc08099a` (`2026-12-03T09:30:40Z`, `crawler-80998`) discovered `545` entries, hit `4` DB duplicates on the first 4 article fetches, hit `max_pages_reached`, and persisted **`0` articles**. |
| 4. Raw DB Insertion (`collected_articles`) | Blocked only by Stage 3 limits | When tested directly on `thehindu.com` (`2026-12-05T08:47:15Z`), `crawler-352755` inserted `4` articles (`PENDING`) before hitting `max_pages_reached (5/5)`. |
| 5. Processing Drain (`processed_articles`) | Idle in standalone web mode | Newly crawled `PENDING` rows remained unprocessed until explicit Stage 3 drain (`--earthpulse.processing.mode=SCHEDULED`) executed. |
| 6. Backend API (`:8080`) | Healthy | `GET http://127.0.0.1:8080/api/v1/news/feed/location?city=Bengaluru&...&timeRange=48h` returned `HTTP 200` (`287` elements). |
| 7. Next.js First-Party Route (`:3000/api/v1/news/feed/location`) | **Failing (`HTTP 503`)** | Probing `http://127.0.0.1:3000/api/v1/news/feed/location?...` returned **`HTTP 503 Service Unavailable`**: `{"status":"DATABASE_NOT_CONFIGURED","message":"Server database configuration is missing. Set NEON_DATABASE_URL in server environment variables."}`. |
| 8. Frontend Error vs Empty Handling | Misleading Error | `apps/web/src/lib/api.ts` (`fetchFirstPartyLocationNews`) mapped `503 DATABASE_NOT_CONFIGURED` to `null`, causing `EnvironmentalDetailPanel.tsx` (`getLocationNewsUiState`) to display `"Location news is temporarily unavailable / Unable to reach EARTHPULSE's first-party location news service."` even when PostgreSQL and Spring Boot `:8080` held live Bengaluru articles. |

---

## 2. Root Causes & Applied Fixes

### A. Location News API & Database Configuration (`apps/web`)
- **Root Cause:** `apps/web/src/lib/server/neonDb.ts` checked only `NEON_DATABASE_URL` / `DATABASE_URL`, whereas repository `.env` uses `POSTGRES_*` and `SPRING_DATASOURCE_*`, and `apps/web` had no `.env.local`. When `/api/v1/news/*` responded with `503 DATABASE_NOT_CONFIGURED`, client fetch helpers in `apps/web/src/lib/api.ts` returned `null` without trying the configured first-party Spring Boot backend (`API_BASE_URL`).
- **Fixes:**
  1. `apps/web/src/lib/server/neonDb.ts`: Extended `resolveNeonConnectionConfig()` (strictly server-side; never reading `NEXT_PUBLIC_*`) to fall back cleanly from `NEON_DATABASE_URL` -> `DATABASE_URL` -> `SPRING_DATASOURCE_URL` (supporting `jdbc:postgresql://` + separate username/password env vars) -> `POSTGRES_HOST`/`POSTGRES_PORT`/`POSTGRES_DB`/`POSTGRES_USER`/`POSTGRES_PASSWORD`.
  2. `apps/web/src/lib/api.ts`: Added `fetchWithDatabaseConfigFallback()` for `fetchFirstPartyFeed`, `fetchFirstPartyFeedStatus`, and `fetchFirstPartyLocationNews`. Strictly when same-origin `/api/v1/news/*` responds `503` with `status === "DATABASE_NOT_CONFIGURED"` and an HTTP(S) `API_BASE_URL` is configured, requests fall back cleanly to `${API_BASE_URL}/news/...`. True `503` service outages (`DATABASE_UNAVAILABLE` / mock `503`) still return `null` -> `REQUEST_FAILED`, while `NO_MATCHES` and `EMPTY` remain distinct states.
  3. Local gitignored `apps/web/.env.local` configured cleanly against local PostgreSQL (`127.0.0.1:5433/earthpulse`) without storing credentials in git.
  4. Added unit tests in `apps/web/src/lib/server/neonDb.test.ts` and `apps/web/src/components/weather/LocationNewsMigration.test.ts`.

### B. Scrapy Sitemap Crawler Budget & Duplicate Pre-Filtering (`services/crawler`)
- **Root Cause:** `max_pages_per_run: 5` on `thehindu.com` starved crawls to at most 4 articles regardless of `max_articles_per_run: 15`, and `NewsSitemapSpider` scheduled URLs without newest-first ordering or DB pre-filtering.
- **Fixes:**
  1. `services/crawler/config/publishers.yaml`: Raised `thehindu.com` `max_pages_per_run` from `5` to `25`.
  2. `services/crawler/crawler/database/article_repository.py`: Added `get_existing_url_hashes(source_id, url_hashes)` bulk SQL lookup (fail-open when DB is absent in offline unit tests).
  3. `services/crawler/crawler/spiders/sitemap_spider.py`: Updated `parse_sitemap()` to sort `<urlset>` candidates newest-first by `<news:publication_date>` / `<lastmod>`, skip URLs already persisted for `source_id` (`crawler/articles_duplicate_pre_skipped`), and cap scheduled requests cleanly within the run budget while preserving `robots.txt`, SSRF validation, `3.0s` crawl delay, and `ArticleDeduplicationPipeline`.
  4. Added regression unit test `test_sitemap_spider_prioritizes_newest_and_skips_existing_db_hashes` in `services/crawler/tests/test_spiders.py`.

---

## 3. Real Article Ingestion & API Verification

Executed the full 3-stage pipeline end-to-end against PostgreSQL (`127.0.0.1:5433/earthpulse`) on `2026-12-05`:

1. **Stage 1 — Java RSS/API Collector (`collector-74874981`, `08:50:43Z -> 08:50:49Z`, `6.09s`):**
   - `28` due sources attempted, `28` succeeded, `0` failed, `1,867` discovered, **`1,156` new articles inserted**, `711` duplicates skipped.
2. **Stage 2 — Python Scrapy Crawler (`crawler-354318`, `08:50:51Z -> 08:52:33Z`):**
   - Discovered `50` fresh URLs, hit full **`10/10` (`--max-articles 10`) persisted HTML articles** (`thehindu.com`, `Reached max article target (10/10)`), `11` session/DB duplicates skipped.
3. **Stage 3 — Java Processing Drain (`proc-worker-08be2e8b`, `08:52:41Z -> 08:54:08Z`):**
   - Processed **`1,170` pending collected articles** across 6 batches (`200+200+200+200+200+170`), **`0` failures**, `2` `REVIEW_REQUIRED`.
   - Final PostgreSQL state: `processed_articles = 3,494` (`PROCESSED = 3,492`, `REVIEW_REQUIRED = 2`), latest `normalized_published_at = 2026-12-05 08:48:02+00`, latest `processed_at = 2026-12-05 08:54:08.683587+00`, and **`10` new 48h Bengaluru-matched articles**.
4. **Live API Responses (`http://127.0.0.1:3001`):**
   - `GET /api/v1/news/feed/location?city=Bengaluru&region=Karnataka&country=India&countryCode=IN&timespan=48h&lat=12.9716&lon=77.5946&limit=5` -> **`HTTP 200 OK`**, `X-EarthPulse-News-Source: vercel-neon-direct`, `status: "OK"`, `totalElements: 327`.
   - `GET /api/v1/news/feed/location?city=McMurdoStation&country=Antarctica&timespan=24h` -> **`HTTP 200 OK`**, `status: "NO_MATCHES"`, `items: []`, `totalProcessedArticles: 3494` (proving empty states return `200 NO_MATCHES` distinct from `503` service failures).

---

## 4. Global Neon Orbit Theme Updates

Completed remaining legacy color migrations across `apps/web` (`#050711` / `#080D18` / `#0D1422` / `#121B2C` / `#26344A` / `#38BDF8` / `#3B82F6` / `#8B5CF6` / `#D946EF` / `#F472D0`) with zero remaining `slate-[0-9]`, `cyan-[0-9]`, `sky-[0-9]`, or `#080B10` classes in production UI components:

- **Resting Navbar, Search & Controls:**
  - `apps/web/src/app/layout.tsx`: `#050711` background, `#F4F7FF` text, violet selection tint.
  - `apps/web/src/components/layout/Header.tsx`: Subtle bottom blue → violet → pink accent hairline across header, `.ep-gradient-border` on brand icon mark & resting `Global News` button, `.ep-gradient-border-active` on active states, opaque `#080D18` desktop dropdown and mobile bottom sheet (`#F4F7FF` high-contrast text).
  - `apps/web/src/components/layout/LocationSearch.tsx`: Violet/blue focus ring on search input and `.ep-gradient-border` on autocomplete dropdown.
  - `apps/web/src/components/globe/GlobeLayerControls.tsx`: `.ep-gradient-border` popover styling.
- **News, Geo, Events, Intelligence & Fallback Views:**
  - `apps/web/src/components/news/NewsDrawer.tsx`: Migrated remaining `slate-*` badge (line `214`) and legacy solid cyan save CTA (`#080B10`/`#38BDF8`) to `.ep-btn-primary` and Neon Orbit tokens; updated corresponding badge expectation in `apps/web/src/components/news/FirstPartyFeed.test.ts`.
  - `apps/web/src/components/geo/GeographicIntelligenceView.tsx`: Replaced all 91 legacy `slate-*` and `cyan-*` utility classes across overview cards, sovereign tabs, category breakdown, and regional dossiers.
  - `apps/web/src/components/intelligence/EventIntelligenceDrawer.tsx`: Replaced legacy `slate-*`/`cyan-*`/`sky-*` trajectory pills, cluster cards, and corroboration/confidence badges.
  - `apps/web/src/components/events/EventListDrawer.tsx` & `apps/web/src/components/events/EventDetailPanel.tsx`: Migrated headers, filter pills, selected cards (`.ep-gradient-border-active`), and drawer chrome to Neon Orbit tokens.
  - `apps/web/src/components/news/HistoricalArchiveView.tsx`, `apps/web/src/components/intelligence/GlobalSituationSummary.tsx`, `apps/web/src/components/globe/GlobeContainer.tsx`, `apps/web/src/components/globe/GlobePlaceholder.tsx`, `apps/web/src/components/globe/WebGLFallback.tsx`: Replaced legacy dark navy/cyan chrome and loading skeletons cleanly with Neon Orbit surfaces, `.ep-gradient-border`, and `.ep-btn-primary`.

---

## 5. Verification Results

All automated checks and live Chromium browser runs executed cleanly after the final edits:

1. **Frontend Unit Tests (`npm --prefix apps/web test`):**
   - `25` test files passed, `297` tests passed, `0` failed.
2. **Frontend Lint (`npm --prefix apps/web run lint`):**
   - Exited `0` with zero ESLint warnings or errors.
3. **Frontend Production Build (`npm --prefix apps/web run build`):**
   - Exited `0` cleanly.
4. **Backend Maven Suite (`mvn -f services/api/pom.xml test -o`):**
   - `459` tests run, `0` failures, `0` errors, `0` skipped (`BUILD SUCCESS`).
5. **Python Crawler Pytest (`cd services/crawler && .venv/bin/pytest -v`):**
   - `52` passed in `1.25s` (including new sitemap newest-first & pre-deduplication test).
6. **Live Headless Chromium Checks (`:3001` production server):**
   - `verify_recovery_and_theme.mjs`: Desktop (`1440×900`) and Mobile (`390×844`) Bengaluru search -> Location panel -> News tab loaded **`30` articles**, `failedCount = 0`, `horizontalOverflow = false` (both desktop and mobile), `consoleErrors = []`, `pageErrors = []`. Category dropdown opened with opaque dark `#080D18` surface and readable `#F4F7FF` text.
   - `verify_neon_orbit.mjs` & `verify_phase14a.mjs`: Verified `rgb(5, 7, 17)` Neon Orbit background, `#050711` CSS root token, Story Glow cluster selection (`12` clusters, floating card `cardBox = { x: 677, y: 492, width: 352, height: 271 }`, SVG tether, mobile card `y: 583`), reduced-motion support (`hasMotionReduceClass = true`), and zero console/page errors.
   - Screenshots inspected directly in Playwright captures confirming visible resting header gradient accents, Global News drawer, Location News dropdown, and Mobile menu sheet.

---

## 6. Remaining Limitations

- **Homepage Layout Deferred:** Per task boundaries, `/` still renders the interactive globe platform directly; split-screen cinematic homepage layout + top-story spotlight + route separation remain for the dedicated homepage phase.
- **No Always-On Local Collector Daemon:** Local collection/crawling is designed around on-demand runs or scheduled execution (`.github/workflows/news-collector.yml` in cloud / manual CLI locally); when Spring Boot runs in standard API mode (`EARTHPULSE_COLLECTION_MODE=NONE`), periodic collection must be scheduled externally or run via CLI.
- **Publisher Scope:** Scrapy HTML crawling currently enables `thehindu.com` in `services/crawler/config/publishers.yaml` (strictly adhering to robots/policy verification), alongside the `28` active policy-verified RSS sources in `publisher_sources`.
- **Environment Files:** `apps/web/.env.local` is gitignored per repository security rules; new environments using local `apps/web` must supply `NEON_DATABASE_URL`, `POSTGRES_*`/`SPRING_DATASOURCE_*`, or run the backend API at `NEXT_PUBLIC_API_BASE_URL` (`http://localhost:8080/api/v1`) for automatic fallback.

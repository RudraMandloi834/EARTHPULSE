# EARTHPULSE — Phase 13P Completion Report
## Production Readiness & Reliability Audit

**Phase:** 13P — Production Readiness & Reliability Audit  
**Date:** 2026-12-03  
**Base Branch:** `main` (prior commit `a30b888`)  
**Scope:** End-to-end audit and reliability hardening across GitHub Actions, Java collection/processing, Python Scrapy crawler, publisher coverage, monitoring, security, and recovery documentation.

---

## 1. Current Architecture Summary

EARTHPULSE operates a modular monolith API (`services/api`, Spring Boot 3.3.5 / Java 21), a Next.js 14 TypeScript frontend (`apps/web`), a policy-compliant Scrapy crawler service (`services/crawler`, Python 3.13), and a single system-of-record PostgreSQL 16 + PostGIS 3.4 database (`compose.yaml`). Scheduled independent execution runs via GitHub Actions (`.github/workflows/news-collector.yml`) against cloud PostgreSQL secrets without requiring a local development server to remain powered on.

---

## 2. Verified GitHub Actions Execution Flow & Independence

**Inspected Workflow:** `.github/workflows/news-collector.yml`

- **Independence Verification:** GitHub Actions executes on `ubuntu-latest` runners with concurrency guard (`group: earthpulse-news-collector`, `cancel-in-progress: false`, timeout 10 minutes) using repository PostgreSQL secrets (`SPRING_DATASOURCE_URL` or `DATABASE_URL`). It does **not** require a local Spring Boot server or local machine to stay running when connected to a cloud-accessible PostgreSQL instance.
- **Pre-Audit Gaps Found & Fixed:**
  1. *Missing Processing Step:* Previously, `.github/workflows/news-collector.yml` only ran `earthpulse.collection.mode=SCHEDULED`, leaving collected rows stuck in `PENDING`. Now `COLLECTION_RUN_PROCESSING=true` (`--earthpulse.collection.run-processing-after-collection=true`) runs a bounded `ProcessingCoordinator` drain in `CollectionRunner` before clean JVM shutdown, and standalone `ProcessingRunner` also exits cleanly in `SCHEDULED` mode.
  2. *Missing Scrapy Execution:* Previously, `.github/workflows/news-collector.yml` never installed Python or invoked `services/crawler`. Now a bounded Scrapy step (`python -m crawler.scheduling.runner --mode ALL --max-articles 15 --timeout 90`, `continue-on-error: true`, 3-minute timeout) runs before Java RSS/API collection & processing.
  3. *Secret Normalization:* Normalized `postgres://`, `postgresql://`, and `jdbc:postgresql://` connection strings cleanly with GitHub log masking (`::add-mask::`).
- **Whether Scrapy is Invoked Automatically:** **Yes**, as of Phase 13P `.github/workflows/news-collector.yml` automatically executes bounded permitted crawling via `crawler.scheduling.runner --mode ALL` on schedule (`7,37 * * * *`) and `workflow_dispatch` (unless `run_crawler=false`). If remote GitHub Actions cloud execution is triggered without repository DB secrets configured, step 1 fails fast with a clear configuration error (**remote GitHub Actions cloud execution against a live cloud DB is NOT VERIFIED from this local offline workspace**; local backend-less execution using the exact CLI entrypoints was verified directly against `earthpulse-postgres`).

---

## 3. Publisher Coverage Report (21 Configured Publishers + Unconfigured Targets)

Live non-invasive HTTP GET audit using `EarthPulseBot/1.0 (+https://earthpulse.net/bot; news-audit)` on 2026-12-03 against PostgreSQL registry state:

### Classification Key
- **A. Configured and live-verified** (explicitly `ALLOWED` in DB, polled end-to-end with articles persisted & processed)
- **B. Configured, `UNCERTAIN` policy / not yet enabled in auto-polling** (HTTP probe recorded truthfully; no unauthorized polling occurred)
- **C. Restricted or unavailable** (403 Forbidden, 404 Not Found, HTML-instead-of-RSS, or timeout — strictly respected without bypass)
- **D. Not configured** (absent from `news_publishers` table)

| Publisher | Country / Region | Source Type | DB Policy (`Publisher` / `Source`) | Enabled | Live Probe Result (`2026-12-03`) | Last Success (`UTC`) | Classification |
|---|---|---|---|---|---|---|---|
| **The Hindu** (`thehindu.com`) | India (`IN`) | RSS (National, Intl, Business) + `PERMITTED_HTML` | `ALLOWED` / `ALLOWED` | `true` | RSS feeds **200 RSS/XML valid**; Scrapy sitemap **200 (545 entries)** | `2026-12-03 09:18` (RSS & Crawl) | **A. Configured & live-verified** (368 RSS + 10 Crawl articles stored) |
| **Deutsche Welle** (`dw.com`) | Germany (`DE`) | RSS (`DW World News`) | `ALLOWED` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None (source policy still `UNCERTAIN`) | **B. Configured, not live-verified** |
| **BBC News** (`bbc.com`) | UK (`GB`) | RSS (World, Tech, Sci/Env) | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** on all 3 feeds | `2026-11-10 17:35` (health check only) | **B. Configured, not live-verified** |
| **The Guardian** (`theguardian.com`) | UK (`GB`) | RSS (World, Environment) | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** on both feeds | None | **B. Configured, not live-verified** |
| **NDTV News** (`ndtv.com`) | India (`IN`) | RSS (Top Stories, India, World) | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** on all 3 feeds | None | **B. Configured, not live-verified** |
| **Al Jazeera English** (`aljazeera.com`) | Qatar (`QA`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None | **B. Configured, not live-verified** |
| **NPR News** (`npr.org`) | US (`US`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None | **B. Configured, not live-verified** |
| **France 24** (`france24.com`) | France (`FR`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None | **B. Configured, not live-verified** |
| **Euronews** (`euronews.com`) | France (`FR`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None | **B. Configured, not live-verified** |
| **Sky News** (`news.sky.com`) | UK (`GB`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None | **B. Configured, not live-verified** |
| **South China Morning Post** (`scmp.com`) | Hong Kong (`HK`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None | **B. Configured, not live-verified** |
| **India Today** (`indiatoday.in`) | India (`IN`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None | **B. Configured, not live-verified** |
| **ABP Live** (`abplive.com`) | India (`IN`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None | **B. Configured, not live-verified** |
| **The Better India** (`thebetterindia.com`) | India (`IN`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 RSS/XML valid** | None | **B. Configured, not live-verified** |
| **Business Standard** (`business-standard.com`) | India (`IN`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **403 Forbidden** | None | **C. Restricted** (honored, zero bypass) |
| **Firstpost** (`firstpost.com`) | India (`IN`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **403 Forbidden** | None | **C. Restricted** (honored, zero bypass) |
| **News18** (`news18.com`) | India (`IN`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **403 Forbidden** | None | **C. Restricted** (honored, zero bypass) |
| **Deccan Herald** (`deccanherald.com`) | India (`IN`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **404 Not Found** | None | **C. Unavailable** (defunct feed URL) |
| **Onmanorama** (`onmanorama.com`) | India (`IN`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **404 Not Found** | None | **C. Unavailable** (defunct feed URL) |
| **Scroll.in** (`scroll.in`) | India (`IN`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **200 HTML** (non-XML feed page) | None | **C. Unavailable / Format mismatch** |
| **CBC News** (`cbc.ca`) | Canada (`CA`) | RSS | `UNCERTAIN` / `UNCERTAIN` | `true` | **Read timeout** | None | **C. Unavailable / Timed out** |
| **Reuters**, **Associated Press**, **CNN**, **Indian Express** | Global / India | — | — | — | — (`reuters.com` explicitly restricted by policy engine) | — | **D. Not configured** |

---

## 4. End-to-End Backend-Independent Verification Results

Verified locally without starting the Spring Boot HTTP web server during collection/processing (`--spring.main.web-application-type=none`), against `earthpulse-postgres` (`127.0.0.1:5433`):

1. **Scrapy Independent Batch (`python -m crawler.scheduling.runner --mode ALL --max-articles 5 --timeout 90`):**
   - `execution_mode`: `SCHEDULED_BATCH`, worker `crawler-74217`, status `COMPLETED` (`38.396s`).
   - Fetched `robots.txt` (`200`), parsed `https://www.thehindu.com/sitemap/googlenews/all/all.xml` (**545 entries**), persisted **4 new articles** into `collected_articles` (`PENDING`).
2. **Java Independent Collection & Auto-Processing CLI (`--earthpulse.collection.mode=SCHEDULED --earthpulse.collection.run-processing-after-collection=true`):**
   - Excluded `PERMITTED_HTML` cleanly (`sources_succeeded: 3`, `sources_failed: 0`), accepted **4 new RSS articles**, deduplicated **176 duplicates** in **1,739 ms** (`Avg Fetch Latency: 294 ms`, `Max Fetch Latency: 547 ms`).
   - Immediately ran bounded `ProcessingCoordinator` drain in the same lifecycle: claimed & processed all **8 newly queued articles** (`4` Scrapy + `4` RSS, `0` failed) in **979 ms**, triggered `ArticlesProcessedEvent`, and exited cleanly (`code 0`).
3. **Database Persistence After Offline Run:**
   - `collected_articles`: **374 `PROCESSED`** (`0` `PENDING`, `0` `FAILED`).
   - `processed_articles`: **374 rows**.
4. **Live API & Feed Verification (`port 8081` started after offline collection):**
   - `GET /api/v1/news/feed/status`: `totalCollectedArticles: 374`, `totalProcessedArticles: 374`, `pendingProcessingCount: 0`, `lastWorkflowExecutedAt: "2026-12-03T09:18:31.910464Z"`, `lastSuccessfulCollectionAt: "2026-12-03T09:18:33.649095Z"`, `latestArticlePublishedAt: "2026-12-03T09:11:14Z"`, `dataFreshness: "FRESH"`, `lastCollectionExecutionMode: "SCHEDULED"`, `lastCollectionWorkerId: "gha-local-verify-1"`, `lastRunSourcesSucceeded: 3`, `lastRunSourcesFailed: 0`, `dueSourcesCount: 0`.
   - `GET /api/v1/news/feed?timeRange=30d&mode=latest&sortBy=latest`: returned today's `2026-12-03` articles with `sourceAttribution: "EARTHPULSE First-Party News Collection & Intelligence Archive"`.
   - `GET /api/v1/news/feed?q=nonexistent_phase13p_xyz`: returned `status: "NO_MATCHES"`, `itemsCount: 0` (zero GDELT fallback).

---

## 5. Collection Schedule & Latency Profile

- **Configured GitHub Actions Cadence:** `cron: '7,37 * * * *'` (every 30 minutes at offset minutes; 48 scheduled runs/day).
- **Recommended Cadence Rationale:** On public repositories GitHub Actions minutes are free; on private repositories the 2,000-minute/month free tier supports ~66 minutes/day. Shifting from 15-minute (`96 runs/day`) to 30-minute (`48 runs/day`) cadence respects publisher polling politeness and stays comfortably within typical quotas while maintaining sub-hour freshness.
- **Observed Timings (`2026-12-03` Live Measurement):**
  - RSS HTTP fetch (3 sources): **294 ms avg / 547 ms max**, **1,739 ms total batch**.
  - Processing (`8` articles): **979 ms total**.
  - Scrapy crawl (`max_articles=5`, `DOWNLOAD_DELAY=3.0s`): **38.396s**.
  - Freshness lag (`publishedAt` -> `collectedAt`): Observed **~7 minutes** on newly published articles inside an immediate poll cycle; worst-case scheduled latency bounded by `~30 minutes` cron interval + `~40s` runtime. Zero real-time guarantee is claimed.

---

## 6. Reliability Fixes Implemented

1. **Separated Protocol Ownership (`PublisherSourceRepository.java`):** Excluded `PERMITTED_HTML` from Java `findDueSourceIdsForUpdate` and `countDueSources` so Scrapy exclusively owns HTML crawls without Java `AuthorizedHtmlFetcher` logging false HTTP 404 health degradations.
2. **One-Shot Scheduled Processing & Clean JVM Exits (`CollectionRunner.java`, `CollectionProperties.java`, `ProcessingRunner.java`):** Added `runProcessingAfterCollection` drain loop + clean `SpringApplication.exit`/`System.exit` in standalone `SCHEDULED` processing runs.
3. **HTTP Stream Cleanup & Full `Retry-After` Support (`PublisherSourceFetcher.java`, `CollectionRetryPolicy.java`, `CollectionScheduler.java`):** Closed non-2xx HTTP streams safely and parsed both integer seconds and RFC 1123 HTTP-dates on `429` and `503` responses.
4. **Crawler DB Normalization, Fixture Isolation & Sitemap Fallback (`settings.py`, `crawl_coordinator.py`, `publishers.yaml`):** Normalized `DATABASE_URL` / `postgres://` / `jdbc:postgresql://` + separate credential secrets; disabled `testnewswire.example.com` in production batch mode; added `NewsSitemapSpider` -> `NewsListingSpider` fallback; updated `CollectionExecutionMode` enum to recognize all CLI and crawler execution modes.
5. **Truthful Workflow Telemetry (`FirstPartyCollectionStatusDto.java`, `FirstPartyFeedService.java`, `CollectionRunRepository.java`, `NewsDrawer.tsx`, `api.ts`):** Exposed `lastWorkflowExecutedAt`, distinct `lastSuccessfulCollectionAt`, `lastCollectionWorkerId`, `lastCollectionExecutionMode`, `lastRunSourcesSucceeded`, `lastRunSourcesFailed`, and `dueSourcesCount`.

---

## 7. Security & Infrastructure Audit

- **Secrets Handling:** Zero hardcoded production credentials or `NEXT_PUBLIC_*` private keys found. Added `::add-mask::` in `.github/workflows/news-collector.yml`.
- **Docker PostgreSQL (`compose.yaml`):** Strictly bound to `127.0.0.1:5433:5432` with `pg_isready` health check and persistent `earthpulse_postgres_data` volume.
- **SSRF, Redirects & Robots Compliance:** Verified `SafeUrlValidator` blocks private/loopback CIDRs and manually validates redirect hops in Java; Scrapy enforces `SSRFProtectionMiddleware`, `RobotsTxtMiddleware`, `ROBOTSTXT_OBEY=True`, and immediate spider halt on HTTP `403`.
- **Backup & Recovery Documentation:** Created [`docs/operations-backup-recovery.md`](operations-backup-recovery.md) detailing custom-format `pg_dump` / `pg_restore` and scheduled lease recovery.

---

## 8. Test Suite Verification (Run After Final Edits)

| Verification Suite | Scope / Command | Outcome |
|---|---|---|
| Backend Maven Suite | `mvn -f services/api/pom.xml test -o` | **439 tests run, 0 failures, 0 errors, 0 skipped** |
| Frontend Vitest Suite | `npm --prefix apps/web test -- --run` | **14 test files, 234 tests passed, 0 failed** |
| Frontend ESLint | `npm --prefix apps/web run lint` | **0 warnings, 0 errors** |
| Frontend Production Build | `npm --prefix apps/web run build` | **Compiled, type-checked, 4/4 pages generated** |
| Python Crawler Pytest | `services/crawler/.venv/bin/pytest services/crawler/tests` | **51 passed in 1.10s** |

---

## 9. Remaining Operational Limitations

- **Active Pollable Coverage:** Currently only **1 publisher (`thehindu.com`)** has `ALLOWED` active sources producing articles; **13 additional RSS publishers** returned valid HTTP 200 RSS/XML during audit probes but remain `UNCERTAIN` in the registry pending explicit policy approval, while **7 configured sources** returned `403`, `404`, timeout, or non-XML HTML.
- **Remote GitHub Cloud Secrets:** Running `.github/workflows/news-collector.yml` in hosted GitHub Actions requires configuring cloud-reachable PostgreSQL secrets (`SPRING_DATASOURCE_URL` or `DATABASE_URL` + credentials); hosted GitHub cloud execution could not be triggered or verified from this local workspace (`NOT VERIFIED`).
- **Pre-Existing Local Web/Dev Server Notice:** Port `8080` held an earlier pre-Phase-13O/13P dev Java process during local verification and was left untouched. Restart local `apps/web` / `services/api` if running locally on `8080`.

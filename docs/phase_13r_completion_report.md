# EARTHPULSE Phase 13R — Publisher Coverage Expansion & Source Activation Report

**Date:** 2026-12-03  
**Branch:** `main`  
**Prior Baseline:** Phase 13Q (`f598832`)  

---

## 1. Executive Summary

Phase 13R expanded EARTHPULSE's policy-verified, production-active publisher footprint from **1 active RSS/Crawl publisher (`The Hindu`)** to **17 policy-verified (`ALLOWED`), healthy (`HTTP 200`) Global and India publishers** spanning **28 active RSS feeds plus 1 permitted HTML crawl (`The Hindu Web Crawl`)**.

All publisher onboarding strictly respected `robots.txt` directives (`EarthPulseBot/1.0`), HTTP `403`/`404` publisher boundaries, paywalls, and SSRF controls. Live end-to-end execution across all 28 active RSS feeds plus the existing permitted crawl produced **2,099 collected and 2,099 processed articles** (`0 PENDING`, `0 FAILED`) across **14 intelligence categories** and **7 publisher headquarters countries** (`IN`, `GB`, `DE`, `FR`, `HK`, `QA`, `US`), all verified through the first-party `/api/v1/news/feed` and `/api/v1/news/feed/status` APIs.

---

## 2. Coverage Expansion Comparison (Before vs. After)

| Metric | Before Phase 13R (`13Q` Baseline) | After Phase 13R (`2026-12-03`) |
| --- | --- | --- |
| Registered Publishers in Registry | 21 | 24 |
| Policy-Verified (`ALLOWED`) Active Publishers | 1 (`The Hindu`) | **17** (**9 India** + **8 Global**) |
| Active `ALLOWED` Sources (`RSS` + `PERMITTED_HTML`) | 4 (`3` RSS + `1` Crawl) | **29** (`28` RSS + `1` Crawl) |
| Total Sources Tracked (`publisher_sources`) | 31 | 39 |
| Collected Articles (`collected_articles`) | 374 | **2,099** |
| Processed Articles (`processed_articles`) | 374 | **2,099** (`0 PENDING`, `0 FAILED`) |
| Last Scheduled Batch Sources (`Succeeded / Failed`) | `3 / 0` | **`28 / 0`** |
| Data Freshness (`/api/v1/news/feed/status`) | `FRESH` | **`FRESH`** (`latestArticlePublishedAt: 2026-12-03T12:21:13Z`) |

---

## 3. Verified Active Publishers & Official Feeds (`2026-12-03`)

Every publisher below passed live `EarthPulseBot/1.0` `robots.txt` evaluation (`ALLOW`), returned `HTTP 200` on official RSS endpoints without bypassing redirects or anti-bot gates, and produced real articles inside `collected_articles` and `processed_articles`:

### 3.1 India Publishers (9 Active `ALLOWED` Publishers — 1,632 Processed Articles)

| Publisher (`canonical_domain`) | Country | Sources Verified (`RSS` / `Crawl`) | Eligibility / Health | Collected | Processed |
| --- | --- | --- | --- | ---: | ---: |
| **The Indian Express** (`indianexpress.com`) — *New* | `IN` | 3 RSS (`/feed/`, `/section/india/feed/`, `/section/world/feed/`) | `ALLOWED` / `HEALTHY (200)` | 600 | 600 |
| **The Hindu** (`thehindu.com`) | `IN` | 3 RSS (`Business`, `International`, `National News`) + 1 `PERMITTED_HTML` | `ALLOWED` / `HEALTHY (200)` | 403 | 403 |
| **Hindustan Times** (`hindustantimes.com`) — *New* | `IN` | 2 RSS (`/feeds/rss/india-news/rssfeed.xml`, `/feeds/rss/world-news/rssfeed.xml`) | `ALLOWED` / `HEALTHY (200)` | 200 | 200 |
| **India Today** (`indiatoday.in`) | `IN` | 2 RSS (`/rss/home` -> 118; `/rss/1206584` -> 200 / 0 items) | `ALLOWED` / `HEALTHY (200)` | 118 | 118 |
| **Scroll.in** (`scroll.in`) — *Feed URL Fixed* | `IN` | 1 RSS (`https://feeds.feedburner.com/ScrollinArticles.rss`) | `ALLOWED` / `HEALTHY (200)` | 100 | 100 |
| **Times of India** (`timesofindia.indiatimes.com`) — *New* | `IN` | 3 RSS (`rssfeedstopstories.cms`, `rssfeeds/-2128936835.cms`, `rssfeeds/296589292.cms`) | `ALLOWED` / `HEALTHY (200)` | 86 | 86 |
| **Deccan Herald** (`deccanherald.com`) — *Feed URL Fixed* | `IN` | 1 RSS (`https://www.deccanherald.com/stories.rss`) | `ALLOWED` / `HEALTHY (200)` | 57 | 57 |
| **The Better India** (`thebetterindia.com`) — *Canonical Redirect Fixed* | `IN` | 1 RSS (`https://thebetterindia.com/rss`) | `ALLOWED` / `HEALTHY (200)` | 50 | 50 |
| **ABP Live** (`abplive.com`) | `IN` | 1 RSS (`https://news.abplive.com/home/feed`) | `ALLOWED` / `HEALTHY (200)` | 18 | 18 |

### 3.2 Global Publishers (8 Active `ALLOWED` Publishers — 467 Processed Articles)

| Publisher (`canonical_domain`) | Country | Sources Verified (`RSS`) | Eligibility / Health | Collected | Processed |
| --- | --- | --- | --- | ---: | ---: |
| **Deutsche Welle** (`dw.com`) | `DE` | 1 RSS/RDF (`https://rss.dw.com/rdf/rss-en-all`) | `ALLOWED` / `HEALTHY (200)` | 149 | 149 |
| **BBC News** (`bbc.com`) | `GB` | 3 RSS (`world`, `technology`, `science_and_environment`) | `ALLOWED` / `HEALTHY (200)` | 90 | 90 |
| **The Guardian** (`theguardian.com`) — *Env URL Fixed* | `GB` | 2 RSS (`/world/rss`, `/uk/environment/rss`) | `ALLOWED` / `HEALTHY (200)` | 70 | 70 |
| **Euronews** (`euronews.com`) | `FR` | 1 RSS (`https://www.euronews.com/rss?format=mrss&level=theme&name=news`) | `ALLOWED` / `HEALTHY (200)` | 50 | 50 |
| **South China Morning Post** (`scmp.com`) — *Trailing Slash Fixed* | `HK` | 1 RSS (`https://www.scmp.com/rss/91/feed/`) | `ALLOWED` / `HEALTHY (200)` | 50 | 50 |
| **Al Jazeera English** (`aljazeera.com`) | `QA` | 1 RSS (`https://www.aljazeera.com/xml/rss/all.xml`) | `ALLOWED` / `HEALTHY (200)` | 25 | 25 |
| **France 24** (`france24.com`) | `FR` | 1 RSS (`https://www.france24.com/en/rss`) | `ALLOWED` / `HEALTHY (200)` | 23 | 23 |
| **NPR News** (`npr.org`) | `US` | 1 RSS (`https://feeds.npr.org/1001/rss.xml`) | `ALLOWED` / `HEALTHY (200)` | 10 | 10 |

---

## 4. Intentionally Restricted / Inactive Publishers (Policy & Access Compliance)

No HTTP `403`, `robots.txt` disallow/denial, paywall, or failing TLS endpoint was bypassed:

| Publisher (`canonical_domain`) | Country | Recorded Status | Observed Reason |
| --- | --- | --- | --- |
| **Sky News** (`news.sky.com`) | `GB` | `RESTRICTED` (`active=false`) | `robots.txt` returned HTTP `403` to `EarthPulseBot/1.0`. |
| **Business Standard** (`business-standard.com`) | `IN` | `UNCERTAIN` (`active=false`) | Official RSS endpoints returned HTTP `403` (`DEGRADED`). |
| **Firstpost** (`firstpost.com`) | `IN` | `UNCERTAIN` (`active=false`) | Official RSS endpoint returned HTTP `403` (`DEGRADED`). |
| **News18** (`news18.com`) | `IN` | `UNCERTAIN` (`active=false`) | Official RSS endpoint returned HTTP `403` (`DEGRADED`). |
| **Onmanorama** (`onmanorama.com`) | `IN` | `UNCERTAIN` (`active=false`) | Official RSS endpoint returned HTTP `404` (`DEGRADED`). |
| **CBC News** (`cbc.ca`) | `CA` | `TEMPORARILY_UNAVAILABLE` (`DEGRADED`) | Persistent HTTP/2 `RST_STREAM` failure on `robots.txt` and RSS feed. |
| **NDTV News** (`ndtv.com`) | `IN` | `UNCERTAIN` (held out of `ALLOWED`) | Excluded from `ALLOWED` allowlist due to HTTP `403` observed on `www.ndtv.com/robots.txt`. |
| **Reuters / AP / CNN** | Global | Not seeded / Rejected | `reuters.com` explicitly rejected in `SourcePolicyEngine`; AP/CNN official open RSS feeds retired or failing TLS. |

---

## 5. Key Engineering Changes Implemented

1. **Idempotent Database Migration (`V9__phase_13r_publisher_expansion.sql`)**:
   - Fixes the 5 moved/redirected official RSS URLs (`Deccan Herald`, `Scroll.in`, `The Better India`, `Guardian Environment`, `SCMP Asia News`).
   - Upserts **The Indian Express**, **Hindustan Times**, and **Times of India** along with 8 official RSS sources so both local Docker and existing cloud PostgreSQL databases receive the expansion automatically on startup without requiring an empty database.
   - Activates verified `ALLOWED` publishers (`17` total) and explicitly sets `active = false` on verified `403`/`404`/`RESTRICTED` sources.
2. **Seed Catalog & Policy Alignment (`PublisherSeedCatalog.java`, `SourcePolicyEngine.java`)**:
   - Updated `PublisherSeedCatalog` to 24 curated publishers and updated canonical HTTP `200` feed URLs matching `SourceHealthMonitor`'s strict no-redirect SSRF check (`HttpClient.Redirect.NEVER`).
   - Updated `SourcePolicyEngine.isKnownPermittedSyndicationDomain(...)` to include all live-verified Global/India domains (`bbc.com`, `theguardian.com`, `france24.com`, `euronews.com`, `scmp.com`, `indianexpress.com`, `hindustantimes.com`, `timesofindia.indiatimes.com`, `indiatoday.in`, `abplive.com`, `scroll.in`, `deccanherald.com`, `thebetterindia.com`) while removing `ndtv.com` and explicitly rejecting `reuters.com`.
3. **Syndication Corroboration Accuracy Fix (`PersonalizedDiscoveryService.java`)**:
   - Fixed syndicated wire mapping so `corroborationCount` stays `1` (`SINGLE_SOURCE`) for wire-copied articles when no multi-publisher cluster match is present, keeping `deduplicatedWireCount` separate from independent corroboration.
4. **Collection & Processing Throughput Alignment (`CollectionProperties.java`, `application.yml`, `.github/workflows/news-collector.yml`)**:
   - Raised default collection `batchSize` from `10` to `25` (`30` in GitHub Actions) so all 28 active RSS feeds are claimed within a single scheduled run.
   - Raised Stage 3 `PROCESSING_BATCH_SIZE` in `.github/workflows/news-collector.yml` from `50` to `200` so the 10-batch scheduled processing drain clears up to `2,000` newly collected articles in one GitHub Actions workflow execution.

---

## 6. Live Feed & Verification Results

### 6.1 Live API Verification (`/api/v1/news/feed` & `/api/v1/news/feed/status`)
- **`GET /api/v1/news/feed/status`**: `activePublishersCount: 19`, `allowedPublishersCount: 17`, `healthySourcesCount: 33`, `totalSourcesCount: 39`, `totalCollectedArticles: 2099`, `totalProcessedArticles: 2099`, `pendingProcessingCount: 0`, `failedProcessingCount: 0`, `dataFreshness: "FRESH"`, `lastRunSourcesSucceeded: 28`, `lastRunSourcesFailed: 0`.
- **Global Feed (`GET /api/v1/news/feed`)**: Returned live attributed stories from `India Today`, `The Hindu`, `The Indian Express`, `Times of India`, `BBC News`, and `Hindustan Times` with `EXACT` publication timestamps and category classifications.
- **Country-Filtered Feeds**: Verified `country=IN` (`India Today`, `The Hindu`, `The Indian Express`, `Times of India`, `Hindustan Times`), `country=GB` (`The Guardian`, `BBC News`, `France 24`, `The Hindu`), and `country=DE` (`Deutsche Welle`, `The Guardian`, `France 24`).
- **Category Coverage**: All 2,099 processed articles mapped cleanly across 14 canonical intelligence categories (`POLITICS_GOVERNMENT`: 1,112; `BUSINESS_ECONOMY`: 508; `ENVIRONMENT_CLIMATE`: 185; `GEOPOLITICS_DEFENSE`: 117; `TECHNOLOGY_AI`: 85; plus 9 other categories).

### 6.2 Automated Test & Build Suites (Executed After Final Code/Workflow Edits)
- **Backend (`mvn -f services/api/pom.xml test -o`)**: **442 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`)** (includes new unit tests in `SourcePolicyEngineTest` and `FirstPartyFeedServiceTest`).
- **Frontend Tests (`npm --prefix apps/web test -- --run`)**: **14 test files, 234 tests passed**.
- **Frontend Lint (`npm --prefix apps/web run lint`)**: **0 warnings, 0 errors**.
- **Frontend Production Build (`npm --prefix apps/web run build`)**: **Compiled successfully (`next build`)**.
- **Python Scrapy Crawler (`services/crawler/.venv/bin/pytest services/crawler/tests`)**: **51 passed**.

### 6.3 Cloud Note
Consistent with Phase 13Q (`f598832`), remote hosted GitHub Actions execution (`workflow_dispatch`) requires configuring a GitHub remote repository and DB secrets (`SPRING_DATASOURCE_URL` / `DATABASE_URL`) outside the local workspace; once pushed, Flyway `V9` and updated batch sizes in `.github/workflows/news-collector.yml` will activate all 17 verified publishers automatically against the remote PostgreSQL instance.

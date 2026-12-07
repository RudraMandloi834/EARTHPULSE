# EARTHPULSE — Phase 13O Completion Report
## First-Party News API & Frontend Integration

**Phase:** 13O — First-Party News API & Frontend Integration  
**Date:** 2026-12-03  
**Base Branch:** `main` (prior commit `dc15957`)  
**Status:** Completed & Verified against Live PostgreSQL (`127.0.0.1:5433`)

---

## 1. Executive Summary

Phase 13O transitions EARTHPULSE's primary **Global News Intelligence** experience away from external GDELT rate-limited feeds onto EARTHPULSE's own first-party PostgreSQL intelligence archive (`collected_articles`, `processed_articles`, `news_publishers`, `publisher_sources`, `event_corroboration_snapshots`). Newly collected and processed RSS/Scrapy articles now flow automatically into `/api/v1/news/feed` via spring-event cache invalidation (`ArticlesProcessedEvent`) without requiring manual cache clears or service restarts.

---

## 2. Backend Architecture & Changes (`services/api`)

### 2.1 First-Party Unified News API (`discovery` package)
- **`FirstPartyFeedController.java`**:
  - Exposes `GET /api/v1/news/feed` and `POST /api/v1/news/feed` supporting `country`, `region`, `city`, `category`/`topic`, `q`, `timeRange` (`1h`, `24h`, `48h`, `7d`, `30d`, `all`; default `30d`), `mode` (`top_stories`, `latest`, `topics`, `geographic`, `events`), `sortBy` (`ranked`, `latest`), `minCorroboration`, `breakingOnly`, `personalized` (default `false`), `deduplicate`, `page`, and `size`.
  - Exposes `GET /api/v1/news/feed/status` with `Cache-Control: no-store`.
- **`FirstPartyFeedService.java` & DTOs (`FirstPartyFeedResponse.java`, `FirstPartyCollectionStatusDto.java`)**:
  - Delegates ranking, filtering, deduplication, and optional personalization cleanly to Phase 13N `PersonalizedDiscoveryService`.
  - Explicitly distinguishes `"EMPTY"` (0 stored processed articles, zero GDELT fallback) from `"NO_MATCHES"` (stored articles exist, current filters match none).
  - Caches pipeline status for 30s and evicts automatically upon `ArticlesProcessedEvent`.
  - Wraps historical `collection_runs` / `processing_runs` telemetry lookups defensively and extends `CollectionExecutionMode` with `CLI_RUNNER_SINGLE`, `CLI_RUNNER_DAEMON`, and `API_TRIGGERED` so real Phase 13H CLI run rows deserialize cleanly.
- **`PersonalizedDiscoveryService.java`, `PersonalizedRelevanceEngine.java`, `PersonalizedArticleDto.java`**:
  - Removed live GDELT (`NewsService` / `NewsCacheService`) candidate fallback; queries strictly PostgreSQL `processed_articles` (`PageRequest.of(0, 200)`).
  - Distinguishes `earthpulse-rss` vs `earthpulse-crawler` provenance and exposes `publishedAtConfidence`, `collectedAt`, and `sourceName`.
- **`ProcessedArticleRepository.java`**:
  - Added single-query `LEFT JOIN FETCH p.source` and `LEFT JOIN FETCH p.collectedArticle` (with `p.publisher`) to `findRecentWithPublisherAfter` and `findRecentWithPublisher`, eliminating N+1 provenance queries.
  - Added `findLatestPublishedAt()` aggregate query for accurate data freshness telemetry.

### 2.2 Automatic Post-Processing Visibility
- **`ArticlesProcessedEvent.java` & `ProcessingCoordinator.java`**:
  - Publishes `ArticlesProcessedEvent(processedCount, completedAt)` when a batch completes with `processedCount > 0`.
- **Event-Driven Cache Eviction (`@EventListener`)**:
  - Wired into `PersonalizedDiscoveryService`, `FirstPartyFeedService`, `GeographicIntelligenceService`, and `EventIntelligenceService`.

### 2.3 Legacy Compatibility & Date-Sensitive Test Fix
- Legacy `/api/v1/news` and `/api/v1/news/location` endpoints remain isolated as auxiliary endpoints so Phase 13A–13E backend/frontend contracts continue passing without breaking existing tests.
- Fixed hardcoded December 1, 2026 expiry timestamps in `NoaaNwsAdapterTest.java` (`shouldParsePolygonAlertAndCalculateCentroid`) to compute relative UTC timestamps.

---

## 3. Frontend Architecture & Midnight Orbit 2.0 UI (`apps/web`)

- **`apps/web/src/lib/api.ts`**:
  - Extended `PersonalizedArticleDto` with optional `publishedAtConfidence`, `collectedAt`, and `sourceName`.
  - Added `FirstPartyCollectionStatusDto`, `FirstPartyFeedResponse`, `fetchFirstPartyFeed`, and `fetchFirstPartyFeedStatus` sharing `postDiscoveryEndpoint` (`cache: "no-store"`).
- **`apps/web/src/components/news/NewsDrawer.tsx`**:
  - Migrated primary Global News (`Live Intelligence` tab) exclusively to `fetchFirstPartyFeed` (`/api/v1/news/feed`) with `1h | 24h | 48h | 7d | 30d` time windows (default `30d`).
  - Added First-Party Collection & Coverage Telemetry strip (`allowedPublishersCount`/`activePublishersCount`, archived count, source health, last collection timestamp, `FRESH`/`RECENT`/`DORMANT`/`UNOBSERVED` badge, pending processing delay warning, and collection error banner).
  - Removed all GDELT rate-limit banners, 5s cooldown timers, retry countdown state, and `GDELT Project DOC 2.0` footer links from the primary Global News drawer.
  - Exported pure `getFirstPartyUiState` helper cleanly classifying `"LOADING"`, `"INVALID_FILTER"`, `"REQUEST_FAILED"`, `"EMPTY"`, `"NO_MATCHES"`, and `"OK"`.
- **`apps/web/src/components/layout/Header.tsx`**:
  - Updated Global News button tooltip and About attribution card to reflect `EARTHPULSE First-Party News Pipeline`.

---

## 4. Verification Results

### 4.1 Automated Test & Build Suites (All Passed After Final Edits)
| Suite | Command | Result |
|---|---|---|
| Backend Maven Suite | `mvn -f services/api/pom.xml package -o` | **434 tests run, 0 failures, 0 errors, 0 skipped** (`FirstPartyFeedServiceTest`, `FirstPartyFeedControllerTest`, `NoaaNwsAdapterTest`, etc.) |
| Frontend Vitest | `npm --prefix apps/web test -- --run` | **14 test files, 234 tests passed, 0 failed** (`FirstPartyFeed.test.ts` included) |
| Frontend Lint | `npm --prefix apps/web run lint` | **0 warnings, 0 errors** |
| Frontend Build | `npm --prefix apps/web run build` | **Compiled, type-checked & statically generated (4/4 pages)** |
| Python Crawler Suite | `services/crawler/.venv/bin/pytest services/crawler/tests` | **47 passed in 1.28s** |

### 4.2 Live Verification Against Real PostgreSQL (`earthpulse-postgres` on `127.0.0.1:5433`, Spring Boot on port `8081`)
1. **Historical Archive Baseline Check**:
   - `GET /api/v1/news/feed/status` returned `activePublishersCount: 21`, `allowedPublishersCount: 2`, `healthySourcesCount: 7`, `totalSourcesCount: 31`, `totalCollectedArticles: 186`, `totalProcessedArticles: 186`, `latestArticlePublishedAt: "2026-11-11T15:09:16Z"`, `dataFreshness: "DORMANT"`.
   - `GET /api/v1/news/feed?timeRange=30d&size=5` returned `totalElements: 182` deduplicated stories across both `earthpulse-rss` and `earthpulse-crawler` provenance without calling GDELT.
   - `GET /api/v1/news/feed?country=IN&mode=latest&sortBy=latest&timeRange=30d&size=5` returned `totalElements: 148`, `chronologicalOrderPreserved: true`.
   - `POST /api/v1/news/feed` with `personalized: true` returned `personalizationApplied: true` with objective `factualScore`, additive `personalizationBoost`, and transparent `relevanceReasons`.
2. **Live Collection → Processing → Auto Cache Eviction → Feed Visibility**:
   - `POST /api/v1/collection/trigger?async=false`: collected **180 live articles** from `The Hindu` RSS feeds (`sourcesAttempted: 4`, `sourcesSucceeded: 3`, `sourcesFailed: 1` HTTP 404 accurately surfaced in `errorSummary`).
   - `POST /api/v1/processing/trigger?async=false`: processed all 180 articles across sequential batches (50 + 50 + 50 + 30 = **180 newly processed**, 0 failed).
   - Without restarting or manual cache clearing, `GET /api/v1/news/feed/status` transitioned to `totalCollectedArticles: 366`, `totalProcessedArticles: 366`, `pendingProcessingCount: 0`, `dataFreshness: "FRESH"`, `processingDelayed: false`.
   - `GET /api/v1/news/feed?timeRange=30d&mode=latest&sortBy=latest&size=3` immediately surfaced `2026-12-03` live articles (`"India, U.S. hold ‘positive, forward-looking’ discussions on trade"`, `collectedAt: "2026-12-03T08:55:57.505579Z"`).
3. **Regression Checks**:
   - `GET /api/v1/news/personalized?timeRange=30d&size=2`: HTTP 200 (`status: OK`, `total: 194`).
   - `GET /api/v1/archive/stats`: HTTP 200.
   - `GET /api/v1/geographic-intelligence/coverage`: HTTP 200.
   - `GET /api/v1/intelligence/clusters`: HTTP 200.

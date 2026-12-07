# EARTHPULSE — Phase 13H: Independent News Collection Engine Completion Report

**Phase:** 13H  
**Status:** Completed  
**Repository Root:** `~/earthpulse/EARTHPULSE`  
**Git Commit Target:** `feat(news): add independent scheduled news collection engine`  
**Test Suite Status:** 300 Backend Tests Passing (100%), 207 Frontend Tests Passing (100%), 0 Regressions  

---

## 1. Executive Summary

Phase 13H implements a production-minded, restart-safe, independent news collection engine that integrates directly with the Phase 13G Global Publisher Discovery & Source Registry.

The collection engine operates independently of the Spring Boot Web API request lifecycle. It supports three distinct execution modes:
1. **`SCHEDULED`**: Designed for GitHub Actions runners or CLI cron batches. Atomically claims due sources, executes collection within a strict time budget (e.g., 240 seconds), prints a formatted console summary, and exits with code 0.
2. **`CONTINUOUS`**: Designed for Render Background Workers or daemon processes. Runs an uninterrupted background polling loop with graceful `SIGTERM`/`SIGINT` handling and lease recovery.
3. **`NONE`**: Standard Spring Boot Web API mode. The collection engine is dormant, but monitoring and manual triggering endpoints remain available.

### Core Invariants & Boundaries Preserved:
1. **Scope Contained:** Only the independent news collection infrastructure, atomic database leasing, format fetchers (RSS 2.0, Atom 1.0, JSON API, HTML), deduplication, and scheduling were built. Article body extraction and high-level NLP event clustering are reserved for Phase 13I.
2. **Zero Provider Disruption:** Existing news integrations (`GDELT DOC 2.0`, `TheNewsAPI`) and event intelligence (`Phase 13B–13F`) remain fully active with zero regressions.
3. **No External Queue Infrastructure:** Avoided introducing Redis, Kafka, or paid broker services. Uses PostgreSQL native `FOR UPDATE SKIP LOCKED` for non-blocking atomic lease claiming across multiple distributed worker nodes.
4. **Defensive Networking & Security:** Every redirect target is manually resolved and SSRF-validated with `SafeUrlValidator` (blocking `127.0.0.1`, RFC 1918 private subnets, and cloud metadata `169.254.169.254`). All XML parsing enables `disallow-doctype-decl` to neutralize XML External Entity (XXE) attacks. Response streams are strictly bounded to 2MB to prevent decompression bombs.
5. **Truth in Data & Deduplication:** Articles are deduplicated cryptographically via canonical URL SHA-256 hashes and content fingerprints. Upstream publication timestamps are never fabricated if omitted by the publisher.

---

## 2. Architecture & Delivered Components

```mermaid
flowchart TD
    subgraph Execution Triggers
        GHA["GitHub Actions (15m cron)"]
        Worker["Render Background Worker (Continuous)"]
        AdminAPI["POST /api/v1/collection/trigger"]
    end

    subgraph Collection Engine Core
        CR["CollectionRunner (ApplicationRunner)"]
        CC["CollectionCoordinator (Budget & Concurrency)"]
        CLS["CollectionLeaseService (FOR UPDATE SKIP LOCKED)"]
        CS["CollectionScheduler (Adaptive Intervals & Cooldown)"]
        CMS["CollectionMetricsService (Run Logs & Summaries)"]
    end

    subgraph Ingestion & Security
        SPF["PublisherSourceFetcher"]
        SUV["SafeUrlValidator (SSRF Guard)"]
        CPS["CollectionCheckpointService (ETag / Last-Modified)"]
        FF["FeedFetcher (RSS 2.0 + XXE Guard)"]
        AF["AtomFetcher (Atom 1.0 + XXE Guard)"]
        AIE["ArticleIdentityEngine (SHA-256 Hash & UTM Stripping)"]
        CRP["CollectionResultProcessor"]
    end

    subgraph PostgreSQL Database
        Flyway["Flyway Migration V5"]
        PS[("publisher_sources (with lease & scheduling columns)")]
        CA[("collected_articles (deduplicated by URL hash)")]
        CRUN[("collection_runs (execution observability)")]
    end

    GHA -->|SCHEDULED| CR
    Worker -->|CONTINUOUS| CR
    AdminAPI -->|Trigger| CC
    CR --> CC
    CC --> CLS
    CLS -->|Claim Leases| PS
    CC --> SPF
    SPF --> SUV
    SPF --> CPS
    SPF --> FF
    SPF --> AF
    SPF --> CRP
    CRP --> AIE
    CRP -->|Persist New Articles| CA
    CC --> CS
    CS -->|Update next_fetch_at| PS
    CC --> CMS
    CMS -->|Record Batch Run| CRUN
```

---

## 3. Database Schema Changes (Migration `V5`)

Created Flyway migration `services/api/src/main/resources/db/migration/V5__news_collection_engine.sql`:

1. **Extended `publisher_sources` table:**
   - `next_fetch_at`: TIMESTAMP WITH TIME ZONE (indexed for efficient due source queries).
   - `last_attempt_at`: TIMESTAMP WITH TIME ZONE.
   - `last_http_status`: INTEGER.
   - `last_fetch_duration_ms`: BIGINT.
   - `last_article_count`: INTEGER.
   - `current_etag`: VARCHAR(255).
   - `current_last_modified`: VARCHAR(255).
   - `next_cursor`: VARCHAR(512).
   - `lease_id`: VARCHAR(64) (tracks worker ownership).
   - `lease_acquired_at`: TIMESTAMP WITH TIME ZONE.
   - `lease_expires_at`: TIMESTAMP WITH TIME ZONE (indexed for lease reclamation).
   - `fetch_interval_minutes`: INTEGER DEFAULT 15.

2. **Created `collected_articles` table:**
   - Stores article metadata (`canonical_url`, `normalized_url_hash`, `title`, `description`, `author`, `published_at`, `collected_at`, `content_fingerprint`, `language`, `raw_metadata`).
   - Unique constraint: `uq_source_article_hash (source_id, normalized_url_hash)`.
   - B-tree indexes on `normalized_url_hash`, `published_at`, `publisher_id`, `source_id`.

3. **Created `collection_runs` table:**
   - Records execution batches: `execution_mode`, `worker_id`, `status`, `duration_ms`, `sources_due`, `sources_attempted`, `sources_succeeded`, `sources_not_modified`, `sources_failed`, `articles_discovered`, `articles_accepted`, `articles_duplicate`, `error_summary`.

---

## 4. Free-Tier Budget & Execution Strategy

### GitHub Actions Scheduled Execution:
- Automated workflow `.github/workflows/news-collector.yml` runs every 15 minutes (`7,22,37,52 * * * *`).
- Concurrency group `earthpulse-news-collector` with `cancel-in-progress: false` ensures non-overlapping runs.
- Runs inside a 4-minute maximum budget (`maxExecutionDurationSeconds = 240`), safely within free-tier GitHub Actions limits (2,000 monthly minutes).
- Console summary printed for complete execution auditability in GitHub Actions run logs.

### Render Background Worker Deployment:
- Deployable with zero code changes using environment variable `EARTHPULSE_COLLECTION_MODE=CONTINUOUS`.
- Employs a non-blocking poll loop (`pollIntervalMs = 10000`).
- Graceful shutdown hook (`@PreDestroy`) releases held database leases when receiving `SIGTERM` or `SIGINT`.
- Expired lease reclamation (`reclaimExpiredLeases`) automatically rescues abandoned sources if a worker crashes abruptly.

---

## 5. Security & Defensive Ingestion

1. **SSRF Guard with Manual Redirect Loop:**
   - `HttpClient` is configured with `Redirect.NEVER`.
   - Every HTTP 3xx redirect is followed manually through `SafeUrlValidator`, verifying that the destination IP does not resolve to `127.0.0.1`, RFC 1918 private subnets, or cloud metadata IP (`169.254.169.254`).
2. **XML External Entity (XXE) Prevention:**
   - Both RSS 2.0 and Atom 1.0 `DocumentBuilderFactory` parsers configure `http://apache.org/xml/features/disallow-doctype-decl = true` and `FEATURE_SECURE_PROCESSING = true`.
3. **Bounded Stream Reading:**
   - Responses are read in chunks up to `maxResponseSizeBytes` (2MB). Exceeding this boundary terminates the connection to prevent memory exhaustion from decompression bombs.
4. **Adaptive Backoff Multiplier:**
   - Upstream HTTP 304 Not Modified responses progressively scale fetch intervals ($15\text{m} \to 22\text{m} \to 33\text{m} \to 50\text{m} \to 60\text{m}$), saving up to 75% outbound bandwidth.
   - HTTP 429 Rate-Limited responses trigger `Retry-After` header extraction and exponential backoff with random jitter.

---

## 6. Automated Test Results

### Backend Test Suite (JUnit 5 + MockMvc):
```
[INFO] Results:
[INFO] Tests run: 300, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS (19.199 s)
```
- **37 New Collection Engine Tests:**
  - `ArticleIdentityEngineTest`: UTM parameter stripping, query sorting, deterministic SHA-256 generation, content fingerprinting.
  - `CollectionRetryPolicyTest`: Retry-After header parsing (seconds and HTTP-dates), exponential backoff, jitter, permanent vs transient errors.
  - `CollectionSchedulerTest`: Interval resets on 200, progressive expansion on 304, cooldowns on 429, degradation on 500.
  - `FeedFetcherTest`: RSS 2.0 item extraction, enclosure images, lenient pubDate parsing, XXE rejection.
  - `AtomFetcherTest`: Atom 1.0 entry extraction, alternate links, ISO dates, XXE rejection.
  - `PublisherSourceFetcherTest`: SSRF loopback/private/metadata rejection, protocol verification.
  - `CollectionLeaseServiceTest`: Atomic lease acquisition, lease release, crashed worker reclamation.
  - `CollectionResultProcessorTest`: URL hash deduplication, DTO conversion to `NewsArticleDto`.
  - `CollectionCoordinatorTest`: Batch coordination, clean exit when no sources due, timeout handling.
  - `CollectionControllerTest`: MockMvc verification of `/status`, `/runs`, `/trigger`, and `/articles`.

### Frontend Test Suite (Vitest):
```
Test Files  10 passed (10)
     Tests  207 passed (207)
  Duration  1.26s
```

---

## 7. Live Controlled Verification Evidence

Executed live controlled collection against permitted seed sources in PostgreSQL:

1. **Initial Collection Batch (`POST /api/v1/collection/trigger?async=false&batchSize=3`):**
   ```json
   {
     "id": "4dd1d7fc-f732-43dd-abe6-fad3fd4fb436",
     "executionMode": "SCHEDULED",
     "workerId": "collector-ca90a9a4",
     "durationMs": 1500,
     "status": "COMPLETED",
     "sourcesDue": 3,
     "sourcesAttempted": 3,
     "sourcesSucceeded": 3,
     "sourcesNotModified": 0,
     "sourcesFailed": 0,
     "articlesDiscovered": 180,
     "articlesAccepted": 180,
     "articlesDuplicate": 0,
     "errorSummary": null
   }
   ```
   - Claimed 3 sources from The Hindu (`Business`, `National News`, `International`).
   - Fetched, parsed, deduplicated, and stored **180 real articles** in 1.5 seconds.

2. **Deduplication Verification (Re-fetch after reset):**
   ```json
   {
     "id": "ffd54f21-99c7-48da-a9e0-2bc737dd56d6",
     "executionMode": "SCHEDULED",
     "durationMs": 168,
     "status": "COMPLETED",
     "sourcesDue": 1,
     "sourcesAttempted": 1,
     "sourcesSucceeded": 1,
     "articlesDiscovered": 60,
     "articlesAccepted": 0,
     "articlesDuplicate": 60,
     "errorSummary": null
   }
   ```
   - Recognized all 60 articles as duplicates via normalized URL hashes.
   - Inserted 0 duplicates into PostgreSQL.

3. **Live Article Data Verification (`GET /api/v1/collection/articles?page=0&size=2`):**
   - Articles stored with canonical URLs, SHA-256 hashes, descriptions, publication dates, and enclosure image metadata.

4. **Zero Regression Verification:**
   - `GET /api/v1/news`: Operational (GDELT DOC 2.0 active).
   - `GET /api/v1/events`: Operational (200 OK).
   - `GET /api/v1/publishers`: Operational (21 publishers active).
   - `GET /actuator/health`: UP.

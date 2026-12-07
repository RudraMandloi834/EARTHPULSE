# EARTHPULSE Phase 13S — Near-Real-Time News Delivery & Freshness Optimization Report

**Date:** 2026-12-03  
**Branch:** `main`  
**Prior Commit:** `a402f2f` (Phase 13R)  
**Hosted Workflow Status:** **BLOCKED Locally** (No `git remote`, no `gh` CLI, and no remote repository DB secrets available in local environment; see Section 6)

---

## 1. Executive Summary

Phase 13S measured end-to-end delivery latencies using real PostgreSQL timestamps across EARTHPULSE's **17 active policy-verified (`ALLOWED`) publishers** (**29 allowed sources**: `28` active `RSS` feeds + `1` `PERMITTED_HTML` web crawl) and optimized per-source adaptive collection scheduling, deduplication-aware breaking-news detection, cross-process cache invalidation, freshness/latency telemetry, and frontend background refresh.

Zero real-time or zero-delay promises are made: publisher editorial/RSS publication delays and GitHub Actions' best-effort scheduling (`7,37 * * * *`) remain external constraints. When an article is published near a scheduled or `CONTINUOUS` poll cycle, verified end-to-end ingestion from upstream publication to processed database persistence was observed at **86 seconds publish-to-collect minimum** and **7 seconds median collect-to-process latency**, with **19.8 ms warm ranked / 16.2 ms warm latest** API delivery.

---

## 2. Measured Pipeline Latency (Before vs. After Phase 13S)

All measurements reflect actual database & HTTP observations on `2026-12-03`:

| Pipeline Stage | Phase 13R Baseline (`12:23Z` Run) | Phase 13S Verified (`14:01Z` Run) | Measurement Scope & Notes |
| --- | --- | --- | --- |
| **Collection Run Duration (`collection_runs.duration_ms`)** | `5,832 ms` (`28/28` sources) | **`4,610 ms`** (`28/28` sources; `316 ms` avg / `879 ms` max fetch latency) | Headless Java `SCHEDULED` CLI run (`batch-size=30`) |
| **Upstream Publish -> Collect Min Lag (`EXACT`)** | `117 s` (~2.0m, The Hindu) | **`86 s`** (~1.4m) | `collected_at - normalized_published_at` where `published_at_confidence = 'EXACT'` |
| **Recent Publish -> Collect Median Lag (`EXACT`)** | `3,763 s` (`10:23Z–12:23Z` window) | **`3,550 s`** (`14:01Z` incremental `225` articles) | Dominated by publisher RSS feed update cadence & inter-poll gap (`~98m` manual gap between test runs) |
| **Collect -> Process Delay (Median / Max)** | `5s–77s` median (`40s–77s` on bulk 1,725 drain; `3` CLI passes) | **`7 s` median / `11 s` max** (`1` lifecycle auto-drain; `200` + `25` in `9.73s` + `1.12s`) | Single automatic `ProcessingCoordinator.drainAllDueBatches` (`batch-size=200`) |
| **API Status Cache Freshness Detection** | `30s` TTL / `5s` count check | **`15s` TTL / `5s` multi-signal watermark** (`count` + `MAX(processed_at)` + latest `collection_runs.started_at`) | `391.3 ms` uncached `/api/v1/news/feed/status` |
| **First-Party Feed Candidate Pool / Response** | `200` candidate cap / `2m` TTL / `5s` count check | **`300` candidate cap** / `2m` TTL / `5s` count + `MAX(processed_at)` watermark | `1,921.4 ms` cold, **`19.8 ms` warm ranked**, **`16.2 ms` warm latest** |
| **Open UI Drawer Refresh Behavior** | Manual button click only | **60s silent auto-refresh** (`15s` when `processingDelayed`), `30s` focus refresh, pause toggle | Skips hidden tabs (`document.visibilityState`) & concurrent requests |

---

## 3. Publisher-Specific Adaptive Collection Scheduling (`CollectionScheduler.java`)

Upgraded `CollectionScheduler.updateSchedulingAfterFetch(source, result, acceptedNewCount)` (wired from `CollectionCoordinator` with newly persisted unique `ProcessingResult.acceptedCount()`, while keeping the 2-arg method backward-compatible) and raised default `CollectionProperties.batchSize` from `25` to `30`:

- **Policy & Safety Floors Respected:**
  - `PERMITTED_HTML` sources enforce a minimum **30-minute** floor (`HTML_MINIMUM_INTERVAL_MINUTES = 30`).
  - Optional `crawlDelaySeconds` / `crawl_delay_seconds` inside `source.metadata` enforces `ceil(crawlDelaySeconds / 60)` minute minimums.
  - `401`/`403` mark `POLICY_RESTRICTED` (`RESTRICTED`) with 7-day backoff; `429`/`503` respect `Retry-After` (seconds + RFC 1123 HTTP-date) via `CollectionRetryPolicy`; transient server/network errors apply jittered exponential backoff (`60s` -> `24h` cap).
- **Live Incremental Scheduling Outcome (`14:01Z` Scheduled Run Across `28` Due `RSS` Sources + `1` `PERMITTED_HTML`):**
  - **`5 min` High-Frequency Tier (`21` RSS sources):** Promoted automatically for healthy `ALLOWED` feeds with trust >= `0.75` delivering `>= 3` newly accepted articles OR active high-update categories (`top`, `breaking`, `wire`, `national`, `international`, `world`) yielding `>= 1` new unique article (e.g., `Indian Express Top Feed` `+35`, `India Today Top Stories` `+29`, `The Hindu National News` `+28`, `Deccan Herald Top Stories` `+26`, `TOI Top Stories` `+16`, `HT India News` `+12`, `SCMP Asia News` `+11`, `BBC World` `+1`, `Al Jazeera All News` `+7`, `Guardian World News` `+7`, `DW World News` `+4`).
  - **`15 min` Standard Tier (`6` RSS sources + `1` `PERMITTED_HTML`):** Section/lower-churn feeds (`Euronews English`, `The Better India`, `BBC Technology`, `Guardian Environment`) plus first zero-new cycle (`BBC Science & Environment`, `The Hindu International` with `{"consecutiveZeroNew": 1}`).
  - **`22 min` Progressive Backoff (`1` empty RSS feed):** `India Today India News` (`last_article_count = 0`, `new_in_run = 0`) expanded automatically from `15m -> 22m` (`notModifiedBackoffMultiplier = 1.5x`, capped at `60m`) and snaps back immediately to `5m` once new articles appear.
- **GitHub Actions Cadence Constraint:** `.github/workflows/news-collector.yml` runs on cron `7,37 * * * *` (30-minute offset cadence) to stay within safe GitHub Actions quota limits; hosted runners will poll at `~30m` intervals while self-hosted `CONTINUOUS` workers leverage the full `5m`/`15m`/`22m`/`60m` per-source adaptive tiers.

---

## 4. Breaking News Delivery Without Wire-Duplicate Inflation (`PersonalizedRelevanceEngine.java`)

Enhanced deduplication-aware breaking-news evaluation cleanly while preserving strict separation between factual scores and personalization:
- **Anti-Wire Inflation Guardrail:** When collapsed articles in a deduplication group are exclusively syndicated wire copies (`isSyndicated == true` or wire-attributed prefixes `PTI:`, `ANI:`, `Reuters:`, `AFP:`, `AP:`, `Bloomberg:`, `Xinhua:`, `TASS:`, `UPI:`), `effectiveCorroboration` is locked to `1` (`SINGLE_SOURCE`) and `isBreaking` stays `false` (`NORMAL`) regardless of how many duplicate copies arrive (unless explicit physical hazard telemetry is correlated).
- **Independent Multi-Publisher Velocity:** Across non-syndicated independent publisher domains reporting the same developing story within a **3-hour velocity window** (`BREAKING_VELOCITY_WINDOW_HOURS = 3`):
  - `>= 2` independent non-wire outlets -> `DEVELOPING`
  - `>= 3` independent non-wire outlets with avg reliability `>= 70.0` (or `>= 2` + physical hazard correlation) -> **`BREAKING`** (`isBreaking = true`)
  - `>= 5` independent non-wire outlets across `>= 2` countries with avg reliability `>= 75.0` or event correlation -> **`MAJOR_DEVELOPING`** (`isBreaking = true`)
- **Invariants Preserved:** `Latest News` mode remains strictly chronological descending with `personalizationBoost = 0.0`, and personalization never mutates corroboration, breaking state, or reliability scores.

---

## 5. Cache Freshness, Telemetry & Frontend Auto-Refresh

1. **Cross-Process Cache Coherency (`ProcessedArticleRepository.java`, `PersonalizedDiscoveryService.java`, `FirstPartyFeedService.java`):**
   - Added `findLatestProcessedAt()` (`MAX(p.processedAt)`) alongside `count()` in 5-second cross-process watermark checks (`PersonalizedDiscoveryService`), and added `latestProcessedAt` + latest `collection_runs.started_at` checks into `FirstPartyFeedService` (`STATUS_CACHE_TTL = 15s`).
   - Expanded `PersonalizedDiscoveryService` candidate retrieval limit from `200` to `300` so newly onboarded multi-publisher volume stays visible in `/api/v1/news/feed`.
2. **Truthful Freshness & Latency Telemetry (`FirstPartyCollectionStatusDto.java`, `FirstPartyFeedService.java`):**
   - Added measured telemetry fields: `latestArticleAgeMinutes`, `lastCollectionDurationMs`, `lastProcessingLatencySeconds`, and `recentMedianPublishToCollectSeconds` (computed strictly from `EXACT` timestamps over the last 6h, `null` when unavailable — zero fabricated values).
   - Updated `computeFreshness` to surface **`FRESH`**, **`RECENT`**, **`STALE`** (`>= 72h`), **`UNOBSERVED`**, and **`ERROR`** (failed collection with `0` articles, all articles failed processing, or failed run past 72h).
3. **Frontend Auto-Refresh & Telemetry Banner (`NewsDrawer.tsx`, `api.ts`):**
   - Added visibility-aware background refresh (`60s` interval, accelerated `15s` when `processingDelayed === true`, paused automatically when closed, off-tab, hidden, or toggled off via header `AUTO 60s` / `PAUSED` button, plus `30s`-debounced refresh on browser tab focus return).
   - Updated the compact collection status banner to display `Latest` article age, `Collection` time & status, `Processed` completion time, `Worker` & execution mode, active/failed source counts, optional measured ingest lag, and `Synced` timestamp without equating news volume with real-world incident risk.

---

## 6. Hosted GitHub Actions Workflow Verification Status

| Check | Status | Observed Result |
| --- | --- | --- |
| `git remote -v` | **Not Configured** | Empty output (no GitHub remote attached) |
| `gh` CLI (`which gh && gh auth status`) | **Unavailable** | `gh_unavailable` (`gh` CLI not installed/authenticated) |
| Hosted Cloud Run (`workflow_dispatch`) | **BLOCKED Locally** | Not executed; no run ID or URL exists yet |

### Exact Manual Steps to Verify Hosted Execution Once GitHub Remote Is Connected
1. Attach remote & push `main`: `git remote add origin <repo-url> && git push -u origin main`.
2. In GitHub **Settings → Secrets and variables → Actions**, set `DATABASE_URL` (or `SPRING_DATASOURCE_URL` plus `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` if split) pointing to cloud PostgreSQL+PostGIS (`?sslmode=require`).
3. Open **GitHub Actions → EARTHPULSE News Collection Engine → Run workflow (`workflow_dispatch`)** on `main` (`.github/workflows/news-collector.yml`).
4. Confirm all 3 stages (`rss-collect` applying Flyway `V1..V9`, `scrapy-crawl` if enabled, and `process-drain` with `PROCESSING_BATCH_SIZE=200`) finish cleanly, then query `<api-host>/api/v1/news/feed/status` to verify `lastCollectionWorkerId: "gha-..."` and `dataFreshness: "FRESH"`.

---

## 7. Automated Test & Build Verification (Run After All Code/UI Edits)

| Suite | Command | Exact Result |
| --- | --- | --- |
| **Backend Maven Suite** | `mvn -f services/api/pom.xml test -o` | **448 tests run, 0 failures, 0 errors, 0 skipped (`BUILD SUCCESS`)** (includes new tests in `CollectionSchedulerTest`, `PersonalizedRelevanceEngineTest`, `FirstPartyFeedServiceTest`) |
| **Frontend Vitest Suite** | `npm --prefix apps/web test -- --run` | **14 test files passed, 236 tests passed** (includes new `FirstPartyFeed.test.ts` cases for freshness age, `FRESH`/`RECENT`/`STALE`/`ERROR`/`UNOBSERVED` badges, and `60s`/`15s`/`30s` auto-refresh/focus helpers) |
| **Frontend ESLint** | `npm --prefix apps/web run lint` | **0 warnings, 0 errors** |
| **Frontend Production Build** | `npm --prefix apps/web run build` | **Compiled successfully (`next build`)** |
| **Python Crawler Pytest** | `services/crawler/.venv/bin/pytest services/crawler/tests` | **51 passed in 0.59s** |

---

## 8. Known Limits

- **External Publication Delay:** Feeds differ in how quickly publishers push breaking headlines into XML RSS channels (observed `86s` minimum vs larger medians on editorial summary feeds).
- **Hosted Cron Granularity:** GitHub Actions best-effort cron execution at `7,37 * * * *` introduces up to ~30m scheduling delay between cloud workflow triggers unless a persistent `CONTINUOUS` worker executes the 5-minute adaptive schedule.
- **Cloud Verification Pending:** Hosted workflow run remains **BLOCKED** pending remote GitHub repository configuration outside this workspace.

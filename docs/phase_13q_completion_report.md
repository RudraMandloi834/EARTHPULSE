# EARTHPULSE — Phase 13Q Completion Report
## GitHub Actions Cloud Activation & Live Feed Acceptance

**Phase:** 13Q — GitHub Actions Cloud Activation & Live Feed Acceptance  
**Date:** 2026-12-03  
**Base Branch:** `main` (prior commit `21760d1`)  
**Acceptance Status:** **PARTIALLY VERIFIED / BLOCKED ON EXTERNAL CLOUD REPOSITORY SETUP**

---

## 1. Acceptance Verdict & Blocking Constraints

Phase 13Q inspected, hardened, and locally verified every stage required for GitHub Actions independent cloud execution against PostgreSQL, **but could not execute a hosted GitHub Actions cloud run** from this environment because:
1. **`gh` CLI is not installed** (`gh: command not found`).
2. **No Git remote is configured** in the local git repository (`git remote -v` is empty).
3. **Cloud PostgreSQL repository secrets and hosted GitHub runner access** are outside this local environment.

Accordingly, no cloud run evidence was fabricated, and exact manual activation instructions are provided in Section 7 below.

---

## 2. Architecture & Cloud Readiness Fixes Applied

During Phase 1–2 / Phase 5 code audit of `.github/workflows/news-collector.yml` and `services/api`, three real cloud deployment defects were uncovered and fixed:

1. **PostgreSQL URL & Empty-Secret Bug in `.github/workflows/news-collector.yml`**:
   - *Defect Found:* Previously, setting only `DATABASE_URL` (`postgresql://user:pass@host:5432/db?sslmode=require`) with unset `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` passed `jdbc:postgresql://user:pass@host/...` (which PostgreSQL JDBC rejects in authority netloc) paired with empty `""` username/password env vars overriding Spring defaults.
   - *Fix:* Replaced `db-config` with deterministic Python URI normalization: strips `user:pass@` out of `jdbc_url`, preserves SSL query parameters (`?sslmode=require`), resolves `db_user`/`db_pass` cleanly from explicit secrets or URL userinfo, injects them into `py_url` for Scrapy, masks all secret strings (`::add-mask::`), and fails fast with `::error::` if host, db, or credentials are missing.
2. **Schema-Before-Crawl Stage Ordering & Timeouts in `.github/workflows/news-collector.yml`**:
   - *Defect Found:* Running Scrapy *before* Java would fail on a fresh cloud Postgres DB prior to Flyway `V1..V8` migrations, and a single 5-minute Maven+Collection+Processing timeout risked premature SIGTERM.
   - *Fix:* Builds the JAR once cleanly (`./mvnw -B -DskipTests package`), then runs three headless stages (`--spring.main.web-application-type=none`):
     - **Stage 1 (`rss-collect`)**: Applies Flyway `V1..V8` migrations, collects due RSS/Atom/API feeds (`--earthpulse.collection.mode=SCHEDULED`), exits cleanly.
     - **Stage 2 (`scrapy-crawl`)**: Runs bounded permitted Scrapy crawl (`python -m crawler.scheduling.runner --mode ALL --max-articles 15 --timeout 90`, `continue-on-error: true`, 3m timeout).
     - **Stage 3 (`process-drain`)**: Runs standalone `ProcessingRunner` (`--earthpulse.processing.mode=SCHEDULED`, 4m timeout) draining all pending RSS + Scrapy articles via `ProcessingCoordinator.drainAllDueBatches(...)` and exiting cleanly.
3. **Cross-Process Feed Cache Freshness (`PersonalizedDiscoveryService.java`, `FirstPartyFeedService.java`, `ProcessingCoordinator.java`)**:
   - *Defect Found:* Separate JVMs (GitHub Actions worker vs Render/local Web API server) do not share in-JVM Spring `ArticlesProcessedEvent` notifications, causing up to 2-minute cache staleness after cloud collection.
   - *Fix:* Added 5-second cross-process DB `count()` watermark validation (`CROSS_PROCESS_WATERMARK_INTERVAL`) so standalone Web API servers detect newly committed `processed_articles` rows and auto-evict neutral discovery & status caches within <= 5s without Redis. Also extracted shared `ProcessingCoordinator.drainAllDueBatches(...)` across `CollectionRunner` and `ProcessingRunner`.

---

## 3. Local Three-Stage Pipeline Simulation & DB-to-Feed Verification

Because remote GitHub Actions cloud execution is blocked locally, the exact three headless stages defined in `.github/workflows/news-collector.yml` were executed locally against `earthpulse-postgres` (`127.0.0.1:5433`):

- **Stage 1 (`gha-13q-stage1-local`, `--spring.main.web-application-type=none --earthpulse.collection.mode=SCHEDULED`):**
  - Validated Flyway `V1..V8` (`Schema "public" is up to date`), checked source schedules, exited cleanly (`code 0`, **210 ms** collection phase).
- **Stage 2 (`crawler-80998`, `python -m crawler.scheduling.runner --mode ALL --max-articles 5 --timeout 90`):**
  - Honored `robots.txt` (`200`), inspected The Hindu Google News sitemap, deduplicated previously stored items (`sources_succeeded: 1`, `sources_failed: 0`, `articles_duplicate: 4`, **38,117 ms**).
- **Stage 3 (`proc-worker-1f967ec1`, `--earthpulse.processing.mode=SCHEDULED`):**
  - Executed `drainAllDueBatches`, verified 0 backlog remained, closed JPA/Hikari cleanly (`code 0`, **74 ms**).
- **Database Integrity After Stages 1–3:**
  - `collected_articles`: **374 `PROCESSED`**, `0 PENDING`, `0 FAILED`.
  - `processed_articles`: **374 total**, **374 with `primary_category`** (100%), **374 with `country_code`** (100%).
- **First-Party API Feed Verification (`port 8081` started after Stage 3 exited):**
  - `GET /api/v1/news/feed/status`: `totalCollectedArticles: 374`, `totalProcessedArticles: 374`, `pendingProcessingCount: 0`, `failedProcessingCount: 0`, `dataFreshness: "FRESH"`, `lastWorkflowExecutedAt: "2026-12-03T09:30:40.673006Z"`, `lastSuccessfulCollectionAt: "2026-12-03T09:31:18.790357Z"`, `lastCollectionExecutionMode: "SCHEDULED_BATCH"`, `lastCollectionWorkerId: "crawler-80998"`, `dueSourcesCount: 0`.
  - **Global Feed (`GET /api/v1/news/feed?timeRange=30d&mode=latest&sortBy=latest`):** Returned `195` deduplicated stories (`status: "OK"`, `sourceAttribution: "EARTHPULSE First-Party News Collection & Intelligence Archive"`, today's `2026-12-03T09:11:14Z` headline with `primaryCategory=POLITICS_GOVERNMENT`, `countryCode=IN`).
  - **India Feed (`GET /api/v1/news/feed?country=IN&timeRange=30d&mode=top_stories`):** Returned `163` India stories (`city`, `countryCode`, `primaryCategory` populated).
  - **Zero GDELT Fallback Check (`GET /api/v1/news/feed?q=phase13q_nonexistent_marker_999`):** Returned `status: "NO_MATCHES"`, `items: []`.

---

## 4. Hosted GitHub Actions Run Evidence Status

| Metric | Hosted GitHub Actions (`ubuntu-latest`) Status |
|---|---|
| GitHub CLI & Remote | **NOT AVAILABLE** (`gh` CLI not installed; `git remote -v` empty) |
| Workflow Run ID & URL | **NOT EXECUTED** (blocked pending remote repo & secrets) |
| Cloud PostgreSQL Connectivity | **NOT VERIFIED AGAINST REMOTE HOST** (local `earthpulse-postgres` verified; `db-config` URI normalizer verified with Neon/JDBC unit tests) |

---

## 5. Required GitHub Repository Secrets (Names Only)

Configure under **GitHub Repository Settings → Secrets and variables → Actions**:
- `DATABASE_URL` **or** `SPRING_DATASOURCE_URL` *(URI pointing to cloud PostgreSQL+PostGIS, e.g. Neon/Supabase/Render with `?sslmode=require`)*
- `SPRING_DATASOURCE_USERNAME` *(Required only if username is not embedded in URI)*
- `SPRING_DATASOURCE_PASSWORD` *(Required only if password is not embedded in URI)*

*(Note: Never place database credentials under GitHub Variables or `NEXT_PUBLIC_*` frontend variables.)*

---

## 6. Test Suite Verification (Run After Final Code Edits)

| Suite | Command | Exact Result |
|---|---|---|
| Backend Maven Suite | `mvn -f services/api/pom.xml test -o` | **440 tests run, 0 failures, 0 errors, 0 skipped** (includes cross-process watermark eviction test in `CollectionReliabilityTest.java`) |
| Frontend Vitest | `npm --prefix apps/web test -- --run` | **14 test files passed, 234 tests passed** |
| Frontend ESLint | `npm --prefix apps/web run lint` | **0 warnings, 0 errors** |
| Frontend Build | `npm --prefix apps/web run build` | **Compiled, type-checked, 4/4 pages generated** |
| Python Crawler Pytest | `services/crawler/.venv/bin/pytest services/crawler/tests` | **51 passed in 1.16s** |

---

## 7. Manual Steps Required to Activate Hosted Cloud Execution

1. **Attach GitHub Remote & Push `main`:**
   ```bash
   git remote add origin <your-github-repo-url>
   git push -u origin main
   ```
2. **Provision Managed PostgreSQL + PostGIS 3.4** (e.g., Neon or Supabase with `postgis` extension enabled).
3. **Add Repository Action Secrets** (`DATABASE_URL` or `SPRING_DATASOURCE_URL`, plus `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` if separate).
4. **Trigger First Hosted Workflow Run:**
   - Open GitHub **Actions → EARTHPULSE News Collection Engine → Run workflow (`workflow_dispatch`)** on branch `main`.
   - Confirm all 3 stages (`rss-collect`, `scrapy-crawl`, `process-drain`) report `success` in the workflow summary (`GITHUB_STEP_SUMMARY`).
5. **Approve Initial Seeded Publishers:**
   - Note that fresh cloud databases bootstrap all 21 seed publishers in `UNCERTAIN` state until policy checks mark eligible RSS feeds `ALLOWED` (Phase 13G `/api/v1/publishers/{id}/evaluate-policy`).
6. **Verify Live Web API Freshness:**
   - Point your deployed Spring Boot API & Next.js frontend to the same cloud PostgreSQL database and verify `/api/v1/news/feed/status` shows `lastCollectionWorkerId: "gha-..."`, `dataFreshness: "FRESH"`, and `lastRunSourcesSucceeded > 0`.

---

## 8. Known Limitations & Latency Caveats

- Scheduled collection executes on a **30-minute cron offset (`7,37 * * * *`)** and depends on GitHub Actions queue scheduling; real-time/zero-delay delivery is not guaranteed.
- Publisher publishing timestamps remain independent of fetch execution timestamps (`publishedAt` vs `collectedAt`).
- Only `thehindu.com` (`ALLOWED`) is actively polled out of the box without running Phase 13G policy verification on candidate RSS feeds (`13` candidate RSS feeds verified reachable via HTTP 200 during Phase 13P audit; `4` restricted/broken sources excluded).

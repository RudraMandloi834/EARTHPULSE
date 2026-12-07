# EARTHPULSE — Phase 13I Completion Report: News Processing & Intelligence Pipeline

**Phase Status:** Completed  
**Repository:** `~/earthpulse/EARTHPULSE`  
**Execution Timestamp:** 2026-11-11  
**Target Milestone:** Phase 13I — News Processing & Intelligence Pipeline  

---

## 1. Executive Summary

Phase 13I implements an independent, deterministic, high-performance **News Processing & Intelligence Pipeline** in Java 21 and Spring Boot 3.3.5 for the EARTHPULSE platform. Operating directly downstream of the Phase 13H News Collection Engine and Phase 13G Publisher Registry, Phase 13I takes raw collected records from `collected_articles` and enriches them into structured, geocoded, categorized, and deduplicated intelligence in `processed_articles`.

### Key Achievements
- **Preserved Raw Data Invariants**: Raw records in `collected_articles` remain completely untouched in their original state; processing outcomes are recorded in a dedicated `processed_articles` table with a 1-to-1 unique constraint.
- **Strictly Deterministic (Zero AI/ML)**: All 6 stages operate via deterministic rules, lexicons, dictionaries, and Jaccard token set algorithms without external AI/LLM dependencies or hallucination risks.
- **Zero Infrastructure Overhead**: Replaced the need for Redis, Kafka, or distributed lock managers with PostgreSQL native row-level concurrency via `FOR UPDATE SKIP LOCKED`.
- **Complete Test Coverage**: 351 backend tests (51 new Phase 13I tests) and 207 frontend tests passing with 100% pass rate.
- **Live Empirical Verification**: 180 real collected articles from *The Hindu* RSS feeds successfully processed into `processed_articles` with 0 failures, 2 wire syndication clusters identified, and verified geographic localization.

---

## 2. Architecture & Pipeline Topology

```
┌────────────────────────────────────────────────────────────────────────┐
│                        collected_articles                              │
│            (180 raw articles preserved with immutable metadata)        │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │
                       (FOR UPDATE SKIP LOCKED)
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                     ProcessingLeaseService.java                        │
│            - Atomic bounded batch claiming (default 50)                │
│            - Automatic expiration & crash reclamation (5m TTL)         │
│            - Graceful shutdown worker lease release                    │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                     NewsProcessingPipeline.java                        │
│                                                                        │
│  Stage A: TimestampNormalizationStage                                  │
│    - Normalizes published timestamps to UTC                            │
│    - Lenient RFC 1123, ISO-8601, and HTTP date parsing                 │
│    - Anomaly detection: FUTURE_TIMESTAMP, ANOMALOUS_PAST_TIMESTAMP     │
│    - Honest fallback to collection time (never fabricates dates)       │
│                                                                        │
│  Stage B: LanguageValidationStage                                      │
│    - Deterministic English stopword frequency analysis                 │
│    - Multilingual stopword marker detection (ES, FR, DE, HI)           │
│    - Non-Latin script detection (Devanagari, Cyrillic, CJK)            │
│    - Explainable confidence metrics; flags REVIEW_REQUIRED             │
│                                                                        │
│  Stage C: CategoryClassificationStage                                  │
│    - 14 canonical news intelligence categories                         │
│    - Weighted phrase lexicons + feed topic hint boosting               │
│    - Multi-label scoring with transparent matched keyword signals      │
│    - Clean fallback to GENERAL_NEWS                                    │
│                                                                        │
│  Stage D: GeographicExtractionStage                                    │
│    - GeographicKnowledgeRegistry (28 Indian states, 8 UTs, major       │
│      Indian and world cities with verified WGS84 coordinates)          │
│    - Context disambiguation: "Washington" (DC vs WA), "Georgia"        │
│      (country vs state), "Jordan" (country vs name), "Paris"           │
│    - Subject locus vs publisher origin separation                      │
│                                                                        │
│  Stage E: DuplicateSyndicationStage                                    │
│    - Exact duplicate canonical URL detection                           │
│    - Wire syndication similarity via title token Jaccard (>= 0.75)     │
│    - Temporal clustering window (48 hours)                             │
│    - Independent publisher attribution & source preservation           │
│                                                                        │
│  Stage F: MetadataQualityStage                                         │
│    - Computes veracity score (0.0 to 1.0)                              │
│    - Missing metadata flags (MISSING_AUTHOR, MISSING_DESCRIPTION, etc.)│
│    - Sets final status: PROCESSED, REVIEW_REQUIRED, or FAILED          │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │
                           (Idempotent Upsert)
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                        processed_articles                              │
│     - B-Tree indexes on category, country, city, scope, syndicated     │
│     - JSONB columns for explainable match signals                      │
│     - Full compatibility bridge to Phase 13D/13E/13F NewsArticleDto    │
└────────────────────────────────────────────────────────────────────────┘
```

---

## 3. Database Schema Migration (`V6__news_processing_pipeline.sql`)

### Key Schema Elements:
1. **Extended `collected_articles` Table**:
   - `processing_status`: `VARCHAR(32)` (`PENDING`, `PROCESSING`, `PROCESSED`, `REVIEW_REQUIRED`, `FAILED`)
   - `processing_lease_id`: `VARCHAR(64)`
   - `processing_lease_expires_at`: `TIMESTAMPTZ`
   - `processed_at`: `TIMESTAMPTZ`
   - Index: `idx_collected_articles_processing_lease` on `(processing_status, processing_lease_expires_at, collected_at)`
2. **Created `processed_articles` Table**:
   - `id`: `UUID PRIMARY KEY`
   - `collected_article_id`: `UUID NOT NULL UNIQUE REFERENCES collected_articles(id)`
   - `publisher_id`, `source_id`: Foreign references
   - `canonical_url`: Normalized canonical URL
   - `normalized_published_at`, `published_at_confidence`, `published_at_source`: Normalized UTC temporal metadata
   - `language`, `language_confidence`, `is_english`: Language veracity
   - `primary_category`, `primary_category_confidence`, `matched_categories`: Multi-label category classification
   - `country`, `country_code`, `state_province`, `city`, `latitude`, `longitude`, `geographic_confidence`, `geographic_scope`, `geographic_matched_signals`: Geocoded spatial intelligence
   - `is_exact_duplicate`, `is_syndicated`, `syndication_cluster_id`, `syndication_similarity`, `syndicated_source_count`: Wire syndication clustering
   - `processing_status`, `processing_version`, `processed_at`, `processing_error`, `missing_metadata_flags`: Quality audit and review tracking
3. **Created `processing_runs` Table**:
   - Batch telemetry table recording execution duration, articles claimed/processed/failed/syndicated, and structured error summaries.

---

## 4. The 6 Deterministic Processing Stages

### Stage A: Timestamp Normalization (`TimestampNormalizationStage.java`)
- **Lenient Multi-Format Parsing**: Supports RFC 1123, ISO-8601, ISO Offset/Zoned, and HTTP dates extracted from `rawMetadata` (`pubDate`, `published`, `isoDate`).
- **Anomaly Detection**: Flags dates $> 2$ hours in the future as `FUTURE_TIMESTAMP` and dates prior to 1990 as `ANOMALOUS_PAST_TIMESTAMP`.
- **Honest Fallback**: When an anomaly occurs or no timestamp was provided, the stage falls back to the exact collection time (`collectedAt`) with confidence `FALLBACK` and missing flag `MISSING_PUBLICATION_DATE`. Never fabricates dates.

### Stage B: Language Validation (`LanguageValidationStage.java`)
- **Script Analysis**: Computes ratio of non-Latin characters. Text with $> 20\%$ non-Latin script (Devanagari, Arabic, Cyrillic, CJK) is immediately classified as `non-en` with 0.95 certainty.
- **Stopword Distribution**: Evaluates density of top 100 English stopwords versus common foreign stopword markers across Spanish, Portuguese, French, German, and Hindi transliterations.
- **Short-Text Safeguard**: Headings with $\le 3$ tokens are evaluated with conservative confidence to prevent false rejections.

### Stage C: Category Classification (`CategoryClassificationStage.java`)
Supports 14 canonical news intelligence categories:
1. `POLITICS_GOVERNMENT`
2. `BUSINESS_ECONOMY`
3. `BANKING_FINANCE`
4. `TECHNOLOGY_AI`
5. `SCIENCE_SPACE`
6. `HEALTH`
7. `ENVIRONMENT_CLIMATE`
8. `DISASTERS_ACCIDENTS`
9. `GEOPOLITICS_DEFENSE`
10. `ENERGY_INFRASTRUCTURE`
11. `EDUCATION`
12. `SPORTS`
13. `ENTERTAINMENT`
14. `CRIME_PUBLIC_SAFETY`
+ Fallback: `GENERAL_NEWS`

- **Scoring Weights**: Primary multi-word phrases receive 3.5 weight in headlines (2.0 in summaries); secondary keywords receive 1.5 in headlines (0.8 in summaries); publisher feed category hints add a 3.0 boost.
- **Bridge Support**: Features `toNewsTopicCategory()` mapping directly to Phase 13D/13E ranking categories.

### Stage D: Geographic Extraction & Disambiguation (`GeographicExtractionStage.java`)
- **Knowledge Registry**: Contains all 28 Indian States, 8 Union Territories, major Indian cities, global metropolitan capitals, and sovereign countries with verified coordinates.
- **Disambiguation Rules**:
  - *"Washington"*: Contextual keywords ("White House", "Congress", "Administration", "D.C.") resolve to Washington D.C. (38.9072, -77.0369); Pacific Northwest keywords ("Seattle", "Spokane") resolve to Washington State.
  - *"Georgia"*: Caucasus keywords ("Tbilisi", "Caucasus", "Black Sea") resolve to Georgia country (`GE`); US keywords ("Atlanta", "Savannah") resolve to Georgia state (`US`).
  - *"Jordan"*: Amman / Middle East keywords resolve to Jordan country (`JO`); isolated mentions are treated as potential personal names.
  - *"Paris"*: "Texas" context resolves to Paris, Texas; otherwise resolves to Paris, France.
- **Subject vs Publisher Distinction**: Evaluates subject locus independently of publisher origin. An Indian newspaper reporting on Yemen airstrikes or Red Sea shipping is correctly geocoded to Yemen (`YE`), not India.

### Stage E: Canonicalization & Wire Syndication (`DuplicateSyndicationStage.java`)
- **Exact Duplicate Detection**: Checks normalized canonical URL against previously processed articles.
- **Token Jaccard Clustering**: Tokenizes headlines (excluding stopwords and punctuation) and computes Jaccard similarity across processed articles within a 48-hour temporal window:
  $$J(A, B) = \frac{|A \cap B|}{|A \cup B|}$$
- When $J(A, B) \ge 0.75$, the article is clustered under the existing syndication cluster ID and increments the cluster source count while strictly preserving original publisher attribution and canonical URLs.

### Stage F: Metadata Quality & Verification Audit (`MetadataQualityStage.java`)
- Computes overall quality veracity score ($0.0$ to $1.0$).
- Tracks missing metadata flags: `MISSING_AUTHOR`, `MISSING_DESCRIPTION`, `MISSING_PUBLICATION_DATE`, `UNCERTAIN_LANGUAGE`, `LOW_CATEGORY_CONFIDENCE`, `UNCERTAIN_GEOGRAPHY`.
- If language is non-English or linguistic/category certainty is critically low, the article status is set to `REVIEW_REQUIRED` for human review rather than silent fabrication.

---

## 5. Execution Modes & REST Telemetry

### Execution Modes (`ProcessingExecutionMode`):
1. **`SCHEDULED`**: Executes a single bounded batch within `maxExecutionDurationSeconds`, logs a structured console summary, and exits cleanly (designed for GitHub Actions / cron jobs).
2. **`CONTINUOUS`**: Launches an uninterrupted background daemon worker polling for due articles with graceful shutdown (designed for Render Background Workers).
3. **`NONE`**: PASSIVE Web API mode (API-triggered processing via REST).

### REST Endpoints:
- `GET /api/v1/processing/status`: Operational engine telemetry (total collected, total processed, pending, failed, review required, syndicated counts).
- `GET /api/v1/processing/runs`: Historical execution batch metrics.
- `POST /api/v1/processing/trigger?batchSize=50&async=false`: Triggers batch execution (synchronous or asynchronous).
- `GET /api/v1/processing/articles`: Paginated search with dynamic filters for `category`, `countryCode`, `city`, `scope`, `syndicated`, and full-text keyword search.

---

## 6. Live Empirical Verification Results

### 1. Database Batch Execution:
- **Batch 1**: 50 articles claimed $\rightarrow$ 50 processed in 1,994 ms (0 failed, 0 review required).
- **Batch 2**: 100 articles claimed $\rightarrow$ 100 processed in 2,324 ms (0 failed, 1 wire syndication detected).
- **Batch 3**: 30 articles claimed $\rightarrow$ 30 processed in 1,204 ms (0 failed).
- **Idempotency Batch**: 0 articles claimed $\rightarrow$ Returned clean "No articles were due for processing" in 2 ms.
- **Total Articles Processed**: 180 / 180 (100% success rate, 0 failed, 0 pending).

### 2. Category Distribution across 180 Real Articles:
| Category | Count | Proportion |
|---|---|---|
| `POLITICS_GOVERNMENT` | 122 | 67.8% |
| `BUSINESS_ECONOMY` | 36 | 20.0% |
| `GEOPOLITICS_DEFENSE` | 10 | 5.6% |
| `BANKING_FINANCE` | 3 | 1.7% |
| `ENERGY_INFRASTRUCTURE` | 3 | 1.7% |
| `EDUCATION` | 3 | 1.7% |
| `CRIME_PUBLIC_SAFETY` | 2 | 1.1% |
| `TECHNOLOGY_AI` | 1 | 0.5% |

### 3. Geographic Scope & Country Extraction across 180 Real Articles:
- **Countries Extracted**: India (`IN`), Iran (`IR`), China (`CN`), Israel (`IL`), Russia (`RU`), France (`FR`), United States (`US`), Saudi Arabia (`SA`), Australia (`AU`), Yemen (`YE`).
- **Cities Localized with Verified Coordinates**: New Delhi (28.6139, 77.2090), Chennai (13.0827, 80.2707), Mumbai (19.0760, 72.8777), Moscow (55.7558, 37.6173), Riyadh (24.7136, 46.6753).
- **Wire Syndications Detected**: 2 syndicated stories clustered with stable `syndication_cluster_id`.

---

## 7. Test Suite Summary

- **Backend Unit & Integration Tests**: 351 tests executed, **351 passed (100%)**, 0 failures, 0 errors.
  - Phase 13I new tests: 51 tests across all 6 processing stages, pipeline service, lease service, coordinator, and REST controller.
- **Frontend Test Suite**: 207 tests executed, **207 passed (100%)**, 0 failures.
- **Total Platform Tests**: 558 automated tests passing across the entire repository.

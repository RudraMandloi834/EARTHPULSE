# EARTHPULSE Phase 13H Pre-Implementation Audit

**Phase:** 13H — High-Performance Independent News Collection Engine  
**Audit Date:** 2026-11-11  
**Auditor:** Senior Backend Architect, Production Reliability Engineer  

---

## 1. Executive Summary

This audit assesses the existing EARTHPULSE repository to establish the baseline architecture, components, database schemas, and integration points before implementing Phase 13H.

Phase 13H builds an independent, restart-safe, high-performance news collection engine on top of the Phase 13G Global Publisher Discovery & Source Registry.

---

## 2. Repository Architecture & Components Audit

### 2.1 Services & Packages
- **Frontend (`apps/web`)**: Next.js 14, React 18, TypeScript, Tailwind CSS, CesiumJS.
- **Backend (`services/api`)**: Java 21 LTS, Spring Boot 3.3.5, Spring Data JPA, Hibernate 6.5, Maven.
- **Database**: PostgreSQL 16 + PostGIS 3.4 (`earthpulse-postgres` container on port 5433 / Neon DB).
- **Existing News Modules**:
  - `com.earthpulse.api.news`: GDELT client, TheNewsAPI client, news ranking, geographic relevance, personal preferences (Phases 11, 13A–13E).
  - `com.earthpulse.api.intelligence`: Event clustering, event evolution, impact assessment (Phase 13F).
  - `com.earthpulse.api.publisher`: Registry entities, repositories, seed catalog, SafeUrlValidator, RobotsPolicyParser, SourcePolicyEngine, SourceHealthMonitor, PublisherController (Phase 13G).
  - `com.earthpulse.api.ingestion`: Environmental/physical sensor adapters (USGS, GDACS, NASA, NOAA) mapping to `events` table via `NormalizedEventRecord`.

### 2.2 Database Migration History
- `V1__init_spatial_schema.sql`: Initial PostGIS spatial schema and `events` table.
- `V2__add_ingestion_and_source_tracking.sql`: Deduplication indexes and `ingestion_source_status` table.
- `V3__extend_event_model_for_global_intelligence.sql`: Event model extension for lifecycle states and physical measurements.
- `V4__publisher_registry.sql`: `news_publishers`, `publisher_sources`, `publisher_policy_checks`, and `publisher_health_checks`.

---

## 3. Findings for Phase 13H Scope

### 3.1 Publisher Source Scheduling Gaps
In `publisher_sources`, Phase 13G provided:
`last_checked_at`, `last_success_at`, `last_article_at`, `failure_count`, `cooldown_until`.

Missing fields required for durable, bounded, restart-safe scheduling:
- `next_fetch_at`: Timestamp when the source is next due for collection.
- `last_attempt_at`: Timestamp of the latest fetch attempt.
- `last_http_status`: HTTP status code returned on last attempt.
- `last_fetch_duration_ms`: Duration of the last fetch operation.
- `last_article_count`: Number of articles parsed during the last successful fetch.
- `current_etag`: HTTP ETag header value from upstream.
- `current_last_modified`: HTTP Last-Modified header value from upstream.
- `next_cursor`: Cursor or pagination checkpoint for API sources.
- `lease_id`: Worker lease identifier claiming the source.
- `lease_acquired_at`: Timestamp when lease was claimed.
- `lease_expires_at`: Expiration timestamp of the lease for crash recovery.
- `fetch_interval_minutes`: Target polling interval (defaults to 15 minutes).

### 3.2 Article Persistence Table
Article intelligence and correlation (Phase 13B–13F) require normalized article metadata. Storing full copyrighted article bodies is strictly prohibited.
A dedicated `collected_articles` table is required to record:
- Primary key UUID
- Publisher and source foreign keys
- Canonical URL
- Normalized URL SHA-256 hash (for fast indexing and deduplication)
- Title
- Description / summary
- Author
- Published timestamp (distinct from collection timestamp)
- Collection timestamp
- Stable content fingerprint (fallback deduplication)
- Raw metadata (JSONB)
- Unique constraint on `(source_id, normalized_url_hash)` to guarantee idempotency.

### 3.3 Execution Mode Decoupling
The collection engine must run independently of HTTP request lifecycles.
- Spring Boot provides dependency injection, JPA transactions, connection pooling, and configuration properties.
- An `ApplicationRunner` (`CollectionRunner`) will inspect `earthpulse.collection.mode`:
  - `SCHEDULED`: Runs one batch or duration-bounded run and exits with return code 0.
  - `CONTINUOUS`: Runs a persistent worker loop with graceful SIGTERM handling.
  - `NONE`: Normal web API mode.

---

## 4. Invariants & Guardrails Confirmed

1. **Do not remove or alter existing news providers**: GDELT and TheNewsAPI remain active.
2. **Do not add Redis or multi-database setups**: PostgreSQL with `FOR UPDATE SKIP LOCKED` provides atomic, distributed lease management.
3. **No evasion techniques**: No CAPTCHA bypass, no user-agent rotation, no proxy rotation.
4. **Preserve SSRF and XXE guards**: Validate all redirect targets with `SafeUrlValidator` and maintain `disallow-doctype-decl` on XML parsers.

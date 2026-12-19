# Cricket Phase 3B — Unified Backend Report

**Date:** 2026-12-13
**Scope:** Server-side cricket integration for the Big Balls Sports Data API and the Highlightly Cricket API.
**Status:** Implementation complete, local tests green, stopped for explicit Phase 4 approval.

No scheduler, adaptive polling, SSE, frontend/Cricket Centre wiring, homepage or Live Platform navigation, globe markers, news crawler or Market Pulse change, CricAPI integration, production Aiven migration, production Render environment change, commit, or deployment was performed in this phase.

---

## 1. Files added

All files below are new and remain untracked. No tracked file was modified.

### 1.1 Application code — `services/api/src/main/java/com/earthpulse/api/cricket/`

- `config/CricketProviderProperties.java` — environment-bound provider keys, base URLs, timeouts, concurrency.
- `exception/CricketProviderException.java` — typed provider failure (provider, endpoint, HTTP status).
- `client/` — `CricketHttpClients`, `BaseCricketProviderClient`, `BigBallsCricketClient`, `HighlightlyCricketClient`.
- `dto/` — 33 provider payload records (Big Balls and Highlightly), tolerant of unknown fields.
- `model/` — 23 provider-neutral records/enums (matches, scores, scorecards, series, standings, players, highlights, response envelope).
- `entity/` — 10 JPA entities matching the migration.
- `repository/` — 10 Spring Data repositories.
- `service/` — orchestration, identity mapping, conflict recording, provider health, cache, retention helpers.
- `controller/CricketController.java` — normalized GET-only `/api/v1/cricket/*` endpoints.

### 1.2 Database migration

- `services/api/src/main/resources/db/migration/V15__cricket_unified_schema.sql`

### 1.3 Tests — `services/api/src/test/java/com/earthpulse/api/cricket/`

- `CricketProviderPropertiesTest`
- `CricketProviderSmokeTest` (opt-in; skipped by default)
- `client/BigBallsCricketClientTest`
- `client/HighlightlyCricketClientTest`
- `controller/CricketControllerTest`
- `schema/CricketSchemaMigrationTest`
- `service/CricketCacheServiceTest`
- `service/CricketConflictServiceTest`
- `service/CricketDataServiceTest`
- `service/CricketProviderMappingServiceTest`
- `service/CricketRetentionServiceTest`
- `support/ProviderTestServer` (local JDK HTTP server; never calls a real provider)

### 1.4 Documentation

- `docs/CRICKET_PHASE3B_BACKEND_REPORT.md` (this report).

---

## 2. Architecture

```
CricketController (GET only, /api/v1/cricket)
        │
        ▼
CricketDataService ── CricketCacheService (bounded TTL + request de-duplication)
        │                 CricketProviderMappingService (provider ID ↔ internal ID)
        │                 CricketConflictService (discrepancies, never merge/average)
        │                 CricketProviderHealthService (persisted health)
        ▼
CricketProviderRegistry
   ├── BigBallsCricketClient   (authoritative live scores, scorecards)
   └── HighlightlyCricketClient (highlights, standings, secondary match source)
        │
        ▼
PostgreSQL compact tables (Flyway V15)
```

- Provider parsing is isolated in the adapters; the service and API only expose provider-neutral records.
- Provider HTTP calls are never made inside a database transaction.
- On provider failure the service serves stored rows and marks `dataStatus.degraded` / `dataStatus.stale` explicitly instead of presenting old data as fresh.
- Big Balls remains authoritative for scores; Highlightly can only seed a score when no Big Balls score exists. Conflicting values are recorded in `cricket_discrepancies`; they are never averaged or silently overwritten.

---

## 3. Provider authority rules

| Concern | Big Balls | Highlightly |
|---|---|---|
| Live scores | Authoritative | Fallback only when Big Balls is unconfigured/unavailable |
| Match fixtures | Primary | Single-day fallback when Big Balls fails |
| Scorecards | Only source (completed matches) | Not available at all |
| Highlights | Not used | Only source |
| Standings | Not available (provider returns 400) | Source (Basic plan returns 401 → degraded, stored rows served) |
| Series | Source | Not used |
| Players | Source | Source (provider-scoped IDs) |

- A Big Balls score always replaces a conflicting Highlightly value; the disagreement is stored with both values.
- A Big Balls score correction (including a lower total after a correction) replaces the previous Big Balls value without a false conflict.
- Provider `recorded_at` is stored separately from Earthpulse `fetched_at`/`updated_at`.

---

## 4. Identity mapping rules

`CricketProviderMappingService` resolves a provider match to an internal match ID using this order:

1. Existing mapping for `(provider, providerId)` — authoritative.
2. Existing `cricket_matches` row for the same `(provider, providerId)`.
3. Exactly one cross-provider candidate where **all** of the following agree:
   - both team names (normalized, sorted),
   - scheduled date in UTC and kickoff within 2 hours,
   - match format,
   - competition/series when both sides provide one.
4. Otherwise a new internal ID is created.

Additional safeguards:

- Team names alone never create a mapping; date, format, and one-candidate uniqueness are required.
- Two different provider IDs from the same provider are never merged.
- Two or more strong candidates are recorded as an ambiguity discrepancy and **not** merged.
- Mapping rows store confidence, a match key, and JSON evidence.
- Team/venue free-form values are preserved per provider; no destructive normalization is applied.

---

## 5. API endpoints

Base path: `/api/v1/cricket`. All endpoints are `GET`, return JSON, and are safe for the existing unauthenticated read path (no Spring Security changes).

| Method & path | Query parameters | Purpose |
|---|---|---|
| `GET /matches` | `status` (`SCHEDULED`, `LIVE`, `COMPLETED`, optional), `limit` (1–50, default 10) | Unified match list |
| `GET /matches/{matchId}` | — | Match detail plus per-innings live state |
| `GET /matches/{matchId}/scorecard` | — | Scorecard and availability |
| `GET /live` | `limit` (1–50, default 10) | Currently live matches |
| `GET /series` | `limit` (1–50, default 10) | Series/competitions |
| `GET /standings` | `leagueId` (required, `[A-Za-z0-9._-]{1,64}`), `season` (1900–2100, optional) | League standings |
| `GET /players/{playerId}` | `provider` (`BIGBALLS`, `HIGHLIGHTLY`, optional) | Player profile and statistics |
| `GET /highlights` | `date` (`YYYY-MM-DD`, optional), `limit` (1–50, default 20) | Highlight clips (URLs only) |

### 5.1 Response envelope

Every successful response:

```json
{
  "data": { },
  "dataStatus": {
    "degraded": false,
    "stale": false,
    "unavailableProviders": [],
    "fetchedAt": "2026-12-13T08:00:00Z"
  }
}
```

- `degraded` — at least one provider was unconfigured or failed during this request.
- `stale` — no provider sync succeeded for this request and stored data had to be served instead (never silently treated as fresh).
- `unavailableProviders` — provider names actually unavailable for this request.
- `fetchedAt` — when Earthpulse assembled the response.

`CricketMatchFormat` serializes as `Test`, `ODI`, or `T20` to match the existing frontend contract.

### 5.2 Error behavior

Structured `ErrorResponse` bodies are returned consistently:

| Condition | HTTP status | Error code |
|---|---|---|
| Unknown match | 404 | `NOT_FOUND` |
| Invalid limit/date/leagueId | 400 | `VALIDATION_FAILED` / `BAD_REQUEST` |
| Provider 404 | 404 | `CRICKET_PROVIDER_ERROR` |
| Provider 401/403/5xx/malformed | 502 | `CRICKET_PROVIDER_ERROR` |
| Provider 429 | 503 | `CRICKET_PROVIDER_ERROR` |
| Missing provider key | 503 | `CRICKET_PROVIDER_NOT_CONFIGURED` |

Provider error messages name the provider and HTTP status only. Response bodies, request headers, and API keys are never included or logged.

---

## 6. Configuration and secrets

Keys are bound through Spring placeholders in `CricketProviderProperties` and read lazily on the first outbound request. An absent key does not break application startup; the affected provider is reported unavailable, and a direct provider call raises a clear configuration error naming the environment variable.

| Variable | Required | Default | Purpose |
|---|---|---|---|
| `BIGBALLS_API_KEY` | For Big Balls | — | Bearer token |
| `HIGHLIGHTLY_API_KEY` | For Highlightly | — | RapidAPI key (`x-rapidapi-key`) |
| `BIGBALLS_BASE_URL` | No | `https://api.bigballsdata.com` | Override for tests/proxies |
| `HIGHLIGHTLY_BASE_URL` | No | `https://cricket.highlightly.net` | Override for tests/proxies |
| `CRICKET_CONNECT_TIMEOUT_MS` | No | `5000` | Outbound connect timeout |
| `CRICKET_READ_TIMEOUT_MS` | No | `12000` | Outbound read timeout |
| `CRICKET_MAX_CONCURRENT_REQUESTS` | No | `4` | Per-provider outbound concurrency cap |
| `CRICKET_CACHE_MAX_ENTRIES` | No | `500` | In-memory cache bound |
| `CRICKET_RETENTION_DAYS` | No | `30` | Retention window for the manual purge helper |

### 6.1 Local setup (placeholders only)

Spring Boot does not read `.env` automatically. Export the variables in the shell that starts the API:

```bash
export BIGBALLS_API_KEY="<your-bigballs-key>"
export HIGHLIGHTLY_API_KEY="<your-highlightly-key>"
cd services/api
./mvnw spring-boot:run
```

On Render, set the same variables in the service environment. The root `.env` is intentionally not used by Spring and was not modified. No key value exists in source, tests, fixtures, or documentation.

---

## 7. Persistence

`V15__cricket_unified_schema.sql` creates ten compact tables:

| Table | Key | Contents |
|---|---|---|
| `cricket_matches` | `id` | Normalized match metadata, JSONB teams/score/innings, provider pointers |
| `cricket_provider_mappings` | `(provider, provider_id)` unique | Internal ID, match key, confidence, evidence |
| `cricket_live_state` | `(match_id, innings_id)` | Runs, wickets, overs, target, rates, provider `recorded_at`, `fetched_at` |
| `cricket_scorecards` | `match_id` | Availability + JSONB innings |
| `cricket_series` | `id` | Series metadata |
| `cricket_standings` | `(league_id, season)` | JSONB standings |
| `cricket_players` | `id` | Profile and summary JSONB |
| `cricket_highlights` | `id` | URLs/metadata only; no media stored |
| `cricket_provider_health` | `provider` | Last success/failure, consecutive failures |
| `cricket_discrepancies` | `id` (deterministic SHA-256) | Conflicting provider observations |

Indexes are limited to the lookups actually used: the two provider-ID uniqueness constraints, match status, live state by match, highlights by match, and discrepancies by match. The migration is non-destructive (`CREATE TABLE IF NOT EXISTS`, `CREATE INDEX IF NOT EXISTS`); there is no `DROP`, `TRUNCATE`, or `DELETE`.

Retention support: `CricketRetentionService.purgeExpired()` deletes only high-churn rows (live state, scorecards, highlights, discrepancies) older than `CRICKET_RETENTION_DAYS`. It is deliberately **not scheduled** in this phase. Matches, series, players and mappings remain canonical.

### 7.1 Aiven / storage note

The schema stores compact metadata and JSONB documents, never media files. Highlights keep URLs only. The retention helper exists so live-state and discrepancy growth can be bounded before production turnover. No migration was executed against production Aiven; V15 was applied only to the local PostgreSQL/PostGIS instance (`127.0.0.1:5433`), where `flyway_schema_history` now reports version 15. The existing Hikari pool configuration (3 max / 1 min) is unchanged and well inside the Aiven 20-connection limit; cricket adds no second datasource.

---

## 8. Caching and concurrency

| Data | TTL |
|---|---|
| Live scores (`/v1/scores`) | 20 s |
| Live state | 25 s |
| Match list / details | 5 min / 2 min |
| Completed scores | 24 h |
| Scorecard | 10 min |
| Series / standings | 60 min |
| Player | 24 h |
| Highlights | 10 min |

- The cache is in-memory and bounded (`CRICKET_CACHE_MAX_ENTRIES`, evicting the oldest entry); PostgreSQL remains the durable store.
- Identical simultaneous cache misses are serialized per key so only one provider request is made.
- Each provider client uses a fair semaphore (`CRICKET_MAX_CONCURRENT_REQUESTS`) and bounded JDK HTTP timeouts.
- No retry storm: failures fail fast and fall back to stored data.

---

## 9. Tests and actual results

Environment: Java 21, Spring Boot 3.3.5, local PostgreSQL 16.4/PostGIS on port 5433. Adapter tests point at a local `com.sun.net.httpserver.HttpServer`; they consume **no** real provider quota and require no credentials. The smoke test runs only when `CRICKET_SMOKE_TEST=true` is explicitly set and the matching key is present.

Command:

```bash
cd services/api
./mvnw test
```

Final results:

| Test class | Tests | Failures | Errors | Skipped |
|---|---:|---:|---:|---:|
| `BigBallsCricketClientTest` | 9 | 0 | 0 | 0 |
| `HighlightlyCricketClientTest` | 6 | 0 | 0 | 0 |
| `CricketControllerTest` | 8 | 0 | 0 | 0 |
| `CricketProviderPropertiesTest` | 3 | 0 | 0 | 0 |
| `CricketProviderSmokeTest` | 2 | 0 | 0 | 2 (opt-in) |
| `CricketSchemaMigrationTest` | 3 | 0 | 0 | 0 |
| `CricketCacheServiceTest` | 2 | 0 | 0 | 0 |
| `CricketConflictServiceTest` | 4 | 0 | 0 | 0 |
| `CricketDataServiceTest` | 6 | 0 | 0 | 0 |
| `CricketProviderMappingServiceTest` | 7 | 0 | 0 | 0 |
| `CricketRetentionServiceTest` | 1 | 0 | 0 | 0 |
| **Cricket total** | **51** | **0** | **0** | **2** |

Full backend suite: `BUILD SUCCESS`, **583 tests, 0 failures, 0 errors, 2 skipped** (the two opt-in smoke tests).

Environment note: one intermediate full-suite run failed in the pre-existing, network-dependent `SafeUrlValidatorTest` (it resolves public hostnames). It passed on immediate rerun and in the final full run. No cricket test failed at any point.

Coverage highlights:

- Both adapters: payload parsing, auth header placement, 401/403/429/5xx translation, malformed JSON, missing optional fields, bounded read timeout.
- Configuration: absent key produces a clear error naming the env var, never the secret.
- Identity: existing mappings, provider-row reuse, single strong candidate, ambiguity not merged, same-provider IDs not merged, teams/date/series constraints.
- Conflicts: differing scores recorded, identical scores ignored, duplicate observations deduplicated, ambiguity recorded.
- Service: Big Balls authority over Highlightly scores, corrected score regression, bulk live updates without per-match calls, Highlightly fixture fallback, stale stored fallback.
- Cache: TTL expiry and simultaneous-request de-duplication.
- API: response schemas, match detail live state, scorecard availability, supporting resources, invalid limit/date rejection, sanitized provider errors, missing-configuration 503.
- Schema: ten tables, required indexes, no destructive SQL, every entity table present in V15.

Flyway compatibility was verified by the running application context: `Successfully validated 15 migrations` and `Schema "public" is up to date` against the local database. Hibernate runs with `ddl-auto: validate`, so every Spring context start also validates all ten cricket entity mappings against the migrated columns; those starts succeeded.

---

## 10. Licensing caveats (carried forward from Phase 3A)

- Big Balls terms permit storing responses and displaying statistics in an owned site/app; raw data may not be resold.
- Highlightly terms permit storing and displaying data in owned products; image/logo rights remain the caller's responsibility.
- Highlight video copyright remains with the source channel; Earthpulse stores only URLs/metadata and must not rehost media.
- Public display sign-off is still unresolved. CricketData remains a blocker for public display and was not integrated.
- These caveats are product/legal constraints, not code switches; they must be resolved before public launch.

---

## 11. Known limitations

- Standings are unavailable on the Highlightly Basic plan (401); stored standings are served when present, otherwise an empty standings object is returned with a degraded status.
- Big Balls returns scorecards only for completed matches; live scorecards are reported as `UNAVAILABLE` by the provider.
- Highlight clip metadata occasionally omits duration/publish time; `null` is preserved rather than invented.
- Series data is Big Balls-only; player identity is provider-scoped in this phase (a player ID is requested with an optional provider hint).
- Highlightly fixture fallback covers a single UTC day to stay within the 100 requests/day quota.
- No automatic retention job runs in Phase 3B (scheduler is out of scope); the purge helper is ready for an approved job.
- No provider request retries or circuit breaker beyond persisted health and stale-data fallback.

---

## 12. Explicit non-goals (deferred)

No scheduler, adaptive polling, SSE, GitHub Actions cricket job, cron, frontend/Cricket Centre integration, homepage or Live Platform navigation, globe markers, news crawler/Market Pulse changes, CricAPI, production Aiven migration, production Render environment change, commit, or deployment.

**Phase 3B stops here pending explicit approval to begin Phase 4.**

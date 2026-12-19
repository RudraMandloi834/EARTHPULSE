# EARTHPULSE — Cricket Phase 4 Report: Adaptive Scheduler, Quota Budgeting, Change Detection and SSE

**Status:** Implementation complete, awaiting explicit approval before Phase 5.
**Scope:** Cricket only. No news, ingestion, map, Market Pulse, Top Stories, homepage,
globe or frontend changes. No commits, pushes or deployments.
**Date:** 2026-12-14

---

## 1. Summary

Phase 4 adds an in-process, cricket-only adaptive scheduler, provider request
budgeting, persisted change detection, a bounded SSE stream, and cricket-owned
retention. The scheduler is disabled by default (`CRICKET_SCHEDULER_ENABLED=false`)
and never contacts a provider when credentials are absent.

The implementation preserves the Phase 3B contract: Big Balls remains the
authoritative live-score source, Highlightly remains a secondary
fixture/score fallback, conflicting scores are recorded but never averaged, and
a failed refresh never overwrites the last known good database state.

No new infrastructure (Redis, Kafka, cron, external workers) was introduced.
PostgreSQL remains the only shared system of record and the only cross-instance
transport.

---

## 2. Scheduler

### 2.1 Gating and lifecycle

| Concern | Implementation |
|---|---|
| Default state | Disabled unless `CRICKET_SCHEDULER_ENABLED=true` |
| Bean creation | `@ConditionalOnProperty` on both the scheduler and its `TaskScheduler` |
| Execution | Single-threaded `ThreadPoolTaskScheduler` with fixed delay |
| Start | `ApplicationReadyEvent`; initial delay configurable |
| Stop | `@PreDestroy` cancels the scheduled future |
| Credentials | `registry.hasAnyProvider()` is checked before any DB lease or provider call |
| Overlap (single instance) | `AtomicBoolean` in-flight guard skips a tick that would overlap |
| Overlap (multiple instances) | PostgreSQL lease row `cricket_scheduler_leases` |

The lease is short-lived (`CRICKET_SCHEDULER_LEASE_TTL_SECONDS`, default 300),
acquired per tick with a single atomic `INSERT … ON CONFLICT … WHERE
locked_until < clock_timestamp()` statement and released after the tick. A crashed
instance cannot hold it past expiry. `clock_timestamp()` is used instead of the
transaction-start `CURRENT_TIMESTAMP` so renew/release ordering is correct.

### 2.2 Adaptive interval policy

Implemented in `CricketRefreshPolicy` as a pure function over persisted match
state and a supplied `Instant`.

| Observed state | Interval |
|---|---|
| No known matches | 15 min **fixture discovery only**, never live polling |
| Upcoming > 24 h | 12 h (inside the required 6–12 h band) |
| Upcoming ≤ 24 h | 30 min |
| Upcoming ≤ 60 min (or start time passed while still scheduled) | 5 min |
| Live | 60 s |
| Live priority series | 30 s |
| Innings break / rain delay | 4 min (3–5 min band) |
| Tea / lunch / stumps | 12 min (10–15 min band) |
| Completed / terminal phase | No live polling; fixture cadence only |

Multiple live matches use the shortest applicable interval. Break phases take
precedence over priority so a stopped match does not consume quota at 30 s.
Provider free text is mapped to a small phase enum by `CricketPhaseDetector`
(word-boundary matching, so team names such as "Team" are not mistaken for tea).
The observed phase is persisted additively in `cricket_matches.match_phase` and
`cricket_live_state.match_phase`. It is internal scheduling metadata and is not
added to the public match DTO or the SSE payload.

### 2.3 Failure handling and backoff

`CricketBackoffPolicy` implements bounded exponential backoff with ±20 % jitter.
Rate-limit (HTTP 429) responses start at a higher floor
(`CRICKET_BACKOFF_RATE_LIMIT_FLOOR_MS`, default 60 s). The cap
(`CRICKET_BACKOFF_MAX_MS`, default 15 min) is absolute, so retries never continue
indefinitely and cannot form a tight loop. A failed refresh increments the
failure counter; the next successful refresh resets it. Quota exhaustion is
represented as a provider exception with status 429, so it follows the same
backoff path without calling the provider.

Retention is invoked by the same scheduler at most once per
`CRICKET_RETENTION_INTERVAL_MS` (default 24 h).

---

## 3. Quota and request budgeting

### 3.1 Accounting model

New additive table `cricket_provider_usage` holds one row per
`(provider, utc_day)` with `request_count`, `success_count`, `failure_count`,
`rate_limited_count`, `skipped_count` and `updated_at`. Every reservation and
outcome is a single atomic upsert against the primary key, so multiple Render
instances cannot overspend through a read-then-write race.

| Provider | Verified daily limit | Default budget | Default live reserve |
|---|---|---|---|
| Big Balls | 2,000 | 1,500 | 200 |
| Highlightly Basic | 100 | 80 | 10 |

Configured values are clamped to the verified provider limits. Ordinary requests
may consume `budget - reserve`; high-priority live requests may consume the full
budget, preserving headroom for failures and priority live work.

### 3.2 Guard behaviour

`CricketQuotaService` wraps every cache-miss provider call through
`CricketDataService.providerCall(...)`, so cached responses consume no quota.

- The UTC day is derived from an injectable `Clock`; a request at 23:59:59 UTC and
  one at 00:00:01 UTC use different rows (tested).
- Reservation happens **before** the outbound call; an outcome is recorded
  **after** it. A failure is never counted as a success.
- 429 responses are recorded as `rate_limited`, separate from other failures.
- Exhaustion increments `skipped_count` and raises
  `CricketQuotaExceededException` (a `CricketProviderException` with status 429)
  without contacting the provider.
- If accounting itself fails (DB unavailable), the guard **fails closed** and
  raises the same exception rather than allowing unmetered calls.
- Metrics: `cricket.provider.requests{provider,outcome}`.
- No API key, authorization header or raw provider payload is logged.

---

## 4. Change detection and SSE

### 4.1 Change detection

`CricketChangeDetector` compares normalized `CricketMatch` state before and after
persistence:

| Change | Event |
|---|---|
| New internal match | `match.created` |
| `SCHEDULED → LIVE` | `match.started` |
| Status change (other) | `match.updated` |
| Score/overs/wickets/result/per-team total change | `score.updated` |
| Scorecard availability change | `scorecard.updated` |
| Metadata-only change | `match.updated` |
| Identical data | **no event** |

Any score difference is material, including a downward correction. Provider
corrections are therefore never rejected as regressions, and Big Balls remains
authoritative through the existing Phase 3B conflict path. Events are published
only after the corresponding save, so a failed provider call cannot produce a
"score changed" event.

### 4.2 Endpoint

`GET /api/v1/cricket/events` (`text/event-stream`)

- Sends an initial `connected` event with a client id, timestamp and heartbeat
  interval.
- Event names are `match.created`, `match.started`, `match.updated`,
  `score.updated`, `scorecard.updated`.
- Event `id` is `<epochMillis>-<instanceId>-<sequence>`, unique across instances.
- `data` is a compact normalized payload: internal match id, headline, format,
  series, venue, scheduled time, status, score, scorecard availability,
  provider `recordedAt`, Earthpulse `fetchedAt` and optional live state. Full
  scorecards and ball-by-ball history are never sent.
- Provider and Earthpulse timestamps remain separate fields.
- Headers: `Cache-Control: no-cache`, `X-Accel-Buffering: no`,
  `Connection: keep-alive`, content type `text/event-stream`.
- `Last-Event-ID` replays buffered events after that id. If the id is outside the
  ring buffer, a `resync` event is sent instead of silently skipping data.
- Heartbeats are sent when a client has been idle for the configured interval.
- Identical event ids are deduplicated, including events that return through the
  PostgreSQL notify hop.

### 4.3 Bounded concurrency and memory

| Limit | Default |
|---|---|
| Concurrent clients | 32 (`CRICKET_SSE_MAX_CLIENTS`) |
| Per-client queue | 64 events (`CRICKET_SSE_QUEUE_CAPACITY`) |
| Replay ring buffer | 200 events (`CRICKET_SSE_EVENT_BUFFER`) |
| Dispatch threads | 2–4, bounded queue 128 |
| Heartbeat | 15 s (`CRICKET_SSE_HEARTBEAT_MS`) |

When a client queue is full, the client is disconnected and its `SseEmitter` is
completed; the server never grows memory without bound. When the client limit is
reached the endpoint returns a sanitized 503 with error code
`CRICKET_SSE_CAPACITY`. A dispatcher thread exists only while clients are
connected. The SSE service holds no database or provider dependency.

### 4.4 Multi-instance distribution

Cross-instance delivery uses PostgreSQL `LISTEN/NOTIFY` on the `cricket_events`
channel:

- Every persisted material change is delivered locally first, then a compact
  JSON payload (< 7.5 KB) is published with `pg_notify`.
- Each instance starts **one dedicated non-pooled connection** for `LISTEN`
  lazily, only while it has at least one SSE client, and closes it when the last
  client disconnects.
- No connection is held per browser and the Hikari pool is never occupied for
  the lifetime of an SSE connection.
- Notify failures are best-effort: local clients have already received the
  event, and the failure is logged without payload or credentials.
- When `CRICKET_SSE_CROSS_INSTANCE_ENABLED=false`, the bridge is a no-op. In that
  configuration SSE is explicitly **single-instance**: a client receives only
  changes produced by the API instance it is connected to. The default is
  enabled.

The PostgreSQL JDBC driver was changed from `runtime` to compile scope in
`services/api/pom.xml` so the listener can use `PGConnection`. No other
dependency changes were made.

---

## 5. Storage safeguards

- No media binaries, videos, images or ball-by-ball history are stored.
- URLs and compact metadata only, as in Phase 3B.
- Live state is updated in place; Phase 4 adds no per-poll snapshot table.
- `cricket_provider_usage` keeps one row per provider/UTC day, not per request.
- `cricket_scheduler_leases` keeps one row per lock name.
- Retention (`CricketRetentionService`, default 30 days) deletes only
  cricket-owned rows: discrepancies, highlights, live state, scorecards and
  provider usage. Matches, series, players, teams and mappings are retained.
- V16 is additive (`ADD COLUMN IF NOT EXISTS`, `CREATE TABLE IF NOT EXISTS`) and
  contains no `DROP`, `TRUNCATE` or `DELETE`. V15 and all earlier migrations are
  untouched.

Local-only validation:

- PostgreSQL/PostGIS at `127.0.0.1:5433`, database `earthpulse`.
- `flyway_schema_history` contains V16 `cricket scheduler sse`, success.
- `cricket_matches.match_phase`, `cricket_live_state.match_phase`,
  `cricket_provider_usage` and `cricket_scheduler_leases` exist.
- Hibernate `ddl-auto: validate` passes against V16 during the full test suite.
- Production Aiven was **not** contacted or migrated.

---

## 6. Configuration reference

All values are optional and safe by default.

| Variable | Default | Purpose |
|---|---|---|
| `CRICKET_SCHEDULER_ENABLED` | `false` | Master switch |
| `CRICKET_SCHEDULER_TICK_MS` | `30000` | Scheduler resolution |
| `CRICKET_SCHEDULER_INITIAL_DELAY_MS` | `15000` | Start delay |
| `CRICKET_SCHEDULER_LEASE_TTL_SECONDS` | `300` | Distributed lease TTL |
| `CRICKET_SCHEDULER_OWNER_ID` | derived | Instance identity |
| `CRICKET_SCHEDULER_LIVE_LIMIT` | `50` | Bulk live page size |
| `CRICKET_SCHEDULER_FIXTURE_LIMIT` | `50` | Fixture page size |
| `CRICKET_REFRESH_EMPTY_MS` | `900000` | No-match discovery |
| `CRICKET_REFRESH_UPCOMING_FAR_MS` | `43200000` | > 24 h |
| `CRICKET_REFRESH_UPCOMING_24H_MS` | `1800000` | ≤ 24 h |
| `CRICKET_REFRESH_STARTING_SOON_MS` | `300000` | ≤ 60 min |
| `CRICKET_REFRESH_LIVE_MS` | `60000` | Live |
| `CRICKET_REFRESH_LIVE_PRIORITY_MS` | `30000` | Priority live |
| `CRICKET_REFRESH_BREAK_MS` | `240000` | Innings/rain |
| `CRICKET_REFRESH_INTERMISSION_MS` | `720000` | Tea/lunch/stumps |
| `CRICKET_PRIORITY_SERIES` | empty | Comma-separated series terms |
| `CRICKET_BACKOFF_BASE_MS` | `5000` | Backoff base |
| `CRICKET_BACKOFF_MAX_MS` | `900000` | Absolute retry cap |
| `CRICKET_BACKOFF_RATE_LIMIT_FLOOR_MS` | `60000` | 429 floor |
| `CRICKET_BACKOFF_JITTER` | `0.20` | Jitter fraction |
| `CRICKET_BIGBALLS_DAILY_BUDGET` | `1500` | Big Balls budget (max 2000) |
| `CRICKET_BIGBALLS_LIVE_RESERVE` | `200` | Priority reserve |
| `CRICKET_HIGHLIGHTLY_DAILY_BUDGET` | `80` | Highlightly budget (max 100) |
| `CRICKET_HIGHLIGHTLY_LIVE_RESERVE` | `10` | Priority reserve |
| `CRICKET_SSE_MAX_CLIENTS` | `32` | Concurrent SSE clients |
| `CRICKET_SSE_QUEUE_CAPACITY` | `64` | Per-client queue |
| `CRICKET_SSE_EVENT_BUFFER` | `200` | Replay buffer |
| `CRICKET_SSE_HEARTBEAT_MS` | `15000` | Heartbeat |
| `CRICKET_SSE_CROSS_INSTANCE_ENABLED` | `true` | PostgreSQL notify bridge |
| `CRICKET_RETENTION_ENABLED` | `true` | Scheduled retention |
| `CRICKET_RETENTION_INTERVAL_MS` | `86400000` | Retention cadence |
| `CRICKET_RETENTION_DAYS` | `30` | Retention window |

---

## 7. Files

### 7.1 Added — scheduler

- `services/api/src/main/java/com/earthpulse/api/cricket/scheduler/CricketSchedulerProperties.java`
- `.../scheduler/CricketSchedulerConfiguration.java`
- `.../scheduler/CricketAdaptiveScheduler.java`
- `.../scheduler/CricketRefreshPolicy.java`
- `.../scheduler/CricketRefreshPlan.java`
- `.../scheduler/CricketMatchScheduleState.java`
- `.../scheduler/CricketLivePhase.java`
- `.../scheduler/CricketPhaseDetector.java`
- `.../scheduler/CricketBackoffPolicy.java`
- `.../scheduler/CricketSchedulerLeaseService.java`

### 7.2 Added — quota

- `.../quota/CricketQuotaGuard.java`
- `.../quota/CricketQuotaService.java`
- `.../quota/CricketQuotaProperties.java`
- `.../quota/CricketQuotaExceededException.java`
- `.../quota/CricketUsageRepository.java`

### 7.3 Added — events and SSE

- `.../event/CricketChangeType.java`
- `.../event/CricketChangeDetector.java`
- `.../event/CricketChangeEvent.java`
- `.../event/CricketWireEvent.java`
- `.../event/CricketEventPayload.java`
- `.../event/CricketChangePublisher.java`
- `.../event/CricketEventService.java`
- `.../event/CricketEventBus.java`
- `.../event/CricketEventIdGenerator.java`
- `.../event/CricketSseService.java`
- `.../event/CricketSseConfiguration.java`
- `.../config/CricketSseProperties.java`
- `.../event/CricketSseCapacityException.java`
- `.../event/CricketSseClientCountEvent.java`
- `.../event/CricketPostgresEventBridge.java`

### 7.4 Modified

- `.../service/CricketDataService.java`
  - quota-guarded provider calls, scheduler refresh entry points, phase
    persistence, change publication, failure isolation.
- `.../service/CricketRetentionService.java`
  - provider-usage retention.
- `.../controller/CricketController.java`
  - `GET /events`, SSE headers, capacity handler.
- `.../entity/CricketMatchEntity.java`
  - additive `matchPhase` mapping.
- `.../entity/CricketLiveStateEntity.java`
  - additive `matchPhase` mapping.
- `services/api/pom.xml`
  - PostgreSQL driver compile scope (one line removed).

### 7.5 Migration

- `services/api/src/main/resources/db/migration/V16__cricket_scheduler_sse.sql` (new)

### 7.6 Tests added

- `.../cricket/scheduler/CricketRefreshPolicyTest.java`
- `.../cricket/scheduler/CricketPhaseDetectorTest.java`
- `.../cricket/scheduler/CricketBackoffPolicyTest.java`
- `.../cricket/scheduler/CricketAdaptiveSchedulerTest.java`
- `.../cricket/scheduler/CricketSchedulerConfigurationTest.java`
- `.../cricket/scheduler/CricketSchedulerLeaseServiceTest.java`
- `.../cricket/quota/CricketQuotaServiceTest.java`
- `.../cricket/quota/CricketUsageRepositoryTest.java`
- `.../cricket/event/CricketChangeDetectorTest.java`
- `.../cricket/event/CricketEventServiceTest.java`
- `.../cricket/event/CricketEventBusTest.java`
- `.../cricket/event/CricketPostgresEventBridgeTest.java`
- `.../cricket/event/CricketSseServiceTest.java`
- `.../cricket/controller/CricketSseControllerTest.java`
- `.../cricket/service/CricketDataServicePhase4Test.java`

### 7.7 Tests modified

- `.../cricket/schema/CricketSchemaMigrationTest.java` (V16 assertions)
- `.../cricket/service/CricketRetentionServiceTest.java` (usage retention)

---

## 8. Test results

### 8.1 Cricket suite

```
Tests run: 142, Failures: 0, Errors: 0, Skipped: 2
```

The 2 skips are the pre-existing opt-in provider smoke tests. They are not run by
default and consume no provider quota.

### 8.2 Full backend suite

| | Tests | Failures | Errors | Skipped |
|---|---|---|---|---|
| Before Phase 4 (baseline) | 583 | 0 | 0 | 2 |
| After Phase 4 | 674 | 0 | 0 | 2 |

Net: **+91 tests**, no regressions. `BUILD SUCCESS` (Maven exit 0).

### 8.3 Coverage against Phase 4 requirements

| Requirement | Test |
|---|---|
| Scheduler enable/disable | `CricketSchedulerConfigurationTest` |
| Disabled by default | `CricketAdaptiveSchedulerTest.disabledByDefault` |
| Missing credentials → no polling | `CricketAdaptiveSchedulerTest.missingCredentialsSkipPolling` |
| Every adaptive interval | `CricketRefreshPolicyTest` (13 cases) |
| No overlapping ticks | `CricketAdaptiveSchedulerTest.ticksNeverOverlap` |
| Distributed lease | `CricketSchedulerLeaseServiceTest` |
| Bulk live refresh | `CricketAdaptiveSchedulerTest`, `CricketDataServicePhase4Test` |
| Quota UTC boundary | `CricketQuotaServiceTest.utcDayBoundary`, `CricketUsageRepositoryTest.daysAreIndependent` |
| Quota atomic cap | `CricketUsageRepositoryTest.reservationsAreCappedAtomically` |
| 429 vs failure accounting | `CricketQuotaServiceTest.recordsOutcomesSeparately`, `CricketDataServicePhase4Test.rateLimitIsRecordedSeparately` |
| Backoff/retry cap/jitter | `CricketBackoffPolicyTest` |
| Timeout/failure isolation | `CricketDataServicePhase4Test.failedRefreshKeepsStoredScore`, `failedFixtureRefreshIsIsolated` |
| No overwrite on failure | `CricketDataServicePhase4Test.failedRefreshKeepsStoredScore` |
| Change detection / duplicate suppression | `CricketChangeDetectorTest`, `CricketEventServiceTest`, `CricketSseServiceTest.suppressesDuplicateEvents` |
| SSE initial event | `CricketSseServiceTest.initialConnectionEvent` |
| SSE update event | `CricketSseServiceTest.deliversMaterialChange` |
| SSE heartbeat | `CricketSseServiceTest.sendsHeartbeats` |
| SSE disconnect | `CricketSseServiceTest.shutdownDisconnectsClients` |
| SSE client limit | `CricketSseServiceTest.enforcesClientLimit`, `CricketSseControllerTest.capacityReturnsServiceUnavailable` |
| SSE queue limit | `CricketSseServiceTest.disconnectsSlowClient` |
| Event IDs / reconnect replay | `CricketEventServiceTest.eventIdsAreUnique`, `CricketSseServiceTest.replaysEventsAfterLastEventId`, `unknownLastEventIdTriggersResync` |
| Cross-instance distribution | `CricketEventBusTest`, `CricketPostgresEventBridgeTest` |
| Retention restricted to cricket tables | `CricketRetentionServiceTest`, `CricketUsageRepositoryTest.deletesOnlyOldUsage` |
| No DB connection in SSE lifetime | `CricketSseServiceTest.sseServiceDoesNotOwnDatabaseConnections` |
| Migration additive/non-destructive | `CricketSchemaMigrationTest` |

Normal tests use mocks or local PostgreSQL only. No test calls a real provider;
`BIGBALLS_API_KEY` and `HIGHLIGHTLY_API_KEY` are not required.

---

## 9. Isolation verification

- `git diff --name-only` shows exactly one tracked change:
  `services/api/pom.xml` (PostgreSQL driver scope).
- No tracked news, ingestion, dedup, processing, market, story, globe, marker,
  publisher, feed, GitHub Actions or frontend file is modified.
- V15 and all earlier migrations are unchanged. Writing V16 caused Flyway to
  validate V15's checksum successfully during every Spring context start.
- No frontend files, homepage, Live Platform navigation, globe markers or
  frontend polling/EventSource were touched.
- No secrets, API keys, authorization headers or provider payloads appear in
  source, tests, logs or this report.
- No commit, push, deployment, Render environment change or production Aiven
  migration was performed.

---

## 10. Limitations and decisions

1. **Cross-instance delivery depends on PostgreSQL `LISTEN/NOTIFY`.** This is the
   only shared transport available without new infrastructure. If
   `CRICKET_SSE_CROSS_INSTANCE_ENABLED=false`, or the database does not support
   `LISTEN/NOTIFY`, SSE is single-instance; this is documented rather than hidden.
2. **One dedicated non-pooled connection per instance while SSE clients exist.**
   This is the `LISTEN` bridge connection, not one per client, and it is closed
   when the last client disconnects. The Hikari pool is not used.
3. **The replay buffer is local to each instance.** After failover, a
   `Last-Event-ID` may not exist in the new instance's buffer; clients then
   receive a `resync` event instead of missing changes silently.
4. **Quota accounting is conservative.** Budgets default below verified limits and
   fail closed if the accounting table is unavailable. Operators can raise
   budgets up to the verified limits via environment variables.
5. **Retention is time-based, not snapshot-based.** Live state is updated in
   place, so the 30-day retention only removes rows whose owning match has not
   been refreshed within the window.
6. **Highlightly public-display licensing and the Basic-plan standings 401 remain
   external/provider issues**, unchanged from Phase 3A/3B. They do not block the
   scheduler, quota or SSE paths.

---

## 11. Explicit stop

Phase 4 is complete. No React Cricket Centre integration, homepage/Live Platform
navigation change, globe marker, frontend polling/EventSource, news change,
production environment change, production migration, commit, push or deployment
was performed. Work is paused here pending explicit approval before Phase 5.

# EARTHPULSE CRICKET — Phase 5.1 Live Telemetry Reliability Report

**Date (UTC):** 2026-12-17  
**Scope:** Phase 5.1 live telemetry correctness, freshness/availability reporting, bounded Big Balls `/state` polling, regression tests, and schema nullability verification from `docs/cricket/PHASE5_0_DATA_QUALITY_AUDIT.md`.  
**Guardrails respected:** Local PostgreSQL only (`127.0.0.1:5433/earthpulse`); no production/Aiven/Neon access; no provider API calls during verification; no API keys logged or exposed; no commits, pushes, deployments, unrelated refactors, or Phase 5.2 work; `GRP-026` and `GRP-059` data untouched; existing historical score rows not rewritten.

---

## 1. Executive Summary

Phase 5.1 fixes the verified live-data defects identified in the Phase 5.0 audit without changing provider priority (Big Balls primary, Highlightly secondary) and without increasing polling frequency or daily budgets.

The main outcomes are:

1. **Unknown scores remain unknown.** `cricket_live_state.runs` and `wickets` are nullable via a minimal V20 migration. Highlightly score strings without a slash no longer coerce missing wickets to `0`; Big Balls and Highlightly partial payloads preserve missing fields as `null`.
2. **Partial/stale responses no longer overwrite better canonical data.** Same-provider payloads merge only evidence-backed fields; older/untimestamped Big Balls snapshots and clock-skewed/out-of-order Highlightly snapshots are rejected; cross-provider rows are not field-mixed; terminal matches cannot revert status/phase or have known scores lowered by stale non-terminal payloads.
3. **Big Balls detailed live telemetry is refreshed on the existing scheduler cadence.** `refreshActiveLiveStates` polls `/state` for active Big Balls-mapped matches, persists overs/runs/wickets/RR/target/required RR/`provider_recorded_at`/`fetched_at`, skips state fetched within the last 5 minutes, is bounded by `liveStatePollLimit` (default 10, max 50), uses the normal non-priority budget (`reason=live_state`), stops when normal budget is exhausted, and breaks on HTTP 429.
4. **Freshness reports actual observation/fetch time.** Backend detail freshness prefers live-state `earthpulseFetchedAt`, then `providerRecordedAt`, then `earthpulseUpdatedAt`, before match `updatedAt`, and stale reporting no longer requires a persisted provider `DOWN` state. Frontend unified freshness prefers state `earthpulseFetchedAt` over maintenance `updatedAt`/`lastUpdatedAt`.
5. **Cross-provider live-state consistency is enforced.** Big Balls rows are authoritative when present; a Big Balls-primary match never presents secondary-provider rows as its canonical situation; Highlightly rows are not replaced by Big Balls state without score evidence.
6. **Frontend contracts and rendering match backend nullability.** `CricketScoreState.runs`/`wickets` are `number | null`, SSE parsing preserves nulls without zero coercion, and Match Detail renders honest unknown scores (`Score unavailable`) rather than fabricated `0` wickets.

---

## 2. Root Causes Fixed

| Root Cause (Before) | Phase 5.1 Fix (After) | Evidence / Verification |
|---|---|---|
| `cricket_live_state.runs`/`wickets` were `NOT NULL` in V15, forcing adapters to coerce missing values to `0`. | V20 drops `NOT NULL` on both columns; existing `chk_cricket_live_state_nonneg` remains and passes `NULL` in PostgreSQL. Entity/DTO fields are nullable `Integer`. | `CricketV20SchemaIntegrationTest` verifies Flyway version 20, `information_schema.columns.is_nullable = YES`, null persistence, known-value persistence, and non-negative constraint presence. |
| Highlightly `storeLiveState` wrote `wickets = 0` when a provider score string omitted `/N`. | Missing wickets stay `null`; existing known wickets/overs/target are preserved when a later payload is incomplete. | `CricketPhase51LiveTelemetryTest.highlightlyMissingWicketsPersistsNull`, `highlightlyPartialStateDoesNotEraseKnownTelemetry`; frontend SSE/rendering tests. |
| Big Balls `/state` was only called on Match Detail visits, leaving live cards/state without overs/wickets/RR/target and stale. | Added bounded `refreshActiveLiveStates` called from `CricketAdaptiveScheduler` after a successful live snapshot on the existing live cadence. | `CricketAdaptiveSchedulerTest.liveRefreshTriggersBoundedLiveStatePolling`; `CricketPhase51LiveTelemetryTest.refreshActiveLiveStates*` (freshness skip, limit, budget, 429, unconfigured). |
| Older or untimestamped Big Balls snapshots could overwrite newer canonical data. | Same-provider Big Balls snapshots are rejected when incoming `recorded_at` is missing or older than stored `provider_recorded_at`; future `fetched_at` rows are protected. | `bigBallsStaleOrUntimestampedStateRejected`. |
| Incomplete Big Balls `/state` payloads (e.g. missing `runs`) could regress the match-level total after a summary refresh. | `applyBigBallsState` preserves same-provider live-state runs/wickets/overs as fallbacks and keeps known totals; incomplete same-provider state merges only evidence-backed fields. | `bigBallsMissingWicketsAndPartialPayloadsRemainHonest` (initially failed with total reverted 110 → 100; fixed and passing). |
| Stale non-terminal Highlightly payloads could revert a terminal match's phase to `LIVE` or rewrite terminal scores. | Raw incoming status is evaluated separately from terminal-protected normalization; stale non-terminal payloads on terminal matches cannot change score, cannot store live state, and force terminal status/phase to remain completed. Terminal incomplete payloads only fill missing fields (`mergeMissingScore`). | `staleHighlightlyPayloadCannotRevertTerminalMatch` (initially failed phase `COMPLETED` → `LIVE`; fixed and passing), `terminalMatchIncompletePayloadOnlyFillsMissingFields`. |
| Mixed-provider live-state rows could be presented together or secondary rows treated as canonical. | `selectConsistentLiveState` filters Big Balls rows when present, returns empty for Big Balls-primary matches with only secondary rows, and preserves Highlightly rows for Highlightly-primary matches. Big Balls state replaces cross-provider rows without field mixing. | `selectConsistentLiveStateFiltersCrossProviderRows`; applied in both detail refresh and read service. |
| Freshness used maintenance `updated_at` and required persisted provider `DOWN` for stale flags, masking stale fetched data. | Backend detail freshness uses live-state fetched/provider timestamps first; stale is based on age regardless of provider health. Frontend uses state `earthpulseFetchedAt` over `lastUpdatedAt`/`earthpulseUpdatedAt`. | Backend `detailFreshnessUsesFetchedTimestampAndFlagsStaleWithoutDegradedProvider`; frontend `uses the live-state fetched timestamp over newer maintenance/updated timestamps`. |
| Conflict score comparison could NPE on null totals/wickets. | `CricketConflictService.sameScore` uses null-safe `Objects.equals`. | Covered by clean cricket test suite and Phase 5.1 compile/test run. |

---

## 3. Files Changed

### Backend

- `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchRefreshService.java`
  - Null-preserving Highlightly/Big Balls state ingest, partial-score merges, stale/terminal/cross-provider guards, provider timestamp parsing, `refreshActiveLiveStates`, scheduler-safe `/state` polling.
  - Fixed terminal phase protection and Big Balls partial-state total fallback found during Phase 5.1 regression testing.
- `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchReadService.java`
  - Detail freshness prioritizes live-state fetched/provider timestamps; stale reporting no longer requires degraded provider status.
- `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketModelMapper.java`
  - Nullable score-state mapping and `selectConsistentLiveState` cross-provider filter.
- `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketConflictService.java`
  - Null-safe `sameScore` comparison.
- `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketDataService.java`
  - Exposes `LiveStateRefreshResult` and `refreshActiveLiveStates`.
- `services/api/src/main/java/com/earthpulse/api/cricket/scheduler/CricketAdaptiveScheduler.java`
  - Calls bounded live-state polling after successful live snapshot refresh.
- `services/api/src/main/java/com/earthpulse/api/cricket/scheduler/CricketSchedulerProperties.java`
  - `liveStatePollLimit` property (`CRICKET_SCHEDULER_LIVE_STATE_LIMIT`, default 10, bounded 0–50).
- `services/api/src/main/java/com/earthpulse/api/cricket/entity/CricketLiveStateEntity.java`
  - Nullable `Integer` runs/wickets mapping.
- `services/api/src/main/java/com/earthpulse/api/cricket/model/CricketScoreState.java`
  - Nullable `Integer` runs/wickets DTO contract.
- `services/api/src/main/resources/db/migration/V20__cricket_live_state_nullable_score_fields.sql`
  - Minimal justified migration: drops `NOT NULL` from `cricket_live_state.runs`/`wickets`; non-destructive, no row changes.

### Frontend

- `apps/web/src/features/sports/cricketTypes.ts`
  - `CricketScoreState.runs`/`wickets` are nullable.
- `apps/web/src/features/sports/cricketSse.ts`
  - SSE live-state parser preserves missing runs/wickets as `null` and keeps provider/fetched/updated timestamps separate.
- `apps/web/src/features/sports/cricketUtils.ts`
  - Unified freshness prefers state `earthpulseFetchedAt` over maintenance/status timestamps.
- `apps/web/src/components/sports/MatchDetail.tsx`
  - `LiveStateList` renders honest unknown scores and exports the presentational component for direct regression rendering tests.

### Tests Added / Updated

- `services/api/src/test/java/com/earthpulse/api/cricket/service/CricketPhase51LiveTelemetryTest.java` (13 tests)
- `services/api/src/test/java/com/earthpulse/api/cricket/schema/CricketV20SchemaIntegrationTest.java` (2 tests)
- `services/api/src/test/java/com/earthpulse/api/cricket/schema/CricketSchemaMigrationTest.java` (V20 static migration assertions)
- `services/api/src/test/java/com/earthpulse/api/cricket/scheduler/CricketAdaptiveSchedulerTest.java` (live-state hook + bounded limit assertions)
- `apps/web/src/features/sports/cricketPhase51LiveTelemetry.test.tsx` (3 tests: SSE nullability, fetched-vs-updated freshness, honest Match Detail rendering)

### Report

- `docs/cricket/PHASE5_1_LIVE_TELEMETRY_REPORT.md` (this document)

---

## 4. Verification Results

### 4.1 Backend

Commands executed from repository root:

- `mvn -q -f services/api/pom.xml -Dtest=CricketPhase51LiveTelemetryTest,CricketAdaptiveSchedulerTest,CricketSchemaMigrationTest,CricketV20SchemaIntegrationTest test`
  - **Result: PASS** — 13 + 12 + 9 + 2 = **36 tests, 0 failures, 0 errors**.
- `mvn -q -f services/api/pom.xml clean test -Dtest='com.earthpulse.api.cricket.**.*Test'`
  - **Result: PASS (exit code 0)** — **69 test suite files, 399 tests, 0 failures, 0 errors, 6 skipped** (opt-in live verification tests gated by environment variable). Clean build cleared the previously observed stale `target/test-classes` `CricketScoreState` constructor issue.

During test development, two new regression tests initially failed and exposed real defects that were fixed in `CricketMatchRefreshService`:

1. `staleHighlightlyPayloadCannotRevertTerminalMatch`: terminal match phase was overwritten to `LIVE` by a stale Highlightly `In Play` payload; now preserved as `COMPLETED`.
2. `bigBallsMissingWicketsAndPartialPayloadsRemainHonest`: a partial Big Balls `/state` payload without `runs` regressed the match total from `110` back to stale summary `100`; now preserves same-provider live-state values (`110`) while filling new wickets/target/required RR.

### 4.2 Frontend

Commands executed from `apps/web`:

- `npx vitest run src/features/sports/cricketPhase51LiveTelemetry.test.tsx src/features/sports/cricketSse.test.ts src/features/sports/cricketPhase5UnifiedFreshness.test.tsx src/components/sports/MatchDetail.test.tsx`
  - **Result: PASS** — 4 files, **33 tests passed**.
- `npx vitest run`
  - **Result: PASS** — **75 test files, 709 tests passed**.
- `npx tsc --noEmit`
  - **Result: exit code 2** — **136 pre-existing TypeScript errors**, **0 errors in cricket/sports files**. Errors are in unrelated existing test files (e.g. `src/app/smoke.test.ts`, `src/app/api/v1/news/newsRoutes.test.ts`). Reported accurately; no unrelated fixes were made.
- `npm run build`
  - **Result: PASS (exit code 0)** — Next.js 14.2.35 production build compiled, linted/type-checked via Next, generated all routes including `/sports/cricket`, `/sports/cricket/[matchId]`, `/sports/cricket/players/[playerId]`, and `/api/v1/cricket/[...path]`.

---

## 5. Integrity and Quota Verification

### 5.1 Local Database Integrity (Read-Only Queries)

Read-only local snapshot before/after implementation remained consistent:

| Table | Rows |
|---|---:|
| `cricket_matches` | 784 |
| `cricket_live_state` | 206 (3 BIGBALLS + 203 HIGHLIGHTLY) |
| `cricket_scorecards` | 93 |
| `cricket_series` | 188 |
| `cricket_teams` | 250 |
| `cricket_players` | 1 |
| `cricket_standings` | 1 |
| `cricket_highlights` | 6 |
| `cricket_discrepancies` | 984 |
| `cricket_discovery_checkpoints` | 79 |

- Flyway schema history: versions **19** and **20** both present with `success = true`; migration validation reports 20 migrations up to date.
- V20 integration test data rolled back: `cricket_live_state` rows with `match_id = 'v20-test-match'` = **0**.
- No existing historical rows were updated, including the 68 Highlightly zero-wicket rows, 51 `COMPLETED` live-state rows, and blocked groups `GRP-026`/`GRP-059`.

### 5.2 Quota and Provider-Call Safety

- **No real provider API calls** were made during implementation or verification; tests use Mockito/mock clients or in-memory fixtures, and the opt-in live validation test remained skipped.
- Budget configuration unchanged:
  - Big Balls: configured 1,500/day vs verified 2,000/day; live reserve 200 → normal non-priority limit 1,300.
  - Highlightly: configured 80/day vs verified 100/day; live reserve 10 → normal non-priority limit 70.
- New `/state` polling uses `providerCall(..., priority=false, reason="live_state")`, checks `quotaGuard.hasNormalBudget(BIGBALLS)` before each request, respects the existing atomic `CricketQuotaService.tryAcquire` guard, and breaks on HTTP 429. It does not consume the live-priority reserve and does not change existing polling frequencies.
- Local `cricket_provider_usage` snapshot:
  - 2026-12-16 baseline unchanged: Big Balls 209 requests, Highlightly 80 requests.
  - 2026-12-17: 2 Big Balls quota reservations from mocked Spring test background refresh paths (`success=0`, `failure=0`); 0 Highlightly reservations; no outbound provider calls.
- Provider health snapshot unchanged: Big Balls `UP`; Highlightly `DOWN` with 16 consecutive failures and `HIGHLIGHTLY daily request budget exhausted` (from prior state).

---

## 6. Scheduler and Checkpoint Status

- Scheduler remains **opt-in and disabled by default** (`earthpulse.cricket.scheduler.enabled` / `CRICKET_SCHEDULER_ENABLED=false`).
- New `refreshActiveLiveStates` hook runs only after a successful existing live snapshot refresh in `CricketAdaptiveScheduler.refreshDecision`, so it does not introduce a new tick cadence.
- Existing checkpoint persistence and recovery were verified by the clean cricket suite, including `CricketAdaptiveSchedulerPhase5Test.schedulerCursorsPersistAcrossRestart` (persists cursors/windows to `cricket_discovery_checkpoints` and recovers them after restart) and the scheduler tests covering checkpoint writes for upcoming/completed/series/datasets/reconcile.
- Local checkpoints remain at their prior snapshot values because the scheduler is not enabled in the local runtime; Phase 5.1 did not run the scheduler or rewrite checkpoint state.

---

## 7. Remaining Provider Limitations and Out of Scope

- **Highlightly:** no explicit provider timestamp (`providerRecordedAt` stays `null`), no run-rate/required-run-rate fields, no scorecard endpoint, no bulk live endpoint, and Basic quota 100/day (configured 80/day).
- **Big Balls:** `/state` is free/verified, but `/deliveries` is Pro-only (HTTP 403) and there is no cricket standings endpoint (HTTP 400).
- **Not added in Phase 5.1:** `battingTeam`, `dlsTarget`/`target` distinction, and `resultMethod` live-state columns/fields. `dlsTarget` continues to fall back into `target`; no schema expansion beyond V20 was made.
- **Existing historical rows:** the pre-existing Highlightly zero-wicket/completed rows and blocked `GRP-026`/`GRP-059` groups were intentionally not rewritten in Phase 5.1; they remain historical evidence until a separately approved reconciliation.
- **Operations:** scheduler activation and checkpoint advancement in a running deployment require explicit opt-in configuration; Phase 5.1 verifies the code/tests only and does not enable production scheduling.

---

## 8. Stop Point

Phase 5.1 is complete. Per instructions, work stops here for review; Phase 5.2 (scorecard backfill/innings completeness) has not been started.

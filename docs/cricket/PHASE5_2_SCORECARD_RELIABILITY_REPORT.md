# Phase 5.2 — Completed Scorecard Reliability Report

**Scope:** completed-match scorecard coverage and integrity only. No Phase 5.3
work, no player/series expansion, no plan upgrade, no production/provider calls.
**Environment:** local PostgreSQL only (`127.0.0.1:5433/earthpulse`); no
production DB, no provider quota consumed, no commits/pushes/deployments.
**Provider scope:** Big Balls (`/v1/cricket/matches/{id}/scorecard`) and
Highlightly (no scorecard endpoint). No Highlightly scorecard calls, no Big
Balls Pro deliveries.

---

## 1. Objective

Improve completed-match scorecard coverage/integrity using only verified
provider capabilities, keep unknown values unknown (never invent scores/overs/
players/extras/innings), prevent incomplete/stale refreshes from overwriting
richer stored scorecards, make refreshes idempotent, never present an
unavailable-provider response as a successful scorecard, and stop retrying
permanently-unavailable endpoints while respecting quota guards and daily
budgets.

---

## 2. Baseline (before) — exact counts and query scope

All numbers are read-only queries against the local DB; no writes were made by
this phase.

**Matches by provider/status**

| Provider | Status | Count |
|---|---|---:|
| BIGBALLS | COMPLETED | 141 |
| BIGBALLS | LIVE | 19 |
| BIGBALLS | SCHEDULED | 474 |
| HIGHLIGHTLY | COMPLETED | 42 |
| HIGHLIGHTLY | LIVE | 18 |
| HIGHLIGHTLY | SCHEDULED | 86 |
| HIGHLIGHTLY | ABANDONED | 2 |
| HIGHLIGHTLY | POSTPONED | 2 |

**`cricket_scorecards` (total 93)**

```
AVAILABLE              26
UNAVAILABLE_ON_PROVIDER 63   (42 Highlightly + 19 Big Balls COMPLETED + 2 ABANDONED)
PENDING                 3
UNAVAILABLE             1
```

Of the 141 Big Balls `COMPLETED` matches: 26 `AVAILABLE`, 19
`UNAVAILABLE_ON_PROVIDER`, 3 `PENDING`, **93 have no scorecard row**.

**Inside the 26 `AVAILABLE` cards (53 innings, 393 batting rows)**

| Field | Null/empty count (of 53 innings) |
|---|---:|
| `runs` | 0 (all **derived** from batting sum) |
| `wickets` | 0 (all **derived** from dismissal count) |
| `overs` | 53 |
| `extras` | 53 |
| non-empty `fallOfWickets` | 0 |
| non-empty `partnerships` | 0 |
| generic `teamName` (`Innings N`) | 53 |

**Checkpoints `sc:unavail:*` (42 total)**

```
OK                        24  (next_run_at null)
UNAVAILABLE_UNSUPPORTED    18  (next_run_at in the past -> retried every 6h forever)
```

**Provider usage (`cricket_provider_usage`)**

```
BIGBALLS 2026-12-17  3   success 0   failure 0
BIGBALLS 2026-12-16 209  success 186 failure 12
BIGBALLS 2026-12-15 441  success 430 failure 2   skipped 82
BIGBALLS 2026-12-14 211  success 196 failure 13
HIGHLIGHTLY 2026-12-16  80 (65 success / 15 failure / 17 skipped)
```

Big Balls normal budget is ~1,300/day, so ~200–440/day was actually consumed.

Query scope: `cricket_matches`, `cricket_scorecards` (JSON `innings` expanded
with `jsonb_array_elements`), `cricket_discovery_checkpoints`,
`cricket_provider_usage`.

---

## 3. Root causes and fixes

### 3.1 Provider `meta.available` was dropped, so unavailable responses looked available

- **Root cause.** The real Big Balls envelope places `meta` as a **sibling of
  `data`** (`{"data":{…},"meta":{"available":false,…}}`,
  `docs/CRICKET_PHASE3A_PROVIDER_VERIFICATION.md`). `fetchScorecard` unwrapped
  `data` and parsed only that node, so `meta` (and its `available` flag) was
  lost. Every response was then treated as available
  (`dto.meta() == null` ⇒ available).
- **Fix.** `services/api/src/main/java/com/earthpulse/api/cricket/client/BigBallsCricketClient.java`
  — after parsing `data`, if `meta` is null and the root has a sibling `meta`
  object, parse it and return it on the DTO (still tolerating a nested `meta`).

### 3.2 Innings `runs`/`wickets` were fabricated

- **Root cause.** `CricketMatchRefreshService.toInnings` derived `runs` =
  batting sum (+ optional extras) and `wickets` = dismissal count whenever the
  provider omitted them. The real scorecard payload supplies neither, so all
  53 stored innings' totals were fabricated.
- **Fix.** `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchRefreshService.java`
  — use provider-supplied `runs`/`wickets`/`overs` only; otherwise leave them
  `null`. Removed the now-unused `resolveExtrasTotal` helper.

### 3.3 Partial/stale refreshes could overwrite richer stored scorecards

- **Root cause.** `refreshScorecard` replaced stored innings whenever the
  incoming response was `AVAILABLE` and non-empty, even if it contained fewer
  innings or fewer populated fields (a partial payload). An earlier version of
  this fix compared only inning and batting/bowling row *counts*, so a payload
  with the same number of rows but omitted `runs`/`wickets`/`overs`/`extras`/
  `fall_of_wickets`/`partnerships` could still overwrite richer stored data.
- **Fix (review correction #1).** Replaced the coarse `inningsRichness(...)`
  count with a field-level, non-inventing `mergeScorecard(...)` /
  `mergeInnings(...)` reconciliation:
  - innings totals `runs`/`wickets`/`overs` are taken from the incoming payload
    only when supplied, otherwise the stored provider-supplied value is kept;
  - `extras` is chosen by populated-field count (never fabricated);
  - `fallOfWickets`/`partnerships` are preserved whenever the incoming payload
    is empty/absent;
  - batting/bowling detail is kept from whichever side is richer (row count
    then populated-field count).
  Extra stored innings are never dropped when the incoming payload is shorter.
  No value is ever derived or invented; incoming non-null values are still
  accepted as legitimate corrections (e.g. a corrected total, or a demonstrably
  newer card). The outcome is marked stale when stored data had to be preserved.

### 3.3b Stale-response protection (review correction #2)

- **Root cause.** There was no timestamp-based staleness check, so an older
  provider response could in principle overwrite fresher stored data.
- **Fix.** `BigBallsScorecardMetaDto` now surfaces an optional provider
  timestamp (`updated_at` with `updatedAt`/`fetchedAt`/`generatedAt`/`timestamp`
  aliases); it is never inferred. `mergeScorecard(...)` rejects an older
  provider response outright (stored card kept whole, marked stale), and, when
  the timestamp is equal or absent (freshness cannot be established), falls back
  to the conservative field-level preservation above. Idempotency is unchanged:
  an identical re-refresh still produces an equal merged payload and performs no
  write/event.

### 3.4 Refreshes were not idempotent

- **Root cause.** Every refresh re-saved the scorecard and match rows, bumped
  `updated_at`, and published `scorecardChanged`/`matchChanged` even when the
  content was unchanged, making repeated refreshes look like fresh provider
  activity.
- **Fix.** Compute `inningsChanged`/`availabilityChanged`/`matchFlagChanged`
  and only save rows, bump `updated_at`, publish events, or invalidate cache
  when something actually changed.

### 3.5 A stored `AVAILABLE` card with empty innings was served as a success

- **Root cause.** `CricketScorecardService.loadScorecardFromDb` required valid
  innings for the fast path but then fell through to a branch that returned the
  stored card (its `AVAILABLE` status with empty innings) as-is.
- **Fix.** When the stored availability is `AVAILABLE` but the parsed innings
  are empty, serve it as `PENDING` (active) / `UNAVAILABLE_ON_PROVIDER`
  (otherwise), mark it stale, and force a refresh so an empty card is never
  rendered as authoritative.

### 3.6 Confirmed-unavailable scorecards were retried forever

- **Root cause.** `recoverCompletedScorecards` scheduled the `sc:unavail:*`
  checkpoint only 6 hours ahead on confirmed unavailability, so 18 permanently
  card-less matches were re-queried every 6 hours indefinitely.
- **Fix.** Apply a long bounded backoff
  (`CONFIRMED_UNAVAILABLE_BACKOFF = 30 days`) for confirmed unavailable
  scorecards. The endpoint is not declared permanently dead (a slow re-check
  remains), but the churn stops.

### 3.7 Quota exhaustion was mislabeled as permanent unavailability

- **Root cause.** `CricketQuotaExceededException` extends `CricketProviderException`,
  so a locally exhausted budget was caught as a provider failure in
  `refreshScorecard` (marking health DOWN) and, in the recovery loop, recorded
  as `UNAVAILABLE_UNSUPPORTED` with a permanent-style checkpoint.
- **Fix.** `refreshScorecard` now catches quota exhaustion first: it serves
  stored data (or `PENDING` when none), does **not** mark provider health
  failed, and treats the condition as transient. `recoverCompletedScorecards`
  stops the scan when budget is exhausted (guarded at the top of each attempt
  and again after a non-available outcome) without writing an unavailability
  checkpoint.

### 3.8 Throughput (bounded, within budget)

- **Root cause.** Reconcile-tick recovery batch default `6/hour` plus
  `2` completed-window enrichments left the ~93-match Big Balls backlog
  draining slowly, despite >1,000/day unused normal budget.
- **Fix.** Raised `CRICKET_COMPLETED_SCORECARD_RECOVERY_BATCH` default `6 → 12`
  and `MAX_COMPLETED_SCORECARD_ENRICHMENTS` `2 → 4`. Worst case ≈ 16
  scorecard calls/hour ≈ 384/day, comfortably inside the ~1,300/day normal
  budget. Combined with §3.6, the previously wasted retries now go to genuinely
  unqueried matches.

### 3.9 Recovery loop misclassified unexpected failures (review correction #3)

- **Root cause.** In `recoverCompletedScorecards()`, `catch (RuntimeException
  ignored) { confirmedUnavailable++; }` treated every unexpected runtime failure
  (bad payload, parse error, NPE) as a confirmed provider unavailability. It
  inflated the `confirmedUnavailable` count and — via the same branch — risked
  writing a 30-day "permanently unsupported" checkpoint for a transient bug.
- **Fix.** The three outcomes are now distinct:
  - **Confirmed provider unavailability** (a non-`AVAILABLE` outcome, e.g.
    `meta.available=false`) → `confirmedUnavailable++` and the bounded 30-day
    `sc:unavail:*` checkpoint, as before.
  - **Quota exhaustion** (`CricketQuotaExceededException`) → breaks the scan,
    no checkpoint, no health failure (unchanged from §3.7).
  - **Unexpected runtime failure** (`RuntimeException`) → a new
    `unexpectedFailures` counter; the loop continues scanning, no checkpoint is
    written and provider health/availability are untouched.
  `ScorecardRecoveryReport` gained an `unexpectedFailures` field so the
  distinction is observable.

---

## 4. Provider-supported vs unavailable fields

Verified from the trimmed `/scorecard` payload
(`docs/CRICKET_PHASE3A_PROVIDER_VERIFICATION.md`):

**Supplied by Big Balls**
- `innings_number`, `batting[]` (`player_id`, `player_name`, `runs`, `balls`,
  `fours`, `sixes`, `strike_rate`, `dismissal_type`, `dismissal_bowler_id`),
  `bowling[]` (`player_id`, `player_name`, `overs`, `maidens`, `runs`,
  `wickets`, `economy`, `wides`, `no_balls`), and `meta.available`.
- `meta.updated_at` is **optional** — the provider does not currently publish a
  reliable scorecard timestamp, so it is only used when present and aliased
  (`updated_at`/`updatedAt`/`fetched_at`/`fetchedAt`/`generated_at`/
  `generatedAt`/`timestamp`). It is never inferred.

**Not supplied by Big Balls (kept unknown, never invented)**
- Innings-level `team_name`/`batting_team` → honest `Innings N` fallback.
- Innings `runs`, `wickets`, `overs`.
- `extras`, `fall_of_wickets`, `partnerships`.

**Highlightly**
- No scorecard endpoint (verified in Phase 3A); Highlightly-only completed
  matches remain `UNAVAILABLE_ON_PROVIDER` and are marked without any provider
  call.

---

## 5. Checkpoint and quota behavior

| Situation | Behavior |
|---|---|
| Confirmed unavailable completed card (Big Balls) | `sc:unavail:<id>` `UNAVAILABLE_UNSUPPORTED`, next run ≈ now + 30 days; skipped while suppressed |
| Card becomes available | `sc:unavail:<id>` cleared to `OK` |
| Highlightly-only completed match | `UNAVAILABLE_ON_PROVIDER` scorecard row created, zero provider calls |
| Daily budget exhausted | Recovery scan stops; no permanent checkpoint; health untouched; next run governed by the budget reset |
| Unexpected runtime failure | Counted in `unexpectedFailures`; loop continues; no checkpoint; health untouched |
| On-demand GET `/scorecard` | DB-first, provider-free; async/eligible refresh only; stale marker surfaced via `CricketDataStatus` |

The only new local-DB effect from validation runs was a single Big Balls
`request_count` reservation on `2026-12-17` (success/failure `0`) from the test
context; no provider HTTP calls were made (the Spring scheduler is disabled in
tests via `earthpulse.cricket.scheduler.enabled=false`).

---

## 6. Tests

### Added
- `services/api/src/test/java/com/earthpulse/api/cricket/service/CricketPhase52ScorecardReliabilityTest.java` (new, now **10 tests**):
  supplied-totals/unknowns-null; richer-stored-card protection; idempotent
  repeat refresh; quota exhaustion honesty; long confirmed-unavailable backoff;
  stored-empty-`AVAILABLE` not served as available; **equal-row-count payload
  omitting populated fields preserves stored totals/extras/FOW/partnerships;
  older provider response rejected; equal provider timestamp falls back to field
  preservation; unexpected runtime failure is not counted as confirmed
  unavailability**.
- `services/api/src/test/java/com/earthpulse/api/cricket/client/BigBallsCricketClientTest.java`
  — added a sibling-envelope `meta.available=false` parsing test.

### Updated
- `services/api/src/test/java/com/earthpulse/api/cricket/service/CricketDataServicePhase2Test.java`
  — the old assertion expected the fabricated `runs=89`; updated to assert
  `runs`/`wickets` stay `null` when the provider omits them, while supplied
  extras/FOW/partnerships are still preserved.

### Commands and results (post-correction)
```
mvn -q -f services/api/pom.xml -DskipTests compile       # exit 0
mvn -q -f services/api/pom.xml -DskipTests test-compile  # exit 0
mvn -q -f services/api/pom.xml test -Dtest='CricketPhase52ScorecardReliabilityTest'
  -> 10 tests, 0 failures, 0 errors, 0 skipped             (exit 0)
mvn -q -f services/api/pom.xml test -Dtest='com.earthpulse.api.cricket.**.*Test'
  -> 70 test classes, 410 tests, 0 failures, 0 errors, 6 skipped   (exit 0)

cd apps/web
npx vitest run           -> 75 files, 709 tests passed  (unchanged; no frontend edits)
npx tsc --noEmit         -> 136 pre-existing unrelated errors (unchanged)
npm run build            -> exit 0
```
No frontend code was changed; existing tests already cover honest rendering of
missing innings totals ("Score unavailable").

---

## 7. Files changed

Main:
- `services/api/src/main/java/com/earthpulse/api/cricket/client/BigBallsCricketClient.java`
- `services/api/src/main/java/com/earthpulse/api/cricket/dto/BigBallsScorecardMetaDto.java` (review correction #2 — optional provider timestamp)
- `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchRefreshService.java`
- `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketScorecardService.java`
- `services/api/src/main/java/com/earthpulse/api/cricket/scheduler/CricketSchedulerProperties.java`

Tests:
- `services/api/src/test/java/com/earthpulse/api/cricket/service/CricketPhase52ScorecardReliabilityTest.java` (new)
- `services/api/src/test/java/com/earthpulse/api/cricket/client/BigBallsCricketClientTest.java`
- `services/api/src/test/java/com/earthpulse/api/cricket/service/CricketDataServicePhase2Test.java`

Docs:
- `docs/cricket/PHASE5_2_SCORECARD_RELIABILITY_REPORT.md` (this file)

No migrations were added. `GRP-026`/`GRP-059`, their scorecards/mappings, live
telemetry, player profiles, series, standings, team metadata and the homepage
were not touched.

---

## 8. Remaining gaps and next action

- **Backlog drain is bounded, not immediate.** With 12/hour reconcile recovery +
  4/hour enrichment, clearing up to ~93 Big Balls completed matches takes
  several hours of normal scheduler operation. No bulk backfill was run in this
  phase.
- **Existing `AVAILABLE` cards will honestly lose fabricated totals.** On their
  next refresh, innings `runs`/`wickets` become `null` (provider omits them).
  This is the intended "unknown stays unknown" outcome; the UI already renders
  "Score unavailable".
- **Provider coverage limits remain.** Highlightly has no scorecard endpoint, and
  Big Balls does not supply innings totals/overs/extras/FOW/partnerships, so
  those can never be populated from these providers.
- **Staleness heuristic caveat.** Big Balls does not currently publish a
  scorecard timestamp, so the timestamp path is dormant in production. When a
  timestamp *is* present it is compared against the stored row's `updated_at`;
  because that is our write time (≥ the provider generation time at fetch), a
  genuinely newer provider card is accepted and an older one is treated as
  stale. This comparison is intentionally conservative and never fabricates a
  timestamp.
- **No migration required.** The optional provider timestamp lives only on the
  in-memory DTO; no column/schema change and no new migration was needed. The
  `ScorecardRecoveryReport` `unexpectedFailures` field is an in-process record.
- **Review corrections applied read-only to local DB.** Corrections #1 (field
  level richness), #2 (stale-response protection) and #3 (recovery exception
  classification) were implemented without additional DB writes beyond the test
  transaction rollbacks.
- **Next action (Phase 5.3 candidate):** observe one full reconcile cycle to
  confirm the backlog drains and the 30-day suppression holds, then decide
  whether team labels can be filled from canonical match teams **without**
  inventing batting order (currently deliberately left as `Innings N`).

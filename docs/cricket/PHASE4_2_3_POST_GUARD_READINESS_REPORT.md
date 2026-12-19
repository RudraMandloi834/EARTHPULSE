# Phase 4.2.3 — Post-Guard Historical Reconciliation Readiness Revalidation Report (READ-ONLY)

- **Audit Date / Snapshot UTC:** `2026-12-16T20:04:56Z`
- **Mode:** Strictly **READ-ONLY** (`BEGIN TRANSACTION READ ONLY`). Zero `INSERT`/`UPDATE`/`DELETE`/`TRUNCATE`/DDL, zero migrations, zero provider API calls, zero quota consumption, zero scheduler starts, zero source edits, zero commits/pushes/deployments.
- **Target:** Local development PostgreSQL (`earthpulse-postgres`, `127.0.0.1:5433/earthpulse`, PostgreSQL 16.4). No production/staging/Aiven/Render/Vercel target was accessed.
- **Inputs reviewed:** `PHASE4_2_HISTORICAL_RECONCILIATION_DRY_RUN.md`, `PHASE4_2_1_EXECUTION_READINESS_REPORT.md`, `PHASE4_2_2_BIGBALLS_SECONDARY_ID_GUARD_REPORT.md`, `CricketMatchRefreshService.java`, `CricketProviderMappingService.java`, `CricketPhase422BigBallsSecondaryGuardTest.java`, and live `cricket_*` state.
- **Deliverable:** this report (`docs/cricket/PHASE4_2_3_POST_GUARD_READINESS_REPORT.md`).

---

## 1. Executive Revalidation Verdict

**Overall Batch 1 Verdict after Phase 4.2.2: `READY WITH CONDITIONS — ALL 25 GROUPS CLEARED OF THE RUNTIME UNIQUE-CONSTRAINT BLOCKER; `0` GROUPS REMAIN `NOT READY`.**

Phase 4.2.1 left **7 of 25** groups (`GRP-026`, `GRP-059`, `GRP-081`, `GRP-088`, `GRP-089`, `GRP-090`, `GRP-091` — **17** Big Balls secondary IDs) classified **`NOT READY`** because `CricketMatchRefreshService.applyBigBallsMatch()` would overwrite a `HIGHLIGHTLY`-primary canonical's `(provider, provider_id)` and crash on `uq_cricket_match_provider_provider_id` whenever a re-pointed Big Balls secondary ID was re-fetched.

Phase 4.2.2 replaced that unconditional overwrite with a merge-context guard. This **read-only** revalidation independently confirms — against the live database and the merged code — that:

1. All **17** previously blocked Big Balls secondary mappings can now resolve to their Highlightly canonical without identity overwrite or a constraint crash.
2. All **17** canonical primaries still own their `HIGHLIGHTLY` identity and metadata, unchanged.
3. `cricket_provider_mappings` remains PK-unique (`851` distinct `(provider, provider_id)`) with **0** FK orphans and **0** duplicate `cricket_matches` identities.
4. Stale non-terminal secondary updates can no longer clobber a terminal canonical score.
5. **No new duplicate rows or mapping conflicts** have appeared since the Phase 4.2.1 snapshot (all 18 table counts identical).

**However — per the instruction not to auto-upgrade groups on the code fix alone — none of the 7 previously blocked groups is upgraded to unconditional `READY`.** Each is re-verified individually and classified **`READY WITH CONDITIONS`**, carrying the same global execution preconditions as the rest of Batch 1 plus group-specific notes (scorecard retry-cooldown seeding for the two completed Highlightly groups; residual genuinely-terminal bogus-score edge).

- **`READY` (unconditional):** `12` groups.
- **`READY WITH CONDITIONS`:** `13` groups (`6` prior + `7` newly cleared).
- **`NOT READY`:** `0` groups (down from `7`).

> **No historical reconciliation was executed.** This report only determines that execution is now safe. All `34` mappings still point to their secondaries; the `36` secondary rows physically remain.

---

## 2. Source Verification (Phase 4.2.2 guard)

The implemented guard in `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchRefreshService.java` was re-read and confirmed present:

### 2.1 `resolveBigBallsMergeContext(entity, incomingProviderId)` (L1622–1642)

| Condition | Meaning |
|---|---|
| `sameProviderAlias` | Row is `BIGBALLS` with a **different** `provider_id` (existing Big-Balls-primary alias behavior). |
| `alreadySameBigBallsIdentity` | Row already owns exactly the incoming `(BIGBALLS, providerId)` identity. |
| `highlightlyCanonical` | `!alreadySameBigBallsIdentity` **and** `provider` **or** `primaryProvider` is `HIGHLIGHTLY`. |
| `providerIdentityOwnedElsewhere` | A **different** `cricket_matches` row owns `(BIGBALLS, incomingProviderId)`. |

`preserveCanonical() = sameProviderAlias || highlightlyCanonical || providerIdentityOwnedElsewhere`.

When `preserveCanonical()` is true, `applyBigBallsMatch()` skips `setProvider("BIGBALLS")` / `setProviderId(dto.id())` (L1536–1539) and does not clobber canonical `primary_provider`, teams, headline, real series, venue, concrete format, scheduled time, or terminal status (all guarded by `!preserveCanonical || …` enrichment predicates).

### 2.2 Defense-in-depth owner lookup in `upsertBigBallsMatch()` (L1490–1503)
If the resolved internal id is absent but a `cricket_matches` row already owns `(BIGBALLS, dto.id())`, the service redirects to that owner's canonical id instead of inserting a duplicate identity.

### 2.3 Stale-score guard (L1588–1618)
`staleSecondaryScoreOnTerminal = preserveCanonical && existingStatus.isTerminal() && (incomingParsedStatus == null || !incomingParsedStatus.isTerminal())`, where `incomingParsedStatus = CricketStatusNormalizer.parseRaw(dto.status(), null, null)` is computed from the **raw incoming** provider status (independent of `resolveIncoming()`, which echoes the protected terminal status). A genuine terminal incoming status still flows through `preserveCompletedScoreMetadata()`.

### 2.4 Resolution-path confirmation (`CricketProviderMappingService`)
- `planResolution()` returns the **existing mapping's `internal_id`** verbatim when a `(BIGBALLS, providerId)` mapping row exists (L105–109), so a re-pointed mapping resolves straight to the Highlightly canonical.
- If the mapping is missing, it resolves the canonical owner of an existing `(BIGBALLS, providerId)` match row (L111–124) — covering the orphan-owner case.
- `resolveCanonicalMatchId()` returns the mapping target only when it differs from the row's own id (L220–228), giving the read-path redirect for superseded secondaries.

### 2.5 Fresh regression evidence (rolled-back)
```
cd services/api && ./mvnw -o test -Dtest=CricketPhase422BigBallsSecondaryGuardTest -DfailIfNoTests=false
```
**Result: `Tests run: 6, Failures: 0, Errors: 0, Skipped: 0` — BUILD SUCCESS.**
All 6 tests are `@SpringBootTest @Transactional` and roll back; the committed database was re-counted immediately afterwards and is **unchanged** (§11). This is the "simulated repeated ingestion" evidence: the suite drives `refreshScheduledFixtures()` twice and `refreshMatchDetail()` against the real guard.

---

## 3. Database Snapshot (Read-Only) & Baseline Comparison

Snapshot at `2026-12-16T20:04:56Z`, compared to the Phase 4.2.1 / 4.2.2 snapshots:

| Table | Phase 4.2.1 / 4.2.2 | Now | Δ |
|---|---:|---:|---:|
| `cricket_matches` | 784 | **784** | 0 |
| `cricket_provider_mappings` | 851 | **851** | 0 |
| `cricket_teams` | 250 | **250** | 0 |
| `cricket_team_aliases` | 282 | **282** | 0 |
| `cricket_team_provider_mappings` | 390 | **390** | 0 |
| `cricket_live_state` | 202 | **202** | 0 |
| `cricket_players` | 1 | **1** | 0 |
| `cricket_player_provider_mappings` | 1 | **1** | 0 |
| `cricket_discovery_checkpoints` | 79 | **79** | 0 |
| `cricket_provider_usage` | 6 | **6** | 0 |
| `cricket_scheduler_leases` | 1 | **1** | 0 |
| `cricket_scorecards` | 93 | **93** | 0 |
| `cricket_series` | 188 | **188** | 0 |
| `cricket_series_provider_mappings` | 188 | **188** | 0 |
| `cricket_highlights` | 6 | **6** | 0 |
| `cricket_standings` | 1 | **1** | 0 |
| `cricket_discrepancies` | 984 | **984** | 0 |
| `cricket_provider_health` | 2 | **2** | 0 |
| `flyway_schema_history` max rank | 19 | **19** | 0 |

**No new duplicates and no drift.** `flyway_count = 19`, `bool_and(success) = true`.

---

## 4. Recalculated Batch 1 Inventory (25 groups)

Re-derived directly from PostgreSQL (not copied from the prior report):

| Metric | Phase 4.2.2 / 4.2.1 | 4.2.3 Verified Live | Note |
|---|---:|---:|---|
| Candidate groups | 25 | **25** | Exact |
| Primaries / secondaries | 25 / 36 | **25 / 36** | Exact (`61` rows) |
| Primary providers | — | **18 BIGBALLS / 7 HIGHLIGHTLY** | Exact |
| Secondary providers | — | **32 BIGBALLS / 4 HIGHLIGHTLY** | Exact |
| Already superseded (hidden) | 4 | **4** | `GRP-019/024/080/084` |
| Mappings needing re-point | 34 | **34** | **Confirmed** (32 BB + 2 HL in GRP-027/029); all still self-owned |
| Mapping rows owned by Batch 1 | 74 | **74** | `40` on primaries + `34` on secondaries |
| Secondary `cricket_live_state` rows | 8 | **8** | Exact |
| Secondary `cricket_scorecards` (`UNAVAILABLE_ON_PROVIDER`) | 7 | **7** | Exact |
| Secondary `cricket_discrepancies` (direct FK) | 5 | **5** | Exact |
| `field='mapping'` discrepancies referencing Batch 1 ids | 89 | **89** | Exact |
| Secondary `cricket_discovery_checkpoints` | 6 | **6** | `5 sc:unavail:* + 1 stale:match:*` |
| Secondary `cricket_highlights` | 0 | **0** | Exact |
| Duplicate `(provider, provider_id)` in `cricket_matches` | 0 | **0** | PK-enforced |
| FK-orphan mappings (`internal_id` not in matches) | 0 | **0** | Exact |
| Distinct mapping PKs / total | 851 / 851 | **851 / 851** | Unique |

Read-model visibility simulation (mirroring `queryMatches()`'s duplicate-hiding predicate `NOT EXISTS (pm … pm.internal_id <> m.id)`):

- **All `25` primaries → visible.**
- **`4` HIGHLIGHTLY secondaries → hidden** (`12c37060`, `5e5d4b82`, `090d1987`, `22b3a17a`).
- **`34` secondaries → still visible** (32 BB + the 2 HL-tagged rows in `GRP-027`/`GRP-029`) pending re-pointing.

This is the exact pre-execution state Phase 4.2.1 described — **no reconciliation was applied**.

---

## 5. Revalidation of the Seven Previously Blocked Groups (17 Big Balls IDs)

For each group, the DB was inspected for: canonical primary `provider`/`provider_id`, retained secondary Big Balls rows, the current mapping target, and the guard's resolved behavior.

| Group | Primary (status) | BB secondary IDs | Retained BB rows still owning identity? | Mapping now points to | Guard outcome (verified) |
|---|---|---|---|---|---|
| **GRP-026** | `18d4789d` HIGHLIGHTLY:54814377 (COMPLETED) | `d3c50e3d…`, `ed18e2fa…` | Yes (`c4379e58`, `e72463f5`) | self (secondaries) | `highlightlyCanonical=true` → identity/metadata protected |
| **GRP-059** | `f14ef725` HIGHLIGHTLY:54814517 (COMPLETED) | `e56a7074…`, `4fd9604c…` | Yes (`31f8435a`, `e3908338`) | self | `highlightlyCanonical=true` → protected |
| **GRP-081** | `80f34946` HIGHLIGHTLY:53398627 (SCHEDULED, TEST) | `297594bf…`, `ad0bf864…` | Yes (`4fb9d1ea`, `edb4f28b`) | self | `highlightlyCanonical=true` → protected |
| **GRP-088** | `6fd60a5c` HIGHLIGHTLY:54139927 (SCHEDULED, ODI) | `4f9450c9…`, `eaff3a64…`, `b99209c8…` | Yes (`4846ed26`, `c070a697`, `da94f52a`) | self | `highlightlyCanonical=true` → protected |
| **GRP-089** | `24986fbb` HIGHLIGHTLY:54139752 (SCHEDULED, ODI) | `9eb95aaf…`, `8af427c5…` | Yes (`ab48ea9a`, `feeb1124`) | self | `highlightlyCanonical=true` → protected |
| **GRP-090** | `b2a3fdf6` HIGHLIGHTLY:54139822 (SCHEDULED, ODI) | `d157d938…`, `f0406c5a…`, `832e5d40…` | Yes (`afd3497d`, `c09e9d5b`, `ebcbeb2f`) | self | `highlightlyCanonical=true` → protected |
| **GRP-091** | `aaa42b0d` HIGHLIGHTLY:54139682 (SCHEDULED, ODI) | `654a47bf…`, `82a69804…`, `82143fcb…` | Yes (`3a2cb3a3`, `4ab71513`, `b5e14bb3`) | self | `highlightlyCanonical=true` → protected |

**Confirmed facts**

1. **All 7 primaries retain `provider='HIGHLIGHTLY'`, their `HIGHLIGHTLY:<id>`, and `primary_provider='HIGHLIGHTLY'`** — no hijack has occurred (and the guard now prevents it).
2. All **17** Big Balls secondary rows still physically own their `(BIGBALLS, <bbId>)` identity; their `BIGBALLS` mappings still point to the secondaries (nothing re-pointed).
3. After authorized re-pointing, `planResolution()` returns the primary id for each `bbId`; `applyBigBallsMatch()` then evaluates `highlightlyCanonical=true` and preserves the primary. The retained secondary row keeps the `(BIGBALLS, bbId)` identity so there is **no duplicate insert or unique-constraint crash** — exactly the scenario asserted by regression tests 1, 3, 5, 5b and 6.
4. If invoked **before** re-pointing (mapping still self-owned), `alreadySameBigBallsIdentity=true` → `preserveCanonical=false` for the Big Balls row itself, so normal Big-Balls-primary ingestion behavior is retained (no regression).

**Group-specific residual conditions (why not unconditional `READY`):**
- **GRP-026 / GRP-059 (COMPLETED):** once these Highlightly rows gain Big Balls IDs, `CricketMatchRefreshService.recoverCompletedScorecards()` becomes retry-eligible. Seeding `sc:unavail:18d4789d…` / `sc:unavail:f14ef725…` (or equivalent cooldown) is recommended to avoid scorecard retry thrash. Also, the stale-score guard skips **non-terminal** payloads only; a *genuinely terminal* Big Balls payload with an inconsistent/zero score can still partially update score fields via `preserveCompletedScoreMetadata()` — a documented residual edge, not a crash.
- **GRP-081 / GRP-088 / GRP-089 / GRP-090 / GRP-091 (SCHEDULED):** clean of scorecard/live-state dependencies, but these are near-term fixtures (2026-12-17 / 2026-12-19). Execute with the scheduler/background refresh stopped and before/independent of active polling. During live play, Big Balls status/score enrichment flows onto the Highlightly canonical by design (provider refresh remains enabled), which is intended.

---

## 6. Provider-Mapping Uniqueness & Canonical Resolution

- **PK uniqueness:** `cricket_provider_mappings` has `851` rows and `851` distinct `(provider, provider_id)` pairs (PK `pk_cricket_provider_mappings`). No duplicate insert is possible; re-pointing is an in-place `UPDATE … SET internal_id = <primary>` (never a new PK row).
- **FK integrity:** **0** mappings reference a non-existent `cricket_matches.id` (`fk_cricket_provider_mappings_internal_id` satisfied).
- **Canonical resolution:** For all 4 already-superseded secondaries, `resolveCanonicalMatchId(secondary)` yields the primary (§8). The 34 pending secondaries will resolve the same way after re-pointing.
- **No cross-row identity collision:** **0** duplicate `(provider, provider_id)` in `cricket_matches`.
- **Cycles:** every pending mapping is single-hop secondary → primary; each superseded chain is 1-hop, acyclic, and targets a non-superseded primary.

---

## 7. Stale-Scheduled vs Terminal-Score Preservation

Verified by inspection of the merged guard (§2.3) and regression test 6:

- **Before 4.2.2:** `staleSecondaryScoreOnTerminal` used `normalized.status()` which echoes the protected terminal status, so it was always `false` on a terminal row; a stale `"scheduled"` `0/0` payload could overwrite a completed score (keeping `COMPLETED`).
- **After 4.2.2:** the condition uses `CricketStatusNormalizer.parseRaw(dto.status(), …)`. Regression test 6 (GRP-026 style) drives a stale `"scheduled"` `0/0` payload, then a sparse `"finished"` swapped payload against a completed Highlightly canonical and asserts the canonical keeps `COMPLETED`, `T20`, `"IND-WMN U19 won by 99 runs"`, `wickets=4`, `homeScore=188`, `awayScore=89`, and canonical team ordering. **PASS.**

---

## 8. The Eight Live-State Rows, Seven Scorecards & Four Superseded Groups

### 8.1 `cricket_live_state` (8 secondary rows — unchanged)
| Secondary | innings | runs/wkts | Primary | Primary ls count | Decision |
|---|---|---:|---|---:|---|
| `12c37060` | away/home | `56/0`, `174/6` | `4f1ae1a2` | 0 | **SKIP** (inverted slots + coerced `wickets=0` vs scorecard `56/10`) |
| `5e5d4b82` | away/home | `118/0`, `91/0` | `b5c71e5b` | 0 | **SKIP** (inverted + coerced `wickets=0`) |
| `280fbcca` | home/away | `142/4`, `140/9` | `76c7333a` | 0 | **COPY** (clean, non-zero wickets) |
| `cfb746df` | home/away | `124/8`, `131/3` | `51b7c018` | 0 | **COPY** (clean, non-zero wickets) |

All 8 rows present with identical values/timestamps to Phase 4.2.1; the 4 target primaries still have **0** rows (0 PK collisions). Verdict unchanged.

### 8.2 `cricket_scorecards` (7 secondary rows — unchanged)
All 7 remain `UNAVAILABLE_ON_PROVIDER` with `innings=[]`; none promoted to `AVAILABLE`. Primaries: `4f1ae1a2`=AVAILABLE, `b5c71e5b`=UNAVAILABLE, `76c7333a`=AVAILABLE, `51b7c018`=AVAILABLE; the 7 blocked primaries only `18d4789d`/`f14ef725` hold (unavailable) scorecards. Keep all secondaries in place; never overwrite.

### 8.3 Discovery checkpoints & discrepancies
- **6** checkpoints: `sc:unavail:{280fbcca, 6aca3ad9, c4379e58, cfb746df, e72463f5}`, plus `stale:match:9fbd9317` (`OVERDUE_UNCONFIRMED`; belongs to a `COMPLETED` row so the stale sweep skips it). Unchanged.
- **5** direct `match_id` discrepancies (`280fbcca` score; `31f8435a`, `9fbd9317`, `e3908338` status; `cfb746df` score). Unchanged.
- **89** `field='mapping'` ambiguity rows reference Batch 1 ids in `details.candidateInternalIds` (append-only log; untouched).

### 8.4 Four previously superseded groups — still clean and hidden
All 4 secondaries (`12c37060`, `5e5d4b82`, `090d1987`, `22b3a17a`) map 1-hop to their `BIGBALLS` primaries (`4f1ae1a2`, `b5c71e5b`, `eab1dc88`, `a8f9fa0f`) at `confidence=0.88` and all 4 simulate `hidden=true`. Idempotent; `reconcileStoredMatches()` skips them; optional metadata/`lifecyclePolicy` enrichment and scorecard-cooldown seeding remain the only outstanding items.

---

## 9. Per-Group Classification (all 25)

`READY` = unconditional. `RWC` = READY WITH CONDITIONS (global execution preconditions apply to **all** groups: scheduler/background refresh stopped, single ACID transaction with optimistic `(id,status,provider,provider_id)` checks, pre-write backup, cache invalidation; plus the listed per-group conditions).

| Group | Primary (provider) | Sec. | Maps | 4.2.1 | **4.2.3** | Key condition / note |
|---|---|--:|--:|---|---|---|
| GRP-019 | `4f1ae1a2` (BB) | 1 | 0 | RWC | **RWC** | Skip unsafe live-state; optional `category`/`result`/`raw_format`/evidence enrich |
| GRP-024 | `b5c71e5b` (BB) | 1 | 0 | RWC | **RWC** | Skip unsafe live-state; optional `result`/`raw_format`/evidence enrich |
| GRP-026 | `18d4789d` (HL) | 2 | 2 | **NOT READY** | **RWC** | Crash blocker removed; seed scorecard cooldown; residual terminal-score edge |
| GRP-027 | `76c7333a` (BB) | 1 | 2 | RWC | **RWC** | Re-point **both** BB+HL mappings; enrich series/series_id/venue/format; copy 2 live-state |
| GRP-029 | `51b7c018` (BB) | 1 | 2 | RWC | **RWC** | Re-point **both** BB+HL mappings; enrich series/series_id/venue/raw_format; copy 2 live-state |
| GRP-030 | `1a157d1e` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-033 | `901c72e7` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-037 | `4023d042` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-046 | `0292a5a3` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-053 | `e602a0e7` (BB) | 1 | 1 | READY | **READY** | Retain S status discrepancy + checkpoint |
| GRP-057 | `4244b60e` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-058 | `b82882f4` (BB) | 2 | 2 | READY | **READY** | Clean 3-way same-provider merge |
| GRP-059 | `f14ef725` (HL) | 2 | 2 | **NOT READY** | **RWC** | Crash blocker removed; seed scorecard cooldown; residual terminal-score edge |
| GRP-060 | `57708f47` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-077 | `f341536c` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-080 | `eab1dc88` (BB) | 1 | 0 | RWC | **RWC** | Enrich generic series/format; evidence tag |
| GRP-081 | `80f34946` (HL) | 2 | 2 | **NOT READY** | **RWC** | Crash blocker removed; near-term Test; scheduler stopped; provider-refresh semantic noted |
| GRP-082 | `1874959b` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-083 | `1a994073` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-084 | `a8f9fa0f` (BB) | 1 | 0 | RWC | **RWC** | Enrich generic series/format; evidence tag |
| GRP-086 | `dd0fce6b` (BB) | 1 | 1 | READY | **READY** | Clean same-provider merge |
| GRP-088 | `6fd60a5c` (HL) | 3 | 3 | **NOT READY** | **RWC** | Crash blocker removed; near-term scheduled; scheduler stopped |
| GRP-089 | `24986fbb` (HL) | 2 | 2 | **NOT READY** | **RWC** | Crash blocker removed; near-term scheduled; scheduler stopped |
| GRP-090 | `b2a3fdf6` (HL) | 3 | 3 | **NOT READY** | **RWC** | Crash blocker removed; near-term scheduled; scheduler stopped |
| GRP-091 | `aaa42b0d` (HL) | 3 | 3 | **NOT READY** | **RWC** | Crash blocker removed; near-term scheduled; scheduler stopped |

### Classification totals
| Class | 4.2.1 | **4.2.3** |
|---|---:|---:|
| `READY` | 12 | **12** |
| `READY WITH CONDITIONS` | 6 | **13** |
| `NOT READY` | 7 | **0** |
| **Total** | 25 | **25** |

---

## 10. Updated Batch Plan & Rollback Readiness

### 10.1 Updated Batch 1 plan (now that all 7 groups are cleared)
- **Groups:** 25 (all cleared).
- **Rows:** `25` primaries + `36` secondaries (0 deletions).
- **Mappings to re-point:** `34` (`13` in READY groups + `4` in `GRP-027`/`GRP-029` + `17` in the newly cleared groups). All currently self-owned, verified.
- **Already-superseded (`0` re-point):** `4` groups; optional `lifecyclePolicy` evidence tag only.
- **`cricket_live_state`:** copy `4` clean rows (`GRP-027` → `76c7333a`, `GRP-029` → `51b7c018`); skip `4` unsafe rows (`GRP-019`, `GRP-024`).
- **`cricket_scorecards`:** retain all `7` secondary rows untouched.
- **`cricket_discrepancies`:** retain `5` direct + `89` mapping rows.
- **`cricket_discovery_checkpoints`:** retain `6`; optionally seed `sc:unavail:18d4789d…` and `sc:unavail:f14ef725…`.
- **Metadata enrichments:** as enumerated in Phase 4.2.1 (series/venue/series_id/format/category/score.result).

**Execution preconditions (unchanged, mandatory):** run with the Cricket scheduler & background refresh stopped (or after acquiring the `adaptive-refresh` lease and draining executors); single ACID transaction (`SERIALIZABLE`, or optimistic `UPDATE … WHERE internal_id = <expected_old_id>`); pre-conditions and post-commit assertions from Phase 4.2.1 §8; invalidate `CricketCacheService` after commit.

### 10.2 Rollback readiness — **VALID WITH ONE EXTENSION**
The Phase 4.2.1 §9 rollback template is structurally still valid:
- Step 1 deletes the `4` copied `cricket_live_state` rows on `76c7333a`/`51b7c018` (which currently hold `0` rows → safe), guarded by the exact forward-copy timestamp.
- Step 3 restores enriched `cricket_matches` columns.
- `series_id` targets `hl-54510612` ("International League T20") and `hl-54731742` ("Mali in Gambia") still exist → enrich/rollback valid.

**Required extension:** the mapping-restore block must be expanded from `17` rows to **`34` rows** to cover the `17` newly cleared (now authorized) mappings, preserving each row's original `internal_id`, `confidence`, `evidence`, and `updated_at`. Because the guard neutralizes retained secondary rows and no rows are deleted, rollback remains loss-free.

---

## 11. Git Status & Non-Mutation Confirmation

- **Git:** branch `main`, HEAD `023520c593a6d587ecf0fa129f0cfba9c42bbc52`. Working tree contains only the pre-existing, unrelated Phase 1–4.1 cricket changes and frontend/config edits (modified `apps/web/...`, `services/api/pom.xml`, `application.yml`, `application.properties`; untracked `services/api/src/main/java/com/earthpulse/api/cricket/`, `services/api/src/test/java/com/earthpulse/api/cricket/`, `V15`–`V19`, `docs/cricket/`). **Nothing was committed, staged, reverted, or edited.**
- **Post-test DB re-count:** `cricket_matches=784`, `cricket_provider_mappings=851`, `cricket_live_state=202`, `cricket_scorecards=93`, `cricket_discrepancies=984`, `cricket_discovery_checkpoints=79`, `flyway max rank=19` — **identical** to §3, confirming the rolled-back regression suite mutated nothing durable.
- **No** provider API calls, quota usage, scheduler changes, migrations, or production/staging access.

---

## 12. Remaining Blockers & Edge Cases

1. **No group remains blocked.** Historical reconciliation has not been executed; the `34` mappings still need re-pointing and the `36` secondary rows remain physically present.
2. **Residual terminal-score edge:** a *genuinely terminal* incoming Big Balls payload with an inconsistent/zero score can still partially update score fields (only non-terminal/absent payloads are fully suppressed). No crash and the canonical `result` text is preserved when incoming `result` is blank.
3. **Scorecard retry cooldown:** the two completed Highlightly groups (`GRP-026`, `GRP-059`) should receive `sc:unavail` cooldown checkpoints once they inherit Big Balls IDs.
4. **Execution engine:** `reconcileStoredMatches()` as written will not perform these 21 merges (it skips same-provider duplicates and rejects siblings); execution must use a bounded script/curated task under the §10 preconditions.
5. **Concurrency:** `upsertBigBallsMatch()`/`upsertHighlightlyMatch()` are not fully transactional and have no pessimistic locks; the scheduler-stopped precondition remains essential.

---

## 13. Read-Only Compliance

All database access used `BEGIN TRANSACTION READ ONLY … COMMIT`. Zero `INSERT`/`UPDATE`/`DELETE`/DDL, zero migrations, zero provider/quota activity, zero scheduler starts, zero source edits. The only files touched by this phase are this report and the (rolled-back, non-persistent) execution of the pre-existing regression suite.

---

## 14. Artifacts

- `docs/cricket/PHASE4_2_3_POST_GUARD_READINESS_REPORT.md` — this report.
- `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchRefreshService.java` — guard re-verified (Phase 4.2.2).
- `services/api/src/test/java/com/earthpulse/api/cricket/service/CricketPhase422BigBallsSecondaryGuardTest.java` — freshly re-run: 6/6 PASS.

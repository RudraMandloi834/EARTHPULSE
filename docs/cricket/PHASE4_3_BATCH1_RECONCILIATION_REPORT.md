# Phase 4.3 — Batch 1 Historical Duplicate Reconciliation Report

- **Execution date/snapshot UTC:** `2026-12-16T20:13:44Z` (DB server clock; lease snapshot `2026-12-16T20:04:56Z`)
- **Mode:** One atomic write transaction (`BEGIN … COMMIT`) against the **local development** database only. No schema migrations, no provider API calls/quota, no scheduler start, no Git commit/push/deploy.
- **Scope:** **Exactly the 12 unconditional `READY` groups** from `PHASE4_2_3_POST_GUARD_READINESS_REPORT.md` §9. All 13 `READY WITH CONDITIONS` groups were **excluded**. Batch 1 reconciliation for the RWC groups was **not** attempted.
- **Deliverable:** this report (`docs/cricket/PHASE4_3_BATCH1_RECONCILIATION_REPORT.md`).

---

## 1. Database Identity (preflight — PASS)

| Check | Expected | Observed | Result |
|---|---|---|---|
| Database | `earthpulse` (local) | `current_database() = earthpulse` | PASS |
| Host/port | `127.0.0.1:5433` | container `earthpulse-postgres` (`postgis/postgis:16-3.4`) publishes `127.0.0.1:5433 -> 5432`; `inet_server_addr()=172.18.0.2`, `inet_server_port()=5432` | PASS |
| User | `earthpulse_admin` | `current_user = earthpulse_admin` | PASS |
| Flyway | V19 | `max(installed_rank) = 19` (all `success = true`) | PASS |
| Non-local access | none | no Aiven/Neon/staging/production target touched | PASS |

No writes were issued during preflight; all read checks were read-only.

---

## 2. Target Groups Executed (12)

Authoritative list from Phase 4.2.3 §9 (`READY`, unconditional), all BIGBALLS-primary same-provider merges:

| Group | Primary match ID | Canonical BIGBALLS provider_id |
|---|---|---|
| GRP-030 | `1a157d1e-1537-4175-a40c-108b01591983` | `1a1497bd-a60d-417f-8f72-763687fb315b` |
| GRP-033 | `901c72e7-403e-4a58-85cb-1d1038774c5d` | `ee212972-ef42-4cf6-8d19-f08599679f07` |
| GRP-037 | `4023d042-6b52-44eb-95b6-71207d36e75d` | `b0a8db08-f5a3-4084-8563-52ccd241e46d` |
| GRP-046 | `0292a5a3-8d21-4854-916f-555dcd9e5658` | `d5748a27-c142-42eb-be77-9912ba4e18a3` |
| GRP-053 | `e602a0e7-9d7c-40bf-8e56-628c06e5fdc5` | `318238cd-ee95-4b3a-88cf-761ce8627508` |
| GRP-057 | `4244b60e-1c1f-48e2-b467-2796c91021a9` | `47688411-3d8e-4baf-bf05-5e4f6ea8397a` |
| GRP-058 | `b82882f4-5275-4b59-bc9a-3b5d51053909` | `89e25482-d836-4345-b637-99721b1837f6` |
| GRP-060 | `57708f47-6542-441c-93fd-1568b640752b` | `a4fee0cb-f669-420e-90ed-73d0aa1ffe35` |
| GRP-077 | `f341536c-c768-4db3-95a9-49e8d150e727` | `c2c06e82-1e9f-4195-badb-338dd54b0567` |
| GRP-082 | `1874959b-5835-417e-84ab-67401809534c` | `390bc919-5a40-4998-b56e-bcbf6d4ddcc6` |
| GRP-083 | `1a994073-7727-4771-9fd0-3898b4db343e` | `04bf2a33-11bb-46b8-adb0-e135a229cddc` |
| GRP-086 | `dd0fce6b-a193-4047-8ef3-d97b6b9fe343` | `1ecd98af-89b7-4314-9b81-4d00e5c73a87` |

Preflight confirmed all 12 primaries + 13 secondaries (25 `cricket_matches` rows) present, all `provider = BIGBALLS`, with IDs exactly matching Phase 4.2.3. **No target was ambiguous and no check failed, so execution proceeded.**

---

## 3. Result Summary

| Metric | Count |
|---|---:|
| Groups targeted | 12 |
| Groups succeeded | **12** |
| Groups failed | **0** |
| Mapping rows re-pointed | **13** (11 groups × 1 + GRP-058 × 2) |
| Rows inserted / deleted | **0 / 0** |
| Transactions used | **1** (atomic) |

`UPDATE 13` inside the single transaction; all pre- and post-write assertions passed; `COMMIT` succeeded.

---

## 4. Mapping Changes (13)

In-place `UPDATE cricket_provider_mappings SET internal_id = <primary>` keyed on the PK `(provider, provider_id)` — matching the existing mechanism in `CricketProviderMappingService.linkProviderMappingToCanonical()` (L770–829). `confidence` retained at `1.0`; `evidence` set to the app's canonical-link shape (`lifecyclePolicy = SUPERSEDED_CANONICAL_LINK`, `linkMode = repointed_existing_mapping`).

| # | Group | provider_id (PK) | before `internal_id` (secondary) | after `internal_id` (canonical primary) |
|---|---|---|---|---|
| 1 | GRP-030 | `dee9c2c7-c059-4f8d-b1cb-d2399179538d` | `6aca3ad9-243c-4480-bc86-165f1c99be12` | `1a157d1e-1537-4175-a40c-108b01591983` |
| 2 | GRP-033 | `7a2f7f67-f90e-433b-96e4-93438b7ff656` | `35143a0d-d3a1-4de7-b103-73bd8abbaf4d` | `901c72e7-403e-4a58-85cb-1d1038774c5d` |
| 3 | GRP-037 | `97a303d0-8d45-4d66-b7bf-8ab4fa6b13dd` | `869632a1-6de6-4724-ab07-d9d23998dd3b` | `4023d042-6b52-44eb-95b6-71207d36e75d` |
| 4 | GRP-046 | `70a3d029-086a-43df-9e06-27fc1fb6dcee` | `fea31602-ff36-4b66-8439-8167fd9abc4e` | `0292a5a3-8d21-4854-916f-555dcd9e5658` |
| 5 | GRP-053 | `00aa2aba-fe6e-42d9-86d3-ae0fa8e49d46` | `9fbd9317-73c0-4e70-adeb-163f88641262` | `e602a0e7-9d7c-40bf-8e56-628c06e5fdc5` |
| 6 | GRP-057 | `f2480aca-7c1f-4d38-84c3-0c762abd3cc4` | `8998db0c-6d22-4a38-b0ef-c4a1c9605631` | `4244b60e-1c1f-48e2-b467-2796c91021a9` |
| 7 | GRP-058 | `9aa02267-9577-4a1f-a3ae-c03474dc5e84` | `226829de-7af6-4762-8b29-79d2bcb61949` | `b82882f4-5275-4b59-bc9a-3b5d51053909` |
| 8 | GRP-058 | `28c09464-8eb6-48d6-8e4a-15bca9eb0ef9` | `82abe682-e950-4752-a516-9b2dd65fd09e` | `b82882f4-5275-4b59-bc9a-3b5d51053909` |
| 9 | GRP-060 | `2eb68038-0054-416a-8b1c-fd36ffb4fddf` | `f2fec5cd-f9fd-4056-9881-9143c357400f` | `57708f47-6542-441c-93fd-1568b640752b` |
| 10 | GRP-077 | `8ae08c93-4e9b-4426-9dcb-61cf3eabe779` | `a38220f3-b252-4988-b13c-0b5168343860` | `f341536c-c768-4db3-95a9-49e8d150e727` |
| 11 | GRP-082 | `b426769a-f339-4a07-bd34-41893f958aa9` | `8366245f-6a3a-49ff-9c29-ffdad9551dab` | `1874959b-5835-417e-84ab-67401809534c` |
| 12 | GRP-083 | `b3402d36-7f29-491d-90a8-e8c082567637` | `76107c2f-2a93-4cbe-ac33-bd6377b153cb` | `1a994073-7727-4771-9fd0-3898b4db343e` |
| 13 | GRP-086 | `ea32bc52-bb8e-4e44-bcfc-c614da8ade3d` | `d7e5f2a8-fc5e-44e5-92dc-22c788d06920` | `dd0fce6b-a193-4047-8ef3-d97b6b9fe343` |

All 13 `updated_at` = `2026-12-16T20:13:44.326448Z`. No other mapping row was modified.

---

## 5. Pre-Write Preconditions (all verified inside the transaction)

1. Exactly 13 target `(provider, provider_id)` keys present and PK-distinct.
2. All 13 mappings existed and still pointed at their expected secondary (`internal_id IS DISTINCT FROM expected` → 0 drift). **Aborted on any drift by design.**
3. All 12 primary and 13 secondary `cricket_matches` rows existed.
4. Every target primary/secondary was `provider = BIGBALLS` (guard against accidentally touching a HIGHLIGHTLY canonical).
5. Cricket scheduler/background refresh stopped: `cricket_scheduler_leases` `adaptive-refresh` lease `locked_until = 2026-12-16T10:02:20Z` (expired), owner JVM not running (`pgrep` empty; only the `earthpulse-postgres` container is up).

---

## 6. Post-Write Verification (inside transaction) & Post-Commit Checks

**In-transaction assertions (pre-COMMIT):** 13/13 mappings point to their primary; 0 still self-owned; `cricket_provider_mappings = 851`; `cricket_matches = 784`; 0 FK orphans; 0 duplicate match identities.

**Post-commit integrity (read-only):**

| Check | Result |
|---|---|
| 13 mappings now resolve secondary → canonical primary | PASS |
| FK-orphan mappings (`internal_id` not in `cricket_matches`) | 0 |
| Duplicate `(provider, provider_id)` in `cricket_matches` | 0 |
| Duplicate mapping PKs | 0 |
| Match rows deleted / inserted | 0 / 0 |
| Rows mutated at commit timestamp | **only 13 mapping rows** (0 matches, 0 live_state, 0 scorecards, 0 checkpoints, 0 discrepancies) |
| Primary canonical identity (`provider`/`provider_id`/`primary_provider = BIGBALLS`) preserved | PASS |
| Primary scorecards and dependent data | untouched |

**Read-model visibility simulation** (mirrors `CricketMatchRepositoryImpl` predicate `NOT EXISTS (pm WHERE pm.provider=m.provider AND pm.provider_id=m.provider_id AND pm.internal_id <> m.id)`):

- 13/13 affected secondaries are now **hidden**.
- 0 affected secondaries remain visible.
- 12/12 primaries remain **visible**.
- Net change: exactly +13 hidden rows (Δ = new re-points); `cricket_matches` retained in full.

**Net visible matches:** `760` (was `773`; the 24 currently-hidden rows = 13 new + 11 pre-existing superseded from prior phases, untouched by this batch).

**Specific preservation checks:**
- GRP-053 secondary `9fbd9317` retains its `status` discrepancy (`SCHEDULED` vs `LIVE`) and its `stale:match:9fbd9317-…` checkpoint (`OVERDUE_UNCONFIRMED`).
- GRP-030 secondary `6aca3ad9` retains its `UNAVAILABLE_ON_PROVIDER` scorecard and `sc:unavail:6aca3ad9-…` checkpoint.
- Affected secondaries' dependent rows: `live_state = 0`, `scorecards = 1` (GRP-030 only), `discrepancies = 1` (GRP-053 only) — all unchanged.
- No match history deleted; all 36 Batch 1 secondary rows remain physically present (only 13 of them are in this batch).

---

## 7. Before / After Table Counts

| Table | Before | After | Δ |
|---|---:|---:|---:|
| `cricket_matches` | 784 | **784** | 0 |
| `cricket_provider_mappings` | 851 | **851** | 0 |
| `cricket_live_state` | 202 | **202** | 0 |
| `cricket_scorecards` | 93 | **93** | 0 |
| `cricket_discrepancies` | 984 | **984** | 0 |
| `cricket_discovery_checkpoints` | 79 | **79** | 0 |
| `cricket_teams` | 250 | **250** | 0 |
| `cricket_series` | 188 | **188** | 0 |
| `flyway_schema_history` max rank | 19 | **19** | 0 |
| FK-orphan mappings | 0 | **0** | 0 |
| Duplicate match identities | 0 | **0** | 0 |

---

## 8. Rollback Readiness

The rollback artifact is the exact transactional restore in `PHASE4_2_1_EXECUTION_READINESS_REPORT.md` §9 (its `orig_mappings` VALUES block was verified against the live pre-change rows for all 13 mappings — `internal_id`, `confidence = 1.0`, evidence `{"reason":"no_matching_candidate","candidateCount":0}`, and `updated_at` all matched exactly). No data loss is possible: this batch performed no `INSERT`/`DELETE`, so rolling back only restores each mapping's original owner/confidence/evidence/`updated_at`, guarded by `pm.internal_id = <expected_primary>`.

Rollback SQL for exactly the 13 rows changed in this batch (does **not** touch GRP-027/GRP-029 or the RWC groups):

```sql
-- Rollback for PHASE 4.3 Batch 1 (12 READY groups, 13 mappings).
BEGIN;
WITH orig_mappings(provider, provider_id, orig_internal_id, expected_prim_id, orig_conf, orig_ev, orig_upd) AS (
  VALUES
    ('BIGBALLS','dee9c2c7-c059-4f8d-b1cb-d2399179538d','6aca3ad9-243c-4480-bc86-165f1c99be12','1a157d1e-1537-4175-a40c-108b01591983',1.0::double precision,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:43.621287+00:00'::timestamptz),
    ('BIGBALLS','7a2f7f67-f90e-433b-96e4-93438b7ff656','35143a0d-d3a1-4de7-b103-73bd8abbaf4d','901c72e7-403e-4a58-85cb-1d1038774c5d',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:30.483237+00:00'::timestamptz),
    ('BIGBALLS','97a303d0-8d45-4d66-b7bf-8ab4fa6b13dd','869632a1-6de6-4724-ab07-d9d23998dd3b','4023d042-6b52-44eb-95b6-71207d36e75d',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:30.112679+00:00'::timestamptz),
    ('BIGBALLS','70a3d029-086a-43df-9e06-27fc1fb6dcee','fea31602-ff36-4b66-8439-8167fd9abc4e','0292a5a3-8d21-4854-916f-555dcd9e5658',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:26.760973+00:00'::timestamptz),
    ('BIGBALLS','00aa2aba-fe6e-42d9-86d3-ae0fa8e49d46','9fbd9317-73c0-4e70-adeb-163f88641262','e602a0e7-9d7c-40bf-8e56-628c06e5fdc5',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:34.785828+00:00'::timestamptz),
    ('BIGBALLS','f2480aca-7c1f-4d38-84c3-0c762abd3cc4','8998db0c-6d22-4a38-b0ef-c4a1c9605631','4244b60e-1c1f-48e2-b467-2796c91021a9',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:34.5677+00:00'::timestamptz),
    ('BIGBALLS','9aa02267-9577-4a1f-a3ae-c03474dc5e84','226829de-7af6-4762-8b29-79d2bcb61949','b82882f4-5275-4b59-bc9a-3b5d51053909',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:34.488154+00:00'::timestamptz),
    ('BIGBALLS','28c09464-8eb6-48d6-8e4a-15bca9eb0ef9','82abe682-e950-4752-a516-9b2dd65fd09e','b82882f4-5275-4b59-bc9a-3b5d51053909',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T08:31:00.934259+00:00'::timestamptz),
    ('BIGBALLS','2eb68038-0054-416a-8b1c-fd36ffb4fddf','f2fec5cd-f9fd-4056-9881-9143c357400f','57708f47-6542-441c-93fd-1568b640752b',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:34.247649+00:00'::timestamptz),
    ('BIGBALLS','8ae08c93-4e9b-4426-9dcb-61cf3eabe779','a38220f3-b252-4988-b13c-0b5168343860','f341536c-c768-4db3-95a9-49e8d150e727',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:45.791351+00:00'::timestamptz),
    ('BIGBALLS','b426769a-f339-4a07-bd34-41893f958aa9','8366245f-6a3a-49ff-9c29-ffdad9551dab','1874959b-5835-417e-84ab-67401809534c',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:11:38.126433+00:00'::timestamptz),
    ('BIGBALLS','b3402d36-7f29-491d-90a8-e8c082567637','76107c2f-2a93-4cbe-ac33-bd6377b153cb','1a994073-7727-4771-9fd0-3898b4db343e',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:11:37.960056+00:00'::timestamptz),
    ('BIGBALLS','ea32bc52-bb8e-4e44-bcfc-c614da8ade3d','d7e5f2a8-fc5e-44e5-92dc-22c788d06920','dd0fce6b-a193-4047-8ef3-d97b6b9fe343',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-16T09:05:25.626476+00:00'::timestamptz)
)
UPDATE cricket_provider_mappings pm
SET internal_id = om.orig_internal_id,
    confidence  = om.orig_conf,
    evidence    = om.orig_ev::text,
    updated_at  = om.orig_upd
FROM orig_mappings om
WHERE pm.provider = om.provider
  AND pm.provider_id = om.provider_id
  AND pm.internal_id = om.expected_prim_id;
COMMIT;
```

**Coverage confirmed:** the artifact covers all 13 mappings changed in this batch (GRP-030/033/037/046/053/057/058×2/060/077/082/083/086). It deliberately does **not** touch any RWC-group mapping, any `cricket_matches` row, or any dependent `live_state`/scorecard/discrepancy/checkpoint row.

---

## 9. Blockers, Boundaries & Compliance

- **Blockers encountered:** none. All preflight and precondition checks passed; the transaction committed cleanly with no conflict.
- **Scope respected:** only the 12 `READY` groups were executed. The 13 `READY WITH CONDITIONS` groups were **not** touched; no live-state copy was performed (not approved for these groups); no metadata enrichment; no unrelated repairs.
- **Batch discipline:** one atomic transaction, well under the 25-group limit. **Batch 2 was not started**; the run stopped after this first batch and its verification.
- **Side-effect limits honored:** 0 provider API calls/quota, 0 scheduler starts/enables, 0 schema migrations, 0 source edits, no Git commit/push/deploy, no tests run (no code changed).
- **Caching:** no application JVM was running, so no `CricketCacheService` invalidation was required.

**Verdict: Phase 4.3 Batch 1 reconciliation of the 12 `READY` groups — COMPLETE and VERIFIED.**

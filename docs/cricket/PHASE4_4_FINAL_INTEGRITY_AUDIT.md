# Phase 4.4 — Final Post-Reconciliation Integrity Audit

- **Audit timestamp (UTC):** `2026-12-17T08:46:24Z` (follow-up queries through `2026-12-17T08:48Z`)
- **Mode:** Strictly read-only (`BEGIN TRANSACTION READ ONLY`), local PostgreSQL `127.0.0.1:5433/earthpulse` only.
- **Scope:** Final verification of Phase 4 duplicate reconciliation across all 25 original groups. No writes, migrations, provider calls, scheduler starts, source edits, commits, pushes, or deployments.
- **Sources:** `PHASE4_3_BATCH1_RECONCILIATION_REPORT.md`, `PHASE4_3_BATCH2_RECONCILIATION_REPORT.md`, `PHASE4_3_1_CONDITIONAL_RECONCILIATION_REPORT.md`; repository predicates inspected only for read-path confirmation.

---

## 1. Database Verification

**Identity:** database `earthpulse`, user `earthpulse_admin`, PostgreSQL `16.4 (Debian 16.4-1.pgdg110+2)`. Flyway `max(installed_rank) = 19`, 19 migrations, `bool_and(success) = true`.

| Table | Count |
|---|---:|
| `cricket_matches` | 784 |
| `cricket_provider_mappings` | 851 |
| `cricket_live_state` | 206 |
| `cricket_scorecards` | 93 |
| `cricket_series` | 188 |
| `cricket_teams` | 250 |
| `cricket_team_aliases` | 282 |
| `cricket_team_provider_mappings` | 390 |
| `cricket_series_provider_mappings` | 188 |
| `cricket_discovery_checkpoints` | 79 |
| `cricket_discrepancies` | 984 |
| `cricket_highlights` | 6 |
| `cricket_standings` | 1 |
| `cricket_provider_usage` | 6 |
| `cricket_scheduler_leases` | 1 (expired lease; no Java/API process running) |

**Integrity checks:**

- Duplicate `(provider, provider_id)` match identities: **0**.
- FK-orphan provider mappings (`internal_id` missing from `cricket_matches`): **0**.
- Duplicate mapping PKs: **0**; distinct mapping PKs: **851**.
- All **25 groups** accounted for: 25 primaries, 36 secondaries present. Of the 36 secondary mappings, **32 resolve to their intended canonical primary** and **4 remain self-owned** on the blocked GRP-026/GRP-059 secondaries.
- Repointed mappings: **30** total (`13` Batch 1 + `17` Phase 4.3.1), all with `evidence->>'linkMode' = repointed_existing_mapping`, `lifecyclePolicy = SUPERSEDED_CANONICAL_LINK`, `canonicalId = internal_id`, and target existing in `cricket_matches` (**30/30**).
- Unexpected ownership changes: **none**. All 25 primaries retain their own self-owned mapping; only the 30 intended secondary mappings were repointed.
- Superseded records hidden: **39** hidden matches (`784 - 745` visible), matching the expected cumulative count after Batch 1 (`24`) and Phase 4.3.1 (`+15`). The 4 blocked secondary rows remain visible (expected, mappings not repointed).

---

## 2. Canonical Data Integrity

Across the **23 reconciled groups** (19 executed with mapping changes + 4 already-canonical no-op groups):

- **Primary identity:** 25/25 original primaries retain expected `provider`, `provider_id`, and `primary_provider`; all 25 primaries retain self-owned mappings.
- **Rows changed during reconciliation:** at Batch 1 commit (`2026-12-16 20:13:44.326448+00`): 13 mappings, 0 matches/live_state/scorecards/checkpoints. At Phase 4.3.1 commit (`2026-12-17 07:34:42.662736+00`): 17 mappings, 4 live_state copies, 0 matches/scorecards/checkpoints.
- **Metadata preservation:** all 23 reconciled primaries have teams, format, series, and scheduled time populated; 23/23 have status populated (`12 COMPLETED`, `11 SCHEDULED`).
- **Terminal status/score:** all 12 completed reconciled primaries retain scores; none has a zero/empty home or away score. The 11 scheduled primaries have no score yet (expected).
- **Primary scorecards intact:** 5 reconciled primaries have scorecard rows — `4 AVAILABLE`, `1 UNAVAILABLE_ON_PROVIDER` (`b5c71e5b`, GRP-024). Zero scorecards changed during reconciliation.
- **Approved live-state copies:** exactly 4 rows created for GRP-027/029, correctly linked to canonical primaries:
  - `76c7333a` home `142/4`, away `140/9` (source `280fbcca`, exact value match).
  - `51b7c018` home `124/8`, away `131/3` (source `cfb746df`, exact value match).
- **Source live-state retained:** original rows for `280fbcca` and `cfb746df` remain present with original timestamps and values.
- **No accidental propagation:** no match, scorecard, checkpoint, or discrepancy row was modified by either reconciliation transaction; only the 4 approved live-state rows were inserted in Phase 4.3.1. No zero-score/bogus-wicket values were propagated into reconciled primaries (copied rows are clean `142/4`, `140/9`, `124/8`, `131/3`).

---

## 3. Remaining Blocked Groups (GRP-026, GRP-059)

### GRP-026

| Match | Provider / ID | Status | Teams orientation | Score | Result / wickets |
|---|---|---|---|---|---|
| Primary `18d4789d-ca20-4670-95ce-d147976a39be` | HIGHLIGHTLY `54814377` | COMPLETED | home India Women U19, away Pakistan Women U19 | home `188`, away `89`, total `188` | `"IND-WMN U19 won by 99 runs"`, wickets `4` |
| Secondary `c4379e58-a977-4e30-9da7-c05753fa8687` | BIGBALLS `d3c50e3d-a23a-4afa-b59b-3ace577ec3dc` | COMPLETED / raw `finished` | home Pakistan, away India (reversed) | home `89`, away `188`, total `188` | result `null`, wickets `null` |
| Secondary `e72463f5-0dbd-4f04-92dc-55eaccffeb20` | BIGBALLS `ed18e2fa-09d2-4dd8-9db3-ba5df838c04b` | COMPLETED / raw `finished` | home India, away Pakistan | home `188`, away `89`, total `188` | result `null`, wickets `null` |

Supporting evidence: primary scorecard `UNAVAILABLE_ON_PROVIDER` (updated `2026-12-15 06:42:26`); no `sc:unavail:18d4789d...` checkpoint; primary live-state `away 89/0` (wickets `0` suspicious for an all-out innings) and `home 188/4`; both Big Balls secondary mappings remain self-owned.

### GRP-059

| Match | Provider / ID | Status | Teams orientation | Score | Result / wickets |
|---|---|---|---|---|---|
| Primary `f14ef725-9b18-4b04-97b9-b64a7979e62f` | HIGHLIGHTLY `54814517` | COMPLETED | home Indonesia Women U19, away Pakistan Women U19 | home `77`, away `131`, total `131` | `"PAK-WMN U19 won by 54 runs"`, wickets `7` |
| Secondary `31f8435a-96bf-471f-addc-bf3bac62cf6d` | BIGBALLS `e56a7074-2e4e-49a4-8e15-cc54e4a86b62` | COMPLETED / raw `finished` | home Pakistan, away Indonesia (reversed) | home `131`, away `77`, total `131` | result `null`, wickets `null` |
| Secondary `e3908338-9cf0-4fdd-8287-87ca3fa87201` | BIGBALLS `4fd9604c-f3c1-46d8-9198-770884fb1b7f` | COMPLETED / raw `finished` | home Indonesia, away Pakistan | home `77`, away `131`, total `131` | result `null`, wickets `null` |

Supporting evidence: primary scorecard `UNAVAILABLE_ON_PROVIDER` (updated `2026-12-16 07:58:35`); no `sc:unavail:f14ef725...` checkpoint; primary live-state `home 77/0` (wickets `0` suspicious) and `away 131/7`; both Big Balls secondary mappings remain self-owned.

### Why reconciliation remains blocked

Both groups have two competing Big Balls terminal rows per Highlightly primary, with reversed home/away orientation in one sibling, missing wickets/result metadata, and existing primary live-state wicket anomalies. Repointing the Big Balls IDs to the Highlightly canonical would make future Big Balls terminal payloads reach the canonical row. In `CricketMatchRefreshService.applyBigBallsMatch()`, the stale-score guard only blocks non-terminal/absent incoming payloads on a terminal canonical; a genuinely terminal incoming Big Balls payload bypasses it and is merged through `preserveCompletedScoreMetadata()`, which can partially overwrite score fields when totals differ (and can ingest inconsistent/zero values). This residual edge was not hardened in Phase 4 (no source-code changes allowed). Both groups also lack primary cooldown checkpoints; cooldown seeding was intentionally withheld because the groups were not executed.

### Minimum safe action required

1. Either harden the terminal-score merge path in `CricketMatchRefreshService` (reject/retain canonical score when an incoming terminal payload is inconsistent or has zero/implausible values) or obtain explicit human risk acceptance for the residual edge.
2. In one atomic transaction, seed `sc:unavail:18d4789d-ca20-4670-95ce-d147976a39be` and `sc:unavail:f14ef725-9b18-4b04-97b9-b64a7979e62f` (`next_run_at > now`, `last_status = UNAVAILABLE_UNSUPPORTED`, error `"Scorecard unavailable on Big Balls"`), then repoint the 4 self-owned Big Balls mappings to their canonical primaries with the same conflict assertions and rollback coverage used in prior phases.

No changes were made to either group during this audit.

---

## 4. Read-Path Verification

Repository predicates exclude superseded rows using:

```sql
NOT EXISTS (
  SELECT 1 FROM cricket_provider_mappings pm
  WHERE pm.provider = m.provider
    AND pm.provider_id = m.provider_id
    AND pm.internal_id <> m.id
)
```

- **Normal match listings:** `CricketMatchRepositoryImpl.queryMatches()` applies the predicate (lines 105–111); `CricketMatchReadService.loadMatchesFromDb()` routes through it (lines 223–229).
- **Live match reads:** `CricketMatchReadService.loadLiveFromDb()` calls `queryMatches(CricketMatchStatus.LIVE, ...)` (lines 231–244); fallback JPA status queries (`findByStatusOrderByScheduledAtAsc`, `findByStatusInOrderByScheduledAtAsc`) also include the predicate (`CricketMatchRepository` lines 21–60).
- **Featured match candidates:** `CricketMatchRepository.findFeaturedCandidates()` includes the predicate (lines 68–87), called by `FeaturedMatchService` (line 160).
- **Existing regression test:** `CricketPhase41RepositoryIntegrationTest.supersededRowsExcludedFromRepositoryQueriesWithoutDeletion()` asserts exclusion from time-window, status, featured, and paginated queries while preserving rows.
- **Read-only query simulation on current DB:** 39 superseded rows; **0** appeared in normal listing, live, or featured predicate results; 745 visible listing rows. The 4 blocked secondary rows remain visible as expected because their mappings still self-own.

---

## 5. Final Classification

| Classification | Groups | Details |
|---|---|---|
| **Reconciliation complete** | **19** | Batch 1: 12 groups (13 mappings). Phase 4.3.1: 7 groups (17 mappings). 30 repointed mappings total; all resolve to intended canonical primaries. |
| **Already reconciled / no-op** | **4** | GRP-019, GRP-024, GRP-080, GRP-084 — secondary mappings already pointed to primaries; 0 repoints; unsafe live-state skipped and optional metadata enrichment deferred. |
| **Still blocked** | **2** | GRP-026, GRP-059 — 4 Big Balls mappings remain self-owned; terminal-score residual edge and unseeded primary scorecard cooldown. |
| **Integrity exceptions** | **0** | No duplicate identities, FK orphans, unexpected ownership changes, hidden-row leaks, canonical identity loss, scorecard loss, or accidental score/live-state propagation found. |

**Conclusion:** Phase 4 reconciliation is complete and consistent for 23/25 groups; 2 groups remain intentionally blocked and untouched. No database writes were performed during this audit. **Stopped after this report.**

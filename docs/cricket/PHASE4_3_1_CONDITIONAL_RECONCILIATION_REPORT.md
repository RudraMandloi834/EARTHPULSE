# Phase 4.3.1 — Conditional Groups Reconciliation Report

- **Execution date/snapshot UTC:** `2026-12-17T07:34:42Z` (verification `2026-12-17T07:35:02Z`)
- **Mode:** One atomic write transaction (`BEGIN … COMMIT`) against local development PostgreSQL only (`127.0.0.1:5433/earthpulse`). No migrations, no scheduler start, no provider API calls/quota, no production/staging access, no Git commit/push/deploy.
- **Scope:** All **13 `READY WITH CONDITIONS`** groups from `PHASE4_2_3_POST_GUARD_READINESS_REPORT.md`, individually evaluated.
- **Deliverable:** this report (`docs/cricket/PHASE4_3_1_CONDITIONAL_RECONCILIATION_REPORT.md`).

---

## 1. Preflight (Read-Only — PASS)

| Check | Observed | Result |
|---|---|---|
| Database | `earthpulse`, user `earthpulse_admin`, local `earthpulse-postgres` (`127.0.0.1:5433 -> 5432`) | PASS |
| Flyway | `max(installed_rank) = 19`, `bool_and(success) = true` | PASS |
| Scheduler/background | no Java/API process running (`pgrep` empty); `adaptive-refresh` lease expired (`locked_until = 2026-12-16 10:02:20.955322+00`) | PASS |
| Baseline counts | `cricket_matches=784`, `cricket_provider_mappings=851`, `cricket_live_state=202`, `cricket_scorecards=93`, `cricket_discrepancies=984`, `cricket_discovery_checkpoints=79`, `cricket_teams=250`, `cricket_series=188` | PASS |
| Integrity baseline | 0 duplicate match identities, 0 FK-orphan mappings, 0 duplicate mapping PKs | PASS |

No writes were made during preflight.

---

## 2. Per-Group Classification (all 13)

| Group | Primary (provider) | Sec. | Pending maps | Classification | Basis |
|---|---|---|---:|---|---|
| GRP-019 | `4f1ae1a2` (BIGBALLS) | 1 | 0 | **EXECUTABLE (no-op)** | Secondary HL mapping already points to primary; unsafe live-state skipped (not copied); optional enrichment deferred. |
| GRP-024 | `b5c71e5b` (BIGBALLS) | 1 | 0 | **EXECUTABLE (no-op)** | Secondary HL mapping already points to primary; unsafe live-state skipped; optional enrichment deferred. |
| GRP-026 | `18d4789d` (HIGHLIGHTLY) | 2 | 2 | **BLOCKED** | Residual genuinely-terminal bogus-score edge unresolved; requires guard code hardening or explicit risk acceptance. Completed-HL cooldown not seeded because group was not executed. |
| GRP-027 | `76c7333a` (BIGBALLS) | 1 | 2 | **EXECUTABLE → EXECUTED** | Both BB+HL mappings re-pointed; clean live-state copied to primary (2 rows); primary metadata preserved. |
| GRP-029 | `51b7c018` (BIGBALLS) | 1 | 2 | **EXECUTABLE → EXECUTED** | Both BB+HL mappings re-pointed; clean live-state copied to primary (2 rows); primary metadata preserved. |
| GRP-059 | `f14ef725` (HIGHLIGHTLY) | 2 | 2 | **BLOCKED** | Same residual genuinely-terminal bogus-score edge as GRP-026; not executed. |
| GRP-080 | `eab1dc88` (BIGBALLS) | 1 | 0 | **EXECUTABLE (no-op)** | Mappings already point to primary; optional metadata/lifecycle enrichment deferred. |
| GRP-081 | `80f34946` (HIGHLIGHTLY) | 2 | 2 | **EXECUTABLE → EXECUTED** | Scheduler stopped/no active polling; guard verified; provider-refresh semantic accepted by manifest. |
| GRP-084 | `a8f9fa0f` (BIGBALLS) | 1 | 0 | **EXECUTABLE (no-op)** | Mappings already point to primary; optional metadata/lifecycle enrichment deferred. |
| GRP-088 | `6fd60a5c` (HIGHLIGHTLY) | 3 | 3 | **EXECUTABLE → EXECUTED** | Scheduler stopped/no active polling; guard verified. |
| GRP-089 | `24986fbb` (HIGHLIGHTLY) | 2 | 2 | **EXECUTABLE → EXECUTED** | Scheduler stopped/no active polling; guard verified. |
| GRP-090 | `b2a3fdf6` (HIGHLIGHTLY) | 3 | 3 | **EXECUTABLE → EXECUTED** | Scheduler stopped/no active polling; guard verified. |
| GRP-091 | `aaa42b0d` (HIGHLIGHTLY) | 3 | 3 | **EXECUTABLE → EXECUTED** | Scheduler stopped/no active polling; guard verified. |

**Totals:** 13 evaluated → **7 executed** (5 scheduled HL + GRP-027/029), **4 no-op executable** (already reconciled), **2 blocked** (GRP-026, GRP-059). No `MANUAL REVIEW` group was needed.

### Condition notes
- **Cooldown seeding (GRP-026/059):** both primaries hold `UNAVAILABLE_ON_PROVIDER` scorecards whose 6h age cooldown has expired, and no `sc:unavail:<primary>` checkpoint exists. Seeding would be feasible, but the groups remain blocked on the residual terminal-score edge, so **no checkpoint rows were inserted**.
- **Scheduler/provider refresh (GRP-081/088/089/091):** lease expired and no JVM/polling active; mapping-only update safe. During future live play, Big Balls enrichment onto the Highlightly canonical is the intended provider-refresh semantic.
- **Live-state:** GRP-019/024 secondary rows (`12c37060`, `5e5d4b82`) are inverted/coerced-wicket suspicious data and were **not** copied. GRP-027/029 source rows (`280fbcca`, `cfb746df`) are clean, non-zero wicket, consistent with canonical scores, and target primaries had 0 rows → copied.
- **Residual terminal-score edge:** `applyBigBallsMatch()` protects non-terminal/absent payloads on a terminal canonical, but a genuinely terminal inconsistent/zero Big Balls payload can still partially overwrite score fields via `preserveCompletedScoreMetadata()`. No code changes were permitted; therefore GRP-026/059 were not executed.

---

## 3. Executed Groups & Mapping Changes (17)

One atomic transaction (`BEGIN … COMMIT`), commit timestamp `2026-12-17 07:34:42.662736+00`. `UPDATE 17` mappings, `INSERT 0 4` live-state rows. In-place update keyed on PK `(provider, provider_id)`, with `lifecyclePolicy = SUPERSEDED_CANONICAL_LINK`, `linkMode = repointed_existing_mapping`, `classification = CONFIRMED_DUPLICATE`, original `reason` preserved, `updated_at = commit_ts`. Original `confidence` retained.

| # | Group | Provider | provider_id (PK) | before `internal_id` | after `internal_id` | confidence |
|---:|---|---|---|---|---|---:|
| 1 | GRP-027 | BIGBALLS | `0315ee77-1922-4036-82c6-885c2fa1bccb` | `280fbcca-3b27-46b7-8921-c15864c91a34` | `76c7333a-f310-4ea2-9458-fab55a8ed96e` | 1.0 |
| 2 | GRP-027 | HIGHLIGHTLY | `54511592` | `280fbcca-3b27-46b7-8921-c15864c91a34` | `76c7333a-f310-4ea2-9458-fab55a8ed96e` | 0.95 |
| 3 | GRP-029 | BIGBALLS | `804022e1-57cc-4337-bf00-445604eb101a` | `cfb746df-4a12-4081-a5c4-1820f1e6836e` | `51b7c018-d26c-40de-9128-3d8edc70acad` | 1.0 |
| 4 | GRP-029 | HIGHLIGHTLY | `54731847` | `cfb746df-4a12-4081-a5c4-1820f1e6836e` | `51b7c018-d26c-40de-9128-3d8edc70acad` | 0.82 |
| 5 | GRP-081 | BIGBALLS | `297594bf-bd49-4e30-b12e-9d2903148096` | `4fb9d1ea-0802-4a87-9c82-3924d42a1ff3` | `80f34946-01d5-49fa-b78f-173dc25b5120` | 1.0 |
| 6 | GRP-081 | BIGBALLS | `ad0bf864-3854-4933-8dd2-74a68632e580` | `edb4f28b-1725-4aad-b167-fb48752891f2` | `80f34946-01d5-49fa-b78f-173dc25b5120` | 1.0 |
| 7 | GRP-088 | BIGBALLS | `4f9450c9-75e6-4333-90a2-c416fa4463bf` | `4846ed26-6f95-409c-893f-fc9daa199642` | `6fd60a5c-425a-4f18-82cf-3b08e96d8df8` | 1.0 |
| 8 | GRP-088 | BIGBALLS | `eaff3a64-9a78-4412-9b6b-59e285a0ec17` | `c070a697-38a7-42a0-baaa-e1aa2f9abc2d` | `6fd60a5c-425a-4f18-82cf-3b08e96d8df8` | 1.0 |
| 9 | GRP-088 | BIGBALLS | `b99209c8-2936-4608-bf43-a96bb9e59680` | `da94f52a-3ed4-4b71-a5bd-4d5c4a151c78` | `6fd60a5c-425a-4f18-82cf-3b08e96d8df8` | 1.0 |
| 10 | GRP-089 | BIGBALLS | `9eb95aaf-53c4-492d-a202-4cf96f0d6544` | `ab48ea9a-f569-4bb8-8baa-3b3a0aa76df9` | `24986fbb-997c-458d-b439-17d7eb0ee3cd` | 1.0 |
| 11 | GRP-089 | BIGBALLS | `8af427c5-480a-43db-a8ba-3669c89ce10f` | `feeb1124-2350-44c5-88ce-9b2ab6affa29` | `24986fbb-997c-458d-b439-17d7eb0ee3cd` | 1.0 |
| 12 | GRP-090 | BIGBALLS | `d157d938-a6ed-45aa-bea2-0a2190eb5b75` | `afd3497d-f711-4eaa-9544-258d6dce4db3` | `b2a3fdf6-fa81-4ed0-9e03-d74dbb545552` | 1.0 |
| 13 | GRP-090 | BIGBALLS | `f0406c5a-5d81-40cf-b100-eadd275cef0a` | `c09e9d5b-c694-4b69-93ec-d5e901e213ee` | `b2a3fdf6-fa81-4ed0-9e03-d74dbb545552` | 1.0 |
| 14 | GRP-090 | BIGBALLS | `832e5d40-c09b-46e1-83bf-06457ccda387` | `ebcbeb2f-c8fc-44be-be4c-373c3f327900` | `b2a3fdf6-fa81-4ed0-9e03-d74dbb545552` | 1.0 |
| 15 | GRP-091 | BIGBALLS | `654a47bf-aa24-4df2-bbcf-c777c332d47a` | `3a2cb3a3-0bfa-4a8b-87d0-e2625e1caddb` | `aaa42b0d-0366-4dd9-ae78-34b371025fec` | 1.0 |
| 16 | GRP-091 | BIGBALLS | `82a69804-0764-4e1d-931d-59010e4151c7` | `4ab71513-17fb-4483-a5f2-81290a146aa4` | `aaa42b0d-0366-4dd9-ae78-34b371025fec` | 1.0 |
| 17 | GRP-091 | BIGBALLS | `82143fcb-77d6-40d8-9888-c41a6708a813` | `b5e14bb3-35d2-4d77-94d8-28fbfff3b301` | `aaa42b0d-0366-4dd9-ae78-34b371025fec` | 1.0 |

### Live-state copies (4 rows)
`cricket_live_state` rows copied from clean source secondaries to canonical primaries; all data values preserved, `updated_at = commit_ts`:

| Source secondary | Target primary | Innings copied |
|---|---|---|
| `280fbcca-3b27-46b7-8921-c15864c91a34` | `76c7333a-f310-4ea2-9458-fab55a8ed96e` | `home` (142/4), `away` (140/9) |
| `cfb746df-4a12-4081-a5c4-1820f1e6836e` | `51b7c018-d26c-40de-9128-3d8edc70acad` | `home` (124/8), `away` (131/3) |

Source live-state rows were retained; target primaries had 0 rows before copy.

---

## 4. Verification Results

- **Mapping updates:** 17/17 now point to their canonical primary (`linkMode = repointed_existing_mapping`, `lifecyclePolicy = SUPERSEDED_CANONICAL_LINK`); 0 pending mappings remain for the 7 executed groups.
- **Canonical identity preservation:** all 7 executed primaries retain exact original `provider`, `provider_id`, `primary_provider`, status, series/venue/format/series_id and score; 0 `cricket_matches` rows changed.
- **Read-model resolution:** all 15 affected secondary rows are now hidden by the duplicate predicate; all 7 target primaries remain visible. Total hidden matches: **24 → 39 (+15)**.
- **Integrity:** 0 duplicate match `(provider, provider_id)` identities, 0 FK-orphan mappings, 0 duplicate mapping PKs.
- **Dependent records:** `cricket_scorecards` 93 unchanged, `cricket_discrepancies` 984 unchanged, `cricket_discovery_checkpoints` 79 unchanged; all 4 blocked-group mappings (`GRP-026`, `GRP-059`) remain self-owned/untouched.
- **Rows changed at commit timestamp:** 17 `cricket_provider_mappings`, 4 `cricket_live_state`, 0 matches/scorecards/checkpoints/discrepancies.
- **Cache:** no Java application running; no cache invalidation required.

---

## 5. Before / After Table Counts

| Table | Before | After | Δ |
|---|---:|---:|---:|
| `cricket_matches` | 784 | 784 | 0 |
| `cricket_provider_mappings` | 851 | 851 | 0 |
| `cricket_live_state` | 202 | **206** | +4 |
| `cricket_scorecards` | 93 | 93 | 0 |
| `cricket_discrepancies` | 984 | 984 | 0 |
| `cricket_discovery_checkpoints` | 79 | 79 | 0 |
| `cricket_teams` | 250 | 250 | 0 |
| `cricket_series` | 188 | 188 | 0 |
| `flyway_schema_history` max rank | 19 | 19 | 0 |
| Duplicate match identities | 0 | 0 | 0 |
| FK-orphan mappings | 0 | 0 | 0 |

---

## 6. Remaining Blockers & Required Actions

1. **GRP-026 / GRP-059 (BLOCKED):** residual genuinely-terminal bogus-score edge requires either code hardening in `CricketMatchRefreshService` (guarding terminal score merge against inconsistent/zero terminal payloads) or explicit human risk acceptance. Do not execute until resolved.
2. **GRP-026 / GRP-059 cooldown:** upon future execution, seed `sc:unavail:18d4789d-ca20-4670-95ce-d147976a39be` and `sc:unavail:f14ef725-9b18-4b04-97b9-b64a7979e62f` (`next_run_at > now`, status `UNAVAILABLE_UNSUPPORTED`) before/within the reconciliation transaction, then re-point their 4 Big Balls secondary mappings.
3. **Deferred metadata enrichment (not required for mapping safety; not authorized in this phase):** GRP-027/029 (`series`/`series_id`/`venue`/format-raw_format fill) and GRP-080/084 (generic `series`/format enrichment and lifecycle evidence tag) remain optional data-quality follow-ups.
4. **Unsafe live-state retention:** GRP-019/024 suspicious secondary live-state rows remain untouched by design (hidden, never copied).

---

## 7. Updated Rollback Coverage

Covers exactly the 17 mapping rows and 4 copied live-state rows changed in this phase; does not touch blocked/untouched groups, matches, scorecards, checkpoints, or discrepancies.

```sql
-- Rollback for PHASE 4.3.1 (17 mappings + 4 copied live_state rows).
BEGIN;
WITH orig_mappings(provider, provider_id, orig_internal_id, expected_prim_id, orig_conf, orig_ev, orig_upd) AS (
  VALUES
    ('BIGBALLS','0315ee77-1922-4036-82c6-885c2fa1bccb','280fbcca-3b27-46b7-8921-c15864c91a34','76c7333a-f310-4ea2-9458-fab55a8ed96e',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:44.247041+00:00'::timestamptz),
    ('HIGHLIGHTLY','54511592','280fbcca-3b27-46b7-8921-c15864c91a34','76c7333a-f310-4ea2-9458-fab55a8ed96e',0.95,'{"reason":"single_cross_provider_candidate","formatPolicy":"exact","seriesAgreement":"STRONG_MATCH","timeDeltaSeconds":0,"candidateInternalId":"280fbcca-3b27-46b7-8921-c15864c91a34","canonicalTeamsMatched":true}'::jsonb,'2026-12-15T06:16:20.659507+00:00'::timestamptz),
    ('BIGBALLS','804022e1-57cc-4337-bf00-445604eb101a','cfb746df-4a12-4081-a5c4-1820f1e6836e','51b7c018-d26c-40de-9128-3d8edc70acad',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-14T16:37:43.804108+00:00'::timestamptz),
    ('HIGHLIGHTLY','54731847','cfb746df-4a12-4081-a5c4-1820f1e6836e','51b7c018-d26c-40de-9128-3d8edc70acad',0.82,'{"reason":"single_cross_provider_candidate","formatPolicy":"unknown_with_strong_evidence","seriesAgreement":"STRONG_MATCH","timeDeltaSeconds":0,"candidateInternalId":"cfb746df-4a12-4081-a5c4-1820f1e6836e","canonicalTeamsMatched":true}'::jsonb,'2026-12-15T06:16:20.318024+00:00'::timestamptz),
    ('BIGBALLS','297594bf-bd49-4e30-b12e-9d2903148096','4fb9d1ea-0802-4a87-9c82-3924d42a1ff3','80f34946-01d5-49fa-b78f-173dc25b5120',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:11:38.490263+00:00'::timestamptz),
    ('BIGBALLS','ad0bf864-3854-4933-8dd2-74a68632e580','edb4f28b-1725-4aad-b167-fb48752891f2','80f34946-01d5-49fa-b78f-173dc25b5120',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:11:38.251036+00:00'::timestamptz),
    ('BIGBALLS','4f9450c9-75e6-4333-90a2-c416fa4463bf','4846ed26-6f95-409c-893f-fc9daa199642','6fd60a5c-425a-4f18-82cf-3b08e96d8df8',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:05.929876+00:00'::timestamptz),
    ('BIGBALLS','eaff3a64-9a78-4412-9b6b-59e285a0ec17','c070a697-38a7-42a0-baaa-e1aa2f9abc2d','6fd60a5c-425a-4f18-82cf-3b08e96d8df8',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:04.77517+00:00'::timestamptz),
    ('BIGBALLS','b99209c8-2936-4608-bf43-a96bb9e59680','da94f52a-3ed4-4b71-a5bd-4d5c4a151c78','6fd60a5c-425a-4f18-82cf-3b08e96d8df8',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:05.221297+00:00'::timestamptz),
    ('BIGBALLS','9eb95aaf-53c4-492d-a202-4cf96f0d6544','ab48ea9a-f569-4bb8-8baa-3b3a0aa76df9','24986fbb-997c-458d-b439-17d7eb0ee3cd',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:05.318428+00:00'::timestamptz),
    ('BIGBALLS','8af427c5-480a-43db-a8ba-3669c89ce10f','feeb1124-2350-44c5-88ce-9b2ab6affa29','24986fbb-997c-458d-b439-17d7eb0ee3cd',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:05.437904+00:00'::timestamptz),
    ('BIGBALLS','d157d938-a6ed-45aa-bea2-0a2190eb5b75','afd3497d-f711-4eaa-9544-258d6dce4db3','b2a3fdf6-fa81-4ed0-9e03-d74dbb545552',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:04.861109+00:00'::timestamptz),
    ('BIGBALLS','f0406c5a-5d81-40cf-b100-eadd275cef0a','c09e9d5b-c694-4b69-93ec-d5e901e213ee','b2a3fdf6-fa81-4ed0-9e03-d74dbb545552',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:04.736962+00:00'::timestamptz),
    ('BIGBALLS','832e5d40-c09b-46e1-83bf-06457ccda387','ebcbeb2f-c8fc-44be-be4c-373c3f327900','b2a3fdf6-fa81-4ed0-9e03-d74dbb545552',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:05.501853+00:00'::timestamptz),
    ('BIGBALLS','654a47bf-aa24-4df2-bbcf-c777c332d47a','3a2cb3a3-0bfa-4a8b-87d0-e2625e1caddb','aaa42b0d-0366-4dd9-ae78-34b371025fec',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:05.789216+00:00'::timestamptz),
    ('BIGBALLS','82a69804-0764-4e1d-931d-59010e4151c7','4ab71513-17fb-4483-a5f2-81290a146aa4','aaa42b0d-0366-4dd9-ae78-34b371025fec',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:05.538021+00:00'::timestamptz),
    ('BIGBALLS','82143fcb-77d6-40d8-9888-c41a6708a813','b5e14bb3-35d2-4d77-94d8-28fbfff3b301','aaa42b0d-0366-4dd9-ae78-34b371025fec',1.0,'{"reason":"no_matching_candidate","candidateCount":0}'::jsonb,'2026-12-15T06:16:05.573517+00:00'::timestamptz)
)
UPDATE cricket_provider_mappings pm
SET internal_id = om.orig_internal_id,
    confidence  = om.orig_conf,
    evidence    = om.orig_ev::text,
    updated_at  = om.orig_upd
FROM orig_mappings om
WHERE pm.provider = om.provider
  AND pm.provider_id = om.provider_id
  AND pm.internal_id = om.expected_prim_id
  AND pm.updated_at = '2026-12-17T07:34:42.662736+00:00'::timestamptz;

DELETE FROM cricket_live_state
WHERE match_id IN ('76c7333a-f310-4ea2-9458-fab55a8ed96e','51b7c018-d26c-40de-9128-3d8edc70acad')
  AND updated_at = '2026-12-17T07:34:42.662736+00:00'::timestamptz;
COMMIT;
```

**Coverage confirmed:** all 17 mappings from GRP-027/029/081/088/089/090/091 and all 4 copied live-state rows. Untouched: GRP-019/024/026/059/080/084, all match rows, scorecards, checkpoints, discrepancies, Batch 1 rollback coverage.

---

## 8. Compliance & Stop Point

- One atomic transaction; no conflict triggered abort; 7 groups executed, under 25-group limit.
- No code changes, migrations, provider API calls/quota, scheduler starts, production access, or unrelated edits.
- **Stopped after this report; Phase 4.4 not started.**

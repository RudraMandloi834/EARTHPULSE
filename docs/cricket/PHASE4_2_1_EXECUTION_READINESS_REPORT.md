# Phase 4.2.1 — Historical Reconciliation Execution-Readiness Report (READ-ONLY)

- **Audit Date / Snapshot UTC:** `2026-12-16T18:14:44.603891Z` (`psql` table count snapshot at `2026-12-16 15:10:29.144506Z` & `2026-12-16T18:14:44.603891Z`)
- **Mode:** Strictly **READ-ONLY ONLY** (`BEGIN TRANSACTION READ ONLY`). Zero `INSERT`/`UPDATE`/`DELETE`/`TRUNCATE`/DDL statements, zero migrations, zero provider API calls, zero scheduler starts, zero code changes, and zero git commits were executed.
- **Target Audit Basis:** Batch 1 (`25` candidate groups, `61` `cricket_matches` rows) defined in `docs/cricket/PHASE4_2_HISTORICAL_RECONCILIATION_DRY_RUN.md`, cross-checked against Phase 4.1 code (`CricketProviderMappingService`, `CricketMatchRefreshService`, `CricketMatchReadService`, `CricketScorecardService`, `CricketMatchRepositoryImpl`, `CricketModelMapper`, `CricketSchedulerLeaseService`) and Flyway migrations `V15`–`V19`.

---

## 1. Executive Readiness Verdict

**Overall Batch 1 Verdict: `PARTIALLY READY — DO NOT EXECUTE ALL 25 GROUPS BLINDLY WITHOUT CODE GUARD & CONDITIONS`**

Independent verification against the live local PostgreSQL database and Phase 4.1 Java source code uncovered **four material blockers/corrections** that must govern Batch 1 execution:

1. **Runtime Unique-Constraint Blocker on All 7 `HIGHLIGHTLY`-Primary Groups (`NOT READY` for live polling):**
   In `CricketMatchRefreshService.applyBigBallsMatch()` (lines 1518–1525), `sameProviderAlias` only checks `BIGBALLS.equalsIgnoreCase(entity.getProvider())`. When a canonical primary row retains `provider = 'HIGHLIGHTLY'` (`GRP-026`, `GRP-059`, `GRP-081`, `GRP-088`, `GRP-089`, `GRP-090`, `GRP-091`) and its BigBalls duplicate rows remain in `cricket_matches` (re-pointed via `cricket_provider_mappings`), the next `upsertBigBallsMatch()` fetch of any of those **17 BigBalls provider IDs** (including **5 upcoming `SCHEDULED` groups** on Dec 17 & Dec 19, 2026) sets `entity.setProvider("BIGBALLS"); entity.setProviderId(dto.id());` and crashes on `uq_cricket_match_provider_provider_id`! These **7 groups (`17` secondaries)** are **`NOT READY`** until `applyBigBallsMatch()` guards against existing `cricket_matches` `(provider, provider_id)` ownership.
2. **Phase 4.2 Mapping Undercount (`34` vs `32` mappings to re-point):**
   Secondaries `280fbcca` (`GRP-027`) and `cfb746df` (`GRP-029`) each own **2** rows in `cricket_provider_mappings` (both their own `BIGBALLS` ID and a `HIGHLIGHTLY` cross-provider ID), whereas Phase 4.2 counted `1` mapping per non-superseded secondary (`32`). All `21` newly reconcilable groups therefore require **`34` mapping updates**, not `32` (`13` in `READY` groups + `4` in `GRP-027`/`GRP-029` + `17` in blocked `HIGHLIGHTLY`-primary groups).
3. **Synthetic `wickets = 0` & Inverted `home`/`away` in 4 of the 8 Secondary `cricket_live_state` Rows:**
   `cricket_live_state` enforces `runs INT NOT NULL, wickets INT NOT NULL` (`V15`), and `CricketMatchRefreshService.storeLiveState()` (line 2085) coerces `parsed.wickets() == null ? 0 : parsed.wickets()`. In `GRP-019` (`12c37060`) and `GRP-024` (`5e5d4b82`), `away`/`home` `innings_id` slots are inverted relative to the BigBalls primaries AND `3` of those `4` rows contain coerced `wickets = 0` (`12c37060` `away=56/0` when primary's `AVAILABLE` scorecard proves `56/10` all out; `5e5d4b82` `118/0` & `91/0` when actual wickets are unknown). Raw transfer of those `4` rows must be **blocked/skipped**. Conversely, the `4` rows on `GRP-027` (`280fbcca`) and `GRP-029` (`cfb746df`) already match the primary team order and carry real non-zero wickets (`4`, `9`, `8`, `3`) and are **safe to copy** to their primaries.
4. **Already-Superseded Groups (`GRP-019`, `GRP-024`, `GRP-080`, `GRP-084`) Are Skipped by `reconcileStoredMatches()`:**
   These 4 links already hide secondaries cleanly via 1-hop `cricket_provider_mappings`, so Phase 4.1's `isSupersededCandidate(b)` check skips them on re-runs. Missing metadata/results (`GRP-019` `category=UNKNOWN`, `score.result=NULL`; `GRP-024` `score.result=NULL`; `GRP-080` & `GRP-084` generic `series='T20I Cricket'`, `format='T20I'`) and missing `"lifecyclePolicy": "SUPERSEDED_CANONICAL_LINK"` JSON keys in `evidence` require explicit targeted updates if desired.

- **Immediate Safe Execution Count (without code changes):** **`18` groups (`12` `READY` + `6` `READY WITH CONDITIONS` = `19` secondaries, `17` mappings to re-point, `4` clean `cricket_live_state` copies on `GRP-027`/`GRP-029`)** — or **`14` newly reconcilable groups (`15` secondaries, `17` mappings)** if the `4` already-superseded groups are handled separately.

---

## 2. Preflight & Local Database Snapshot

### 2.1 Git Working Tree Verification
- `git status --short` confirms uncommitted Phase 1–4.1 cricket implementation/test/doc files (`M apps/web/src/components/home/CinematicHomepage.tsx`, `Header.tsx`, `globals.css`, `services/api/pom.xml`, `application.yml`, `application.properties`, untracked `services/api/src/main/java/com/earthpulse/api/cricket/`, `services/api/src/test/java/com/earthpulse/api/cricket/`, migrations `V15`–`V19`, `docs/cricket/`), **untouched** during this read-only audit.
- Concurrency/lock scan across `services/api/src/main/java/com/earthpulse/api/cricket/`: zero `@Lock` or `SELECT ... FOR UPDATE` clauses exist; `@Transactional` appears only on `CricketStatusBackfillService` (line 83), `CricketRetentionService` (line 61), and `CricketProviderMappingService` (`resolveInternalId` L86, `planResolution` L101, `recordMapping` L157, `reconcileStoredMatches` L467).

### 2.2 Local PostgreSQL Target & Flyway Verification
- **Configured Local Target:** `.env` `SPRING_DATASOURCE_URL` resolves to `127.0.0.1:5433/earthpulse` (Docker container `earthpulse-postgres`, PostgreSQL `16.4`, server socket `172.18.0.2/32:5432`). Positively confirmed **local development PostgreSQL**; zero production/staging/Aiven/Render/Vercel targets accessed.
- **Flyway History (`flyway_schema_history`):** `19` migrations installed, `max(installed_rank) = 19`, `bool_and(success) = t`.

### 2.3 Full Table Row Counts Snapshot (`BEGIN TRANSACTION READ ONLY`)
Snapshots captured at `2026-12-16 15:10:29.144506Z` and verified identical at `2026-12-16T18:14:44.603891Z`:

| Table | Row Count | Table | Row Count |
|---|---:|---|---:|
| `cricket_matches` | `784` | `cricket_provider_usage` | `6` |
| `cricket_provider_mappings` | `851` | `cricket_scheduler_leases` | `1` |
| `cricket_teams` | `250` | `cricket_scorecards` | `93` |
| `cricket_team_aliases` | `282` | `cricket_series` | `188` |
| `cricket_team_provider_mappings` | `390` | `cricket_series_provider_mappings` | `188` |
| `cricket_live_state` | `202` | `cricket_highlights` | `6` |
| `cricket_players` | `1` | `cricket_standings` | `1` |
| `cricket_player_provider_mappings` | `1` | `cricket_discrepancies` | `984` |
| `cricket_discovery_checkpoints` | `79` | `cricket_provider_health` | `2` |

---

## 3. Exact Batch 1 Inventory & Reconciled Totals

All `25` Batch 1 candidate groups (`61` `cricket_matches` rows: `25` primaries, `36` secondaries) extracted directly from local PostgreSQL:

| Group | Role | Match ID | Provider & Provider ID | Superseded | Status & Score | Scheduled (UTC) | Series | Format / Category / Scope | Linked State | Phase 4.1 Rationale |
|---|---|---|---|---|---|---|---|---|---|---|
| GRP-019 | **PRIMARY** | `4f1ae1a2-5215-4ca6-967b-861534dc248a` | BIGBALLS:`755d57bd-1d59-4b53-a08c-33be49e643bf` | false | COMPLETED (H=56/A=174/T=174) | `2026-12-13T04:00:00Z` | Gelephu Men's T20I Series | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=AVAILABLE, pmInt=2 | Already linked in cricket_provider_mappings & passes Phase 4.1 (cross_compat_t20) |
|  | **SECONDARY** | `12c37060-c2d7-480d-87cb-c1c76acbf642` | HIGHLIGHTLY:`54791032` | true | COMPLETED (H=174/A=56/T=174 w=6 'Maldives won by 118 runs') | `2026-12-13T03:30:00Z` | Gelephu Men's T20I Series | T20/MENS/INTERNATIONAL | ls=2, sc=UNAVAILABLE_ON_PROVIDER, pmInt=0 |  |
| GRP-024 | **PRIMARY** | `b5c71e5b-fbf5-421e-b694-b816270ed778` | BIGBALLS:`e39ab9db-4fa1-43c6-b5df-14255fab8e06` | false | COMPLETED (H=118/A=91/T=118) | `2026-12-13T08:00:00Z` | Gelephu Men's T20I Series | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=UNAVAILABLE_ON_PROVIDER, pmInt=2 | Already linked in cricket_provider_mappings & passes Phase 4.1 (cross_compat_t20) |
|  | **SECONDARY** | `5e5d4b82-ca55-4551-ae47-bfff022575ec` | HIGHLIGHTLY:`54791067` | true | COMPLETED (H=91/A=118/T=118 'Nepal A won by 27 runs') | `2026-12-13T07:30:00Z` | Gelephu Men's T20I Series | T20/UNKNOWN/UNKNOWN | ls=2, sc=UNAVAILABLE_ON_PROVIDER, pmInt=0 |  |
| GRP-026 | **PRIMARY** | `18d4789d-ca20-4670-95ce-d147976a39be` | HIGHLIGHTLY:`54814377` | false | COMPLETED (H=188/A=89/T=188 w=4 'IND-WMN U19 won by 99 runs') | `2026-12-13T09:00:00Z` | Under-19 Women's T20 Asia Cup | T20/WOMENS/INTERNATIONAL | ls=2, sc=UNAVAILABLE_ON_PROVIDER, pmInt=1 | All Phase 4.1 signals agree (cross_compat_t20) |
|  | **SECONDARY** | `c4379e58-a977-4e30-9da7-c05753fa8687` | BIGBALLS:`d3c50e3d-a23a-4afa-b59b-3ace577ec3dc` | false | COMPLETED (H=89/A=188/T=188) | `2026-12-13T09:00:00Z` | T20I Cricket | T20I/WOMENS/INTERNATIONAL | ls=0, sc=UNAVAILABLE_ON_PROVIDER, pmInt=1 |  |
|  | **SECONDARY** | `e72463f5-0dbd-4f04-92dc-55eaccffeb20` | BIGBALLS:`ed18e2fa-09d2-4dd8-9db3-ba5df838c04b` | false | COMPLETED (H=188/A=89/T=188) | `2026-12-13T09:00:00Z` | T20I Cricket | T20I/WOMENS/INTERNATIONAL | ls=0, sc=UNAVAILABLE_ON_PROVIDER, pmInt=1 |  |
| GRP-027 | **PRIMARY** | `76c7333a-f310-4ea2-9458-fab55a8ed96e` | BIGBALLS:`1bf6aa6f-1f0e-4bff-bc46-002a3da1a4c7` | false | COMPLETED (H=142/A=140/T=142) | `2026-12-13T10:00:00Z` | T20I Cricket | T20I/UNKNOWN/FRANCHISE | ls=0, sc=AVAILABLE, pmInt=1 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `280fbcca-3b27-46b7-8921-c15864c91a34` | BIGBALLS:`0315ee77-1922-4036-82c6-885c2fa1bccb` | false | COMPLETED (H=140/A=142/T=142) | `2026-12-13T10:00:00Z` | International League T20 | T20/UNKNOWN/FRANCHISE | ls=2, sc=UNAVAILABLE_ON_PROVIDER, pmInt=2 |  |
| GRP-029 | **PRIMARY** | `51b7c018-d26c-40de-9128-3d8edc70acad` | BIGBALLS:`18ae19fc-31de-40fa-ac4f-e01dd109fd14` | false | COMPLETED (H=124/A=131/T=131) | `2026-12-13T13:00:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=AVAILABLE, pmInt=1 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `cfb746df-4a12-4081-a5c4-1820f1e6836e` | BIGBALLS:`804022e1-57cc-4337-bf00-445604eb101a` | false | COMPLETED (H=131/A=124/T=131) | `2026-12-13T13:00:00Z` | Mali tour of Gambia | T20/UNKNOWN/INTERNATIONAL | ls=2, sc=UNAVAILABLE_ON_PROVIDER, pmInt=2 |  |
| GRP-030 | **PRIMARY** | `1a157d1e-1537-4175-a40c-108b01591983` | BIGBALLS:`1a1497bd-a60d-417f-8f72-763687fb315b` | false | COMPLETED (H=138/A=173/T=173) | `2026-12-13T14:30:00Z` | International League T20 | T20/UNKNOWN/FRANCHISE | ls=2, sc=AVAILABLE, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `6aca3ad9-243c-4480-bc86-165f1c99be12` | BIGBALLS:`dee9c2c7-c059-4f8d-b1cb-d2399179538d` | false | COMPLETED (H=173/A=138/T=173) | `2026-12-13T14:30:00Z` | T20I Cricket | T20I/UNKNOWN/FRANCHISE | ls=0, sc=UNAVAILABLE_ON_PROVIDER, pmInt=1 |  |
| GRP-033 | **PRIMARY** | `901c72e7-403e-4a58-85cb-1d1038774c5d` | BIGBALLS:`ee212972-ef42-4cf6-8d19-f08599679f07` | false | COMPLETED (H=256/A=283/T=283 w=0 'Keralam won by 27 runs') | `2026-12-14T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=2, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `35143a0d-d3a1-4de7-b103-73bd8abbaf4d` | BIGBALLS:`7a2f7f67-f90e-433b-96e4-93438b7ff656` | false | COMPLETED (H=283/A=256/T=283) | `2026-12-14T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
| GRP-037 | **PRIMARY** | `4023d042-6b52-44eb-95b6-71207d36e75d` | BIGBALLS:`b0a8db08-f5a3-4084-8563-52ccd241e46d` | false | COMPLETED (H=260/A=326/T=326 w=6 'Rajasthan won by 66 runs') | `2026-12-14T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=2, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `869632a1-6de6-4724-ab07-d9d23998dd3b` | BIGBALLS:`97a303d0-8d45-4d66-b7bf-8ab4fa6b13dd` | false | COMPLETED (H=326/A=260/T=326) | `2026-12-14T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
| GRP-046 | **PRIMARY** | `0292a5a3-8d21-4854-916f-555dcd9e5658` | BIGBALLS:`d5748a27-c142-42eb-be77-9912ba4e18a3` | false | COMPLETED (H=194/A=196/T=196) | `2026-12-14T14:30:00Z` | International League T20 | T20/UNKNOWN/FRANCHISE | ls=2, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `fea31602-ff36-4b66-8439-8167fd9abc4e` | BIGBALLS:`70a3d029-086a-43df-9e06-27fc1fb6dcee` | false | COMPLETED (H=196/A=194/T=196) | `2026-12-14T14:30:00Z` | T20I Cricket | T20I/UNKNOWN/FRANCHISE | ls=0, sc=none, pmInt=1 |  |
| GRP-053 | **PRIMARY** | `e602a0e7-9d7c-40bf-8e56-628c06e5fdc5` | BIGBALLS:`318238cd-ee95-4b3a-88cf-761ce8627508` | false | COMPLETED (H=177/A=153/T=177) | `2026-12-15T03:30:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=2, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `9fbd9317-73c0-4e70-adeb-163f88641262` | BIGBALLS:`00aa2aba-fe6e-42d9-86d3-ae0fa8e49d46` | false | COMPLETED (H=153/A=177/T=177) | `2026-12-15T03:30:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
| GRP-057 | **PRIMARY** | `4244b60e-1c1f-48e2-b467-2796c91021a9` | BIGBALLS:`47688411-3d8e-4baf-bf05-5e4f6ea8397a` | false | COMPLETED (H=125/A=168/T=168) | `2026-12-15T07:30:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=2, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `8998db0c-6d22-4a38-b0ef-c4a1c9605631` | BIGBALLS:`f2480aca-7c1f-4d38-84c3-0c762abd3cc4` | false | COMPLETED (H=125/A=168/T=168) | `2026-12-15T07:30:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
| GRP-058 | **PRIMARY** | `b82882f4-5275-4b59-bc9a-3b5d51053909` | BIGBALLS:`89e25482-d836-4345-b637-99721b1837f6` | false | COMPLETED (H=169/A=225/T=225 w=4 'Sixers won by 56 runs') | `2026-12-15T08:15:00Z` | Big Bash League | T20/UNKNOWN/FRANCHISE | ls=2, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_t20_or_unk_strong, same_prov_tight_neutral) |
|  | **SECONDARY** | `226829de-7af6-4762-8b29-79d2bcb61949` | BIGBALLS:`9aa02267-9577-4a1f-a3ae-c03474dc5e84` | false | COMPLETED (H=169/A=225/T=225) | `2026-12-15T08:15:00Z` | T20I Cricket | T20I/UNKNOWN/FRANCHISE | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `82abe682-e950-4752-a516-9b2dd65fd09e` | BIGBALLS:`28c09464-8eb6-48d6-8e4a-15bca9eb0ef9` | false | COMPLETED (H=225/A=169/T=225) | `2026-12-15T08:15:00Z` | Big Bash League | NULL/UNKNOWN/FRANCHISE | ls=0, sc=none, pmInt=1 |  |
| GRP-059 | **PRIMARY** | `f14ef725-9b18-4b04-97b9-b64a7979e62f` | HIGHLIGHTLY:`54814517` | false | COMPLETED (H=77/A=131/T=131 w=7 'PAK-WMN U19 won by 54 runs') | `2026-12-15T09:00:00Z` | Under-19 Women's T20 Asia Cup | T20/WOMENS/INTERNATIONAL | ls=2, sc=UNAVAILABLE_ON_PROVIDER, pmInt=1 | All Phase 4.1 signals agree (cross_compat_t20) |
|  | **SECONDARY** | `31f8435a-96bf-471f-addc-bf3bac62cf6d` | BIGBALLS:`e56a7074-2e4e-49a4-8e15-cc54e4a86b62` | false | COMPLETED (H=131/A=77/T=131) | `2026-12-15T09:00:00Z` | T20I Cricket | T20I/WOMENS/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `e3908338-9cf0-4fdd-8287-87ca3fa87201` | BIGBALLS:`4fd9604c-f3c1-46d8-9198-770884fb1b7f` | false | COMPLETED (H=77/A=131/T=131) | `2026-12-15T09:00:00Z` | T20I Cricket | T20I/WOMENS/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
| GRP-060 | **PRIMARY** | `57708f47-6542-441c-93fd-1568b640752b` | BIGBALLS:`a4fee0cb-f669-420e-90ed-73d0aa1ffe35` | false | COMPLETED (H=118/A=115/T=118) | `2026-12-15T13:00:00Z` | Mali tour of Gambia | T20/UNKNOWN/INTERNATIONAL | ls=2, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `f2fec5cd-f9fd-4056-9881-9143c357400f` | BIGBALLS:`2eb68038-0054-416a-8b1c-fd36ffb4fddf` | false | COMPLETED (H=115/A=118/T=118) | `2026-12-15T13:00:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
| GRP-077 | **PRIMARY** | `f341536c-c768-4db3-95a9-49e8d150e727` | BIGBALLS:`c2c06e82-1e9f-4195-badb-338dd54b0567` | false | SCHEDULED (null) | `2026-12-16T13:00:00Z` | Mali tour of Gambia | T20/UNKNOWN/INTERNATIONAL | ls=0, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `a38220f3-b252-4988-b13c-0b5168343860` | BIGBALLS:`8ae08c93-4e9b-4426-9dcb-61cf3eabe779` | false | SCHEDULED (null) | `2026-12-16T13:00:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
| GRP-080 | **PRIMARY** | `eab1dc88-b453-49a3-84e5-56d404fd1d83` | BIGBALLS:`c8c57cce-231a-4e0e-9197-c9868f43ed81` | false | SCHEDULED (null) | `2026-12-17T04:15:00Z` | T20I Cricket | T20I/WOMENS/DOMESTIC | ls=0, sc=none, pmInt=2 | Already linked in cricket_provider_mappings & passes Phase 4.1 (cross_compat_t20) |
|  | **SECONDARY** | `090d1987-5b27-459b-a610-ff898dbc9346` | HIGHLIGHTLY:`54787952` | true | SCHEDULED (null) | `2026-12-17T04:15:00Z` | PM Cup Women's National | T20/WOMENS/DOMESTIC | ls=0, sc=none, pmInt=0 |  |
| GRP-081 | **PRIMARY** | `80f34946-01d5-49fa-b78f-173dc25b5120` | HIGHLIGHTLY:`53398627` | false | SCHEDULED (null) | `2026-12-17T08:00:00Z` | England in South Africa | TEST/MENS/INTERNATIONAL | ls=0, sc=none, pmInt=1 | All Phase 4.1 signals agree (cross_unk_strong) |
|  | **SECONDARY** | `4fb9d1ea-0802-4a87-9c82-3924d42a1ff3` | BIGBALLS:`297594bf-bd49-4e30-b12e-9d2903148096` | false | SCHEDULED (null) | `2026-12-17T08:00:00Z` | England tour of South Africa | NULL/MENS/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `edb4f28b-1725-4aad-b167-fb48752891f2` | BIGBALLS:`ad0bf864-3854-4933-8dd2-74a68632e580` | false | SCHEDULED (null) | `2026-12-17T08:00:00Z` | England tour of South Africa | NULL/MENS/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
| GRP-082 | **PRIMARY** | `1874959b-5835-417e-84ab-67401809534c` | BIGBALLS:`390bc919-5a40-4998-b56e-bcbf6d4ddcc6` | false | SCHEDULED (null) | `2026-12-17T08:15:00Z` | Big Bash League | T20/UNKNOWN/FRANCHISE | ls=0, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `8366245f-6a3a-49ff-9c29-ffdad9551dab` | BIGBALLS:`b426769a-f339-4a07-bd34-41893f958aa9` | false | SCHEDULED (null) | `2026-12-17T08:15:00Z` | T20I Cricket | T20I/UNKNOWN/FRANCHISE | ls=0, sc=none, pmInt=1 |  |
| GRP-083 | **PRIMARY** | `1a994073-7727-4771-9fd0-3898b4db343e` | BIGBALLS:`04bf2a33-11bb-46b8-adb0-e135a229cddc` | false | SCHEDULED (null) | `2026-12-17T13:00:00Z` | Mali tour of Gambia | T20/UNKNOWN/INTERNATIONAL | ls=0, sc=none, pmInt=2 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `76107c2f-2a93-4cbe-ac33-bd6377b153cb` | BIGBALLS:`b3402d36-7f29-491d-90a8-e8c082567637` | false | SCHEDULED (null) | `2026-12-17T13:00:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
| GRP-084 | **PRIMARY** | `a8f9fa0f-d121-4088-97e5-1a19bc987b5f` | BIGBALLS:`59b63d69-7655-4dfa-9e20-9cea2df692ca` | false | SCHEDULED (null) | `2026-12-17T14:30:00Z` | T20I Cricket | T20I/UNKNOWN/FRANCHISE | ls=0, sc=none, pmInt=2 | Already linked in cricket_provider_mappings & passes Phase 4.1 (cross_compat_t20) |
|  | **SECONDARY** | `22b3a17a-3969-43b9-8670-d2617f5d36bb` | HIGHLIGHTLY:`54511732` | true | SCHEDULED (null) | `2026-12-17T14:30:00Z` | International League T20 | T20/UNKNOWN/FRANCHISE | ls=0, sc=none, pmInt=0 |  |
| GRP-086 | **PRIMARY** | `dd0fce6b-a193-4047-8ef3-d97b6b9fe343` | BIGBALLS:`1ecd98af-89b7-4314-9b81-4d00e5c73a87` | false | SCHEDULED (null) | `2026-12-18T03:30:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=none, pmInt=1 | All Phase 4.1 signals agree (same_prov_tight_neutral) |
|  | **SECONDARY** | `d7e5f2a8-fc5e-44e5-92dc-22c788d06920` | BIGBALLS:`ea32bc52-bb8e-4e44-bcfc-c614da8ade3d` | false | SCHEDULED (null) | `2026-12-18T03:30:00Z` | T20I Cricket | T20I/UNKNOWN/INTERNATIONAL | ls=0, sc=none, pmInt=1 |  |
| GRP-088 | **PRIMARY** | `6fd60a5c-425a-4f18-82cf-3b08e96d8df8` | HIGHLIGHTLY:`54139927` | false | SCHEDULED (null) | `2026-12-19T03:15:00Z` | Vijay Hazare Trophy | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 | All Phase 4.1 signals agree (cross_exact) |
|  | **SECONDARY** | `4846ed26-6f95-409c-893f-fc9daa199642` | BIGBALLS:`4f9450c9-75e6-4333-90a2-c416fa4463bf` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `c070a697-38a7-42a0-baaa-e1aa2f9abc2d` | BIGBALLS:`eaff3a64-9a78-4412-9b6b-59e285a0ec17` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `da94f52a-3ed4-4b71-a5bd-4d5c4a151c78` | BIGBALLS:`b99209c8-2936-4608-bf43-a96bb9e59680` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
| GRP-089 | **PRIMARY** | `24986fbb-997c-458d-b439-17d7eb0ee3cd` | HIGHLIGHTLY:`54139752` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | Vijay Hazare Trophy | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 | All Phase 4.1 signals agree (cross_exact) |
|  | **SECONDARY** | `ab48ea9a-f569-4bb8-8baa-3b3a0aa76df9` | BIGBALLS:`9eb95aaf-53c4-492d-a202-4cf96f0d6544` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `feeb1124-2350-44c5-88ce-9b2ab6affa29` | BIGBALLS:`8af427c5-480a-43db-a8ba-3669c89ce10f` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
| GRP-090 | **PRIMARY** | `b2a3fdf6-fa81-4ed0-9e03-d74dbb545552` | HIGHLIGHTLY:`54139822` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | Vijay Hazare Trophy | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 | All Phase 4.1 signals agree (cross_exact) |
|  | **SECONDARY** | `afd3497d-f711-4eaa-9544-258d6dce4db3` | BIGBALLS:`d157d938-a6ed-45aa-bea2-0a2190eb5b75` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `c09e9d5b-c694-4b69-93ec-d5e901e213ee` | BIGBALLS:`f0406c5a-5d81-40cf-b100-eadd275cef0a` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `ebcbeb2f-c8fc-44be-be4c-373c3f327900` | BIGBALLS:`832e5d40-c09b-46e1-83bf-06457ccda387` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
| GRP-091 | **PRIMARY** | `aaa42b0d-0366-4dd9-ae78-34b371025fec` | HIGHLIGHTLY:`54139682` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | Vijay Hazare Trophy | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 | All Phase 4.1 signals agree (cross_exact) |
|  | **SECONDARY** | `3a2cb3a3-0bfa-4a8b-87d0-e2625e1caddb` | BIGBALLS:`654a47bf-aa24-4df2-bbcf-c777c332d47a` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `4ab71513-17fb-4483-a5f2-81290a146aa4` | BIGBALLS:`82a69804-0764-4e1d-931d-59010e4151c7` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |
|  | **SECONDARY** | `b5e14bb3-35d2-4d77-94d8-28fbfff3b301` | BIGBALLS:`82143fcb-77d6-40d8-9888-c41a6708a813` | false | SCHEDULED (null) | `2026-12-19T03:30:00Z` | ODI Cricket | ODI/MENS/DOMESTIC | ls=0, sc=none, pmInt=1 |  |

### Independent Batch 1 Totals vs Phase 4.2 Report

| Metric | Phase 4.2 Claim | Phase 4.2.1 Verified Live Count | Reconciliation Note |
|---|---:|---:|---|
| Candidate groups | `25` | `25` | Exact match (`4` already superseded + `21` newly reconcilable). |
| Primaries / Secondaries | `25` / `36` | `25` / `36` | Exact match (`61` total `cricket_matches` rows). |
| Already superseded mappings | `4` | `4` | Exact match (`GRP-019`, `GRP-024`, `GRP-080`, `GRP-084`). |
| Mappings needing re-pointing | `32` | **`34`** | **+2 correction:** `280fbcca` (`GRP-027`) and `cfb746df` (`GRP-029`) each hold `2` mappings (`BIGBALLS` + `HIGHLIGHTLY`). |
| Secondary `cricket_live_state` rows | `8` | `8` | Exact match (`4` secondaries × `2` innings_ids). *(Primaries also hold `18` `live_state` rows untouched).* |
| Secondary `cricket_scorecards` (`UNAVAILABLE_ON_PROVIDER`) | `7` | `7` | Exact match (`0` `AVAILABLE` on secondaries). *(Primaries hold `4` `AVAILABLE` + `3` `UNAVAILABLE_ON_PROVIDER`).* |
| Secondary `cricket_discrepancies` (direct `match_id` FK) | `5` | `5` | Exact match (`89` additional `field='mapping'` rows reference Batch 1 IDs in `details.candidateInternalIds`). |
| Secondary `cricket_highlights` | `0` | `0` | Exact match. |
| Secondary `cricket_discovery_checkpoints` | `6` | `6` | Exact match (`5` `sc:unavail:*` + `1` `stale:match:9fbd9317...`). *(Primaries hold `5` `sc:unavail:*`).* |
| Primary metadata enrichments available from secondaries | `series`: 4, `venue`: 2, `series_id`: 2 | `series`: `4`, `venue`: `2`, `series_id`: `2`, `format` (`T20I->T20`): `3`, `category`: `1`, `raw_format`: `4`, `score.result`: `2`, `score.wickets`: `1` | Phase 4.2 reported `series`/`venue`/`series_id`; Phase 4.2.1 also surfaced `format` (`GRP-027`, `GRP-080`, `GRP-084`), `category` & `score.result`/`wickets` (`GRP-019`, `GRP-024`), and `raw_format`. |

---

## 4. Audit of the 8 Secondary `cricket_live_state` Records

Primary PK is `PRIMARY KEY (match_id, innings_id)` (`V15`). All `4` primaries (`4f1ae1a2`, `b5c71e5b`, `76c7333a`, `51b7c018`) currently have **`0` `cricket_live_state` rows**, so there are **`0` PK collisions**. However, `V15` defines `runs INT NOT NULL, wickets INT NOT NULL`, and `CricketMatchRefreshService.storeLiveState()` (line 2085) coerces `parsed.wickets() == null ? 0 : parsed.wickets()`.

| Group & Secondary -> Primary | `innings_id` | Secondary Values (`runs`/`wkts`, `overs`, `tgt`, `rr`) | Provider & Timestamps (`provRecAt`, `fetchedAt`, `updatedAt`) | Primary Comparison (`teams`, `score`, `scorecard`) | Safety & Null-Wickets Verdict | Action Decision |
|---|---|---|---|---|---|---|
| **GRP-019** `12c37060` -> `4f1ae1a2` | `away` | `56` / **`0`** (`13.1 ov`, `tgt=175`, `rr=NULL`) | `HIGHLIGHTLY`, `provRecAt=NULL`, `fetched=2026-12-15T06:16:19.490249Z` | P `home=Thailand (56)`, `away=Maldives (174)`; P `AVAILABLE` scorecard Innings 2 = **`56/10`** | **UNSAFE RAW:** (1) `home`/`away` inverted vs P; (2) **`wickets=0` is coerced NULL** contradicting P's `56/10` all-out scorecard! | **SKIP / REQUIRES NORMALIZATION FIRST** (Primary already has `AVAILABLE` scorecard; do not copy bogus `56/0`). |
| **GRP-019** `12c37060` -> `4f1ae1a2` | `home` | `174` / `6` (`ov=NULL`, `tgt=NULL`, `rr=NULL`) | `HIGHLIGHTLY`, `provRecAt=NULL`, `fetched=2026-12-15T06:16:19.490249Z` | P `away=Maldives (174)` | **INVERTED SLOT:** Team-1 (`174/6`) is P's `away`, not `home`. | **SKIP / NORMALIZE `innings_id`** (`home` <-> `away` swap required if ever transferred). |
| **GRP-024** `5e5d4b82` -> `b5c71e5b` | `away` | `118` / **`0`** (`ov=NULL`, `tgt=NULL`, `rr=NULL`) | `HIGHLIGHTLY`, `provRecAt=NULL`, `fetched=2026-12-15T06:16:19.386837Z` | P `home=Nepal A (118)`, `away=Bahrain (91)`; `sc=UNAVAILABLE_ON_PROVIDER` | **UNSAFE RAW:** (1) `home`/`away` inverted vs P; (2) **`wickets=0` coerced from NULL** (`5e5d4b82.score.wickets=NULL`). | **DO NOT TRANSFER RAW** (never represent unknown wickets as `0`; leave on `5e5d4b82` and enrich only `score.result='Nepal A won by 27 runs'`). |
| **GRP-024** `5e5d4b82` -> `b5c71e5b` | `home` | `91` / **`0`** (`18.3 ov`, `tgt=119`, `rr=NULL`) | `HIGHLIGHTLY`, `provRecAt=NULL`, `fetched=2026-12-15T06:16:19.386837Z` | P `away=Bahrain (91)` | **UNSAFE RAW:** (1) `home`/`away` inverted vs P; (2) **`wickets=0` coerced from NULL**. | **DO NOT TRANSFER RAW** (same coercion & inversion blocker). |
| **GRP-027** `280fbcca` -> `76c7333a` | `home` | `142` / `4` (`17.1 ov`, `tgt=141`, `rr=NULL`) | `HIGHLIGHTLY`, `provRecAt=NULL`, `fetched=2026-12-15T06:16:20.651212Z` | P `home=Dubai Capitals (142)`, `away=MI Emirates (140)`, `sc=AVAILABLE` | **SAFE:** `home=142` matches P `homeScore=142`; `wickets=4` is real parsed non-zero value; P has `0` live states. | **TRANSFER (INSERT copy to `76c7333a`)**, retaining original on `280fbcca` for clean rollback. |
| **GRP-027** `280fbcca` -> `76c7333a` | `away` | `140` / `9` (`ov=NULL`, `tgt=NULL`, `rr=NULL`) | `HIGHLIGHTLY`, `provRecAt=NULL`, `fetched=2026-12-15T06:16:20.651212Z` | P `away=MI Emirates (140)` | **SAFE:** `away=140` matches P `awayScore=140`; `wickets=9` is real parsed non-zero value; `0` PK conflicts. | **TRANSFER (INSERT copy to `76c7333a`)**. |
| **GRP-029** `cfb746df` -> `51b7c018` | `home` | `124` / `8` (`20 ov`, `tgt=132`, `rr=NULL`) | `HIGHLIGHTLY`, `provRecAt=NULL`, `fetched=2026-12-15T06:16:20.306958Z` | P `home=Gambia (124)`, `away=Mali (131)`, `sc=AVAILABLE` | **SAFE:** `home=124` matches P `homeScore=124`; `wickets=8` is real parsed non-zero value; P has `0` live states. | **TRANSFER (INSERT copy to `51b7c018`)**. |
| **GRP-029** `cfb746df` -> `51b7c018` | `away` | `131` / `3` (`ov=NULL`, `tgt=NULL`, `rr=NULL`) | `HIGHLIGHTLY`, `provRecAt=NULL`, `fetched=2026-12-15T06:16:20.306958Z` | P `away=Mali (131)` | **SAFE:** `away=131` matches P `awayScore=131`; `wickets=3` is real parsed non-zero value; `0` PK conflicts. | **TRANSFER (INSERT copy to `51b7c018`)**. |

*(Note: Primaries in `GRP-026`, `GRP-030`, `GRP-033`, `GRP-037`, `GRP-046`, `GRP-053`, `GRP-057`, `GRP-058`, `GRP-059`, `GRP-060` already own `18` `cricket_live_state` rows untouched by Batch 1.)*

---

## 5. Audit of the 7 Non-Available `cricket_scorecards` & Retry Checkpoints

Constraint check: `cricket_scorecards` has `PRIMARY KEY (match_id)` (`V15`). Every single one of the `7` secondaries' primaries **already has a `cricket_scorecards` row**. Both `CricketScorecardService.loadScorecardFromDb()` (lines 125–155) and `CricketMatchRefreshService.recoverCompletedScorecards()` (lines 781–847) honor `UNAVAILABLE_ON_PROVIDER` with a 6-hour retry cooldown governed by `cricket_scorecards.updated_at` and `sc:unavail:<matchId>` checkpoints.

| Group | Secondary Match ID (Provider:ID) | Secondary Scorecard `availability` & `updated_at` | Linked `sc:unavail:*` Checkpoint (`status`, `next_run_at`) | Primary ID & Existing Scorecard State | Preservation Decision |
|---|---|---|---|---|---|
| GRP-019 | `12c37060` (`HIGHLIGHTLY:54791032`) | `UNAVAILABLE_ON_PROVIDER`, `2026-12-15T06:42:26.465924Z` (`innings=[]`) | None | `4f1ae1a2` -> **`AVAILABLE`** (2 innings), checkpoint `OK` | **DO NOT COPY/OVERWRITE.** Leave `12c37060` scorecard in place; preserve `4f1ae1a2` `AVAILABLE` (`scorecard_available=true`). |
| GRP-024 | `5e5d4b82` (`HIGHLIGHTLY:54791067`) | `UNAVAILABLE_ON_PROVIDER`, `2026-12-15T06:42:26.465924Z` (`innings=[]`) | None | `b5c71e5b` -> `UNAVAILABLE_ON_PROVIDER` (`sc:unavail:b5c71e5b` `UNAVAILABLE_UNSUPPORTED`) | **DO NOT OVERWRITE.** Both already record `UNAVAILABLE_ON_PROVIDER`; retain `b5c71e5b` row & `sc:unavail:b5c71e5b`. |
| GRP-026 | `c4379e58` (`BIGBALLS:d3c50e3d...`) | `UNAVAILABLE_ON_PROVIDER`, `2026-12-15T06:42:34.797481Z` (`innings=[]`) | `sc:unavail:c4379e58...` (`UNAVAILABLE_UNSUPPORTED`, `next=2026-12-15T12:42:26Z`) | `18d4789d` (`HIGHLIGHTLY`) -> `UNAVAILABLE_ON_PROVIDER` (`2026-12-15T06:42:26Z`, no `sc:unavail` checkpoint yet) | **RETAIN IN PLACE (when GRP-026 unblocks).** Keep `c4379e58` scorecard & checkpoint. Note: once `18d4789d` gains BigBalls IDs, `recoverCompletedScorecards` will treat `18d4789d` as retry-eligible unless seeded with a cooldown checkpoint. |
| GRP-026 | `e72463f5` (`BIGBALLS:ed18e2fa...`) | `UNAVAILABLE_ON_PROVIDER`, `2026-12-15T06:42:34.178141Z` (`innings=[]`) | `sc:unavail:e72463f5...` (`UNAVAILABLE_UNSUPPORTED`, `next=2026-12-15T12:42:26Z`) | `18d4789d` (`HIGHLIGHTLY`) -> `UNAVAILABLE_ON_PROVIDER` | **RETAIN IN PLACE (when GRP-026 unblocks).** |
| GRP-027 | `280fbcca` (`BIGBALLS:0315ee77...`) | `UNAVAILABLE_ON_PROVIDER`, `2026-12-15T08:33:42.099343Z` (`innings=[]`) | `sc:unavail:280fbcca...` (`UNAVAILABLE_UNSUPPORTED`, `next=2026-12-15T14:33:39Z`) | `76c7333a` -> **`AVAILABLE`** (2 innings), checkpoint `OK` | **DO NOT COPY/OVERWRITE.** Preserve `76c7333a` `AVAILABLE` & `sc:unavail:76c7333a` (`OK`); retain `280fbcca` row & checkpoint in place. |
| GRP-029 | `cfb746df` (`BIGBALLS:804022e1...`) | `UNAVAILABLE_ON_PROVIDER`, `2026-12-15T09:33:35.601828Z` (`innings=[]`) | `sc:unavail:cfb746df...` (`UNAVAILABLE_UNSUPPORTED`, `next=2026-12-15T15:33:34Z`) | `51b7c018` -> **`AVAILABLE`** (2 innings), checkpoint `OK` | **DO NOT COPY/OVERWRITE.** Preserve `51b7c018` `AVAILABLE` & `sc:unavail:51b7c018` (`OK`); retain `cfb746df` row & checkpoint in place. |
| GRP-030 | `6aca3ad9` (`BIGBALLS:dee9c2c7...`) | `UNAVAILABLE_ON_PROVIDER`, `2026-12-15T09:33:36.830166Z` (`innings=[]`) | `sc:unavail:6aca3ad9...` (`UNAVAILABLE_UNSUPPORTED`, `next=2026-12-15T15:33:34Z`) | `1a157d1e` -> **`AVAILABLE`** (2 innings), checkpoint `OK` | **DO NOT COPY/OVERWRITE.** Preserve `1a157d1e` `AVAILABLE` & `sc:unavail:1a157d1e` (`OK`); retain `6aca3ad9` row & checkpoint in place. |

No secondary `cricket_scorecards` row is converted to `AVAILABLE` and zero retry metadata is discarded (`CricketScorecardService.getScorecard(secondaryId)` resolves canonically to the primary's `AVAILABLE` scorecard cleanly!).

---

## 6. Audit of the 4 Already-Superseded Groups (`GRP-019`, `GRP-024`, `GRP-080`, `GRP-084`)

All `4` groups have an existing `HIGHLIGHTLY` row in `cricket_provider_mappings` whose `internal_id` points directly to the `BIGBALLS` primary ID (`pmByInt` on secondaries = `0`; `pmByInt` on primaries = `2`):

1. **Chain, Cycle & Visibility Integrity:**
   - Every chain is strictly **1-hop** (`12c37060 -> 4f1ae1a2`, `5e5d4b82 -> b5c71e5b`, `090d1987 -> eab1dc88`, `22b3a17a -> a8f9fa0f`), acyclic, and targets an existing primary (`is_superseded = false`).
   - Direct SQL check mirroring `CricketMatchRepositoryImpl.queryMatches()` (`NOT EXISTS (SELECT 1 FROM cricket_provider_mappings pm WHERE pm.provider = m.provider AND pm.provider_id = m.provider_id AND pm.internal_id <> m.id)`) confirmed all `4` primaries are visible and all `4` secondaries are hidden (`0` read-model duplicate leaks).
2. **Stored Evidence Audit (`cricket_provider_mappings.evidence`):**
   - Existing JSON contains `{"reason": "compatible_t20_with_placeholder_series", "canonicalId": "<primaryId>", "classification": "CONFIRMED_DUPLICATE", "linkedFromMatchId": "<secondaryId>"}` (`confidence = 0.88`).
   - It **lacks** `"lifecyclePolicy": "SUPERSEDED_CANONICAL_LINK"` and `"linkMode"` (added later in Phase 4.1 `linkProviderMappingToCanonical()` lines 831–843), though `resolveCanonicalMatchId()` and SQL read queries do not inspect the `evidence` JSON keys.
3. **Repeat `reconcileStoredMatches()` & `linkProviderMappingToCanonical()` Idempotency:**
   - `reconcileStoredMatches()` checks `isSupersededCandidate(b)` at line 576 (`resolveCanonicalMatchId(candidate).isPresent()`) and immediately skips all `4` secondaries — **100% idempotent** and never overwrites provider IDs or terminal statuses (`COMPLETED` preserved on `GRP-019`/`GRP-024`, `SCHEDULED` on `GRP-080`/`GRP-084`).
   - Side effect of skipping: `reconcileStoredMatches()` **never applied metadata enrichments** to `GRP-080` (`eab1dc88` still has `series='T20I Cricket'`, `format='T20I'` on `DOMESTIC` scope instead of `"PM Cup Women's National"` / `'T20'`), `GRP-084` (`a8f9fa0f` still has `series='T20I Cricket'`, `format='T20I'` on `FRANCHISE` scope instead of `'International League T20'` / `'T20'`), `GRP-019` (`4f1ae1a2` still has `category='UNKNOWN'`, `raw_format=NULL`, `score.result=NULL` instead of `'MENS'` / `'T20'` / `'Maldives won by 118 runs'`), and `GRP-024` (`b5c71e5b` still has `raw_format=NULL`, `score.result=NULL` instead of `'T20'` / `'Nepal A won by 27 runs'`).
   - Calling `linkProviderMappingToCanonical()` directly is idempotent via `findByProviderAndProviderId()` (preserves `created_at` and updates `evidence`/`updated_at` in place).

---

## 7. Full Dependency Preservation Matrix

Verified against all `14` foreign-key constraints on `cricket_*` tables in `information_schema` and full text/checkpoint scans:

| Dependency / Table / Reference | FK Constraint & Rules (`information_schema`) | Batch 1 Count (Prim / Sec) | Current Owner | Proposed Owner After Safe Execution | Conflict / Deletion Policy | Reversibility & Read-Model Impact |
|---|---|---:|---|---|---|---|
| `cricket_matches` (rows & IDs) | PK `id`; `uq_cricket_match_provider_provider_id (provider, provider_id)` | `25` P / `36` S | Each row owns itself | **Unchanged** (zero rows deleted; metadata enriched non-destructively on `P` where safe) | Never overwrite `provider`/`provider_id`; never replace `scorecard_available=true`; preserve `COMPLETED` status | 100% reversible via saved pre-update column snapshot; `resolveCanonicalEntity` redirects `/matches/{secId}` -> `primaryId` |
| `cricket_provider_mappings` | PK `(provider, provider_id)`; FK `internal_id -> cricket_matches(id) ON DELETE CASCADE` | `40` P / `34` S (+`4` already on P) | `34` rows currently point to `32` non-superseded secondaries | Re-point all `34` rows' `internal_id` to their group primary (`17` immediate in `14` groups + `17` gated in `7` `HIGHLIGHTLY`-primary groups) | Update existing PK row in place with `"lifecyclePolicy": "SUPERSEDED_CANONICAL_LINK"`; zero deletes | 100% reversible (restore `internal_id`, `confidence`, `evidence`, `updated_at`); hides all reconciled secondaries in `queryMatches` |
| `cricket_live_state` | PK `(match_id, innings_id)`; `runs INT NOT NULL`, `wickets INT NOT NULL`; FK `ON DELETE CASCADE` | `18` P / `8` S | `2` rows each on `12c37060`, `5e5d4b82`, `280fbcca`, `cfb746df` | **Copy `4` clean rows** (`GRP-027` `280fbcca` -> `76c7333a`, `GRP-029` `cfb746df` -> `51b7c018`); **skip `4` unsafe rows** (`GRP-019`, `GRP-024`) | Copy via `INSERT` to primary while keeping secondary rows intact; block coerced `wickets=0` / inverted rows | 100% reversible (`DELETE` only the `4` copied rows on `76c7333a` & `51b7c018`); `GET /matches/{id}` immediately serves `live_state` for `GRP-027` & `GRP-029` |
| `cricket_scorecards` | PK `match_id`; FK `ON DELETE CASCADE` | `7` P / `7` S (`UNAVAILABLE_ON_PROVIDER`) | Each secondary owns its own row | **Retain in place** on secondaries | All `7` primaries already have scorecards (`4` `AVAILABLE`, `3` `UNAVAILABLE_ON_PROVIDER`); never overwrite | Zero mutation -> no rollback needed; `CricketScorecardService` resolves via `resolveCanonicalMatchId` to primary |
| `cricket_discrepancies` (direct `match_id` FK) | FK `match_id -> cricket_matches(id) ON DELETE CASCADE` | `8` P / `5` S (`280fbcca` 1, `cfb746df` 1, `9fbd9317` 1, `31f8435a` 1, `e3908338` 1) | Secondary rows | **Retain in place** (optional future audit copy; NOT exposed via public GET endpoints) | No conflict; secondary `cricket_matches` rows stay in DB (`CASCADE` never fires) | Zero mutation -> zero data loss; audit provenance stays intact on exact source match ID |
| `cricket_discrepancies` (string refs in `details.candidateInternalIds`) | `match_id IS NULL`, `field = 'mapping'`, `NO_MERGE_ON_AMBIGUITY` | `89` rows | Immutable ambiguity audit log | **Retain untouched** | Append-only historical conflict log referencing UUIDs inside JSONB `details` | Zero mutation; UUIDs remain valid since secondary `cricket_matches` rows are retained |
| `cricket_discovery_checkpoints` | PK `checkpoint_key` (no FK) | `5` P / `6` S (`5` `sc:unavail:*`, `1` `stale:match:9fbd9317`) | Keyed by `match_id` string | **Retain in place** (`GRP-026` would need `sc:unavail:18d4789d` seeded if unblocked cleanly) | Secondary `cricket_matches` rows stay; `stale:match:9fbd9317` belongs to a `COMPLETED` row so stale-match sweep skips it | Zero mutation -> completely preserved |
| `cricket_highlights` | FK `match_id -> cricket_matches(id) ON DELETE SET NULL` | `0` P / `0` S | None | None | Verified `0` rows in Batch 1 (all `6` DB highlights belong to non-Batch-1 matches) | N/A |
| `cricket_players` / `cricket_player_provider_mappings` | FK `team_id -> cricket_teams(id) ON DELETE SET NULL` | `0` direct match FKs (`1` row total DB-wide) | `team_id = NULL` (`BIGBALLS` player) | Untouched | No FK to `cricket_matches` | N/A |
| `cricket_teams` / `cricket_team_aliases` / `cricket_team_provider_mappings` | `away_team_id`/`home_team_id -> cricket_teams(id) ON DELETE RESTRICT` | `0` orphan teams across all `61` rows | Canonical `cricket_teams` IDs | Untouched (`100%` `RESTRICT` satisfied; `home`/`away` swaps already reconciled via sorted canonical pair) | Never mutate `home_team_id`/`away_team_id` when homeScore/awayScore align to current row ordering | N/A |
| `cricket_series` / `cricket_series_provider_mappings` / `cricket_standings` | FK `series_id -> cricket_series(id) ON DELETE SET NULL`; `standings` keyed by `(league_id, season)` | `0` orphan series across `61` rows (`1` row in `standings`, unrelated league `54638607`) | `cricket_series` IDs (`hl-*`, `2b00f4ed...`) | Primaries `76c7333a` & `51b7c018` gain `series_id` (`hl-54510612`, `hl-54731742`) | Verify referenced `series_id` exists in `cricket_series` before enriching primary | 100% reversible by restoring `series_id = NULL` on `76c7333a` & `51b7c018` |

---

## 8. Exact Batch 1 Preconditions & Assertions (Ready for Future Authorized Execution)

Before any authorized write begins on the safe Batch 1 subset (`14` newly reconcilable `BIGBALLS`-primary groups = `17` mappings, `2` metadata/live-state enrichments + optional `4` superseded metadata updates), the transaction must run **with Cricket scheduler & background refresh disabled** and verify ALL optimistic preconditions inside a single database transaction (`BEGIN; ... COMMIT;`):

1. **Snapshot Optimism Check (Pre-Run Assertions):**
   - Assert every primary and secondary UUID in the authorized subset still exists in `cricket_matches`.
   - Assert none of the `17` `cricket_provider_mappings` rows in the `14` newly reconcilable groups have been re-pointed away (`internal_id = expected_secondary_id`).
   - Assert none of the `14` primaries have gained `cricket_live_state` rows unexpectedly when copying `GRP-027` (`76c7333a`) and `GRP-029` (`51b7c018`) (`SELECT count(*) FROM cricket_live_state WHERE match_id IN ('76c7333a-...', '51b7c018-...') = 0`).
   - Assert `series_id` targets (`'hl-54510612'`, `'hl-54731742'`) still exist in `cricket_series`.
2. **Pre-Execution Snapshot Backup Table / Export:**
   - Capture an exact read-only JSON/SQL backup of the affected `cricket_provider_mappings` (`17` + `4` superseded rows), `cricket_matches` metadata rows (`6` enriched primaries), and `cricket_live_state` (`4` copied rows).
3. **Post-Write In-Transaction Assertions (Before `COMMIT`):**
   - Zero `cricket_matches` rows deleted (`SELECT count(*) FROM cricket_matches` unchanged = `784`).
   - All `17` mappings in the `14` groups now point to their exact `primary_id`; zero cycles (`NOT EXISTS` self-joins or `pm.internal_id IN (sec_ids)`).
   - `queryMatches()` duplicate exclusion predicate returns `0` secondary rows from the `14` + `4` groups (`18` primaries visible, `19` secondaries excluded).
   - Zero `cricket_scorecards` modified (`UNAVAILABLE_ON_PROVIDER` never promoted to `AVAILABLE`; `AVAILABLE` count on `4f1ae1a2`, `76c7333a`, `51b7c018`, `1a157d1e` unchanged).
   - Zero `cricket_live_state` rows with coerced `wickets = 0` copied (`76c7333a` & `51b7c018` have `wickets` IN `{3,4,8,9}`).
   - After `COMMIT`: clear Spring Boot `CricketCacheService` (`invalidateMatchRelated(null)`) if JVM is running so cached read snapshots refresh immediately.

---

## 9. Exact Batch 1 Rollback Design (Do NOT Execute)

Every change in the safe/conditional `18`-group execution is **100% reversible without data loss** because zero `cricket_matches` rows, zero secondary `cricket_scorecards`, zero `cricket_discrepancies`, and zero `cricket_discovery_checkpoints` are deleted. Original `cricket_live_state` rows remain untouched on secondaries `280fbcca` and `cfb746df`, so rolling back simply deletes the `4` copied rows on `76c7333a` and `51b7c018`.

### Rollback SQL Template (Safe Immediate Subset: `14` Newly Reconcilable Groups + `4` Superseded Metadata Groups)

```sql
-- DO NOT EXECUTE DURING READ-ONLY PHASE 4.2.1.
-- Exact transactional rollback for authorized execution of the 18 safe/conditional Batch 1 groups.
-- Note: Only touches rows still matching Batch 1 canonical primary IDs as an optimism guard.
BEGIN;

-- 1. Remove the 4 copied cricket_live_state rows from GRP-027 & GRP-029 primaries
--    (Originals remain intact on 280fbcca and cfb746df)
DELETE FROM cricket_live_state
WHERE (match_id, innings_id, provider) IN (
  ('76c7333a-f310-4ea2-9458-fab55a8ed96e', 'home', 'HIGHLIGHTLY'),
  ('76c7333a-f310-4ea2-9458-fab55a8ed96e', 'away', 'HIGHLIGHTLY'),
  ('51b7c018-d26c-40de-9128-3d8edc70acad', 'home', 'HIGHLIGHTLY'),
  ('51b7c018-d26c-40de-9128-3d8edc70acad', 'away', 'HIGHLIGHTLY')
)
AND updated_at IN (
  '2026-12-15T06:16:20.651212+00:00'::timestamptz,
  '2026-12-15T06:16:20.306958+00:00'::timestamptz
); -- tighten to exact copied timestamp in runbook

-- 2. Restore original cricket_provider_mappings owners, confidence, evidence & updated_at
--    for all 17 mappings in the 14 newly reconcilable groups (12 READY + GRP-027 + GRP-029)
WITH orig_mappings(provider, provider_id, orig_internal_id, expected_prim_id, orig_conf, orig_ev, orig_upd) AS (
  VALUES
    -- 12 READY groups (13 mappings)
    ('BIGBALLS', 'dee9c2c7-c059-4f8d-b1cb-d2399179538d', '6aca3ad9-243c-4480-bc86-165f1c99be12', '1a157d1e-1537-4175-a40c-108b01591983', 1.0::double precision, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:43.621287+00:00'::timestamptz),
    ('BIGBALLS', '7a2f7f67-f90e-433b-96e4-93438b7ff656', '35143a0d-d3a1-4de7-b103-73bd8abbaf4d', '901c72e7-403e-4a58-85cb-1d1038774c5d', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:30.483237+00:00'::timestamptz),
    ('BIGBALLS', '97a303d0-8d45-4d66-b7bf-8ab4fa6b13dd', '869632a1-6de6-4724-ab07-d9d23998dd3b', '4023d042-6b52-44eb-95b6-71207d36e75d', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:30.112679+00:00'::timestamptz),
    ('BIGBALLS', '70a3d029-086a-43df-9e06-27fc1fb6dcee', 'fea31602-ff36-4b66-8439-8167fd9abc4e', '0292a5a3-8d21-4854-916f-555dcd9e5658', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:26.760973+00:00'::timestamptz),
    ('BIGBALLS', '00aa2aba-fe6e-42d9-86d3-ae0fa8e49d46', '9fbd9317-73c0-4e70-adeb-163f88641262', 'e602a0e7-9d7c-40bf-8e56-628c06e5fdc5', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:34.785828+00:00'::timestamptz),
    ('BIGBALLS', 'f2480aca-7c1f-4d38-84c3-0c762abd3cc4', '8998db0c-6d22-4a38-b0ef-c4a1c9605631', '4244b60e-1c1f-48e2-b467-2796c91021a9', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:34.5677+00:00'::timestamptz),
    ('BIGBALLS', '9aa02267-9577-4a1f-a3ae-c03474dc5e84', '226829de-7af6-4762-8b29-79d2bcb61949', 'b82882f4-5275-4b59-bc9a-3b5d51053909', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:34.488154+00:00'::timestamptz),
    ('BIGBALLS', '28c09464-8eb6-48d6-8e4a-15bca9eb0ef9', '82abe682-e950-4752-a516-9b2dd65fd09e', 'b82882f4-5275-4b59-bc9a-3b5d51053909', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-15T08:31:00.934259+00:00'::timestamptz),
    ('BIGBALLS', '2eb68038-0054-416a-8b1c-fd36ffb4fddf', 'f2fec5cd-f9fd-4056-9881-9143c357400f', '57708f47-6542-441c-93fd-1568b640752b', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:34.247649+00:00'::timestamptz),
    ('BIGBALLS', '8ae08c93-4e9b-4426-9dcb-61cf3eabe779', 'a38220f3-b252-4988-b13c-0b5168343860', 'f341536c-c768-4db3-95a9-49e8d150e727', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:45.791351+00:00'::timestamptz),
    ('BIGBALLS', 'b426769a-f339-4a07-bd34-41893f958aa9', '8366245f-6a3a-49ff-9c29-ffdad9551dab', '1874959b-5835-417e-84ab-67401809534c', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-15T06:11:38.126433+00:00'::timestamptz),
    ('BIGBALLS', 'b3402d36-7f29-491d-90a8-e8c082567637', '76107c2f-2a93-4cbe-ac33-bd6377b153cb', '1a994073-7727-4771-9fd0-3898b4db343e', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-15T06:11:37.960056+00:00'::timestamptz),
    ('BIGBALLS', 'ea32bc52-bb8e-4e44-bcfc-c614da8ade3d', 'd7e5f2a8-fc5e-44e5-92dc-22c788d06920', 'dd0fce6b-a193-4047-8ef3-d97b6b9fe343', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-16T09:05:25.626476+00:00'::timestamptz),
    -- GRP-027 & GRP-029 (4 mappings total: 2 BIGBALLS + 2 HIGHLIGHTLY)
    ('BIGBALLS', '0315ee77-1922-4036-82c6-885c2fa1bccb', '280fbcca-3b27-46b7-8921-c15864c91a34', '76c7333a-f310-4ea2-9458-fab55a8ed96e', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:44.247041+00:00'::timestamptz),
    ('HIGHLIGHTLY', '54511592', '280fbcca-3b27-46b7-8921-c15864c91a34', '76c7333a-f310-4ea2-9458-fab55a8ed96e', 0.95, '{"reason":"single_cross_provider_candidate","formatPolicy":"exact","seriesAgreement":"STRONG_MATCH","timeDeltaSeconds":0,"candidateInternalId":"280fbcca-3b27-46b7-8921-c15864c91a34","canonicalTeamsMatched":true}'::jsonb, '2026-12-15T06:16:20.659507+00:00'::timestamptz),
    ('BIGBALLS', '804022e1-57cc-4337-bf00-445604eb101a', 'cfb746df-4a12-4081-a5c4-1820f1e6836e', '51b7c018-d26c-40de-9128-3d8edc70acad', 1.0, '{"reason":"no_matching_candidate","candidateCount":0}'::jsonb, '2026-12-14T16:37:43.804108+00:00'::timestamptz),
    ('HIGHLIGHTLY', '54731847', 'cfb746df-4a12-4081-a5c4-1820f1e6836e', '51b7c018-d26c-40de-9128-3d8edc70acad', 0.82, '{"reason":"single_cross_provider_candidate","formatPolicy":"unknown_with_strong_evidence","seriesAgreement":"STRONG_MATCH","timeDeltaSeconds":0,"candidateInternalId":"cfb746df-4a12-4081-a5c4-1820f1e6836e","canonicalTeamsMatched":true}'::jsonb, '2026-12-15T06:16:20.318024+00:00'::timestamptz)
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

-- 3. Restore original cricket_matches metadata on any enriched primaries
UPDATE cricket_matches SET
  series = 'T20I Cricket', series_id = NULL, venue = NULL, format = 'T20I', raw_format = NULL,
  updated_at = '2026-12-16T13:25:36.190011+00:00'::timestamptz
WHERE id = '76c7333a-f310-4ea2-9458-fab55a8ed96e';

UPDATE cricket_matches SET
  series = 'T20I Cricket', series_id = NULL, venue = NULL, format = 'T20I', raw_format = NULL,
  updated_at = '2026-12-15T09:33:35.004049+00:00'::timestamptz
WHERE id = '51b7c018-d26c-40de-9128-3d8edc70acad';

-- If optional metadata/result enrichments were applied to GRP-019/024/080/084, restore:
UPDATE cricket_matches SET
  category = 'UNKNOWN', raw_format = NULL,
  score = '{"overs":null,"total":174,"result":null,"wickets":null,"awayScore":174,"homeScore":56}',
  updated_at = '2026-12-15T06:42:29.324919+00:00'::timestamptz
WHERE id = '4f1ae1a2-5215-4ca6-967b-861534dc248a';

UPDATE cricket_matches SET
  raw_format = NULL,
  score = '{"overs":null,"total":118,"result":null,"wickets":null,"awayScore":91,"homeScore":118}',
  updated_at = '2026-12-15T06:42:32.362831+00:00'::timestamptz
WHERE id = 'b5c71e5b-fbf5-421e-b694-b816270ed778';

UPDATE cricket_matches SET
  series = 'T20I Cricket', format = 'T20I',
  updated_at = '2026-12-16T14:15:48.740403+00:00'::timestamptz
WHERE id = 'eab1dc88-b453-49a3-84e5-56d404fd1d83';

UPDATE cricket_matches SET
  series = 'T20I Cricket', format = 'T20I',
  updated_at = '2026-12-16T13:25:36.190011+00:00'::timestamptz
WHERE id = 'a8f9fa0f-d121-4088-97e5-1a19bc987b5f';

COMMIT;
```

**Reversibility Gap Assessment:** Zero schema-level irreversibility gaps for Batch 1 (`18` safe/conditional groups). Note: step 1's `DELETE FROM cricket_live_state` guard should use the exact timestamp recorded during forward copy so a rollback never deletes a fresher row subsequently written by live Highlightly polling; and if optional `evidence` JSON tag edits are made to the `4` already-superseded mappings (`GRP-019`, `GRP-024`, `GRP-080`, `GRP-084`), restoring their `2026-12-15` / `2026-12-16` JSON payloads is likewise trivial.

---

## 10. Concurrency, Locking & Runtime Execution Analysis

1. **Atomicity & Transaction Boundaries:**
   - `CricketProviderMappingService.reconcileStoredMatches()` (line 467) runs in a single `@Transactional` boundary, which preserves atomic rollback on mid-batch DB failures, **but** `reconcileStoredMatches()` only merges 1-to-1 cross-provider `CONFIRMED_DUPLICATE` pairs (`lines 583–598` skip same-provider duplicates and reject `hasSibling == true`), so it will **not** perform the `21` newly reconcilable Batch 1 merges as written.
   - Any authorized Batch 1 execution (whether bounded SQL script or a curated Java reconciliation task) must wrap its operations in a single ACID transaction (`SERIALIZABLE` or explicit pre-condition `UPDATE ... WHERE internal_id = expected_old_id`) so any mid-batch assertion failure rolls back cleanly without partial split-brain state.
2. **Concurrent Ingestion Race Conditions (Live App + Batch Execution):**
   - `CricketMatchRefreshService.upsertBigBallsMatch()` (L1482–1506) and `upsertHighlightlyMatch()` (L1683–1709) do **not** wrap the full read-plan-save-record flow in `@Transactional` and have zero pessimistic locks (`@Lock`/`FOR UPDATE`): `planResolution()` commits/returns before `matchRepository.saveAndFlush()`, and `recordMapping()` commits separately afterward.
   - `CricketSchedulerLeaseService` coordinates periodic ticks (`adaptive-refresh` lease table), **not** HTTP-triggered background refreshes (`triggerMatchListRefresh` / `triggerScorecardRefreshIfDue`).
   - **Mitigation:** Execute authorized reconciliation **only with Spring Boot / scheduler stopped** (or after acquiring `adaptive-refresh` lease and draining active executor tasks), then invalidate `CricketCacheService` caches before serving traffic.
3. **CRITICAL Runtime Bug on `HIGHLIGHTLY`-Primary Groups (`GRP-026`, `GRP-059`, `GRP-081`, `GRP-088`, `GRP-089`, `GRP-090`, `GRP-091`):**
   - Look at `CricketMatchRefreshService.applyBigBallsMatch()` (lines 1518–1525):
     ```java
     boolean sameProviderAlias = CricketProvider.BIGBALLS.name().equalsIgnoreCase(entity.getProvider())
             && entity.getProviderId() != null && !entity.getProviderId().isBlank()
             && !java.util.Objects.equals(entity.getProviderId(), dto.id());
     if (!sameProviderAlias) {
         entity.setProvider(CricketProvider.BIGBALLS.name());
         entity.setProviderId(dto.id());
     }
     ```
   - When `entity` is a `HIGHLIGHTLY`-primary canonical row (`entity.provider = 'HIGHLIGHTLY'`) and its BigBalls duplicates stay in `cricket_matches`, fetching any mapped BigBalls match ID evaluates `sameProviderAlias = false` and overwrites `(entity.provider, entity.provider_id)` to `(BIGBALLS, dto.id)`. Calling `matchRepository.flush()` throws `DataIntegrityViolationException` against `uq_cricket_match_provider_provider_id` because the retained secondary row still holds `(BIGBALLS, dto.id)`!
   - By contrast, `applyHighlightlyMatch()` (lines 1719–1722) checks `if (entity.getProvider() == null || entity.getProviderId() == null)` — so `BIGBALLS`-primary rows mapped to `HIGHLIGHTLY` IDs (`GRP-027`, `GRP-029`, etc.) never collide on `uq_cricket_match_provider_provider_id`!
   - Additionally, if `applyBigBallsMatch()` ran against `GRP-026` (`18d4789d`) or `GRP-059` (`f14ef725`), `applyAuthoritativeScore()` (line 1862) would overwrite Highlightly's `result` & `wickets` text with BigBalls' `null` `result`/`wickets`.
4. **Mapping Primary Key & Uniqueness Safety:**
   - Re-pointing uses `UPDATE cricket_provider_mappings SET internal_id = <primary>` keyed on PK `(provider, provider_id)`. No duplicate PK inserts can occur; FK `fk_cricket_provider_mappings_internal_id` is always satisfied because every `<primary>` already exists in `cricket_matches`.

---

## 11. Per-Group & Overall Readiness Classification

| Group | Primary (Provider) | Secondaries | Mappings Affected | Classification | Concise Rationale / Conditions |
|---|---|---:|---:|---|---|
| **GRP-019** | `4f1ae1a2` (BIGBALLS) | `12c37060` (HL) | `0` (already linked) | **READY WITH CONDITIONS** | Mapping already active & hidden. Condition: block raw transfer of `12c37060` `live_state` (inverted slots + coerced `56/0` vs scorecard `56/10`); optionally enrich `category='MENS'`, `score.result`, `raw_format`, and `lifecyclePolicy`. |
| **GRP-024** | `b5c71e5b` (BIGBALLS) | `5e5d4b82` (HL) | `0` (already linked) | **READY WITH CONDITIONS** | Mapping already active & hidden. Condition: block raw transfer of `5e5d4b82` `live_state` (inverted + coerced `wickets=0` on both innings); optionally enrich `score.result`, `raw_format`, `lifecyclePolicy`. |
| **GRP-026** | `18d4789d` (HIGHLIGHTLY) | `c4379e58`, `e72463f5` (BB) | `2` | **NOT READY** | **Blocked:** `HIGHLIGHTLY` primary + retained `BIGBALLS` rows crash on `uq_cricket_match_provider_provider_id` in `applyBigBallsMatch()` L1518–1525 on next BB fetch, plus risk of `applyAuthoritativeScore()` overwriting `'IND-WMN U19 won by 99 runs'` & extra BB scorecard retries. |
| **GRP-027** | `76c7333a` (BIGBALLS) | `280fbcca` (BB+HL) | **`2`** (`BB`+`HL`) | **READY WITH CONDITIONS** | Re-point **both** mappings (`BIGBALLS` + `HIGHLIGHTLY`); enrich `series`/`series_id`/`venue`/`format='T20'`/`raw_format='T20'`; copy `2` clean `live_state` rows (`142/4`, `140/9`); keep P's `AVAILABLE` scorecard untouched. |
| **GRP-029** | `51b7c018` (BIGBALLS) | `cfb746df` (BB+HL) | **`2`** (`BB`+`HL`) | **READY WITH CONDITIONS** | Re-point **both** mappings (`BIGBALLS` + `HIGHLIGHTLY`); enrich `series`/`series_id`/`venue`/`raw_format='T20'` (keep `format='T20I'`); copy `2` clean `live_state` rows (`124/8`, `131/3`); keep P's `AVAILABLE` scorecard untouched. |
| **GRP-030** | `1a157d1e` (BIGBALLS) | `6aca3ad9` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge; P already holds `AVAILABLE` scorecard, `2` `live_state` rows, and ILT20 metadata; keep S's `UNAVAILABLE_ON_PROVIDER` & `sc:unavail` untouched. |
| **GRP-033** | `901c72e7` (BIGBALLS) | `35143a0d` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge; zero secondary dependencies; P already holds Highlightly mapping & `live_state`. |
| **GRP-037** | `4023d042` (BIGBALLS) | `869632a1` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge; zero secondary dependencies; P already holds Highlightly mapping & `live_state`. |
| **GRP-046** | `0292a5a3` (BIGBALLS) | `fea31602` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge; zero secondary dependencies; P already holds Highlightly mapping & `live_state`. |
| **GRP-053** | `e602a0e7` (BIGBALLS) | `9fbd9317` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge; retain S's `status` discrepancy & `stale:match:9fbd9317` checkpoint in place (`COMPLETED` skips stale sweep). |
| **GRP-057** | `4244b60e` (BIGBALLS) | `8998db0c` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge; zero secondary dependencies; P already holds Highlightly mapping & `live_state`. |
| **GRP-058** | `b82882f4` (BIGBALLS) | `226829de`, `82abe682` (BB) | `2` | **READY** | Clean 3-way `BIGBALLS` same-provider merge; zero secondary dependencies; P already holds Big Bash League metadata & `live_state`. |
| **GRP-059** | `f14ef725` (HIGHLIGHTLY) | `31f8435a`, `e3908338` (BB) | `2` | **NOT READY** | **Blocked:** `HIGHLIGHTLY` primary + retained `BIGBALLS` rows crash on `uq_cricket_match_provider_provider_id` in `applyBigBallsMatch()` L1518–1525 + risk of score/result overwrite. |
| **GRP-060** | `57708f47` (BIGBALLS) | `f2fec5cd` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge; zero secondary dependencies; P already holds Highlightly mapping & `live_state`. |
| **GRP-077** | `f341536c` (BIGBALLS) | `a38220f3` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge (`SCHEDULED` `2026-12-16T13:00Z`); `sameProviderAlias=true` protects live updates. |
| **GRP-080** | `eab1dc88` (BIGBALLS) | `090d1987` (HL) | `0` (already linked) | **READY WITH CONDITIONS** | Mapping already active (`SCHEDULED` `2026-12-17`). Condition: enrich generic `series='T20I Cricket'` & `format='T20I'` -> `"PM Cup Women's National"` / `'T20'` + `lifecyclePolicy`. |
| **GRP-081** | `80f34946` (HIGHLIGHTLY) | `4fb9d1ea`, `edb4f28b` (BB) | `2` | **NOT READY** | **Blocked (`SCHEDULED` `2026-12-17T08:00Z`):** Active South Africa vs England Test will trigger `applyBigBallsMatch()` L1518–1525 `uq_cricket_match_provider_provider_id` crash on next BB fetch! |
| **GRP-082** | `1874959b` (BIGBALLS) | `8366245f` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge (`SCHEDULED` `2026-12-17T08:15Z`); P holds BBL metadata & Highlightly mapping. |
| **GRP-083** | `1a994073` (BIGBALLS) | `76107c2f` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge (`SCHEDULED` `2026-12-17T13:00Z`); P holds series/venue & Highlightly mapping. |
| **GRP-084** | `a8f9fa0f` (BIGBALLS) | `22b3a17a` (HL) | `0` (already linked) | **READY WITH CONDITIONS** | Mapping already active (`SCHEDULED` `2026-12-17`). Condition: enrich `series='T20I Cricket'` & `format='T20I'` -> `'International League T20'` / `'T20'` + `lifecyclePolicy`. |
| **GRP-086** | `dd0fce6b` (BIGBALLS) | `d7e5f2a8` (BB) | `1` | **READY** | Clean `BIGBALLS` same-provider merge (`SCHEDULED` `2026-12-18T03:30Z`); zero secondary dependencies. |
| **GRP-088** | `6fd60a5c` (HIGHLIGHTLY) | `4846ed26`, `c070a697`, `da94f52a` (BB) | `3` | **NOT READY** | **Blocked (`SCHEDULED` `2026-12-19` Vijay Hazare Trophy):** `HIGHLIGHTLY` primary + `3` retained `BIGBALLS` rows crash in `applyBigBallsMatch()` L1518–1525 on next BB fetch! |
| **GRP-089** | `24986fbb` (HIGHLIGHTLY) | `ab48ea9a`, `feeb1124` (BB) | `2` | **NOT READY** | **Blocked (`SCHEDULED` `2026-12-19` Vijay Hazare Trophy):** `HIGHLIGHTLY` primary + `2` retained `BIGBALLS` rows crash in `applyBigBallsMatch()` L1518–1525 on next BB fetch! |
| **GRP-090** | `b2a3fdf6` (HIGHLIGHTLY) | `afd3497d`, `c09e9d5b`, `ebcbeb2f` (BB) | `3` | **NOT READY** | **Blocked (`SCHEDULED` `2026-12-19` Vijay Hazare Trophy):** `HIGHLIGHTLY` primary + `3` retained `BIGBALLS` rows crash in `applyBigBallsMatch()` L1518–1525 on next BB fetch! |
| **GRP-091** | `aaa42b0d` (HIGHLIGHTLY) | `3a2cb3a3`, `4ab71513`, `b5e14bb3` (BB) | `3` | **NOT READY** | **Blocked (`SCHEDULED` `2026-12-19` Vijay Hazare Trophy):** `HIGHLIGHTLY` primary + `3` retained `BIGBALLS` rows crash in `applyBigBallsMatch()` L1518–1525 on next BB fetch! |

### Revised Batch Counts
- **`READY` (unconditional):** **`12` groups** (`13` secondaries, `13` mappings).
- **`READY WITH CONDITIONS`:** **`6` groups** (`6` secondaries: `4` mappings to re-point in `GRP-027`/`GRP-029` + `4` clean `live_state` copies + metadata enrichments & `live_state` skip rules on `GRP-019`/`GRP-024`/`GRP-080`/`GRP-084`).
- **Combined Safe Immediate Subset (`READY` + `READY WITH CONDITIONS`):** **`18` groups** (`19` secondaries hidden, `17` mappings re-pointed; or **`14` newly reconcilable groups** excluding the `4` already-superseded metadata-only groups).
- **`NOT READY` (Deferred pending `applyBigBallsMatch` guard):** **`7` groups** (`17` secondaries, `17` mappings — `GRP-026`, `GRP-059`, `GRP-081`, `GRP-088`, `GRP-089`, `GRP-090`, `GRP-091`).

---

## 12. Read-Only Compliance Confirmation

- **Database integrity:** Zero write SQL executed; all queries wrapped in `BEGIN TRANSACTION READ ONLY ... COMMIT;`. All `18` `cricket_*` table counts remain identical (`cricket_matches = 784`, `cricket_provider_mappings = 851`, `cricket_live_state = 202`, `cricket_scorecards = 93`, `cricket_discrepancies = 984`, `cricket_discovery_checkpoints = 79`).
- **Source & infra integrity:** Zero edits to Java/TS/SQL/env/scheduler files, zero provider calls made, zero commits/pushes/deployments, only this report created (`docs/cricket/PHASE4_2_1_EXECUTION_READINESS_REPORT.md`).

---

## 13. Recommended Next Authorization Options

- **Option A (Recommended Immediate Execution — `18` Groups, Zero Code Risk):** Authorize transactional reconciliation on the **`18` safe/conditional groups** (`12` `READY` + `6` `READY WITH CONDITIONS`), leaving the `7` `HIGHLIGHTLY`-primary groups (`GRP-026`, `GRP-059`, `GRP-081`, `GRP-088`–`GRP-091`) deferred until Option B's code fix lands.
- **Option B (Unlock Full `25` Groups Safely):** First authorize a focused Phase 4.1.1 code fix in `CricketMatchRefreshService.applyBigBallsMatch()` (lines 1518–1525) so existing `provider = 'HIGHLIGHTLY'` canonical rows do not overwrite `(provider, provider_id)` when another `cricket_matches` row already owns `(BIGBALLS, dto.id())` (plus protecting Highlightly `result` text from null-result BigBalls overwrites), add a regression test, and *then* authorize all `25` Batch 1 groups.

# Earthpulse Cricket — Phase 3B.5: Execution Report (`33` Approved `DOMESTIC` Corrections)

**Execution Date:** 2026-12-16  
**Approved Scope:** Exactly **33** `HIGH`-confidence `DOMESTIC` transitions from [`PHASE3B4_FINAL_TARGET_SCOPE_AUDIT.md`](file:///home/kuber/earthpulse/EARTHPULSE/docs/cricket/PHASE3B4_FINAL_TARGET_SCOPE_AUDIT.md) (`6` Nepal PM Cup Women's, `5` SA CSA 4-Day Division 1, `22` SA CSA Division 2 T20).  
**Database:** Local PostgreSQL (`127.0.0.1:5433/earthpulse`, `784` total `cricket_matches`).  
**Strict Exclusions Verified:** Zero updates to `BATCH-C` excluded `32` rows (`2` HK All Stars + `30` regional T20), `BATCH-B1` (`3` rows), `MANUAL-GATE` (`12` rows), or Stage 2 (`82` rows). Zero schema migrations, provider requests, scheduler changes, quota changes, or Git commits/pushes.

---

## 1. Transaction & Before/After Count Summary

| Transaction | Records Attempted | Updated | Skipped | Transitions Applied | Post-Tx Scope Breakdown |
|---|---:|---:|---:|---|---|
| `PHASE3B5-TX1` | 25 | **25** | 0 | 6× `INTERNATIONAL/WOMENS -> DOMESTIC/WOMENS`; 19× `INTERNATIONAL/UNKNOWN -> DOMESTIC/UNKNOWN` (`is_india_match=false`) | DOMESTIC=418, INTERNATIONAL=203, FRANCHISE=119, TOURNAMENT_SLOT=34, UNKNOWN=10 |
| `PHASE3B5-TX2` | 8 | **8** | 0 | 3× CSA Div 2 + 5× CSA 4-Day `INTERNATIONAL/UNKNOWN -> DOMESTIC/UNKNOWN` (`is_india_match=false`) | DOMESTIC=426, INTERNATIONAL=195, FRANCHISE=119, TOURNAMENT_SLOT=34, UNKNOWN=10 |

### Database Scope Counts Before vs After Phase 3B.5 (`784` Total Matches)

| Scope | Before Phase 3B.5 | After Phase 3B.5 | Delta |
|---|---:|---:|---:|
| `DOMESTIC` | 393 | **426** | `+33` |
| `INTERNATIONAL` | 228 | **195** | `-33` |
| `FRANCHISE` | 119 | **119** | `0` |
| `TOURNAMENT_SLOT` | 34 | **34** | `0` |
| `UNKNOWN` | 10 | **10** | `0` |
| **TOTAL** | **784** | **784** | **`0`** |

---

## 2. Verification of Protections & Excluded Records

- **Sri Lanka vs India (`7 / 7` preserved):** All `7` fixtures remain `INTERNATIONAL` (`6` `MENS_INTERNATIONAL` + `1` `WOMENS_INTERNATIONAL`).
- **India International & Youth/A Breakdown (`scope = 'INTERNATIONAL'`):** `WOMENS_INTERNATIONAL: 17`, `MENS_INTERNATIONAL: 9`, `YOUTH_U19: 6`, `INDIA_A: 5`.
- **ICC / World Cup Internationals:** **12 / 12** preserved as `INTERNATIONAL`.
- **Remaining 32 `BATCH-C` Exclusions Untouched (`2` HK All Stars + `30` Exhibition T20):** Pre/post `SELECT` comparison confirmed `0` changes (all 32 `updated_at`, `scope`, `category`, `is_india_match` values match byte-for-byte pre-execution state).
- **`BATCH-B1` (3 rows) & `MANUAL-GATE` (12 rows) & Stage 2 (82 rows):** Confirmed 100% untouched.

---

## 3. Complete Per-ID Execution Log (`33 / 33` Updated, `0` Skipped)

| # | Transaction | Match ID | Series | Teams | Old (`scope`/`cat`/`india_cat`/`is_india`) | New (`scope`/`cat`/`india_cat`/`is_india`) | Status |
|---:|---|---|---|---|---|---|---|
| 1 | `PHASE3B5-TX1` | `44f03297-ca71-43b2-bb8f-0df4bfa4891f` | T20I Cricket | Armed Police Force Women vs Koshi Province Women | `INTERNATIONAL` / `WOMENS` / `NULL` / `false` | `DOMESTIC` / `WOMENS` / `NULL` / `false` | **UPDATED** |
| 2 | `PHASE3B5-TX1` | `d84e1aa7-6c34-4879-af83-612a71aabe3b` | T20I Cricket | Bagmati Province Women vs Tribhuwan Army Club Women | `INTERNATIONAL` / `WOMENS` / `NULL` / `false` | `DOMESTIC` / `WOMENS` / `NULL` / `false` | **UPDATED** |
| 3 | `PHASE3B5-TX1` | `b733898e-0d94-44ad-91a4-0df1bb68f041` | T20I Cricket | Bagmati Province Women vs Koshi Province Women | `INTERNATIONAL` / `WOMENS` / `NULL` / `false` | `DOMESTIC` / `WOMENS` / `NULL` / `false` | **UPDATED** |
| 4 | `PHASE3B5-TX1` | `925755c8-d583-43f4-84e1-c0b93b94dda7` | T20I Cricket | Karnali Province Women vs Madhesh Province Women | `INTERNATIONAL` / `WOMENS` / `NULL` / `false` | `DOMESTIC` / `WOMENS` / `NULL` / `false` | **UPDATED** |
| 5 | `PHASE3B5-TX1` | `a95f331d-e1c8-4b28-9c40-b9ca89a2cc5a` | T20I Cricket | Gandaki Province Women vs Sudur Paschim Province Women | `INTERNATIONAL` / `WOMENS` / `NULL` / `false` | `DOMESTIC` / `WOMENS` / `NULL` / `false` | **UPDATED** |
| 6 | `PHASE3B5-TX1` | `eab1dc88-b453-49a3-84e5-56d404fd1d83` | T20I Cricket | Armed Police Force Women vs Tribhuwan Army Club Women | `INTERNATIONAL` / `WOMENS` / `NULL` / `false` | `DOMESTIC` / `WOMENS` / `NULL` / `false` | **UPDATED** |
| 7 | `PHASE3B5-TX1` | `5da6899a-721d-4ee9-9814-afbaadfc27de` | T20I Cricket | Northern Cape vs KwaZulu-Natal Inland - Tuskers | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 8 | `PHASE3B5-TX1` | `7df564bb-5e09-4e5d-9d33-023a9a25dd07` | T20I Cricket | Mpumalanga Rhinos vs Limpopo | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 9 | `PHASE3B5-TX1` | `c455c3c5-7a3d-4b23-b2b1-b1b1e196f124` | T20I Cricket | Eastern Storm vs Border | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 10 | `PHASE3B5-TX1` | `17089c20-faec-4e9e-8d7a-e9cc7db8823b` | T20I Cricket | KwaZulu-Natal Inland - Tuskers vs Border | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 11 | `PHASE3B5-TX1` | `26431f3d-6f2b-42d7-ab93-a35dbdd4b7cf` | T20I Cricket | Northern Cape vs Mpumalanga Rhinos | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 12 | `PHASE3B5-TX1` | `80b56f97-4d22-4bc8-86c0-201363890a49` | T20I Cricket | South Western Districts vs Eastern Storm | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 13 | `PHASE3B5-TX1` | `30cfd0c6-0823-40d7-beaa-e63b71104b64` | T20I Cricket | KwaZulu-Natal Inland - Tuskers vs Border | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 14 | `PHASE3B5-TX1` | `4b8be04f-ee27-4491-ae28-c5130ab6f4ce` | T20I Cricket | Northern Cape vs Mpumalanga Rhinos | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 15 | `PHASE3B5-TX1` | `5104937c-b582-4328-8599-68dccdb4e109` | T20I Cricket | Limpopo vs Eastern Storm | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 16 | `PHASE3B5-TX1` | `3a1d1385-c11c-4918-a077-5affc93aa90b` | T20I Cricket | Northern Cape vs Eastern Storm | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 17 | `PHASE3B5-TX1` | `416ff376-9bd9-4c69-b5da-d977f9588aef` | T20I Cricket | Mpumalanga Rhinos vs Limpopo | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 18 | `PHASE3B5-TX1` | `aa5c2969-eb2e-4384-8d57-d04266e10219` | T20I Cricket | South Western Districts vs Border | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 19 | `PHASE3B5-TX1` | `2956eea8-197c-4614-a3f4-676ea97487fa` | T20I Cricket | Northern Cape vs Border | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 20 | `PHASE3B5-TX1` | `64afa64e-41b0-4291-8264-aaafaa32dd0d` | T20I Cricket | South Western Districts vs Limpopo | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 21 | `PHASE3B5-TX1` | `6c6fc2e1-f6f9-48c0-ae2a-a1c5345c11a2` | T20I Cricket | KwaZulu-Natal Inland - Tuskers vs Eastern Storm | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 22 | `PHASE3B5-TX1` | `2cea5104-bcf8-4e20-a527-7b6fbb1807af` | T20I Cricket | South Western Districts vs KwaZulu-Natal Inland - Tuskers | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 23 | `PHASE3B5-TX1` | `6203bdc1-3308-47b1-8e48-4f8ddf5ae295` | T20I Cricket | Mpumalanga Rhinos vs Eastern Storm | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 24 | `PHASE3B5-TX1` | `65dbe04b-c794-4513-bb11-08539131e698` | T20I Cricket | Limpopo vs Border | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 25 | `PHASE3B5-TX1` | `bf4b3a4b-94fd-49e6-a77d-43b04dd3766e` | T20I Cricket | Mpumalanga Rhinos vs Eastern Storm | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 26 | `PHASE3B5-TX2` | `2a9749f6-4a22-43db-82b9-38d3bd2470b8` | T20I Cricket | South Western Districts vs Limpopo | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 27 | `PHASE3B5-TX2` | `9b8bedec-40f7-461b-af86-d5a554ff3022` | T20I Cricket | Mpumalanga Rhinos vs Border | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 28 | `PHASE3B5-TX2` | `c7600466-253e-4e6f-b724-c5b04dd40b71` | T20I Cricket | Northern Cape vs KwaZulu-Natal Inland - Tuskers | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 29 | `PHASE3B5-TX2` | `35ac950f-fc5d-4b77-92e6-b96dfbbe7c2d` | Test Cricket | Lions vs Boland | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 30 | `PHASE3B5-TX2` | `a7f83468-29f7-4210-af02-b75fe73655b3` | Test Cricket | Western Province vs Warriors | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 31 | `PHASE3B5-TX2` | `ec71759f-9301-4670-89eb-12a5ac494d00` | Test Cricket | North West - Eastvaal Renault Dragons vs Knights | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 32 | `PHASE3B5-TX2` | `0c6e628e-5725-42da-9737-a1b1b5654be3` | Test Cricket | Western Province vs Boland | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |
| 33 | `PHASE3B5-TX2` | `943b9393-b295-46d8-a151-5415efe253cb` | Test Cricket | North West - Eastvaal Renault Dragons vs Dolphins | `INTERNATIONAL` / `UNKNOWN` / `NULL` / `false` | `DOMESTIC` / `UNKNOWN` / `NULL` / `false` | **UPDATED** |

---

## 4. Backup Artifacts, Rollback Procedure & Test Verification

- **Pre-change Backup TSV (33 rows + header):** [`phase3b5_batch_c_backup_20261216.tsv`](file:///home/kuber/earthpulse/EARTHPULSE/docs/cricket/backups/phase3b5_batch_c_backup_20261216.tsv)
- **Rollback SQL (atomic `BEGIN ... COMMIT` restoring all 33 IDs):** [`phase3b5_batch_c_rollback_20261216.sql`](file:///home/kuber/earthpulse/EARTHPULSE/docs/cricket/backups/phase3b5_batch_c_rollback_20261216.sql)
- **Transaction Audit JSON:** [`phase3b5_batch_c_audit_20261216.json`](file:///home/kuber/earthpulse/EARTHPULSE/docs/cricket/backups/phase3b5_batch_c_audit_20261216.json)
- **Rollback Command:**
  `psql -h 127.0.0.1 -p 5433 -U earthpulse_admin -d earthpulse -v ON_ERROR_STOP=1 -f docs/cricket/backups/phase3b5_batch_c_rollback_20261216.sql`
- **Regression Tests Executed After Writes (`services/api`):**
  `./mvnw test -Dtest="CricketTeamIdentityServiceTest,CricketPhase3ClassificationAndSearchTest,CricketMatchRelevancePhase2Test,CricketIndiaIntelligencePhase5Test,CricketMatchFilterTest"` -> **21 run, 0 failed, 0 errors, 0 skipped** (`BUILD SUCCESS`).

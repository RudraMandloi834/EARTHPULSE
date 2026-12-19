# EARTHPULSE CRICKET — Phase 4.0: Data Quality & Duplicate Resolution Audit

**Audit Date:** 2026-12-16  
**Scope:** Strictly Read-Only End-to-End Audit (`Big Balls` / `Highlightly` -> Java Adapters -> Ingestion/Reconciliation -> PostgreSQL -> Spring Boot Read APIs -> Next.js Proxy -> Cricket Centre UI)  
**Database Baseline:** Local PostgreSQL (`127.0.0.1:5433/earthpulse`) — **784 `cricket_matches` rows** (Staging: not configured/not accessible; Production Aiven DB: not accessible/not queried).

---

## Executive Summary

While Phase 2–3B significantly improved match relevance ordering, search, and match-level `scope`/`category` accuracy (remediating 115 historical classifications to reach the post-Phase 3B.6 baseline of `DOMESTIC: 426`, `INTERNATIONAL: 195`, `FRANCHISE: 119`, `TOURNAMENT_SLOT: 34`, `UNKNOWN: 10`), the cricket data layer remains materially degraded by **duplicate match proliferation**, **same-provider multi-ID duplication**, **non-destructive reconciliation orphans**, **high-volume missing live/scorecard/player/series metadata**, and **provider-to-DB field truncation**.

### Key Quantitative Findings (Local DB, n = 784 Matches)
- **36.6% of `cricket_matches` are excess duplicates:** **166** same-UTC-date canonical team-pair clusters account for **453 rows** (**287 excess rows**). Even at the **exact same `scheduled_at` instant (`0h` delta)**, there are **149** clusters covering **407 rows** (**258 excess rows**), driven primarily by **90 BigBalls-only duplicate clusters** (`305` `BIGBALLS / BIGBALLS` pairs `<=24h`) and **67 cross-provider unmerged clusters** (`145` `BIGBALLS / HIGHLIGHTLY` pairs `<=24h`). Plus **11 orphaned secondary rows** whose `cricket_provider_mappings` entries were already re-pointed to canonical primary IDs without retiring the secondary row, and **2 split-team U19 duplicates** (`UAE Women U19 vs Sri Lanka Women U19`, `UAE Women U19 vs Bangladesh Women U19`) missed because canonical team entities are split.
- **Team & Series Fragmentation:** `141 / 250` (**56.4%**) `cricket_teams` have `team_scope = UNKNOWN`, `123 / 250` (**49.2%**) have `gender = UNKNOWN`, `186 / 250` (**74.4%**) lack `logo_url` despite **`123` of those teams having valid logo URLs in `cricket_team_provider_mappings`**. Three Titans anomalies (`Titans Women`, `Titans`, `Punjab Titans`) plus three new `"royals"`/`"challengers"` false positives (`Mumbai Royals`, `Mp Malwa Royals`, `Real Challengers Bengaluru`) retain `team_scope = FRANCHISE`. On `cricket_series` (`188` rows), **150 (79.8%)** lack `season`, **141 (75.0%)** lack `format`, **14 series names are duplicated** across providers (`Plunket Shield` ×4, `Big Bash League` ×3, `IPL` ×2), and **484 / 784 (61.7%)** matches still sit under generic format buckets (`ODI Cricket`, `T20I Cricket`, `Test Cricket`).
- **Live, Scorecard & Player Completeness Bottlenecks:**
  - Out of **37 `LIVE` matches**, `35` (**94.6%**) have a score total, **only `12` (32.4%)** have `overs` in `cricket_matches.score`, **`0` (0%)** have `target`/`runRate` in `cricket_matches.score`, and **only `2` of `19` BigBalls `LIVE` matches** have `cricket_live_state` rows (because `CricketAdaptiveScheduler` never schedules `BigBalls.fetchState`, while `Highlightly` exhausts its `80/day` quota every day — `80/80` on `2026-12-14`, `2026-12-15`, and `2026-12-16`).
  - Out of **183 `COMPLETED` matches**, only **`90` (49.2%)** have any row in `cricket_scorecards`, and only **`26` (14.2%)** have `availability = AVAILABLE` (`63` are `UNAVAILABLE_ON_PROVIDER`, including all `42` Highlightly-only completed matches, plus `3` `PENDING`, `1` `UNAVAILABLE`). Among the `26` `AVAILABLE` scorecards, **0/26** have `innings.overs`, `extras`, `fallOfWickets`, or `partnerships`, and **26/26** use generic `Innings 1` / `Innings 2` team labels. Only **`53 / 183` (29.0%)** have `score.result` text.
  - **`cricket_players` holds `1` row** DB-wide; `cricket_highlights` holds `6` rows (`2` matches); `cricket_standings` holds `1` row.
  - **`62 / 560` (11.1%)** `SCHEDULED` fixtures are already past kickoff (`scheduled_at < NOW()`).

---

## 1. Duplicate Match Audit

### 1.1 Duplicate Metrics & Cluster Breakdown

Querying `cricket_matches` (784 rows, excluding `slot*` / `TBA` placeholders from canonical-pair clustering):

| Metric | Count | % / Scope | Notes |
|---|---:|---:|---|
| Pairs within `<=48h` (same canonical team pair) | **475 pairs** | — | `386` at `0h` exact timestamp; `34` `(0h, 12h]`; `33` `(12h, 24h]`; `22` `(24h, 48h]` |
| Pairs within `<=24h` with `BIGBALLS / BIGBALLS` | **308 pairs** (`305` non-TBA, `268` exact `0h`) | — | Same-provider multi-UUID ingestion |
| Pairs within `<=24h` with `BIGBALLS / HIGHLIGHTLY` | **145 pairs** (`118` exact `0h`) | — | Cross-provider unmerged matches |
| Pairs within `<=24h` with `HIGHLIGHTLY / HIGHLIGHTLY` | **3 pairs** | — | Time-offset / date-shift pairs |
| Same-UTC-date duplicate clusters (`>1` row) | **166 clusters** | **453 rows / 287 excess (36.6%)** | Max copies of 1 match = **4 rows** (`99` BB-only, `67` BB+HL) |
| Exact same-`scheduled_at` (`0h`) clusters | **149 clusters** | **407 rows / 258 excess (32.9%)** | `90` BB-only clusters, `59` BB+HL clusters |
| Clusters with conflicting `status` (same UTC date) | **35 clusters** (`30` exact `0h`) | `81` pairs `<=24h` | E.g. `LIVE` vs `SCHEDULED` or `COMPLETED` vs `SCHEDULED` |
| Clusters with conflicting `format` (same UTC date) | **35 clusters** | `47` pairs `<=24h` | E.g. `ODI` vs `T20I`, or `NULL` vs `ODI`/`T20` |
| Cross-provider `scope` conflicts (`<=24h`) | **6 pairs** | — | E.g. `T20I` placeholder vs domestic/franchise |
| Text-matched split-team duplicates (`<=6h`, distinct `team_id`) | **3 pairs** | `6` rows | `2` U19 `Under-19s` vs `U19` splits + `1` slot (`Bc1 vs Ad2` / `Bc2 vs Ad1`) |

### 1.2 Distinguishing Genuine Doubleheaders/Rematches from True Duplicates

- **Genuine Multi-Match Bilateral/Series Rematches (NOT duplicates):** Pairs `>=48h` apart (such as `Sri Lanka vs India` on `2026-12-13`, `12-16`, `12-19`, `12-22`, `12-24`, `12-27`, and `Australia vs New Zealand` / `SA Women vs India Women` across Dec 16, 19, 22, 26, 29) are legitimate distinct fixtures in multi-match series. Note that `SA Women vs India Women` on Dec 19 (`x3`), Dec 22 (`x2`), Dec 26 (`x2`), and Dec 29 (`x2`) are *themselves* duplicated at identical timestamps.
- **Same-Day `00:00 UTC` Placeholder vs Real Kickoff (`IPL` & Bilateral):** In IPL 2026 (`50` BigBalls rows, **0** `series_id`, **0** `format`), the same fixture appears twice on the same UTC date (`diff_h = 14.00h` for `00:00Z` vs `14:00Z` / `10.00h` for `00:00Z` vs `10:00Z`), one often `COMPLETED` and the other `SCHEDULED` (e.g., `05-13`: `Kolkata Knight Riders vs Royal Challengers Bengaluru` `COMPLETED` at `00:00Z` vs `Royal Challengers Bangalore vs Kolkata Knight Riders` `SCHEDULED` at `14:00Z`; `05-10` RCB vs MI; `05-07` LSG vs RCB). `Bangladesh vs South Africa` (`12-13`) shows `00:00Z`, `12:30Z`, and `16:00Z` copies.
- **`24.00h` UTC Date-Shift Duplicates:** Several fixtures differ by exactly `24.00h` with contradictory reversed team orders or identical teams (`Lions Women vs Dolphins Women` `12-20`/`12-21`, `Mali vs Gambia` `12-15`/`12-16`/`12-17`, `Bhutan vs Bahrain` `12-15`/`12-16`, `Canterbury vs Wellington` `Plunket Shield` `12-14 21:30Z` HL `LIVE` vs `12-15 21:30Z` BB `COMPLETED`, `Indonesia vs Cambodia` `12-13`/`12-14` both `COMPLETED`). Multi-day First-Class fixtures vs shifted kickoff stamps need careful per-match inspection (`<=24h` tolerance in `CricketProviderMappingService` only runs up to `6h` for non-TEST).

### 1.3 Root Causes of Duplicate Ingestion & Canonical Mapping Instability

1. **Same-Provider Multi-UUID Ingestion Has No Deduplication Gate (`CricketProviderMappingService.java:220`):**
   - `evaluateCandidate()` starts with `if (!isCrossProviderCandidate(provider, candidate)) return null;`. Consequently, when Big Balls assigns **2 or 3 distinct `provider_id` UUIDs** to the same fixture (e.g., once under generic `"ODI Cricket"`/`"T20I Cricket"` via `/scores` or `/matches`, and again under `"Big Bash League"` or with swapped home/away or date-placeholder `00:00Z`), **each Big Balls UUID spawns a brand-new `cricket_matches` row**.
   - In `reconcileStoredMatches()` (`CricketProviderMappingService.java:426-435`), `if (providerA == providerB)` only calls `conflictService.recordMappingAmbiguity(...)` (creating **`764` `"mapping"` discrepancy rows** — `641` BigBalls, `123` Highlightly) without merging or hiding the redundant rows.
2. **Same-Provider Siblings Block Cross-Provider Merging (`CricketProviderMappingService.java:436-448, 526-528`):**
   - When Big Balls has `>=2` sibling rows (`sameProviderWindowCounts > 0`), `classifyCrossProviderPair()` downgrades the Highlightly sibling to `LIKELY_DUPLICATE` (`"ambiguous_provider_siblings"`), leaving **3-copy and 4-copy clusters permanently unmerged** (e.g., `Punjab vs Delhi`, `Gujarat vs Hyderabad`, `Services vs Hyderabad`, `Puducherry vs Bengal`, `South Africa Women vs India Women`).
3. **Non-Destructive Merge Leaves `11` Orphaned Secondary Rows (`CricketProviderMappingService.java:605-632`):**
   - When `applyConfirmedCrossProviderMergeAndEnrich()` succeeds, `linkProviderMappingToCanonical(secondary, primary.getId(), evaluation)` updates `cricket_provider_mappings.internal_id = primary.id` for `secondary`'s `(provider, provider_id)`, **but leaves `secondary` active in `cricket_matches`** with no `merged_into_id`/`is_canonical` flag or deletion, and with **0** mappings in `cricket_provider_mappings`.
   - Exact verified count: out of **78** dual-mapped `primary` matches (`2` distinct provider mappings in `cricket_provider_mappings`), **11 matches (`cnt_providers = 0`) still have their orphaned secondary row visible in `cricket_matches`**, 4 of which carry contradictory stale `SCHEDULED` status against `COMPLETED`/`ABANDONED` on the primary (`925755c8`/`9982a6e7`, `a95f331d`/`dd55eb8c`, `cba1cc48`/`06b22813`, `47808607`/`408c1344`).
4. **Cross-Provider Guard Rejections on Known Mismatches (`CricketProviderMappingService.java:259-298, 523-525`):**
   - Pairs like `Italy vs Jersey` (`12-20 03:15`: HL `ODI` / `ICC CWC Qualifier` vs BB `T20I` / `T20I Cricket`) and `New Zealand vs Australia` (`12-26 11:30Z` vs `12-25 23:30Z`, `12h` offset) fail `formatConflict` (`523`) or `6h` schedule cutoff (`512`) and remain split.

### 1.4 Representative Duplicate & Conflict Examples

| Match Cluster / Date (UTC) | Row IDs (`cricket_matches`) | Providers & Provider IDs | Conflicting Fields (Status / Format / Series / Score / Venue) |
|---|---|---|---|
| **Sydney Thunder vs Adelaide Strikers**<br>`2026-12-16 08:15` (3 copies) | `fc4c79ec` (BB primary + HL map)<br>`6d433300` (BB)<br>`4e689290` (BB) | BB `70e709c7-...`<br>BB `86b90034-...`<br>BB `e279e7e0-...` | **Status:** `fc4c79ec` stuck `SCHEDULED` despite live score (`109/0`, `9.3 ov`, HL `live_state 223/3(20)`); `6d433300` & `4e689290` are `LIVE` (`total=223, overs=null`).<br>**Format/Series:** `T20 / Big Bash League / Manuka Oval` vs `T20I / T20I Cricket / NULL venue` vs `NULL format / Big Bash League / NULL venue`. |
| **South Africa Women vs India Women**<br>`2026-12-16 08:00` (3 copies) | `ce00f428` (BB)<br>`5ea125b4` (BB)<br>`0a1a5881` (HL) | BB `1aee07a5-...`<br>BB `0e0b9bac-...`<br>HL `54036397` | **Status:** `ce00f428` `LIVE` (`149`), `5ea125b4` `SCHEDULED` (`score=NULL`), `0a1a5881` `LIVE` (`127`, `live_state=127`).<br>**Format/Venue:** BB rows have `format=NULL, venue=NULL`; HL has `format=ODI, venue="Boland Park, Paarl", series_id="hl-54035732"`. |
| **Nepal vs India A**<br>`2026-12-13 04:15` (3 copies) | `a38befdc` (BB)<br>`33b9f665` (BB)<br>`67994a6b` (HL) | 2 BB UUIDs + 1 HL ID | **Status:** Both BB rows still `SCHEDULED` (overdue!) vs HL `POSTPONED`. Same-provider siblings prevented cross-provider status merge. |
| **Puducherry vs Bengal**<br>`2026-12-21` (4 copies) | `38cc0c26`, `e7d931fe`, `cf274c27` (BB)<br>`ceccc389` (HL `03:15`) | 3 BB UUIDs (`03:30`) + HL `54140627` (`03:15`) | **Series/Time:** 3 BB copies under `"ODI Cricket"` (`03:30Z`, no venue) + 1 HL copy under `"Vijay Hazare Trophy"` (`03:15Z`, `series_id`). 15m offset + BB siblings kept all 4 visible. |
| **Jade Jets Women vs Bauhinia Stars Women**<br>`2026-12-13` (Orphaned pair + reverse pair) | Primary `cba1cc48` (HL)<br>Orphan `06b22813` (BB) | Both mapped to `cba1cc48` in `cricket_provider_mappings` | `cba1cc48` is `ABANDONED`; orphaned row `06b22813` (`cnt_providers=0`) remains `SCHEDULED` under `T20I Cricket`. |

Total `cricket_discrepancies` recorded (`984` rows): `mapping` (`641` BB, `123` HL), `score` (`151` BB vs HL), `status` (`39` BB/HL + `30` HL/BB).

---

## 2. Team Identity Audit

### 2.1 `cricket_teams` Summary (`250` Rows)

| Field / Metric | Populated / Valid Count | % of 250 | Gap / Issue |
|---|---:|---:|---|
| `team_scope <> 'UNKNOWN'` | **109 / 250** | **43.6%** | **141 teams (56.4%)** have `team_scope = UNKNOWN` (`103` `UNKNOWN/UNKNOWN/SENIOR`, `29` `UNKNOWN/WOMENS/SENIOR`, `6` `UNKNOWN/WOMENS/U19`, `2` `UNKNOWN/UNKNOWN/A_TEAM`, `1` `EMERGING`) |
| `gender <> 'UNKNOWN'` | **127 / 250** | **50.8%** | **123 teams (49.2%)** have `gender = UNKNOWN` |
| `age_group <> 'UNKNOWN'` | **242 / 250** | **96.8%** | `8` `TOURNAMENT_SLOT` teams have `UNKNOWN` age |
| `short_name` non-empty | **134 / 250** | **53.6%** | `116` teams lack `short_name` (`Highlightly` payloads omit or have incomplete abbreviations) |
| `country_code` non-empty | **90 / 250** | **36.0%** | Almost all `141` `UNKNOWN` teams lack `country_code` (e.g., `United Arab Emirates`, `Namibia`, `Canada`, `Cambodia`, `Nepal A`, `South Africa A`, BBL clubs) |
| `logo_url` non-empty | **64 / 250** | **25.6%** | **186 teams lack `logo_url` on `cricket_teams`**, including **`34/35` `INTERNATIONAL`**, **`39/39` `DOMESTIC`**, and **`21/26` `FRANCHISE`** |
| `is_india_team = TRUE` | **62 / 250** | **24.8%** | Verified: `0` India-named teams had `is_india_team = false` |

### 2.2 Specific Team Anomalies

1. **Titans & Same-Pattern Bare-Token Franchise Leakage (`CricketTeamIdentityService.java:145-147`):**
   - Although Phase 3B.2 narrowed `"titans"` -> `"gujarat titans"` in `FRANCHISE_TEAM_HINTS`, the existing DB records were never healed, and **bare `"royals"` and `"challengers"` remain in `FRANCHISE_TEAM_HINTS`**:
     - `team-0143ae608da26dc9` (`Titans Women`, `normalized_key = titans|WOMENS|SENIOR|FRANCHISE`, `country_code = NULL`, `team_scope = FRANCHISE`) -> linked to `ce678964` & `ba1d6733` (`CSA Women Pro50 Series`, still `scope = FRANCHISE` in `cricket_matches`!).
     - `team-7753a3bccd2ead53` (`Titans`, `normalized_key = titans|UNKNOWN|SENIOR|FRANCHISE`, `team_scope = FRANCHISE`) -> linked to `b00a6244` & `e61da02e` (`Test Cricket`, still `scope = FRANCHISE`!).
     - `team-3d7e53e3b9cb1a22` (`Punjab Titans`, `team_scope = FRANCHISE`) -> linked to `d9c75f97` (`Punjab Titans vs Nairobi Lions`, still `scope = FRANCHISE`).
     - **`team-c5ceaa803e557583` (`Mumbai Royals`)**, **`team-5d7135871cbf200f` (`Mp Malwa Royals`)**, and **`team-3a213dada6bf6596` (`Real Challengers Bengaluru`)** were all promoted to `team_scope = FRANCHISE` by bare `"royals"` / `"challengers"` hints despite being regional/exhibition sides.
2. **Inconsistent BBL Franchise Classification:**
   - Only 3 BBL franchises (`Melbourne Renegades`, `Melbourne Stars`, `Perth Scorchers`) have `team_scope = FRANCHISE` (`gender = UNKNOWN`), while the other 5 (`Adelaide Strikers`, `Brisbane Heat`, `Hobart Hurricanes`, `Sydney Sixers`, `Sydney Thunder`) sit in `cricket_teams` as `team_scope = UNKNOWN`.
3. **Split Canonical Entities for Non-India U19 Women's Teams (4 Exact Pairs):**
   - `CricketTeamIdentityService` (`88-95`) has explicit seed aliases mapping `India U19` / `India Under-19s` (`team-in-india-mens-u19` & `team-in-india-womens-u19`), **but lacks equivalent seed aliases for other nations**:
     - `team-624150f74a77ef4e` (`Bangladesh Women U19`, `BANW-U19`, `UNKNOWN`) vs `team-bd-bangladesh-womens-u19` (`Bangladesh Women Under-19s`, `BANW19`, `BD`, `INTERNATIONAL`).
     - `team-65fb380e6c076100` (`Nepal Women U19`, `NEP`, `UNKNOWN`) vs `team-np-nepal-womens-u19` (`Nepal Under-19s Women`, `NEPW19`, `NP`, `INTERNATIONAL`).
     - `team-94226cfce9a79260` (`Sri Lanka Women U19`, `SLW-U19`, `UNKNOWN`) vs `team-lk-sri-lanka-womens-u19` (`Sri Lanka Women Under-19s`, `SLW19`, `LK`, `INTERNATIONAL`).
     - `team-fe386710b3a8249b` (`United Arab Emirates Women U19`, `UAEW-U19`, `UNKNOWN`) vs `team-ae-uae-womens-u19` (`United Arab Emirates Women Under-19s`, `UAEW19`, `AE`, `INTERNATIONAL`).
   - This split directly broke match deduplication for `25c1e800` vs `ba2a8578` and `2625bfde` vs `58b2b73d`.
4. **`cricket_team_provider_mappings` (`390` Rows) & Logo Asset Discrepancy:**
   - `BIGBALLS`: `212` mappings (`191` distinct teams, `124` have `logo_url`).
   - `HIGHLIGHTLY`: `178` mappings (`178` distinct teams, `161` have `logo_url`).
   - **0** provider-ID-to-multi-team collisions (`HAVING COUNT(DISTINCT team_id) > 1` returned `0`).
   - **Unpropagated Logos:** **`123` `cricket_teams` rows with `logo_url IS NULL`** (`82` of them already classified `INTERNATIONAL`/`DOMESTIC`/`FRANCHISE`) **have non-empty `logo_url` values waiting in `cricket_team_provider_mappings`** (`93` from BigBalls, `105` from Highlightly).
   - **Commercial/Asset Verification Risk:** All mapping `logo_url` values point directly to `https://highlightly.net` (`161`) and `https://api.bigballsdata.com` (`124`), neither proxied/cached nor cleared for third-party image hotlinking/trademark rights. Meanwhile, `TeamRef(name, shortName, color)` (`TeamRef.java:6`) strips `logoUrl` entirely on REST `/matches`, and UI `TeamMonogram` intentionally avoids provider badges.

---

## 3. Competition & Series Audit

### 3.1 `cricket_series` (`188` Rows) & `cricket_series_provider_mappings` (`188` Rows)

| Metric | Count | % | Finding |
|---|---:|---:|---|
| Missing `season` (`season IS NULL`) | **150 / 188** | **79.8%** | `saveHighlightlyLeague()` parses season when present (`38/138`?), while `BigBalls` (`50/50`) and older `hl-*` rows lack `season` |
| Missing/unknown `format` | **141 / 188** | **75.0%** | `47` have concrete format; `141` are `NULL`/`UNKNOWN` |
| `hl-*` Highlightly series with `match_count = 0` | **138 / 138** | **100.0%** | `saveHighlightlyLeague()` (`CricketMatchRefreshService.java:2137-2171`) never populates `match_count` |
| Series shared across both providers | **0 / 188** | **0.0%** | `50` BB mappings (`UUID` IDs) + `138` HL mappings (`hl-*` IDs) — completely disconnected graphs |
| Missing schema columns | — | — | `cricket_series` lacks `start_date`, `end_date`, `gender`, `scope` |

### 3.2 Duplicate Series Groups (`14` Groups Confirmed)

Because `saveSeries` (`BigBalls` UUID PK) and `saveHighlightlyLeague` (`"hl-" + dto.id()` PK) never reconcile series by normalized name + season, **14 series names are duplicated** (including season-split duplicates within Highlightly itself):
- `Plunket Shield` (**4 rows**: `1d078664-...` BB `m=375`, `hl-41914182`, `hl-43221782`, `hl-54338482` `s=2026`)
- `Big Bash League` (**3 rows**: `252790eb-...` BB `m=706`, `hl-42937057`, `hl-54091592` `s=2026`)
- `IPL` (**2 rows**: `0742154d-...` BB `m=1260`, `hl-42370967`)
- `International League T20` (**2 rows**: `2b00f4ed-...` BB `T20` `m=181`, `hl-54510612` `T20` `s=2026`)
- Plus **10** more pairs: `Australia in New Zealand` (×2), `Caribbean Premier League` (×2), `Logan Cup` (×2), `Major League Tournament` (×2), `New Zealand in Australia` (×2), `Rachael Heyhoe Flint Trophy` (×2), `Royal London One-Day Cup` (×2), `Sheffield Shield` (×2), `Super Smash` (×2), `Vitality Blast` (×2).

### 3.3 Series-to-Match Linking & Format Consistency (`784` Matches)

- **Missing `series_id` Links:** Only **`277 / 784` (35.3%)** have a non-null `series_id` (`127 / 634` = **20.0%** BigBalls vs **`150 / 150` = 100.0%** Highlightly). Notable unlinked competitions include **`IPL` (`50 / 50` unlinked)**, **`India Women tour of South Africa` (`10 / 10` unlinked)**, `Bangladesh tour of South Africa` (`3`), `England tour of South Africa` (`4`), and `Vijay Hazare Trophy` (`32 / 83` BB rows unlinked).
- **Generic Series Buckets (`484 / 784` = 61.7%):** BigBalls routinely sends format strings as league names: `ODI Cricket` (**309** rows spanning **3** `series_id`s and **3** `scope`s), `T20I Cricket` (**164** rows spanning **6** `series_id`s and **4** `scope`s), and `Test Cricket` (**11** rows spanning **4** `series_id`s and **3** `scope`s).
- **Name & Format Drift Between `cricket_matches` and `cricket_series` (n = 277 linked):**
  - **`58 / 277` (20.9%)** have `m.series <> s.name` (e.g., `Sri Lanka tour of India` vs `hl-53522842` `Sri Lanka in India`; `T20I Cricket` linked to `hl-53397437` `Bangladesh in South Africa`).
  - **`197 / 277` (71.1%)** have `m.format <> s.format` (primarily because `cricket_series.format` is `NULL`/`UNKNOWN`).
- **Format Accuracy Anomalies:**
  - `Indian Street Premier League` (**14 / 14** rows): `HIGHLIGHTLY` supplied `raw_format = ODI` (`format = ODI`), misclassifying a T10 franchise league as `ODI`.
  - `PM Cup Women's National` (`11` rows) & `Gelephu Men's T20I Series` (`4` rows) mix `T20` and `T20I` across rows and have conflicting `scope` values (`2` scopes each).

---

## 4. Match Data Completeness Metrics (Local PostgreSQL)

### 4.1 `cricket_matches` Field Completeness (`n = 784`)

| Field / Dimension | Populated / Valid | % of Scope | Breakdown / Attribution (**Provider Gap** vs **Earthpulse Pipeline Gap**) |
|---|---:|---:|---|
| Scheduled Timestamp (`scheduled_at`) | **784 / 784** | **100.0%** | **Caveat:** Includes `00:00 UTC` date-only placeholders on IPL (`~25` rows) & bilateral rows, plus `62 / 560` (**11.1%**) overdue `SCHEDULED` past kickoff |
| Timezone metadata (`tz` / offset) | **0 / 784 stored** | **0.0%** | **Schema/UI:** Stored normalized as `TIMESTAMPTZ` UTC; display uses viewer/IST (`Asia/Kolkata`) without venue IANA tz |
| Venue (`venue` non-empty) | **226 / 784** | **28.8%** | **Provider + Integration:** BB has **`77 / 634` (12.1%)** vs HL **`149 / 150` (99.3%)**. Only `171 / 226` contain city comma; **`venue.city` & `venue.country` are dropped on HL ingest** (`CricketMatchRefreshService.java:1720`) |
| Teams (`teams` JSON length 2 + canonical IDs) | **784 / 784** | **100.0%** | `home_team_id` & `away_team_id` 100% set, but **`56.4%` map to `UNKNOWN` scope teams**, and **4 U19 pairs** are split |
| Format (`format` known `<> UNKNOWN`) | **665 / 784** | **84.8%** | **119 NULL/UNKNOWN** (all BigBalls: **`515 / 634` = 81.2%** vs HL **`150 / 150` = 100%**); `raw_format` set on `222 / 784` (**28.3%**) |
| Category / Gender (`category <> UNKNOWN`) | **564 / 784** | **71.9%** | `220` rows remain `UNKNOWN` (many domestic/T20/franchise where provider omits gender) |
| Scope (`scope <> UNKNOWN`) | **774 / 784** | **98.7%** | `10` `MANUAL-GATE` `UNKNOWN` retained intentionally; **5 Titans + 3 Royals/Challengers** mis-scoped `FRANCHISE` |
| Series Name (`series`) | **784 / 784** | **100.0%** | **`484 / 784` (61.7%)** are generic (`ODI Cricket` / `T20I Cricket` / `Test Cricket`) |
| Canonical Series Link (`series_id`) | **277 / 784** | **35.3%** | **127 / 634 (20.0%) BB** vs **150 / 150 (100.0%) HL** (`CricketMatchRefreshService.java:1531` links by exact name; unmerged BB league strings fail) |
| Status (`status <> UNKNOWN`) & `match_phase` | **784 / 784** | **100.0%** | **Stale rate:** **62 / 560 (11.1%)** `SCHEDULED` matches are past kickoff (`45+` stale checkpoints `OVERDUE_UNCONFIRMED`), mostly duplicate phantom UUIDs or exhausted HL quota |
| Match Score (`score` has runs/result) | **221 / 784** | **28.2%** | By status: `35 / 37` (**94.6%**) `LIVE`; `181 / 183` (**98.9%**) `COMPLETED` team totals |
| Result Summary (`score.result` on `COMPLETED`) | **53 / 183** | **29.0%** | **Provider + Integration:** BB `/matches` & `/scores` omit `result`; `applyHighlightlyMatch()` (`1747`) discards HL `result` if BB already wrote `score` |
| Overs in `cricket_matches.score` (overall / `LIVE`) | **34 / 784** (`12 / 37` `LIVE`) | **4.3%** (**32.4% `LIVE`**) | **Integration Gap:** BB bulk `/scores` (`5 / 634 = 0.8%`!) omits overs/wickets and **`syncLive` never polls `BigBalls.fetchState`**; `0 / 37` `LIVE` rows have `target` or `runRate` in `cricket_matches.score` |
| Innings Summary on `cricket_matches.innings` | **26 / 784** (`26 / 183` `COMPLETED`) | **3.3%** (**14.2% comp.**) | Mirrors `scorecard_available = TRUE` (`26 / 784`) |

### 4.2 Sub-Tables Completeness (`cricket_scorecards`, `cricket_live_state`, `cricket_players`, `cricket_highlights`, `cricket_standings`)

| Table | Total Rows | Verified Populated Breakdown | Gap Attribution |
|---|---:|---|---|
| **`cricket_scorecards`** | **93** | **`26` `AVAILABLE`** (`26/26` batting + bowling rows, `20/26` with batting & bowling `playerId`, **`0/26` `innings.overs`**, **`0/26` `extras`**, **`0/26` `fallOfWickets`**, **`0/26` `partnerships`**, **`26/26` generic `Innings 1`/`Innings 2` `teamName`**)<br>`63` `UNAVAILABLE_ON_PROVIDER` (`42` HL + `19` BB `COMPLETED` + `2` `ABANDONED`)<br>`3` `PENDING`, `1` `UNAVAILABLE` | **Both:** **`93 / 141` (66.0%)** `COMPLETED` BigBalls matches have **no scorecard row at all** (`recoverCompletedScorecards` capped at 6/hr = integration bottleneck). Zero `extras`/`FoW`/`partnerships`/`overs` inside `26` available cards = **provider payload gap** (even `0b1e57f5` SL vs IND Dec 13 scorecard lacks them). All `42` Highlightly `COMPLETED` rows are `UNAVAILABLE_ON_PROVIDER` because **Highlightly has no scorecard endpoint**. |
| **`cricket_live_state`** | **202** | `199` `HIGHLIGHTLY` (`147` COMPLETED, `41` LIVE, `8` SCHEDULED, `2` POSTPONED, `1` STUMPS; `104` have `overs`, `90` have `target`, `0` have `run_rate`/`required_run_rate`)<br>**`3` `BIGBALLS`** (`2` LIVE, `1` COMPLETED; `3/3` have `overs` & `run_rate`, `2` have `target`, `1` has `required_run_rate`)<br>Among `37` currently `LIVE` matches: **`21 / 37` (56.8%)** have rows in `cricket_live_state` | **Integration Gap:** `syncLive` polls `BigBalls` bulk scores every `30-60s`, **never `BigBalls.fetchState`** (only `3` rows total DB-wide, triggered solely on `/matches/{id}` UI clicks), while `Highlightly` hits `80/80` quota (`09:45:26Z` on Dec 16), freezing HL live states (`112/0` on SL vs IND while runs hit `138`). Also **`storeLiveState()` (`2059`) defaults missing wickets to `0`** (`340/0(?)` on `0b1e57f5`). |
| **`cricket_players`** | **1** | `852dda0b-3421-5cc9-9666-11f6769e0d89` (`Shah Abrar Hussain`, `BIGBALLS`, `team = NULL`, `team_id = NULL`, T20 career & batting/bowling stats) | **Integration Gap:** Cold player clicks return `PENDING` (`only fetched on demand`), `BigBallsPlayerDto` omits `bowling.economy` & `bowling.average`, `team_id` never linked, `profile`/`summary` have no proactive warming for scored lineups. |
| **`cricket_highlights`** | **6** | `6` YouTube videos linked to **`2` matches** (`source = 'youtube'`) | **Provider Quota + Coverage:** `HIGHLIGHTLY` `80/80` quota blocks dataset sync (`sched:datasets` = `FAILED`). |
| **`cricket_standings`** | **1** | `league_id = '54638607'`, `season = 2026` (`8` team rows: Namibia, Nepal, UAE, Canada, Italy, Uganda, Jersey, Kuwait) | **Quota + UI Link Gap:** `sched:datasets` `FAILED` on quota; standings only fetched if `leagueId` is passed on UI `Series` -> `Standings` selection, and BigBalls series UUIDs cannot query Highlightly `/standings`. |

---

## 5. Provider-to-UI Field-Loss Matrix & End-to-End Trace

### 5.1 Provider -> Database -> REST API -> Next.js Proxy -> Frontend Matrix

*(Note: `GET /api/v1/cricket/[...path]` (`apps/web/src/app/api/v1/cricket/[...path]/route.ts`) passes JSON & SSE streams cleanly with `Cache-Control: no-store` / `no-cache, no-transform` and adds zero field loss in the proxy layer. All field loss occurs between Provider DTOs, Backend Persistence/Mapping, and UI rendering.)*

| Domain & Field | Big Balls Adapter (`BigBalls*`) | Highlightly Adapter (`Highlightly*`) | Persistence (`cricket_*` Entities) | Spring Boot REST (`CricketModelMapper`) | Frontend (`cricketTypes.ts` / UI) | Where Loss Occurs & Severity |
|---|---|---|---|---|---|---|
| **Venue City & Country** | `venue` (1 string, present in `12.1%` matches) | `HighlightlyVenueDto(id, name, city, country)` | `venue VARCHAR` (**only `venue.name()` stored**) | `venue` string | `MatchCard` / `MatchDetail` | **MEDIUM:** `dto.venue().city()` & `country()` dropped in `CricketMatchRefreshService.java:1720, 1882` |
| **Team Logo (`logoUrl`) & Color** | `TeamDto.logoUrl` (`124/212` mapped) | `TeamDto.logoUrl` (`161/178` mapped) | `cricket_team_provider_mappings.logo_url` -> only `64/250` on `cricket_teams.logo_url` (`123` NOT propagated!); **`teams` JSONB sets `color=null`** | `TeamRef(name, shortName, color)` — **no `logoUrl` field** (`TeamRef.java:6`) | Declares `logoUrl`, renders `TeamMonogram` (`color` null unless fallback) | **LOW/MEDIUM:** Deliberate licensing guard on UI, but `123` `cricket_teams.logo_url` gaps leave DB incomplete |
| **Match `round` & `linescore`** | `BigBallsMatchDto.round`, `linescore` | Absent | **Dropped (no columns)** | **Absent** | `FeaturedMatchRanker` lacks knockout tier signal (`round`) | **MEDIUM:** Parsed into DTO then discarded (`BIGBALLS_FULL_ENDPOINT_INTEGRATION_AUDIT.md:130`) |
| **Live Score (`overs`, `wickets`, `target`, `RR`, `result`)** | `/scores` has `(home, away)` ONLY; `/matches/:id/state` has `overs`, `wickets`, `runRate`, `target`, `dlsTarget`, `battingTeam`, `resultMethod` | `HighlightlyMatchStateDto(teams(score, info), report, description)` | `applyHighlightlyMatch` (`1747`) **rejects HL `overs`/`result`** if BB already set `score`! `storeLiveState` (`2059`) **sets `null` wickets to `0`** (`340/0`). `battingTeam` & `dlsTarget` dropped | `CricketScore(overs, total, wickets, result, homeScore, awayScore)`; `CricketScoreState` has no `battingTeam`/`isDls`/`resultMethod` | `LiveStateList` shows `"Innings 1"` without batting team or DLS tag; list cards miss `overs` (`68a51f26`) | **HIGH:** Breaks live cricket usability on cards and live state accuracy |
| **Series Metadata (`season`, `matchCount`, `startDate`, `endDate`)** | `BigBallsSeriesDto(id, name, format, season, matchCount, status)` + dates | `HighlightlyLeagueDto(id, name, season)` (no `matchCount`, no `format`) | `start_date`/`end_date` not in schema; `saveHighlightlyLeague` leaves **`match_count = 0`** & **`format = UNKNOWN`** (`141/188`) | `CricketSeries` exposes `(id, name, format, season, matchCount, status)` | **`Series` tab calls `/competitions`**, never `GET /api/v1/cricket/series` | **HIGH:** Series catalog data sits unused and duplicated (`14` duplicate series) |
| **Scorecards (`extras`, `FoW`, `partnerships`, `overs`, `teamName`)** | `BigBallsInningsDto` parses all fields (`team_name`, `overs`, `extras`, `fallOfWickets`, `partnerships`, `batting`, `bowling`) | **No scorecard endpoint** | `26/26` `AVAILABLE` cards store `teamName="Innings 1"`, `overs=null`, `extras=null`, `fallOfWickets=null`, `partnerships=null`; **`93/141` BB completed unscanned** | `CricketScorecard` preserves structure | `MatchDetail` renders batting, bowling, clickable players | **HIGH:** **`66%` BB completed backfill missing** + `0/26` extras/FoW/overs from BB |
| **Player Profiles (`role`, `country`, `bowling.economy`, `average`, `team_id`)** | `BigBallsPlayerDto` omits `bowling.economy`, `bowling.average`, role/styles | `HighlightlyPlayerDto` supports multi-year stats | `@JsonIgnoreProperties` + DTO re-serialization strips unmapped fields (`CricketMatchRefreshService.java:2357`); **`team_id` stays `NULL`**; **1 row total** | `CricketPlayer(id, name, team, profile, summary)` | `PlayerProfile.tsx` displays `"Not supplied"` for missing bio; shows `PENDING` on cold click | **HIGH:** Unusable cold player navigation (`1` cached player across `784` matches) |

### 5.2 Representative End-to-End Traces (Observed in DB)
1. **Live Flagship (`68a51f26-2c5e-...`, `Sri Lanka vs India`, `2026-12-16 08:30Z`):** Discovered cleanly (`M Chinnaswamy Stadium, Bengaluru`, `ODI`, `hl-53523402` mapped, `MENS_INTERNATIONAL`). BigBalls bulk tick raised `score.awayScore = 138` (`overs: null, wickets: null`). Meanwhile Highlightly's `live_state` froze at `112/0 (15.5 ov)` when HL hit `80/80` at `09:45:26Z`. Because `syncLive` never calls `BigBalls.fetchState`, `score.overs` and `score.wickets` stay `NULL` end-to-end in REST & UI!
2. **Completed Flagship (`0b1e57f5-d434-...`, `Sri Lanka vs India`, `2026-12-13 08:30Z`):** `COMPLETED`, `scorecard_available = true`, Visakhapatnam venue populated, `cricket_scorecards = AVAILABLE` (2 innings, clickable players `batting`/`bowling`), and 3 `cricket_live_state` rows. **Gaps observed:** `score.result = null`, `cricket_live_state` HL home = `340/0(?)` (null wickets coerced to `0`), `score.overs = "41.2"` lagged behind HL final `42.1`, and `cricket_scorecards` has `extras=null`, `fallOfWickets=null`, `partnerships=null`, `overs=null`, `teamName="Innings 1"`.
3. **BBL Triple Duplicate (`6d433300` / `fc4c79ec` / `4e689290`, `Sydney Thunder vs Adelaide Strikers`, `2026-12-16 08:15Z`):** Three separate rows in `cricket_matches` for the same fixture — `fc4c79ec` (dual-mapped BB+HL) sits at `status = SCHEDULED` with `score = {"overs": "9.3", "total": 109, "result": "Thunder chose to field."}` & HL `live_state = 223/3(20)`, while `6d433300` (`T20I Cricket` / `T20I`) and `4e689290` (`Big Bash League` / `NULL` format) are `LIVE` (`223`).
4. **Player (`852dda0b-...`, `Shah Abrar Hussain`, `BIGBALLS`):** `profile` & `summary` contain T20 batting/bowling stats, `team = ""`, `team_id = NULL`, `bowling.economy` & `bowling.average` missing. Every other batsman/bowler clicked from scorecards starts uncached (`PENDING`).

---

## 6. Environment Separation Status

| Environment | Database Target / Config | Verification Status | Access / Observations |
|---|---|---|---|
| **Local Development DB** | `127.0.0.1:5433/earthpulse` (`.env`, `apps/web/.env.local`) | **VERIFIED (Read-Only `psql`)** | Intact baseline: **784** `cricket_matches`, **250** `cricket_teams`, **188** `cricket_series`, **851** `cricket_provider_mappings`, **93** `cricket_scorecards`, **202** `cricket_live_state`, **1** `cricket_players`, **6** `cricket_highlights`, **1** `cricket_standings`, **984** `cricket_discrepancies`. |
| **Staging DB** | None configured in local repository | **NOT CONFIGURED / NOT ACCESSIBLE** | No separate staging database URL present or queried. |
| **Production DB (Aiven)** | Hosted Aiven PostgreSQL + Render Spring Boot (`PROD`) | **NOT ACCESSIBLE / NOT QUERIED** | Explicitly out of bounds for this local read-only audit; zero production queries, mutations, or deployments performed. |

---

## 7. Prioritized Remediation Roadmap (Phase 4.1+)

1. **P0 — Non-Destructive Canonical Match Visibility & Deduplication Schema/Service (`Phase 4.1`):**
   - Add **same-provider multi-UUID matching** in `CricketProviderMappingService.evaluateCandidate()` (stop restricting candidate matching to `isCrossProviderCandidate`), handling `00:00 UTC` placeholder kickoffs and BigBalls duplicate UUIDs across generic vs named series.
   - Add an explicit canonical pointer/suppression column (e.g., `canonical_match_id` / `superseded_by_id` or visibility filter in `CricketMatchRepositoryImpl`) so the **`11` orphaned secondary rows**, **`90` BB-only multi-UUID clusters**, and **`67` cross-provider duplicates** (`258`–`287` excess rows) collapse deterministically into **1 clean row per real fixture** without breaking `cricket_provider_mappings` FKs or `/matches/{oldId}` deep links.
   - Remove the `"ambiguous_provider_siblings"` cross-provider merge block once same-provider clusters resolve to a single winner.
2. **P0 — Field-Level Non-Destructive Cross-Provider Score, Venue & Result Merging:**
   - Replace the all-or-nothing score replacement in `applyHighlightlyMatch()` (`1747`) with field-level merge (`preserve bigBalls total`, backfill missing `overs`, `wickets`, `result`, `venue` + `venue.city`, `format`, and real `series` over generic `"ODI Cricket"`/`"T20I Cricket"`).
   - Fix `storeLiveState()` (`2059`) so missing wickets remain `null` (or nullable schema) instead of silently fabricating `0` wickets (`340/0`).
3. **P1 — Scheduled `BigBalls.fetchState` Polling for Active Priority Matches + Overdue Status Healing:**
   - Use unused `BigBalls` daily quota (~1,100+ spare calls/day) to poll `/matches/:id/state` every `30–60s` for active priority/international/franchise matches (populating `overs`, `wickets`, `runRate`, `target`, `dlsTarget`, `battingTeam`), eliminating dependency on Highlightly's `80/day` cap for live telemetry.
   - Reconcile the `62` overdue `SCHEDULED` matches (especially `fc4c79ec` which already has live runs/overs `109/0` -> `223/3` while status stayed `SCHEDULED`).
4. **P1 — Team Identity Cleanup, Logo Propagation & Series Unification:**
   - Remove bare `"royals"` and `"challengers"` from `FRANCHISE_TEAM_HINTS`; remediate `team_scope` on `Titans Women`, `Titans`, `Punjab Titans`, `Mumbai Royals`, `Mp Malwa Royals`, `Real Challengers Bengaluru`, and the 5 remaining BBL franchises.
   - Merge the **4 split non-India U19 Women team pairs** (`Bangladesh`, `Nepal`, `Sri Lanka`, `UAE`) and add canonical U19 alias rules.
   - Propagate `logo_url` from `cricket_team_provider_mappings` onto the **123** matching `cricket_teams` rows (`82` already classified) — noting UI policy decision before rendering external URLs.
   - Reconcile the **14 duplicate `cricket_series` groups**, backfill `series_id` on `IPL` (`50`), `India Women tour of South Africa` (`10`), and `Vijay Hazare Trophy` (`32`), and strip/avoid provider mis-tag inheritance (e.g., Highlightly ISPL `ODI` vs `T10` override rule).
5. **P2 — Completed Scorecard Backfill & On-Demand Player Hydration:**
   - Increase `recoverCompletedScorecards` batch cap within BigBalls daily quota to clear the **93 unqueried `COMPLETED` BigBalls matches**, and store `teamName` from home/away teams rather than `"Innings 1"` when `BigBallsInningsDto.teamName` is generic.
   - Optionally pre-warm top active/completed international scorecard player profiles (moving beyond `1` cached player) and link `cricket_players.team_id`.

---

## 8. Risks & Complexity Estimates

| Work Package | Complexity | Key Risks & Mitigations |
|---|---|---|
| **Match Deduplication & Canonical Visibility (`P0`)** | **High** (Migration + Service + Repo + Tests) | **Risk:** Over-merging genuine doubleheaders or `24h` UTC date-shifted distinct fixtures. **Mitigation:** Require exact/same-window (`<=4h`, or `<=15h` ONLY when one timestamp is exact `00:00:00Z`), identical canonical `(home, away)` & `(gender, age)`, and no conflicting scorecard/match-number evidence; preserve soft `canonical_match_id` instead of destructive `DELETE` so bookmarks/SSE recover cleanly. |
| **Field-Level Merge & `storeLiveState` Fix (`P0`)** | **Low–Medium** (Service + Schema/Nullability check) | **Risk:** Overwriting accurate BigBalls totals with stale Highlightly snapshots. **Mitigation:** Keep BigBalls authoritative on runs/terminal status while filling ONLY null `overs`/`wickets`/`result`/`venue`/`series`; verify `cricket_live_state.wickets` allows `NULL` or add `wickets_known` before omitting `0`. |
| **BigBalls `/state` Polling & Scorecard Backfill (`P1/P2`)** | **Medium** (Scheduler + Quota Budget Guard) | **Risk:** Exhausting `1,300` BigBalls normal daily limit during high-fixture domestic days (Vijay Hazare + CSA). **Mitigation:** Restrict scheduled `/state` polling strictly to priority/international/franchise `LIVE` matches and cap `recoverCompletedScorecards` dynamically to remaining daily quota above live reserve. |
| **Team & Series Unification (`P1`)** | **Medium** (Identity Service + Backfill Transaction) | **Risk:** Merging distinct teams across genders/age groups or breaking existing series links. **Mitigation:** Enforce explicit `teamId` + `gender` + `ageGroup` compatibility guards; re-point FKs (`home_team_id`, `away_team_id`, `series_id`, mappings) atomically in bounded transactions with dry-run verification (mirroring Phase 3B.2/3B.5 discipline). |

---

*Audit completed strictly read-only. Zero database writes, zero schema migrations, zero provider API calls, and zero application code modifications were performed.*

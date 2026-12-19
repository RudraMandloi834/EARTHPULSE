# Earthpulse Cricket Centre — India Match Discovery & Relevance Audit (Phase 1, Read-Only)

**Audit Date:** 2026-12-16  
**Scope:** Strictly read-only diagnostic audit of `/sports/cricket?india=1&tab=live`, backend match storage, filtering, ranking/ordering, search, scheduler polling, discovery coverage, and provider quota usage.  
**Pre-audit Runtime Check:** `localhost:8080` (Spring Boot) and `localhost:3000` (Next.js) were both closed (`PORTS_CLOSED`); scheduler polling is disabled by default (`earthpulse.cricket.scheduler.enabled: ${CRICKET_SCHEDULER_ENABLED:false}`). Zero files, schema definitions, configurations, or DB records were modified, and zero provider requests were executed.

---

## 1. Executive Summary & Root Cause

The user’s observation on `/sports/cricket?india=1&tab=live` — seeing lower-priority Vijay Hazare Trophy domestic matches dominate the view while major India senior international fixtures such as **Sri Lanka vs India** are missing, buried, or appear stale — is caused by **four compounding system defects**, **not** by a missing `Sri Lanka vs India` fixture:

1. **Verified — `Sri Lanka vs India` exists and is `LIVE` in PostgreSQL (`68a51f26-2c5e-456d-b561-8197ae6ca411`), but is pushed to the very bottom (#24 of 24 on `india=1`, #34 of 37 unfiltered):**  
   `CricketMatchRepositoryImpl.java` sorts **every** `LIVE`, `SCHEDULED`, and filtered match query unconditionally by `ORDER BY m.scheduled_at ASC NULLS LAST, m.id ASC LIMIT :limit OFFSET :offset` (`lines 98–99`) with **zero** international/national-team/relevance weighting. Because Vijay Hazare Trophy domestic fixtures kick off at `03:15–03:30 UTC` (`08:45–09:00 IST`) and `Sri Lanka vs India` kicks off at `08:30 UTC` (`14:00 IST`), all **21 Vijay Hazare rows** (including multiple unmerged duplicates) plus **2 Women's ODI rows** sort ahead of `Sri Lanka vs India`. The Dec 19 `Sri Lanka vs India` ODI (`3a965379-ae21-4471-981b-437bc2670397`) suffers the same fate on `Upcoming`: it sits at **position #59 of 283** under `india=1` (Page 3 on 24/page pagination) and **#126 of 503** unfiltered (Page 6).
2. **Verified — `india=1` (`indiaOnly=true`) conflates India National Teams with 56 Indian domestic/franchise teams:**  
   `CricketMatchRepositoryImpl.appendFilterPredicates` (`lines 276–279`) filters `m.is_india_match = TRUE`. In `cricket_teams`, `62` teams carry `is_india_team = true`: only **6** are national/representative India teams (`MENS SENIOR`, `WOMENS SENIOR`, `MENS U19`, `WOMENS U19`, `MENS A_TEAM`, `WOMENS A_TEAM`), while **39** are `DOMESTIC` state associations (Vijay Hazare, Ranji, Syed Mushtaq Ali) and **17** are `FRANCHISE` (IPL/WPL). Selecting **India matches** in the UI (`india=1`) returns **290 domestic upcoming rows vs 8 senior men's international rows (88.7% domestic noise)**, and requires clicking **More filters** + **India Men's** to narrow down.
3. **Verified — Unmerged cross-provider and same-provider duplicates inflate clutter & fragment live state:**  
   Among the `37` currently `LIVE` matches, **8 headline pairs (16 rows)** are duplicate fixtures across `HIGHLIGHTLY` and `BIGBALLS` (or even two separate `BIGBALLS` records), including 5 Indian domestic pairs (`Uttarakhand vs Tamil Nadu`, `Railways vs Andhra`, `Punjab vs Delhi`, `Sikkim vs Manipur`, `Services vs Hyderabad` vs `Hyderabad (India)`), `South Africa Women vs India Women`, `Sydney Thunder vs Adelaide Strikers`, and `Nepal Women U19 vs Sri Lanka Women U19` (even `South Africa Women vs India Women` on Dec 16 has 2 `LIVE` rows + 1 stale `SCHEDULED` row = 3 rows). Meanwhile, `CRICKET_PRIORITY_SERIES` defaults to empty (`""`), so senior India live matches do **not** trigger faster priority polling (`30s`), and **Highlightly exhausted its 80/day budget on 2026-12-16 (`HIGHLIGHTLY daily request budget exhausted` since `09:45:26Z`)**, freezing `cricket_live_state` for `68a51f26-2c5e-456d-b561-8197ae6ca411` at `112/0 (15.5 ov, 09:41:45Z)` while Big Balls had updated `cricket_matches.score` to `awayScore: 138` at `10:01:47Z` (before local polling stopped).
4. **Verified — Search (`q`) uses naive substring `LIKE '%term%'` without aliases, abbreviations, or team-pair reversal:**  
   Searching `"IND vs SL"` runs `LIKE '%ind vs sl%'`, returning **0** matches for `"Sri Lanka vs India"`. Searching `"IND"` only matches `4` `LIVE` rows (accidentally matching substring `"ind"` inside `"India"` and `"Hyderabad (India)"`, while Highlightly's `"India Women"` has `shortName: null`). Searching `"IPL"` checks literal `series/headline/venue/teams::text`, failing against `"Indian Premier League"`. The `282`-row `cricket_team_aliases` table is **not** consulted during search.

---

## 2. India vs Sri Lanka Investigation Findings (Part A)

Read-only queries against `postgres://127.0.0.1:5433/earthpulse` confirm **7 fixtures** matching `headline ILIKE '%Sri Lanka%' AND headline ILIKE '%India%'`:

| # | Internal ID | Headline | Format | Status / Phase | `scheduled_at` (UTC) | `updated_at` (UTC) | Provider | `is_india_match` / `india_category` | Mappings (`cricket_provider_mappings`) | Live State / Scorecard |
|---|---|---|---|---|---|---|---|---|---|---|
| 1 | `0b1e57f5-d434-4171-952f-9207e7e77b24` | `Sri Lanka vs India` | `ODI` | `COMPLETED` / `COMPLETED` | `2026-12-13 08:30:00Z` | `2026-12-15 06:55:17Z` | `BIGBALLS` | `t` / `MENS_INTERNATIONAL` | `BIGBALLS`: `cfc4b265-...` (`1.0`), `HIGHLIGHTLY`: `53523367` (`0.82`) | Full scorecard `AVAILABLE` (`4,156` chars in `cricket_scorecards`, `06:42:33Z`); 3 `cricket_live_state` rows |
| 2 | **`68a51f26-2c5e-456d-b561-8197ae6ca411`** | **`Sri Lanka vs India`** | **`ODI`** | **`LIVE` / `LIVE`** | **`2026-12-16 08:30:00Z`** | **`2026-12-16 10:01:47Z`** | **`BIGBALLS`** | **`t` / `MENS_INTERNATIONAL`** | **`BIGBALLS`: `4411845f-abd2-412a-941b-695df707eaa7` (`1.0`), `HIGHLIGHTLY`: `53523402` (`0.82`)** | `score`: `{"overs": null, "total": 138, "result": null, "wickets": null, "awayScore": 138, "homeScore": 0}`; **`cricket_scorecards`: NONE** (`scorecard_available=null`); **`cricket_live_state`: 1 row** (`HIGHLIGHTLY`, `home`, `112/0`, `15.5 ov`, `fetched_at=09:41:45Z`, `provider_recorded_at=NULL`) |
| 3 | `3a965379-ae21-4471-981b-437bc2670397` | `Sri Lanka vs India` | `ODI` | `SCHEDULED` | `2026-12-19 08:30:00Z` | — | `BIGBALLS` | `t` / `MENS_INTERNATIONAL` | Both `BIGBALLS` + `HIGHLIGHTLY` | Upcoming ODI |
| 4 | `dbbb71a7-e1fd-4f24-9261-bda8d8246c90` | `Sri Lanka vs India` | `NULL` | `SCHEDULED` | `2026-12-22 13:30:00Z` | — | `BIGBALLS` | `t` / `MENS_INTERNATIONAL` | `BIGBALLS` | Upcoming T20I window (format null) |
| 5 | `3ea04d0a-3ac5-4529-b7a4-30c252a31686` | `Sri Lanka vs India` | `NULL` | `SCHEDULED` | `2026-12-24 13:30:00Z` | — | `BIGBALLS` | `t` / `MENS_INTERNATIONAL` | `BIGBALLS` | Upcoming (format null) |
| 6 | `b3763305-6293-4cce-9b10-95d3b69ce79f` | `Sri Lanka vs India` | `NULL` | `SCHEDULED` | `2026-12-27 13:30:00Z` | — | `BIGBALLS` | `t` / `MENS_INTERNATIONAL` | `BIGBALLS` | Upcoming (format null) |
| 7 | `20800f86-e153-497b-9aa1-f5ccca69b2b8` | `Sri Lanka Women vs India Women` | `T20I` | `SCHEDULED` | `2027-02-25 14:00:00Z` | — | `BIGBALLS` | `t` / `WOMENS_INTERNATIONAL` | `BIGBALLS` | Upcoming Women's T20I |

### Direct Answers to Part A Checklist (1–10) for Today's Live Match (`68a51f26-2c5e-456d-b561-8197ae6ca411`)
1. **Exists in `cricket_matches`?** Yes.
2. **Match ID:** `68a51f26-2c5e-456d-b561-8197ae6ca411`.
3. **Providers:** Supplied by **both** Big Balls (`4411845f-abd2-412a-941b-695df707eaa7`) and Highlightly (`53523402`) and successfully linked in `cricket_provider_mappings`.
4. **Canonical status:** `status = 'LIVE'`, `match_phase = 'LIVE'`.
5. **Timestamps:** `scheduled_at = 2026-12-16 08:30:00+00`, `updated_at = 2026-12-16 10:01:47.801764+00`.
6. **Classification:** `scope = 'INTERNATIONAL'`, `category = 'MENS'`, `is_india_match = true`, `india_category = 'MENS_INTERNATIONAL'`, `format = 'ODI'`.
7. **Canonical team identity:** Accurately mapped (`home_team_id = 'team-lk-sri-lanka-mens-senior'`, `away_team_id = 'team-in-india-mens-senior'`; verified in `cricket_teams` as `Sri Lanka` (`LK`, `INTERNATIONAL`) and `India` (`IN`, `INTERNATIONAL`, `is_india_team = true`)).
8. **Duplicate record for SL vs IND?** No duplicate exists for Men's `Sri Lanka vs India`.
9. **Scorecard / live-state:** **No scorecard row** in `cricket_scorecards` (`scorecard_available` is `NULL`). **1 `cricket_live_state` row** exists from `HIGHLIGHTLY` (`innings_id = 'home'`, `112/0`, `15.5 ov`, `fetched_at = 2026-12-16 09:41:45.169583+00`). Meanwhile `cricket_matches.score` reflects a later `BIGBALLS` summary (`awayScore: 138`, `total: 138`, `overs: null`, `wickets: null`).
10. **Staleness:** Yes. In DB at inspection time (~`12:26 UTC`), `cricket_live_state` was ~2h45m old (`09:41:45Z`) because Highlightly hit its `80/day` budget cap at `09:45:26Z`, and `cricket_matches.updated_at` was ~2h25m old (`10:01:47Z`) because local backend/scheduler is stopped on this dev machine (`PORTS_CLOSED`). Notice also the `BigBalls` vs `Highlightly` discrepancy: `Highlightly` had `home` (`112/0`), while `BigBalls` bulk live feed put `138` on `awayScore` without overs/wickets.

---

## 3. Exact Filter Semantics Findings (Part B)

### 3.1 How `?india=1&tab=live` is Parsed and Sent
- **Frontend URL parsing (`apps/web/src/features/sports/cricketUtils.ts:820–852`):**  
  `cricketFiltersFromSearchParams` sets `indiaOnly: params.get("india") === "1" || INDIA_CATEGORY_SET.has(indiaCategoryRaw)`. Thus `/sports/cricket?india=1&tab=live` sets `{ indiaOnly: true, indiaCategory: undefined, scope: undefined, category: undefined }`.
- **Frontend UI filter bar (`apps/web/src/components/sports/CricketCentre.tsx:644–669, 756–792`):**  
  The prominent top pill **"India matches"** only toggles `indiaOnly: true`. The finer sub-pills (`CRICKET_INDIA_CATEGORY_OPTIONS` — `All India`, `India Men's`, `India Women's`, `U19 / Youth`, `India A`, `Indian Domestic`, `IPL / WPL`) are **hidden inside the collapsed `More filters` drawer** (`expanded = false` by default). Users clicking `India matches` or visiting `?india=1` therefore receive every Indian domestic and franchise team equally.
- **Backend SQL (`CricketMatchRepositoryImpl.java:276–304`):**  
  - `indiaOnly=true` translates strictly to `AND m.is_india_match = :indiaOnly`.
  - `indiaCategory` (when supplied) translates to `AND m.is_india_match = TRUE AND UPPER(COALESCE(m.india_category, '')) = :indiaCategoryUpper`.
  - `scope` (`INTERNATIONAL` / `DOMESTIC` / `FRANCHISE`) translates to `AND UPPER(COALESCE(m.scope, '')) = :scopeUpper`.
  - `category` translates to `(UPPER(COALESCE(m.category, '')) = :categoryUpper OR UPPER(COALESCE(m.india_category, '')) = :categoryUpper)`.

### 3.2 Actual Scope/Flag Breakdown in PostgreSQL

**A. `cricket_teams` (`is_india_team = true`: 62 teams total):**
- `DOMESTIC | MENS | SENIOR`: **39** (Indian state associations: Tripura, Puducherry, Punjab, Delhi, Maharashtra, Mumbai, etc.)
- `FRANCHISE | MENS | SENIOR`: **12** (IPL)
- `FRANCHISE | WOMENS | SENIOR`: **5** (WPL)
- `INTERNATIONAL | MENS | SENIOR`: **1** (`team-in-india-mens-senior`)
- `INTERNATIONAL | WOMENS | SENIOR`: **1** (`team-in-india-womens-senior`)
- `INTERNATIONAL | MENS | A_TEAM`: **1**
- `INTERNATIONAL | WOMENS | A_TEAM`: **1**
- `INTERNATIONAL | MENS | U19`: **1**
- `INTERNATIONAL | WOMENS | U19`: **1**

**B. Match Distribution Under `is_india_match = true`:**
- **Upcoming (`status = 'SCHEDULED'`): 327 total:**
  - `DOMESTIC_INDIA`: **290 (88.7%)**
  - `WOMENS_INTERNATIONAL`: **15 (4.6%)** *(contains multiple same-day Big Balls duplicates for `South Africa Women vs India Women`)*
  - `FRANCHISE_INDIA`: **11 (3.4%)**
  - `MENS_INTERNATIONAL`: **8 (2.4%)**
  - `INDIA_A`: **3 (0.9%)**
- **Live (`status = 'LIVE'`): 24 rows total:**
  - `DOMESTIC_INDIA` (Vijay Hazare Trophy): **21 rows (87.5%)**
  - `WOMENS_INTERNATIONAL`: **2 rows (8.3%)** *(1 duplicate pair for `South Africa Women vs India Women`)*
  - `MENS_INTERNATIONAL`: **1 row (4.2%)** *(`Sri Lanka vs India`)*

### 3.3 Classification & Scope Pollution Bugs Found (`CricketTeamIdentityService.java`)
1. **`scope = INTERNATIONAL` forced solely by format (`lines 251–256`):**  
   `CricketTeamIdentityService.classifyMatch` sets `scope = "INTERNATIONAL"` if `format` is `T20I`, `TEST`, or `ODI`, even when both teams are domestic/franchise clubs (unless caught by India-specific hint lists!). Live examples currently in DB:
   - `01f507f8`, `0adb090c`, `62ab11d8` — New Zealand domestic **Plunket Shield** (`Canterbury vs Wellington`, `Central Districts vs Auckland`, `Otago vs Northern Districts`) stored as `format=TEST, scope=INTERNATIONAL`!
   - `894ac2a7` — Australian **Women's National Cricket League** (`South Australia Women vs Western Australia`) stored as `format=ODI, scope=INTERNATIONAL`!
   - `6d433300` — Australian **Big Bash League** (`Sydney Thunder vs Adelaide Strikers`) stored as `format=T20I, scope=INTERNATIONAL`, alongside duplicate `4e689290` (`FRANCHISE`, `format=null`)!
2. **Unclassified Indian franchise match excluded from `indiaOnly`:**  
   `6b0f7366` (`Mumbai Royals vs Kadhamba Kings Goa`, `09:30 UTC`) is tagged `format=T20I, scope=FRANCHISE, is_india_match=false` (`is_india_team` not detected).

---

## 4. Live & Upcoming Ordering, Duplicates & Pagination Findings (Part C)

### 4.1 SQL Ordering Completely Ignores Importance & Tier
In `CricketMatchRepositoryImpl.java:98–99`:
```sql
ORDER BY m.scheduled_at ASC NULLS LAST, m.id ASC LIMIT :limit OFFSET :offset
```
Every status query (`LIVE`, `SCHEDULED`, `COMPLETED`, filtered and unfiltered) uses this identical purely chronological sort. By contrast, `FeaturedMatchRanker.java` (`lines 62–70`) **already** defines an approved importance hierarchy (`INDIA_SENIOR_INTERNATIONAL = 100`, `MAJOR_INTERNATIONAL_TOURNAMENT = 96`, `WOMENS_INTERNATIONAL = 82`, `U19_OR_A_TEAM = 78`, `OTHER_INTERNATIONAL = 68`, `DOMESTIC_FRANCHISE = 40`), yet it is only used for `/api/v1/matches/featured` and nowhere in list queries or frontend tab ordering!

### 4.2 Frontend Secondary Sort & LIVE Branch (`CricketCentre.tsx`)
- `CricketCentre.tsx:1452–1459`: When `primarySection === "live"` and `!hasActiveCricketFilters(filters)`, the Centre **does not call the filtered endpoint**; it reads `collections.live` loaded once with `fetchCricketLive(50)` (`line 1247`) and **always discards server ordering** by re-sorting in-memory with `sortMatchesChronologically(...)` (`lines 1824–1829`).
- When `?india=1&tab=live` is active (`hasActiveCricketFilters(filters) === true`), `CricketCentre.tsx:1640–1670` queries `/api/v1/cricket/live?indiaOnly=true&limit=50&page=0` (`status=LIVE`, `serverPagination = null`), then **again** calls `sortMatchesChronologically(merged)` on the client (`line 1667`).
- Because `collections.live` / filtered `live` caps at `limit = 50` and SQL uses `scheduled_at ASC`:
  - **Under `?india=1&tab=live` (24 rows):** Positions **1–21** are Vijay Hazare (`03:15–03:30 UTC`), **22–23** are Women's ODI (`08:00 UTC`), and **`Sri Lanka vs India` (`68a51f26`, `08:30 UTC`) is dead last (#24 of 24)**!
  - **Unfiltered `LIVE` (37 rows):** Positions **1–6** are NZ Plunket Shield & AU WNCL (`Dec 14 21:30`–`Dec 16 00:00`), **7–28** are Vijay Hazare + Bahrain vs Maldives, **29–33** are Bhutan vs Bahrain, SA Women vs IND Women (x2), and Sydney Thunder vs Adelaide Strikers (x2), pushing **`Sri Lanka vs India` to #34 of 37**! If live matches exceed 50 globally on busy weekends, senior India evening matches (`14:00–19:00 IST`) risk falling off page 1 (`limit=50`) entirely.
- **Upcoming `limit=24` (`SERVER_PAGE_SIZE = 24`):** Dec 19 `Sri Lanka vs India` (`3a965379`) is **#59 of 283** under `india=1` (**Page 3**) and **#126 of 503** unfiltered (**Page 6**).

### 4.3 Duplicate Matches Still Surfacing Live & Upcoming
While `CricketMatchRepositoryImpl.java:81–86` suppresses raw rows that already have a cross-provider entry in `cricket_provider_mappings` (`NOT EXISTS (SELECT 1 FROM cricket_provider_mappings pm WHERE pm.provider = m.provider AND pm.provider_id = m.provider_id AND pm.internal_id <> m.id)`), **reconciliation failed to link many domestic, women's, U19, and Big Balls-internal duplicates**:
- **8 exact-headline duplicate pairs (16 rows) in `LIVE` alone:**
  - `Uttarakhand vs Tamil Nadu` (`HIGHLIGHTLY:ODI` `c18996a5` + `BIGBALLS:ODI` `a6084a30`)
  - `Railways vs Andhra` (`HIGHLIGHTLY:ODI` `106c24e5` + `BIGBALLS:ODI` `28580892`)
  - `Punjab vs Delhi` (`HIGHLIGHTLY:ODI` `a671169b` + `BIGBALLS:ODI` `6bb90b39`)
  - `Sikkim vs Manipur` (`HIGHLIGHTLY:ODI` `b2a9ecb3` + `BIGBALLS:null` `fe9730e1`)
  - `South Africa Women vs India Women` (`HIGHLIGHTLY:ODI` `0a1a5881` + `BIGBALLS:null` `ce00f428`, PLUS a 3rd stale `SCHEDULED` Big Balls row `5ea125b4` at `12-16 08:00`!)
  - `Sydney Thunder vs Adelaide Strikers` (`BIGBALLS:T20I` `6d433300` + `BIGBALLS:null` `4e689290` — within-provider duplicate!)
  - `Otago vs Northern Districts` (`HIGHLIGHTLY:TEST` `62ab11d8` + `BIGBALLS:null` `248fb70c` — 24h timestamp offset `12-14 21:30` vs `12-15 21:30` for multi-day First Class!)
  - `Central Districts vs Auckland` (`HIGHLIGHTLY:TEST` `0adb090c` + `BIGBALLS:null` `02ae417e`)
- **Plus reversed home/away team-order pairs in `LIVE`:**
  - `Services vs Hyderabad (India)` (`3e63a07c` `HIGHLIGHTLY`) & `Services vs Hyderabad` (`ed9e638c` `BIGBALLS`) — `"Hyderabad (India)"` prevented exact match!
  - `Meghalaya vs Mizoram` (`2b75df72` `HIGHLIGHTLY`) & `Mizoram vs Meghalaya` (`b7bf4267` `BIGBALLS`)
  - `Nepal Women Under-19s vs Sri Lanka Women U19` (`8e09f77c` `BIGBALLS`) & `Sri Lanka Women U19 vs Nepal Women U19` (`ee2434ec` `BIGBALLS`)
- **`South Africa Women vs India Women` upcoming duplicates:** `BIGBALLS` itself has **two** separate `SCHEDULED` rows at the exact same timestamp for `12-19 12:00`, `12-22 12:00`, `12-26 16:00`, and `12-29 16:00` (e.g., `e78033c3` and `f25e1331`).

---

## 5. Fixture Discovery, Scheduler & Quota Findings (Part D)

### 5.1 Scheduler & Priority Configuration
- `CricketSchedulerProperties.java`:
  - `tickMs = 30s`, `livePollLimit = 50`, `fixturePollLimit = 50`.
  - `liveMs = 60s`, `livePriorityMs = 30s`, `breakMs = 240s`, `intermissionMs = 720s`.
  - **`CRICKET_PRIORITY_SERIES` defaults to empty `""` (`line 65`).** In `CricketAdaptiveScheduler.java:578`, priority status is determined solely by `properties.isPrioritySeries(entity.getSeries())`. **Because `CRICKET_PRIORITY_SERIES` is empty in code defaults, `priority()` is `false` for all matches unless overridden via env**, so senior India internationals do not automatically get `30s` priority cadence or access to the reserved live quota!
- **Discovery Horizon & Lookups (`CricketMatchRefreshService.java`):**
  - `prioritizedUpcomingDates` (`lines 1432–1445`) queries `istToday`, `istToday+1`, `istToday-1`, one rotating near offset (`+2..+7`), and every other tick one far offset (`+8..+14`), rotating `upcomingWindowCursor % 28`. Combined with `refreshSeriesCatalogue` (`PRIORITY_DISCOVERY_SERIES` includes `ICC`, `India`, `IPL`, `WPL`, `Ranji`, `Vijay Hazare`, `Syed Mushtaq`), future India international coverage in DB extends cleanly to `2027-10-24` (`351` India non-terminal fixtures total).
  - **Live new-match enrichment cap (`lines 182, 1211`):** `liveDetailLookupLimit = 3` limits unmapped `BigBalls` live items to at most 3 `fetchMatch()` detail lookups per live sync cycle (preventing bulk live sync from blowing quota when 20 Vijay Hazare matches start simultaneously, though if Highlightly hasn't run, some unmapped live matches could wait across ticks).

### 5.2 Provider Quota & Health Reality (`2026-12-14` to `2026-12-16`)

From `cricket_provider_usage` & `cricket_provider_health`:

| Date (UTC) | Provider | Budget Limit / Reserve | Requests Used | Success / Fail / Skipped | Status in DB | Last Updated / Error |
|---|---|---|---|---|---|---|
| `2026-12-16` | `BIGBALLS` | `1,500/day` (live reserve `200`) | **198** | `186 / 12 / 0` | `UP` | `2026-12-16 10:02:20Z` |
| `2026-12-16` | `HIGHLIGHTLY` | `80/day` (live reserve `10`) | **80** | `65 / 15 / 17` | **`DOWN`** | Last success `09:45:26Z`; `consecutive_failures = 16`; `HIGHLIGHTLY daily request budget exhausted` |
| `2026-12-15` | `BIGBALLS` | `1,500/day` | **441** | — | — | — |
| `2026-12-15` | `HIGHLIGHTLY` | `80/day` | **80** | `skipped = 167` | — | Budget exhausted daily |
| `2026-12-14` | `BIGBALLS` | `1,500/day` | **211** | — | — | — |
| `2026-12-14` | `HIGHLIGHTLY` | `80/day` | **80** | `skipped = 99` | — | Budget exhausted daily |

**Key implication:**
- **Highlightly (80/day) exhausts its daily quota every single day** (99–167 skipped requests/day). Today (`2026-12-16`), it exhausted `80/80` by **09:45 UTC (~15:15 IST)**—shortly after `Sri Lanka vs India` started at `08:30 UTC`! Once exhausted, **18 Highlightly-primary live rows** (mostly Vijay Hazare) and `cricket_live_state` innings details for linked matches (`68a51f26`) stop updating for the remainder of the UTC day.
- **Big Balls (`1,500/day`)** only used **198 requests (~13%)** today and **441 (~29%)** yesterday—plenty of headroom—and updated `68a51f26`'s summary `score` up to `10:01:47Z` when local services last ran. Notice `sched:datasets` failed at `07:57:59Z` and `sched:hl_discovery` has `next_utc = 10:59:45Z`. Notice `sched:upcoming` (`cursor = 27`, `last_utc = 10:01:46Z`) and `sched:reconcile` (`09:58:26Z`) ran up until ~10:02Z.
- **`live` provider failover limitation (`CricketMatchRefreshService.java:1202–1238`):** In `syncLive(...)`, Highlightly's `/matches?date=today` live fallback only executes `if (internalIds.isEmpty() && registry.isConfigured(HIGHLIGHTLY))` — meaning when Big Balls succeeds for *any* 1 match, Highlightly live snapshot sync isn't called to update Highlightly-only live matches or ball-by-ball `cricket_live_state` unless per-match detail refresh runs (and even when Big Balls has the match, Big Balls bulk live score gives summary runs only without `overs`/`wickets` on `68a51f26`: `{"overs": null, "total": 138, "wickets": null, "awayScore": 138, "homeScore": 0}`).

---

## 6. Search Limitations Findings (Part E)

| User Query | Backend SQL Behaviour (`CricketMatchRepositoryImpl.java:289–304`) | Frontend Client Behaviour (`cricketUtils.ts:660–670`) | Observed DB Result on `2026-12-16` |
|---|---|---|---|
| `"IND vs SL"` | Single literal substring `LIKE '%ind vs sl%'` across `headline`, `series`, `venue`, `teams::text` | Single `containsText` across `team.name`, `team.shortName`, `headline`, `series`, `venue` | **0 live matches** (`SEARCH_IND_SL = 0`) — fails completely because stored headline is `"Sri Lanka vs India"` (full names, reversed order)! |
| `"IND"` | `LIKE '%ind%'` against `headline`, `teams::text`, etc. | `containsText(..., "IND")` | Matches **only 4 live rows** (`Sri Lanka vs India`, 2x `SA Women vs India Women`, `Services vs Hyderabad (India)`), relies accidentally on `"India"` starting with `"Ind"` (which also false-matches `"West Indies"`, `"Indonesia"` when present), and Highlightly's `India Women` has `shortName: null`! |
| `"IPL"` | `LIKE '%ipl%'` against `headline`, `series`, `venue`, `teams::text` | `containsText(..., "IPL")` | **Matches only rows containing literal `"IPL"`** (`50` rows with IPL in series/headline); misses any fixture whose `series` says `"Indian Premier League"` without `"IPL"`! |
| `"India vs Sri Lanka"` | `LIKE '%india vs sri lanka%'` against `"Sri Lanka vs India"` | Checks `"india vs sri lanka"` as a single contiguous phrase | **0 matches** if `"vs"` order is `"Sri Lanka vs India"`! |

**Root Cause:** Neither backend SQL nor frontend `filterCricketMatches` tokenizes multi-team / `"X vs Y"` queries or consults `cricket_team_aliases` (`282` canonical aliases already stored in PostgreSQL) or `cricket_teams.short_name`.

---

## 7. Proposed Architecture & Recommendations (Parts F.1–F.7)

### F.1 Clear Filter Hierarchy (`India National Teams` vs `Indian Domestic & Franchise`)
- **Problem:** Clicking **India matches** (`india=1`) mixes India Men's/Women's/U19/A internationals with 290 Vijay Hazare/Ranji/IPL/WPL fixtures.
- **Recommendation:**
  1. Preserve `indiaOnly=true` (`?india=1`) for backward URL compatibility, **AND** make **India National Teams** the clean default/primary focus or prominent top pill alongside `All India`, `Men's International`, `Women's International`, `India U19 / A`, `Domestic (Vijay Hazare / Ranji)`, `Franchise (IPL / WPL)` — visible **without** opening `More filters` whenever `india=1` is active!
  2. Support `indiaScope` or comma-separated `indiaCategory` / structured presets (e.g. `INDIA_NATIONAL` = `MENS_INTERNATIONAL, WOMENS_INTERNATIONAL, YOUTH_U19, INDIA_A`, keeping `indiaCategory` exact match working for existing callers).

### F.2 Canonical Classification Integrity
- **Problem:** `CricketTeamIdentityService.classifyMatch` lines 253–255 promote NZ Plunket Shield (`TEST`), AU WNCL (`ODI`), and BBL (`T20I`) to `scope = 'INTERNATIONAL'` merely because of `format`!
- **Recommendation:**
  1. Never infer `INTERNATIONAL` scope purely from `ODI`/`TEST`/`T20I` when resolved `home`/`away` teams have `team_scope = 'DOMESTIC'` or `'FRANCHISE'`, or when `seriesContext` matches known non-Indian domestic leagues (`Plunket Shield`, `Sheffield Shield`, `WNCL`, `BBL`, `WBBL`, `PSL`, `BPL`, `CPL`, `SA20`, `ILT20`, `The Hundred`, `County Championship`, `Vitality Blast`, `Super Smash`, `CSA`, `Ford Trophy`, `One-Day Cup`).
  2. Restrict `scope = 'INTERNATIONAL'` when both teams resolve to national/international teams (`home.teamScope() == "INTERNATIONAL"` and/or explicit international series patterns) rather than raw provider format strings.
  3. Add verified Indian local/franchise aliases or domestic hints so `Mumbai Royals vs Kadhamba Kings Goa` isn't labeled `T20I`.

### F.3 Relevance & Importance Ordering (Applied Before `LIMIT/OFFSET`)
- **Problem:** Pure `ORDER BY m.scheduled_at ASC, m.id ASC` puts 03:15 UTC Vijay Hazare matches (and 00:00 UTC WNCL / 2-day-old Plunket Shield) ahead of `Sri Lanka vs India`.
- **Recommendation:**
  1. **Add deterministic SQL relevance tier expression (`relevance_tier` CASE expression) in `CricketMatchRepositoryImpl.java` ahead of `scheduled_at`:**
     - **Tier 1 (Priority 1):** Verified India Senior Men's International (`is_india_match = TRUE AND india_category = 'MENS_INTERNATIONAL'`)
     - **Tier 2 (Priority 2):** Verified India Senior Women's International (`is_india_match = TRUE AND india_category = 'WOMENS_INTERNATIONAL'`)
     - **Tier 3 (Priority 3):** Major ICC / Multi-nation International Tournaments (`scope = 'INTERNATIONAL'` + `World Cup` / `Champions Trophy` / `Asia Cup` / `WTC` / `Ashes`)
     - **Tier 4 (Priority 4):** India U19 / India A (`india_category IN ('INDIA_A', 'YOUTH_U19')`) & Other Senior Internationals (`scope = 'INTERNATIONAL'` excluding miscategorized domestic)
     - **Tier 5 (Priority 5):** Major Franchises (`IPL` / `WPL` = `FRANCHISE_INDIA`, then `FRANCHISE`)
     - **Tier 6 (Priority 6):** Indian Domestic (`DOMESTIC_INDIA`) and Other Domestic (`DOMESTIC` / `UNKNOWN`)
  2. **Within each tier:**
     - For `LIVE`: Tier ASC → Fresh/verified live before stale → `scheduled_at ASC` (or live progress).
     - For `UPCOMING` (`SCHEDULED`): Consider **near-term window + tier** (e.g., today/next 48h senior India/International first, or `relevance_tier ASC, scheduled_at ASC`) so Dec 19 `Sri Lanka vs India` immediately sits in **Top 3** of Page 1 rather than #59 on Page 3!
     - Provide an explicit optional `sort=importance|chronological` param (default `importance` on Cricket Centre Live/Upcoming so existing chronological expectations aren't violated silently if a user switches sort).
  3. **Frontend (`CricketCentre.tsx`):** Stop blindly calling `sortMatchesChronologically(merged)` over server-ranked `LIVE` results! Trust server relevance order (or mirror the exact deterministic tier comparator in `cricketUtils.ts` when merging/filtering client collections) and **remove `hasActiveCricketFilters` bypass cleanly** or apply consistent server-backed sorting so `?india=1&tab=live` and unfiltered `Live` always surface `Sri Lanka vs India` first!

### F.4 Cross-Provider & Within-Provider Deduplication
- **Problem:** 8 duplicate pairs (16 rows) in `LIVE` + duplicate `South Africa Women vs India Women` rows on upcoming dates.
- **Recommendation:**
  1. Audit `CricketProviderMappingService` matching tolerance for **reversed home/away** (`A vs B` vs `B vs A`, especially when one provider puts `"Hyderabad (India)"` vs `"Hyderabad"`), **format mismatch (`ODI` vs `NULL`, `T20I` vs `T20`, `TEST` vs `NULL`)**, and **multi-day start-date drift (`24h` drift in Plunket Shield)**.
  2. Investigate why `BIGBALLS` itself inserted two different provider UUIDs for `South Africa Women vs India Women` at identical timestamps (`2026-12-16 08:00`, `12-19 12:00`, etc.) and collapse confirmed duplicates via canonical mapping without deleting valid distinct fixtures.

### F.5 Alias-Aware & Team-Pair Search (`"IND vs SL"`, `"IPL"`, `"IND"`)
- **Recommendation:**
  1. Expand a user search query `q` in backend `CricketMatchRepositoryImpl` (using normalized query parsing) to handle `"A vs B"` / `"A v B"` / `"A - B"` symmetrically: require **both** side A and side B tokens/aliases to match either `(home, away)` or `(away, home)`.
  2. Expand known short codes & tournament acronyms (from `cricket_team_aliases` + controlled alias map like `IND -> India`, `SL -> Sri Lanka`, `SA / RSA -> South Africa`, `AUS -> Australia`, `IPL -> Indian Premier League`, `WPL -> Women's Premier League`) using **word-boundary / team-ID matching** instead of bare `%ind%` substring matching (so `IND` matches `team-in-*` / `India` rather than `Windies` or `Indonesia`).
  3. Mirror lightweight token/`vs`-order-agnostic matching in `cricketUtils.ts` `filterCricketMatches`.

### F.6 Priority Polling & Big Balls / Highlightly Quota Stewardship
- **Recommendation:**
  1. **Automatic priority classification without relying on empty `CRICKET_PRIORITY_SERIES`:** In `CricketAdaptiveScheduler.states(...)` (or `CricketSchedulerProperties.isPriority(...)`), classify a match as **priority** (`30s` refresh + live reserve eligibility) whenever `isIndiaMatch && indiaCategory IN ('MENS_INTERNATIONAL', 'WOMENS_INTERNATIONAL')` OR `series` matches `CRICKET_PRIORITY_SERIES` / major ICC tournaments. Do **not** give Vijay Hazare domestic matches priority live polling.
  2. **Preserve Highlightly (`80/day`) strictly for value-add tasks:** Currently Highlightly hits `80/80` by `09:45 UTC` because `hl_discovery`, `completed_discovery`, `datasets` (highlights/standings), and `series` burn through the 70 normal calls before late-day international matches finish. Restrict routine discovery/completed sweeps to Big Balls (`1,500/day`) whenever Highlightly normal budget drops below threshold, preserving Highlightly live reserve (`10+` calls) + `live` scorecard/detail enrichment specifically for **Priority International** matches (`Sri Lanka vs India`, `SA Women vs IND Women`).
  3. **Live score enrichment:** When `BigBalls` bulk live score lacks overs/wickets (`overs=null, wickets=null` as seen on `68a51f26`), enqueue priority matches first for detail/scorecard refresh (`refreshMatchDetail` / `refreshScorecard`) before unmapped domestic games consume `liveDetailLookupLimit = 3`.

### F.7 Real-Time SSE & Stale Indicators
- Preserve existing `CricketSseService` fan-out (`CRICKET_MATCH_UPDATED`), and ensure that once priority live matches poll via Big Balls on `30s` intervals, score changes on `cricket_matches` emit SSE events immediately—even when Highlightly is down—and `cricket_live_state` / `scorecard_available` display an honest provider freshness timestamp rather than mixing stale `09:41Z` Highlightly innings data with `10:01Z` Big Balls totals without attribution.

---

## 8. Exact Files Expected to Change (During Approved Implementation)

### Backend (`services/api/src/main/java/com/earthpulse/api/cricket/...`)
1. `repository/CricketMatchRepositoryImpl.java` — Add deterministic SQL relevance tier `ORDER BY` (before `scheduled_at ASC`), optional `sort` parameter, multi-category/national-team filter support, and tokenized/alias-aware `q` predicate (including `vs` pair matching & `cricket_team_aliases` lookup).
2. `model/CricketMatchFilter.java` — Add `sort` / `indiaGroup` (or comma-list categories) cleanly with backward-compatible constructor(s).
3. `controller/CricketController.java` — Expose optional `sort` / `indiaGroup` query params on `/matches` and `/live`.
4. `service/CricketMatchReadService.java` — Include new filter/sort fields in cache key (`buildMatchListCacheKey`), preserve SQL relevance order.
5. `service/CricketTeamIdentityService.java` — Fix `scope = "INTERNATIONAL"` over-promotion on `ODI`/`TEST`/`T20I` for domestic/franchise leagues (`Plunket Shield`, `WNCL`, `BBL`, etc.) and Indian local leagues (`Mumbai Royals vs Kadhamba Kings Goa`).
6. `service/CricketProviderMappingService.java` & `service/CricketMatchRefreshService.java` — Fix unmerged domestic/women's/BigBalls-internal duplicates (team order reversal, `(India)` suffix, `null` vs `ODI`/`T20I` format, 24h multi-day drift); prioritize Senior India/International detail & scorecard lookups over domestic bulk items; prioritize Big Balls for discovery so Highlightly `80/day` isn't exhausted by 09:45 UTC.
7. `scheduler/CricketAdaptiveScheduler.java` & `scheduler/CricketSchedulerProperties.java` — Treat `MENS_INTERNATIONAL` / `WOMENS_INTERNATIONAL` India matches (and ICC tournaments) as automatic priority (`30s` refresh), independent of empty `CRICKET_PRIORITY_SERIES`.

### Database / Migrations (`services/api/src/main/resources/db/migration/...`)
- **Additive only if needed (after checking indexes with `EXPLAIN ANALYZE`):** Composite partial/expression index on `cricket_matches (status, is_india_match, india_category, scope, scheduled_at)` if query plans warrant it, plus safe non-destructive cleanup/linking of already-persisted duplicate rows via `cricket_provider_mappings`.

### Frontend (`apps/web/src/...`)
1. `features/sports/cricketTypes.ts` & `features/sports/cricketApi.ts` — Pass `sort` / national-team filter params to `/matches` and `/live`.
2. `features/sports/cricketUtils.ts` — Add deterministic relevance comparator matching backend tiers, handle `"A vs B"` / alias expansion in `filterCricketMatches`, add clean India quick-preset / category definitions (`India National` vs `India Domestic` vs `IPL/WPL`).
3. `components/sports/CricketCentre.tsx` — Surface India tier chips (`All India`, `National Teams`, `Men's Int'l`, `Women's Int'l`, `Domestic`, `IPL/WPL`) directly above/within the primary filter row when `India matches` (`india=1`) is active (instead of burying them inside `More filters`); use relevance ordering on `LIVE` and `UPCOMING` instead of unconditionally overwriting with `sortMatchesChronologically`.

---

## 9. Safe Implementation Phases

| Phase | Scope | Risk & Rollback |
|---|---|---|
| **Phase 2: Relevance Ordering & India National Quick-Filters** | SQL `CASE` relevance ordering in `CricketMatchRepositoryImpl` + `CricketCentre.tsx` preserving relevance sort + promoting India sub-pills (`National` / `Men's Int'l` / `Women's Int'l` / `Domestic`) when `india=1`. | **Lowest risk / highest user impact.** Pure read/UI change; zero provider/schema risk. `Sri Lanka vs India` immediately moves from #24/#34 to **#1** in `Live`, and Dec 19 ODI moves from #59 to **Top 3** in `Upcoming`. |
| **Phase 3: Team Scope Classifier & Alias-Aware Search** | Fix `TEST`/`ODI`/`T20I` -> `INTERNATIONAL` over-promotion for `Plunket Shield`, `WNCL`, `BBL`; add symmetric `"IND vs SL"`, `IND`, `IPL`, alias-aware search in SQL + frontend. | **Low risk.** Verified via parameterized unit & repository tests against existing DB snapshot. |
| **Phase 4: Duplicate Reconciliation & Scorecard/Score Normalization** | Strengthen `CricketProviderMappingService` (`(India)` suffix, reversed home/away, `null` vs `ODI`/`T20I`, multi-day offset); investigate BigBalls duplicate `SA Women vs IND Women` IDs; ensure live scores/live-state show honest provider attribution when Highlightly freezes. | **Medium risk.** Audit each candidate cluster before merging; never auto-delete ambiguous fixtures. |
| **Phase 5: Priority Polling & Quota Conservation** | Auto-mark India senior international matches as scheduler `priority=true`; bias BigBalls (`1,500/day`) for scheduled/completed discovery; conserve Highlightly (`80/day`) for live scorecards/priority matches. | **Medium risk.** Quota-guarded; test with mocked clocks/quotas before enabling scheduler. |

---

## 10. Verification & Test Plan

1. **PostgreSQL Query Plan & Ranking Check (Local Dev DB):** Run `EXPLAIN ANALYZE` on the updated `CricketMatchRepositoryImpl` native SQL with `status='LIVE'`, `indiaOnly=true`, and `status='SCHEDULED'` to verify sub-10ms execution and exact placement of `68a51f26-2c5e-456d-b561-8197ae6ca411` (`Sri Lanka vs India` = Row 1) and `3a965379` (Dec 19 ODI in Top 3).
2. **Backend JUnit 5 & Integration Tests (`services/api`):**
   - Test `CricketMatchRepositoryImpl`: ranking tiers (`MENS_INTERNATIONAL` > `WOMENS_INTERNATIONAL` > `OTHER_INTERNATIONAL` > `DOMESTIC_INDIA`), `IND vs SL` / `SL vs IND` / `IPL` / `IND` search avoiding false positives (`Windies`, `Indonesia`), and `indiaCategory` filtering.
   - Test `CricketTeamIdentityService`: Plunket Shield (`TEST`), WNCL (`ODI`), and Big Bash (`T20I`) remain `DOMESTIC`/`FRANCHISE`, not `INTERNATIONAL`.
   - Test `CricketProviderMappingService`: link `(India)` suffix & reversed home/away pairs while refusing distinct matches.
   - Test `CricketAdaptiveScheduler` / `CricketRefreshPolicy`: `MENS_INTERNATIONAL` India match automatically resolves `priority = true` (`30s` live interval) even with empty `CRICKET_PRIORITY_SERIES`.
3. **Frontend Vitest & Build (`apps/web`):**
   - Test `cricketUtils.ts`: relevance sorting, `IND vs SL` / `SL vs IND` filtering, URL round-trip for `?india=1&tab=live`.
   - Test `CricketCentre.test.tsx`: `?india=1&tab=live` displays `Sri Lanka vs India` first above Vijay Hazare rows, keeps India category chips accessible, and handles server pagination cleanly on `Upcoming`.

---

## 11. Expected User Experience (Before vs After)

- **Before (`/sports/cricket?india=1&tab=live`):** User sees a wall of 21 Vijay Hazare domestic matches (many duplicated twice from Big Balls & Highlightly) plus duplicate Women's ODI cards; `Sri Lanka vs India` sits dead last at **#24 of 24** (`#34` unfiltered), `IND vs SL` search returns **0 matches**, and Dec 19 ODI sits on **Page 3 (#59)** of `Upcoming`.
- **After:**
  - Opening `/sports/cricket?india=1&tab=live` (or unfiltered `/sports/cricket`) places **Sri Lanka vs India (`MENS_INTERNATIONAL`) #1**, followed by **South Africa Women vs India Women (`WOMENS_INTERNATIONAL`, deduplicated to 1 card)**, then other senior internationals, and finally cleanly deduplicated Vijay Hazare domestic cards—or users can tap **National Teams** / **Men's Int'l** directly in 1 click without opening `More filters`.
  - Searching `"IND vs SL"`, `"SL vs IND"`, `"IND"`, or `"IPL"` returns accurate matches immediately.
  - Senior India matches receive priority Big Balls 30s live polling and preserved Highlightly live reserve for scorecards/details.

---

## 12. Verified Facts vs Hypotheses

| Claim | Classification | Evidence |
|---|---|---|
| `Sri Lanka vs India` (`68a51f26-2c5e-456d-b561-8197ae6ca411`) exists in DB as `LIVE`, `ODI`, `MENS_INTERNATIONAL` | **Verified** | PostgreSQL `cricket_matches` & `cricket_teams` read-only queries (`2026-12-16`) |
| `Sri Lanka vs India` is ranked #24/24 under `india=1` (`#34/37` unfiltered) and Dec 19 ODI is #59/283 (`#126/503` unfiltered) | **Verified** | PostgreSQL `ROW_NUMBER()` queries matching `CricketMatchRepositoryImpl.java:98` (`ORDER BY m.scheduled_at ASC NULLS LAST, m.id ASC`) |
| `CricketCentre.tsx` re-sorts `LIVE` & `UPCOMING` results via `sortMatchesChronologically(...)` and hides India sub-categories inside `More filters` | **Verified** | `apps/web/src/components/sports/CricketCentre.tsx:756–792, 1667, 1824–1829` |
| `is_india_match=true` encompasses 62 India teams (39 domestic, 17 franchise, 6 national) and 290/327 upcoming + 21/24 live India matches are domestic | **Verified** | `CricketMatchRepositoryImpl.java:276–279` + PostgreSQL group queries |
| 8 duplicate headline pairs (16 rows) are live right now; NZ Plunket Shield, WNCL, BBL are marked `scope=INTERNATIONAL` | **Verified** | PostgreSQL `LIVE_DUPLICATES_CHECK` & `MISCLASSIFIED_LIVE` + `CricketTeamIdentityService.java:251–256` |
| `HIGHLIGHTLY` exhausted `80/80` requests on `2026-12-14`, `12-15`, and `12-16` (`DOWN` since `09:45:26Z`), freezing `cricket_live_state` (`112/0` at `09:41:45Z`) while `BIGBALLS` had `198/1500` and updated summary `score` to `138` at `10:01:47Z` | **Verified** | `cricket_provider_usage`, `cricket_provider_health`, `cricket_live_state`, `cricket_matches`, `CricketQuotaProperties.java` |
| `CRICKET_PRIORITY_SERIES` defaults to empty `""`, so priority `30s` polling relies on env configuration | **Verified** | `CricketSchedulerProperties.java:65, 298–308` & `CricketAdaptiveScheduler.java:578` |
| `q="IND vs SL"` returns 0 matches and `q="IPL"` uses literal `LIKE` without `cricket_team_aliases` lookup | **Verified** | PostgreSQL test queries (`SEARCH_IND_SL=0`) + `CricketMatchRepositoryImpl.java:289–304` + `cricketUtils.ts:660–670` |
| Big Balls has two distinct provider IDs for identical-timestamp `SA Women vs India Women` rows (`e78033c3` & `f25e1331`) due to upstream provider series/fixture duplication rather than local ID generation | **Hypothesis** *(needs raw Big Balls payload inspection during Phase 4 before auto-merging)* | Distinct `provider_id` UUIDs observed in `SA_W_DUPS` PostgreSQL query |
| Deployed Render environment also leaves `CRICKET_PRIORITY_SERIES` unset or insufficient for senior bilateral series | **Hypothesis** *(local default is `""`; Render env vars were not queried directly)* | Observed in `CricketSchedulerProperties.java:65` and `cricket_live_state` staleness |

# EARTHPULSE Cricket — Phase 8.0 Audit
## Polling, Match Discovery & Data Enrichment (read-only)

| Field | Value |
| --- | --- |
| Phase | 8.0 — audit only |
| Mode | **Strictly read-only.** No code, migration, deployment, commit, push, provider call, quota consumption, or scheduler toggle was performed. |
| Environment | Local stack — Next.js `:3000`, Spring Boot `:8080`, PostgreSQL `127.0.0.1:5433/earthpulse` |
| Evidence window | 2026-12-14 → 2026-12-15 (IST), stored rows, checkpoints, usage tables and logs |
| Trigger | "An important upcoming match (India vs Sri Lanka ODI) is not surfaced reliably" |
| Verified example | Match `68a51f26-2c5e-456d-b561-8197ae6ca411` — `Sri Lanka vs India`, ODI, `M Chinnaswamy Stadium, Bengaluru`, 2026-12-16 14:00 IST, series `Sri Lanka tour of India` |
| Deliverable | This report only (A–K below). No remediation was applied. |

Every finding below names the source file, the class/method, the configured value, the observed evidence, the user impact and a recommended direction. Recommendations are **proposals for the next phase**, not implemented changes.

---

## 0. Executive summary

1. **The India vs Sri Lanka ODI is discovered, persisted, correctly typed and still refreshing.** It exists once, `status=SCHEDULED`, `format=ODI`, provider `BIGBALLS` (cross-mapped to Highlightly series `hl-53522842`), `created_at 2026-12-14 22:07 IST`, `updated_at 2026-12-15 15:08 IST`.
2. **It is invisible because the public read path is a chronological, 50-row-capped first page, and the UI builds the Upcoming experience from exactly that page.** The match sits at **row 69 of 533** non-overdue SCHEDULED rows (row ~52 of 374 unique fixtures after deduplication; the raw position drifts as matches start). `limit` is clamped to 50 server-side and the frontend requests a single page with no pagination.
3. **Duplicate fixtures materially inflate the ranking problem.** 115 duplicate groups = **182 excess rows (26% of the table)**. Duplicates are *detected* (`cricket_discrepancies`) but never merged or suppressed, so they occupy the earliest pages twice or three times.
4. **Every curated path also truncates:** the "Tomorrow" preset fetches `limit=24` for a day that holds 72 stored rows (ODI at index 60), the "India only" chip fetches 24 of 315 India fixtures in chronological order, and the homepage strip asks for 5. Only free-text search (`q=Sri Lanka`) and the series filter currently reach the fixture.
5. **A second, independent defect:** the same tour's 2026-12-22/24/27 fixtures are stored with `format=NULL` (provider format blank; series name carries no format token), so any format filter silently drops them.
6. **Discovery itself has a horizon gap.** Date windows cover D+0, D+1, D−1 plus one of D+2…D+7 per run and, on alternate runs, one of D+8…D+14. **D+15…D+30 is never date-queried.** Beyond that horizon, only 2 rotating "priority" series are expanded per 6 h, so far-future coverage depends on a series name containing India/IPL/Ranji/ODI/T20… tokens.
7. **Provider caps create silent truncation.** BigBalls date discovery is `limit=50` with no pagination (`/v1/cricket/matches` exposes only `limit`, `date`, `series`). Several dates are stored at **exactly 50 rows** (12-21, 12-24, 12-27, 12-29), a strong saturation signal. Highlightly is capped at 2 pages × 50 per date.
8. **Highlightly is effectively offline for most of the day.** Daily budget 80 (normal limit 70 after reserve) was fully consumed before 15:11 IST; health shows `DOWN`, **96 consecutive failures**, `HIGHLIGHTLY daily request budget exhausted`. 102 requests were skipped. Worse, a budget-exhausted window returns "fresh" without calling the provider, so starvation is recorded as success and the next Highlightly discovery opportunity is deferred 90 minutes.
9. **Enrichment coverage is thin:** 9 of 102 completed matches have an AVAILABLE scorecard (63 scorecard rows in total; 43 completed matches have no row at all), 50 rows are `UNAVAILABLE_ON_PROVIDER`, 1 player, 1 standing row, and only 6 highlights. **466 of 577 BigBalls rows have `series_id = NULL`**.
10. **The scheduler is not broken — prioritisation and the read model are.** Tick 30 s, lease 300 s, every job checkpoint recent (only `sched:datasets` failed), BigBalls `UP`, 386/1500 daily requests used. The platform discovers far more cricket than it can rank, deduplicate or display.

> **Bottom line:** discovery succeeded for the flagship fixture; the failure is a *read-model and prioritisation* failure amplified by duplicates, provider caps, a starved second provider and unranked enrichment. See §I for the causal chain and §J/§K for the ranked remediation.

---

## A. Scheduler and polling matrix

### A.1 Tick mechanics

| Concern | Configured value | Source | Evidence / note |
| --- | --- | --- | --- |
| Master switch | `earthpulse.cricket.scheduler.enabled=${CRICKET_SCHEDULER_ENABLED:false}` | `application.yml:190`, `CricketSchedulerProperties.java:20` | Locally enabled (checkpoints show runs); default off in repo config |
| Task scheduler | single-thread `ThreadPoolTaskScheduler`, daemon, `removeOnCancelPolicy` | `CricketSchedulerConfiguration.java` | One tick at a time; overlaps skipped |
| Tick cadence | 30 000 ms fixed delay | `CricketSchedulerProperties.java:23` | `CRICKET_SCHEDULER_TICK_MS` |
| Initial delay | 15 000 ms | `:26` | |
| Distributed lease | TTL 300 s, owner id from prop | `:29-33`, `CricketSchedulerLeaseService` | `LOCKED` when another instance holds it |
| Overlap guard | `inFlight.compareAndSet` | `CricketAdaptiveScheduler.java:203-217` | Increments `overlap_skipped` |
| Failure backoff | base 5 000 ms, max 900 000 ms, jitter; 429 floor higher | `CricketBackoffPolicy.java:25-40` | No tight retry loops |
| Provider cooldown | exponential until success | `CricketAdaptiveScheduler.java:506-538` | Per-provider in-memory + recovered from health on restart |

### A.2 Job matrix (what runs, when, how much)

| # | Job | Entry point | Due rule | Base cadence | Per-run bound | Budget gate | Last observed (IST) |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 0 | Live refresh | `refreshDecision` step 1 → `dataService.refreshLiveSnapshot(50)` | active play exists **and** `nextLiveRefreshAt` passed | LIVE 60 s; priority series 30 s; break 240 s; intermission 720 s | 50 live rows | per-call quota acquire (priority flag) | runs whenever live rows exist |
| 1 | Upcoming fixture discovery | step 2 → `refreshUpcomingDiscovery(50, cursor, bb, hl)` | `nextFixtureRefreshAt` | D+0/D+1 soonest: 5 min (<60 min), 30 min (<24 h), 12 h (>24 h), 15 min if no scheduled | 50 rows/provider/window; 5 dates/run max | `hasNormalBudget` checked per date | `sched:upcoming` OK, cursor 27, 15:09 |
| 2 | Completed discovery + selective scorecard enrichment | step 3 → `refreshCompletedFixtures(50, …)` | `nextCompletedRefreshAt` | 60 min | 50; `liveDetailLookupLimit` detail lookups; 6 scorecard recovery | normal budget | `sched:completed` OK, 15:01 |
| 3 | Series/league catalogue | step 4 → `refreshSeriesCatalogue(50, cursor, …)` | `nextSeriesRefreshAt` | 6 h (`CRICKET_DISCOVERY_SERIES_MS`) | **2 BigBalls series queries**; 1 Highlightly league page (offset `(cursor%4)*50`) | normal budget | `sched:series` OK, cursor 1, 11:45 |
| 4 | Reconcile + stale repair + scorecard recovery | step 5 | `nextReconcileAt` | 60 min | 3-day→14-day window; 8 stale lookups; 6 scorecards | per-call | `sched:reconcile` OK, 15:01 |
| 5 | Supporting datasets (highlights/standings) | step 6 → `hydrateSupportingDatasets(cursor, 50)` | `nextDatasetHydrationAt` | 6 h (shares series interval) | 1 dataset per run, alternating cursor parity | Highlightly normal budget + not marked unsupported | `sched:datasets` **FAILED**, cursor 1, 11:45 |
| 6 | Highlightly discovery window marker | step 2/3 flag | after HL window used | 90 min | — | — | `sched:hl_discovery` OK, 14:00 |
| 7 | Retention purge | `maybePurgeRetention` | `nextRetentionAt` | 24 h | bounded delete | — | not material for this audit |

**Per-run request cost (normal path, both providers):**
upcoming = up to 5 BigBalls date calls + up to 5 dates × 2 Highlightly pages; completed = 1 BigBalls finished call + few details + 2 Highlightly dates; series = 2 BigBalls series calls + 1 Highlightly leagues page; datasets = 1 call (highlights or standings).

### A.3 Scheduler observations

* **Liveness is good, work selection is not.** Every scheduled job has a persisted checkpoint and recent run; `sched:datasets` is the only FAILED marker, and that failure is a *dataset capability* failure (standings/highlights), not a crash.
* **No job is prioritised by match importance.** The only importance signal is `CRICKET_PRIORITY_SERIES`, default **empty**, and it only shortens the *live* interval from 60 s to 30 s (`CricketRefreshPolicy.java:100-101`, `CricketSchedulerProperties.java:65-66`). It has no effect on discovery, ranking, display or enrichment.
* **Window rotation is per-run, not per-match.** `upcomingWindowCursor` advances once per fixture run and is persisted (`CricketAdaptiveScheduler.java:372-375`), so "which days get discovered" is a function of tick history, not of what the user needs.
* **Backoff is global per provider.** A Highlightly budget exhaustion puts the whole provider in cooldown, which also removes Highlightly from *completed* discovery, *series* discovery and *datasets* — even though BigBalls could still serve fixtures.

---

## B. Provider capability matrix

| Capability | BigBalls | Highlightly | Notes / limits |
| --- | --- | --- | --- |
| Base URL | `BIGBALLS_BASE_URL` (default `https://api.bigballsdata.com`) | `HIGHLIGHTLY_BASE_URL` (default `https://cricket.highlightly.net`) | Keys from env only; never logged |
| Fixtures by date | `GET /v1/cricket/matches?date=&limit=` | `GET /matches?date=&limit=&offset=` | BB: **no offset** → hard 50/date; HL: paged but app caps 2 pages |
| Fixtures by series | `GET /v1/cricket/matches?series=&limit=` | — (leagues + dates instead) | BB series param is the discovery lever for D+15+ |
| Match detail | `GET /v1/cricket/matches/{id}` | `GET /matches/{id}` | BB is primary for identity/format |
| Live state | `GET /v1/cricket/matches/{id}/state` | — | BB authoritative for live score |
| Finished scores | `GET /v1/scores` (finished feed) | — | Discovery of completed BB matches |
| Scorecard | `GET /v1/cricket/matches/{id}/scorecard` | — (no scorecard endpoint used) | 50 stored rows `UNAVAILABLE_ON_PROVIDER` |
| Series catalogue | `GET /v1/cricket/series` | `GET /leagues` | BB catalogue drives the 2-series rotation |
| Standings | — | `GET /standings` | Returns **401** on current plan (prior audit); stored standing rows = 1 |
| Players | `GET /v1/cricket/players/{id}` | `GET /players`, `/players/{id}` | Player rows = 1, mapping rows = 1 |
| Highlights | — | `GET /highlights`, `/highlights/{id}` | Stored highlights = 6, all match-linked |
| Observed health | `UP`, 386 successes today, 0 consecutive failures | **`DOWN`, 96 consecutive failures**, last success 14:01 IST, error `daily request budget exhausted` | `cricket_provider_health` |
| Effective role today | Primary discovery + live + scorecards | Secondary fixtures, series catalogue, standings/highlights | HL is starved after ~80 requests |

**Gap:** no capability negotiation. The scheduler treats both providers as interchangeable "fixture providers" and only partially records dataset-level unsupported states (`CricketDiscoveryCheckpointService.STATUS_UNAVAILABLE_UNSUPPORTED`). Highlightly's 401 standings state is not reflected in `sched:datasets` (it shows FAILED, but `dataset:standings:HIGHLIGHTLY` still reads `OK` from an earlier run).

---

## C. D+0 → D+30 discovery calendar

### C.1 Window rotation (what the scheduler asks for)

`CricketMatchRefreshService.prioritizedUpcomingDates` (`:1432-1445`):

```text
always:  today (D+0), tomorrow (D+1), yesterday (D−1)
near:    D + (2 + cursor % 6)          → one of D+2 … D+7 per run
far:     if cursor is odd: D + (8 + (cursor / 2) % 7)  → one of D+8 … D+14
never:   D+15 … D+30
```

Cursor is persisted (`sched:upcoming`, currently **27**) and advances every fixture run (`CricketAdaptiveScheduler.java:372`).

| Cursor pattern | Days queried | Consequence |
| --- | --- | --- |
| Every run | D−1, D+0, D+1 | "Today/tomorrow" freshness is good |
| 6-run cycle | D+2 … D+7 | Each near day refreshed roughly every 6 runs (≈3 h at 30 min cadence, ≈3 days at 12 h cadence) |
| Odd runs only | D+8 … D+14 | Each far day refreshed roughly every 14 runs |
| **Never** | **D+15 … D+30** | Only reachable through 2-series rotation or the completed/stale paths |

### C.2 Stored inventory per IST day (non-terminal statuses)

| IST day | Stored rows | Unique fixtures | Discovery path available | Observation |
| --- | --- | --- | --- | --- |
| 2026-12-15 (D+0) | 31 | 29 | always | healthy |
| 2026-12-16 (D+1) | 75 | 56 | always | contains the India–Sri Lanka ODI at 14:00 |
| 2026-12-17 (D+2) | 42 | 40 | near window | |
| 2026-12-18 (D+3) | 9 | 9 | near window | |
| 2026-12-19 (D+4) | 70 | 47 | near window | tour ODI #3 14:00 |
| 2026-12-20 (D+5) | 8 | 8 | near window | |
| 2026-12-21 (D+6) | **50** | 24 | near window | **sat at provider limit 50** |
| 2026-12-22 (D+7) | 8 | 7 | near window | tour fixture `format=NULL` |
| 2026-12-23 (D+8) | 6 | 6 | far window (odd runs) | |
| 2026-12-24 (D+9) | **50** | 25 | far window | **sat at limit 50**; tour fixture `format=NULL` |
| 2026-12-25 (D+10) | 1 | 1 | far window | |
| 2026-12-26 (D+11) | 7 | 5 | far window | |
| 2026-12-27 (D+12) | **50** | 21 | far window | **sat at limit 50**; tour fixture `format=NULL` |
| 2026-12-28 (D+13) | 1 | 1 | far window | |
| 2026-12-29 (D+14) | **50** | 18 | far window | **sat at limit 50** |
| 2026-12-30 … 2027-01-14 (D+15 … D+30) | **0** | 0 | **no date window** | empty despite series rotation |
| 2027-01-15 … 2027-02-01 | **0** | 0 | none | empty |
| ≥ 2027-02-02 (beyond D+30) | **100** | — | series expansion only | far-future `T20I Cricket` fixtures exist while the near-far window is empty |

Notes:
* "Stored rows" are raw rows; "unique fixtures" dedupe on `(provider, headline, scheduled_at)`. The 26% duplicate rate is why 50 raw rows can represent only 18–25 fixtures.
* The four dates at exactly 50 rows are the strongest available evidence of **limit saturation**. Because `BigBallsCricketClient.fetchMatches` sends no offset and the endpoint exposes none, overflow on those dates has no recovery path in the current code.
* The calendar is **not horizon-shaped — it is series-shaped**: 0 fixtures between D+15 and D+30, yet **100 fixtures beyond D+30** (from 2027-02-02, all BigBalls, series bucket `T20I Cricket`). Those far-future rows can only have arrived through series expansion, which proves the 2-series rotation can reach months ahead while the deliberate D+15…D+30 date window is empty. Users therefore see a hole exactly where "next month" planning would look.

### C.3 Series-driven discovery (the only D+15+ path)

* BigBalls catalogue is filtered by name tokens (`india`, `ipl`, `wpl`, `ranji`, `vijay hazare`, `syed mushtaq`, `odi`, `t20`, `test`, `world cup`, `asia cup`) — `isPrioritySeriesCandidate`.
* Only **2** series are queried per 6 h run (`MAX_PRIORITY_SERIES_LOOKUPS = 2`), from a rotating pool; the cursor wraps at 16 (`seriesCatalogueCursor = (cursor + 1) % 16`), so a large eligible pool is revisited roughly every 8 runs ≈ 48 h.
* Falling back to literal series names `ICC`, `India`, `IPL`, `WPL`, `Ranji`, `Vijay Hazare`, `Syed Mushtaq` assumes the provider's `series` parameter tolerates those tokens. **Unverified without a provider call**; if matching is exact, most fallbacks are wasted quota.
* Highlightly's league catalogue is paged 4 × 50 by cursor; 88 of 138 local series are Highlightly placeholders with `match_count = 0`, i.e. catalogue rows without fixture expansion.

**Impact:** a marquee series that is not in the token-filtered pool and does not fall inside D+0…D+14 will simply not exist in the database until it enters the near window — even if it starts in three weeks. Users see an "empty" long-range calendar and conclude the product has no data.

---

## D. Match lifecycle (as implemented)

```mermaid
flowchart TD
    A[Scheduler tick 30 s] --> B{Lease acquired?}
    B -- no --> B1[LOCKED, return]
    B -- yes --> C[Due jobs]
    C --> D[Upcoming window: D-1, D0, D1, one near, maybe one far]
    C --> E[Completed window: last 2 days]
    C --> F[Series rotation: 2 series / 6 h]
    C --> G[Datasets: highlights or standings]
    D --> H[Quota guard: hasNormalBudget per date]
    H -- exhausted --> H1[break loop, return 'true' fresh]
    H -- ok --> I[Provider call -> DTO list]
    I --> J[Identity resolution]
    J --> K{Existing provider mapping?}
    K -- yes --> L[Update internal match row]
    K -- no --> M[Strong candidate search +-12 h]
    M -- 1 candidate --> N[Link internal row]
    M -- 0 or >1 --> O[New UUID row: duplicates possible]
    N --> P[Upsert teams/format/series/score]
    L --> P
    O --> P
    P --> Q[Change detector]
    Q -- material change --> R[Cache invalidate read:* + SSE event + PG NOTIFY]
    Q -- no change --> S[No event]
    P --> T[(cricket_matches + mappings)]
    T --> U[Read: ORDER BY scheduled_at ASC, limit <= 50, offset page]
    U --> V[Frontend: one page-0 fetch per collection]
    V --> W[Local filters + local pagination of 6]
    W --> X[User sees only the earliest 50 raw rows]
```

Key properties of the implemented lifecycle:
* **Discovery ≠ detail.** Fixture discovery upserts list payloads; per-match detail/live state is fetched only for live/completed paths and bounded recovery batches.
* **Dedup is advisory.** Identity resolution can *detect* ambiguity (`cricket_discrepancies`) but never merges or deletes.
* **Read model is unaware of importance.** No `priority`, `importance`, `is_featured`, `followers`, `series_tier` or `india_category` ordering exists in the query; only `scheduled_at ASC, id ASC`.
* **Cache/SSE are correct but irrelevant to ranking.** Prefix invalidation (`read:matches:`, `read:competitions:`, `read:live:`) and material-change SSE work as designed; they push *the same mis-ordered page* faster.

---

## E. Priority audit

### E.1 Discovery priority — **implicit and date-biased**

| Question | Current answer | Evidence | Impact |
| --- | --- | --- | --- |
| Is a marquee international treated differently from a domestic fixture? | **No.** All dates carry equal weight; only series *name tokens* matter for the 2-series rotation | `refreshUpcomingDiscovery` → `prioritizedUpcomingDates`; `isPrioritySeriesCandidate` | A flagship tour competes with dozens of domestic fixtures for page position and quota |
| Is there a configured priority series list? | `CRICKET_PRIORITY_SERIES` default empty; only affects live interval | `CricketSchedulerProperties.java:65-66`, `:298-311` | No lever to promote a tour without code/config change |
| Does D+15…D+30 get discovered? | No date window; only series rotation | `prioritizedUpcomingDates`; cursor math | Empty long-range calendar |
| Are all matches on a saturated date fetched? | No: BB has no offset, 50 cap | `BigBallsCricketClient.fetchMatches` | Silent fixture loss on busy days |
| Does HL quota starvation remove HL-only fixtures? | Yes, and silently | `syncHighlightlyDateWindow` (`:1344-1347`) | Missing internationals not covered by BB |

### E.2 Refresh priority — **live-first, then "closest start time"**

`CricketRefreshPolicy.plan` picks the smallest interval among active matches; if none are active, it picks the smallest upcoming interval (starting soon 5 min → within 24 h 30 min → far 12 h). This is sensible for liveness but **ignores importance**: a low-profile domestic match starting in 40 minutes forces 5-minute discovery, while the ODI tomorrow only influences the 30-minute bucket.

### E.3 Display priority — **chronological only, hard-capped**

| Layer | Implementation | Configured value | Impact |
| --- | --- | --- | --- |
| SQL ordering | `ORDER BY m.scheduled_at ASC NULLS LAST, m.id ASC` | `CricketMatchRepositoryImpl.java:92` | Earliest first; no importance signal |
| Page size | `Math.min(limit, 50)` | `:77` (and `:139` for competitions) | Cannot request > 50 |
| API default page | `page=0` | `CricketMatchFilter.safePage()` | Frontend never asks for page 1 |
| Controller params | status/format/from/to/series/q/team/category/indiaOnly/indiaCategory/scope/tz/page/overdue flags | `CricketController.java:97-120` | **No `sort`, `priority`, `importance`, `featured`** |
| Frontend upcoming | `fetchCricketMatches("SCHEDULED", 50)` once | `CricketCentre.tsx:1181-1186` | Fixed 50-row universe |
| Frontend "show more" | `visibleCount` from `PAGE_SIZE = 6` over that universe | `CricketCentre.tsx:1123, 1889-1900` | 6 at a time, exhausted at 50 |
| Homepage strip | `fetchCricketMatches("SCHEDULED", 5)` | `SportsPulseStrip.tsx:59-66` | Shows 5 earliest, whatever they are |
| Date preset | server query `limit=24`, `page=0` | `CricketCentre.tsx:1402-1428` | A 72-row day is truncated to 24 |
| India chip | `indiaOnly=true`, `limit=24`, chronological | same | 24 of 315 India fixtures |

### E.4 Enrichment priority — **recency and rotation, not prominence**

| Dataset | Ordering / selection | Cadence | Gate | Impact |
| --- | --- | --- | --- | --- |
| Scorecards | Completed feed, then bounded recovery batch 6/run | 60 min + recovery | BB normal budget | 9 AVAILABLE / 102 completed |
| Players | Single player refresh key | 24 h TTL | BB normal budget | 1 player stored |
| Standings | One Highlightly series per run, cursor over `hl-*` series | 6 h | HL budget + plan | 1 row; provider 401 |
| Highlights | Latest-first, date window | 10 min TTL / dataset run | HL budget | 6 rows total |
| Series metadata | 2 BB series + 1 HL league page per 6 h | 6 h | budget | 88 empty HL placeholders |

---

## F. Dataset enrichment matrix

| Dataset | Table | Rows | Coverage vs denominator | Mechanism | Cadence | Gate / failure mode |
| --- | --- | --- | --- | --- | --- | --- |
| Matches | `cricket_matches` | 691 | 577 BB + 114 HL rows; 60 internal matches mapped to both providers | Fixture windows + series rotation | 30 min – 12 h | quota, caps |
| Provider mappings | `cricket_provider_mappings` | 751 | BB 576, HL 175 | Identity resolution | per upsert | ambiguity → 31 HL rows confidence 0.4 |
| Series | `cricket_series` | 138 | BB 50, HL 88 (all `match_count=0`) | Catalogues | 6 h | HL league pages |
| Series mappings | `cricket_series_provider_mappings` | 138 | BB 50, HL 88 | `recordSeriesMapping` | per series | **466/577 BB matches have `series_id=NULL`** |
| Teams | `cricket_teams` / `cricket_team_provider_mappings` | 250 / 376 | canonical identity + aliases | `CricketTeamIdentityService` | per upsert | alias coverage |
| Live state | `cricket_live_state` | 135 | live/break matches | BB state endpoint | 30–60 s while live | provider cooldown |
| Scorecards | `cricket_scorecards` | 63 | 9 AVAILABLE / 102 completed; 43 completed have no row | Completed discovery + recovery batch | 10 min TTL, 60 min job | 50 `UNAVAILABLE_ON_PROVIDER` (32 HL, 18 BB) |
| Players | `cricket_players` / `cricket_player_provider_mappings` | 1 / 1 | negligible | On-demand detail | 24 h TTL | only requested player is stored |
| Standings | `cricket_standings` | 1 | negligible | 1 HL series per 6 h | 6 h | HL 401 on current plan |
| Highlights | `cricket_highlights` | 6 | 6 total for 102 completed matches | HL latest feed | dataset rotation | HL budget; 10 min TTL |
| Discrepancies | `cricket_discrepancies` | 629 | 585 mapping, 27 score, 17 status | conflict recording | reconcile | record-only, no merge |

**Enrichment assessment:** the platform persists *discovery* well and *editorial depth* poorly. A user can see a fixture list (over-truncated), but a completed match usually has no scorecard, a series page has no standings, and a player page cannot resolve beyond a single cached player.

---

## G. Quota allocation and consumption

### G.1 Configuration

| Provider | Daily budget | Live reserve | Normal limit | Reset | Source |
| --- | --- | --- | --- | --- | --- |
| BigBalls | 1 500 | 200 | **1 300** | 00:00 UTC (05:30 IST) | `CricketQuotaProperties.java:18-28` |
| Highlightly | 80 | 10 | **70** | 00:00 UTC | same |

`acquire(provider, priority)` uses `dailyBudget` for priority calls and `normalLimit` otherwise; on rejection it increments `skipped_count` and throws `CricketQuotaExceededException` (429-shaped) without calling the provider (`CricketQuotaService.java:48-77`).

### G.2 Observed usage (UTC day 2026-12-15, as of 15:11 IST)

| Provider | Requests | Success | Failure | Rate-limited | Skipped | Budget state |
| --- | --- | --- | --- | --- | --- | --- |
| BigBalls | 394 | 386 | 1 | 0 | 10 | 26% of daily budget, 30% of normal limit |
| Highlightly | **80** | 67 | 10 | 0 | **102** | **100% exhausted**; normal limit reached at 70 |

### G.3 Why Highlightly starves

* 80 requests/day ÷ ~20 live HL matches ≈ **4 polls per match per day**, versus a 60 s live cadence. The budget is structurally too small for live polling, discovery, series, datasets and scorecards on one account.
* Once `request_count >= 70`, `hasNormalBudget` is false. Every date loop `break`s immediately, but **returns `true`** (`syncHighlightlyDateWindow` catch-free path, `:1344-1365`), so:
  * the scheduler marks fixtures "fresh",
  * `hlWindowUsed` becomes true, deferring the next HL discovery window by 90 min,
  * health can still be marked success even though no data changed.
* Priority reserve (10) permits a small number of extra (live/priority) calls beyond the normal limit; the last recorded HL success was 14:01 IST, after which health stayed `DOWN`.

### G.4 Allocation verdict

| Dimension | Verdict |
| --- | --- |
| BigBalls budget | Adequate; no starvation observed |
| Highlightly budget | **P0 starvation** — daily plan cannot support the polling model |
| Reserve split | Reasonable in shape, but priority calls at 30–60 s exhaust 10 units in minutes |
| Observability | Good counters (`skipped`, `rate_limited`) but the *semantic* "fresh" result on a skipped window hides starvation from checkpoints |
| Cross-provider fairness | No failover logic: a HL-starved dataset is not retried through another provider (nor can it be for standings/highlights) |

---

## H. Database data-quality report

### H.1 Volume and distribution

| Metric | Value |
| --- | --- |
| Matches | 691 (BIGBALLS 577, HIGHLIGHTLY 114) |
| Status | SCHEDULED 560, COMPLETED 102, LIVE 23, ABANDONED 2, INNINGS_BREAK 2, POSTPONED 2 |
| Dual-provider matches | 60 |
| Non-overdue SCHEDULED | 533 raw / **374 unique** |
| Overdue SCHEDULED (start > 2 h ago) | 28 (sample time) |
| Null `format` | 71 — **all BigBalls** |
| Null `india_category` | 324 |
| Null `series_id` (BigBalls) | **466 / 577** |
| Null `series_id` (Highlightly) | 0 / 114 |
| Mappings with `no_matching_candidate` | 553 BB, 107 HL |
| Mappings with `ambiguous_candidates_not_merged` | 31 HL (confidence 0.4) |
| Single cross-provider candidate | 37 HL, 24 BB |

### H.2 Duplicate fixtures — the largest data-quality defect

| Metric | Value |
| --- | --- |
| Duplicate groups `(provider, headline, scheduled_at)` | **115** |
| Excess rows | **182 (26% of all rows)** |
| Example | `Railways vs Baroda`, 2026-12-19 09:00 IST: **3 BigBalls rows**, distinct provider ids, identical teams/category/series `ODI Cricket`, all created within 0.4 s |
| Reversed-order example | `Mali vs Gambia` and `Gambia vs Mali`, both 2026-12-18 18:30 IST |

**Mechanism (source-verified):**
* `CricketProviderMappingService.evaluateCandidate` rejects any candidate that already has a mapping for the incoming provider (`hasProviderMappingFor`, `:223-226`). Therefore a *second* provider record for the same real fixture from the *same* provider can never merge into the first row — by design.
* `isSameProviderDuplicate` (`:430-450`) exists, but it is only called inside `reconcileStoredMatches` to **record** an ambiguity discrepancy; it never merges or deletes.
* Team comparison is order-sensitive for names (`candidateNames.equals(incomingTeamNames)`) and sorted for canonical ids; reversed fixtures are only caught by the canonical path when both team ids resolve.
* Duplicate BigBalls ids are provider-side duplicates (three distinct ids for one fixture), which the pipeline treats as three legitimate matches.

**Impact:** duplicates (a) push real fixtures off page 0, (b) inflate every count and pagination total, (c) create double SSE notifications and double refresh work, (d) make "Upcoming" look repetitive.

### H.3 Null format and identity gaps

* The tour fixtures on 12-22/24/27 have a blank provider format and a series name (`Sri Lanka tour of India`) that contains no format token, so `CricketMatchFormat.from` yields `UNKNOWN`/null. Whatever the true format, any `format=` filter drops them entirely because the stored value is null.
* `India vs Sri Lanka` on 12-16 is correct (`ODI`) because the provider supplied it.
* Canonical team resolution works for the fixture (`home_team_id`/`away_team_id` set, `is_india_match=true`, `category=MENS`, `scope=INTERNATIONAL`, `india_category=MENS_INTERNATIONAL`).

### H.4 Read-query performance

`EXPLAIN (ANALYZE, BUFFERS)` for the SCHEDULED + exclude-overdue query uses the partial index `idx_cricket_matches_status_scheduled_at` (Index Scan → Incremental Sort, 24 rows, 0.14 ms, 33 shared hits). **Performance is not the problem; ordering and caps are.**

### H.5 Consistency checks

* 0 matches without any provider mapping.
* 0 matches without their own-provider mapping.
* 585 discrepancy rows reference a null `match_id` (mapping ambiguities), 44 reference real matches (27 score, 17 status).
* `cricket_scorecards` availability constraint is intact; 43 completed matches have no row at all (never attempted, not "failed").
* All 6 highlights carry a valid `match_id` (FK intact); the gap is coverage, not orphan links.
* No standings beyond 1, no player beyond the single cached record.

---

## I. Root cause: India vs Sri Lanka ODI is not surfaced

### I.1 What works (so we do not "fix" the wrong layer)

| Stage | Evidence | Verdict |
| --- | --- | --- |
| Discovery | Row exists; `created_at 2026-12-14 22:07 IST` | ✅ |
| Identity | `home_team_id`/`away_team_id` resolved; `is_india_match=true`; `india_category=MENS_INTERNATIONAL` | ✅ |
| Format | `format=ODI` | ✅ |
| Series link | `series_id=hl-53522842` (`Sri Lanka in India`, 2026) | ✅ |
| Freshness | `updated_at 2026-12-15 15:08 IST`; fixture refresh every 30 min (<24 h bucket) | ✅ |
| Detail endpoint | `/api/v1/cricket/matches/{id}` renders (used by Match Centre) | ✅ |
| Search | `q=Sri Lanka` → 17 rows incl. the fixture | ✅ |
| Series filter | `series=Sri Lanka tour of India` → 5 rows incl. the fixture | ✅ |

### I.2 The ranking failure (primary)

| Step | Value | Consequence |
| --- | --- | --- |
| Upcoming universe | 533 raw non-overdue SCHEDULED (374 unique) | Huge |
| Ordering | `scheduled_at ASC, id ASC` | Earliest first |
| Match position | **69 of 533** raw (≈52 of 374 unique) | Beyond any first page |
| Page 0 | `limit=50` → ends at 2026-12-16 **09:00 IST** | ODI at 14:00 not included |
| API page 1 | `page=1` **does** include it | Proof the data is one offset away |
| Frontend | one page-0 request, local "show more" within 50 | Unreachable |
| Homepage | `limit=5` | Never shown |
| "Tomorrow" preset | day has 72 rows, server asks `limit=24` | Unreachable (index 60) |
| "India only" chip | 315 India fixtures, asks `limit=24` chronological | Unreachable (domestic fixtures dominate) |

### I.3 The amplification failures

1. **Duplicates:** 182 excess rows mean the raw index is ~40% worse than the true fixture index. Deduplication alone would move the ODI from row 69 to row ~52 — still just outside page 0, which proves dedupe is necessary but not sufficient.
2. **Null format of the rest of the tour:** 12-22/24/27 drop out of format-filtered views.
3. **No importance signal:** the read model cannot distinguish an India international from a state U-23 fixture; both are just timestamps.
4. **Discovery horizon:** the fixture was found because it fell inside the D+0/D+1 window; a tour starting at D+20 would depend on the 2-series rotation.

### I.4 Reproduction (read-only, observed)

```text
GET /api/v1/cricket/matches?status=SCHEDULED&limit=50&excludeOverdue=true
  -> 50 rows, first = 2026-12-16 09:00 IST, ODI absent
GET /api/v1/cricket/matches?status=SCHEDULED&limit=50&excludeOverdue=true&page=1
  -> ODI present (row 69 overall)

GET ...&from=2026-12-16&to=2026-12-16&limit=24   -> total 72, ODI absent
GET ...&from=2026-12-16&to=2026-12-16&limit=50   -> total 72, ODI absent (index 60)
GET ...&indiaOnly=true&limit=24                 -> total 315, ODI absent

GET ...&q=Sri%20Lanka&limit=24                  -> 17 rows, ODI present
GET ...&series=Sri%20Lanka%20tour%20of%20India  -> 5 rows, ODI present
```

### I.5 Causal chain (one sentence per link)

Discovery inserted the correct row → identity/series/format resolved → but the read model sorts solely by start time and caps at 50 → the row is the 69th raw (~52nd unique) → the UI only ever fetches the first page (and smaller limits for presets/home) → every curated surface misses it → only explicit search/series navigation bypasses the cap → duplicates and null formats make the cut-off worse and less predictable.

---

## J. Bottleneck ranking

| ID | Severity | Bottleneck | Evidence | User impact | Direction |
| --- | --- | --- | --- | --- | --- |
| B-01 | **P0** | Chronological 50-row read model with no importance ranking | `ORDER BY scheduled_at`, `limit<=50`, one page-0 fetch | Marquee fixtures invisible; "Upcoming" is a wall of domestic games | Add importance/priority ordering + keyset-paginated "upcoming feed" |
| B-02 | **P0** | No pagination in the Upcoming UI | `visibleCount` over a fixed 50-row array | Beyond 50 rows nothing is reachable | Server-driven pagination or infinite scroll |
| B-03 | **P0** | Highlightly budget 80/day vs polling model | 80/80 used, 102 skipped, 96 failures, `DOWN` | HL-only fixtures/series/standings/highlights stale all day | Re-budget, throttle by freshness need, or move to a higher plan |
| B-04 | **P1** | Duplicate fixtures never merged | 115 groups / 182 excess rows; same-provider guard rejects candidates by design | Duplicates crowd pages, double counts, SSE noise | Same-provider dedupe + canonical merge + unique index |
| B-05 | **P1** | Date-biased discovery horizon D+15…D+30 | `prioritizedUpcomingDates` never exceeds D+14 | Long-range calendar appears empty | Add horizon-aware windows/series follow |
| B-06 | **P1** | Provider date caps with no pagination (BB 50, HL 2×50) | 4 dates at exactly 50 rows | Silent fixture loss on busy days | Series/competition expansion for saturated dates; HL offsets for BB |
| B-07 | **P1** | Null format on tour fixtures | 71 null formats, all BB; 3 tour fixtures null | Format filters hide real fixtures | Series-level format inference + backfill rule |
| B-08 | **P1** | Enrichment starvation (scorecards/players/standings/highlights) | 9/102 scorecards, 1 player, 1 standing, 6 highlights | Match pages look empty; no depth | Prioritise enrichment for ranked fixtures; batch by series |
| B-09 | **P1** | Series linkage missing for BigBalls rows | 466/577 `series_id=NULL` | Series pages/competitions undercount; navigation dead ends | Map BB series names to catalogue ids on upsert |
| B-10 | **P2** | "Budget exhausted" reported as fresh | `sync*DateWindow` returns true after `break` | Scheduler believes it is healthy; 90 min deferral | Distinguish `SKIPPED` from `FRESH` |
| B-11 | **P2** | Priority config empty / live-only | `CRICKET_PRIORITY_SERIES` default empty | No operator lever to promote a tour | Define priority series/tiers in config |
| B-12 | **P2** | 28 overdue SCHEDULED rows | stale grace 2 h, recheck 30 min, 8 lookups/run | Stale fixtures sit in the middle of the feed | Tighten reconciliation or hide overdue |
| B-13 | **P2** | Dataset unsupported states inconsistent | `dataset:standings` OK vs `sched:datasets` FAILED | Misleading ops signals | Single source of truth for dataset capability |
| B-14 | **P2** | Search is the only reliable path | `q=Sri Lanka` works | Poor discoverability; users must know names | Surface search + series cards + ranking |

---

## K. Recommended architecture & roadmap (proposal only)

### K.1 Read model (highest leverage, no provider calls)

1. **Derive an importance score at write time** (stored columns, not computed per request):
   `importance = f(level, gender/age tier, india relevance, series tier, provider coverage, stage)`; persist `importance_score`, `is_featured`, `series_tier`.
   Inputs already exist: `category`, `scope`, `is_india_match`, `india_category`, `series_id`, `format`.
2. **Add an "upcoming feed" query**: `ORDER BY importance_score DESC, scheduled_at ASC` with keyset pagination (`(importance_bucket, scheduled_at, id)`), so page 1 is deterministic and cheap.
3. **Always return `totalItems` per bucket** (Today / Tomorrow / Next 7 / Later) so the UI can say "72 fixtures" instead of silently truncating.
4. **Deduplicate in the read path** immediately (view or `DISTINCT ON (provider, headline, scheduled_at)`), even before the write-path merge lands.
5. **Expose `sort=importance|time` and `bucket=today|tomorrow|next7|later`** on `/api/v1/cricket/matches`; keep `page` for compatibility.

### K.2 Discovery coverage

1. Replace the fixed 28-cursor rotation with a **coverage planner**: track per-day fixture counts and last-discovery time; schedule days by staleness × expected volume, always including D+15…D+30 at low frequency.
2. **Follow series**: when a fixture is discovered for a series, enqueue that series for a full-fixture expansion (bounded, e.g. 3 series per run), so tours are complete after first contact.
3. **Handle saturated dates**: when a provider returns `== limit`, expand by series/competition for that date rather than accepting truncation; record a `DISCOVERY_TRUNCATED` metric.
4. **Prioritise by tier**: internationals and configured priority series get guaranteed daily discovery; domestic volume gets sampled.

### K.3 Identity and dedupe

1. Allow **same-provider duplicate merging** behind an explicit path: same provider + same teams (order-insensitive) + ≤2 h + same format/level ⇒ merge, keeping the earliest provider id as primary and recording aliases.
2. Add a **unique index** on `(provider, normalized_headline, scheduled_at)` for safety, or a materialized `cricket_fixture_identity` table.
3. **Order-insensitive team comparison** for names as well as canonical ids.
4. Make `cricket_discrepancies` actionable: a review queue with merge/ignore outcomes, not an append-only log.

### K.4 Quota and provider strategy

1. **Re-budget Highlightly** against actual needs: live polling (dominant), fixtures (daily), datasets (low). At minimum, stop polling every HL match every 60 s; poll the top-N by importance and stretch the rest to 5–15 min.
2. **Freshness tiers**: live marquee 30–60 s; other live 5 min; fixtures 6–12 h; datasets daily.
3. **Fix the "skipped = fresh" semantics** (`FRESH` / `SKIPPED` / `STALE`) and surface it in health and checkpoints.
4. **Failover matrix**: for fixtures, prefer whichever provider has budget; for datasets, mark capability unavailable and stop burning calls.

### K.5 Enrichment priorities

1. Enrich **ranked** fixtures first: scorecard + innings for top-N completed matches, then players for those scorecards.
2. **Batch by series** instead of one-at-a-time rotation; a series page with 5 scorecards is worth more than 5 scattered ones.
3. Backfill `series_id` for BigBalls rows using the catalogue mapping; expose "unmapped series" as an ops metric.
4. Treat standings 401 as a **capability**, not a failure: mark unsupported and re-check weekly.

### K.6 Frontend

1. Move Upcoming to **server-driven buckets + pagination** (Today/Tomorrow/Next 7/Later), each with an importance-first order.
2. Keep the local filter fast-path for already-loaded data, but **never let local pagination imply completeness**.
3. Show a **"ranked / all fixtures"** affordance and a visible count, so a user can tell when the list is truncated.
4. Keep the homepage strip on the ranked feed (`limit=5`, importance-first).

### K.7 Observability

* Metrics: `discovery.truncated{dates}`, `discovery.days_since_last_scan`, `fixtures.duplicates`, `enrichment.coverage{dataset}`, `quota.skipped{provider,reason}`, `read.page.hit_importance_bucket`.
* A single daily **data-quality snapshot** (counts per provider/status/format, null series, duplicates, scorecard coverage) persisted for trend lines.
* Checkpoint semantics: last status must be one of `OK`, `SKIPPED`, `FAILED`, `UNAVAILABLE_UNSUPPORTED`, with the reason.

### K.8 Suggested phasing

| Phase | Scope | Why first | Provider calls |
| --- | --- | --- | --- |
| 8.1 | Read model: importance columns + dedupe in read + bucketed pagination + API `sort`/`bucket`; frontend Upcoming pagination | Turn existing data into the right answer immediately | none |
| 8.2 | Same-provider dedupe/merge + unique identity + series_id backfill + format inference | Removes the 26% inflation and format blind spot | none |
| 8.3 | Discovery coverage planner (D+15–D+30, saturation handling, series follow) | Prevents future "missing fixture" reports | bounded, within budget |
| 8.4 | Quota re-budget + freshness tiers + skipped/fresh semantics | Makes Highlightly usable across the day | reallocated, not increased |
| 8.5 | Enrichment prioritisation by rank/series + dataset capability registry | Depth on the fixtures users actually open | bounded |

**Acceptance criteria for 8.1** (proposed): India–Sri Lanka ODI appears in the default Upcoming feed without search; Upcoming can paginate past 50; `totalItems` per bucket is accurate; duplicate fixtures appear once; no provider request is required to verify.

---

## Appendix A — Evidence sources (no secrets)

* Source inspected: `services/api/src/main/java/com/earthpulse/api/cricket/**` (scheduler, services, quota, clients, repositories, models, event, controller), `services/api/src/main/resources/db/migration/V15…V19`, `apps/web/src/components/sports/CricketCentre.tsx`, `apps/web/src/components/sports/MatchDetail.tsx`, `apps/web/src/features/sports/cricketApi.ts`, `apps/web/src/features/sports/cricketUtils.ts`, `apps/web/src/components/home/SportsPulseStrip.tsx`.
* Database evidence: `cricket_matches`, `cricket_provider_mappings`, `cricket_series`, `cricket_series_provider_mappings`, `cricket_scorecards`, `cricket_players`, `cricket_player_provider_mappings`, `cricket_standings`, `cricket_highlights`, `cricket_discrepancies`, `cricket_discovery_checkpoints`, `cricket_provider_health`, `cricket_provider_usage`, `cricket_live_state`, `cricket_teams`, `cricket_team_provider_mappings`.
* API evidence: read-only `GET /api/v1/cricket/matches` calls with the parameter matrix in §I.4.
* `EXPLAIN (ANALYZE, BUFFERS)` on the scheduled/overdue query and on the unfiltered ordered query.
* No provider API was called; no credentials read or printed; no row was inserted, updated or deleted; scheduler remained untouched.

## Appendix B — Open questions / risks for the next phase

1. **Is BigBalls `series` an exact or token match?** This determines whether the `PRIORITY_DISCOVERY_SERIES` fallbacks (`ICC`, `India`, …) hit or waste quota. Requires one controlled provider call (deferred, read-only phase).
2. **Does BigBalls ever return >50 for one date?** Four dates at exactly 50 suggest yes; confirm with a capped probe before designing pagination.
3. **Why do the same-provider duplicates exist upstream?** Likely provider-side re-listing per stage/venue; the merge policy must tolerate it without collapsing legitimate double-headers (same teams, same day, different venue/format).
4. **Highlightly plan ceiling**: is 80/day a hard plan limit or a self-imposed conservative budget? This changes 8.4 from code to commercial action.
5. **Standings 401**: confirm plan/entitlement before designing standings UX.
6. **Scorecard `UNAVAILABLE_ON_PROVIDER` (50)**: distinguish "not yet published" from "provider will never publish" to avoid permanent retry cost.
7. **Local vs production parity**: production proxy defaults to Render; local verification must set `BACKEND_API_URL=http://127.0.0.1:8080/api/v1` (known from the redesign smoke test).

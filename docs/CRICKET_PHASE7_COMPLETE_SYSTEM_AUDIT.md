# EARTHPULSE CRICKET — PHASE 7 COMPLETE SYSTEM AUDIT

**Audit date:** 2026-12-14 (local environment, `127.0.0.1:5433/earthpulse`, dev frontend :3000, backend :8080 initially)
**Scope:** read-only. No code, configuration, quota, scheduler, or data changes were made.
**Method:** source inspection of all 20 connections; read-only SQL (`SELECT` only) against the local database; live health/usage rows written by the running dev backend earlier the same day; full test-suite re-runs. No provider keys are reproduced anywhere in this report. The dev backend stopped listening on :8080 during the audit (after `last_success` timestamps recorded that day); it was **not** restarted and no live provider calls were made by the auditor.

Evidence timestamps are UTC unless stated. "Local DB" = the audit-environment PostgreSQL.

---

## 1. Executive summary

Earthpulse Cricket is a well-structured modular monolith (provider adapters → normalization service → PostgreSQL → REST/SSE → Next.js proxy → React) with unusually disciplined quota accounting, caching, and honest stale/degraded signalling. **It is not production-ready yet**, for one dominant reason:

> **Fixture discovery is structurally incapable of surfacing near-term fixtures — including India matches.** Locally the database holds exactly 50 Big Balls "scheduled" rows, *all* from a single far-future series ("ODI Cricket", 2027-10-08…2027-11-14, format NULL), and 38 Highlightly "live" rows. There are **zero completed matches**, zero highlights/players/standings rows, and one scorecard row (UNAVAILABLE).

Contributing root causes, all verified in code + data:

1. Big Balls fixture sync calls `GET /v1/cricket/matches?limit=50` with no date/status filter (the provider rejects those filters) and upserts whatever the default list returns — locally that list is one Oct-2027 series, truncated at 50.
2. Highlightly fixture discovery runs **only when Big Balls is unavailable**, and only for *today (UTC)* — so a working Big Balls completely disables the second source, and tomorrow's fixtures are never discovered from Highlightly.
3. The October-2027 rows have `format = NULL` because `CricketMatchFormat.from("ODI Cricket")` returns null (the league string is not recognised as ODI) — which also makes the existing cross-provider identity matcher incapable of merging such matches (it requires non-null format on both sides), and makes the UI's ODI format filter exclude them.
4. No gender/age-group/competition-class dimensions exist in the normalized model (only `name/shortName/color` on teams, `series` free text), so India Men's/Women's/U19/International/Domestic categories **cannot be implemented reliably today** — they must be derived from canonical team identity + verified aliases, not from a field that doesn't exist.
5. Frontend date filtering buckets by the UTC date portion of `scheduledAt`; display formatting uses the browser timezone with no explicit `Asia/Kolkata` — near-midnight IST fixtures are mis-bucketed by the date filter.

Secondary verified issues: 28 of 38 stored `LIVE` rows carry a completed-result text (pre-Phase-6B status bug; API/UI now mask it, the DB column and scheduler input still see raw status); the provider cache is per-instance in-memory (multi-instance duplicate provider calls are bounded only by the shared quota counters); no foreign keys anywhere in the cricket schema; `findByInternalId` and `(status, scheduled_at)` ordering lack supporting indexes; Highlightly failed 27% of its requests today (9/33).

Strengths worth preserving: DB-backed quota with fail-closed accounting and live reserve; synchronous-provider-failure → stored-stale-data degradation everywhere; bounded SSE (32 clients, replay buffer, heartbeat); allow-listed same-origin proxy with traversal guards; keys read only from environment; no secrets in frontend code; a genuinely passing 685-test backend suite and 601-test frontend suite.

**Production readiness: NOT READY** until P0 fixture-discovery remediation (Section 17) is implemented and re-audited. The India Matches feature (Part 4) is specified in Section 6.3 and should be built on the remediation, not before it.

---

## 2. Architecture

```
Big Balls API ──(Bearer, REST)──┐
                                 ├─► BigBallsCricketClient ─┐
Highlightly API ─(x-rapidapi)───┘   HighlightlyCricketClient │
                                       │ (BaseCricketProviderClient: timeouts 5s/12s,
                                       │  semaphore ≤4 concurrent, envelope unwrap)
                                       ▼
                              CricketDataService ── quota (DB, fail-closed)
                                       │           ├─ CricketCacheService (in-memory TTL, per-key lock)
                                       │           ├─ CricketProviderMappingService (identity join)
                                       │           └─ CricketConflictService (score discrepancies)
                                       ▼
                              PostgreSQL (V15/V16): matches(JSONB teams/score/innings),
                              mappings, live_state, scorecards, series, standings,
                              players, highlights, health, discrepancies, usage, leases
                                       ▲                    │
              CricketAdaptiveScheduler ┘ (lease-locked,    ▼
               tick 30s, OFF unless CRICKET_SCHEDULER_   CricketController /api/v1/cricket/*
               ENABLED=true)                            + CricketSseService (LISTEN/NOTIFY bridge)
                                                                    │
                              Browser ─► Next.js proxy route ───────┘ (allow-list, same-origin)
                                       └─► cricketApi.ts (15s cache + in-flight dedupe)
                                             └─► CricketCentre / MatchDetail / SportsPulseStrip
                                                 └─► useCricketEvents (SSE, bounded reconnect → polling fallback)
```

### 2.1 Connection register (Part 1)

| # | Connection | Auth | Format | Errors / retry | Timeout | Cache | Verified? |
|---|---|---|---|---|---|---|---|
| 1 | Big Balls REST (`api.bigballsdata.com`) | `Authorization: Bearer` from env | JSON envelope `{data,meta,error}` | Provider exceptions → degraded/stale; no HTTP retry (scheduler backoff instead) | connect 5 s, read 12 s | 20 s live, 5 min lists, 24 h completed (server cache) | **Yes** — Phase 3A + today: 49 requests, 47 success in local usage table |
| 2 | Highlightly REST (`cricket.highlightly.net`) | `x-rapidapi-key` from env | JSON (array or object) | Same degradation path; 9/33 failures today | 5 s / 12 s | same TTL scheme | **Partial** — works, but 27% failure rate today; standings 401 on Basic (Phase 3A) |
| 3 | Provider clients | — | Jackson DTOs, envelope unwrap | Semaphore ≤4 concurrent (`CRICKET_MAX_CONCURRENT_REQUESTS`) | via RestClient | — | Yes (unit tests with stub servers) |
| 4 | Parsers | — | `firstObject/firstArray` tolerant unwrap | Empty payload → 502 provider exception | — | — | Yes |
| 5 | Normalization (`CricketDataService`) | — | DTO → entity JSONB + columns | Per-provider try/catch → unavailable list | — | — | Yes, with defects F-01…F-05 below |
| 6 | Identity mapping | — | teams+time(±2h)+format+series equality, unique candidate only | Ambiguity recorded, never merged | — | DB mappings table | **Never merged locally** (88 mappings, max 1/internal id) — see F-03 |
| 7 | PostgreSQL | env user/pass | JSONB blobs + scalar columns | JPA; Hikari pool 3/1, timeout 20 s | — | — | Yes locally; no FKs (F-09) |
| 8 | Flyway V15/V16 | — | 12 tables, 2 unique + 4 secondary indexes | — | — | — | Applied (v16 current) |
| 9 | Repositories | — | Spring Data derived queries | — | — | — | Yes; index gaps F-10 |
| 10 | Adaptive scheduler | gated by `CRICKET_SCHEDULER_ENABLED=true` (default **false**) | tick 30 s, fixed-delay, single thread | Exponential backoff+jitter, 429 floor 60 s | tick work bounded by provider timeouts | next-refresh instants in-memory | **Disabled locally** (no env) — by design; not separately enabled for this audit |
| 11 | DB lease | `cricket_scheduler_leases`, owner=host-jvm | TTL 300 s, atomic upsert | fail → tick skipped | — | — | Code-verified + tests; not exercised (scheduler off) |
| 12 | Quota manager | DB counters per provider/UTC day | budgets BB 1500 (+200 reserve), HL 80 (+10 reserve), clamped to verified 2000/100 | **Fail-closed** on DB error; quota exception extends provider exception → stale fallback | — | UTC-day rollover | Yes — today BB 49/1500, HL 33/80 used |
| 13 | Provider cache | in-memory `ConcurrentHashMap`, per-key lock, 500 entries | TTLs per endpoint class | loader exception propagates (caught by caller) | — | **Per-instance only** (F-07) | Yes locally |
| 14 | REST controller | none (read-only GETs) | `{data, dataStatus{degraded,stale,unavailableProviders,fetchedAt}}` | sanitized errors; 404/429/503/401 mapping; config errors → 503 without secrets | — | `no-store` at proxy | Yes |
| 15 | Next.js proxy | same-origin, allow-list roots, ≤3 segments, traversal-checked | streams body (SSE-safe) | 404 outside allow-list; upstream errors passed through | request abort signal forwarded | `no-store` | Yes |
| 16 | Frontend API client | — | same-origin `/api/v1/cricket/*` | typed failures; 20 s timeout; abort | 20 s | 15 s TTL + in-flight dedupe | Yes |
| 17 | React hooks/state | — | `useCricketEvents`, snapshot in sessionStorage | bounded reconnect (see §13) | — | last-known-good snapshot | Yes |
| 18 | SSE | `GET /events` through proxy; `Last-Event-ID` replay (header or query) | heartbeats 15 s, buffer 200, dispatch 250 ms | capacity 503 at 32 clients; per-client queue 64 | — | Postgres LISTEN/NOTIFY bridge | Backend tests pass; **live browser SSE unverified in this audit** (backend stopped mid-audit) |
| 19 | Homepage Sports Pulse | — | `fetchCricketLive(5)` + scheduled fixtures | failure → section hidden | — | client cache | Code-verified; not re-rendered live this audit |
| 20 | Centre/Detail pages | — | 4 parallel collection fetches on mount; progressive paint | per-collection failures → notices; stale kept | — | sessionStorage snapshot | Yes (tests + prior smoke) |

---

## 3. Provider capability matrix (Part 2)

"Available on plan" = verified in Phase 3A (2026-12). "Integrated" = Earthpulse code calls it. "Tested" = observed working response in Phase 3A or today's local usage/health rows.

| Capability | Big Balls (free, 2000/day) | Highlightly (Basic, 100/day) |
|---|---|---|
| Auth | Bearer key — available, integrated, tested | RapidAPI key — available, integrated, tested |
| Match list | `GET /v1/cricket/matches?limit=` integrated/tested; **status filter rejected (400)**; no date param used by Earthpulse; returns default list (locally: one Oct-2027 series) | `GET /matches?date=&limit=&offset=` integrated/tested; Earthpulse only ever requests **today (UTC)** |
| Live scores (bulk) | `GET /v1/scores?status=live` integrated/tested (1 req for all live) | via matches list `state` (report/score strings) |
| Finished scores | `GET /v1/scores?status=finished` integrated; **zero completed rows locally** (see F-05) | only via today's matches fallback |
| Match detail | integrated/tested | integrated/tested (in-play state, report text) |
| Live state (per innings) | `GET .../state` integrated/tested (recorded_at present) | teams score/info strings in match state |
| Scorecard | **completed matches only**; integrated/tested (Phase 3A e9dc…: 2 innings, 11+11 batting rows) | **No endpoint exists** — not integrated (correctly) |
| Series/competitions | `GET /v1/cricket/series` integrated; local: 50 series rows | leagues endpoint exists; Earthpulse derives competitions from persisted matches instead |
| Standings | 400 (none) | leagueId+season; locally **401 on Basic** (Phase 3A, request 6 returned data in that audit under a different scope — treat as unreliable); 0 rows locally |
| Players | detail integrated; 0 rows locally | players list/detail exist; not integrated beyond client stub |
| Highlights | n/a | integrated; **0 rows locally** despite UI support |
| Ball-by-ball | 403 (Pro) | n/a |
| Team logos/images | not supplied in DTOs used | image URLs exist for highlights only; not integrated |
| Gender/age-group/category fields | **not in DTOs used** | **not in DTOs used** |

Data-quality observations from local DB (evidence):

- All 50 Big Balls scheduled rows: `format` NULL, `venue` NULL, `series='ODI Cricket'`, `scheduled_at` 2027-10-08…2027-11-14. (F-01, F-02)
- Highlightly live rows carry formats (ODI 25 / T20 7 / Test 6 across all live) but `shortName` is NULL for Highlightly teams (local sample: India A Women `shortName: null`) while Big Balls supplies `PAK/IND/…`. Team identity is therefore provider-asymmetric. (F-04)
- 55/88 rows have `score = NULL` (all scheduled + 5 live); 5 live rows have no score at all.
- `series` table: season NULL on all sampled rows; format mostly NULL.

---

## 4. End-to-end data-processing audit (Part 3)

Representative traces from local DB rows (provider → stored → API → UI):

**Trace 1 — Big Balls scheduled (the "missing India ODI" shape).**
Provider row (league "ODI Cricket", Oct 2027) → `toFormat(null,"ODI Cricket")` → `CricketMatchFormat.from` returns null → stored `format=NULL`, `venue=NULL` → API serves `format:null` → UI format filter (`match.format !== filters.format`) excludes it from ODI views; the India toggle itself works (`shortName='IND'`, name `India`) on the 4 Oct-2027 rows (vs Pakistan 2027-10-10, Afghanistan 10-14, TBC qualifier A 10-17, Zimbabwe 10-24) — but a user looking for *near-term* India ODIs sees none, because no near-term India fixtures exist in the DB at all.

**Trace 2 — Highlightly live (India A Women vs England A Women, today).**
HL state `report="ENG-A Women need 266 runs from 25 overs."`, teams scores 368/103 → stored score `{total:368, wickets:9, result:<report>}` (the chasing side's target prose becomes the "result" field; total = max(home,away)). Displayed honestly, but note: **the aggregate `total/wickets` is always the max side**, and `result` doubles as live-situation prose. Front-end per-team innings (`live_state` rows, 64 locally) carry the real per-team figures; the aggregate is only a fallback. Misleading if read as "the score" for the batting side. (F-06, MEDIUM)

**Trace 3 — Stale LIVE (28 rows).**
HL rows with `score.result` matching `(won|lost|defeated) by …` still have `status='LIVE'` in the DB (written before the Phase 6B fix; samples today show `match_phase=COMPLETED` with result "Vidarbha won by 193 runs" etc.). Phase 6B makes `toModel` + frontend serve them as COMPLETED, so users see "Result" — but the DB column, competition counting inputs pre-fix, and scheduler `states()` (raw entity status) still see LIVE. The scheduler mitigates via stored phase (`liveInterval(COMPLETED)=null` → no live polling), so quota waste is unlikely, but the stored record remains internally inconsistent until a resync rewrites it. (F-05, HIGH — data integrity, cosmetic-to-scheduler impact)

**Trace 4 — Innings association.** `toInnings` sums batting rows for runs and counts non-"not out" dismissals for wickets; overs is stored as `null` (Big Balls scorecard innings carry no overs total in integrated DTOs) — UI shows "overs n/a" for deep scorecards. No corruption found; totals can differ from provider aggregate if batting rows are partial (extras not supplied). Documented in UI copy already.

No duplicate `(provider, provider_id)` match rows (unique index + query = 0 groups). No invented data found anywhere; nulls are preserved as unavailable, not zero-filled (except batting/bowling numeric nulls → 0 in `toInnings`, which is a modelling choice to revisit — a missing runs value becomes a real-looking 0).

---

## 5. India fixture discovery audit (Part 4) — answers

1. **Does Big Balls return India fixtures?** Yes but only far-future ones in the default list: locally 4 India rows, all Oct 2027, format NULL.
2. **Does Highlightly?** Yes for *today*: locally 1 India row live today (India A Women ODI) plus domestic Indian teams among the 38 live rows. HL is only queried for fixtures when Big Balls fails.
3. **Team IDs mapped?** Provider team ids exist in DTOs (`TeamDto.id`) but the normalized `TeamRef` keeps only name/shortName/color — **the provider team id is discarded at normalization**, so there is no canonical team identity to filter on. (F-04, HIGH)
4. **Aliases normalized consistently?** No. `isIndiaMatch` matches exact lowercased names `india|india women|india a` or short `ind`, or headline word `india`. `India U19`/`India Under-19s` rely on the headline regex; `IND` short exists only on Big Balls rows (HL teams have null shortName). A HL "India Women" row with a headline not containing the word boundary still matches via name; an "India U19"s row matches only via headline. Works today for the 5 local rows, fragile in general.
5. **Men's/Women's/Youth distinguished?** Only implicitly in team-name strings ("India A Women", "Pakistan Under-19s"). No structured dimension. (F-04)
6. **International/domestic classified?** No. `series` is free text ("ODI Cricket", "England A Women in India", county/domestic names in HL live data). No category column.
7. **Formats mapped?** HL formats parse; Big Balls scheduled formats are NULL for all 50 local rows because league strings like "ODI Cricket" aren't recognised by `CricketMatchFormat.from` (equality/`one day`/`t20` checks only). Test-league strings would fail similarly. (F-01, CRITICAL for the ODI filter)
8. **Date ranges broad enough?** No. BB: single unfiltered list call, limit 50, provider-default ordering. HL: today-UTC only, offset always 0 (no pagination walk despite client support).
9. **Filtered before storage?** No pre-storage filtering; loss happens at *fetch* scope (above), not at upsert.
10. **Frontend filters exclude India?** The India toggle itself is correct for rows present; the **format** filter excludes all 50 BB scheduled rows (format NULL ≠ ODI). Date filter uses UTC date keys (F-08).
11. **UTC→IST?** Storage keeps `OffsetDateTime` (correct instant). Display uses browser-local timezone (no explicit zone); date *filtering* slices the UTC date. For an IST user, a 01:30 IST fixture (20:00 UTC prev day) is bucketed to the previous date. (F-08, MEDIUM)
12. **Next-calendar-day misclassification?** Yes via (11) when the user's local date differs from UTC date.
13. **India quick filter identity:** text-based (see 4), not canonical IDs (discarded, see 3).
14. **Consistency:** frontend filters operate on the already-fetched 50-per-collection window; backend `CricketMatchFilter` exists but the Centre does not use server-side filtered queries, so discovery and filtering scopes differ. (F-11)

### 5.1 Missing-India root causes (ranked)

| Rank | Cause | Evidence |
|---|---|---|
| 1 | BB fixture list scope/truncation: one unfiltered `limit=50` call returns a single far-future series locally; near-term calendar never requested | 50/50 scheduled rows: series "ODI Cricket", 2027-10-08…11-14 |
| 2 | HL fixtures only on BB failure, today-UTC only, offset 0 → tomorrow+ fixtures undiscoverable from HL while BB "works" | `syncScheduled`/`syncCompleted` gating code; 38 HL rows all live-today |
| 3 | Format NULL on all BB scheduled rows → format filter + identity matcher both starve | `CricketMatchFormat.from("ODI Cricket")==null`; 50/50 NULL |
| 4 | Scheduler disabled by default (`CRICKET_SCHEDULER_ENABLED=false`); when enabled, far-future refresh cadence is 12 h and fixture refresh is still the same single BB list call | properties + `CricketRefreshPolicy` |
| 5 | No canonical team/category dimensions → India categories unimplementable faithfully today | `TeamRef` shape; F-04 |

### 5.2 Required India Matches feature (specification for remediation — NOT implemented in this audit)

- Quick categories: **All India Matches, India Men's, India Women's, India U19, India International, India Domestic, India ODI, India Test, India T20I**, India Franchise only where a franchise competition is genuinely present in provider data.
- Status sub-filters (Live/Upcoming/Completed) and date presets (Today/Tomorrow/Next 7/30 days/Custom) that compose with existing format/competition/date filters.
- Implementation prerequisites (from §5): (a) persist provider team id + a canonical team key at normalization (alias table: `India`, `IND`, `India Women`, `India U19`, `India Under-19s`, `India A`, … verified against provider payloads, not guessed); (b) derive gender/age-group/category by explicit rules over canonical team + series text, with `UNKNOWN` shown honestly (never force-classify); (c) fix format parsing; (d) widen fixture discovery (date-windowed HL calls with pagination and/or BB list pagination if supported) within quota; (e) IST date bucketing for presets.
- Empty states must distinguish the five cases in Part 5 (§7 below) and, when India fixtures are absent from both providers, say so plainly.

---

## 6. Fixture discovery & completeness (Part 5)

- **How far ahead:** effectively unbounded-but-arbitrary: whatever BB's default first-50 list contains (locally Oct–Nov 2027). HL: today only.
- **Competitions covered:** BB list = 1 league locally; HL live = whatever is live today (incl. domestic Indian tournaments, county, BBL-track series in the series table). International calendar coverage is therefore accidental.
- **Truncation:** hard limits everywhere: API `MAX_LIMIT=50`, frontend fetches 50/collection, `liveDetailLookupLimit=3` for unknown live ids, HL offset never advanced.
- **Overwrite risk:** upserts are idempotent by mapping; HL apply refuses to overwrite BB-primary scores (discrepancy recorded) — sound. BB-primary rows matched from HL list are not merged (identity matcher needs format — see F-03), so the same real match can exist twice (one per provider) with divergent scores; UI dedupes by internal id only. Locally: 0 merged pairs, so duplication risk is latent, not observed.
- **Empty-state honesty (current):** UI distinguishes "no matches match filters" (tab empty messages), stale/degraded banners, and per-tab failure notices. It does **not** distinguish "provider supplied nothing" from "nothing exists" — backend `dataStatus` (degraded/stale/unavailableProviders) is shown generically. Needs the five-way distinction in remediation. (F-12, MEDIUM)

Recommended discovery windows (to cost in remediation): HL date-windowed discovery for today…+7d (paginated, cached 5 min, quota-modelled: HL budget 80/day is the binding constraint — at 1 call/day-window/15min it exhausts fast, so windowed discovery must be scheduler-driven, not per-request); BB list pagination/exploration (does the endpoint accept offset/date? Phase 3A probed `date=` on BB matches successfully once — worth re-verifying before designing around it).

---

## 7. Scheduler & synchronization audit (Part 6)

Intervals (defaults, all env-overridable): tick 30 s (initial delay 15 s); no matches → fixture refresh 15 min; far upcoming (>24 h, ≤60 min window logic: >24 h = 12 h) 12 h; within 24 h = 30 min; starting soon (≤60 min or past-start scheduled) = 5 min; live = 60 s; live priority (priority series env, default empty) = 30 s; innings break/rain = 4 min; tea/lunch/stumps = 12 min; retention daily (30-day purge).

Verified behaviours: single-flight per instance (`AtomicBoolean`), DB lease TTL 300 s with atomic conditional upsert (multi-instance safe), backoff 5 s→15 min exponential +20% jitter, 429 floor 60 s, quota fail-closed, SSE publication on change (`CricketChangePublisher` → in-process bus + Postgres NOTIFY bridge), no-credentials → logged once + no polling.

Defects/gaps:

- **F-13 (MEDIUM):** scheduler `states()` reads raw entity `status` — the 28 stale-LIVE/completed-phase rows are classified by stored phase (mitigated), but a stale-LIVE row with phase LIVE (none sampled) would be polled as live. Post-6B API masking doesn't feed the scheduler. Fix: derive effective status in `states()` the same way.
- **F-14 (MEDIUM):** fixture refresh = one BB list call (limit 50). Enabling the scheduler does **not** fix India discovery; it only repeats the same scoped fetch more often (12 h cadence for far fixtures). Missing-India is a *discovery-scope* problem first, scheduling second.
- Lease clock: uses DB `clock_timestamp()` — correct across instances.
- Multi-instance provider-cache duplication (§2 #13) is bounded by quota counters but wastes budget; scheduler lease prevents duplicate *scheduled* work, per-request syncs outside the scheduler still race across instances. (F-07)

Not tested live in this audit (scheduler left disabled, per instructions); behaviour is unit-tested (`CricketAdaptiveSchedulerTest`, lease/policy/backoff tests all pass).

---

## 8. Quota & cost (Part 7)

Budgets: BB 1500/day + 200 priority reserve (verified limit 2000), HL 80/day + 10 reserve (verified 100) — conservative and clamped in code. Accounting is DB-backed, provider-wide, UTC-day; **fail-closed**; successes/failures/429s/skips counted.

Today's local usage (2026-12-14): **BB 49 requests (47 ok, 2 fail), HL 33 (24 ok, 9 fail)** — 3% and 41% of budgets respectively. HL's 80/day is the binding constraint for any windowed-discovery remediation: a 7-day HL window at limit 50/offset-paginated could cost 7+ calls per refresh; at 5-minute cache that's ~2,000/day uncached — must be scheduler-driven with ≥30–60 min cadence and pagination caps, modelled before enabling.

Waste found:

- Per-request syncs: every unauthenticated page load triggers backend `getMatches/getLive` syncs (mitigated by 20 s/5 min/24 h server cache + client 15 s cache + in-flight dedupe). Two users ≥5 min apart = 2 BB list calls; the scheduler (when on) makes user-triggered syncs largely redundant — remediation: serve from DB when scheduler owns freshness, sync-on-read only as fallback with a "freshnessCheck" timestamp check.
- `syncCompleted` detail lookups capped at 3 unknown ids (`liveDetailLookupLimit`) — bounded but silently drops the rest (see F-05).
- Homepage Sports Pulse + Cricket Centre both fetch live/scheduled on mount — client cache (15 s, module-level) dedupes within a page session only.

No quota increases proposed. External-limit verification against current provider docs was **not** re-performed in this audit (Phase 3A values stand: BB 2000/day free, HL 100/day Basic); re-verify before any budget change.

---

## 9. Scorecard & player data (Part 8)

Lifecycle: BB `GET /matches/{id}/scorecard` → `toInnings` → `cricket_scorecards` JSONB + mirrors onto match innings → `GET /matches/{id}/scorecard` → frontend `resolveScorecardInnings` (scorecard endpoint wins when AVAILABLE, else persisted match innings) → Overview (innings totals + top-3 batting/bowling) and Scorecard tab (full tables).

Availability matrix (local + Phase 3A):

| Field | BB | HL | Stored locally | Displayed |
|---|---|---|---|---|
| Innings totals | ✓ (derived: Σ batting runs, dismissal-count wickets) | team scores in state | 1 scorecard row (UNAVAILABLE) | ✓ when present |
| Batting rows | ✓ completed matches | ✗ | 0 rows | ✓ tables/top-3 |
| Bowling rows | ✓ completed matches | ✗ | 0 rows | ✓ tables/top-3 |
| Extras / FoW / partnerships | ✗ not supplied | ✗ | — | honest text |
| Playing XI / officials | ✗ | ✗ | — | "not supplied" |
| Overs per innings | ✗ in integrated DTO (stored null) | via info strings | null | "overs n/a" |

Locally the scorecard pipeline is **untested against real BB data end-to-end** (0 completed matches, 0 available scorecards) since the DB was populated by live/scheduled syncs only. Phase 3A proved the provider shape; unit tests cover parsing. The Phase 6B fixes (stored-serving, entity-provider-id fallback) are in place but could not be exercised against a real completed BB match in this environment — **needs a controlled verification with one known completed BB match id** (P1 remediation).

Frontend states to distinguish (remediation): not-yet-published / unsupported-by-provider / temporarily-unavailable / summary-only / full — today only "unavailable+summary" vs "available" exist.

Retention purges scorecards older than 30 days (daily job) — completed-match scorecards will age out; product decision needed (keep completed scorecards indefinitely?).

---

## 10. Database & reliability (Part 11)

- 12 cricket tables (V15+V16). Types: scalar columns + JSONB blobs (`teams`, `score`, `innings`, standings, profiles). JSONB makes server-side team/format discovery queries awkward (no generated columns/GIN) — India filtering at SQL level isn't practical today. (F-15, MEDIUM)
- Constraints: PKs on all tables; unique indexes on `(provider, provider_id)` for matches and mappings; **zero foreign keys**; `cricket_matches.id` is a UUID string with no FK from mappings/scorecards/live_state. Orphan rows are possible (retention deletes children by timestamp, not by match). (F-09, MEDIUM)
- Indexes: `(status)`, `(match_id)` on live_state/highlights/discrepancies. Missing: `(status, scheduled_at)` for the dominant ordered query; `internal_id` on mappings (`findByInternalId` seq-scans); `scheduled_at` range alone. Harmless at 88 rows; will matter at 10⁵+. (F-10, LOW now)
- Pool: Hikari 3 max / 1 min (prod profile similar) — small but deliberate for Render-class instances; SSE LISTEN/NOTIFY holds one dedicated connection (`CricketPostgresEventBridge`) — lifecycle is reconnect-with-backoff in code (not live-verified this audit).
- No slow-query evidence at current scale (queries are PK/status lookups over ≤100 rows; mapping resolution does `findAllByOrderByScheduledAtAsc` full scans per unresolved match — O(n) per sync item, fine at this scale, flagged F-10).
- V15 is checksum-locked (applied); no migration changes proposed without approval.

---

## 11. Frontend performance (Part 9)

Measured this audit: production build routes `/sports/cricket` 13.6 kB JS (133 kB w/ shared), detail 5.38 kB (125 kB); shell TTFB ≈ 69 ms on `next start` (Phase 6B measurement, unchanged code paths since). Images: hero WebP 480/960/1920 (12/41/134 KB), card variants ≤73 KB at 960.

Why users wait / press Refresh (code-evident):

1. **Synchronous provider sync on the read path.** `getLive`/`getMatches` call sync *before* reading the DB. On a cold/expired server cache (20 s live TTL!), first paint waits for a provider round-trip (BB ~0.5–0.9 s observed in Phase 3A; HL similar) × up to 4 collections. The Centre fetches live+scheduled+completed+competitions in parallel (good), but each is independently sync-bound.
2. **20-second live TTL vs human refresh behaviour** — almost every fresh page view after 20 s re-syncs live. With the scheduler off (default), the *user's browser* is the refresh mechanism; closing the tab stops freshness entirely.
3. **No server-side stale-while-revalidate:** reads block on sync instead of returning DB state immediately and refreshing in background (the frontend snapshot mitigates repeat visits in the same browser only).
4. SSE connects after first data load (non-blocking — correct), bounded reconnect then polling fallback capped at `MAX_SSE_FALLBACK_POLLS`.

What already works: progressive per-collection paint, section skeletons only when empty, in-flight dedupe + 15 s client cache, sessionStorage snapshot with 60 s live window, memoized cards, lazy images below the fold.

Remediation P1: DB-first reads with background sync (or scheduler-owned freshness + `fetchedAt` gating), then measure cold/warm TTFB and time-to-first-match before/after. Slow-network/provider-outage drills: provider-failure paths are unit-tested; a live outage drill (block provider hosts locally) is recommended in remediation verification, not performed here (would perturb the user's dev stack).

---

## 12. SSE & caching audit (Part 13 of brief)

- Server: max 32 clients (503 beyond), per-client queue 64 (drop-to-replay semantics), ring buffer 200 events, heartbeat 15 s, dispatch batch 32/250 ms, LISTEN/NOTIFY bridge for multi-instance. Client: native auto-reconnect disabled; manual bounded backoff; `Last-Event-ID` forwarded via header/query through the proxy; exhaustion → status `polling` with caller-side bounded polling (visibility-aware) then paused state. Sound design; live browser verification outstanding (backend stopped mid-audit; SSE controller tests pass).
- Caches: server provider cache (in-memory, per instance, 500 entries, per-key locks — simultaneous duplicate loads dedupe *within an instance*); client module cache 15 s (live) / 10–60 s (detail/scorecard/series) + in-flight map; sessionStorage snapshot (10 min hard cap, live data 60 s). Cross-instance duplication: bounded by quota counters only. (F-07)

---

## 13. Security audit (Part 12)

- Keys only in env (`BIGBALLS_API_KEY`, `HIGHLIGHTLY_API_KEY`); no `NEXT_PUBLIC_*` cricket secrets (grep clean); proxy is server-side, allow-listed, traversal-safe, GET-only, `no-store`.
- Error responses sanitized (provider name + HTTP status only; config errors report the missing-variable *name*, never values). No raw provider payloads on public endpoints (normalized DTOs only).
- No CORS annotations on cricket controllers (same-origin via proxy is the intended path; direct cross-origin use would rely on global config — verify before any public API exposure).
- No rate limiting on cricket GET endpoints beyond quota/SSE caps — acceptable for same-origin read-only, revisit if the API is ever exposed directly.
- Admin endpoints elsewhere warn when unauthenticated in dev (`allow-unauthenticated-dev=true` locally) — pre-existing platform behaviour, not cricket-specific; ensure prod profile requires the key (out of cricket scope, noted).
- Licensing: provider terms permit display with storage (Phase 3A §10); public-display sign-off still outstanding — unchanged blocker.
- Git: no keys in tracked files found by grep of cricket code/config.

---

## 14. Findings register

Severity · Evidence · Root cause · User impact · Recommendation · Complexity (S/M/L)

- **F-01 CRITICAL — BB scheduled format always NULL.** Evidence: 50/50 scheduled rows `format=NULL`; `CricketMatchFormat.from("ODI Cricket")=null`. Root: parser recognises only exact `odi/one day/t20/test`. Impact: ODI/Test filters hide all BB fixtures; India ODI category impossible; identity matcher starved. Fix: containment parsing (`contains "odi"`, `contains "one day international"`, test-match variants) + backfill-on-sync. **M**
- **F-02 CRITICAL — Fixture discovery scope.** Evidence: BB single `limit=50` unfiltered call; locally returns only Oct–Nov 2027 series; HL only today & only if BB down. Impact: near-term/international/India fixtures missing — the headline product complaint. Fix: date-windowed discovery (HL today…+7/30d paginated; probe BB date/pagination support), scheduler-driven, quota-modelled. **L**
- **F-03 HIGH — Cross-provider identity never merges.** Evidence: 88 mappings, 0 merged; matcher requires non-null equal format + team-set equality + ±2 h + series compatibility; BB scheduled rows fail format precondition. Impact: duplicate real-world matches per provider, divergent scores, fragmented scorecards. Fix: canonical team keys (F-04) + relaxed-but-safe matching (time-window + teams + format-or-series), keep unique-candidate rule. **M**
- **F-04 HIGH — No canonical team/category dimensions.** Evidence: `TeamRef={name,shortName,color}`; provider team ids discarded; HL shortName null. Impact: India Men's/Women's/U19/International/Domestic cannot be built reliably; filters are text heuristics. Fix: persist provider team id + canonical key + alias table; derive gender/age/category explicitly with UNKNOWN. **M**
- **F-05 HIGH — Stored status corruption (stale LIVE).** Evidence: 28/38 LIVE rows with completed-result text. Root: pre-6B HL `isLive(report)` bug. Impact: DB/scheduler input inconsistent; masked at API/UI since 6B. Fix: effective-status derivation in scheduler `states()` + one-time/minor backfill on next sync; regression tests exist. **S** (backfill decision needs approval: data change)
- **F-06 MEDIUM — Aggregate score semantics.** `total=max(home,away)`, `result` = HL situation prose. Impact: can misread as batting score. Fix: expose/explain per-team scores first (live_state already carries them); long-term, add explicit `battingTeamScore`. **M**
- **F-07 MEDIUM — Per-instance provider cache.** Impact: multi-instance duplicate provider calls (quota-bounded). Fix: DB-backed freshness timestamps (matches row `updated_at`/sync watermark) gating sync-on-read; cache stays as optimisation. **M**
- **F-08 MEDIUM — Timezone bucketing.** Date filter slices UTC date; display uses browser TZ. Impact: IST users mis-bucket ~01:30 IST fixtures in date filters/India presets. Fix: IST date keys for India presets (explicit `Asia/Kolkata`), keep instants UTC. **S**
- **F-09 MEDIUM — No foreign keys.** Orphan risk across mappings/scorecards/live_state; retention deletes by age only. Fix in a future migration (with approval): FKs + cascade rules. **M**
- **F-10 LOW (now) — Index gaps.** `(status,scheduled_at)`, mappings `internal_id`. Fix with F-09 migration. **S**
- **F-11 MEDIUM — Frontend-only filtering over fetched windows.** Centre filters locally over ≤50/collection; server filters exist unused. Impact: counts/filters silently scoped to fetched window. Fix: server-side filtered queries for India/categories (with F-04). **M**
- **F-12 MEDIUM — Empty-state ambiguity.** Can't distinguish no-data vs provider-silent vs failure. Fix: propagate a `discoveryState` (supplied/none-supplied/failed/not-yet-synced) through `dataStatus`. **M**
- **F-13 MEDIUM — Scheduler readiness gaps** (§7): raw-status input; fixture cadence repeats same scoped fetch. Fix with F-02/F-05. **S–M**
- **F-14 LOW — `toInnings` null→0** for missing batting/bowling numerics can fabricate a plausible 0. Fix: preserve nullability end-to-end or skip row. **S**
- **F-15 MEDIUM — JSONB-only team/score storage** blocks efficient server-side team discovery (see F-11). Fix: generated columns or canonical team table (with F-04). **M**
- **F-16 INFORMATIONAL — HL reliability today:** 9/33 failures (27%), football of last_failure 14:28 UTC with subsequent successes; watch via health table. No action beyond monitoring.
- **Positive findings:** quota fail-closed design; stale-on-failure everywhere; SSE bounds; proxy allow-list; sanitized errors; 685-test backend suite green; honest empty/stale UI copy (no fabricated data found anywhere).

---

## 15. UX/product audit (Part 10) — observations

- Homepage pulse + Centre share the same fetches; no India entry point anywhere (the single India toggle is below the fold inside filters on mobile — the filter drawer is collapsed by default on small screens).
- Hero is now minimal (6B) but offers no path to India content; "next India fixture" would be the highest-value addition and exists in data (Oct 2027 BB rows; today HL India A Women) once discovery/format fixes land.
- Competitions derived from matches show counts but formats are often NULL (same F-01 root) — competition cards understate format.
- Results tab relies on `syncCompleted` whose BB detail-lookup cap (3) silently limits ingestion; locally zero completed rows — the tab is empty in this environment.
- Standings (HL 401), highlights (0 rows), players (0 rows) are wired but empty locally — features exist without data; labelling is honest about unavailability.

Recommended additions (priority order, capabilities permitting): India quick dashboard + next-India-fixture hero slot (Part 4 spec §5.2) → competition calendar from discovered series → recent India results rail → favourite teams (local-only state) → match reminders (local notifications only; no infra) → head-to-head/recent-form (HL/BB endpoints exist per Phase 3A; needs quota modelling) → player profiles (thin data; defer) → standings (blocked on HL plan/access).

## 16. Test results (Part 13) — this audit

| Suite | Result |
|---|---|
| Backend **complete** (`mvn test`) | **685 run, 0 failures, 0 errors, 2 skipped** (provider smoke tests) — BUILD SUCCESS |
| Backend cricket subset | 153 run, 0 failures, 2 skipped (within the above) |
| Frontend full (`npm test`) | **601 passed / 60 files** |
| Frontend cricket-focused | 92 passed / 8 files (within the above) |
| Lint | clean |
| TypeScript | 136 pre-existing errors in unrelated files; **0 in cricket/sports** |
| Production build | success (Phase 6B; no code changed since) |

Baseline note: the 136 tsc errors pre-date this audit (documented since Phase 5) and are untouched.

## 17. Prioritised remediation roadmap (for approval — NOT implemented)

**P0 — make fixtures exist (blocks everything India):**
1. Fix `CricketMatchFormat.from` containment parsing; re-sync backfills format. (F-01, S)
2. Fixture discovery redesign: probe/verify BB date-range + pagination support; HL windowed discovery today…+7d (then +30d) with pagination, scheduler-owned cadence modelled against HL 80/day; keep BB bulk live. (F-02, L)
3. Canonical team identity: persist provider team id + canonical key + alias table (India family incl. Women/U19/A), derived gender/age/category with UNKNOWN. (F-04, M)

**P1 — correctness & speed:**
4. Identity matching on canonical keys (F-03); scheduler effective-status input (F-05/F-13); scorecard five-state taxonomy + one controlled live BB scorecard verification. (M)
5. DB-first reads + background sync / scheduler-owned freshness; measure TTFB & time-to-first-match before/after. (F-07, M)
6. India Matches UI per §5.2 (categories × status × date presets incl. IST bucketing F-08, composing with existing filters). (M, after P0)

**P2 — integrity & polish:**
7. Migration (approved): FKs, `(status,scheduled_at)` + mappings `internal_id` indexes, server-side team/format query support (F-09/F-10/F-15), filtered server queries (F-11), five-way empty states (F-12), `toInnings` nullability (F-14).
8. Product additions (Section 15 order), each gated on verified provider data + quota model.

## 18. Production readiness assessment

**Not production-ready.** Blockers: fixture discovery scope (F-02) and format parsing (F-01) — both user-visible daily; canonical identity absence (F-04) blocks the flagship India feature; stored-status inconsistency (F-05) is masked but not repaired; scorecard path is unverified against a real completed match in this environment; SSE/browser journey and provider-outage drill unverified live. When P0+P1 land and are re-audited (with a scheduler-enabled staging run inside quota), readiness can be reassessed. Production scheduler enablement, quota changes, migrations, and DB backfills all require explicit approval and are out of scope here.

---
*Audit by inspection + local execution only. No production systems were touched; no commits/pushes/deploys; the only file added by this audit is this report.*

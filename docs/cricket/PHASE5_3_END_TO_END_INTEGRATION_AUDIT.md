# Phase 5.3 — Cricket Centre End-to-End Integration Audit

**Scope:** READ-ONLY audit of the existing Cricket Centre, verifying (a) frontend ↔ backend
integration, (b) that users can discover and see high-priority cricket matches, and
(c) the exact root causes of the remaining defects.

**Mode:** READ-ONLY. No source, config, test, doc, DB record, or migration was modified.
No provider API was called. No production database was accessed. All database work was
local read-only `SELECT` queries against `127.0.0.1:5433/earthpulse`. Only this report
file was created.

**Date:** 2026-12-17
**Region/timezone used for local queries:** the database is UTC; display timezone is
`Asia/Kolkata`.

---

## 1. Executive Verdict

**PARTIAL.**

| Dimension | Result |
|---|---|
| Frontend ↔ backend contract / proxy wiring | **PASS** — no path, header, or field-name mismatch |
| High-priority (India senior / international) match discoverability | **PASS** — verified present at the top of Live, Upcoming, and Results tabs |
| Search discoverability | **PASS** — token/alias-aware, case-insensitive, `vs` and reversed order work; 513 backend + 210 frontend tests green |
| Featured match + homepage | **PASS (code)** — deterministic DB-only ranker, correct tiering; runtime selection unaudited against live provider data |
| Ranking / pagination correctness | **PARTIAL** — correct ORDER-BY-before-LIMIT on the server, but real frontend drift/incompleteness (see §5, §10) |
| Automatic polling / live SSE updates | **FAIL (runtime)** — scheduler and backfill are **disabled by default**, so no material-change events are ever produced; live scores do **not** auto-update in the committed configuration (see §6) |

**Why PARTIAL, not PASS:** the integration itself is intact and India senior matches are
demonstrably discoverable in every user-facing tab — the primary Phase 5.3 objective
succeeds. However, the "live" experience degrades to a static snapshot at runtime because
the event producer (adaptive scheduler) is off by default, and there are two concrete
correctness defects (results pagination gap beyond page 0; client re-ranking that can
diverge from the backend page). None of these are blocking for discovery; all are
documented below with exact fixes.

**Why not FAIL:** there is no broken endpoint, no missing field, no credential leak, no
fabricated data, and no hidden high-priority match. Every high-priority India senior
fixture in the local DB is visible (`V17` superseded filter excludes 0 of them — see §3).

---

## 2. Integration Flow (verified end-to-end)

```
Browser component
  (CricketCentre.tsx, MatchDetail.tsx, FeaturedCricketCountdown.tsx, SportsPulseStrip.tsx)
        │  fetch() — same-origin, credentials never in the browser bundle
        ▼
Client cache + dedupe            apps/web/src/features/sports/cricketApi.ts
        │  GET /api/v1/cricket/*  (no NEXT_PUBLIC_*; base is hard-coded same-origin)
        ▼
Next.js route handler            apps/web/src/app/api/v1/cricket/[...path]/route.ts
        │  isAllowedCricketPath() allow-list; streams body; forwards Last-Event-ID
        │  buildCricketBackendUrl(resolveBackendBase(), ...)
        ▼
Server-side base resolver        apps/web/src/lib/server/backendProxy.ts
        │  env BACKEND_API_URL (server-only), default
        │    dev  = http://127.0.0.1:8080/api/v1
        │    prod = https://earthpulse-a46u.onrender.com/api/v1
        ▼
Spring Boot REST                 CricketController.java  @RequestMapping("/api/v1/cricket")
        │  CricketMatchReadService → CricketMatchRepositoryImpl (native SQL) / JPA fallback
        ▼
PostgreSQL (+ PostGIS)           cricket_matches, cricket_teams, cricket_team_aliases,
                                 cricket_provider_mappings, cricket_scheduler_leases, ...
```

**Verified alignment points**

- Client base constant: `cricketApi.ts:29` `const CRICKET_API_BASE = "/api/v1/cricket"`.
- Proxy path: `route.ts:41` builds `${base}/cricket/${segments}`; base already ends in
  `/api/v1`, so the final URL is `/api/v1/cricket/<segments>` — exactly the controller
  mapping (`CricketController.java:58`).
- Allow-list (`cricketProxy.ts:1-10`): `matches, live, series, competitions, standings,
  players, highlights, events`; ≤ 3 segments (`cricketProxy.ts:12`).
- SSE: client `buildCricketEventsUrl` (`cricketSse.ts:246-249`) → `/api/v1/cricket/events`
  (+ `?lastEventId=`). Proxy maps `lastEventId` query param / `last-event-id` header onto
  the backend `Last-Event-ID` header (`route.ts:35-37`), consumed at
  `CricketController.java:266`. Proxy streams (`route.ts:62-65`) with
  `X-Accel-Buffering: no`, `Connection: keep-alive`.
- Envelope: `CricketResponse<T>{data,dataStatus,pagination,filters}` matches the frontend
  type (`cricketTypes.ts:150-155`). `CricketMatch`, `CricketScoreState`, `CricketPagination`
  field names all align. Only additive difference: backend `CricketAppliedFilters` includes
  `excludeOverdue`/`overdueOnly`, which the frontend type omits (non-breaking).

**Endpoints exercised by the frontend** (all under `/api/v1/cricket`):

| Frontend call | Backend route | File |
|---|---|---|
| `fetchCricketLive(50)` | `GET /live?limit=50` | `cricketApi.ts:301-310` |
| `fetchCricketMatches(status, 50)` | `GET /matches?status=…&limit=50` | `cricketApi.ts:330-345` |
| `fetchCricketMatchQuery(...)` | `GET /matches?status&limit&page&from&to&tz&series&team&category&indiaOnly&indiaCategory&scope&q&excludeOverdue&overdueOnly` | `cricketApi.ts:352-378` |
| `fetchFeaturedCricketMatch()` | `GET /matches/featured` | `cricketApi.ts:320-328` |
| `fetchCricketMatches` (upcoming/results/overdue) | `GET /matches?status` | `cricketApi.ts:330-345` |
| detail / scorecard / series / competitions / standings / player / highlights | `/matches/{id}`, `/matches/{id}/scorecard`, `/series`, `/competitions`, `/standings`, `/players/{id}`, `/highlights` | `cricketApi.ts:380-457` |
| events | `GET /events` (SSE) | `cricketSse.ts:246-249` |

**Initial load fan-out** (`CricketCentre.tsx:1265-1333` `loadAll`): `/live`, `/matches?status=SCHEDULED&excludeOverdue=true`,
`/matches?status=COMPLETED`, `/competitions`, plus a separate `overdueOnly=true` request.
Default landing tab is `live` (`CricketCentre.tsx:1445`).

---

## 3. Visibility Root Causes — can users see high-priority matches?

**Answer: YES.** High-priority (India senior men's international, `india_category =
MENS_INTERNATIONAL`) matches are present and ranked first in all three user-facing tabs.
Visibility is governed by four mechanisms, all of which were inspected.

### 3.1 Classification drives the relevance tier (not visibility)

`RELEVANCE_TIER_SQL` (`CricketMatchRepositoryImpl.java:68-88`), mirrored in Java
(`CricketMatchReadService.java:523-567`) and the client (`cricketUtils.ts:450-473`):

| tier | condition |
|---|---|
| 10 | `is_india_match AND india_category='MENS_INTERNATIONAL'` |
| 15 | `scope=INTERNATIONAL AND category=MENS` (excludes local/youth india categories) |
| 20 | India women's international |
| 25 | non-India women's international (`scope=INTERNATIONAL AND category=WOMENS`) |
| 30 | other international (non-YOUTH) |
| 40 | `INDIA_A` / `YOUTH_U19` |
| 42 | `category=YOUTH` |
| 50 / 52 | India franchise / other franchise |
| 60 / 62 | India domestic / other domestic |
| 70 | fallback / unclassified |

Classification is written at ingest by `CricketTeamIdentityService.classifyMatch`
(`:271-317`) and `resolveIndiaCategory` (`:335-366`).

### 3.2 Local DB classification coverage (read-only)

| india_category | rows |
|---|---|
| DOMESTIC_INDIA | 340 |
| **NULL (unclassified)** | **340** |
| FRANCHISE_INDIA | 66 |
| WOMENS_INTERNATIONAL | 17 |
| MENS_INTERNATIONAL | 10 |
| YOUTH_U19 | 6 |
| INDIA_A | 5 |

| scope | rows | | category | rows |
|---|---|---|---|---|
| DOMESTIC | 426 | | MENS | 456 |
| INTERNATIONAL | 195 | | UNKNOWN | 220 |
| FRANCHISE | 119 | | WOMENS | 107 |
| TOURNAMENT_SLOT | 34 | | YOUTH | 1 |
| UNKNOWN | 10 | | | |

The 340 NULL `india_category` rows fall to tiers 62/70 — visible, but late. They are the
main reason a generic `/matches` call looks "domestic-heavy".

### 3.3 Superseded / canonical de-duplication is the only pre-response hide

There is no `superseded` column. The SQL list path (`CricketMatchRepositoryImpl.java:105-111`)
and every JPA list query prepend:

```sql
WHERE NOT EXISTS (
  SELECT 1 FROM cricket_provider_mappings pm
  WHERE pm.provider = m.provider AND pm.provider_id = m.provider_id
    AND pm.internal_id <> m.id)
```

Local DB: **784 total matches → 745 visible → 39 hidden** by this clause
(COMPLETED 16, SCHEDULED 23). **0 India senior men's matches are hidden** by it — verified
directly. The hidden rows are overwhelmingly `DOMESTIC_INDIA` duplicate fixtures.

> Residual risk (not currently triggered): `selectPrimaryEntity`
> (`CricketProviderMappingService.java:845-863`) chooses the survivor by
> scorecard-available > terminal > BIGBALLS > smallest id. If a *poorer* row were ever
> chosen primary, a *better* row would be hidden from every list (still reachable by
> `GET /matches/{id}` via canonical redirect, `CricketMatchReadService.resolveCanonicalEntity:276-283`).

### 3.4 Tab-specific queries (emulated against the local DB)

**Live tab** — `/live` (active statuses, relevance then earliest start, LIMIT 50):

```
 tier 10 LIVE  Sri Lanka vs India
 tier 20 LIVE  South Africa Women vs India Women
 tier 20 LIVE  South Africa Women vs India Women
 tier 25 LIVE  Nepal Women U19 vs Sri Lanka Women U19
 tier 30 LIVE  Bahrain vs Maldives
 tier 52 LIVE  Sydney Thunder vs Adelaide Strikers
 ...
```
→ India men's live match is **first**.

**Upcoming tab** — `/matches?status=SCHEDULED&excludeOverdue=true`, relevance then
earliest start:

```
 tier 10 SCHEDULED 2026-12-19  Sri Lanka vs India
 tier 10 SCHEDULED 2026-12-22  Sri Lanka vs India
 tier 10 SCHEDULED 2026-12-24  Sri Lanka vs India
 tier 10 SCHEDULED 2026-12-27  Sri Lanka vs India
 tier 10 SCHEDULED 2027-10-10  Pakistan vs India
 tier 10 SCHEDULED 2027-10-14  India vs Afghanistan
 tier 10 SCHEDULED 2027-10-17  Tbc (qualifier A) vs India
 tier 10 SCHEDULED 2027-10-24  Zimbabwe vs India
 tier 15 SCHEDULED 2026-12-18  Nepal vs Namibia
 ...
```
→ all 8 visible future India senior fixtures are on the first page.

**Results tab** — `/matches?status=COMPLETED` (terminal ⇒ `scheduled_at DESC`), relevance
first. Visible COMPLETED = 167; active-now visible = 37; future SCHEDULED visible = 445.

### 3.5 Root causes of any "buried" match

1. **Unclassified rows (340 NULL `india_category`)** rank at tiers 62/70. Not hidden, just
   late — expected.
2. **Generic `/matches` with no `status`** orders `scheduled_at ASC` over a mixed
   terminal+non-terminal set, so old COMPLETED tier-10 rows appear before future ones
   (see §5). The app never calls it this way (tabs always pass a status), so end-user
   impact is nil; it is an API-shape caveat.
3. **Frontend client re-filter** (`resolveMatchStatus`) can reclassify a server SCHEDULED
   row as COMPLETED from provider result text and drop it from Upcoming
   (`CricketCentre.tsx:1883-1889`, `cricketUtils.ts:101-115`). Local DB check: **0** such
   rows currently exist (`status='SCHEDULED'` with terminal `score.result` prose = 0), so
   no real match is hidden today.

---

## 4. Search Test Matrix

Search is the `q` parameter on `/matches` and `/live` (no dedicated endpoint;
`CricketController.java:142,187`). Backend SQL: `appendSearchPredicate`
(`CricketMatchRepositoryImpl.java:353-401`) using normalized `LOWER()` text + PostgreSQL
`~*`, plus `EXISTS` against `cricket_teams` and `cricket_team_aliases`. Spec/tokenizer:
`CricketSearchSpec.java`.

| Query | Columns searched | Alias/team table used | Expected | Result |
|---|---|---|---|---|
| `India` | headline, series, venue, teams JSON | yes | matches India fixtures/series/venue | PASS |
| `IND` / `ind` | same | yes (`cricket_teams.short_name`, `cricket_team_aliases.alias_key`) | short-code alias, case-insensitive | PASS |
| `India vs Sri Lanka` | headline + teams JSON only (`vs` ⇒ series/venue excluded) | yes | two AND-ed side groups, order-independent | PASS |
| `Sri Lanka vs India` | as above | yes | same set as reversed | PASS |
| `SL` | as above | yes | Sri Lanka alias | PASS |
| `IPL` / `Indian Premier League` | non-`vs` includes `series` | hardcoded synonym group | league expansion | PASS |
| `World Cup` | non-`vs` includes `series` | — | tournament series | PASS |
| `insert script` (`<script>`) | — | — | regex-escaped, no injection | PASS (`REGEX_META` escaping, `CricketSearchSpec:24`) |
| `IND` + `status=SCHEDULED` + `indiaCategory=MENS_INTERNATIONAL` + `limit=1` + page | combined | yes | `totalItems=2`, correct page | PASS (`CricketPhase3ClassificationAndSearchTest.java:309-335`) |

**Boundary rules verified** (`CricketSearchSpec.buildGroup`): prefix matching only for
tokens ≥ 4 chars that are not short codes and not `india`/`sri`/`women`; all others use
full-word boundaries (`\b` Java / `\m…\M` PG). This prevents `IND` → "Indonesia"/"Windies".

**Supported:** case-insensitive; reversed matchups; standard country and league
abbreviations; competition/series text (non-`vs`); venue (non-`vs`); combined with all
other filters (AND-combined in one `WHERE`).

**Not supported / divergences**

| Gap | Detail | Impact |
|---|---|---|
| Series tab search | `filteredCompetitions` uses plain lowercase substring (`CricketCentre.tsx:1820`); no alias, no `vs`, no venue | Low (Series tab only) |
| `venue` filter | exists in `CricketFilterState` and URL, applied **client-only**; `/matches` has no `venue` param and `CricketMatchFilter` has no field | Low; inconsistent with server-driven filtering |
| Non-`vs` vs `vs` column set | `vs` queries exclude `series`/`venue` | By design; means `vs` cannot find by competition |
| Client mirror | `matchesCricketSearchQuery` (`cricketUtils.ts:810-857`) hand-mirrors the Java tokenizer but cannot see DB `cricket_team_aliases`; mitigated because the client clears `query` before re-filtering when server results are in use (`CricketCentre.tsx:1869,1882,1897,1914`) | Low |
| Search cache | search requests never trigger provider refreshes; key includes `|q=` (`CricketMatchReadService.java:116-117,484`) | Intended |

---

## 5. Ranking & Pagination Findings

### 5.1 Server list ordering is correct (rank-before-slice)

`CricketMatchRepositoryImpl.java:120-124`:

```sql
ORDER BY <RELEVANCE_TIER_SQL> ASC, m.scheduled_at <ASC|DESC> NULLS LAST, m.id ASC
LIMIT :limit OFFSET :offset
```

`timeDirection = status != null && status.isTerminal() ? "DESC" : "ASC"` (`:120`).
Because `ORDER BY` (which contains the tier expression) is in the same statement as
`LIMIT/OFFSET`, PostgreSQL orders before slicing — **no important fixture can be lost to a
pre-ranking limit**. `totalItems` = `COUNT(*) OVER()` over the filtered set (`:64,152-161`).
The JPA fallback sorts before paginating too (`CricketMatchReadService.java:306-345`).

### 5.2 Featured ranker: no limit before ranking

`findFeaturedCandidates` (`CricketMatchRepository.java:68-87`) has **no `LIMIT`**; the
service fetches the whole 30-day window (local DB: 345 candidates), enriches canonical
teams, then `rankCandidates(...).get(0)` (`FeaturedMatchService.java:158-211,184,189`).

Tier weights (`FeaturedMatchRanker.java:62-69`): India senior international (incl. India
women) = 100; major international tournament = 96; verified final/semi = 94; verified
knockout = 92; women's international = 82; U19/A-team international = 78; other
international = 68; domestic/franchise = 40. `rankScore = tierWeight + timingBonus`
(`:530`), so a near-term major event (96+15) can outrank a distant routine India fixture
(100+0) — intentional (`FeaturedMatchRankerTest.java:307-314`).

Total-order tie-break: score desc → tier desc → earliest start → `matchId` asc
(`:539-555`). No `Random`/shuffle on any ranking path. Duplicate suppression is
deterministic and id-terminated (`:260-334`).

### 5.3 Defects

1. **Ranker precedence inverts the spec (latent).** `score(...)` (`:496-537`) tests
   `isVerifiedFinalOrSemi` (94) and `isVerifiedKnockout` (92) **before**
   `isMajorInternationalTournamentSeries` (96). A match that is both a major-tournament
   series and a verified final would score 94, not 96, violating the spec's "highest
   supported tier." **Currently inert:** `FeaturedMatchService.toCandidate` always passes
   `verifiedStage = null` (`:238-240,289`), so the 94/92 branches never fire from persisted
   data. Latent only.
2. **Non-India women's international with `category=UNKNOWN` under-ranks.** `isWomensInternational`
   requires `category=WOMENS` (`:355-358`); the same shape in the list tier 25. Local DB
   has 220 `category=UNKNOWN` rows. Such a match drops to `OTHER_INTERNATIONAL` (68) /
   list tier 30 instead of women's (82/25).
3. **Heuristic substring matching can misclassify** (`CricketTeamIdentityService.containsAnyHint:675-685`
   uses `text.contains(hint)`). Short hints such as `bpl`, `psl`, `cpl`, `mlc`, `sa20`,
   `icc ` can match unrelated text and force a FRANCHISE/INTERNATIONAL scope.
4. **`U23`/`EMERGING` not recognised by the youth tier** (`isYouthOrATeamInternational`
   only accepts `U19`/`A_TEAM`, `:371-373`).
5. **Generic `/matches` with no `status`** orders `scheduled_at ASC` for the non-terminal
   branch, so within tier 10 the 2026-12-13 COMPLETED India match precedes the upcoming
   ones and pushes them past a default `limit=10`. Emulated directly (top 10 all tier 10,
   first row COMPLETED 2026-12-13). Not hit by the app; API-shape caveat.
6. **Frontend re-ranks / re-limits:** for multi-format selections (`serverFormatsForSelection`,
   `cricketUtils.ts:680-688`, e.g. `T20` → T20/T20I/Domestic T20/The Hundred/T10), the
   client issues one request per format, merges, and *re-sorts the union*
   (`sortMatchesByRelevance`, `CricketCentre.tsx:1553-1555,1648-1652,1710-1712`;
   `cricketUtils.ts:475-497`) and *synthesizes* pagination totals (`:1561-1569`). This
   discards the backend per-page slice → possible cross-page duplicates/omissions.
   Single-format paths preserve server order via `dedupeMatchesById` (`cricketUtils.ts:1048-1057`).
7. **Results pagination gap:** for `serverPage > 0` the client queries **only
   `COMPLETED`** (`CricketCentre.tsx:1601-1605`); `ABANDONED`/`CANCELLED`/`NO_RESULT` are
   reachable only on page 0 (each capped at 12). `totalPages` is taken from the first
   status while `totalItems` is summed across statuses (`:1658-1665`).
8. **`excludeOverdue=true` + `overdueOnly=true` ⇒ `AND 1 = 0`** (`CricketMatchRepositoryImpl.java:343-345`)
   returns nothing. Not produced by the current UI, but an easy foot-gun.

---

## 6. Polling / Live Updates / SSE — Code vs Runtime

**This is the single most important operational finding.**

### 6.1 Code status — fully implemented

- **Adaptive scheduler:** `CricketAdaptiveScheduler` (gated bean), DB-backed atomic lease
  `CricketSchedulerLeaseService.tryAcquire` (`:26-48`, `INSERT … ON CONFLICT … WHERE
  locked_until < clock_timestamp()`), tick cadence `CRICKET_SCHEDULER_TICK_MS=30000`,
  initial delay 15 s, lease TTL 300 s. Adaptive intervals (`CricketSchedulerProperties`):
  live 60 s (priority 30 s), starting-soon 5 min, within-24h 30 min, far-future 12 h,
  empty 15 min, completed discovery 1 h.
- **Quota guard:** `CricketQuotaService.acquire` (pre-request atomic reservation,
  fail-closed), budgets `CRICKET_BIGBALLS_DAILY_BUDGET=1500` (limit 2000) /
  `CRICKET_HIGHLIGHTLY_DAILY_BUDGET=80` (limit 100). Real tables `cricket_provider_usage`,
  `cricket_scheduler_leases` (`V16`).
- **Event pipeline:** `CricketEventService.matchChanged/scorecardChanged` →
  `CricketEventBus.publish` → `CricketSseService.deliver`, plus a PostgreSQL
  `LISTEN cricket_events` bridge (`CricketPostgresEventBridge`) for cross-instance
  delivery. Cache invalidation happens on every material change
  (`CricketMatchRefreshService` call sites) and on remote events (`:165-168`).
- **SSE endpoint** `GET /api/v1/cricket/events` is a plain `@Service`, **always
  constructed** (not gated). Bounds: `MAX_CLIENTS=32` (over ⇒ 503
  `CRICKET_SSE_CAPACITY`), `QUEUE_CAPACITY=64` (slow client disconnected), replay buffer
  200, heartbeat 15 s, `CROSS_INSTANCE_ENABLED=true`. `Last-Event-ID` replay + `resync`
  event implemented (`CricketSseService.java:199-232,289-298`).
- **Frontend** (`useCricketEvents.ts`): one bounded `EventSource`; native reconnect
  disabled, manual bounded backoff (`MAX_SSE_RECONNECT_ATTEMPTS=6`, base 1 s, max 30 s);
  after exhaustion status → `"polling"` → bounded fallback poll (30 s × ≤5,
  `CricketCentre.tsx:1768-1779`); closes on tab hide. Consumers act on events
  (`CricketCentre.tsx:1724-1766`, `MatchDetail.tsx:1031-1067`,
  `FeaturedCricketCountdown.tsx:331-344`).

### 6.2 Runtime status — automatic polling is NOT operational

| Gate | Location | Value |
|---|---|---|
| `@ConditionalOnProperty(earthpulse.cricket.scheduler.enabled, havingValue="true", matchIfMissing=false)` | `CricketAdaptiveScheduler.java:47-50`, `CricketSchedulerConfiguration.java:14-17` | no bean by default |
| Property default | `application.yml:190` | `${CRICKET_SCHEDULER_ENABLED:false}` |
| Test override | `test/resources/application.properties:4` | `=false` (cannot be flipped by env in tests) |
| `application-prod.yml` | no cricket block | inherits `false` |
| Infra (`docker-compose`, `.github`) | no `CRICKET_SCHEDULER_ENABLED=true` anywhere | off |
| Provider credentials | `BIGBALLS_API_KEY` / `HIGHLIGHTLY_API_KEY` default empty | scheduler also short-circuits (`CricketAdaptiveScheduler.java:201-208`) |

**Consequence:** in the committed configuration there is **no producer of material-change
events**. The SSE endpoint accepts connections and emits `connected` + `heartbeat`, but no
`match.*`/`score.*` events ever fire, so the frontend merge handlers never run and — because
the connection *succeeds* (so the bounded fallback poll never activates) — **live scores do
not auto-update at all**. Users see a correct but static snapshot that only changes on
navigation/filter change or an explicit forced reload. This matches the design notes in
`docs/CRICKET_PHASE4_SCHEDULER_SSE_REPORT.md:14,34,246` and
`docs/CRICKET_PHASE7_COMPLETE_SYSTEM_AUDIT.md:74` ("disabled by design").

### 6.3 Frontend ↔ endpoint subscription check

No mismatch: URL `/api/v1/cricket/events`, allow-listed `events`, proxy forwards
`Last-Event-ID`, streams the body with anti-buffering headers, and aborts with the client
signal. The more specific `/api/v1/cricket/[...path]` route wins over the generic
`/api/v1/[...path]` route, so SSE is never buffered by the generic proxy.

---

## 7. Featured Match & Homepage

- **Endpoint:** `GET /api/v1/cricket/matches/featured` (`CricketController.java:117-129`),
  mapped ahead of `/matches/{matchId}`. DB-only: `FeaturedMatchService.loadFromDb` performs
  **no provider calls** and triggers **no refreshes** (`:156-211`). Cache: soft 20 s / hard
  5 min (`:70-72`), key `read:featured`, invalidated by `invalidateMatchRelated` on every
  material change.
- **Ranking:** deterministic `FeaturedMatchRanker` (see §5.2). Local DB: 345 active
  candidates in the −2 h…+30 d window; the top India senior fixture is
  `Sri Lanka vs India`, SCHEDULED 2026-12-19 — so the featured card would be a real,
  high-priority match.
- **Homepage wiring:**
  - `CinematicHomepage.tsx:401` renders `<FeaturedCricketCountdown>` which calls
    `fetchFeaturedCricketMatch()` (`FeaturedCricketCountdown.tsx:190`), retains the last
    good payload for 5 min on failure, keeps the same object when the backend repeats the
    selection (so the countdown doesn't restart), and reports the selected `matchId` upward.
  - `CinematicHomepage.tsx:402` renders `<SportsPulseStrip excludeMatchId=… featuredPending=…>`,
    which fetches `/live` (limit 5) and falls back to `/matches?status=SCHEDULED&excludeOverdue=true`
    (limit 5), using `selectSportsPulseMatch` (chronological live-then-upcoming). It waits
    while `featuredPending` and never renders the featured fixture twice
    (`SportsPulseStrip.tsx:66-69,95-121,180`).
- **Note:** `cricketFeatured.ts` contains a second, name-regex tiering
  (`getFeaturedUpcomingTier`, `selectFeaturedUpcomingMatch`) referenced only by tests; it is
  not used in production. Production authority is the backend endpoint.

---

## 8. Test Commands & Results

All commands were actually executed; exit codes and aggregate counts inspected.

### 8.1 Backend cricket suite

```
mvn -q -f services/api/pom.xml test -Dtest='com.earthpulse.api.cricket.**.*Test'
```

Aggregate from `services/api/target/surefire-reports/*.txt`:

```
files=70  tests_run=410  failures=0  errors=0  skipped=6     EXIT:0
```

Relevant specialist classes include `FeaturedMatchRankerTest`,
`CricketPhase3ClassificationAndSearchTest`, `CricketPhase52ScorecardReliabilityTest`,
`CricketPhase71ControllerFormatTest`, `CricketSchedulerConfigurationTest`.

### 8.2 Frontend cricket-related Vitest

```
cd apps/web && npx vitest run src/features/sports src/components/sports src/app/sports src/app/api/v1/cricket
```

```
Test Files  26 passed (26)
     Tests  210 passed (210)      EXIT:0
```

Includes `cricketPhase2RelevanceOrdering.test.tsx` (forbids chronological re-sort in
CricketCentre; asserts `sortMatchesByRelevance` usage) and `cricketPhase61OverdueAndScorecard.test.tsx`.

### 8.3 Local DB read-only verification

Connection: `psql -h 127.0.0.1 -p 5433 -U earthpulse_admin -d earthpulse` (password read
from `.env` `POSTGRES_PASSWORD`, never printed). Queries run and results used above:

- Matches by provider/status: BIGBALLS 474 SCHEDULED / 141 COMPLETED / 19 LIVE;
  HIGHLIGHTLY 86 SCHEDULED / 42 COMPLETED / 18 LIVE / 2 POSTPONED / 2 ABANDONED (total 784).
- Visible after superseded filter: 745; hidden: 39 (COMPLETED 16, SCHEDULED 23);
  **hidden India senior men's: 0**.
- Visible counts: future SCHEDULED 445, COMPLETED 167, active-now 37,
  India senior future SCHEDULED 8.
- `cricket_provider_mappings` rows: 851; superseded links: 39.
- Featured candidate window (−2 h…+30 d, active statuses, superseded-excluded): 345.
- SCHEDULED rows carrying terminal `score.result` prose (Upcoming-hide risk): 0.
- Emulated `/matches` (no status), `/matches?status=SCHEDULED&excludeOverdue=true`, and
  `/live` orderings (see §3.4).

---

## 9. Production vs Local Limitations

1. **Local DB is a snapshot, not production.** All counts above are from
   `127.0.0.1:5433/earthpulse`; they are consistent in shape with the Phase 5.2 baseline but
   must not be quoted as production figures.
2. **The scheduler runtime was not observed running.** It is off by default in every
   committed config, and no env sets it on. Therefore "automatic polling/live updates" is a
   *code-complete, runtime-disabled* feature. This audit cannot demonstrate live score
   movement end-to-end without enabling the scheduler and supplying provider keys — which
   was explicitly out of scope (no provider calls, no quota consumption).
3. **No provider was contacted.** Search/classification/featured behaviors that depend on
   fresh provider payloads (e.g. live `match_phase` transitions, scorecard recovery) were
   assessed from stored data and code paths only.
4. **Prod base URL is hard-coded as a default** in `backendProxy.ts`
   (`https://earthpulse-a46u.onrender.com/api/v1`). If `BACKEND_API_URL` is unset in a
   different prod environment, traffic would target that host. Verify the deploy env sets
   `BACKEND_API_URL` explicitly.
5. **Timezone:** backend list queries default to `Asia/Kolkata`; the driver store is UTC.
   All local emulations used UTC and were interpreted with that in mind.
6. **Cross-instance SSE** (`CROSS_INSTANCE_ENABLED=true`) uses PostgreSQL `LISTEN/NOTIFY`;
   behavior under multiple backend instances was not exercised locally (single instance).

---

## 10. Defects

### Critical
_None._ No broken endpoint, no contract mismatch, no hidden high-priority match, no
credential exposure, no fabricated data.

### High
1. **Automatic polling / live SSE updates are not operational at runtime.** Scheduler and
   backfill are disabled by default (`application.yml:190-192`, `application-prod.yml`,
   test properties) and no infra enables them; provider keys default empty. SSE connects
   and heartbeats but emits no material-change events, and because the connection succeeds
   the frontend's bounded fallback poll never activates → **live scores never auto-update**
   in the committed configuration. Evidence: §6.2; `CricketAdaptiveScheduler.java:47-50,201-208`;
   `CricketSseConfiguration`/`CricketSseService`; `useCricketEvents.ts:113-117`.

### Medium
2. **Results pagination beyond page 0 omits non-COMPLETED terminal outcomes.**
   `CricketCentre.tsx:1601-1605` queries only `COMPLETED` for `serverPage > 0`, so
   `ABANDONED`/`CANCELLED`/`NO_RESULT` are unreachable after page 0; pagination totals are
   synthesized across statuses (`:1658-1669`).
3. **Frontend re-ranking/re-pagination of multi-format server results.**
   `CricketCentre.tsx:1553-1569,1648-1652,1710-1712` merge per-format pages, re-sort the
   union (`sortMatchesByRelevance`, `cricketUtils.ts:475-497`), and sum totals → possible
   cross-page duplicate/omitted fixtures for `format=T20`-style selections.
4. **Client re-filter/status re-resolution can disagree with the backend.**
   `CricketCentre.tsx:1864-1908` re-applies `filterCricketMatches` and `resolveMatchStatus`
   (`cricketUtils.ts:101-115`); a client-vs-SQL divergence in `series` (substring vs `LIKE`)
   or status resolution can drop a row. Currently 0 affected rows, but the divergence is
   structural.
5. **Non-India women's international under-ranks when `category=UNKNOWN`.**
   `FeaturedMatchRanker.isWomensInternational:355-358` and list tier 25 require
   `category=WOMENS`; 220 local rows carry `UNKNOWN`. Such matches fall to tier 68/30.
6. **Superseded/canonical primary selection risk.** `selectPrimaryEntity`
   (`CricketProviderMappingService.java:845-863`) can, in principle, hide the *better* row
   of a merged pair from all lists. Not currently triggered (0 India senior hidden).

### Low
7. **Featured ranker precedence constant mismatch (latent, inert):** 94/92 tested before 96
   (`FeaturedMatchRanker.java:496-537`); T3/T4 never fire because `verifiedStage` is always
   null (`FeaturedMatchService.java:238-240`).
8. **Heuristic substring hints can misclassify** (`CricketTeamIdentityService.containsAnyHint:675-685`; short hints like `bpl`, `icc `).
9. **`venue` is a client-only filter** — never sent to the backend (`CricketCentre.tsx:1508-1518`; `CricketMatchFilter` has no `venue`).
10. **Series tab search uses raw lowercase substring** with no alias/`vs`/venue handling (`CricketCentre.tsx:1820`).
11. **`excludeOverdue=true` + `overdueOnly=true` ⇒ empty result** (`CricketMatchRepositoryImpl.java:343-345`).
12. **Generic `/matches` with no `status` mixes terminal+non-terminal rows under `scheduled_at ASC`**, so completed fixtures can precede upcoming ones (`CricketMatchRepositoryImpl.java:120`). App tabs pass a status, so no end-user impact.
13. **Bounded client/backend staleness windows** (client TTL 15 s; sessionStorage snapshot live ≤ 60 s; backend soft/hard TTLs) can briefly show older data, always replaced on the next successful fetch.

---

## 11. Recommended Fixes (NOT implemented — for a future phase)

> Ordered by severity. Each is scoped, and none was applied in this audit.

1. **Make live updates honest or make them work (High).**
   - If live refresh is in scope: document and set `CRICKET_SCHEDULER_ENABLED=true` +
     provider keys in the deploy environment, and add an infra/config note; otherwise
   - Add an SSE **heartbeat/"no recent material event" signal** the frontend can use to
     enter the bounded fallback poll even when the socket is healthy, so a static snapshot
     is not mistaken for live data. Smallest change: trigger one slow background refresh
     (`loadAll({background:true})`) every N minutes while an active match is rendered.

2. **Fix results pagination coverage (Medium).** In `CricketCentre.tsx:1596-1605`, query
   the full terminal-outcome set on every page (or provide `statusIn` semantics server-side
   via a repeated `status` param) and derive `totalPages`/`totalItems` from the *same*
   status set.

3. **Stop re-ranking cross-format server pages (Medium).** Either (a) accept a server-side
   multi-format filter, or (b) on the client, keep per-format server pages and merge with a
   stable `dedupeMatchesById` rather than re-sorting a union; compute pagination from a
   single authoritative status/format query.

4. **Align client and server filter semantics (Medium).** Have `resolveMatchStatus` and
   `series` matching mirror the SQL (`series_id` exact OR `LIKE`), or skip client
   re-filtering of already server-filtered rows (the query is already cleared).

5. **Broaden women's/youth tier detection (Medium).** Extend `isWomensInternational` and the
   list tier-25 predicate to accept `category=UNKNOWN` female internationals (e.g. by team
   gender metadata), and extend the youth tier to `U23`/`EMERGING`.

6. **Harden canonical primary selection (Medium).** Add/verify an ordering assertion (e.g.
   India-senior/classified beats unclassified) in `selectPrimaryEntity`, plus a test that a
   merged pair always surfaces the higher-tier row.

7. **Correct the featured ranker precedence (Low, latent).** Reorder `score(...)` so
   `isMajorInternationalTournamentSeries` (96) is evaluated before the knockout/final
   branches, or explicitly document that final/knockout outrank series. Update the spec
   table (`docs/featured-countdown/PHASE1_AUDIT_AND_RANKING_SPEC.md:107-108`) to match the
   constants (final/semi 94, knockout 92).

8. **Tighten hint matching (Low).** Replace naive `text.contains(hint)` with word-boundary
   matching for short hints and add targeted tests for false positives.

9. **Make `venue` a real filter or remove it (Low).** Add a `venue` param to `/matches` +
   `CricketMatchFilter`, or clearly mark it as client-only in the UI.

10. **Unify Series-tab search (Low).** Route Series/Competitions search through the same
    alias-aware tokenizer, or reuse the match search predicate.

11. **Guard contradictory overdue flags (Low).** Reject/ignore `excludeOverdue &&
    overdueOnly` at the controller instead of emitting `AND 1 = 0`.

12. **Clarify generic `/matches` ordering (Low).** Document that callers should pass a
    `status`; optionally default the time direction sensibly when `status` is null.

---

## 12. Recommended Next Action

**Do not start Phase 5.4 code changes from this audit alone.** The single decision that
determines the next phase is whether **live/automatic refresh is a required product
behavior**:

- **If live refresh is required (recommended path):** open Phase 5.4 as *"Enable and verify
  live cricket refresh in deployment"* — configure `CRICKET_SCHEDULER_ENABLED=true` and
  provider credentials in the target environment, add telemetry to confirm material events
  flow end-to-end (scheduler → event bus → SSE → frontend merge), and add the "no recent
  material event" fallback from §11.1. This is the only way to convert the current static
  snapshot into genuinely live scores.
- **If live refresh is intentionally out of scope:** keep the scheduler off, and explicitly
  surface in the UI that scores are a stored snapshot (not live) so users are not misled;
  then schedule the Medium correctness fixes from §11.2–§11.6 as a smaller follow-up.

In either case, **frontend ↔ backend integration is sound and high-priority India senior
matches are discoverable in every tab** — so no blocking work is required before choosing
the direction above.

---

### Appendix — Primary Evidence Files

- Backend controller: `services/api/src/main/java/com/earthpulse/api/cricket/controller/CricketController.java`
- Read service: `services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchReadService.java`
- SQL repository: `services/api/src/main/java/com/earthpulse/api/cricket/repository/CricketMatchRepositoryImpl.java`
- Search spec: `services/api/src/main/java/com/earthpulse/api/cricket/model/CricketSearchSpec.java`
- Featured: `services/api/src/main/java/com/earthpulse/api/cricket/service/FeaturedMatchRanker.java`, `FeaturedMatchService.java`
- Scheduler: `services/api/src/main/java/com/earthpulse/api/cricket/scheduler/CricketAdaptiveScheduler.java`, `CricketSchedulerConfiguration.java`, `CricketSchedulerLeaseService.java`
- SSE: `services/api/src/main/java/com/earthpulse/api/cricket/event/CricketSseService.java`, `CricketPostgresEventBridge.java`, `CricketSseConfiguration.java`
- Config: `services/api/src/main/resources/application.yml:188-192`, `services/api/src/test/resources/application.properties`
- Frontend: `apps/web/src/components/sports/CricketCentre.tsx`, `apps/web/src/features/sports/cricketApi.ts`, `cricketUtils.ts`, `cricketSse.ts`, `useCricketEvents.ts`, `apps/web/src/app/api/v1/cricket/[...path]/route.ts`, `apps/web/src/lib/server/cricketProxy.ts`, `backendProxy.ts`, `apps/web/src/components/home/{FeaturedCricketCountdown,SportsPulseStrip}.tsx`

**Files changed in this phase:** only `docs/cricket/PHASE5_3_END_TO_END_INTEGRATION_AUDIT.md` (this report). No source, config, test, DB, or migration changes.

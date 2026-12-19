# Phase 2 — Featured Match API Report

**Status: complete, uncommitted, awaiting review.**
Implements the approved Phase 1 ranking policy as a read-only, provider-free backend endpoint.

---

## 1. Changed files

### New — API models (`services/api/src/main/java/com/earthpulse/api/cricket/model/`)
| File | Purpose |
|---|---|
| `FeaturedMatch.java` | Response DTO: match identity, UTC start instant, display timezone, status/phase, lifecycle, ranking block. `logoUrl` intentionally never populated (unlicensed). |
| `FeaturedTeamRef.java` | Minimal team identity (`id`, `name`, `shortName`, `color`, nullable `logoUrl` — always `null`). |
| `FeaturedRanking.java` | `tier`, `tierWeight`, `timingBonus`, `score`, human-readable `explanation`. |
| `FeaturedLifecycle.java` | `LIVE_NOW`, `STARTING_SOON`, `UPCOMING`, `AWAITING_CONFIRMATION`. |

### New — ranking + selection (`services/api/src/main/java/com/earthpulse/api/cricket/service/`)
| File | Purpose |
|---|---|
| `FeaturedMatchRanker.java` | Pure engine: eligibility filters, conservative identity-based duplicate suppression, tier/timing scoring, strict tie-breaking, `rescore`. No DB, provider, or clock access. |
| `FeaturedMatchService.java` | DB-first cached selection: shared cache key `read:featured`, soft TTL 20 s / hard TTL 5 min, stale-generation-only reload guard, empty-pool → `null` payload + `availability=EMPTY`. Never triggers provider calls, syncs, or scheduler jobs. |

### Edited — existing files
| File | Change |
|---|---|
| `repository/CricketMatchRepository.java` | Added read-only JPQL `findFeaturedCandidates(graceStart, horizonEnd, activeStatuses)` (scheduled-in-window OR active-status rows). |
| `service/CricketCacheService.java` | `invalidateMatchRelated` now also evicts `read:featured`, so any persisted match mutation re-ranks the featured selection. |
| `controller/CricketController.java` | `GET /api/v1/cricket/matches/featured` returning the standard `CricketResponse` envelope. Optional setter-injected service keeps both legacy constructors untouched; unwired legacy tests get `503 FEATURED_UNAVAILABLE`. |

### New — tests (`services/api/src/test/java/com/earthpulse/api/cricket/`)
| File | Coverage |
|---|---|
| `service/FeaturedMatchRankerTest.java` | 38 tests: every tier, timing bonuses (live/awaiting/≤60m/≤6h/≤24h/≤72h/≤7d/≤14d/far), tie-breaking chain, women's & U19 fixtures, finals only when verified stage metadata is supplied, missing/invalid timestamps, postponed/terminal exclusion, stale-LIVE anomalies, awaiting-confirmation, duplicate suppression vs. genuine double-headers, placeholder teams, unclassified scope, empty pool, deterministic output. |
| `service/FeaturedMatchServiceTest.java` | 10 tests: caching (FRESH serves without DB), stale-TTL reload of terminal/overdue selections, empty pool, envelope shape, invalidation through `invalidateMatchRelated`, no provider/refresh triggers, DB-only reload. |
| `controller/CricketFeaturedMatchControllerTest.java` | 3 integration tests: (a) answers in <1 s while every provider method blocks 3 s → proves zero synchronous provider calls; (b) envelope shape + `logoUrl` absent + `pagination` absent; (c) terminal matches never featured after standard invalidation (rotation). Structural assertions only — the suite shares the dev PostgreSQL, so exact-selection determinism lives in the unit tests. |

No frontend files, migrations, or Phase 8.0 audit files were touched. Pre-existing user modifications (`pom.xml` postgres scope, `application.yml`/test-properties scheduler flags, all untracked cricket/frontend/docs work) were preserved.

---

## 2. Ranking examples (deterministic)

| Fixture | Tier (weight) | Timing bonus | Score |
|---|---|---|---|
| India senior international, starts in 30 min | `INDIA_SENIOR_INTERNATIONAL` (100) | `STARTING_SOON` +15 | **115** |
| India senior international, started 25 min ago (inside 2 h grace) | `INDIA_SENIOR_INTERNATIONAL` (100) | `AWAITING_CONFIRMATION` +18 | **118** |
| ICC Champions Trophy fixture in 5 h | `MAJOR_INTERNATIONAL_TOURNAMENT` (96) | `WITHIN_6H` +12 | **108** |
| Verified tournament final in 2 days | `VERIFIED_FINAL_OR_SEMI_FINAL` (94) | `WITHIN_72H` +6 | **100** |
| Verified tournament knockout in 2 days | `VERIFIED_TOURNAMENT_KNOCKOUT` (92) | `WITHIN_72H` +6 | **98** |
| Women's international in 20 h | `WOMENS_INTERNATIONAL` (82) | `WITHIN_24H` +9 | **91** |
| U19 international in 5 days | `U19_OR_A_TEAM_INTERNATIONAL` (78) | `WITHIN_7D` +3 | **81** |
| Other international in 5 days | `OTHER_INTERNATIONAL` (68) | `WITHIN_7D` +3 | **71** |
| Verified domestic/franchise in 3 days | `VERIFIED_DOMESTIC_FRANCHISE` (40) | `WITHIN_72H` +6 | **46** |

Tie-break chain: **score desc → tier weight desc → earliest start → match id asc** (stable across instances).

---

## 3. API response example

`GET /api/v1/cricket/matches/featured` — example derived from the DTOs and the controller test's verified shape (the backend was **not** restarted to capture it live, since restarting would resume provider polling and consume quota):

```json
{
  "data": {
    "matchId": "5f1c…",
    "homeTeam": { "id": "team-lk", "name": "Sri Lanka", "shortName": "SL", "color": "#1f4e79" },
    "awayTeam": { "id": "team-in", "name": "India", "shortName": "IND", "color": "#1c5fae" },
    "format": "ODI",
    "seriesName": "Sri Lanka tour of India",
    "seriesId": null,
    "seriesSeason": null,
    "venue": "M Chinnaswamy Stadium, Bengaluru",
    "scheduledAtUtc": "2026-12-16T13:30:00Z",
    "displayTimezone": "Asia/Kolkata",
    "displayTimezoneLabel": "IST",
    "matchStatus": "SCHEDULED",
    "matchPhase": "NOT_STARTED",
    "lifecycleState": "STARTING_SOON",
    "ranking": {
      "tier": "INDIA_SENIOR_INTERNATIONAL",
      "tierWeight": 100,
      "timingBonus": 15,
      "score": 115,
      "explanation": "India senior international — Sri Lanka vs India; starts in 30m; verified SCHEDULED"
    }
  },
  "dataStatus": {
    "degraded": true,
    "stale": false,
    "unavailableProviders": ["HIGHLIGHTLY"],
    "dataFreshness": "CACHED",
    "providers": ["BIGBALLS"],
    "availability": "AVAILABLE"
  }
}
```

Empty pool: `"data": null` with `"availability": "EMPTY"` — no invented fixture. Team `logoUrl` is always omitted (`@JsonInclude(NON_NULL)`).

---

## 4. Query & cache performance

`EXPLAIN (ANALYZE, BUFFERS)` against the dev DB (691 matches), real parameters (`graceStart = now−2 h`, `horizonEnd = now+30 d`, 5 active statuses):

```
Sort  (actual time=1.290..1.326 rows=396 loops=1)  Buffers: shared hit=59
  -> Seq Scan on cricket_matches  (actual time=0.017..0.768 rows=396)
Planning Time: 1.948 ms
Execution Time: 1.425 ms
```

- 396 candidate rows from 691; seq scan is optimal at this table size (single-table, filtered read).
- Cache: FRESH generations (≤20 s) serve with zero DB reads; STALE generations (20 s–5 min) are served immediately but pay one primary-key re-check per request to catch quiet terminal/overdue drift; HARD TTL 5 min forces a reload. `read:featured` is evicted by `invalidateMatchRelated` on every persisted match change.
- Zero provider calls, syncs, scheduler jobs, or quota changes from the endpoint (proved by the <1 s outage test with `verifyNoInteractions`).

---

## 5. Duplicate handling

- Suppression runs before scoring and only collapses records whose **provider identity, canonical team pair, exact scheduled instant, and every non-missing classification dimension agree**. Anything ambiguous (different provider, different instant, conflicting format/scope/category) is kept — genuine double-headers survive.
- Verified against the shared dev pool: duplicated provider rows for the same fixture (e.g. two BigBalls rows for one India ODI) collapse to one; distinct fixtures sharing a team pair at different times remain separate.
- Placeholder rows (`TOURNAMENT_SLOT`, `TBC`/`TBA` team names) and rows with unresolved team IDs are excluded rather than ranked.

---

## 6. Test results (executed, exit codes inspected)

| Suite | Result |
|---|---|
| `FeaturedMatchRankerTest` | 38 passed, 0 failed |
| `FeaturedMatchServiceTest` | 10 passed, 0 failed |
| `CricketFeaturedMatchControllerTest` | 3 passed, 0 failed |
| **Full backend suite (`mvn test`)** | **885 run, 0 failures, 0 errors, 6 skipped — BUILD SUCCESS** |

The 6 skips are pre-existing live-provider smoke/verification tests (`CricketProviderSmokeTest`, Phase 3/4/6 live validation suites) that skip when providers are unreachable/budget-exhausted — unrelated to this change.

Bugs found and fixed during implementation (kept as regression tests):
- Comparator reversal in the tie-break chain (tier weight direction).
- Reload guard firing on fresh generations (now STALE-only).
- `scope=UNKNOWN` rows passing eligibility then scoring `null` — now excluded as `unclassified_scope` (a genuine production-data bug found via the shared pool).

---

## 7. Remaining limitations

1. **T3/T4 (verified final/semi-final, knockout) are reserved but inactive**: `BigBallsMatchDto.round` is never persisted, so stage metadata does not yet reach the ranker. Tiers activate automatically once verified stage data is stored.
2. **`series_id` is null for most BigBalls rows** (466/577 in the snapshot) → `seriesId`/`seriesSeason` are frequently null; `seriesName` carries the display value.
3. **`scope=UNKNOWN` rows are excluded** rather than guessed into a tier (correct per "never invent importance", but those fixtures can never be featured until scope enrichment lands).
4. Candidate pool is intentionally conservative: fixtures beyond 30 days, started >2 h ago, terminal, placeholder, or stale-LIVE anomalies are never featured — an empty featured slot is possible on quiet days and is surfaced as `EMPTY`, not fabricated.
5. Tests share the dev PostgreSQL; controller tests therefore assert contract structure, not a fixed selected match.

---

**Stopping here for review.** Phase 3 (countdown UI) and Phase 4 (frontend integration) are not started. No commits, pushes, deploys, or migrations were made.

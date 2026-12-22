# EARTHPULSE Cricket — Phase 1: Zero Live Matches Root-Cause Report

**Date:** 2026-12-22  
**Status:** Investigation Complete (Empirical Proof from Code, Database, and Live Provider Responses)

---

## Executive Summary

The Cricket Centre displays **Live: 0** (while showing **Upcoming: 321**, **Results: 230**, and **Warning: Showing last known good cricket data. A refresh did not complete.**) due to a **critical JSON envelope parsing bug in `BigBallsCricketClient.fetchScores()`**, compounded by missing observation timestamps on other endpoints and a stopped local backend process.

Specifically:
1. **Primary Cause (`BigBallsCricketClient.fetchScores`)**: BigBalls `GET /v1/scores?sport=cricket&status=live&limit=50` returns HTTP 200 with live match data and fresh `updated_at` timestamps inside `data.scores.value` (array). However, `BigBallsCricketClient.fetchScores()` only checks `data.isArray()` or `data.get("live")` / `data.get("finished")`. It **never** reads `data.get("scores").get("value")`, so `fetchLiveScores()` and `fetchFinishedScores()` **always return empty lists (`[]`)**.
2. **Compounding Provenance Gap**:
   - `BigBallsCricketClient.fetchMatches()` (`/v1/cricket/matches`) returns `status: "live"` but **no `updated_at` field**, so `upsertBigBallsMatch()` writes `status_observed_at = NULL`.
   - `BigBallsCricketClient.fetchState()` (`/v1/cricket/matches/{id}/state`) is captured **hourly** by BigBalls (and returns `state: null` for newly live matches), so its `recorded_at` is frequently `null` or older than the 15-minute `CricketStatusAuthority.ACTIVE_STATUS_MAX_AGE` window.
   - Because `fetchLiveScores()` silently returned `[]`, `CricketMatchRefreshService.syncLive()` never called `updateScoreFromBulk()`, never persisted `updated_at` into `cricket_matches.status_observed_at`, still marked `BIGBALLS` as `UP`, and fell back to **Highlightly** `/matches` (which carries **no observation timestamp** and is capped at 80 requests/day).
3. **Database & Read-Path Behavior**:
   - In PostgreSQL (`earthpulse-postgres`), **0 of 1,188** rows in `cricket_matches` have `status_observed_at` populated (`with_obs = 0`), including all **16** rows with `status = 'LIVE'`.
   - `CricketMatchRepositoryImpl.activeStatusFreshnessPredicate()` and `CricketStatusAuthority.verify()` strictly require a non-null `status_observed_at` within 15 minutes and a non-null `status_provider`. All 16 `LIVE` rows are therefore excluded/downgraded as `UNVERIFIED`, yielding **Live: 0**.
4. **Warning Banner (`Showing last known good cricket data. A refresh did not complete.`)**:
   - Triggered in `CricketCentre.tsx` whenever `combinedStatus.stale` is `true` (set by `CricketMatchReadService.buildListResponse()` when `staleDb` is true — e.g., when the scheduler is not running or a refresh has not updated `updated_at` within `UPCOMING_DB_STALE_THRESHOLD` / `COMPLETED_DB_STALE_THRESHOLD`). In the local environment, the Spring Boot API process is currently stopped (last DB update `2026-12-21 13:53:02 UTC`).

---

## 12-Step Pipeline Trace & Evidence

### 1. BigBalls API Connectivity & Authentication
- **Check**: Probed `https://api.bigballsdata.com/v1/scores?sport=cricket&status=live&limit=50` and `/v1/cricket/matches?limit=5` with `Authorization: Bearer <BIGBALLS_API_KEY>`.
- **Result**: **HTTP 200** on all endpoints. Authentication and connectivity are healthy.

### 2. BigBalls Live Match Discovery Endpoint (`/v1/scores?sport=cricket&status=live`)
- **Actual Provider Response** (observed `2026-12-22T06:16:53Z`):
  ```json
  {
    "data": {
      "scores": {
        "value": [
          {
            "match_id": "1823d2e2-e7f7-43ea-a272-9cb03d47f21f",
            "home": 126,
            "away": 3,
            "status": "live",
            "updated_at": "2026-12-22T06:16:35.213Z"
          }
        ],
        "source": "stored",
        "via": "api",
        "confidence": 1,
        "fetchedAt": "2026-12-22T06:16:53.612Z",
        "ttlSeconds": 0
      }
    },
    "meta": { "source": "stored", "cached": false }
  }
  ```
- **Code Defect**: `BigBallsCricketClient.fetchScores()` (`services/api/src/main/java/com/earthpulse/api/cricket/client/BigBallsCricketClient.java`) checks only `data.isArray()`, `data.get("live")`, and `data.get("finished")`. It ignores `data.get("scores").get("value")`, returning `live = []` and `finished = []` on every call.

### 3. BigBalls Bulk Match Endpoint (`/v1/cricket/matches`)
- **Actual Provider Response** (`GET /v1/cricket/matches?date=2026-12-22&limit=50`):
  - **HTTP 200**, 16 matches: 15 `scheduled`, 1 `live` (`1823d2e2-e7f7-43ea-a272-9cb03d47f21f`).
  - Keys: `['id', 'sport', 'league', 'home', 'away', 'kickoff_utc', 'status', 'score', 'linescore', 'attendance', 'broadcast', 'round', 'has_odds']`.
  - **No `updated_at` field is present**, so `upsertBigBallsMatch()` cannot populate `status_observed_at`.

### 4. BigBalls State Endpoint (`/v1/cricket/matches/{id}/state`)
- **Actual Provider Response** (`GET /v1/cricket/matches/1823d2e2-e7f7-43ea-a272-9cb03d47f21f/state`):
  - **HTTP 200**, `data.state = null`, `meta.available = false`, `meta.match_status = "live"`, `meta.note = "This match is live but no innings state has been recorded yet — state is captured hourly, and play may not have started."`
  - In `cricket_live_state`, all 71 BigBalls rows have `provider_recorded_at`, but because `/state` is captured hourly, `recorded_at` is often older than the 15-minute live freshness window or `null` for newly live matches.

### 5. Highlightly API Connectivity & Response Structure
- **Actual Provider Response** (`GET https://cricket.highlightly.net/matches?date=2026-12-22&limit=20&offset=0`):
  - **HTTP 200**, 12 matches.
  - Keys: `['venue', 'id', 'startDate', 'endDate', 'country', 'dayType', 'format', 'startTime', 'state', 'awayTeam', 'homeTeam', 'league']`.
  - **No `updatedAt` / observation timestamp** is present (`status` is also `null` on all 12 items). Highlightly alone cannot certify `LIVE` status.

### 6. Provider Rate Limits, Quota Exhaustion & Errors
- `cricket_provider_usage`:
  - `HIGHLIGHTLY`: Hit 80/day BASIC cap on Dec 14–20 (`skipped_count` 17–578); 9/9 succeeded on Dec 21.
  - `BIGBALLS`: 29 requests on Dec 21 (20 success, 6 failures, 0 rate-limited, 0 skipped).
  - Neither provider is currently rate-limited (`rate_limited_count = 0`).

### 7. Scheduler Startup & Polling Configuration
- `.env` has `CRICKET_SCHEDULER_ENABLED=true`, `BIGBALLS_API_KEY` set, `HIGHLIGHTLY_API_KEY` set.
- Local `services/api` process is not currently running (`cricket_scheduler_leases` last updated `2026-12-21 13:52:39 UTC`).

### 8. Discovery Checkpoints & Last Successful Execution
- `cricket_discovery_checkpoints`: `sched:upcoming`, `sched:completed`, `sched:hl_discovery`, `sched:series` last ran `2026-12-21 13:52:39 UTC` with `last_status = OK`.
- `sched:live` and `sched:live_state` checkpoints were not previously recorded by `CricketAdaptiveScheduler`.

### 9. Provider Health & Usage Records
- `cricket_provider_health`: Both `BIGBALLS` and `HIGHLIGHTLY` are `UP` with `consecutive_failures = 0` (`last_success_at = 2026-12-21 13:53:01` / `13:53:02 UTC`).

### 10. Database Persistence & Status Reconciliation
- `cricket_matches` has 1,188 rows (16 `LIVE`, 553 `SCHEDULED`, 610 `COMPLETED`, 4 `ABANDONED`, 2 `POSTPONED`, 1 `STUMPS`, etc.).
- **All 1,188 rows have `status_observed_at IS NULL`**.

### 11. Cricket API Live-List Query
- `CricketMatchRepositoryImpl.activeStatusFreshnessPredicate()` requires `m.status_observed_at IS NOT NULL AND m.status_provider IS NOT NULL AND m.status_observed_at >= :liveObservedAfter`.
- Because `status_observed_at` is `NULL` on all 16 `LIVE` rows, the query returns 0 rows.

### 12. Frontend Status Filtering & Displayed Counts
- `CricketCentre.tsx` and `resolveMatchStatus()` in `cricketUtils.ts` mirror backend `CricketStatusAuthority` rules and display the warning banner when `combinedStatus.stale` is `true`. Frontend filtering is working as designed.

---

## Provider Coverage Assessment

1. **BigBalls `/v1/scores?sport=cricket&status=live` (and `finished`)** provides a trustworthy per-match `updated_at` timestamp (`data.scores.value[].updated_at`) keyed by `match_id`, which joins safely to `cricket_provider_mappings` (`provider = 'BIGBALLS'`).
2. **BigBalls `/v1/cricket/matches/{id}/state`** provides `recorded_at` when hourly innings state is available, and is already joined by `match_id`.
3. **Highlightly `/matches`** does not expose a trustworthy observation timestamp and must never alone certify `LIVE` status.
4. **No policy relaxation is needed or recommended**: keeping the 15-minute `CricketStatusAuthority` window and never substituting Earthpulse fetch time ensures high veracity once `BigBallsCricketClient.fetchScores()` parses `data.scores.value`.

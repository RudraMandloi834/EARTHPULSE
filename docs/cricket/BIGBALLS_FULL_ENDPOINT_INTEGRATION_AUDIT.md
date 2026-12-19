# Earthpulse Cricket — Big Balls Full Free Endpoint Integration Audit (Read-Only)

**Audit Date:** 2026-12-16  
**Gateway Audited:** `https://api.bigballsdata.com`  
**Official Docs:** `https://bigballsdata.com/cricket-api#endpoints`  
**Audit Scope:** Strictly read-only audit of code, DTOs, services, schema, Next.js proxy, frontend components, existing Phase 3A provider verification logs (`docs/CRICKET_PHASE3A_PROVIDER_VERIFICATION.md`), and local PostgreSQL state (`127.0.0.1:5433/earthpulse`). Zero code/DB modifications and zero live API quota calls were made.

---

## 1. Executive Summary

Earthpulse integrates **6 of the 7 listed Free endpoints** inside `BigBallsCricketClient.java` (plus Big Balls' unified bulk endpoint `GET /v1/scores?sport=cricket`), intentionally excludes the Pro-only `GET /v1/cricket/matches/:id/deliveries` route, and does **not** integrate `GET /v1/matches/:id/statistics` (which official Big Balls documentation identifies as a **soccer/football** match statistics route returning possession/shots/xG, not a cricket endpoint).

However, **none** of the 6 integrated cricket endpoints reaches full lossless end-to-end presentation across scheduler → PostgreSQL → REST API → Next.js proxy → React UI without data loss or structural gaps:

1. **`GET /v1/cricket/matches/:id/state` (`Partially integrated`):** Never called by `CricketAdaptiveScheduler` or `syncLive(...)` (`CricketMatchRefreshService.java:1197`). Called only on-demand during `refreshMatchDetail(...)` (`line 888`). As a result, DB contains **only 3 Big Balls `cricket_live_state` rows total** (none from `2026-12-16`), `batting_team` and `result_method` are dropped from `cricket_live_state`, and `dls_target` is collapsed into generic `target` with no DLS flag. Meanwhile scheduled live polling relies exclusively on `GET /v1/scores?sport=cricket&status=live`, which lacks overs and wickets (`{"overs": null, "wickets": null, "awayScore": 138}`).
2. **`GET /v1/cricket/series` (`Integrated and stored but not displayed`):** Synced and saved into `cricket_series` (`50` Big Balls rows in DB), exposed via `GET /api/v1/cricket/series` (`CricketController.java:203`) and `fetchCricketSeries(...)` (`cricketApi.ts:402`), but **never called by `CricketCentre.tsx` or any production component** (`CricketCentre.tsx:1264` calls `/api/v1/cricket/competitions`, which aggregates `cricket_matches` instead). Schema also drops `start_date`/`end_date`, lacks a `gender` column, and all `50` Big Balls rows currently have `season = NULL`.
3. **`GET /v1/cricket/matches` & `GET /v1/cricket/matches/:id` (`Partially integrated`):** Core fixture fields, team identities, status, and score integers flow end-to-end, while `BigBallsMatchDto.round` and `BigBallsMatchDto.linescore` are parsed and **silently discarded** in `applyBigBallsMatch(...)`; `team` logos are withheld (`null`); `BigBallsScoreDto` only exposes integer `(home, away)` with no match result string (`score.result`); and `scope` / `format` normalization leaks `ODI`/`TEST`/`T20I` into domestic competitions.
4. **`GET /v1/cricket/matches/:id/scorecard` (`Partially integrated`):** When populated (e.g., `26` completed matches in DB), batting rows, bowling rows, and player links render cleanly in `MatchDetail.tsx`. However, **93 of 141 `COMPLETED` Big Balls matches in DB still lack any row in `cricket_scorecards`**, all `26` stored Big Balls scorecards have `extras = null`, `fallOfWickets = null`, and `partnerships = null`, and `innings_number` + `dismissal_bowler_id` (raw ID) are not stored as standalone model fields.
5. **`GET /v1/cricket/players/:id` (`Partially integrated`):** Works end-to-end on visit to `/sports/cricket/players/[playerId]`, but uses **on-demand background fetch only** (`PLAYERS_COUNT = 1` in DB across the entire catalogue!), drops `economy`/`average` on `BigBallsBowlingCareerDto` (expected by `PlayerProfile.tsx:427–428`), leaves `cricket_players.team_id = null`, and forces users clicking scorecard player links to wait for a 2.5s retry or manual refresh.

---

## 2. Endpoint Integration Matrix

Exact classification per audit rubric (`Fully integrated and displayed` | `Integrated and stored but not displayed` | `Integrated but not persisted` | `Partially integrated` | `Not integrated` | `Unknown / insufficient evidence`):

| # | Provider Endpoint | Plan Tier (Official Docs) | Integration Status | Exact Adapter / Backend / Frontend Classes |
|---|---|---|---|---|
| 1 | `GET /v1/cricket/series` | Free | **Integrated and stored but not displayed** *(partial fields dropped)* | `BigBallsCricketClient.fetchSeries`, `BigBallsSeriesDto`, `CricketMatchRefreshService.saveSeries`, `CricketSeriesEntity`, `CricketSeriesReadService.getSeries`, `CricketController.getSeries`, `cricketProxy.ts`, `cricketApi.ts` (`fetchCricketSeries` unused by UI) |
| 2 | `GET /v1/cricket/matches` | Free | **Partially integrated** | `BigBallsCricketClient.fetchMatches`, `BigBallsMatchDto`, `CricketMatchRefreshService.upsertBigBallsMatch` / `applyBigBallsMatch`, `CricketTeamIdentityService`, `CricketMatchEntity`, `CricketMatchReadService`, `CricketController.getMatches`, `cricketProxy.ts`, `CricketCentre.tsx`, `MatchCard.tsx` |
| 3 | `GET /v1/cricket/matches/:id` | Free | **Partially integrated** | `BigBallsCricketClient.fetchMatch`, `BigBallsMatchDto`, `CricketMatchRefreshService.refreshMatchDetail` / `syncLive` / `syncBigBallsCompletedWindow` / `reconcileStaleScheduledMatches`, `CricketMatchReadService.getMatch`, `CricketController.getMatch`, `MatchDetail.tsx` |
| 4 | `GET /v1/cricket/matches/:id/scorecard` | Free *(completed matches populated; live often `available:false`)* | **Partially integrated** | `BigBallsCricketClient.fetchScorecard`, `BigBallsScorecardResponseDto`, `CricketMatchRefreshService.refreshScorecard` / `toInnings`, `CricketScorecardEntity`, `CricketScorecardService.getScorecard`, `CricketController.getScorecard`, `MatchDetail.tsx` |
| 5 | `GET /v1/cricket/players/:id` | Free | **Partially integrated** | `BigBallsCricketClient.fetchPlayer`, `BigBallsPlayerDto`, `CricketMatchRefreshService.refreshPlayer` / `savePlayer`, `CricketPlayerEntity`, `CricketPlayerReadService.getPlayer`, `CricketController.getPlayer`, `cricketApi.ts`, `PlayerProfile.tsx` |
| 6 | `GET /v1/cricket/matches/:id/state` | Free | **Partially integrated** *(never scheduled; dropped fields)* | `BigBallsCricketClient.fetchState`, `BigBallsMatchStateResponseDto`, `BigBallsStateDto`, `CricketMatchRefreshService.refreshMatchDetail` / `applyBigBallsState`, `CricketLiveStateEntity`, `CricketMatchDetail`, `MatchDetail.tsx` |
| 7 | `GET /v1/matches/:id/statistics` | Unified Sports API *(Soccer/Football team stats, not cricket)* | **Not integrated** *(and Not Applicable to cricket per official API spec)* | Verified absent across `BigBallsCricketClient.java`, DTOs, repositories, controllers, and frontend (`grep` verified) |
| 8 | `GET /v1/cricket/matches/:id/deliveries` | **Pro-only** *(HTTP 403 on Free verified 2026-12-13)* | **Not integrated** *(intentionally excluded on Free tier)* | Documented as 403 Pro-only in `docs/CRICKET_PHASE3A_PROVIDER_VERIFICATION.md:61,139,208` |
| *Extra* | `GET /v1/scores?sport=cricket&status=live|finished` | Free | **Partially integrated** *(bulk live/finished sync; lacks overs/wickets)* | `BigBallsCricketClient.fetchLiveScores` / `fetchFinishedScores`, `BigBallsScoresResponseDto`, `BigBallsLiveScoreDto`, `CricketMatchRefreshService.syncLive` / `syncBigBallsCompletedWindow` / `updateScoreFromBulk` |

---

## 3. End-to-End Pipeline Trace by Endpoint

### 3.1 `GET /v1/cricket/series`
- **Provider → Adapter:** `BigBallsCricketClient.fetchSeries(limit)` (`lines 115–124`) calls `/v1/cricket/series?limit=...` and parses `BigBallsSeriesDto(id, name, format, season, matches, matchCount, status, startDate, endDate)`.
- **Normalization & Mapping:** `CricketMatchRefreshService.saveSeries(dto)` (`lines 2095–2116`) normalizes `format`, resolves `matchCount = matchCount ?? matches ?? 0`, maps `status`, and persists `cricket_series` + `cricket_series_provider_mappings`. **`start_date` and `end_date` are dropped; no `gender` or `competition` column exists.**
- **DB State (`2026-12-16`):** `50` Big Balls rows stored; `20/50` have `format`, `50/50` have `match_count`, **`0/50` have `season`** (`NULL`).
- **Service → REST → Proxy → UI:** `CricketSeriesReadService.getSeries` (`lines 102–141`) → `CricketController.getSeries` (`GET /api/v1/cricket/series`) → `cricketProxy.ts` (`allowed root "series"`) → `cricketApi.ts` (`fetchCricketSeries`, `line 402`). **Pipeline breaks before display:** `CricketCentre.tsx:1264` fetches `/api/v1/cricket/competitions` (`aggregateCompetitions` SQL on `cricket_matches`), so `cricket_series` catalog rows are never displayed directly to users, and `MatchDetail.tsx:1766–1811` only links `match.series` string without series metadata (`season`, `status`, dates, `gender`).

### 3.2 `GET /v1/cricket/matches`
- **Provider → Adapter:** `BigBallsCricketClient.fetchMatches(date, series, limit)` (`lines 49–81`) calls `/v1/cricket/matches` with verified params `limit`, `date`, `series`. *(Note: Phase 3A verified `?status=scheduled` and `?status=finished` return HTTP 400 from Big Balls, so adapter correctly avoids `status` query filters.)* Parsed into `List<BigBallsMatchDto>`.
- **Normalization & Mapping:** Called via `refreshUpcomingDiscovery` (`prioritizedUpcomingDates`), `refreshSeriesCatalogue` (`PRIORITY_DISCOVERY_SERIES`), and `syncScheduled`. Runs `buildBigBallsIdentity` → `CricketTeamIdentityService.resolveTeam` / `classifyMatch` → `CricketProviderMappingService.planResolution` → `applyBigBallsMatch` (`lines 1513–1561`) → `cricket_matches` & `cricket_provider_mappings`.
- **Losses in `applyBigBallsMatch`:**
  - `BigBallsMatchDto.round` and `BigBallsMatchDto.linescore` are **dropped completely** (`round` not stored on `CricketMatchEntity`; stage detection in `FeaturedMatchRanker` stays empty).
  - `TeamDto.logoUrl` is saved to `cricket_teams.logo_url`, **not** copied to `cricket_matches.teams` (`teamRefs` hardcodes `null` at `lines 2622–2625`) and `color` is always `null`.
  - `BigBallsMatchDto.league` populates `series`, while `linkSeriesIdIfKnown` leaves `series_id = NULL` whenever no exact series mapping exists (e.g. Dec 22–27 SL vs IND rows).
  - `BigBallsScoreDto` only carries `(home, away)` integers — no `overs`, `wickets`, or `result` text (`CricketScore.result` remains `null` for BigBalls-only completed matches).
- **DB → REST → Proxy → UI:** `CricketMatchRepositoryImpl.queryMatches` → `CricketMatchReadService` → `CricketController.getMatches` (`GET /api/v1/cricket/matches`) → `cricketProxy.ts` → `cricketApi.ts` → `CricketCentre.tsx`, `MatchCard.tsx`, `SportsPulseStrip.tsx`, `FeaturedCricketCountdown.tsx`. *(Displayed, with `ORDERS BY scheduled_at ASC` burying key India matches as documented in Phase 1 India Relevance Audit.)*

### 3.3 `GET /v1/cricket/matches/:id`
- **Provider → Adapter:** `BigBallsCricketClient.fetchMatch(matchId)` (`lines 83–91`) returns `BigBallsMatchDto`. *(Provider detail payload in Phase 3A also contained `attendance`, `broadcast`, `round`, `has_odds`, `linescore`, `score` — `attendance`, `broadcast`, `has_odds`, `round`, and `linescore` are ignored/dropped by `BigBallsMatchDto` or `applyBigBallsMatch`.)*
- **Call Sites:** `syncLive` (`line 1217`, up to `liveDetailLookupLimit = 3` unmapped live matches), `syncBigBallsCompletedWindow` (`line 1397`, unmapped finished matches capped at `3`), `reconcileStaleScheduledMatches` (`line 677`, up to `8/run`), and `refreshMatchDetail(id)` (`line 881`, on-demand async background trigger when `GET /api/v1/cricket/matches/{id}` finds cache/DB stale).
- **REST → Proxy → UI:** `CricketMatchReadService.getMatch` (`GET /api/v1/cricket/matches/{id}`) returns `CricketMatchDetail(match, liveState)` → rendered in `MatchDetail.tsx`.

### 3.4 `GET /v1/cricket/matches/:id/state`
- **Provider → Adapter:** `BigBallsCricketClient.fetchState(matchId)` (`lines 93–102`) returns `BigBallsMatchStateResponseDto(matchId, BigBallsStateDto state, BigBallsStateMetaDto meta)`.
- **Call Sites:** Called **ONLY** inside `refreshMatchDetail(id)` (`lines 887–889`) triggered passively by `CricketMatchReadService.getMatch(id)` when a user views Match Detail! **Never called by `CricketAdaptiveScheduler` or `syncLive(...)`!**
- **DB Reality:** Only **3 rows** in `cricket_live_state` have `provider = 'BIGBALLS'` (last updated `2026-12-15 09:07:57Z`), vs `199` rows from `HIGHLIGHTLY`! Today's live `Sri Lanka vs India` (`68a51f26`) has **zero Big Balls `cricket_live_state` rows**.
- **Normalization & Losses (`applyBigBallsState`, lines 1563–1623):**
  - `state.battingTeam()` (`TeamDto`) is **dropped** (only `inningsNumber` becomes `inningsId`).
  - `state.dlsTarget()` is **merged into `live.target`** (`target != null ? target : dlsTarget`, `line 1611`) with **no separate `dlsTarget` column or boolean flag** in `cricket_live_state` or `CricketScoreState`.
  - `state.resultMethod()` is **dropped from `cricket_live_state` / `CricketScoreState`** (`line 1579` places it into `entity.score.result`, which can be overwritten cleanly by `applyBigBallsMatch` / `updateScoreFromBulk`!).
  - `meta.live`, `meta.source`, `meta.cached` are ignored; `if (runs != null)` (`line 1597`) skips persisting `cricket_live_state` whenever `runs_scored` is null.
- **REST → Proxy → UI:** Stored rows flow cleanly via `CricketMatchDetail.liveState` (`CricketScoreState` in `cricketTypes.ts:306–320`) and render in `MatchDetail.tsx:365–406` (`LiveStateList`: innings runs/wickets/overs, `RR`, `Target`, `Required RR`).

### 3.5 `GET /v1/cricket/matches/:id/scorecard`
- **Provider → Adapter:** `BigBallsCricketClient.fetchScorecard(matchId)` (`lines 104–113`) returns `BigBallsScorecardResponseDto(matchId, List<BigBallsInningsDto> innings, BigBallsScorecardMetaDto meta)`.
- **Call Sites:**
  1. `syncBigBallsCompletedWindow` (`line 1416`, `MAX_COMPLETED_SCORECARD_ENRICHMENTS = 2` per hourly sweep).
  2. `recoverCompletedScorecards` (`line 765`, `completedScorecardRecoveryBatch = 6` per hourly reconcile tick).
  3. On-demand background trigger via `CricketScorecardService.getScorecard` -> `triggerScorecardRefreshIfDue`.
- **DB Reality (`2026-12-16`):** Out of `141` `COMPLETED` Big Balls matches, `26` are `AVAILABLE`, `19` are `UNAVAILABLE_ON_PROVIDER`, and **`93` have no row at all in `cricket_scorecards`**. Across all `26` `AVAILABLE` scorecards, `20` contain batting `playerId`s, **0 contain `extras`**, **0 contain `fallOfWickets`**, and **0 contain `partnerships`**.
- **Normalization & Losses (`toInnings`, lines 2435–2520):**
  - Maps batting (`player_name`, `runs`, `balls`, `fours`, `sixes`, `strike_rate`, `dismissal_type` combined with bowler name lookup, `player_id`) and bowling (`player_name`, `overs`, `maidens`, `runs`, `wickets`, `economy`, `wides`, `no_balls`, `player_id`) accurately.
  - `innings_number` is replaced by list ordering (`CricketInnings` lacks `inningsNumber`).
  - `dismissal_bowler_id` raw ID is resolved to name within `inningsDto.bowling()` and discarded (`CricketBattingEntry` stores composite string `dismissal`, e.g. `"caught · Mohamed Shafeeq"`).
  - `meta.source` and `meta.cached` are not surfaced on `CricketScorecard`.
- **REST → Proxy → UI:** `CricketScorecardService.getScorecard` (`GET /api/v1/cricket/matches/{id}/scorecard`) → `cricketProxy.ts` → `MatchDetail.tsx:408–796` renders Innings Totals, BattingTable (with clickable `playerId` links), BowlingTable, and ExtrasCard (extras/FoW/partnerships rendered when non-null).

### 3.6 `GET /v1/cricket/players/:id`
- **Provider → Adapter:** `BigBallsCricketClient.fetchPlayer(playerId)` (`lines 126–135`) returns `BigBallsPlayerDto(id, name, team, career, batting, bowling)`.
- **Call Sites:** Triggered **only on-demand** via `GET /api/v1/cricket/players/{playerId}` (`CricketPlayerReadService.getPlayer`, `line 87`) -> async `triggerPlayerRefreshIfDue` -> `refreshPlayer` (`line 1108`). **Never batch-hydrated by scheduler (`dataset:player:BIGBALLS` checkpoint has cursor `0`, last run `12-15 06:12:11`, only 1 BigBalls row exists in `cricket_players`).**
- **Normalization & Losses (`toPlayer`, lines 2337–2361 & `savePlayer`, lines 2277–2316):**
  - Re-serializes `BigBallsPlayerDto` into `cricket_players.profile` JSONB via `objectMapper.convertValue(dto, Map)`. Because `BigBallsBowlingCareerDto` only declares `(innings, overs, ballsBowled, maidens, runsConceded, wickets)` with `@JsonIgnoreProperties(ignoreUnknown = true)`, **`bowling.economy`, `bowling.average`, `role`, `batting_style`, `bowling_style`, `country` are stripped if BigBalls returns them in raw JSON** — even though `PlayerProfile.tsx:278–281, 427–428` explicitly attempts to display all six!
  - `savePlayer` never populates `cricket_players.team_id` (`null` on Big Balls player).
  - First-time player visits return `availability = "PENDING"` and require an automated 2.5s client retry (`PlayerProfile.tsx:125–133`) or manual refresh button.

---

## 4. Field-Level Coverage Matrix (Section 3 Checklist)

### A. Series (`GET /v1/cricket/series`)

| Provider / Spec Field | DTO / Adapter | Normalized / Stored (`cricket_series`) | REST API (`CricketSeries`) | Frontend Display | Status |
|---|---|---|---|---|---|
| Series ID (`id`) | `BigBallsSeriesDto.id` | `cricket_series.id` & `series_mappings` | `CricketSeries.id` | Not rendered (`/series` unused by UI) | **Integrated and stored but not displayed** |
| Series name (`name`) | `BigBallsSeriesDto.name` | `cricket_series.name` | `CricketSeries.name` | Only `match.series` string / `/competitions` shown | **Integrated and stored but not displayed** |
| Competition / league grouping | Not distinct on BigBalls series DTO |Derived only via `/competitions` SQL on `cricket_matches.series` | `CricketCompetition` | Shown in Series tab via `/competitions` | **Partially integrated** *(comes from match aggregation, not `/series`)* |
| Season (`season`) | `BigBallsSeriesDto.season` | `cricket_series.season` | `CricketSeries.season` | **0/50** BB rows populated (`NULL` in DB); not shown from `/series` | **Integrated and stored but not displayed** *(empty in BB payload)* |
| Format (`format`) | `BigBallsSeriesDto.format` | `cricket_series.format` (`20/50` BB rows) | `CricketSeries.format` | Shown only on `/competitions`, not `/series` | **Integrated and stored but not displayed** |
| Match count (`matches`/`match_count`) | `BigBallsSeriesDto.matches`/`matchCount` | `cricket_series.match_count` (`50/50`) | `CricketSeries.matchCount` | Not shown from `/series` | **Integrated and stored but not displayed** |
| Status (`status`) | `BigBallsSeriesDto.status` | `cricket_series.status` | `CricketSeries.status` | Not displayed anywhere | **Integrated and stored but not displayed** |
| Dates (`start_date`, `end_date`) | `BigBallsSeriesDto.startDate`, `endDate` | **Not persisted** (no DB columns) | **Absent** | **Absent** | **Integrated but not persisted** |
| Gender (`gender`) | **Absent** from `BigBallsSeriesDto` | **No column** on `cricket_series` | **Absent** | **Absent** | **Not integrated** *(or absent in BigBalls `/series`)* |

### B & C. Matches & Individual Match Details (`GET /v1/cricket/matches` & `/matches/:id`)

| Field | DTO / Adapter | Stored (`cricket_matches`) | REST (`CricketMatch`) | Frontend (`CricketCentre` / `MatchDetail`) | Status |
|---|---|---|---|---|---|
| Provider match ID | `BigBallsMatchDto.id` | `provider_id` + `cricket_provider_mappings` | Canonical `id` + `primaryProvider` | Used in links & freshness attribution | **Fully integrated and displayed** |
| Home & away teams | `BigBallsMatchDto.home`, `away` | `teams` JSONB + `home_team_id`/`away_team_id` (`cricket_teams`) | `teams` (`name`, `shortName`, `color=null`) | Team names, monograms, shortNames (`shortName` missing on HL) | **Fully integrated and displayed** *(team logos/colors absent)* |
| Team logos (`logo_url`) | `TeamDto.logoUrl` | `cricket_teams.logo_url` only (`teams` JSON stores `null`) | `TeamRef.logoUrl` absent (`FeaturedTeamRef` explicitly `null`) | Uses `TeamMonogram` instead of provider images | **Integrated and stored but not displayed** *(intentional licensing guard)* |
| Match date/time (`kickoff_utc`) | `BigBallsMatchDto.kickoffUtc` | `scheduled_at` (`TIMESTAMPTZ`) | `scheduledAt` | Local & IST date/time + countdown | **Fully integrated and displayed** |
| Venue | `BigBallsMatchDto.venue` | `venue` (`VARCHAR(255)`) | `venue` | Displayed on `MatchCard` & `MatchDetail` | **Fully integrated and displayed** |
| Format & Raw Format | `BigBallsMatchDto.format` | `format` + `raw_format` | `format` *(canonical)* | Displayed as format pill/metadata | **Partially integrated** *(format leaks into `scope=INTERNATIONAL` for domestic NZ/AU/BBL)* |
| Series & `series_id` | `BigBallsMatchDto.league` | `series` + `series_id` *(NULL when unmapped)* | `series` | Displayed; links to `?series=...` | **Partially integrated** *(BB `match` omits numeric/UUID `series_id`)* |
| Status & Match Phase | `BigBallsMatchDto.status` | `status`, `raw_status`, `match_phase` | `status`, `matchPhase`, `overdue` | Distinct badges across all views | **Fully integrated and displayed** |
| Score summary | `BigBallsScoreDto(home, away)` | `score` JSONB (`homeScore`, `awayScore`, `total`) | `CricketMatch.score` | Shown on `MatchCard` & `MatchDetail` | **Partially integrated** *(bulk/match score omits overs/wickets)* |
| Match result text | **Absent** in `BigBallsMatchDto` & `BigBallsScoreDto` | `score.result` (`null` for BigBalls-only finished matches) | `CricketScore.result` | Shown when Highlightly or `state.resultMethod` supplied | **Not integrated** *(missing in BB `/matches` & `/scores` DTOs)* |
| Round & Linescore | `BigBallsMatchDto.round`, `linescore` | **Not stored** | **Absent** | **Absent** | **Integrated but not persisted** |

### D. Scorecards (`GET /v1/cricket/matches/:id/scorecard`)

| Field | DTO (`BigBalls*RowDto` / `InningsDto`) | Stored (`cricket_scorecards`) | REST (`CricketScorecard`) | Frontend (`MatchDetail.tsx`) | Status |
|---|---|---|---|---|---|
| Innings list & totals (`team_name`, `runs`, `wickets`, `overs`) | `BigBallsInningsDto` | `innings` JSONB (`cricket_scorecards` & `cricket_matches`) | `CricketInnings` *(no `inningsNumber` field)* | Summary & Innings breakdown | **Fully integrated and displayed** *(when `AVAILABLE`)* |
| Batting: `runs`, `balls`, `4s`, `6s`, `strike_rate`, `dismissal_type`, `player_id` | `BigBallsBattingRowDto` | Persisted inside `innings.batting` | `CricketBattingEntry` | Rendered in `BattingTable` + clickable player link | **Partially integrated** *(raw `dismissal_bowler_id` not retained separately; `93/141` BB completed matches have no scorecard row)* |
| Bowling: `overs`, `maidens`, `runs`, `wickets`, `economy`, `wides`, `no_balls`, `player_id` | `BigBallsBowlingRowDto` | Persisted inside `innings.bowling` | `CricketBowlingEntry` | Rendered in `BowlingTable` + clickable player link | **Partially integrated** *(same `93/141` completed backfill gap)* |
| Extras (`total`, `b`, `lb`, `w`, `nb`, `p`), `fall_of_wickets`, `partnerships` | `BigBallsInningsDto.extras`, `fallOfWickets`, `partnerships` | Parsed & stored if non-null | `CricketExtras`, `CricketFallOfWicket`, `CricketPartnership` | Rendered in `ExtrasCard` if present | **Integrated but empty in provider data** *(`0/26` DB scorecards have extras/FOW/partnerships)* |

### E. Player Profiles (`GET /v1/cricket/players/:id`)

| Field | DTO (`BigBallsPlayerDto`) | Stored (`cricket_players`) | REST (`CricketPlayer`) | Frontend (`PlayerProfile.tsx`) | Status |
|---|---|---|---|---|---|
| Canonical / Provider Player ID & Name | `BigBallsPlayerDto.id`, `name` | `cricket_players.id`, `provider_player_id`, `name`, `player_provider_mappings` | `id`, `name` | Rendered as title | **Partially integrated** *(only `1` player stored DB-wide; cold clicks see `PENDING`)* |
| Team & `team_id` | `BigBallsPlayerDto.team` | `team` string stored; **`team_id` stays `NULL`** | `team` string | Rendered under header | **Partially integrated** *(`team_id` unlinked)* |
| Career stats (`matches`, `first_match`, `last_match`, `formats`) | `BigBallsCareerDto` | Stored in `profile` JSONB; only `careerMatches` copied to `summary` | `profile` + `summary` | Badges & date lines rendered (`formats`, `first_match`, `last_match`, `matches`) | **Partially integrated** |
| Batting career (`innings`, `runs`, `average`, `strike_rate`, `50s`, `100s`, `ducks`, `4s`, `6s`) | `BigBallsBattingCareerDto` | Full DTO in `profile` JSONB; subset in `summary` | `profile` + `summary` | Rendered in `Career batting` & `Summary statistics` | **Fully integrated and displayed** *(once fetched)* |
| Bowling career (`innings`, `overs`, `balls_bowled`, `maidens`, `runs_conceded`, `wickets`) | `BigBallsBowlingCareerDto` | Stored in `profile` & subset in `summary` | `profile` + `summary` | Rendered in `Career bowling` | **Partially integrated** *(`BigBallsBowlingCareerDto` lacks `economy` & `average` rendered at lines 427–428)* |
| Role / styles / country | **Absent** from `BigBallsPlayerDto` | Stripped if present via `@JsonIgnoreProperties` + DTO re-serialization | Absent for BigBalls | Shows `"Not supplied"` on `PlayerProfile.tsx` | **Not integrated** *(or absent on BigBalls Free)* |

### F. Live Match State (`GET /v1/cricket/matches/:id/state`)

| Field | DTO (`BigBallsStateDto`) | Stored (`cricket_live_state`) | REST (`CricketScoreState`) | Frontend (`LiveStateList` in `MatchDetail.tsx`) | Status |
|---|---|---|---|---|---|
| `innings_number` | `BigBallsStateDto.inningsNumber` | Stored as PK `innings_id` string (`"1"`, `"2"`) | `inningsId` | Rendered sequentially (`Innings 1`, `Innings 2`) | **Partially integrated** *(only fetched on demand; `0` Dec 16 BB rows)* |
| `runs_scored`, `wickets_fallen`, `overs_bowled`, `current_run_rate` | `BigBallsStateDto` | `runs`, `wickets`, `overs`, `run_rate` + `cricket_matches.score` | `CricketScoreState` | Displayed in `Match situation` (`X/Y · Z overs`, `RR`) | **Partially integrated** *(never polled by scheduler live tick!)* |
| `target` & `dls_target` | `target`, `dlsTarget` | **Collapsed:** `target = target ?? dlsTarget`; no `dls_target` column | `target` only *(no `dlsTarget` flag)* | Displays `Target {state.target}` without DLS label | **Partially integrated** *(DLS distinction lost)* |
| `required_run_rate` | `requiredRunRate` | `required_run_rate` | `requiredRunRate` | Displayed (`Required RR ...`) | **Partially integrated** |
| `batting_team` | `BigBallsStateDto.battingTeam` | **Dropped** | **Absent** | **Absent** (`LiveStateList` shows `Innings {n}` without team name!) | **Integrated but not persisted** |
| `result_method` | `BigBallsStateDto.resultMethod` | Written transiently to `cricket_matches.score.result`; not on `cricket_live_state` | **Absent on `CricketScoreState`** | Only visible if `score.result` survives | **Partially integrated** |
| `recorded_at` | `recordedAt` | `provider_recorded_at` | `providerRecordedAt` | Displayed in `Match info` (`Provider observed`) | **Partially integrated** |

### G. Post-Match Team Statistics (`GET /v1/matches/:id/statistics`)

- **Official Documentation Verification:** On `api.bigballsdata.com`, `GET /v1/matches/{id}/statistics` is a multi-sport / **soccer-football** statistics endpoint (`possession`, `shots`, `shots_on_target`, `corners`, `fouls`, `xG`), **not** a cricket endpoint. Cricket uses `GET /v1/cricket/matches/{id}/scorecard` and `GET /v1/cricket/matches/{id}/state`.
- **Earthpulse Status:** **Not integrated** (no client call, DTO, entity, or UI panel exists; `score.homeScore` / `score.awayScore` come from `/v1/scores` & `/v1/cricket/matches/:id`).

---

## 5. Identified Gaps Summary

### Missing Implementations
1. **No scheduled polling of `GET /v1/cricket/matches/{id}/state` for active matches** (`syncLive` never calls `fetchState`; `LiveState` only populates if a user opens `/matches/{id}` and triggers background detail refresh).
2. **No `CricketCentre` UI consumer for `GET /api/v1/cricket/series`** (`fetchCricketSeries` is dead code outside tests).
3. **`GET /v1/matches/:id/statistics`** not implemented (nor applicable to cricket; cricket uses `scorecard` + `state`).
4. **No proactive player hydration** for players appearing in scorecard batting/bowling lineups (`PLAYERS_COUNT = 1` in DB).

### Database Storage Gaps
1. `cricket_series` lacks `start_date`, `end_date`, and `gender` columns (`V15`/`V17`/`V19`), and `50/50` Big Balls rows have `season = NULL`.
2. `cricket_matches` lacks `round` (needed by `FeaturedMatchRanker` for finals/knockouts) and `linescore` columns; `teamRefs` discards `logo_url` and leaves `color = null`.
3. `cricket_live_state` lacks `batting_team_id` / `batting_team_name`, `dls_target` (separate from `target` or boolean `is_dls`), and `result_method` (`V15`/`V16`).
4. `cricket_players` (`team_id`) stays `NULL` for Big Balls players; `profile` conversion strips undeclared fields (`economy`, `average`, `role`, `batting_style`, `bowling_style`, `country`).
5. `93/141` `COMPLETED` Big Balls matches lack rows in `cricket_scorecards`.

### Backend API & Normalization Gaps
1. `BigBallsMatchDto` ignores `attendance`, `broadcast`, `has_odds`, and `applyBigBallsMatch` drops `round` & `linescore`.
2. `BigBallsScoreDto` has only `(home, away)` integers, so Big Balls-only finished matches have `score.result = null`.
3. `CricketTeamIdentityService.classifyMatch` promotes domestic `Plunket Shield` (`TEST`), `WNCL` (`ODI`), and `BBL` (`T20I`) to `scope = INTERNATIONAL` based solely on format.
4. `CricketMatchRepositoryImpl` sorts all lists strictly chronologically (`scheduled_at ASC`), pushing senior live/upcoming India matches behind domestic fixtures.

### Frontend Display Gaps
1. `Series` tab renders `CricketCompetition` aggregates from `/competitions`, never `CricketSeries` catalog metadata (dates, series status, total series match counts).
2. `LiveStateList` displays `Innings 1` / `Innings 2` with no batting team label and no DLS badge when `dls_target` was used.
3. On Dec 16 `Sri Lanka vs India`, Big Balls `updateScoreFromBulk` sets `awayScore=138, overs=null, wickets=null`, so list cards lack overs/wickets without a scheduled `/state` poll.

---

## 6. Quota, Caching & Scheduler Audit

### Scheduled vs On-Demand Calls
- **Scheduled (`CricketAdaptiveScheduler`):**
  - Tick every `30s` (`live` `60s`, `livePriority` `30s` — *note `CRICKET_PRIORITY_SERIES` defaults to `""`, so `priority` is `false` for all matches unless overridden in env!*): calls `BigBalls.fetchLiveScores(50)` + max `3` `BigBalls.fetchMatch` for unmapped live IDs; falls back to `Highlightly.fetchMatches` **only** when Big Balls returns `0` matches (`internalIds.isEmpty()`). **Does NOT call `BigBalls.fetchState`.**
  - Upcoming discovery (`sched:upcoming`, adaptive interval): calls `BigBalls.fetchMatchesByDate` + (every `5400s` `sched:hl_discovery`) `Highlightly.fetchMatches`.
  - Completed discovery (`sched:completed`, `3600s`): `BigBalls.fetchFinishedScores(50)` + max `3` `fetchMatch` + max `2` `fetchScorecard` + `Highlightly.fetchMatches` (`today-1`, `today-2`).
  - Series catalogue (`sched:series`, `21600s`): `BigBalls.fetchSeries(50)` + max `2` `fetchMatchesBySeries` + `Highlightly.fetchLeagues`.
  - Reconcile (`sched:reconcile`, `3600s`): `reconcileStaleScheduledMatches` (`max 8` `fetchMatch`) + `recoverCompletedScorecards` (`max 6` `fetchScorecard` -> leaves `93/141` backlogged over hours/days if completed batches arrive!).
- **Strictly On-Demand (via async background triggers on HTTP GET misses/staleness):**
  - `GET /matches/{id}` → `BigBalls.fetchMatch` + **`BigBalls.fetchState`** (only place `fetchState` is called!) or `Highlightly.fetchMatch`.
  - `GET /matches/{id}/scorecard` → `BigBalls.fetchScorecard` (skipped cleanly for `SCHEDULED`/`POSTPONED`/`CANCELLED` and Highlightly-only matches).
  - `GET /players/{playerId}` → `BigBalls.fetchPlayer` (strictly for UUIDs / numeric IDs / mapped IDs, never plain names).

### Deduplication, Caching & Budget Protection
- **Deduplication & In-Memory Cache:** `providerCall(...)` (`CricketMatchRefreshService.java:2719`) wraps every upstream provider call with `CricketCacheService.get(key, ttl, ...)` (per-key `ReentrantLock` stampede guard; TTLs: Live `20s`, Live State `25s`, Match List `5m`, Match Detail `2m`, Scorecard `10m`, Series `60m`, Player/Completed `24h`). Background jobs additionally coalesce via `inflightJobs` `ConcurrentHashMap` and `BG_*_MIN_INTERVAL` throttles (`15s` live/detail, `60s` scorecard, `90s` lists, `5m` catalog, `10m` player). Public GET controllers perform zero synchronous provider calls.
- **Daily Quota Reality (`cricket_provider_usage`):**
  - `BIGBALLS`: `1,500/day` budget (`200` reserved exclusively for `priority = true` requests, `1,300` normal limit). Actual usage: `2026-12-14: 211`, `2026-12-15: 441` (`82` skipped later due to a failure/cap or normal-limit incident), **`2026-12-16: 198` (`0` skipped)**. Plenty of unused daily budget (`>1,100/day` remaining) that *can* afford priority `/state` polling and faster completed scorecard recovery!
  - `HIGHLIGHTLY`: `80/day` (`10` live reserve). Exhausted **`80/80` every single day** (`99`–`167` skipped requests/day; on `2026-12-16` exhausted at `09:45:26Z`). Because Big Balls `/state` is never scheduled, Highlightly exhaustion leaves live matches without updated `cricket_live_state`.

---

## 7. India vs Sri Lanka Test Case (`2026-12-13` to `2026-12-27`)

| Date (UTC) | ID | Status | What Worked | What Failed & Attribution (**Provider Gap** vs **Earthpulse Gap**) |
|---|---|---|---|---|
| `2026-12-13 08:30Z` | `0b1e57f5-...` | `COMPLETED` | Discovered by both BB & HL (`series_id=hl-53522842`), Visakhapatnam venue stored, full 2-innings Big Balls **scorecard `AVAILABLE`** (`scorecard_available=t`), BB `live_state` inn 2 (`336/4, 41.2 ov, RR 8.16, T:341`) stored. | **Provider + Adapter:** `score.result` text is `null` (`BigBallsMatchDto` omits result string; Highlightly state `report` only overwritten when not primary). `extras`/`fallOfWickets` absent in stored scorecard (**Provider gap** across `0/26` BB scorecards). |
| **`2026-12-16 08:30Z`** | **`68a51f26-...`** | **`LIVE`** | Accurately discovered (`ODI`, Bengaluru, both BB `4411845f-...` & HL `53523402` mapped, `MENS_INTERNATIONAL`). BB bulk score updated `awayScore=138`. | **1. Earthpulse Sorting & Filter Gap:** Buried at **#24 of 24** (`india=1`) and **#34 of 37** unfiltered behind 03:15 UTC Vijay Hazare domestic duplicates.<br>**2. Earthpulse Scheduler Gap:** `syncLive` never calls `BigBalls.fetchState` (`0` Big Balls rows in `cricket_live_state`), leaving `score` with `overs: null, wickets: null` while Highlightly's `live_state` froze at `112/0 (15.5 ov, 09:41:45Z)` upon hitting `80/80` quota.<br>**3. Earthpulse Priority Gap:** `CRICKET_PRIORITY_SERIES=""` prevented automatic `30s` priority polling. |
| `2026-12-19 08:30Z` | `3a965379-...` | `SCHEDULED` | Discovered cleanly with venue (Ahmedabad), `ODI`, both providers mapped. | **Earthpulse Sorting Gap:** Pushed to **#59 of 283** (`india=1`, Page 3) and **#126 of 503** unfiltered behind Vijay Hazare fixtures. |
| `2026-12-22/24/27` | `dbbb71a7`, `3ea04d0a`, `b3763305` | `SCHEDULED` | Discovered cleanly via Big Balls under `Sri Lanka tour of India`. | **Provider Gap + Mapping Gap:** Big Balls returned `format=null, venue=null` for these far-out fixtures (`raw_format=NULL`) and HL hasn't published them yet (`series_id=NULL`). |

**Verdict on SL vs IND:** Provider coverage from Big Balls is **strong** (all 6 senior India vs Sri Lanka fixtures discovered; Dec 13 scorecard complete; Dec 16 live runs tracked up to local shutdown). The primary blockers reaching the Cricket Centre are **Earthpulse implementation gaps** (unranked chronological sort, `india=1` domestic pollution, `syncLive` not polling `/state` for priority live matches, and empty default `CRICKET_PRIORITY_SERIES`).

---

## 8. Prioritized Implementation Phases (For Approval)

1. **Phase A — Relevance Ordering, Search & India Quick-Filters** *(aligns with Phase 2/3 of `INDIA_MATCH_DISCOVERY_RELEVANCE_AUDIT.md`)*: Surface `MENS_INTERNATIONAL` & `WOMENS_INTERNATIONAL` #1 in SQL & frontend, separate National Teams vs Domestic quick pills, fix domestic-to-`INTERNATIONAL` scope leakage, and add alias/pair search (`IND vs SL`, `IPL`).
2. **Phase B — Scheduled Big Balls `/state` Live Enrichment & DLS/Batting-Team Persistence**: Poll `BigBalls.fetchState` on active priority international matches (`< 150` extra calls/day out of `1,300+` unused Big Balls headroom), populate overs/wickets/RR/requiredRR/DLS target into `cricket_live_state` & `cricket_matches.score`, preserve `batting_team`, `dls_target`, and `result_method`, and render clear batting-team & DLS indicators in `MatchDetail.tsx`.
3. **Phase C — Series UI & Complete Field Persistence**: Connect `/api/v1/cricket/series` metadata (season, dates, official match counts) into `CricketCentre` Series tab / `MatchDetail` Series section, persist `round` on `cricket_matches` (unblocking knockout tiers in `FeaturedMatchRanker`), and preserve `BigBallsMatchDto.linescore`.
4. **Phase D — Scorecard Backfill & Proactive Player Hydration**: Increase `recoverCompletedScorecards` bounded throughput within Big Balls daily budget (clearing the `93` unqueried `COMPLETED` Big Balls matches), expand `BigBallsBowlingCareerDto` (`economy`, `average`) + raw JSON preservation on `CricketPlayerEntity`, link `team_id`, and optionally warm player profiles in background for active international lineups.

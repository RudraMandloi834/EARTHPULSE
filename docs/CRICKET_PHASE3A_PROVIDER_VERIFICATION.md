# Cricket Phase 3A — Provider Verification Report

**Date:** 2026-12-13 (UTC)
**Scope:** Read-only, controlled verification of the Big Balls Sports Data API and the Highlightly Cricket API accounts. No production integration was performed.
**Repo state:** No tracked file was modified. Only the report file listed in section 1 was added.

---

## 1. Exact files created

- `docs/CRICKET_PHASE3A_PROVIDER_VERIFICATION.md` (this report)

Temporary local test utilities (outside the repository, in `/tmp/opencode/phase3a/`):
- `env.sh` — loads the provider keys from the repo `.env` into the shell environment (values are never printed).

Pre-existing untracked files from Phases 0–2 (Cricket Centre UI, docs, image) remain untouched.

---

## 2. Test environment (never secrets)

- Test date: 2026-12-13 (UTC).
- Big Balls base URL: `https://api.bigballsdata.com`
- Big Balls auth: `Authorization: Bearer <BIGBALLS_API_KEY>` (the docs also accept `x-api-key: <key>`).
- Highlightly base URL (Cricket API subscription): `https://cricket.highlightly.net`
- Highlightly auth: `x-rapidapi-key: <HIGHLIGHTLY_API_KEY>` (the `x-rapidapi-host` header is only required when calling through RapidAPI).

Credential handling note: the environment variables `BIGBALLS_API_KEY` and `HIGHLIGHTLY_API_KEY` were not present in the process environment. The values were found in `/home/kuber/earthpulse/EARTHPULSE/.env` as commented, malformed entries (`# BIGBALLS_API_KEY:...`, `# HIGHLIGHTLY_API_KEY:...`). They were loaded into the shell environment from that file via the temporary helper for the duration of the tests. No key value was ever printed, and no key was written to any repository file.

---

## 3. Executive summary

- Both API accounts authenticate successfully with server-side keys.
- Big Balls (free, GitHub-connected) has 2,000 requests/day and 100 requests/minute. It exposes a bulk live-scores endpoint (`/v1/scores`) that returned 8 live cricket matches in a single request, plus match detail, live state, series list, player profiles, team form, and full scorecards for completed matches. Ball-by-ball deliveries require the Pro plan (HTTP 403 on the free plan). Cricket standings are not available (HTTP 400). Webhooks can be listed on the free plan, but webhook registration requires an Edge-or-higher key.
- Highlightly (Basic/free tier) has 100 requests/day and no per-minute limit. It exposes matches (with live in-play state), match details, leagues, standings (leagueId+season), players (list and detail), head-to-head, last-five games, and highlights (with video/thumbnail/embed URLs). Odds and the geo-restrictions endpoint are not available on the Basic plan (HTTP 401). There is no scorecard endpoint. Matches and highlights refresh about once a minute.
- Live freshness: for the Big Balls live match, the score changed between two samples taken ~4.5 minutes apart (2.3 overs/12 runs → 4 overs/27 runs). For the Highlightly live match, the score changed between two samples taken ~30 seconds apart (UAE 58/0 → 63/0).
- Licensing: Big Balls Terms allow storing responses, using them for internal models, and displaying statistics in your own site/app/dashboard; raw data may not be resold. Highlightly terms allow storing data and displaying it in your own products, but not selling/reselling the data; image/logo rights are the caller's responsibility. Highlight video copyright remains with the source (e.g., the channel that uploaded the clip).

---

## 4. Endpoint test tables

### 4.1 Big Balls — tested endpoints

Base: `https://api.bigballsdata.com` (all `/v1/*` endpoints; auth via `Authorization: Bearer`).

| # | Method & path | Purpose (task item) | Status | Time | Size | Notes / returned fields |
|---|---|---|---|---|---|---|
| 1 | GET /v1/user/me | auth/account | 200 | 663 ms | 230 B | `{"data":{"key_id":"…0397","email":"…","plan":"free","github_connected":true,"paused":false,"limits":{"per_minute":100,"per_day":2000}}}` |
| 2 | GET /v1/usage | quota | 200 | 547 ms | 368 B | plan free; limits per_minute 100, per_day 2000; used_today 2; remaining_today 1998; window_reset 2026-12-14T00:00:00Z |
| 3 | GET /v1/scores?sport=cricket&status=live&limit=50 | current/live matches; bulk live endpoint | 200 | ~502 ms | 1462 B | 8 live matches in one response (each: match_id, home, away, status "live", updated_at); meta: source "stored", via "api", confidence 1, fetchedAt; ttlSeconds 0 |
| 4 | GET /v1/cricket/series?limit=5 | series list | 200 | 2147 ms | 977 B | 5 series: ODI Cricket (3633 matches), T20I Cricket (1589), IPL (1260), Syed Mushtaq Ali Trophy (1017), Test Cricket (991) |
| 5 | GET /v1/cricket/matches?status=scheduled&limit=5 | upcoming fixtures | **400** | 911 ms | 442 B | `` `status` is not a supported filter on this endpoint`` |
| 6 | GET /v1/cricket/matches?status=finished&limit=5 | historical results | **400** | 912 ms | 442 B | same unsupported-filter error |
| 7 | GET /v1/cricket/matches?limit=10 | upcoming fixtures | 200 | 524 ms | 5008 B | 10 scheduled ODI Cricket matches (status "scheduled", score null) |
| 8 | GET /v1/scores?sport=cricket&status=finished&limit=5 | historical results | 200 | ~559 ms | 1102 B | 5 finished matches: a2e6acfe (99-98), 755d57bd (56-174), 260bc0e3 (22-25), faf9ce82 (148-147), 24a7b6d0 (131-128) |
| 9 | GET /v1/cricket/matches/{liveId} | match details | 200 | ~558 ms | 917 B | live match cfc4b265 (Sri Lanka tour of India; Sri Lanka vs India); status "live"; score {home:0, away:12}; linescore {home:[], away:[12]}; teams with ids/short_name/logo_url |
| 10 | GET /v1/cricket/matches/{liveId}/state | live match state | 200 | ~536 ms | 556 B | state: innings_number 1, batting_team India, overs_bowled 2.3, runs_scored 12, wickets_fallen 1, current_run_rate 5.22, target/required_run_rate/dls_target null; recorded_at 2026-12-13T08:50:14.015Z; meta.live true, match_status "live" |
| 11 | GET /v1/cricket/matches/{liveId}/scorecard | full scorecard | 200 | ~545 ms | 388 B | `meta.available:false`, `data.innings:[]` — no stored scorecard for a live match |
| 12 | GET /v1/cricket/matches/{liveId}/deliveries | ball-by-ball | **403** | ~467 ms | 855 B | `{"error":{"code":"forbidden","message":"Your plan is Free ($0/month), which includes 2 seasons of history. Access to cricket ball-by-ball deliveries requires the Pro plan or higher."}}` |
| 13 | GET /v1/standings?sport=cricket | standings/points | **400** | ~502 ms | 563 B | `` `No standings data available for 'cricket' yet.` `` (supported sports list does not include cricket) |
| 14 | GET /v1/cricket/matches/e9dc127a-.../scorecard | full scorecard | 200 | ~896 ms | 8800 B | available:true; 2 innings; inn1: 11 batting rows, 5 bowling rows; inn2: 11 batting rows, 4 bowling rows (fields: player_id, player_name, runs, balls, fours, sixes, strike_rate, dismissal_type, dismissal_bowler_id, overs, maidens, runs, wickets, economy, wides, no_balls) |
| 15 | GET /v1/cricket/players/{playerId} | player information | 200 | ~11782 ms | 1989 B | player cbd24d47-26d1-57dc-96cd-2234446c3b56 ("K Bhurtel"): career {matches:171, first_match:2021-04-17, last_match:2026-12-12, formats:[T20,ODI,ODM]}, batting {innings:172, runs:4376, average:27.01, strike_rate:106.86, fifties:27, hundreds:5, ducks:19, fours:436, sixes:166}, bowling {innings:75, overs:"230.2", balls_bowled:1382, maidens:4, runs_conceded:1429, wickets:60} |
| 16 | GET /v1/teams/{teamId}/form | recent form | 200 | ~944 ms | 1582 B | recent results (e.g., New Zealand v India, Test Cricket; India v New Zealand, India tour of New Zealand) |
| 17 | GET /v1/cricket/matches/a2e6acfe-.../scorecard | full scorecard (unavailable match) | 200 | (not captured) | 388 B | available:false, innings [] |
| 18 | GET /v1/cricket/matches/755d57bd-.../scorecard | full scorecard (unavailable match) | 200 | (not captured) | 388 B | available:false, innings [] |
| 19 | GET /v1/cricket/matches/766572f8-.../scorecard | full scorecard (unavailable match) | 200 | (not captured) | 388 B | available:false, innings [] |
| 20 | GET /v1/cricket/matches/a2e6acfe-... | match details (finished) | 200 | ~947 ms | 648 B | finished; score {home:99, away:98}; teams Indonesia Women U19 vs Thailand Women U19 |
| 21 | GET /v1/cricket/matches/766572f8-... | match details (finished) | 200 | (not captured) | 648 B | finished; teams West Indies Women vs Pakistan Women |
| 22 | GET /v1/cricket/matches/cfc4b265-.../state (freshness sample 2) | freshness | 200 | ~998 ms | 556 B | identical to sample 1 (overs 2.3, runs 12, wickets 1, rr 5.22; recorded_at unchanged) |
| 23 | GET /v1/cricket/matches/cfc4b265-.../state (freshness sample 3) | freshness | 200 | ~646 ms | 556 B | overs_bowled 4, runs_scored 27, wickets_fallen 1, current_run_rate 6.75, recorded_at 2026-12-13T08:55:14.285Z |
| 24 | GET /v1/usage (final) | quota after tests | 200 | (not captured) | 368 B | used_today 27, remaining_today 1973, per_day 2000, per_minute 100, window_reset 2026-12-14T00:00:00Z |
| 25 | GET /v1/coverage?sport=cricket (no auth) | discovery catalogue | 200 | ~1251 ms | ~1,351,853 B (1.35 MB) | cricket: 790 leagues, 214,930 matches; datatypes: scores (many leagues 100% coverage), player_stats (e.g., ODI 98%), media (current for several leagues), lineups (thin), standings (none), play_by_play (none) |
| 26 | GET /v1/cricket/matches?series=ODI Cricket&limit=20 | matches list (filter) | 200 | ~1195 ms | 9544 B | 20 scheduled ODI Cricket matches |
| 27 | GET /v1/cricket/matches?date=2026-12-13 | date query | 200 | ~426 ms | 907 B | no matches on that date |
| 28 | GET /v1/cricket/matches?date=2026-12-10&limit=50 | date query | 200 | ~645 ms | 19071 B | 27 matches (finished/scheduled/live) |
| 29 | GET /v1/webhooks | webhook list | 200 | (not captured) | 605 B | `data: []` (list works on free plan); response also carries an upgrade hint (free tier endpoint-access threshold) |

### 4.2 Highlightly — tested endpoints

Base: `https://cricket.highlightly.net`; auth: `x-rapidapi-key: <HIGHLIGHTLY_API_KEY>`.

| # | Method & path | Purpose (task item) | Status | Time | Size | Notes / returned fields |
|---|---|---|---|---|---|---|
| 1 | GET /leagues?limit=1 | leagues / series & tournaments | 200 | ~1894 ms | 339 B | 1 league ("New Zealand in Australia"); pagination totalCount 1986; plan tier BASIC |
| 2 | GET /matches?date=2026-12-13&limit=20 | current/live matches + upcoming fixtures | 200 | ~680 ms | 18257 B | 20 of 37 matches for the date; includes in-play match 54639167 (ODI, "U.A.E. need 130 runs from 31.3 overs.") |
| 3 | GET /matches/54639167 | match details | 200 | ~808 ms | 21297 B | detailed match: venue, league, home/away teams, in-play state, statistics (per-team innings/bowling/batting), bestBatsmen/bestBowlers, squad, predictions, forecast |
| 4 | GET /highlights?date=2026-12-13&limit=20 | highlights | 200 | ~2989 ms | 8334 B | 9 highlights (today) |
| 5 | GET /highlights/17753 | highlight by id | 200 | (not captured) | 922 B | highlight fields: id, type "VERIFIED", imgUrl, title, description, url, embedUrl, channel, source "youtube", category, match association |
| 6 | GET /standings?leagueId=54638607&season=2026 | standings | 200 | (not captured) | 2319 B | 1 group ("ICC Cricket World Cup Qualifier Play-off") with team standings (position, wins/loses, points, net run rate) |
| 7 | GET /players?limit=5 | player list | 200 | (not captured) | 1785 B | 5 players (e.g., Chirag Sisodiya) |
| 8 | GET /players/fa2c9195-149b-4925-a2bb-0891e261f0ab | player detail | 200 | (not captured) | 14860 B | player "Vriitya Aravind": profile + per-format summary statistics |
| 9 | GET /head-2-head?teamIdOne=1227&teamIdTwo=1087 | head-to-head | 200 | (not captured) | 1675 B | 2 matches (incl. the in-progress match 54639167) |
| 10 | GET /last-five-games?teamId=1227 | recent form / last five | 200 | (not captured) | 4173 B | 5 finished matches for team id 1227 (Italy) |
| 11 | GET /matches/54639167 (freshness sample 2) | freshness | 200 | ~3659 ms | 21289 B | away 63/0 ("19/50 ov, T:188"); home 187/ ("42.5/48 ov"); report "U.A.E. need 125 runs from 31 overs." |
| 12 | GET /matches/54639167 (freshness sample 3) | freshness | 200 | (not captured) | 21289 B | unchanged from sample 2 (63/0, 19/50 ov) |
| 13 | GET /odds?matchId=54639167 | odds | **401** | (not captured) | 94 B | `{"message":"Odds are not available in Basic plan. Please upgrade your plan.","statusCode":401}` |
| 14 | GET /highlights/geo-restrictions/17753 | geo restrictions | **401** | (not captured) | 85 B | `{"message":"Geo restriction route is available only to paid plans.","statusCode":401}` |

Not tested (documented as unavailable on the Basic plan, no request needed): `GET /countries`, `/countries/{code}`, `/teams`, `/teams/{id}`, `/bookmakers`, `/bookmarks/{id}`, `GET /highlights/geo-restrictions/{id}` (except the one probe above), scorecards (no endpoint exists).

---

## 5. Actual quota evidence

### Big Balls

- Account: plan `free`; `github_connected: true`.
- Verified limits (from `/v1/user/me` and `/v1/usage`): per_minute 100, per_day 2000 (2,000 only with GitHub connected; without GitHub the free tier is 1,000/day).
- Headers observed: `x-ratelimit-limit: 100`, `x-ratelimit-limit-day: 2000`, `x-ratelimit-remaining`, `x-ratelimit-reset`.
- After all tests: used_today 27, remaining_today 1973, window_reset 2026-12-14T00:00:00Z (daily reset at midnight UTC).
- 429 behavior: not triggered (quota not exhausted). Documented: exceeding quotas triggers HTTP 429.

### Highlightly

- Account: tier `BASIC` (free plan). Verified via response `plan` objects and headers.
- Verified limit: `x-ratelimit-requests-limit: 100`; remaining decreased as requests were made (86 remaining at the end, i.e., 14 requests used).
- No per-minute limit (pricing page: "No rate limit").
- Daily reset: midnight UTC (per the Highlightly Terms; for plans purchased directly through the Highlightly website).
- 429 behavior: not triggered. Documented: once the daily quota is reached, the API blocks access until the reset.

---

## 6. Request log (all requests made during the audit)

Big Balls (29 requests, sequential; base `https://api.bigballsdata.com`; auth `Authorization: Bearer`):
1. GET /v1/user/me — 200
2. GET /v1/usage — 200
3. GET /v1/scores?sport=cricket&status=live&limit=50 — 200
4. GET /v1/cricket/series?limit=5 — 200
5. GET /v1/cricket/matches?status=scheduled&limit=5 — 400 (unsupported filter)
6. GET /v1/cricket/matches?status=finished&limit=5 — 400 (unsupported filter)
7. GET /v1/cricket/matches?limit=10 — 200
8. GET /v1/scores?sport=cricket&status=finished&limit=5 — 200
9. GET /v1/cricket/matches/cfc4b265-6ee4-425e-a5fe-1a6d1c55f2f1 — 200
10. GET /v1/cricket/matches/cfc4b265-6ee4-425e-a5fe-1a6d1c55f2f1/state — 200
11. GET /v1/cricket/matches/cfc4b265-6ee4-425e-a5fe-1a6d1c55f2f1/scorecard — 200 (available:false)
12. GET /v1/cricket/matches/cfc4b265-6ee4-425e-a5fe-1a6d1c55f2f1/deliveries — 403 (Pro required)
13. GET /v1/standings?sport=cricket — 400 (no cricket standings)
14. GET /v1/cricket/matches/e9dc127a-be37-4109-b213-2d1561fcd27b/scorecard — 200 (available:true)
15. GET /v1/cricket/players/cbd24d47-26d1-57dc-96cd-2234446c3b56 — 200
16. GET /v1/teams/3505e843-a9c2-48f4-882a-6c4549868bcb/form — 200
17. GET /v1/cricket/matches/a2e6acfe-72b5-424f-a2b4-94f4307c7630/scorecard — 200 (available:false)
18. GET /v1/cricket/matches/755d57bd-1d59-4b53-a08c-33be49e643bf/scorecard — 200 (available:false)
19. GET /v1/cricket/matches/766572f8-7337-46eb-be12-a627e9970348/scorecard — 200 (available:false)
20. GET /v1/cricket/matches/a2e6acfe-72b5-424f-a2b4-94f4307c7630 — 200
21. GET /v1/cricket/matches/766572f8-7337-46eb-be12-a627e9970348 — 200
22. GET /v1/cricket/matches/cfc4b265-6ee4-425e-a5fe-1a6d1c55f2f1/state (sample 2) — 200
23. GET /v1/cricket/matches/cfc4b265-6ee4-425e-a5fe-1a6d1c55f2f1/state (sample 3) — 200
24. GET /v1/usage — 200
25. GET /v1/coverage?sport=cricket — 200 (public)
26. GET /v1/cricket/matches?series=ODI Cricket&limit=20 — 200
27. GET /v1/cricket/matches?date=2026-12-13 — 200
28. GET /v1/cricket/matches?date=2026-12-10&limit=50 — 200
29. GET /v1/webhooks — 200

Note: 29 requests were made for Big Balls, which exceeds the guideline of ~15. This was due to exploratory discovery calls (unsupported-filter probes, coverage catalogue, extra scorecard probes on matches that had none) and the freshness test. Highlightly: 14 requests.

Highlightly (14 requests, sequential; base `https://cricket.highlightly.net`; auth `x-rapidapi-key`):
1. GET /leagues?limit=1 — 200
2. GET /matches?date=2026-12-13&limit=20 — 200
3. GET /matches/54639167 — 200
4. GET /highlights?date=2026-12-13&limit=20 — 200
5. GET /highlights/17753 — 200
6. GET /standings?leagueId=54638607&season=2026 — 200
7. GET /players?limit=5 — 200
8. GET /players/fa2c9195-149b-4925-a2bb-0891e261f0ab — 200
9. GET /head-2-head?teamIdOne=1227&teamIdTwo=1087 — 200
10. GET /last-five-games?teamId=1227 — 200
11. GET /matches/54639167 (sample 2) — 200
12. GET /matches/54639167 (sample 3) — 200
13. GET /odds?matchId=54639167 — 401 (Basic plan restriction)
14. GET /highlights/geo-restrictions/17753 — 401 (paid plans only)

---

## 7. Response samples (sensitive data removed)

### Big Balls — GET /v1/user/me (200)
```json
{"data":{"key_id":"…0397","email":"<redacted>","plan":"free","github_connected":true,"paused":false,"limits":{"per_minute":100,"per_day":2000}},"meta":{"request_id":"…"},"error":null}
```

### Big Balls — GET /v1/cricket/matches/{liveId} (200, trimmed)
```json
{"data":{"id":"cfc4b265-6ee4-425e-a5fe-1a6d1c55f2f1","sport":"cricket","league":"Sri Lanka tour of India","home":{"id":"…","name":"Sri Lanka","short_name":"SL"},"away":{"id":"…","name":"India","short_name":"IND"},"kickoff_utc":"2026-12-13T08:30:00.000Z","status":"live","score":{"home":0,"away":12},"linescore":{"away":[12],"home":[]},"attendance":null,"broadcast":null,"round":null,"has_odds":false},"meta":{"source":"stored","cached":false,"request_id":"…"},"error":null}
```

### Big Balls — GET /v1/cricket/matches/{liveId}/state (200, trimmed)
```json
{"data":{"match_id":"cfc4b265-6ee4-425e-a5fe-1a6d1c55f2f1","state":{"innings_number":1,"batting_team":{"id":"…","name":"India"},"overs_bowled":2.3,"runs_scored":12,"wickets_fallen":1,"current_run_rate":5.22,"target":null,"required_run_rate":null,"dls_target":null,"result_method":null,"recorded_at":"2026-12-13T08:50:14.015Z"}},"meta":{"source":"stored","cached":false,"live":true,"match_status":"live","request_id":"…"},"error":null}
```

### Big Balls — full scorecard for match e9dc127a (200, trimmed)
```json
{"data":{"match_id":"e9dc127a-be37-4109-b213-2d1561fcd27b","innings":[{"innings_number":1,"batting":[{"player_id":"…","player_name":"K Bhurtel","runs":25,"balls":23,"fours":4,"sixes":1,"strike_rate":"108.70","dismissal_type":"bowled",…}],"bowling":[{"player_id":"…","player_name":"Aayan Afzal Khan","overs":"10.0","maidens":1,"runs":42,"wickets":1,"economy":"4.20",…}]},{"innings_number":2,"batting":[…],"bowling":[…]}]}],"meta":{"source":"stored","cached":false,"available":true,"request_id":"…"},"error":null}
```

### Big Balls — GET /v1/standings?sport=cricket (400)
```json
{"error":{"code":"bad_request","message":"No standings data available for 'cricket' yet.",…},"meta":{…},"error":null}
```
(See section 4.1 row 13.)

### Big Balls — deliveries (403)
```json
{"error":{"code":"forbidden","message":"Your plan is Free ($0/month), which includes 2 seasons of history. Access to cricket ball-by-ball deliveries requires the Pro plan or higher.",…},"meta":{…},"error":null}
```

### Highlightly — GET /matches/54639167 (200, trimmed state)
```json
{"id":"54639167","format":"ODI","startTime":"2026-12-13T03:15:00.000Z","league":{"id":"54638607","name":"ICC Cricket World Cup Qualifier Play-off"},"homeTeam":{"id":"1227","name":"Italy"},"awayTeam":{"id":"1087","name":"United Arab Emirates"},"state":{"teams":{"away":{"score":"58/0","info":"18.3/50 ov, T:188"},"home":{"score":"187","info":"42.5/48 ov"}},"report":"U.A.E. need 130 runs from 31.3 overs.","description":"In play",…},…}
```

### Highlightly — GET /highlights/17753 (200, trimmed)
```json
[{"id":17753,"type":"VERIFIED","imgUrl":"https://i.ytimg.com/vi/IzdAt9E5lG4/hqdefault.jpg","title":"Australia v New Zealand 2026-27 | First Test | Day Four Highlights","description":null,"url":"https://www.youtube.com/watch?v=IzdAt9E5lG4","embedUrl":"https://www.youtube.com/embed/IzdAt9E5lG4","channel":"cricket.com.au","source":"youtube","category":"match-highlights","match":{"id":"53505027",…}}]
```

### Highlightly — /odds (401)
```json
{"message":"Odds are not available in Basic plan. Please upgrade your plan.","statusCode":401}
```

---

## 8. Freshness test observations

Live match used: Big Balls `cfc4b265-6ee4-425e-a5fe-1a6d1c55f2f1` (Sri Lanka tour of India, Sri Lanka vs India); Highlightly `54639167` (ICC Cricket World Cup Qualifier Play-off, Italy vs UAE, ODI).

### Big Balls (state endpoint: overs_bowled, runs_scored, wickets_fallen, current_run_rate, recorded_at)

| Sample | Fetch time (approx.) | Provider recorded_at | Overs | Runs | Wickets | Run rate | Score changed vs previous? |
|---|---|---|---|---|---|---|---|
| 1 | 2026-12-13T08:50:44Z (fetch) | 2026-12-13T08:50:14.015Z | 2.3 | 12 | 1 | 5.22 | — |
| 2 | ~30 s later (fetch ~08:51:14Z) | same (08:50:14.015Z) | 2.3 | 12 | 1 | 5.22 | No (identical) |
| 3 | ~4.5 min after sample 1 (fetch ~08:55:44Z) | 2026-12-13T08:55:14.285Z | 4.0 | 27 | 1 | 6.75 | Yes (2.3/12 → 4/27) |

The provider exposes a genuine last-updated timestamp (`recorded_at`) on the state response. The score changed between samples 2 and 3.

### Highlightly (match detail in-play state: per-team score and overs info)

| Sample | Fetch time (approx.) | State (away / home) | Report |
|---|---|---|---|
| 1 | 2026-12-13T~08:56Z | away 58/0 ("18.3/50 ov, T:188"), home 187/ ("42.5/48 ov") | "U.A.E. need 130 runs from 31.3 overs." |
| 2 | ~30 s later | away 63/0 ("19/50 ov, T:188"), home 187/ ("42.5/48 ov") | "U.A.E. need 125 runs from 31 overs." |
| 3 | ~30 s later | same as sample 2 | same as sample 2 |

The Highlightly match detail response contains no explicit last-updated timestamp (only `startTime`); the in-play state string ("…X/Y ov, T:Z") is the freshness indicator, and it changed between samples 1 and 2.

---

## 9. Video / highlight findings (Highlightly)

- Highlights endpoint returned 9 clips for 2026-12-13 (totalCount 9).
- Each clip has: `id`, `type` ("VERIFIED" or "UNVERIFIED"), `imgUrl` (thumbnail, hosted on i.ytimg.com), `title`, optional `description`, `url` (watch URL), `embedUrl` (YouTube embed URL), `channel`, `source` (e.g., "youtube"), `category` (e.g., "match-highlights"), and `match` association (match id, start/end dates, teams, league).
- Example (id 17753): title "Australia v New Zealand 2026-27 | First Test | Day Four Highlights"; type VERIFIED; source youtube; channel "cricket.com.au"; imgUrl `https://i.ytimg.com/vi/IzdAt9E5lG4/hqdefault.jpg`; url `https://www.youtube.com/watch?v=IzdAt9E5lG4`; embedUrl `https://www.youtube.com/embed/IzdAt9E5lG4`; category "match-highlights".
- No duration and no publication timestamp were present in the response.
- Docs note: "The hosting platform can still impose geo restrictions or block embedding."

---

## 10. Licensing findings

### Big Balls (Terms of Service, effective 2026-08-10, https://bigballsdata.com/legal/terms)
- Acceptable use: may build products/services; may not resell the raw data feed, bypass rate limits/authentication, share the API key, target users without consent, or degrade the service.
- Usage rights: "You may store API responses in your own systems"; "You may use that stored data as input to your own internal models, including training, evaluation and backtesting"; models/derived outputs are yours; raw data is not yours to hand over ("You may not resell the raw data feed, and you may not republish raw field values as we served them").
- "Showing the data is fine. A site, an app, or a dashboard that displays statistics to its own readers is not redistribution."
- Rate limits: exceeding them triggers HTTP 429; quotas may be adjusted with notice.
- Webhooks (from OpenAPI): registration requires an Edge-or-higher key; delivery is at-least-once with `X-BBS-Signature: t=<unix>,v1=<hex>`; non-2xx responses are retried.
- Not specified in the terms: team logo / player image rights (treated separately).

### Highlightly (Terms and Conditions, https://highlightly.net/terms/)
- Section 6.1 Data Usage Rights: "You may store the data provided by the Service and use it to build and operate Your own applications, websites, and products, including displaying it to the end users of those products." "Without prior written permission, you may not sell, resell, license, sublicense, rent, or otherwise supply the data… to any third party."
- Section 6.3 Images: image URLs are "provided for identification purposes only"; "We do not claim ownership of these visual assets"; using them is the caller's responsibility to verify applicable law.
- Basic (free) plan: the terms state "The 'free' or 'Basic' plan provides limited access and is not subject to the same terms as paid plans."
- Video copyright: for clips aggregated from third-party sources (e.g., cricket.com.au on YouTube), "In most cases the author owns the copyright to the video" (VERIFIED type description). Earthpulse would need to respect the video host's embedding terms; the API does provide embed URLs.

---

## 11. Provider comparison matrix

| Capability | Big Balls | Highlightly |
|---|---|---|
| Actual daily quota | 2,000/day (GitHub-connected free); 1,000/day otherwise | 100/day (Basic/free) |
| Per-minute limit | 100/min | none (documented) |
| Daily reset | 2026-12-14T00:00:00Z (midnight UTC) | midnight UTC (per terms) |
| Live match coverage | yes (bulk /v1/scores; 8 live matches in one request during test) | yes (matches list; in-play state in match detail) |
| Live score freshness | state has recorded_at; observed change between samples ~4.5 min apart | matches refresh ~once a minute; observed change within 30 s |
| Bulk live endpoint | yes (`/v1/scores`, returns multiple matches in one request) | no dedicated bulk endpoint; /matches with filters/paging |
| Fixtures | yes (/v1/cricket/matches; upcoming fixtures returned) | yes (/matches; needs a primary param such as date) |
| Full scorecards | yes for completed matches (e9dc127a had 2 innings, 11+11 batting rows, 5+4 bowling rows); unavailable for live matches | not available (no scorecard endpoint in the API) |
| Ball-by-ball | no on free (HTTP 403; Pro required) | not available (no endpoint) |
| Series and tournaments | yes (/v1/cricket/series; 5 series returned) | yes (/leagues; 1986 leagues total) |
| Standings | no for cricket (HTTP 400) | yes (requires leagueId+season; worked for league 54638607, season 2026) |
| Player statistics | yes (/v1/cricket/players/{id}; career stats) | yes (/players, /players/{id}; per-format summary) |
| H2H | no | yes (/head-2-head; requires two team ids) |
| Recent form / last five | team form via /v1/teams/{id}/form (yes) | yes (/last-five-games; requires teamId) |
| Video highlights | no (no cricket highlights endpoint) | yes (/highlights; VERIFIED/UNVERIFIED clips with title, imgUrl, embedUrl, source, channel, category, match) |
| Team/player images | team logo_url fields on match/series data; no dedicated image endpoints tested | team/country logos in match/standings/players responses; highlight imgUrl |
| WebSocket on free | not documented for free (Pro: "WebSocket / real-time push") | not documented for any cricket plan |
| Webhooks on free | list available (200, data []); registration requires Edge+ | not documented |
| Public display rights | per terms: displaying statistics in your own site/app/dashboard is not redistribution; raw data may not be resold | per terms: storing data and displaying it in your own products is allowed; data may not be sold/resold |
| Average response latency (observed) | ~0.5 s typical; ~1.2 s for series; ~11.8 s for one player profile | ~0.7 s (matches), ~0.8 s (match detail), ~3.0 s (highlights), ~3.7 s (match detail sample 2) |

---

## 12. Recommended primary/secondary architecture

Recommendation (pending legal sign-off where noted):

- **Primary provider for live scores:** Big Balls — its bulk endpoint (`/v1/scores?sport=cricket&status=live`) returns all live matches in one request, and the live state endpoint (`/v1/cricket/matches/{id}/state`) exposes overs/runs/wickets with a `recorded_at` timestamp.
- **Secondary provider for fallback:** Highlightly — independent quota (100/day), match list + match detail with in-play state, refresh ~once a minute.
- **Scorecards:** Big Balls only (available for completed matches). Highlightly has no scorecard endpoint.
- **Standings and statistics:** Highlightly for standings (leagueId+season); both providers for player statistics (Big Balls career stats; Highlightly player summary). H2H and last-five: Highlightly only.
- **Highlights:** Highlightly only (video fields: imgUrl, embedUrl, title, source, channel, category).
- **Ball-by-ball:** neither provider on the free plans (Big Balls requires Pro; Highlightly does not offer it).
- **WebSocket:** Big Balls Pro only (not on free). Highlightly: not documented.
- **Quota allocation (independent per provider):** Big Balls free (2,000/day with GitHub) for live scores, scorecards, player profiles, series, match details. Highlightly Basic (100/day) for highlights, standings, H2H, last-five, and as a fallback data source for live scores.
- Do not call both providers for every match on every polling cycle; use Big Balls as primary for scores/scorecards and Highlightly for highlights/standings/H2H/last-five.

---

## 13. Recommended polling and quota plan

Documented refresh intervals (not claimed for live data from the few samples):

- Big Balls: no documented refresh interval for live state; the state response carries `recorded_at`. Stored data (fixtures, results, scorecards) is available immediately via the stored endpoints.
- Highlightly: matches and highlights refresh "Once a minute"; players/leagues/countries "Once a day"; standings "Up to an hour after a league/season is finished".

Conservative initial polling estimates:

- **30-second live polling:** Highlightly live state showed a change within 30 s in this audit; Big Balls showed a change only between samples ~4.5 min apart, so 30 s cannot be recommended for Big Balls.
- **60-second live polling:** reasonable for Highlightly (matches refresh ~once a minute); for Big Balls, use 60 s as a starting point but expect updates on the order of minutes.
- **5-minute polling:** sufficient for stored/historical data (fixtures, results, scorecards, player stats, standings after their refresh interval).
- **Multiple simultaneous matches:** Big Balls bulk endpoint returns all live matches in one request (observed: 8 matches in a single response); Highlightly has no bulk endpoint (use /matches with filters and paging via limit/offset).
- **One bulk endpoint returning multiple matches:** Big Balls `/v1/scores` does this.

---

## 14. Unverified claims and remaining blockers

- Big Balls: exact refresh interval of live state not determined (only 3 samples, ~4.5 min apart).
- Big Balls: team logo / player image rights not specified in the terms (treated separately).
- Big Balls: webhook registration not tested (requires Edge+ key; only the list endpoint was tested on the free plan).
- Highlightly: video duration and publication timestamp not present in the API response; geo/embed restrictions beyond the documented "hosting platform can still impose geo restrictions" are not verifiable on the Basic plan (geo-restrictions route returns 401).
- Highlightly: exact daily reset time verified from the terms (midnight UTC), not from a response header.
- 429 behavior was not triggered (quotas not exhausted).
- Legal sign-off for public display of provider data on the Earthpulse website is still required; the terms reviewed are the current published terms only.

---

## 15. Final report (as requested)

1. **Exact files created:** `docs/CRICKET_PHASE3A_PROVIDER_VERIFICATION.md` (plus temporary, non-repo helpers in `/tmp/opencode/phase3a/`).
2. **Provider tests completed:** Big Balls — auth, quota, bulk live scores (8 matches in 1 request), match details, live state + 3-sample freshness test, series list, full scorecard (available for one completed match, unavailable for live matches), player profile, team form, deliveries (403/Pro), standings (400/no data), webhooks list; Highlightly — leagues, matches (incl. in-play match), match detail, highlights (list + by id), standings, players (list + detail), head-to-head, last-five games, live freshness (2 samples with a score change), odds (401), geo-restrictions (401).
3. **Actual quotas verified:** Big Balls: 2,000/day (GitHub-connected), 100/min; Highlightly Basic: 100/day, no per-minute limit.
4. **Actual endpoint access:** see section 4 tables (statuses, fields, plan restrictions).
5. **Freshness findings:** Big Balls — score changed between samples (2.3 ov/12 runs → 4 ov/27 runs), provider `recorded_at` present; Highlightly — score changed between samples 30 s apart (UAE 58/0 → 63/0), no explicit timestamp in the match detail.
6. **Highlight/video availability:** Highlightly provides highlights with title, thumbnail (imgUrl), watch URL, embed URL (embedUrl), source/channel, category, match association; Big Balls provides none.
7. **Public display rights status:** Big Balls terms allow storing responses and displaying statistics in your own site/app/dashboard, but not reselling the raw data; Highlightly terms allow storing data and displaying it in your own products, but not selling/reselling the data; image/logo rights are the caller's responsibility; video copyright remains with the source.
8. **Primary/secondary provider recommendation:** Primary = Big Balls (live scores, scorecards, player info, series); Secondary = Highlightly (highlights, standings, H2H, last-five, fallback for live scores); scorecards = Big Balls only; highlights = Highlightly only; ball-by-ball = neither on free plans.
9. **Remaining blockers:** legal sign-off for public display; Big Balls Pro for deliveries; Big Balls Edge+ for webhook registration; no scorecard on Highlightly; no WebSocket on free tiers.
10. **Confirmation that no production integration, commit, push or deployment occurred:** no application code was modified, no API was connected to the Cricket Centre UI, no database migrations, scheduler, SSE, homepage/navigation/news/globe/Market Pulse changes were made, and no commit, push or deployment was performed.

---

STOP here. Phase 3A complete; Phase 3B awaits explicit approval.

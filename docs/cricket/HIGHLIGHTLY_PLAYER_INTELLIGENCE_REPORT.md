# Highlightly Player Intelligence — Implementation Report

**Date:** 2026-12-18
**Scope:** Highlightly becomes the dedicated cricket *player* provider (directory, squads, profiles, career statistics).
Big Balls remains the *match* provider (fixtures, live scores, innings, match status).

---

## 1. Provider split

| Concern | Provider | Status |
| --- | --- | --- |
| Fixtures / discovery | Big Balls (primary) | unchanged |
| Live scores, innings, match status | Big Balls | unchanged |
| Player directory / identity | **Highlightly** | new |
| Match squads / team rosters | **Highlightly** | new |
| Player profiles (identity, styles) | **Highlightly** | new |
| Career statistics (Tests / ODIs / T20Is, year by year) | **Highlightly** | new |
| Match-specific player figures | **Highlightly** | new |
| Live-score polling on Highlightly | not used | verified |
| Video / highlights | not used | verified |

`GET /api/v1/cricket/players/{playerId}` now defaults to the Highlightly player source
(`CricketMatchRefreshService.preferredPlayerProvider()`); Big Balls is used only when Highlightly is not
configured or when the caller explicitly asks for `?provider=BIGBALLS`.

---

## 2. Highlightly endpoints integrated

All endpoints below were verified against the public documentation
(`https://highlightly.net/cricket-api/documentation/…`) and, where noted, against live BASIC-plan responses.

| Endpoint | Purpose | Verified |
| --- | --- | --- |
| `GET /players` | Player directory. Query: `name`, `teamId`, `limit` (default 1000), `offset` (default 0). Response: `{data[], pagination{totalCount,offset,limit}, plan{tier,message}}`. Documented refresh interval: **once a day**. | live + docs |
| `GET /players/{id}` | Single player (one-element array) with `summary[]{format,batting[],bowling[],fielding[]}`, each entry `{year, statistics[{displayName,value}]}`. | live + docs |
| `GET /teams` | Team directory for team-id resolution. Query: `name`, `abbreviation`, `limit` (default 500), `offset`. | live + docs |
| `GET /matches/{id}` | Match detail carrying `squad[]{team,players[]}` and `statistics[]{inningBatsmen[],inningBowlers[],fieldingSummary}`. | live + docs |
| `GET /matches?date=` | Same-day fixture list, used only to line up a canonical fixture with its Highlightly counterpart. | live |

`GET /teams/{id}` is documented as returning the team record only (`id`, `logo`, `name`, `abbreviation`) with
**no** player list, so the only roster source is `GET /players?teamId=`. The integration does not call
`GET /teams/{id}` — no live quota was spent on it.

No other endpoint was tried. Unsupported endpoints were not probed and are not retried.

---

## 3. What Highlightly actually supplies

### 3.1 Squad fields (from `GET /matches/{id}` → `squad[]`)

| Field | Supplied | Notes |
| --- | --- | --- |
| Team name / abbreviation / logo / team id | yes | logo is a team logo, not a player photo |
| Player name | yes | |
| Player id | **no** | matched locally by exact normalised name; only unambiguous matches are linked |
| Batting style / bowling style | yes | short codes (`rhb`, `rmw`, …) + readable text |
| Roles | yes | free-text labels such as `captain`, `wicketkeeper`, `top-order batter` |
| Captain / wicketkeeper markers | derived | from the role labels only; `null` when the provider does not say |
| Confirmed playing XI vs bench | **no** | the provider never splits the list |
| Substitute / bench flags | **no** | |

### 3.2 Player profile fields (from `GET /players` and `GET /players/{id}`)

| Field | Supplied | Notes |
| --- | --- | --- |
| Full name (`longName`) | yes | |
| Gender | yes | |
| Date of birth | yes | Unix milliseconds |
| Batting / bowling styles | yes | short + readable forms |
| Teams (id, abbreviation, logo, `isCurrent`) | yes | used as a corroborating identity signal |
| Display name / country / role / biography | **no** | the provider does not publish them |
| Player photograph | **no** | the UI renders a neutral monogram; `imageUrl` stays `null` |

### 3.3 Career statistics

Available per format (`Tests`, `ODIs`, `T20Is`) and per season:

* Batting: Matches, Innings, Runs, Balls Faced, Fours, Sixes, Fifties, Hundreds, Ducks, Not Outs,
  High Score, Batting Average, Strike Rate.
* Bowling: Matches, Innings, Overs, Runs Conceded, Maidens, Wickets, Four/Five/Ten-wicket hauls,
  Bowling Average, Economy Rate, Bowling Strike Rate.
* Fielding: Matches, Innings, Dismissals, Catches, Stumpings, Catches as Wicketkeeper/Fielder,
  Max Dismissals in an Innings, Dismissals per Innings.

Not supplied by the provider: a single merged career total, a combined all-format career line, a player
biography, a country field, and per-player images.

The provider publishes the selected competitions/seasons it holds; Earthpulse never claims a complete
career when the data is partial. A statistic is only aggregated when **every** counted season row carries
it — a missing value stays `null` and is never rendered as a zero. Average, strike rate, economy and best
bowling are derived from supplied components and are labelled as derived in the UI.

### 3.4 Match-specific player figures

From `GET /matches/{id}` → `statistics[]`:

* Batting card: runs, balls, fours, sixes, batting strike rate, dismissal status.
* Bowling card: overs, maidens, wickets, runs conceded, economy.
* Fielding: **team totals only** (`fieldingSummary`), so no per-player fielding card exists and none is shown.

---

## 4. Unsupported / deliberately not implemented

* Confirmed playing XI, bench and substitutes — no documented source.
* Player photographs and biographies — not published.
* A merged all-format career total — not published.
* `bestBatsmen` / `bestBowlers` on the match detail are top-performer aggregates whose scope the
  documentation does not pin down, so they are not mapped into match figures.
* Highlights / video — deliberately out of scope.
* Highlightly live-score polling — deliberately out of scope.

---

## 5. Backend changes

### Provider layer
* `client/HighlightlyCricketClient.java` — rewritten: `fetchPlayersPage`, array-aware `fetchPlayer`,
  `fetchTeamsPage`, squad-carrying `fetchMatch`.
* `dto/Highlightly*` — new/rewritten DTOs matching the verified schemas (player, player page, pagination,
  plan, team, team page, squad, squad player, match statistics, innings batsman/bowler, player ref,
  fielding summary).

### Domain model
* `model/CricketSquad.java` (+ `CricketSquadTeam`, `CricketSquadPlayer`) — squad contract with
  `source` (`MATCH_SQUAD` / `TEAM_ROSTER` / `SCORECARD_PARTICIPANTS` / `NONE`) and `confirmedPlayingXi`
  (always false for Highlightly).
* `model/PlayerFormatSummary.java`, `PlayerMatchPerformance.java`, `PlayerBattingPerformance.java`,
  `PlayerBowlingPerformance.java` — career and match-figure contracts.
* `model/CricketPlayer.java` — gained `formats` and `matchPerformance` (backward-compatible constructors).

### Services
* `service/CricketHighlightlyPlayerService.java` — quota-reserved, 24 h cached directory/profile access,
  roster paging, team resolution, name lookup, identity persistence.
* `service/CricketHighlightlyPlayerMapper.java` — verified DTO → domain mapping.
* `service/CricketPlayerIdentityService.java` — canonical identity; a provider record is merged into an
  existing canonical player **only** when the normalised full name matches *and* a second verified
  identifier agrees (date of birth, or the same current team). Name-only matches create a separate
  canonical player. Existing canonical records and provider mappings are preserved.
* `service/CricketPlayerNameNormalizer.java` — conservative normalisation.
* `service/CricketHighlightlySquadService.java` — resolves the Highlightly match id (canonical row →
  stored Highlightly fixture with the same team pair in a ±36 h window → same-day provider list), fetches
  the squad, maps roles to captain/wicketkeeper markers, links players by exact normalised name, persists
  the squad **and** the match figures, and serves reads database-first.
* `service/CricketMatchRefreshService.java` — Highlightly-first player refresh, Highlightly-first daily
  directory hydration (team-scoped, bounded), format-aware mapping.
* `service/CricketPlayerReadService.java` — database-first player reads with the Highlightly default,
  optional `matchId` → match figures, background refresh only.
* `service/CricketModelMapper.java` — extracts `formats` from the stored profile and derives coverage.

### API
* `GET /api/v1/cricket/matches/{matchId}/squads` — persisted squad payload.
* `GET /api/v1/cricket/players/{playerId}?provider=&matchId=` — Highlightly-first profile with optional
  match figures.

### Database
* New migration `V22__cricket_match_squads.sql` → `cricket_match_squads`
  (`match_id`, `provider`, `source`, `payload` JSONB, `updated_at`). Additive only.
* No column was added to `cricket_players`; the per-format breakdown is stored inside the existing
  `profile` JSONB. `cricket_player_provider_mappings` keeps the multi-provider links.

---

## 6. Frontend changes

* `features/sports/cricketTypes.ts` — `CricketSquad`, `CricketSquadTeam`, `CricketSquadPlayer`,
  `PlayerFormatSummary`, `PlayerMatchPerformance`, `PlayerBattingPerformance`,
  `PlayerBowlingPerformance`; `CricketPlayer` gained `formats` and `matchPerformance`.
* `features/sports/cricketApi.ts` — `fetchCricketPlayerSquads`, `fetchCricketPlayer(..., { matchId })`.
* `features/sports/cricketPlayerStats.ts` — new pure aggregation helpers (honest null handling, derived
  averages, overs parsing).
* `features/sports/cricketUtils.ts` — style-code labels, squad source labels, format labels, and the
  "confirmed XI" guard.
* `components/sports/MatchDetail.tsx` — the Squads section now shows one panel per team with the
  provider-supplied team logo (safe-URL guarded, initials fallback), monogram player avatars, roles,
  batting/bowling styles, captain/wicketkeeper markers, the squad source, the last-updated time, and an
  explicit "Playing XI not confirmed" statement. When the provider has no squad, the scorecard-derived
  participants are shown and labelled honestly.
* `components/sports/PlayerProfile.tsx` — rewritten: identity header (team, country, date of birth, role,
  styles, monogram), Test/ODI/T20I format selector, per-format career totals, year-by-year tables, a
  runs-by-season chart drawn only from supplied numbers, match performance when a match was requested, and
  the existing coverage/provenance/freshness blocks.

The existing `id="squads"` section, `extractMatchSquads`, `PlayerPerformancesSection` and
`squad-player-link` contracts are preserved.

---

## 7. API quota usage

* Plan: Highlightly **BASIC**, 100 requests/day (verified live response header).
* Live verification during this work: 7 provider calls; the remaining daily allowance was 13 at the time
  of the last check. No further live calls were made while implementing.
* The application budget is unchanged: `CRICKET_HIGHLIGHTLY_DAILY_BUDGET=80` with the existing live reserve
  of 10. No budget was raised.
* Every Highlightly call goes through the existing quota guard (`acquire` → `recordSuccess` /
  `recordFailure`), provider-health monitoring and the shared cache.
* Caches: player directory and profiles 24 h (the documented refresh interval), match detail 6 h,
  same-day match list 6 h. Public reads are database-first, so a visitor request never reaches the
  provider.
* The full 22 450-player directory is **not** swept. Hydration is team-scoped and bounded
  (`MAX_DIRECTORY_PAGES`), and profile lookups are on-demand and name-scoped.

---

## 8. Verification

| Check | Command | Result |
| --- | --- | --- |
| Backend tests | `mvn -o test` (services/api) | **979 run, 0 failures, 0 errors, 6 skipped** |
| Frontend tests | `npx vitest run` (apps/web) | **80 files, 764 tests, all passing** |
| Lint | `npx next lint` | **No ESLint warnings or errors** |
| TypeScript | `npx tsc --noEmit` | **no cricket-related type errors** (pre-existing errors in unrelated `news`/`smoke` test files remain) |
| Production build | `npm run build` | **compiled successfully, 8/8 static pages** |

New backend tests: `HighlightlyCricketClientTest` (directory envelope, pagination params, filters,
player-by-id array, squad parsing, 404 mapping, team directory), `CricketHighlightlyPlayerMapperTest`,
`CricketPlayerIdentityServiceTest` (new record, no name-only merge, corroborated merge, duplicate names,
canonical preservation, name resolution), `CricketHighlightlySquadServiceTest` (squad mapping, captain and
wicketkeeper markers, unavailable squad, stored-fixture resolution, team-pair matching, persisted match
figures), `CricketPlayerReadServiceTest` (provider default, mapping resolution, match figures, pending
profile, no provider call on a read), `CricketControllerTest` (squads endpoint).

New frontend test: `cricketHighlightlyPlayerIntelligence.test.tsx` (career aggregation, null-vs-zero
handling, derived values, overs parsing, style labels, format labels, confirmed-XI guard, squads API
client, player API client with `matchId`, unchanged Big Balls live endpoint, squads UI contracts, player
profile UI contracts).

---

## 9. Honest limitations

* A match squad is **not** a confirmed XI. The provider publishes one undifferentiated player list per
  team; Earthpulse says so on the panel and in the API payload.
* No player photographs exist on either provider, so the UI renders monograms.
* Career totals are per format and per season; the provider publishes no merged career line, so the UI
  aggregates only the supplied seasons and states how many were counted.
* Coverage depends on the competitions and seasons Highlightly holds. A player with a partial record shows
  partial coverage rather than a completed career.
* A squad player is linked to a canonical profile only when the normalised name is unambiguous; otherwise
  the player is shown without a profile link rather than being linked to the wrong person.

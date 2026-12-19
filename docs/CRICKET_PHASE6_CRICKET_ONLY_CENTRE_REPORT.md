# Cricket Phase 6 — Cricket-Only Premium Intelligence Centre Report

**Date:** 2026-12-14
**Status:** Implemented and verified locally. Uncommitted, unpushed and undeployed pending approval.

---

## 1. Objective

Redesign the existing Phase 5 Cricket Centre so it reads as a dedicated, premium Cricket Intelligence Centre rather than a generic multi-sport dashboard. Cricket remains the only selectable and supported sport in every customer-facing surface.

---

## 2. What Changed

### 2.1 Customer-facing surfaces are cricket-only

- The Cricket Centre exposes only real, backend-backed cricket sections: **Overview**, **Live**, **Upcoming**, **Results** and **Competitions**.
- There is no sport selector, no disabled sport tile, no "coming soon" block, no promotional card and no empty discovery menu for Football, Basketball, Tennis, Baseball, American Football, Ice Hockey, Boxing, MMA, Formula 1 or any other sport.
- A source search across `src/app/sports`, `src/components/sports`, `src/features/sports`, `SportsPulseStrip`, `Header` and the homepage found no remaining non-cricket sport terms. The only match is an explanatory code comment in `cricketConstants.ts`.

### 2.2 Premium editorial presentation

- Removed the oversized stadium hero image and all visible image attribution.
- The page now opens with a compact editorial header ("Cricket Intelligence") and a live-data status line.
- Removed provider names (Big Balls / Highlightly), raw API URLs, internal identifiers, provider timestamps and diagnostics from all customer UI.
- Match cards were redesigned with team rows, score, status/phase, competition, venue, date/time and a single match-centre action.
- Responsive layouts, horizontal-scroll scorecard tables, 44px touch targets, focus-visible rings and `motion-reduce` handling are retained.

### 2.3 Cricket discovery and filters

Implemented against already-fetched backend records, so filtering does not add provider calls:

- Free-text team / competition / venue search.
- Format: **Test / ODI / T20** (the only normalized formats the backend supports).
- Date and date-range filters.
- Competition / series and venue selectors populated from real data.
- **India Matches** quick filter, implemented with a word-boundary match so "West Indies" is not mistaken for India.
- Active-filter count, removable filter chips, clear-all, and URL persistence through `history.replaceState`.
- Filters persist on reload, back/forward navigation and shared links.

Unsupported dimensions are not shown as fake controls. International/Domestic/Franchise, Men's/Women's/Youth, country classification, playing XI, ball-by-ball commentary, partnerships, fall of wickets, extras and officials remain omitted or explicitly marked unavailable.

### 2.4 Match Centre (`/sports/cricket/[matchId]`)

- Tabs limited to verified data: **Overview**, **Scorecard**, **Match information**.
- Overview: innings breakdown, live match situation (run rate, target, required run rate), top batting/bowling returns and match facts.
- Scorecard: per-innings batting and bowling tables with runs, balls, fours, sixes, strike rate, dismissal, overs, maidens, runs, wickets, economy, wides and no-balls.
- Missing fields render as `—`; missing tables render an honest "not available" line instead of invented rows.
- Match information marks officials/Playing XI as unavailable and explains why.
- Handles loading, not-found, provider failure, stale data and retry states.
- Subscribes to SSE for the current match only, with resync support.
- No provider name, internal match ID or technical diagnostic is displayed.
- Comments that not all channels expose detailed scorecard dimensions, rather than fabricating them.

### 2.5 Highlights and homepage pulse

- `HighlightsPlaceholder` now renders only when the backend returns playable highlights with safe `http(s)` URLs. Loading, empty and failed states render nothing.
- `SportsPulseStrip` remains compact: at most one featured live match, else the next upcoming fixture, else a compact Cricket Centre link. It performs at most two bounded requests and never shows a demo fixture or provider name.
- Header navigation and homepage entry remain consistent with the existing Cricket Centre route.

### 2.6 Backend (additive only)

- `CricketMatch` carries `matchPhase` with a backward-compatible constructor.
- Detailed scorecard fields added as nullable: batting `fours`, `sixes`, `dismissal`; bowling `economy`, `wides`, `noBalls`.
- Added `CricketMatchFilter` (format, date range, series, free-text search across headline/teams/series/venue).
- Added `CricketCompetition` discovery derived from persisted matches with live/upcoming/completed counts.
- `CricketController` adds optional `format`, `from`, `to`, `series`, `q`, `/competitions`, and `matchId` on highlights.
- Existing endpoints, DB tables/migrations, quota accounting, scheduler configuration, SSE/reconnection and provider credentials are unchanged.
- No other-sport API client or integration was added.

---

## 3. Data Integrity Decisions

- Only cricket has a verified provider integration; no multi-sport coverage is advertised.
- No fixtures, scores, live badges, dates, statistics or coverage are synthesized.
- Country/national-team classification, International/Domestic/Franchise, gender/youth, playing XI, ball-by-ball commentary, partnerships, fall of wickets, extras and officials are **not** exposed by the normalized backend/provider data. They are omitted or shown as explicitly unavailable.
- Provider identity and technical metadata stay server-side.

---

## 4. Verification (actual results)

### Frontend

| Check | Result |
| --- | --- |
| `npx vitest run` on cricket surfaces | **81 passed** across 8 files |
| `npm test` (full suite) | **579 passed** across 58 files |
| `npm run lint` | **No ESLint warnings or errors** |
| `npm run build` | **Compiled successfully**; `/sports/cricket` and `/sports/cricket/[matchId]` built |
| `npx tsc --noEmit` | 136 pre-existing errors in 16 unrelated files (news, globe, weather, search, smoke). **0 cricket/sports errors.** |

The 136 TypeScript errors pre-date this phase and were not introduced or touched by the cricket work. The production `next build` type-check passes.

### Backend

| Check | Result |
| --- | --- |
| `mvn -Dtest='com.earthpulse.api.cricket.**' test` | **149 tests, 0 failures, 0 errors, 2 skipped; BUILD SUCCESS** |

### Tests added or updated

- `CricketCentre.test.tsx` — cricket-only tabs, real endpoints, filter panel, India filter, URL persistence, pagination/show-more, honest empty/error/stale states, last-known-good retention, SSE bounds, lazy standings, responsive/accessibility, removal of stadium hero/attribution/provider labels and other sports.
- `MatchDetail.test.tsx` — real endpoints, loading skeleton, data-backed tabs only, detailed scorecard fields, honest unavailable scorecard, not-found vs error, retry, SSE scoping, no provider/internal IDs, accessible tables.
- `MatchCard.test.tsx` — real match fields, per-team innings, no invented score/date/provider, result text only when supplied, real status labels.
- `cricketUtils.test.ts` — tab mapping/sorting, phase labels, score/date formatting, format/date/series/venue/search filters, India word-boundary handling, URL round-trip and invalid input rejection, featured-match selection, status combination, failure messaging, verified standings, scorecard precedence, top returns.
- `cricketApi.test.ts` — status/limit queries, additive discovery query, competitions endpoint.
- `cricketProxyRoute.test.ts` — allow-list proxy incl. competitions and SSE header forwarding.
- `Header.test.ts`, homepage tests — navigation consistency.
- Backend: `CricketMatchFilterTest`, `CricketControllerTest` filter/competition/detail assertions, `CricketDataServiceTest` competition discovery without provider calls.

---

## 5. Remaining External Blockers

1. Highlightly Basic standings can return `401`; no standings are shown unless the backend returns a league ID and real rows.
2. Public-display licensing sign-off for provider data remains outstanding.
3. Detailed scorecard statistics depend on what the provider actually returns for a given match; gaps are disclosed rather than fabricated.

---

## 6. Scope Audit

- No changes to News Intelligence, Globe, Market Pulse or unrelated homepage behaviour.
- No production DB configuration change.
- Existing cricket APIs, migrations, scheduler, quota and SSE preserved.
- `services/api/pom.xml` retains the pre-existing PostgreSQL scope change and was not modified by this phase.
- No commit, push or deployment was performed.

**Awaiting explicit approval before commit/push/deploy.**

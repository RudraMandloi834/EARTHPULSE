# Phase 2 — Cricket Centre UI Implementation Report

**Date:** 2026-12-13
**Scope:** UI-only implementation of the dedicated Cricket Centre at `/sports/cricket` (frontend only).
**Executed:** route creation, hero with the licensed image, attribution, four tabs (Live / Upcoming / Results / Series), reusable match cards, match detail route (`/sports/cricket/[matchId]`), highlights placeholder, skeleton/empty/error/retry states, reduced-motion support, responsive layouts, component + route tests.
**Not executed:** Big Balls / Highlightly / CricAPI integration, any API key usage, production API calls, DB migrations, scheduler/SSE, homepage changes, LivePlatformWorkspace navigation changes, globe marker changes.
**Repo state:** no commits, no pushes, no deployments. Only new (untracked) files were added; no tracked file was modified.

---

## 1. Files created and modified

New files (all under `apps/web/src` unless noted):

Features / domain logic:
- `apps/web/src/features/sports/cricketTypes.ts` — domain types (CricketTabId, CricketMatch, CricketTeam, CricketScore, CricketInnings, CricketSeries, etc.)
- `apps/web/src/features/sports/cricketFixtures.ts` — demo (simulated) fixture data: 6 matches (2 live, 2 upcoming, 2 completed) + 4 series; every record is `isDemo: true`
- `apps/web/src/features/sports/cricketUtils.ts` — helpers: `getMatchTabId`, `findCricketMatch`, `getMatchesForTab`, `isDemoMatch`, `getMatchStatusLabel`, `formatMatchDateTime`, `DEMO_MATCHES`
- `apps/web/src/features/sports/cricketFixtures.test.ts`
- `apps/web/src/features/sports/cricketUtils.test.ts`

Components:
- `apps/web/src/components/sports/CricketCentre.tsx` (+ `CricketCentre.test.ts`)
- `apps/web/src/components/sports/MatchCard.tsx` (+ `MatchCard.test.ts`)
- `apps/web/src/components/sports/MatchDetail.tsx`
- `apps/web/src/components/sports/MatchDetail.test.ts`
- `apps/web/src/components/sports/HighlightsPlaceholder.tsx`
- `apps/web/src/components/sports/Skeleton.tsx` (exports `Skeleton` and `MatchDetailSkeleton`)

Routes:
- `apps/web/src/app/sports/cricket/page.tsx` (+ `page.test.ts`)
- `apps/web/src/app/sports/cricket/[matchId]/page.tsx` (+ `page.test.ts`)

Docs:
- `docs/PHASE2_CRICKET_CENTRE_UI_REPORT.md` (this report)

Modified files: none.

---

## 2. Screens and components implemented

### `/sports/cricket` (route → `CricketCentre`)
- Hero: licensed image `/assets/cricket-stadium-floodlights.jpg` (via `next/image`), gradient overlay, heading **"Cricket. Beyond the Score."**, demo notice, DEMO badge.
- Attribution strip: `"Barsapara Cricket Stadium match under floodlights" by Javs1233, Wikimedia Commons, CC BY-SA 4.0.`
- Tab navigation (accessible `tablist`/`tab` with `aria-selected`): **Live**, **Upcoming**, **Results**, **Series** (state kept in `CricketCentre`; tab state is client-side).
- Content per tab:
  - Live/Upcoming/Results → lists of `MatchCard`s (responsive grid: 1 column on mobile, 2 on `lg`).
  - Series → series cards (name, format, match count, status).
- Highlights placeholder section: heading "Highlights" with "Videos will appear here when available."
- Empty state (`EmptyState`) when a tab has no matches.

### `MatchCard` (reusable)
- Team names with placeholder logo circles (team short name + team color), "vs", match status badge (LIVE / Upcoming / Result), DEMO badge, format, series, venue, scheduled date/time, score line (`12.3 overs · 210/4` + result when available), explicit "Score not available" otherwise, "View match" link to `/sports/cricket/<id>`.

### Match detail route `/sports/cricket/[matchId]` (→ `MatchDetail`)
- Simulated loading skeleton (`MatchDetailSkeleton`, ~350 ms) while the demo match resolves; "Retry" affordance on the not-found state.
- Match header (headline, status, DEMO badge) with Format / Series / Venue / Scheduled.
- Score summary (Overs / Total / Wickets / Result) or explicit "Score not available."
- Innings sections (one per innings) with Batting table (Player, Runs, Balls, Strike rate) and Bowling table (Player, Overs, Maidens, Runs, Wickets).
- Explicit unavailable state: "Scorecard data not available for this match." when a match has no innings.
- Match information section (Match ID, Format, Series, Venue, Scheduled, Status, Data: DEMO).
- Back link to `/sports/cricket`.

---

## 3. Responsive/mobile behavior
- Match cards: `grid-cols-1 gap-4 lg:grid-cols-2`.
- Tab bar: horizontal scroll on small screens (`overflow-x-auto`).
- Meta grid: 2 columns on mobile, 4 on `sm+`.
- Innings/batting/bowling tables: `overflow-x-auto` with `w-full` so they scroll instead of breaking the layout.
- Touch-friendly targets: `min-h-[44px]` on tab buttons, "View match" and "Retry" buttons.
- Reduced motion: global `prefers-reduced-motion` handling in `globals.css` plus `motion-reduce:transition-none` on transition-bearing elements.

---

## 4. Tests, lint, TypeScript and build results
- New tests: 34 (7 files: fixtures 7, utils 6, CricketCentre 7, MatchCard 5, MatchDetail 6, cricket route page 1, matchId route page 2). All pass.
- Full frontend suite: **55 files, 528 tests passed** (494 pre-existing + 34 new).
- Lint (`next lint`): **No ESLint warnings or errors**.
- TypeScript: `npx tsc --noEmit` reports **0 errors in the new files**; **136 pre-existing errors** in other (pre-existing) test files — not introduced by this phase.
- Production build (`npm run build`): **succeeded**; new routes listed: `/sports/cricket` (static, 9.53 kB) and `/sports/cricket/[matchId]` (dynamic, 3.91 kB).

## 5. Known limitations
- All cricket data is demo/simulated fixtures; every record is explicitly `isDemo: true` and the UI shows DEMO badges/notice. No live provider integration (per strict boundaries).
- The match detail shows a skeleton for ~350 ms (simulated loading of the static demo dataset).
- Live matches have partial/no score data, so "Score not available." / "Scorecard data not available…" states are shown where data is unsupported.
- No OCR/visual inspection was possible in the audit environment, so image content claims (e.g., "at night") are documented as inferred.

## 6. Confirmations
- No API, backend, database, homepage or navigation integration was performed (no new API routes, no provider calls, no schema changes; homepage and LivePlatformWorkspace navigation untouched).
- No commit, push or deployment occurred.

## 7. Out of scope / next steps
Per instructions, Phase 2 stopped here; Phase 3A requires explicit approval.

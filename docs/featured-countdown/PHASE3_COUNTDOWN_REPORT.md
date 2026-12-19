# Phase 3 — Featured Cricket Countdown Frontend Integration Report

**Status: complete, uncommitted, awaiting review.**
Integrates the Phase 2 endpoint (`GET /api/v1/cricket/matches/featured`) into the homepage countdown.

---

## 1. Files changed

| File | Change |
|---|---|
| `apps/web/src/features/sports/cricketTypes.ts` | Added `CricketFeaturedLifecycle`, `CricketFeaturedTeamRef`, `CricketFeaturedRanking`, `CricketFeaturedMatch` mirroring the Phase 2 DTOs. |
| `apps/web/src/features/sports/cricketApi.ts` | Added typed `fetchFeaturedCricketMatch()` (same-origin `/api/v1/cricket/matches/featured`, 20 s client TTL). Fixed envelope validation to accept backend `availability="EMPTY"` responses (backend `CricketResponse` is `@JsonInclude(NON_NULL)`, so `data` is omitted for EMPTY and was previously rejected as `INVALID_RESPONSE`). |
| `apps/web/src/features/sports/cricketFeatured.ts` | Added `isValidFeaturedPayload`, `isTerminalFeaturedStatus`, `resolveFeaturedViewState` (pure lifecycle/presentation resolver) alongside the existing countdown/timezone helpers. |
| `apps/web/src/components/home/FeaturedCricketCountdown.tsx` | Rewritten to consume the featured endpoint and backend lifecycle instead of the old SCHEDULED-pool client-side selection. |
| `apps/web/src/features/sports/cricketPhase3FeaturedCountdown.test.tsx` | New 17-test suite for parsing, states, countdown, lifecycle, freshness, wiring. |
| `docs/featured-countdown/PHASE3_COUNTDOWN_REPORT.md` | This report. |

Unchanged: `CinematicHomepage.tsx` (placement already present from earlier work), `SportsPulseStrip.tsx`, Cricket Centre pages, backend, database, migrations.

---

## 2. API integration and response handling

- All browser traffic stays on the same-origin proxy `/api/v1/cricket/matches/featured` → Spring Boot; no provider SDKs, keys, or direct Big Balls/Highlightly calls in the browser. The existing proxy allow-list already permits `/matches/featured`, so no proxy change was needed.
- The component makes **one** request per load, with a 20 s client cache matching the backend soft cache. No per-second requests.
- Response states:
  - **AVAILABLE** → render the typed fixture.
  - **EMPTY** (data omitted) → compact “Next Big Match / Cricket Centre” entry point; no fixture invented.
  - **UNAVAILABLE** (or 503/network) → non-alarming “Upcoming countdown is temporarily unavailable” with **Retry** + Cricket Centre link.
  - **Stale** (`stale` / `dataFreshness=STALE`) → payload retained, “Stale” badge shown; verified data is never discarded.
  - **Degraded** (`degraded=true`) → payload retained; freshness badge reflects source coverage.
  - **Malformed payload** (missing match id, bad/missing `scheduledAtUtc`, unknown lifecycle, missing ranking) → never partially rendered; falls back to the empty state.
- Network failures use **bounded exponential backoff** (3 s → 8 s → 20 s → 30 s, max 4 retries, then stop). Manual **Retry** resets the counter. No aggressive polling.
- Retained-snapshot rule: if a later refresh fails, the last verified fixture is shown for at most 5 minutes, explicitly marked stale, then dropped.

---

## 3. Countdown and lifecycle behaviour

- Source of truth is the backend `scheduledAtUtc` (offset zero). The countdown computes days/hours/minutes/seconds from `target − now`; the clock is local state updated once per second, with no network traffic.
- **Visibility/focus recovery**: `visibilitychange` and `focus` immediately resync the clock; ticking pauses while the tab is hidden.
- **Hydration safety**: the initial render is a loading shell (identical on server and client); the clock only renders after mount/fetch. Browser run showed zero hydration warnings.
- **Lifecycle authority**:
  - `LIVE_NOW` → “Live now” chip + “Verified live” panel; no countdown and no locally implied score.
  - `STARTING_SOON` → countdown + “Starting soon” chip.
  - `UPCOMING` → countdown + “Upcoming” chip.
  - `AWAITING_CONFIRMATION` → “Awaiting confirmation” panel/message.
  - Countdown reaching zero → “Awaiting live confirmation” message; **never** flips to live locally. One bounded 3.5 s confirmation refresh may fire once per match.
  - Terminal payloads (`COMPLETED`, `POSTPONED`, `CANCELLED`, `ABANDONED`, `NO_RESULT`) are defensively hidden (“The featured fixture has ended…”) and trigger one refresh.
- **Display details**: team names, monograms and safe hex team colors; format; series name; venue; editorial `ranking.explanation`; scheduled date/time in IST (`Sat, 19 Dec, 14:00 IST` from `2026-12-19T08:30:00Z`).
- **Accessibility/reduced motion**: semantic `<section>` labels, `role="timer"` with a descriptive `aria-label` and `aria-live="off"`; interactive elements have `focus-visible` rings and `motion-reduce:transition-none`; no continuous animations.

---

## 4. Homepage placement and responsive behaviour

Order preserved exactly: **Top Stories (Global Pulse Spotlight) → Featured Cricket Countdown → Sports Pulse → Launch Live Platform CTA**.

- Sports Pulse receives `excludeMatchId` from the countdown callback, so the featured fixture is never duplicated there.
- Card is single-column, uses `min-w-0`, truncation and `flex-wrap`; mobile 390 px and desktop 1440 px both report `scrollWidth === innerWidth` (no horizontal overflow).
- Existing CTA and Sports Pulse remain present and visible at both sizes.

---

## 5. Tests and exact results

| Check | Result |
|---|---|
| `cricketPhase3FeaturedCountdown.test.tsx` | **17 passed** (parsing AVAILABLE/EMPTY/UNAVAILABLE/503; malformed payloads; client cache; countdown arithmetic; IST conversion; zero→awaiting; backend awaiting; verified LIVE; terminal hiding; stale/degraded; visibility/focus wiring; no per-second fetch; SSR shell; Sports Pulse dedupe) |
| Related suites (`cricketPhase2`, `cricketApi`, `CinematicHomepage`) | 24 passed |
| **Full frontend suite (`vitest run`)** | **677 passed / 71 files, 0 failed** |
| `npm run lint` (`next lint`) | **No ESLint warnings or errors** |
| `npx tsc --noEmit` | No errors in changed files (pre-existing unrelated errors remain in `smoke.test.ts` / `newsRoutes.test.ts`, untouched) |
| `npm run build` | **Succeeded** (all routes built, homepage `/` 27.1 kB / 153 kB first load) |

Note: the first build attempt failed while collecting data for the unrelated tracked route `/api/v1/backend/[...path]` due to a stale `.next` cache; after moving `.next` aside the clean build succeeded. No source change was needed.

---

## 6. Browser verification

Run against the production build (`next start`, port 3100) with a **local read-only stub** as `BACKEND_API_URL` (port 8099) returning a real fixture read from the development database (Sri Lanka vs India ODI, Narendra Modi Stadium, 2026-12-19T08:30Z). The real cricket backend was **not** contacted by any verification request.

| Check | Desktop 1440×900 | Mobile 390×844 |
|---|---|---|
| Countdown ticks each second | 43:11 → 43:10 | 43:02 → 43:01 |
| Horizontal overflow | none (1440 = 1440) | none (390 = 390) |
| Section order | Featured < Sports Pulse < CTA | same |
| CTA visible | yes | yes |
| Sports Pulse present | yes | yes |
| Featured requests during run | **1** | **1** |
| IST schedule | `Sat, 19 Dec, 14:00 IST` | same |

Additional state checks (request interception, mobile viewport): EMPTY renders `featured-countdown-empty` with Cricket Centre link; UNAVAILABLE renders `featured-countdown-unavailable` with Retry + link; zero-countdown → “Awaiting confirmation”; backend `AWAITING_CONFIRMATION` → same; `LIVE_NOW` → “Live now”; all with no overflow. Console: **no hydration warnings and no page errors** on a clean run.

Screenshots: `/tmp/opencode/home-desktop.png`, `home-mobile.png`, `home-empty.png`, `home-unavailable.png`.

---

## 7. Limitations

1. The backend was live during part of the session (externally started at 13:27, not by this phase); verification deliberately used the local stub, so the real endpoint’s current payload was not exercised end-to-end in the browser. Parsing/rendering of the real envelope shape is covered by unit tests.
2. T3/T4 tiers remain backend-inactive (no verified stage metadata); the UI displays whatever tier/explanation the backend sends.
3. `seriesId` is null for most BigBalls rows; the card shows `seriesName` and omits ids.
4. After the bounded retry window expires, recovery requires the user’s Retry button or a page reload (by design: no background polling).
5. Countdown accuracy depends on the client clock; the backend UTC instant remains the absolute truth.

---

## 8. Provider quota confirmation

- No Big Balls or Highlightly request was made from the browser, the frontend build, or any test. All cricket traffic is same-origin proxy traffic, and the browser verification pointed the proxy at a local stub.
- The real backend process was not started, restarted, or configured by this phase.

## 9. Change-scope confirmation

- No backend source, database schema, or migration changes.
- No commits, pushes, or deployments.
- No changes to Cricket Centre tabs, match details, or Sports Pulse ranking.
- No fabricated fixtures: empty/unavailable states render explicit messages only.

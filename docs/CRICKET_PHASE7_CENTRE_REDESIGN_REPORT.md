# Phase 7 — Cricket Centre Premium Redesign + Scroll/Loading Fix

## Scope

Redesign the Earthpulse Cricket Centre into a premium, cricket-only centre and
fix the broken document scrolling. No backend, provider, credential, quota,
scheduler, SSE integration, database or migration changes.

The MatchCard null-safety hardening from the runtime crash fix is retained:
`MatchCard` and the cricket utilities now tolerate provider payloads that omit
team names, abbreviations, headlines or score arrays. No data is invented.

## 1. Document scrolling and page-level containers

- `apps/web/src/styles/globals.css`: `html` / `body` no longer have
  `overflow: hidden; height: 100%`. Vertical scrolling is restored; horizontal
  overflow is suppressed on `html` / `body` so mobile pages do not scroll
  sideways.
- Added `.ep-viewport-workspace` for workspace-owned viewports (the homepage
  and Live Platform keep their own fixed viewports and internal scrolling).
- Added reduced-motion-safe motion utilities: `.ep-live-dot`, `.ep-score-flash`,
  `.ep-hero-drift`, `.ep-safe-top`, `.ep-safe-bottom`.

Files: `apps/web/src/styles/globals.css`.

## 2. Compact hero and shell

- New `apps/web/src/components/sports/SportsHeader.tsx`: a compact sports
  header with Earthpulse Sports identity and a link to the Live Platform.
  It deliberately avoids the location search, globe controls and client state
  so the page shell paints immediately.
- New hero in `CricketCentre.tsx`:
  - Stadium imagery from responsive WebP derivatives
    (`cricket-stadium-floodlights-1920.webp` / `-960.webp` / `-480.webp`,
    in `apps/web/public/assets/`).
  - Cinematic gradient overlay, subtle drifting image motion
    (`.ep-hero-drift`), compact height driven by content (no fixed height,
    no `100vh` / `100svh` constraint).
  - Earthpulse Sports identity, refined typography, strong heading
    ("Cricket, in real time."), short honest description.
  - Compact live / fixtures / results / competitions counters.
  - No image attribution or image source is rendered in the UI; attribution
    is preserved in `docs/CRICKET_STADIUM_ASSET.md`.
- Match detail pages now also use `SportsHeader` for a consistent shell.

Files: `src/components/sports/CricketCentre.tsx`, `src/components/sports/SportsHeader.tsx`,
`src/components/sports/MatchDetail.tsx`, `src/styles/globals.css`,
`apps/web/public/assets/cricket-stadium-floodlights-{1920,960,480}.webp`,
`docs/CRICKET_STADIUM_ASSET.md`.

## 3. Match discovery hierarchy

The Cricket Centre now renders, in order: compact sports header → compact hero
→ cricket-only section tabs (Overview, Live, Upcoming, Results,
Competitions) → discovery filters → Featured live match → All live matches →
Upcoming fixtures → Recent results → Competitions & series → highlights.

Tabs are sticky under the hero, horizontally scrollable on small screens
(`overflow-x-auto`, no nested scrollbars), with `min-h-[42px]` touch targets.

Filters: existing cricket filters are preserved (search, format,
competition/series, venue, date range, India quick filter) plus URL
persistence. On mobile the filter fields form an expandable panel (toggled by
a `Filters` button, `aria-expanded`/`aria-controls`); on desktop
(`lg:` and up) the fields are always visible. The panel auto-expands when a
URL-restored filter is present. Active filters show removable chips.

Match grids: 1 column on mobile, 2 on tablet (`md:grid-cols-2`), 3 on large
(`xl:grid-cols-3`). No fixed card heights; cards grow with content.

Files: `src/components/sports/CricketCentre.tsx`.

## 4. Premium match cards

- `src/components/sports/MatchCard.tsx` was redesigned: premium glass surface,
  hover elevation, status pill with live pulse, team identity marks (real
  names/abbreviations only), per-team innings scores where supplied,
  aggregate score with overs, result text only when supplied, venue, series
  fallback "Cricket", date/time, and a "Match centre" link.
- Genuine score changes (SSE/poll) briefly apply `.ep-score-flash`.
- Cards are memoized so an SSE update for one match does not re-render all
  others.
- Null-safety: missing team names/abbreviations/headlines, missing
  `teams`/`innings` arrays and malformed score values are handled honestly
  (no invented teams, scores or "null" text).

Files: `src/components/sports/MatchCard.tsx`,
`src/components/sports/MatchCard.test.tsx`,
`src/features/sports/cricketUtils.ts`,
`src/features/sports/cricketUtils.test.ts`.

## 5. Match detail page

- Consistent `SportsHeader` shell, responsive container width.
- Premium match header (eyebrow, series, title, phase badge, large score,
  result, format, date/time, venue).
- Match centre tabs (Overview, Scorecard, Match information) with a sticky
  tab bar; scorecard/player tables use horizontal scrolling inside their
  table container only (`min-w-[640px]` / `min-w-[600px]` on the
  batting/bowling tables) so columns are not crushed on mobile.
- Scorecard and player statistics that the connected data does not supply are
  shown as honest unavailable messages.

Files: `src/components/sports/MatchDetail.tsx`.

## 6. Ultra-fast initial loading and caching

- Progressive loading: each of the four collections (live, scheduled
  fixtures, completed results, competitions) updates its own bucket as soon
  as its request resolves, so live matches paint without waiting for the
  other three. Requests are still started together (no artificial delay),
  deduplicated in flight and cached by the existing API client (15 s TTL).
- No provider calls were added; no provider polling increased.
- Last-known-good snapshot: `src/features/sports/cricketSnapshot.ts`
  persists the latest verified collections to sessionStorage (debounced)
  and restores them on the next visit, with live data only restored for a
  60 s window. The restore is always revalidated in the background and is
  marked with a "Revalidating cached data" indicator.
- Section-level skeletons render for collections that are still pending;
  global skeleton only before any data exists.
- Skeleton definitions were redesigned (`src/components/sports/Skeleton.tsx`).

Files: `src/components/sports/CricketCentre.tsx`, `src/features/sports/cricketSnapshot.ts`,
`src/features/sports/cricketApi.ts`. Snapshot behaviour (round-trip, corruption,
expiry, live freshness window, malformed matches) is covered by
`src/features/sports/cricketSnapshot.test.ts` (4 tests).

## 7. Verification

Frontend (apps/web):

- `npx vitest run src/components/sports src/features/sports`: **83 passed / 7 files**.
- Full frontend suite (`npm test`): **592 passed / 59 files**.
- `npm run lint`: **No ESLint warnings or errors**.
- `npm run build`: **Compiled successfully**; `/sports/cricket` and
  `/sports/cricket/[matchId]` built.
- `npx tsc --noEmit`: only pre-existing errors in unrelated files; 0 errors in
  cricket/sports files.

Measured (this environment, no browser available for LCP/FCP/CLS):

- Production shell (`next start`, `curl` on 127.0.0.1:3100):
  - `GET /sports/cricket`: TTFB ≈ 77 ms, total ≈ 77 ms, HTML ≈ 32 KB.
  - `GET /sports/cricket/match-1`: TTFB ≈ 52 ms (dynamic page).
- Build route sizes:
  - `/sports/cricket`: 13.9 kB route JS (128 kB total with shared).
  - `/sports/cricket/[matchId]`: 4.86 kB route JS (118 kB total with shared).
  - Shared first-load JS: 88.8 kB.
- Browser-measured LCP / FCP / CLS could not be captured in this environment
  (no Chromium/Playwright available); no synthetic values are reported.
- The listed desktop (1920×1080, 1600×900, 1440×900, 1366×768, 1280×720)
  and mobile (360×800, 375×812, 390×844, 412×915, 430×932) viewport matrix
  could not be executed here for the same reason.

Backend: unchanged. Backend cricket suite passed in the previous phase
(149 tests, 0 failures, 0 errors, 2 skipped).

## 8. Honest limitations

- Highlightly Basic standings returns 401 locally; standings remain
  user-triggered and honest.
- Public-display licensing sign-off for the stadium asset remains external.
- Detailed scorecard / player statistics and unsupported dimensions
  (extras, fall of wickets, partnerships, officials, playing XI,
  ball-by-ball commentary, country classification, domestic/franchise) are
  only shown when the connected data supplies them.

## 9. Uncommitted

No commit, push or deployment was performed.

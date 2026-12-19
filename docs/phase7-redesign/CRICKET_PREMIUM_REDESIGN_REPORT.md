# EARTHPULSE Cricket — Premium Sports Experience Redesign

Local-only delivery report. No commits, pushes, deployments, provider quota changes or DB migrations were made.

## 1. Scope

Frontend-only redesign of:

- Cricket Centre (`/sports/cricket`)
- Match Centre (`/sports/cricket/[matchId]`)
- Match cards, series cards, highlights, shared cricket shells

Backend services, provider integrations, API contracts, Flyway migrations, SSE/deduplication/background refresh, India category logic, overdue handling and Next.js proxy routes were not modified.

## 2. Files changed

Rewritten or materially redesigned:

- `apps/web/src/components/sports/CricketCentre.tsx`
- `apps/web/src/components/sports/MatchDetail.tsx`
- `apps/web/src/components/sports/MatchCard.tsx`
- `apps/web/src/components/sports/HighlightsPlaceholder.tsx`
- `apps/web/src/components/sports/Skeleton.tsx`
- `apps/web/src/components/sports/SportsHeader.tsx`
- `apps/web/src/components/sports/CricketMatchParts.tsx` (new shared status pill / team monogram)
- `apps/web/src/components/sports/CricketImageBackground.tsx` (priority, wide-image and `sizes` support)
- `apps/web/src/features/sports/cricketImages.ts` (cinematic wide image subset)
- `apps/web/src/features/sports/cricketUtils.ts` (primary-format selection, per-team score display, safe team helpers)

Tests updated to the new structure while preserving behavioural coverage:

- `apps/web/src/components/sports/CricketCentre.test.tsx`
- `apps/web/src/components/sports/MatchDetail.test.tsx`
- `apps/web/src/features/sports/cricketPhase6E2EJourneys.test.ts`

No backend, migration, proxy, `cricketApi.ts`, `cricketSnapshot.ts`, `cricketSse.ts` or `useCricketEvents.ts` changes.

## 3. New visual structure

### Cricket Centre

- Cinematic hero: “Cricket. Beyond the Score.” with licensed stadium photography, navy/midnight gradients, subtle cyan accents and a featured live-or-next-up fixture panel.
- Exactly three primary controls: **Live**, **Upcoming**, **Results**, with live counts. Competitions are a secondary link/section.
- Essential filter row: India toggle, All/Test/ODI/T20, date preset, **More filters** drawer (search, competition, venue, state, custom date range, India sub-categories). Active filters render as removable chips.
- Editorial sections in order: In play → Upcoming fixtures → **Awaiting provider update** (separate amber block, never treated as ordinary upcoming) → Recent results → Featured series & tournaments → Latest highlights.
- The featured match is removed from the adjacent section lists, preventing duplicate adjacent cards.
- Match cards: team monograms, provider-supplied scores/overs, format + competition, verified status, date/venue, single “Match centre” action, honest empty/overdue/scorecard-unavailable states.
- Series cards: licensed competition image, name, provider format/season, verified match counts, lazy verified standings only.

### Match Centre

One continuous vertically scrolling page. No tab switching.

Section order: **Summary → Full scorecard → Batting → Bowling → Innings → Extras/FOW/partnerships → Players → Match information → Related series → Highlights**.

- Cinematic hero with match identity, status, team scores, result, date/venue and live-update indicator.
- Desktop sticky anchor navigation; horizontally scrollable anchors on mobile.
- Batting/bowling tables keep full provider fields with `—` for missing values.
- Players are rendered as plain verified-name chips only; no links are fabricated for player pages.
- Series section links to the Cricket Centre filtered by the supplied competition name. No standings are inferred.
- Unavailable scorecards, commentary, playing XIs and extras remain explicit honest states.

## 4. Imagery

Existing licensed assets only; no new images were downloaded.

- Source: Wikimedia Commons photographs already in `apps/web/public/assets/cricket/`.
- 10 stadium bases, each with 480 / 960 / 1920 WebP renditions plus an original JPEG.
- Per-image author, licence and source URL are recorded in `apps/web/public/assets/cricket/image-manifest.json`.
- Licences: CC BY-SA 4.0 (9 images), CC BY-SA 3.0 (1 image).
- Hero surfaces use a wide-image subset (stadium/floodlight photographs) to avoid stretching 4:3 images across a 21:9 hero.
- `next/image` handles responsive `srcset`, quality, lazy loading below the fold and `priority`/`fetchpriority="high"` for the hero only.
- Remote highlight thumbnails are rendered only over safe http(s) URLs and hide themselves on failure.

## 5. Preserved API and data behaviour

- `fetchCricketLive`, `fetchCricketMatches`, `fetchCricketMatchQuery`, `fetchCricketCompetitions`, `fetchCricketMatch`, `fetchCricketScorecard`, `fetchCricketStandings`, `fetchCricketHighlights` unchanged.
- Existing caching, request cancellation, deduplication, StrictMode-safe sequencing and server-side filters/pagination retained.
- T20 selection expands to all provider twenty-over formats (`T20`, `T20I`, `Domestic T20`, `The Hundred`, `T10`) so T20Is are not lost.
- URL filter persistence retained (`format`, date, India, series, state, `tab`).
- SSE subscription, reconnect, fallback polling bounds and snapshot revalidation retained.
- Overdue fixtures still fetched via `excludeOverdue` / `overdueOnly` and displayed in a separate “Status unconfirmed” block.
- Failed collections keep their last-known-good data.
- No provider IDs, keys or internal identifiers are exposed in the UI.

## 6. Screenshots

Before: `docs/phase7-redesign/before/`

- `home-desktop.png`
- `home-mobile.png`
- `match-desktop.png`
- `match-mobile.png`

After: `docs/phase7-redesign/after/`

- `home-desktop.png`
- `home-mobile.png`
- `home-mobile-hero.png`
- `home-live-cards.png`
- `home-upcoming-cards.png`
- `home-results-cards.png`
- `home-series.png`
- `home-highlights.png`
- `home-filters-drawer.png`
- `match-desktop.png`
- `match-mobile.png`
- `match-scorecard-desktop.png`
- `match-scorecard-mobile.png`
- `match-players-desktop.png`

Screenshots were captured from the production build served locally (`next start`) against the local Spring Boot API.

## 7. Verification results

### Automated

- Cricket Vitest suites: **12 files, 120 tests passed**.
- Full frontend Vitest suite: **64 files, 629 tests passed**.
- ESLint (all changed files): **no warnings or errors**.
- TypeScript: **136 pre-existing project errors, 0 in cricket/redesign files** (unchanged baseline).
- Production build: **successful**.

Build sizes:

| Route | Page size | First Load JS |
|---|---|---|
| `/` | 24.4 kB | 144 kB |
| `/sports/cricket` | 15.4 kB | 141 kB |
| `/sports/cricket/[matchId]` | 9.14 kB | 135 kB |

### Browser (Chromium, production build)

- Desktop 1440×900 and mobile 390×844.
- Horizontal overflow: **0 px** on both Cricket Centre and Match Centre.
- Broken images: **0**.
- Console errors / failed requests: **0** with local backend configured.
- Duplicate DOM ids / test ids: **0**.
- Hero image: `fetchpriority="high"`, `sizes="100vw"`, responsive WebP `srcset`.
- Match Centre anchors resolve to all nine sections and scroll below the sticky nav (~96 px offset).
- Manual refresh triggers the five cricket collections plus the SSE stream.
- Format T20 filter issues server queries for T20/T20I/Domestic T20/The Hundred/T10 and persists in the URL.
- India toggle issues `indiaOnly=true` queries and updates `aria-pressed`.
- More Filters opens from a clean state and reveals search/competition/venue/state/date fields.
- Homepage Sports Pulse still renders; homepage tests remain green.

### Production local note

The existing production proxy defaults to the deployed Render backend when `BACKEND_API_URL` is unset. Local production smoke testing was therefore run with `BACKEND_API_URL=http://127.0.0.1:8080/api/v1`. This is existing configuration behaviour, not a redesign change.

## 8. Remaining limitations

- Highlightly Basic standings still return provider 401; the UI only shows standings when verified rows are returned.
- Some provider scorecards expose team labels as “Innings 1 / Innings 2” rather than team names; these are shown exactly as supplied.
- Confirmed playing XIs, ball-by-ball commentary, officials and complete extras/FOW/partnerships remain unavailable from the connected plans.
- No canonical team crests exist in provider data; monograms are derived from supplied names/short names/colours, not invented logos.
- Highlight thumbnails are remote provider URLs and may disappear if the provider removes them.
- A few provider scorecards are still PENDING/UNAVAILABLE; the Match Centre shows honest placeholders instead of synthetic figures.

## 9. Git status / diff summary

All work remains uncommitted and unpushed.

- Modified (pre-existing user changes preserved): `CinematicHomepage.tsx`, `CinematicHomepage.test.ts`, `Header.tsx`, `globals.css`, `vitest.config.ts`, `services/api/pom.xml`, `application.yml`, test `application.properties`.
- Untracked: cricket frontend components/features/routes, cricket backend module, migrations V15–V19, sports assets and documentation.
- Report and screenshots: `docs/phase7-redesign/`.
- No commits, pushes, deployments, migrations, provider quota changes or destructive repository operations were performed.

**Status: redesign complete, stopped for review.**

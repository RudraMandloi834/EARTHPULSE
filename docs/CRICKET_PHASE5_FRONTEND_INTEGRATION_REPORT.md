# Cricket Phase 5 — Frontend API Integration Report

**Status:** implementation and verification complete. **No commit, push, deployment, or production migration was performed.** Awaiting explicit approval before Phase 6 or deployment.

**Date:** 14 December 2026

---

## 1. Objective and outcome

Phase 5 connects the existing Phase 2 Cricket Centre UI to the Phase 3B/4 Spring Boot cricket API through the same-origin Next.js proxy. Demo fixtures were removed from every production cricket path.

Delivered:

- Real backend contracts and a typed same-origin API client.
- Live, Upcoming, Results and Series tabs backed by actual endpoints.
- Match detail and scorecard rendering from real backend DTOs.
- SSE live updates with deduplication, `Last-Event-ID` replay, bounded reconnect and bounded polling fallback.
- Homepage Sports Pulse below Top Stories and above the Launch CTA.
- Desktop and mobile navigation entry points.
- Honest loading, empty, stale, degraded, provider-failure, 404, scorecard-unavailable and SSE-disconnected states.
- Tests, lint, type-check comparison and production build.

---

## 2. Frontend files

### Created

| File | Purpose |
|---|---|
| `apps/web/src/features/sports/cricketTypes.ts` | Contracts mirroring backend `CricketResponse`, `CricketMatch`, `CricketMatchDetail`, `CricketScorecard`, `CricketSeries`, `CricketStanding`, player, highlight and SSE payloads. |
| `apps/web/src/features/sports/cricketApi.ts` | Same-origin typed client, bounded TTL cache, in-flight dedupe, abort handling, structured error mapping. |
| `apps/web/src/features/sports/cricketSse.ts` | Pure SSE parsing, dedupe, reconnect backoff, bucket reconciliation and URL helpers. |
| `apps/web/src/features/sports/useCricketEvents.ts` | One browser `EventSource` lifecycle per mounted view with bounded retry and cleanup. |
| `apps/web/src/features/sports/cricketUtils.ts` | Tab selectors, chronological sorting, honest labels/formatters, scorecard/standings validation, combined data status. |
| `apps/web/src/features/sports/cricketConstants.ts` | Four tab definitions, paths and honest unavailable copy. |
| `apps/web/src/features/sports/cricketTestData.ts` | Clearly marked test-only fixtures; never imported by production code. |
| `apps/web/src/lib/server/cricketProxy.ts` | Validated cricket path allow-list and backend URL builder. |
| `apps/web/src/app/api/v1/cricket/[...path]/route.ts` | Dedicated streaming proxy, including SSE. |
| `apps/web/src/components/sports/Skeleton.tsx` | Match grid, match detail and Sports Pulse skeletons. |
| `apps/web/src/components/home/SportsPulseStrip.tsx` | Compact real-data homepage cricket pulse. |
| `apps/web/src/components/layout/Header.test.ts` | Desktop/mobile navigation assertions. |
| `apps/web/src/app/api/v1/cricket/cricketProxyRoute.test.ts` | Proxy allow-list, SSE headers, replay header and failure tests. |

### Rewritten for real data

| File | Change |
|---|---|
| `apps/web/src/components/sports/CricketCentre.tsx` | Four real tabs, loading/empty/error/stale/partial-failure states, SSE updates, bounded fallback, lazy standings, highlights. |
| `apps/web/src/components/sports/MatchCard.tsx` | Real match/status/score/provider fields, honest missing-field copy, memoized per match. |
| `apps/web/src/components/sports/MatchDetail.tsx` | Real match detail, scorecard endpoint, actual batting/bowling tables, 404 retry, scorecard-unavailable state. |
| `apps/web/src/components/sports/HighlightsPlaceholder.tsx` | Real `/highlights` data, safe http(s) embed links only, no demo videos. |
| `apps/web/src/app/sports/cricket/page.tsx` | Renders the real-data `CricketCentre`. |
| `apps/web/src/app/sports/cricket/[matchId]/page.tsx` | Passes only the route `matchId`; no fixture lookup. |
| `apps/web/src/features/sports/cricketUtils.test.ts` | Selector, formatter, standings, scorecard and status tests. |
| `apps/web/src/components/sports/CricketCentre.test.tsx` | Real render plus API/SSE/state integration assertions. |
| `apps/web/src/components/sports/MatchCard.test.tsx` | Server-rendered real-data and missing-field assertions. |
| `apps/web/src/components/sports/MatchDetail.test.tsx` | Loading, endpoint, scorecard and error-state assertions. |
| `apps/web/src/app/sports/cricket/page.test.ts` | Real Cricket Centre route test. |
| `apps/web/src/app/sports/cricket/[matchId]/page.test.ts` | Removed `findCricketMatch` expectation. |

### Removed

- `apps/web/src/features/sports/cricketFixtures.ts`
- `apps/web/src/features/sports/cricketFixtures.test.ts`
- Demo-only assertions in the old cricket component tests.

No production file imports a cricket fixture, `DEMO` match, team or score.

### Small integration changes

| File | Change |
|---|---|
| `apps/web/src/components/home/CinematicHomepage.tsx` | Inserts `SportsPulseStrip` after `GlobalPulseSpotlight` and before `launch-live-platform-btn`. |
| `apps/web/src/components/home/CinematicHomepage.test.ts` | Asserts exact placement and real-data-only Sports Pulse behaviour. |
| `apps/web/src/components/layout/Header.tsx` | Desktop Cricket link beside Global News; Cricket Centre entry inside the existing overflow menu; active-route state. |
| `apps/web/vitest.config.ts` | Test-only automatic JSX transform, enabling `react-dom/server` component assertions without changing app configuration. |

---

## 3. Backend endpoints connected

All browser calls are same-origin under `/api/v1/cricket/*`.

| UI use | Frontend call | Spring Boot endpoint |
|---|---|---|
| Live tab / homepage live selection | `fetchCricketLive(50)` | `GET /api/v1/cricket/live?limit=50` |
| Upcoming tab | `fetchCricketMatches("SCHEDULED", 50)` | `GET /api/v1/cricket/matches?status=SCHEDULED&limit=50` |
| Results tab | `fetchCricketMatches("COMPLETED", 50)` | `GET /api/v1/cricket/matches?status=COMPLETED&limit=50` |
| Match detail | `fetchCricketMatch(id)` | `GET /api/v1/cricket/matches/{id}` |
| Scorecard | `fetchCricketScorecard(id)` | `GET /api/v1/cricket/matches/{id}/scorecard` |
| Series tab | `fetchCricketSeries(50)` | `GET /api/v1/cricket/series?limit=50` |
| Lazy standings | `fetchCricketStandings(leagueId, season)` | `GET /api/v1/cricket/standings?leagueId=...&season=...` |
| Highlights | `fetchCricketHighlights(12)` | `GET /api/v1/cricket/highlights?limit=12` |
| Live updates | browser `EventSource` | `GET /api/v1/cricket/events` (SSE) |
| Player API ready, no UI entry | `fetchCricketPlayer(id, provider)` | `GET /api/v1/cricket/players/{id}?provider=...` |

`/players/{id}` is implemented in the client but has no Phase 5 product surface, so no player page was invented.

### Proxy behaviour

`apps/web/src/app/api/v1/cricket/[...path]/route.ts` is deliberately separate from the shared news/events proxy:

- Only `matches`, `live`, `series`, `standings`, `players`, `highlights`, `events` roots pass.
- Every segment is checked for empty, `.`, `..`, slash, backslash and control characters; maximum depth is 3. Traversal cannot escape `/cricket`.
- Upstream base is `BACKEND_API_URL` (already ending in `/api/v1`) plus `/cricket`.
- Response bodies are streamed, not converted to text, so SSE remains a stream.
- SSE responses set `Cache-Control: no-cache, no-transform`, `X-Accel-Buffering: no` and `Connection: keep-alive`.
- `Last-Event-ID` is forwarded as a header. A `lastEventId` query fallback is also supported because browser `EventSource` cannot set custom headers.
- Client abort aborts the upstream request.
- Failures return a sanitized 502; provider keys never reach the browser.

---

## 4. Tab behaviour

- **Live** — `/live`; sorted chronologically; one memoized card per real match.
- **Upcoming** — `/matches?status=SCHEDULED`; chronological order.
- **Results** — `/matches?status=COMPLETED`; chronological order.
- **Series** — `/series`; real series records only. Standings are lazy-loaded per series and rendered only when `hasVerifiedStandings()` sees a non-empty league id and rows. Empty/failed standings show honest unavailable copy, never a fabricated table.
- Tab counts are derived from actual loaded records.
- Failed individual collections keep their previous in-memory last-known-good values.
- A stale envelope shows a cached-data notice; unavailable providers are named using friendly labels (`Big Balls`, `Highlightly`).

---

## 5. Match detail and scorecards

- `/matches/{id}` provides the match plus persisted per-innings `liveState`.
- `/matches/{id}/scorecard` is authoritative when `availability === "AVAILABLE"`; otherwise persisted match innings are used.
- Batting and bowling tables use the actual DTO fields: player, runs, balls, strike rate; player, overs, maidens, runs, wickets.
- Provider-recorded and Earthpulse-fetched timestamps remain distinct.
- 404 shows “Match not found”.
- Provider/network failures show a retry action.
- A scorecard endpoint failure or `UNAVAILABLE` shows the honest scorecard-unavailable message; no rows are generated.
- On an SSE resync/refresh, existing detail remains visible and a refresh-error notice is added instead of blanking the page.

---

## 6. SSE behaviour

The backend contract used is Phase 4’s compact payload: `matchId`, headline, format, series, venue, scheduledAt, status, score, scorecardAvailable, optional liveState, `providerRecordedAt`, `fetchedAt`.

- Initial named `connected` event is parsed and shown as connected.
- Heartbeats update the last-heartbeat timestamp.
- Named material events: `match.created`, `match.started`, `match.updated`, `score.updated`, `scorecard.updated`.
- Malformed events are ignored; no fake score is produced.
- Event IDs are deduplicated in a bounded 256-id set.
- Only the affected match object is replaced; other memoized cards keep identity.
- Status transitions move a match between live/upcoming/results buckets, preventing duplicate cards.
- A `null` event score never overwrites a last-known-good score.
- `resync` clears the expired event id, triggers one forced list refresh, and does not keep requesting the stale offset.
- Reconnect is bounded: 6 attempts, 1 s base exponential delay, 30 s cap, ±20% jitter. A connection stable for 30 s earns a fresh budget, preventing rapid connect/drop loops.
- After the retry budget: status becomes `polling`; the list is refreshed at most **5** times at 30 s intervals, then automatic refresh stops. A manual Retry starts a new bounded connection cycle.
- The connection closes when the page is hidden and on unmount.
- There is no per-match polling and no unbounded retry loop.

**Known platform behaviour:** on Vercel, a streaming route may be closed at the platform function-duration limit. The client treats this as a disconnect and reconnects using the last event id. Deployment should confirm the chosen plan’s streaming duration.

---

## 7. Homepage Sports Pulse

`SportsPulseStrip` renders between `GlobalPulseSpotlight` and `launch-live-platform-btn`.

Selection order:

1. At most one featured `LIVE` match from `/live`.
2. Otherwise the next chronological `SCHEDULED` match from `/matches?status=SCHEDULED`.
3. Otherwise a compact “Cricket Centre” link.

The strip makes at most two bounded requests, shows a skeleton while loading, shows honest unavailable copy on failure, never renders a demo fixture, adds no globe markers and introduces no Market Pulse section. It is a lightweight snapshot; it does not open an SSE connection on the homepage.

---

## 8. Navigation

- **Desktop:** `Cricket` link beside Global News, `aria-label="Cricket Centre"`, active state via `aria-current="page"`.
- **Mobile:** `Cricket Centre` entry at the top of the existing three-dot overflow sheet. No new bottom navigation was added.
- All existing items remain: Global News, Live Events, Event Intelligence, Historical Archive, Geo & Categories, Overview Home, Data Sources.
- Menu callbacks close the sheet before navigation.
- Touch targets use the existing 44–46 px conventions.

---

## 9. States, accessibility and performance

Implemented:

- Loading skeletons with `role="status"` and accessible labels.
- Empty states per tab.
- Per-tab error, fatal error and retry.
- Stale/cached notice; partial-provider notice.
- SSE connecting/connected/reconnecting/polling/exhausted/unavailable.
- 404 and provider errors on match detail.
- Scorecard unavailable and standings unavailable.
- Honest “not supplied” / “Time not available” / “Score not available” copy.

Accessibility:

- `tablist` / `tab` / `aria-selected`.
- Accessible tables with `scope="col"`, caption for standings.
- Focus-visible rings, 44 px interactive targets, `aria-live` SSE status.
- Reduced-motion classes.
- Responsive grids/overflow scrolling.

Performance:

- Match cards memoized.
- Noncritical scorecard, standings and highlights are lazy.
- API cache and in-flight dedupe avoid duplicate page-load requests.
- Homepage uses a single compact strip and two maximum bounded list calls.

---

## 10. Verification results

All commands were executed in `apps/web`.

### Frontend tests

```text
npm test
Test Files  58 passed (58)
Tests       568 passed (568)
```

Previous baseline: **55 files / 528 tests**. Net change: **+3 files / +40 tests**.

The Phase 5 cricket/proxy suites alone:

```text
npx vitest run src/components/sports src/features/sports src/app/api/v1/cricket
Test Files  7 passed (7)
Tests       66 passed (66)
```

Coverage includes API envelope/error parsing, pre-aborted signals, cache/dedupe, four-tab selection, chronological ordering, empty/error copy, scorecard availability, standings validation, SSE parse/initial/duplicate/resync/reconnect-budget/bucket transitions, proxy allow-list/traversal/SSE headers, real-data MatchCard rendering, responsive/accessibility source assertions, homepage placement/selection, desktop/mobile navigation and route wiring.

### Lint

```text
npm run lint
✔ No ESLint warnings or errors
```

### TypeScript

```text
npx tsc --noEmit
136 errors in 16 files
```

This is unchanged from the pre-Phase-5 baseline (**136 errors / 16 files**, all in pre-existing news/search/weather/globe tests). There are **zero** TypeScript errors in Phase 5 cricket or navigation files.

### Production build

```text
npm run build
✓ Compiled successfully
✓ Generating static pages (8/8)
```

Relevant output:

```text
┌ ○ /                                    22.1 kB   140 kB
├ ƒ /api/v1/cricket/[...path]            0 B       0 B
├ ○ /sports/cricket                      14.1 kB   122 kB
└ ƒ /sports/cricket/[matchId]            5.57 kB   114 kB
```

### Backend

No Phase 5 backend source file was modified, so the backend suite was not re-run. Phase 4’s last verified backend baseline remains **674 tests, 0 failures, 0 errors, 2 skipped** (cricket suite **142/0/0/2**).

No live provider smoke test was run because `BIGBALLS_API_KEY` and `HIGHLIGHTLY_API_KEY` are absent locally. Normal tests use mocks/fixtures and consumed no provider quota.

---

## 11. Missing backend capabilities and limitations

1. **No public `match_phase`.**
   - The frontend cannot know break/rain/lunch/tea/stumps exactly.
   - It upgrades a label only when provider `score.result` text explicitly contains those words; otherwise it shows generic `LIVE`.
   - Exact phase labels require a future additive backend DTO/SSE field.

2. **No explicit series-to-standings league id.**
   - The Series tab uses `CricketSeries.id` as the best available `leagueId` for the lazy standings request.
   - Invalid ids produce the honest unavailable message; no table is fabricated.
   - A backend field or a series-scoped standings route would remove this ambiguity.

3. **No licensed team logos.**
   - Cards and detail use the existing Phase 2 initial/colour treatment. No logo assets were invented or scraped.

4. **Highlights are provider-dependent.**
   - Highlightly Basic unavailability or missing keys yields a real unavailable message.
   - Only safe http(s) embed URLs become links; thumbnails are not misrepresented as video links.

5. **Standings licensing/provider limitation.**
   - Highlightly Basic standings returning 401 is an external provider/licensing issue, not a frontend workaround target.

6. **Homepage pulse is a snapshot.**
   - Deliberately no homepage SSE to keep the homepage lightweight; it refreshes on reload.

7. **SSE duration through the hosting platform.**
   - Vercel may close the stream at its function limit; reconnect/replay handling is implemented, but deployment should verify the plan’s duration.

---

## 12. Deployment and configuration steps remaining

Not performed; requires approval.

1. Review and commit the Phase 5 frontend changes.
2. Deploy the Next.js web app with the new `/api/v1/cricket/[...path]` streaming route.
3. Ensure server-only `BACKEND_API_URL` points to the Spring Boot base **including `/api/v1`**.
4. Configure `BIGBALLS_API_KEY` and `HIGHLIGHTLY_API_KEY` only in the backend/Render environment.
5. Apply the already-prepared V15/V16 migrations through the approved production process. They were **not** applied to Aiven in this phase.
6. Confirm the Render backend allows the same-origin Vercel deployment and that SSE capacity/connection limits are suitable.
7. Confirm provider licensing/attribution sign-off for live scores, scorecards, series, standings and highlights.
8. Run a post-deployment live smoke test with real keys: live tab, match detail, scorecard, series standings, SSE reconnect and homepage featured match.
9. Confirm no `NEXT_PUBLIC_*` variable contains a provider or backend secret.

---

## 13. Isolation and repository state

Verified:

- Tracked Phase 5 changes are limited to:
  - `apps/web/src/components/home/CinematicHomepage.tsx`
  - `apps/web/src/components/home/CinematicHomepage.test.ts`
  - `apps/web/src/components/layout/Header.tsx`
  - `apps/web/vitest.config.ts`
- All other Phase 5 files are new/untracked frontend cricket files or the new report.
- `services/api/pom.xml` remains the only tracked backend modification, and it predates Phase 5 (Phase 4 PostgreSQL driver scope).
- No News Intelligence crawler, ingestion, deduplication, news API, globe/map, Market Pulse, Top Stories, GitHub Actions, scheduler interval, quota budget, provider credential, Render or Aiven configuration was modified.
- No production migration was applied.
- No credentials, API keys or tokens were added to version-controlled files.
- No commit, push or deployment was performed.
- Generated `apps/web/public/cesium/` and `.next/` outputs are ignored build artifacts.

---

## 14. Approval gate

Phase 5 code and verification are complete. Work stops here.

Awaiting explicit approval before:

- committing or pushing,
- deploying the frontend or backend,
- applying production migrations,
- starting Phase 6.

# EARTHPULSE Cricket Intelligence — Final Production Readiness Report

**Assessment Date:** 2026-12-15  
**Scope:** Frontend Cricket Intelligence Optimization Phases 1–6 (plus verified backend contract audit against Spring Boot API + local PostgreSQL)  
**Status:** Ready for production deployment pending backend/Vercel/Render checklist verification

---

## 1. Executive Summary Across All Six Phases

All six frontend optimization phases have been implemented, verified incrementally against real PostgreSQL cricket records through the database-first Spring Boot API, and tested in Vitest, ESLint, TypeScript (`apps/web` sports/home scope), Next.js production builds, and headless Chromium across desktop (`1440x900`) and mobile (`390x844`, `360x780`) viewports:

1. **Phase 1 — Provider Capability & System Audit:** Mapped actual Big Balls and Highlightly backend capabilities, endpoints (`/api/v1/cricket/*`), database distributions, and unsupported features (no H2H, no recent team form, no ball-by-ball commentary, no serialized `logoUrl` on `TeamRef`).
2. **Phase 2 — Homepage Featured Match Countdown & Sports Pulse:** Added `FeaturedCricketCountdown` (`cricketFeatured.ts`) below Top Stories and above `SportsPulseStrip`, with deterministic tier priority, client-only 1s clock updates paused in hidden tabs, non-`LIVE` kickoff confirmation (`"Awaiting live confirmation"`), and duplicate prevention (`excludeMatchId`).
3. **Phase 3 — Cricket Centre Navigation, Server Pagination & Discovery:** Replaced stacked scroll sections in `CricketCentre.tsx` with genuine accessible `LIVE`, `UPCOMING`, `RESULTS`, and `SERIES` tabs synced to URL query parameters + `popstate`, true server-driven pagination (`SERVER_PAGE_SIZE = 24`) past the first 50 matches, IST (`Asia/Kolkata`) buckets, `Level` (`scope`) & `Category` (`MENS` / `WOMENS` / `YOUTH`) discovery filters, 4/5-state scorecard badges on `MatchCard`, and conditional verified `SERIES` standings (`hl-` prefix stripped cleanly).
4. **Phase 4 — Match Centre, Verified Scorecards & Match-Specific Highlights:** Upgraded `MatchDetail.tsx` with unified header freshness/status badges, live active-batter/bowler excerpts when innings exist, strict 5-state scorecard differentiation (`FULL`, `SUMMARY_ONLY`, `UNSUPPORTED_PROVIDER`, `TEMPORARILY_UNAVAILABLE`, `UPDATING` + `"Awaiting match start"`), `PlayerPerformancesSection` linking to `/sports/cricket/players/[playerId]`, conditional hiding of empty panels, and `CricketHighlights` strictly scoped to `matchId`.
5. **Phase 5 — Unified Data Freshness, Match Status & Reliability:** Standardized all 7 unified states (`AVAILABLE`, `LIVE`, `STALE`, `PARTIAL`, `PENDING`, `UNAVAILABLE`, `ERROR`) via `resolveUnifiedCricketDataState`, created reusable `CricketFreshnessBadge.tsx`, enforced `KNOWN_CRICKET_STATUSES` normalization (`"UNKNOWN"` never defaults to `LIVE`), added domain-specific staleness thresholds, added `SportsPulseStrip` stale retention, and wired SSE stale-to-fresh recovery (`markRecoveredSseStatus`, `pendingSseRef`).
6. **Phase 6 — UI Polish, Accessibility, Performance & E2E Readiness:** Evaluated and tuned homepage mobile rail sizing (`max-h-[56dvh]` keeping `~380px` visible for Earth globe at `390x844` while exposing native mobile scroll affordance), added WAI-ARIA `ArrowLeft`/`ArrowRight`/`Home`/`End` roving-tabindex navigation in `CricketCentre`, semantic `aria-current="location"` in `MatchDetail`, `min-h-[40px]`/`min-h-[42px]` mobile touch targets, verified 10 end-to-end Chromium journeys, and zero external provider quota consumption during UI checks.

---

## 2. Frontend Architecture & Data Flow

- **Same-Origin Proxy Boundary:** All browser cricket traffic goes strictly through Next.js Route Handlers at `/api/v1/cricket/[...path]` (`apps/web/src/app/api/v1/cricket/[...path]/route.ts`, validated by `apps/web/src/lib/server/cricketProxy.ts`) forwarding server-to-server to `BACKEND_API_URL` (`Spring Boot /api/v1`). No API keys or direct calls to Big Balls or Highlightly reach the browser.
- **Client API Layer (`apps/web/src/features/sports/cricketApi.ts`):**
  - Request timeout (`20s`), bounded in-memory TTL caches (`10s` match detail, `15s` default lists/queries, `30s` scorecards, `60s` series/standings/players/highlights), and subscriber-safe in-flight request deduplication preventing React StrictMode double-mount cancellations.
- **Shared Pure Selectors & State Model (`apps/web/src/features/sports/`):**
  - `cricketUtils.ts`: match status normalization, terminal result precedence, IST date buckets, filter/query serialization, player match performance extraction, `resolveUnifiedCricketDataState`, `getMatchScorecardAvailabilityState`, `markRecoveredSseStatus`.
  - `cricketFeatured.ts`: deterministic 6-tier upcoming priority ranking + timezone-aware countdown decomposition.
  - `cricketSse.ts` & `useCricketEvents.ts`: bounded `EventSource` client (`MAX_SSE_RECONNECT_ATTEMPTS = 6`, reconnect backoff, event ID deduplication, hidden-tab & unmount stream teardown).
- **UI Modules (`apps/web/src/components/`):**
  - Homepage: `CinematicHomepage.tsx`, `FeaturedCricketCountdown.tsx`, `SportsPulseStrip.tsx`
  - Sports: `CricketCentre.tsx`, `MatchCard.tsx`, `MatchDetail.tsx`, `PlayerProfile.tsx`, `HighlightsPlaceholder.tsx`, `CricketFreshnessBadge.tsx`, `CricketMatchParts.tsx`, `Skeleton.tsx`, `SportsHeader.tsx`, `CricketImageBackground.tsx`.

---

## 3. Provider Capability Alignment & Known Provider Limitations

| Feature / Capability | Big Balls | Highlightly | Current UI Behavior |
|---|---|---|---|
| Match schedules & live status | Full | Good | Combined normalized lists, deduplicated in DB (`UPCOMING` / `LIVE`) |
| Live score totals & phases | Yes | Partial (delayed/basic) | Shown cleanly when returned; suppressed `LIVE` pulse if `STALE` |
| Full innings / batting / bowling / extras / FOW / partnerships | Yes (primary) | Not supported | Rendered when `innings` exist; Highlightly-only shows summary or honest unavailable badge |
| Player match performances & career profiles | Yes (`playerId` linked) | Missing detailed career profiles | Derived from verified innings; missing profiles show `PENDING`/`ERROR`/`UNAVAILABLE` without fake totals |
| Series standings | Partial/No | Verified on covered leagues (`hl-*`) | Standings fetched only on focused `hl-*` series when backend returns `AVAILABLE` + rows |
| Match-specific highlights | No | Verified where linked by `match_id` | Strictly scoped via `?matchId=...`; completely hidden if none exist |
| Head-to-Head (`H2H`) & Team Form (last 5) | No | Exists upstream | **Not exposed by backend API** → intentionally omitted from UI |
| Ball-by-ball commentary & Playing XIs | Unavailable on current plan | Unavailable | Concise limitation notice displayed; zero simulated commentary or polling |
| Team logos (`logo_url`) | Stored on subset (`64/250` in DB) | Stored on subset in DB | `TeamRef` DTO omits `logoUrl`; UI renders `TeamMonogram` (team `color` + initials) and safely renders `logoUrl` whenever serialized |

---

## 4. Unified Data Freshness Behaviour

All cricket endpoints and screens resolve states through `resolveUnifiedCricketDataState` + `CricketFreshnessBadge`:

- **Seven Normalized States:** `AVAILABLE`, `LIVE`, `STALE`, `PARTIAL`, `PENDING`, `UNAVAILABLE`, `ERROR`. Missing/unknown data is never promoted to `AVAILABLE` or `LIVE`.
- **Timestamp Separation:**
  - `providerRecordedAt` → **Observed** (when source recorded score/state)
  - `lastUpdatedAt` / `earthpulseFetchedAt` → **Synced** (when Earthpulse DB persisted data; used as age anchor so stale DB snapshots cannot be masked by fresh API check timestamps)
  - `fetchedAt` → **Checked** (when the API served the response)
- **Domain Thresholds (`getDomainFreshnessThresholdsMs`):**
  - `live`: Fresh ≤ `45s`, Recent ≤ `3m`, Delayed ≤ `10m`, else `Stale`
  - `match` / `scorecard`: Fresh ≤ `2m`, Recent ≤ `15m`, Delayed ≤ `60m`, else `Stale`
  - `schedule` / `results`: Fresh ≤ `15m`, Recent ≤ `2h`, Delayed ≤ `6h`, else `Stale`
  - `series` / `player` / `highlights`: Fresh ≤ `1h`, Recent ≤ `6h`, Delayed ≤ `24h`, else `Stale`
- **Resilience & Recovery:** On transient failure, `FeaturedCricketCountdown`, `SportsPulseStrip`, `CricketCentre`, and `MatchDetail` retain last valid data explicitly labeled `Stale`, suppress active `LIVE` pulses, and clear stale/error banners automatically when fresh SSE data arrives (`markRecoveredSseStatus` + `pendingSseRef`).

---

## 5. Accessibility & Performance Observations

### Accessibility
- WAI-ARIA tabs pattern (`role="tablist"`, `role="tab"`, `aria-selected`, `aria-controls`, `role="tabpanel"`, roving `tabIndex`, `ArrowLeft`/`ArrowRight`/`Home`/`End` keyboard navigation) verified on `CricketCentre`.
- Semantic `aria-current="location"` on `MatchDetail` sticky anchor links; `scope="col"` and `overflow-x-auto` containers on all batting, bowling, and standings tables.
- Mobile touch-target upgrades (`min-h-[40px]`–`min-h-[44px]` across homepage CTAs, filter pills, pagination buttons, tab pills, and `MatchDetail` anchor links).
- Explicit `motion-reduce:animate-none` / `motion-reduce:transition-none` support and `prefers-reduced-motion` media query coverage for `.ep-live-dot`, `.ep-score-flash`, and hero transitions.

### Performance & Bundle Measurements
- **Next.js 14 Production Build (`npm run build`):**
  - `/` First Load JS: `152 kB` (route JS `26.8 kB`)
  - `/sports/cricket` First Load JS: `147 kB` (route JS `17.3 kB`)
  - `/sports/cricket/[matchId]` First Load JS: `140 kB` (route JS `11.1 kB`)
  - `/sports/cricket/players/[playerId]` First Load JS: `127 kB` (route JS `5.31 kB`)
  - Shared First Load JS chunk: `88.8 kB`
- **Desktop DOM & Duplication Checks:**
  - `Results` page DOM node count (`26` match cards + shell): `1,751` nodes (`0px` horizontal overflow).
  - `CricketCentre` initial load: `5` distinct collection requests (`0` duplicate URLs); `MatchCard` memoized (`React.memo`); countdown 1s interval pauses in hidden tabs and cleans up on unmount; `EventSource` closes on hidden tab and unmount.
- **Mobile Rail Evaluation (`52dvh` → `56dvh`):**
  - At `390x844`, `homepage-left-rail` measures `472.6px` with `379.8px` preserved below for interactive globe + controls. Removing mobile `no-scrollbar` ensures scrollable discovery of Sports Pulse and `Launch Live Platform` CTA without vertical crowding or clipping (`0px` horizontal overflow on `390px` and `360px`).

---

## 6. Verification & Test Results

- **Vitest (`cd apps/web && npm test -- --reporter=dot`):** **70 test files passed, 660 tests passed, 0 failed, 0 skipped.**
- **ESLint (`npm run lint`):** **✔ No ESLint warnings or errors.**
- **TypeScript (`npx tsc --noEmit`):**
  - `src/(components/home/|components/sports/|features/sports/|app/sports/)`: **0 errors** (`ZERO_SPORTS_AND_HOME_TSC_ERRORS`).
  - Pre-existing errors outside sports/home scope (unrelated historical test files): `src/app/smoke.test.ts` (32), `src/features/news/locationNews.test.ts` (23), `src/features/news/personalization.test.ts` (14), `src/components/globe/earthVisualConfig.test.ts` (13), `src/components/weather/LocationNewsMigration.test.ts` (12), `src/features/search/adaptiveLabelPolicy.test.ts` (12), `src/features/navigation/globeNavigationController.test.ts` (7), `src/features/news/globalNews.test.ts` (7), `src/features/news/personalizedDiscovery.test.ts` (5), `src/components/news/FirstPartyFeed.test.ts` (4), `src/components/geo/GeographicIntelligenceView.test.ts` (2), plus 1 each in `newsRoutes.test.ts`, `liveFeedReconciliation.test.ts`, `newsFeedQuery.test.ts`, `storyClusters.test.ts`, `api.locationContext.test.ts`.
- **Next.js Build (`npm run build`):** Passed cleanly (`✓ Generating static pages (8/8)`).
- **Playwright Chromium 10-Journey Verification (`verify_phase6_e2e.py` against local `:8080` + `:3000`, `CRICKET_SCHEDULER_ENABLED=false`, daily budgets `0`):**
  1. Homepage → Featured Match (`9670f8fe-...`) → Match Centre (`sports_pulse_not_duplicated: true`): **PASS**
  2. Homepage → Live Sports Pulse → Live Match (`02ae417e-...`, `status_badge: LIVE` via controlled mock): **PASS**
  3. Cricket Centre → Upcoming (`Page 2 of 22 · 523 upcoming fixtures`) → `India` + `ODI` + `INTERNATIONAL` → `Sri Lanka vs India`: **PASS**
  4. Cricket Centre → Results (`?q=Gulf+Giants`) → Full Scorecard (`2` batting, `2` bowling tables): **PASS**
  5. Cricket Centre → Series (`ICC Cricket World Cup Qualifier Play-off`) → Verified Standings (`54638607`): **PASS**
  6. Match Centre → Player Profile (`30fa9328-...`): **PASS**
  7. Match Centre → Match-Specific Highlights (`c7b31d9b-...`, `5` cards): **PASS**
  8. Stale Data (`STALE`, `180/3`) → Controlled SSE `score.updated` → `195/3`, `LIVE`, stale banner cleared: **PASS** *(single expected 503 logged from intentional pre-SSE gate)*
  9. Countdown Reaches Zero → `"Awaiting live confirmation"` (`not_marked_live_at_zero: true`) → Verified `LIVE` promotion in Sports Pulse: **PASS**
  10. Mobile Homepage (`390x844`) → Sports Pulse → Cricket Centre (`mobile_overflow_x: 0`, `360px` Match Detail `overflow_x: 0`): **PASS**
- **Provider Quota Safety:** `cricket_provider_usage` for `2026-12-15` remained unchanged before and after verification (`BIGBALLS: 440`, `HIGHLIGHTLY: 80`, zero browser calls to external providers).

---

## 7. Remaining Backend Dependencies & Deployment Checklist

### Optional Backend Additions Requiring Separate Approval (Not Implemented)
1. **H2H & Recent Team Form:** Requires dedicated backend ingestion + endpoints (Highlightly supports H2H/last-5 upstream, not present in `CricketController`).
2. **Team Logos (`TeamRef`):** `cricket_teams.logo_url` is already stored in PostgreSQL; adding `logoUrl` to `TeamRef.java` + `CricketModelMapper.java` will immediately enable logo rendering in the existing `TeamMonogram` component.
3. **Provider Scorecard Gap for Highlightly-Only Fixtures & Delivery Commentary:** Controlled by upstream provider plans; frontend already degrades cleanly without inventing data.

### Production Deployment Checklist & Risks
- [ ] Verify Vercel server-only env var `BACKEND_API_URL` points to the live Render Spring Boot `/api/v1` origin (never hardcoded `localhost` or exposed via `NEXT_PUBLIC_*`).
- [ ] Verify Render Spring Boot env vars (`SPRING_DATASOURCE_*`, Aiven PostgreSQL + Flyway V15–V19 applied, Big Balls & Highlightly API keys, daily budget caps `1500` / `80`).
- [ ] Confirm CORS/proxy headers (`X-EarthPulse-Proxy: cricket`, SSE `X-Accel-Buffering: no`, `Cache-Control: no-cache, no-transform`) work cleanly behind Vercel Edge & Render proxy timeouts.
- **Outstanding Operational Risks:** Highlightly daily quota (`80/day`) limits frequent sweep refreshes; Render Free sleep latency can trigger initial `PENDING`/`STALE` states that resolve via bounded revalidation once awake; unrelated pre-existing non-sports TypeScript test errors should be cleaned up independently in their own maintenance pass.

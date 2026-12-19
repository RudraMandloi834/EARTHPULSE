# Phase 5 — Featured Cricket Match Automatic Rotation

**Status: complete, uncommitted, awaiting review.**
Scope: automatic rotation of the homepage Featured Cricket Match when the current selection
becomes ineligible. The backend `FeaturedMatchRanker` / `FeaturedMatchService` remain the **sole
authority** for which match is featured — the frontend never ranks, scores or picks a replacement.
No backend, database, migration, ranking-policy or deployment changes.

---

## 1. Existing rotation architecture (as found)

| Layer | Mechanism (verified in source, not assumed) |
|---|---|
| Backend selection | `FeaturedMatchService` reads the persisted pool through `FeaturedMatchRanker`; shared cache key `read:featured`, soft TTL 20 s / hard TTL 5 min, stale-generation-only reload guard. GET performs zero provider calls. |
| Backend re-ranking | `CricketCacheService.invalidateMatchRelated()` already evicts `read:featured` on **every** persisted material match change (status, score, schedule, series), including cross-instance events — so any later `GET /matches/featured` answers with a freshly ranked selection. |
| Events | `CricketChangeDetector` → `CricketEventService` → `CricketEventBus` → SSE (`match.created`, `match.started`, `match.updated`, `score.updated`, `scorecard.updated`). Unchanged matches produce no events. |
| Frontend SSE | `useCricketEvents` (bounded reconnects → capped polling fallback) was already used by Cricket Centre and Match Detail; Phase 1's spec explicitly planned *"rotation via cache invalidation + SSE (MATCH_STARTED, MATCH_UPDATED, terminal events) + low-frequency revalidation (visibility/focus); no new polling loops"*. |
| Frontend gap | The Phase 3 countdown fetched once per mount (plus bounded failure/zero/terminal re-checks) and never listened to match events — a terminal or newly-started match could stay featured for a whole page session. That is what Phase 5 closes. |

## 2. Rotation policy implemented

New pure module `cricketFeaturedRotation.ts` — it decides only **when the frontend may ask the
backend again**; the answer is always accepted as-is.

**A refresh is triggered by** (each funnelled through one gate, `planFeaturedRefresh`):
- `match.created` / `match.started` SSE events (a new fixture or a newly live match can outrank);
- `match.updated` for the currently featured match, or reporting a terminal status;
- SSE `resync` (replay buffer expired);
- terminal payload (`COMPLETED`/`ABANDONED`/`CANCELLED`/`POSTPONED`/`NO_RESULT`) observed locally —
  the existing one-shot terminal re-check now routes through the gate with a 0 floor (prompt);
- countdown reaching zero — the existing one-shot confirmation re-check, 0 floor;
- tab becoming visible again / window focus — only when the last attempt is older than 60 s;
- bounded polling fallback only while the SSE stream is down;
- the existing manual Retry button (`manual` reason, never budget-capped).

**A refresh is NOT triggered by**: a frontend timer expiring (the 1 s interval is the local clock
only), component rerenders, tab focus within the floor window, a network retry returning the same
match, or a provider outage while valid cached data exists.

**Gate rules** (all measured, unit-tested):
- Coalescing floor of **20 s** (`ROTATION_MIN_REFRESH_INTERVAL_MS`, mirrors the backend's 20 s soft
  featured cache — asking faster cannot change the answer), seeded at mount so the initial load
  counts as an attempt.
- Visibility/focus recovery floor of **60 s**; never queues a trailing request of its own.
- Trailing edge: ambient events landing inside the floor queue **one** refresh at floor expiry
  instead of being dropped (so rotation is delayed at most 20 s, never lost).
- Loop-prone reasons (`stale` envelopes, SSE fallback polls) additionally spend a per-match budget
  of **3** automatic asks (`ROTATION_MAX_AUTO_REFRESHES_PER_MATCH`); exhausted → no further
  automatic re-asks for that featured match, so stale/degraded/flapping responses cannot create a
  rotation loop. Material lifecycle events are floor-coalesced but not budget-capped, because
  throttling them could postpone a legitimate rotation.
- Replacement display: `isSameFeaturedSelection()` keeps the existing object when the backend
  repeats the same selection (no countdown restart, no re-render churn) and accepts any genuinely
  different backend selection.
- **No frontend ranking**: the module contains no tier weights, no sorting, no scheduled-time
  comparison, and the countdown never reads `/matches` or `/live` to pick a substitute.

## 3. Files changed

| File | Change |
|---|---|
| `apps/web/src/features/sports/cricketFeaturedRotation.ts` | **New** — pure policy: event relevance (`shouldRefreshForCricketEvent`), refresh gate (`planFeaturedRefresh`), selection-identity (`isSameFeaturedSelection`), terminal-status set, constants. |
| `apps/web/src/features/sports/cricketFeaturedRotation.test.tsx` | **New** — 16 tests (see §6). |
| `apps/web/src/components/home/FeaturedCricketCountdown.tsx` | Wired to the gate: SSE subscription via `useCricketEvents`, bounded fallback polling, visibility/focus recovery, stale re-checks now budget-capped, terminal/zero re-checks routed through the gate, selection object identity, and `notifySelection()` reporting the settled selection synchronously with the state update (removes the old `isLoading`-gated effect). |
| `apps/web/src/features/sports/useCricketEvents.ts` | **Additive** — `onEvent` now receives `{ name }` (the SSE event name); existing callers (Cricket Centre, Match Detail) are source-compatible and unchanged. |
| `apps/web/src/features/sports/cricketPhase3FeaturedCountdown.test.tsx` | Two assertions updated for the synchronous `notifySelection` contract (stronger than the old effect-based one). |

`CinematicHomepage.tsx`, `SportsPulseStrip.tsx`, the backend and all infrastructure are untouched
this phase.

## 4. Match-stability safeguards

- **Same ID while eligible**: repeated backend responses are identity-compared
  (`matchId`, lifecycle, status, schedule, venue, series, format, ranking score); identical
  selections reuse the existing object.
- **No ping-ponging**: the frontend never chooses between two matches — only the backend selection
  replaces the card, and only when it is a different match.
- **Stale/degraded without loops**: stale envelopes re-check through the budget-capped `stale`
  path (max 3 per featured match) instead of the previous unconditional timer.
- **Temporary network failures**: the Phase 3 retained-snapshot rule is unchanged — the last
  verified fixture stays visible (marked stale) for up to 5 min; the failure backoff (3 s → 8 s →
  20 s → 30 s, max 4 retries, then stop) is untouched and bounded.
- **Never fabricate**: an EMPTY/unusable envelope renders the existing empty state; the countdown
  still never calls `fetchCricketMatches`/`fetchCricketLive`.
- **LIVE priority**: a verified LIVE match keeps rendering "Live now" while the backend keeps
  selecting it; `score.updated`/`scorecard.updated` events are explicitly non-triggers, so score
  churn cannot cause refreshes. A zero countdown still shows "Awaiting confirmation" — LIVE is
  never inferred locally; the backend's `lifecycleState` is the only source.

## 5. SSE / polling integration

- **Preferred trigger**: the card now opens one `useCricketEvents` connection (same hook Cricket
  Centre uses). The connection is closed while the tab is hidden and on unmount; reconnects are
  bounded (6 attempts) and after exhaustion the hook reports `polling`.
- **Fallback polling**: only in that `polling` state, every **30 s**, at most **5** polls
  (`ROTATION_FALLBACK_POLL_MS` / `ROTATION_FALLBACK_MAX_POLLS`, matching the SSE recovery budget),
  skipped while the tab is hidden, then it stops (`sseFallbackExhausted`). No per-second or
  fixed-interval polling exists in any other state.
- **Server-side fan-out is reused, not duplicated**: the backend already invalidates
  `read:featured` on every material change, so each event-triggered GET receives the freshly
  re-ranked selection. The frontend adds no cache of its own beyond the existing 20 s client TTL.
- **Duplicate-request protection**: the existing in-flight/20 s TTL de-duplication in
  `cricketApi.ts` plus the gate floor means concurrent triggers (event + focus + resync) collapse
  into at most one request per 20 s window.

## 6. Test results (exact)

| Check | Command | Result |
|---|---|---|
| New rotation suite | `npx vitest run src/features/sports/cricketFeaturedRotation.test.tsx` | **16 passed** |
| Phase 3 countdown suite | `npx vitest run src/features/sports/cricketPhase3FeaturedCountdown.test.tsx` | **19 passed** |
| Full frontend suite | `npx vitest run` | **695 passed / 72 files, 0 failed** |
| Lint | `npm run lint` | **No ESLint warnings or errors** |
| TypeScript | `npx tsc --noEmit` | 0 errors in changed files; 136 pre-existing errors remain in untouched files |
| Production build | `npm run build` (isolated copy, see Phase 4 note) | **exit 0, ✓ Compiled successfully**, `/` 27.1 kB / 157 kB first load |
| Backend featured contract (unchanged code, regression only) | `./mvnw test -Dtest='FeaturedMatchServiceTest,CricketFeaturedMatchControllerTest'` | **13 passed, BUILD SUCCESS** |

New test coverage maps to the required scenarios: stability across refreshes; changed lifecycle
without rotation; terminal → single re-evaluation; backend replacement accepted; EMPTY never
fabricates (and the countdown still has no list/live fetches); failure retains the card; stale
re-checks budget-capped (3 then stop; fresh budget per match); event bursts coalesced behind the
20 s floor; material-events-only filtering; focus/visibility recovery deduplicated (60 s floor, no
self-queued trailing request); LIVE keeps priority and score churn is ignored; zero countdown never
infers LIVE; Sports Pulse never duplicates the newly featured id; no per-second network requests
(the only 1 s interval is the local clock); no frontend ranking; SSR shell hydration-safe.

## 7. Browser verification

Production build (`next start` :3102) with `BACKEND_API_URL` pointed at a **local read-only
rotation stub** (`:8099`) that serves a mutable featured selection, an SSE stream, upcoming/live
lists, and counters. The real cricket backend was never contacted by any verification request.
The SSE stream was exercised **through the real Next.js proxy** (`/api/v1/cricket/events`), and the
stub recorded 1 connected SSE client.

| Scenario (390×844 unless noted) | Observed |
|---|---|
| Initial load | exactly 1 featured request; card renders; SSE connected; 0 console errors |
| Focus/visibility churn (3 synthetic events over 6 s) | **0** featured requests |
| Idle 5 s | **0** requests (no per-second polling) |
| Terminal event (`match.updated` COMPLETED) + backend selects next match | card rotated to the backend's replacement; **exactly 1** refresh (latency ≈2 s); no loop |
| Same-match event burst (3× `match.updated` for the current match) | **0** requests within the floor, then **exactly 1** trailing refresh at floor expiry (≈13–18 s), card unchanged throughout |
| Backend EMPTY + terminal event | empty state rendered, **no fabricated card**, Sports Pulse fetched its own upcoming fallback (list visible) |
| New fixture (`match.created`) after EMPTY | 1 refresh, card restored |
| Provider failure (featured endpoint 500) | card **retained** (never rotated away, nothing fabricated), stale chip shown, bounded backoff observed at 0 s / 3 s / 12 s (≈3 s/8 s/20 s schedule), requests stop; after the stub healed, the next retry recovered the fresh card |
| Duplicate watcher (sampled every 200 ms through all scenarios) | featured fixture **never** appeared in Sports Pulse |
| Layout after rotation (390 & 1440) | no horizontal overflow; order Featured → Sports Pulse → CTA preserved (343/601/717 and 443/712/812); H2 intact; 0 console errors |

## 8. Provider quota impact

- **Zero provider consumption attributable to Phase 5.** All browser verification used the local
  stub as the upstream; all cricket traffic is same-origin `/api/v1/cricket/*` proxy traffic.
- The rotation design adds no provider calls: event-triggered GETs hit the backend's
  `read:featured` cache (no provider work by contract, verified by the Phase 2 no-sync tests), and
  the frontend's floors/budgets bound request volume to ≤1 per 20 s window and ≤3 budgeted
  stale/fallback asks per featured match.
- The only non-local hosts contacted by the page were the pre-existing globe tile services
  (ArcGIS / NASA GIBS), unrelated to cricket providers.
- The backend on :8080 was started outside this session and was never called, restarted or
  reconfigured. The two backend test classes run against the shared dev database and make no
  provider requests by contract.

## 9. Remaining limitations

1. **Event coalescing latency**: a rotation triggered by an SSE event can be delayed by up to
   20 s (the coalescing floor mirrors the backend's soft featured cache). Terminal/zero local
   observations remain prompt (0 floor). Deliberate trade-off for loop protection.
2. **Post-load quiet window**: because the floor is seeded at mount, a `match.created` event in
   the first 20 s after page load re-asks only at the 20 s mark. The backend's 20 s soft cache
   could not have answered differently earlier anyway.
3. **Budget exhaustion ends automatic stale re-checks**: after 3 budgeted stale/fallback asks for
   one featured match, only a material event, a visibility/focus re-check (60 s floor), or the
   manual Retry button triggers another fetch. Failure backoff (Phase 3) is separate and still
   bounded at 4 retries.
4. **One SSE connection per mounted card**: the homepage card owns its connection (Cricket Centre
   opens its own on its route). Multiple mounts would each open one connection; unmount closes it.
5. **Countdown-clock accuracy** still depends on the device clock; the backend UTC instant remains
   the source of truth (unchanged from Phase 3).
6. The **freshness badge** still shows the freshness tier rather than the unified state; the
   "Partial data" chip from Phase 4 continues to state degraded coverage in text.

## 10. Scope confirmation

- **No backend source changes, no database changes, no migrations.**
- No changes to ranking weights, tier policy or featured-match selection logic.
- No direct browser-to-provider requests; no provider quota consumed.
- No unrelated Cricket Centre / Match Detail changes (their `useCricketEvents` usage is untouched;
  the hook change is additive and source-compatible).
- **No commits, pushes or deployments.**
- All pre-existing user changes and untracked files (including `Header.tsx`, `globals.css`,
  backend/migration files) were preserved.
- Stopping here for review; Phase 6 not started.

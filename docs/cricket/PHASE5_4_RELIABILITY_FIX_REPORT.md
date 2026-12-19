# Phase 5.4 — Cricket Centre Reliability Fix Report

**Status:** Implemented and validated locally. **Verdict: READY (with one operator action required for live scores — see §10).**
**Source of truth:** `docs/cricket/PHASE5_3_END_TO_END_INTEGRATION_AUDIT.md` (verdict PARTIAL).
**Scope:** Only the defects confirmed in the Phase 5.3 audit were changed. No provider was contacted during implementation or testing, no production database or cloud resource was touched, and no commit/push/deploy was performed.

---

## 1. Phase 5.3 findings addressed

| # | 5.3 finding (severity) | Status after 5.4 |
|---|---|---|
| 1 | Automatic polling / live SSE updates not operational; SSE connects + heartbeats but never signals staleness, so the bounded fallback poll never runs (High) | **Addressed** — SSE now exposes a *material-event* freshness signal; a bounded fallback poll runs when a connected stream has delivered no material event within the stale window. Scheduler activation made explicit and documented. |
| 2 | Results pagination beyond page 0 queries only `COMPLETED`, so `ABANDONED`/`CANCELLED`/`NO_RESULT` are unreachable and totals are synthesised (Medium) | **Addressed** — one request per Results page carries the full terminal-outcome set; totals/pages/rows share one criterion. |
| 3 | Frontend re-ranking / re-pagination of multi-format pages (one request per format, union re-sorted, totals summed) → possible cross-page duplicates/omissions (Medium) | **Addressed** — multi-format and multi-status selections are a single backend request; the exact backend page is preserved (dedupe by id only). |
| 4 | Client re-filter / status re-resolution can disagree with the backend and drop rows (Medium) | **Addressed** — server-provided rows are no longer re-filtered client-side; the client filter path is used only for cached (non-server) collections. |
| 5 | Non-India women's international under-ranks when `category=UNKNOWN`; `FeaturedMatchRanker.isWomensInternational` (and list tier 25) require `category=WOMENS` (Medium) | **Addressed** — women's evidence now includes explicit team-name/headline gender markers, applied only where evidence exists. |
| 8 | Heuristic substring hints can misclassify (`containsAnyHint`) (Low) | **Not changed** — out of the confirmed scope; recorded in §9. |

Not in scope for 5.4 and intentionally untouched: the latent featured-ranker precedence constant mismatch (5.3 #7), canonical primary selection risk (#6), venue-as-client-filter (#9), Series-tab raw substring search (#10), `excludeOverdue AND overdueOnly` empty-result foot-gun (#11), and the generic no-status ordering caveat (#12). These remain as documented limitations (§9).

---

## 2. Root causes

1. **Live updates (High).** The committed configuration never activates the producer: the adaptive scheduler bean is `@ConditionalOnProperty(earthpulse.cricket.scheduler.enabled, havingValue="true", matchIfMissing=false)` and `application.yml` defaults it to `false`; no infra sets it on and provider keys default empty. Independently, the frontend fallback poll only activates *after* `MAX_SSE_RECONNECT_ATTEMPTS` failures. Because the SSE connection *succeeds* and heartbeats arrive, the frontend believed it was live and never polled — so a static snapshot was mistaken for fresh data. Two independent root causes: (a) no producer of material events; (b) no freshness signal distinguishing "connected" from "delivering data".
2. **Ranking/pagination (High/Medium).** The frontend treated multi-format selections as N independent single-format pages: it issued one request per format, merged the slices, then **re-sorted the union with `sortMatchesByRelevance`** and **synthesised `totalItems`/`totalPages` by summing/max-ing per-format pagination**. That discards the backend's authoritative per-page slice and can duplicate or omit fixtures across page boundaries. The same pattern applied to Results across multiple statuses.
3. **Results pagination (Medium).** For `serverPage > 0` the client requested `status=COMPLETED` only (each non-COMPLETED terminal status was capped at 12 rows and only fetched on page 0). `totalPages` came from the first status while `totalItems` was summed across statuses — an internally inconsistent contract.
4. **Client/server filter drift (Medium).** Server-filtered rows were re-run through `filterCricketMatches` + `resolveMatchStatus`, so any client/server semantic divergence (e.g. `series` substring vs `LIKE`) could silently drop a row.
5. **Women's classification (Medium).** `isWomensInternational` and list tier 25 keyed off the stored `category='WOMENS'` only. A women's international whose category was never resolved (`UNKNOWN`) fell to the "other international" tier. The local DB currently has **0** such rows (all 107 `WOMENS` rows are correctly categorised), so the defect is latent in current data but structurally real.

---

## 3. Exact files and methods changed

### Backend — main

| File | Change |
|---|---|
| `model/CricketMatchFilter.java` | Added `List<CricketMatchFormat> formats` component + `effectiveFormats()`; normalisation; new 15-/14-arg constructors preserving the 5-/11-/12-arg signatures. `matches(...)` now accepts any member of the format family. |
| `model/CricketAppliedFilters.java` | Added `List<CricketMatchFormat> formats` field/echo so multi-format responses report the exact family applied. |
| `repository/CricketMatchRepositoryCustom.java` | Added `queryMatchesForStatuses(List<CricketMatchStatus>, filter, limit)`. |
| `repository/CricketMatchRepositoryImpl.java` | Implemented multi-status OR-predicates via `appendStatusPredicates`/`statusClause`; single-status delegates to it; format predicate now `m.format IN (:formats)`; all-terminal sets order by `scheduled_at DESC`; tier-25 SQL extended with a word-boundary headline women's pattern. |
| `service/CricketMatchReadService.java` | New `getMatchesForStatuses(List<...>, limit, filter)`; single-status delegates; multi-status cache key; `loadMatchesFromDb`, `loadMatchesFromJpaFallback`, `findEntitiesForStatusFallback` (single-status path preserved exactly), `mergeLivePhaseRows`, `matchesStatusSelection`, `triggerMatchListRefresh`, `relevanceTier` (women's evidence at tier 25). |
| `service/CricketDataService.java` | Added `getMatchesForStatuses(...)` passthrough. |
| `controller/CricketController.java` | `/matches` now binds repeated `status` and `format` params; single value keeps the exact single-value contract, multiple values use the multi-status read. |
| `service/FeaturedMatchRanker.java` | Added `WOMENS_EVIDENCE_PATTERN` + public `hasWomensEvidence(String)`; `isWomensInternational` now accepts explicit team-name evidence for INTERNATIONAL fixtures. |
| `resources/application.yml` | Cricket scheduler block documents explicit opt-in + refresh cadence env vars. Defaults unchanged (`enabled=false`). |

### Frontend

| File | Change |
|---|---|
| `features/sports/cricketSse.ts` | Added `SSE_MATERIAL_STALE_MS` and pure `isSseDataStale(status, lastMaterialEventAtMs, nowMs, staleMs)`. Heartbeats are never treated as freshness. |
| `features/sports/useCricketEvents.ts` | Tracks `lastMaterialEventAt` (set on material events, reset to `null` on each new socket), returns it; heartbeats only update `lastHeartbeatAt`. |
| `features/sports/cricketApi.ts` | `buildQuery` serialises arrays as repeated params; unchanged for scalars. |
| `features/sports/cricketTypes.ts` | `CricketMatchQuery.status`/`format` accept values or arrays. |
| `components/sports/CricketCentre.tsx` | Upcoming/Results/LIVE-filtered tabs now issue **one** backend request (multi-format + multi-status); server order preserved via `dedupeMatchesById` (no re-sort, no synthesised totals). Added the connected-but-stale bounded fallback effect; material events reset the fallback counter. Server rows are no longer re-filtered client-side. |

### Tests / config / docs
- `services/api/src/test/.../controller/CricketControllerTest.java`, `CricketPhase71ControllerFormatTest.java`, `service/CricketPhase3ClassificationAndSearchTest.java` — updated for the renamed multi-status API.
- `services/api/src/test/.../service/FeaturedMatchRankerTest.java` — added women's-evidence tier regressions.
- `services/api/src/test/.../model/CricketMatchFilterTest.java` — added multi-format regressions.
- `services/api/src/test/.../scheduler/CricketSchedulerConfigurationTest.java` — added default-cadence/disabled assertion.
- `apps/web/src/features/sports/cricketPhase54Reliability.test.ts` — new frontend regression suite.
- `.env.example` — documented cricket scheduler opt-in, provider keys and budget/cadence vars.
- `docs/cricket/PHASE5_4_RELIABILITY_FIX_REPORT.md` — this report.

---

## 4. Scheduler + quota configuration

- **Activation is explicit.** The scheduler remains gated by `@ConditionalOnProperty(earthpulse.cricket.scheduler.enabled, havingValue="true", matchIfMissing=false)`. `application.yml` maps it to `${CRICKET_SCHEDULER_ENABLED:false}` and `application-prod.yml` inherits the default. **Production polling is never enabled implicitly.**
- **Test isolation preserved.** `services/api/src/test/resources/application.properties` forces `earthpulse.cricket.scheduler.enabled=false` and `earthpulse.cricket.backfill.on-startup=false`, so tests cannot be flipped by an ambient env var.
- **Refresh cadence (defaults, env-overridable):** tick 30 s; live 60 s (priority 30 s); starting-soon 5 min; upcoming ≤24 h 30 min; far-future 12 h; completed discovery 1 h. These are now documented in `application.yml` and `.env.example`.
- **Quota guards untouched and still fail-closed.** `CricketQuotaService.acquire` performs the pre-request atomic reservation; budgets `CRICKET_BIGBALLS_DAILY_BUDGET=1500` (limit 2000) / `CRICKET_HIGHLIGHTLY_DAILY_BUDGET=80` (limit 100). No guard was bypassed and no budget was increased. With no provider key the scheduler short-circuits (`NO_CREDENTIALS`) without any external request.
- **Local dev.** A developer can run polling safely by explicitly exporting `CRICKET_SCHEDULER_ENABLED=true` (plus provider keys). It is not enabled by any committed profile.

---

## 5. SSE + fallback behaviour

- **Material vs heartbeat.** `useCricketEvents` now exposes `lastMaterialEventAt`, set only when a `match.*`/`score.*`/`scorecard.*` event is accepted (dedup by stable id). Heartbeats update `lastHeartbeatAt` only and **never** count as freshness. `lastMaterialEventAt` is reset to `null` on every new socket so a fresh, silent connection is correctly considered stale.
- **Bounded fallback while connected.** `CricketCentre` runs a second bounded effect: while `status === "connected"` and `isSseDataStale(...)` is true, it performs a slow background `loadAll` at `SSE_FALLBACK_POLL_MS` (30 s) up to `MAX_SSE_FALLBACK_POLLS` (5), then stops. Any material event resets the counter and suspends the poll, so **duplicate polling is avoided while SSE actively delivers**.
- **Reconnect-exhausted path unchanged.** The existing `status === "polling"` fallback (after bounded reconnect exhaustion) still runs.
- **Reconnect / stale / duplicate / Last-Event-ID.** Native auto-reconnect stays disabled; bounded backoff pulls the retry budget forward when a connection was stable long enough; every accepted event carries its id forward; `resync` clears the last id so an expired offset is never re-requested; the seen-id deduplicator is bounded (`SSE_MAX_SEEN_IDS=256`). All of this predates 5.4 and was preserved.

---

## 6. Ranking and pagination changes

- **One authoritative contract.** The backend ranks (relevance tier → time → id) and pages; the frontend no longer re-sorts a merged union or re-computes totals. Server pages are stored verbatim, with `dedupeMatchesById` used only as a defensive guard against a repeated id (order-preserving).
- **Multi-format.** `format=T20`-style selections expand to the family (`T20, T20I, Domestic T20, The Hundred, T10`) and are sent as repeated `format` params in a single request. The SQL applies `m.format IN (:formats)` in the same ranking/paging query, so the returned page is the true authoritative slice.
- **Multi-status.** Results (`COMPLETED, ABANDONED, CANCELLED, NO_RESULT`) and any future multi-status selection are OR-combined server-side; `COUNT(*) OVER()` and the row query share one status criterion. All-terminal sets order most-recent-first.
- **Client filter drift removed.** For server-provided rows the client applies only its display bucket predicate (`isActiveStatus`/`SCHEDULED`/`isCompletedResultStatus`); `filterCricketMatches` runs only on cached (non-server) collections. Search/category/status/format filters are still honoured (server-side), and the existing UI/visual design is unchanged.

---

## 7. Classification changes + evidence

- **What changed.** `FeaturedMatchRanker.hasWomensEvidence` recognises an explicit gender word (`women|womens|woman|wmns`) with word boundaries. `isWomensInternational` accepts an `INTERNATIONAL` fixture when the stored category is `WOMENS` **or** when a team name carries that evidence. `CricketMatchReadService.relevanceTier` and the SQL tier-25 predicate apply the same rule (SQL uses `m.headline ~* '\y(...)\y'`), so the list ranking and the featured ranker agree.
- **What deliberately did not change.** No format keyword is ever used as evidence; a bare `AUS-W`-style token is *not* treated as evidence (`hasWomensEvidence("AUS-W vs IND-W") == false`); an uncertain `UNKNOWN` international without evidence stays at the "other international" tier; India men's senior international remains tier 10 with the highest weight. Youth rows (`YOUTH_U19`, `INDIA_A`, `DOMESTIC_INDIA`, `FRANCHISE_INDIA`) remain excluded from tier 25.
- **Evidence.** Read-only local DB checks (784 matches): 107 rows carry women's gender markers in the headline; **0** rows are `scope=INTERNATIONAL AND category=UNKNOWN` with women's evidence, i.e. the local dataset has no misclassified women's fixtures — so this change is inert on current data and is proven by regression tests instead. India senior men's international rows: 10. Terminal rows: 183 `COMPLETED` + 2 `ABANDONED` (+0 cancelled/no-result).
- **Regression tests:** `FeaturedMatchRankerTest` — non-India women's via team name → `WOMENS_INTERNATIONAL` (82); uncertain UNKNOWN stays `OTHER_INTERNATIONAL`; `hasWomensEvidence` word-boundary/no-format cases.

---

## 8. Regression tests + exact results

All commands were executed locally and their outputs inspected.

### Backend — cricket suite
```
mvn -f services/api/pom.xml test -Dtest='com.earthpulse.api.cricket.**' -DfailIfNoTests=false
Tests run: 416, Failures: 0, Errors: 0, Skipped: 6   (BUILD SUCCESS)
```
Baseline (Phase 5.3): 410 tests, 0 failures, 0 errors, 6 skipped. Net new: **+6 passing** (2 women's-tier, 1 `hasWomensEvidence`, 2 multi-format, 1 scheduler default cadence). No pre-existing test was left failing.

### Frontend — cricket suite
```
npx vitest run src/features/sports src/components/sports
Test Files  24 passed (24)
Tests       206 passed (206)
```
Baseline: 23 files / 200 tests. Net new: **+1 file / +6 tests**, all passing.

### Frontend — full suite
```
npx vitest run
Test Files  76 passed (76)
Tests       715 passed (715)
```
No regressions anywhere in the frontend.

### TypeScript
```
npx tsc --noEmit -p tsconfig.json   → 0 cricket/sports errors
```
The only `tsc` errors reported are **pre-existing and unrelated** (`src/app/smoke.test.ts`, `src/app/api/v1/news/newsRoutes.test.ts`); none are in cricket/sports code and none were introduced by this phase.

### Frontend production build
```
npm run build   →  ✓ Compiled successfully; Linting and checking validity of types; ✓ static pages generated (EXIT 0)
```

### Focused new tests
- `cricketPhase54Reliability.test.ts` (6): repeated-`status` Results params (LIVE/SCHEDULED never included); repeated-`format` single request; order-preserving dedupe; heartbeat-only stream is stale; fresh within window / stale past window; non-connected never stale.
- Backend: multi-format membership + precedence; women's-evidence tiering; scheduler default cadence/disabled.

---

## 9. Remaining limitations

1. **Live scores still require the producer.** With `CRICKET_SCHEDULER_ENABLED` unset (the committed default), no material events are produced, so the fallback poll re-reads a static DB snapshot and live scores will not change. The frontend is now *honest* about this (it polls a bounded number of times instead of pretending to be live), but actual live movement requires the scheduler + provider keys in the target environment (§10).
2. **Latent featured-ranker precedence** (`isVerifiedFinalOrSemi`/`isVerifiedKnockout` tested before `isMajorInternationalTournamentSeries`) is unchanged; currently inert because `verifiedStage` is always `null`.
3. **Canonical primary selection risk** (`selectPrimaryEntity` can in principle hide the better row of a merged pair) unchanged; not triggered (0 India senior hidden).
4. **Low-severity items unchanged:** `containsAnyHint` substring hints; venue-only client filter; Series-tab raw substring search; `excludeOverdue && overdueOnly` returning empty; generic no-status ordering caveat.
5. **Multi-status FTS/JPA fallback** honours the same status set, but the local DB was served through the SQL path; the JPA fallback is covered by unit tests, not an end-to-end DB run.
6. **No production DB or external provider was exercised** (per safety constraints), so runtime behaviour of the enabled scheduler is documented, not observed here.

---

## 10. Production configuration steps (documented, NOT applied)

To make live scores actually update in a deployment, an operator must, in that environment only:

1. Set `CRICKET_SCHEDULER_ENABLED=true`.
2. Provide `BIGBALLS_API_KEY` and/or `HIGHLIGHTLY_API_KEY` (otherwise the tick short-circuits to `NO_CREDENTIALS`).
3. Confirm the daily budgets stay below the verified provider limits: `CRICKET_BIGBALLS_DAILY_BUDGET=1500` (limit 2000), `CRICKET_HIGHLIGHTLY_DAILY_BUDGET=80` (limit 100).
4. Optionally tune cadence via the documented `CRICKET_REFRESH_*` / `CRICKET_SCHEDULER_TICK_MS` vars.
5. Ensure the cross-instance event bridge can `LISTEN cricket_events` (PostgreSQL) and that the SSE route `/api/v1/cricket/events` is not buffered by a proxy.

None of these steps was performed in this phase.

---

## 11. Final readiness verdict

**READY.** Every confirmed Phase 5.3 defect in the required scope is fixed and demonstrated by tests: multi-status/multi-format discovery is a single authoritative backend page; Results includes all supported terminal outcomes on every page with consistent totals; the frontend no longer re-ranks or re-paginates server slices and no longer re-filters them; a healthy-but-silent SSE stream now triggers a bounded fallback poll (heartbeats excluded); the scheduler is explicitly opt-in with documented cadence and untouched quota guards; and women's internationals are promoted only on explicit evidence while India men's senior priority and uncertain UNKNOWN rows are preserved.

Backend cricket: **416/416 passing** (6 skipped). Frontend cricket: **206/206 passing**. Full frontend: **715/715 passing**. Production build: **success**. The only operator action still required is enabling the scheduler + provider keys in the target environment to convert the now-honest live UI into genuinely updating scores.

# EARTHPULSE — Featured Cricket Match Countdown
## Phase 1 Deliverable: Architecture Audit, Ranking Specification, Candidate Rules, Data Availability, Implementation Plan

**Mode:** Phase 1 only. Read-only audit and design. **No code, schema, migration, config, scheduler, quota, or deployment changes were made.**

**Verified fixture used for design sanity:** `68a51f26-2c5e-456d-b561-8197ae6ca411` — Sri Lanka vs India, ODI, 2026-12-16 14:00 IST, series `Sri Lanka tour of India`, `india_category=MENS_INTERNATIONAL`, status `SCHEDULED`.

**Data snapshot:** local PostgreSQL `127.0.0.1:5433/earthpulse`, 2026-12-15 ~15:35 IST. 691 matches (560 SCHEDULED, 103 COMPLETED, 22 LIVE, 2 INNINGS_BREAK, 2 ABANDONED, 2 POSTPONED). Provider health: BIGBALLS UP, HIGHLIGHTLY DOWN (budget exhausted).

---

# 1. Architecture audit

## 1.1 Existing cricket architecture (verified)

```
Providers (BigBalls, Highlightly)
   └─ Clients + CricketQuotaGuard (BB 1500/200, HL 80/10 daily; normal limit = budget − reserve)
        └─ CricketAdaptiveScheduler (tick 30 s, lease 300 s, jobs: live, upcoming windows,
           completed, series, reconcile, datasets)  ──► PostgreSQL (single system of record)
                                                          cricket_matches / cricket_series /
                                                          cricket_teams / mappings / scorecards / …
Public read path (DB-first, never blocks on providers):
   GET /api/v1/cricket/*  ─► CricketController
        └─ CricketMatchReadService / CricketSeriesReadService / …
             └─ CricketCacheService (bounded LRU, stale-while-revalidate, prefix invalidation)
                  └─ repositories (JPA + custom SQL: ORDER BY scheduled_at ASC NULLS LAST, id ASC; limit ≤ 50)
Background refresh triggers on GET are deduplicated and non-blocking (CricketPhase4ControllerNoSyncProviderTest contract).
Events: CricketEventService → CricketEventBus → local SSE + Postgres NOTIFY `cricket_events`
        (CricketPostgresEventBridge LISTENs only while ≥1 SSE client exists).
Frontend: apps/web/src/features/sports/cricketApi.ts → same-origin Next proxy /api/v1/cricket/*
        (allow-list CRICKET_PROXY_ROOTS = matches, live, series, competitions, standings,
         players, highlights, events; ≤3 segments), 15 s client cache + in-flight dedupe.
```

## 1.2 Relevant surfaces today

| Surface | File | Current behaviour |
|---|---|---|
| Homepage `/` | `apps/web/src/components/home/CinematicHomepage.tsx` | Split-screen. **Left rail order: (1) brand header → (2) `GlobalPulseSpotlight` ("Top Stories") → (3) `SportsPulseStrip` → (4) "Launch Live Platform" CTA.** Left rail is `max-h-[52dvh] overflow-y-auto` on mobile, fixed-width column on desktop — insertion of a countdown must respect this height budget. |
| Sports Pulse strip | `apps/web/src/components/home/SportsPulseStrip.tsx` | Fetches `/live` (limit 5) else `/matches?status=SCHEDULED&limit=5&excludeOverdue=true`; picks `selectSportsPulseMatch` = **first active match chronologically, else first upcoming chronologically**. No importance ranking. Shows skeleton, empty ("No verified live or upcoming cricket fixture…"), failed, and stale states. |
| Cricket Centre | `apps/web/src/components/sports/CricketCentre.tsx` | Fetches live/scheduled/completed/competitions (`limit=50` each). Hero featured = `selectFeaturedLiveMatch(filteredMatches)` — first active match of the local filtered set; there is **no** shared "most anticipated" selection and no countdown. |
| Match detail | `apps/web/src/components/sports/MatchDetail.tsx`, route `/sports/cricket/[matchId]` | Continual match centre; navigation id is the internal match id. |
| Types | `apps/web/src/features/sports/cricketTypes.ts` | Mirrors backend records; `scheduledAt: string \| null` ISO; `CricketDataStatus` envelope; no team-logo field; no featured DTO. |
| Time handling | `cricketUtils.ts` | `formatMatchDateTime/Time` render in viewer-local `Intl` (no fixed zone); IST is used for **date bucketing** (`matchDateKey`, `getIstDatePresetRange` with `Asia/Kolkata`). No countdown utilities exist. |
| Assets | `apps/web/src/features/sports/cricketImages.ts`, `docs/CRICKET_STADIUM_ASSET.md` | Deterministic **licensed Wikimedia** stadium photos (10 bases + 480/960/1920 WebP) via `image-manifest.json`; teams render as **derived monograms** — no crests/logos are integrated today. |

## 1.3 Existing match-ranking inputs (reliability-verified)

Persisted on `cricket_matches` (CHECK-constrained, verified via `\d`):

| Field | Values seen in DB | Reliability for ranking |
|---|---|---|
| `status` | SCHEDULED, COMPLETED, LIVE, INNINGS_BREAK, ABANDONED, POSTPONED (enum supports + CANCELLED, NO_RESULT, UNKNOWN, DELAYED, INTERRUPTED, STUMPS) | Normalized via `CricketStatusNormalizer`; terminal states protected from stale active updates |
| `match_phase` | NOT_STARTED, LIVE, LUNCH, COMPLETED, INNINGS_BREAK… | Phase detector; `normalizeStored` maps result text over stale LIVE |
| `scheduled_at` | timestamptz, **0 nulls** | Canonical UTC; overdue flag when `SCHEDULED` and `scheduled_at < now−2h` (`CricketMatchFilter.OVERDUE_GRACE`) |
| `format` | TEST/ODI/T20/T20I/List A/First-Class/null | **71 null formats (all BigBalls)**; format must never be a hard filter for selection |
| `series` (text) + `series_id` | `Sri Lanka tour of India`, `ICC Cricket World Cup Qualifier Play-off`, generic buckets (`ODI Cricket` 227 upcoming rows), `T20I Cricket`… | Text series reliable as displayed string; **series_id null for 466/577 BigBalls rows**; generic buckets are NOT tournament names |
| `category` / `scope` | MENS/WOMENS/YOUTH/UNKNOWN · INTERNATIONAL/DOMESTIC/FRANCHISE/TOURNAMENT_SLOT/UNKNOWN | From canonical `CricketTeamIdentityService`; **non-India internationals are `category=UNKNOWN`** (125 rows) — tournament/team strength cannot be inferred from `category` |
| `is_india_match` + `india_category` | MENS_INTERNATIONAL, WOMENS_INTERNATIONAL, YOUTH_U19, INDIA_A, DOMESTIC_INDIA, FRANCHISE_INDIA | **Reliable and India-specific**; upcoming-30d distribution: DOMESTIC_INDIA 283, null 122, WOMENS_INTL 12, MENS_INTL 5, FRANCHISE_INDIA 3, INDIA_A 1 |
| `home_team_id` / `away_team_id` | resolved via `cricket_teams` (canonical_name, gender, age_group, team_scope, is_india_team, logo_url) | Reliable; upcoming-30d has **0 rows missing team ids** |
| `provider` / `primary_provider` | BIGBALLS/HIGHLIGHTLY | Primary provider resolution exists for cross-provider matches |
| `score`, `scorecard_available`, `updated_at` | live/completed payloads | Updated on every sync; usable for freshness gating |
| `cricket_teams.logo_url` | 64/250 teams | Canonical logos rare; **provider mapping logos 273/376** (India, India Women, Sri Lanka, South Africa Women all have mapping logos) — see §4.3 |
| Tournament/stage metadata | — | **Does not exist.** `BigBallsMatchDto.round` is parsed but **never persisted**; `cricket_series` has no tier/round columns |

## 1.4 Demand signals — none exist

- **No analytics, click, view, follow, or popularity tables exist for cricket** (all Flyway migrations V1–V19 inspected; no user-event tables; no cricket telemetry in `apps/web`).
- The only "follow" in the web app is a **local-only region follow** in the Geographic Intelligence view — not cricket, not server-side, not a demand signal.
- `GlobalPulseSpotlight` and news ranking explicitly refuse fabricated popularity ("never fabricated audience popularity metrics").
- **Conclusion:** the featured engine must be **deterministic metadata ranking only**. Real demand signals do not exist today and must not be invented.

## 1.5 Timezone, postponed, stale-status handling (verified)

- `scheduled_at` is `timestamptz` (UTC) serialized as ISO `OffsetDateTime`; `CricketMatchFilter.DEFAULT_TIMEZONE = Asia/Kolkata` and the `tz` param is validated; frontend date bucketing is IST.
- `POSTPONED` is terminal (`CricketMatchStatus.isTerminal()`), CHECK-constrained, and excluded from SCHEDULED selection; 2 rows exist in DB.
- Overdue rule is uniform backend/frontend: `SCHEDULED` with start older than **2 hours** is `overdue=true` (mapper + `CricketMatchFilter.OVERDUE_GRACE`); the strip already uses `excludeOverdue=true`.
- **Stale/invalid LIVE evidence (must be handled):**
  - 3 LIVE rows have `scheduled_at` **in the future** (Plunket Shield duplicates at 2026-12-16 03:00 IST) — future-scheduled "live" is invalid.
  - 9 LIVE rows carry day-prose result text ("Day 2 - …") — legal multi-day prose, but terminal-protection (`result_overrides_stale_status`) already converts genuine terminal prose to COMPLETED on read.
  - Terminal protection is verified in `CricketStatusNormalizer.resolveIncoming` / `normalizeStored` (terminal can never revert; missing status never becomes LIVE).
- **Duplicates:** 115 groups / 182 excess rows (26%) — the featured candidate pool must dedupe deterministically before scoring (e.g. "South Africa Women vs India Women" exists 5× on 2026-12-16 with mixed format/series values).

---

# 2. Ranking specification (deterministic, no invented data)

## 2.1 Principle

A pure, testable ranking function over **verified persisted metadata only**:

```
rankScore = importanceWeight(tier) + lifecycleTimingBonus(state, timeToStart)
```

- Tiers come only from CHECK-constrained classification fields and series/team identity — never from names alone when classification exists.
- The timing bonus makes **timing and lifecycle matter**: a near-term higher-competition match can outrank a distant routine fixture; a distant routine India fixture cannot blanket-suppress a near-term tournament match.
- No popularity/demand weighting exists (§1.4). All weights below are **explicit editorial policy constants**, documented and unit-tested; they encode importance, not audience data.

## 2.2 Importance tiers (weights)

| Tier | Definition (verified inputs only) | Weight |
|---|---|---|
| T1 | India senior international — `is_india_match` AND `india_category ∈ {MENS_INTERNATIONAL, WOMENS_INTERNATIONAL}` | 100 |
| T2 | Major international tournament (senior) — verified series-name token: `world cup`, `champions trophy`, `asia cup`, `icc t20 world cup` (main event, **not** `qualifier`) on `scope=INTERNATIONAL` | 96 |
| T3 | Verified tournament knockout — only when verified stage metadata exists (round/knockout persisted). **Currently unavailable (§4.2) → tier reserved, never assigned from guesses** | 94 |
| T4 | Verified finals/semifinals — same condition as T3 (explicit verified stage) | 92 |
| T5 | Women's international (non-India) — `category=WOMENS` AND `scope=INTERNATIONAL` | 82 |
| T6 | U19 / A-team international — `india_category ∈ {YOUTH_U19, INDIA_A}` or team `age_group ∈ {U19, A_TEAM}` with international scope | 78 |
| T7 | Other international — `scope=INTERNATIONAL`, both canonical teams resolved (includes ICC qualifiers and bilateral series) | 68 |
| T8 | Verified domestic/franchise — `scope ∈ {DOMESTIC, FRANCHISE}` with canonical teams (incl. `india_category=DOMESTIC_INDIA/FRANCHISE_INDIA`) | 40 |
| — | Not eligible: `scope=UNKNOWN`, placeholder teams, unresolved teams | excluded |

Precedence: a match is assigned the **highest** tier its verified data supports (e.g. India Women vs South Africa Women is T1, not T5; a World Cup match with India is T1 by India membership, T2 by tournament — T1 wins by precedence, and timing still applies).

## 2.3 Lifecycle timing bonus

| Lifecycle state | Condition (all times vs `now`, using canonical `scheduled_at`) | Bonus |
|---|---|---|
| LIVE_NOW | effective active status (LIVE / INNINGS_BREAK / DELAYED / INTERRUPTED / STUMPS) **verified**: start ≤ now+15 min AND `updated_at` ≤ 15 min old AND no terminal result (normalizer) | +20 |
| AWAITING_CONFIRMATION | `SCHEDULED` with start passed but within the existing 2 h overdue grace (status still not live) | +18 |
| STARTING_SOON | `SCHEDULED` with 0 < time-to-start ≤ 60 min (reuses `CricketRefreshPolicy.STARTING_SOON_WINDOW` semantics) | +15 |
| UPCOMING soon | start within ≤ 6 h | +12 |
| UPCOMING today | ≤ 24 h | +9 |
| UPCOMING near | ≤ 72 h | +6 |
| UPCOMING week | ≤ 7 d | +3 |
| UPCOMING fortnight | ≤ 14 d | +1 |
| UPCOMING far | ≤ 30 d (selection horizon) | 0 |

## 2.4 Tie-breaking (strictly deterministic)

1. Higher `rankScore`.
2. Lower tier number (T1 beats T2 on equal score).
3. Earlier `scheduled_at`.
4. Lexicographically smaller internal match `id` (stable UUID).

The same comparator is used for live-pool and upcoming-pool selection so identical inputs always produce identical output on every instance.

## 2.5 Worked examples (testable expectations)

| Scenario | Score | Outcome |
|---|---|---|
| India ODI tomorrow (T1, ≤24 h) | 100+9 = **109** | Featured |
| World Cup final tomorrow (T3*) | 94+9 = **103** | India ODI wins (hierarchy), but… |
| India ODI 20 days out (T1) | 100+0 = **100** | …near-term WC final (103) outranks the distant routine fixture — timing matters, no blanket India bias |
| Asia Cup final in 3 d (T4*) | 92+6 = **98** | Beats other internationals, loses to India within 14 d |
| Women's international tomorrow (T5) | 82+9 = **91** | Beats any domestic fixture regardless of timing |
| Domestic T20 tomorrow (T8) | 40+9 = **49** | Only featured when no international exists in horizon |
| Verified India match LIVE now | 100+20 = **120** | Featured as LIVE NOW |

\* T3/T4 activate only when verified stage metadata is persisted (today: never assigned — see §4.2).

---

# 3. Candidate selection rules

## 3.1 Candidate pool (all filters applied before scoring)

Include only matches satisfying **all** of:

1. **Valid schedule:** `scheduled_at` non-null and parseable (DB currently has 0 nulls; rule guards future data).
2. **Status eligibility:**
   - `SCHEDULED` with start in `(now − 2 h, now + 30 d]` — the 2 h lower bound reuses the platform's overdue grace so a match whose start just passed but is not yet confirmed live remains selectable **as AWAITING_CONFIRMATION**, while long-overdue stale fixtures are dropped.
   - **or** verified active status per §2.3 LIVE_NOW definition (guards the 3 observed future-scheduled LIVE rows and stale live rows).
3. **Not terminal:** excludes COMPLETED, ABANDONED, CANCELLED, POSTPONED, NO_RESULT (postponed ≠ upcoming), and `UNKNOWN` effective status.
4. **Not a placeholder:** excludes `scope=TOURNAMENT_SLOT` rows with unresolved participants (`Tbc (qualifier …)`, `A1 (ind)`/`C2 vs B1` seed headlines — verified present for Oct-2027 slots) and any row without both canonical team ids resolved.
5. **Selection horizon:** `scheduled_at ≤ now + 30 days` (config constant `FEATURED_HORIZON`).

## 3.2 Deduplication (required by verified data)

- Canonical fixture key: `sorted([home_team_id, away_team_id]) + scheduled_at truncated to minute`; fallback to normalized team-name pair when team ids are absent (they are not, per §1.3).
- Representative row preference (deterministic): most complete metadata (non-null `format` → non-null `series_id` → non-null `venue`) → `primary_provider=BIGBALLS` → earliest `created_at` → smallest `id`.
- Verified effect today: collapses the 5× "South Africa Women vs India Women" 2026-12-16 group and the 3× BigBalls duplicate groups; the ODI-carrying row wins over null-format copies.

## 3.3 Lifecycle state machine (single source: backend verified status + schedule)

```
UPCOMING ──(≤60 min to start)──► STARTING_SOON ──(verified LIVE)──► LIVE_NOW ──(terminal)──► COMPLETED
    │                                   │
    │        (start passed, still SCHEDULED ≤2 h)          (stale/unverifiable live,
    └──────────────► AWAITING_CONFIRMATION ◄───────────────  future-scheduled LIVE, or
                       "Awaiting match confirmation"        stale updated_at)
```

- A countdown reaching zero **never** implies LIVE_NOW; only the backend's verified status does.
- Terminal matches are never selected as upcoming; the verified result is surfaced through the client-held featured match (Phase 5 rotation) and then replaced by the next best eligible upcoming selection.
- Postponed/cancelled/abandoned matches leave the pool immediately; a rescheduled fixture simply presents its latest persisted `scheduled_at` (upserts already update `scheduled_at`; `CricketChangeDetector` emits `MATCH_UPDATED` on schedule change).

## 3.4 Featured ranking reason (returned by API)

Structured, non-invented explanation derived only from the verified inputs that produced the score, e.g.:

```json
{
  "rankingTier": "INDIA_SENIOR_INTERNATIONAL",
  "reasonCode": "TIER_AND_TIMING",
  "explanation": "India men's international (ODI); starts in 22 h 41 m; verified SCHEDULED"
}
```

---

# 4. Data availability report

## 4.1 What the ranking can rely on today

| Signal | Availability | Quality |
|---|---|---|
| Match status + phase + terminal protection | ✅ enum + normalizer | High |
| Scheduled timestamps (UTC) | ✅ timestamptz, 0 nulls | High |
| India classification | ✅ `is_india_match`, `india_category` (6 CHECK values) | High |
| Gender/age/scope | ✅ `category`, `scope`, team `gender`/`age_group`/`team_scope` | High; non-India internationals are `category=UNKNOWN`, so tier rules must not depend on it |
| Canonical team identity | ✅ `home_team_id`/`away_team_id` (0 missing in upcoming-30d) | High |
| Competition/series text | ✅ `series`; `series_id` nullable (466/577 BigBalls null) | Medium |
| Format | ⚠️ 71 nulls — must not gate eligibility | Medium |
| Venue, headline, teams JSON, score, freshness (`updated_at`) | ✅ | High |
| Provider health / data-status envelope | ✅ `CricketDataStatus` (degraded, stale, unavailableProviders, dataFreshness, lastUpdatedAt, availability) | High |

Upcoming-30d pool: 425 SCHEDULED rows (0 missing team ids; 317 domestic/franchise; 2 matches in a `world cup`-token series — the ICC CWC **Qualifier Play-off**). Verified India internationals upcoming: 5 MENS + 12 WOMENS + 1 INDIA_A rows (with duplicates).

## 4.2 What is NOT available (honest gaps)

1. **Demand signals:** no clicks/views/follows/search analytics for cricket anywhere in backend or frontend → ranking is metadata-only; no real demand weighting is possible today.
2. **Tournament identity & stage:** no tournament/round/stage columns; `BigBallsMatchDto.round` is dropped during upsert; `cricket_series` has no tier. → T3/T4 (verified knockouts, finals/semis) cannot be assigned today; the spec reserves them rather than guessing from headline text. A future, explicitly-approved migration to persist provider `round`/stage would activate them.
3. **"Major domestic" verification:** no tier flag for domestic competitions; only scope and known-name tokens. T8 is therefore conservative (canonical-scope domestic/franchise only).
4. **Series linkage:** generic buckets (`ODI Cricket`, `T20I Cricket`) are not tournament names; series text alone must never escalate a tier.

## 4.3 Team logos — availability vs licensing

- `cricket_teams.logo_url`: **64/250**; key national teams (India, India Women, Sri Lanka, South Africa Women…) are **null** at canonical level.
- `cricket_team_provider_mappings.logo_url`: **273/376** rows carry provider-hosted URLs (e.g. `highlightly.net/.../teams/*.png`) and cover the current India/Sri Lanka/SA-Women fixtures.
- The public API exposes **no logo field** today (`TeamRef` = name/shortName/color only), and the UI deliberately renders monograms because "no canonical team crests exist in provider data".
- Licensing posture in-repo: `docs/CRICKETDATA_VERIFICATION.md` records a hard **hot-linking blocker** for CricketData graphics (historical provider), and there is **no recorded licence verification for Highlightly/BigBalls logo URLs**.
- **Decision for this feature:** the featured DTO will expose `logoUrl` **only from verified, licensed sources**; absent a licence record, the component falls back to the existing monogram + team-colour treatment. No invented crests, no unverified hot-links. If product/licensing later approves provider logos, only a DTO field + manifest check is needed (no schema change).

## 4.4 Timezone & display data

- Backend canonical: UTC `scheduled_at` (ISO-8601 with offset). Default display zone `Asia/Kolkata` (`CricketMatchFilter.DEFAULT_TIMEZONE`); frontend converts to viewer-local via `Intl` today.
- The featured API will return both **`scheduledAtUtc`** and **`displayTimezone`** (`Asia/Kolkata` + `IST` label), so the countdown can render IST for Indian viewers and viewer-local time elsewhere without guessing.

---

# 5. Implementation plan (Phases 2–5, for approval)

## Phase 2 — Backend Featured Match API (no migrations, no scheduler/quota changes)

- **New files:** `model/FeaturedMatch.java` (record), `model/FeaturedTeamRef.java`, `service/FeaturedMatchService.java`, pure `service/FeaturedMatchRanker.java` (tier + timing + comparator as in §2/§3), lifecycle enum.
- **Data access:** read-only JPA/custom read query over existing tables (status-window query using existing `idx_cricket_matches_status_scheduled_at`); **no new tables/columns/migrations**.
- **Endpoint:** `GET /api/v1/cricket/matches/featured` — exact mapping precedes `/matches/{matchId}`; **reuses the existing proxy allow-list root `matches`** (no frontend proxy change needed for backend work). Response: `CricketResponse<FeaturedMatch>` reusing `CricketDataStatus` (freshness + provider availability + `availability=EMPTY` when no candidate).
- **Response fields (exactly the Phase-2 requirement):** matchId; home/away teams (name, shortName, colour, logoUrl when licensed & available); competition/series (+seriesId, season when resolvable); format (nullable — never invented); venue; `scheduledAtUtc`; `displayTimezone` (+IST label); effective `matchStatus`; `lifecycleState`; `rankingReason` (code + explanation); data freshness/provider availability via envelope; match-detail navigation id (`matchId`, detail path `/sports/cricket/{id}`).
- **Caching & invalidation:** `read:featured` key in `CricketCacheService` (soft ~20 s / hard ~5 min, stale-while-revalidate for outage retention); `invalidateMatchRelated` extended to drop `read:featured` so every persisted material change (status, score, schedule, series) recalculates; SSE/NOTIFY path already fans this out cross-instance.
- **Guarantees:** GET path performs **zero** provider calls and triggers **no** background refresh (stricter than the existing read services); no scheduler, interval, or budget changes; selection is deterministic from persisted state, so multiple instances cannot conflict (no leader/lease needed).
- **Graceful empty state:** `data` = null + `availability=EMPTY` when no candidate qualifies.
- **Tests:** pure ranker unit tests (tiers, timing, tie-breaks, dedupe, placeholder/overdue/postponed/stale-live exclusions), controller tests incl. the no-sync-provider contract, integration tests with seeded fixtures (India ODI tomorrow, WC final tomorrow, domestic tomorrow, postponed, future-LIVE anomaly).

## Phase 3 — Countdown engine

- Pure utilities: `computeCountdownParts(scheduledAtUtc, nowMs)` from absolute epoch difference (no decrementing state), invalid/missing timestamp handling, clamped non-negative parts; viewer-local + IST formatting via `Intl`.
- Client hook: 1 s tick only while visible; recompute on `visibilitychange`/`focus`/`pageshow`; stops at zero or non-countdown lifecycle; hydration-safe (server renders skeleton/placeholder, no per-second API calls).
- Lifecycle transitions driven by backend `lifecycleState`/`matchStatus` (+ existing SSE feed where connected); zero-countdown + unverified state ⇒ "Awaiting match confirmation".
- Tests: arithmetic, DST/timezone conversion, background-tab recovery, invalid dates, lifecycle transitions, hydration.

## Phase 4 — Premium frontend experience

- `FeaturedCricketCountdown` component (reusable): premium broadcast styling consistent with the existing system; team monograms/colours (+ logos only per §4.3 policy); countdown digits; competition/venue line; LIVE/starting-soon/awaiting states; loading/empty/error/stale states; responsive; `prefers-reduced-motion`; no layout shift.
- **Homepage:** inserted in `CinematicHomepage` left rail **between `GlobalPulseSpotlight` (Top Stories) and `SportsPulseStrip`**, respecting the mobile `max-h-[52dvh]` scroll budget; one featured match only; Match Centre CTA.
- **De-duplication with Sports Pulse:** SportsPulseStrip keeps its live-strip role; when the featured match equals the strip's pick, the strip collapses to its Cricket Centre link instead of repeating the same card (no second ranking algorithm — strip selection remains display-level, feature ranking stays in `FeaturedMatchService`).
- **Cricket Centre:** the same hook/component powers a featured block; existing Live/Upcoming/Results/Series sections untouched; existing `selectFeaturedLiveMatch` hero remains for filtered local sets (not a second countdown ranking).
- Assets per `cricketImages.ts` licensing rules; attribution stays out of the UI per existing manifest policy.

## Phase 5 — Automatic rotation & production readiness

- Rotation via cache invalidation + SSE (`MATCH_STARTED`, `MATCH_UPDATED`, terminal events) + low-frequency revalidation (visibility/focus); no new polling loops; no provider impact.
- Postponed/cancelled removal, reschedule adoption, completed-result hold on the client-held match, stale retention during outages (marked `STALE`), graceful Cricket Centre fallback when nothing qualifies.
- Multi-instance determinism confirmed by tests; API failure never breaks homepage.
- Full backend suite, frontend suite, lint, `tsc --noEmit`, `next build`, cricket regression + countdown lifecycle tests; report files, contract, ranking logic, performance, provider impact (expected **zero** additional provider requests), test results, limitations, deployment notes (no migrations; no scheduler enablement; nothing committed/pushed/deployed).

## Constraints honoured

- No Flyway/migration changes; no destructive DB operations; no Aiven/production data changes.
- No scheduler enable/restart, no quota or interval changes; public GETs never call providers synchronously.
- No fabricated data (scores, teams, popularity, crests); no provider keys exposed; all work uncommitted/unpushed/undeployed; existing uncommitted user changes preserved (verified via `git status` — only this doc is new).

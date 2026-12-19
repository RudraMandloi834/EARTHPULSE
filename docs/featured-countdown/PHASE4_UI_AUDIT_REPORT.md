# Phase 4 — Featured Cricket Countdown Final UI and Integration Audit

**Status: complete, uncommitted, awaiting review.**
Scope: audit and targeted polish of the Phase 3 Featured Cricket Countdown on the homepage.
No backend, database, migration, ranking, provider or deployment changes.

---

## 1. Audit findings

The Phase 3 implementation was re-read and exercised against a production build. Five genuine
issues were found; four were fixed and one was recorded as a limitation.

| # | Area | Finding | Decision |
|---|---|---|---|
| 1 | Integration (duplicate) | Sports Pulse's upcoming fallback ran **while the featured selection was still unresolved**. When the featured endpoint answered slower than `/cricket/matches?status=SCHEDULED`, the same fixture rendered inside Sports Pulse and stayed visible next to the countdown card. Reproduced with a 600 ms and 1500 ms featured delay: duplicated fixture visible from `t≈1.48 s` to `t≈1.78 s`. | **Fixed** — the strip waits for the featured resolution. |
| 2 | Integration (requests) | Because of the same race, every homepage load issued a redundant `GET /api/v1/cricket/matches?status=SCHEDULED&limit=5` that was then discarded. | **Fixed** — request no longer issued. |
| 3 | Accessibility (headings) | "Next Big Match" was a `<p>`; the card had no heading, so it was unreachable by heading navigation (`H1` → nothing). | **Fixed** — now `<h2>`, visually identical. |
| 4 | Accessibility (touch) | Footer links were 44 px on mobile but shrank to 36 px at `≥640 px`, inconsistent with the empty/unavailable state (44 px) and the CTA. | **Fixed** — 44 px at every width. |
| 5 | Accessibility (live region) | The switch to "Live now" / "Awaiting confirmation" happened silently for screen-reader users. | **Fixed** — `role="status" aria-live="polite"` on those two panels only. |
| 6 | Honesty (degraded) | With `degraded=true` the compact badge shows only the freshness tier ("Fresh · Just now"); partial provider coverage was conveyed by amber colour alone, i.e. colour-only signalling. | **Fixed** — explicit "Partial data" chip (text). |
| 7 | Failure messaging | `availability=PENDING` renders in the unavailable container (with Retry) but with the honest pending copy. | Kept; no false error claim. |
| 8 | Heading order at 320 px | The spotlight's own empty/loading state emits an `H3` before the card's `H2`. Pre-existing spotlight behaviour, outside this component. | Documented (limitation 3). |

Judged **not** to be issues (no change made): section order, spacing rhythm, borders/backgrounds,
typography scale, contrast, focus rings, reduced-motion handling, hydration, match links,
Cricket Centre links, and per-second network behaviour all already matched the homepage.

---

## 2. Actual changes made and why

All changes are in the four files below. No new visual system, no component rewrite.

### `apps/web/src/components/home/FeaturedCricketCountdown.tsx`
- "Next Big Match" label changed from `<p>` to `<h2>` (match card and empty/unavailable card) —
  heading navigation now reaches the section; classes unchanged so the rendering is pixel-identical.
- Footer links ("Open Match Centre", "Full schedule") now `min-h-[44px]` at all breakpoints
  (was `sm:min-h-[36px]`) — consistent with the other card actions and WCAG 2.5.5 target size.
- `role="status" aria-live="polite"` on the live and awaiting panels — a single announcement when the
  card transitions out of the countdown; the ticking timer keeps `aria-live="off"`.
- New "Partial data" chip when `view.degraded && !view.stale` — degraded coverage is stated in text,
  not colour alone; tooltip clarifies the fixture itself is verified.
- The featured-selection callback is now gated on the first response having settled
  (`if (isLoading) return;`), so "still loading" is never reported as "no featured match".

### `apps/web/src/components/home/SportsPulseStrip.tsx`
- New optional `featuredPending` prop (default `false`, so existing behaviour is unchanged for any
  other caller). While pending, the strip renders its skeleton and **does not fetch**.
- Defensive render guard kept: even if a featured fixture arrives late, the strip refuses to render
  the same match id.
- Effect dependency list extended to `[excludeMatchId, featuredPending]`.

### `apps/web/src/components/home/CinematicHomepage.tsx`
- Homepage state is now `string | null | undefined`, starting at `undefined` ("not reported yet");
  it passes `excludeMatchId={featuredCountdownMatchId ?? null}` and
  `featuredPending={featuredCountdownMatchId === undefined}`.

### `apps/web/src/features/sports/cricketPhase3FeaturedCountdown.test.tsx`
- Two new tests (pending-selection contract, partial-coverage text) and one mock typing fix.

Result: on a normal load the homepage now issues exactly **2** cricket requests
(`/matches/featured`, `/live`) instead of 3, and the featured fixture can never appear twice.

---

## 3. Responsive and accessibility results

Measured on the production build with Chromium (Playwright), stub backend serving a real fixture
(Sri Lanka vs India ODI, 2026-12-19T08:30Z).

### Responsive (no horizontal overflow anywhere)

| Width | `scrollWidth = innerWidth` | Countdown digits clipped | Timer box | IST schedule | Featured requests |
|---|---|---|---|---|---|
| 320 | 320 = 320 | no | 274 × 41 px | 129 px | 1 |
| 390 | 390 = 390 | no | 344 × 41 px | 129 px | 1 |
| 430 | 430 = 430 | no | 384 × 41 px | 129 px | 1 |
| 768 | 768 = 768 | no | 297 × 48 px | 129 px | 1 |
| 1024 | 1024 = 1024 | no | 281 × 48 px | 129 px | 1 |
| 1440 | 1440 = 1440 | no | 434 × 48 px | 129 px | 1 |

- Team names/monograms, `dd hh mm ss` units, venue and schedule all render fully at 320 px; the only
  intentionally truncated element is the explanation line, which keeps a `title` tooltip.
- Section order at every width: Featured (index 61–124) → Sports Pulse (120–183) → CTA (136–199).
- CTA and Sports Pulse remain present and visible at every width; card height at 320 px is 327 px
  (282 px at 390 px).

### Accessibility

- **Heading hierarchy**: `H1` (spotlight headline) → `H2` "Next Big Match" at 390/430/768/1024/1440.
- **Timer**: `role="timer"`, `aria-live="off"`, and an `aria-label` spelling out
  "N days N hours N minutes N seconds remaining" — no per-second announcements.
- **Live regions**: only the terminal state panels announce (`role="status"`, `aria-live="polite"`).
- **Keyboard/focus**: the match link receives a visible ring
  (`outline: solid 2px`, `box-shadow 0 0 0 2px rgba(56,189,248,0.6)`, `:focus-visible` true).
- **Touch targets**: both footer links measure 44 px at 320/430/768/1440; the empty/unavailable
  "Cricket Centre" link and the CTA are 44 px as well.
- **Reduced motion**: with `prefers-reduced-motion: reduce`, transition-property becomes `none` on
  the card's links and the card contains **0** running animations (`animation-name: none`).
- **Contrast** (WCAG ratios computed on the card surfaces):

| Pair | Ratio | Use |
|---|---|---|
| `#F4F7FF` on `#0D1422` | 17.18:1 | team names |
| `#A5B2C8` on `#0D1422` | 8.60:1 | body text |
| `#38BDF8` on `#0D1422` | 8.60:1 | section label / links |
| `#7DD3FC` on `#0D1422` | 11.05:1 | match link, "Upcoming" chip |
| `#FCD34D` on amber tint | 11.33:1 | stale/awaiting/partial chips |
| `#34D399` on green tint | 7.81:1 | "Live now" chip |
| `#7C8CA8` on `#070C17` | 5.75:1 | 9–10 px unit labels |
| `#7C8CA8` on `#0D1422` | 5.41:1 | 11 px secondary text |

All pass AA; the smallest text still clears 4.5:1.

---

## 4. Lifecycle-state verification

Each state was forced through request interception on the production build (390 × 844) and the
rendered result inspected.

| State | Card | Chip / copy | Timer | Announcement | Overflow | Console errors |
|---|---|---|---|---|---|---|
| `UPCOMING` | countdown card | "Upcoming" | 02/23/06/48 | none (off) | no | 0 |
| `STARTING_SOON` | countdown card | "Starting soon" | yes | none (off) | no | 0 |
| `LIVE_NOW` | countdown card | "Live now" + "Verified live" panel | hidden | polite | no | 0 |
| `AWAITING_CONFIRMATION` | countdown card | "Awaiting confirmation" + awaiting panel | hidden | polite | no | 0 |
| Countdown reaching zero | countdown card | "Awaiting confirmation" (never "Live") | hidden | polite | no | 0 |
| `EMPTY` | compact entry | "No upcoming match with a confirmed start time is available yet." + Cricket Centre | – | – | no | 0 |
| `PENDING` | compact entry + Retry | "Updating upcoming cricket fixtures in the background." | – | – | no | 0 |
| `UNAVAILABLE` | compact entry + Retry | "Upcoming countdown is temporarily unavailable." | – | – | no | 0 |
| Stale (`stale`/`STALE`) | countdown card | "Stale" chip, data retained | yes | – | no | 0 |
| Degraded (`degraded=true`) | countdown card | "Partial data" chip + badge | yes | – | no | 0 |
| HTTP 503 | compact entry + Retry | unavailable copy | – | – | no | network log only |
| Retry | unavailable → countdown | recovers after second attempt | yes | – | no | 0 |

No state implies the match has started: "Live now" is rendered only for backend `LIVE_NOW`, and a
reached-zero countdown produces "Awaiting confirmation" with a single bounded revalidation.

---

## 5. Regression tests and exact results

| Check | Command | Result |
|---|---|---|
| Phase 3 suite | `npx vitest run src/features/sports/cricketPhase3FeaturedCountdown.test.tsx` | **19 passed** |
| Cricket + homepage suites | `npx vitest run src/features/sports src/components/home` | **138 passed / 17 files** |
| Full frontend suite | `npx vitest run` | **679 passed / 71 files, 0 failed** |
| Lint | `npm run lint` | **No ESLint warnings or errors** |
| TypeScript | `npx tsc --noEmit` | 0 errors in changed files; 137 pre-existing errors remain in untouched files (`smoke.test.ts`, `newsRoutes.test.ts`, news/location/globe tests) |
| Production build | `npm run build` | **Succeeded** — `/` 27.3 kB, 153 kB first load |

New assertions added this phase:
- the strip renders a skeleton and does not fetch while `featuredPending`;
- the strip's effect is keyed on `[excludeMatchId, featuredPending]` and still blocks a late duplicate;
- the countdown reports only after `isLoading` is false;
- the homepage starts unresolved and passes both props;
- degraded coverage is rendered as text ("Partial data"), not colour alone.

Build note: `npm run build` inside the working tree now fails intermittently while "Collecting page
data" for unrelated routes, because a `next dev` server (port 3000, started outside this session)
writes the same `.next` directory. The audit therefore built an isolated copy (source rsynced,
`node_modules` symlinked, own `.next`): **exit 0, `✓ Compiled successfully`**. No source change was
needed and the shared `.next` was not modified.

---

## 6. Browser verification

Production build (`next start` on port 3101) with `BACKEND_API_URL` pointed at a **local read-only
stub** serving a real fixture read from the development database. The real cricket backend was never
contacted by any verification request.

| Check | Desktop 1440×900 | Mobile 390×844 |
|---|---|---|
| Horizontal overflow | none (1440 = 1440) | none (390 = 390) |
| Countdown ticking (1 s local clock) | yes | yes |
| Section order | Featured → Sports Pulse → CTA | same |
| CTA / Sports Pulse visible | yes / yes | yes / yes |
| Featured requests per load | **1** | **1** |
| All cricket requests same-origin | yes (`/api/v1/cricket/*` only) | yes |
| Console errors / hydration warnings | 0 / 0 | 0 / 0 |

Additional checks:
- **Widths** 320 / 390 / 430 / 768 / 1024 / 1440: no overflow, no clipped digits (see §3).
- **Duplicate race**: with the featured response delayed 0 / 600 / 1500 ms, sampled every 35 ms for
  2.6 s — **0 duplicate samples** after the fix (1 duplicate window before it).
- **Request footprint** over 5 loads: `matches/featured` + `live?limit=5` only (the redundant
  `matches?status=SCHEDULED` call is gone).
- **Fallback preserved**: when the featured endpoint reports `EMPTY`/`UNAVAILABLE`/503, the strip does
  fetch its own upcoming fallback, so the homepage is never blank (timeline: card empty at ≈231 ms,
  strip populated at ≈467 ms).
- **Navigation**: "Open Match Centre" → `/sports/cricket/3a965379-…` (200, match page renders);
  "Cricket Centre" → `/sports/cricket` (200); "Full schedule" → `/sports/cricket?tab=upcoming` (200).
- **Degraded rendering**: "Partial data" chip visible at 320 px and 390 px without overflow.

Screenshots: `/tmp/opencode/p4-home-{320,390,430,768,1024,1440}.png`,
`/tmp/opencode/p4-card-{320,390}.png`, `/tmp/opencode/p4-card-empty-320.png`,
`/tmp/opencode/p4-card-unavailable-320.png`, `/tmp/opencode/p4-degraded-{320,390}.png`.

---

## 7. Remaining limitations

1. **Homepage spacing rhythm**: the card sits in the existing `space-y-1.5` stack; on very small
   phones the header cluster wraps to two rows when both freshness and status chips are present
   (by design via `flex-wrap`, no clipping).
2. **Homepage sub-section headings**: only the featured section is now an `H2`. Sports Pulse keeps its
   existing `<p>` label (out of scope: no Sports Pulse redesign in this phase).
3. **Spotlight heading order at 320 px**: the spotlight's own loading state renders `H3`
   ("Initializing Earth Observation") before the card's `H2`. Pre-existing, owned by the spotlight.
4. **Explanation line** is truncated with a `title` tooltip at narrow widths; full text is available
   on hover only.
5. **Sports Pulse waits** for the featured resolution, so the strip's first paint is delayed by the
   featured request (measured ≈0.3–0.6 s with the local stub; bounded by the API timeout). This is
   deliberate: it removes the duplicate and the redundant request.
6. **Compact badge** shows the freshness tier, not the unified state; partial coverage is now
   additionally stated by the "Partial data" chip. The shared badge component itself was not changed.
7. **Client clock**: countdown accuracy still depends on the device clock; the backend UTC instant
   remains the source of truth.

---

## 8. Provider quota confirmation

- No Big Balls or Highlightly request was made from the browser, the build, tests or verification.
  All cricket traffic is same-origin `/api/v1/cricket/*` proxy traffic, and every browser run used a
  local stub as the upstream.
- The only non-local hosts contacted by the page were the pre-existing globe tile services
  (`server.arcgisonline.com`, `gibs.earthdata.nasa.gov`), unrelated to cricket providers.
- The backend process on port 8080 was already running before this phase (started outside this
  session); it was not started, restarted, reconfigured or called by any verification step.

## 9. Change-scope confirmation

- No backend source changes, no database changes, no migrations.
- No changes to ranking policy or featured-match selection.
- No automatic rotation introduced.
- No changes to Cricket Centre tabs, match details, or Sports Pulse ranking logic.
- No commits, pushes or deployments.
- Only four files changed, all frontend:
  `FeaturedCricketCountdown.tsx`, `SportsPulseStrip.tsx`, `CinematicHomepage.tsx`,
  `cricketPhase3FeaturedCountdown.test.tsx` (verified by mtime: no backend/infrastructure file was
  touched after the phase began).
- All pre-existing user changes and untracked files were preserved.

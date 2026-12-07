# Phase 14D-1 Completion Report — Global Neon Orbit Theme System

**Date:** 2026-12-05  
**Baseline Commit:** `3a50838` (`main`)  
**Scope:** Global Neon Orbit visual design system across `apps/web` (theme tokens, reusable gradient borders/buttons, navigation, search, cards, news/weather/hazard panels, mobile sheets, and Story Glow sprites).  
**Out of Scope (Deferred):** New cinematic homepage layout and automatic headline rotation remain deferred to the subsequent homepage layout phase.

---

## 1. Theme Audit & Centralized Tokens

An audit of `apps/web/src/styles/globals.css`, `apps/web/tailwind.config.ts`, UI primitives, layout chrome, drawers, and Cesium Story Glow sprites identified legacy `#080B10` / `#0D121A` / `#121A24` / `#192330` / `#293545` / `#75D8E8` / `#A78BFA` / `#F1F5F9` / `#94A3B8` hardcoded colors across components.

Centralized semantic tokens were defined in `apps/web/src/styles/globals.css` (`:root`) and mirrored in `apps/web/tailwind.config.ts`:

- **Surfaces & Backgrounds:**
  - Main background (`--ep-bg-main`, `midnight-950`): `#050711`
  - Secondary / Elevated header & dropdown surface (`--ep-bg-secondary`, `midnight-900`): `#080D18`
  - Card glass surface (`--ep-bg-card`, `midnight-800`): `#0D1422`
  - Elevated interactive / chip surface (`--ep-bg-elevated`, `midnight-700`): `#121B2C`
- **Borders:**
  - Primary border (`--ep-border-primary`): `#26344A`
  - Muted border (`--ep-border-muted`): `#1B2638`
- **Neon Accents:**
  - Electric Cyan (`--ep-accent-cyan`): `#38BDF8`
  - Electric Blue (`--ep-accent-blue`): `#3B82F6`
  - Electric Violet (`--ep-accent-violet`): `#8B5CF6`
  - Magenta (`--ep-accent-magenta`): `#D946EF`
  - Neon Pink (`--ep-accent-pink`): `#F472D0`
- **Typography & Semantic Status:**
  - Primary text (`--ep-text-primary`): `#F4F7FF`
  - Secondary text (`--ep-text-secondary`): `#A5B2C8`
  - Severe/Breaking semantic status tokens (`red` / `amber` / `emerald`) preserved for alert and hazard readability.

---

## 2. Gradient Border & Primary Action System

Defined reusable utilities inside `@layer components` in `apps/web/src/styles/globals.css`:

- **`.ep-glass-card`**: High-contrast `#0D1422` translucent glass surface keeping `backdrop-filter: blur(20px) saturate(140%)` intact (verified by `LocationFlipCard.test.ts`).
- **`.ep-gradient-border` & `.ep-gradient-border-active`**: Subtle CSS mask-composite `blue -> violet -> pink` gradient border reserved intentionally for selected cards, active navigation/tab toggles, active globe layer switches, and primary feature containers rather than every static element.
- **`.ep-btn-primary`**: Blue-to-violet primary CTA treatment used for focal actions (`View Stories`, `Open Intelligence`, primary confirm buttons).

### Positioning Cascade Fix During Verification

Live Playwright inspection on the production bundle caught a CSS cascade conflict when `.ep-gradient-border, .ep-gradient-border-active { position: relative; }` was initially placed outside Tailwind `@layer`, causing unlayered `position: relative` to override Tailwind `fixed` on `FloatingStoryCard` (shifting `cardBox.y` out of the viewport) and `absolute` on the `LocationFlipCard` segmented toggle indicator. Wrapping `.ep-gradient-border`, `.ep-gradient-border-active`, `.ep-glass-card`, and `.ep-btn-primary` inside `@layer components` restored normal Tailwind utility precedence (`cardBox.y = 468`, `mobileCardBox.y = 561`, aligned pill indicator).

---

## 3. Component & Story Glow Updates

Updated across desktop and mobile without altering API contracts, backend database schema, or cluster importance ranking:

- **Navbar, Search & HUD Controls**: `Header.tsx`, `LocationSearch.tsx`, `GlobeControls.tsx`, `GlobeLayerControls.tsx`, `TimeScrubberHUD.tsx`, `page.tsx`.
- **Shared UI Primitives**: `Button.tsx`, `Card.tsx`, `Badge.tsx`, `DarkSelect.tsx`, `ResponsiveSheet.tsx` (opaque `#080D18`/`#0D1422` menus/dropdowns and `#F4F7FF` readable option text).
- **Cards, News & Environmental Drawers**: `FloatingStoryCard.tsx`, `NewsArticleCard.tsx`, `NewsDrawer.tsx`, `EnvironmentalDetailPanel.tsx`, `WeatherAtmosphere.tsx`, `EventListDrawer.tsx`.
- **Story Glow Palette (`storyGlowSprites.ts` & `CesiumGlobe.tsx`)**: Mapped default activity clusters to Electric Cyan (`#38BDF8`) / Electric Blue (`#3B82F6`), selected/focused clusters to Electric Violet (`#8B5CF6`), and subtle Neon Pink (`#F472D0`) highlights strictly on grounded emphasis states. Preserved tier sizing, opacity decluttering, and `CesiumGlobe` `ResizeObserver` guardrails.

---

## 4. Files Modified & Added

**Modified (`apps/web`):**
- `apps/web/src/styles/globals.css`
- `apps/web/tailwind.config.ts`
- `apps/web/src/app/page.tsx`
- `apps/web/src/components/ui/Badge.tsx`
- `apps/web/src/components/ui/Button.tsx`
- `apps/web/src/components/ui/Card.tsx`
- `apps/web/src/components/ui/DarkSelect.tsx`
- `apps/web/src/components/ui/ResponsiveSheet.tsx`
- `apps/web/src/components/layout/Header.tsx`
- `apps/web/src/components/layout/LocationSearch.tsx`
- `apps/web/src/components/globe/CesiumGlobe.tsx`
- `apps/web/src/components/globe/FloatingStoryCard.tsx`
- `apps/web/src/components/globe/GlobeControls.tsx`
- `apps/web/src/components/globe/GlobeLayerControls.tsx`
- `apps/web/src/components/globe/storyGlowSprites.ts`
- `apps/web/src/components/news/NewsArticleCard.tsx`
- `apps/web/src/components/news/NewsDrawer.tsx`
- `apps/web/src/components/weather/EnvironmentalDetailPanel.tsx`
- `apps/web/src/components/weather/WeatherAtmosphere.tsx`
- `apps/web/src/components/events/EventListDrawer.tsx`
- `apps/web/src/components/timeline/TimeScrubberHUD.tsx`

**Added:**
- `apps/web/src/styles/neonOrbitTheme.test.ts` — Unit test verifying Neon Orbit CSS token definitions, gradient utilities inside `@layer components`, and `tailwind.config.ts` color palette tokens.
- `docs/phase_14d1_neon_orbit_theme_completion_report.md`

---

## 5. Verification Results

All automated checks and live Chromium browser runs executed cleanly against the final codebase:

1. **Frontend Unit Tests (`npm --prefix apps/web test`):**
   - `25` test files passed, `295` tests passed, `0` failed.
2. **ESLint (`npm --prefix apps/web run lint`):**
   - Exited `0` with zero ESLint warnings or errors.
3. **Production Build (`npm --prefix apps/web run build`):**
   - Exited `0`.
4. **Backend Maven Suite (`mvn -f services/api/pom.xml test -o`):**
   - `459` tests run, `0` failures, `0` errors, `0` skipped (`BUILD SUCCESS`).
5. **Live Headless Chromium Verification (`verify_neon_orbit.mjs` & `verify_phase14a.mjs` against production `:3001` build):**
   - **Desktop (`1440×900`)**: `bodyBg = rgb(5, 7, 17)`, `--ep-bg-main = #050711`; Story Glow selection anchored cleanly in viewport (`cardBox = { x: 675, y: 468, width: 352, height: 271 }`), `tetherPresent = true`, `cardClosedAfterEsc = true`, `layerToggleOk = true`, `searchFlipOpened = true`, `consoleErrors = []`, `pageErrors = []`.
   - **Mobile (`390×844`)**: `horizontalOverflow = false`, bottom-sheet story card positioned inside viewport (`mobileCardBox = { x: 12, y: 561, width: 366, height: 271 }`), mobile menu sheet readable with opaque Neon Orbit surface, `consoleErrors = []`, `pageErrors = []`.
   - **Reduced Motion (`prefers-reduced-motion: reduce`)**: `matchesReduce = true`, `hasMotionReduceClass = true`, `consoleErrors = []`, `pageErrors = []`.
   - **Visual Screenshot Inspection**: Verified rendered desktop story card, Tokyo location card toggle alignment, and mobile story card layout in post-fix Chromium captures.

---

## 6. Remaining Work for Homepage Layout

The next phase can now build directly on top of the Neon Orbit design system (`--ep-*` tokens, `.ep-gradient-border`, `.ep-btn-primary`, and Tailwind `midnight.*` / `neon.*` utilities) to implement the cinematic homepage layout foundation and interactive landing experience without touching core theme tokens.

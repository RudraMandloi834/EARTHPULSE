# Phase 14D-1 UI Audit Report — Global Neon Orbit Theme & Homepage Architecture

**Date:** 2026-12-05  
**Audited Commit:** `fe935d2` (`main`)  
**Audited Live Server:** `http://localhost:3000` (`next-server` PID `349575`, started `2026-12-05 14:08:41`)  
**Status:** Audit only — no source code modified, no commit or deployment performed.

---

## 1. Executive Summary & Actual Implementation Status

1. **Are Phase 14D-1 changes in the current branch?**  
   **Partially.** Commit `fe935d2` (`feat(ui): implement global Neon Orbit theme system (Phase 14D-1)`) is present on `main`, and the local Next.js server on `:3000` is serving it (`curl http://127.0.0.1:3000` confirms `#050711` background and `#26344A` borders in `<header>`).  
   However, the localhost screenshot perception ("old dark navy/cyan navbar, no visible gradient, still full-screen globe") matches reality for three concrete reasons:
   - **Zero separation of Homepage vs. Live Platform:** `/` still renders the full-screen Cesium globe platform directly.
   - **Gradient accents are hidden behind closed states:** `.ep-gradient-border`, `.ep-gradient-border-active`, and `.ep-btn-primary` are almost exclusively mounted inside closed drawers/popovers (`NewsDrawer`, `FloatingStoryCard`, `EnvironmentalDetailPanel`, open `Header` dropdowns, open `Layers` button). Nothing visible in the default resting viewport showcases the blue → violet → pink Neon Orbit identity.
   - **Resting Navbar & Leftover Secondary Views still read Dark Navy + Cyan:** The default resting navbar uses dark `#050711` / `#0D1422` fills, `#26344A` slate-blue borders, and `#38BDF8` cyan icons; several secondary drawers and intelligence views were untouched in `fe935d2` and still contain Tailwind `slate-*`, `cyan-*`, and `sky-*` hardcoded classes.

2. **Were centralized neon theme tokens created and used?**  
   - **Created:** Yes, in `apps/web/src/styles/globals.css` (`:root` variables `--bg-main: #050711`, `--bg-secondary: #080D18`, `--bg-card: #0D1422`, `--bg-card-elevated: #121B2C`, `--border-default: #26344A`, `--border-muted: #1B2638`, `--accent-cyan: #38BDF8`, `--accent-blue: #3B82F6`, `--accent-violet: #8B5CF6`, `--accent-magenta: #D946EF`, `--accent-pink: #F472D0`, `--text-primary: #F4F7FF`, `--text-secondary: #A5B2C8`), mirrored in `apps/web/tailwind.config.ts` (`midnight.*`, `pulse.*`, `neon.*`, and `slate.primary/secondary/muted`), with `@layer components` utilities `.ep-glass-card`, `.ep-gradient-border`, `.ep-gradient-border-active`, and `.ep-btn-primary`.
   - **Adoption Gap:** Components updated in `fe935d2` mostly replaced legacy hex literals with *new* inline hex literals (`bg-[#0D1422]`, `border-[#26344A]`, `text-[#38BDF8]`) rather than `neon-*` / CSS custom properties; shared primitives (`ui/Card.tsx`, `ui/Button.tsx`) are barely used across the app (`Card` is only imported by `WebGLFallback.tsx`).

---

## 2. Exact Files Responsible & Remaining Legacy Colors

### A. Navbar, Search & Controls (Visible on Initial Load)
- `apps/web/src/components/layout/Header.tsx`
  - Lines `204–271`: Resting `<header>` (`border-[#26344A]/80 bg-[#050711]/90`), logo container (`border-[#26344A] bg-[#0D1422] text-[#38BDF8]`), resting `Global News` button (`border-[#26344A] bg-[#0D1422]` + cyan `Newspaper` icon), and resting `More` button (`border-[#26344A] bg-[#0D1422] text-[#A5B2C8]`) show **no violet/magenta/pink accent or gradient border at rest**. Gradient styling only appears when `isNewsDrawerOpen` or `showMoreMenu` is true (lines `247`, `266`, `331`).
- `apps/web/src/components/layout/LocationSearch.tsx`
  - Resting search input uses dark surface + cyan/neutral affordances with no gradient focus treatment.
- `apps/web/src/components/globe/GlobeControls.tsx`
  - Lines `78–136`: Toolbar renders plain `border-[#26344A] bg-[#0D1422]/90` and `#38BDF8` cyan hover states; `.ep-gradient-border-active` is only shown when `isLayersOpen` is true (line `129`).
- `apps/web/src/app/layout.tsx`
  - Line `16`: `selection:bg-pulse-cyan` (`#38BDF8`) and `bg-midnight`.

### B. Components With Untouched Hardcoded Legacy Colors (`slate-*` / `cyan-*` / `sky-*` / `#080B10`)
- `apps/web/src/components/geo/GeographicIntelligenceView.tsx` (**Untouched in `fe935d2`**)
  - **91 occurrences** of `bg-slate-900`, `bg-slate-950`, `bg-slate-800`, `border-slate-700`, `border-slate-800`, `border-cyan-500/20`, `border-cyan-400`, `text-cyan-300`, `text-cyan-400`, `text-slate-100`, `text-slate-300`, `text-slate-400`, `text-slate-500`.
- `apps/web/src/components/intelligence/EventIntelligenceDrawer.tsx` (**Untouched in `fe935d2`**)
  - Lines `59`, `947`, `954`, `963`, `973`, `979`, `1011`: Uses `text-cyan-400`, `border-cyan-500/40 bg-cyan-500/15 text-cyan-300`, `border-slate-700 bg-slate-800/60 text-slate-400`, `text-sky-300 border-sky-500/30 bg-sky-500/10`, plus `border-midnight-subtle` and `text-pulse-cyan` throughout.
- `apps/web/src/components/news/NewsDrawer.tsx` (**Partially migrated — 2 leftover lines**)
  - Line `214`: `bg-slate-700/40 text-slate-300 border-slate-600/40`
  - Line `825`: Legacy solid cyan button (`bg-[#38BDF8] ... text-[#080B10] hover:bg-[#7DD3FC]`) instead of `.ep-btn-primary`.
- `apps/web/src/components/news/HistoricalArchiveView.tsx` (**Untouched in `fe935d2`**)
  - Line `267`: `bg-pulse-cyan text-slate-900 font-bold`; lines `171–450` rely on `text-pulse-cyan`, `bg-midnight-surface`, and `border-midnight-subtle`.
- `apps/web/src/components/events/EventDetailPanel.tsx` (**Untouched in `fe935d2`**)
  - Lines `88–295`: Entire panel uses `bg-midnight-surface`, `border-midnight-subtle`, and `text-pulse-cyan`, with no Neon Orbit gradient border or primary gradient button.
- `apps/web/src/components/events/EventListDrawer.tsx` (**Minimal change in `fe935d2`**)
  - Search box, tabs, filter pills, and event rows still rely on `border-midnight-subtle`, `bg-midnight-elevated`, and `text-pulse-cyan`.
- `apps/web/src/components/intelligence/GlobalSituationSummary.tsx` (**Untouched in `fe935d2`**)
  - Uses `border-midnight-subtle bg-midnight/85` and `text-pulse-cyan`.
- `apps/web/src/components/globe/GlobeContainer.tsx`, `GlobePlaceholder.tsx`, `WebGLFallback.tsx` (**Untouched in `fe935d2`**)
  - Loading/fallback containers use cyan-only glows (`bg-pulse-cyan/10`, `border-pulse-cyan/40`, `shadow-glow-cyan`).
- `apps/web/src/components/ui/DarkSelect.tsx`
  - Docstring line `28` still references legacy `#F1F5F9` (component styles are updated).

---

## 3. Current Route Behavior & Homepage Architecture Findings

Inspection of `apps/web/src/app` confirms:
- **Existing App Router pages:** Only `apps/web/src/app/page.tsx` (plus `apps/web/src/app/layout.tsx` and `/api/v1/news/**` route handlers).
- **No separate routes:** There is no `/platform`, `/live`, or `/globe` route. The homepage and the Live Platform are **combined on `/`**.
- **Root route `/` (`apps/web/src/app/page.tsx`):** Immediately mounts `<Header />` and `<GlobeContainer />` full-screen (`h-screen w-screen`), along with `<TimeScrubberHUD />`, `<EnvironmentalDetailPanel />`, `<FloatingStoryCard />`, `<NewsDrawer />`, `<EventListDrawer />`, `<EventIntelligenceDrawer />`, and `<EventDetailPanel />`.
- **Missing Homepage Components:**
  1. Split-screen cinematic hero homepage layout
  2. Top-story spotlight module on the landing screen
  3. **Launch Live Platform** CTA navigating cleanly into the full interactive globe platform
  4. Route separation between landing homepage (`/`) and live interactive globe workspace (`/platform` or `/globe`)
  *(Note: An uncommitted early homepage draft `CinematicHomeIntro.tsx` was previously moved out of the repository into scratch before `fe935d2` was committed.)*

---

## 4. Recommended Correction Order

1. **Complete Theme Migration & Resting Visual Identity (Finish Phase 14D-1 properly):**
   - Replace remaining `slate-*` / `cyan-*` / `sky-*` / `#080B10` classes in `NewsDrawer.tsx`, `GeographicIntelligenceView.tsx`, `EventIntelligenceDrawer.tsx`, `HistoricalArchiveView.tsx`, `EventDetailPanel.tsx`, `EventListDrawer.tsx`, `GlobalSituationSummary.tsx`, `GlobePlaceholder.tsx`, `GlobeContainer.tsx`, and `WebGLFallback.tsx` with Neon Orbit tokens (`bg-neon-*`, `border-neon-*`, `.ep-gradient-border`, `.ep-btn-primary`).
   - Add visible, restrained Neon Orbit accents to the resting top navbar (`Header.tsx` brand mark / subtle gradient hairline / primary CTA styling) and `LocationSearch.tsx` focus ring so the blue → violet → pink identity is unmistakable on first paint.

2. **Extract the Live Platform into a Reusable Workspace & Separate Routes:**
   - Extract the current full-screen globe + intelligence HUD from `apps/web/src/app/page.tsx` into a dedicated component (e.g., `LivePlatformWorkspace.tsx`) and mount it at a dedicated route (`/platform` or `/globe`, e.g., `apps/web/src/app/platform/page.tsx`).
   - Ensure `Header.tsx` supports navigation back to `/` (Home) and direct platform actions consistently across both routes.

3. **Implement the Split-Screen Cinematic Homepage at `/` (`apps/web/src/app/page.tsx`):**
   - Build the dark obsidian (`#050711`) split-screen homepage using Neon Orbit typography, `.ep-gradient-border` accent surfaces, and `.ep-btn-primary` CTAs.
   - Include a Top-Story Spotlight fed from live first-party news / cluster APIs, a hero globe visualization preview on the visual half, and a clear **Launch Live Platform** CTA linking to `/platform`.

4. **End-to-End Verification & Cleanup:**
   - Verify `/` (homepage) and `/platform` (live globe) in headless Chromium (`1440×900`, `390×844`, and `prefers-reduced-motion: reduce`), re-run Vitest, ESLint, and Next.js production build, then restart localhost on the updated production bundle before final sign-off.

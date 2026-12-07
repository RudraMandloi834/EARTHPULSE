# Cinematic Split-Screen Homepage & Global Pulse Implementation Report

**Date:** 2026-12-05  
**Baseline Commit:** `ac4d051` (`main`)  
**Live Localhost Server:** `http://localhost:3000` (Production Next.js build verified running)  
**Scope:** Route separation (`/` vs `/platform`), cinematic Neon Orbit split-screen homepage layout, real-news auto-rotating Global Pulse spotlight, and interactive Cesium globe reuse.

---

## 1. Architecture & Route Separation

1. **Preserved Full Live Platform at `/platform`:**
   - Extracted the complete full-screen globe platform workspace from `apps/web/src/app/page.tsx` into `apps/web/src/components/platform/LivePlatformWorkspace.tsx`.
   - Mounted `<LivePlatformWorkspace />` at `apps/web/src/app/platform/page.tsx` (`/platform`), preserving CesiumJS `GlobeContainer`, Story Glow clusters, `FloatingStoryCard`, `LocationSearch`, `EnvironmentalDetailPanel` (Weather | News), `NewsDrawer`, `EventListDrawer`, `EventIntelligenceDrawer`, and `EventDetailPanel`.
   - Added deep-link query support on `/platform` (`?panel=news`, `?clusterId=...`, `?country=...`, `?category=...`) so story actions on the homepage transition smoothly into `/platform`.
   - Added an **Overview Home** navigation item linking back to `/` inside `apps/web/src/components/layout/Header.tsx`.

2. **New Cinematic Split-Screen Homepage at `/`:**
   - Updated `apps/web/src/app/page.tsx` to render `<CinematicHomepage />` (`apps/web/src/components/home/CinematicHomepage.tsx`).
   - **Desktop (`1440×900`):** Left editorial & spotlight rail measures `37%` width (`532px`), right interactive Cesium globe viewport measures `63%` width (`907.2px × 900px`) with subtle obsidian edge blending (`#050711`).
   - **Mobile (`390×844`):** Compact top intro + Global Pulse card + primary CTA occupies `319px` height, keeping the interactive Earth globe stage cleanly visible above the fold (`526px` height, `62%` of initial viewport) with zero horizontal overflow.

---

## 2. Auto-Rotating Global Pulse Spotlight (`GlobalPulseSpotlight.tsx`)

Implemented `apps/web/src/components/home/GlobalPulseSpotlight.tsx` powered strictly by verified processed articles fetched from `/api/v1/news/feed`:

- **Real Grounded Fields:** Displays sanitized article headline (`<h1>`), category badge, location label (when present in DB record), concise summary excerpt, source attribution (`publisherName` / `publisherDomain`), relative published age, corroboration outlet count badge (`> 1`), and safe `http(s)` `Read` link.
- **Rotation & Controls:** Auto-rotates every **`4500ms` (`GLOBAL_PULSE_INTERVAL_MS`)** across up to 10 top-ranked verified articles with **Previous** (`pulse-prev-btn`), **Pause / Resume** (`pulse-play-pause-btn`), **Next** (`pulse-next-btn`), dot step indicators, and an animated blue → violet → pink Neon Orbit progress bar (`ep-pulse-bar-animate` in `apps/web/src/styles/globals.css`, honoring `prefers-reduced-motion: reduce`).
- **Camera Stability:** Headline rotation updates local spotlight state only and never modifies Cesium globe camera coordinates or remounts `<GlobeContainer>`.
- **Graceful Fallback:** Renders an honest offline/empty state (`home-spotlight-fallback`) with a `Retry Feed` action when the first-party feed is unavailable or empty—zero fabricated headlines or metrics.

---

## 3. Globe Reuse, Icons & Neon Orbit Theme

- **Single Cesium Viewer Architecture:** `CinematicHomepage.tsx` mounts the existing `<GlobeContainer>` once (`storyClusters`, `FloatingStoryCard`, `GlobeControls`, drag/zoom/rotation preserved).
- **Neon Orbit Theme & App Icon:** Applied `#050711` / `#080D18` / `#0D1422` dark obsidian surfaces, `.ep-gradient-border` subtle `#38BDF8 -> #8B5CF6 -> #F472D0` outlines, and `.ep-btn-primary` CTA treatment (`Launch Live Platform`), and added `apps/web/src/app/icon.svg` to eliminate browser `/favicon.ico` 404 console errors.

---

## 4. Files Added & Modified

**Added:**
- `apps/web/src/app/platform/page.tsx`
- `apps/web/src/app/icon.svg`
- `apps/web/src/components/platform/LivePlatformWorkspace.tsx`
- `apps/web/src/components/home/CinematicHomepage.tsx`
- `apps/web/src/components/home/GlobalPulseSpotlight.tsx`
- `apps/web/src/components/home/CinematicHomepage.test.ts`
- `docs/cinematic_homepage_implementation_report.md`

**Modified:**
- `apps/web/src/app/page.tsx`
- `apps/web/src/components/layout/Header.tsx`
- `apps/web/src/styles/globals.css`

---

## 5. Verification Results (Post-Final Edit)

1. **Frontend Unit Tests (`npm --prefix apps/web test`):**
   - `26` test files passed, **`300` tests passed**, `0` failed.
2. **Frontend Lint (`npm --prefix apps/web run lint`):**
   - Exited `0` with zero ESLint warnings or errors.
3. **Production Build (`npm --prefix apps/web run build`):**
   - Exited `0`; built `/` (`5.51 kB`, `145 kB` First Load JS), `/platform` (`33.2 kB`, `173 kB` First Load JS), `/icon.svg`, and all API routes.
4. **Live Playwright Verification on `http://localhost:3000`:**
   - **Desktop (`1440×900`):**
     - Split geometry: `railWidthPct = 37%`, `stageWidthPct = 63%`, canvas `907.2px × 900px`, `ctaVisible = true`, `horizontalOverflow = false`.
     - Real spotlight story rendered (`"Pilot rescued after US fighter jet downed in Strait of Hormuz"`, `Business & Economy`, `BBC News`).
     - Next, Previous, auto-rotation (`4.5s`), Pause toggle (`aria-pressed="true"` held headline steady past `4.8s`), interactive globe drag, and Story Glow `FloatingStoryCard` (`storyCardOpenedOnHome = true`) all verified.
     - `Launch Live Platform` navigated cleanly to `http://localhost:3000/platform`, where Bengaluru Location News loaded `30` articles.
   - **Mobile (`390×844`):**
     - Left/top rail `319px` (`ctaBottom = 306px`), interactive globe stage `526px` visible immediately (`stageTop = 319px`, `globeVisibleAboveFold = true`), `horizontalOverflow = false`, CTA navigation to `/platform` succeeded.
   - **Platform Regression (`verify_phase14a.mjs` on `http://localhost:3000/platform`):**
     - `initialClusterCount = 12`, desktop `cardBox = { x: 678, y: 497, width: 352, height: 271 }`, `tetherPresent = true`, `cardClosedAfterEsc = true`, `layerToggleOk = true`, `searchFlipOpened = true`, mobile `mobileCardBox = { x: 12, y: 583, width: 366, height: 249 }`, reduced motion (`hasMotionReduceClass = true`), `failedUrls = []`, **`consoleErrors = []`**, **`pageErrors = []`**.
   - **Screenshots Visually Inspected:** Verified desktop `/` split-screen (`1440x900-homepage.png`) and mobile `/` layout (`390x844-homepage.png`).

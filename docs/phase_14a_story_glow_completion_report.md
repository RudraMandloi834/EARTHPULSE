# Phase 14A — Interactive Story Glow & Floating Intelligence Cards Completion Report

## 1. Summary

Phase 14A transforms the globe's news visualization into an interactive **Story Glow** layer (`StoryCluster` aggregation, multi-layered Cesium orbital glow billboards, and anchored `FloatingStoryCard` popovers with SVG tethers on desktop and compact bottom sheets on mobile), integrated with the first-party `/api/v1/news/feed` pipeline, Phase 13F/13L/13M intelligence clusters, `GlobeNavigationController`, and existing panel mutual-exclusivity rules.

---

## 2. Files Modified & Created

### New Files
- `apps/web/src/features/news/storyClusters.ts` — Deterministic `StoryCluster` aggregation (`buildStoryClusters`), strict coordinate validation (`isValidStoryCoordinate`), URL and headline-token syndication deduplication (`deduplicateItems`), non-conflating `LOCAL` / `REGIONAL` proximity grouping vs. `(countryCode, primaryCategory)` `NATIONAL` topic hubs, golden-angle `pixelOffset` decluttering, altitude-based density caps (`selectVisibleStoryClusters`: 16 global / 28 regional / 45 local), and filter reconciliation (`reconcileSelectedStoryCluster`).
- `apps/web/src/features/news/storyClusters.test.ts` — Vitest unit tests (`5` tests) covering coordinate checks, syndication deduplication, national topic separation, accent/importance tiering, altitude density limits, and stale-selection reconciliation.
- `apps/web/src/components/globe/storyGlowSprites.ts` — Cached multi-layered radial canvas glow and orbital-ring sprite generator (`getStoryGlowSprite`) and reduced-motion-safe transform helper (`getBreathingTransform`).
- `apps/web/src/components/globe/FloatingStoryCard.tsx` — Midnight Orbit floating card (`FloatingStoryCard`, `computeFloatingCardLayout`) with curved SVG anchor tether (`floating-story-tether`) on desktop (`>= 768px`), docked mobile bottom sheet (`floating-story-card-mobile`), Prev/Next story headline cycling + Left/Right arrow navigation, `"Open Intelligence"`, `"View Stories"` / `"Feed"`, and `"Locate"` controls.
- `apps/web/src/components/globe/FloatingStoryCard.test.ts` — Vitest unit tests (`3` tests) covering desktop card viewport clamping, right-side zoom/layer rail avoidance, and horizon tether hiding.
- `docs/phase_14a_story_glow_completion_report.md` — This completion report.

### Updated Files
- `apps/web/src/app/page.tsx` — Wires `allStoryClusters`, `visibleStoryClusters`, `reconcileSelectedStoryCluster`, `FloatingStoryCard`, `"View Stories"` -> synced `NewsDrawer` navigation, `"Open Intelligence"` navigation, `"Locate"` camera targeting, and panel state reconciliation.
- `apps/web/src/components/globe/CesiumGlobe.tsx` — Renders `StoryCluster` markers in `Cesium.BillboardCollection`, throttled animation loop honoring `prefers-reduced-motion` and tab visibility without per-frame React state churn, hover cursor/highlight updates, horizon-aware `worldToWindowCoordinates` projection for `FloatingStoryCard`, and accessible keyboard cluster selector (`globe-story-keyboard-nav`).
- `apps/web/src/components/globe/GlobeContainer.tsx` — Passes Story Glow props and callbacks between `page.tsx` and `CesiumGlobe.tsx`.
- `apps/web/src/components/globe/GlobeLayerControls.tsx` — Exposes the `"Story Glows"` layer toggle.
- `apps/web/src/components/news/NewsDrawer.tsx` — Synchronizes filtered articles (`onFeedSync`) and external cluster filter requests (`externalFilterRequest`) cleanly.
- `apps/web/src/features/events/filterTypes.ts` — Adds `showStoryGlows?: boolean` to layer state.
- `apps/web/src/features/layout/panelState.ts` & `apps/web/src/features/layout/panelState.test.ts` — Adds `"STORY_CLUSTER"` panel state with `OPEN_STORY_CLUSTER` and `CLOSE_STORY_CLUSTER` mutual-exclusivity transitions (`7` tests in `panelState.test.ts` via full Vitest suite).

---

## 3. Verification Results

All checks below were executed after final edits:

### Automated Test Suites & Build
- **Frontend Unit & Smoke Tests (`npm --prefix apps/web test`)**: Passed — `24` test files, `287` tests passed, `0` failed.
- **ESLint (`npm --prefix apps/web run lint`)**: Passed — `0` warnings or errors.
- **Frontend Production Build (`npm --prefix apps/web run build`)**: Passed cleanly (compiled TypeScript types and generated all routes).
- **Backend Maven Test Suite (`mvn -f services/api/pom.xml test -o`)**: Passed — `459` tests run, `0` failures, `0` errors, `0` skipped (`BUILD SUCCESS`).

### Live Chromium Production Verification (`1440×900`, `390×844`, `prefers-reduced-motion: reduce`)
Verified against `next start -p 3001` connected to local PostgreSQL + Spring Boot `:8080` (with localhost CORS header forwarding in the verification harness):
- **Desktop (`1440×900`)**:
  - Hydrated `12` keyboard-accessible Story Glow clusters on initial orbital overview (`0` console errors, `0` page errors).
  - Selecting the top cluster opened `floating-story-card` (`352×287` at `(651, 387)`) with `floating-story-tether` active and zero overlap against the top navbar or bottom-right zoom/layer rail.
  - Visual screenshot review caught low contrast caused by an unsupported Tailwind opacity modifier (`bg-[#0B111A]/92`) over bright terrain; fixed to `bg-[#0B111A]/95` and verified legible contrast in subsequent screenshot inspection.
  - Multi-story pagination (`1/13 -> 2/13`), `"View Stories"` opening `global-news-panel` while closing the floating card, `Escape` dismissal, `"Story Glows"` layer toggle off/on, and Tokyo city search opening `LocationFlipCard` alongside disaster event telemetry all succeeded.
- **Mobile (`390×844`)**:
  - `0` horizontal overflow, `0` console/page errors.
  - Clicking a Story Glow cluster docked `floating-story-card-mobile` (`366×271` at `y = 561`), leaving the globe and top header clear; blur-on-select cleanup keeps the accessible menu hidden after selection.
  - Tapping `"View Stories"` replaced the mobile card with `global-news-panel` cleanly.
- **Reduced Motion (`prefers-reduced-motion: reduce`)**:
  - Verified media-query activation (`matchesReduce: true`), `motion-reduce:transition-none` class on `floating-story-card`, and `0` console/page errors.

---

## 4. Known Scope & Notes

- Direct Cesium pixel canvas click coordinates vary dynamically with globe rotation, so automated Playwright verification selected clusters deterministically through the accessible keyboard cluster navigation list (`globe-story-keyboard-nav`) alongside visual verification of rendered Cesium Story Glow halos in screenshots.
- Backend API telemetry endpoints (`/api/v1/health`, `/api/v1/locations/search`, `/api/v1/weather/context`) allow `http://localhost:3000` in default local Spring CORS configuration; when serving Next.js on non-default port `3001` during verification, the test script rewrote request `Origin` to `http://localhost:3000`.

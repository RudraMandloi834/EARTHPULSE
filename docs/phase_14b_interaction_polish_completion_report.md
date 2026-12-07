# Phase 14B — Story Interaction Polish & Stability Completion Report

## 1. Summary

Phase 14B stabilizes story-cluster selection identity, anchor projection, camera transitions, card interactions, and reduced-motion lifecycle across `storyClusters.ts`, `FloatingStoryCard.tsx`, `CesiumGlobe.tsx`, `GlobeContainer.tsx`, `globeNavigationController.ts`, and `page.tsx`, building directly on commit `d516e6a`.

---

## 2. Issues Discovered During Audit

1. **Cluster Refresh Re-Flight & Identity Drift (`CesiumGlobe.tsx`, `storyClusters.ts`)**
   - `CesiumGlobe.tsx`'s cluster camera effect depended directly on `[selectedStoryCluster]`, so any reference replacement returned by `reconcileSelectedStoryCluster` (e.g., on feed refresh or zoom-altitude bucket changes) could re-trigger `flyToLocation(...)` while the user was already viewing or panning around that cluster.
   - `reconcileSelectedStoryCluster` only checked `articles[0]?.canonicalUrl` as its article fallback and always returned replacement object instances even when cluster fields and article lists were unchanged.
   - `FloatingStoryCard` could lose the active headline position if new articles prepended or reordered items inside the same selected cluster.

2. **`Locate` Scale Mismatch (`page.tsx`, `globeNavigationController.ts`)**
   - `handleLocateStoryCluster` passed `heightKm` (`1000` or `2800`) inside `targetLocation` without `type`, causing `resolveNavigationParameters` (which defaulted omitted `type` to `"city"` and ignored `heightKm >= 50`) to fly regional/national Story Clusters down to the `20 km` city altitude.

3. **Card-to-Tether Positional Lag & Horizon Fallback Overlap (`FloatingStoryCard.tsx`, `CesiumGlobe.tsx`)**
   - `FloatingStoryCard` used `transition-all duration-200 ease-out` on its desktop container, introducing CSS transition lag on `left` and `top` while the SVG tether updated immediately each Cesium frame.
   - Switching directly between two clusters could briefly retain the previous cluster's anchor until the next `postRender` frame.
   - When a selected cluster rotated behind the globe horizon, `fallbackTop = viewportHeight - approxCardHeight - 28` placed the bottom-left fallback card inside the bottom HUD area (`TimeScrubberHUD`).

4. **Stale Selection Behind Other Panels & Unthrottled Camera Telemetry (`page.tsx`, `CesiumGlobe.tsx`)**
   - Opening another primary overlay (such as `GLOBAL_NEWS`, `LAYERS`, or `LOCATION`) hid `FloatingStoryCard` via `panelState` while leaving `selectedStoryCluster` populated in React state.
   - `onCameraUpdate` inside Cesium's `postRender` handler fired on every rendered frame without a position/altitude delta threshold.
   - `GlobeNavigationController` always animated flights with `1.2s–2.8s` duration even when `prefers-reduced-motion: reduce` was enabled.

---

## 3. Changes Implemented

- **Stable Cluster & Article Identity ([storyClusters.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/storyClusters.ts))**
  - Added `areStoryClustersEquivalent` so unchanged cluster snapshots preserve exact object identity in `reconcileSelectedStoryCluster`.
  - Upgraded `reconcileSelectedStoryCluster` fallback matching to score overlap across all article IDs and canonical URLs (`normalizeUrlKey`) before clearing missing clusters cleanly.
  - Added `resolveStoryArticleIndex` to track the active article by `id` or `canonicalUrl` across updates within the same cluster.
- **Anchored Card & Interaction Isolation ([FloatingStoryCard.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/globe/FloatingStoryCard.tsx))**
  - Switched desktop card positioning transitions from `transition-all duration-200` to `transition-[opacity,box-shadow,border-color] duration-150 ease-out` so `left` and `top` remain pixel-locked to the curved SVG tether during globe drag, zoom, and camera flight.
  - Raised behind-horizon `fallbackTop` clearance to `viewportHeight - approxCardHeight - 68` to keep the bottom-left coordinate HUD visible.
  - Wired `resolveStoryArticleIndex` with `activeArticleKeyRef` and `prevClusterIdRef`, added `e.preventDefault()` on `ArrowLeft`/`ArrowRight` pagination, ignored `SELECT` elements in arrow shortcut checks, increased carousel button hit targets to `min-h-[36px] min-w-[36px]`, unified mobile sheet background (`bg-[#0B111A]/95 backdrop-blur-xl transition-opacity duration-150 ease-out motion-reduce:transition-none`), and stopped `onPointerDown` and `onWheel` propagation on card dialogs.
- **Scale-Accurate Camera Flights & Reduced Motion ([globeNavigationController.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/navigation/globeNavigationController.ts), [CesiumGlobe.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/globe/CesiumGlobe.tsx), [GlobeContainer.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/globe/GlobeContainer.tsx), [page.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/app/page.tsx))**
  - Added `isPrefersReducedMotionEnabled()` so `flyToLocation` and `resetToOrbitalOverview` settle immediately (`duration: 0`) under `prefers-reduced-motion: reduce`.
  - Updated `resolveNavigationParameters` cleanly to honor explicit positive `heightKm` when `type !== "city"`, and typed `targetLocation` across `page.tsx`, `GlobeContainer.tsx`, and `CesiumGlobe.tsx` with `type?: LocationType`, `forceReFly?: boolean`, and `requestId?: number`.
  - Extracted `computeStoryClusterScreenAnchor` in `CesiumGlobe.tsx`, emitted immediate screen anchors on cluster switch, tracked `lastFocusedClusterIdRef` to avoid re-flying on same-cluster reconciliation, throttled `onCameraUpdate` to `>= 0.05°` coordinate change or `>= 1.5%` altitude delta, and cleared stale `selectedStoryCluster`/`selectedClusterAnchor` whenever `panelState.activePanel !== "STORY_CLUSTER"`.

---

## 4. Files Modified

- `apps/web/src/features/news/storyClusters.ts` & `apps/web/src/features/news/storyClusters.test.ts`
- `apps/web/src/components/globe/FloatingStoryCard.tsx` & `apps/web/src/components/globe/FloatingStoryCard.test.ts`
- `apps/web/src/features/navigation/globeNavigationController.ts` & `apps/web/src/features/navigation/globeNavigationController.test.ts`
- `apps/web/src/components/globe/CesiumGlobe.tsx`
- `apps/web/src/components/globe/GlobeContainer.tsx`
- `apps/web/src/app/page.tsx`
- `docs/phase_14b_interaction_polish_completion_report.md` (added)

---

## 5. Verification Results

All checks below ran after final code edits:

### Automated Tests, Lint & Build
- **Frontend Vitest (`npm --prefix apps/web test`)**: Passed — `24` test files, `291` tests passed (`0` failed), including Phase 14B unit tests in `storyClusters.test.ts` (`6` tests), `FloatingStoryCard.test.ts` (`4` tests), and `globeNavigationController.test.ts` (`19` tests).
- **ESLint (`npm --prefix apps/web run lint`)**: Passed — `0` warnings or errors.
- **Frontend Production Build (`npm --prefix apps/web run build`)**: Passed cleanly (`exit 0`).
- **Backend Maven Tests (`mvn -f services/api/pom.xml test -o`)**: Passed — `459` tests run, `0` failures, `0` errors, `0` skipped (`BUILD SUCCESS`).

### Live Chromium Production Verification (`next start -p 3001`)
Ran both the Phase 14A regression suite and the Phase 14B interaction/stability suite with local PostgreSQL + Spring Boot `:8080` (`Origin: http://localhost:3000` CORS forwarding in harness):
- **Desktop (`1440×900`)**:
  - Rapidly switching from Cluster 0 to Cluster 1 (`"Bengaluru"`) cancelled the first transition and stabilized cleanly on Cluster 1 (`initialCardBox: 352×271` at `(609, 618)`, active `floating-story-tether`).
  - Clicking `"Locate"` kept the card open (`locateBox: (756, 618)`), followed by dragging the globe canvas across `(320, 420) -> (480, 450)`, with the card smoothly tracking to `(960, 618)` locked to the Bengaluru orbital glow without clipping into right-side controls or bottom HUD.
  - Opening `Global News` cleared `FloatingStoryCard`, and closing `Global News` via `Escape` kept `FloatingStoryCard` dismissed (`noGhostCardAfterNewsClose: true`).
  - Phase 14A regression checks (tether visibility, `1/12 -> 2/12` pagination, `Escape` dismissal, `"Story Glows"` layer toggle, and Tokyo city search opening `LocationFlipCard`) all passed (`0` failed URLs, `0` console errors, `0` page errors).
- **Mobile (`390×844`)**:
  - `0` horizontal overflow, `0` console errors, `0` page errors.
  - Opening a cluster docked `floating-story-card-mobile` (`366×271` at `y = 561`), clicking `"Locate"` preserved the open sheet cleanly, and tapping `"Open Intelligence"` / `"View Stories"` / `"Feed"` dismissed the sheet cleanly (`mobileClosedOnViewStories: true`).
- **Reduced Motion (`prefers-reduced-motion: reduce`)**:
  - Verified `matchesReduce: true`, `motion-reduce:transition-none` class applied on `floating-story-card`, immediate settled focus over `13.0°N, 77.6°E`, and `0` console/page errors.

---

## 6. Remaining Limitations

- Automated Playwright verification triggered Story Cluster selection via the accessible `globe-story-keyboard-nav` cluster menu because projected canvas pixel coordinates change continuously with initial Earth rotation; direct Cesium canvas picking remains covered interactively by the `ScreenSpaceEventHandler` handler and visually corroborated via screenshots.
- When running `next start` on port `3001` during local verification against Spring Boot `:8080`, the test harness rewrote request `Origin` to `http://localhost:3000` to match the local Spring CORS configuration.

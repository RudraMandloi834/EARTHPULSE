# Phase 14C — Globe Intelligence Visual Hierarchy Completion Report

## 1. Existing Behavior Audited

- Inspected `apps/web/src/features/news/storyClusters.ts` (`resolveAccentAndTier`, `applyColocatedPixelOffsets`, `buildStoryClusters`, `selectVisibleStoryClusters`).
- Inspected `apps/web/src/components/globe/storyGlowSprites.ts` (`getStoryGlowSprite`, `getBreathingTransform`).
- Inspected `apps/web/src/components/globe/CesiumGlobe.tsx` (`storyGlowsRef` billboard management, animation loop, `scaleByDistance`, `eyeOffset`, `visibilitychange`).
- Inspected `apps/web/src/components/globe/FloatingStoryCard.tsx` (`computeFloatingCardLayout`) and `apps/web/src/app/page.tsx` (`visibleStoryClusters`).
- Audited screenshots from Phases 14A/14B (`docs/phase_14a_story_glow_completion_report.md`, `docs/phase_14b_interaction_polish_completion_report.md`).

---

## 2. Issues Discovered

1. **Selected Cluster Could Disappear on Zoom-Out Decluttering (`storyClusters.ts`, `page.tsx`)**
   - `selectVisibleStoryClusters(allStoryClusters, cameraAltitudeBucket)` did not receive the active `selectedStoryCluster.id`. Selecting a lower-ranked local cluster or a 3rd national topic cluster and zooming out to global overview could drop the active glow billboard from the globe while `FloatingStoryCard` stayed open.

2. **Grounded Hierarchy Missing Story Density & Recency (`storyClusters.ts`)**
   - `resolveAccentAndTier` weighed `impactScore`/`factualScore`, `corroborationCount`, `evolutionState`, and `isBreaking`, but omitted deduplicated `storyCount` density and article recency (`latestPublishedAt`), flattening visual separation between fresh/dense clusters and older single-article clusters.

3. **Dense Centroid Clustering & Sprite Overlap (`storyClusters.ts`, `storyGlowSprites.ts`, `CesiumGlobe.tsx`)**
   - Global overview allowed up to `2` national topic centroids per country at `18–42px` pixel offsets with larger `72/84/96/112px` sprites (`NearFarScalar(3e5, 1.18, 3.6e7, 0.58)`), creating tightly stacked multi-lavender halos over dense country centroids (observed in Phase 14B India overview screenshots).
   - Reused billboards did not update `eyeOffset` when selection changed, nor did the breathing animation differentiate focus levels across selected, nearby, and distant background clusters.
   - Hidden-tab `requestAnimationFrame` still scheduled no-op ticks while `document.visibilityState !== "visible"`.
   - When 3-line horizon-fallback desktop cards hit `287–291px` rendered height, `approxCardHeight = 258` allowed the card footer to touch the bottom-left `TimeScrubberHUD` coordinate pill.

---

## 3. Changes Implemented

- **Grounded Importance & Altitude-Adaptive Visibility ([storyClusters.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/storyClusters.ts), [page.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/app/page.tsx))**
  - Updated `resolveAccentAndTier` to incorporate transparent `densityBoost` (`storyCount >= 6` / `>= 3`) and age-based `recencyBoost` (`<= 6h` / `<= 24h` / `<= 72h`) alongside `impactScore`/`factualScore`, `corroborationCount`, `evolutionState`, and `isBreaking` — strictly preserving the constraint that ordinary volume never promotes unverified stories to `"amber"`.
  - Added optional `selectedClusterId` to `selectVisibleStoryClusters(clusters, altitudeKm, selectedClusterId)` so active selections remain retained in visible clusters across every altitude transition.
  - Tuned global overview national hub deduplication to `1` top national centroid per country at `> 5000 km` (unlocking `2` at `<= 5000 km` regional view and all distinct topics at `<= 1000 km` city view, plus `24 + min(idx, 5) * 8` co-located golden-angle spacing).
- **Organic Sprite Refinement & Focus Attenuation ([storyGlowSprites.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/globe/storyGlowSprites.ts), [CesiumGlobe.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/globe/CesiumGlobe.tsx))**
  - Trimmed cached canvas sprite footprints (`selected: 104`, `tier 3: 84`, `tier 2: 72`, `tier 1: 60`), reserved outer focus glass ring strictly for selected clusters, and limited orbital arcs to Tier 3 / hovered / selected items for cleaner hierarchy.
  - Extended `getBreathingTransform` with optional `BreathingTransformOptions` (`intensityTier`, `hasActiveSelection`, `isNearbyToSelection`) to softly dim distant background glows (`0.56`), keep nearby siblings gently legible (`0.78`), and highlight hovered/selected glows cleanly while remaining backward-compatible.
  - Updated `CesiumGlobe.tsx` to update `eyeOffset` in place (`-800` selected vs `-250` idle), tighten close-range billboard scale (`NearFarScalar(2e5, 0.94, 3.6e7, 0.58)`), and fully stop `requestAnimationFrame` via `document` `visibilitychange` when backgrounded.
- **Horizon-Fallback Clearance ([FloatingStoryCard.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/globe/FloatingStoryCard.tsx))**
  - Updated `approxCardHeight` from `258` to `292` inside `computeFloatingCardLayout` so even tallest 3-line horizon-fallback cards preserve clear separation above bottom-left `TimeScrubberHUD`.

---

## 4. Files Modified

- `apps/web/src/features/news/storyClusters.ts` & `apps/web/src/features/news/storyClusters.test.ts`
- `apps/web/src/components/globe/storyGlowSprites.ts`
- `apps/web/src/components/globe/CesiumGlobe.tsx`
- `apps/web/src/components/globe/FloatingStoryCard.tsx` & `apps/web/src/components/globe/FloatingStoryCard.test.ts`
- `apps/web/src/app/page.tsx`
- `docs/phase_14c_globe_visual_hierarchy_completion_report.md` (added)

---

## 5. Verification Results

All automated checks and final Playwright visual verification ran after all code edits:

### Automated Suites & Build
- **Frontend Vitest (`npm --prefix apps/web test`)**: Passed — `24` test files, `293` tests passed, `0` failed (including added Phase 14C hierarchy, retention, recency, and focus attenuation tests in `storyClusters.test.ts` and `FloatingStoryCard.test.ts`).
- **ESLint (`npm --prefix apps/web run lint`)**: Passed — `0` warnings or errors.
- **Frontend Production Build (`npm --prefix apps/web run build`)**: Passed cleanly (`exit 0`).
- **Backend Maven Suite (`mvn -f services/api/pom.xml test -o`)**: Passed — `459` tests run, `0` failures, `0` errors, `0` skipped (`BUILD SUCCESS`).

### Desktop, Mobile, Reduced Motion & Before/After Visual Observations
Verified against production `next start -p 3001` in headless Chromium:
- **Desktop (`1440×900`)**:
  - **Global → Regional → City transitions**: Accessible visible cluster counts progressed cleanly across zoom levels (`globalCount: 16`, `regionalCountAfterFocus: 28`, `cityCount: 45`), keeping `floating-story-card` visible throughout zooming (`cardStillVisibleAfterZoom: true`) and preserving `"Story Glows"` layer toggle (`layerToggleOk: true`), with `0` console/page errors.
  - **Before vs After visual comparison**: Tight overlapping multi-lavender cluster clumps over central India in earlier screenshots separated cleanly into distinct geographic points, background clusters softened cleanly behind active selections, and updating `approxCardHeight = 292` eliminated any footer touch against the `26.1°N, 79.0°E` coordinate pill in city-zoom fallback layout (`1440x900-city-14c.png`).
- **Mobile (`390×844`)**: `0` horizontal overflow, docked `floating-story-card-mobile` leaves the globe and halos clear above, `0` console/page errors.
- **Reduced Motion (`prefers-reduced-motion: reduce`)**: Verified `matchesReduce: true` with static hierarchy transforms and `0` console/page errors.

---

## 6. Remaining Limitations

- Automated Chromium tests use `globe-story-keyboard-nav` focus buttons for deterministic cluster selection across Earth rotation frames, complemented by screenshot inspection of Cesium glow halos, focus hierarchy, and zoomed layouts.
- Running temporary local verification on port `3001` against Spring Boot `:8080` requires local dev CORS alignment (`http://localhost:3000`).

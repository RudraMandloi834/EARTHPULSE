# Phase 14C — Global Story Glow Enhancement & Marker Cleanup Completion Report

## 1. Global Events Blue-Dot Layer Removal

Removed all blue/cyan circle event markers from the Cesium globe so Story Glows serve as the primary and sole news-location marker system:

- **`apps/web/src/components/globe/CesiumGlobe.tsx`:**
  - Deleted `getPinIcon` and `pinCache` canvas generators and removed the `viewer.entities` event-pin rendering loop.
  - Restricted `viewer.entities` cleanup/sync explicitly to weather vectors (`weather-*`) and user-picked location markers (`selected-location-marker`), preventing any blue event pin fallback from rendering.
  - Defaulted `showEvents` to `false` and removed event-pin pick/hover branches while keeping `selected-location-marker`, `weather-*`, `story-cluster::*`, and adaptive city/geographic label interactions intact.
- **`apps/web/src/components/globe/GlobeLayerControls.tsx` & `apps/web/src/features/events/filterTypes.ts`:**
  - Removed the `"Global Events"` toggle from `GlobeLayerControls`, retaining strictly `Story Glows`, `City Labels`, `Wind Vectors`, `Atmosphere`, `Auto Rotate`, and `Day / Night`.
  - Enabled `showStoryGlows: true` and set `showEvents: false` by default in both `CinematicHomepage.tsx` and `LivePlatformWorkspace.tsx`.
  - Preserved all backend/event intelligence drawers (`EventListDrawer`, `EventIntelligenceDrawer`) and search workflows unchanged.

---

## 2. Luminous Neon Orbit Story Glow Design & Organic Breathing

### A. Multi-Layer Atmospheric Sprites (`apps/web/src/components/globe/storyGlowSprites.ts`)
- Upgraded sprite canvas dimensions (`96px` Tier 1 ordinary, `120px` Tier 2 developing, `148px` Tier 3 major verified event, `164px` active selection) and raised `scaleByDistance` (`NearFarScalar(2e5, 1.08, 4.0e7, 0.76)`) in `CesiumGlobe.tsx` so glows remain legible from global orbit without oversized blobs up close.
- Applied multi-stop Neon Orbit gradients with smooth light falloff (zero flat outlined circles):
  - **Tier 1 (`cyan`):** Ice cyan -> electric blue -> soft violet atmospheric fringe (`#38BDF8` -> `#3B82F6` -> `#8B5CF6`).
  - **Tier 2 (`violet`):** Electric violet -> electric blue -> neon magenta-pink fringe (`#8B5CF6` -> `#3B82F6` -> `#F472D0`).
  - **Tier 3 / Breaking emphasis (`amber`):** Warm pearl-gold core -> neon pink -> electric violet halo (`#FBBF24` -> `#F472D0` -> `#8B5CF6`).
- Added delicate broken orbital filaments for `intensityTier >= 2`, hovered, and selected hubs, plus a faint outer pulse ring on Tier 3 major events and active selections, while balancing halo alpha so underlying satellite terrain stays clear.

### B. Slow Asynchronous Breathing & Reduced-Motion Support
- `getBreathingTransform` uses prime phase dispersion (`phaseIndex * 1.13`) and dual slow sine harmonics (~`5.5s` base cycle) so global clusters pulse organically at distinct phases and magnitudes (`Tier 3 > Tier 2 > Tier 1`) rather than flashing uniformly.
- Respects `(prefers-reduced-motion: reduce)` by halting `requestAnimationFrame` loops immediately and applying static grounded tier scale/opacity transforms.
- Maintains a single throttled (`33ms` / ~30fps) animation loop in `CesiumGlobe.tsx`, pauses cleanly when `document.visibilityState !== "visible"`, reuses cached sprites in `storyGlowSpriteCache`, mutates `Cesium.Billboard` primitives in place without React re-renders, and disposes `BillboardCollection` & listeners cleanly on disable/unmount.

---

## 3. Global Coverage & Regional Balance Improvements

- **Full Global Feed Candidate Window:** Expanded `routeHelpers.ts` and `firstPartyNewsService.ts` max feed page `size` to `250` (SQL `LIMIT 500`) and updated `CinematicHomepage.tsx` and `LivePlatformWorkspace.tsx` to request `size: 250` candidates. On live Neon PostgreSQL data, this elevated verified coordinate coverage from 11 countries (`page=0, size=100`) to all 17 represented countries across continents without generating synthetic coordinates.
- **Coordinate Validation Preserved:** `isValidStoryCoordinate` continues strictly rejecting non-finite, out-of-range, and Null Island `(0, 0)` coordinates; articles without trusted coordinates never place glows.
- **Altitude-Adaptive Caps & Round-Robin Continental Seeding (`apps/web/src/features/news/storyClusters.ts`):**
  - Updated caps in `selectVisibleStoryClusters`:
    - **Global (`> 5000 km`):** up to `36` clusters (`GLOBAL_CLUSTER_CAP`, max `4` per country / `2` national hubs per country).
    - **Continental (`1000–5000 km`):** up to `52` clusters (`CONTINENTAL_CLUSTER_CAP`, max `8` per country / `3` national hubs per country).
    - **City (`<= 1000 km`):** up to `72` clusters (`CITY_CLUSTER_CAP`).
  - Added deterministic `classifyWorldRegion` (covering North America, South America, Europe, Africa, Middle East, South Asia, East Asia, Southeast Asia, Oceania, and fallback) with round-robin regional seeding so high-volume news spikes in one country cannot starve entire continents at global zoom, while always retaining any active `selectedClusterId`.

---

## 4. Verification Results

- **Unit Tests (`npm --prefix /home/kuber/earthpulse/EARTHPULSE/apps/web test`):** **27 test files passed, 310 tests passed, 0 failed** (`storyClusters.test.ts` validating `36`-cluster cap, 9-region continental spread under single-country flood, deduplication, and invalid/Null-Island coordinate rejection; `FloatingStoryCard.test.ts` validating tier breathing hierarchy, `prefers-reduced-motion`, and removal of `getPinIcon` + `"Global Events"` toggle).
- **ESLint & Production Build:** `npm --prefix /home/kuber/earthpulse/EARTHPULSE/apps/web run lint` (**0 warnings/errors**) and `npm --prefix /home/kuber/earthpulse/EARTHPULSE/apps/web run build` succeeded cleanly (`/`, `/platform`).
- **Live Playwright Multi-Viewport & Multi-Zoom Verification (`http://localhost:3000/` and `/platform`):**
  - Observed `36` live global Story Glow clusters rendered on both `/platform` and `/` (`0` errors, `0` console warnings/errors).
  - Verified Map Layers popover lists `Story Glows`, `City Labels`, `Wind Vectors`, `Atmosphere`, `Auto Rotate`, and `Day / Night` cleanly without `"Global Events"`, and `Story Glows` defaults to `aria-pressed="true"`.
  - Toggling `Story Glows` OFF cleanly clears cluster billboards (`36 -> 0`) and toggling back ON restores `36`.
  - Verified `prefers-reduced-motion: reduce` context matches cleanly (`reducedMatches: true`) with zero errors.
  - Inspected screenshots at `1440×900` (world, continental, city zoom + homepage), `1280×720`, and `390×844`: confirmed luminous cyan/blue/violet/pink/amber glows across visible North America, South America, Europe, Africa, Middle East, South Asia, East Asia, and Australia horizon hubs, with zero Global Events blue outline circles anywhere (full 9-region selection verified in unit tests).

---

## 5. Known Coverage Limitations

- Geographic glow distribution strictly mirrors real articles present in `processed_articles` and backend `ClusterSummary` records with valid trusted coordinates; regions with sparse publisher feed activity cannot be artificially populated.

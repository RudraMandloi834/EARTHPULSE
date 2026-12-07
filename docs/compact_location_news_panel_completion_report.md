# Compact Location News Panel & Globe Control Visibility Fix — Completion Report

## 1. Root Cause Summary

Two related desktop/tablet/mobile layout defects were identified and resolved on `/platform`:

1. **Suboptimal Location News Panel Height & Card Density:** Initially the floating card was oversized horizontally and cluttered; after compacting card density (`EnvironmentalDetailPanel`), `ResponsiveSheet` (`variant="card"`) still used constrained vertical sizing (`lg:top-[max(82px,14vh)]` with `lg:h-[min(68vh,600px)]`), leaving ~174px of unused space beneath the panel on `1440×900` instead of extending cleanly to the bottom footer/safe-area baseline.
2. **Globe Controls & Map Layers Popover Visibility:**
   - Desktop/tablet floating panels needed a dedicated right-edge gutter (`md:right-[88px]`, `lg:right-[92px]`) so the `52px`-wide `GlobeControls` toolbar at `bottom-6 right-6` never collides with the panel.
   - Mobile (`< 768px`) bottom sheets needed `GlobeControls` repositioned to `top-3 right-3` when active (`mobileSheetActive`).
   - Opening the **Layers** popover (`GlobeLayerControls`) while a panel was mounted also risked stacking behind `z-30` panels because `<GlobeContainer>` precedes `<EnvironmentalDetailPanel>` in DOM order.

Because `.ep-flip-face` relies on `position: absolute; inset: 0` for the Weather/News 3D flip stage, `ResponsiveSheet` (`variant="card"`) uses viewport-responsive `calc(100dvh - 100px)` height paired with `top-[76px]` on `md:` and `lg:` (`>= 768px`) so the top aligns cleanly below the navbar (`60px` header + `16px` top gap) and the bottom aligns flush with `bottom-6` (`24px` bottom margin, matching `TimeScrubberHUD` and `GlobeControls`).

---

## 2. Changes Implemented

### A. Tall Viewport-Responsive Intelligence Drawer & Control Gutter
**File:** `apps/web/src/components/ui/ResponsiveSheet.tsx`
- **Desktop (`lg:`):** `lg:right-[92px] lg:top-[76px] lg:w-[min(32vw,456px)] lg:min-w-[390px] lg:max-w-[468px] lg:h-[calc(100dvh-100px)] lg:max-h-[calc(100dvh-96px)]`.
- **Tablet / Small Desktop (`md:`):** `md:inset-x-auto md:right-[88px] md:top-[76px] md:bottom-auto md:w-[min(42vw,410px)] md:min-w-[330px] md:max-w-[420px] md:min-h-0 md:h-[calc(100dvh-100px)] md:max-h-[calc(100dvh-96px)]`.
- **Mobile (`< 768px`):** `inset-x-3 bottom-[max(0.75rem,env(safe-area-inset-bottom))] w-[calc(100vw-24px)] max-w-[calc(100vw-24px)] rounded-[20px]`, collapsed height `h-[56dvh] min-h-[300px] max-h-[calc(100dvh-140px)]`, expanded height `h-[74dvh] max-h-[calc(100dvh-84px)]`.
- Preserves existing Neon Orbit rounded dark glass styling, 3D Weather/News flip geometry, and internal scrolling.

### B. Non-Overlapping `GlobeControls` & Accessible Layers Popover
**Files:**
- `apps/web/src/components/globe/GlobeControls.tsx`
- `apps/web/src/components/globe/CesiumGlobe.tsx`
- `apps/web/src/components/globe/GlobeContainer.tsx`
- `apps/web/src/components/platform/LivePlatformWorkspace.tsx`

- Added optional `mobileSheetActive?: boolean` prop propagated from `LivePlatformWorkspace` (`showLocationCard || showGlobalNews || showStoryClusterCard`) -> `GlobeContainer` -> `CesiumGlobe` -> `GlobeControls`.
- On tablet/desktop (`>= 768px`), `GlobeControls` stays at `md:bottom-6 md:right-6`, cleanly inside the dedicated right gutter (`12px–16px` clear gap beside the Location panel).
- On mobile (`< 768px`), when `mobileSheetActive` is true, `GlobeControls` docks to `top-3 right-3` above the bottom sheet.
- Elevated `GlobeControls` from `z-30` to `z-[35]` only when `isLayersOpen` is true (with `pointer-events-none` on the outer wrapper and `pointer-events-auto` on interactive children) so the opened `GlobeLayerControls` menu is always visible and clickable above `z-30` panels and safely below `z-40` header menus.

### C. Compact Header, Filter Bar, Article Cards & Unclipped Bottom Scroll
**File:** `apps/web/src/components/weather/EnvironmentalDetailPanel.tsx`
- Pinned Location header (`px-4 pt-3.5 pb-3 md:px-5 md:pt-4 md:pb-3.5`, heading `text-[19px] md:text-[21px]`), Weather/News segmented tabs, and filter bar (`px-3.5 py-2.5 md:px-4`) never scroll away.
- Tightened Location News card spacing (`space-y-2.5`), card padding (`p-3 md:p-3.5`), headline scale (`text-[14px] md:text-[15px] line-clamp-2`), summary truncation (`140` chars, `line-clamp-2`), and footer metadata link.
- Added bottom internal scroll padding (`px-3.5 pt-2.5 pb-4 md:px-4 md:pt-3 md:pb-5`) on `location-news-scroll-list` so the final news card renders comfortably clear of the bottom border radius when scrolled to the bottom.

### D. Unit Test Alignment
**File:** `apps/web/src/components/weather/LocationFlipCard.test.ts`
- Updated responsive bounds assertions to verify tall viewport-responsive sizing (`lg:top-[76px]`, `lg:h-[calc(100dvh-100px)]`, `md:right-[88px]`, `lg:right-[92px]`) alongside CSS 3D flip rules.

---

## 3. Verification Results

### Frontend Tests, Lint & Production Build
- `npm --prefix /home/kuber/earthpulse/EARTHPULSE/apps/web test`: **26 test files passed, 300 tests passed, 0 failed**.
- `npm --prefix /home/kuber/earthpulse/EARTHPULSE/apps/web run lint`: **0 warnings, 0 errors**.
- `npm --prefix /home/kuber/earthpulse/EARTHPULSE/apps/web run build`: **Succeeded cleanly** (`/`, `/platform`, `/icon.svg`).

### Live Multi-Viewport Playwright Verification (`http://localhost:3000/platform`)
Verified with zero console errors and zero page errors across all three viewports (Bengaluru Location News returning 30 articles, Weather tab initially active, scroll-to-bottom sticky header/filter checks, final card reachability, and `elementFromPoint` hit-testing on Layers button and open `GlobeLayerControls` popover):

1. **Desktop `1440×900`**
   - Panel bounding box: `x: 892, y: 76, width: 456, height: 800, right: 1348, bottom: 876` (`32%` viewport width, `89%` height, `24px` bottom margin).
   - `GlobeControls` bounding box: `x: 1364, y: 693, width: 52, height: 183, right: 1416, bottom: 876` (**16px clear horizontal gap**, aligned bottom baseline, zero overlap).
   - Sticky scroll check: heading (`93 -> 93`) & filter bar (`208 -> 208`) fixed at `scrollTopAtBottom: 4785`; final card unclipped (`lastCardBottom: 856 <= listBottom: 875`); `layersBtnHitOk: true`, `popoverHitOk: true`, `horizontalOverflow: false`.

2. **Laptop / Small Desktop `1280×720`**
   - Panel bounding box: `x: 778, y: 76, width: 410, height: 620, right: 1188, bottom: 696` (`32%` viewport width, `86%` height, `24px` bottom margin).
   - `GlobeControls` bounding box: `x: 1204, y: 513, width: 52, height: 183, right: 1256, bottom: 696` (**16px clear horizontal gap**, aligned bottom baseline, zero overlap).
   - Sticky scroll check: heading (`93 -> 93`) & filter bar (`208 -> 208`) fixed at `scrollTopAtBottom: 5006`; final card unclipped (`lastCardBottom: 675 <= listBottom: 695`); `layersBtnHitOk: true`, `popoverHitOk: true`, `horizontalOverflow: false`.

3. **Mobile `390×844`**
   - Bottom sheet bounding box: `x: 12, y: 359, width: 366, height: 473, right: 378, bottom: 832` (`94%` width, `56%` height, `12px` bottom margin).
   - `GlobeControls` bounding box: `x: 320, y: 74, width: 58, height: 207, right: 378, bottom: 281` (**78px clear vertical gap** above the sheet, zero overlap).
   - Sticky scroll check: heading (`413 -> 413`) & filter bar (`524 -> 524`) fixed at `scrollTopAtBottom: 5005`; final card unclipped (`lastCardBottom: 815 <= listBottom: 831`); `layersBtnHitOk: true`, `popoverHitOk: true`, `horizontalOverflow: false`.

### Visual Inspection
- Inspected updated screenshots (`1440x900-location-news.png`, `1280x720-location-news.png`, `390x844-location-news.png`), confirming tall right-side Neon Orbit drawer alignment down to the bottom safe baseline (`bottom-6`), crisp internal scroll cards, and unobstructed zoom/reset/layers controls across desktop, laptop, and mobile.

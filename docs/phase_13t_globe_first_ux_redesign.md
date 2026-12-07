# EARTHPULSE — Globe-First UX Redesign, 3D Weather/News Flip Card & Dynamic Weather Atmosphere Report

**Branch:** `main`  
**Base Commit:** `b8bce8b`  
**Scope:** Complete minimal globe-first frontend UX redesign, frosted-glass `Weather | News` 3D flip card refinement, and condition-driven `WeatherAtmosphere` backdrop inside the selected-location Weather face.

---

## 1. Objectives Accomplished

### A. Globe-First UX Redesign
1. **Minimal 3-Zone Top Navbar ([Header.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/layout/Header.tsx)):**
   - **Left:** EARTHPULSE brand mark and compact wordmark (triggers global reset).
   - **Center:** Prominent responsive [`LocationSearch`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/layout/LocationSearch.tsx) (`min-h-[44px]` mobile touch target, clean mobile padding/placeholder).
   - **Right:** `Global News` CTA pill and compact `More` menu dropdown providing secondary access to `Live Events`, `Event Intelligence`, `Historical Archive`, `Geo & Categories`, and `Data Sources`.
   - Removed always-visible `Live Events` counter pills, `Layers` navbar dropdown, and permanent intelligence header tabs.
2. **Uncluttered 3D Globe Canvas ([page.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/app/page.tsx), [GlobeControls.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/globe/GlobeControls.tsx), [GlobeLayerControls.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/globe/GlobeLayerControls.tsx)):**
   - Removed permanent `GlobalSituationSummary` counter strip, permanent `GlobeLayerControls` side box, and closed-state edge tab on [`EventListDrawer.tsx`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/events/EventListDrawer.tsx).
   - Replaced bottom-right controls with a minimal 4-action floating toolbar (`Zoom In`, `Zoom Out`, `Reset View`, `Layers`) and a compact `Layers` popover (`Global Events`, `City Labels`, `Wind Vectors`, `Atmosphere`, `Auto Rotate`, `Day / Night`).
   - Used window capture-phase `pointerdown` listeners in both [`GlobeControls`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/globe/GlobeControls.tsx) and [`Header`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/layout/Header.tsx) so Cesium `<canvas>` clicks reliably dismiss popovers.
3. **Centralized Mutual-Exclusion Panel State Machine ([panelState.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/layout/panelState.ts)):**
   - Enforces at most one primary panel or popover open (`NONE | LOCATION | GLOBAL_NEWS | LAYERS`) alongside secondary tools (`EVENT_INTEL | EVENTS | ARCHIVE | GEO_CATEGORIES | ABOUT`), mobile detents (`collapsed | expanded`), `Escape` dismissal, and `RESET_ALL`.
4. **Focused Global News Mode ([NewsDrawer.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/news/NewsDrawer.tsx), [NewsArticleCard.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/news/NewsArticleCard.tsx), [textSanitizer.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/textSanitizer.ts)):**
   - Uses [`ResponsiveSheet`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/ui/ResponsiveSheet.tsx) (`432px` desktop left panel, `376px` tablet panel, collapsed/expanded bottom sheet on mobile).
   - Keeps essential reading controls (`Global` / `India` / country selector, keyword search, `Top Stories` / `Latest`, `For You`) upfront while moving category, time window, multi-source/breaking filters, `My Interests`, and pipeline diagnostics into collapsible panels.
   - Sanitizes RSS headlines and summaries (`sanitizeNewsText`, `extractPublisherSummary`) to strip raw HTML tags, encoded entities, and CMS boilerplate.

### B. Premium Weather / News 3D Flip Card UI Refinement
- **Midnight Orbit Frosted-Glass Tokens ([globals.css](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/styles/globals.css)):** Added reusable `--bg-main` (`#080B10`), `--bg-card` (`#0D121A`), `--bg-card-elevated` (`#121A24`), `--bg-card-inner` (`#172230`), `--border-glass` (`rgba(148, 163, 184, 0.16)`), `--border-cyan` (`rgba(117, 216, 232, 0.18)`), `--accent-cyan` (`#75D8E8`), `--accent-cyan-hover` (`#A6E9F4`), `--accent-violet` (`#A78BFA`), `.ep-glass-card` (`backdrop-filter: blur(20px) saturate(140%)`), and rounded `22px` card geometry (`424px x 590px` desktop, `392px` tablet, contained bottom sheet on mobile).
- **Smooth Y-Axis Flip & Sliding Segmented Control ([EnvironmentalDetailPanel.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/weather/EnvironmentalDetailPanel.tsx)):**
  - Keeps location heading, country/region subtitle, Close button, and `Weather | News` sliding segmented control (`translate-x-0` ↔ `translate-x-full`) fixed above the flip stage.
  - Rotates only the bounded content stage (`.ep-flip-stage` with `perspective: 1100px`, `.ep-flip-inner` `580ms cubic-bezier(0.22, 1, 0.36, 1)`, `backface-visibility: hidden`) with `rotateY(180deg)` back face so text is never mirrored and container height never shifts during transitions.
  - Under `@media (prefers-reduced-motion: reduce)`, disables 3D rotation and switches via a calm `160ms` opacity crossfade.
  - Retains last location snapshot briefly during `ResponsiveSheet` `180ms` close transition and never flips tabs during background data loads or refreshes.

### C. Dynamic Weather Atmosphere Card
- **Deterministic Weather Scene Resolver ([weatherAtmosphere.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/weather/weatherAtmosphere.ts)):** Maps real Open-Meteo `weatherCode`, `condition`, and `isDay` fields to `sunny` (day sunlit haze / clear night moonlit sky), `rain`, `haze`, `cloudy`, `snow`, `thunderstorm`, or `neutral` (when loading, failing, or missing weather telemetry).
- **Scoped Backdrop Component ([WeatherAtmosphere.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/weather/WeatherAtmosphere.tsx)):**
  - Rendered **exclusively inside the Weather face** (`ep-flip-face-front`); completely absent from the News face, `NewsDrawer`, `Header`, and `CesiumGlobe`.
  - Crossfades smoothly (`850ms`) between conditions/locations with soft layered gradients, subtle SVG noise grain to prevent gradient banding, dark readability scrim ensuring high text contrast, and compositor-only CSS animations (`ep-atmo-cloud`, `ep-atmo-haze`, `ep-atmo-rain-streak`, `ep-atmo-snow-flake`, `ep-atmo-lightning`).
  - Automatically sets `data-animations-paused="true"` when switched to News, when the card closes, or when `document.visibilityState === "hidden"`, and renders static backgrounds under `prefers-reduced-motion`.

### D. Production Build Compatibility Fix
- Set `swcMinify: false` in [`next.config.mjs`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/next.config.mjs) after live Chromium inspection uncovered an SWC minifier rewrite converting Cesium's embedded WASM escape sequence into an invalid octal escape inside a template literal (`2117a04a.*.js`).

---

## 2. Verification Summary

All automated suites and live Playwright Chromium checks ran after the final edit:

1. **Frontend Unit & Regression Tests (`npm --prefix apps/web test -- --run`):**
   - **Result:** `19 passed` test files, `254 passed` tests, `0 failed`.
   - New coverage: [panelState.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/layout/panelState.test.ts) (`5` tests), [textSanitizer.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/textSanitizer.test.ts) (`4` tests), [LocationFlipCard.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/weather/LocationFlipCard.test.ts) (`3` tests), [weatherAtmosphere.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/weather/weatherAtmosphere.test.ts) (`3` tests).
2. **Frontend Lint & Build (`npm --prefix apps/web run lint && npm --prefix apps/web run build`):**
   - `next lint`: `0` warnings, `0` errors.
   - `next build`: Compiled cleanly (`/` `62.9 kB`, `151 kB` First Load JS), all generated chunks pass `node --check`.
3. **Backend Maven Suite (`mvn -f services/api/pom.xml test -o -q`):**
   - **Result:** Exited `0`; Surefire XML tally: `run=453, passed=453, failures=0, errors=0, skipped=0`.
4. **Live Playwright Chromium Visual & DOM Verification (`1440x900`, `768x1024`, `390x844`):**
   - Verified against live Next.js (`next start`) + Spring Boot API (`earthpulse-api` JAR) + PostgreSQL (`earthpulse-postgres`):
     - Zero horizontal overflow across desktop (`1440 === 1440`), tablet (`768 === 768`), mobile home (`390 === 390`), collapsed mobile sheet (`390 === 390`), and expanded mobile news (`390 === 390`).
     - Desktop Location card dimensions stayed locked at `424x590` (`x: 996, y: 76`) across Weather ↔ News 3D flips, cleanly above the bottom-right globe toolbar.
     - Verified live `20` Global News cards (`19px` headlines) and `30` first-party Bengaluru location news stories on the flipped News face with `WeatherAtmosphere` paused (`data-animations-paused="true"`).
     - Verified condition scene transitions (`sunny`, `rain`, `haze`, `snow`, `thunderstorm`), HTTP 500 `neutral` fallback, rapid repeated Weather/News toggles, close during flip transition, `>=44px` mobile touch targets, and `prefers-reduced-motion` (`transform: none`).

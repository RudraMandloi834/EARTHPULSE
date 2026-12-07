# EARTHPULSE — Mobile UX Cleanup & Responsive News Discovery Report

**Base Commit:** `1376296` (`main`)
**Scope:** Responsive mobile UX cleanup (< 768px), single-overlay panel exclusivity, mobile compact Global News filtering & reading flow, dark accessible select dropdowns, and Playwright viewport verification while preserving the Cesium globe, desktop (`>= 768px`) layout, Midnight Orbit dark theme, and all news/weather API contracts.

---

## 1. Summary of Changes

### 1.1 Centralized Overlay Exclusivity (`apps/web/src/features/layout/panelState.ts`, `apps/web/src/app/page.tsx`)
- Extended `PrimaryPanel` with `"LOCATION_SEARCH"` and `"SECONDARY_MENU"` alongside `"NONE"`, `"LOCATION"`, `"GLOBAL_NEWS"`, and `"LAYERS"`.
- Added `OPEN_LOCATION_SEARCH`, `CLOSE_LOCATION_SEARCH`, `TOGGLE_SECONDARY_MENU`, and `CLOSE_SECONDARY_MENU` reducer actions in `panelReducer` so at most one overlay can remain active at any time.
- Wired `isMenuOpen`, `onToggleMenu`, `onCloseMenu`, `isSearchOpen`, and `onSearchOpenChange` in `apps/web/src/app/page.tsx` so opening search, selecting a place, opening Global News, or opening the secondary menu automatically closes any competing panel.

### 1.2 Responsive Navbar & Mobile Secondary Sheet (`apps/web/src/components/layout/Header.tsx`)
- Removed `backdrop-blur-xl` from `<header>` (replaced with solid `bg-[#080B10]/95`) so viewport-fixed overlays (`LocationSearch` suggestions and mobile menu sheet) anchor cleanly to the mobile viewport rather than a `backdrop-filter` containing block.
- Shortened mobile search placeholder to `"Search..."` so it remains untruncated down to `320px` width alongside the globe home button, `News` button, and overflow trigger.
- Kept the desktop dropdown menu (`data-testid="navbar-more-menu"`) opaque (`bg-[#0B111A]`) inside `hidden md:block`, and added a dedicated mobile bottom sheet (`data-testid="mobile-more-menu-sheet"`) with opaque `#0B111A` surface and `46px+` row targets.
- Stopped `Escape` key propagation in capture phase when closing the More menu or nested menus so pressing `Escape` dismisses only the active menu without unexpectedly closing underlying cards.

### 1.3 Full-Width Mobile Location Search Suggestions (`apps/web/src/components/layout/LocationSearch.tsx`)
- Rendered `data-testid="location-search-listbox"` as a viewport-aligned mobile container (`fixed left-2.5 right-2.5 top-[64px] sm:absolute sm:left-0 sm:right-0 sm:top-12`) with opaque `bg-[#0B111A]` background.
- Allowed long place titles and subtitles to wrap cleanly across multiple lines with `min-h-[48px]` option buttons and vertical scrolling (`max-h-[min(60dvh,380px)]`).
- Stopped `Escape` propagation inside `handleKeyDown` so pressing `Escape` dismisses suggestions and blurs the search input cleanly.

### 1.4 Mobile Global News Stream & Filter Bottom Sheet (`apps/web/src/components/news/NewsDrawer.tsx`, `apps/web/src/components/ui/ResponsiveSheet.tsx`)
- Updated `ResponsiveSheet.tsx` expanded mobile sheet height from `min(84dvh, calc(100dvh-68px))` to `calc(100dvh-64px)` and docked inline story count telemetry (`Global • N stories`) inside the compact mobile header to maximize initial reading area.
- On mobile (`< 768px`), replaced multi-row filter controls with a single compact row (`data-testid="mobile-news-controls"`): Country `DarkSelect` (`mobile-country-filter-select`), `Top` / `Latest` sort switch (`mobile-sort-mode-ranked-btn`, `mobile-sort-mode-latest-btn`), and a `"Filters"` button (`mobile-filters-toggle-btn`) with active filter count badge.
- Moved Keyword Search, Topic/Category `DarkSelect` (`mobile-category-filter-select`), Time Window (`1h`–`30d`), `For You`, `2+ Sources`, `Breaking Only`, and `My Interests` into an opaque bottom sheet (`data-testid="mobile-filters-sheet"`).
- Exported `buildMobileActiveFilterChips` so active advanced filters render as removable pills (`data-testid="mobile-active-filter-chips"`) above the feed only when non-default filters are applied.
- Preserved the desktop (`hidden md:block`) Global News filter workflow and all desktop `data-testid` selectors (`filter-global-btn`, `filter-india-btn`, `filter-us-btn`, `filter-gb-btn`, `timeline-filter-strip`, `news-filters-toggle-btn`, `sort-mode-ranked-btn`, `sort-mode-latest-btn`).

### 1.5 Readable Mobile Cards & Accessible Dark Select Controls
- Improved article headline/body hierarchy in `apps/web/src/components/news/NewsArticleCard.tsx` (`text-[17px] sm:text-[18px] md:text-[19px]` titles, `text-[15px] md:text-sm` excerpts, `min-h-[40px]` action targets).
- Added `color-scheme: dark;` in `apps/web/src/styles/globals.css` and created reusable `DarkSelect` (`apps/web/src/components/ui/DarkSelect.tsx`) with explicit dark surfaces (`#0B111A` menu, `#192330` selected row, `#75D8E8` active text, `#F1F5F9`/`#E2E8F0` option labels), keyboard support (`ArrowDown`/`ArrowUp`/`Enter`/`Escape` with capture-phase stopPropagation), and pointer-outside close.
- Replaced OS-native `<select>` controls with `DarkSelect` across `NewsDrawer.tsx`, `EnvironmentalDetailPanel.tsx`, `HistoricalArchiveView.tsx`, and `EventIntelligenceDrawer.tsx`.

---

## 2. Verification Results

### 2.1 Automated Unit Tests, Lint, and Production Build (`apps/web`)
- `npm --prefix apps/web test`: **20 test files, 264 tests passed** (includes new exclusivity tests in `apps/web/src/features/layout/panelState.test.ts` and filter-chip regression tests in `apps/web/src/components/news/NewsDrawer.test.ts`).
- `npm --prefix apps/web run lint`: **Passed** (`No ESLint warnings or errors`).
- `npm --prefix apps/web run build`: **Passed** cleanly via `next build`.

### 2.2 Live Playwright Chromium Responsive E2E Verification
Executed against a live production Next.js server (`next start -p 3001`) backed by the local Spring Boot API (`:8080`) + PostgreSQL (`earthpulse-postgres`):
- Verified all checklist interactions across **all 5 viewports** (`320x700`, `360x800`, `390x844`, `412x915`, `1440x900`) with **0 horizontal overflow**, **0 page errors**, and **0 console errors**:
  - `320x700`: navbar height `61px`, first Global News card top `242px`, `DarkSelect` background `rgb(11, 17, 26)`, `consoleErrorCount: 0`.
  - `360x800`: navbar height `61px`, first Global News card top `254px`, `DarkSelect` background `rgb(11, 17, 26)`, `consoleErrorCount: 0`.
  - `390x844`: navbar height `61px`, first Global News card top `254px`, `DarkSelect` background `rgb(11, 17, 26)`, `consoleErrorCount: 0`.
  - `412x915`: navbar height `61px`, first Global News card top `242px`, `DarkSelect` background `rgb(11, 17, 26)`, `consoleErrorCount: 0`.
  - `1440x900`: navbar height `61px`, desktop inline controls verified intact, first Global News card top `387px`, `DarkSelect` background `rgb(11, 17, 26)`, `consoleErrorCount: 0`.
- Verified visually via Chromium screenshots (`320x700`, `360x800`, `390x844`, `1440x900`) that search suggestions, Location Weather/News card (`DarkSelect` retained card on `Escape`), Global News cards, mobile Filters bottom sheet, Country dropdown (`DarkSelect`), and `Explore Views` mobile bottom sheet render with high contrast and no overlap.

---

## 3. Known Limitations & Notes
- Location News card Weather/News internal vertical room still mirrors the compact `h-[75vh]` collapsed / `h-[82vh]` expanded mobile card heights while keeping the location heading and Weather/News flip switch fixed above the scrollable list.
- Live headless Chromium verification routed browser `:8080` API calls through Playwright context handlers with an `http://localhost:3000` `Origin` header because the running local Spring Boot API process restricts CORS origins to `http://localhost:3000`.

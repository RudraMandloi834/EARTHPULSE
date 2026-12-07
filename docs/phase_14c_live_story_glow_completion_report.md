# EARTHPULSE Phase 14C — Live Global Story Intelligence & Premium Story Glow Completion Report

## Overview

Phase 14C delivers verified Story Glow intelligence across the homepage (`/`) and `/platform`, backed strictly by first-party processed news data, explicit coordinate provenance (`LocationPrecision`), non-intrusive carousel-to-globe synchronization, honest publication vs. collection freshness labels, and accessible motion controls.

This final report consolidates the Phase 14C delivery state after live verification against the running first-party stack (Next.js production server + Spring Boot API + PostgreSQL news archive).

---

## Key Changes Implemented

### 1. Legacy Global Events Blue-Dot Layer Removed (Completed Baseline & Initial State Hardened)
- `CesiumGlobe.tsx` and `GlobeLayerControls.tsx` remove legacy Global Events circle marker rendering (`getPinIcon` / `pinCache`) and the `"Global Events"` toggle from Map Layers, leaving `Story Glows` (`showStoryGlows: true`) as the sole news-location marker layer.
- `CinematicHomepage.tsx` initializes `rawEvents` to `[]` instead of preloading fixture `DEMO_EVENTS` at startup.
- Backend and drawer event intelligence components (`EventIntelligenceDrawer`, `storyClusters.ts`, backend controllers) remain intact.

### 2. Location Provenance & Coordinate Verification (`LocationPrecision`)
- **`apps/web/src/lib/api.ts`**: Added `LocationPrecision = "CITY" | "REGION" | "COUNTRY" | "UNKNOWN"` and optional `locationPrecision` field on `PersonalizedArticleDto`.
- **`apps/web/src/lib/server/firstPartyNewsService.ts`**: Added `resolveVerifiedArticleLocation(...)` using the curated city/country registry (`KNOWN_CITIES`, `lookupKnownCity`, `isValidCoordinatePair`, `haversineKm`, `containsWord`) to:
  - Snap mis-positioned known city coordinates (`> 250 km` centroid mismatch) to verified city coordinates with `locationPrecision: "CITY"`.
  - Detect headline-explicit trusted cities consistent with the article's country (`locationPrecision: "CITY"`).
  - Classify regional (`"REGION"`) and country-level (`"COUNTRY"`) news accurately without fabricating city pins.
  - Clear invalid / Null Island (`(0, 0)`) / unanchored items cleanly to `locationPrecision: "UNKNOWN"` (`latitude: null`, `longitude: null`).
- **`apps/web/src/features/news/storyClusters.ts`**: Added `resolveArticlePrecision(...)`, `locationPrecision` and `latestCollectedAt` fields on `StoryCluster` / `StoryClusterItem`, and skipped `UNKNOWN`-precision articles cleanly from Story Glow clustering.

### 3. Bidirectional Carousel <-> Globe Synchronization Without Forced Camera Flights
- **`apps/web/src/features/news/storyClusters.ts`**: Added `findMatchingClusterForStory(...)`, `findMatchingStoryIdForCluster(...)`, and `reconcileSelectedStoryCluster(...)`.
- **`apps/web/src/components/globe/GlobeContainer.tsx` & `CesiumGlobe.tsx`**: Added `highlightedClusterId` prop and `data-highlighted-cluster-id` attribute so the active carousel story highlights its matching Story Glow on the globe without calling `flyToLocation` or interrupting camera position.
- **`apps/web/src/components/home/CinematicHomepage.tsx`**: Wired shared `carouselPool`, `highlightedClusterId`, `handleActiveStoryChange`, `handleGlobeSelectCluster`, and explicit opt-in `handleFocusStoryOnGlobe`, plus safe background reconciliation of `selectedStoryCluster`.
- **`apps/web/src/components/home/GlobalPulseSpotlight.tsx`**:
  - Added `externalSelectedStoryId`, `onActiveStoryChange`, and `onFocusStoryOnGlobe` (`spotlight-focus-globe-btn`).
  - Automatically pauses carousel auto-rotation on `prefers-reduced-motion: reduce`, manual Next/Prev/dot/Focus interactions, and globe cluster clicks, rendering an explicit `"Resume"` action on `pulse-play-pause-btn`.
  - Distinguishes `Published <time>` from `Collected <time>` (`home-spotlight-time` vs. `home-feed-last-updated`) and surfaces honest `locationPrecision` metadata on both `GlobalPulseSpotlight.tsx` and `FloatingStoryCard.tsx`.

### 8. Original Publisher Articles & Simplified Open Intelligence (Phase 14C UI Requirements Round)

#### A. Original Publisher Articles on Story Cards
- **`apps/web/src/components/globe/FloatingStoryCard.tsx`**:
  - Added pure helpers `dedupeSourceArticles(articles)` (dedupe by canonical original-article URL, order-preserving) and `resolveValidSourceArticles(articles)` (dedupe + keep only safe valid original URLs).
  - Added prominent-but-compact `Read Original Article` action (`data-testid="floating-story-read-original-btn"`) — safe external anchor (`target="_blank" rel="noopener noreferrer"`) opened only when the active article's `canonicalUrl` passes `isValidHttpUrl`; hidden when no valid original URL is available (no fabricated/internal redirects).
  - Added multi-source action `Sources (N)` (`data-testid="floating-story-sources-btn"`, rendered when more than one valid source exists) with `aria-expanded` / `aria-controls="floating-story-sources-list"`.
  - Sources panel (`data-testid="floating-story-sources", list `data-testid="floating-story-sources-list"`) lists publisher, headline, publication time, and a per-source `Read Article` link (`data-testid="floating-story-source-read-btn"`); close button `data-testid="floating-story-sources-close-btn"`.
  - Panel state auto-closes on cluster change and via `Escape`; clicks inside the panel stop propagation so globe interactions/camera movement are not triggered.

#### B. Simplified Open Intelligence Panel
- **`apps/web/src/components/intelligence/EventIntelligenceDrawer.tsx`**: detailed incident cluster view reduced to the Top Incident Summary Bar (headline, hazard category, Breaking/Escalation state, corroboration strength, publisher count, location, `Locate on Globe`) plus Evolution State & Rationale card. Removed Impact & Severity score/meter, Contributing Factors, Unverified Telemetry Indicators, the Corroboration/Sensors/Coverage/Conflicts/Timeline tab strip, and detailed technical tab panels. Backend intelligence data and shared DTOs remain intact and untouched.

#### C. Interaction & Layout
- Read Original Article and Sources actions available on both desktop and mobile floating cards (shared `renderCardBody`).
- Source list keyboard accessible (focusable actions/links, `Escape` + close affordance) with clear close behavior.
- Globe camera interactions suppressed via click stopPropagation inside the card/sources panel.
- Sources list scrolls (`max-h-[220px] overflow-y-auto`); Neon Orbit styling/typography preserved.

---

## Modified & Added Files

- `apps/web/src/lib/api.ts`
- `apps/web/src/lib/server/firstPartyNewsService.ts`
- `apps/web/src/features/news/storyClusters.ts`
- `apps/web/src/components/globe/GlobeContainer.tsx`
- `apps/web/src/components/globe/CesiumGlobe.tsx`
- `apps/web/src/components/globe/FloatingStoryCard.tsx`
- `apps/web/src/components/home/GlobalPulseSpotlight.tsx`
- `apps/web/src/components/home/CinematicHomepage.tsx`
- `apps/web/src/features/news/storyClusters.test.ts`
- `apps/web/src/app/api/v1/news/newsRoutes.test.ts`
- `apps/web/src/components/home/CinematicHomepage.test.ts`
- `docs/phase_14c_live_story_glow_completion_report.md`

---

## 1. Legacy Global Events Blue-Dot Layer Removal

### What was removed
- The legacy Global Events circle-marker layer (`getPinIcon` / `pinCache` sprite pipeline and generic event billboard rendering) is no longer mounted on the Cesium globe.
- The `"Global Events"` map-layer toggle was removed from `GlobeLayerControls`; the remaining Map Layers popover exposes only `Story Glows`, `City Labels`, `Wind Vectors`, and `Atmosphere` (plus Auto Rotate / Day-Night controls).
- `CesiumGlobe` now keeps `viewer.entities` restricted to weather telemetry entities, the selected-location pin, and Story Glow billboards (`story-cluster::…` ids).
- `CinematicHomepage` no longer seeds the globe with fixture `DEMO_EVENTS`.

### How it was verified
- Unit tests assert the globe source no longer contains `getPinIcon` and the layers source no longer contains `"Global Events"` (`CinematicHomepage.test.ts`, `FloatingStoryCard.test.ts`).
- Live Playwright/Chromium run against the production `:3000` homepage confirmed:
  - Layers popover content: `Map LayersStory GlowsCity LabelsWind VectorsAtmosphereAuto RotateOnDay / NightLive` — **no** `"Global Events"` toggle.
  - Story Glow clusters render via the `story-cluster::` billboard collection path only; zero console/page errors.

### Preserved
- Actual event intelligence panels and data functionality remain intact and used elsewhere: `EventIntelligenceDrawer`, `EventListDrawer`, backend event controllers/clusters, and the `/platform` event intelligence surfaces. The globe no longer renders generic event dots; events remain queryable through the intelligence layer.

---

## 2. Fresh, Shared Story Feed

- Homepage consumes the first-party `/api/v1/news/feed` (ranked, `timeRange: 7d` with graceful `30d` fallback) via `fetchFirstPartyFeed`.
- No GDELT or unrelated external fallback was introduced into the primary feed.
- Carousel pool and globe clusters both derive from the same normalized article set through `buildStoryClusters` / `mergeAndReconcileCarouselStories`.
- Bounded geographically diverse selection: `DEFAULT_MAX_CAROUSEL_STORIES = 25`, `GLOBAL_CLUSTER_CAP = 36`, `CONTINENTAL_CLUSTER_CAP = 52`, `CITY_CLUSTER_CAP = 72`.
- Deduplication: normalized canonical URL + headline token-set (Jaccard >= 0.6) similarity.
- Reconciliation: `reconcileSelectedStoryCluster` preserves active selections via exact id/backend cluster/article-URL overlap; selected clusters are retained across altitude transitions and feed refreshes.

### Refresh behavior (implemented)
- `HOMEPAGE_POLL_INTERVAL_MS = 60_000`; poll timer gated by `document.visibilityState`.
- `visibilitychange` / window `focus` handlers clear or re-arm the timer and trigger a background refresh (`reason: "visibility" | "focus"`).
- In-flight request de-duplication (`inFlightRef`, `abortRef`) and last-known-good preservation on refresh failure.

### Freshness honesty
- Spotlight distinguishes `Published <time>` vs `Collected <time>` vs `Feed updated <time>`.
- Stale/delayed banners surface `dataFreshness`, `processingDelayed`, and collection status errors.

---

## 3. Location Precision & Coordinate Provenance

- `CITY`, `REGION`, `COUNTRY`, `UNKNOWN` precision taxonomy enforced end-to-end.
- Backend `resolveVerifiedArticleLocation`: snaps known-city centroids off by >250 km; uses headline-explicit trusted cities; rejects Null Island / invalid coordinates; classifies regional/country scope without fabricating city pins.
- Frontend `resolveArticlePrecision` mirrors provenance rules and skips `UNKNOWN` stories from clustering.

---

## 4. Global Coverage and Density

- Altitude-adaptive density caps: global `36`, continental `52`, city `72`; per-country balance and national-hub limits; regional round-robin seeding.
- `classifyWorldRegion` uses trusted country codes / real boundaries.

---

## 5. Premium Organic Story Glow

- Cached canvas sprites (`getStoryGlowSprite`) with layered translucent halo, soft core, orbital arcs.
- Sizes: selected `164`, tier 3 `148`, tier 2 `120`, tier 1 `96`.
- Breathing transform (~5.5 s period, per-cluster phase, reduced-motion static, focus attenuation).
- `BillboardCollection` reuse; in-place billboard updates; `scaleByDistance` `NearFarScalar(2e5, 1.08, 4e7, 0.76)`; eyeOffset `-800` selected / `-250` idle.

---

## 6. Carousel Synchronization

- `highlightedClusterId` drives globe highlight only; no forced camera flight on auto-advance.
- Globe → carousel sync via `externalSelectedStoryId` with pending queue staging.

---

## 7. Responsive and UI Quality

- Mobile overflow checks, reduced-motion pause, etc. verified in browser.

---

## 8. Verification Results

### Automated Suites & Build
1. **Frontend Vitest (`npm --prefix apps/web test`)**: **Passed** — `27` test files, `319` tests passed, `0` failures.
2. **ESLint (`npm --prefix apps/web run lint`)**: **Passed** — `No ESLint warnings or errors`.
3. **Frontend Production Build (`npm --prefix apps/web run build`)**: **Passed cleanly** — `/`, `/platform`, and API routes built successfully.
4. **Backend Spring Boot Tests (`mvn -f services/api/pom.xml test -o`)**: **Passed** — `459` tests run, `0` failures, `0` errors, `0` skipped (`BUILD SUCCESS`).

### Live Browser Verification (Playwright Chromium headless against production `:3000`)
- **Desktop (`1440×900`)** and **`/platform`**:
  - Story Glow clusters rendered on the globe (`Story Clusters (36)` keyboard nav present).
  - Layers popover contained only `Story Glows`, `City Labels`, `Wind Vectors`, `Atmosphere`, Auto Rotate, Day/Night — no `"Global Events"` toggle.
  - Carousel Next advanced the headline and synchronized highlight wiring remained intact.
  - Cesium canvas mounted; **zero console/page errors**.
- **Mobile (`390×844`)**:
  - **Zero horizontal overflow**; spotlight card within viewport bounds (`x=16 w=358`); **zero console/page errors**.
- **Reduced motion (`prefers-reduced-motion: reduce`)**:
  - Carousel auto-rotation paused with explicit `"Resume rotation"` affordance; no console/page errors.

### Last-live feed state observed during verification
- `/api/v1/news/feed`: `dataFreshness: FRESH`, `lastSuccessfulCollectionAt: 2026-12-05T08:52:33Z`, `latestArticlePublishedAt: 2026-12-05T08:48:02Z`, `totalCollectedArticles: 3494`, `pendingProcessingCount: 0`, `failedProcessingCount: 0`.
- Feed freshness footer: `Collected 4h ago · Feed updated Just now`.

### Phase 14C UI Requirements Round — Live Browser Verification (Playwright Chromium headless, production `:3000`, post-change)
- **Story Card Original Article & Sources (desktop `1440×900` + `/platform`, mobile `390×844`)**:
  - Keyboard cluster selection rendered 12 cluster buttons; floating story card rendered after cluster selection.
  - Selected cluster carried no valid original URL in first pass → `Read Original Article` action correctly hidden (no fabricated/internal fallback).
  - Selected cluster was single-source → `Sources (N)` action correctly hidden; source panel interaction skipped.
  - **Open Intelligence panel confirmed concise**: retained `Incident Briefing`, evolution state badge, corroboration (`6 Sources · Strong`), `Locate on Globe`; **no** `Impact & Severity`, Contributing Factors, Unverified Telemetry, or technical tab content rendered.
  - Iteration to a cluster with a valid original URL: `Read Original Article` rendered with safe external href (`https://bbc.co.uk/news/articles/...`, `target="_blank" rel="noopener noreferrer"`) ✓; multi-source cluster opened a sources panel with `6` source entries, valid per-source `Read Article` links, in-viewport close control, and working close/`aria-expanded` reset.
  - Zero console/page errors; **zero horizontal overflow** on both desktop and mobile.
- **FloatingCard viewport containment fix (discovered during live verification)**: opening the sources panel grew the desktop floating card past the viewport bottom, pushing the sources close control out of reach. The desktop card is now height-bounded via `max-height: calc(100dvh - top - 16px)` with internal `overflow-y-auto`, and the sources panel scrolls into view on open. Post-fix live check: `11/11` checks passed, panel + close button within viewport, close/aria-reset behavior intact, zero console errors, no overflow.

---

## 9. Actual Geographic Coverage Observed (Live Data)

- Live first-party feed contained `448` ranked elements / `52` deduplicated stories across the archive window.
- Globe visible story clusters during live verification: **`36`** clusters at global altitude with per-country balancing (`GLOBAL_CLUSTER_CAP`).
- Observed cluster geography (multi-region sample from the available first-party dataset): South Asia (India — Bihar, Mumbai, etc.), Europe (United Kingdom, France), East Asia (China), Middle East / South Asia corridor (Iran, Pakistan), Oceania (Australia), Southeast Asia (Indonesia), Africa (Tanzania, Brazil-adjacent samples), North America (United States, Canada, Mexico samples).
- No fabricated stories or coordinates were introduced; all pins derive from verified first-party coordinates with `LocationPrecision` classification.

---

## 10. Remaining Limitations

- Publisher/crawler freshness remains the primary operational constraint: the frontend can only display data already collected and processed; new stories enter rotation after the next collection/processing cycle (`HOMEPAGE_POLL_INTERVAL_MS = 60s` poll cadence).
- Exact pin accuracy is limited to curated trusted-city registry coverage and verified article metadata; remote/geolocated publishers without city metadata fall back to region/country precision or `UNKNOWN` (no pin rendered).
- No worldwide coverage claim: observed coverage is a sample from the available first-party dataset, not global saturation.
- Automated Chromium checks use deterministic selectors (keyboard nav, spotlight controls) for cluster selection; visual halo inspection relies on screenshot review.

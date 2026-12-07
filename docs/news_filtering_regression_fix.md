# News Filtering Regression Fix (Country, Category, and Timeline)

**Base Commit:** `949d1e3` (Phase 13T Globe-First UX Redesign + WeatherAtmosphere)  
**Target Branch:** `main`  
**Scope:** End-to-end remediation of Country, Category/Topic, and Timeline filtering across `apps/web` and `services/api`.

---

## 1. Root Causes Identified

### Frontend (`apps/web`)
1. **POST Instead of Canonical GET Query Parameters (`apps/web/src/lib/api.ts`)**: `fetchFirstPartyFeed` called `POST /api/v1/news/feed`, whereas the primary filter contract uses `GET /api/v1/news/feed` with explicit query parameters (`country`, `category`, `timeRange`, `q`, `sortBy`, `mode`, `personalized`, `interests`, `categories`, `countries`, `regions`, `cities`, `minCorroboration`, `breakingOnly`, `deduplicate`, `lat`, `lon`, `page`, `size`).
2. **Stale Article Display & 250ms Global Debounce (`apps/web/src/components/news/NewsDrawer.tsx`)**:
   - Changing Country, Category, or Timeline waited behind a uniform `250ms` timeout and left `feed` populated while the next request loaded, allowing the UI header to show the newly clicked country/filter while still rendering the previous country's articles.
   - Category (`topic`) and Timeline (`timespan`) controls were tucked inside a collapsed secondary panel and mapped only 9 legacy `TOPIC_PRESETS` (`category` parameter was never sent, only legacy `topic`).
   - Reading `activeCoordinates` directly in the fetch `useEffect` dependency array caused Cesium globe auto-rotation (~0.02°/frame camera updates) to repeatedly abort and restart filter requests mid-flight.

### Backend (`services/api`)
1. **Unfiltered 300-Row Fetch Window (`PersonalizedDiscoveryService.java`)**: `assembleNeutralCandidates` queried `findRecentWithPublisherAfter(cutoff, PageRequest.of(0, 300))` without pushing down `country`, `category`, or `q` predicates, causing non-India stories (`US`, `JP`, etc.) outside the newest 300 global rows to disappear (`US 30d` returned only 9 items instead of 35; `JP` only 2 instead of 7).
2. **Category Keyword False Positives (`PersonalizedRelevanceEngine.java`)**: `matchesTopicOrCategory` fell back to broad keyword matching even when an article already carried an explicit non-matching `primaryCategory`, allowing `TECHNOLOGY_AI`/`BUSINESS_ECONOMY` stories to leak into `POLITICS_GOVERNMENT`/`SPORTS`.
3. **Country Subject-Mention Leakage (`PersonalizedRelevanceEngine.java`)**: `matchesCountry` ran `isSubjectCountryMatch` even when structured `countryCode`/`country` already belonged to another country, leaking foreign articles mentioning `UK`, `US`, or `India` in headlines/bodies.
4. **Incomplete Neutral Cache Key (`PersonalizedDiscoveryService.java`)**: `buildNeutralCacheKey` omitted `mode` and `sortBy` and did not canonicalize category aliases.
5. **JSONB Type Casting in Criteria Pushdown**: Resolved during live PostgreSQL verification (`Parameter 1 of function 'lower()' has type 'STRING', but argument is of type 'java.lang.String' mapped to '3001'`) by matching `primaryCategory` cleanly via indexed VARCHAR predicates instead of applying `lower()` to the JSONB `matched_categories` column.

---

## 2. Implemented Changes

### Backend (`services/api`)
- [PersonalizedRelevanceEngine.java](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/discovery/service/PersonalizedRelevanceEngine.java):
  - Added `canonicalizeCategoryToken(String)` normalizing legacy aliases (`TECH` -> `TECHNOLOGY_AI`, `FINANCE` -> `BANKING_FINANCE`, `POLITICS` -> `POLITICS_GOVERNMENT`, `ECONOMY`/`BUSINESS` -> `BUSINESS_ECONOMY`, `SECURITY`/`GEOPOLITICS`/`DEFENSE` -> `GEOPOLITICS_DEFENSE`, etc.).
  - Enforced strict canonical `primaryCategory` + `secondaryCategories` evaluation before restricting keyword fallback exclusively to uncategorized / `GENERAL_NEWS` items.
  - Restricted `matchesCountry` so items with structured `countryCode`/`country` belonging to another country never leak via text subject tokens.
- [PersonalizedDiscoveryService.java](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/discovery/service/PersonalizedDiscoveryService.java):
  - Expanded `buildNeutralCacheKey` to isolate cache entries by `(timeRange, countryCode, topic, query, mode, sortBy)` while preserving user-preference isolation.
  - Added JPA `Specification` pushdown (`buildFilteredFeedSpec`) to filter by `cutoff`, `countryCode`, `primaryCategory`, and `q` directly in PostgreSQL when filters are active, falling back cleanly to `findRecentWithPublisher*` for unfiltered requests.

### Frontend (`apps/web`)
- [newsFeedQuery.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/newsFeedQuery.ts):
  - Added centralized `NewsFeedQueryState` + `newsFeedQueryReducer` supporting independent, combinable Country, Category (all 14 canonical categories + `ALL`), Timeline (`1h`, `24h`, `48h`, `7d`, `30d`), Search `q`, Sort, Discovery preset, Multi-source, Breaking Only, Pagination reset, and `CLEAR_FILTERS`.
  - Added `serializeFeedScopeKey`, `shouldClearFeedOnQueryChange`, `COUNTRY_QUICK_PICKS` (`Global`, `India`, `US`, `UK`), `FEED_TIME_RANGES`, `CANONICAL_FEED_CATEGORIES`, and `buildFirstPartyFeedRequestParams`.
- [api.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/lib/api.ts):
  - Updated `PersonalizedDiscoveryRequest` and migrated `fetchFirstPartyFeed` from `POST` to `GET /api/v1/news/feed?<URLSearchParams>` with `cache: "no-store"`, Null Island `(0,0)` omission, and `AbortError` propagation for superseded requests.
- [NewsDrawer.tsx](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/news/NewsDrawer.tsx):
  - Exposed visible Country quick pills (`Global`, `India`, `US`, `UK`) + `All Countries` dropdown, canonical Category dropdown (all 14 categories + `All Topics`), Timeline segmented pill strip (`1h`, `24h`, `48h`, `7d`, `30d`), Search box, Sort strip, and `Clear` button.
  - Wired render-synchronous `feedEnvelope` scope matching (`serializeFeedScopeKey`) + `AbortController` + request sequence tokens so old country/category articles never flash on filter switches, while debouncing only text search (`300ms`) and firing immediate (`0ms`) fetches on filter/sort/page changes.
  - Stored coordinates in `activeCoordinatesRef` so Cesium idle globe rotation never aborts active filter fetches.
  - Updated exact UI strings for empty results (`"No articles found for these filters."`) and transient request failure (`"Unable to load news. Retry."` with active `Retry` recovery).

---

## 3. Verification Results

- **Backend Test Suite (`mvn -f services/api/pom.xml test -o`)**: `Tests run: 455, Failures: 0, Errors: 0, Skipped: 0` (`BUILD SUCCESS`), including new unit and PostgreSQL integration tests in:
  - [PersonalizedRelevanceEngineTest.java](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/discovery/service/PersonalizedRelevanceEngineTest.java)
  - [PersonalizedDiscoveryServiceTest.java](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/discovery/service/PersonalizedDiscoveryServiceTest.java)
  - [FirstPartyFeedIntegrationTest.java](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/discovery/service/FirstPartyFeedIntegrationTest.java)
- **Frontend Test Suite (`npm --prefix apps/web test -- --run`)**: `Test Files 20 passed (20)`, `Tests 260 passed (260)`, including:
  - [newsFeedQuery.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/newsFeedQuery.test.ts)
  - [FirstPartyFeed.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/news/FirstPartyFeed.test.ts)
- **Frontend Lint & Production Build**: `next lint` (`No ESLint warnings or errors`) and `next build` succeeded cleanly.
- **Live PostgreSQL API & Headless Chromium Playwright E2E Verification**:
  - Verified live `GET /api/v1/news/feed` against 2,324 PostgreSQL rows: `Global 30d` (295), `India (IN) 30d` (288, strictly `IN`), `UK (GB) 30d` (90, strictly `GB`), `US 30d` (35, strictly `US`), `Japan (JP) 30d` (7, strictly `JP`), `Technology & AI` (87, strictly `TECHNOLOGY_AI`), `Sports` (6, strictly `SPORTS`), `Politics & Gov` (291, strictly `POLITICS_GOVERNMENT`), `IN + TECHNOLOGY_AI + 24h` (25), `GB + POLITICS_GOVERNMENT + 7d` (5), `GB 24h` (42) <= `GB 7d` (78) <= `GB 30d` (90), and `1h` (`NO_MATCHES`, 0).
  - Verified interactive Chromium flows (desktop `1440x900` and mobile `390x844`): immediate country switches (`Global -> India -> UK -> US`), combined `UK + POLITICS_GOVERNMENT + 7d`, `1h` empty state (`"No articles found for these filters."`), `Clear` reset, rapid sequential filter switches canceling superseded requests, and forced 503 failure + `Retry` recovery (`"Unable to load news. Retry."` -> `"Japan • 7 stories"`) with 0 page/console errors.

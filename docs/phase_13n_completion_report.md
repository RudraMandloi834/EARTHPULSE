# EARTHPULSE — Phase 13N: Personalized News Discovery & Relevance Engine Completion Report

## 1. Existing Components Reused
- **Phase 13E Preferences & Persistence (`apps/web/src/features/news/userPreferences.ts`)**: Reused `earthpulse_news_preferences_v1` `localStorage` persistence, cross-tab `storage` / custom event synchronization, and validation rules, extending `UserNewsPreferences` with optional `preferredCategories`, `preferredCountries`, `preferredRegions`, and `preferredCities`.
- **Phase 13D/13E Ranking & Topic Registries (`NewsRankingService.java`, `NewsTopicCategory.java`, `CountryRegistry.java`, `GeographicRelevanceEngine.java`)**: Reused topic keyword matching, sovereign country resolution, headline near-duplicate Jaccard similarity, and `LOCAL > REGIONAL > NATIONAL > UNCERTAIN` locality evaluation.
- **Phase 13I/13J Processed Archive (`ProcessedArticleEntity`, `ProcessedArticleRepository`)**: Reused verified PostgreSQL/PostGIS processed articles (`processed_articles`) with eager publisher fetching (`findRecentWithPublisher` / `findRecentWithPublisherAfter`).
- **Phase 13M Geographic & Category Intelligence (`ProcessingCategory.java`, `GeographicKnowledgeRegistry.java`, `GeographicIntelligenceView.tsx`)**: Reused canonical 14 category taxonomies, geographic coordinate knowledge base, and Regional Dossier view (adding a cross-synced Follow toggle).
- **Phase 13F/13L Event Intelligence (`EventIntelligenceService`, `EventCorroborationSnapshotRepository`, `PublisherReliabilityEngine`, `EventIntelligenceDrawer.tsx`)**: Reused warm cached clusters, stored corroboration snapshots, and publisher reliability evaluation without altering factual scores.

---

## 2. New Functionality Implemented
- **Backend Discovery Package (`services/api/src/main/java/com/earthpulse/api/discovery/`)**:
  - `PersonalizedPreferenceValidator.java`: Sanitizes and validates user interests, canonical Phase 13M categories, ISO-2 country codes/names, regions, and cities; truncates oversized lists safely; bridges Phase 13E interests to Phase 13M categories.
  - `PersonalizedRelevanceEngine.java`: Deterministic multi-factor ranking engine separating objective `factualScore` from isolated additive `personalizationBoost`, enforcing chronological Latest News ordering, preserving city locality hierarchy in geographic mode, collapsing syndicated/cluster duplicates while retaining original canonical links and publisher attribution, and generating genuine `RelevanceReasonDto` labels (`TOPIC_MATCH`, `CATEGORY_MATCH`, `CITY_MATCH`, `REGION_MATCH`, `COUNTRY_MATCH`, `LOCAL_GEO_CONTEXT`, `BREAKING_NEWS`, `DEVELOPING_EVENT`, `MULTI_SOURCE_CORROBORATION`).
  - `PersonalizedDiscoveryService.java`: Orchestrates neutral candidate assembly from PostgreSQL archive + stored corroboration snapshots + warm cached live feeds/clusters, maintaining strict cache isolation.
  - `PersonalizedNewsController.java`: Stateless `GET` and privacy-safe `POST` endpoints under `/api/v1/news/personalized` with `Cache-Control: no-store` response headers and Jakarta input validation.
- **Frontend Discovery Experience (`apps/web`)**:
  - Extended `userPreferences.ts`, `personalizedRanking.ts` (`getClientRelevanceReasons` + category/region boosts while preventing false 2-letter preposition matching like `"in"`), and `api.ts` (`fetchPersonalizedNews`).
  - Integrated `[For You]` discovery toggle, focus presets (`For You Mix`, `Topics`, `Regions`, `Events`), `2+ Sources` / `Breaking` toggles, transparent relevance reason pills, wire consolidation metadata, globe `Locate` action, and deep-linking (`Event Intel`) to `EventIntelligenceDrawer` inside `NewsDrawer.tsx`.
  - Expanded the existing `My Interests` drawer control with extended Phase 13M categories and preferred countries/cities/regions without adding drawer bloat.
  - Added cross-component `Follow` / `Following` star button inside `GeographicIntelligenceView.tsx` Regional Dossier.

---

## 3. API Changes
- Added `GET /api/v1/news/personalized` and `POST /api/v1/news/personalized`:
  - Supports validated filters: `interests`, `categories`, `countries`, `regions`, `cities`, `country`, `region`, `city`, `topic`, `q`, `timeRange` (`1h`, `24h`, `48h`, `7d`, `30d`, `all`), `minCorroboration`, `breakingOnly`, `developingOnly`, `sortBy` (`ranked`, `latest`), `mode` (`top_stories`, `latest`, `topics`, `geographic`, `events`), `personalized`, `deduplicate`, `contextLat`, `contextLon`, `page`, `size`.
  - Enforces HTTP 400 on invalid pagination (`page < 0`, `size > 100`) or invalid country codes (`INVALID_FILTER`).
  - Returns `PersonalizedFeedResponse` with `factualIntegrityNotice`, `chronologicalOrderPreserved`, `personalizationApplied`, `deduplicatedCount`, `activePreferencesSummary`, `validationWarnings`, and `PersonalizedArticleDto[]`.
- Added `ProcessedArticleRepository.findRecentWithPublisherAfter` & `findRecentWithPublisher` (`LEFT JOIN FETCH p.publisher`).
- Added non-blocking `EventIntelligenceService.getCachedClustersIfAvailable()`.

---

## 4. Ranking & Relevance Behavior
- `factualScore` (`[0.0, 1.0]`): Derived exclusively from recency decay, independent corroboration count/strength, event correlation/breaking signals, and objective publisher reliability.
- `personalizationBoost` (`[0.0, 0.35]`): Added strictly during `ranked` discovery when `personalized=true` based on verified topic, canonical category, city/state/country, active globe proximity (`<= 250 km`), and developing-event alignment.
- **Immutability Invariant**: Personalization never alters `corroborationCount`, `corroborationStrength`, `publisherReliabilityScore`, `breakingNewsState`, `isBreaking`, `eventImpactScore`, or `factualScore`.
- **Latest News Invariant**: `sortBy=latest` forces `personalizationBoost = 0.0` and sorts strictly by publication timestamp descending.
- **Locality Invariant**: City-scoped hierarchical geographic discovery always places `LOCAL` ahead of `REGIONAL` and `NATIONAL`.

---

## 5. Privacy & Caching Safeguards
- **No Server Profiles or Auth Required**: User preferences stay in client browser `localStorage` and are passed statelessly per request (`POST /api/v1/news/personalized` avoids exposing user interests/locations in URL query logs).
- **Neutral Candidate Pool Cache Isolation**: `PersonalizedDiscoveryService` caches only immutable unpersonalized `CandidateArticle` entries keyed strictly by `neutral:{timeRange}:{countryCode}:{topic}:{query}`. No user interest, category, or region preference is ever stored in cache keys or mutated on cached entries.
- **HTTP Cache Header**: Every response sets `Cache-Control: no-store`.
- **Coordinate Guardrail**: Null Island `(0.0, 0.0)` and out-of-range coordinates are stripped/ignored with validation warnings.

---

## 6. Verification & Exact Test Results
- **Backend Unit & Integration Tests** (`mvn -f services/api/pom.xml test -o`):
  - **424 executed, 423 passed, 1 failure (0 errors, 0 skipped)**
  - Includes **12 new Phase 13N tests** (`PersonalizedPreferenceValidatorTest`: 3, `PersonalizedRelevanceEngineTest`: 4, `PersonalizedDiscoveryServiceTest`: 2, `PersonalizedNewsControllerTest`: 3), all 12 passed.
  - Note: The single failure is the pre-existing wall-clock time-sensitive fixture in `NoaaNwsAdapterTest.shouldParsePolygonAlertAndCalculateCentroid` (hardcoded fixture expiry `2026-12-01T16:00:00Z` vs current execution date `2026-12-03`).
- **Frontend Test Suite** (`npm --prefix apps/web test -- --run`):
  - **13 test files passed, 231 tests passed (0 failures)**
  - Includes 8 new Phase 13N tests in `src/features/news/personalizedDiscovery.test.ts` plus existing Phase 13E `userPreferences.test.ts` (8) and `personalization.test.ts` (11).
- **Frontend Lint & Production Build**:
  - `npm --prefix apps/web run lint`: `No ESLint warnings or errors`.
  - `npm --prefix apps/web run build`: Next.js 14.2.18 compiled cleanly (0 errors).
- **Python Crawler Test Suite** (`services/crawler/.venv/bin/pytest services/crawler/tests`):
  - **47 passed in 1.48s** (crawler untouched).

---

## 7. Live API Verification (PostgreSQL + Spring Boot on port 8081)
Tested live against actual stored PostgreSQL archive (`processed_articles`) on `127.0.0.1:5433`:
1. `POST /api/v1/news/personalized` (User A: `interests=["TECH","ECONOMY"]`, `categories=["ENERGY_INFRASTRUCTURE"]`, `countries=["IN"]`, `cities=["Chennai"]`, `timeRange="all"`):
   - HTTP `200`, `Cache-Control: no-store`, `149` deduplicated articles (`1` duplicate collapsed), top result matched Chennai + India + Energy Infrastructure + Economy (`personalizationBoost=0.32`, `factualScore=0.2`).
2. `POST /api/v1/news/personalized` (User B: `interests=["GEOPOLITICS"]`, `countries=["IR"]`, immediately after User A):
   - HTTP `200` (`10ms` neutral cache hit), zero leakage from User A; top results reflected Iran + Geopolitics (`matchedInterests=["GEOPOLITICS"]`, `matchedRegions=["IR"]`, `boost=0.2`).
3. `GET /api/v1/news/personalized?sortBy=latest&interests=TECH&countries=IN&timeRange=all&size=5`:
   - HTTP `200` (`19ms`), `chronologicalOrderPreserved=true`, `personalizationApplied=false`, all `personalizationBoost=0.0`, strictly descending timestamps.
4. `GET /api/v1/news/personalized?country=INVALID_XYZ`:
   - HTTP `400`, `status="INVALID_FILTER"`.
5. Regression endpoints (`200 OK`):
   - `GET /api/v1/geographic-intelligence/coverage` (`186` processed articles)
   - `GET /api/v1/news/countries` (`24` countries)
   - `GET /api/v1/intelligence/publishers/thehindu.com/reliability` (`reliabilityScore=90.0`)

---

## 8. Known Limitations
- Because candidate assembly avoids blocking user requests on slow/rate-limited upstream GDELT HTTP calls when local PostgreSQL archives already contain articles (`>= 15`), fresh live GDELT stories only merge into `/api/v1/news/personalized` once cached by the news service or when the archive is sparse.
- Pre-existing fixture expiry date `2026-12-01T16:00:00Z` in `NoaaNwsAdapterTest.java` now evaluates as `EXPIRED` relative to wall-clock dates after December 1, 2026.

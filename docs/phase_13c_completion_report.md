# Phase 13C Completion Report: Location-Based News Intelligence

## 1. Executive Summary

Phase 13C delivers an explainable, deterministic, and resilient **Location-Based News Intelligence** system for EARTHPULSE. When a user selects any city or settlement on the 3D Cesium globe or via geographic search, the application provides unified access to both live atmospheric intelligence and geographically classified news articles relevant to that specific locality.

The implementation strictly adheres to EARTHPULSE core principles:
1. **Veracity & Zero Hallucination**: No fake news, simulated articles, or fabricated coordinates.
2. **Deterministic Relevance Classification**: Articles are categorized into `LOCAL`, `REGIONAL`, `NATIONAL`, or `UNCERTAIN` using explicit linguistic, dateline, and administrative rules.
3. **Anti-False-Positive Guardrails**: Rejects misattributing national roundups or multi-city policy announcements as local scoops; disambiguates high-ambiguity city names (e.g., Springfield, Paris TX vs Paris FR) using corroborating state/region context.
4. **Resilient Caching & Single-Flight Locks**: Isolated cache keys per city/region/country/timespan/limit with stampede protection and graceful stale-cache fallbacks under upstream rate limits.
5. **Null Island Protection**: Validates all coordinates, rejecting `(0,0)` from triggering globe camera jumps.

---

## 2. Architecture & Components

```
┌────────────────────────────────────────────────────────┐
│  Selected Location (City, Region, Country, Lat, Lon)   │
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│    GET /api/v1/news/location?city={}&region={}&...     │
│   (Single-flight stampede lock + isolated cache key)   │
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│             GeographicRelevanceEngine                  │
│                                                        │
│  - City & Metropolitan Alias Dictionary                │
│  - Ambiguous City Detection & Administrative Anchoring │
│  - Conflicting Geography & Distant Dateline Overrides  │
│  - Multi-City National Roundup Detection               │
│  - Categorization: LOCAL / REGIONAL / NATIONAL / UNCERTAIN
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│           NewsCorrelationService (Phase 13B)           │
│  (Correlates local articles with active natural hazards)│
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│        EnvironmentalDetailPanel.tsx (Midnight Orbit)   │
│  - Segmented Tabs: [Atmosphere] [Location News (N)]    │
│  - Timespan Filter: 24h / 48h / 7d                     │
│  - Explainable Badges & Correlated Event "Locate"      │
│  - Request Sequence Token Race-Condition Protection    │
└────────────────────────────────────────────────────────┘
```

---

## 3. Backend Implementation Details

### 3.1 DTOs and Response Envelopes
- [`LocationNewsResponse.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/dto/LocationNewsResponse.java): Standardized immutable record containing `selectedCity`, `selectedRegion`, `selectedCountry`, `timespan`, `totalCount`, `articles`, `attribution`, `attributionUrl`, `retrievedAt`, and `cached`.
- [`NewsArticleDto.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/dto/NewsArticleDto.java): Enhanced with `relevanceLevel` (`LOCAL`, `REGIONAL`, `NATIONAL`, `UNCERTAIN`) and human-readable `relevanceExplanation`. Backward-compatible constructors ensure existing consumers remain unaffected.

### 3.2 Geographic Relevance Classification Engine
[`GeographicRelevanceEngine.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/service/GeographicRelevanceEngine.java) implements a 7-step deterministic classification pipeline:
1. **Alias & Metropolitan Expansion**: Maps historical and metropolitan names (e.g., Bengaluru/Bangalore, Mumbai/Bombay, Kolkata/Calcutta, Chennai/Madras, Delhi/New Delhi/NCR).
2. **Ambiguous City Disambiguation**: Identifies common homonymous city names (Springfield, Richmond, Paris, Aurora, Portland, Manchester) and requires corroborating regional or country context before assigning `LOCAL`.
3. **Multi-City National Roundup Detection**: Flags articles containing three or more major distinct cities as national roundups (`NATIONAL`).
4. **Civic & Local Keyword Locus**: Prioritizes articles with civic anchors (`municipal`, `bbmp`, `mayor`, `police commissioner`, `metro rail`, `corporation`).
5. **Conflicting Geography & Datelines**: Downgrades articles where an explicit dateline or primary action belongs to a distant city/country.
6. **Regional / State Locus**: Categorizes articles mentioning the parent state/region (e.g., Karnataka for Bengaluru) as `REGIONAL`.
7. **National Fallback & Uncertain Attribution**: Distinguishes nationwide coverage (`supreme court`, `parliament`, `union government`) from unanchored reports (`UNCERTAIN`).

### 3.3 Upstream GDELT Client & Caching
- [`GdeltNewsClient.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/client/GdeltNewsClient.java): Adds `fetchLocationNews(city, region, country, countryCode, timespan, limit)` with safe UTF-8 query encoding, rate limit detection, and negative cooldown caching.
- [`NewsCacheService.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/service/NewsCacheService.java): Implements `buildLocationCacheKey(city, region, country, timespan, limit)` isolating each distinct query configuration.
- [`NewsService.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/service/NewsService.java): Employs single-flight locks per location query key, sorts articles with `LOCAL` at the top, and executes Phase 13B event correlation against active physical hazards.
- [`GlobalExceptionHandler.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/common/GlobalExceptionHandler.java): Added explicit handler for `MissingServletRequestParameterException` returning HTTP 400 Bad Request with structured error responses.

---

## 4. Frontend Implementation Details

### 4.1 Atmospheric & Location News Panel
[`EnvironmentalDetailPanel.tsx`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/weather/EnvironmentalDetailPanel.tsx) was upgraded to host two seamless views:
- **Segmented Header Tabs**: `[Atmosphere]` and `[Location News (N)]` with a live count badge indicating available articles.
- **Coverage Window Filter**: Allows filtering across `24h`, `48h` (default), and `7d`.
- **Race-Condition Protection**: Employs monotonic sequence counter `requestSeqRef` and `AbortController` to cancel pending fetches and discard out-of-order network responses when switching locations rapidly.
- **Explainable Badges**: Visual badges for `Local Coverage`, `Regional Context`, `National News`, and `Uncertain Locality` with tooltips explaining the classification reasoning.
- **Correlated Event Card & Locate Button**: Articles correlated with natural hazards render an interactive preview card with a `Locate Event` button that navigates the Cesium 3D camera to the event epicenter (guarded against `(0,0)` Null Island).
- **Truthful UI States**: Distinct UI displays for Loading, Cached Fallback during rate limits, Upstream Outages, and Honest Empty Results.

### 4.2 Page & API Integration
- [`page.tsx`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/app/page.tsx): Passes `selectedLocation` and `onSelectCoordinates={handleNavigateToCoordinates}` to `EnvironmentalDetailPanel`.
- [`api.ts`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/lib/api.ts): Adds `fetchLocationNews()`, `LocationNewsResponseDto`, `LocationNewsQueryParams`, and `relevanceLevel` on `NewsArticleDto`.

---

## 5. Verification & Test Results

### 5.1 Backend Test Results (`mvn test`)
- **Total Tests Run**: 164
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 0
- **Key Test Suites**:
  - `GeographicRelevanceEngineTest`: 11 tests verifying Bengaluru aliases, ambiguous Springfield disambiguation, conflicting datelines, multi-city national roundups, and explanations.
  - `LocationNewsIntegrationTest`: 6 tests verifying end-to-end sorting, stale cache fallback, Null Island rejection, and empty results.
  - `NewsControllerTest`: 4 tests verifying HTTP 200, HTTP 400 parameter validation, and rate-limit passthrough.

### 5.2 Frontend Test Results (`npm run test`)
- **Total Test Files**: 6 passed
- **Total Tests Run**: 144 passed
- **New Test Suite**: `apps/web/src/features/news/locationNews.test.ts` (11 tests) verifying:
  - Query parameter encoding (including Unicode accents like "São Paulo")
  - HTTP error status and network failure handling
  - Explainable relevance badge mapping (verifying absence of vague "Trending" labels)
  - Monotonic request sequence token race condition protection
  - Truthful fallback state identification
  - Event correlation coordinate validation and strict Null Island rejection

### 5.3 Static Analysis & Production Build
- **Linter**: `npm run lint` -> `✔ No ESLint warnings or errors`
- **Build**: `npm run build` -> Clean Next.js 14 production compilation (static pages 4/4 generated).

### 5.4 Live Endpoint Verification
- `GET /api/v1/news/location?city=Bengaluru&region=Karnataka&country=India&timespan=48h&limit=10` -> HTTP 200 with `LocationNewsResponse` envelope.
- Second identical call -> Returned in 5ms with `"cached": true`.
- Missing required `city` parameter -> HTTP 400 `{"error":"MISSING_PARAMETER","message":"Required parameter 'city' is missing"}`.
- Invalid limit parameter (`limit=-5`) -> HTTP 400 `{"error":"VALIDATION_FAILED","message":"getLocationNews.limit: Limit must be at least 1"}`.
- Frontend root URL `http://localhost:3000` -> HTTP 200.

---

## 6. Files Created and Modified

### Created
- `services/api/src/main/java/com/earthpulse/api/news/dto/LocationNewsResponse.java`
- `services/api/src/main/java/com/earthpulse/api/news/service/GeographicRelevanceEngine.java`
- `services/api/src/test/java/com/earthpulse/api/news/service/GeographicRelevanceEngineTest.java`
- `services/api/src/test/java/com/earthpulse/api/news/LocationNewsIntegrationTest.java`
- `apps/web/src/features/news/locationNews.test.ts`
- `docs/phase_13c_completion_report.md`

### Modified
- `services/api/src/main/java/com/earthpulse/api/news/dto/NewsArticleDto.java`
- `services/api/src/main/java/com/earthpulse/api/news/client/GdeltNewsClient.java`
- `services/api/src/main/java/com/earthpulse/api/news/service/NewsCacheService.java`
- `services/api/src/main/java/com/earthpulse/api/news/service/NewsService.java`
- `services/api/src/main/java/com/earthpulse/api/news/NewsController.java`
- `services/api/src/main/java/com/earthpulse/api/common/GlobalExceptionHandler.java`
- `services/api/src/test/java/com/earthpulse/api/news/NewsControllerTest.java`
- `apps/web/src/lib/api.ts`
- `apps/web/src/components/weather/EnvironmentalDetailPanel.tsx`
- `apps/web/src/app/page.tsx`
- `docs/development-roadmap.md`
- `docs/architecture.md`

# EARTHPULSE — Phase 13T: Location News First-Party Feed Migration

**Date:** 2026-12-03  
**Branch:** `main`  
**Prior Commit:** `6dc9873` (Phase 13S)  

---

## 1. Root Cause: Previous GDELT Dependency in Location News

Although Phase 13O migrated the main **Global News** drawer (`NewsDrawer.tsx`) to `/api/v1/news/feed`, selecting a location on the globe or search bar opened `EnvironmentalDetailPanel.tsx`, whose **Location News** tab still called `fetchLocationNews()` -> legacy `GET /api/v1/news/location` (`NewsController` -> `NewsService.getLocationNews` -> `GdeltNewsClient`).

Because `GdeltNewsClient` enforces a 5-second upstream per-IP cooldown / rate limit, users selecting locations such as **Razavi Khorasan, Iran** immediately saw `"GDELT Rate Limit Active (5s Cooldown)"` instead of EARTHPULSE's collected first-party articles stored in PostgreSQL (`2,324` processed articles across 17 active `ALLOWED` publishers).

---

## 2. New First-Party Location News Endpoint & Pipeline

Added **`GET /api/v1/news/feed/location`** inside `FirstPartyFeedController` (`Cache-Control: no-store`), backed cleanly by `FirstPartyFeedService.getLocationFeed(...)` and `PersonalizedDiscoveryService.discoverLocationFeed(...)` reading exclusively from `processed_articles` + `news_publishers` + `publisher_sources` + `collected_articles`:

- **Parameters Supported:** `city` (or `location`), `region`, `country`, `countryCode`, verified non-`(0,0)` coordinates `lat`/`lon`, `radiusKm` (default `80 km`), `timespan`/`timeRange` (`24h`, `48h`, `7d`, `30d`), `category`/`topic`, stateless `interests` / `personalized`, `page`, and `size`/`limit`.
- **Flexible ISO Country & Registry Resolution:** Uses `CountryRegistry`, `GeographicKnowledgeRegistry`, and arbitrary 2-letter ISO codes so locations outside the 24-country Global News preset selector (such as `IR` / `Iran` or `IS` / `Iceland`) query PostgreSQL accurately rather than failing validation.
- **PostGIS + Indexed DB Queries (`ProcessedArticleRepository.java`):**
  - Uses `findLocationMatchedWithPublisherAfter(...)` with single-query `LEFT JOIN FETCH` across `city`, aliases (`GeographicRelevanceEngine.getAliases`), `stateProvince`, `countryCode`, and `country` / title text within the selected time window (never capped by a global 300-row ceiling).
  - Combines native PostGIS GiST radius lookup (`ST_DWithin(p.location::geography, ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography, :radiusMeters)`) hydrated cleanly via `findWithPublisherByIdIn(...)`.
- **Zero GDELT Fallback / Legacy Compatibility:** `EnvironmentalDetailPanel.tsx` uses strictly `fetchFirstPartyLocationNews()` (`/api/v1/news/feed/location`), renders first-party publisher attribution (`publisherName`, `sourceName`, `"First-Party RSS"` vs `"Permitted Crawl"`, `publishedAtConfidence`, `primaryCategoryDisplayName`, `canonicalUrl`), surfaces honest `LOADING`, `OK`, `EMPTY`, `NO_MATCHES`, `REQUEST_FAILED`, and `STALE` / `ERROR` freshness states, and removes all GDELT cooldown banners, `retryCountdown` timers, and GDELT UI fallbacks. (Legacy `GET /api/v1/news/location` stays isolated for Phase 13C/E backend compatibility tests.)

---

## 3. Geographic Relevance & Anti-False-Positive Hierarchy

Inside `PersonalizedRelevanceEngine.evaluateGeoScope(...)` & `matchesExplicitFilters(...)`:

1. **Strict Tier Ordering (`LOCAL > REGIONAL > NATIONAL > UNCERTAIN`):**
   - **`LOCAL`**: Headline civic/city matches via `GeographicRelevanceEngine`, extracted `city` matching target/aliases without country conflict, or verified city-level coordinates (`city` non-blank) within `80 km` of `(lat, lon)`. Country-centroid rows (`city == null`) are never promoted to `LOCAL` merely because coordinates sit near a national centroid.
   - **`REGIONAL`**: Matching `stateProvince` / regional context without country conflict.
   - **`NATIONAL`**: Matching `countryCode` (`IN`, `GB`, `US`, `IR`, etc.), national indicators, dateline overrides, or multi-city roundups.
   - **`UNCERTAIN` / Conflicting Geography:** Conflicting contexts and unrelated global articles are excluded from the selected location feed (`NO_MATCHES` when zero location-relevant articles exist).
2. **Cache Isolation:** Location candidate pools use strictly neutral keys (`loc:<timeRange>:<city>:<region>:<countryCode>:<lat>:<lon>:<topic>`) with `5s` cross-process DB `count + MAX(processed_at)` watermark checks; user preferences remain strictly client-side and stateless within tiers.

---

## 4. Live PostgreSQL Location Verification Results (`2026-12-03`)

Verified against live Spring Boot (`port 8081`) connected to `earthpulse-postgres` (`2,324` processed articles across 17 active publishers; zero GDELT log lines):

| Selected Location & Window | Response Status | Total Matched | Returned Tier Breakdown (`LOCAL > REGIONAL > NATIONAL`) | Active Publishers Observed | Tier Order Monotonic? |
| --- | --- | ---: | --- | --- | --- |
| **Bengaluru, Karnataka, IN (`24h`)** | `OK` | `293` | `LOCAL: 9`, `REGIONAL: 9`, `NATIONAL: 12` (top 30) | Deccan Herald, India Today, The Better India, The Hindu, The Indian Express, Times of India | **Yes (`true`)** |
| **Bengaluru, Karnataka, IN (`7d`)** | `OK` | `299` | `LOCAL: 15`, `REGIONAL: 9`, `NATIONAL: 6` (top 30) | Above + Scroll.in (`EXACT` timestamps) | **Yes (`true`)** |
| **Mumbai, Maharashtra, IN (`48h`)** | `OK` | `294` | `LOCAL: 10`, `REGIONAL: 3`, `NATIONAL: 17` (top 30) | 8 India publishers (`earthpulse-rss`) | **Yes (`true`)** |
| **London, England, GB (`48h`)** | `OK` | `64` | `LOCAL: 2`, `REGIONAL: 5`, `NATIONAL: 23` (top 30) | BBC News, The Guardian, The Hindu | **Yes (`true`)** |
| **New York, NY, US (`48h`)** | `OK` | `26` | `LOCAL: 2`, `NATIONAL: 24` | France 24, Hindustan Times, NPR News, SCMP, The Guardian, The Hindu, The Indian Express, Times of India | **Yes (`true`)** |
| **Razavi Khorasan, Iran (`48h`)** | `OK` | `10` | `NATIONAL: 10` (`0` fake local/regional matches) | Al Jazeera English, Euronews, Hindustan Times, The Guardian, The Hindu | **Yes (`true`)** |
| **Razavi Khorasan, Iran (`7d`)** | `OK` | `16` | `NATIONAL: 16` (adds DW & Indian Express over 7d) | 7 publishers (`earthpulse-rss`) | **Yes (`true`)** |
| **Reykjavik, Iceland (`48h`)** | `NO_MATCHES` | `0` | `{}` (honest empty match, zero GDELT fallback) | `[]` | **Yes (`true`)** |

---

## 5. Automated Test & Build Results (Executed After Final Code/Test Edits)

| Suite | Command | Exact Observed Result |
| --- | --- | --- |
| **Frontend Vitest** | `npm --prefix apps/web test -- --run` | **15 test files, 239 tests passed** (includes [LocationNewsMigration.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/weather/LocationNewsMigration.test.ts), [FirstPartyFeed.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/news/FirstPartyFeed.test.ts), [NewsDrawer.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/news/NewsDrawer.test.ts), [locationNews.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/locationNews.test.ts), [smoke.test.ts](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/app/smoke.test.ts)) |
| **Frontend ESLint** | `npm --prefix apps/web run lint` | **0 warnings, 0 errors** |
| **Frontend Build** | `npm --prefix apps/web run build` | **Compiled successfully (`next build`)** |
| **Python Crawler** | `services/crawler/.venv/bin/pytest services/crawler/tests` | **51 passed** |
| **Backend Maven** | `mvn -f services/api/pom.xml test -o` | **451 tests run, 0 failures, 0 errors, 1 skipped** *(1 pre-existing live network assumption skip in `OpenMeteoLiveConnectivityTest`; all 450 unit/integration/MockMvc tests including new Location Feed tests in `FirstPartyFeedServiceTest` and `FirstPartyFeedControllerTest` passed)* |

---

## 6. Known Data Coverage Limitations

- First-party Location News coverage depends directly on what EARTHPULSE's 17 active policy-verified (`ALLOWED`) Global & India publishers actually report and how accurately headlines/summaries resolve to municipal/state/country entities.
- Major India/UK/US cities (`Bengaluru`, `Mumbai`, `London`, `New York`) regularly have `LOCAL` and `REGIONAL` stories; smaller provinces or countries without local English-language partner feeds in the registry (such as `Razavi Khorasan, Iran` or `Reykjavik, Iceland`) honestly return country-level `NATIONAL` coverage or `NO_MATCHES` rather than synthetic or GDELT-scraped results.

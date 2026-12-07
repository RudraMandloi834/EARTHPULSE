# Phase 13D Completion Report: Global News Intelligence

## 1. Executive Summary

Phase 13D upgrades the EARTHPULSE **Global News Intelligence** platform into a comprehensive, defensible, and resilient media monitoring experience. It expands upon the baseline reliability established in Phase 13A, the active hazard event-correlation of Phase 13B, and the local settlement classification of Phase 13C.

The implementation resolves critical limitations in open-source news querying while maintaining strict data integrity:
1. **Defensible Country Querying**: Solves the GDELT DOC 2.0 limitation where `sourcecountry:XX` filters exclusively by publisher domain registration rather than geographic subject matter. Country queries are formulated as `(sourcecountry:XX OR ("Country" OR "Demonym"))` to capture domestic press scoops as well as foreign press coverage.
2. **24 Sovereign Jurisdictions Registry**: Implements a validated country registry ([`CountryRegistry.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/service/CountryRegistry.java)) mapping ISO-2 codes to GDELT FIPS codes, demonyms, and subject tokens, exposed via `GET /api/v1/news/countries`. Unregistered country codes are rejected with HTTP 400 Bad Request and structured `INVALID_FILTER` envelopes.
3. **9 Rich Topic Categories + All Intelligence**: Standardizes topic categories (`POLITICS`, `FINANCE`, `ECONOMY`, `TECH`, `GEOPOLITICS`, `DISASTER`, `ENVIRONMENT`, `SCIENCE`, `HEALTH`, and `ALL`) with pre-compiled boolean clauses and keyword matching.
4. **Deterministic Ranking & Near-Duplicate Clustering**: Implements [`NewsRankingService.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/service/NewsRankingService.java) calculating honest multi-factor scores based on recency decay, topic relevance, country relevance, Phase 13B hazard correlation, and wire deduplication ($J \ge 0.55$) computing independent domain `corroborationCount`. No fake "Trending" tags or fabricated readership numbers.
5. **Midnight Orbit 2.0 UI Upgrade**: Upgrades [`NewsDrawer.tsx`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/news/NewsDrawer.tsx) with quick country toggles (`Global`, `India 🇮🇳`, `US 🇺🇸`, `UK 🇬🇧`), a full 24-country dropdown, 10 topic pills, `24h` / `48h` / `7d` window filters, `Top Stories` vs `Latest News` sort modes, corroboration badges, and request sequence race-condition protection.

---

## 2. Architecture & Data Flow

```
┌────────────────────────────────────────────────────────┐
│   NewsDrawer.tsx (Midnight Orbit 2.0 Interface)        │
│   - Country: Global / India / US / UK / 24 Countries   │
│   - Topic: ALL / POLITICS / FINANCE / TECH / ...       │
│   - Time Window: 24h / 48h / 7d                        │
│   - Sort: Top Stories (Ranked) vs Latest News          │
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│  GET /api/v1/news?country={}&topic={}&timespan={}&...   │
│  - Validation: CountryRegistry rejects unknown codes   │
│  - Single-flight stampede lock per cache key           │
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│    GdeltNewsClient (DOC 2.0 Query Construction)        │
│    (sourcecountry:XX OR ("Country" OR "Demonym"))      │
│    AND (Topic Boolean Clause)                          │
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│             NewsRankingService Pipeline                │
│                                                        │
│  1. Title Tokenization & Jaccard Wire Clustering (0.55)│
│  2. Independent Domain Corroboration Counting          │
│  3. Recency Decay Function (48h half-life)             │
│  4. Publisher vs Subject Country Relevance Matching    │
│  5. Topic Match Verification                           │
│  6. Phase 13B Hazard Event Correlation Credit (+0.25)  │
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│       Truthful NewsResponse Envelope & UI Badges       │
│  - Corroboration Badge: "N sources"                    │
│  - Top Story Badge (Score >= 0.70)                     │
│  - Phase 13B Event Card + Locate on 3D Globe           │
└────────────────────────────────────────────────────────┘
```

---

## 3. Backend Implementation Details

### 3.1 Sovereign Country Registry
[`CountryRegistry.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/service/CountryRegistry.java) provides an in-memory, zero-dependency registry of 24 supported sovereign nations:
- **ISO-2 to GDELT FIPS Mapping**: e.g., `GB` -> `UK`, `JP` -> `JA`, `DE` -> `GM`, `AU` -> `AS`, `ZA` -> `SF`.
- **Subject Matter & Demonym Tokens**: Maps demonyms (e.g., `Indian`, `British`, `German`, `Japanese`) and capitals to capture coverage published outside domestic borders.
- **Query Clause Builder**: Builds optimized clauses: `(sourcecountry:XX OR ("Country" OR "Demonym"))`.
- **Validation**: Strict lookup with `isValidCountry(code)` and `getCountry(code)`.

### 3.2 Standardized Topic Categories
[`NewsTopicCategory.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/service/NewsTopicCategory.java) defines pre-compiled boolean clauses and keyword matchers for 10 categories:
- `ALL`: All intelligence categories
- `POLITICS`: Government, parliament, election, minister, legislation, diplomacy, policy
- `FINANCE`: Banking, central bank, interest rate, federal reserve, rbi, currency, stocks
- `ECONOMY`: Economy, inflation, trade, gdp, exports, manufacturing, labor, recession
- `TECH`: Artificial intelligence, technology, semiconductor, cyber, software, computing
- `GEOPOLITICS`: Military, defense, treaty, sanction, armed forces, sovereignty, missile
- `DISASTER`: Earthquake, cyclone, hurricane, flood, wildfire, tsunami, eruption, disaster
- `ENVIRONMENT`: Climate change, emissions, biodiversity, renewable, drought, carbon
- `SCIENCE`: Astronomy, space, nasa, isro, physics, quantum, biology, research
- `HEALTH`: Public health, epidemic, who, disease, vaccine, hospital, medical

### 3.3 Deterministic Ranking & Near-Duplicate Clustering
[`NewsRankingService.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/service/NewsRankingService.java) implements a multi-factor ranking algorithm:
1. **Near-Duplicate Clustering**: Computes word-token Jaccard similarity ($J \ge 0.55$) across article titles. Syndicated wire stories are grouped, and the representative article is assigned a `corroborationCount` reflecting unique publishing domains.
2. **Multi-Factor Score ($0.0 - 1.0$)**:
   - **Recency Decay ($0.0 - 0.35$)**: Exponential decay with a 48-hour half-life: $0.35 \times e^{-\ln(2) \cdot \Delta t / 48}$.
   - **Domain Corroboration ($0.0 - 0.25$)**: Corroboration across independent publishers: $\min(0.25, (\text{domains} - 1) \times 0.08)$.
   - **Country Match ($0.0 - 0.20$)**: Distinguishes publisher country matching ($+0.10$), subject matter demonym matching ($+0.15$), or both ($+0.20$).
   - **Topic Relevance ($0.0 - 0.15$)**: Headline match for topic category keywords.
   - **Natural Hazard Event Correlation ($0.0 - 0.25$)**: Bonus for articles verified by Phase 13B correlation service.
3. **Sort Modes**:
   - `ranked`: Sorts descending by computed `rankingScore`.
   - `latest`: Sorts descending strictly by publication/detection timestamp.

### 3.4 API Endpoints & Controller
- `GET /api/v1/news/countries`: Returns the list of 24 supported country definitions.
- `GET /api/v1/news`: Accepts `country`, `topic`, `q`, `timespan`, `sortBy`, and `limit`.
  - Rejects unknown country codes with HTTP 400 Bad Request and `{ status: "INVALID_FILTER" }`.
  - Maintains single-flight locks per query key to prevent upstream stampedes.
  - Falls back to cached data gracefully during upstream rate limits or outages.

---

## 4. Frontend Implementation Details

### 4.1 Upgraded NewsDrawer (`apps/web/src/components/news/NewsDrawer.tsx`)
- **Sovereign Jurisdiction Filter**: Quick toggle buttons for `Global Coverage`, `India 🇮🇳`, `US 🇺🇸`, and `UK 🇬🇧`, alongside an accessible `<select>` dropdown populated from the backend registry.
- **10 Topic Selector Pills**: Features horizontal scrollable pills with distinct Lucide icons for all 9 topics + ALL.
- **Time Window Selection**: Segmented controls for `24h`, `48h`, and `7d`.
- **Sort By Toggle**: Segmented toggle for `Top Stories` (ranked multi-factor) vs `Latest News` (chronological).
- **Corroboration Badges**: Displays `N sources` badge when an article is corroborated by 2 or more independent domains.
- **Top Story Badges**: Highlights high-relevance stories (`rankingScore >= 0.70`) with defensible rationale in tooltips.
- **Phase 13B Event Card Integration**: Preserved full event correlation card with distance, category, confidence badge, and `Locate Event` button with `(0,0)` Null Island coordinates protection.
- **Race-Condition & Sequence Token Guard**: Uses monotonic `requestSeqRef` and `AbortController` to discard outdated network responses during rapid filter clicks.

### 4.2 TypeScript API Types (`apps/web/src/lib/api.ts`)
- Added `CountryDefinitionDto`, `DEFAULT_SUPPORTED_COUNTRIES`, and `fetchSupportedCountries()`.
- Added `country` and `sortBy` to `NewsQueryParams` and `NewsResponseDto`.
- Added `rankingScore` and `corroborationCount` to `NewsArticleDto`.
- Upgraded `fetchNews` to parse structured error payloads (`INVALID_FILTER`, `RATE_LIMITED`).

---

## 5. Test & Verification Results

### 5.1 Backend Test Suite (Maven)
- **Total Tests Run**: 183
- **Failures**: 0
- **Errors**: 0
- **Skipped**: 1 (Live connectivity test)
- **Key Test Classes**:
  - [`CountryRegistryTest.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/news/service/CountryRegistryTest.java): 6 tests verifying all 24 countries, FIPS codes, demonyms, query clauses, and invalid rejection.
  - [`NewsTopicCategoryTest.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/news/service/NewsTopicCategoryTest.java): 4 tests verifying category clauses, keyword matching, and uppercase normalization.
  - [`NewsRankingServiceTest.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/news/service/NewsRankingServiceTest.java): 6 tests verifying wire clustering, corroboration counting, recency decay, topic matching, and hazard correlation bonus.
  - [`NewsControllerTest.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/news/NewsControllerTest.java): Verified country+topic filtering, HTTP 400 invalid country rejection, and `/countries` endpoint.
  - [`LocationNewsIntegrationTest.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/news/LocationNewsIntegrationTest.java): Verified zero regression in Phase 13C location-based news.

### 5.2 Frontend Test Suite (Vitest)
- **Total Tests Run**: 158 across 7 test suites
- **Failures**: 0
- **Key Suites**:
  - [`globalNews.test.ts`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/globalNews.test.ts): 14 tests verifying API parameter construction, country registry fallback, wire corroboration display, top story identification, `INVALID_FILTER` handling, and timestamp/coordinate safety.
  - [`NewsDrawer.test.ts`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/news/NewsDrawer.test.ts): 9 tests verifying URL safety, truthful drawer state mapping, race-condition sequence tokens, and honest timestamps.
  - [`locationNews.test.ts`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/locationNews.test.ts): 11 tests verifying location news query construction and error handling.
  - [`eventCorrelation.test.ts`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/features/news/eventCorrelation.test.ts): 10 tests verifying event correlation confidence and distance calculation.
- **ESLint**: Passed with 0 warnings and 0 errors.
- **Next.js Production Build**: Passed with code 0 (`npm run build`).

### 5.3 Live Endpoint Verification
- `GET /api/v1/news/countries`: HTTP 200 with full 24-country registry.
- `GET /api/v1/news?country=INVALID_XYZ`: HTTP 400 with `{ "status": "INVALID_FILTER" }`.
- `GET /api/v1/news?country=US&topic=TECH&timespan=48h`: HTTP 200 returning `{ "status": "UPSTREAM_UNAVAILABLE", "country": "US", "topic": "TECH", "sortBy": "ranked" }` (graceful handling of upstream IP quota).

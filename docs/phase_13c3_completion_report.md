# EARTHPULSE Phase 13C.3 Completion Report
## Multi-Provider News Intelligence & Resilient Fallback

**Status:** Completed  
**Branch:** main  
**Commit:** `feat(phase-13c3): add multi-provider news intelligence`  
**Execution Timestamp:** 2026-11-05T01:00:00+05:30  

---

## 1. Executive Summary

Phase 13C.3 eliminates EARTHPULSE's reliance on a single news intelligence provider by introducing a configurable secondary provider (**TheNewsAPI**) through the existing `NewsProviderClient` abstraction. Both Global News (`GET /api/v1/news`) and Location-Aware News (`GET /api/v1/news/location`) now support deterministic provider failover, strict rate-limiting compliance, stale cache fallback, and transparent source attribution across both backend response envelopes and frontend user interface components.

---

## 2. Alternative News Provider Evaluation

Before implementation, three prominent news providers were evaluated against documented operational, legal, and functional criteria:

| Evaluation Criterion | Candidate 1: TheNewsAPI (`thenewsapi.com`) | Candidate 2: World News API (`worldnewsapi.com`) | Candidate 3: NewsAPI.org (`newsapi.org`) |
| :--- | :--- | :--- | :--- |
| **Authentication & Access** | API token via HTTPS query param (`api_token`) or bearer header | Custom HTTP header `x-api-key` | API key query param or header |
| **Free Tier Quota** | **300 requests/day** | **50 requests/day** | **100 requests/day** (Dev tier) |
| **Rate Limits** | 3 requests/sec burst limit | 1 request/sec burst limit | Enforces restrictive dev limits |
| **Commercial / Public Permissions** | Permitted with public attribution | Permitted on commercial tiers; restrictive on free | **Strictly prohibited** on dev tier (local development / localhost only) |
| **Geographic Filtering** | Direct `locale` param supporting 50+ sovereign countries (e.g., `in`, `us`, `gb`, `ca`, `jp`, etc.) | Direct country, language, and coordinates/radius | Country code query param |
| **Temporal Filters** | ISO 8601 `published_after` timestamp parameter | `earliest-publish-date` | Date range filtering |
| **Article Metadata** | Canonical URL, publisher domain (`source`), headline, published timestamp, categories, imagery | Full text, author, URL, publish date | Title, description, URL, source, publish date |
| **India & International Scope** | Strong international coverage with dedicated `in` locale and English-language indexing | Broad international coverage | High international coverage |
| **Evaluation Verdict** | **SELECTED (Primary Alternative)** | Rejected (50 req/day quota too narrow for failover) | Rejected (terms strictly disallow public deployment) |

**Selection Rationale:**  
TheNewsAPI provides a generous free tier (300 requests/day), robust ISO country localization (`locale=in`), category taxonomies (`politics`, `business`, `tech`, `science`, `health`), and explicit permissions for display with attribution.

---

## 3. Architecture & Multi-Provider Design

### 3.1 Interface Decoupling (`NewsProviderClient`)
The pluggable interface `NewsProviderClient` defines the provider contract:
- `String getProviderId()`: Identifies provider instance (`"gdelt"`, `"thenewsapi"`).
- `boolean isAvailable()`: Returns whether provider is active and not currently in cooldown backoff.
- `NewsResponse fetchNews(...)`: Global, country, topic, and keyword search.
- `NewsResponse fetchLocationNews(...)`: Location-aware query for target cities and geographic aliases.

### 3.2 Secondary Provider Implementation (`TheNewsApiClient`)
- Located at [`com.earthpulse.api.news.client.TheNewsApiClient`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/client/TheNewsApiClient.java).
- Enforces strict burst rate limiting (minimum 350ms interval between requests via `ReentrantLock`).
- Implements independent cooldown backoff (60s default) when encountering HTTP 429, HTTP 5xx, or network timeouts.
- Inactive degradation: When `THENEWSAPI_API_KEY` is omitted or empty, `isAvailable()` evaluates to `false`, guaranteeing zero outbound network traffic and zero error logging.

---

## 4. Deterministic Routing & Failover Policy

Implemented in [`NewsService.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/service/NewsService.java):

```mermaid
flowchart TD
    Req["Incoming Query (Global or Location News)"] --> CacheCheck{"Warm Cache Hit?"}
    CacheCheck -- Yes --> ReturnCache["Return Cached Response"]
    CacheCheck -- No --> PrimaryQuery["Query Primary Provider (GDELT)"]
    
    PrimaryQuery --> PrimaryResult{"Primary Status"}
    PrimaryResult -- "OK (Articles > 0)" --> RankEnrich["Enrich, Rank & Correlate"]
    
    PrimaryResult -- "EMPTY (0 Articles)" --> SecondaryCheck1{"Secondary Configured & Available?"}
    SecondaryCheck1 -- Yes --> SecondaryQuery["Query Secondary Provider (TheNewsAPI)"]
    SecondaryCheck1 -- No --> ReturnEmpty["Return Honest EMPTY"]
    
    PrimaryResult -- "429 / 5xx / Timeout" --> SecondaryCheck2{"Secondary Configured & Available?"}
    SecondaryCheck2 -- Yes --> SecondaryQuery
    SecondaryCheck2 -- No --> StaleCheck{"Stale Cache Available?"}
    
    SecondaryQuery --> SecondaryResult{"Secondary Status"}
    SecondaryResult -- "OK (Articles > 0)" --> RankEnrich
    SecondaryResult -- "EMPTY" --> ReturnEmpty
    SecondaryResult -- "Failed / Inactive" --> StaleCheck
    
    StaleCheck -- Yes --> ReturnStale["Return Stale Cached Articles (cached=true)"]
    StaleCheck -- No --> ReturnUnavailable["Return Truthful Error (RATE_LIMITED / UPSTREAM_UNAVAILABLE)"]
    
    RankEnrich --> StoreCache["Store in Shared Cache"] --> ReturnResponse["Return Response Envelope"]
```

### Routing Invariants:
1. **Never Wasteful:** Secondary provider is never queried if the primary provider succeeds with valid articles.
2. **Provider Isolation:** Cooldowns are maintained independently; GDELT entering 429 does not delay or disable TheNewsAPI.
3. **Honest Attribution:** The response envelope reports which provider satisfied the query (`"gdelt"`, `"thenewsapi"`, or `"cached"`).
4. **Resilient Stale Fallback:** If both providers fail or upstream is unavailable, valid historical cache entries are returned with `cached = true`.
5. **No Synthetic Articles:** Never fabricates fake news or placeholder disaster items.

---

## 5. Security & Credential Management

- Added `TheNewsApiProperties` mapped to prefix `earthpulse.news.thenewsapi`.
- API key is configured strictly via environment variables: `${THENEWSAPI_API_KEY:}` in `application.yml` and `.env.example`.
- Real API tokens or secrets are never committed to version control.
- Inactive fallback: If the environment variable is left blank, TheNewsAPI client gracefully remains disabled without throwing exceptions or failing application bootstrap.

---

## 6. Frontend Integration & Midnight Orbit 2.0 UI

### 6.1 TypeScript API Contracts (`apps/web/src/lib/api.ts`)
- Added `provider?: string | null` to `NewsArticleDto`.
- Added `provider?: string | null` to `NewsResponseDto`.
- Added `provider?: string | null` and `attributionUrl?: string | null` to `LocationNewsResponseDto`.

### 6.2 Visual Presentation
- **NewsDrawer:**
  - Header / status bar indicates active intelligence provider (`"TheNewsAPI"`, `"GDELT"`, or `"Cached"`).
  - Each news article card displays a monospace provider badge (`TheNewsAPI` in purple, `GDELT` in slate).
  - Footer provides dynamic attribution linking directly to the authoritative provider's legal URL.
- **EnvironmentalDetailPanel:**
  - Each location news article displays the provider source badge alongside the geographic locality tier (`LOCAL`, `REGIONAL`, `NATIONAL`).

---

## 7. Verification & Test Results

### 7.1 Backend Unit & Integration Tests (JUnit 5 / Spring Boot)
- Executed `mvn test` across all 34 test classes:
```
[INFO] Results:
[WARNING] Tests run: 208, Failures: 0, Errors: 0, Skipped: 1
[INFO] BUILD SUCCESS
```
- Multi-provider unit tests in `TheNewsApiClientTest`: 9/9 passed.
- News service failover and cache tests in `NewsServiceTest`: 13/13 passed.
- Total news-related tests in backend: 91/91 passed.

### 7.2 Frontend Tests & Build (Vitest & Next.js)
- Executed `npm test -- --run` in `apps/web`:
```
Test Files  9 passed (9)
     Tests  199 passed (199)
  Duration  1.28s
```
- Executed `npm run lint`:
```
✔ No ESLint warnings or errors
```
- Executed `npm run build`:
```
✓ Compiled successfully
✓ Generating static pages (4/4)
Finalizing page optimization ...
Exit code: 0
```

### 7.3 Live HTTP Verification
- Verified live response from Spring Boot backend (`http://localhost:8080/api/v1/news`):
```json
{
  "status": "RATE_LIMITED",
  "region": "global",
  "topic": "ALL",
  "query": null,
  "totalCount": 0,
  "attribution": "GDELT Project (Global Database of Events, Language, and Tone)",
  "attributionUrl": "https://www.gdeltproject.org/",
  "retrievedAt": "2026-11-04T19:29:06.954974723Z",
  "cached": false,
  "country": null,
  "sortBy": "ranked",
  "retryAfterSeconds": 30,
  "provider": "gdelt"
}
```

---

## 8. Summary of Modified & Created Files

| File | Action | Description |
| :--- | :--- | :--- |
| `services/api/src/main/java/com/earthpulse/api/news/TheNewsApiProperties.java` | Created | Configuration properties for TheNewsAPI |
| `services/api/src/main/java/com/earthpulse/api/news/client/TheNewsApiClient.java` | Created | Secondary provider client implementing `NewsProviderClient` |
| `services/api/src/test/java/com/earthpulse/api/news/client/TheNewsApiClientTest.java` | Created | Comprehensive unit test suite for TheNewsAPI client |
| `services/api/src/main/java/com/earthpulse/api/news/dto/NewsArticleDto.java` | Modified | Added `String provider` component with backward-compatible constructors |
| `services/api/src/main/java/com/earthpulse/api/news/dto/NewsResponse.java` | Modified | Added `String provider` component with backward-compatible constructors |
| `services/api/src/main/java/com/earthpulse/api/news/dto/LocationNewsResponse.java` | Modified | Added `String provider` component with backward-compatible constructors |
| `services/api/src/main/java/com/earthpulse/api/news/service/NewsService.java` | Modified | Implemented secondary provider injection, routing, failover, and provider propagation |
| `services/api/src/main/resources/application.yml` | Modified | Added `earthpulse.news.thenewsapi` configuration block |
| `.env.example` | Modified | Added `THENEWSAPI_*` template variables |
| `services/api/src/test/java/com/earthpulse/api/news/service/NewsServiceTest.java` | Modified | Added failover and fallback integration tests |
| `apps/web/src/lib/api.ts` | Modified | Updated TypeScript interfaces to include `provider` |
| `apps/web/src/components/news/NewsDrawer.tsx` | Modified | Display provider badges and dynamic attribution |
| `apps/web/src/components/news/NewsDrawer.test.ts` | Modified | Added tests for provider metadata and badge mapping |
| `apps/web/src/components/weather/EnvironmentalDetailPanel.tsx` | Modified | Display provider badge on location news cards |
| `docs/phase_13c3_completion_report.md` | Created | Phase 13C.3 comprehensive architectural report |

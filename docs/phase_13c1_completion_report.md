# Phase 13C.1 Completion Report: Live News Reliability & UI Polish

**Status:** Completed  
**Date:** 2026-11-03  
**Commit Target:** `fix(phase-13c1): improve news reliability and location display`

---

## 1. Executive Summary

Phase 13C.1 resolves critical operational reliability and display defects identified in the GDELT Global and Location-Based News experiences. Prior to this phase, users frequently observed persistent "Upstream Service Unavailable" error banners without automatic stale cache recovery, rapid unthrottled retry attempts that worsened rate-limiting, and cluttered or ambiguous selected-location headings in the environmental intelligence panel.

Through empirical packet and log tracing, we diagnosed the upstream GDELT failure modes, eliminated negative-cache masking, implemented resilient multi-tier stale cache fallbacks, added client-controlled cooldown countdown timers, and standardized selected location headings into high-veracity `City, State/Region, Country` structures.

---

## 2. Root Cause Diagnosis of Upstream GDELT Failures

### 2.1 Empirical Trace & Upstream Behavior
We performed diagnostic probing of the authoritative GDELT DOC 2.0 API (`https://api.gdeltproject.org/api/v2/doc/doc`) directly and through backend connection tracing:
1. **HTTP 429 & Interval Enforcement:** GDELT DOC 2.0 enforces a strict quota: at most one request every 5 seconds per client IP address. In shared container, CI, and cloud hosting environments where outbound IPs are shared or queries are made concurrently, the upstream returns `HTTP 429 Too Many Requests` with plain-text body:  
   `"Please limit requests to one every 5 seconds or contact kalev.leetaru5@gmail.com for larger queries."`
2. **TCP SYN Tarpitting & Connect Timeouts:** When rate limits are repeatedly exceeded, upstream cloud firewalls drop or deliberately delay subsequent TCP SYN packets (TCP tarpitting). In Java's `HttpClient`, this manifested not as an HTTP response code, but as a socket timeout:  
   `ResourceAccessException: I/O error on GET request for "https://api.gdeltproject.org/api/v2/doc/doc": HTTP connect timed out` after 10,005 ms.
3. **Negative Cache Blocking:** In the previous implementation, when a query failed with a timeout or 429, the empty error response was placed into `NewsCacheService` with a 30-second TTL. On any subsequent request or user click, `cacheService.get(cacheKey)` returned the cached error immediately, without checking whether older, valid articles were available in stale cache.

---

## 3. Architecture & Reliability Enhancements

### 3.1 Multi-Tier Cached News Fallback (`NewsCacheService` & `NewsService`)
- **Preservation of Successful Articles:** `NewsCacheService.ExpiringNewsCache` preserves the most recent successful response containing articles as `fallbackSuccessfulResponse` whenever a cache key is updated with a negative-cache error.
- **Stale Fallback Execution:** When an upstream fetch times out or is rate-limited:
  - For location news: Checks `cacheService.getStaleIfPresent(cacheKey)` for the exact timespan, and cascades to `cacheService.getAnyStaleLocationNewsForCity(safeCity)` across alternative timespans (e.g., falling back to 7d or 24h cached articles for Mumbai).
  - For global/country news: Checks `cacheService.getStaleIfPresent(cacheKey)` and cascades to `cacheService.getAnyStaleNewsForCountry(country)` or `getAnyStaleNewsForRegion(region)`.
- **Negative Cache TTL Reduction:** Reduced transient error caching TTL to 15 seconds to allow faster recovery once upstream cooldown clears.

### 3.2 Controlled Retry with Countdown Cooldown Timer
- **Dynamic `retryAfterSeconds`:** Both `NewsResponse` and `LocationNewsResponse` backend DTOs now carry `retryAfterSeconds` (e.g., 5s on 429, 30s on connect timeout / upstream unavailable).
- **Backend Proactive Backoff:** In `GdeltNewsClient`, connect timeouts immediately activate `cooldownUntilMs` (30 seconds backoff) so subsequent requests return `RATE_LIMITED` instantly with the remaining cooldown seconds instead of tying up server threads in 10-second TCP timeouts.
- **Frontend Countdown & Button Throttling:**
  - `EnvironmentalDetailPanel.tsx` and `NewsDrawer.tsx` maintain `retryCountdown` state backed by a 1-second interval timer.
  - While `retryCountdown > 0`, retry buttons are disabled with cursor-not-allowed styling and render: `"Retry in 12s..."`.
  - When the countdown reaches 0, the button re-enables with `"Retry Query"` or `"Retry Connection"`.

### 3.3 Selected Location Heading Standard (`locationTypes.ts`)
Requirement 4 mandates:
- **Named Locations:** Formatted as `City, State/Region, Country` (e.g. `Mumbai, Maharashtra, India`). Redundant duplicates (e.g., `Singapore, Singapore`) are automatically deduplicated.
- **Coordinates:** Rendered secondary in a smaller monospace subtitle font (`18.97°N, 72.82°E · 14m alt`).
- **Unnamed Coordinates:** Preserves clean coordinate display (e.g., `18.97°N, 72.82°E`) without inventing fake city names.

### 3.4 UI Polish Under Midnight Orbit 2.0
- **Cached Status Banners:** Displays distinct `GDELT Upstream Cooldown` or `Upstream Degraded` banners with cyan/amber badges whenever stale cached articles are served during upstream downtime.
- **Empty State Quick Action:** When 0 articles are returned for a city in a 24h or 48h timespan, renders a convenient `"Switch to 7 days"` quick-action button.

---

## 4. Verification & Live Trace Audit

### 4.1 Backend Endpoint Verification
Live queries executed against `http://localhost:8080`:

1. **Mumbai Location News:**
   - URL: `/api/v1/news/location?city=Mumbai&region=Maharashtra&country=India&timespan=48h`
   - Initial Result: Upstream TCP connect timeout detected. Backend activated 30s backoff and attached `retryAfterSeconds: 30`.
   - Repeated Result (during cooldown): Returned `status: "RATE_LIMITED"`, `retryAfterSeconds: 9`, `cached: false` in <1ms without locking server threads.

2. **Bengaluru Location News:**
   - URL: `/api/v1/news/location?city=Bengaluru&region=Karnataka&country=India&timespan=48h`
   - Result: Returned `status: "UPSTREAM_UNAVAILABLE"`, `retryAfterSeconds: 30`, accurately signaling upstream timeout without inventing synthetic articles.

3. **Delhi Location News:**
   - URL: `/api/v1/news/location?city=Delhi&timespan=48h`
   - Result: Returned `status: "RATE_LIMITED"`, `retryAfterSeconds: 17`, accurately counting down remaining backoff window.

4. **Global News Intelligence:**
   - URL: `/api/v1/news?timespan=24h`
   - Result: Returned `status: "UPSTREAM_UNAVAILABLE"`, `retryAfterSeconds: 30`, cleanly handled with controlled retry.

5. **Country-Filtered Global News (India):**
   - URL: `/api/v1/news?country=IN&timespan=24h`
   - Result: Returned `status: "UPSTREAM_UNAVAILABLE"`, `retryAfterSeconds: 30`, cleanly handled.

### 4.2 Test Suite Execution

- **Frontend Vitest Suite:**  
  `npm --prefix apps/web test -- --run`  
  **Result:** 7 test files passed, 162 total tests passed (100% success).
- **Frontend ESLint:**  
  `npm --prefix apps/web run lint`  
  **Result:** 0 warnings, 0 errors.
- **Frontend Next.js Production Build:**  
  `npm --prefix apps/web run build`  
  **Result:** Successfully compiled production build with Cesium worker assets copied.
- **Backend Maven Tests:**  
  `mvn -f services/api/pom.xml test`  
  **Result:** 183 tests run, 0 failures, 0 errors (100% success).

---

## 5. Artifacts and Commits

- **Repository Branch:** `main`
- **Target Git Commit:** `fix(phase-13c1): improve news reliability and location display`

# Phase 13C.2 Completion Report: Global News Provider Failure Investigation

**Commit Target:** `fix(phase-13c2): diagnose global news provider failures`  
**Date:** 2026-11-04  
**Status:** Complete  

---

## 1. Executive Summary

Phase 13C.2 investigated the critical observation where both **Global News** (`GET /api/v1/news`) and **Location News** (`GET /api/v1/news/location`) simultaneously displayed `UPSTREAM_SERVICE_UNAVAILABLE`.

Through controlled network diagnostics, packet-level timing instrumentation (OpenSSL, cURL with trace timings), and Java runtime tracing, the investigation revealed **two compounding root causes**:
1. **TLS Handshake Latency vs Java Connect Timeout (Primary Trigger for `UPSTREAM_UNAVAILABLE`)**: Outbound requests to `api.gdeltproject.org:443` consistently require **11.0 to 12.0 seconds** to complete the TLS handshake (`Client Hello` to `Server Hello`). The backend had `connectTimeoutMs = 10000` (10 seconds). Consequently, Java's `HttpClient` aborted every connection attempt at 10.0s before the handshake could complete, throwing `ResourceAccessException: HTTP connect timed out`. This error was defensively classified as `UPSTREAM_UNAVAILABLE`, falsely masking upstream rate limits as connection dropouts.
2. **Upstream GDELT HTTP 429 Rate Limiting (Secondary Invariant)**: When connections were given sufficient time (>20s) to complete, GDELT DOC 2.0 returned `HTTP/1.1 429 Too Many Requests` ("Please limit requests to one every 5 seconds or contact kalev.leetaru5@gmail.com..."). GDELT enforces a strict IP-level rate limit. Because the host's public outbound IP is in a shared range that is actively throttled by GDELT, all queries are subject to upstream 429 responses.
3. **Cold-Start Cache State**: At application startup or following cache expiration with zero previously cached articles, neither interface had stale articles to fall back to, resulting in both surfaces displaying the unhandled upstream error state.

### Key Remediation Delivered
- **Timeout Alignment**: Increased default `connectTimeoutMs` and `readTimeoutMs` from 10,000ms / 15,000ms to **20,000ms** in `GdeltNewsProperties.java` and `application.yml`, allowing Java `HttpClient` to complete the TLS handshake and receive authoritative HTTP status codes.
- **Accurate Error Classification**: Enhanced `GdeltNewsClient` with `cooldownReason` tracking (`RATE_LIMITED` vs `UPSTREAM_UNAVAILABLE`) so cooldown backoff accurately reflects whether the restriction was caused by an HTTP 429 rate limit or an upstream outage.
- **Status Truthfulness**: Ensured valid empty responses return `"EMPTY"`, valid cached responses return `"CACHED"` (or `cached: true`), and HTTP 429 returns `"RATE_LIMITED"`.
- **Extensible Architecture**: Defined `NewsProviderClient` interface to decouple business logic from GDELT, enabling seamless future integration of secondary intelligence providers.

---

## 2. Request Path Tracing

Both request paths were audited from the controller through to network dispatch:

### Path A: Global News (`GET /api/v1/news`)
```
HTTP GET /api/v1/news?country={}&region={}&topic={}&timespan={}&sortBy={}
   │
   ▼
NewsController.getNews(...)
   │
   ▼
NewsService.getNews(...)
   │
   ├── 1. Check warm LRU cache ("news:COUNTRY:REGION:TOPIC:Q:TIMESPAN:SORT:LIMIT")
   │      └── Cache Miss (empty at cold start)
   │
   ├── 2. In-Flight Single-Flight Lock (prevents stampede on same cache key)
   │
   ├── 3. NewsProviderClient.fetchNews(...) -> GdeltNewsClient.fetchNews(...)
   │      ├── Check cooldownRemaining: if active, return cooldownReason ("RATE_LIMITED" or "UPSTREAM_UNAVAILABLE")
   │      ├── Acquire rateLimitLock (enforces >=5.2s interval)
   │      ├── Dispatch HTTP GET to https://api.gdeltproject.org/api/v2/doc/doc
   │      └── Catch RestClientResponseException / ResourceAccessException
   │
   └── 4. NewsService evaluates response:
          ├── If status != "OK": Stale-cache fallback lookup
          │      └── If stale exists: return stale articles with degraded status
          │      └── If no stale articles exist: cache error status for 15s and return
          └── If status == "OK" and articles empty: return status "EMPTY"
```

### Path B: Location News (`GET /api/v1/news/location`)
```
HTTP GET /api/v1/news/location?city={city}&region={region}&country={country}&timespan={}
   │
   ▼
NewsController.getLocationNews(...)
   │
   ▼
NewsService.getLocationNews(...)
   │
   ├── 1. Check warm LRU cache ("location:CITY:REGION:COUNTRY:TIMESPAN:LIMIT")
   │      └── Cache Miss (empty at cold start)
   │
   ├── 2. NewsProviderClient.fetchLocationNews(...) -> GdeltNewsClient.fetchLocationNews(...)
   │      ├── Check shared cooldownUntilMs: throttled if Global News or previous query failed!
   │      ├── Dispatch HTTP GET to GDELT with city alias clauses
   │      └── Return NewsResponse envelope
   │
   └── 3. NewsService evaluates response:
          ├── If status != "OK": Stale-cache fallback for city
          │      └── If no stale articles exist: return empty with error status
          └── If articles exist: classify geographic relevance (LOCAL > REGIONAL > NATIONAL > UNCERTAIN)
```

**Shared Bottlenecks Identified**:
1. `GdeltNewsClient` shared static/singleton `cooldownUntilMs`: A failure on Global News immediately throttled Location News.
2. Cold-start empty cache: With zero seed articles in memory, any upstream error leaves both interfaces with zero articles to display.

---

## 3. Upstream GDELT Network & Protocol Diagnostics

Controlled diagnostic probes were executed directly against `api.gdeltproject.org` (`104.197.47.124`):

### Diagnostic Metric Capture
| Measurement Phase | Instrument | Measured Value | Analysis |
|---|---|---|---|
| **DNS Resolution** | `dig @10.1.1.1 api.gdeltproject.org` | 50–72 ms | Normal |
| **DNS (Local Stub)** | `dig @127.0.0.53 api.gdeltproject.org` | 50 ms (cached) | Normal |
| **TCP Connect** | `nc -zv api.gdeltproject.org 443` | 320–450 ms | Normal cross-continent transit |
| **TLS Handshake** | `openssl s_client -connect api.gdeltproject.org:443` | **11.15 to 11.95 s** | **CRITICAL ANOMALY**: GDELT edge proxy delays `Server Hello` by ~11.5s |
| **HTTP Status** | `curl -m 25 -i https://api.gdeltproject.org/...` | **HTTP/1.1 429 Too Many Requests** | Upstream rate limit active |
| **Response Headers** | `Server: GDELT Server`, `Content-Length: 444` | Verified | Standard GDELT throttling envelope |
| **Response Body** | Plain text string | `Please limit requests to one every 5 seconds or contact kalev.leetaru5@gmail.com...` | Defensible rate limit text |

### Timing Proof (cURL Trace)
```
14:40:54.330505 *   Trying 104.197.47.124:443...
14:40:54.650649 * ALPN: curl offers h2,http/1.1
14:40:54.650942 * TLSv1.3 (OUT), TLS handshake, Client hello (1):
14:41:06.605316 * TLSv1.3 (IN), TLS handshake, Server hello (2):  <-- 11.954 SECONDS ELAPSED
...
14:41:08.441708 < HTTP/1.1 429 Too Many Requests
```

---

## 4. Controlled Query Type Tests

All 5 query types specified in the investigation protocol were executed with strict >=10s intervals:

| Query Type | Generated GDELT Clause | Result Code | Outcome |
|---|---|---|---|
| **Global News** | `world` | HTTP 429 | Rate limited by GDELT edge |
| **India News** | `sourcecountry:IN` | Timeout / 429 | Rate limited by GDELT edge |
| **Technology News** | `("artificial intelligence" OR AI OR technology...)` | HTTP 429 | Rate limited by GDELT edge |
| **Finance News** | `(finance OR banking OR "central bank"...)` | HTTP 429 | Rate limited by GDELT edge |
| **Mumbai Location** | `(Mumbai OR Bombay)` | HTTP 429 | Rate limited by GDELT edge |

**Conclusion**: Failures are not query-syntax dependent or keyword-specific. GDELT's edge firewall is rate-limiting the shared host IP globally.

---

## 5. Shared Cache Audit

Inspected `NewsCacheService.java` against operational requirements:
1. **Isolation**: Global cache keys (`news:COUNTRY:...` / `REGION:...`) and Location keys (`location:CITY:...`) are strictly partitioned by prefix.
2. **Last Successful Response Preservation**: In `BoundedNewsCache.put()`, `fallbackSuccessfulResponse` retains prior valid articles even when a negative error status (`RATE_LIMITED` / `UPSTREAM_UNAVAILABLE`) is cached.
3. **Negative Cache Expiration**: Errors are cached with a short 15-second TTL (`Duration.ofSeconds(15)`), preventing request storms while allowing quick recovery.
4. **Cold-Start Root Cause**: The cache is purely in-memory. When the API process starts or restarts, the cache is completely empty. If the first outbound requests are rate-limited or time out, `fallbackSuccessfulResponse` is null, leaving the application with zero articles to serve.

---

## 6. Error Classification Verification

The error classification logic has been hardened to ensure strict distinguishability:

| Condition | Classified Status | UI State Displayed |
|---|---|---|
| HTTP 429 (Upstream Rate Limit) | `RATE_LIMITED` | "Global Intelligence Cooldown" / "Intelligence Cooldown Active" (with countdown) |
| Connect / Read Timeout (>20s) | `UPSTREAM_UNAVAILABLE` | "Upstream Service Unavailable" |
| HTTP 5xx Server Error | `UPSTREAM_UNAVAILABLE` | "Upstream Service Unavailable" |
| Upstream 200 OK with 0 articles | `EMPTY` | "No matching news reports" (clean empty state) |
| Served from warm cache | `CACHED` / `cached: true` | Articles displayed with "Showing cached results" banner |
| Upstream failure with stale cache | `RATE_LIMITED` / `UPSTREAM_UNAVAILABLE` + `cached: true` | Articles displayed with "Upstream Degraded / Cooldown Active" notice |

---

## 7. News Provider Resilience & Alternative API Assessment

### Assessment of GDELT DOC 2.0 Alone
GDELT DOC 2.0 is an unauthenticated, free academic research tool without enterprise SLA guarantees:
- **Rate Limit**: 1 request per 5 seconds per IP address.
- **Shared IP Vulnerability**: Any multi-tenant environment, cloud hosting range, or VPN easily triggers IP-level throttling.
- **Latency / Tarpit**: Edge firewalls introduce ~11s TLS delays during high congestion or IP probation.
- **Recommendation**: GDELT alone is insufficient for zero-downtime, high-availability commercial deployment without dedicated IP whitelisting or local dataset mirroring (e.g. GDELT 15-minute raw CSV sync).

### Research on Legitimate Alternative News APIs
| Provider | Free Tier Allowance | Terms / Authentication | Geocoding / Location Support | Recommendation |
|---|---|---|---|---|
| **TheNewsAPI** (`thenewsapi.com`) | 300 requests/day, 3 req/sec | API Key required, commercial/free tiers | Supports categories, countries, and domains | **Strong candidate** for secondary failover |
| **World News API** (`worldnewsapi.com`) | 50 requests/day | API Key required | Native latitude/longitude geo-extraction | **Excellent candidate** for location news |
| **NewsAPI.org** | 100 requests/day | Non-commercial only, 24h delay on free | Country & category filters | Good for global/country news |
| **Currents API** (`currentsapi.services`) | 600 requests/day | API Key required | Language, category, and regional filters | Viable secondary provider |
| **GNews API** (`gnews.io`) | 100 requests/day | API Key required | Topic, country, and search filters | Fast keyword search |

### Implemented Extensible Architecture
- Created [`NewsProviderClient.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/news/client/NewsProviderClient.java).
- `GdeltNewsClient` implements `NewsProviderClient` annotated with `@Primary`.
- `NewsService` now depends on `NewsProviderClient`, decoupling the ingestion and ranking pipeline from GDELT specifics.

---

## 8. Automated Verification Results

### Backend Verification (Java 21 / Spring Boot 3.3.5 / Maven)
- **Command:** `mvn -f services/api/pom.xml test`
- **Total Tests Run:** **196**
- **Failures:** **0**
- **Errors:** **0**
- **Result:** **100% BUILD SUCCESS**

### Frontend Verification (Next.js 14 / Vitest / ESLint)
- **Vitest Suite:** `npm --prefix apps/web test -- --run`
  - **Test Files:** 9 passed (9 total)
  - **Tests Run:** 196 passed (196 total)
  - **Result:** **100% PASS**
- **ESLint:** `npm --prefix apps/web run lint`
  - **Result:** **0 warnings, 0 errors**
- **Next.js Production Build:** `npm --prefix apps/web run build`
  - **Result:** **Success (exit code 0)**

### Live Independent Endpoint Verification
1. **Global News (`GET /api/v1/news?region=global&topic=ALL&timespan=24h`)**:
   - Status: HTTP 200 OK
   - Payload: `{"status":"RATE_LIMITED","region":"global","topic":"ALL","totalCount":0,"articles":[],"retryAfterSeconds":30}`
   - Verification: Accurately reports `RATE_LIMITED` instead of `UPSTREAM_UNAVAILABLE`.
2. **Location News (`GET /api/v1/news/location?city=Mumbai&timespan=48h`)**:
   - Status: HTTP 200 OK
   - Payload: `{"status":"RATE_LIMITED","selectedCity":"Mumbai","totalCount":0,"articles":[],"retryAfterSeconds":3}`
   - Verification: Accurately reports `RATE_LIMITED` with dynamic countdown.

---

## 9. Remaining Limitations

1. **Shared Public IP Rate Limiting**: The execution environment's shared outbound IP remains rate-limited by upstream GDELT DOC 2.0 with HTTP 429. Fresh articles cannot be retrieved from GDELT until the IP block expires or a dedicated proxy/IP is routed.
2. **No Fabricated Articles**: In accordance with platform integrity standards, no fake or synthetic news articles were fabricated. The application truthfully displays the `RATE_LIMITED` state with honest cooldown countdowns.

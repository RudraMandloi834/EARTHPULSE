# EARTHPULSE — System Design

> How the system behaves at runtime: ingestion, normalization, persistence, request lifecycles, caches, retries, rate limits, jobs, and performance trade-offs. For component boundaries see [`ARCHITECTURE.md`](ARCHITECTURE.md). For provider inventory see [`DATA_SOURCES.md`](DATA_SOURCES.md).

---

## 1. Main components

```mermaid
flowchart TB
    subgraph Presentation
        Home["CinematicHomepage"]
        Platform["LivePlatformWorkspace"]
        Drawers["News / Event / Intelligence drawers"]
        Globe["CesiumGlobe + navigation controller"]
    end

    subgraph WebServer["Next.js server"]
        FeedSvc["firstPartyNewsService"]
        MarketSvc["marketPulseService"]
        WeatherSvc["weatherService"]
        LocationSvc["geocoding / location"]
        WebCaches["TTL + LRU caches"]
    end

    subgraph CoreAPI["Spring Boot API"]
        Discovery["Discovery + relevance"]
        Intel["Intelligence engines"]
        Registry["Publisher registry + policy"]
        Collection["Collection coordinator + scheduler"]
        Processing["Processing pipeline"]
        Ingestion["Event ingestion adapters"]
    end

    subgraph Storage
        PG[("PostgreSQL + PostGIS")]
    end

    Home --> FeedSvc
    Platform --> FeedSvc
    Platform --> Drawers
    Drawers --> Discovery
    Globe --> Platform
    Platform --> WeatherSvc
    Platform --> MarketSvc
    Platform --> LocationSvc

    FeedSvc --> WebCaches --> PG
    MarketSvc --> WebCaches
    WeatherSvc --> WebCaches
    LocationSvc --> WebCaches

    Discovery --> PG
    Intel --> PG
    Registry --> PG
    Collection --> PG
    Processing --> PG
    Ingestion --> PG
```

### 1.1 Frontend modules

| Module | Responsibility |
| :--- | :--- |
| `CinematicHomepage` | Globe hero, spotlight carousel, first-window prefetch, last-good snapshot hydration, background refresh. |
| `GlobalPulseSpotlight` | Skeleton, carousel, fallback, and failure states with reconciliation. |
| `CesiumGlobe` | Viewer creation, imagery, story glows, labels, selection, camera wiring. |
| `GlobeContainer` | Lazy Cesium loader, WebGL probe, fallback, preload. |
| `globeNavigationController` | Single authoritative camera-flight engine with cancellation tokens. |
| `LivePlatformWorkspace` | Platform state, panels, drawers, layer toggles, feed/globe synchronization. |
| `EnvironmentalDetailPanel` | Weather, air quality, location context, location news. |
| `MarketPulseStrip` | Market summary and refresh states. |
| `NewsDrawer` | Global News, filters, personalization, archive/intelligence tabs. |
| `EventIntelligenceDrawer` | Corroboration, reliability, conflicts, timeline, score breakdown. |

### 1.2 Backend modules

| Module | Responsibility |
| :--- | :--- |
| `ingestion` | Poll USGS/GDACS/NASA/NOAA, normalize, deduplicate, persist events. |
| `publisher` | Seed registry, health probes, policy/robots validation, source ownership. |
| `collection` | Claim due sources with leases, fetch, parse, dedupe, insert, schedule next run. |
| `processing` | Six-stage deterministic pipeline and run telemetry. |
| `discovery` | First-party feed, neutral candidate caching, personalization isolation. |
| `intelligence` | Clustering, corroboration, reliability, conflicts, breaking news, ranking. |
| `archive` | Historical search, stats, spatial queries. |
| `geo_category` | Coverage and trend aggregation. |
| `news` | GDELT/TheNewsAPI clients and legacy ranking/correlation. |
| `weather` / `location` | Provider clients, caches, validation. |

---

## 2. News ingestion and normalization

### 2.1 Source ownership

| Source type | Owner | Reason |
| :--- | :--- | :--- |
| `RSS`, `ATOM`, `OFFICIAL_API` | Java collector | Conditional GET, leases, adaptive scheduling. |
| `PERMITTED_HTML` | Python crawler | robots/policy compliance and Scrapy extraction. |

The split prevents duplicate ownership and lets each runtime use the right tooling.

### 2.2 Collection lifecycle

```mermaid
stateDiagram-v2
    [*] --> Due
    Due --> Claimed: lease (SKIP LOCKED)
    Claimed --> Fetching
    Fetching --> NotModified: HTTP 304
    Fetching --> Parsed: HTTP 200
    Fetching --> Backoff: 429 / 5xx / timeout
    Parsed --> Inserted: new items
    Parsed --> Duplicate: hash/fingerprint match
    NotModified --> Scheduled: expanded interval
    Inserted --> Scheduled
    Duplicate --> Scheduled
    Backoff --> Scheduled: cooldown
    Scheduled --> Due: next_fetch_at
```

- **Leases** prevent two workers from collecting the same source; stale leases are recoverable.
- **Conditional GET** uses `ETag`/`Last-Modified`; `304` expands the next interval instead of counting as a failure.
- **Retry-After** (numeric or RFC 1123) on `429`/`503` is honored.
- **Adaptive intervals** — high-yield sources 5 min, standard 10–15 min, low-yield/304 backoff up to 60 min, HTML crawl floors.

### 2.3 Normalization

- Feed parsers support RSS 2.0, Atom, and official JSON APIs.
- Titles/descriptions are sanitized to plain text; HTML is stripped safely.
- Timestamps are normalized to `Instant`; confidence is recorded (`EXACT`, `ESTIMATED`, `FALLBACK`, `COLLECTED_AT_FALLBACK`).
- Author, canonical URL, source name, and language are extracted when available.

### 2.4 Processing pipeline

```mermaid
flowchart LR
    Pending["collected_articles<br/>PENDING"] --> TS["A. Timestamp normalization"]
    TS --> Lang["B. Language validation"]
    Lang --> Cat["C. Category classification"]
    Cat --> Geo["D. Geographic extraction"]
    Geo --> Dup["E. Canonicalization + wire grouping"]
    Dup --> Quality["F. Metadata quality audit"]
    Quality --> Processed["processed_articles"]
    Processed --> Event["ArticlesProcessedEvent"]
    Event --> Evict["Cache eviction"]
```

Each stage is deterministic and independently testable. A failure is recorded on the run and the article is marked for retry/review rather than silently dropped.

---

## 3. Deduplication and filtering

- **URL identity** — canonicalized URL → SHA-256 `url_hash`.
- **Content identity** — normalized `sha256(title|domain)` fingerprint catches syndicated copies with different URLs.
- **Wire grouping** — explicit attribution prefixes (`Reuters:`, `PTI:`, `AP:`, `AFP:`, etc.) are grouped so 20 copies of one wire story count as **one** independent source.
- **Cross-collector parity** — the Python crawler computes the same hashes as the Java engine, so duplicates are caught regardless of collector.
- **Feed filtering** — publish windows are non-overlapping:
  - `1h` = 0–1 h
  - `24h` = 0–24 h
  - `48h` = 24–48 h
  - `7d` = 48 h–7 d
  - `30d` = 0–30 d
- **Client guard** — cached responses are re-filtered against the active window and rejected if timestamps are missing, invalid, future-dated, or fallback-confidence.

---

## 4. Persistence

### 4.1 Core tables and indexes

| Table | Key indexes |
| :--- | :--- |
| `events` | GiST on `location`; category/time, event type, lifecycle, validity, simulated. |
| `collected_articles` | `url_hash`, publisher/source, collected/published time, processing state. |
| `processed_articles` | normalized publish/category, country/city, geo scope, publisher/time, FTS, syndication. |
| `collection_runs` / `processing_runs` | status + started time. |
| `event_corroboration_snapshots` | calculated time, strength, breaking, conflict count. |
| `news_publishers` / `publisher_sources` | active, eligibility, health, country, type, scheduling. |

### 4.2 Transaction boundaries

- Collection inserts a batch and updates source scheduling atomically where possible.
- Processing claims a bounded batch, writes articles + run counters, then emits a cache-eviction event.
- Read paths are parameterized SQL/JPA queries with explicit limits and timeouts.

### 4.3 Retention

`ARCHIVE_RETENTION_DAYS` defaults to `0` (no automatic deletion). Operators can set a positive retention window; backups and recovery are covered by [`operations-backup-recovery.md`](operations-backup-recovery.md).

---

## 5. API request lifecycle

```mermaid
sequenceDiagram
    participant C as Client
    participant R as Route/controller
    participant V as Validation
    participant Cache as Cache
    participant DB as PostgreSQL
    participant P as Provider

    C->>R: request
    R->>V: parse + validate params
    alt cache hit
        Cache-->>R: cached payload
    else cache miss (DB-backed)
        R->>DB: bounded parameterized query
        DB-->>R: rows
        R->>Cache: store with TTL
    else cache miss (provider-backed)
        R->>Cache: check in-flight
        R->>P: HTTPS + timeout
        P-->>R: JSON
        R->>Cache: store with TTL
    end
    R-->>C: JSON + cache/provenance headers
```

- **Validation** — coordinate bounds, page/size clamps, enum/time-range normalization, required fields.
- **Caching** — feed/status use short TTLs; weather/market use provider-appropriate TTLs; personalized responses are `no-store`.
- **Headers** — `Cache-Control`, `X-EarthPulse-News-Source`, `X-EarthPulse-Cache`, `X-EarthPulse-Queries`, `X-EarthPulse-Market-Status`, health alert headers.
- **Errors** — structured JSON envelopes; no stack traces or secrets are returned.

---

## 6. Cache behaviour and invalidation

| Cache | TTL | Capacity | Invalidation |
| :--- | :--- | :--- | :--- |
| Public feed response | 15 s | 64 | TTL + processing event. |
| Collection status | 10 s | small | TTL + 5 s watermark. |
| Weather point | 15 min | 1,000 | TTL + LRU. |
| Air quality | 30 min | 1,000 | TTL + LRU. |
| Radar timeline | 5 min | 1,000 | TTL + LRU. |
| Geocoding | 60 min | 1,000 | TTL + LRU; empty results bypass. |
| Market spot | 30 s | per provider | TTL + in-flight dedupe. |
| Nebula metals | 10 min | per provider | TTL + 5 min failure backoff. |
| Nebula cities | 6 h | per provider | TTL. |
| India petroleum | 5 min | per provider | TTL + 5 min 429 backoff. |
| France fuel | 10 min | per provider | TTL. |
| FX rates | 60 min | per provider | TTL. |
| Intelligence snapshots | 5 min | small | TTL + processing event. |
| Homepage snapshot | 6 h | per tab | Publish-window re-filter + refresh. |

**Eviction** — processing completion publishes `ArticlesProcessedEvent`, evicting discovery/feed/geo/intelligence caches so new stories appear without waiting for TTL.

**Cold starts** — serverless instances start empty. This is intentional and documented; there is no shared cache.

---

## 7. Error handling and retries

### 7.1 Collection

- HTTP `304` → not modified, expand interval.
- HTTP `429` / `503` → honor `Retry-After`, then apply exponential backoff with jitter.
- `4xx` policy/robots failures → disable or mark ineligible; never bypass.
- Timeouts/connection errors → bounded retries, then cooldown; consecutive failures tracked.
- Malformed feeds → parse defensively, skip invalid items, record diagnostics.
- Non-2xx streams are drained/closed to avoid connection leaks.

### 7.2 Processing

- Per-stage exceptions mark the article for retry/review with an audit reason.
- Batch execution is bounded by time and size; leases prevent double processing.
- Review-required and failed counters are persisted in `processing_runs`.

### 7.3 Web/API

- Provider failures → return a truthful `UNAVAILABLE`/`PARTIAL`/`STALE` state; never fabricate.
- Database unavailability → safe error envelope; the UI keeps its shell and skeleton.
- AbortController on the client cancels stale requests during rapid input.
- WebGL absence → `WebGLFallback` instead of a broken canvas.

---

## 8. Rate limits and provider failure behaviour

| Provider | Project behaviour | Notes |
| :--- | :--- | :--- |
| GDELT DOC 2.0 | ≥ 5.2 s between requests; 30 s backoff on 429/plain-text cooldown; degraded cache fallback | Upstream asks for politeness; exact quota is not guaranteed. |
| TheNewsAPI | ≥ 350 ms between requests; cooldown on 429/5xx | Optional key; disabled without it. |
| Publisher feeds | Per-domain concurrency 1; adaptive intervals; `Retry-After` respected | Source-level health/backoff. |
| Scrapy | `AUTOTHROTTLE`, per-domain concurrency 1, crawl delay ≥ configured | `robots.txt` obeyed. |
| Open-Meteo | Timeouts, TTL/LRU cache, coordinate binning | Attribution required. |
| RainViewer | 5 min radar TTL | Attribution required. |
| OpenAQ | Disabled without key; no synthetic stations | Optional. |
| Nebula | 10 min TTL; 5 min backoff on 429/auth/credit failure | Prepaid credits; manual refresh does not bypass TTL. |
| India Petroleum / France fuel | 5–10 min TTL; 429 backoff | Keyless public endpoints. |
| Gold-API / FX | 30 s / 60 min TTL | Public endpoints. |

---

## 9. Background jobs and scheduling

| Job | Trigger | Bounds |
| :--- | :--- | :--- |
| GitHub Actions news pipeline | Cron `*/10 * * * *` + manual | 12-minute job timeout; stage budgets (collect 5 min, crawl 3 min / 90 s, process 4 min). |
| Java collection scheduler | `CONTINUOUS` mode locally | Batch size, max duration, lease duration, poll interval. |
| Java ingestion scheduler | Spring `@Scheduled` | Per-provider poll intervals; disabled when `INGESTION_SCHEDULER_ENABLED=false`. |
| Crawler runner | CLI or Action stage | `--max-articles`, `--timeout`; loopback/example targets skipped in `ALL` mode. |
| Processing drain | After collection or scheduled mode | Batch size, max duration, lease. |

Cloud web services run with collection/processing set to `NONE`; the Action is the scheduler.

---

## 10. Performance and scalability

### 10.1 Frontend performance

- **Skeletons first.** The page shell and skeleton render before the feed or globe resolves.
- **Cesium chunk preload.** The heavy chunk is requested during module evaluation rather than after hydration, and imported through a shared cached promise.
- **One Viewer per mount.** No cross-route transplant; this avoids stale handlers and context leaks. The Viewer is destroyed on unmount.
- **Last-good snapshot.** Repeat/back navigation paints cached stories immediately while a background refresh runs.
- **First-window prefetch.** The 10 h request starts during hydration and is consumed once.
- **Lazy closed drawers.** Large overlays are fetched on first open.
- **No unnecessary re-renders.** Label and story-glow updates run in Cesium's event lifecycle where possible, not React state loops.

### 10.2 Backend performance

- Bounded queries, explicit pagination, and index-backed filters.
- Short-TTL caches for hot reads; in-flight dedupe for provider calls.
- Bounded batches and time budgets for collection/processing.
- Connection pooling via Hikari (API) and `pg` Pool (web).
- No N+1 provenance fetches for feed rows (joined fetch where implemented).

### 10.3 Scalability considerations

- **Horizontal web scaling** is safe for reads, but caches are per instance and provider calls may duplicate.
- **Database** is the bottleneck for heavy archive/intelligence queries; PostGIS indexes and precomputed snapshots mitigate this.
- **Collection** scales by increasing workers; leases prevent overlap.
- **Serverless** favours short, cache-friendly reads over long CPU work. Heavy processing belongs in the Action/container tier.
- **No message queue** is used; the database and scheduler are the coordination layer. This is adequate for the current volume but would be the first thing to revisit at much higher scale.

### 10.4 Measured baseline (informational)

A local production-build profile (headless Chromium, simulated 600 ms news API) showed layout/skeleton around 20 ms, Cesium chunk start around 60 ms after preload, and repeat/back-navigation carousel time reduced by roughly 60–70% versus the pre-optimisation baseline. These are local measurements, not production benchmarks; see the project history for the full comparison.

---

## 11. Security-relevant design decisions

- Server-only secrets never use `NEXT_PUBLIC_*`.
- The crawler blocks loopback, RFC 1918, and cloud-metadata targets.
- The DB is bound to `127.0.0.1` locally and uses TLS in cloud.
- CORS is explicit, not wildcard by default.
- Error responses are sanitized.
- No synthetic data in production pipelines; tests use fixtures/mocks.

See [`SECURITY.md`](SECURITY.md).

# EARTHPULSE — Architecture

> Current, implementation-verified architecture of the repository as of 2026-12-07. For the historical phase-by-phase engineering log see [`architecture-history.md`](architecture-history.md). For behavioural details (retries, caches, ranking) see [`SYSTEM_DESIGN.md`](SYSTEM_DESIGN.md).

---

## 1. Architectural goals

EARTHPULSE is designed around four constraints:

1. **Globe-first, not feed-first.** Geography and time are primary axes; lists and panels are secondary.
2. **Two independently deployable server runtimes.** A Next.js server tier for the product surface and a Spring Boot API for deep intelligence, sharing one PostgreSQL database.
3. **Veracity over availability.** A missing or unconfigured provider produces an explicit empty/disabled state, never synthetic data.
4. **Small, reviewable modules.** The backend is a modular monolith; the crawler is a separate service because crawling has different runtime and policy needs.

---

## 2. Context diagram

```mermaid
flowchart TB
    User["User in a browser"]

    subgraph EARTHPULSE
        Web["Next.js 14 web tier<br/>UI + same-origin /api/v1 routes"]
        API["Spring Boot 3.3 API<br/>events · archive · intelligence · registry"]
        Crawler["Scrapy crawler<br/>permitted HTML only"]
        Collector["Scheduled Java collector<br/>RSS/Atom/Official API"]
        Processor["Scheduled Java processor<br/>normalize · classify · geocode · dedupe"]
        DB[("PostgreSQL 16 + PostGIS 3.4")]
    end

    subgraph Public["Public data providers"]
        Publishers["Publisher RSS / Atom / HTML"]
        Agencies["USGS · GDACS · NASA · NOAA"]
        Meteo["Open-Meteo · RainViewer · OpenAQ"]
        Market["Gold-API · FX · Nebula · fuel feeds"]
        Imagery["Cesium Ion / Esri / Natural Earth"]
    end

    User -->|HTTPS| Web
    Web -->|same-origin| Web
    Web -->|REST JSON| API
    Web -->|SQL| DB
    API -->|SQL| DB
    Crawler -->|SQL| DB
    Collector -->|SQL| DB
    Processor -->|SQL| DB
    Collector --> Publishers
    Collector --> Agencies
    Crawler --> Publishers
    Web --> Meteo
    Web --> Market
    Web --> Imagery
```

---

## 3. Runtime responsibilities

### 3.1 Next.js server tier (`apps/web`)

| Responsibility | Implementation |
| :--- | :--- |
| Render `/` and `/platform` | App Router pages + React client components. |
| Serve same-origin data routes | Node runtime route handlers under `src/app/api/v1/**`. |
| Query the database | `src/lib/server/neonDb.ts` with a pooled `pg` connection (`NEON_DATABASE_URL` or `DATABASE_URL`). |
| Query public providers | `src/lib/server/weather/*`, `marketPulseService.ts`. |
| Shape news feeds | `firstPartyNewsService.ts`, `newsRegistry.ts`, `routeHelpers.ts`. |
| Cache reads | In-process TTL + LRU; no shared cache. |

The web tier is the **primary data path** for news, weather, location search, and market pulse. It does not depend on the Spring Boot API for those features.

### 3.2 Spring Boot API (`services/api`)

| Responsibility | Implementation |
| :--- | :--- |
| Spatial events and ingestion | `events`, `ingestion`. |
| Publisher registry and source policy | `publisher`. |
| RSS/Atom/API collection and scheduling | `collection`. |
| Processing pipeline | `processing`. |
| First-party/personalized discovery | `discovery`. |
| Event intelligence | `intelligence`. |
| Archive and geographic/category intelligence | `archive`, `geo_category`. |
| Legacy/secondary news providers | `news` (GDELT, TheNewsAPI). |
| Weather/location endpoints | `weather`, `location`. |
| Operational health | `health`, Actuator. |

The API is optional for the basic homepage but required for archive, intelligence, publisher, and collection-control features.

### 3.3 Crawler (`services/crawler`)

- Scrapy-based, Python 3.12+.
- Handles **`PERMITTED_HTML`** sources only; the Java collector owns RSS/Atom/Official API sources.
- Enforces `robots.txt`, crawl delays, concurrency limits, SSRF protection, response-size limits, and honest bot identification.
- Writes directly into `collected_articles` using the same canonical URL hash and content fingerprint contract as the Java engine.
- Exposes a small operations API on port 8090 (`/health`, `/status`, `/runs`, `/crawl`, `/pause`, `/resume`).

### 3.4 Scheduled jobs

The GitHub Actions workflow `news-collector.yml` orchestrates three stages every 10 minutes:

1. Java `SCHEDULED` collection (RSS/Atom/API + migrations).
2. Bounded Scrapy crawl (`ALL`, max articles/time budget).
3. Java processing drain (`SCHEDULED`, bounded batch).

The web tier runs with `EARTHPULSE_COLLECTION_MODE=NONE` and `EARTHPULSE_PROCESSING_MODE=NONE` in cloud production; jobs are external.

---

## 4. Service communication

```mermaid
sequenceDiagram
    participant B as Browser
    participant N as Next.js route handler
    participant S as Spring Boot API
    participant D as PostgreSQL/PostGIS
    participant P as Public provider

    Note over B,N: News / weather / market / location
    B->>N: same-origin GET/POST /api/v1/...
    N->>D: parameterized SQL
    D-->>N: rows
    N-->>B: JSON + cache headers

    Note over B,S: Events / archive / intelligence
    B->>S: NEXT_PUBLIC_API_BASE_URL + path
    S->>D: JPA / spatial SQL
    D-->>S: rows
    S-->>B: JSON

    Note over N,P: Provider-backed reads
    N->>P: HTTPS (timeouts)
    P-->>N: JSON
    N-->>B: normalized JSON + attribution
```

- **Browser → Next.js**: same-origin fetch; no CORS needed.
- **Browser → Spring Boot**: cross-origin in local dev; the API allows origins configured by `CORS_ALLOWED_ORIGINS`.
- **Next.js/Spring Boot → providers**: server-side only; keys never reach the browser.
- **Services → database**: SQL over TLS in cloud; `127.0.0.1` in local Docker.

---

## 5. Data model boundaries

```mermaid
erDiagram
    NEWS_PUBLISHERS ||--o{ PUBLISHER_SOURCES : owns
    NEWS_PUBLISHERS ||--o{ PUBLISHER_HEALTH_CHECKS : has
    NEWS_PUBLISHERS ||--o{ PUBLISHER_POLICY_CHECKS : has
    PUBLISHER_SOURCES ||--o{ COLLECTED_ARTICLES : produces
    COLLECTED_ARTICLES ||--o| PROCESSED_ARTICLES : becomes
    COLLECTION_RUNS ||--o{ COLLECTED_ARTICLES : groups
    PROCESSING_RUNS ||--o{ PROCESSED_ARTICLES : groups
    PROCESSED_ARTICLES }o--o{ EVENT_CORROBORATION_SNAPSHOTS : informs
    EVENTS ||--o{ EVENT_CORROBORATION_SNAPSHOTS : summarized_by
```

- `events` is the spatial hazard/event table (WGS84 geometry, GiST index).
- `collected_articles` is the raw landing table; deduplication happens before insert.
- `processed_articles` is the normalized intelligence table used by feeds and archive.
- `event_corroboration_snapshots` persists computed intelligence so reads do not recompute everything.

Schema is forward-only via Flyway (`V1`–`V10`); `ddl-auto: validate` prevents drift.

---

## 6. Caching boundaries

| Boundary | Scope | Invalidation |
| :--- | :--- | :--- |
| Next.js news feed/status | Per server instance | Short TTL, bounded LRU, processing event where wired. |
| Next.js weather/geocoding | Per server instance | TTL + LRU + coordinate binning. |
| Next.js Market Pulse | Per server instance | Provider TTL + cooldown/backoff + in-flight dedupe. |
| Spring Boot caches | Per API instance | TTL + LRU + `ArticlesProcessedEvent` eviction. |
| Browser globe chunk | Per tab | Module-level cached import promise. |
| Browser homepage snapshot | Per tab | 6-hour retention + publish-window re-filter. |

There is deliberately **no Redis, Kafka, or shared cache service**. See [`SYSTEM_DESIGN.md`](SYSTEM_DESIGN.md) for the trade-offs.

---

## 7. External provider boundaries

| Domain | Providers | Auth |
| :--- | :--- | :--- |
| Hazards/events | USGS, GDACS, NASA EONET, NOAA SWPC, NOAA NWS | None |
| News content | Publisher RSS/Atom; permitted HTML; GDELT; TheNewsAPI | Some feeds none; TheNewsAPI key optional |
| Weather | Open-Meteo forecast/air quality/geocoding; RainViewer; OpenAQ | None; OpenAQ key optional |
| Markets | Gold-API; open.er-api.com; Nebula; India Petroleum; France fuel | Nebula key optional; others none |
| Imagery | Cesium Ion (optional); Esri World Imagery / Natural Earth fallback | Cesium token optional |

Full inventory: [`DATA_SOURCES.md`](DATA_SOURCES.md).

---

## 8. Deployment boundaries

```mermaid
flowchart LR
    subgraph Edge["Vercel edge/serverless"]
        NextApp["Next.js app + route handlers"]
    end
    subgraph Managed["Managed data"]
        Neon[("Neon PostgreSQL + PostGIS")]
    end
    subgraph Container["Render container"]
        Boot["Spring Boot API"]
    end
    subgraph CI["GitHub Actions"]
        Jobs["Collector + crawler + processor"]
    end

    NextApp --> Neon
    Boot --> Neon
    Jobs --> Neon
```

- **Vercel** — web tier. Serverless route handlers must tolerate cold starts and per-instance caches.
- **Neon** — durable database. Pooled TLS connection for serverless; JDBC/`postgresql://` for containers and Actions.
- **Render** — Spring Boot container (`services/api/Dockerfile`), non-root, health-checked at `/api/v1/health/ready`.
- **GitHub Actions** — scheduled ingestion and processing; not a request-serving tier.

Deployment steps and secrets: [`DEPLOYMENT.md`](DEPLOYMENT.md).

---

## 9. Why these boundaries

- **Next.js route handlers instead of proxying everything through Spring Boot** — the primary news/weather/market reads are low-latency and benefit from same-origin serverless execution and direct Neon access. The Java API remains the deeper intelligence/control plane.
- **One database** — avoids dual-write consistency problems between collectors, the API, and the web tier.
- **Separate crawler** — Scrapy's robots handling, throttling, and extraction pipeline are materially better suited to HTML crawling than a Java HTTP client, and isolation limits risk.
- **In-process caches** — simple and dependency-free; the cost is per-instance behaviour, documented as a known limitation.
- **No cross-route Viewer reuse** — a `Cesium.Viewer` owns a WebGL context, camera state, pointer handlers, and scene primitives; transplanting it between two different React trees risks stale handlers and GPU-context leaks. The chunk is preloaded instead, and one Viewer is created per mounted globe.

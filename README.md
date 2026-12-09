# EARTHPULSE

**An interactive 3D globe bringing together world news, weather, and market insights in one place.**

EARTHPULSE is a globe-first intelligence and exploration platform. Instead of presenting the world as a flat feed, it places news stories, natural hazards, weather, air quality, and market context on a high-fidelity 3D Earth, then lets you move through geography and time to understand what is happening and where.



## Table of contents

- [Overview and motivation](#overview-and-motivation)
- [Key features](#key-features)
- [Screenshots](#screenshots)
- [Technology stack](#technology-stack)
- [System architecture](#system-architecture)
- [Data flow](#data-flow)
- [Repository structure](#repository-structure)
- [Frontend architecture](#frontend-architecture)
- [Backend architecture](#backend-architecture)
- [News collection and processing pipeline](#news-collection-and-processing-pipeline)
- [Weather data flow](#weather-data-flow)
- [Market Pulse data flow](#market-pulse-data-flow)
- [Database and caching strategy](#database-and-caching-strategy)
- [External APIs and data sources](#external-apis-and-data-sources)
- [Environment variables](#environment-variables)
- [Local development](#local-development)
- [API endpoints](#api-endpoints)
- [Testing and validation](#testing-and-validation)
- [Deployment](#deployment)
- [GitHub Actions and scheduled workflows](#github-actions-and-scheduled-workflows)
- [Known limitations](#known-limitations)
- [Future improvements](#future-improvements)
- [Contributing](#contributing)
- [Security and responsible disclosure](#security-and-responsible-disclosure)
- [Credits and data attribution](#credits-and-data-attribution)
- [License](#license)

---

## Overview and motivation

Most news products optimise for the feed. EARTHPULSE optimises for **context**: a story is easier to understand when it is anchored to a place, a time, and the conditions around it.

The platform combines four kinds of data on one globe:

1. **World news** — first-party collected and processed reporting from a curated publisher registry.
2. **Hazards and events** — earthquakes, disasters, storms, wildfires, and space-weather alerts from authoritative public agencies.
3. **Weather and environment** — forecasts, air quality, and precipitation radar for any coordinate.
4. **Market context** — precious-metal spot/retail prices, fuel prices, and FX for selected countries.

The design principle is **veracity over volume**: the platform prefers an honest empty state over a fabricated one. It never invents real-time events, coordinates, or prices. When an upstream provider is unavailable or unconfigured, the UI degrades gracefully and says so.

---

## Key features

- 🌍 **CesiumJS 3D globe** with satellite imagery, atmospheric lighting, city labels, story glows, and camera navigation.
- 📰 **First-party news archive** — RSS/Atom/API collection, a policy-compliant Scrapy crawler, deduplication, language/category/geographic extraction, and an explainable relevance engine.
- 🧠 **Event intelligence** — corroboration across independent publishers, wire-syndication grouping, conflicting-report detection, breaking-news velocity, and explainable 0–100 ranking.
- 🗺️ **Location-aware news** — city/region/country feeds backed by PostgreSQL/PostGIS, with strict local → regional → national ranking.
- 🌦️ **Weather intelligence** — Open-Meteo forecast, air quality, location context, geocoding, and RainViewer radar tiles.
- 📈 **Market Pulse** — global gold/silver spot prices, optional India retail metals, India and France fuel prices, and FX conversion across 10 countries.
- ⏱️ **Time-aware UI** — non-overlapping publish windows (1h, 24h, 48h, 7d, 30d) and a time scrubber for event history.
- ♿ **Resilient UX** — immediate skeletons, last-good homepage snapshots, WebGL fallback, explicit stale/empty/error states, and no fabricated fallback data.
- 🔒 **Secret-safe by design** — server-only keys are never exposed through `NEXT_PUBLIC_*`, and the crawler blocks SSRF/private-network targets.

---

## Screenshots

### Homepage / Globe Hero
![EARTHPULSE Homepage](docs/assets/1.png)

### Live Platform Workspace
![EARTHPULSE Platform](docs/assets/2.png)

### Global News Drawer
![EARTHPULSE Global News](docs/assets/3.png)
---

## Technology stack

Versions are taken from the repository manifests and lockfiles. Ranges are shown where the project declares them.

### Frontend — `apps/web`

| Technology | Version | Role in EARTHPULSE |
| :--- | :--- | :--- |
| [Next.js](https://nextjs.org/) (App Router) | `^14.2.35` (locked `14.2.35`) | Rendering, routing, and same-origin server route handlers for news, weather, and market data. |
| [React](https://react.dev/) | `^18.3.1` (locked `18.3.1`) | Interactive globe workspace and UI components. |
| [TypeScript](https://www.typescriptlang.org/) | `^5.6.3` (locked `5.9.3`) | Strict typing across the client and route handlers. |
| [Tailwind CSS](https://tailwindcss.com/) | `^3.4.14` (locked `3.4.19`) | Midnight Orbit design tokens and utility styling. |
| [CesiumJS](https://cesium.com/platform/cesiumjs/) | `^1.140.0` (locked `1.140.0`) | 3D Earth, imagery layers, camera flights, labels, and story glows. |
| [Vitest](https://vitest.dev/) | `^2.1.4` (locked `2.1.9`) | Unit and component tests. |
| [lucide-react](https://lucide.dev/) | `^0.460.0` | Icon set. |
| [pg](https://node-postgres.com/) | `^8.23.1` | PostgreSQL client used by Next.js server route handlers. |

### Backend — `services/api`

| Technology | Version | Role in EARTHPULSE |
| :--- | :--- | :--- |
| Java | 21 LTS | Runtime for the Spring Boot API and scheduled runners. |
| [Spring Boot](https://spring.io/projects/spring-boot) | `3.3.5` | REST API, dependency injection, scheduling, Actuator. |
| Spring Web (WebClient) | managed by Spring Boot | Outbound provider calls with timeouts. |
| Spring Data JPA + Hibernate Spatial | managed by Spring Boot | Persistence and spatial queries. |
| [Flyway](https://flywaydb.org/) | managed by Spring Boot | Forward-only schema migrations (`db/migration`). |
| [PostgreSQL](https://www.postgresql.org/) | 16 | System of record for events, publishers, collected/processed articles, and intelligence snapshots. |
| [PostGIS](https://postgis.net/) | 3.4 | WGS84 geometry, GiST spatial indexes, radius/bounding-box queries. |
| Maven Wrapper (`mvnw`) | 3.9.9 | Build and test entry point. |
| Testcontainers (PostgreSQL) | managed by Spring Boot | Integration tests against a real PostGIS database. |

### Crawler — `services/crawler`

| Technology | Version | Role in EARTHPULSE |
| :--- | :--- | :--- |
| Python | 3.12+ (CI uses 3.13) | Runtime for the crawler microservice. |
| [Scrapy](https://scrapy.org/) | `>=2.11.0,<3.0.0` | Policy-compliant HTML crawling of permitted publishers. |
| [Pydantic Settings](https://docs.pydantic.dev/) | `>=2.2.0,<3.0.0` | Environment-driven configuration. |
| [psycopg](https://www.psycopg.org/) | `>=3.1.18,<3.4.0` | Direct PostgreSQL ingestion. |
| pytest | `>=8.0.0` | Crawler test suite. |

### Infrastructure and tooling

| Technology | Version / role |
| :--- | :--- |
| Docker Compose | Local PostgreSQL 16 + PostGIS 3.4 (`compose.yaml`). |
| Docker | Multi-stage non-root images for the API and crawler. |
| GitHub Actions | CI (`ci.yml`) and scheduled collection (`news-collector.yml`). |
| Vercel | Intended host for the Next.js app and its server route handlers. |
| Neon | Intended managed PostgreSQL/PostGIS provider for the web tier. |
| Render | Intended host for the Spring Boot API container. |

---

## System architecture

EARTHPULSE has **two server runtimes** that share one PostgreSQL database:

1. **Next.js server tier (`apps/web`)** — serves the UI and the same-origin `/api/v1/news`, `/api/v1/weather`, `/api/v1/locations`, and `/api/v1/market` route handlers. These route handlers query Neon/PostgreSQL directly or call public providers.
2. **Spring Boot API (`services/api`)** — the deeper intelligence service: spatial events, archive, publisher registry, intelligence clusters, collection/processing control, and its own news/weather endpoints. It is optional for the globe-first homepage but required for advanced archive/intelligence features.

A scheduled **GitHub Actions pipeline** runs the Java collector, the Python Scrapy crawler, and the Java processing drain every 10 minutes. It writes into the same PostgreSQL database.

```mermaid
flowchart TB
    subgraph Client["Browser"]
        UI["Next.js UI<br/>React 18 + TypeScript"]
        Globe["CesiumJS Globe<br/>WebGL"]
        Store["Client state<br/>sessionStorage / localStorage"]
    end

    subgraph WebTier["Next.js server tier (apps/web)"]
        Pages["App Router pages<br/>/ and /platform"]
        NewsRoutes["/api/v1/news/*<br/>feed · location · status · personalized"]
        WeatherRoutes["/api/v1/weather/*<br/>point · air-quality · context · radar"]
        MarketRoutes["/api/v1/market/pulse"]
        LocationRoutes["/api/v1/locations/*"]
        WebCache["In-process caches<br/>TTL + LRU"]
    end

    subgraph ApiTier["Spring Boot API (services/api)"]
        EventApi["Events · Archive<br/>Geographic intelligence"]
        IntelApi["Event intelligence<br/>clusters · corroboration"]
        PublisherApi["Publisher registry<br/>collection · processing"]
        ApiCache["In-memory caches<br/>TTL + LRU"]
    end

    subgraph Jobs["Scheduled collection (GitHub Actions)"]
        Collector["Java RSS/Atom/API collector"]
        Crawler["Python Scrapy crawler<br/>PERMITTED_HTML only"]
        Processor["Java processing drain"]
    end

    subgraph Data["Data layer"]
        PG[("PostgreSQL 16 + PostGIS 3.4")]
    end

    subgraph Providers["External providers"]
        RSS["Publisher RSS / Atom feeds"]
        Agencies["USGS · GDACS · NASA EONET<br/>NOAA SWPC · NOAA NWS"]
        Meteo["Open-Meteo<br/>weather · air quality · geocoding"]
        Radar["RainViewer"]
        Market["Gold-API · open.er-api<br/>Nebula · India Petroleum · France fuel"]
    end

    UI --> Pages
    Globe --> UI
    Store --> UI
    UI -->|same-origin fetch| NewsRoutes
    UI -->|same-origin fetch| WeatherRoutes
    UI -->|same-origin fetch| MarketRoutes
    UI -->|same-origin fetch| LocationRoutes
    UI -->|same-origin proxy| EventApi
    UI -->|same-origin proxy| IntelApi

    NewsRoutes --> WebCache --> PG
    WeatherRoutes --> WebCache
    MarketRoutes --> WebCache
    LocationRoutes --> WebCache
    WeatherRoutes --> Meteo
    WeatherRoutes --> Radar
    MarketRoutes --> Market
    NewsRoutes --> PG

    EventApi --> ApiCache --> PG
    IntelApi --> ApiCache --> PG
    PublisherApi --> PG

    Collector --> RSS
    Collector --> Agencies
    Collector --> PG
    Crawler --> RSS
    Crawler --> PG
    Processor --> PG
```

Detailed documentation: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) and [`docs/SYSTEM_DESIGN.md`](docs/SYSTEM_DESIGN.md).

---

## Data flow

### End-to-end news flow

```mermaid
sequenceDiagram
    autonumber
    participant GHA as GitHub Actions (every 10 min)
    participant Java as Java collector
    participant Scrapy as Scrapy crawler
    participant RSS as Publisher feeds
    participant DB as PostgreSQL/PostGIS
    participant Proc as Processing pipeline
    participant API as News API
    participant UI as Globe UI

    GHA->>Java: Run SCHEDULED collection
    Java->>RSS: Fetch due RSS/Atom/Official API sources
    RSS-->>Java: Items (conditional GET / 304 aware)
    Java->>DB: Insert collected_articles (deduplicated)
    GHA->>Scrapy: Run bounded permitted HTML crawl
    Scrapy->>RSS: Fetch robots-allowed pages
    Scrapy->>DB: Insert collected_articles (WEB_CRAWLER)
    GHA->>Proc: Drain PENDING articles
    Proc->>DB: Normalize, classify, geocode, deduplicate
    Proc->>DB: Write processed_articles + runs
    UI->>API: GET /api/v1/news/feed?timeRange=...
    API->>DB: Query processed_articles + publisher/source
    DB-->>API: Eligible rows
    API-->>UI: Feed envelope + freshness status
    UI->>UI: Render carousel, story glows, globe
```

### Homepage render flow

```mermaid
flowchart LR
    SSR["SSR shell + skeleton"] --> Hydrate["React hydration"]
    Hydrate --> Snapshot{"Last-good snapshot<br/>in memory/sessionStorage?"}
    Snapshot -->|yes| Paint["Paint cached stories immediately"]
    Snapshot -->|no| Skeleton["Keep skeleton visible"]
    Paint --> Refresh["Background refresh"]
    Skeleton --> Refresh
    Refresh --> Feed["/api/v1/news/feed"]
    Feed --> Filter["Window + freshness filter"]
    Filter --> Carousel["Carousel + story glows"]
    Globe["Cesium chunk preload"] --> Viewer["Create one Viewer per mounted globe"]
    Viewer --> GlobeReady["Globe interactive"]
```

---

## Repository structure

```text
EARTHPULSE/
├── apps/
│   └── web/                       # Next.js 14 frontend + same-origin API routes
│       ├── public/                # Static assets (Cesium assets copied at build time)
│       └── src/
│           ├── app/               # App Router pages, layout, /api/v1 route handlers
│           ├── components/        # Globe, home, platform, news, weather, UI
│           ├── features/          # News, events, market, navigation, search, weather logic
│           ├── lib/               # API client + server-only services/caches
│           └── styles/            # Midnight Orbit global styles
├── services/
│   ├── api/                       # Java 21 / Spring Boot modular monolith
│   │   ├── src/main/java/         # Domain modules (events, news, discovery, intelligence, ...)
│   │   └── src/main/resources/    # application.yml + Flyway migrations
│   └── crawler/                   # Python 3.12+ Scrapy microservice
│       ├── config/                # Settings + publishers.yaml
│       ├── crawler/               # Spiders, extractors, pipelines, policy, API server
│       └── tests/                 # pytest suite
├── infrastructure/
│   └── docker/init.sql            # PostGIS bootstrap
├── docs/                          # Architecture, design, sources, API, phases, roadmap
├── scripts/                       # Local setup and health-check helpers
├── .github/workflows/             # CI and scheduled news collection
├── compose.yaml                   # PostgreSQL + PostGIS for local development
├── .env.example                   # Root environment template
└── AGENTS.md                      # Repository guidance for AI coding agents
```

> `docs/architecture-history.md` preserves the original phase-by-phase architecture notes. The current canonical overview is `docs/ARCHITECTURE.md`.

---

## Frontend architecture

The frontend is a Next.js App Router application with two primary routes:

- **`/` — Cinematic homepage.** A globe hero, live spotlight carousel, market strip, and entry point into the platform. It renders a usable shell immediately and never blocks first paint on the news API or Cesium.
- **`/platform` — Live intelligence workspace.** The full globe workspace with news drawer, event list, event intelligence, weather/environment panel, time scrubber, and layer controls.

Key implementation notes:

- **Cesium is lazy-loaded** through a shared cached loader (`src/components/globe/cesiumGlobeLoader.ts`). The chunk is warmed early, and exactly one `Cesium.Viewer` is created per mounted globe. A Viewer is **not** transplanted across routes because the two page trees have different prop wiring and the Viewer owns its WebGL context, handlers, and scene primitives.
- **Homepage resilience** — `homepageFeedCache.ts` keeps a last-good, client-only snapshot (memory + `sessionStorage`, 6-hour retention). It is re-filtered against the active publication window before display, so expired stories are never resurrected.
- **First-window prefetch** — `homepageFeedPrefetch.ts` starts the 10-hour feed request during module evaluation/hydration and is consumed at most once.
- **Large closed overlays are lazy** — `NewsDrawer`, `EventIntelligenceDrawer`, and `EventListDrawer` are loaded with `next/dynamic` on first open.
- **No fabricated fallbacks** — caches and fallbacks are explicitly filtered by publication time and provenance; failure states are shown truthfully.
- **Design system** — the Midnight Orbit tokens and component rules are documented in [`docs/design-system.md`](docs/design-system.md).

The frontend calls two API surfaces:

| Data | Base | Notes |
| :--- | :--- | :--- |
| News, weather, market, location search | same origin `/api/v1/*` | Next.js route handlers; server-only secrets stay server-side. |
| Events, archive, intelligence, registry, control | same origin `/api/v1/*` proxied to Render | `app/api/v1/[...path]/route.ts` forwards server-side to `BACKEND_API_URL` (server-only). Avoids browser CORS and build-time URL failures. |

---

## Backend architecture

`services/api` is a **modular monolith** — one Spring Boot deployable with clear domain packages, not a premature microservice fleet.

| Package | Responsibility |
| :--- | :--- |
| `health` | Liveness/readiness endpoints. |
| `events` | Spatial event model, viewport queries, category summaries. |
| `ingestion` | USGS, GDACS, NASA EONET, NOAA SWPC, NOAA NWS adapters + scheduler. |
| `news` | GDELT/TheNewsAPI provider clients, ranking, correlation, caching. |
| `discovery` | First-party feed, personalized discovery, relevance engine. |
| `collection` | Publisher registry, RSS/API collection, leases, retries, adaptive scheduling. |
| `processing` | Timestamp/language/category/geography/dedup/metadata pipeline. |
| `publisher` | Publisher and source registry, robots/policy checks, health monitoring. |
| `intelligence` | Event clustering, corroboration, reliability, conflicts, breaking news, ranking. |
| `archive` | Historical article search and statistics. |
| `geo_category` | Geographic and category coverage/trend intelligence. |
| `weather` | Open-Meteo, OpenAQ, RainViewer clients + caches. |
| `location` | Open-Meteo geocoding proxy, hierarchy, labels, LRU cache. |

Schema is managed by **Flyway** migrations `V1`–`V10`. Hibernate runs with `ddl-auto: validate`, so the database is the authority.

The crawler (`services/crawler`) is a separate Python service because policy-compliant HTML crawling benefits from Scrapy's scheduling, robots handling, and extraction pipeline. It writes directly to `collected_articles` with the same canonical URL hash and content fingerprint as the Java engine, so deduplication is shared across both collectors.

See [`services/crawler/README.md`](services/crawler/README.md) for crawler-specific details.

---

## News collection and processing pipeline

### 1. Publisher registry

A curated seed catalogue (`PublisherSeedCatalog.java`) bootstraps 24 publishers across India and international outlets. Every source is verified for policy eligibility and health before activation. Only sources whose access policy permits automated collection are enabled.

### 2. Collection

- **Java collector** — handles `RSS`, `ATOM`, and `OFFICIAL_API` sources using conditional GET (`ETag`/`Last-Modified`), per-domain politeness, lease-based claiming, and adaptive scheduling.
- **Python crawler** — handles `PERMITTED_HTML` sources only, obeying `robots.txt`, crawl delays, and a bounded article budget. It never stores full copyrighted article bodies — headlines, canonical URLs, timestamps, authors, and short excerpts only.
- **Scheduling** — high-yield sources poll as often as every 5 minutes internally; standard sources every 10–15 minutes; idle/304/failed sources back off progressively. GitHub Actions triggers the whole pipeline every 10 minutes.

### 3. Processing

Each pending article passes through six deterministic stages:

1. **Timestamp normalization** — real publisher timestamps only; fallback timestamps are marked, not disguised.
2. **Language validation** — English confidence threshold.
3. **Category classification** — 14 canonical categories with confidence thresholds.
4. **Geographic extraction** — country/region/city resolution; uncertain locations stay uncertain (never `0,0`).
5. **Canonicalization and wire-syndication detection** — identical wire copy is grouped so it does not inflate corroboration.
6. **Metadata quality and verification audit** — completeness and provenance signals.

Processed articles are written to `processed_articles`; an `ArticlesProcessedEvent` evicts relevant caches so new stories become visible promptly.

### 4. Ranking and intelligence

- **Relevance** — factual signals always dominate; personalization is an additive, explainable boost only.
- **Corroboration** — independent publishers, not article count; syndicated wire copies are collapsed.
- **Breaking news** — independent-publisher velocity over a 3-hour window.
- **Conflicts** — casualty/financial/status/attribution discrepancies, separated into temporal updates vs unresolved differences.
- **Explainable score** — corroboration 35%, impact 25%, freshness 20%, reliability 10%, diversity 10%.

### 5. Freshness guarantees

The homepage Top Stories and globe glows only show articles with a **real publisher timestamp inside the strict 10-hour window**. Global News honours its selected window, including strict 1-hour. The client filters cached responses against the same windows, so a stale cache cannot leak out-of-window stories.

---

## Weather data flow

```mermaid
flowchart LR
    UI["Location panel"] --> Context["/api/v1/weather/context?lat&lon"]
    UI --> Point["/api/v1/weather/point"]
    UI --> AQ["/api/v1/weather/air-quality"]
    UI --> Radar["/api/v1/weather/radar-timeline"]
    UI --> Geo["/api/v1/weather/geocode?q"]
    Context --> Service["weatherService.ts"]
    Point --> Service
    AQ --> Service
    Radar --> Service
    Geo --> Service
    Service --> Cache["TTL + LRU cache"]
    Cache --> OM["Open-Meteo forecast"]
    Cache --> CAMS["Open-Meteo air quality (CAMS)"]
    Cache --> RV["RainViewer radar"]
    Cache --> OAQ["OpenAQ (optional key)"]
    Service --> UI
```

- **No API key required** for Open-Meteo weather, air quality, geocoding, or RainViewer.
- **OpenAQ is optional** and explicitly reports `DISABLED_NO_API_KEY` when `OPENAQ_API_KEY` is absent — it never generates synthetic stations.
- **Caching** — weather 15 min, air quality 30 min, radar 5 min, geocoding 60 min; coordinate binning and LRU capacity limits protect upstreams.
- **Attribution** — Open-Meteo, RainViewer, and OpenAQ attribution is surfaced in responses/UI.

---

## Market Pulse data flow

```mermaid
flowchart LR
    UI["Market Pulse strip/panel"] --> API["/api/v1/market/pulse?country&city"]
    API --> Service["marketPulseService.ts"]
    Service --> Spot["Gold-API XAU/XAG"]
    Service --> FX["open.er-api.com USD rates"]
    Service --> Nebula["Nebula Metals<br/>(optional India retail)"]
    Service --> Petro["India Petroleum API<br/>(keyless)"]
    Service --> France["France fuel open data"]
    Service --> Cache["Per-instance TTL cache"]
    Service --> UI
```

- **Global spot** — gold and silver from Gold-API, converted with USD FX from open.er-api.com.
- **India retail** — optional Nebula Metals key; 10-minute data TTL, 6-hour city list TTL, and a 5-minute backoff on rate-limit/auth failures.
- **Fuel** — keyless India Petroleum API and France's open fuel dataset.
- **Honesty** — `status` is `OK`, `PARTIAL`, or `UNAVAILABLE`; stale or missing data is labelled, never simulated.
- **Caching is per Node instance.** A cold start or extra instance may issue one provider request; see [Known limitations](#known-limitations).

---

## Database and caching strategy

### System of record

PostgreSQL 16 + PostGIS 3.4. Core tables:

| Table | Purpose |
| :--- | :--- |
| `events` | Spatial events with WGS84 geometry and GiST indexing. |
| `ingestion_source_status` | Per-source ingestion health and timestamps. |
| `news_publishers` | Publisher registry and eligibility. |
| `publisher_sources` | Individual RSS/Atom/API/HTML sources and schedules. |
| `publisher_health_checks` / `publisher_policy_checks` | Health and policy audit history. |
| `collected_articles` | Raw collected items, deduplicated by URL hash/fingerprint. |
| `collection_runs` | Collection execution telemetry. |
| `processed_articles` | Normalized, classified, geocoded articles. |
| `processing_runs` | Processing execution telemetry. |
| `event_corroboration_snapshots` | Persisted intelligence snapshots. |

Migrations are forward-only and applied by Flyway at startup.

### Caching layers

| Layer | Where | Behaviour |
| :--- | :--- | :--- |
| News feed/status | Next.js server process | Short TTL (feed ~15 s, status ~10 s) + bounded LRU; evicted on new processed articles where wired. |
| Weather/geocoding | Next.js server process | TTL + bounded LRU with coordinate binning. |
| Market Pulse | Next.js server process | Per-provider TTL + in-flight request deduplication + cooldown/backoff. |
| Globe chunk | Browser | Cached dynamic import promise; warmed during module evaluation. |
| Homepage stories | Browser | Memory + `sessionStorage` last-good snapshot, re-filtered by publish window. |
| Spring Boot API | API process | In-memory TTL/LRU for news, weather, location, intelligence snapshots. |

There is **no shared Redis/Kafka layer**. The project intentionally keeps PostgreSQL as the single durable store and uses in-process caches for read acceleration.

---

## External APIs and data sources

A summary; the full inventory with authentication, limits, fallbacks, and attribution is in [`docs/DATA_SOURCES.md`](docs/DATA_SOURCES.md).

| Category | Providers |
| :--- | :--- |
| Hazards/events | USGS Earthquake Hazards, GDACS (UN/EU), NASA EONET, NOAA SWPC, NOAA NWS |
| News content | Curated publisher RSS/Atom feeds (24 seed publishers), one permitted HTML crawl target, optional GDELT DOC 2.0 and TheNewsAPI |
| Weather | Open-Meteo forecast, Open-Meteo Air Quality (CAMS), Open-Meteo Geocoding, RainViewer radar, optional OpenAQ |
| Markets | Gold-API, open.er-api.com, optional Nebula Metals, India Petroleum API (keyless), France fuel open data |
| Globe imagery | Cesium World Imagery via optional Cesium Ion token, with token-free Esri World Imagery / Natural Earth fallback |

> Provider terms change. Treat the "rate limit" and "free tier" notes in `DATA_SOURCES.md` as project implementation notes unless explicitly marked as verified upstream terms.

---

## Environment variables

Two templates are provided:

- **Root [`.env.example`](.env.example)** — database, Spring Boot API, ingestion, weather, news, and crawler settings.
- **[`apps/web/.env.example`](apps/web/.env.example)** — Next.js/Vercel server-only database, weather/market keys, and the public API base URL.

<details>
<summary><strong>Most important variables</strong></summary>

| Variable | Required | Used by | Purpose |
| :--- | :--- | :--- | :--- |
| `SPRING_DATASOURCE_URL` / `_USERNAME` / `_PASSWORD` | yes | Spring Boot | JDBC connection to PostgreSQL/Neon. |
| `DATABASE_URL` | optional | collector / crawler | `postgresql://` URL normalized by the backend and crawler. |
| `NEON_DATABASE_URL` | yes (Vercel) | Next.js route handlers | Server-only pooled Neon connection string. |
| `BACKEND_API_URL` | optional (Vercel) | web server | Server-only Spring Boot base used by the same-origin `/api/v1` proxy (defaults to the Render API in production). |
| `NEXT_PUBLIC_API_BASE_URL` | deprecated | browser | No longer required; retained only for older deployments. |
| `NEXT_PUBLIC_CESIUM_ION_TOKEN` | optional | browser | High-resolution Cesium imagery; falls back to token-free imagery. |
| `OPENAQ_API_KEY` | optional | web/API | Physical air-quality stations; empty = cleanly disabled. |
| `NEBULA_API_KEY` | optional | web server | India retail gold/silver; empty = global spot only. |
| `THENEWSAPI_API_KEY` | optional | Spring Boot | Secondary news provider; empty = disabled. |
| `CORS_ALLOWED_ORIGINS` | yes | Spring Boot | Comma-separated allowed browser origins. |
| `EARTHPULSE_ADMIN_API_KEY` | yes (production) | Spring Boot | Bearer token required by mutation endpoints. Required whenever the `prod` profile is active; startup aborts if it is missing or blank. Generate with `openssl rand -hex 32`. |
| `EARTHPULSE_ADMIN_ALLOW_UNAUTHENTICATED_DEV` | no | Spring Boot | Development-only opt-in (default `false`) that allows mutation endpoints without a key. Ignored under the `prod` profile. |
| `EARTHPULSE_COLLECTION_MODE` | yes | Spring Boot | `NONE` on cloud web tier, `SCHEDULED` in Actions, `CONTINUOUS` locally. |
| `EARTHPULSE_CRAWLER_DATABASE_URL` | yes (crawler) | crawler | Direct PostgreSQL connection. |

Never place `NEON_DATABASE_URL`, `SPRING_DATASOURCE_PASSWORD`, `NEBULA_API_KEY`, `OPENAQ_API_KEY`, or `THENEWSAPI_API_KEY` behind `NEXT_PUBLIC_*`.

</details>

The root template contains a full commented inventory. See [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md) for per-service setup.

---

## Local development

### Prerequisites

| Tool | Minimum | Verified in this repo |
| :--- | :--- | :--- |
| Node.js | 20 LTS | `v20.20.2` |
| npm | 10 | `10.8.2` |
| Java JDK | 21 | OpenJDK `21.0.9` |
| Maven | 3.9 (or `./mvnw`) | `3.9.9` |
| Python | 3.12+ | `3.13.3` |
| Docker + Compose | current | Docker `28.2.2` |
| PostgreSQL client | optional | `psql` 17.7 |

### 1. Clone and configure

```bash
git clone https://github.com/RudraMandloi834/EARTHPULSE.git
cd EARTHPULSE
cp .env.example .env
cp apps/web/.env.example apps/web/.env.local
```

Edit `.env` and `apps/web/.env.local` with local values. For local development the defaults already point at the Docker PostGIS instance on `127.0.0.1:5433`.

> Docker Compose reads `.env` strictly. Use `#` for comments; shell-style `//` lines will make `docker compose` fail with "unexpected character".

### 2. Start PostgreSQL + PostGIS

```bash
docker compose up -d postgres
docker compose ps
```

The database is exposed only on `127.0.0.1:5433` by default.

### 3. Run the Spring Boot API

```bash
cd services/api
./mvnw spring-boot:run
```

Health: <http://localhost:8080/api/v1/health> and <http://localhost:8080/actuator/health>.

### 4. Run the Next.js app

```bash
cd apps/web
npm install
npm run dev
```

Open <http://localhost:3000>. `predev` copies Cesium static assets into `public/cesium/`.

### 5. Run the crawler (optional)

```bash
cd services/crawler
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
pytest tests
python -m crawler.scheduling.runner --mode=SINGLE --publisher=thehindu.com --max-articles=5
```

### 6. Helper scripts

```bash
./scripts/dev-setup.sh    # prerequisite check and .env bootstrap
./scripts/health-check.sh # backend, actuator, and database checks
```

Full setup, conventions, and troubleshooting: [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md).

---

## Installation and startup

There is no root package manager. Each service is independently buildable:

```bash
# Frontend
cd apps/web && npm ci && npm run build && npm start

# Backend
cd services/api && ./mvnw clean package && java -jar target/earthpulse-api-*.jar

# Crawler
cd services/crawler && pip install -r requirements.txt
```

Local defaults:

| Service | URL |
| :--- | :--- |
| Next.js | <http://localhost:3000> |
| Spring Boot API | <http://localhost:8080/api/v1> |
| Actuator | <http://localhost:8080/actuator> |
| Crawler ops API | <http://127.0.0.1:8090> |
| PostgreSQL | `127.0.0.1:5433` |

---

## API endpoints

The full reference — parameters, response shapes, errors, and caching — is in [`docs/API_REFERENCE.md`](docs/API_REFERENCE.md).

<details>
<summary><strong>Next.js same-origin route handlers</strong> (primary for news, weather, market)</summary>

| Method | Path | Purpose |
| :--- | :--- | :--- |
| `GET` | `/api/v1/news/feed` | First-party global news feed (filterable, paginated, ranked or latest). |
| `POST` | `/api/v1/news/feed` | Same feed with a JSON discovery request body. |
| `GET` | `/api/v1/news/feed/location` | City/region/country/radius location news. |
| `GET` | `/api/v1/news/feed/status` | Collection/processing health and freshness telemetry. |
| `GET`/`POST` | `/api/v1/news/personalized` | Stateless personalized discovery (`no-store`). |
| `GET` | `/api/v1/news/countries` | Registered country list (static, long cache). |
| `GET` | `/api/v1/market/pulse` | Market Pulse for a country/city. |
| `GET` | `/api/v1/weather/point` | Current weather + forecast for coordinates. |
| `GET` | `/api/v1/weather/air-quality` | Air quality for coordinates. |
| `GET` | `/api/v1/weather/context` | Combined weather + air quality + location context. |
| `GET` | `/api/v1/weather/geocode` | Geocoding search. |
| `GET` | `/api/v1/weather/ground-stations` | OpenAQ ground stations (if configured). |
| `GET` | `/api/v1/weather/radar-timeline` | RainViewer radar frame timeline. |
| `GET` | `/api/v1/locations/search` | Alias of geocoding search. |

</details>

<details>
<summary><strong>Spring Boot API</strong> (events, archive, intelligence, control)</summary>

| Group | Endpoints |
| :--- | :--- |
| Health | `GET /api/v1/health`, `GET /api/v1/health/ready` |
| Events | `GET /api/v1/events`, `/events/summary`, `/events/{id}`, `/events/viewport`, `/categories` |
| Ingestion | `GET /api/v1/ingestion/sources`, `POST /api/v1/ingestion/sources/{sourceId}/trigger` |
| News | `GET /api/v1/news`, `/news/countries`, `/news/location` |
| Discovery | `GET/POST /api/v1/news/feed`, `GET /api/v1/news/feed/location`, `/news/feed/status`, `GET/POST /api/v1/news/personalized` |
| Weather | `GET /api/v1/weather/point`, `/air-quality`, `/ground-stations`, `/radar-timeline`, `/context` |
| Location | `GET /api/v1/locations/search`, `/locations/labels` |
| Intelligence | `GET /api/v1/intelligence/clusters`, `/clusters/{id}`, `/clusters/{id}/corroboration`, `/clusters/{id}/conflicts`, `/clusters/{id}/timeline`, `/breaking`, `/publishers/{idOrDomain}/reliability` |
| Archive | `GET /api/v1/archive/articles`, `/articles/{id}`, `/articles/syndication/{clusterId}`, `/events/{eventId}/articles`, `/stats`, `/geo/bounding-box`, `/geo/radius` |
| Geographic intelligence | `GET /api/v1/geographic-intelligence/coverage*`, `/categories*`, `/regions/{regionId}/*`, `/events/nearby`, `/events/cross-border`, `/trends` |
| Collection | `GET /api/v1/collection/status`, `/runs`, `/articles`, `POST /collection/trigger` |
| Processing | `GET /api/v1/processing/status`, `/runs`, `/articles`, `POST /processing/trigger` |
| Publishers | `GET /api/v1/publishers`, `/summary`, `/{id}`, `/{id}/sources`, `/{id}/health`; `POST /discover`, `/{id}/recheck`, `/{id}/disable` |

</details>

<details>
<summary><strong>Crawler operations API</strong> (port 8090)</summary>

| Method | Path | Purpose |
| :--- | :--- | :--- |
| `GET` | `/health` | Service and database health. |
| `GET` | `/status` | Runtime status, active crawls, publishers. |
| `GET` | `/runs` | Recent crawl run history. |
| `POST` | `/crawl` | Trigger an async crawl. |
| `POST` | `/pause` / `/resume` | Pause or resume crawling. |

</details>

---

## Testing and validation

Commands are run from each service directory. These are the actual project scripts — no hidden test runner.

```bash
# Frontend
cd apps/web
npm run lint        # next lint
npm test            # vitest run
npm run build       # next build (production build)

# Backend
cd services/api
./mvnw test         # JUnit 5 + MockMvc + Testcontainers
./mvnw package -DskipTests

# Crawler
cd services/crawler
pytest -q tests

# Infrastructure
docker compose --env-file .env.example config
```

Latest verification on this checkout (2026-12-07):

| Check | Result |
| :--- | :--- |
| Frontend ESLint | ✅ No warnings or errors |
| Frontend Vitest | ✅ 402 tests passed across 37 files |
| Frontend production build | ✅ Compiled successfully (verified in an isolated copy) |
| Backend `./mvnw test` | ✅ 465 tests, 0 failures/errors |
| Crawler `pytest` | ✅ 52 tests passed |
| `docker compose config` | ✅ Valid (using `.env.example`; the local `.env` must use `#` comments) |

Tests that require live provider credentials or a remotely hosted database are not part of the default suite. The backend integration tests use Testcontainers/PostGIS and run locally when Docker is available.

---

## Deployment

A typical deployment splits responsibilities:

```mermaid
flowchart LR
    Browser["Browser"] --> Vercel["Vercel<br/>Next.js UI + route handlers"]
    Vercel --> Neon[("Neon PostgreSQL + PostGIS")]
    Browser -->|same-origin proxy| Render["Render<br/>Spring Boot API container"]
    Render --> Neon
    GHA["GitHub Actions<br/>best-effort cron + external trigger"] --> Neon
    GHA --> Collector["Java collector"]
    GHA --> Crawler["Python Scrapy crawler"]
    Collector --> Neon
    Crawler --> Neon
```

- **Vercel** hosts the Next.js app. Configure `NEON_DATABASE_URL`, `BACKEND_API_URL` (optional; defaults to the Render API), and the optional provider keys in project settings.
- **Neon** is the managed PostgreSQL/PostGIS system of record. Use the pooled TLS connection string for serverless routes.
- **Render** hosts the Spring Boot API (`services/api/Dockerfile`), with `SPRING_PROFILES_ACTIVE=prod` and `EARTHPULSE_COLLECTION_MODE=NONE` (collection runs in Actions).
- **GitHub Actions** runs collection/processing; configure repository secrets for the database and providers.
- **Crawler** can run as the `services/crawler/Dockerfile` container or as the scheduled Action stage.

Step-by-step instructions, secrets, migrations, and rollback are in [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).

> No live deployment was performed while preparing this documentation. Deployment configuration here reflects the repository's code and templates, not a verified cloud state.

---

## GitHub Actions and scheduled workflows

### `.github/workflows/ci.yml`

Runs on pushes and pull requests to `main`:

- **Backend** — Java 21, `./mvnw clean test`, then package.
- **Frontend** — Node 20, `npm install`, `npm run lint`, `npm run test`, `npm run build`.
- **Infrastructure** — `docker compose config`.

### `.github/workflows/news-collector.yml`

Runs every 10 minutes (`*/10 * * * *`) and on manual dispatch:

1. Normalizes `SPRING_DATASOURCE_URL` / `DATABASE_URL` into safe JDBC and `postgresql://` forms and masks secrets.
2. Applies schema migrations and runs the Java **SCHEDULED** RSS/API collector.
3. Runs a bounded Scrapy crawl for permitted HTML publishers.
4. Drains pending articles into `processed_articles`.
5. Publishes a run summary with collection/processing counters and health alerts.

Required repository secrets include `SPRING_DATASOURCE_URL` (or `DATABASE_URL`), `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD`. See [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).

---

## Known limitations

- **No persistent shared cache.** News/weather/market caches are in-process; multiple instances or cold starts may duplicate provider requests. There is no Redis layer.
- **Serverless cold starts.** Next.js route handlers on free/serverless tiers can be slower on the first request.
- **Cesium initialisation cost.** The globe chunk is preloaded and tree-shaken where possible, but creating a `Cesium.Viewer` still takes roughly 0.5–1 s on modest hardware. A Viewer is intentionally not reused across routes.
- **Cold homepage carousel depends on the news API.** A last-good snapshot helps repeat/back navigation, but the first-ever visit still waits for hydration plus the feed request.
- **Publisher coverage is a curated subset.** News volume reflects the enabled publisher registry, not global reporting density.
- **Optional providers degrade to disabled.** OpenAQ, Nebula, TheNewsAPI, and Cesium Ion are feature-gated by keys; without them, related panels show honest unavailable states.
- **Provider terms are not guaranteed.** Free tiers, rate limits, and attribution requirements can change upstream.
- **No open-source license yet.** The repository is public for review, but reuse rights are not granted until a license is added.
- **Not production-certified.** No security audit, load test, or uptime SLA is claimed.

---

## Future improvements

- Add a shared cache/invalidation layer if multi-instance deployments justify it.
- Server-render or stream the first homepage stories to remove the cold-start feed wait.
- Add browser-level performance budgets and CI regression checks.
- Expand the publisher registry with a self-service policy/health onboarding flow.
- Add OpenAPI generation and contract tests for the Spring Boot API.
- Add a license and a documented governance model.
- Add real product screenshots and short demo captures.
- Improve accessibility audit coverage (keyboard, screen reader, reduced motion).

---

## Contributing

Contributions are welcome once a license is selected. Please read [`CONTRIBUTING.md`](CONTRIBUTING.md) for setup, branch/commit conventions, test expectations, and the project's data-integrity rules.

The most important rule: **never fabricate real-time data**. Tests must use clearly labelled fixtures or mocks, and production pipelines must preserve real timestamps and provenance.

---

## Security and responsible disclosure

- Do not commit secrets. `.env`, keys, tokens, and local databases are ignored by Git.
- Server-only credentials must never use the `NEXT_PUBLIC_*` prefix.
- Report vulnerabilities privately via GitHub's **Security → Report a vulnerability** flow on the repository. Do not open a public issue for an unpatched secret or exploit.
- The crawler enforces `robots.txt`, crawl delays, SSRF/private-network blocking, response-size limits, and honest user-agent identification.

Full policy and the pre-publish secret audit are in [`docs/SECURITY.md`](docs/SECURITY.md). The short disclosure policy is in [`SECURITY.md`](SECURITY.md).

---

## Credits and data attribution

EARTHPULSE is built on the work of public agencies, open-data projects, and open-source maintainers. Attribution is required for several providers:

- **USGS Earthquake Hazards Program** — earthquake feeds (public domain).
- **GDACS** (United Nations / European Commission) — disaster alerts.
- **NASA EONET** — natural event tracking (public domain).
- **NOAA SWPC and NOAA NWS** — space-weather and severe-weather alerts (public domain).
- **Open-Meteo** — weather, air quality, and geocoding. Free for non-commercial use; attribution required.
- **RainViewer** — precipitation radar tiles. Free for non-commercial use; attribution required.
- **OpenAQ** — ground-station air quality (optional key).
- **Gold-API**, **open.er-api.com**, **Nebula Metals**, **India Petroleum API**, and **France's open fuel dataset** — market data.
- **CesiumJS**, **Next.js**, **React**, **Spring Boot**, **PostGIS**, and **Scrapy** — the open-source foundations.
- **News publishers** — headlines, canonical URLs, timestamps, and short excerpts remain the property of their respective publishers. EARTHPULSE does not republish full article bodies.

Provider-specific terms, endpoints, and fallbacks are documented in [`docs/DATA_SOURCES.md`](docs/DATA_SOURCES.md).

---

## License

**No license has been selected for this repository yet.** The source is publicly visible for review and collaboration, but that does not grant permission to copy, modify, or redistribute it. If you intend to use EARTHPULSE beyond viewing and contributing, contact the repository owner to agree on a license first.

When a license is chosen, add a standard `LICENSE` file at the repository root and update this section.

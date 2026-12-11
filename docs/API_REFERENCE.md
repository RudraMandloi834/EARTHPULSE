# EARTHPULSE — API Reference

> Only endpoints that exist in the current code are documented. All paths are prefixed `/api/v1` unless stated otherwise. Authentication is **not implemented** on any application endpoint; protect administrative endpoints at the network/proxy layer before exposing them publicly.

## Conventions

### Base URLs

| Surface | Base | Notes |
| :--- | :--- | :--- |
| Next.js same-origin routes | `/api/v1` on the web origin | Primary for news, weather, location, market. |
| Spring Boot API | same-origin `/api/v1` proxied server-side to `BACKEND_API_URL` | Events, archive, intelligence, registry, control. |
| Crawler ops API | `http://127.0.0.1:8090` | Not versioned; internal operations only. |

### Response and error envelopes

- JSON over HTTPS.
- Spring Boot errors use:

```json
{
  "error": "Not Found",
  "message": "Resource not found",
  "status": 404,
  "timestamp": "2026-01-01T00:00:00Z",
  "path": "/api/v1/events/unknown",
  "validationErrors": { "field": "reason" }
}
```

- Next.js news routes return a safe database error envelope on failure and set `Cache-Control`. Provider routes return normalized DTOs with `status`, `attribution`, and timestamps.
- Timestamps are ISO-8601 UTC.

### Common limits

| Limit | Value |
| :--- | :--- |
| Feed page size | 1–100 (default 20) |
| Feed page | ≥ 0 |
| Weather coordinates | lat −90..90, lon −180..180 |
| Archive page size | 1–100 |
| Publisher page size | 1–100 |
| Collection batch | 1–50 |
| Collection duration | 5–300 s |
| Processing batch | bounded by service config |
| Geocoding count | default 10, max 50 (backend) |

---

## 1. Next.js same-origin routes (primary web data path)

These route handlers run in the Node.js runtime (`runtime = "nodejs"`).

### 1.1 News feed — `GET /api/v1/news/feed`

Returns the first-party archive feed.

| Query parameter | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `country` | string | — | Country name/code filter. |
| `region` | string | — | Region filter. |
| `city` | string | — | City filter. |
| `category` / `topic` | string | — | Canonical category. |
| `q` | string | — | Text search. |
| `timeRange` / `timespan` | string | `30d` | `1h`, `24h`, `48h`, `7d`, `30d`. |
| `sortBy` | string | `ranked` | `ranked` or `latest`. |
| `mode` | string | `top_stories` | Discovery mode. |
| `minCorroboration` | string | — | Minimum corroboration strength. |
| `breakingOnly` | boolean | — | Only breaking items. |
| `developingOnly` | boolean | — | Only developing items. |
| `personalized` | boolean | `false` | Apply personalization. |
| `interests`, `categories`, `countries`, `regions`, `cities` | comma list | — | Stateless preferences. |
| `deduplicate` | boolean | `true` | Collapse syndicated duplicates. |
| `lat`, `lon` | number | — | Spatial relevance hint. |
| `page` | int | `0` | Page index. |
| `size` | int | `20` | Page size (1–100). |

**Response** (`FirstPartyFeedResponse`):

```json
{
  "status": "OK",
  "sourceAttribution": "EARTHPULSE First-Party News Collection & Intelligence Archive",
  "mode": "top_stories",
  "sortBy": "ranked",
  "timeRange": "10h",
  "personalizationApplied": false,
  "chronologicalOrderPreserved": false,
  "page": 0,
  "size": 20,
  "totalElements": 42,
  "totalPages": 3,
  "isFirst": true,
  "isLast": false,
  "deduplicatedCount": 4,
  "items": [ /* PersonalizedArticleDto */ ],
  "collectionStatus": { /* freshness/collection telemetry */ },
  "validationWarnings": [],
  "factualIntegrityNotice": "…",
  "generatedAt": "2026-01-01T00:00:00Z"
}
```

**Cache** — `Cache-Control: public, max-age=0, s-maxage=15, must-revalidate` (project implementation). Source header `X-EarthPulse-News-Source: vercel-neon-direct`.

### 1.2 News feed — `POST /api/v1/news/feed`

Same response as GET, with a JSON body (`PersonalizedDiscoveryRequest`). Missing/invalid JSON is treated as `{}`; `timeRange` defaults to `30d`. Useful for long preference lists without URL limits.

### 1.3 Location news — `GET /api/v1/news/feed/location`

| Query parameter | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `city` / `location` | string | — | City name. |
| `region` | string | — | Region/state. |
| `country` | string | — | Country name. |
| `countryCode` | string | — | ISO code. |
| `lat`, `lon` | number | — | Coordinates for radius search. |
| `radiusKm` | number | — | PostGIS radius. |
| `timeRange` / `timespan` | string | `48h` | Publish window. |
| `topic` / `category` | string | — | Category filter. |
| `interests` | comma list | — | Personalization. |
| `personalized` | boolean | `false` | Enable personalization. |
| `refresh` | `1` | — | Manual refresh hint. |
| `page` | int | `0` | Page. |
| `size` / `limit` | int | `30` | 1–100. |

**Response** — `FirstPartyFeedResponse`, ranked local → regional → national.

### 1.4 Feed status — `GET /api/v1/news/feed/status`

Returns collection/processing freshness telemetry. Query: `strict=1` returns HTTP `503` when the alert state is `CRITICAL`.

**Response** — `FirstPartyCollectionStatusDto` (publisher counts, collected/processed/pending/failed totals, last successful collection/processing, latest publication time, `dataFreshness`, run status, alerts).

**Headers** — `X-EarthPulse-Cache: HIT|MISS`, `X-EarthPulse-Queries`, `X-EarthPulse-Health-Alert`.

### 1.5 Personalized discovery — `GET|POST /api/v1/news/personalized`

Stateless personalization. Preferences are supplied per request and never stored server-side.

- GET accepts the same comma-list preference params as the feed.
- POST accepts `PersonalizedDiscoveryRequest`.
- Response adds `activePreferencesSummary`.
- **Cache** — `private, no-store, max-age=0`.

### 1.6 Countries — `GET /api/v1/news/countries`

Static registered country list (`REGISTERED_COUNTRIES`, 24 entries with subject tokens).

- **Cache** — `public, max-age=3600, s-maxage=86400, stale-while-revalidate=86400`.

### 1.7 Market Pulse — `GET /api/v1/market/pulse`

| Query parameter | Type | Description |
| :--- | :--- | :--- |
| `country` | string | Country code/name (10 supported). |
| `city` | string | City for India retail/fuel. |
| `refresh` | `1` | Manual refresh; subject to provider TTL/cooldowns. |

**Response** (`MarketPulseResponseDto`) — `status` (`OK`/`PARTIAL`/`UNAVAILABLE`), selected country/currency, FX rate/time, spot time, fuel support, supported countries/cities, `gold24k`, `gold22k`, `silver`, `retailGold24k`, `retailGold22k`, `petrol`, `diesel`, freshness labels, attribution links. Each price item includes `scope` (`CITY`/`NATIONAL_REFERENCE`/`RETAIL_REFERENCE`/`UNAVAILABLE`), `updatedAt`, optional `dataDate` (publication date), optional `changeDate` (last actual revision), `freshnessLabel`, `statusBadge` (`LIVE`/`CACHED`/`LATEST_PUBLISHED`/`STALE`/`UNAVAILABLE`), and `providerName`.

When no `city` is supplied for India, `selectedCity` falls back to `defaultCity` (Delhi) with `selectedCityIsDefault: true`; a supplied city is used as requested. Gold/silver `change`/`changePercent` are `null` (no historical series is mixed across benchmarks/currencies/units); the only percentage changes are fuel `last_change` values validated against the same city's current PPAC-sourced price, with `changeDate` giving the revision date. `LIVE` requires a recent, verifiable provider timestamp. A missing/stale provider timestamp yields `LATEST_PUBLISHED`/`STALE`; frontend polling (30 s) never upgrades freshness. Nebula retail requests always include `level=retail`; benchmark-only responses are reported as `RETAIL_REFERENCE` with `city: null`, never as city retail. India fuel is PPAC-sourced through a third-party keyless API and covers only Delhi, Mumbai, Chennai and Kolkata; other cities return `UNAVAILABLE` rather than a Delhi fallback.

**Headers** — `Cache-Control`, `X-EarthPulse-Market-Status`.

### 1.8 Weather point — `GET /api/v1/weather/point`

Query: `lat`, `lon` (required). Returns current conditions, hourly/daily forecast, timezone, elevation, provider attribution, and `dataClassification`.

### 1.9 Air quality — `GET /api/v1/weather/air-quality`

Query: `lat`, `lon`. Returns PM2.5/PM10, gases, European/US AQI, category, disclaimer, attribution.

### 1.10 Location context — `GET /api/v1/weather/context`

Query: `lat`, `lon`. Combines weather, air quality, and location context in one response (`LocationEnvironmentalIntelligenceResponse`).

### 1.11 Geocoding — `GET /api/v1/weather/geocode`

Query: `q` (required), `count` (default 10). Returns `LocationSearchResponse` with `results[]`, attribution, `cached`.

### 1.12 Ground stations — `GET /api/v1/weather/ground-stations`

Query: `lat`, `lon`, `radiusKm` (default 25). Returns `GroundStationObservationResponse`; without `OPENAQ_API_KEY` it returns `status: "DISABLED_NO_API_KEY"` and an empty station list.

### 1.13 Radar timeline — `GET /api/v1/weather/radar-timeline`

No parameters. Returns RainViewer host, latest frame, tile template, past/nowcast frames, attribution.

### 1.14 Location search alias — `GET /api/v1/locations/search`

Alias of `/api/v1/weather/geocode` (`q`, `count`).

---

## 2. Spring Boot API

Base: same-origin `/api/v1` (proxied server-side to `BACKEND_API_URL`, local default `http://127.0.0.1:8080/api/v1`).

### 2.1 Health

| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/health` | Service identity, status, version, environment, timestamp. |
| `GET` | `/health/ready` | Readiness probe (used by the container health check). |

Actuator is exposed separately at `/actuator/health`, `/actuator/info`, `/actuator/metrics`.

### 2.2 Events

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/events` | `category`, `severity`, `sourceId`, `isSimulatedDemo`, `from`, `to`, `page` (default 0), `size` (default 20). |
| `GET` | `/events/summary` | — |
| `GET` | `/events/{id}` | Path id. |
| `GET` | `/events/viewport` | `west`, `south`, `east`, `north` (required), `zoom`, `limit`, `category`. |
| `GET` | `/categories` | — |

`EventResponse` includes `id`, `title`, `summary`, `category`, `severity`, `veracity`, coordinates/altitude, `eventTime`, `publishedAt`, `retrievedAt`, `sourceName`, `sourceUrl`, `isSimulatedDemo`, `eventType`, `lifecycleStatus`, `validFrom`, `validUntil`, `scheduledTime`, `rawSeverity`, `measurementValue`, `measurementUnit`.

### 2.3 Ingestion

| Method | Path | Description |
| :--- | :--- | :--- |
| `GET` | `/ingestion/sources` | Source health/metrics list. |
| `POST` | `/ingestion/sources/{sourceId}/trigger` | Trigger one source ingestion. |

### 2.4 News (legacy/secondary)

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/news` | `country`, `region` (default `global`), `topic` (default `ALL`), `q`, `timespan` (default `24h`), `interests`, `personalized` (default false), `sortBy` (default `ranked`), `limit` (default 30). |
| `GET` | `/news/countries` | — |
| `GET` | `/news/location` | `city` (required), `region`, `country`, `countryCode`, `timespan` (default `48h`), `interests`, `personalized`, `limit`, `lat`, `lon`. |

### 2.5 Discovery (first-party feed)

Mirrors the Next.js feed surface against the Spring service:

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/news/feed` | `country`, `region`, `city`, `category`, `topic`, `q`, `timeRange`/`timespan`, `sortBy` (default `ranked`), `mode` (default `top_stories`), `minCorroboration`, `breakingOnly`, `developingOnly`, `personalized` (default false), comma lists, `deduplicate` (default true), `lat`, `lon`, `page`, `size`. |
| `POST` | `/news/feed` | `PersonalizedDiscoveryRequest` body. |
| `GET` | `/news/feed/location` | `city`/`location`, `region`, `country`, `countryCode`, `lat`, `lon`, `radiusKm`, `timeRange`, `topic`, `interests`, `personalized`, `page`, `size`. |
| `GET` | `/news/feed/status` | — |
| `GET` | `/news/personalized` | Same params; `personalized` defaults true. |
| `POST` | `/news/personalized` | `PersonalizedDiscoveryRequest` body. |

### 2.6 Weather

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/weather/point` | `lat`, `lon`. |
| `GET` | `/weather/air-quality` | `lat`, `lon`. |
| `GET` | `/weather/ground-stations` | `lat`, `lon`, `radiusKm` (default 25). |
| `GET` | `/weather/radar-timeline` | — |
| `GET` | `/weather/context` | `lat`, `lon`. |

### 2.7 Location

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/locations/search` | `q` (required), `count` (default 10, max 50). |
| `GET` | `/locations/labels` | `level` (A–E, default A), `west`, `south`, `east`, `north`, `limit` (default 50). |

### 2.8 Intelligence

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/intelligence/clusters` | `status`, `category`, `timespan` (default `48h`), `minImpact`, `isBreaking`, `minCorroboration`, `interests`, `personalized`, `page`, `size`. |
| `GET` | `/intelligence/clusters/{id}` | — |
| `GET` | `/intelligence/clusters/{id}/corroboration` | — |
| `GET` | `/intelligence/clusters/{id}/conflicts` | — |
| `GET` | `/intelligence/clusters/{id}/timeline` | — |
| `GET` | `/intelligence/breaking` | `timespan` (default `24h`), `minVelocity`, `page`, `size`. |
| `GET` | `/intelligence/publishers/{idOrDomain}/reliability` | — |

### 2.9 Archive

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/archive/articles` | `scope`, `country`, `countryCode`, `stateProvince`, `city`, `category`, `publisherId`, `publisherDomain`, `keyword`, `timePreset`, `fromPublishedAt`, `toPublishedAt`, `fromCollectedAt`, `toCollectedAt`, `processingStatus`, `syndicated`, `minLat`, `minLon`, `maxLat`, `maxLon`, `centerLat`, `centerLon`, `radiusKm`, `page`, `size`, `sortBy`, `sortDirection`. |
| `GET` | `/archive/articles/{id}` | — |
| `GET` | `/archive/articles/syndication/{clusterId}` | — |
| `GET` | `/archive/events/{eventId}/articles` | `radiusKm`, `timeWindowHours`. |
| `GET` | `/archive/stats` | — |
| `GET` | `/archive/geo/bounding-box` | Bounding-box params. |
| `GET` | `/archive/geo/radius` | Radius params. |

### 2.10 Geographic intelligence

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/geographic-intelligence/coverage` | — |
| `GET` | `/geographic-intelligence/coverage/countries` | — |
| `GET` | `/geographic-intelligence/coverage/regions` | `countryCode`. |
| `GET` | `/geographic-intelligence/coverage/cities` | `countryCode`, `stateProvince`. |
| `GET` | `/geographic-intelligence/categories` | — |
| `GET` | `/geographic-intelligence/categories/{categoryId}/coverage` | — |
| `GET` | `/geographic-intelligence/regions/{regionId}/intelligence` | — |
| `GET` | `/geographic-intelligence/regions/{regionId}/events` | `category`, `limit` (1–100). |
| `GET` | `/geographic-intelligence/regions/{regionId}/trends` | `category`, `timeRange` (default `7d`), `from`, `to`. |
| `GET` | `/geographic-intelligence/events/nearby` | `lat`, `lon`, `radiusKm` (1–1000, default 50), `limit` (1–100). |
| `GET` | `/geographic-intelligence/events/cross-border` | Supported by controller. |
| `GET` | `/geographic-intelligence/trends` | Supported by controller. |

### 2.11 Collection control

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/collection/status` | Returns execution mode, worker running, due sources, concurrency, lease duration, latest run. |
| `GET` | `/collection/runs` | `page` (default 0), `size` (1–100, default 10). |
| `POST` | `/collection/trigger` | `batchSize` (1–50), `maxDurationSeconds` (5–300), `async` (default true). Async returns `202 ACCEPTED`. |
| `GET` | `/collection/articles` | `page`, `size`, `publisherId`, `sourceId`. |

### 2.12 Processing control

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/processing/status` | `mode`, `pipelineVersion`, totals, pending/failed/review-required/syndicated, latest run. |
| `GET` | `/processing/runs` | `limit` (default 20). |
| `POST` | `/processing/trigger` | `batchSize`, `maxDurationSeconds`, `async` (default false). |
| `GET` | `/processing/articles` | `category`, `countryCode`, `city`, `scope`, `syndicated`, `search`, `page`, `size`. |

### 2.13 Publisher registry

| Method | Path | Parameters |
| :--- | :--- | :--- |
| `GET` | `/publishers` | `country`, `countryCode`, `region`, `publisherType`, `eligibility`, `health`, `active`, `category`, `q`, `page`, `size` (1–100), `sortBy`, `sortDir`. |
| `GET` | `/publishers/summary` | — |
| `GET` | `/publishers/{id}` | — |
| `GET` | `/publishers/{id}/sources` | — |
| `GET` | `/publishers/{id}/health` | — |
| `POST` | `/publishers/discover` | `DiscoverPublisherRequest` body. |
| `POST` | `/publishers/{id}/recheck` | — |
| `POST` | `/publishers/{id}/disable` | — |

> Collection, processing, publisher discovery, recheck, and disable endpoints mutate state. They have no built-in authentication and must not be publicly exposed without a proxy/authorization layer.

---

## 3. Crawler operations API (port 8090)

Internal-only, not under `/api/v1`.

| Method | Path | Body / params | Purpose |
| :--- | :--- | :--- | :--- |
| `GET` | `/health` | — | Service + PostgreSQL health. |
| `GET` | `/status` | — | Runtime status, active crawls, configured publishers. |
| `GET` | `/runs` | — | Recent crawl runs. |
| `POST` | `/crawl` | `{"publisher": "thehindu.com", "max_articles": 10}` | Trigger async crawl. |
| `POST` | `/pause` | — | Pause automated crawling. |
| `POST` | `/resume` | — | Resume automated crawling. |

The crawler supports an optional API key (`EARTHPULSE_CRAWLER_API_KEY`) for triggering crawls; configure it if the port is reachable beyond localhost.

---

## 4. Caching headers at a glance

| Endpoint group | Typical `Cache-Control` |
| :--- | :--- |
| Public feed | `public, max-age=0, s-maxage=15, must-revalidate` |
| Feed status | `public, max-age=0, s-maxage=10, must-revalidate` |
| Personalized | `private, no-store, max-age=0` |
| Countries | `public, max-age=3600, s-maxage=86400, stale-while-revalidate=86400` |
| Weather/market | Provider-appropriate, set by the route helper/service |
| Spring Boot events/archive | Typically no explicit public cache; treat as dynamic |

---

## 5. Things this API does **not** do

- No OAuth/JWT/API-key auth on application endpoints.
- No GraphQL.
- No WebSocket/SSE streaming endpoint in the current code.
- No write API for user accounts or preferences (preferences stay client-side).
- No endpoint returns synthetic fallback articles/prices when a provider is down.

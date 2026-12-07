# EARTHPULSE Architecture History (Phase Log)

> **Historical document.** This file preserves the detailed, phase-by-phase architecture notes written while EARTHPULSE was being built (Phases 0–14). It is useful as an engineering changelog, but it is **not** the current canonical overview.
>
> For the current, implementation-verified architecture see [`ARCHITECTURE.md`](ARCHITECTURE.md). For system behaviour see [`SYSTEM_DESIGN.md`](SYSTEM_DESIGN.md).

## 1. Executive Summary & Vision

**EARTHPULSE** is a premium, globe-first planetary intelligence and Earth exploration platform. Unlike traditional news websites, content aggregators, or flat map portals, EARTHPULSE presents global events across natural disasters, news, space exploration, aviation, finance, and transport disruptions contextualized geographically and temporally over a high-fidelity 3D Earth.

---

## 2. Core Architectural Principles

1. **Globe-First User Experience**:
   Geographic context is primary, not decorative. Users inspect events where they happen on Earth, navigating through time and space.
2. **Modular Monolith Backend**:
   A single, cohesive Spring Boot service organized by distinct, decoupled domain modules. We deliberately avoid premature microservice complexity while maintaining clean domain boundaries that can be split later if scale demands.
3. **Frontend/Backend Contract Separation**:
   Strict separation between the client presentation layer (`apps/web`) and the core intelligence service (`services/api`). Interaction occurs exclusively through documented, versioned REST/JSON APIs and WebSocket/SSE streams.
4. **Veracity & Provenance Clarity**:
   Clear distinction between *confirmed information*, *reported information*, and *unverified information*. Every data point maintains an audit trail back to identifiable sources.
5. **No Synthetic Ground Truth**:
   The platform never hallucinates or fabricates real-time events. Data pipelines ingest from authoritative providers and preserve real timestamps.

---

## 3. High-Level System Architecture

```mermaid
flowchart TD
    subgraph ClientLayer ["Client Layer (apps/web)"]
        UI["Next.js App Router (React 18 + TS)"]
        Viewport["3D Globe Viewport (CesiumJS / WebGL)"]
        State["Client State & Time Scrubber"]
    end

    subgraph APILayer ["Backend Layer (services/api)"]
        Gateway["Spring Web REST Controllers (/api/v1/*)"]
        Actuator["Spring Boot Actuator (/actuator/*)"]
        DomainIngest["Ingestion & Normalization Domain"]
        DomainEvents["Geographic Events Domain"]
        DomainSources["Source Verification Domain"]
    end

    subgraph DataLayer ["Data & Storage Layer"]
        Postgres["PostgreSQL 16"]
        PostGIS["PostGIS 3.4 (Geospatial WGS84)"]
    end

    subgraph ExternalSources ["External Providers (Future Phases)"]
        NewsAPI["USGS / NASA / Copernicus / OpenSky"]
    end

    UI -->|REST JSON / SSE| Gateway
    Viewport -.->|Vector Tiles / GeoJSON| Gateway
    Gateway --> DomainEvents
    Gateway --> DomainSources
    DomainIngest --> DomainEvents
    DomainEvents --> Postgres
    DomainEvents --> PostGIS
    ExternalSources -.-> DomainIngest
```

---

## 4. Frontend Architecture (`apps/web`)

### Technology Stack
- **Framework**: Next.js (App Router)
- **Language**: TypeScript (Strict configuration)
- **Styling**: Tailwind CSS configured with the **Midnight Orbit** design token system
- **Icons**: Lucide React
- **Geospatial Engine** (Phase 1): CesiumJS / WebGL with customized atmospheric shaders

### Directory Layout
```
apps/web/
├── src/
│   ├── app/                 # Next.js App Router routes & layouts
│   ├── components/
│   │   ├── layout/          # Navigation, headers, overlays, panels
│   │   ├── globe/           # Globe viewport, camera controllers, shaders
│   │   └── ui/              # Reusable Midnight Orbit UI atoms (buttons, badges, cards)
│   ├── features/            # Feature-centric modules (events, filters, timeline)
│   ├── lib/                 # Shared utilities, math, API clients
│   └── styles/              # Global Tailwind styles and CSS variables
├── public/                  # Static assets and textures
└── package.json
```

### Rendering & Performance Strategy
- Server-side rendering (SSR) for initial static shells, metadata, and crawlable layouts.
- Client-side rendering (CSR) strictly isolated to the interactive 3D Globe canvas, time scrubber, and dynamic telemetry overlays.
- Minimal bundle overhead; heavy geospatial assets are loaded asynchronously.

---

## 5. Backend Architecture (`services/api`)

### Technology Stack
- **Runtime**: Java 21 LTS
- **Framework**: Spring Boot 3.3.x
- **Build Tool**: Apache Maven with Maven Wrapper (`mvnw`)
- **Operations**: Spring Boot Actuator for health, metrics, and readiness checks
- **Database Driver / Geospatial**: Hibernate Spatial with PostGIS dialect (introduced in Phase 2)

### Modular Monolith Domain Structure
```
services/api/src/main/java/com/earthpulse/api/
├── health/                  # Health probes & system metadata
├── config/                  # Global Web, CORS, spatial, and security configuration
├── common/                  # Structured error envelopes & GlobalExceptionHandler
├── events/                  # Core spatial event models, DTOs, and spatial viewport queries
├── ingestion/               # Real-world data adapters (USGS, GDACS), scheduler & deduplication
└── seeding/                 # Idempotent development demo fixture seeder
```

### Health & Observability Strategy
- `/api/v1/health`: Lightweight application health endpoint returning service identity, version, timestamp, and environment.
- `/actuator/health`: Operational health check endpoint for container orchestrators and Kubernetes liveness/readiness probes.
- `/actuator/metrics`: Telemetry for latency, memory, and HTTP metrics.
- `/api/v1/ingestion/sources`: Operational health and metrics per ingestion source (last attempt, last success, status, records count, consecutive failures).

---

## 6. Geospatial & Database Strategy

### PostgreSQL 16 + PostGIS 3.4
- Geospatial coordinates are standardized on **WGS84 (SRID 4326)** coordinates (`Point(longitude, latitude)`).
- Spatial indexing using **R-Tree GiST indexes** enables rapid bounding-box and range-based geospatial queries across millions of historical and real-time events.
- PostGIS functions (`ST_DWithin`, `ST_MakeEnvelope`, `ST_AsGeoJSON`) provide high-speed clusterization and viewport clipping before payloads reach the frontend.

### Globe Integration Strategy
- **Phase 0**: Architectural foundation and viewport placeholders.
- **Phase 1**: CesiumJS runtime initialized with realistic ellipsoid rendering, restrained cyan atmospheric rim lighting, and smooth camera inertia.
- **Phase 2+**: Streaming GeoJSON / MVT (Mapbox Vector Tiles) served from the PostGIS backend and rendered as interactive 3D billboard markers and event clusters.

---

## 7. Security & Configuration Guardrails

- **Secret Zero Principle**: No real credentials in source control. All configuration flows via environment variables.
- **CORS Isolation**: The backend restricts allowed origins explicitly via configurable environment properties.
- **Frontend Boundary**: Private backend secrets, database passwords, and data ingestion keys are never exposed under `NEXT_PUBLIC_*` prefixes.
- **Network Isolation**: In local Docker Compose environments, the PostgreSQL database is bound strictly to `127.0.0.1`.

---

## 8. Live Intelligence & Presentation Architecture (Phase 4)

### Authentic Situation Telemetry Engine
- `GET /api/v1/events/summary` derives metrics directly from PostgreSQL/PostGIS:
  - 24-hour earthquake count (M2.5+ seismic events)
  - Active multi-hazard count (cyclones, floods, wildfires from GDACS)
  - Severity distribution (`CRITICAL`, `HIGH`, `MEDIUM`, `LOW`)
  - Earliest and latest temporal bounds
- When remote connectivity is lost, the client deterministically computes matching telemetry over local fixtures (`computeFallbackSummary`), preserving UX integrity without hallucinating data.

### Multi-Dimensional Filter & Debounce Engine
- Client and backend support multi-dimensional slicing:
  - Text search (title, summary, source)
  - Category (`disaster`, `weather`, `space`, `transport`, `security`)
  - Severity (`critical`, `high`, `medium`, `low`)
  - Time Range (`24h`, `7d`, `30d`, `all`)
  - Provenance (`real-world` vs `simulated`)
  - Source feed (`usgs-earthquakes`, `gdacs-disasters`, `demo`)
- Requests utilize `AbortController` cancellation to eliminate race conditions during rapid user input.

### CesiumJS Marker Visualization & LOD Decluttering
- **Offscreen Canvas Marker Generation**: Base64 radar icons generated dynamically and memoized in `pinCache`.
- **Veracity Distinctions**: Authentic real-world events render as solid concentric radar pips; simulated demo fixtures render with dashed advisory borders.
- **Severity Signaling**: Critical events render vivid pulsing coral red (`#FF5263`); high priority events render warning amber (`#FFB454`); standard events render pulse cyan (`#35D8FF`).
- **Orbital Altitude Decluttering**: Minor events are culled beyond 22,000 km altitude via `Cesium.DistanceDisplayCondition`, preventing visual clutter while keeping critical alerts visible globally.
- **Selection State**: Focused events display a distinct elevated reticle ring (`#35D8FF`) with camera quadratic easing.

### Multi-Timestamp Provenance Lifecycle
The platform displays three distinct timestamps for each intelligence record:
1. `eventTime`: When the physical phenomenon or incident occurred.
2. `publishedAt`: When the primary authoritative source released or updated the bulletin.
3. `retrievedAt`: When EARTHPULSE ingested and verified the record.

---

## 9. Global Intelligence Expansion & Multi-Domain Ingestion (Phase 5)

### Extended Event Intelligence Model
The event domain model was extended in Phase 5 via forward-only Flyway migration `V3__extend_event_model_for_global_intelligence.sql` to represent multi-domain intelligence without crude approximations:
- `event_type` (`VARCHAR(64)`): Granular classification within categories (e.g. `earthquake`, `tropical_cyclone`, `wildfire`, `geomagnetic_storm`, `flash_flood`).
- `lifecycle_status` (`VARCHAR(32)`): Tracks the operational state (`ACTIVE`, `EXPECTED`, `CLOSED`, `ARCHIVED`).
- `valid_from` & `valid_until` (`TIMESTAMPTZ`): Time-bounded alert windows representing the validity interval of meteorological warnings and space-weather advisories.
- `scheduled_time` (`TIMESTAMPTZ`): Explicit scheduling for future space launches or planned transport closures.
- `raw_severity` (`VARCHAR(64)`): The authoritative upstream severity classification (e.g., `G3 - Strong`, `Red Alert`, `Warning`, `Watch`).
- `measurement_value` (`DOUBLE PRECISION`) & `measurement_unit` (`VARCHAR(32)`): Standardized physical measurements such as magnitude (`M`), wind speed (`kts`), burned area (`acres`), and depth (`km`).

### Authoritative Feed Ingestion Matrix
EARTHPULSE integrates five authoritative external data sources with zero synthetic fake data:
1. **USGS Earthquake Hazards Program** (`usgs-earthquakes`): Real-time seismic telemetry, focal depths, and review statuses.
2. **GDACS UN/EU Disaster Alerts** (`gdacs-disasters`): Multi-hazard disaster alerts covering earthquakes, cyclones, floods, volcanoes, and droughts.
3. **NASA Earth Observatory Natural Event Tracker** (`nasa-eonet`): Global open natural events across wildfires, severe storms, and volcanoes with physical magnitude tracking.
4. **NOAA Space Weather Prediction Center** (`noaa-swpc`): Space weather alerts for geomagnetic storms (`G1-G5`), solar radiation storms (`S1-S5`), and radio blackouts (`R1-R5`) mapped to ionospheric altitudes (400 km).
5. **NOAA National Weather Service Alerts** (`noaa-nws`): Active severe weather warnings (tornadoes, flash floods, hurricanes) with polygon centroid calculations and time-bounded validity windows.

---

## 10. Weather & Environmental Intelligence Architecture (Phase 6)

### Multi-Source Atmospheric & Environmental Architecture
Phase 6 adds an authoritative, dynamic meteorological and environmental layer operating across four distinct domains:
1. **Open-Meteo Global Weather Forecast**: High-resolution numerical weather prediction (ECMWF, GFS, ICON) providing real-time surface temperature, apparent temperature, relative humidity, wind speed and direction, precipitation amount, cloud cover, and WMO condition codes. Open-Meteo is the permanent primary weather provider.
2. **Open-Meteo Air Quality (Copernicus CAMS)**: Global atmospheric chemical transport simulation estimates providing PM2.5, PM10, European AQI, US AQI, CO, NO₂, SO₂, and Ozone concentrations with prominent non-ground-station disclaimers.
3. **OpenAQ Physical Ground-Monitoring Network**: Direct physical sensor readings from terrestrial air-monitoring stations. Isolated behind optional `OPENAQ_API_KEY`; explicitly reports `DISABLED_NO_API_KEY` without generating synthetic data when credentials are absent.
4. **RainViewer Precipitation Radar Reflectivity**: Real-time Doppler precipitation radar timeline providing XYZ Web Mercator imagery tiles rendered directly onto the CesiumJS 3D globe as an atmospheric overlay layer (`Cesium.UrlTemplateImageryProvider`, 0.65 opacity).

### Resilient Contextual Intelligence
The combined endpoint `GET /api/v1/weather/context?lat={lat}&lon={lon}` queries all active providers concurrently with isolated error boundaries. Failure or credential absence from OpenAQ never prevents Open-Meteo weather and air quality from being returned.

### Coordinate Bounded In-Memory Caching (LRU + TTL)
- **Hard Capacity Ceiling**: Strictly limited to 1,000 entries per cache domain using synchronized access-order `LinkedHashMap` eviction.
- **Coordinate Binning (0.01° Resolution)**: Cache keys are formatted as `%.2f:%.2f` latitude/longitude. At the equator, 0.01° represents ~1.11 km. Because global NWP forecast models operate on grid resolutions of 9 km to 25 km, binning at 0.01° yields exact meteorological fidelity while deduplicating clicks in the same metropolitan area and protecting public APIs from excessive repeated queries.
- **Expiration TTLs**: Weather (15 min), Air Quality (30 min), Radar timeline (5 min).

---

## 11. News Intelligence & Map Layer Refinements (Phase 11 & Phase 12A)

### GDELT DOC 2.0 News Architecture & Upstream Circuit Breaker
EARTHPULSE integrates the authoritative GDELT DOC 2.0 API for automated open-source media monitoring across Global and India regions.
- **Strict Query Format**: Cleaned queries using `sourcecountry:IN` for India and `world` for default global news, preventing parser syntax errors.
- **Rate-Limit Circuit Breaker**: Upstream GDELT enforces a strict policy of 1 request per 5 seconds per client IP. The client implements an automated 30-second backoff circuit breaker when encountering HTTP 429 or plain-text cooldown notices.
- **Negative & Degraded Caching**: Negative rate-limited responses are cached for 30 seconds to suppress frontend request storms. When rate limits occur, existing valid cache entries serve as degraded fallbacks; otherwise, truthful cooldown informational states are presented to the user.
- **Zero Hallucination Policy**: News articles never receive synthetic coordinates or fabricated articles. Unpositioned reporting remains in the news intelligence stream without false placement on the 3D globe.

### Frontend Layer & Navigation Streamlining (Phase 12A)
- **Precipitation Radar Retirement**: Removed the unstable RainViewer radar overlay layer and HUD controls from the Cesium globe, resolving repeated "Zoom Level Not Supported" tile errors while preserving wind vector flow rendering.
- **Ground Station Streamlining**: Cleaned up unconfigured OpenAQ ground station UI, focusing environmental reporting on high-veracity Open-Meteo and Copernicus CAMS atmospheric composition models with explicit disclaimers.
- **Globe Point Cleanup**: Removed decorative blue/cyan point primitives (`cityPointsRef` and origin beacon points), preserving clean typography city labels (`cityLabelsRef`) and real event markers.
- **Unified Navigation**: Replaced separate Weather, Events, and News buttons in the header with a single high-contrast `Global News` trigger, keeping the header clean and accessible.

---

## 12. Global Geographic Search & Location Foundation (Phase 12B)

### Unified Multi-Hierarchy Geocoding Architecture
Phase 12B extends the geographic search foundation to support full administrative and population hierarchies worldwide:
- **Comprehensive Locality Types**: Accurately classifies and displays `country`, `region`, `city`, `town`, and `settlement` using GeoNames feature codes (`PCL*`, `ADM*`/`TERR`, `PPLC`/`PPLA*`, `PPL`, `PPLL`/`PPLW`/`PPLQ`).
- **Administrative Disambiguation**: Resolves duplicate place names (e.g. Springfield in Missouri vs Massachusetts vs Illinois vs Ohio) by retaining distinct administrative regions (`admin1`, `admin2`, `country`) and spatial coordinates.
- **Diacritics & International Search**: Full Unicode and diacritic support (e.g., São Paulo, München, Bogotá, 東京都) across both backend and frontend layers.
- **Multi-Part Query Heuristic**: Fallback parser handles queries with administrative hierarchy (e.g. "Pune, Maharashtra, India") by searching the primary place name and re-ranking by administrative subdivisions and country.

### Resilient Backend Proxy & Bounded Caching
- **Endpoint**: `GET /api/v1/locations/search?q={query}&count={count}` backed by Spring WebClient with 5-second timeouts and WGS84 boundary validation (-90 to 90 lat, -180 to 180 lon).
- **LRU Cache with TTL**: In-memory synchronized LRU cache (`LocationCacheService`) with a hard ceiling of 1,000 entries and a 60-minute TTL. Empty search responses are explicitly bypassed to avoid cache pollution.
- **Direct Fallback**: Frontend `geocodingService.ts` queries the backend API first, falling back to direct Open-Meteo Geocoding API if the backend proxy is unavailable.
- **Compact Metrics & Badges**: Population figures are formatted compactly (`12.7M`, `114k`) with distinct visual hierarchy badges, debounced user input (300ms), and in-flight request cancellation protection (`AbortController`).

---

## 13. Adaptive Geographic Labels & Progressive Settlement Discovery (Phase 12C)

### Progressive 5-Tier Zoom Hierarchy (Levels A to E)
Phase 12C introduces progressive level-of-detail label discovery synchronized with camera altitude:
1. **Level A (Global Orbit > 9,000 km)**: Sparse presentation of major country names (`PCLI`) and global megacities (`PPLC`/`PPLA`, tier 1). Enforces high angular separation (6.0°) to preserve clean orbital legibility.
2. **Level B (Continental 4,000 – 9,000 km)**: Reveals secondary countries, national capitals, and major regional metropolises (3.5° separation).
3. **Level C (Regional 1,200 – 4,000 km)**: Reveals major administrative states, provinces (`ADM1`), regional capitals (e.g., Pune, Itanagar), and secondary commercial centers (1.5° separation).
4. **Level D (Metropolitan 350 – 1,200 km)**: Reveals verified towns (`PPL`) and district centers (e.g., Ziro, Cambridge, Springfield) centered on visible extent.
5. **Level E (Close-Up <= 350 km)**: Reveals verified local settlements and hamlets (`PPLL`, e.g., Old Ziro, Hong Village, Hallstatt).

### Pure Deterministic Policy (`adaptiveLabelPolicy.ts`)
- **Hysteresis Stabilization**: 150 km buffer band around transition thresholds eliminates visual fluttering during camera micro-movements.
- **Dynamic Viewport Budgeting**: Scales label targets from mobile screens (375x667) up to 4K displays proportionally to viewport area, preventing mobile crowding while maintaining desktop richness.
- **Spatial Collision Suppression**: Pairwise angular distance filtering suppresses lower-scoring candidates within level-specific radii.
- **Selected Location Inviolability**: User-selected locations receive top priority score (`1,000,000`) and are rendered in Ice Cyan (`#75D8E8`), remaining visible across all camera altitudes even if absent from base catalogs.

### High-Performance In-Scene Cesium Architecture
- **Zero React Re-Renders**: Label calculation and synchronization operate entirely inside Cesium's camera event lifecycle (`camera.changed` throttled to 150ms).
- **In-Place Primitive Reuse**: Active `Cesium.Label` primitives are updated in-place via an internal `Map<string, Cesium.Label>`, avoiding texture destruction and GC thrashing.
- **Midnight Orbit 2.0 Tokens**: Distinct typographic treatments for countries (uppercase tracked `#94A3B8`), states (`#A0AEC0` italic), capitals (`#F8FAFC` bold), towns (`#E2E8F0`), and settlements (`#CBD5E1`), with zero bright decorative point primitives.

---

## 14. Precision Globe Navigation Architecture (Phase 12D)

### Single Authoritative Navigation Engine (`globeNavigationController.ts`)
Prior to Phase 12D, Cesium camera flights were managed by disconnected React `useEffect` hooks across `selectedLocation`, `selectedEvent`, and `targetLocation` in `CesiumGlobe.tsx`. This led to competing camera flights, race conditions during rapid user input, and artificial clamping due to Cesium's default minimum zoom limits. Phase 12D establishes a unified, centralized `GlobeNavigationController`:

1. **Monotonic Sequence Tokens & Cancellation**:
   - Every navigation request (`flyToLocation`, `flyToEvent`, `resetToOrbitalOverview`) increments an internal monotonic sequence token.
   - Any currently active camera flight is aborted immediately via `viewer.camera.cancelFlight()`.
   - Asynchronous `complete` and `cancel` callbacks capture their initiating token. If the sequence token has advanced when Cesium finishes or cancels the flight, callbacks are silently discarded, preventing stale UI state and unwanted secondary camera snaps.

2. **Strict Coordinate Validation**:
   - `validateCoordinates(lat, lon)` strictly enforces finite numbers, latitude bounds `[-90, 90]`, and normalizes longitude into `[-180, 180]`.
   - Null, undefined, non-numeric strings, NaN, and Infinite values return `null` and are rejected before touching the Cesium camera API, eliminating silent fallbacks to `(0, 0)`.

3. **Scale-Adaptive Altitude Hierarchy**:
   Altitude targeting is tailored to geographic granularity, resolving the previous issue where city flights left the camera at 450 km orbital heights:
   - **Country**: 3,000 km (`3,000,000 m`) — captures broad national borders and continental context.
   - **Region / State**: 1,000 km (`1,000,000 m`) — captures provincial/administrative territory.
   - **Point / Default**: 25 km (`25,000 m`) — high-resolution contextual view for unclassified points.
   - **City**: 20 km (`20,000 m`) — brings the camera directly down to ~20 km above the terrain, providing immediate city-center and urban geography context without manual zooming.
   - **Town**: 12 km (`12,000 m`) — close metropolitan/district view.
   - **Settlement / Hamlet**: 8 km (`8,000 m`) — immediate localized topography and settlement context.
   - **Orbital Reset**: 18,000 km (`18,000,000 m`) — global overview looking at lat 20°, lon 0°.

4. **Distance-Adaptive Flight Pacing & Easing**:
   - Flight duration is dynamically computed using the Haversine angular distance between the current camera focus and the destination:
     - Local shifts (< 2° angular delta): **1.2 seconds**.
     - Continental shifts (~45° angular delta): **~1.7 seconds**.
     - Hemispheric / Antipodal shifts (180° angular delta): **2.8 seconds**.
   - Flights utilize `Cesium.EasingFunction.QUADRATIC_IN_OUT` for organic, smooth acceleration and deceleration curves.

5. **Camera Controller Threshold Tuning**:
   - Lowered Cesium's `cameraController.minimumZoomDistance` from `400000.0` (400 km) to `5000.0` (5 km). This permits unrestricted close-up flight to 20 km (cities) and 8 km (settlements) without Cesium's internal zoom collision limiter intercepting the flight path.

6. **Globe Interaction Semantics**:
   - **Re-Selection of Same Location**: Removed deduplication filters that previously blocked re-flying to the current city after user panning. Re-selecting the location smoothly flies the camera back to its target.
   - **Direct Surface Clicks**: When the user clicks directly on the 3D globe surface (`source === "globe_pick"`), camera flight is suppressed (`skipFlight = true`) to prevent disorienting camera movements under the user's cursor, while location selection state and weather intelligence panels update seamlessly.

---

## 15. Context-Aware Geographic Label Visibility Engine (Phase 12E)

### Context-Aware Geographic Label Policy (`adaptiveLabelPolicy.ts`)
Prior to Phase 12E, searching for a city, town, or country flew the camera to the destination, but unrelated geographic labels and decorative city dots across the viewport remained visible, generating severe visual clutter and ambiguity. Phase 12E introduces a dedicated `GeographicVisibilityContext` that establishes a focused mode when a location is selected:

1. **Geographic Visibility Context Modes**:
   - `GLOBAL`: Default mode when no location is active. Preserves the full progressive adaptive label hierarchy (Levels A through E) across orbital and metropolitan altitudes.
   - `COUNTRY`: Activates when a sovereign country is selected. Spotlights the nation's label, allows domestic provinces/major cities within that country, and suppresses unrelated foreign cities across borders.
   - `REGION`: Activates for state/provincial selections, prioritizing regional capitals, domestic cities, and immediate administrative surroundings.
   - `CITY` / `TOWN` / `SETTLEMENT`: Activates when a municipality or settlement is selected. Strictly spotlights the focal place and admits only immediate contextual neighbors within camera-altitude-scaled distance bounds.

2. **Focused Viewport Budgeting**:
   - When a context mode is active, the dense multi-tier label quotas are replaced by `FOCUSED_CONTEXT_BUDGET`:
     - **City / Town / Settlement**: 4 to 7 labels maximum.
     - **Country / Region**: 10 to 18 labels maximum.
   - This prevents background visual noise and keeps the user's attention anchored on the focal coordinate.

3. **Contextual Relevance Filtering (`isCandidateContextuallyRelevant`)**:
   - Enforces strict administrative boundary matching and geographic distance bounds:
     - Close-up (Level E, $\le$ 350 km): 0.35° angular threshold (~38 km).
     - Metropolitan (Level D, 350–1,200 km): 0.90° angular threshold (~100 km).
     - Regional (Level C, 1,200–4,000 km): 2.50° angular threshold (~275 km).
     - Global / Continental: Distant foreign places ($>3.5^\circ$ or different country) are unconditionally excluded.
   - **Homonym & Same-Name Disambiguation**: Identically named settlements across different countries (e.g. Springfield, IL vs Springfield, MA vs Springfield in other nations) are strictly disambiguated by matching `country` and `admin1` properties or enforcing a 0.5° coordinate proximity ceiling.

4. **Guaranteed Focal Place Priority & Visual Hierarchy**:
   - The selected location is permanently injected with an inviolable priority score ($1,000,000$), ensuring it cannot be culled by collision detection or density budgets.
   - Midnight Orbit 2.0 Typography Hierarchy:
     - **Selected Entity**: Bold 13px Ice Cyan (`#75D8E8`) with subtle dark outline.
     - **Nearby Context Entities**: Subdued 11px Slate Gray (`#94A3B8`) with standard weight.

5. **Marker Classification & Display Audit (`CesiumGlobe.tsx`)**:
   - **Decorative City Markers**: Suppressed in focused context modes (`showDecorativeCityMarkers: false`), eliminating redundant cyan dots under labels.
   - **Selected-Location Reticle**: Dedicated `selected-location-marker` entity featuring a `#75D8E8` concentric ring billboard reticle anchored precisely to WGS84 coordinates.
   - **Authentic Hazard Events**: Filter protects all non-weather, non-selected-location entities (`!e.id.startsWith("weather-") && e.id !== "selected-location-marker"`). USGS earthquakes, GDACS alerts, and NASA EONET events remain intact.
   - **Weather Beacons**: Atmospheric wind vectors and condition beacons (`weather-wind-vector`, `weather-origin-beacon`) are preserved and continue updating.

6. **In-Place Cesium Primitive Mutation**:
   - Rather than creating and destroying Cesium entities on every camera tick, label updates operate directly on pre-allocated `Cesium.Label` primitives inside a `LabelCollection`, mutating `.show`, `.text`, `.fillColor`, and `.font` in place.
   - Camera movement updates are debounced/throttled to 150ms, guaranteeing 60 FPS flight animations and zero garbage-collection stutter.

---

## 16. Global News Reliability & Intelligence Architecture (Phase 13A)

### Overview
Phase 13A addresses the real-world operational challenges of integrating the public GDELT DOC 2.0 API (`https://api.gdeltproject.org/api/v2/doc/doc`), which enforces a strict 5-second per-IP rate limit, returns plain-text rate limit warnings, and occasionally responds with gateway HTML error pages. The architecture hardens the pipeline end-to-end:

```
[ Frontend: NewsDrawer.tsx ]
       │  ▲
       │  │ (requestSeqRef token protection + truthful UI states)
       ▼  │
[ Spring Controller: NewsController.java ]
       │  ▲
       │  │
[ NewsService.java ] ◄─── (Single-flight lock to prevent cache stampedes)
       │  ▲
       ├──┼───────────► [ NewsCacheService.java ] (500 max LRU, 15m TTL + 30s negative cache + stale fallback)
       │  │
[ GdeltNewsClient.java ] (Rate limit throttle, 30s cooldown backoff, URL validation & deduplication)
       │  ▲
       ▼  │
[ Upstream GDELT DOC 2.0 API ] (https://api.gdeltproject.org/api/v2/doc/doc)
```

### Core Architectural Pillars

1. **Upstream Request & Query Formulation**:
   - **Protocol**: Standardized on HTTPS (`https://api.gdeltproject.org/api/v2/doc/doc`).
   - **Encoding**: Built with `UriComponentsBuilder` encoding UTF-8 directly into `java.net.URI` before dispatching to Spring `RestClient`, avoiding double-encoding errors on boolean query operators.
   - **India Scoping**: Leverages GDELT's authoritative `sourcecountry:IN` parameter, ensuring results reflect reporting from press outlets located in India without filtering on arbitrary keywords.
   - **Global Scoping**: Employs topical Boolean expressions (`ENVIRONMENT`, `DISASTER`, `GEOPOLITICS`, `ECONOMY`, `TECH`, `HEALTH`) or defaults to `"world"`.

2. **Concurrency & Cache Stampede Prevention**:
   - **Single-Flight Synchronization**: Multiple simultaneous frontend requests for the same news parameters synchronize on an in-flight key lock in `NewsService`. The first thread executes the upstream fetch, and subsequent threads receive the warm cached response without hitting GDELT or triggering redundant 6-second thread sleeps.
   - **Negative Caching with Fallback Preservation**: When upstream returns `RATE_LIMITED` or `UPSTREAM_UNAVAILABLE`, an ephemeral 30-second negative cache entry is recorded to prevent upstream request storms. Crucially, existing successful articles are retained in `fallbackSuccessfulResponse`, allowing the system to serve degraded cached intelligence during temporary outages.
   - **Key Isolation**: Global (`global:...`) and India (`india:...`) feeds maintain completely isolated cache keys.

3. **Data Veracity & Safe Normalization**:
   - **URL Protocol Validation**: Validates all article links using `java.net.URI` to ensure they strictly employ `http` or `https` schemes with non-empty hostnames, preventing injection of malicious protocols (`javascript:`, `data:`, `ftp:`).
   - **URL Normalization & Deduplication**: Normalizes URLs by trimming trailing slashes and lowercasing protocol/host to remove redundant syndicated wire-service copies.
   - **Domain Fallback**: Automatically resolves missing `domain` metadata from the URL host.
   - **Timestamp Truthfulness**: Distinguishes GDELT's crawl ingestion timestamp (`seendate`) from genuine article publication time (`publishedAt`). If publication date cannot be parsed, `publishedAt` remains null and the UI clearly labels the timestamp as "Seen X ago" rather than inventing `Instant.now()`.

4. **Truthful Frontend States & Lifecycle Protection**:
   - **Race-Condition Protection**: `NewsDrawer.tsx` maintains a monotonic sequence token (`requestSeqRef`). Rapid tab switching between Global and India discards out-of-order network responses, ensuring earlier requests cannot overwrite the active tab.
   - **Explicit UI State Classification**: Distinguishes between:
     - Fresh live articles (`newsStatus === "OK"`, not cached)
     - Cached articles (`isCached === true`)
     - Legitimate empty search matches (`newsStatus === "OK" && totalCount === 0`)
     - Rate-limited state with cached fallback banner vs empty rate-limited card with Retry button
     - Upstream unavailable state with cached fallback banner vs empty unavailable card with Retry button
   - **Safe Rendering**: If an article URL is invalid, the action link renders as non-clickable rather than an unsafe anchor.

---

## 17. Event Correlation & Geographic Intelligence (Phase 13B)

### Overview
Phase 13B establishes deterministic, explainable correlation between unstructured global news feeds (GDELT DOC 2.0) and verified physical events (USGS earthquakes, GDACS disasters, NASA EONET events).

```
┌─────────────────────────┐             ┌─────────────────────────┐
│   GDELT News Article    │             │   Verified Geo Event    │
│  (Title, Topic, Time)   │             │   (Category, Coords)    │
└────────────┬────────────┘             └────────────┬────────────┘
             │                                       │
             ▼                                       ▼
┌─────────────────────────────────────────────────────────────────┐
│              NewsCorrelationService (Multi-Signal)              │
│                                                                 │
│  1. Hazard Classifier      ──► Conflicting hazards rejected     │
│  2. Place Token Matcher    ──► City / named storm entity        │
│  3. Temporal Evaluator     ──► Delta window (<24h / <48h / >7d) │
│  4. Haversine Distance     ──► Verified coords (<75km / <250km) │
│  5. Anti-False-Positive    ──► Geographic anchor required       │
└────────────────────────────────┬────────────────────────────────┘
                                 │
                                 ▼
┌─────────────────────────────────────────────────────────────────┐
│                   EventCorrelationDto & UI                      │
│                                                                 │
│  • Confidence: STRONG_MATCH | POSSIBLE_MATCH                    │
│  • Rationale: "Strong potential match" / "Possible related"     │
│  • Locate Event: FlyTo via GlobeNavigationController            │
└─────────────────────────────────────────────────────────────────┘
```

### Deterministic Multi-Signal Scoring Engine

1. **Hazard Classification & Alignment (0.30 weight)**:
   - Evaluates titles and topics into canonical categories: `SEISMIC`, `TROPICAL_CYCLONE`, `FLOOD`, `WILDFIRE`, `VOLCANO`, `SPACE_WEATHER`, `SEVERE_WEATHER`.
   - Conflicting hazards (e.g. an earthquake article matched against a flood event) receive a heavy penalty (-0.40) and are immediately rejected.
2. **Named Entity & Specific Place Matching (0.25 weight)**:
   - Extracts distinctive place tokens from event titles, stripping directionals (`ENE`, `SW`, `NNE`) and generic stop words (`city`, `town`, `county`, `magnitude`, `alert`).
   - Broad country names (e.g., "India", "United States") alone receive minimal score (0.10) and cannot satisfy the geographic anchor guardrail by themselves.
   - Specific named storms (e.g., "Remal", "Helene") or specific cities/provinces (e.g., "Hualien", "Galveston") satisfy the geographic anchor requirement.
3. **Temporal Proximity & Window Analysis (up to 0.20 weight)**:
   - Temporal delta = `Duration.between(eventTime, articleTime)`.
   - `diffMinutes < -1440` (article published >24h before event): rejected as anachronistic.
   - `-1440 to 720` (within 12h of occurrence): +0.20 proximity credit.
   - `720 to 2880` (12h to 48h): +0.15 reporting window credit.
   - `2880 to 10080` (2 to 7 days): +0.05 lag credit.
   - `> 10080` (> 7 days): rejected as historical disconnect.
4. **Geographic Proximity (Haversine Distance, up to 0.35 weight)**:
   - Strictly computed only when **both** the article and the event possess verified, non-null, valid coordinates.
   - When coordinates are missing, distance remains `null` (never fabricated, never defaulted to 0.0).
   - If distance exceeds 1,500 km between verified coordinates, the correlation is strictly rejected.
5. **Anti-False-Positive Guardrails**:
   - Matches require a proven geographic anchor (either coordinate proximity or specific named sub-entity).
   - Minimum correlation threshold: 0.55.
   - `STRONG_MATCH` requires threshold >= 0.75 and verified coordinate proximity; otherwise categorized as `POSSIBLE_MATCH`.
6. **Precision Globe Navigation**:
   - The UI presents a "Locate Event" button when event coordinates are valid.
   - Guardrails strictly reject `(0,0)` Null Island coordinates.
   - Flying to the event invokes `GlobeNavigationController`, updating camera coordinates and selecting the event in `EventDetailPanel`.

---

## 18. Location-Based News Intelligence Architecture (Phase 13C)

### Overview
Phase 13C introduces an explainable, deterministic location-aware news intelligence pipeline. When a user selects a city or settlement on the 3D globe or via search, EARTHPULSE provides both immediate atmospheric telemetry and local/regional news reporting relevant to that specific location.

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

### Key Architectural Principles
1. **Explainable Geographic Relevance Engine**:
   - `LOCAL`: City name (or verified alias) appears in title/headline without conflicting datelines, or corroborated by exact regional match.
   - `REGIONAL`: State/province/region matches, or city appears only in body text of regional press.
   - `NATIONAL`: Country-wide policy, national ministry announcements, or multi-city roundups.
   - `UNCERTAIN`: Articles lacking verifiable civic anchors or ambiguous place names lacking regional corroboration.
2. **Ambiguity & False-Positive Prevention**:
   - High-ambiguity cities (e.g., "Springfield", "Richmond", "Paris, TX") are flagged by the engine and require corroborating regional context before receiving `LOCAL` classification.
   - Multi-city national lists (e.g., "Air quality across Delhi, Mumbai, Bengaluru, and Chennai deteriorates") are flagged as `NATIONAL` roundups rather than local scoops.
   - Conflicting geographic entities (e.g., "Bengaluru tech firm opens office in Sydney") downgrade locality when primary action occurs elsewhere.
3. **Cache Isolation & Concurrency Guardrails**:
   - Cache keys explicitly isolate city, region, country, timespan, and limit: `location:{city}:{region}:{country}:{timespan}:{limit}`.
   - Single-flight synchronization prevents duplicate outbound queries to upstream GDELT.
   - Upstream rate limits fallback to cached successful intelligence when available, returning truthful degraded states with `cached: true`.
4. **Resilient Frontend User Experience**:
   - Integrated into `EnvironmentalDetailPanel.tsx` with segmented tabs.
   - Monotonic request sequence token (`requestSeqRef`) prevents out-of-order stale network responses from overwriting the currently selected city.
   - Event correlation allows users to jump directly from a local disaster article to the physical hazard marker on the 3D Cesium globe.

---

## 19. Global News Intelligence & Sovereign Verification Architecture (Phase 13D)

Phase 13D expands the Global News system with sovereign country filtering, rich topic categorization, standardized time horizons, and defensible wire ranking without fabricating metrics or reader popularity.

#### Sovereign Country Registry & Query Synthesis
In GDELT DOC 2.0, filtering strictly by `sourcecountry:XX` limits results exclusively to domains registered within that country's borders, excluding critical international reporting about the country. `CountryRegistry.java` defines 24 verified sovereign jurisdictions and synthesizes dual-scope clauses:
```
(sourcecountry:XX OR ("CountryName" OR "Demonym" OR "Capital"))
```
Unknown or malformed country codes are rejected with HTTP 400 Bad Request and structured `INVALID_FILTER` payloads.

#### Deterministic Story Ranking & Wire Deduplication
Syndicated news wires routinely produce duplicate coverage across dozens of regional outlets. `NewsRankingService.java` implements:
1. **Jaccard Wire Clustering ($J \ge 0.55$)**: Groups near-identical article headlines to eliminate repetitive feed clutter while preserving the earliest and highest-quality article as the cluster representative.
2. **Honest Corroboration**: Measures the count of unique publishing domains carrying the story, surfaced in the UI as a verified `N sources` badge.
3. **Multi-Factor Scoring**:
   - **Recency Decay**: Exponential half-life decay over 48 hours ($0.35$ max).
   - **Wire Corroboration**: Scaled credit for independent domains ($0.25$ max).
   - **Geographic Match**: Tiered credit for publisher country and subject demonym match ($0.20$ max).
   - **Topic Keyword Match**: Domain-specific term presence ($0.15$ max).
   - **Hazard Event Correlation**: Direct credit for Phase 13B verified natural hazard events ($0.25$ max).
4. **Sort Modes**: Users can select between `Top Stories` (`sortBy: "ranked"`) and `Latest News` (`sortBy: "latest"`).

---

## 20. Personalized News Intelligence Architecture (Phase 13E)

### Overview
Phase 13E establishes a personal global intelligence capability in EARTHPULSE, allowing users to configure topic preferences across 9 foundational categories and receive intelligent, deterministic ranking boosts without compromising geographic accuracy, truth in data, or Midnight Orbit 2.0 aesthetics.

```
┌────────────────────────────────────────────────────────┐
│           User Preferences (userPreferences.ts)        │
│  - Storage Key: earthpulse_news_preferences_v1         │
│  - Sanitized Interests: POLITICS, TECH, FINANCE, etc.  │
│  - Personalization Toggle: ENABLED / DISABLED          │
│  - Cross-tab / Cross-component Event Synchronization   │
└───────────────────────────┬────────────────────────────┘
                            │ (interests + personalized flags)
                            ▼
┌────────────────────────────────────────────────────────┐
│              Shared Cache & Retrieval Layer             │
│  - Outbound GDELT requests remain 100% shared          │
│  - Single-flight synchronization prevents stampedes    │
│  - Shared cache key: (country, region, topic, q, time) │
│  - ZERO user preferences cached in shared storage      │
└───────────────────────────┬────────────────────────────┘
                            │ (base unpersonalized articles)
                            ▼
┌────────────────────────────────────────────────────────┐
│          Dynamic Post-Retrieval Personalization        │
│                                                        │
│  1. Global News (NewsRankingService.java):             │
│     - Single Interest Boost: +0.15                     │
│     - Multi-Interest Convergence: +0.20                │
│     - Double-counting protection on explicit topics    │
│     - Score clamped in [0.0, 1.0]                      │
│     - Latest News strictly chronological               │
│                                                        │
│  2. Location News (NewsService.java):                  │
│     - Strict tier order: LOCAL > REG'L > NAT'L > UNCER │
│     - Interest boost evaluated strictly WITHIN tiers   │
│     - National news NEVER promoted over Local news     │
└────────────────────────────────────────────────────────┘
```

### Key Architectural Principles
1. **Dynamic Post-Retrieval Personalization**:
   - Outbound requests to GDELT DOC 2.0 are shared globally to protect the 1 req / 5s rate limit and prevent IP lockouts.
   - User preferences are applied on-the-fly to retrieved or cached articles dynamically before responding to the client. User preferences are never persisted in shared cache keys, guaranteeing that preferences cannot leak between users.
2. **Deterministic Interest Scoring & Double-Counting Mitigation**:
   - When personalization is enabled, articles matching user interests receive a $+0.15$ boost ($+0.20$ for 2+ interest matches).
   - If an explicit topic filter is active (e.g. `TECH`), an article matching that topic already receives $+0.20$ topic relevance. To prevent double-counting, matching the same interest adds only a mild $+0.05$ reinforcement, while matching another interest (e.g. `FINANCE`) adds a $+0.15$ cross-domain boost.
3. **Geographic Invariant Preservation**:
   - In Location News, articles are grouped by geographic relevance tiers (`LOCAL`, `REGIONAL`, `NATIONAL`, `UNCERTAIN`).
   - Interest matching influences sorting strictly **within** each locality tier. An unrelated national article matching a user's interest can never outrank authentic local reporting.
4. **Chronological Invariant**:
   - `Latest News` sorting is strictly publication-time based ($t_{\text{pub}}$ descending). Personalization scores never reorder or distort chronological feeds.

---

## 21. Advanced Event Intelligence Architecture (Phase 13F)

### Overview
Phase 13F introduces an explainable incident intelligence layer that transforms disparate news reports and verified physical sensor signals (USGS, GDACS, NASA EONET, NOAA) into unified, evolving incident clusters with deterministic lifecycle evolution and transparent impact assessments.

```
┌────────────────────────────────────────────────────────┐
│             Disparate Ingestion Feeds                  │
│  - Physical Sensors: USGS, GDACS, EONET, NOAA          │
│  - Global / National Press: Multi-provider News Wire   │
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│            EventClusteringEngine.java                  │
│  - Corroborates physical events with related press     │
│  - Merges co-temporal sensor events (USGS + GDACS)     │
│  - Deduplicates syndicated wire stories (fingerprint)  │
│  - Corroborates independent unlinked hazard reports    │
│  - Anti-false-positive territory guardrails            │
└─────────────┬────────────────────────────┬─────────────┘
              │                            │
              ▼                            ▼
┌──────────────────────────┐  ┌──────────────────────────┐
│ EventEvolutionEngine.java│  │ImpactAssessmentEngine.java│
│ - 5 Deterministic States │  │ - Transparent 0-100 Score│
│ - Strict Silence Guard   │  │ - Hazard Severity (30%)  │
│ - Authoritative Overrides│  │ - Corroboration (25%)    │
│ - Surge & Peak Tracking  │  │ - Spread (20%), Age (15%)│
│                          │  │ - Zero Synthetic Data    │
└─────────────┬────────────┘  └────────────┬─────────────┘
              │                            │
              └─────────────┬──────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│            EventIntelligenceService.java               │
│  - Synchronized in-memory caching with 5-minute TTL    │
│  - Endpoints: /api/v1/intelligence/clusters            │
│               /api/v1/intelligence/clusters/{id}      │
│               /api/v1/intelligence/clusters/{id}/tl   │
└───────────────────────────┬────────────────────────────┘
                            │
                            ▼
┌────────────────────────────────────────────────────────┐
│     EventIntelligenceDrawer.tsx (Midnight Orbit 2.0)   │
│  - State Filters (Escalating, Emerging, Stabilizing)   │
│  - Impact Score Meters & Confidence Indicators         │
│  - Missing Data Transparency Flags                     │
│  - Safe Cesium Globe Navigation (Crosshair)            │
└────────────────────────────────────────────────────────┘
```

### Core Architecture Components

1. **Deterministic Clustering & Wire Deduplication**:
   - Anchors incidents around canonical physical hazards while allowing multi-sensor merging (e.g. USGS seismic alerts merging with GDACS humanitarian alerts within 45 minutes and 100km).
   - Groups unlinked hazard reports when corroborated across 2 or more distinct publishers within 48 hours.
   - Deduplicates syndicated wire stories via headline token fingerprints and URL normalization while retaining all distinct publishing domains for truthful corroboration metrics.

2. **Evidence-Based Evolution Engine**:
   - `EMERGING`: Initial observation window (< 12 hours) with preliminary reports and baseline telemetry.
   - `ESCALATING`: Critical hazard severity, surging reporting volume ($\ge 3$ reports in past 6 hours), or explicit escalation tokens (e.g., "evacuations ordered", "intensifies").
   - `STABILIZING`: Hazard peak has passed; reports shift to containment, restoration, and cleanup.
   - `RESOLVED`: Explicit authoritative transition from monitoring agencies (`RESOLVED`, `EXPIRED`, `CANCELLED`) or verified news resolution tokens ("100% contained", "advisory lifted").
   - **Silence Invariant**: Absence of incoming reports *never* transitions an incident to `RESOLVED` without authoritative confirmation.

3. **Transparent Impact Assessment (0–100 Score)**:
   - **Hazard Severity (30%)**: Derived directly from verified physical sensor classification (`CRITICAL`: 30 pts, `HIGH`: 22 pts, `MEDIUM`: 15 pts, `LOW`: 8 pts).
   - **Corroboration (25%)**: Scaled to distinct publisher domain coverage ($5+$ domains: 25 pts, $3+$: 18 pts, $2$: 12 pts, $1$: 6 pts, physical-only: 10 pts).
   - **Geographic Spread (20%)**: Derived from spatial footprint radius ($>100\text{ km}$: 20 pts, $>25\text{ km}$: 14 pts, localized: 8 pts).
   - **Temporal Recency (15%)**: Based on latest verified observation ($\le 6\text{h}$: 15 pts, $\le 24\text{h}$: 10 pts, $\le 48\text{h}$: 5 pts).
   - **Telemetry Metric (10%)**: Authentic physical sensor readings (e.g. earthquake magnitude $\ge 7.0$).
   - **Zero Synthetic Data**: Population estimates and casualty counts are never fabricated or simulated; missing data indicators explicitly alert users when telemetry is pending verification.

4. **Safe Precision Navigation Integration**:
   - Integrates with `GlobeNavigationController`.
   - Strictly validates all coordinates before camera flight, checking for finite numbers within bounds and explicitly rejecting Null Island $(0,0)$.

---

## 22. Global Publisher Discovery & Source Registry Architecture (Phase 13G)

Phase 13G establishes a structured, scalable, and policy-aware publisher registry and automated discovery foundation that supports thousands of global news publishers across collection methods (RSS 2.0, Atom 1.0, official APIs, and permitted crawling) without code deployments.

### 22.1 Architecture Overview

```
                      ┌─────────────────────────────────────────┐
                      │  REST API: /api/v1/publishers           │
                      └────────────────────┬────────────────────┘
                                           │
                      ┌────────────────────▼────────────────────┐
                      │      PublisherRegistryService           │
                      │  - Multi-attribute JPA filtering        │
                      │  - Curated seed catalogue bootstrap     │
                      │  - Discovery & recheck orchestration    │
                      └───────┬────────────┬────────────┬───────┘
                              │            │            │
            ┌─────────────────┴─┐   ┌──────┴─────┐   ┌──┴────────────────┐
            │ SafeUrlValidator  │   │ Policy     │   │ Health & Backoff  │
            │ - SSRF IP guard   │   │ Engine     │   │ - Concurrency lock│
            │ - Scheme check    │   │ - RFC 9309 │   │ - Exponential     │
            │ - Domain clean    │   │ - robots   │   │   backoff & retry │
            └───────────────────┘   └────────────┘   └───────────────────┘
```

### 22.2 Core Invariants
1. **Preserve Existing Systems**: Existing news integrations (`GDELT DOC 2.0`, `TheNewsAPI`) and event intelligence (`Phase 13B–13F`) remain fully active with zero regressions.
2. **SSRF & Defensive Networking**: Every external URL is inspected prior to socket connection. Loopback addresses (`127.0.0.0/8`, `::1`), private ranges (RFC 1918), carrier-grade NAT (`100.64.0.0/10`), and cloud metadata (`169.254.169.254`) are strictly blocked.
3. **XXE Protection**: Feed XML parsing strictly enables `FEATURE_SECURE_PROCESSING` and disables `disallow-doctype-decl`, external general entities, and external parameter entities.
4. **Automated Legal Compliance**: Zero manual approval workflows. Sources are evaluated against robots.txt directives and open syndication terms. A public RSS feed does not assume commercial reuse rights; unverified sources default to `UNCERTAIN`.
5. **Domain Isolation**: Per-domain throttling (`throttle-per-domain-ms`) and exponential backoff prevent connection starvation, isolating failing publishers from healthy publishers.

---

## 23. Independent News Collection Engine Architecture (Phase 13H)

Phase 13H implements a production-minded, restart-safe, independent news collection engine that integrates directly with the Phase 13G Global Publisher Discovery & Source Registry.

### 23.1 Engine Topology & Flow

```
                      ┌─────────────────────────────────────────┐
                      │  CollectionCoordinator                  │
                      │  - Time budget enforcement (max 240s)   │
                      │  - Concurrency & domain semaphores      │
                      └────────────────────┬────────────────────┘
                                           │
                      ┌────────────────────▼────────────────────┐
                      │      CollectionLeaseService             │
                      │  - Atomic `FOR UPDATE SKIP LOCKED`      │
                      │  - Expired lease reclamation            │
                      └───────┬────────────┬────────────┬───────┘
                              │            │            │
            ┌─────────────────┴─┐   ┌──────┴─────┐   ┌──┴────────────────┐
            │ PublisherSource-  │   │ Format     │   │ ArticleIdentity-  │
            │ Fetcher           │   │ Fetchers   │   │ Engine            │
            │ - Manual redirect │   │ - RSS 2.0  │   │ - UTM stripping   │
            │   loop (SSRF safe)│   │ - Atom 1.0 │   │ - Canonical URL   │
            │ - Conditional GET │   │ - JSON API │   │ - SHA-256 hash    │
            │   (ETag / LastMod)│   │ - HTML     │   │ - Fingerprint     │
            └───────────────────┘   └────────────┘   └───────────────────┘
                                           │
                      ┌────────────────────▼────────────────────┐
                      │   CollectionResultProcessor             │
                      │   - Database deduplication check        │
                      │   - `collected_articles` persistence    │
                      │   - Handoff mapping to `NewsArticleDto` │
                      └─────────────────────────────────────────┘
```

### 23.2 Execution Modes
1. **`SCHEDULED`**: Designed for GitHub Actions runners or CLI cron batches. Atomically claims due sources, executes collection within a strict time budget (e.g., 240 seconds), prints a formatted console summary, and exits with code 0.
2. **`CONTINUOUS`**: Designed for Render Background Workers or daemon processes. Runs an uninterrupted background polling loop with graceful `SIGTERM`/`SIGINT` handling and lease recovery.
3. **`NONE`**: Standard Spring Boot Web API mode. The collection engine is dormant, but monitoring and manual triggering endpoints remain available.

### 23.3 Database Locking & Idempotency
- Uses PostgreSQL native row-level locking via `SELECT id FROM publisher_sources WHERE active = true AND eligibility_status = 'ALLOWED' AND (next_fetch_at IS NULL OR next_fetch_at <= :now) AND (cooldown_until IS NULL OR cooldown_until <= :now) AND (lease_expires_at IS NULL OR lease_expires_at < :now) ORDER BY next_fetch_at ASC NULLS FIRST LIMIT :limit FOR UPDATE SKIP LOCKED`.
- Zero Redis or external queue requirements. Multiple independent worker processes can run concurrently against PostgreSQL without lock contention or duplicated fetches.
- The `collected_articles` table enforces a strict unique constraint on `(source_id, normalized_url_hash)`. Re-fetching an unchanged feed automatically triggers deduplication at the cryptographic hash level or an HTTP 304 Not Modified shortcut, saving bandwidth and storage.

---

## 24. News Processing & Intelligence Pipeline Architecture (Phase 13I)

Phase 13I builds a deterministic, modular Java/Spring Boot news processing intelligence pipeline that enriches raw collected news records (`collected_articles`) into structured, geocoded, categorized, and deduplicated intelligence (`processed_articles`).

```
┌────────────────────────────────────────────────────────┐
│             raw: collected_articles                   │
└───────────────────────────┬────────────────────────────┘
                            │ (FOR UPDATE SKIP LOCKED)
                            ▼
┌────────────────────────────────────────────────────────┐
│             ProcessingLeaseService.java                │
└───────────────────────────┬────────────────────────────┘
                            │ (Bounded batch claiming)
                            ▼
┌────────────────────────────────────────────────────────┐
│            NewsProcessingPipeline.java                 │
│                                                        │
│  Stage A: TimestampNormalizationStage                  │
│    - UTC normalization, lenient formats, anomaly flags │
│                                                        │
│  Stage B: LanguageValidationStage                      │
│    - English/foreign stopwords, non-Latin script check │
│                                                        │
│  Stage C: CategoryClassificationStage                  │
│    - 14 categories, multi-label keyword matching      │
│                                                        │
│  Stage D: GeographicExtractionStage                    │
│    - GeographicKnowledgeRegistry (India & World)       │
│    - Disambiguation (Washington, Georgia, Jordan)      │
│    - Subject locus vs publisher origin separation      │
│                                                        │
│  Stage E: DuplicateSyndicationStage                    │
│    - Exact duplicate URL detection                     │
│    - Title token Jaccard similarity (>= 0.75, 48h)     │
│    - Wire syndication cluster IDs                      │
│                                                        │
│  Stage F: MetadataQualityStage                         │
│    - Veracity scoring (0.0 - 1.0), REVIEW_REQUIRED     │
└───────────────────────────┬────────────────────────────┘
                            │ (Idempotent upsert)
                            ▼
┌────────────────────────────────────────────────────────┐
│           enriched: processed_articles                 │
│   - Btree indexes for category, country, city, scope   │
│   - Bridge to NewsArticleDto for Phase 13D/13E/13F     │
└────────────────────────────────────────────────────────┘
```

### 24.1 Pipeline Design Principles
1. **Raw Invariant Preservation**: Raw collected records in `collected_articles` remain unmodified except for processing lifecycle status (`PROCESSED`, `REVIEW_REQUIRED`, `FAILED`) and lease tracking. Enriched metadata is stored in `processed_articles`.
2. **Deterministic Processing (No AI/ML)**: All 6 stages use deterministic rules, lexicons, dictionaries, and mathematical set similarity (Jaccard). There are zero runtime LLMs, machine learning models, or external AI API calls.
3. **PostgreSQL Concurrency via SKIP LOCKED**: Leases on unprocessed articles are claimed atomically using PostgreSQL `FOR UPDATE SKIP LOCKED`, preventing multiple workers from claiming the same article and automatically recovering expired leases from failed or timed-out workers.
4. **Explainability & Attribution**: Every classification decision and geographic extraction retains its contributing signals (`matchedCategories` JSONB, `geographicMatchedSignals` JSONB). Independent publisher attribution and source URLs are strictly preserved across wire syndication clusters.

---

## 25. Historical News Archive & Database Intelligence Architecture (Phase 13J)

Phase 13J transforms EARTHPULSE's persistent article collection and processing layer into an enterprise-grade, high-veracity **Historical News Archive & Database Intelligence** system. Built directly upon PostgreSQL 16 + PostGIS 3.4, Phase 13J exposes multi-dimensional faceted search, spatial radius/bounding-box discovery, event-news correlation, and real-time operational telemetry across all ingested news history without recreating tables or introducing heavy message brokers.

### 25.1 Spatial Schema & Migration Architecture (Flyway V7)

Migration `V7__historical_news_archive.sql` augments the existing `processed_articles` table with native PostGIS spatial capabilities and query acceleration indexes:
- **Spatial Geometry Column**: Adds `location geometry(Point, 4326)` representing longitude and latitude in standard WGS84 coordinate reference system.
- **Trigger-Driven Spatial Synchronization**: Adds `trg_processed_articles_location` executing `sync_processed_articles_location()` on `INSERT` or `UPDATE` of `(latitude, longitude)`, keeping the PostGIS geometry point strictly synchronized without application-level overhead.
- **GiST Spatial Index**: `idx_processed_articles_location` enables high-speed spatial proximity searches (`ST_DWithin`) and bounding envelope queries (`ST_MakeEnvelope`).
- **Composite B-Tree Indexes**:
  - `idx_proc_pub_pubdate`: `(publisher_id, normalized_published_at DESC)` for publisher temporal queries.
  - `idx_proc_src_pubdate`: `(source_id, normalized_published_at DESC)` for feed provenance lookups.
  - `idx_proc_geo_cat_date`: `(country_code, primary_category, normalized_published_at DESC)` for faceted filters.
- **Partial & Specialty Indexes**:
  - `idx_proc_state_prov`: State-level regional index where `state_province IS NOT NULL`.
  - `idx_proc_syndicated`: Wire syndication index where `is_syndicated = true`.
- **GIN Full-Text Search Index**: `idx_processed_articles_fts` on `to_tsvector('english', title || ' ' || COALESCE(summary, ''))` providing high-speed keyword search.

### 25.2 Repository & Service Topology

```
┌────────────────────────────────────────────────────────────────────────┐
│                        HistoricalArchiveController                     │
│   GET /api/v1/archive/articles (Faceted search, pagination, sorting)   │
│   GET /api/v1/archive/articles/{id} (Single article provenance lookup) │
│   GET /api/v1/archive/articles/syndication/{clusterId} (Wire coverage) │
│   GET /api/v1/archive/events/{eventId}/articles (Event correlation)    │
│   GET /api/v1/archive/stats (Real-time database volume & telemetry)    │
│   GET /api/v1/archive/geo/bounding-box (PostGIS envelope search)       │
│   GET /api/v1/archive/geo/radius (PostGIS ST_DWithin radius search)    │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                        HistoricalArchiveService                        │
│   - Time preset resolution (1h/24h/48h/7d/30d/all/custom)              │
│   - Multi-dimensional Spring Data Specification builder                │
│   - Dynamic PostGIS spatial radius & bounding query delegation         │
│   - Event-to-news spatial & temporal correlation engine                │
│   - Zero-mock analytical group-by aggregation processor                │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                        ArchiveArticleRepository                        │
│   - ST_DWithin(location::geography, ST_MakePoint(lon, lat)::geography) │
│   - ST_MakeEnvelope(minLon, minLat, maxLon, maxLat, 4326)              │
│   - Group-by distributions (Country, Category, Publisher, Volume)      │
└────────────────────────────────────────────────────────────────────────┘
```

### 25.3 Event-News Correlation Model

Physical sensory events (`EventEntity`) such as USGS earthquakes or GDACS disasters correlate with historical news articles via `HistoricalArchiveService.getArticlesRelatedToEvent(...)`:
- **Spatial Radius**: Evaluates `ST_DWithin` on the PostGIS geography around the event epicenter (default 100km).
- **Temporal Window**: Bounds article publication dates within `[eventTime - windowHours, eventTime + windowHours]` (default 48h).
- **Dossier Metrics**: Assembles `EventArchiveRelationDto` summarizing total articles, distinct independent publishers, and wire syndication clusters.

### 25.4 Frontend Midnight Orbit 2.0 Discovery

Integrated directly into `NewsDrawer.tsx` via `HistoricalArchiveView.tsx`:
- **Mode Toggle**: Seamless switching between "Live Intelligence" and "Historical Archive".
- **Live Telemetry Banner**: Displays live article counts, processed counts, wire syndication rate, and active publishers.
- **Faceted Controls**: Interactive time preset buttons (`1h` to `All Time`), category selector, keyword search input, and syndication toggle.
- **Syndication Drilldown**: Dedicated banner when viewing clustered wire stories with quick reset.
- **Attribution & Geocoding**: Original publisher direct links, verified badges, normalized UTC timestamps, and 3D globe locator.

---

## 26. Python Scrapy Web Crawling Microservice Architecture (Phase 13K)

Phase 13K introduces a production-grade, policy-compliant Scrapy web crawling microservice located in `services/crawler/`. It expands EARTHPULSE's global news indexing capabilities beyond RSS feeds and official APIs while strictly adhering to publisher terms, robots.txt directives, and zero data duplication.

```
┌────────────────────────────────────────────────────────────────────────┐
│                   services/crawler (Scrapy 2.20)                      │
│                                                                        │
│   ┌─────────────────────┐             ┌────────────────────────────┐   │
│   │   RobotsChecker     │             │     SecurityValidator      │   │
│   │ - robots.txt obey   │             │ - SSRF IP network blocking │   │
│   │ - Crawl-delay cache │             │ - Port / Scheme check      │   │
│   └──────────┬──────────┘             └─────────────┬──────────────┘   │
│              │                                      │                  │
│              ▼                                      ▼                  │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │               Downloader & Politeness Middleware               │   │
│   │   - SSRFProtectionMiddleware (Priority 100)                    │   │
│   │   - ConditionalRequestMiddleware (HTTP 304 ETag/Last-Modified) │   │
│   │   - RateLimitBackoffMiddleware (HTTP 429 jitter / 403 halt)    │   │
│   └──────────────────────────────┬─────────────────────────────────┘   │
│                                  │                                     │
│                                  ▼                                     │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │                     Hierarchical Spiders                       │   │
│   │   - NewsSitemapSpider (XML / Google News Sitemaps)             │   │
│   │   - NewsListingSpider (Section links & bounded pagination)     │   │
│   └──────────────────────────────┬─────────────────────────────────┘   │
│                                  │                                     │
│                                  ▼                                     │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │                 5-Tier Metadata Extraction                     │   │
│   │   Tier 1: JSON-LD (NewsArticle, Article, @graph)               │   │
│   │   Tier 2: OpenGraph (og:title, og:description, published_time)│   │
│   │   Tier 3: Curated Selectors (config/publishers.yaml)           │   │
│   │   Tier 4: Standard HTML meta tags & <title>                    │   │
│   │   Tier 5: Semantic fallbacks (<h1> headline, <p> summary)       │   │
│   │   * Strictly excerpts (max 1000 chars); zero body storage      │   │
│   └──────────────────────────────┬─────────────────────────────────┘   │
│                                  │                                     │
│                                  ▼                                     │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │                     Processing Pipelines                       │   │
│   │   - ArticleValidationPipeline (Pydantic schema constraints)    │   │
│   │   - ArticleDeduplicationPipeline (SHA-256 URL & Fingerprints)  │   │
│   │   - PostgresIngestionPipeline (Atomic collected_articles)      │   │
│   └──────────────────────────────┬─────────────────────────────────┘   │
└──────────────────────────────────┼─────────────────────────────────────┘
                                   │
                                   ▼
             ┌───────────────────────────────────────────┐
             │    PostgreSQL 16 (collected_articles)     │
             │    - processing_status = 'PENDING'        │
             │    - collection_method = 'WEB_CRAWLER'    │
             └─────────────────────┬─────────────────────┘
                                   │ (Automatic Handoff)
                                   ▼
             ┌───────────────────────────────────────────┐
             │       Phase 13I Processing Pipeline       │
             │    - Geo-disambiguation & spatial Point   │
             │    - Category classification              │
             │    - Wire syndication clustering          │
             │    - Persists into processed_articles     │
             └───────────────────────────────────────────┘
```

### 26.1 Strict Policy Compliance & Transparency Guarantees
- **Identification**: Un-disguised User-Agent: `EarthPulseBot/1.0 (+https://earthpulse.net/bot; news-indexer@earthpulse.net)`.
- **Publisher Politeness**: Obey robots.txt `Disallow` paths and per-domain `Crawl-delay`.
- **Zero Anti-Bot Circumvention**: Halts immediately on HTTP 403 Forbidden. No IP rotation, no proxy networks, no CAPTCHA solving.
- **Copyright Integrity**: Extracts headline, canonical URL, author, UTC publication timestamp, and short excerpt (max 1,000 characters). Full article copy is strictly forbidden.

### 26.2 Deduplication Parity with Java Architecture
Python deduplication implements the exact cryptographic specification of Java's `ArticleIdentityEngine`:
- Strips tracking tokens (`utm_*`, `fbclid`, `gclid`, etc.).
- Normalizes scheme, netloc (strips `www.`), trailing slashes, and alphabetically sorts query parameters.
- `normalized_url_hash = sha256(canonical_url)`.
- `content_fingerprint = sha256(normalized_title + "|" + canonical_domain)`.
- Direct insertion into `collected_articles` with `ON CONFLICT (source_id, normalized_url_hash) DO NOTHING`.

### 26.3 Operations REST API & Container Deployment
- Runs lightweight `aiohttp.web` microservice on port 8090 (`GET /health`, `GET /status`, `GET /runs`, `POST /crawl`, `POST /pause`, `POST /resume`).
- Non-root multi-stage containerization with Dockerfile and automated healthcheck.

---

## 27. Global News Intelligence, Corroboration & Breaking News Engine (Phase 13L)

Phase 13L completes EARTHPULSE's transition from raw event and news aggregation to an authoritative, verifiable, and explainable global intelligence platform. It establishes deterministic corroboration mathematics, transparent publisher reliability scoring, conservative conflicting report detection, and independent breaking velocity monitoring.

```mermaid
flowchart TD
    subgraph NewsFeeds ["Multi-Channel News Ingestion"]
        LiveProviders["Live News Providers (GDELT / Secondary)"]
        LocalCrawler["Collected Articles (RSS / Scrapy Crawler)"]
        Telemetry["Physical Event Telemetry (USGS / GDACS)"]
    end

    subgraph Phase13L ["Phase 13L Corroboration & Intelligence Core"]
        DomainCluster["Publisher Domain Grouping & Wire Clustering"]
        CorrEngine["PublisherCorroborationEngine\n- Independent count vs Article count\n- Wire syndication deduplication\n- Source diversity (Countries/Regions)"]
        RelEngine["PublisherReliabilityEngine (v1.0.0)\n- Provenance (0-30)\n- Technical Health (0-25)\n- Metadata Quality (0-25)\n- Independence (0-20)\n- Neutral baseline for unobserved"]
        ConflictEngine["ConflictingReportEngine\n- Casualty numbers (deaths/injuries)\n- Financial metrics\n- Official vs witness claims\n- Temporal updates vs Divergences"]
        BreakingEngine["BreakingNewsEngine\n- Velocity: independent publishers / 3hr\n- Critical telemetry multipliers\n- States: NORMAL, DEVELOPING, BREAKING, MAJOR"]
        RankEngine["IntelligenceRankingEngine\n- Explainable score (0-100)\n- Corroboration (35%) + Impact (25%)\n- Freshness (20%) + Reliability (10%) + Diversity (10%)\n- Personalization isolated as additive boost"]
    end

    subgraph Snapshots ["Persistence & Caching"]
        DBSnapshots["event_corroboration_snapshots (PostgreSQL)"]
        MemCache["5-minute In-Memory Snapshot Cache"]
    end

    subgraph Presentation ["Presentation & Contracts (Midnight Orbit 2.0)"]
        APIs["REST API /api/v1/intelligence/*"]
        DrawerUI["EventIntelligenceDrawer (apps/web)\n- Corroboration Badges\n- Breaking News Pill & Velocity\n- Conflicts Tab & Reconciled Claims\n- Explainable Score Breakdown"]
    end

    NewsFeeds --> DomainCluster
    DomainCluster --> CorrEngine
    DomainCluster --> RelEngine
    DomainCluster --> ConflictEngine
    DomainCluster --> BreakingEngine
    CorrEngine & RelEngine & ConflictEngine & BreakingEngine --> RankEngine
    RankEngine --> DBSnapshots
    RankEngine --> MemCache
    MemCache --> APIs
    APIs --> DrawerUI
```

### 27.1 Independent Publisher Corroboration Mathematics
A foundational rule enforced across all Phase 13L pipelines is:
$$\text{Article Count} \neq \text{Corroboration}$$

When 20 regional news websites publish the identical verbatim wire copy from Reuters, AP, or PTI, the platform recognizes that as **1** independent verification signal, preventing syndicated wire floods from masquerading as multi-source confirmation.

- **Syndicated Wire Grouping**: Detects explicit wire attribution prefixes, infixes, and source entities (e.g., `PTI:`, `AP:`, `Reuters`, `AFP`), clustering them into single wire groups with a designated origin publisher.
- **Corroboration Strength Levels**:
  - `UNCONFIRMED` (0 sources)
  - `SINGLE_SOURCE` (1 independent publisher)
  - `DEVELOPING` (2 independent publishers)
  - `MODERATE` (3–4 independent publishers)
  - `STRONG` (5–7 independent publishers)
  - `HIGHLY_CORROBORATED` ($\ge 8$ independent publishers)
- **Source Diversity**: Tracks distinct sovereign nations and geographic continental regions. Computes normalized geographic spread and multi-national presence indicators.

### 27.2 Transparent Publisher Reliability Intelligence (v1.0.0)
Evaluates publisher trustworthiness transparently without black-box ML or subjective bias:
- **Missing Evidence $\neq$ Negative Evidence**: Unregistered external publishers receive a neutral baseline score (60.0 / 100) with `LOW` confidence and an explicit missing evidence audit note.
- **Explainable Four-Component Formula**:
  1. **Provenance & Verification (0–30 pts)**: Evaluates source registry status (`ALLOWED` = 30 pts, `RESTRICTED` = 20 pts, `UNCERTAIN` = 18 pts, `DISABLED` = 5 pts, unlisted baseline = 15 pts).
  2. **Technical Health & Availability (0–25 pts)**: Historical telemetry uptime (`HEALTHY` = 25 pts, `DEGRADED` = 15 pts, `UNAVAILABLE` = 5 pts, unobserved = 15 pts).
  3. **Metadata Completeness (0–25 pts)**: Publication timestamps, geolocations, and topical classification adherence across ingested article samples.
  4. **Reporting Independence (0–20 pts)**: Multi-feed presence and original journalistic reporting signals.

### 27.3 Conservative Conflicting Report Extraction
Detects genuine reporting discrepancies across contemporary articles within an incident:
- **Casualty Statistics**: Regex-based extraction of death counts and injury numbers. Distinguishes sequential updates (`TEMPORAL_UPDATE`) from contemporaneous discrepancies (`POTENTIAL_DIFFERENCE` / `UNRESOLVED`).
- **Financial Damages**: Currency-normalized loss ranges ($ millions/billions).
- **Status & Containment**: Detects opposing containment states (e.g., "contained" vs "spreading/uncontained").
- **Attribution Discrepancies**: Compares official government/emergency agency statements against eyewitness or speculative claims.

### 27.4 Breaking News Velocity & Independent Acceleration
- Deterministic velocity metric:
  $$V = \frac{N_{\text{independent}}}{3.0 \text{ hours}} \times \text{Multiplier}_{\text{telemetry}}$$
- Prevents breaking news spam from syndicated copies.
- Breaking states: `NORMAL`, `DEVELOPING`, `BREAKING` ($V \ge 1.0$), `MAJOR_DEVELOPING` ($V \ge 2.0$), `STABILIZING`.

### 27.5 Fact-First Explainable Ranking Architecture
Incident ranking score (0–100) is deterministically weighted:
- Corroboration Strength: 35%
- Impact Assessment: 25%
- Recency / Freshness: 20%
- Average Publisher Reliability: 10%
- Source Diversity: 10%

**Invariant**: User personalization preferences (Phase 13E) are calculated strictly as an additive presentation boost and never alter the underlying factual confidence or corroboration score of an event.

---

## 28. Geographic & Category Intelligence Engine (Phase 13M)

The Geographic & Category Intelligence Engine provides a deterministic, PostGIS-backed spatial and thematic aggregation layer over processed articles, publisher registries, and event corroboration snapshots.

```mermaid
flowchart TD
    subgraph Ingestion & Processing
        RawArticles[Collected Articles] --> ProcPipe[Processing Pipeline Phase 13I]
        ProcPipe --> ProcArticles[(processed_articles)]
        ProcPipe --> GeoRegistry[Geographic Knowledge Registry]
    end

    subgraph Geographic & Category Engine
        ProcArticles --> PostGISQueries[GeographicIntelligenceRepository PostGIS]
        PostGISQueries --> GeoEngine[GeographicIntelligenceEngine]
        PostGISQueries --> CatEngine[CategoryIntelligenceEngine]
        GeoRegistry --> GeoEngine
        EventSnaps[(event_corroboration_snapshots)] --> GeoEngine
        GeoEngine & CatEngine --> GeoService[GeographicIntelligenceService]
        GeoService --> Cache[(5-min In-Memory Cache)]
    end

    subgraph Delivery & Visualization
        Cache --> RESTControllers[GeographicIntelligenceController /api/v1/geographic-intelligence/*]
        RESTControllers --> WebUI[Midnight Orbit 2.0 NewsDrawer GeoTab]
        WebUI --> CesiumGlobe[CesiumJS Globe Fly-To]
    end
```

### 28.1 Administrative Hierarchy & Coverage Engine
Aggregation operates deterministically across four administrative tiers:
1. **Global (`CoverageDto`)**: Global totals, coverage rates, active countries/publishers, and category distributions.
2. **Sovereign Countries (`CountryCoverageDto`)**: ISO 3166-1 alpha-2 resolution, sovereign article counts, independent publisher diversity, and freshness state.
3. **States / Provinces (`RegionCoverageDto`)**: Sub-national administrative units.
4. **Cities (`CityCoverageDto`)**: Urban centers with verified centroid coordinates.

- **Freshness Classification**:
  - `FRESH`: Latest report published within 6 hours.
  - `RECENT`: Latest report published within 24 hours.
  - `DORMANT`: Latest report published over 24 hours ago.
  - `UNOBSERVED`: 0 processed articles.

- **Core Invariant**:
  $$\text{News Volume} \neq \text{Incident Frequency or Risk}$$
  Every coverage response and UI view provides an unambiguous audit disclaimer to prevent bias:
  *"News coverage volume reflects reporting density and publisher presence, not real-world incident frequency or human risk."*

### 28.2 14 Canonical Category Taxonomies
Standardized mapping across 14 deterministic categories without non-deterministic AI:
`POLITICS_GOVERNMENT`, `BUSINESS_ECONOMY`, `BANKING_FINANCE`, `TECHNOLOGY_AI`, `SCIENCE_SPACE`, `HEALTH`, `ENVIRONMENT_CLIMATE`, `DISASTERS_ACCIDENTS`, `GEOPOLITICS_DEFENSE`, `ENERGY_INFRASTRUCTURE`, `EDUCATION`, `SPORTS`, `ENTERTAINMENT`, `CRIME_PUBLIC_SAFETY`.

- **Primary vs. Secondary Classification**: Articles are indexed under one primary category and zero or more secondary categories based on strict keyword density thresholds.
- **Geographic Category Spread**: Aggregates categorical concentration per country and administrative zone.

### 28.3 Spatial PostGIS Discovery & Cross-Border Intelligence
- **Nearby Incident Discovery (`ST_DWithin`)**:
  Uses geodesic distance calculations on PostGIS geography:
  ```sql
  ST_DWithin(
    geom::geography,
    ST_SetSRID(ST_MakePoint(:lon, :lat), 4326)::geography,
    :radiusMeters
  )
  ```
- **Ambiguous & Uncertain Locations**: Articles without verified geographic coordinates are marked `UNCERTAIN` and never assigned synthetic or fabricated coordinates (Null Island coordinates `0.0, 0.0` are strictly rejected).
- **Cross-Border Clusters**: Detects incidents whose corroboration snapshot spans $\ge 2$ distinct sovereign countries or whose spatial footprint intersects international borders.

---

## 29. Personalized News Discovery & Relevance Engine (Phase 13N)

Phase 13N adds an explainable, privacy-preserving personalized discovery layer over EARTHPULSE's real archive (`processed_articles`), live provider feeds (`NewsService`), and event intelligence clusters (`EventIntelligenceService`).

```mermaid
flowchart LR
    LocalStorage[Browser localStorage earthpulse_news_preferences_v1] -->|Stateless Request| API[POST/GET /api/v1/news/personalized]
    DB[(PostgreSQL processed_articles)] --> NeutralCache[Neutral Candidate Pool Cache]
    LiveFeeds[NewsService GDELT / TheNewsAPI] --> NeutralCache
    Clusters[EventIntelligenceService] --> NeutralCache
    NeutralCache --> Engine[PersonalizedRelevanceEngine]
    API --> Validator[PersonalizedPreferenceValidator] --> Engine
    Engine -->|Factual + Isolated Boost + Reasons| UI[NewsDrawer For You & Globe Integration]
```

### 29.1 Strict Privacy & Cache Isolation Guarantees
- **Zero Server-Side User Profiles**: Preferences remain strictly client-side in `localStorage` and are transmitted statelessly per request (`POST /api/v1/news/personalized` avoids exposing preferences in URL logs).
- **Neutral Candidate Pool Caching**: Shared backend caching stores strictly unpersonalized `CandidateArticle` records keyed only by objective parameters (`timeRange:country:topic:query`), never user preferences.
- **No-Store Transport**: Discovery HTTP responses enforce `Cache-Control: no-store`.

### 29.2 Factual Integrity & Ordering Invariants
- **Immutable Factual Signals**: Personalization never modifies `corroborationCount`, `corroborationStrength`, `publisherReliabilityScore`, `breakingNewsState`, `isBreaking`, `eventImpactScore`, or `factualScore`.
- **Chronological Latest Mode**: `sortBy=latest` forces `personalizationBoost = 0.0` and preserves strict publication-time descending ordering.
- **Locality Hierarchy**: Explicit city-level discovery preserves `LOCAL > REGIONAL > NATIONAL > UNCERTAIN` before personalized scoring within tiers.

---

## 30. First-Party Global News API & Frontend Integration (Phase 13O)

Phase 13O makes EARTHPULSE's own PostgreSQL intelligence archive the sole source of truth for the primary Global News experience, eliminating dependency on external GDELT rate limits for primary news delivery.

```mermaid
flowchart LR
    RSS[Phase 13H RSS Collector] --> Collected[(collected_articles)]
    Crawler[Phase 13K Scrapy Crawler] --> Collected
    Collected --> Proc[Phase 13I ProcessingCoordinator]
    Proc -->|Writes| Processed[(processed_articles)]
    Proc -->|ArticlesProcessedEvent| Evict[Auto Cache Eviction]
    Evict --> FeedCache[Discovery & Feed Caches]
    API[GET/POST /api/v1/news/feed] --> FirstParty[FirstPartyFeedService]
    FirstParty --> Discovery[PersonalizedDiscoveryService]
    Discovery --> Processed
    UI[NewsDrawer Global News UI] --> API
```

### 30.1 First-Party Provenance & Cache Coherency
- **Single-Query Provenance Fetch**: `ProcessedArticleRepository` eagerly joins `publisher`, `source`, and `collectedArticle` via `LEFT JOIN FETCH`, exposing `sourceName`, `publishedAtConfidence`, `collectedAt`, and `provider` (`earthpulse-rss` or `earthpulse-crawler`) without N+1 queries.
- **Zero Silent GDELT Fallback**: If PostgreSQL holds zero processed articles, `/api/v1/news/feed` returns `status="EMPTY"` (or `"NO_MATCHES"` when filters exclude stored articles) without falling back to GDELT or generating synthetic items.
- **Event-Driven Visibility**: Completing any processing batch publishes `ArticlesProcessedEvent`, evicting caches across `PersonalizedDiscoveryService`, `FirstPartyFeedService`, `GeographicIntelligenceService`, and `EventIntelligenceService`.

### 30.2 Operational Telemetry Contract (`/api/v1/news/feed/status`)
- Reports `activePublishersCount`, `allowedPublishersCount`, `healthySourcesCount`, `totalSourcesCount`, `totalCollectedArticles`, `totalProcessedArticles`, `pendingProcessingCount`, `failedProcessingCount`, `lastSuccessfulCollectionAt`, `lastSuccessfulProcessingAt`, `latestArticlePublishedAt`, `dataFreshness` (`FRESH`, `RECENT`, `DORMANT`, `UNOBSERVED`), `lastCollectionStatus`, `lastCollectionError`, `collectionInProgress`, and `processingDelayed`.

---

## 31. Backend-Independent Scheduled Pipeline & Reliability Hardening (Phase 13P)

Phase 13P eliminates manual local workflow dependencies by unifying bounded Scrapy crawling, RSS/API collection, and article processing inside `.github/workflows/news-collector.yml` while maintaining strict source isolation and lease recovery in PostgreSQL.

```mermaid
flowchart TD
    GHA[GitHub Actions cron 7,37 * * * *] --> Secrets[Normalize DB Secrets jdbc/postgresql]
    Secrets --> Scrapy[Python Scrapy --mode ALL --timeout 90 continue-on-error]
    Scrapy -->|PERMITTED_HTML| Collected[(PostgreSQL collected_articles)]
    Scrapy --> JavaColl[Java SCHEDULED Collector RSS/Atom/API]
    JavaColl -->|SKIP LOCKED + Retry-After| Collected
    JavaColl -->|runProcessingAfterCollection=true| Proc[ProcessingCoordinator Drain]
    Proc -->|Writes| Processed[(PostgreSQL processed_articles)]
    Proc -->|ArticlesProcessedEvent| Exit[Clean JVM Shutdown]
    WebAPI[Spring Boot Web API] --> Processed
```

### 31.1 Source Ownership & Failure Isolation
- **Protocol Ownership**: Java `PublisherSourceRepository` (`findDueSourceIdsForUpdate`, `countDueSources`) claims strictly `RSS`, `ATOM`, and `OFFICIAL_API` sources; `PERMITTED_HTML` web sources are crawled solely by the Python Scrapy microservice (`services/crawler`).
- **Stream & Rate-Limit Safety**: `PublisherSourceFetcher` drains/closes non-2xx HTTP streams and parses both numeric and RFC 1123 `Retry-After` headers across `429` and `503` responses into adaptive cooldowns.
- **Crawler Resilience**: `CrawlCoordinator` skips non-production loopback/example targets in `--mode ALL` and falls back to `NewsListingSpider` when configured sitemaps yield zero articles within remaining budget.

### 31.2 Truthful Workflow & Freshness Telemetry
- `/api/v1/news/feed/status` separates `lastWorkflowExecutedAt` (latest run attempt, including failures), `lastSuccessfulCollectionAt` (latest `COMPLETED` run), `lastCollectionWorkerId`, `lastCollectionExecutionMode`, `lastRunSourcesSucceeded`, `lastRunSourcesFailed`, and `dueSourcesCount` (collection backlog). See [`operations-backup-recovery.md`](operations-backup-recovery.md) for backup and recovery procedures.

---

## 32. Publisher Coverage Expansion & Policy-Compliant Onboarding (Phase 13R)

Phase 13R expands operational multi-publisher ingestion while preserving strict compliance with `robots.txt` (`EarthPulseBot/1.0`), HTTP `403`/`404` boundaries, no-redirect SSRF health probes, and wire attribution separation.

- **Idempotent Registry Expansion (`V9__phase_13r_publisher_expansion.sql`)**: Existing cloud and local databases populated prior to Phase 13R automatically receive the newly verified India publishers (`The Indian Express`, `Hindustan Times`, `Times of India`), repaired canonical HTTP `200` feed URLs (`Deccan Herald`, `Scroll.in`, `The Better India`, `Guardian Environment`, `SCMP Asia News`), activation of 17 policy-verified `ALLOWED` publishers (`28` RSS + `1` `PERMITTED_HTML`), and explicit deactivation of verified `403`/`404`/`RESTRICTED` sources.
- **Strict Wire Attribution (`PersonalizedDiscoveryService.java`)**: Syndicated wire matches preserve `deduplicatedWireCount` without inflating `corroborationCount` (`SINGLE_SOURCE = 1` unless corroborated by independent reporting).
- **Scheduled Batch Sizing (`.github/workflows/news-collector.yml`, `CollectionProperties.java`)**: Collection `batchSize` defaults to `25` (`30` in GitHub Actions) and Stage 3 processing drains `200` articles per sub-batch so full 28-source collection cycles reach `0 PENDING` within one workflow execution.

---

## 33. Near-Real-Time Delivery & Freshness Optimization (Phase 13S)

Phase 13S tightens end-to-end delivery latency cleanly inside existing modular monolith boundaries while preserving strict `robots.txt` politeness, anti-wire-inflation safeguards, and cache isolation:

- **Yield-Aware Adaptive Source Scheduling (`CollectionScheduler.java`)**: Adjusts next poll intervals per source using newly accepted article yield (`5m` frequent tier for high-churn trusted RSS feeds yielding new articles, `15m` standard, `1.5x` backoff up to `60m` on consecutive zero-new HTTP `200`/`304` responses, and strict `>= 30m` HTML crawl / `crawlDelaySeconds` floors).
- **Deduplication-Aware Breaking Velocity (`PersonalizedRelevanceEngine.java`)**: Evaluates 3-hour independent publisher arrival velocity (`DEVELOPING`, `BREAKING`, `MAJOR_DEVELOPING`) strictly across non-wire outlets so syndicated clones never inflate corroboration or breaking alerts, while keeping personalization and `Latest News` ordering isolated.
- **Cross-Process Watermarks & Honest Freshness Telemetry (`FirstPartyFeedService.java`, `PersonalizedDiscoveryService.java`, `NewsDrawer.tsx`)**: Checks `processed_articles` count + `MAX(processedAt)` + latest collection run timestamps every `5s` (`15s` status TTL), computes real measured latencies/ages without fabrication, surfaces `FRESH`/`RECENT`/`STALE`/`ERROR`/`UNOBSERVED` states, and refreshes open `Live Intelligence` drawers every `60s` (`15s` during pending drain) when visible.

---

## 34. First-Party Location News Migration (Phase 13T)

Phase 13T completes the elimination of GDELT dependencies from Location News inside `EnvironmentalDetailPanel.tsx`:

- **Dedicated Location Endpoint (`GET /api/v1/news/feed/location`)**: Reuses `FirstPartyFeedController`, `FirstPartyFeedService`, and `PersonalizedDiscoveryService` with targeted JPQL (`findLocationMatchedWithPublisherAfter`) plus PostGIS GiST radius queries (`ST_DWithin` via `findIdsWithinRadiusAfter`), supporting arbitrary ISO countries (e.g., `IR`, `IS`, `IN`, `GB`, `US`), `24h`/`48h`/`7d` windows, categories, and stateless personalization.
- **Strict Hierarchical Ranking (`PersonalizedRelevanceEngine.java`)**: Classifies using `GeographicRelevanceEngine`, structured city/state/country fields, and non-centroid spatial checks (`<= 80 km` for city-level points), ranking strictly `LOCAL > REGIONAL > NATIONAL` and filtering out unrelated global articles (`NO_MATCHES` when none qualify).
- **Truthful Frontend States (`EnvironmentalDetailPanel.tsx`, `api.ts`)**: Calls strictly `fetchFirstPartyLocationNews()`, eliminates GDELT cooldown banners/timers, preserves Atmosphere/Weather panels cleanly, and shows publisher name, source name, `EXACT`/`ESTIMATED` timestamp confidence, and `FRESH`/`RECENT`/`STALE`/`ERROR`/`UNOBSERVED` pipeline status.
















# EARTHPULSE Development Roadmap

This roadmap outlines the systematic development lifecycle for EARTHPULSE from initial architecture to global production readiness.

---

## Roadmap Overview

```mermaid
flowchart LR
    P0["Phase 0: Foundation"] --> P1["Phase 1: Cinematic Earth"]
    P1 --> P2["Phase 2: Backend & DB"]
    P2 --> P3["Phase 3: Ingestion & Veracity"]
    P3 --> P4["Phase 4: Geo Exploration"]
    P4 --> P5["Phase 5: Weather & Disasters"]
    P5 --> P6["Phase 6: Multi-Domain Pulse"]
    P6 --> P7["Phase 7: Cinematic Experience"]
    P7 --> P8["Phase 8: Location Search & Navigation"]
    P8 --> P9["Phase 9: Selected City Weather Intelligence"]
    P9 --> P10["Phase 10: Weather Globe Visualizations"]
    P10 --> P11["Phase 11: GDELT News Intelligence"]
    P11 --> P12A["Phase 12A: News Recovery & Layer Cleanup"]
    P12A --> P12B["Phase 12B: Global Geographic Search"]
    P12B --> P12C["Phase 12C: Adaptive Geographic Labels"]
    P12C --> P12D["Phase 12D: Precision Globe Navigation"]
    P12D --> P12E["Phase 12E: Context-Aware Geographic Labels"]
    P12E --> P13A["Phase 13A: Global News Reliability"]
    P13A --> P13B["Phase 13B: Event Correlation Engine"]
    P13B --> P13C["Phase 13C: Location-Based News Intelligence"]
    P13C --> P13D["Phase 13D: Global News Intelligence"]
    P13D --> P13E["Phase 13E: Personalized News Intelligence"]
    P13E --> P13C3["Phase 13C.3: Multi-Provider News Intelligence"]
    P13C3 --> P13F["Phase 13F: Advanced Event Intelligence"]
    P13F --> P13G["Phase 13G: Publisher Discovery & Source Registry"]
    P13G --> P13H["Phase 13H: Independent News Ingestion Engine"]
    P13H --> P13I["Phase 13I: News Processing & Intelligence Pipeline"]
    P13I --> P13J["Phase 13J: Historical News Archive"]
    P13J --> P14["Phase 14: Geofences & User Dossiers"]
```

---

## Phase 0: Foundation (Completed)
**Goal:** Establish a clean, secure, maintainable monorepo foundation with independently buildable services, containerized infrastructure, and verifiable health status.
- [x] Monorepo structure (`apps/web`, `services/api`, `infrastructure/docker`, `docs`, `scripts`)
- [x] Next.js App Router with TypeScript & Tailwind CSS in `apps/web`
- [x] Midnight Orbit design system tokens configured
- [x] Java 21 LTS + Spring Boot 3.3.x Maven service in `services/api`
- [x] Verified health endpoints: `GET /api/v1/health` and `/actuator/health`
- [x] Pinned PostgreSQL 16 + PostGIS 3.4 Docker Compose environment
- [x] Strict security configuration, sanitized `.env.example`, and comprehensive `.gitignore`
- [x] Independent CI workflows and foundational documentation

---

## Phase 1: Cinematic Earth and Visual Experience (Completed)
**Goal:** Render a high-performance, realistic 3D Earth with atmospheric lighting and smooth camera navigation.
- [x] Implement CesiumJS / WebGL viewport within `apps/web/src/components/globe`
- [x] Client-side dynamic loading preventing SSR WebGL execution with WebGL capability fallback
- [x] Token-free Esri World Imagery & Natural Earth base textures + optional Cesium Ion support
- [x] Atmospheric cyan rim lighting (`#35D8FF`) and subtle deep space Tycho starfield
- [x] Responsive camera flight controls, inertia damping, and mobile touch gestures
- [x] Day/night terminator shading matching authentic sun position
- [x] Interactive simulated demo event pins with smooth camera flight and detail panel / bottom sheet
- [x] Collapsible active telemetry drawer with multi-category filtering
- [x] Compact temporal HUD and live WGS84 coordinate readouts

---

## Phase 2: Spatial Backend & Database Integration (Completed)
**Goal:** Connect the Spring Boot API to PostgreSQL/PostGIS with spatial data modeling and connect the frontend to real API contracts.
- [x] Configure Spring Data JPA, Hibernate Spatial, and PostgreSQL/PostGIS in Docker Compose
- [x] Implement Flyway migration `V1__init_spatial_schema.sql` with GiST spatial indexing on WGS84 `Point(lon, lat, 4326)`
- [x] Build spatial entity model `EventEntity` with audit timestamps, enums for `Category`, `Severity`, and `VeracityTier`
- [x] Implement versioned spatial REST endpoints with input validation and structured error envelopes:
  - `GET /api/v1/events` (paginated, sorted by `eventTime DESC`, category and time filtering)
  - `GET /api/v1/events/{id}` (single event lookup with structured 404 response)
  - `GET /api/v1/events/viewport` (spatial bounding box query with antimeridian crossing support and result limit)
  - `GET /api/v1/categories` (supported intelligence categories metadata)
- [x] Implement idempotent development demo seeder conditioned on `earthpulse.seed-demo-data: true`
- [x] Develop typed frontend API client in `apps/web/src/lib/api.ts` with graceful fallback to fixture dataset
- [x] Add live backend connectivity status pill to frontend Header ("PostGIS API Live" vs "Fallback Fixture Mode")
- [x] Comprehensive test suite: 27 backend JUnit 5 / MockMvc tests and frontend Vitest suite passing

---

## Phase 3: Real-World Data Ingestion & Deduplication (Completed)
**Goal:** Implement the production-minded real-world data ingestion pipeline connecting authoritative feeds to the PostGIS event system.
- [x] Schema Migration `V2__add_ingestion_and_source_tracking.sql` adding `source_id`, `external_id`, unique partial index for deduplication, and `ingestion_source_status` operational table
- [x] Ingestion Adapter Interface (`IngestionSourceAdapter`) and normalized record representation (`NormalizedEventRecord`)
- [x] Official Source Adapter 1: **USGS Earthquake Hazards Program** (`UsgsEarthquakeAdapter`) with magnitude filtering, focal depth calculation, review status to veracity mapping, and coordinate validation
- [x] Official Source Adapter 2: **GDACS UN/EU Disaster Alerts** (`GdacsDisasterAdapter`) covering Tropical Cyclones, Floods, Volcanoes, Earthquakes, and Wildfires with alert-level severity mapping and UN OCHA/EC attribution
- [x] Transactional, idempotent upsert engine in `IngestionService` preventing duplicate records and safely updating existing events without overwriting editorial decisions
- [x] Concurrency locking preventing overlapping executions for the same source feed
- [x] Isolated error handling ensuring single feature or feed failures never crash other sources
- [x] Operational observability endpoint: `GET /api/v1/ingestion/sources` and on-demand trigger `POST /api/v1/ingestion/sources/{sourceId}/trigger`
- [x] Periodic background polling runner (`IngestionScheduler`) with per-source configuration and safe development defaults
- [x] Frontend telemetry integration: Live event counters in header, real source attribution with external report links in detail panel, and telemetry refresh in active drawer
- [x] Automated test suite: 41 backend JUnit 5 tests, 9 frontend Vitest tests, 0 lint warnings, and Next.js 14 production build passing

---

## Phase 4: Live Intelligence Experience (Completed)
**Goal:** Transform EARTHPULSE into a polished, responsive, globe-first planetary intelligence experience with authentic situation summaries, multi-dimensional filtering, and decluttered 3D spatial visualization.
- [x] Authentic situation summary endpoint `GET /api/v1/events/summary` providing 24h earthquake counts, active multi-hazard counts, severity breakdowns, and temporal bounds
- [x] Multi-dimensional spatial event query extensions supporting `category`, `severity`, `sourceId`, and `isSimulatedDemo`
- [x] Translucent, non-intrusive `GlobalSituationSummary` HUD displaying live planetary telemetry, critical alerts, and upstream feed freshness
- [x] Multi-dimensional filter engine (`apps/web/src/features/events/filterTypes.ts`) supporting search terms, categories, severities, time ranges (24h/7d/30d/all), source feeds, and data provenance (real-world vs demo)
- [x] Category- and severity-aware Cesium marker visualization with offscreen canvas rendering, radial atmospheric glow, and zero-latency caching
- [x] Clear visual distinction between authentic real-world telemetry (solid concentric radar pips) and simulated demo fixtures (dashed/segmented advisory rings)
- [x] Orbital distance-based LOD decluttering using `Cesium.NearFarScalar` and `DistanceDisplayCondition` to cull minor markers at deep orbital altitudes
- [x] Elevated visual selection state with glowing dashed reticle ring (`#35D8FF`)
- [x] Responsive layout with compact navigation, collapsible telemetry drawer, expandable mobile bottom sheet, and non-conflicting touch gestures
- [x] Multi-timestamp provenance lifecycle in `EventDetailPanel`: Occurred UTC, Published UTC, and Ingested UTC
- [x] Interactive `TimeScrubberHUD` with time range selectors, real-time UTC clock, and WGS84 camera coordinates
- [x] Robust offline fallback computing deterministic summary metrics directly from local fixtures when remote API is unreachable
- [x] Comprehensive test suite: 44 backend JUnit 5 tests, 18 frontend Vitest tests, 0 ESLint errors, and clean Next.js 14 production build

---

## Phase 5: Global Intelligence Expansion (Completed)
**Goal:** Expand EARTHPULSE beyond initial earthquake and disaster feeds by adding authoritative global environmental and space weather sources, extending the event domain model with forward-only Flyway migrations, and preserving reliability and the Midnight Orbit aesthetic.
- [x] Schema Migration `V3__extend_event_model_for_global_intelligence.sql`: Forward-only migration adding `event_type`, `lifecycle_status`, `valid_from`, `valid_until`, `scheduled_time`, `raw_severity`, `measurement_value`, and `measurement_unit` with B-tree indexing on `lifecycle_status`, `event_type`, and validity timestamps.
- [x] Domain Entity & Ingestion Record Extension: Updated `EventEntity`, `NormalizedEventRecord`, `IngestionService`, and `EventResponse` with full backward compatibility and idempotent upsert protection.
- [x] Authoritative Source Adapter 3: **NASA EONET v3** (`NasaEonetAdapter`) ingesting global open natural events across Wildfires, Severe Storms, and Volcanoes with numeric measurements (`acres`, `kts`), category routing (`WEATHER`, `DISASTER`), and open/closed lifecycle status.
- [x] Authoritative Source Adapter 4: **NOAA Space Weather Prediction Center** (`NoaaSwpcAdapter`) ingesting real-time alerts for Geomagnetic Storms (`G1-G5`), Solar Radiation Storms (`S1-S5`), and Radio Blackouts (`R1-R5`) in the `SPACE` category with ionospheric altitude (400 km).
- [x] Authoritative Source Adapter 5: **NOAA National Weather Service Alerts** (`NoaaNwsAdapter`) ingesting active severe weather warnings (Flash Floods, Tornadoes, Severe Thunderstorms, Hurricanes), extracting polygon centroids without fabricating coordinates, and tracking time-bounded alert validity windows (`validFrom` → `validUntil`).
- [x] Polling Scheduler & Configuration: Configured properties and scheduling in `application.yml` and `IngestionScheduler` for NASA EONET, NOAA SWPC, and NOAA NWS with non-overlapping execution locks.
- [x] Frontend Model & DTO Integration: Extended `EarthPulseEvent` interface, `mapDtoToEvent`, `demoEvents` fixtures, and `filterTypes` with the new intelligence fields.
- [x] UI Intelligence Enhancements: Updated `EventDetailPanel` with lifecycle status chips, time-bounded alert validity windows, raw severity badges, and physical measurement metrics (`acres`, `kts`, `G3`, etc.).
- [x] Advanced Filter Source Selectors: Updated `EventListDrawer` to filter across all 5 authoritative sources (`usgs-earthquakes`, `gdacs-disasters`, `nasa-eonet`, `noaa-swpc`, `noaa-nws`).
- [x] Comprehensive Automated Verification: 56 backend JUnit 5 / MockMvc tests, 19 frontend Vitest unit/integration tests, 0 ESLint warnings, and clean Next.js 14 production build.

---

## Phase 6: Weather & Environmental Intelligence (Completed)
**Goal:** Add a robust Weather & Environmental Intelligence layer that works seamlessly with the existing 3D Cesium globe and modular Spring Boot backend.
- [x] Open-Meteo Global Weather Integration (`OpenMeteoWeatherClient`): Real-time numerical weather prediction (temperature, apparent temperature, relative humidity, wind speed and direction, precipitation, cloud cover, and WMO condition codes) via `GET /api/v1/weather/point`.
- [x] Open-Meteo Air Quality Integration (`OpenMeteoAirQualityClient`): Atmospheric chemical transport model estimates (Copernicus CAMS) providing PM2.5, PM10, European AQI, US AQI, and gaseous pollutants with explicit non-station disclaimers via `GET /api/v1/weather/air-quality`.
- [x] OpenAQ Ground-Monitoring Network (`OpenAqClient`): Terrestrial physical air monitoring stations isolated behind optional `OPENAQ_API_KEY` with graceful disabled status via `GET /api/v1/weather/ground-stations`.
- [x] RainViewer Global Weather Radar (`RainViewerClient`): Precipitation radar reflectivity timeline metadata and Cesium-compatible XYZ tile URL schema (`https://tilecache.rainviewer.com/v2/radar/{path}/256/{z}/{x}/{y}/2/1_1.png`) via `GET /api/v1/weather/radar-timeline`.
- [x] India Meteorological Department Alerts (`ImdClient`): Official government weather bulletins and district hazard warnings isolated behind optional `IMD_API_KEY` via `GET /api/v1/weather/india-alerts`.
- [x] Resilient Combined Context Endpoint: `GET /api/v1/weather/context?lat={lat}&lon={lon}` combining all environmental domains with isolated error boundaries and non-blocking fallbacks.
- [x] Coordinate-Bounded In-Memory Caching (`WeatherCacheService`): Strictly enforced 1,000 capacity ceiling with LRU + TTL eviction and 0.01° coordinate binning (~1.1 km resolution).
- [x] Globe Layer Toolbar (`GlobeLayerControls`): Interactive layer toggles on the 3D globe for Events, Rain Radar (dynamic Cesium imagery overlay at 0.65 opacity), and Atmospheric Inspector cues.
- [x] Contextual Location Intelligence Panel (`EnvironmentalDetailPanel`): Responsive slide-out panel triggered on ellipsoid globe clicks or event epicenter inspection, featuring live weather metrics, 12h forecast scrubbers, AQI gauges, and full provider attribution.
- [x] Comprehensive Automated Verification: 82 backend JUnit 5 / MockMvc tests, 23 frontend Vitest unit/integration tests, 0 ESLint warnings, and clean Next.js 14 production build.

---

## Phase 7: Premium Cinematic Experience & UI/UX Redesign (Completed)
**Goal:** Redesign EARTHPULSE into a beautiful, cinematic, intuitive global observation experience with refined dark surfaces, restrained ice-cyan accents, simplified header with location search, dominant 3D globe presentation, elegant information panels, and zero implementation jargon.
- [x] Midnight Orbit 2.0 Design Tokens: Deep charcoal-black background (`#080B10`), card surfaces (`#121A24`), elevated surfaces (`#192330`), subtle blue-grey borders (`#293545`), and restrained ice cyan primary accent (`#75D8E8`).
- [x] Simplified, Balanced Header (`Header.tsx`): Prominent location search field, Weather entry, Events entry, compact Layers dropdown, data sources attribution modal, and discreet live event indicator.
- [x] Global Location & Incident Search (`LocationSearch.tsx`): Real-time zero-latency search matching top global metropolises across all continents and active events with smooth camera flight (`viewer.camera.flyTo`) and automated weather inspection.
- [x] Dominant 3D Globe Viewport: De-cluttered main viewport, reduced floating element footprint, unified HUD controls on the bottom-right, and unobtrusive `GlobalSituationSummary` overview.
- [x] Redesigned Information Panels:
  - `EventDetailPanel.tsx`: Clear typography, formatted physical measurements, alert validity schedules, expandable technical metadata, and explicit "Data source" provenance.
  - `EnvironmentalDetailPanel.tsx`: Human-friendly weather conditions, 12h forecast horizontal strip, AQI meter, CAMS atmospheric model disclaimer, and ground station telemetry.
  - `EventListDrawer.tsx`: Renamed to "Global Events", responsive drawer design, quick search filter, category pills, and advanced multi-dimension filters.
- [x] Elimination of Technical Implementation Jargon: Removed internal database and phase badges (`PHASE 4: LIVE INTELLIGENCE`, `PostGIS Feeds Live`, `POSTGIS SPATIAL EVENTS`, `ACTIVE TELEMETRY`, `PLANETARY SITUATION`).
- [x] Verification Suite: 82 backend JUnit tests passing, 29 frontend Vitest tests passing, 0 ESLint errors/warnings, and clean Next.js 14 production build.

---

## Phase 8: Global Location Search, Adaptive City Labels & Globe Navigation (Completed)
**Goal:** Implement reliable global location search, intuitive globe navigation, adaptive 3D city labels with multi-tier LOD, and location selection interactions across the globe and header.
- [x] Hierarchical Location Type Modeling (`locationTypes.ts`): Typed definitions for `LocationType` (`country`, `region`, `city`, `town`, `point`), WGS84 bounding validations (`isValidCoordinate`), subtitle formatting with disambiguation, and altitude tuning constants (`VIEW_ALTITUDES_KM`).
- [x] Curated Global Metropolises & Secondary Hubs (`globalLocations.ts`): Expanded dataset covering primary Indian cities (Mumbai, Delhi, Pune, Bengaluru, Chennai, Jaipur) and global hubs (London, New York, Tokyo, Dubai, Singapore, Sydney, etc.) with multi-tier LOD classification and population figures.
- [x] Open-Meteo Geocoding Integration (`geocodingService.ts`): Real-time remote geocoding with 300ms debouncing, `AbortController` cancellation, GeoNames feature code translation (`PCLI`, `ADM1`, `PPLA`, `PPLC`, `PPL`), and resilient error handling.
- [x] Hybrid Search Component (`LocationSearch.tsx`): Instant local matching merged with remote geocoding, region/country badges for geographic disambiguation, keyboard navigation (Arrow keys, Enter, Escape), loading spinner, and clear input controls.
- [x] Adaptive 3D City Labels (`CesiumGlobe.tsx`): Integrated Cesium `LabelCollection` and `PointPrimitiveCollection` with distance-based level-of-detail (Tier 1 Megacities: up to 30,000 km, Tier 2 Regional Hubs: up to 9,000 km, Tier 3 Towns/Cities: up to 3,000 km) and toggleable visibility via globe layer controls.
- [x] Smooth Camera Flight & Interaction: Hierarchical altitude-based camera flight with duplicate flight loop prevention, independent city label picking without event marker collisions, and globe ellipsoid click inspection.
- [x] Reset & HUD Controls: Global camera reset ("Global View") re-centering on orbital perspective (18,000 km) and resetting selection states.
- [x] Comprehensive Verification: 39 passing Vitest tests (10 new Phase 8 unit/integration tests), 0 ESLint warnings, and verified Next.js 14 production build.

---

## Phase 9: Selected City Weather Intelligence (Completed)
**Goal:** Implement a dedicated, responsive selected-location weather intelligence experience displaying current conditions, 7-day forecast, hourly progression, and air quality with Midnight Orbit 2.0 aesthetics and zero fake data.
- [x] Backend Daily Forecast & Day/Night Integration:
  - Extended `WeatherResponse.java` and `OpenMeteoWeatherClient.java` with 7-day daily forecasts (`dailyForecast`), daily maximum/minimum temperatures, precipitation probability max, and day/night context (`isDay`).
  - Added unit and MockMvc integration tests in `OpenMeteoWeatherClientTest.java` and `WeatherControllerTest.java`.
- [x] Resilient Frontend Atmospheric Types & Fetchers (`api.ts`):
  - Updated `WeatherDto` interface with `isDay` and `dailyForecast` array.
  - Reused existing endpoints: `/api/v1/weather/point`, `/api/v1/weather/air-quality`, `/api/v1/weather/context`.
- [x] Request Sequence & Race Condition Protection (`page.tsx`):
  - Added incremental request sequence tracking (`envReqIdRef`) ensuring late network responses from obsolete location selections are cleanly discarded.
  - Maintained `AbortController` cancellation for in-flight requests.
- [x] Disambiguated Globe & Pin Interaction (`CesiumGlobe.tsx`):
  - Isolated city label picking (`city-*`) from incident marker clicks and general ellipsoid coordinate inspection.
  - Prevented redundant location overrides when selecting city labels on the 3D globe.
- [x] Refined Weather Intelligence Panel (`EnvironmentalDetailPanel.tsx`):
  - Current conditions: Prominent temperature in °C, feels-like metric, WMO condition text, day/night context indicator, humidity, wind speed with cardinal compass bearing (`getWindDirectionCardinal`), and precipitation.
  - Forecast: Tabbed interface featuring 7-day daily outlook with readable dates/weekdays (`formatDailyDate`), high/low temperature ranges, rain probability, and 12-hour hourly strip.
  - Air Quality: USAQI & European AQI meters, semantic category badges (`getAqiCategory`), fine particulate metrics (PM2.5, PM10, O₃, NO₂), explicit Copernicus CAMS chemical transport model estimate disclaimer, and OpenAQ ground station telemetry status.
  - Restrained loading states, error cards with retry buttons, and smooth responsive layout (floating card on desktop, bottom sheet on mobile).
- [x] Comprehensive Automated Verification: 82 backend JUnit tests passing, 48 frontend Vitest tests passing (9 new Phase 9 tests), 0 ESLint warnings, and clean Next.js 14 production build.

---

## Phase 10: Weather-Driven Globe Animations & Environmental Visualization (Completed)
**Goal:** Implement data-driven globe weather visualizations including dynamic Doppler radar animation loops, timeline scrubbing, dBZ reflectivity legends, and authentic localized atmospheric wind vector beacons without fabricating synthetic global fields.
- [x] Precipitation Radar Overlay & Time Scrubbing (`RadarTimelineHUD.tsx`):
  - Interactive radar player with play/pause animation loop (1.2s cadence across historical frames), step forward/back, and range scrubber.
  - Live relative time readouts ("Live / Latest", "-20 min", "-1h 20m") and UTC timestamps.
  - User-adjustable overlay opacity controls (40%, 65%, 85%, 100%) mapped directly to Cesium imagery layer alpha.
  - Collapsible universal radar reflectivity scale legend (15-30 dBZ Light to >60 dBZ Severe / Hail).
  - Clean imagery layer replacement in Cesium preventing memory leaks and layer accumulation.
- [x] Data-Gated Atmospheric Wind Vector & Weather Beacon (`CesiumGlobe.tsx`, `radarUtils.ts`):
  - Truth in Data Principle: Strictly avoided fabricating synthetic global wind streamlines in the absence of dense spatial GRIB2 vector grids.
  - Modeled authentic localized atmospheric wind vectors at selected coordinates using spherical geodesic projection (`calculateWindVectorEndpoint`).
  - Rendered 3D polyline arrow material (`Cesium.PolylineArrowMaterialProperty`) in ice cyan (or amber for winds > 40 km/h) aligned with true wind flow away from source bearing.
  - Elevated 3D atmospheric weather beacon showing real-time temperature, condition, and wind bearing/speed.
  - Preserved complete independence between weather entities and global incident markers.
- [x] Layer Controls & Navigation Integration (`GlobeLayerControls.tsx`, `Header.tsx`, `page.tsx`):
  - Added "Wind Vector" toggle in floating globe controls and Header Layers dropdown.
  - Integrated `RadarTimelineHUD` floating on the bottom-left of the viewport when Rain Radar is active.
- [x] Verification Suite: 82 backend JUnit tests passing, 56 frontend Vitest tests passing (8 new Phase 10 tests), 0 ESLint warnings, and verified Next.js 14 production build.

---

## Phase 11: GDELT Global & India News Intelligence (Completed)
**Goal:** Deliver authoritative global and regional open-source news intelligence powered by GDELT DOC 2.0 with bounded caching, upstream rate-limiting protection, and permanent cleanup of obsolete weather providers.

- [x] Safe IMD Removal & Weather Provider Cleanup:
  - Permanently removed obsolete IMD references, configuration, disabled code, tests, and documentation.
  - Retained Open-Meteo as the permanent primary weather provider, RainViewer for precipitation radar, and OpenAQ for physical ground monitoring.
- [x] Resilient GDELT DOC 2.0 Backend Integration:
  - Created `GdeltNewsClient` with built-in rate-limiting throttle (min 5.2s interval) to respect GDELT's upstream 1 req / 5s policy.
  - Implemented defensive response handling: safely parses plain-text rate-limit warnings and non-JSON payloads without uncaught Jackson exceptions.
  - Built bounded in-memory LRU cache (`NewsCacheService`) with 15-minute TTL, 500 entry ceiling, and stale-while-revalidate fallback under rate limit pressure.
  - Created `NewsService` and REST endpoint `GET /api/v1/news` supporting `region` (global vs india), `topic` presets, keyword search, `timespan`, and `limit`.
- [x] Frontend News Experience & UI Integration:
  - Implemented `NewsDrawer.tsx` with Global vs India region toggles, 7 topic presets (All, Environment, Disaster, Geopolitics, Economy, Tech, Health), debounced keyword search, and timespan filters (`24h`, `7d`, `30d`).
  - Added safe external links (`rel="noopener noreferrer"`), upstream rate-limit indicator, and intuitive empty states.
  - Integrated News navigation button into `Header.tsx` and full responsive drawer lifecycle in `page.tsx`.
- [x] Verification Suite:
  - 88 backend JUnit tests passing (6 new Phase 11 client and controller tests).
  - 62 frontend Vitest tests passing (6 new Phase 11 tests in `smoke.test.ts`).
  - Next.js production build and TypeScript checks passing cleanly with zero ESLint warnings.

---

## Phase 12A: GDELT News Recovery & Map Layer Refinements (Completed)
**Goal:** Resolve upstream GDELT DOC 2.0 query formatting and rate-limiting lockout, clean up unusable precipitation radar and unconfigured ground-monitoring stations, eliminate unwanted decorative map dots, and streamline header navigation into a unified Global News trigger.

- [x] Problem 1 — GDELT News Recovery & Truthful Cooldown State:
  - Repaired upstream query syntax: changed invalid `(sourcecountry:IN OR India OR Indian)` to `sourcecountry:IN` and default query to `world`.
  - Added 30-second exponential backoff and circuit-breaker in `GdeltNewsClient` upon encountering HTTP 429 or upstream rate-limit text.
  - Implemented 30-second negative caching in `NewsService` and `NewsCacheService` to prevent UI request storms and preserve IP quotas.
  - Redesigned `NewsDrawer.tsx` to truthfully distinguish between Loading, Fresh, Cached, No Matching Reports, Rate Limited with Cache, Rate Limited without Cache, and Upstream Unavailable.
- [x] Problem 2 — Clean Removal of RainViewer Precipitation Radar:
  - Completely removed RainViewer precipitation radar layer, tile requests, and imagery provider from `CesiumGlobe.tsx` and `GlobeContainer.tsx`.
  - Removed "Rain Radar" button from `GlobeLayerControls.tsx` and `Header.tsx` layers dropdown.
  - Deleted `RadarTimelineHUD.tsx` and removed radar animation timeline state and controls from `page.tsx`.
  - Removed precipitation radar card from `EnvironmentalDetailPanel.tsx` and RainViewer from data attribution modals.
  - Preserved wind vector geodesic calculations in `radarUtils.ts` and Cesium globe rendering.
- [x] Problem 3 — Clean Removal of Unconfigured OpenAQ Ground Stations:
  - Removed inactive Ground-Monitoring Stations card and `OPENAQ_API_KEY` warning from `EnvironmentalDetailPanel.tsx`.
  - Retained satellite and atmospheric numerical model estimates from Open-Meteo and Copernicus CAMS with explicit model disclaimers.
- [x] Problem 4 — Identification & Removal of Unwanted Blue Globe Dots:
  - Traced unwanted cyan/blue dots to `cityPointsRef` (`PointPrimitiveCollection`) in `CesiumGlobe.tsx` and `point` graphics in `weather-origin-beacon`.
  - Removed `cityPointsRef` while fully preserving typography labels (`cityLabelsRef`) and genuine event markers (billboards).
- [x] Problem 5 — Simplified Header Navigation:
  - Replaced cluttered separate Weather, Events, and News buttons with a single primary `Global News` button in `Header.tsx`.
  - Retained instant access to news drawer, event filtering via globe interactions, and weather intelligence via location selection and search.
- [x] Verification Suite:
  - 88 backend JUnit tests passing with zero failures.
  - 66 frontend Vitest tests passing (4 new Phase 12A verification tests).
  - Next.js production build and TypeScript compilation succeeded with zero ESLint warnings.

---

## Phase 12B: Global Geographic Search & Location Data Foundation (Completed)
**Goal:** Upgrade location search from a rudimentary major-city lookup into an authoritative global geographic search system supporting countries, administrative subdivisions, cities, towns, and settlements with strict disambiguation and resilient bounded caching.

- [x] Multi-Hierarchy Locality Model & Geocoding:
  - Extended locality types to support `country`, `region`, `city`, `town`, and `settlement` across both frontend and backend.
  - Mapped GeoNames feature codes (`PCL*`, `ADM*`, `PPLC`, `PPLA*`, `PPL`, `PPLL`, `PPLW`, `PPLQ`) to semantic locality types.
  - Added support for national and regional capitals, small towns (e.g. Ziro, Arunachal Pradesh), and major global metropolises (Mumbai, London, Tokyo, New York).
  - Preserved international diacritics and Unicode characters (e.g. São Paulo, München, Bogotá, 東京都).
- [x] Duplicate Place Name Disambiguation:
  - Upgraded deduplication algorithms in both backend and frontend to prevent false collapse of distinct entities sharing identical place names (e.g. Springfield in Missouri vs Massachusetts vs Illinois vs Ohio).
  - Formatted rich, disambiguated subtitles showing second-level and first-level administrative subdivisions (`admin2, admin1, country`).
- [x] Backend Geocoding Service & LRU Caching:
  - Added `earthpulse.location` properties in `application.yml` with 60-minute TTL, 1,000-entry capacity, and 5s timeout.
  - Implemented `OpenMeteoGeocodingClient` with multi-part comma query fallback (e.g., "Pune, Maharashtra, India").
  - Implemented `LocationCacheService` with synchronized LRU eviction (strictly capped at 1,000 entries) and empty response bypass.
  - Created REST controller `LocationController` exposing `GET /api/v1/locations/search?q={query}&count={count}` with bean validation (`@NotBlank`, `@Size(2, 100)`).
- [x] Frontend Search Experience & Resilient Integration:
  - Updated `LocationSearch.tsx` with compact population badges (`12.7M`, `114k`), administrative subtitles, distinct hierarchy icons, and error handling.
  - Connected `geocodingService.ts` to backend proxy with direct Open-Meteo fallback on error.
  - Debounced user queries (300ms) with `AbortController` cancellation protection preventing out-of-order race conditions.
- [x] Comprehensive Verification Suite:
  - 102 backend JUnit tests passing (14 new Phase 12B client, cache, and controller tests).
  - 72 frontend Vitest tests passing (6 new Phase 12B tests in `smoke.test.ts`).
  - Next.js production build and TypeScript compilation succeeded with zero ESLint warnings.

---

## Phase 12C: Adaptive Geographic Labels & Progressive Settlement Discovery (Completed)
**Goal:** Implement zoom-dependent geographic labels that progressively reveal useful geographic names as the user zooms into the globe across Levels A to E, avoiding overcrowding at low zoom while discovering settlements at close zoom.

- [x] Progressive 5-Tier Zoom Hierarchy (Levels A to E):
  - Level A (Planetary Orbit > 9,000 km): Sparse major country names and Tier-1 megacities.
  - Level B (Continental 4,000 - 9,000 km): Additional countries, national capitals, and primary regional metropolises.
  - Level C (Regional 1,200 - 4,000 km): Administrative states/provinces, regional capitals (e.g. Pune, Itanagar), and secondary cities.
  - Level D (Metropolitan 350 - 1,200 km): Towns (e.g. Ziro, Cambridge, Springfield) and district centers.
  - Level E (Close-up <= 350 km): Verified local settlements and hamlets (e.g. Old Ziro, Hong Village, Hallstatt).
- [x] Pure Deterministic Adaptive Label Policy (`adaptiveLabelPolicy.ts`):
  - Implemented altitude-to-level mapping with a 150 km hysteresis buffer to eliminate zoom boundary flickering.
  - Formulated dynamic viewport budgeting scaling gracefully with canvas dimensions (mobile vs desktop).
  - Enforced angular spatial separation thresholds per level (6.0° down to 0.12°) to prevent text collisions.
  - Prioritized user-selected locations (`score = 1,000,000`), always rendering them in Ice Cyan (`#75D8E8`) regardless of catalog membership.
- [x] High-Performance Cesium Label Architecture:
  - Synchronized label updates directly on Cesium `LabelCollection` without triggering React state re-renders.
  - Implemented primitive reuse and in-place mutation to eliminate GPU allocation overhead.
  - Throttled camera movement updates to 150ms for 60 FPS smooth rotation and camera flight.
  - Adhered strictly to Midnight Orbit 2.0 typographic tokens (subdued country tracking, distinct city and region weights, 0 bright point markers).
- [x] Backend Hierarchical Labels API:
  - Created `LocationHierarchyService` and endpoint `GET /api/v1/locations/labels` supporting level and bounding-box spatial queries with antimeridian crossing.
- [x] Comprehensive Test Suite:
  - 109 backend JUnit tests passing with 0 failures (7 new Phase 12C tests in `LocationHierarchyServiceTest` and `LocationControllerTest`).
  - 91 frontend Vitest tests passing across 2 test suites (13 in `adaptiveLabelPolicy.test.ts` and 6 in `smoke.test.ts`).
  - Next.js production build succeeded with zero ESLint warnings or errors.

---

## Phase 12D: Precision Globe Navigation (Completed)
**Goal:** Implement a unified, high-precision globe navigation engine providing predictable altitude targeting, coordinate validation, dynamic flight pacing, and race-free camera transitions across search results, hierarchy levels, direct picks, and camera resets.

- [x] Centralized Navigation Controller (`globeNavigationController.ts`):
  - Consolidated scattered and competing `flyTo` effects into a single authoritative controller.
  - Implemented monotonic sequence tokening (`sequenceToken`) and flight cancellation (`viewer.camera.cancelFlight()`), guaranteeing rapid consecutive clicks gracefully abort earlier flights without state pollution or race conditions.
  - Safe callback wrapping: Asynchronous `complete` and `cancel` handlers verify sequence token identity before invoking downstream callbacks, discarding stale transitions.
- [x] Strict WGS84 Coordinate Validation:
  - Validates latitude in `[-90, 90]` and longitude in `[-180, 180]` (with auto-normalization for wrapped coordinates).
  - Explicitly rejects null, undefined, NaN, and Infinite values without silently falling back to Null Island `(0, 0)`.
- [x] Scale-Adaptive Altitude Targeting:
  - Country: ~3,000 km (`3,000,000 m`)
  - Region / State: ~1,000 km (`1,000,000 m`)
  - Point / Default: ~25 km (`25,000 m`)
  - City: ~20 km (`20,000 m`) — delivers immediate downtown and settlement context without manual zooming.
  - Town: ~12 km (`12,000 m`)
  - Settlement / Hamlet: ~8 km (`8,000 m`)
  - Orbital Reset: ~18,000 km (`18,000,000 m`) with home orientation.
- [x] Dynamic Flight Pacing & Easing:
  - Distance-adaptive duration calculation using great-circle angular distance: 1.2s for local shifts up to 2.8s for antipodal transitions.
  - Smooth deceleration and acceleration using `Cesium.EasingFunction.QUADRATIC_IN_OUT`.
  - Fixed 1.5s duration for orbital home camera resets.
- [x] Camera Controller Tuning:
  - Lowered `cameraController.minimumZoomDistance` from 400 km (`400000.0`) to 5 km (`5000.0`), preventing Cesium from clamping close-up 20 km city and 8 km settlement camera targets.
- [x] Edge-Case Handling:
  - Re-selecting the same location triggers a smooth camera fly-to rather than being silently ignored.
  - Direct globe surface clicks (`source === "globe_pick"`) suppress redundant camera flights while updating selection state and panel context.
- [x] Verification & Quality Assurance:
  - 17 unit tests in `globeNavigationController.test.ts` covering coordinate validation, hierarchy altitudes, flight pacing, and sequence token cancellation.
  - 6 integration smoke tests in `smoke.test.ts`.
  - Full frontend suite: 114 tests passing across 3 test files with zero ESLint warnings.
  - Full backend suite: 109 tests passing.
  - Next.js production build succeeded.

---

## Phase 12E: Context-Aware Geographic Label Visibility (Completed)
**Goal:** Enhance adaptive geographic label rendering so that searching or selecting a location creates a clean, context-aware globe view by prominently spotlighting the focal entity, filtering out unrelated distant cities and decorative markers, and preserving authentic disaster/weather events.

- [x] Context-Aware Geographic Label Policy (`adaptiveLabelPolicy.ts`):
  - Created `GeographicVisibilityContext` and `buildGeographicVisibilityContext()` supporting `GLOBAL`, `COUNTRY`, `REGION`, `CITY`, `TOWN`, and `SETTLEMENT` modes.
  - Implemented restrained focused viewport budgeting (`FOCUSED_CONTEXT_BUDGET`): 4–7 labels for cities/towns/settlements and 10–18 for countries/regions, eliminating low-zoom text clutter.
  - Contextual relevance filtering (`isCandidateContextuallyRelevant`):
    - **City / Town / Settlement**: Strictly bounds candidate labels to geographic proximity thresholds (e.g. 0.35°–2.5° depending on camera altitude), filters out distant foreign places (>3.5° away), and disambiguates identically named places across distinct countries/regions.
    - **Country**: Prioritizes domestic provinces/cities within the selected nation; completely suppresses unrelated foreign cities across borders.
    - **Region**: Prioritizes cities and towns situated within the administrative region.
  - Selected place priority: The selected location is permanently guaranteed (`score = 1,000,000`), highlighted in bold Ice Cyan (`#75D8E8`), and protected from collision cull.
  - Nearby context places receive subdued, clean secondary typography (`#94A3B8`).
- [x] Comprehensive Marker Classification & Audit (`CesiumGlobe.tsx`):
  - Decorative city dots: Suppressed in focused context modes (`showDecorativeCityMarkers: false`), eliminating visual clutter beneath place names.
  - Selected-location marker: Dedicated `selected-location-marker` entity with a `#75D8E8` concentric ring reticle anchored precisely to WGS84 coordinates.
  - Authentic hazard events: Filter protects all non-weather, non-selected-location entities (`!e.id.startsWith("weather-") && e.id !== "selected-location-marker"`). USGS earthquakes, GDACS alerts, and NASA EONET events remain intact.
  - Weather beacons & atmospheric wind vectors: Fully preserved and unperturbed (`weather-wind-vector`, `weather-origin-beacon`).
- [x] High-Performance Cesium Synchronization & Camera Integration:
  - In-place mutation of Cesium `LabelCollection` primitives without tearing down GPU structures or triggering React component re-renders.
  - Seamless restoration: Clearing selection or resetting camera restores the global adaptive hierarchy (Levels A–E).
  - Rapid sequence token safety: Fast consecutive searches gracefully cancel earlier flights and immediately activate the latest context.
- [x] Comprehensive Verification Suite:
  - 28 frontend unit & integration tests in `adaptiveLabelPolicy.test.ts` (15 dedicated Phase 12E test cases).
  - Full frontend suite: 177 Vitest tests passing across 7 files with 100% pass rate.
  - Zero ESLint warnings or errors.
  - Clean Next.js 14 production build (`npm run build` exit code 0).
  - 183 backend JUnit tests passing (`mvn test` exit code 0).

---

## Phase 13A: Global News Reliability & Intelligence (Completed)
**Goal:** Harden the GDELT DOC 2.0 Global and India News Intelligence integration into a reliable, truthful, and resilient feed, preventing cache stampedes, safely handling upstream rate limits and outages, sanitizing and deduplicating article links, and presenting unambiguous UI states.

- [x] Upstream GDELT Integration Hardening:
  - Standardized on secure HTTPS endpoint `https://api.gdeltproject.org/api/v2/doc/doc`.
  - Constructed requests with `UriComponentsBuilder` encoding UTF-8 directly to `java.net.URI` to eliminate template re-encoding anomalies.
  - Identified and handled non-2xx responses: explicit HTTP 429 and plain-text rate limits return `RATE_LIMITED` with 30s cooldown; 5xx server errors and network connection/timeout failures return `UPSTREAM_UNAVAILABLE`.
  - Defensive non-JSON and HTML parser safeguards: prevents 502/503 gateway HTML pages from falling through to "No matching articles".
- [x] Query Formulation for Global and India Modes:
  - Global mode: broad topical boolean filters (`ENVIRONMENT`, `DISASTER`, `GEOPOLITICS`, `ECONOMY`, `TECH`, `HEALTH`) or default `"world"`.
  - India mode: strictly scoped to authoritative Indian press outlets using GDELT's `sourcecountry:IN` parameter without headline-exclusion biases.
  - User keyword query sanitization: strips punctuation while preserving alphanumeric terms and phrases.
- [x] Safe Article Normalization & Data Veracity:
  - URL safety validator: enforces HTTP/HTTPS scheme and non-empty hostname, rejecting `javascript:`, `ftp:`, and malformed URIs.
  - URL normalization and deduplication: normalizes protocol, host, and path trailing slashes to eliminate syndicated feed duplicates.
  - Safe domain extraction: falls back to URI hostname when the GDELT `domain` field is blank.
  - Honest timestamp handling: preserves GDELT crawl detection date (`seendate`) separately from true article publication date (`publishedAt`), rejecting fabricated `Instant.now()` fallbacks.
- [x] Resilient Bounded Caching & Stampede Prevention:
  - Single-flight concurrency locking: prevents cache stampedes by synchronizing concurrent identical queries, ensuring only one outbound request executes while others await the warm cache.
  - Fallback stale caching: retains previously successful articles even after negative-cache entries (30s cooldown) are recorded, enabling degraded intelligence display during upstream outages.
  - Distinct cache keys guaranteeing strict isolation between Global (`global:...`) and India (`india:...`) feeds.
- [x] Truthful Frontend States (`NewsDrawer.tsx`):
  - Differentiates Live/Fresh results, Cached results, Honest empty matches, Rate-limited cooldown with cached articles, Rate-limited without cache, Upstream unavailable with cache, and Upstream unavailable without cache.
  - Direct in-card "Retry Query" / "Retry Connection" buttons without requiring full page reload.
  - Request sequence counter (`requestSeqRef`): discards stale asynchronous network responses when the user rapidly switches regions or topics.
  - Safe external link rendering: disables clickable links if URLs are invalid.
- [x] Comprehensive Verification Suite:
  - 127 backend JUnit tests passing with 0 failures (14 in `GdeltNewsClientTest`, 7 in `NewsServiceTest`, 4 in `NewsCacheServiceTest`, 2 in `NewsControllerTest`).
  - 123 frontend Vitest tests passing across 4 test suites (9 in `NewsDrawer.test.ts`).
  - Next.js production build succeeded with zero ESLint warnings.

---

## Phase 13B: News Intelligence & Event Correlation (Completed)
**Goal:** Implement a deterministic, explainable, and truthful event-correlation engine connecting global news articles with verified natural hazards, disasters, and environmental events, preventing false positives, honoring missing coordinates, and facilitating precision globe navigation.

- [x] Normalized Event Correlation Model:
  - Created `EventCorrelationDto` containing `eventId`, `eventTitle`, `eventCategory`, `eventTime`, `eventLatitude`, `eventLongitude`, `confidence` (`STRONG_MATCH` | `POSSIBLE_MATCH`), `score`, `matchSignals`, `explanation`, and `distanceKm`.
  - Enriched `NewsArticleDto` with optional `correlatedEvent` field and `withCorrelatedEvent()` helper method, ensuring zero breaking changes for existing consumers.
- [x] Deterministic Multi-Signal Correlation Engine (`NewsCorrelationService`):
  - Hazard / Category Alignment: Maps titles/topics to canonical categories (`SEISMIC`, `TROPICAL_CYCLONE`, `FLOOD`, `WILDFIRE`, `VOLCANO`, `SPACE_WEATHER`, `SEVERE_WEATHER`), rejecting articles with conflicting disaster types.
  - Named Geographic Entity & Place Matching: Extracts distinctive place names, cities, and named storms (e.g., "Hualien", "Remal", "Galveston"), filtering directionals ("ENE", "SW") and generic stop words. Broad country names alone receive minimal scoring without coordinates.
  - Temporal Proximity Scoring: Evaluates delta between event timestamp and publication time; penalizes articles published before events (>24h) or historical disconnects (>7 days).
  - Geographic Coordinate Distance: Computes Haversine distance strictly when BOTH article and event have verified coordinates, penalizing intercontinental mismatches (>1,500 km).
- [x] Anti-False-Positive Guardrails:
  - Guardrail 1: Enforces natural hazard alignment (conflicting hazards reject match).
  - Guardrail 2: Enforces geographic anchor (requires either verified coordinate proximity or specific named sub-entity; broad territory names like "India" alone are rejected).
  - Guardrail 3: Incompatible geographic distance penalty (verified coordinates > 1,500 km apart strictly rejected).
  - Guardrail 4: Temporal disconnect penalty (articles published > 24h prior to event or > 7 days old rejected).
  - Guardrail 5: Bounded scoring and minimum threshold cutoff (0.55).
- [x] Truthful Presentation & Globe Navigation (`NewsDrawer.tsx` & `page.tsx`):
  - Honest labels: Uses "Strong potential match" and "Possible related coverage"; never falsely claims "Confirmed" or "Verified".
  - Transparent distance indicator: Displays distance (e.g., "35 km away") only when trustworthy coordinates exist; omits distance entirely when coordinates are missing without fabricating (0,0).
  - Direct "Locate Event" button: Connects with `GlobeNavigationController`, validating coordinates and flying the 3D Cesium camera to the event epicenter while selecting the incident in `EventDetailPanel`.
  - Null Island protection: Strictly rejects (0,0) coordinates from triggering camera flights.
  - Clean UI: Uncorrelated articles retain clean card layout without empty placeholders or clutter.
- [x] Comprehensive Verification Suite:
  - 18 backend JUnit tests in `NewsCorrelationServiceTest` covering all requested scenarios (geographic/temporal match, partial evidence, hazard conflict rejection, location differentiation, historical cutoff, missing coords handling, deterministic repeatability).
  - 145 backend tests passing in total (`mvn test` exit code 0).
  - 10 Vitest tests in `apps/web/src/features/news/eventCorrelation.test.ts`.
  - 133 frontend tests passing in total across 5 test suites.
  - Next.js production build succeeded with zero ESLint warnings.

---

## Phase 13C: Location-Based News Intelligence (Completed)
**Goal:** Implement a truthful, explainable, and resilient location-aware news intelligence pipeline delivering geographically relevant news for selected cities and localities, integrated directly into the globe atmospheric detail panel.

- [x] Geographic Relevance Classification Engine (`GeographicRelevanceEngine`):
  - Deterministic 4-level classification: `LOCAL`, `REGIONAL`, `NATIONAL`, and `UNCERTAIN`.
  - Rich alias & administrative dictionary: maps historical names (Bengaluru/Bangalore, Mumbai/Bombay, Kolkata/Calcutta, Chennai/Madras) and metropolitan zones (Delhi/New Delhi/NCR).
  - Ambiguous city disambiguation: recognizes ambiguous settlements (e.g., Springfield, Paris TX vs Paris FR) and requires corroborating administrative context before assigning `LOCAL`.
  - Anti-false-positive guardrails: detects national/international roundups, multi-city lists, and dateline overrides, preventing national news from being misattributed to a local city.
  - Transparent explanations: each article carries `relevanceLevel` and human-readable `relevanceExplanation`.
- [x] Resilient Backend Pipeline & API Contract:
  - Standardized endpoint: `GET /api/v1/news/location?city={city}&region={region}&country={country}&countryCode={countryCode}&timespan={24h|48h|7d}&limit={10-100}`.
  - Input validation: `@NotBlank city`, `@Min(1) @Max(100) limit`, standardized timespan validation (`24h`, `48h`, `7d`, default `48h`).
  - Cache stampede protection & isolated caching: query key format `location:{city}:{region}:{country}:{timespan}:{limit}` with single-flight locks.
  - Stale-cache fallback under upstream rate limits and outages.
  - Integration with Phase 13B Event Correlation: location news articles undergo event correlation against active hazards.
- [x] Atmospheric Detail Panel Integration (`EnvironmentalDetailPanel.tsx`):
  - Seamless segmented tabs: `[Atmosphere]` and `[Location News (N)]` within the existing panel.
  - Time window selector supporting `24h`, `48h`, and `7d` filters.
  - Unambiguous UI badges: "Local Coverage", "Regional Context", "National News", "Uncertain Locality".
  - Truthful state handling: distinguishes fresh live articles, cached fallback under rate limits, upstream outages, and honest zero-article matches.
  - Correlated event card + "Locate Event" button with strict Null Island (0,0) rejection.
  - Request sequence counter (`requestSeqRef`): discards out-of-order responses when switching cities rapidly.
- [x] Comprehensive Verification Suite:
  - 11 unit tests in `GeographicRelevanceEngineTest`.
  - 6 integration tests in `LocationNewsIntegrationTest`.
  - 4 controller tests in `NewsControllerTest`.
  - Full backend suite: 164 JUnit tests passing with 0 failures, 0 errors.
  - 11 Vitest tests in `apps/web/src/features/news/locationNews.test.ts`.
  - Full frontend suite: 144 Vitest tests passing across 6 test files.
  - Next.js production build succeeded with zero ESLint warnings.

---

## Phase 13D: Global News Intelligence (Completed)
**Goal:** Expand the Global News experience into an authoritative, sovereign-aware, and multi-factor ranked intelligence feed with verified country filters, rich topic categories, standardized time windows, and near-duplicate wire clustering.

- [x] Sovereign Country Registry (`CountryRegistry.java`):
  - In-memory registry of 24 supported sovereign nations with ISO-2 codes, GDELT FIPS codes, demonyms, and subject matter tokens.
  - Fixes publisher origin bias in GDELT DOC 2.0: formulates query clauses as `(sourcecountry:XX OR ("Country" OR "Demonym"))`.
  - Endpoint `GET /api/v1/news/countries` exposes verified country metadata to the frontend.
  - Rejects unknown country codes with HTTP 400 Bad Request and structured `INVALID_FILTER` response.
- [x] Standardized Topic Categories (`NewsTopicCategory.java`):
  - Pre-compiled boolean clauses and keyword matching for 9 rich categories plus All Intelligence:
    `ALL`, `POLITICS`, `FINANCE`, `ECONOMY`, `TECH`, `GEOPOLITICS`, `DISASTER`, `ENVIRONMENT`, `SCIENCE`, and `HEALTH`.
- [x] Deterministic Ranking & Near-Duplicate Clustering (`NewsRankingService.java`):
  - Near-duplicate wire clustering using token Jaccard similarity ($J \ge 0.55$) across headlines.
  - Aggregates syndicated wires into honest `corroborationCount` representing distinct independent publisher domains.
  - Deterministic score ($0.0 - 1.0$) combining 48-hour recency decay ($0.35$), domain corroboration ($0.25$), country publisher/subject match ($0.20$), topic keyword match ($0.15$), and Phase 13B natural hazard event correlation ($0.25$).
  - Sort modes: `Top Stories` (`ranked`) vs `Latest News` (`latest`). Zero fabricated metrics or fake "Trending" tags.
- [x] Midnight Orbit 2.0 Interface Upgrade (`NewsDrawer.tsx`):
  - Quick country buttons (`Global Coverage`, `India 🇮🇳`, `US 🇺🇸`, `UK 🇬🇧`) plus a full 24-country dropdown selector.
  - 10 topic pill selectors with Lucide icons.
  - Standardized time window selector (`24h`, `48h`, `7d`).
  - Sort mode segmented toggle (`Top Stories` vs `Latest News`).
  - Badges for `N sources` corroboration and `Top Story` for high-scoring intelligence.
  - Preserved Phase 13B Event Correlation card with "Locate Event" button and `(0,0)` Null Island protection.
  - Monotonic `requestSeqRef` token preventing race condition response overwrites.
- [x] Comprehensive Verification Suite:
  - 183 backend JUnit tests passing with 0 failures, 0 errors.
  - 158 frontend Vitest tests passing across 7 test suites.
  - ESLint passing with 0 warnings.
  - Next.js production build succeeded cleanly.

---

## Phase 13E: Personalized News Intelligence (Completed)
**Goal:** Deliver a personal global news intelligence platform allowing users to select topic interests and receive deterministic ranking boosts without compromising geographic accuracy, truth in data, or Midnight Orbit 2.0 aesthetics.

- [x] "My Interests" Interface & Controls (`NewsDrawer.tsx`):
  - Compact "My Interests" trigger in Global News header with active count badge.
  - Expandable Midnight Orbit 2.0 tray featuring a personalization toggle switch (ON/OFF).
  - 9 multi-select interest chips: Politics & Government, Finance & Banking, Business & Economy, Technology & AI, Geopolitics, Disasters & Emergencies, Environment & Climate, Science & Space, Public Health.
  - Save Preferences and Reset actions with feedback.
  - Subtle `✨ Personalized` indicator badge beside Top Stories when active.
  - Preserved chronological invariant for Latest News with informative user guidance.
- [x] Versioned Preferences Persistence (`userPreferences.ts`):
  - Versioned browser `localStorage` storage key (`earthpulse_news_preferences_v1`).
  - Graceful corruption recovery, sanitization, and strict validation against supported `NewsInterest` tokens.
  - Cross-tab / cross-component synchronization via CustomEvents and StorageEvents.
  - Zero PII collection and zero unnecessary authentication overhead.
- [x] Deterministic Multi-Factor Ranking Engine (`NewsRankingService.java`):
  - Extended multi-factor formula with deterministic `calculateInterestScore`: +0.15 for single interest match, +0.20 for multi-interest convergence.
  - Double-counting protection: avoids duplicate scoring when explicit topic filter matches saved interest.
  - Strict mathematical score clamping within $[0.0, 1.0]$.
  - Exact restoration of Phase 13D baseline when personalization is disabled or interests are empty.
  - Chronological Latest News sorting remains purely publication-time based.
- [x] Location-Based Personalization Invariant (`NewsService.java` & `EnvironmentalDetailPanel.tsx`):
  - Preserved strict geographic hierarchy: `LOCAL` before `REGIONAL` before `NATIONAL` before `UNCERTAIN`.
  - An interest-matching national article can never outrank authentic local news.
  - Personal interest matching is evaluated strictly within each locality tier.
  - Weather intelligence and Phase 13B event correlation remain fully preserved.
- [x] Cache & IP Rate-Limit Safety:
  - Upstream GDELT retrieval remains 100% shared across users (protecting the 1 req / 5s rate limit).
  - Personalized ranking is evaluated on-the-fly dynamically post-cache, preventing user preference leakage.
- [x] Verification Suite:
  - 193 backend JUnit tests passing with 0 failures, 0 errors.
  - 196 frontend Vitest tests passing across 9 test files (19 new Phase 13E tests).
  - Next.js 14 production build succeeded with zero ESLint warnings.

---

## Phase 13C.2: Global News Provider Failure Investigation (Completed)
**Goal:** Deep-dive diagnostics into GDELT upstream connectivity, error classification, cache behavior, and extensible provider architecture.
- [x] Network & TLS Latency Diagnostics:
  - Discovered ~11.5s TLS handshake latency on GDELT edge proxy (`api.gdeltproject.org:443`).
  - Increased backend `connectTimeoutMs` and `readTimeoutMs` from 10s/15s to 20s in `GdeltNewsProperties` and `application.yml` to prevent false connection timeout aborts.
- [x] Upstream HTTP 429 Verification:
  - Proved that with adequate timeouts, GDELT responds with HTTP 429 Too Many Requests ("Please limit requests to one every 5 seconds...").
  - Tested 5 query types (Global, India, Tech, Finance, Mumbai location) - all confirmed rate-limited on the shared IP.
- [x] Strict Error Classification:
  - Added `cooldownReason` tracking (`RATE_LIMITED` vs `UPSTREAM_UNAVAILABLE`).
  - Ensured HTTP 429 becomes `RATE_LIMITED` with dynamic countdown timer.
  - Ensured valid empty responses become `EMPTY` and cached responses become `CACHED`.
- [x] Pluggable Provider Architecture:
  - Introduced `NewsProviderClient` interface implemented by `GdeltNewsClient` to decouple news services from provider specifics.
  - Researched legitimate alternative news APIs (TheNewsAPI, World News API, NewsAPI.org, Currents API, GNews) for future multi-provider redundancy.
- [x] Verification Suite:
  - 196 backend tests passing with 0 failures, 0 errors.
  - 196 frontend tests passing with 0 failures.
  - Zero ESLint warnings, successful production build.
  - Live independent endpoint verification for `/api/v1/news` and `/api/v1/news/location` truthfully reporting `RATE_LIMITED`.

---

## Phase 13C.3: Multi-Provider News Intelligence (Completed)
**Goal:** Eliminate single-provider dependency by integrating a secondary news provider (`TheNewsAPI`) via `NewsProviderClient` with automatic failover, burst-rate protection, and transparent source attribution.
- [x] Provider evaluation against commercial permissions, rate limits, and geographic scope (TheNewsAPI selected).
- [x] `TheNewsApiClient.java` implementation conforming to `NewsProviderClient`.
- [x] Provider failover in `NewsService.java` for both Global and Location News.
- [x] Rate limiting protection (350ms burst spacing, 60s cooldown on 429).
- [x] Dynamic attribution in frontend drawer and detail panels.
- [x] 208 backend tests and 199 frontend tests passing with zero failures.

---

## Phase 13F: Advanced Event Intelligence (Completed)
**Goal:** Build an explainable event intelligence layer that transforms related news articles and verified environmental/disaster signals into coherent incident clusters with evolving lifecycle status.
- [x] Intelligent incident clustering engine (`EventClusteringEngine.java`) anchoring around physical sensors and grouping multi-publisher reports.
- [x] Wire syndication deduplication via headline token fingerprints while preserving independent publisher domain counts.
- [x] Multi-sensor physical detection merging (USGS + GDACS within 45m and 100km).
- [x] Deterministic 5-state evolution engine (`EventEvolutionEngine.java`): `EMERGING`, `ESCALATING`, `STABILIZING`, `RESOLVED`, `UNKNOWN`.
- [x] Invariant enforcement: Silence/absence of reports transitions an incident to `STABILIZING`, never `RESOLVED` without authoritative confirmation.
- [x] Transparent impact assessment scoring (0–100) across 5 weighted dimensions with confidence levels (`HIGH`, `MEDIUM`, `LOW`) and missing-data indicator flags.
- [x] REST API endpoints (`EventIntelligenceController.java`): `GET /api/v1/intelligence/clusters`, `GET /{id}`, and `GET /{id}/timeline`.
- [x] Midnight Orbit 2.0 frontend drawer (`EventIntelligenceDrawer.tsx`) with status badges, score gauges, timeline view, and safe Cesium globe navigation.
- [x] 227 backend tests and 207 frontend tests passing with zero failures.

---

## Phase 13G: Global Publisher Discovery & Source Registry (Completed)
**Goal:** Build a robust, policy-aware, and scalable publisher registry and discovery foundation capable of managing thousands of global news publishers across RSS, Atom, official APIs, and permitted crawling without code deployments.
- [x] Database Schema Evolution (`V4__publisher_registry.sql`):
  - Normalized tables: `news_publishers`, `publisher_sources`, `publisher_policy_checks`, and `publisher_health_checks`.
  - JSONB metadata support, canonical domain constraints, and performance indexes.
- [x] Security & SSRF Protection (`SafeUrlValidator.java`):
  - Strict protocol enforcement (HTTP/HTTPS only).
  - DNS resolution with IP filtering blocking loopback, private ranges (RFC 1918), carrier NAT, and cloud metadata (`169.254.169.254`).
  - Embedded credentials rejection and canonical domain extraction.
- [x] Automated Policy & Compliance Engine (`RobotsPolicyParser.java`, `SourcePolicyEngine.java`):
  - RFC 9309 robots.txt parser with user-agent specificity and longest-rule precedence.
  - Zero manual approval workflows. Deterministic classification into `ALLOWED`, `RESTRICTED`, `UNCERTAIN`, `TEMPORARILY_UNAVAILABLE`, or `DISABLED`.
  - Distinction between transient HTTP 429/503 errors and permanent robots.txt policy restrictions.
- [x] Feed Autodiscovery & XXE-Protected Parsing (`FeedAutodiscoveryService.java`):
  - Discovery of `<link rel="alternate">` tags for RSS 2.0 and Atom 1.0 feeds.
  - XXE prevention with `disallow-doctype-decl` and disabled external entities.
- [x] Operational Health & Isolation (`SourceHealthMonitor.java`):
  - Domain concurrency limits and throttling (`throttle-per-domain-ms`).
  - `Retry-After` header parsing and exponential backoff with jitter into `COOLDOWN`.
- [x] REST Controller (`PublisherController.java`):
  - Endpoints for querying (`/api/v1/publishers`), summary (`/summary`), detail, sources, health, discovery (`/discover`), rechecks (`/recheck`), and admin disablement (`/disable`).
- [x] Seed Catalogue Bootstrap (`PublisherSeedCatalog.java`):
  - 21 curated international and Indian publishers with 30 RSS sources initialized idempotently on startup.
- [x] Verification Suite:
  - 263 backend JUnit tests passing with 0 failures, 0 errors.
  - 207 frontend Vitest tests passing with 0 failures.
  - Clean Next.js 14 production build.
  - Live controlled verification on `thehindu.com`, `bbc.com`, and `dw.com` confirming real-time HTTP 200 health, latency measurements, and SSRF prevention.

---

## Phase 13H: Independent News Collection Engine (Completed)
**Goal:** Implement a production-minded, restart-safe, independent news collection engine that integrates with Phase 13G Global Publisher Discovery & Source Registry, operating in `SCHEDULED`, `CONTINUOUS`, or `NONE` execution modes with PostgreSQL atomic leases.
- [x] Database Schema Migration (`V5__news_collection_engine.sql`):
  - Added scheduling, leasing, and telemetry fields to `publisher_sources` (`next_fetch_at`, `lease_id`, `current_etag`, etc.).
  - Created `collected_articles` table with `(source_id, normalized_url_hash)` unique constraint, SHA-256 deduplication, and raw JSON metadata.
  - Created `collection_runs` execution log and metrics table.
- [x] Atomic Distributed Lease Management (`CollectionLeaseService.java`):
  - High-concurrency, collision-free source claiming using PostgreSQL native `FOR UPDATE SKIP LOCKED`.
  - Automatic expiration and reclamation of abandoned leases from crashed workers.
  - Clean worker shutdown with `releaseAllLeasesForWorker`.
- [x] Article Identity & Cryptographic Deduplication (`ArticleIdentityEngine.java`):
  - Strips marketing/tracking parameters (`utm_*`, `fbclid`, `gclid`, etc.), normalizes paths, sorts query params.
  - Generates 64-character SHA-256 URL hash and title/domain content fingerprint fallback.
- [x] Format Fetchers & Defensive Ingestion:
  - `PublisherSourceFetcher.java`: Manual redirect follow loop with `Redirect.NEVER` and SSRF validation via `SafeUrlValidator` on every hop.
  - `FeedFetcher.java`: RSS 2.0 parser with XXE protection (`disallow-doctype-decl`) and lenient date handling.
  - `AtomFetcher.java`: Atom 1.0 parser with XXE protection and alternative link resolution.
  - `OfficialApiFetcher.java`: JSON API parsing adapter.
  - `AuthorizedHtmlFetcher.java`: Permitted HTML parsing adapter.
- [x] Adaptive Scheduling & Retry Engine:
  - `CollectionScheduler.java`: Resets interval on HTTP 200; progressively expands intervals on HTTP 304 Not Modified; applies cooldowns on 429.
  - `CollectionRetryPolicy.java`: Parses `Retry-After` seconds/HTTP-dates; applies exponential backoff with jitter.
- [x] Execution Orchestration & CI/CD Deployment:
  - `CollectionCoordinator.java`: Concurrency bounding (`globalConcurrency`, `perDomainConcurrency`), time budget enforcement, and structured metrics summaries.
  - `CollectionRunner.java`: Supports `SCHEDULED` (runs batch and exits for GitHub Actions), `CONTINUOUS` (Render background worker), and `NONE` (standard Web API).
  - `.github/workflows/news-collector.yml`: Automated GitHub Actions runner on 15-minute cron with free-tier budget safeguards.
- [x] Observability & REST Controls (`CollectionController.java`):
  - `GET /api/v1/collection/status`: Real-time operational engine status and due source counters.
  - `GET /api/v1/collection/runs`: Historical execution runs.
  - `POST /api/v1/collection/trigger`: On-demand manual batch collection triggers.
  - `GET /api/v1/collection/articles`: Paginated collected articles query.
- [x] Verification Suite:
  - 300 backend JUnit tests passing with 0 failures, 0 errors.
  - 207 frontend Vitest tests passing with 0 failures.
  - Live collection verified against allowed feeds, confirming 180 articles collected and 0 duplicates on re-fetch.

---

## Phase 13I: News Processing & Intelligence Pipeline (Completed)
**Goal:** Implement a deterministic, modular Java/Spring Boot news processing intelligence pipeline that enriches raw collected news records (`collected_articles`) into structured, geocoded, categorized, and deduplicated intelligence (`processed_articles`) using PostgreSQL atomic `SKIP LOCKED` batch claiming, with zero ML/LLM hallucination risk and zero infrastructure overhead.
- [x] Database Schema Migration (`V6__news_processing_pipeline.sql`):
  - Extended `collected_articles` with leasing and processing lifecycle fields (`processing_status`, `processing_lease_id`, `processing_lease_expires_at`, `processed_at`).
  - Created `processed_articles` intelligence table with 1-to-1 unique constraint to `collected_articles`, category indexing, geocoding fields, and wire syndication metadata.
  - Created `processing_runs` execution log and telemetry table.
- [x] Distributed Atomic Lease Management (`ProcessingLeaseService.java`):
  - High-concurrency, collision-free article claiming using PostgreSQL native `FOR UPDATE SKIP LOCKED`.
  - Automatic expiration and reclamation of abandoned leases from timed-out or crashed workers.
  - Graceful worker lease cleanup on JVM shutdown (`@PreDestroy`).
- [x] Stage A: Timestamp Normalization (`TimestampNormalizationStage.java`):
  - Normalizes publication and collection timestamps to UTC with explicit confidence scoring (`EXACT`, `ESTIMATED`, `FALLBACK`).
  - Lenient RFC 1123, ISO-8601, and HTTP date parsing from raw feed metadata.
  - Anomaly detection flagging future timestamps (`FUTURE_TIMESTAMP`) and anomalous past dates (`ANOMALOUS_PAST_TIMESTAMP`), safely falling back to collection time without ever fabricating dates.
- [x] Stage B: Language Validation (`LanguageValidationStage.java`):
  - Deterministic language identification using English stopword frequency counting, foreign stopword markers, and non-Latin character script analysis.
  - Rejects or flags non-English articles (`REVIEW_REQUIRED`) with explainable confidence metrics.
- [x] Stage C: Category Classification (`CategoryClassificationStage.java`, `ProcessingCategory.java`):
  - 14 canonical news intelligence categories with weighted primary keyword phrases, secondary keywords, and publisher feed topic hints.
  - Multi-category matching with explainable match signals, falling back to `GENERAL_NEWS`.
  - Full backward-compatibility mapping to Phase 13D/13E `NewsTopicCategory`.
- [x] Stage D: Geographic Extraction & Disambiguation (`GeographicExtractionStage.java`, `GeographicKnowledgeRegistry.java`):
  - Knowledge registry of all 28 Indian States, 8 UTs, major world and Indian cities with verified coordinates, and sovereign nations.
  - Contextual disambiguation for polysemic entities ("Washington" DC vs Washington state; "Georgia" country vs US state; "Jordan" nation vs personal names; "Paris" France vs Paris, Texas).
  - Explicit subject locus vs. publisher origin differentiation (foreign events reported by Indian press correctly geocoded to incident country).
- [x] Stage E: Canonicalization & Wire Syndication Intelligence (`DuplicateSyndicationStage.java`):
  - Exact duplicate URL detection via canonical URL lookup.
  - Wire agency syndication clustering using title token Jaccard similarity ($\ge 0.75$) within a 48-hour temporal window.
  - Stable syndication cluster IDs while strictly preserving independent publisher attribution and source URLs.
- [x] Stage F: Metadata Quality & Verification Audit (`MetadataQualityStage.java`):
  - Computes comprehensive metadata quality score (0.0 to 1.0) and missing attribute flags (`MISSING_AUTHOR`, `MISSING_DESCRIPTION`, etc.).
  - Flags uncertain articles for human review (`REVIEW_REQUIRED`) instead of silent fabrication or discard.
- [x] Pipeline Orchestration & REST Controls (`NewsProcessingPipeline.java`, `ProcessingCoordinator.java`, `ProcessingController.java`):
  - Bounded batch execution with time budget enforcement and partial failure isolation.
  - REST endpoints: `GET /api/v1/processing/status`, `GET /api/v1/processing/runs`, `POST /api/v1/processing/trigger`, `GET /api/v1/processing/articles`.
  - Supports `SCHEDULED`, `CONTINUOUS`, and `NONE` execution modes via `ProcessingRunner.java`.
- [x] Verification Suite & Live Execution:
  - 351 backend JUnit tests passing with 0 failures, 0 errors (51 new Phase 13I tests).
  - 207 frontend Vitest tests passing with 0 failures.
  - Successfully processed and enriched all 180 real collected articles in PostgreSQL with 0 failures.
  - Verified idempotency and zero duplicate creation on re-processing.

---

## Phase 13J: Historical News Archive & Database Intelligence (Completed)
**Goal:** Build a high-veracity, high-performance historical archive discovery layer on top of PostgreSQL/PostGIS, enabling multi-dimensional faceted search, spatial radius/bounding-box discovery, physical event correlation, and live operational statistics.
- [x] Schema Migration `V7__historical_news_archive.sql`:
  - Added PostGIS spatial `location geometry(Point, 4326)` column to `processed_articles`.
  - Automatic synchronization trigger `trg_processed_articles_location` on `INSERT` or `UPDATE` of coordinates.
  - Spatial GiST index `idx_processed_articles_location` for sub-millisecond radius and bounding-box queries.
  - Multi-column composite indexes for publisher/published date, source/published date, and country/category/date.
  - Partial index for state-level reporting and syndicated wire stories (`is_syndicated = true`).
  - GIN full-text search index `idx_processed_articles_fts` on title and summary vectors.
- [x] Unified Provenance Entity Mapping (`ProcessedArticleEntity.java`):
  - Retains all 180 collected and processed article records with zero mutations or duplicates.
  - Lazy `@ManyToOne` and `@OneToOne` join fetch associations with `news_publishers`, `publisher_sources`, and `collected_articles` with `insertable=false, updatable=false` avoiding N+1 queries.
- [x] High-Performance Archive Repository (`ArchiveArticleRepository.java`):
  - PostGIS `ST_DWithin` spatial radius queries with meter distance calculations on WGS84 geography.
  - PostGIS `ST_MakeEnvelope` bounding-box queries.
  - Analytical group-by aggregation queries computing article distributions by country, category, publisher, and daily collection/processing volume.
- [x] Historical Archive Service (`HistoricalArchiveService.java`):
  - Multi-dimensional faceted discovery engine supporting scope, country, state, city, category, publisher, keyword, time presets (`1h/24h/48h/7d/30d/all/custom`), processing status, and syndication flags.
  - Event-news correlation engine associating physical sensory events with nearby news articles within configurable spatial and temporal windows.
  - Live operational archive statistics engine calculating real-time metrics strictly from PostgreSQL (zero hardcoding).
- [x] Versioned REST Endpoints (`HistoricalArchiveController.java`):
  - `GET /api/v1/archive/articles` (faceted pagination with stable sorting)
  - `GET /api/v1/archive/articles/{id}` (single article lookup with complete publisher and source provenance)
  - `GET /api/v1/archive/articles/syndication/{clusterId}` (wire syndication cluster coverage)
  - `GET /api/v1/archive/events/{eventId}/articles` (event-article correlation)
  - `GET /api/v1/archive/stats` (real-time telemetry and volume metrics)
  - `GET /api/v1/archive/geo/bounding-box` (PostGIS spatial bounding query)
  - `GET /api/v1/archive/geo/radius` (PostGIS spatial radius query)
- [x] Frontend Discovery Layer (`HistoricalArchiveView.tsx`, `NewsDrawer.tsx`, `api.ts`):
  - Integrated tab switcher in Midnight Orbit 2.0 design system ("Live Intelligence" vs "Historical Archive").
  - Live Archive Telemetry header displaying total collected, processed, syndication rate, and publisher count.
  - Faceted filters: time presets (`1h` to `All Time`), category selector, keyword search, and wire syndication filter.
  - Clustered wire story banner allowing drill-down into related syndication clusters.
  - Verified publisher badges, canonical article links, and "Locate on Globe" 3D camera controls.
- [x] Verification Suite:
  - 374 backend JUnit tests passing with 0 failures, 0 errors (+23 new Phase 13J tests).
  - 213 frontend Vitest tests passing with 0 failures (+6 new Phase 13J tests).
  - Clean Next.js 14 production build.
  - Verified live API endpoints with curl on all 180 articles.

---

## Phase 13K: Python Scrapy Web Crawling Microservice (Completed)
**Goal:** Build a production-oriented, policy-compliant Scrapy web crawling microservice designed to expand EARTHPULSE news coverage beyond RSS and APIs while strictly maintaining publisher respect, zero data duplication, and seamless integration with existing Java processing pipelines.
- [x] Modular Python Microservice Architecture (`services/crawler/`):
  - Created standalone service with Scrapy 2.20, Pydantic v2, psycopg v3, and aiohttp.
  - Transparent non-spoofed bot identity: `EarthPulseBot/1.0 (+https://earthpulse.net/bot; news-indexer@earthpulse.net)`.
  - Pydantic settings loading from environment variables with safe defaults.
- [x] Strict Publisher Policy & Politeness Engine (`crawler/policies/`):
  - Dynamic `robots.txt` compliance parser with TTL caching and `Crawl-delay` enforcement.
  - Source policy engine evaluating `ALLOWED`, `RESTRICTED`, `UNCERTAIN`, `TEMPORARILY_UNAVAILABLE`, and `DISABLED`.
  - Strict non-evasion: immediate cessation on HTTP 403 Forbidden without IP rotation or CAPTCHA bypass.
  - AutoThrottle politeness and exponential backoff with jitter on HTTP 429.
- [x] SSRF & Network Security Shield (`crawler/middlewares/`):
  - Pre-flight destination validation blocking loopback (`127.0.0.0/8`, `::1`), RFC 1918 private ranges (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`), and cloud metadata (`169.254.169.254`).
  - Port (80, 443) and scheme (http, https) restrictions, credential stripping, and redirect destination re-validation.
  - HTTP 304 conditional request middleware with ETag and Last-Modified caching.
- [x] 5-Tier Hierarchical Metadata Extraction (`crawler/extractors/`):
  - Tier 1: Schema.org `NewsArticle`, `Article`, and `@graph` JSON-LD structures.
  - Tier 2: OpenGraph (`og:title`, `og:description`, `article:published_time`) and Twitter Cards.
  - Tier 3: Curated publisher CSS/XPath selectors from `config/publishers.yaml`.
  - Tier 4: Standard HTML `<link rel="canonical">`, `<meta name="description">`, `<title>`.
  - Tier 5: Semantic HTML fallbacks (`<h1>` headline and `<p>` summary excerpt).
  - Short excerpt truncation strictly bounded to $\le 1000$ characters; zero copyrighted article body storage.
  - Deterministic UTC publication date parser handling ISO-8601, RFC 1123, and UNIX epochs.
- [x] Scrapy Spiders & Multi-stage Pipelines (`crawler/spiders/`, `crawler/pipelines/`):
  - `NewsSitemapSpider`: Traverses XML sitemaps and sitemap indexes, extracts Google News tags, and filters article URLs.
  - `NewsListingSpider`: Traverses HTML section/listing pages with regex matching and bounded pagination.
  - `ArticleValidationPipeline`: Validates Pydantic contracts and drops incomplete items.
  - `ArticleDeduplicationPipeline`: Computes canonical URLs, SHA-256 URL hashes, and content fingerprints (`sha256(title|domain)`) matching Java's `ArticleIdentityEngine`.
  - `PostgresIngestionPipeline`: Persists directly into `collected_articles` with `collection_method = 'WEB_CRAWLER'` and `processing_status = 'PENDING'`.
- [x] Operations REST API & Execution Coordinator (`crawler/api/`, `crawler/scheduling/`):
  - Lightweight aiohttp REST API on port 8090 (`/health`, `/status`, `/runs`, `/crawl`, `/pause`, `/resume`).
  - Isolated multiprocessing execution ensuring clean Twisted reactor lifecycle per crawl run.
  - Direct integration with `news_publishers`, `publisher_sources`, and `collection_runs`.
- [x] Verification Suite & Empirical Validation:
  - 47 crawler unit and integration pytest tests passing in 1.4s.
  - Successfully executed real live crawls against *The Hindu* (`thehindu.com`), persisting 6 verified articles into PostgreSQL.
  - Triggered Phase 13I processing pipeline, verifying all crawled articles were processed into `processed_articles` with PostGIS coordinates.
  - 374 backend JUnit tests passing with 0 regressions.
  - 213 frontend Vitest tests passing with 0 regressions.
  - Production containerization via multi-stage non-root `Dockerfile`.

---

## Phase 13L: Global News Intelligence & Corroboration Engine (Completed)
**Goal:** Build an explainable global news corroboration and intelligence engine that clusters reports by independent publishing entities, identifies syndicated wire copies, calculates multi-source confirmation strength, detects conflicting claims, deterministically rates breaking news velocity, and enriches incident ranking without compromising factual truth.

- [x] Independent Publisher Corroboration Engine (`PublisherCorroborationEngine.java`):
  - Deterministic entity grouping strictly separating total articles from independent confirmation.
  - Wire syndication detection and clustering (AP, Reuters, PTI, AFP, Bloomberg) to prevent syndicated copies from inflating confirmation scores.
  - 6-level corroboration strength classification: `UNCONFIRMED`, `SINGLE_SOURCE`, `DEVELOPING`, `MODERATE`, `STRONG`, `HIGHLY_CORROBORATED`.
  - Geographic source diversity engine computing multi-national reporting footprints and spread.
- [x] Publisher Reliability Intelligence Engine (`PublisherReliabilityEngine.java`):
  - Transparent, explainable, versioned (`1.0.0`) reliability scoring (0–100).
  - Four transparent components: Provenance (0–30), Technical Health (0–25), Metadata Quality (0–25), and Reporting Independence (0–20).
  - Explicit adherence to the principle: *Missing evidence is strictly never treated as negative evidence* (unregistered baseline 60.0, LOW confidence).
- [x] Conservative Conflicting Report Engine (`ConflictingReportEngine.java`):
  - Regex extraction of casualty numbers (deaths, injuries), financial damages, and containment status.
  - Distinguishes temporal progression (`TEMPORAL_UPDATE`) from contemporaneous divergence (`POTENTIAL_DIFFERENCE` / `UNRESOLVED`).
  - Identifies official statements versus witness/unverified claims.
- [x] Breaking News Velocity Engine (`BreakingNewsEngine.java`):
  - Independent publisher velocity calculation over rolling 3-hour windows.
  - Critical telemetry multipliers (e.g. major earthquakes, catastrophic storms).
  - Deterministic breaking states: `NORMAL`, `DEVELOPING`, `BREAKING`, `MAJOR_DEVELOPING`, `STABILIZING`.
- [x] Explainable Incident Ranking & Personalization Separation (`IntelligenceRankingEngine.java`):
  - Multi-factor factual ranking formula: Corroboration (35%), Impact (25%), Freshness (20%), Publisher Reliability (10%), Source Diversity (10%).
  - User personalization strictly isolated as an additive visual boost; zero alterations to underlying factuality or corroboration.
- [x] Persistence & Database Migrations:
  - Added Flyway migration `V8__event_intelligence_corroboration.sql` creating `event_corroboration_snapshots`.
  - Spring Data JPA entity `EventCorroborationSnapshotEntity` and repository.
  - In-memory 5-minute snapshot caching with automatic eviction.
- [x] REST API Layer (`EventIntelligenceController.java`):
  - `GET /api/v1/intelligence/clusters` with filtering by `minCorroboration`, `isBreaking`, `minImpact`, `status`, `category`.
  - `GET /api/v1/intelligence/clusters/{id}/corroboration`
  - `GET /api/v1/intelligence/clusters/{id}/conflicts`
  - `GET /api/v1/intelligence/breaking`
  - `GET /api/v1/intelligence/publishers/{idOrDomain}/reliability`
- [x] Midnight Orbit 2.0 Frontend Experience (`apps/web`):
  - `EventIntelligenceDrawer.tsx` extended with corroboration badges, breaking alert badges, conflict indicator pills, and explainable score breakdowns.
  - Dedicated Conflicts tab displaying structured claim reconciliation, differing casualty numbers, and timing notes.
  - Source diversity visualization showing reporting nations and independent outlets.
- [x] Comprehensive Verification Suite:
  - 396 backend tests passing (`mvn test -o`).
  - 217 frontend tests passing (`npm test -- --run`).
  - Next.js production build succeeded with zero errors.
  - 47 Python crawler pytest tests passing.

---

## Phase 13M: Geographic & Category Intelligence Engine (Completed)
**Goal:** Build a deterministic geographic and category intelligence engine that aggregates global news and events across administrative hierarchies (global, country, state/province, city), measures reporting coverage while enforcing volume invariants, classifies articles across 14 canonical categories with primary/secondary justifications, discovers regional, nearby, and cross-border incidents using PostGIS spatial geography, and visualizes intelligence dossiers in Midnight Orbit 2.0.

- [x] Deterministic Geographic Intelligence Engine (`GeographicIntelligenceEngine.java`):
  - Multi-level administrative hierarchy aggregation (global, sovereign countries, states/provinces, cities).
  - Geographic resolution using existing `GeographicKnowledgeRegistry` and `CountryRegistry`.
  - Preserves unconfirmed locations as `UNCERTAIN`; strictly rejects Null Island (`0.0, 0.0`) coordinates.
  - Never fabricates coordinates, geometries, or administrative boundaries.
- [x] Category Intelligence Engine (`CategoryIntelligenceEngine.java`):
  - Exhaustive support for all 14 canonical categories (`POLITICS_GOVERNMENT`, `BUSINESS_ECONOMY`, `BANKING_FINANCE`, `TECHNOLOGY_AI`, `SCIENCE_SPACE`, `HEALTH`, `ENVIRONMENT_CLIMATE`, `DISASTERS_ACCIDENTS`, `GEOPOLITICS_DEFENSE`, `ENERGY_INFRASTRUCTURE`, `EDUCATION`, `SPORTS`, `ENTERTAINMENT`, `CRIME_PUBLIC_SAFETY`).
  - Rule-based deterministic keyword lexicons and secondary justification logic.
  - Regional and country category spread analysis without LLMs.
- [x] Geographic Coverage Engine:
  - Measures observed knowledge per administrative zone: total collected, processed, independent publishers, corroborated event count, breaking event count, category distribution, latest timestamp, and freshness (`FRESH`, `RECENT`, `DORMANT`, `UNOBSERVED`).
  - Core Invariant Enforced: *News volume reflects reporting density and publisher presence, not real-world incident frequency or human risk.*
- [x] Regional & Cross-Border Event Discovery:
  - PostGIS native spatial queries (`ST_DWithin`, spatial distance, bounding box calculations).
  - Radius incident discovery (`/events/nearby`) using geodesic distance on `ST_SetSRID(ST_MakePoint(lon, lat), 4326)::geography`.
  - Multi-location and cross-border event detection (`/events/cross-border`).
- [x] Multi-Dimensional Trend Analytics:
  - Time-bucketed trends over configurable ranges (`1h`, `24h`, `48h`, `7d`, `30d`, `90d`, custom).
  - Concurrent in-memory caching with 5-minute TTL.
- [x] REST API Layer (`GeographicIntelligenceController.java`):
  - `GET /api/v1/geographic-intelligence/coverage`
  - `GET /api/v1/geographic-intelligence/coverage/countries`
  - `GET /api/v1/geographic-intelligence/coverage/regions`
  - `GET /api/v1/geographic-intelligence/coverage/cities`
  - `GET /api/v1/geographic-intelligence/categories`
  - `GET /api/v1/geographic-intelligence/categories/{categoryId}/coverage`
  - `GET /api/v1/geographic-intelligence/regions/{regionId}/intelligence`
  - `GET /api/v1/geographic-intelligence/regions/{regionId}/events`
  - `GET /api/v1/geographic-intelligence/regions/{regionId}/trends`
  - `GET /api/v1/geographic-intelligence/events/nearby`
  - `GET /api/v1/geographic-intelligence/events/cross-border`
  - `GET /api/v1/geographic-intelligence/trends`
- [x] Midnight Orbit 2.0 Frontend Experience (`apps/web`):
  - New `GeographicIntelligenceView.tsx` component with 4 intuitive views: Coverage Overview, 14 Categories Explorer, Regional Dossier, and Cesium fly-to integration.
  - Integrated into `NewsDrawer.tsx` under dedicated `[Geo & Categories]` tab with `13M` badge.
  - Prominent display of reporting density vs real-world risk disclaimer.
- [x] Comprehensive Verification Suite:
  - 412 backend tests passing (`mvn test -o`).
  - 223 frontend tests passing (`npm test -- --run`).
  - Next.js production build succeeded with zero errors.
  - 47 Python crawler pytest tests passing.

---

## Phase 13N: Personalized News Discovery & Relevance Engine (Completed)
**Goal:** Extend EARTHPULSE's high-veracity news intelligence platform to support explainable, privacy-preserving personalized discovery across user interests, canonical Phase 13M categories, preferred geographies, developing events, and corroborated stories without modifying factual credibility or chronological Latest News order.

- [x] Preference Validation & Canonical Bridging (`PersonalizedPreferenceValidator.java`):
  - Reuses Phase 13E client-side preference storage (`earthpulse_news_preferences_v1`) extended cleanly with canonical Phase 13M categories and preferred countries/states/cities.
  - Sanitizes inputs and bridges Phase 13E topics to Phase 13I/13M categories without server-side user profiles or authentication.
- [x] Deterministic Relevance & Deduplication Engine (`PersonalizedRelevanceEngine.java`):
  - Computes objective `factualScore` strictly isolated from additive `personalizationBoost`.
  - Produces non-fabricated `RelevanceReasonDto` signals distinguishing `PERSONALIZATION` vs `FACTUAL_INTELLIGENCE`.
  - Enforces strict invariants: zero mutation to corroboration counts, publisher reliability, breaking news status, or event impact; strict chronological `Latest News`; strict `LOCAL > REGIONAL > NATIONAL > UNCERTAIN` locality priority.
  - Deduplicates syndicated wire stories and same-cluster articles while preserving original canonical URLs and publisher attribution.
- [x] Privacy-Safe Service & Cache Isolation (`PersonalizedDiscoveryService.java`):
  - Caches strictly neutral candidate pools keyed only by objective scope (`timeRange:country:topic:q`).
  - Merges real archived PostgreSQL `processed_articles`, live `NewsService` feeds, and `EventIntelligenceService` clusters.
- [x] REST API Layer (`PersonalizedNewsController.java`):
  - Exposes `GET /api/v1/news/personalized` and `POST /api/v1/news/personalized` with `Cache-Control: no-store`.
  - Supports topics, categories, countries/regions/cities, corroboration tier, breaking filter, pagination, and deduplication.
- [x] Midnight Orbit 2.0 UI Integration (`apps/web`):
  - Integrated `[For You]` discovery feed mode, focus presets, `2+ Sources` / `Breaking` pills, transparent relevance reason pills, Globe `Locate`, and `Event Intel` deep-linking inside [`NewsDrawer.tsx`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/news/NewsDrawer.tsx).
  - Expanded existing `My Interests` control with canonical Phase 13M categories and preferred countries/cities/regions plus cross-panel `Follow` toggle in [`GeographicIntelligenceView.tsx`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/geo/GeographicIntelligenceView.tsx).

---

## Phase 13O: First-Party News API & Frontend Integration (Completed)
**Goal:** Replace external GDELT as the primary Global News provider with a unified first-party news API and Midnight Orbit 2.0 UI backed strictly by EARTHPULSE's collected and processed PostgreSQL archive (`processed_articles`, `collected_articles`, `news_publishers`, `publisher_sources`, `event_corroboration_snapshots`), with automatic post-processing visibility and truthful collection health reporting.

- [x] GDELT Primary Feed Removal & Provenance (`PersonalizedDiscoveryService.java`, `ProcessedArticleRepository.java`):
  - Removed live GDELT/`NewsService` fallback from `PersonalizedDiscoveryService`; queries strictly `processed_articles` via single-query `LEFT JOIN FETCH` over `publisher`, `source`, and `collectedArticle`.
  - Added `publishedAtConfidence`, `collectedAt`, `sourceName`, and truthful `earthpulse-rss` vs `earthpulse-crawler` provenance fields on `PersonalizedArticleDto`.
  - Retained legacy `/api/v1/news` and `/api/v1/news/location` routes as isolated auxiliary compatibility endpoints only.
- [x] Automatic Post-Processing Cache Eviction (`ProcessingCoordinator.java`, `ArticlesProcessedEvent.java`):
  - Publishes `ArticlesProcessedEvent` on batch completion when `processedCount > 0`.
  - Automatically invalidates `PersonalizedDiscoveryService`, `FirstPartyFeedService`, `GeographicIntelligenceService`, and `EventIntelligenceService` caches without restarts or manual triggers.
  - Added resilient deserialization support in `CollectionExecutionMode` (`CLI_RUNNER_SINGLE`, `CLI_RUNNER_DAEMON`, `API_TRIGGERED`) for historical CLI collection runs.
- [x] Unified First-Party Feed Controller & Telemetry (`FirstPartyFeedController.java`, `FirstPartyFeedService.java`):
  - Exposes `GET`/`POST /api/v1/news/feed` and `GET /api/v1/news/feed/status` with `Cache-Control: no-store`.
  - Reports active/allowed publishers, source health, processed vs pending article counts, latest publication timestamp, `FRESH`/`RECENT`/`DORMANT`/`UNOBSERVED` freshness states, and distinguishes `EMPTY` from `NO_MATCHES`.
- [x] Midnight Orbit 2.0 Global News Integration (`apps/web`):
  - Migrated `NewsDrawer.tsx` (`api.ts`) exclusively to `/api/v1/news/feed` with `1h`/`24h`/`48h`/`7d`/`30d` (default `30d`) windows, truthful pipeline/coverage status strip, delayed processing banners, and honest `EMPTY` / `NO_MATCHES` / `REQUEST_FAILED` states.
  - Removed all GDELT rate-limit banners, retry timers, and attribution from the primary Global News drawer and [`Header.tsx`](file:///home/kuber/earthpulse/EARTHPULSE/apps/web/src/components/layout/Header.tsx).

---

## Phase 13P: Production Readiness & Reliability Audit (Completed)
**Goal:** Verify and harden the complete backend-independent scheduled collection, crawling, processing, monitoring, and recovery infrastructure so news collection and delivery operate reliably without requiring the local development API server to remain powered on.

- [x] Independent Scheduled Collection & Processing Lifecycle (`.github/workflows/news-collector.yml`, `CollectionRunner.java`, `ProcessingRunner.java`):
  - Integrated Python 3.13 + Scrapy bounded crawling (`--mode ALL --max-articles 15 --timeout 90`, `continue-on-error: true`) directly ahead of Java RSS/API collection in `.github/workflows/news-collector.yml` on cron `7,37 * * * *`.
  - Enabled automatic post-collection processing drain (`--earthpulse.collection.run-processing-after-collection=true`) in `CollectionRunner` plus clean JVM exit in standalone `ProcessingRunner` `SCHEDULED` mode.
  - Added secret normalization for `postgres://`, `postgresql://`, and `jdbc:postgresql://` URIs in both GitHub Actions and Scrapy (`services/crawler/config/settings.py`).
- [x] Source Isolation, Crawler Fallback & HTTP Hardening (`PublisherSourceRepository.java`, `PublisherSourceFetcher.java`, `crawl_coordinator.py`):
  - Excluded `PERMITTED_HTML` sources from Java `CollectionLeaseService` so Scrapy owns web crawls cleanly without Java `AuthorizedHtmlFetcher` causing spurious HTTP 404 degradations.
  - Hardened `PublisherSourceFetcher` to close streams on all non-2xx responses and parse both integer seconds and RFC 1123 `Retry-After` dates across `429` and `503`.
  - Added sitemap-to-listing fallback (`NewsSitemapSpider` -> `NewsListingSpider`), DB active checks, and test-fixture exclusion (`testnewswire.example.com`) in `CrawlCoordinator`.
- [x] Truthful Collection & Workflow Telemetry (`FirstPartyCollectionStatusDto.java`, `FirstPartyFeedService.java`, `NewsDrawer.tsx`):
  - Extended `/api/v1/news/feed/status` with `lastWorkflowExecutedAt`, `lastCollectionExecutionMode`, `lastCollectionWorkerId`, `lastRunSourcesSucceeded`, `lastRunSourcesFailed`, and `dueSourcesCount`, separating last workflow execution from last successful `COMPLETED` collection.
- [x] Publisher Coverage Audit & Backup Runbook (`docs/phase_13p_completion_report.md`, `docs/operations-backup-recovery.md`):
  - Audited all 21 configured publishers (live-probed 200 valid RSS vs 403 Forbidden vs 404 vs timeout) and documented `pg_dump`/`pg_restore` backup & lease recovery procedures.

---

## Phase 13Q: GitHub Actions Cloud Activation & Live Feed Acceptance (Partially Verified / Blocked on Remote GitHub Setup)
**Goal:** Verify and harden hosted GitHub Actions workflow DB normalization, multi-stage execution order, cross-process feed cache invalidation, and live DB-to-feed delivery.

- [x] Cloud DB Normalization & 3-Stage Workflow Pipeline (`.github/workflows/news-collector.yml`):
  - Reordered execution cleanly (`db-config` -> `Stage 1: Headless Java SCHEDULED RSS/API & Flyway` -> `Stage 2: Bounded Scrapy Crawl` -> `Stage 3: Headless Java SCHEDULED Processing Drain`), ensuring schema initialization precedes crawling even on fresh cloud DBs.
  - Added Python `urllib.parse` normalization stripping embedded `user:pass@` out of `jdbc_url` (compatibility with `org.postgresql.Driver`), preserving `?sslmode=require`, injecting credentials cleanly into `py_url`, masking secrets, and failing fast if credentials are unset.
- [x] Cross-Process Feed Cache Freshness (`PersonalizedDiscoveryService.java`, `FirstPartyFeedService.java`, `ProcessingCoordinator.java`):
  - Extracted shared `ProcessingCoordinator.drainAllDueBatches(...)` across `CollectionRunner` and `ProcessingRunner`.
  - Added 5-second cross-process DB `count()` watermark checks so standalone Web API servers evict stale caches within <= 5s after external GitHub Actions writes to PostgreSQL.
- [ ] Hosted GitHub Actions Cloud Execution (Blocked Locally):
  - Local 3-stage offline execution, Global/India API delivery, and 725 total automated tests passed cleanly; hosted GitHub Actions `workflow_dispatch` awaits configuring a GitHub remote (`git remote`), installing/authenticating `gh` (or triggering via GitHub Web UI), and adding repository DB secrets (`SPRING_DATASOURCE_URL` or `DATABASE_URL`).

---

## Phase 13R: Publisher Coverage Expansion & Source Activation (Completed Locally / Awaiting Remote Push)
**Goal:** Expand policy-compliant, live-verified Global and India publisher coverage across EARTHPULSE while respecting `robots.txt`, HTTP `403`/`404` publisher boundaries, SSRF safeguards, wire attribution, and deduplication.

- [x] Policy-Compliant Publisher Discovery & Feed Repair (`V9__phase_13r_publisher_expansion.sql`, `PublisherSeedCatalog.java`, `SourcePolicyEngine.java`):
  - Expanded registry from 21 publishers (`1` active `ALLOWED`: `The Hindu`) to 24 registered publishers with **17 live-verified `ALLOWED` & `HEALTHY (200)` publishers** (**9 India**: `The Indian Express`, `The Hindu`, `Hindustan Times`, `India Today`, `Scroll.in`, `Times of India`, `Deccan Herald`, `The Better India`, `ABP Live`; **8 Global**: `Deutsche Welle`, `BBC News`, `The Guardian`, `Euronews`, `South China Morning Post`, `Al Jazeera English`, `France 24`, `NPR News`) spanning **28 active RSS feeds + 1 `PERMITTED_HTML` crawl**.
  - Onboarded `The Indian Express`, `Hindustan Times`, and `Times of India`; repaired canonical HTTP `200` feed URLs for `Deccan Herald`, `Scroll.in`, `The Better India`, `Guardian Environment`, and `SCMP Asia News`.
  - Explicitly kept `Sky News` (`RESTRICTED`), `Business Standard`, `Firstpost`, `News18`, `Onmanorama`, `CBC News` (`TEMPORARILY_UNAVAILABLE`), `NDTV News` (`UNCERTAIN`), and `reuters.com` inactive/excluded from polling.
- [x] Wire Attribution & Scheduled Throughput Alignment (`PersonalizedDiscoveryService.java`, `CollectionProperties.java`, `application.yml`, `.github/workflows/news-collector.yml`):
  - Fixed wire-syndication mapping so `corroborationCount` stays `1` (`SINGLE_SOURCE`) unless corroborated by an independent multi-publisher cluster, preserving accurate `deduplicatedWireCount`.
  - Raised default collection `batchSize` (`10` -> `25`; `30` in GitHub Actions) and Stage 3 `PROCESSING_BATCH_SIZE` (`50` -> `200`) to drain multi-publisher volume cleanly in a single workflow run.
- [x] End-to-End Live Feed & Test Verification (`docs/phase_13r_completion_report.md`):
  - Live collection + processing verified **`2,099` collected and `2,099` processed articles** (`0 PENDING`, `0 FAILED`) across all 17 `ALLOWED` publishers (`1,632` India + `467` Global), `28/28` due RSS sources succeeding in one batch, and live Global/IN/GB/DE `/api/v1/news/feed` delivery (`727` automated tests passing: `442` backend + `234` frontend + `51` Python crawler).

---

## Phase 13S: Near-Real-Time News Delivery & Freshness Optimization (Completed Locally / Hosted Run Blocked on Remote GitHub)
**Goal:** Improve measurable collection, processing, breaking-news velocity detection, cache invalidation, and UI refresh responsiveness without fabricating real-time guarantees or bypassing publisher policies.

- [x] End-to-End Latency Measurement & Adaptive Scheduling (`CollectionScheduler.java`, `CollectionCoordinator.java`, `CollectionProperties.java`, `application.yml`):
  - Measured actual baseline and incremental pipeline timestamps (`117s` -> `86s` minimum publish-to-collect on active RSS; `4,610 ms` collection across 28 due RSS sources; `7s` median collect-to-process via single `drainAllDueBatches`; `19.8 ms` warm ranked / `16.2 ms` warm latest API responses).
  - Upgraded `CollectionScheduler` to adjust polling cadence using newly accepted article yield (`5m` for trusted high-velocity active feeds yielding new stories, `15m` standard, `1.5x` progressive backoff up to `60m` on consecutive HTTP `200` zero-new or `304` checks), while enforcing `PERMITTED_HTML` (>= 30m) and `crawlDelaySeconds` safety floors. Raised default `batchSize` to `30`.
- [x] Deduplication-Aware Breaking News & Cross-Process Freshness (`PersonalizedRelevanceEngine.java`, `PersonalizedDiscoveryService.java`, `FirstPartyFeedService.java`, `ProcessedArticleRepository.java`):
  - Prevented pure wire-syndicated duplicates from inflating corroboration or triggering false `BREAKING` alerts, while promoting independent `3h` multi-publisher velocity (`DEVELOPING` / `BREAKING` / `MAJOR_DEVELOPING`) strictly separated from `Latest News` chronology and personalization.
  - Added `findLatestProcessedAt()` cross-process watermark checks and expanded candidate retrieval (`200` -> `300`), plus `latestArticleAgeMinutes`, `lastCollectionDurationMs`, `lastProcessingLatencySeconds`, `recentMedianPublishToCollectSeconds`, and `FRESH`/`RECENT`/`STALE`/`ERROR`/`UNOBSERVED` states.
- [x] Visibility-Aware Frontend Auto-Refresh & Telemetry Banner (`NewsDrawer.tsx`, `api.ts`, `FirstPartyFeed.test.ts`):
  - Added silent `60s` auto-refresh (`15s` retry when `processingDelayed`), `30s`-debounced focus refresh, and `AUTO 60s` / `PAUSED` toggle alongside latest age, worker/mode, processing timestamp, source health, and ingest lag telemetry.
- [ ] Hosted GitHub Actions Cloud Run (`docs/phase_13s_completion_report.md`):
  - Hosted cloud workflow remains **BLOCKED** locally (`git remote -v` empty, `gh` CLI unavailable); all 735 automated tests (`448` backend + `236` frontend + `51` Python crawler), ESLint, Next.js build, and live local `2,324`-article pipeline verified cleanly after final edits.

---

## Phase 13T: Location News First-Party Feed Migration (Completed)
**Goal:** Migrate the Location News tab inside `EnvironmentalDetailPanel.tsx` off legacy GDELT `/api/v1/news/location` onto EARTHPULSE's PostgreSQL + PostGIS first-party intelligence archive without GDELT fallbacks.

- [x] First-Party Location Endpoint & PostGIS Queries (`ProcessedArticleRepository.java`, `PersonalizedDiscoveryService.java`, `PersonalizedRelevanceEngine.java`, `FirstPartyFeedService.java`, `FirstPartyFeedController.java`):
  - Exposed `GET /api/v1/news/feed/location` supporting city/location, region, any ISO-2 country (including non-24 presets like `IR`), verified spatial coordinates (`ST_DWithin` on GiST `location` index), `24h`/`48h`/`7d` time windows, category filtering, and strict `LOCAL > REGIONAL > NATIONAL > UNCERTAIN` ordering while excluding unrelated global noise.
- [x] Frontend Migration & Complete GDELT Removal (`EnvironmentalDetailPanel.tsx`, `apps/web/src/lib/api.ts`):
  - Added `fetchFirstPartyLocationNews()`, removed `GDELT Rate Limit Active (5s Cooldown)` banners and retry countdown locks from Location News, preserved Atmosphere & Weather panels cleanly, and surfaced truthful `LOADING`, `OK`, `EMPTY`, `NO_MATCHES`, `REQUEST_FAILED`, and `STALE`/`ERROR` states with publisher provenance and timestamp confidence.
- [x] Live 5-Location Acceptance & Tests (`docs/phase_13t_location_news_first_party_migration.md`):
  - Live-verified against PostgreSQL (`2,324` articles) for `Bengaluru` (`24h`/`7d`), `Mumbai`, `London`, `New York`, `Razavi Khorasan, Iran` (`48h`/`7d`, honest `NATIONAL` Iran coverage with zero fake local news), and `Reykjavik` (`NO_MATCHES`) with zero GDELT log activity (`239` frontend Vitest, `51` pytest, `451` backend run / `450` passed / `1` pre-existing `OpenMeteoLiveConnectivityTest` skipped).

---

## Phase 14: Geofences & User Dossiers (Planned)
**Goal:** Custom user watches, geographical geofence alerts, notification dispatches, and intelligence dossiers.
- User accounts and authentication with strict data privacy
- Custom geographic geofences (e.g., "Alert me to critical events within 500km of London")
- Notification subscriptions (Web push, email digests)
- Event correlation linking GDELT news clusters with physical natural hazards
- Bookmarked briefings and intelligence dossiers

---

## Phase 13: Production Cloud Infrastructure & Enterprise Hardening
**Goal:** Enterprise reliability, cloud container deployment, multi-region CDN caching, and security auditing.

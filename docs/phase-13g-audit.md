# EARTHPULSE Phase 13G — Pre-Implementation Repository Audit
## Global Publisher Discovery & Source Registry

**Audit Timestamp:** November 10, 2026  
**Auditor:** Senior Backend Architect & Reliability Engineer  
**Status:** APPROVED FOR IMPLEMENTATION  

---

## 1. Existing Architecture Findings

### Monorepo Structure & Guardrails
- **Root Directory**: `~/earthpulse/EARTHPULSE`
- **Frontend**: Next.js 14 App Router in `apps/web` using TypeScript, Tailwind CSS, shadcn/ui, Cesium 3D Globe, Vitest.
- **Backend**: Spring Boot 3.3.5 on Java 21 LTS in `services/api`, Maven modular monolith.
- **Database**: PostgreSQL 16 with PostGIS 3.4 spatial extension running containerized on port `5433` (`earthpulse-postgres`).
- **Architectural Guardrails (from AGENTS.md)**:
  - Strict preservation of directory boundaries (`apps/web`, `services/api`, `infrastructure/docker`).
  - Modular monolith structure preserved in `services/api`; no premature microservices.
  - APIs strictly prefixed under `/api/v1/*` with explicit DTOs/records and standardized HTTP status codes.
  - Zero synthetic or fabricated news/disaster data in production pipelines.
  - Zero hard-coded credentials; environment variables via `.env.example`.

### Current Git State
- **Branch**: `main`
- **Latest Commit**: `a7f7c64 docs(roadmap): document completion of Phase 13C.3 and Phase 13F`
- **Working Tree**: Completely clean, zero uncommitted changes.

---

## 2. Existing News Provider Architecture

The current news system consists of:
1. **`NewsProviderClient.java`**: Pluggable provider interface defining `getProviderId()`, `isAvailable()`, `fetchNews()`, and `fetchLocationNews()`.
2. **`GdeltNewsClient.java`**: Primary client calling GDELT DOC 2.0 API with single-flight locking, 5.2s interval rate limiting, and 30s cooldown backoff.
3. **`TheNewsApiClient.java`**: Secondary client calling TheNewsAPI with 350ms burst spacing, 60s cooldown, and automatic fallback failover.
4. **`NewsService.java`**: Orchestrates global and location news retrieval, country filtering, timespan normalization, topic categorization, personalization ranking boosts, and stale-cache fallbacks.
5. **`NewsCacheService.java`**: In-memory LRU bounded cache with single-flight mutexes and negative cache tracking.
6. **`CountryRegistry.java`**: 24 sovereign jurisdiction definitions with query synthesis.
7. **`NewsRankingService.java`**: Multi-factor story ranking, Jaccard wire clustering, recency decay, and interest scoring.
8. **`GeographicRelevanceEngine.java`**: Categorizes location news into `LOCAL`, `REGIONAL`, `NATIONAL`, `UNCERTAIN`.
9. **`EventClusteringEngine.java` (Phase 13F)**: Corroborates news stories with physical sensor telemetry (USGS, GDACS, NASA EONET, NOAA) and evaluates deterministic evolution states (`EMERGING`, `ESCALATING`, `STABILIZING`, `RESOLVED`, `UNKNOWN`).

**Critical Phase 13G Invariant**:
The existing GDELT and TheNewsAPI integrations remain 100% active and untouched. Phase 13G builds the independent publisher registry and discovery foundation alongside them without disrupting live news feeds.

---

## 3. Existing Database Schema Relevant to News

1. **Flyway Migrations Present**:
   - `V1__init_spatial_schema.sql`: `events` table with PostGIS geometry, spatial GiST index, temporal indexes.
   - `V2__add_ingestion_and_source_tracking.sql`: `events` deduplication columns (`source_id`, `external_id`) and `ingestion_source_status` operational table for sensor feeds.
   - `V3__extend_event_model_for_global_intelligence.sql`: `events` lifecycle status, validity bounds, physical measurements.
2. **Observation**:
   - No relational schema currently exists for news publishers, RSS/Atom feeds, crawler policies, or publisher health checks.
   - Currently, news articles are transiently fetched and cached in memory (with historical news storage planned for Phase 13H).
   - Phase 13G introduces Flyway migration `V4__publisher_registry.sql` creating the dedicated publisher and source tables.

---

## 4. Reusable Components & Patterns

1. **Pagination & Error Handling**:
   - `com.earthpulse.api.common.PagedResponse<T>`: In-memory and Spring Data `Page` pagination wrapper.
   - `com.earthpulse.api.common.ErrorResponse`: Standardized JSON error response envelope.
   - `com.earthpulse.api.common.GlobalExceptionHandler`: Validation and not-found exception handler.
   - `com.earthpulse.api.common.ResourceNotFoundException`: Standard 404 exception.
2. **HTTP Client & Concurrency**:
   - Java 21 `java.net.http.HttpClient` with HTTP/2 and modern `java.time.Duration` timeouts.
   - `ReentrantLock` and `ConcurrentHashMap` for thread-safe per-domain concurrency and throttling.
3. **Geo & Country Metadata**:
   - `CountryRegistry.java`: ISO country codes and sovereign nation metadata.
4. **Testing Infrastructure**:
   - `@SpringBootTest` with `@AutoConfigureMockMvc` for REST controller tests.
   - Mockito and AssertJ for deterministic unit testing without external network calls.

---

## 5. Files That Need Modification

1. **`services/api/src/main/resources/application.yml`**:
   - Add `earthpulse.publisher-registry` configuration block (default timeouts, discovery limits, throttling intervals, user-agent string).
2. **`services/api/pom.xml`**:
   - Verify XML parser capabilities; Java 21 built-in `javax.xml.parsers.DocumentBuilderFactory` and `XMLInputFactory` are available and will be configured with strict XXE protection.
3. **`apps/web/src/lib/api.ts`**:
   - Add TypeScript interfaces (`PublisherDto`, `PublisherSourceDto`, `PublisherSummaryDto`, etc.) and API client functions for publisher querying.

---

## 6. New Files Planned for Phase 13G

### Database Migration
- `services/api/src/main/resources/db/migration/V4__publisher_registry.sql`

### Backend Domain Entities & Enums (`com.earthpulse.api.publisher.model` & `entity`)
- `PublisherType.java`: Enum (`INTERNATIONAL_WIRE`, `NATIONAL_BROADCASTER`, `REGIONAL_PRESS`, `LOCAL_NEWS`, `FINANCIAL`, `TECH_SCIENCE`, `GOVERNMENT_PUBLIC`, etc.)
- `AccessMethod.java`: Enum (`RSS`, `ATOM`, `OFFICIAL_API`, `PERMITTED_HTML`)
- `CoverageScope.java`: Enum (`GLOBAL`, `NATIONAL`, `REGIONAL`, `LOCAL`)
- `PolicyEligibility.java`: Enum (`ALLOWED`, `RESTRICTED`, `UNCERTAIN`, `TEMPORARILY_UNAVAILABLE`, `DISABLED`)
- `HealthStatus.java`: Enum (`HEALTHY`, `DEGRADED`, `UNAVAILABLE`, `POLICY_RESTRICTED`, `COOLDOWN`, `UNKNOWN`)
- `PublisherEntity.java`: JPA entity mapping to `news_publishers`.
- `PublisherSourceEntity.java`: JPA entity mapping to `publisher_sources`.
- `PublisherPolicyCheckEntity.java`: JPA entity mapping to `publisher_policy_checks`.
- `PublisherHealthCheckEntity.java`: JPA entity mapping to `publisher_health_checks`.

### Repositories (`com.earthpulse.api.publisher.repository`)
- `PublisherRepository.java`: JPA + JpaSpecificationExecutor for advanced filtering.
- `PublisherSourceRepository.java`: Query sources by publisher, eligibility, and health.
- `PublisherPolicyCheckRepository.java`: History of policy decisions.
- `PublisherHealthCheckRepository.java`: History of health evaluations.

### DTOs (`com.earthpulse.api.publisher.dto`)
- `PublisherDto.java`: Full publisher record.
- `PublisherSourceDto.java`: Source/feed record.
- `PublisherSummaryDto.java`: Registry aggregate summary.
- `PublisherHealthDto.java`: Current health status and history.
- `DiscoverPublisherRequest.java`: Controlled discovery input.
- `DiscoveryResultDto.java`: Discovered feeds and metadata.

### Core Services (`com.earthpulse.api.publisher.service`)
- `SafeUrlValidator.java`: SSRF protection, private IP blocking, redirect destination validation, protocol validation.
- `RobotsPolicyParser.java`: Fetches and parses `robots.txt`, matches user-agents and path rules.
- `SourcePolicyEngine.java`: Automated policy and legal eligibility assessment (`ALLOWED`, `RESTRICTED`, `UNCERTAIN`).
- `FeedAutodiscoveryService.java`: HTML link tag extraction and XML feed verification (RSS 2.0 / Atom).
- `SourceHealthMonitor.java`: Per-domain concurrency, throttling, exponential backoff, Retry-After handling.
- `PublisherRegistryService.java`: Registry CRUD, filtering, seeding, rechecks, and summary aggregation.
- `PublisherSeedCatalog.java`: Curated seeds for India and International candidate publishers.

### REST Controller (`com.earthpulse.api.publisher`)
- `PublisherController.java`: Endpoints at `/api/v1/publishers` (`GET`, `GET /{id}`, `GET /{id}/sources`, `GET /{id}/health`, `GET /summary`, `POST /discover`, `POST /{id}/recheck`, `POST /{id}/disable`).

### Test Suites (`services/api/src/test/java/com/earthpulse/api/publisher`)
- `SafeUrlValidatorTest.java`: SSRF, loopback, link-local, AWS metadata, private IPv4/IPv6 blocking.
- `RobotsPolicyParserTest.java`: User-agent matching, disallow rules, path hierarchy, wildcards.
- `SourcePolicyEngineTest.java`: Automated eligibility rules, paywall detection, 403 vs 429 distinction.
- `FeedAutodiscoveryTest.java`: HTML parsing, `<link>` tag detection, XML root validation, malformed markup safety.
- `PublisherRegistryServiceTest.java`: Publisher deduplication, canonical domain normalization, multiple sources.
- `PublisherControllerTest.java`: MockMvc endpoint testing, filtering, pagination, summary responses.

---

## 7. Integration Risks & Mitigation Strategies

| Risk | Impact | Mitigation Strategy |
| :--- | :--- | :--- |
| **SSRF (Server-Side Request Forgery)** | High Security Risk | Dedicated `SafeUrlValidator` resolves DNS before request, strictly rejects private IP ranges (`127.0.0.0/8`, `10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `169.254.0.0/16`, `::1`), and re-validates redirect URLs. |
| **XML External Entity (XXE) Injection** | High Security Risk | Disable `DOCTYPE` declarations, external DTDs, and entity expansion in all `DocumentBuilderFactory` / `XMLInputFactory` instances. |
| **Resource Exhaustion (Slowloris / Large Payloads)** | High Availability Risk | Strict connect (5s) and read (8s) timeouts; enforce maximum response byte limits (max 2MB for feeds/HTML). |
| **False Legal Claims on Public Feeds** | Legal / Compliance Risk | Strictly treat public RSS feeds as `UNCERTAIN` unless explicit syndication/open policy is verified; never infer commercial rights from robots.txt alone. |
| **Domain Throttling Contention** | Reliability Risk | Per-domain concurrency limits and independent lockouts so slow or failing publishers never block checks on other publishers. |

---

## 8. Recommended Implementation Sequence

1. **Step 1**: Write Flyway migration `V4__publisher_registry.sql` and verify database migration.
2. **Step 2**: Create domain models, enums, JPA entities, and Spring Data repositories.
3. **Step 3**: Implement security foundational utilities (`SafeUrlValidator` with SSRF and redirect controls).
4. **Step 4**: Implement policy engine (`RobotsPolicyParser`, `SourcePolicyEngine`).
5. **Step 5**: Implement discovery engine (`FeedAutodiscoveryService`, `PublisherSeedCatalog`).
6. **Step 6**: Implement health monitoring and registry orchestration (`SourceHealthMonitor`, `PublisherRegistryService`).
7. **Step 7**: Implement REST controller (`PublisherController`).
8. **Step 8**: Implement automated test suites (unit + MockMvc).
9. **Step 9**: Conduct controlled live verification against real candidate publishers.
10. **Step 10**: Verify frontend builds and tests (`apps/web`).
11. **Step 11**: Create documentation (`docs/phase-13g-completion-report.md`) and Git commit.

---

**Audit Conclusion:** Architecture verified. Zero blockers detected. Ready to proceed with Step 1.

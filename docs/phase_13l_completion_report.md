# EARTHPULSE Phase 13L Completion Report
## Global News Intelligence & Corroboration Engine

**Completion Date:** November 11, 2026  
**Status:** Completed & Empirically Verified  
**Scope:** Multi-Source Corroboration Engine, Transparent Publisher Reliability (v1.0.0), Conservative Conflicting Report Extraction, Breaking News Velocity Engine, Explainable Fact-First Ranking, PostgreSQL Snapshots Migration (`V8`), REST APIs, and Midnight Orbit 2.0 Frontend Drawer Integration.

---

## 1. Executive Summary

Phase 13L elevates EARTHPULSE from a multi-provider news and natural event aggregator into an authoritative, explainable global intelligence platform. In complex humanitarian, climatic, and geopolitical crises, news agencies frequently publish syndicated wire copies, revise casualty statistics, or issue conflicting preliminary claims. Phase 13L introduces deterministic, mathematical verification that distinguishes independent multi-source corroboration from syndicated copy volume, flags substantive report conflicts, transparently rates publisher reliability without black-box AI, and surfaces genuine breaking news velocity.

### Key Milestones Achieved
1. **Independent Corroboration Invariant**: Enforces $\text{Article Count} \neq \text{Corroboration}$. Syndicated copies of wire stories (AP, Reuters, PTI, AFP, Bloomberg) are clustered and counted as a single independent publisher signal.
2. **Deterministic Corroboration Strength**: Classifies incidents across 6 transparent tiers: `UNCONFIRMED`, `SINGLE_SOURCE`, `DEVELOPING` (2 publishers), `MODERATE` (3–4), `STRONG` (5–7), and `HIGHLY_CORROBORATED` ($\ge 8$).
3. **Transparent Publisher Reliability (v1.0.0)**: Transparent, deterministic 0–100 reliability scoring with 4 explainable components: Provenance (0–30), Technical Health (0–25), Metadata Quality (0–25), and Independence (0–20).
4. **Missing Evidence $\neq$ Negative Evidence**: Unregistered external publishers receive a neutral baseline score (60.0 / 100) with `LOW` confidence and an explicit missing evidence audit note.
5. **Conservative Conflicting Report Engine**: Regex-driven extraction of casualty numbers (fatalities/injuries), financial damages, and containment status. Distinguishes temporal progression (`TEMPORAL_UPDATE`) from contemporaneous divergence (`POTENTIAL_DIFFERENCE` / `UNRESOLVED`).
6. **Breaking News Velocity Engine**: Velocity scored strictly on *independent publisher arrival rates* within a 3-hour window multiplied by critical physical telemetry signals. Prevents breaking alerts from syndicated floods.
7. **Explainable Incident Ranking**: Multi-factor 0–100 factual score based on Corroboration (35%), Impact (25%), Freshness (20%), Publisher Reliability (10%), and Source Diversity (10%). Personalization is strictly isolated as an additive visual boost.
8. **PostgreSQL Snapshots (`V8`)**: Flyway migration creating `event_corroboration_snapshots` table with GIN/B-tree indexes, persisting complete cluster states with automatic 5-minute caching.
9. **Midnight Orbit 2.0 Frontend**: Extended `EventIntelligenceDrawer.tsx` with corroboration badges, breaking alerts, conflict indicator pills, structured claim reconciliation tab, and source diversity maps.
10. **Zero Regressions & Full Parity**: 396 Java backend tests passing, 217 Next.js Vitest tests passing, 47 Python crawler tests passing, and clean production build.

---

## 2. Architecture & Computational Core

```
┌────────────────────────────────────────────────────────────────────────┐
│               EARTHPULSE Multi-Channel News Ingestion                  │
│   - Live News Providers (GDELT, Secondary Provider)                   │
│   - Local Articles (RSS Feeds & Python Scrapy Crawler)                │
│   - Physical Event Telemetry (USGS Earthquakes, GDACS Hazards)        │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│         Phase 13L Corroboration & Intelligence Orchestrator            │
│                                                                        │
│   ┌────────────────────────────────────────────────────────────────┐   │
│   │               PublisherCorroborationEngine                     │   │
│   │   - Domain grouping & Canonical Publisher mapping              │   │
│   │   - Wire copy deduplication (PTI, AP, Reuters, AFP, Bloomberg) │   │
│   │   - Independent publisher counting                             │   │
│   │   - Corroboration tiers (UNCONFIRMED -> HIGHLY_CORROBORATED)   │   │
│   │   - Source diversity (Countries, Regions, Continental spread)  │   │
│   └───────────────────────────────┬────────────────────────────────┘   │
│                                   │                                    │
│   ┌───────────────────────────────┴────────────────────────────────┐   │
│   │               PublisherReliabilityEngine (v1.0.0)              │   │
│   │   - Provenance & Registry Verification Status (0-30 pts)       │   │
│   │   - Longitudinal Source Health & Availability (0-25 pts)       │   │
│   │   - Metadata Completeness (timestamps, geo, topics) (0-25 pts) │   │
│   │   - Reporting Independence & Multi-feed Presence (0-20 pts)    │   │
│   │   - Neutral baseline (60.0, LOW confidence) for unlisted       │   │
│   └───────────────────────────────┬────────────────────────────────┘   │
│                                   │                                    │
│   ┌───────────────────────────────┴────────────────────────────────┐   │
│   │               ConflictingReportEngine                          │   │
│   │   - Casualty discrepancies (fatalities, injuries)              │   │
│   │   - Containment status (contained vs spreading)                │   │
│   │   - Official agencies vs witness/informal claims               │   │
│   │   - Temporal update resolution vs unresolved differences       │   │
│   └───────────────────────────────┬────────────────────────────────┘   │
│                                   │                                    │
│   ┌───────────────────────────────┴────────────────────────────────┐   │
│   │               BreakingNewsEngine                               │   │
│   │   - Velocity: independent publishers / 3.0 hr window           │   │
│   │   - Telemetry acceleration multipliers                         │   │
│   │   - States: NORMAL, DEVELOPING, BREAKING, MAJOR_DEVELOPING     │   │
│   └───────────────────────────────┬────────────────────────────────┘   │
│                                   │                                    │
│   ┌───────────────────────────────┴────────────────────────────────┐   │
│   │               IntelligenceRankingEngine                        │   │
│   │   - Fact-first multi-factor score (0-100)                      │   │
│   │   - Corroboration 35%, Impact 25%, Freshness 20%,              │   │
│   │     Reliability 10%, Source Diversity 10%                      │   │
│   │   - Additive personalization boost (strictly isolated)         │   │
│   └───────────────────────────────┬────────────────────────────────┘   │
└───────────────────────────────────┼────────────────────────────────────┘
                                    │
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                    Persistence & API Interfaces                        │
│   - PostgreSQL 16 `event_corroboration_snapshots`                      │
│   - 5-Minute In-Memory Concurrent Cache                                │
│   - REST API: /api/v1/intelligence/*                                   │
│   - apps/web: EventIntelligenceDrawer (Midnight Orbit 2.0)             │
└────────────────────────────────────────────────────────────────────────┘
```

---

## 3. Database Schema & Persistence

Flyway migration `V8__event_intelligence_corroboration.sql`:

```sql
CREATE TABLE IF NOT EXISTS event_corroboration_snapshots (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    cluster_id VARCHAR(128) NOT NULL,
    independent_publisher_count INT NOT NULL DEFAULT 0,
    total_article_count INT NOT NULL DEFAULT 0,
    syndicated_article_count INT NOT NULL DEFAULT 0,
    corroboration_strength VARCHAR(32) NOT NULL DEFAULT 'UNCONFIRMED',
    corroboration_score DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    distinct_countries_count INT NOT NULL DEFAULT 0,
    reporting_countries JSONB,
    source_diversity JSONB,
    conflicts_summary JSONB,
    conflict_count INT NOT NULL DEFAULT 0,
    breaking_news_state VARCHAR(32) NOT NULL DEFAULT 'NORMAL',
    is_breaking BOOLEAN NOT NULL DEFAULT FALSE,
    breaking_velocity DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    score_breakdown JSONB,
    algorithm_version VARCHAR(16) NOT NULL DEFAULT '1.0.0',
    calculated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_corroboration_cluster_id ON event_corroboration_snapshots(cluster_id);
CREATE INDEX IF NOT EXISTS idx_corroboration_strength ON event_corroboration_snapshots(corroboration_strength);
CREATE INDEX IF NOT EXISTS idx_corroboration_breaking ON event_corroboration_snapshots(is_breaking);
CREATE INDEX IF NOT EXISTS idx_corroboration_calculated ON event_corroboration_snapshots(calculated_at DESC);
CREATE INDEX IF NOT EXISTS idx_corroboration_countries_gin ON event_corroboration_snapshots USING GIN (reporting_countries);
```

---

## 4. REST API Specification

| Endpoint | Method | Description |
| :--- | :--- | :--- |
| `/api/v1/intelligence/clusters` | `GET` | Paginated incident clusters with corroboration, breaking news state, and conflicts. Filters: `minCorroboration`, `isBreaking`, `minImpact`, `status`, `category`. |
| `/api/v1/intelligence/clusters/{id}/corroboration` | `GET` | Detailed multi-source corroboration report, listing independent publishers, wire copy groups, and source diversity metrics. |
| `/api/v1/intelligence/clusters/{id}/conflicts` | `GET` | List of structured report discrepancies (casualty counts, damages, status) with reconciliation rationale. |
| `/api/v1/intelligence/clusters/{id}/timeline` | `GET` | Chronological event progression timeline. |
| `/api/v1/intelligence/breaking` | `GET` | High-velocity breaking news incidents sorted by independent publisher velocity. |
| `/api/v1/intelligence/publishers/{idOrDomain}/reliability` | `GET` | Versioned publisher reliability intelligence (0–100 score, 4-factor breakdown, evidence signals, and missing evidence notes). |

### Example Live Response: Publisher Reliability
```json
{
  "publisherId": "ebcf46cb-5831-4f96-9bca-76accbe11ca9",
  "publisherName": "The Hindu",
  "domain": "thehindu.com",
  "reliabilityScore": 90.0,
  "confidence": "HIGH",
  "algorithmVersion": "1.0.0",
  "scoreComponents": {
    "provenance": 30.0,
    "sourceHealth": 25.0,
    "metadataQuality": 15.0,
    "reportingIndependence": 20.0
  },
  "evidenceSignals": [
    "Provenance: Source registry verification status is fully confirmed/ALLOWED (+30 pts)",
    "Technical Health: Consistently healthy collection telemetry (+25 pts)",
    "Metadata Completeness: Baseline score applied (+15 pts)",
    "Reporting Independence: Established multi-feed publisher presence (+ 20.0 pts)"
  ],
  "missingEvidenceNotes": [
    "No specific article metadata sample attached to reliability query."
  ],
  "evaluationTimestamp": "2026-11-11T17:01:53.334746763Z"
}
```

### Example Live Response: Cluster Corroboration
```json
{
  "clusterId": "cluster-news-45bdf37a32c5c1a0",
  "independentPublisherCount": 1,
  "totalArticleCount": 2,
  "syndicatedArticleCount": 0,
  "corroborationStrength": "SINGLE_SOURCE",
  "corroborationScore": 20.0,
  "distinctCountriesCount": 1,
  "reportingCountries": [
    "IN"
  ],
  "independentPublishers": [
    {
      "domain": "thehindu.com",
      "publisherName": "The Hindu",
      "countryCode": "IN",
      "articleCount": 2,
      "isRegistered": true,
      "reliabilityScore": 85.0,
      "firstReportedAt": "2026-11-10T10:24:41Z",
      "latestReportedAt": "2026-11-10T14:58:32Z"
    }
  ],
  "syndicatedWireGroups": [],
  "sourceDiversity": {
    "diversityScore": 0.25,
    "distinctCountriesCount": 1,
    "distinctRegionsCount": 1,
    "isMultiNational": false,
    "reportingCountries": [
      "IN"
    ],
    "sourceTypes": [
      "DIGITAL_PRESS"
    ],
    "geographicSpreadKm": null
  },
  "summaryRationale": "Corroborated across 1 independent publishing organizations (2 total articles) across 1 countries."
}
```

---

## 5. Verification Results

### Backend Test Suite (JUnit 5 / Spring Boot)
- **Command:** `mvn -f services/api/pom.xml test -o`
- **Result:** `Tests run: 396, Failures: 0, Errors: 0, Skipped: 1`
- **New Phase 13L Tests:**
  - `PublisherCorroborationEngineTest`: 4 tests (single publisher syndication, multi-publisher corroboration, diversity metrics, zero-article resilience).
  - `PublisherReliabilityEngineTest`: 3 tests (registered verified publisher, unregistered neutral baseline, metadata quality calculation).
  - `ConflictingReportEngineTest`: 5 tests (casualty divergence, temporal progression update, status containment conflict, official vs witness claims, zero-conflict consensus).
  - `BreakingNewsEngineTest`: 4 tests (velocity calculation, telemetry acceleration, syndicated wire flood filtering, baseline state).
  - `IntelligenceRankingEngineTest`: 2 tests (explainable score breakdown, personalization separation guarantee).
  - `EventIntelligenceControllerTest`: 8 tests (all endpoints and filter query params).

### Frontend Test Suite (Vitest)
- **Command:** `npm --prefix apps/web test -- --run`
- **Result:** `Test Files: 11 passed (11), Tests: 217 passed (217)`
- **New Phase 13L Tests:**
  - `EventIntelligenceDrawer.test.ts`: Corroboration strength badges, breaking alerts, conflict pill rendering, and claim reconciliation.

### Next.js Production Build
- **Command:** `npm --prefix apps/web run build`
- **Result:** Compiled successfully in 14.2s with 0 type errors and 0 ESLint warnings.

### Python Scrapy Crawler Suite (Pytest)
- **Command:** `services/crawler/.venv/bin/pytest services/crawler/tests`
- **Result:** `47 passed in 3.23s`

### Live Database & API Verification
- Verified Flyway migration `V8` against local PostgreSQL 16 + PostGIS 3.4.
- Verified 135 cluster snapshots persisted and queried from `event_corroboration_snapshots`.
- Verified live HTTP 200 responses across all intelligence endpoints using `curl`.

---

## 6. Architectural Guardrails Preserved

1. **Independent Corroboration Invariant**: Never equated article count with confirmation. Syndicated wire copies from PTI, AP, and Reuters are deduplicated into singular publisher signals.
2. **Missing Evidence $\neq$ Negative Evidence**: Unregistered publishers receive a neutral 60.0 baseline score with explicit audit disclosure.
3. **Fact-First Integrity**: User personalization boosts are isolated from factual corroboration scores. Factual rankings cannot be skewed by user interests.
4. **No LLM / Black-Box Dependencies**: All scoring formulas, regex extractors, and velocity metrics are 100% deterministic, explainable, and testable.
5. **No Synthetic Fake Ground Truth**: Never fabricated disaster coordinates or simulated breaking news alerts.

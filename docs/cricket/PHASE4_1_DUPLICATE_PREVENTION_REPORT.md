# EARTHPULSE CRICKET — Phase 4.1: Duplicate Ingestion Prevention Report

**Date:** 2026-12-16  
**Scope:** Code-level duplicate ingestion prevention & orphan-safe mapping reconciliation (**zero database mutations, zero schema migrations/DDL executed, zero live provider calls, zero scheduler/quota edits, zero commits/pushes/deployments**).

---

## 1. Root Cause Recap & Design Safeguards (Stage A)

1. **Same-Provider Exclusion (`CricketProviderMappingService`):**
   - `evaluateCandidate()` previously returned `null` for any candidate from the same provider (`!isCrossProviderCandidate`), and rejected any candidate with an existing mapping for the incoming provider (`hasProviderMappingFor`).
   - Whenever Big Balls or Highlightly emitted multiple `provider_id`s for one match (e.g., generic `"T20I Cricket"` + `"Big Bash League"`, reversed home/away, or duplicate UUIDs), every new ID inserted a duplicate `cricket_matches` row.
   - `compareSeries()` also checked `candNorm.equals(inNorm)` *before* `isGenericFormatBucket(...)`, misclassifying `"ODI Cricket" == "ODI Cricket"` as `STRONG_MATCH` instead of `NEUTRAL`.
2. **Primary Alias Overwrite (`CricketMatchRefreshService.applyBigBallsMatch`):**
   - Even when multiple same-provider IDs resolve to one canonical `internal_id`, `applyBigBallsMatch()` unconditionally overwrote `entity.providerId` and `entity.series`/`format` with the secondary alias payload.
3. **Orphaned Secondary Rows (`linkProviderMappingToCanonical` & `CricketMatchRepository`):**
   - `linkProviderMappingToCanonical()` re-pointed only `(secondary.provider, secondary.providerId)` to `primaryId`, leaving any other mappings anchored to `secondary.id` behind and leaving JPQL/derived queries (`findCandidatesInTimeWindow`, `findFeaturedCandidates`, `findByStatusOrderByScheduledAtAsc`, `findByStatusInOrderByScheduledAtAsc`) and direct `GET /matches/{secondaryId}` / `/scorecard` reads exposed to superseded secondary rows.
4. **Transaction & Constraint Integrity:**
   - `planResolution()` switched from `@Transactional(readOnly = true)` to `@Transactional` so logging ambiguity to `cricket_discrepancies` via `conflictService.recordMappingAmbiguity(...)` cannot fail on a read-only PostgreSQL transaction while still deferring `cricket_provider_mappings` writes until `cricket_matches` flushes.
   - Verified compatibility with `V15` `uq_cricket_match_provider_provider_id`, `V17` `pk_cricket_provider_mappings (provider, provider_id)` + `fk_cricket_provider_mappings_internal_id`, `V17` `fk_cricket_matches_home/away_team_id`, and `V18` status/scope/category CHECK constraints.

---

## 2. Files Changed / Added

### Main Source Files Modified
1. [`services/api/src/main/java/com/earthpulse/api/cricket/service/CricketProviderMappingService.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/cricket/service/CricketProviderMappingService.java)
   - Implemented same-provider duplicate evaluation (`evaluateSameProviderCandidate`), venue conflict comparison (`compareVenue`), name qualifier guard (`hasConflictingTeamHintQualifiers`), generic series order fix in `compareSeries()`, superseded candidate filtering (`isSupersededCandidate`, `resolveCanonicalMatchId`), deterministic `findProviderId()` sorting, and orphan-safe `linkProviderMappingToCanonical()` + generic `T20I -> T20` upgrade on real non-international cross-provider enrichment.
2. [`services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchRefreshService.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchRefreshService.java)
   - Updated `applyBigBallsMatch()` to detect same-provider alias merges onto an already-owned Big Balls canonical row (`sameProviderAlias`) and preserve `provider`, `providerId`, non-generic `series`, `venue`, concrete `format`, `scheduledAt`, and terminal status.
3. [`services/api/src/main/java/com/earthpulse/api/cricket/repository/CricketMatchRepository.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/cricket/repository/CricketMatchRepository.java)
   - Added `NOT EXISTS (SELECT 1 FROM CricketProviderMappingEntity pm WHERE pm.provider = m.provider AND pm.providerId = m.providerId AND pm.internalId <> m.id)` on `findByStatusOrderByScheduledAtAsc`, `findByStatusInOrderByScheduledAtAsc`, `findCandidatesInTimeWindow`, and `findFeaturedCandidates`.
4. [`services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchReadService.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/cricket/service/CricketMatchReadService.java)
   - Redirects direct `getMatch(id)` / `loadMatchDetailFromDb(id)` requests for a superseded secondary ID to its canonical match via `mappingService.resolveCanonicalMatchId(entity)` while preserving backward compatibility for 6-argument test construction.
5. [`services/api/src/main/java/com/earthpulse/api/cricket/service/CricketScorecardService.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/main/java/com/earthpulse/api/cricket/service/CricketScorecardService.java)
   - Redirects `getScorecard(matchId)` cleanly to the canonical match ID when invoked with a superseded secondary match ID.

### Test Files Modified / Added
6. [`services/api/src/test/java/com/earthpulse/api/cricket/service/CricketProviderMappingServiceTest.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/cricket/service/CricketProviderMappingServiceTest.java)
   - Updated legacy Phase 1 `doesNotMergeSameProviderDifferentIds` to `mergesSameProviderDifferentIdsWithStrongEvidence` + added `doesNotMergeSameProviderDoubleheaderOnTeamsAndDateAlone`.
7. [`services/api/src/test/java/com/earthpulse/api/cricket/service/CricketPhase41DuplicatePreventionTest.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/cricket/service/CricketPhase41DuplicatePreventionTest.java) *(new — 12 tests covering all Stage D scenarios)*
8. [`services/api/src/test/java/com/earthpulse/api/cricket/repository/CricketPhase41RepositoryIntegrationTest.java`](file:///home/kuber/earthpulse/EARTHPULSE/services/api/src/test/java/com/earthpulse/api/cricket/repository/CricketPhase41RepositoryIntegrationTest.java) *(new — rolled-back `@SpringBootTest @Transactional` PostgreSQL integration test)*

---

## 3. Exact Matching & Orphan-Prevention Policy

### Cross-Provider Matching (Preserved)
- Teams match on canonical sorted pair (`canonicalTeamIds`, supporting reversed home/away) or normalized sorted names when canonical IDs are absent on both sides.
- Hierarchy/gender/age/scope guard (`compatibleClassification`) rejects MENS/WOMENS, U19/SENIOR, and non-placeholder DOMESTIC/FRANCHISE collisions.
- `SeriesComparison.CONFLICT` and `VenueComparison.CONFLICT` reject merging.
- `exactFormat` within `2h` (`4h` when canonical teams + `STRONG_MATCH` series); `compatibleT20` (`T20` vs `T20I` for international or placeholder series) within `2h`; `unknownFormatJoin` only with canonical teams + `STRONG_MATCH` series + `<= 2h`.

### Same-Provider Duplicate Matching (New Strict Rules)
- Evaluates existing matches owned by or mapped to the same provider (`BIGBALLS` or `HIGHLIGHTLY`) excluding already-superseded rows (`isSupersededCandidate`).
- **Hard rejections (never merged):**
  - Canonical team IDs conflict (`incomingCanonicalIds` vs `candidateCanonicalIds`) or canonical resolution exists on only one side.
  - Gender/age/scope conflict (`compatibleClassification`) or team-name hint qualifier mismatch (`women`, `u19`/`under-19`).
  - `SeriesComparison.CONFLICT` (distinct competitions).
  - Format mismatch (`ODI` vs `T20I`, `TEST` vs `ODI`, etc.).
  - Genuine doubleheaders or shifted days (`diffSeconds >= 3 hours`).
- **Auto-merge paths (all require zero `VenueComparison.CONFLICT` and compatible teams/hierarchy):**
  - `exactFormat` + `SeriesComparison.STRONG_MATCH` + `diffSeconds <= 60 minutes` (`SAME_PROVIDER_STRONG_TOLERANCE`).
  - `exactFormat` or `compatibleT20` + `SeriesComparison.NEUTRAL` (e.g. generic `"ODI Cricket"` / `"T20I Cricket"`) + `diffSeconds <= 15 minutes` (`SAME_PROVIDER_GENERIC_TOLERANCE`).
  - `compatibleT20` or `unknownFormatJoin` + `SeriesComparison.STRONG_MATCH` + `canonicalTeamsMatched` + `diffSeconds <= 60 minutes`.
- **Ambiguity holdback (no merge + logged to `cricket_discrepancies`):**
  - Multiple strong candidates (`> 1`).
  - Matching teams + `STRONG_MATCH` series + both formats `UNKNOWN` within `<= 60 minutes`.
  - Conflicting non-blank venues within `<= 60 minutes`.
  - Suspicious kickoff offset in `(60m, 3h)` within same `STRONG_MATCH` series & compatible format, or terminal candidate shifted beyond `60m`.
- **Canonical Preservation on Ingestion (`applyBigBallsMatch`):**
  - When a secondary Big Balls `provider_id` resolves onto an existing Big Balls row, only `(BIGBALLS, aliasId) -> canonicalId` is added in `cricket_provider_mappings`; canonical `provider_id`, real non-generic `series`, concrete `format`, `venue`, `scheduledAt`, and terminal status are preserved.

### Non-Destructive Orphan Prevention Policy (`linkProviderMappingToCanonical`)
- Secondary `cricket_matches` rows are **never deleted** and never stripped of history.
- Re-points **all** mappings referencing `secondary.id` plus `(secondary.provider, secondary.providerId)` to `primaryId`, annotating `evidence` with `"lifecyclePolicy": "SUPERSEDED_CANONICAL_LINK"`.
- If a secondary row lacks `(provider, providerId)` (cannot be suppressed via mapping table), logs a mapping ambiguity rather than silently leaving an active orphan.
- All repository read paths (`queryMatches`, `aggregateCompetitions`, `findCandidatesInTimeWindow`, `findFeaturedCandidates`, `findByStatus...`) exclude rows mapped to a different canonical `internal_id`, and `CricketMatchReadService` / `CricketScorecardService` resolve superseded secondary IDs directly to `primaryId`.

---

## 4. Verification Results

- **Clean compilation check (`./mvnw -q clean test-compile -Dmaven.compiler.showWarnings=true`):** Exit code `0` (405 main files, 151 test files).
- **Focused Phase 4.1 & reconciliation suite (`CricketProviderMappingServiceTest`, `CricketProviderMappingServicePhase3Test`, `CricketPhase41DuplicatePreventionTest`, `CricketPhase41RepositoryIntegrationTest`, `CricketPhase61ReconciliationTest`, `CricketPhase72VerificationTest`):** **33 tests run, 0 failures, 0 errors, 0 skipped.**
- **Full backend test suite (`./mvnw test`):** **907 tests run, 0 failures, 0 errors, 7 skipped** (`OpenMeteoLiveConnectivityTest` 1, `CricketProviderSmokeTest` 2, `CricketPhase3LiveDiscoveryVerificationTest` 1, `CricketPhase4PerformanceBenchmarkTest` 1, `CricketPhase6LiveValidationTest` 1, `CricketPhase61LiveRecoveryVerificationTest` 1 — all pre-existing env-gated live/benchmark tests).
- **Existing DB integrity check (local `psql`):** Confirmed **0 changes** to persisted tables: `cricket_matches = 784`, `cricket_provider_mappings = 851`, `cricket_teams = 250`, `cricket_series = 188`.

---

## 5. Remaining Ambiguity Cases & Schema Migration Proposal

### Remaining Ambiguity Cases (Expected for Future Phases / Manual Review)
1. **`00:00:00Z` Placeholders vs Same-Day Afternoon/Evening Kickoffs (e.g., IPL `14h` offset):** Intentionally rejected during live ingestion to prevent merging teams+date alone; historical backfill requires dedicated Phase 4.2 reconciliation rules verifying exact `00:00:00Z` placeholder patterns with zero conflicting afternoon doubleheaders.
2. **Matches Where Both Copies Have `format = UNKNOWN` or One Side Lacks Canonical Team Merge (e.g., Split U19 Women Teams):** Hold as ambiguous (`both UNKNOWN format` logged to `cricket_discrepancies`) or distinct until Phase 4.2 team unification merges split U19 canonical team IDs and Cross-Provider/State enrichment supplies known format.
3. **24-Hour Date-Shifted Duplicates (`Mali vs Gambia`, `Lions Women vs Dolphins Women`):** Correctly held separate (`>= 3h` separation) so real consecutive tournament matches are never collapsed automatically.

### Schema Migration Proposal (NOT Executed in Phase 4.1)
- **Is a schema migration required for Phase 4.1?** **No.** Existing `pk_cricket_provider_mappings (provider, provider_id)` already permits N:1 mappings per `internal_id`, and `NOT EXISTS` suppresses superseded rows with non-null `(provider, provider_id)`.
- **Proposed Additive V20 Schema Enhancement (for Phase 4.2 Historical Reconciliation):**
  - Add `canonical_match_id VARCHAR(64) NULL REFERENCES cricket_matches(id)` and `duplicate_reason VARCHAR(64) NULL` on `cricket_matches`, plus partial index `WHERE canonical_match_id IS NULL`.
  - Benefit: handles rare rows lacking `(provider, provider_id)`, makes canonical ownership explicit at the row level during direct DB inspection, and replaces correlated `NOT EXISTS` subqueries with a direct `canonical_match_id IS NULL` predicate.

---

*Phase 4.1 complete and awaiting review before any Phase 4.2 historical duplicate reconciliation.*

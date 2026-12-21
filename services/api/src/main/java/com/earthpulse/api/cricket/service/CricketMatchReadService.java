package com.earthpulse.api.cricket.service;

import com.earthpulse.api.common.ResourceNotFoundException;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.model.CricketAppliedFilters;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchDetail;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketPagination;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketScoreState;
import com.earthpulse.api.cricket.model.CricketStatusAuthority;
import com.earthpulse.api.cricket.model.CricketStatusVerification;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchPageResult;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketMatchSummaryProjection;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Pure database-first read service for cricket matches and live states.
 * Never executes synchronous upstream provider calls on public HTTP GET paths;
 * instead serves shared cache / PostgreSQL immediately and triggers
 * deduplicated background refreshes when data is due.
 */
@Service
public class CricketMatchReadService {

    private static final int MAX_LIMIT = 50;
    private static final Duration LIVE_CACHE_SOFT_TTL = Duration.ofSeconds(5);
    private static final Duration LIVE_CACHE_HARD_TTL = Duration.ofSeconds(30);
    private static final Duration LIVE_DB_STALE_THRESHOLD = Duration.ofSeconds(25);

    private static final Duration ACTIVE_LIST_SOFT_TTL = Duration.ofSeconds(15);
    private static final Duration ACTIVE_LIST_HARD_TTL = Duration.ofMinutes(5);
    private static final Duration TERMINAL_LIST_SOFT_TTL = Duration.ofSeconds(60);
    private static final Duration TERMINAL_LIST_HARD_TTL = Duration.ofMinutes(30);
    private static final Duration UPCOMING_DB_STALE_THRESHOLD = Duration.ofMinutes(5);
    private static final Duration COMPLETED_DB_STALE_THRESHOLD = Duration.ofMinutes(15);

    private static final Duration DETAIL_LIVE_SOFT_TTL = Duration.ofSeconds(5);
    private static final Duration DETAIL_LIVE_HARD_TTL = Duration.ofSeconds(30);
    private static final Duration DETAIL_UPCOMING_SOFT_TTL = Duration.ofSeconds(60);
    private static final Duration DETAIL_UPCOMING_HARD_TTL = Duration.ofMinutes(10);
    private static final Duration DETAIL_TERMINAL_SOFT_TTL = Duration.ofMinutes(30);
    private static final Duration DETAIL_TERMINAL_HARD_TTL = Duration.ofHours(6);
    private static final Duration DETAIL_DB_STALE_THRESHOLD = Duration.ofMinutes(2);

    private final CricketMatchRepository matchRepository;
    private final CricketLiveStateRepository liveStateRepository;
    private final CricketCacheService cacheService;
    private final CricketMatchRefreshService refreshService;
    private final CricketProviderHealthService healthService;
    private final ObjectMapper objectMapper;
    private final CricketProviderMappingService mappingService;
    private final Clock clock;

    public CricketMatchReadService(CricketMatchRepository matchRepository,
                                   CricketLiveStateRepository liveStateRepository,
                                   CricketCacheService cacheService,
                                   CricketMatchRefreshService refreshService,
                                   CricketProviderHealthService healthService,
                                   ObjectMapper objectMapper) {
        this(matchRepository, liveStateRepository, cacheService, refreshService, healthService, objectMapper,
                null, Clock.systemUTC());
    }

    @Autowired
    public CricketMatchReadService(CricketMatchRepository matchRepository,
                                   CricketLiveStateRepository liveStateRepository,
                                   CricketCacheService cacheService,
                                   CricketMatchRefreshService refreshService,
                                   CricketProviderHealthService healthService,
                                   ObjectMapper objectMapper,
                                   CricketProviderMappingService mappingService) {
        this(matchRepository, liveStateRepository, cacheService, refreshService, healthService, objectMapper,
                mappingService, Clock.systemUTC());
    }

    /** Deterministic-clock test seam. */
    public CricketMatchReadService(CricketMatchRepository matchRepository,
                                   CricketLiveStateRepository liveStateRepository,
                                   CricketCacheService cacheService,
                                   CricketMatchRefreshService refreshService,
                                   CricketProviderHealthService healthService,
                                   ObjectMapper objectMapper,
                                   CricketProviderMappingService mappingService,
                                   Clock clock) {
        this.matchRepository = matchRepository;
        this.liveStateRepository = liveStateRepository;
        this.cacheService = cacheService;
        this.refreshService = refreshService;
        this.healthService = healthService;
        this.objectMapper = objectMapper;
        this.mappingService = mappingService;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    public CricketResponse<List<CricketMatch>> getMatches(CricketMatchStatus status, int limit) {
        return getMatches(status, limit, CricketMatchFilter.EMPTY);
    }

    public CricketResponse<List<CricketMatch>> getMatches(CricketMatchStatus status, int limit,
                                                          CricketMatchFilter filter) {
        return getMatchesForStatuses(status == null ? null : List.of(status), limit, filter);
    }

    /**
     * Authoritative multi-status list read. One request, one ranking and one page
     * cover every requested status so counts, totals and rows share the same
     * criteria. A single {@code LIVE} status keeps the dedicated live path.
     */
    public CricketResponse<List<CricketMatch>> getMatchesForStatuses(List<CricketMatchStatus> statuses,
                                                                     int limit,
                                                                     CricketMatchFilter filter) {
        int safeLimit = clamp(limit);
        CricketMatchFilter safeFilter = filter == null ? CricketMatchFilter.EMPTY : filter;
        List<CricketMatchStatus> effective = normalizeStatuses(statuses);
        if (effective != null && effective.size() == 1 && effective.get(0) == CricketMatchStatus.LIVE) {
            return getLive(safeLimit, safeFilter);
        }

        boolean terminal = isAllTerminal(effective);
        Duration softTtl = terminal ? TERMINAL_LIST_SOFT_TTL : ACTIVE_LIST_SOFT_TTL;
        Duration hardTtl = terminal ? TERMINAL_LIST_HARD_TTL : ACTIVE_LIST_HARD_TTL;
        String cacheKey = buildMatchListCacheKey("read:matches:", effective, safeLimit, safeFilter);

        boolean isSearchRequest = safeFilter.query() != null && !safeFilter.query().isBlank();
        Runnable refreshTask = isSearchRequest ? null : () -> triggerMatchListRefresh(effective, safeLimit);

        CricketCacheService.CachedResult<MatchListSnapshot> cached = cacheService.getStaleWhileRevalidate(
                cacheKey,
                softTtl,
                hardTtl,
                () -> loadMatchesFromDb(effective, safeLimit, safeFilter),
                refreshTask);
        if (cached == null) {
            cached = new CricketCacheService.CachedResult<>(
                    loadMatchesFromDb(effective, safeLimit, safeFilter),
                    CricketCacheService.CacheState.MISS,
                    clock.instant());
        }

        MatchListSnapshot snapshot = reverifySnapshot(cached.value(), clock.instant(), effective);
        boolean staleDb = !isSearchRequest && isSnapshotOlderThan(snapshot.lastUpdatedAt(),
                terminal ? COMPLETED_DB_STALE_THRESHOLD : UPCOMING_DB_STALE_THRESHOLD);
        if (!isSearchRequest && (snapshot.matches().isEmpty() || staleDb)) {
            triggerMatchListRefresh(effective, safeLimit);
        }

        CricketMatchStatus echoStatus = effective != null && effective.size() == 1 ? effective.get(0) : null;
        return buildListResponse(snapshot, cached.state(), staleDb, echoStatus, safeFilter);
    }

    private static List<CricketMatchStatus> normalizeStatuses(List<CricketMatchStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return null;
        }
        java.util.LinkedHashSet<CricketMatchStatus> distinct = new java.util.LinkedHashSet<>();
        for (CricketMatchStatus status : statuses) {
            if (status != null) {
                distinct.add(status);
            }
        }
        return distinct.isEmpty() ? null : List.copyOf(distinct);
    }

    private static boolean isAllTerminal(List<CricketMatchStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return false;
        }
        for (CricketMatchStatus status : statuses) {
            if (!status.isTerminal()) {
                return false;
            }
        }
        return true;
    }

    public CricketResponse<List<CricketMatch>> getLive(int limit) {
        return getLive(limit, CricketMatchFilter.EMPTY);
    }

    public CricketResponse<List<CricketMatch>> getLive(int limit, CricketMatchFilter filter) {
        int safeLimit = clamp(limit);
        CricketMatchFilter safeFilter = filter == null ? CricketMatchFilter.EMPTY : filter;
        String cacheKey = buildMatchListCacheKey("read:live:", CricketMatchStatus.LIVE, safeLimit, safeFilter);

        boolean isSearchRequest = safeFilter.query() != null && !safeFilter.query().isBlank();
        Runnable refreshTask = isSearchRequest ? null : () -> triggerLiveRefresh(safeLimit);

        CricketCacheService.CachedResult<MatchListSnapshot> cached = cacheService.getStaleWhileRevalidate(
                cacheKey,
                LIVE_CACHE_SOFT_TTL,
                LIVE_CACHE_HARD_TTL,
                () -> loadLiveFromDb(safeLimit, safeFilter),
                refreshTask);
        if (cached == null) {
            cached = new CricketCacheService.CachedResult<>(
                    loadLiveFromDb(safeLimit, safeFilter),
                    CricketCacheService.CacheState.MISS,
                    clock.instant());
        }

        MatchListSnapshot snapshot = reverifySnapshot(cached.value(), clock.instant(),
                List.of(CricketMatchStatus.LIVE));
        boolean staleDb = !isSearchRequest
                && (snapshot.matches().isEmpty()
                    || isSnapshotOlderThan(snapshot.lastUpdatedAt(), LIVE_DB_STALE_THRESHOLD));
        if (staleDb) {
            triggerLiveRefresh(safeLimit);
        }

        return buildListResponse(snapshot, cached.state(), staleDb, CricketMatchStatus.LIVE, safeFilter);
    }

    public CricketResponse<CricketMatchDetail> getMatch(String id) {
        String cacheKey = "read:match:" + id;
        CricketCacheService.CachedResult<MatchDetailSnapshot> cached = cacheService.getStaleWhileRevalidate(
                cacheKey,
                DETAIL_UPCOMING_SOFT_TTL,
                DETAIL_UPCOMING_HARD_TTL,
                () -> loadMatchDetailFromDb(id),
                () -> triggerDetailRefreshIfEligible(id, null, null));
        if (cached == null) {
            cached = new CricketCacheService.CachedResult<>(
                    loadMatchDetailFromDb(id),
                    CricketCacheService.CacheState.MISS,
                    clock.instant());
        }

        MatchDetailSnapshot snapshot = cached.value();
        CricketMatch verifiedMatch = CricketStatusAuthority.verify(snapshot.detail().match(), clock.instant());
        CricketMatchDetail detail = verifiedMatch == snapshot.detail().match()
                ? snapshot.detail()
                : new CricketMatchDetail(verifiedMatch, snapshot.detail().liveState());
        CricketMatch match = verifiedMatch;
        CricketMatchStatus effectiveStatus = match.status();

        if (!effectiveStatus.isTerminal()) {
            Duration maxFreshAge = effectiveStatus.isActivePlay()
                    ? DETAIL_LIVE_SOFT_TTL : DETAIL_DB_STALE_THRESHOLD;
            if (isSnapshotOlderThan(snapshot.lastUpdatedAt(), maxFreshAge)) {
                triggerDetailRefreshIfEligible(id, effectiveStatus, snapshot.lastUpdatedAt());
            }
        }

        // Re-apply status-appropriate cache freshness indicator without blocking
        List<String> unavailable = currentlyDownProviders();
        boolean degraded = !unavailable.isEmpty() && !effectiveStatus.isTerminal();
        boolean unverifiedActive = match.statusVerification() == CricketStatusVerification.STALE
                || (match.statusVerification() == CricketStatusVerification.UNVERIFIED
                    && effectiveStatus == CricketMatchStatus.UNKNOWN);
        boolean stale = !effectiveStatus.isTerminal()
                && (cached.state() == CricketCacheService.CacheState.STALE
                || unverifiedActive
                || isSnapshotOlderThan(snapshot.lastUpdatedAt(),
                effectiveStatus.isActivePlay() ? DETAIL_LIVE_HARD_TTL : DETAIL_TERMINAL_SOFT_TTL));
        CricketDataFreshness freshness = stale
                ? CricketDataFreshness.STALE
                : (cached.hit() ? CricketDataFreshness.CACHED : CricketDataFreshness.FRESH);
        List<String> providers = match.primaryProvider() == null
                ? List.of() : List.of(match.primaryProvider().name());
        return new CricketResponse<>(detail,
                CricketDataStatus.of(degraded, stale, unavailable, clock.instant(),
                        freshness, snapshot.lastUpdatedAt(), providers, "AVAILABLE"));
    }

    private MatchListSnapshot loadMatchesFromDb(List<CricketMatchStatus> statuses, int limit, CricketMatchFilter filter) {
        Instant now = clock.instant();
        Optional<CricketMatchPageResult> sqlResult = matchRepository.queryMatchesForStatuses(statuses, filter, limit);
        if (sqlResult != null && sqlResult.isPresent()) {
            return fromProjectionPage(sqlResult.get(), now);
        }
        return loadMatchesFromJpaFallback(statuses, limit, filter);
    }

    private MatchListSnapshot loadLiveFromDb(int limit, CricketMatchFilter filter) {
        Instant now = clock.instant();
        Optional<CricketMatchPageResult> sqlResult = matchRepository.queryMatches(CricketMatchStatus.LIVE, filter, limit);
        if (sqlResult != null && sqlResult.isPresent()) {
            return fromProjectionPage(sqlResult.get(), now);
        }
        List<CricketMatchEntity> entities = findActiveEntitiesFallback();
        List<CricketMatch> filtered = entities.stream()
                .map(entity -> CricketModelMapper.toModel(entity, objectMapper))
                .map(match -> CricketStatusAuthority.verify(match, now))
                .filter(match -> match.status().isActivePlay()
                        && match.statusVerification() == CricketStatusVerification.CONFIRMED)
                .filter(filter::matches)
                .sorted(relevanceComparator(false))
                .toList();
        return paginateFallback(filtered, entities, limit, filter.safePage());
    }

    private MatchDetailSnapshot loadMatchDetailFromDb(String id) {
        CricketMatchEntity entity = resolveCanonicalEntity(
                matchRepository.findById(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Cricket match not found: " + id)));
        CricketMatch match = CricketStatusAuthority.verify(
                CricketModelMapper.toModel(entity, objectMapper), clock.instant());
        List<CricketScoreState> liveState = CricketModelMapper.selectConsistentLiveState(
                liveStateRepository.findByMatchIdOrderByInningsIdAsc(entity.getId()).stream()
                        .map(CricketModelMapper::toScoreState)
                        .toList(),
                match.primaryProvider());
        CricketMatchDetail detail = new CricketMatchDetail(match, liveState);
        // Freshness must reflect the actual provider fetch time, never a maintenance
        // updated_at timestamp. When live state exists, prefer its fetched_at /
        // provider_recorded_at over both the row's updated_at and match.updated_at.
        Instant lastUpdated = null;
        for (CricketScoreState state : liveState) {
            Instant stateObserved = state.earthpulseFetchedAt() != null
                    ? state.earthpulseFetchedAt()
                    : (state.providerRecordedAt() != null
                        ? state.providerRecordedAt() : state.earthpulseUpdatedAt());
            if (stateObserved != null
                    && (lastUpdated == null || stateObserved.isAfter(lastUpdated))) {
                lastUpdated = stateObserved;
            }
        }
        if (lastUpdated == null) {
            lastUpdated = entity.getUpdatedAt();
        }
        return new MatchDetailSnapshot(detail, lastUpdated);
    }

    private CricketMatchEntity resolveCanonicalEntity(CricketMatchEntity entity) {
        if (mappingService == null || entity == null) {
            return entity;
        }
        return mappingService.resolveCanonicalMatchId(entity)
                .flatMap(matchRepository::findById)
                .orElse(entity);
    }

    private MatchListSnapshot fromProjectionPage(CricketMatchPageResult page, Instant now) {
        List<CricketMatch> matches = new ArrayList<>(page.rows().size());
        Set<String> providers = new LinkedHashSet<>();
        Instant latestUpdated = null;
        for (CricketMatchSummaryProjection row : page.rows()) {
            CricketMatch model = CricketStatusAuthority.verify(
                    CricketModelMapper.toModel(row, objectMapper), now);
            matches.add(model);
            if (model.primaryProvider() != null) {
                providers.add(model.primaryProvider().name());
            }
            if (row.updatedAt() != null && (latestUpdated == null || row.updatedAt().isAfter(latestUpdated))) {
                latestUpdated = row.updatedAt();
            }
        }
        return new MatchListSnapshot(
                List.copyOf(matches),
                CricketPagination.of(page.page(), page.limit(), page.totalItems()),
                latestUpdated,
                List.copyOf(providers));
    }

    private MatchListSnapshot loadMatchesFromJpaFallback(List<CricketMatchStatus> statuses, int limit,
                                                         CricketMatchFilter filter) {
        boolean terminal = isAllTerminal(statuses);
        Instant now = clock.instant();
        List<CricketMatchEntity> entities = findEntitiesForStatusFallback(statuses);
        List<CricketMatch> allMatching = entities.stream()
                .map(entity -> CricketModelMapper.toModel(entity, objectMapper))
                .map(match -> CricketStatusAuthority.verify(match, now))
                .filter(match -> matchesStatusSelection(match.status(), statuses))
                .filter(filter::matches)
                .sorted(relevanceComparator(terminal))
                .toList();
        return paginateFallback(allMatching, entities, limit, filter.safePage());
    }

    private static boolean matchesStatusSelection(CricketMatchStatus matchStatus,
                                                  List<CricketMatchStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return true;
        }
        for (CricketMatchStatus wanted : statuses) {
            if (wanted == null) {
                continue;
            }
            if (wanted == CricketMatchStatus.LIVE) {
                if (matchStatus != null && matchStatus.isActivePlay()) {
                    return true;
                }
            } else if (wanted.isTerminal()) {
                if (matchStatus == wanted) {
                    return true;
                }
            } else if (matchStatus != null && !matchStatus.isTerminal()
                    && matchStatus != CricketMatchStatus.UNKNOWN) {
                // Non-terminal selection mirrors the historical loose predicate:
                // any active/scheduled row qualifies (e.g. a LIVE row returned by
                // the SCHEDULED bucket).
                return true;
            }
        }
        return false;
    }

    private MatchListSnapshot paginateFallback(List<CricketMatch> allMatching,
                                               List<CricketMatchEntity> sourceEntities,
                                               int limit,
                                               int page) {
        int safePage = Math.max(0, page);
        long total = allMatching.size();
        int fromIndex = Math.min(allMatching.size(), safePage * limit);
        int toIndex = Math.min(allMatching.size(), fromIndex + limit);
        List<CricketMatch> paged = List.copyOf(allMatching.subList(fromIndex, toIndex));

        Set<String> providers = new LinkedHashSet<>();
        for (CricketMatch match : paged) {
            if (match.primaryProvider() != null) {
                providers.add(match.primaryProvider().name());
            }
        }
        Instant latestUpdated = sourceEntities.stream()
                .map(CricketMatchEntity::getUpdatedAt)
                .filter(java.util.Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);

        return new MatchListSnapshot(paged, CricketPagination.of(safePage, limit, total),
                latestUpdated, List.copyOf(providers));
    }

    private List<CricketMatchEntity> findEntitiesForStatusFallback(List<CricketMatchStatus> statuses) {
        if (statuses == null || statuses.isEmpty()) {
            return matchRepository.findAllByOrderByScheduledAtAsc();
        }

        // Single-status path: preserve the original query shape exactly so the
        // dedicated live/completed/stumps handling and its mocks stay identical.
        if (statuses.size() == 1) {
            CricketMatchStatus status = statuses.get(0);
            if (status == null) {
                return matchRepository.findAllByOrderByScheduledAtAsc();
            }
            if (status == CricketMatchStatus.LIVE) {
                return findActiveEntitiesFallback();
            }
            List<CricketMatchEntity> primary =
                    matchRepository.findByStatusOrderByScheduledAtAsc(status.toDbStatus());
            boolean includeLivePhaseRows = status == CricketMatchStatus.COMPLETED
                    || status == CricketMatchStatus.STUMPS;
            if (!includeLivePhaseRows) {
                return primary;
            }
            return mergeLivePhaseRows(primary);
        }

        // Multi-status path: one IN-query across every requested status, then a
        // supplementary LIVE fetch for any status whose effective model can be
        // derived from a LIVE row (COMPLETED/STUMPS phase).
        Set<String> dbNames = new LinkedHashSet<>();
        boolean needsLivePhaseRows = false;
        for (CricketMatchStatus status : statuses) {
            if (status == null) {
                continue;
            }
            if (status == CricketMatchStatus.LIVE) {
                needsLivePhaseRows = true;
                dbNames.add(CricketMatchStatus.LIVE.name());
            } else {
                dbNames.add(status.toDbStatus());
                if (status == CricketMatchStatus.COMPLETED || status == CricketMatchStatus.STUMPS) {
                    needsLivePhaseRows = true;
                }
            }
        }
        List<CricketMatchEntity> primary = dbNames.isEmpty()
                ? matchRepository.findAllByOrderByScheduledAtAsc()
                : matchRepository.findByStatusInOrderByScheduledAtAsc(new ArrayList<>(dbNames));
        if (!needsLivePhaseRows) {
            return primary;
        }
        return mergeLivePhaseRows(primary);
    }

    private List<CricketMatchEntity> mergeLivePhaseRows(List<CricketMatchEntity> primary) {
        List<CricketMatchEntity> liveCandidates =
                matchRepository.findByStatusOrderByScheduledAtAsc(CricketMatchStatus.LIVE.name());
        if (liveCandidates == null || liveCandidates.isEmpty()) {
            return primary;
        }
        Map<String, CricketMatchEntity> merged = new LinkedHashMap<>();
        if (primary != null) {
            for (CricketMatchEntity entity : primary) {
                merged.put(entity.getId(), entity);
            }
        }
        for (CricketMatchEntity candidate : liveCandidates) {
            merged.putIfAbsent(candidate.getId(), candidate);
        }
        return new ArrayList<>(merged.values());
    }

    private List<CricketMatchEntity> findActiveEntitiesFallback() {
        List<CricketMatchEntity> primary =
                matchRepository.findByStatusOrderByScheduledAtAsc(CricketMatchStatus.LIVE.name());
        List<CricketMatchEntity> subStates = matchRepository.findByStatusInOrderByScheduledAtAsc(List.of(
                CricketMatchStatus.INNINGS_BREAK.name(),
                CricketMatchStatus.DELAYED.name(),
                CricketMatchStatus.INTERRUPTED.name(),
                CricketMatchStatus.STUMPS.name()));
        if (subStates == null || subStates.isEmpty()) {
            return primary;
        }
        Map<String, CricketMatchEntity> merged = new LinkedHashMap<>();
        for (CricketMatchEntity entity : primary) {
            merged.put(entity.getId(), entity);
        }
        for (CricketMatchEntity entity : subStates) {
            merged.putIfAbsent(entity.getId(), entity);
        }
        return new ArrayList<>(merged.values());
    }

    private CricketResponse<List<CricketMatch>> buildListResponse(MatchListSnapshot snapshot,
                                                                  CricketCacheService.CacheState cacheState,
                                                                  boolean staleDb,
                                                                  CricketMatchStatus status,
                                                                  CricketMatchFilter filter) {
        List<String> unavailable = currentlyDownProviders();
        boolean degraded = !unavailable.isEmpty();
        boolean unverifiedSnapshot = snapshot.matches().stream().anyMatch(match ->
                match.statusVerification() == CricketStatusVerification.STALE
                        || match.statusVerification() == CricketStatusVerification.UNVERIFIED);
        boolean stale = !snapshot.matches().isEmpty()
                && (cacheState == CricketCacheService.CacheState.STALE || staleDb || unverifiedSnapshot);
        CricketDataFreshness freshness;
        if (snapshot.matches().isEmpty() && degraded) {
            freshness = CricketDataFreshness.UNAVAILABLE;
        } else if (stale) {
            freshness = CricketDataFreshness.STALE;
        } else if (cacheState != CricketCacheService.CacheState.MISS) {
            freshness = CricketDataFreshness.CACHED;
        } else {
            freshness = CricketDataFreshness.FRESH;
        }
        String availability = snapshot.matches().isEmpty()
                ? (degraded ? "UNAVAILABLE" : "EMPTY")
                : "AVAILABLE";
        return new CricketResponse<>(
                snapshot.matches(),
                CricketDataStatus.of(degraded, stale, unavailable, clock.instant(),
                        freshness, snapshot.lastUpdatedAt(), snapshot.providers(), availability),
                snapshot.pagination(),
                CricketAppliedFilters.from(status, filter));
    }

    private void triggerLiveRefresh(int limit) {
        if (refreshService != null) {
            refreshService.triggerLiveRefreshIfDue(limit);
        }
    }

    private void triggerMatchListRefresh(List<CricketMatchStatus> statuses, int limit) {
        if (refreshService == null) {
            return;
        }
        if (isAllTerminal(statuses)) {
            refreshService.triggerCompletedDiscoveryIfDue(limit);
        } else if (statuses != null && statuses.size() == 1 && statuses.get(0) == CricketMatchStatus.LIVE) {
            refreshService.triggerLiveRefreshIfDue(limit);
        } else {
            refreshService.triggerUpcomingDiscoveryIfDue(limit);
        }
    }

    private void triggerDetailRefreshIfEligible(String matchId, CricketMatchStatus status, Instant updatedAt) {
        if (refreshService == null) {
            return;
        }
        if (status != null && status.isTerminal()) {
            return;
        }
        if (updatedAt == null || isSnapshotOlderThan(updatedAt, DETAIL_LIVE_SOFT_TTL)) {
            refreshService.triggerMatchDetailRefreshIfDue(matchId, status);
        }
    }

    private List<String> currentlyDownProviders() {
        if (healthService == null) {
            return List.of();
        }
        List<String> down = new ArrayList<>(2);
        for (CricketProvider provider : CricketProvider.values()) {
            Optional<CricketProviderHealthEntity> health = healthService.findHealth(provider);
            if (health.isPresent() && "DOWN".equalsIgnoreCase(health.get().getStatus())) {
                down.add(provider.name());
            }
        }
        return List.copyOf(down);
    }

    private boolean isSnapshotOlderThan(Instant updatedAt, Duration maxAge) {
        return updatedAt == null || updatedAt.plus(maxAge).isBefore(clock.instant());
    }

    /**
     * Re-evaluates cached rows against the current clock on every response so a
     * fresh active snapshot that crosses the freshness window while cached is
     * downgraded (or dropped from active lists) instead of being served as LIVE.
     */
    private MatchListSnapshot reverifySnapshot(MatchListSnapshot snapshot,
                                               Instant now,
                                               List<CricketMatchStatus> requestedStatuses) {
        if (snapshot == null || snapshot.matches() == null) {
            return snapshot;
        }
        List<CricketMatch> verified = new ArrayList<>(snapshot.matches().size());
        for (CricketMatch match : snapshot.matches()) {
            CricketMatch candidate = CricketStatusAuthority.verify(match, now);
            if (requestedStatuses != null && !matchesStatusSelection(candidate.status(), requestedStatuses)) {
                continue;
            }
            verified.add(candidate);
        }
        if (verified.size() == snapshot.matches().size()) {
            return new MatchListSnapshot(List.copyOf(verified), snapshot.pagination(),
                    snapshot.lastUpdatedAt(), snapshot.providers());
        }
        CricketPagination original = snapshot.pagination();
        long dropped = snapshot.matches().size() - verified.size();
        long total = Math.max(0L, original.totalItems() - dropped);
        CricketPagination pagination = CricketPagination.of(original.page(), original.limit(), total);
        return new MatchListSnapshot(List.copyOf(verified), pagination,
                snapshot.lastUpdatedAt(), snapshot.providers());
    }

    private static String buildMatchListCacheKey(String prefix, List<CricketMatchStatus> statuses,
                                                 int limit, CricketMatchFilter filter) {
        return prefix
                + (statuses == null || statuses.isEmpty()
                        ? "ALL"
                        : statuses.stream().map(Enum::name).collect(java.util.stream.Collectors.joining("+")))
                + "|l=" + limit
                + "|p=" + filter.safePage()
                + "|f=" + (filter.effectiveFormats().isEmpty()
                        ? ""
                        : filter.effectiveFormats().stream().map(Enum::name).collect(java.util.stream.Collectors.joining("+")))
                + "|from=" + filter.from()
                + "|to=" + filter.to()
                + "|tz=" + filter.resolvedZoneId().getId()
                + "|s=" + safeKeyPart(filter.series())
                + "|t=" + safeKeyPart(filter.team())
                + "|c=" + safeKeyPart(filter.category())
                + "|in=" + filter.indiaOnly()
                + "|ic=" + safeKeyPart(filter.indiaCategory())
                + "|sc=" + safeKeyPart(filter.scope())
                + "|q=" + safeKeyPart(filter.query())
                + "|eo=" + filter.excludeOverdue()
                + "|oo=" + filter.overdueOnly();
    }

    private static String buildMatchListCacheKey(String prefix, CricketMatchStatus status,
                                                 int limit, CricketMatchFilter filter) {
        return buildMatchListCacheKey(prefix, status == null ? null : List.of(status), limit, filter);
    }

    private static String safeKeyPart(String value) {
        return value == null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private static int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    private static java.util.Comparator<CricketMatch> relevanceComparator(boolean descendingTime) {
        return (left, right) -> {
            int tierCmp = Integer.compare(relevanceTier(left), relevanceTier(right));
            if (tierCmp != 0) {
                return tierCmp;
            }
            java.time.OffsetDateTime lt = left == null ? null : left.scheduledAt();
            java.time.OffsetDateTime rt = right == null ? null : right.scheduledAt();
            if (lt == null && rt != null) {
                return 1;
            }
            if (lt != null && rt == null) {
                return -1;
            }
            if (lt != null) {
                int timeCmp = descendingTime ? rt.compareTo(lt) : lt.compareTo(rt);
                if (timeCmp != 0) {
                    return timeCmp;
                }
            }
            String lid = left == null || left.id() == null ? "" : left.id();
            String rid = right == null || right.id() == null ? "" : right.id();
            return lid.compareTo(rid);
        };
    }

    private static int relevanceTier(CricketMatch match) {
        if (match == null) {
            return 70;
        }
        boolean india = Boolean.TRUE.equals(match.indiaMatch());
        String indiaCat = match.indiaCategory() == null ? "" : match.indiaCategory().trim().toUpperCase(java.util.Locale.ROOT);
        String scope = match.scope() == null ? "" : match.scope().trim().toUpperCase(java.util.Locale.ROOT);
        String cat = match.category() == null ? "" : match.category().trim().toUpperCase(java.util.Locale.ROOT);
        boolean nonAdultOrLocal = "YOUTH_U19".equals(indiaCat) || "INDIA_A".equals(indiaCat)
                || "DOMESTIC_INDIA".equals(indiaCat) || "FRANCHISE_INDIA".equals(indiaCat);
        if (india && "MENS_INTERNATIONAL".equals(indiaCat)) {
            return 10;
        }
        if ("INTERNATIONAL".equals(scope) && "MENS".equals(cat) && !nonAdultOrLocal) {
            return 15;
        }
        if (india && "WOMENS_INTERNATIONAL".equals(indiaCat)) {
            return 20;
        }
        boolean womensEvidence = "WOMENS".equals(cat)
                || ("UNKNOWN".equals(cat) && FeaturedMatchRanker.hasWomensEvidence(match.headline()));
        if ("INTERNATIONAL".equals(scope) && womensEvidence && !nonAdultOrLocal) {
            return 25;
        }
        if ("INTERNATIONAL".equals(scope) && !"YOUTH".equals(cat) && !nonAdultOrLocal) {
            return 30;
        }
        if ("INDIA_A".equals(indiaCat) || "YOUTH_U19".equals(indiaCat)) {
            return 40;
        }
        if ("YOUTH".equals(cat)) {
            return 42;
        }
        if ("FRANCHISE_INDIA".equals(indiaCat)) {
            return 50;
        }
        if ("FRANCHISE".equals(scope)) {
            return 52;
        }
        if ("DOMESTIC_INDIA".equals(indiaCat)) {
            return 60;
        }
        if ("DOMESTIC".equals(scope)) {
            return 62;
        }
        return 70;
    }

    private record MatchListSnapshot(
            List<CricketMatch> matches,
            CricketPagination pagination,
            Instant lastUpdatedAt,
            List<String> providers) {
    }

    private record MatchDetailSnapshot(CricketMatchDetail detail, Instant lastUpdatedAt) {
    }
}

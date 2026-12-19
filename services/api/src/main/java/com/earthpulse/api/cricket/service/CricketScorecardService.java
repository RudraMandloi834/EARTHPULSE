package com.earthpulse.api.cricket.service;

import com.earthpulse.api.common.ResourceNotFoundException;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Database-first cricket scorecard service. Reuses persisted completed
 * scorecards with long-lived caching and triggers non-blocking asynchronous
 * refreshes for active or missing Big Balls scorecards.
 */
@Service
public class CricketScorecardService {

    private static final Duration LIVE_SOFT_TTL = Duration.ofSeconds(10);
    private static final Duration LIVE_HARD_TTL = Duration.ofSeconds(60);
    private static final Duration COMPLETED_SOFT_TTL = Duration.ofHours(6);
    private static final Duration COMPLETED_HARD_TTL = Duration.ofHours(24);
    private static final Duration LIVE_DB_STALE_THRESHOLD = Duration.ofSeconds(25);

    private final CricketMatchRepository matchRepository;
    private final CricketScorecardRepository scorecardRepository;
    private final CricketProviderMappingService mappingService;
    private final CricketCacheService cacheService;
    private final CricketMatchRefreshService refreshService;
    private final CricketProviderHealthService healthService;
    private final ObjectMapper objectMapper;

    @Autowired
    public CricketScorecardService(CricketMatchRepository matchRepository,
                                   CricketScorecardRepository scorecardRepository,
                                   CricketProviderMappingService mappingService,
                                   CricketCacheService cacheService,
                                   CricketMatchRefreshService refreshService,
                                   CricketProviderHealthService healthService,
                                   ObjectMapper objectMapper) {
        this.matchRepository = matchRepository;
        this.scorecardRepository = scorecardRepository;
        this.mappingService = mappingService;
        this.cacheService = cacheService;
        this.refreshService = refreshService;
        this.healthService = healthService;
        this.objectMapper = objectMapper;
    }

    public CricketResponse<CricketScorecard> getScorecard(String matchId) {
        CricketMatchEntity loadedEntity = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Cricket match not found: " + matchId));
        CricketMatchEntity matchEntity = (mappingService == null
                ? Optional.<CricketMatchEntity>empty()
                : mappingService.resolveCanonicalMatchId(loadedEntity).flatMap(matchRepository::findById))
                .orElse(loadedEntity);
        String resolvedMatchId = matchEntity.getId();

        CricketMatchStatus matchStatus = CricketModelMapper.effectiveEntityStatus(matchEntity, objectMapper);
        boolean active = matchStatus.isActivePlay();
        Duration softTtl = active ? LIVE_SOFT_TTL : COMPLETED_SOFT_TTL;
        Duration hardTtl = active ? LIVE_HARD_TTL : COMPLETED_HARD_TTL;
        String cacheKey = "read:scorecard:" + resolvedMatchId;

        CricketCacheService.CachedResult<ScorecardSnapshot> cached = cacheService.getStaleWhileRevalidate(
                cacheKey,
                softTtl,
                hardTtl,
                () -> loadScorecardFromDb(matchEntity, matchStatus),
                () -> triggerScorecardRefreshIfEligible(resolvedMatchId, matchStatus, null));
        if (cached == null) {
            cached = new CricketCacheService.CachedResult<>(
                    loadScorecardFromDb(matchEntity, matchStatus),
                    CricketCacheService.CacheState.MISS,
                    Instant.now());
        }

        ScorecardSnapshot snapshot = cached.value();
        if (snapshot.shouldTriggerRefresh()
                || (active && isOlderThan(snapshot.lastUpdatedAt(), LIVE_DB_STALE_THRESHOLD))) {
            triggerScorecardRefreshIfEligible(resolvedMatchId, matchStatus, snapshot.lastUpdatedAt());
        }

        List<String> unavailable = bigBallsDown() ? List.of(CricketProvider.BIGBALLS.name()) : List.of();
        boolean degraded = !unavailable.isEmpty() && snapshot.scorecard().availability() != CricketAvailability.NOT_STARTED;
        boolean stale = snapshot.stale()
                || (cached.state() == CricketCacheService.CacheState.STALE && active)
                || (degraded && snapshot.scorecard().availability() == CricketAvailability.AVAILABLE && active);
        CricketDataFreshness freshness;
        if (stale) {
            freshness = CricketDataFreshness.STALE;
        } else if (cached.hit()) {
            freshness = CricketDataFreshness.CACHED;
        } else {
            freshness = CricketDataFreshness.FRESH;
        }
        List<String> providers = resolveBigBallsProviderId(matchEntity).isPresent()
                ? List.of(CricketProvider.BIGBALLS.name())
                : List.of();
        return new CricketResponse<>(
                snapshot.scorecard(),
                CricketDataStatus.of(degraded, stale, unavailable, Instant.now(),
                        freshness, snapshot.lastUpdatedAt(), providers, snapshot.scorecard().availability().name()));
    }

    private ScorecardSnapshot loadScorecardFromDb(CricketMatchEntity matchEntity, CricketMatchStatus matchStatus) {
        String matchId = matchEntity.getId();
        Optional<CricketScorecardEntity> existingStored = scorecardRepository.findById(matchId);
        Optional<String> bigBallsId = resolveBigBallsProviderId(matchEntity);

        if (existingStored.isPresent() && CricketModelMapper.hasValidInnings(existingStored.get(), objectMapper)) {
            CricketScorecardEntity stored = existingStored.get();
            boolean shouldRefresh = matchStatus.isActivePlay() && bigBallsId.isPresent();
            return new ScorecardSnapshot(
                    CricketModelMapper.toScorecard(stored, objectMapper),
                    stored.getUpdatedAt(),
                    bigBallsId.isEmpty(),
                    shouldRefresh);
        }

        if (CricketModelMapper.isNotStartedMatch(matchStatus)) {
            return new ScorecardSnapshot(
                    new CricketScorecard(matchId, CricketAvailability.NOT_STARTED, List.of()),
                    matchEntity.getUpdatedAt(),
                    false,
                    false);
        }

        if (existingStored.isPresent()) {
            CricketScorecardEntity stored = existingStored.get();
            CricketScorecard storedCard = CricketModelMapper.toScorecard(stored, objectMapper);
            // A stored card that claims AVAILABLE but exposes no usable innings
            // is not a real success. Serve it as non-available so the client
            // never renders an empty card as authoritative, and force a refresh.
            if (storedCard.availability() == CricketAvailability.AVAILABLE && storedCard.innings().isEmpty()) {
                CricketAvailability truthful = matchStatus.isActivePlay()
                        ? CricketAvailability.PENDING
                        : CricketAvailability.UNAVAILABLE_ON_PROVIDER;
                return new ScorecardSnapshot(
                        new CricketScorecard(matchId, truthful, List.of()),
                        stored.getUpdatedAt(),
                        true,
                        bigBallsId.isPresent());
            }
            Duration terminalRetryWindow = CricketAvailability.FAILED.toDbValue().equalsIgnoreCase(stored.getAvailability())
                    ? Duration.ofMinutes(15)
                    : Duration.ofHours(6);
            boolean shouldRefresh = bigBallsId.isPresent()
                    && (matchStatus.isActivePlay() || isOlderThan(stored.getUpdatedAt(), terminalRetryWindow));
            return new ScorecardSnapshot(
                    storedCard,
                    stored.getUpdatedAt(),
                    false,
                    shouldRefresh);
        }

        if (bigBallsId.isPresent()) {
            CricketAvailability availability = matchStatus.isActivePlay()
                    ? CricketAvailability.PENDING
                    : CricketAvailability.UNAVAILABLE_ON_PROVIDER;
            return new ScorecardSnapshot(
                    new CricketScorecard(matchId, availability, List.of()),
                    matchEntity.getUpdatedAt(),
                    false,
                    true);
        }

        return new ScorecardSnapshot(
                new CricketScorecard(matchId, CricketAvailability.UNAVAILABLE_ON_PROVIDER, List.of()),
                matchEntity.getUpdatedAt(),
                false,
                false);
    }

    private void triggerScorecardRefreshIfEligible(String matchId, CricketMatchStatus matchStatus, Instant updatedAt) {
        if (refreshService == null || CricketModelMapper.isNotStartedMatch(matchStatus)) {
            return;
        }
        if (matchStatus.isActivePlay() || updatedAt == null || isOlderThan(updatedAt, Duration.ofMinutes(5))) {
            refreshService.triggerScorecardRefreshIfDue(matchId, matchStatus);
        }
    }

    private Optional<String> resolveBigBallsProviderId(CricketMatchEntity matchEntity) {
        Optional<String> mapped = mappingService.findProviderId(CricketProvider.BIGBALLS, matchEntity.getId());
        if (mapped.isPresent()) {
            return mapped;
        }
        if (CricketProvider.BIGBALLS.name().equalsIgnoreCase(matchEntity.getProvider())
                && matchEntity.getProviderId() != null && !matchEntity.getProviderId().isBlank()) {
            return Optional.of(matchEntity.getProviderId());
        }
        return Optional.empty();
    }

    private boolean bigBallsDown() {
        if (healthService == null) {
            return false;
        }
        Optional<CricketProviderHealthEntity> health = healthService.findHealth(CricketProvider.BIGBALLS);
        return health.isPresent() && "DOWN".equalsIgnoreCase(health.get().getStatus());
    }

    private static boolean isOlderThan(Instant timestamp, Duration age) {
        return timestamp == null || timestamp.plus(age).isBefore(Instant.now());
    }

    private record ScorecardSnapshot(
            CricketScorecard scorecard,
            Instant lastUpdatedAt,
            boolean stale,
            boolean shouldTriggerRefresh) {
    }
}

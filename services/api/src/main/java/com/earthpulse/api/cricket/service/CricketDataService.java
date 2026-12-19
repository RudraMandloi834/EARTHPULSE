package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.model.CricketCompetition;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchDetail;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketPlayer;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.CricketSeries;
import com.earthpulse.api.cricket.model.CricketStanding;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Thin coordinator facade delegating database-first reads to the specialized
 * read services ({@link CricketMatchReadService}, {@link CricketScorecardService},
 * {@link CricketSeriesReadService}, {@link CricketPlayerReadService}) and
 * provider synchronization/normalization
 * to {@link CricketMatchRefreshService}.
 */
@Service
public class CricketDataService {

    private final CricketMatchReadService matchReadService;
    private final CricketScorecardService scorecardService;
    private final CricketSeriesReadService seriesReadService;
    private final CricketPlayerReadService playerReadService;
    private final CricketMatchRefreshService refreshService;

    @Autowired
    public CricketDataService(CricketMatchReadService matchReadService,
                              CricketScorecardService scorecardService,
                              CricketSeriesReadService seriesReadService,
                              CricketPlayerReadService playerReadService,
                              CricketMatchRefreshService refreshService) {
        this.matchReadService = matchReadService;
        this.scorecardService = scorecardService;
        this.seriesReadService = seriesReadService;
        this.playerReadService = playerReadService;
        this.refreshService = refreshService;
    }

    /** Convenience unit-test constructor without quota guard or SSE publisher. */
    public CricketDataService(CricketProviderRegistry registry,
                              CricketProviderMappingService mappingService,
                              CricketConflictService conflictService,
                              CricketProviderHealthService healthService,
                              CricketCacheService cacheService,
                              CricketMatchRepository matchRepository,
                              CricketLiveStateRepository liveStateRepository,
                              CricketScorecardRepository scorecardRepository,
                              CricketSeriesRepository seriesRepository,
                              CricketStandingRepository standingRepository,
                              CricketPlayerRepository playerRepository,
                              ObjectMapper objectMapper) {
        this(registry, mappingService, conflictService, healthService, cacheService,
                matchRepository, liveStateRepository, scorecardRepository, seriesRepository,
                standingRepository, playerRepository, objectMapper,
                CricketQuotaGuard.NO_OP, CricketChangePublisher.NO_OP);
    }

    /** Convenience unit-test constructor without team identity or series mapping repositories. */
    public CricketDataService(CricketProviderRegistry registry,
                              CricketProviderMappingService mappingService,
                              CricketConflictService conflictService,
                              CricketProviderHealthService healthService,
                              CricketCacheService cacheService,
                              CricketMatchRepository matchRepository,
                              CricketLiveStateRepository liveStateRepository,
                              CricketScorecardRepository scorecardRepository,
                              CricketSeriesRepository seriesRepository,
                              CricketStandingRepository standingRepository,
                              CricketPlayerRepository playerRepository,
                              ObjectMapper objectMapper,
                              CricketQuotaGuard quotaGuard,
                              CricketChangePublisher changePublisher) {
        this(registry, mappingService, conflictService, healthService, cacheService,
                matchRepository, liveStateRepository, scorecardRepository, seriesRepository,
                standingRepository, playerRepository, objectMapper,
                quotaGuard, changePublisher, new CricketTeamIdentityService(), null);
    }

    /** Full unit-test constructor preserving existing test signatures. */
    public CricketDataService(CricketProviderRegistry registry,
                              CricketProviderMappingService mappingService,
                              CricketConflictService conflictService,
                              CricketProviderHealthService healthService,
                              CricketCacheService cacheService,
                              CricketMatchRepository matchRepository,
                              CricketLiveStateRepository liveStateRepository,
                              CricketScorecardRepository scorecardRepository,
                              CricketSeriesRepository seriesRepository,
                              CricketStandingRepository standingRepository,
                              CricketPlayerRepository playerRepository,
                              ObjectMapper objectMapper,
                              CricketQuotaGuard quotaGuard,
                              CricketChangePublisher changePublisher,
                              CricketTeamIdentityService teamIdentityService,
                              CricketSeriesProviderMappingRepository seriesMappingRepository) {
        this.refreshService = new CricketMatchRefreshService(
                registry, mappingService, conflictService, healthService, cacheService,
                matchRepository, liveStateRepository, scorecardRepository, seriesRepository,
                standingRepository, playerRepository, objectMapper,
                quotaGuard, changePublisher, teamIdentityService, seriesMappingRepository);
        this.matchReadService = new CricketMatchReadService(
                matchRepository, liveStateRepository, cacheService,
                this.refreshService, healthService, objectMapper);
        this.scorecardService = new CricketScorecardService(
                matchRepository, scorecardRepository, mappingService,
                cacheService, this.refreshService, healthService, objectMapper);
        this.seriesReadService = new CricketSeriesReadService(
                seriesRepository, matchRepository, standingRepository,
                cacheService, this.refreshService, healthService, objectMapper);
        this.playerReadService = new CricketPlayerReadService(
                playerRepository, cacheService, this.refreshService, healthService, objectMapper);
    }

    // ------------------------------------------------------------------
    // Database-first reads
    // ------------------------------------------------------------------

    public CricketResponse<List<CricketMatch>> getMatches(CricketMatchStatus status, int limit) {
        return matchReadService.getMatches(status, limit);
    }

    public CricketResponse<List<CricketMatch>> getMatches(CricketMatchStatus status, int limit,
                                                          CricketMatchFilter filter) {
        return matchReadService.getMatches(status, limit, filter);
    }

    public CricketResponse<List<CricketMatch>> getMatchesForStatuses(List<CricketMatchStatus> statuses, int limit,
                                                          CricketMatchFilter filter) {
        return matchReadService.getMatchesForStatuses(statuses, limit, filter);
    }

    public CricketResponse<CricketMatchDetail> getMatch(String id) {
        return matchReadService.getMatch(id);
    }

    public CricketResponse<List<CricketMatch>> getLive(int limit) {
        return matchReadService.getLive(limit);
    }

    public CricketResponse<List<CricketMatch>> getLive(int limit, CricketMatchFilter filter) {
        return matchReadService.getLive(limit, filter);
    }

    public CricketResponse<CricketScorecard> getScorecard(String matchId) {
        return scorecardService.getScorecard(matchId);
    }

    public CricketResponse<List<CricketSeries>> getSeries(int limit) {
        return seriesReadService.getSeries(limit);
    }

    public CricketResponse<List<CricketCompetition>> getCompetitions(int limit) {
        return seriesReadService.getCompetitions(limit);
    }

    public CricketResponse<CricketStanding> getStandings(String leagueId, Integer season) {
        return seriesReadService.getStandings(leagueId, season);
    }

    public CricketResponse<CricketPlayer> getPlayer(String playerId, CricketProvider requestedProvider) {
        return playerReadService.getPlayer(playerId, requestedProvider);
    }

    // ------------------------------------------------------------------
    // Explicit scheduler / sync entry points
    // ------------------------------------------------------------------

    public LiveRefreshResult refreshLiveSnapshot(int limit) {
        return refreshService.refreshLiveSnapshot(limit);
    }

    public LiveStateRefreshResult refreshActiveLiveStates(int limit) {
        return refreshService.refreshActiveLiveStates(limit);
    }

    public FixtureRefreshResult refreshScheduledFixtures(int limit) {
        return refreshService.refreshScheduledFixtures(limit);
    }

    public FixtureRefreshResult refreshUpcomingDiscovery(int limit,
                                                         int windowCursor,
                                                         boolean runBigBalls,
                                                         boolean runHighlightly) {
        return refreshService.refreshUpcomingDiscovery(limit, windowCursor, runBigBalls, runHighlightly);
    }

    public FixtureRefreshResult refreshCompletedFixtures(int limit,
                                                         boolean runBigBalls,
                                                         boolean runHighlightly) {
        return refreshService.refreshCompletedFixtures(limit, runBigBalls, runHighlightly);
    }

    public FixtureRefreshResult refreshSeriesCatalogue(int limit,
                                                       int seriesCursor,
                                                       boolean runBigBalls,
                                                       boolean runHighlightly) {
        return refreshService.refreshSeriesCatalogue(limit, seriesCursor, runBigBalls, runHighlightly);
    }

    public CricketProviderMappingService.ReconciliationReport reconcileRecentMatches() {
        return refreshService.reconcileRecentMatches();
    }

    public CricketMatchRefreshService.StaleMatchReconciliationReport reconcileStaleScheduledMatches(
            java.time.Duration gracePeriod, java.time.Duration recheckInterval, int maxLookups) {
        return refreshService.reconcileStaleScheduledMatches(gracePeriod, recheckInterval, maxLookups);
    }

    public CricketMatchRefreshService.ScorecardRecoveryReport recoverCompletedScorecards(int maxBigBallsLookups) {
        return refreshService.recoverCompletedScorecards(maxBigBallsLookups);
    }

    public boolean hydrateSupportingDatasets(int cursor, int limit) {
        return refreshService.hydrateSupportingDatasets(cursor, limit);
    }

    public CricketMatchRefreshService refreshService() {
        return refreshService;
    }

    static List<String> prioritizedUpcomingDates(LocalDate istToday, int windowCursor) {
        return CricketMatchRefreshService.prioritizedUpcomingDates(istToday, windowCursor);
    }

    public record LiveRefreshResult(boolean snapshotAvailable, int matchesUpdated,
                                    List<String> unavailableProviders, boolean rateLimited,
                                    Instant fetchedAt) {
    }

    public record LiveStateRefreshResult(int matchesUpdated, int providerRequests,
                                         List<String> unavailableProviders, boolean rateLimited,
                                         Instant fetchedAt) {
    }

    public record FixtureRefreshResult(boolean fresh, List<String> unavailableProviders,
                                       boolean rateLimited, Instant fetchedAt) {
    }
}

package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.HighlightlyLeagueDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStatesDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketStatusVerification;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
@Transactional
class CricketPhase6ResilienceAndFaultTest {

    @Autowired private CricketMatchRepository matchRepository;
    @Autowired private CricketLiveStateRepository liveStateRepository;
    @Autowired private CricketScorecardRepository scorecardRepository;
    @Autowired private CricketSeriesRepository seriesRepository;
    @Autowired private CricketStandingRepository standingRepository;
    @Autowired private CricketPlayerRepository playerRepository;
    @Autowired private CricketSeriesProviderMappingRepository seriesMappingRepository;
    @Autowired private CricketProviderMappingService mappingService;
    @Autowired private CricketConflictService conflictService;
    @Autowired private CricketTeamIdentityService teamIdentityService;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @DisplayName("Phase 6 regression: new Highlightly live match flushes cricket_matches before cricket_live_state and survives BB 429")
    void highlightlyNewLiveMatchRespectsFkOrderingAndIsolatesBigBalls429() {
        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        HighlightlyCricketClient hlClient = mock(HighlightlyCricketClient.class);
        when(registry.hasAnyProvider()).thenReturn(true);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bbClient);
        when(registry.highlightly()).thenReturn(hlClient);

        // Simulate Big Balls 429 rate-limit outage
        when(bbClient.fetchLiveScores(anyInt()))
                .thenThrow(new CricketProviderException("rate limited", "BIGBALLS", "/v1/scores", 429));

        // Simulate brand-new Highlightly live match with innings state (previously triggered fk_cricket_live_state_match_id)
        HighlightlyMatchDto hlLive = new HighlightlyMatchDto(
                "hl-p6-fk-live-1",
                "T20I",
                "2098-06-15T14:00:00Z",
                "Live",
                new HighlightlyLeagueDto("hl-p6-lg-1", "Phase 6 Test Cup", "2098"),
                new TeamDto("hl-t-1", "India", "IND", null),
                new TeamDto("hl-t-2", "Australia", "AUS", null),
                null,
                new HighlightlyMatchStateDto(
                        new HighlightlyTeamStatesDto(
                                new HighlightlyTeamStateDto("142/3", "16.4 ov"),
                                null),
                        null,
                        "In Progress"));
        when(hlClient.fetchMatches(anyString(), anyInt(), anyInt())).thenReturn(List.of(hlLive));

        CricketCacheService cacheService = new CricketCacheService(64);
        CricketProviderHealthService healthService = mock(CricketProviderHealthService.class);

        CricketMatchRefreshService refreshService = new CricketMatchRefreshService(
                registry, mappingService, conflictService, healthService, cacheService,
                matchRepository, liveStateRepository, scorecardRepository, seriesRepository,
                standingRepository, playerRepository, objectMapper,
                CricketQuotaGuard.NO_OP, CricketChangePublisher.NO_OP,
                teamIdentityService, seriesMappingRepository);

        try {
            var liveRes = refreshService.refreshLiveSnapshot(20);
            assertThat(liveRes.rateLimited()).isTrue();
            assertThat(liveRes.unavailableProviders()).contains("BIGBALLS");
            assertThat(liveRes.snapshotAvailable()).isTrue();
            assertThat(liveRes.matchesUpdated()).isEqualTo(1);

            String savedId = mappingService.findInternalId(CricketProvider.HIGHLIGHTLY, "hl-p6-fk-live-1")
                    .orElseThrow();
            assertThat(matchRepository.findById(savedId)).isPresent();
            assertThat(liveStateRepository.findByMatchIdOrderByInningsIdAsc(savedId)).hasSize(1);

            // Cross-instance DB convergence check: second independent read service + clean cache reads the newly persisted live match
            CricketMatchReadService instanceB = new CricketMatchReadService(
                    matchRepository, liveStateRepository, new CricketCacheService(64),
                    null, healthService, objectMapper);
            var readB = instanceB.getMatches(CricketMatchStatus.LIVE, 50, CricketMatchFilter.EMPTY);
            // Highlightly payloads carry no provider observation timestamp, so
            // the persisted live telemetry is not presented as a confirmed LIVE
            // match: the status is downgraded to UNKNOWN / UNVERIFIED.
            assertThat(readB.data().stream().map(m -> m.id())).doesNotContain(savedId);
            var detailB = instanceB.getMatch(savedId);
            assertThat(detailB.data().match().status()).isEqualTo(CricketMatchStatus.UNKNOWN);
            assertThat(detailB.data().match().statusVerification()).isEqualTo(CricketStatusVerification.UNVERIFIED);
            assertThat(detailB.data().liveState()).hasSize(1);
        } finally {
            refreshService.shutdown();
        }
    }

    @Test
    @DisplayName("Phase 6 resilience: background queue saturation aborts cleanly without leaking inflight deduplication keys")
    void backgroundExecutorBoundsAndCleansRejectedKeys() throws Exception {
        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        CricketMatchRefreshService refreshService = new CricketMatchRefreshService(
                registry, mappingService, conflictService, mock(CricketProviderHealthService.class),
                new CricketCacheService(16), matchRepository, liveStateRepository,
                scorecardRepository, seriesRepository, standingRepository, playerRepository,
                objectMapper, CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP, teamIdentityService, seriesMappingRepository);

        CountDownLatch blockersStarted = new CountDownLatch(2);
        CountDownLatch releaseBlockers = new CountDownLatch(1);
        List<Boolean> accepted = new ArrayList<>();
        try {
            // Saturate 2 max pool threads + 32 bounded LinkedBlockingQueue = 34 capacity
            for (int i = 0; i < 42; i++) {
                boolean queued = refreshService.triggerBackground("p6:sat:" + i, Duration.ofSeconds(1), () -> {
                    blockersStarted.countDown();
                    try {
                        releaseBlockers.await(3, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                });
                accepted.add(queued);
            }

            assertThat(blockersStarted.await(3, TimeUnit.SECONDS)).isTrue();
            // Excess submissions beyond thread pool + 32 queue MUST be rejected immediately as false
            assertThat(accepted).contains(false);
            assertThat(refreshService.inFlightBackgroundCount()).isLessThanOrEqualTo(34);

            releaseBlockers.countDown();
            // Poll briefly until workers drain cleanly; rejected keys must NOT remain leaked
            long deadline = System.currentTimeMillis() + 3_000L;
            while (refreshService.inFlightBackgroundCount() > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(25);
            }
            assertThat(refreshService.inFlightBackgroundCount()).isZero();
        } finally {
            releaseBlockers.countDown();
            refreshService.shutdown();
        }
    }
}

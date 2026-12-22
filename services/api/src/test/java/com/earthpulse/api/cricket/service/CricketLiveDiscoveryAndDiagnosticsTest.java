package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.HighlightlyLeagueDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchStateDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketDiscoveryCheckpointEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketDiagnostics;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchFilter;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketStatusAuthority;
import com.earthpulse.api.cricket.model.CricketStatusVerification;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.quota.CricketQuotaProperties;
import com.earthpulse.api.cricket.quota.CricketUsageRepository;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.earthpulse.api.cricket.scheduler.CricketAdaptiveScheduler;
import com.earthpulse.api.cricket.scheduler.CricketBackoffPolicy;
import com.earthpulse.api.cricket.scheduler.CricketRefreshPolicy;
import com.earthpulse.api.cricket.scheduler.CricketSchedulerLeaseService;
import com.earthpulse.api.cricket.scheduler.CricketSchedulerProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Deterministic tests covering live discovery, observation-timestamp
 * provenance, provider conflicts, outages, rate limits, scheduler failures
 * and recovery, and safe operational diagnostics.
 */
class CricketLiveDiscoveryAndDiagnosticsTest {

    private static final Instant NOW = Instant.parse("2026-12-22T06:30:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private CricketMatchRepository matchRepository;
    private CricketLiveStateRepository liveStateRepository;
    private CricketScorecardRepository scorecardRepository;
    private CricketCacheService cacheService;
    private CricketProviderRegistry providerRegistry;
    private CricketProviderHealthService healthService;
    private CricketProviderMappingService mappingService;
    private CricketConflictService conflictService;
    private CricketDiscoveryCheckpointService checkpointService;
    private CricketUsageRepository usageRepository;
    private CricketQuotaProperties quotaProperties;
    private BigBallsCricketClient bigBallsClient;
    private HighlightlyCricketClient highlightlyClient;
    private ObjectMapper objectMapper;
    private CricketMatchRefreshService refreshService;
    private CricketMatchReadService readService;
    private CricketDiagnosticsService diagnosticsService;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        matchRepository = mock(CricketMatchRepository.class);
        liveStateRepository = mock(CricketLiveStateRepository.class);
        scorecardRepository = mock(CricketScorecardRepository.class);
        cacheService = new CricketCacheService(200, FIXED_CLOCK);
        providerRegistry = mock(CricketProviderRegistry.class);
        healthService = mock(CricketProviderHealthService.class);
        mappingService = mock(CricketProviderMappingService.class);
        conflictService = mock(CricketConflictService.class);
        checkpointService = mock(CricketDiscoveryCheckpointService.class);
        usageRepository = mock(CricketUsageRepository.class);
        quotaProperties = new CricketQuotaProperties();
        bigBallsClient = mock(BigBallsCricketClient.class);
        highlightlyClient = mock(HighlightlyCricketClient.class);

        when(providerRegistry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(providerRegistry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(providerRegistry.hasAnyProvider()).thenReturn(true);
        when(providerRegistry.bigBalls()).thenReturn(bigBallsClient);
        when(providerRegistry.highlightly()).thenReturn(highlightlyClient);
        when(healthService.findHealth(any())).thenReturn(Optional.empty());
        when(checkpointService.find(anyString())).thenReturn(Optional.empty());
        when(usageRepository.findByDay(any())).thenReturn(List.of());
        when(matchRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(matchRepository.queryMatches(any(), any(), anyInt())).thenReturn(Optional.empty());
        when(matchRepository.queryMatchesForStatuses(any(), any(), anyInt())).thenReturn(Optional.empty());

        refreshService = new CricketMatchRefreshService(
                providerRegistry,
                mappingService,
                conflictService,
                healthService,
                cacheService,
                matchRepository,
                liveStateRepository,
                scorecardRepository,
                mock(CricketSeriesRepository.class),
                mock(CricketStandingRepository.class),
                mock(CricketPlayerRepository.class),
                objectMapper,
                CricketQuotaGuard.NO_OP,
                CricketChangePublisher.NO_OP,
                null,
                null,
                Runnable::run,
                FIXED_CLOCK);

        readService = new CricketMatchReadService(
                matchRepository,
                liveStateRepository,
                cacheService,
                refreshService,
                healthService,
                objectMapper,
                mappingService,
                FIXED_CLOCK);

        diagnosticsService = new CricketDiagnosticsService(
                matchRepository,
                healthService,
                checkpointService,
                usageRepository,
                quotaProperties,
                providerRegistry,
                objectMapper,
                null,
                FIXED_CLOCK);
    }

    @Test
    void genuineLiveMatchWithValidObservationTimestampIsConfirmedAndCounted() {
        CricketMatchEntity entity = liveEntity("m-valid", CricketProvider.BIGBALLS.name(),
                NOW.minusSeconds(120));
        when(matchRepository.findByStatusOrderByScheduledAtAsc(CricketMatchStatus.LIVE.name()))
                .thenReturn(List.of(entity));
        when(matchRepository.findByStatusInOrderByScheduledAtAsc(anyList()))
                .thenReturn(List.of(entity));

        var response = readService.getLive(20, CricketMatchFilter.EMPTY);
        assertThat(response.data()).hasSize(1);
        assertThat(response.data().get(0).status()).isEqualTo(CricketMatchStatus.LIVE);
        assertThat(response.data().get(0).statusVerification()).isEqualTo(CricketStatusVerification.CONFIRMED);

        CricketDiagnostics diag = diagnosticsService.getDiagnostics();
        assertThat(diag.liveVerification().rawLiveCandidates()).isEqualTo(1);
        assertThat(diag.liveVerification().verifiedLiveMatches()).isEqualTo(1);
        assertThat(diag.liveVerification().downgradedToStale()).isZero();
        assertThat(diag.liveVerification().downgradedToUnverified()).isZero();
    }

    @Test
    void liveMatchWithMissingObservationTimestampIsDowngradedToUnverified() {
        CricketMatchEntity missingObs = liveEntity("m-missing", CricketProvider.BIGBALLS.name(), null);
        when(matchRepository.findByStatusOrderByScheduledAtAsc(CricketMatchStatus.LIVE.name()))
                .thenReturn(List.of(missingObs));
        when(matchRepository.findByStatusInOrderByScheduledAtAsc(anyList()))
                .thenReturn(List.of(missingObs));

        var response = readService.getLive(20, CricketMatchFilter.EMPTY);
        assertThat(response.data()).isEmpty();

        CricketMatch verified = CricketStatusAuthority.verify(
                CricketModelMapper.toModel(missingObs, objectMapper), NOW);
        assertThat(verified.status()).isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(verified.statusVerification()).isEqualTo(CricketStatusVerification.UNVERIFIED);

        CricketDiagnostics diag = diagnosticsService.getDiagnostics();
        assertThat(diag.liveVerification().rawLiveCandidates()).isEqualTo(1);
        assertThat(diag.liveVerification().verifiedLiveMatches()).isZero();
        assertThat(diag.liveVerification().downgradedToUnverified()).isEqualTo(1);
        assertThat(diag.liveVerification().downgradeReasons())
                .anyMatch(r -> "UNVERIFIED".equals(r.category()) && r.count() == 1);
    }

    @Test
    void liveMatchWithExpiredObservationTimestampIsDowngradedToStale() {
        CricketMatchEntity expired = liveEntity("m-expired", CricketProvider.BIGBALLS.name(),
                NOW.minusSeconds(3600));
        when(matchRepository.findByStatusOrderByScheduledAtAsc(CricketMatchStatus.LIVE.name()))
                .thenReturn(List.of(expired));
        when(matchRepository.findByStatusInOrderByScheduledAtAsc(anyList()))
                .thenReturn(List.of(expired));

        var response = readService.getLive(20, CricketMatchFilter.EMPTY);
        assertThat(response.data()).isEmpty();

        CricketDiagnostics diag = diagnosticsService.getDiagnostics();
        assertThat(diag.liveVerification().rawLiveCandidates()).isEqualTo(1);
        assertThat(diag.liveVerification().verifiedLiveMatches()).isZero();
        assertThat(diag.liveVerification().downgradedToStale()).isEqualTo(1);
        assertThat(diag.liveVerification().downgradeReasons())
                .anyMatch(r -> "STALE".equals(r.category()) && r.count() == 1);
    }

    @Test
    void conflictingProviderStatusesPreserveBigBallsAuthorityAndRecordDiscrepancy() {
        CricketMatchEntity canonical = liveEntity("m-conflict", CricketProvider.BIGBALLS.name(),
                NOW.minusSeconds(60));
        when(mappingService.resolveInternalId(eq(CricketProvider.HIGHLIGHTLY), eq("hl-100"), any()))
                .thenReturn("m-conflict");
        when(matchRepository.findById("m-conflict")).thenReturn(Optional.of(canonical));
        when(highlightlyClient.fetchMatches(anyString(), anyInt(), anyInt()))
                .thenReturn(List.of(new HighlightlyMatchDto(
                        "hl-100",
                        "T20",
                        NOW.minusSeconds(3600).toString(),
                        "Finished",
                        new HighlightlyLeagueDto("lg-1", "Test Series", null),
                        new TeamDto("India", "IND", null, null),
                        new TeamDto("Australia", "AUS", null, null),
                        null,
                        new HighlightlyMatchStateDto(null, "India won by 5 wickets", null))));

        refreshService.refreshCompletedFixtures(20, false, true);

        assertThat(canonical.getStatus()).isEqualTo(CricketMatchStatus.LIVE.name());
        assertThat(canonical.getStatusProvider()).isEqualTo(CricketProvider.BIGBALLS.name());
        verify(conflictService, atLeastOnce()).recordFieldDiscrepancy(
                eq("m-conflict"), eq("status"), eq(CricketProvider.BIGBALLS), any(),
                eq(CricketProvider.HIGHLIGHTLY), any());
    }

    @Test
    void providerOutageMarksProviderDownAndReportsUnavailable() {
        when(bigBallsClient.fetchLiveScores(anyInt()))
                .thenThrow(new CricketProviderException("Upstream 503", "BIGBALLS", "/v1/scores", 503));
        when(highlightlyClient.fetchMatches(anyString(), anyInt(), anyInt()))
                .thenThrow(new CricketProviderException("Upstream 503", "HIGHLIGHTLY", "/matches", 503));

        CricketDataService.LiveRefreshResult result = refreshService.refreshLiveSnapshot(20);
        assertThat(result.snapshotAvailable()).isFalse();
        assertThat(result.rateLimited()).isFalse();
        assertThat(result.unavailableProviders()).containsExactly("BIGBALLS", "HIGHLIGHTLY");
        verify(healthService).markFailure(eq(CricketProvider.BIGBALLS), anyString());
        verify(healthService).markFailure(eq(CricketProvider.HIGHLIGHTLY), anyString());
    }

    @Test
    void rateLimitSetsRateLimitedFlagAndMarksFailure() {
        when(bigBallsClient.fetchLiveScores(anyInt()))
                .thenThrow(new CricketProviderException("429 Too Many Requests", "BIGBALLS", "/v1/scores", 429));
        when(highlightlyClient.fetchMatches(anyString(), anyInt(), anyInt()))
                .thenReturn(List.of());

        CricketDataService.LiveRefreshResult result = refreshService.refreshLiveSnapshot(20);
        assertThat(result.rateLimited()).isTrue();
        assertThat(result.unavailableProviders()).contains("BIGBALLS");
        verify(healthService).markFailure(eq(CricketProvider.BIGBALLS), anyString());
    }

    @Test
    void failedSchedulerExecutionAndSubsequentRecoveryRecordCheckpoints() {
        CricketSchedulerProperties props = new CricketSchedulerProperties();
        props.setEnabled(true);
        CricketDataService dataService = mock(CricketDataService.class);
        CricketSchedulerLeaseService leaseService = mock(CricketSchedulerLeaseService.class);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);

        CricketMatchEntity activeCandidate = liveEntity("m-sched", CricketProvider.BIGBALLS.name(),
                NOW.minusSeconds(60));
        when(matchRepository.findByStatusInOrderByScheduledAtAsc(anyList())).thenReturn(List.of(activeCandidate));
        when(matchRepository.findByStatusOrderByScheduledAtAsc(anyString())).thenReturn(List.of());

        // 1. Failed live refresh
        when(dataService.refreshLiveSnapshot(anyInt())).thenReturn(
                new CricketDataService.LiveRefreshResult(false, 0, List.of("BIGBALLS"), false, NOW));
        when(dataService.refreshUpcomingDiscovery(anyInt(), anyInt(), anyBoolean(), anyBoolean()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, NOW));
        when(dataService.refreshCompletedFixtures(anyInt(), anyBoolean(), anyBoolean()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, NOW));
        when(dataService.refreshSeriesCatalogue(anyInt(), anyInt(), anyBoolean(), anyBoolean()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, NOW));

        java.util.concurrent.atomic.AtomicReference<Instant> clockRef =
                new java.util.concurrent.atomic.AtomicReference<>(NOW);
        Clock mutableClock = new Clock() {
            @Override
            public java.time.ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(java.time.ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return clockRef.get();
            }
        };

        CricketAdaptiveScheduler scheduler = new CricketAdaptiveScheduler(
                props,
                providerRegistry,
                dataService,
                new CricketRefreshPolicy(props),
                new CricketBackoffPolicy(5000, 900000, 60000, 0.0),
                leaseService,
                mock(CricketRetentionService.class),
                matchRepository,
                new SimpleMeterRegistry(),
                mock(TaskScheduler.class),
                healthService,
                mutableClock);
        scheduler.setCheckpointService(checkpointService);

        scheduler.tick();
        verify(checkpointService).saveScheduleCheckpoint(
                eq("sched:live"), eq(0), any(), eq(NOW),
                eq(CricketDiscoveryCheckpointService.STATUS_FAILED), eq(null));

        // 2. Successful refresh after previous failure (advance past 5s deterministic backoff)
        Instant recoveredAt = NOW.plusSeconds(10);
        clockRef.set(recoveredAt);
        when(dataService.refreshLiveSnapshot(anyInt())).thenReturn(
                new CricketDataService.LiveRefreshResult(true, 1, List.of(), false, recoveredAt));
        when(dataService.refreshActiveLiveStates(anyInt())).thenReturn(
                new CricketDataService.LiveStateRefreshResult(1, 1, List.of(), false, recoveredAt));

        scheduler.tick();
        verify(checkpointService).saveScheduleCheckpoint(
                eq("sched:live"), eq(1), any(), eq(recoveredAt),
                eq(CricketDiscoveryCheckpointService.STATUS_OK), eq(null));
        verify(checkpointService).saveScheduleCheckpoint(
                eq("sched:live_state"), eq(1), eq(null), eq(recoveredAt),
                eq(CricketDiscoveryCheckpointService.STATUS_OK), eq(null));
    }

    @Test
    void correctLiveCountAndSafeDiagnosticsAfterSuccessfulReconciliation() {
        CricketMatchEntity confirmed = liveEntity("m-live-1", CricketProvider.BIGBALLS.name(),
                NOW.minusSeconds(30));
        CricketMatchEntity missingObs = liveEntity("m-unverified-1", CricketProvider.BIGBALLS.name(), null);
        CricketMatchEntity expiredObs = liveEntity("m-stale-1", CricketProvider.BIGBALLS.name(),
                NOW.minusSeconds(3600));

        when(matchRepository.findByStatusOrderByScheduledAtAsc(CricketMatchStatus.LIVE.name()))
                .thenReturn(List.of(confirmed, missingObs, expiredObs));
        when(matchRepository.findByStatusInOrderByScheduledAtAsc(anyList()))
                .thenReturn(List.of(confirmed, missingObs, expiredObs));

        CricketDiscoveryCheckpointEntity bbLiveCp = new CricketDiscoveryCheckpointEntity();
        bbLiveCp.setCheckpointKey("sched:live");
        bbLiveCp.setLastStatus(CricketDiscoveryCheckpointService.STATUS_OK);
        bbLiveCp.setLastRunAt(NOW.minusSeconds(20));
        when(checkpointService.find("sched:live")).thenReturn(Optional.of(bbLiveCp));

        CricketProviderHealthEntity bbHealth = new CricketProviderHealthEntity();
        bbHealth.setProvider(CricketProvider.BIGBALLS.name());
        bbHealth.setStatus("UP");
        bbHealth.setLastSuccessAt(NOW.minusSeconds(20));
        bbHealth.setLastError("Authorization: Bearer super-secret-token");
        when(healthService.findHealth(CricketProvider.BIGBALLS)).thenReturn(Optional.of(bbHealth));

        var liveResponse = readService.getLive(20, CricketMatchFilter.EMPTY);
        assertThat(liveResponse.data()).hasSize(1);
        assertThat(liveResponse.data().get(0).id()).isEqualTo("m-live-1");

        CricketDiagnostics diag = diagnosticsService.getDiagnostics();
        assertThat(diag.lastBigBallsDiscoveryAt()).isEqualTo(NOW.minusSeconds(20));
        assertThat(diag.liveVerification().rawLiveCandidates()).isEqualTo(3);
        assertThat(diag.liveVerification().verifiedLiveMatches()).isEqualTo(1);
        assertThat(diag.liveVerification().downgradedToStale()).isEqualTo(1);
        assertThat(diag.liveVerification().downgradedToUnverified()).isEqualTo(1);
        assertThat(diag.providers())
                .filteredOn(p -> "BIGBALLS".equals(p.provider()))
                .singleElement()
                .satisfies(p -> assertThat(p.lastError()).doesNotContain("super-secret-token"));
    }

    private static CricketMatchEntity liveEntity(String id, String statusProvider, Instant observedAt) {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setProvider(CricketProvider.BIGBALLS.name());
        entity.setPrimaryProvider(CricketProvider.BIGBALLS.name());
        entity.setProviderId("bb-" + id);
        entity.setStatus(CricketMatchStatus.LIVE.name());
        entity.setRawStatus("live");
        entity.setStatusProvider(statusProvider);
        entity.setStatusObservedAt(observedAt);
        entity.setScheduledAt(OffsetDateTime.ofInstant(NOW.minusSeconds(1800), ZoneOffset.UTC));
        entity.setUpdatedAt(NOW.minusSeconds(60));
        entity.setHeadline("India vs Australia");
        return entity;
    }
}

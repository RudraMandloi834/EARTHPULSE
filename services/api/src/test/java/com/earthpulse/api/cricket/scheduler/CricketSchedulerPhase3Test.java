package com.earthpulse.api.cricket.scheduler;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.service.CricketDataService;
import com.earthpulse.api.cricket.service.CricketProviderHealthService;
import com.earthpulse.api.cricket.service.CricketProviderMappingService;
import com.earthpulse.api.cricket.service.CricketProviderRegistry;
import com.earthpulse.api.cricket.service.CricketRetentionService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.TaskScheduler;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.random.RandomGenerator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketSchedulerPhase3Test {

    @Mock private CricketProviderRegistry registry;
    @Mock private CricketDataService dataService;
    @Mock private CricketSchedulerLeaseService leaseService;
    @Mock private CricketRetentionService retentionService;
    @Mock private CricketMatchRepository matchRepository;
    @Mock private TaskScheduler taskScheduler;
    @Mock private CricketProviderHealthService healthService;

    @Test
    @DisplayName("Active live match never starves upcoming, completed, series discovery, or reconciliation")
    void liveMatchNeverStarvesDiscoveryJobs() {
        Instant fixedNow = Instant.parse("2026-12-14T16:00:00Z");
        CricketSchedulerProperties properties = new CricketSchedulerProperties();
        properties.setRetentionEnabled(false);
        CricketAdaptiveScheduler scheduler = new CricketAdaptiveScheduler(
                properties, registry, dataService,
                new CricketRefreshPolicy(properties),
                new CricketBackoffPolicy(1_000, 60_000, 30_000, 0.0, RandomGenerator.getDefault()),
                leaseService, retentionService, matchRepository, new SimpleMeterRegistry(),
                taskScheduler, healthService, Clock.fixed(fixedNow, ZoneOffset.UTC));

        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        CricketMatchEntity liveMatch = new CricketMatchEntity();
        liveMatch.setId("m-live");
        liveMatch.setStatus("LIVE");
        liveMatch.setMatchPhase("LIVE");
        liveMatch.setScheduledAt(OffsetDateTime.parse("2026-12-14T15:00:00Z"));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(liveMatch));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED")).thenReturn(List.of());
        when(dataService.refreshLiveSnapshot(50))
                .thenReturn(new CricketDataService.LiveRefreshResult(true, 1, List.of(), false, fixedNow));
        when(dataService.refreshUpcomingDiscovery(anyInt(), anyInt(), anyBoolean(), anyBoolean()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, fixedNow));
        when(dataService.refreshCompletedFixtures(anyInt(), anyBoolean(), anyBoolean()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, fixedNow));
        when(dataService.refreshSeriesCatalogue(anyInt(), anyInt(), anyBoolean(), anyBoolean()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, fixedNow));
        when(dataService.reconcileRecentMatches())
                .thenReturn(new CricketProviderMappingService.ReconciliationReport(0, 0, 0));

        CricketAdaptiveScheduler.TickResult result = scheduler.tick();

        assertThat(result).isEqualTo(CricketAdaptiveScheduler.TickResult.REFRESHED_LIVE);
        verify(dataService).refreshLiveSnapshot(50);
        verify(dataService).refreshUpcomingDiscovery(50, 0, true, true);
        verify(dataService).refreshCompletedFixtures(50, true, true);
        verify(dataService).refreshSeriesCatalogue(50, 0, true, true);
        verify(dataService).reconcileRecentMatches();
    }

    @Test
    @DisplayName("Restart recovers persisted 429 cooldown for BigBalls while keeping Highlightly active")
    void restartRecoversPersistedProviderCooldownIndependently() {
        Instant fixedNow = Instant.parse("2026-12-14T16:00:10Z");
        CricketProviderHealthEntity bbHealth = new CricketProviderHealthEntity();
        bbHealth.setProvider("BIGBALLS");
        bbHealth.setStatus("DOWN");
        bbHealth.setConsecutiveFailures(2);
        bbHealth.setLastFailureAt(Instant.parse("2026-12-14T16:00:00Z"));
        bbHealth.setLastError("BIGBALLS returned HTTP 429");
        when(healthService.findHealth(CricketProvider.BIGBALLS)).thenReturn(Optional.of(bbHealth));
        when(healthService.findHealth(CricketProvider.HIGHLIGHTLY)).thenReturn(Optional.empty());

        CricketSchedulerProperties properties = new CricketSchedulerProperties();
        properties.setRetentionEnabled(false);
        CricketAdaptiveScheduler scheduler = new CricketAdaptiveScheduler(
                properties, registry, dataService,
                new CricketRefreshPolicy(properties),
                new CricketBackoffPolicy(5_000, 900_000, 60_000, 0.0, RandomGenerator.getDefault()),
                leaseService, retentionService, matchRepository, new SimpleMeterRegistry(),
                taskScheduler, healthService, Clock.fixed(fixedNow, ZoneOffset.UTC));

        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of());
        when(matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED")).thenReturn(List.of());
        when(dataService.refreshUpcomingDiscovery(anyInt(), anyInt(), eq(false), eq(true)))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, fixedNow));
        when(dataService.refreshCompletedFixtures(anyInt(), eq(false), eq(true)))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, fixedNow));
        when(dataService.refreshSeriesCatalogue(anyInt(), anyInt(), eq(false), eq(true)))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, fixedNow));

        scheduler.tick();

        // BigBalls was skipped due to recovered 60s 429 cooldown while Highlightly ran normally!
        verify(dataService).refreshUpcomingDiscovery(50, 0, false, true);
        verify(dataService).refreshCompletedFixtures(50, false, true);
        verify(dataService).refreshSeriesCatalogue(50, 0, false, true);
    }
}

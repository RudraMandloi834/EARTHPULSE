package com.earthpulse.api.cricket.scheduler;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.service.CricketDataService;
import com.earthpulse.api.cricket.service.CricketProviderRegistry;
import com.earthpulse.api.cricket.service.CricketRetentionService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.scheduling.TaskScheduler;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketAdaptiveSchedulerTest {

    @Mock private CricketProviderRegistry registry;
    @Mock private CricketDataService dataService;
    @Mock private CricketSchedulerLeaseService leaseService;
    @Mock private CricketRetentionService retentionService;
    @Mock private CricketMatchRepository matchRepository;
    @Mock private TaskScheduler taskScheduler;

    private CricketSchedulerProperties properties;
    private CricketAdaptiveScheduler scheduler;

    @BeforeEach
    void setUp() {
        properties = new CricketSchedulerProperties();
        properties.setRetentionEnabled(false);
        scheduler = new CricketAdaptiveScheduler(properties, registry, dataService,
                new CricketRefreshPolicy(properties), new CricketBackoffPolicy(1_000, 60_000, 30_000, 0.0,
                java.util.random.RandomGenerator.getDefault()),
                leaseService, retentionService, matchRepository, new SimpleMeterRegistry(), taskScheduler);
    }

    @Test
    @DisplayName("The scheduler is disabled by default")
    void disabledByDefault() {
        assertThat(new CricketSchedulerProperties().isEnabled()).isFalse();
    }

    @Test
    @DisplayName("No provider credentials means no polling at all")
    void missingCredentialsSkipPolling() {
        when(registry.hasAnyProvider()).thenReturn(false);

        CricketAdaptiveScheduler.TickResult result = scheduler.tick();

        assertThat(result).isEqualTo(CricketAdaptiveScheduler.TickResult.NO_CREDENTIALS);
        verifyNoInteractions(leaseService, dataService, matchRepository);
    }

    @Test
    @DisplayName("Another instance holding the lease prevents duplicate polling")
    void leaseHeldElsewhereSkipsPolling() {
        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(false);

        CricketAdaptiveScheduler.TickResult result = scheduler.tick();

        assertThat(result).isEqualTo(CricketAdaptiveScheduler.TickResult.LOCKED);
        verifyNoInteractions(dataService, matchRepository);
    }

    @Test
    @DisplayName("Live matches trigger one bulk live refresh using the adaptive interval")
    void liveMatchTriggersBulkRefresh() {
        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        CricketMatchEntity live = match("match-1", "LIVE", "LIVE", OffsetDateTime.now().minusHours(1));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(live));
        when(dataService.refreshLiveSnapshot(properties.getLivePollLimit()))
                .thenReturn(new CricketDataService.LiveRefreshResult(true, 1, List.of(), false,
                        Instant.now()));

        CricketAdaptiveScheduler.TickResult result = scheduler.tick();

        assertThat(result).isEqualTo(CricketAdaptiveScheduler.TickResult.REFRESHED_LIVE);
        verify(dataService).refreshLiveSnapshot(properties.getLivePollLimit());
        verify(leaseService).release(anyString());
    }

    @Test
    @DisplayName("A failed live refresh backs off instead of retrying on every tick")
    void failedLiveRefreshBacksOff() {
        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        CricketMatchEntity live = match("match-1", "LIVE", "LIVE", OffsetDateTime.now().minusHours(1));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(live));
        when(dataService.refreshLiveSnapshot(anyInt()))
                .thenReturn(new CricketDataService.LiveRefreshResult(false, 0, List.of("BIGBALLS"),
                        true, Instant.now()));

        CricketAdaptiveScheduler.TickResult first = scheduler.tick();
        CricketAdaptiveScheduler.TickResult second = scheduler.tick();

        assertThat(first).isEqualTo(CricketAdaptiveScheduler.TickResult.FAILED_LIVE);
        assertThat(second).isEqualTo(CricketAdaptiveScheduler.TickResult.NOT_DUE);
        verify(dataService, times(1)).refreshLiveSnapshot(anyInt());
    }

    @Test
    @DisplayName("Stored live rows in a terminal phase stop live polling")
    void terminalLivePhaseStopsLivePolling() {
        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        CricketMatchEntity completed = match("match-1", "LIVE", "COMPLETED", OffsetDateTime.now().minusHours(4));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(completed));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED")).thenReturn(List.of());
        when(dataService.refreshScheduledFixtures(properties.getFixturePollLimit()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));

        scheduler.tick();

        verify(dataService, never()).refreshLiveSnapshot(anyInt());
        verify(dataService).refreshScheduledFixtures(properties.getFixturePollLimit());
    }

    @Test
    @DisplayName("Scheduler treats a stale LIVE row with completed result text as COMPLETED")
    void staleLiveWithResultTextSkipsLivePolling() {
        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        CricketMatchEntity stale = match("match-2", "LIVE", "LIVE", OffsetDateTime.now().minusHours(5));
        stale.setScore("{\"total\":294,\"wickets\":4,\"result\":\"Karnataka won by 6 wickets\"}");
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(stale));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED")).thenReturn(List.of());
        when(dataService.refreshScheduledFixtures(properties.getFixturePollLimit()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));

        scheduler.tick();

        verify(dataService, never()).refreshLiveSnapshot(anyInt());
        verify(dataService).refreshScheduledFixtures(properties.getFixturePollLimit());
    }

    @Test
    @DisplayName("With no live match, upcoming fixtures are refreshed at the fixture cadence")
    void scheduledMatchRefreshesFixtures() {
        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of());
        when(matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED")).thenReturn(List.of(
                match("match-2", "SCHEDULED", "NOT_STARTED", OffsetDateTime.now().plusHours(2))));
        when(dataService.refreshScheduledFixtures(properties.getFixturePollLimit()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));

        CricketAdaptiveScheduler.TickResult result = scheduler.tick();

        assertThat(result).isEqualTo(CricketAdaptiveScheduler.TickResult.REFRESHED_FIXTURES);
        verify(dataService, never()).refreshLiveSnapshot(anyInt());
    }

    @Test
    @DisplayName("Overlapping ticks on one instance cannot run concurrently")
    void ticksNeverOverlap() throws Exception {
        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(
                match("match-1", "LIVE", "LIVE", OffsetDateTime.now().minusHours(1))));
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(dataService.refreshLiveSnapshot(anyInt())).thenAnswer(invocation -> {
            entered.countDown();
            assertThat(release.await(5, TimeUnit.SECONDS)).isTrue();
            return new CricketDataService.LiveRefreshResult(true, 1, List.of(), false, Instant.now());
        });

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = executor.submit(scheduler::runScheduledTick);
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            Future<?> second = executor.submit(scheduler::runScheduledTick);
            second.get(5, TimeUnit.SECONDS);
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            executor.shutdownNow();
        }

        verify(dataService, times(1)).refreshLiveSnapshot(anyInt());
    }

    @Test
    @DisplayName("Retention runs through the cricket-only retention service")
    void retentionRunsThroughCricketService() {
        properties.setRetentionEnabled(true);
        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of());
        when(matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED")).thenReturn(List.of());
        when(dataService.refreshScheduledFixtures(anyInt()))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));
        when(retentionService.purgeExpired()).thenReturn(
                new CricketRetentionService.RetentionResult(Instant.now(), 0, 0, 0, 0));

        scheduler.tick();

        verify(retentionService).purgeExpired();
    }

    @Test
    @DisplayName("Successful live refresh triggers bounded Big Balls /state polling")
    void liveRefreshTriggersBoundedLiveStatePolling() {
        when(registry.hasAnyProvider()).thenReturn(true);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        CricketMatchEntity live = match("match-1", "LIVE", "LIVE", OffsetDateTime.now().minusHours(1));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("LIVE")).thenReturn(List.of(live));
        when(dataService.refreshLiveSnapshot(properties.getLivePollLimit()))
                .thenReturn(new CricketDataService.LiveRefreshResult(true, 1, List.of(), false,
                        Instant.now()));
        when(dataService.refreshActiveLiveStates(properties.getLiveStatePollLimit()))
                .thenReturn(new CricketDataService.LiveStateRefreshResult(1, 1, List.of(), false,
                        Instant.now()));
        when(matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED")).thenReturn(List.of());
        when(dataService.refreshUpcomingDiscovery(anyInt(), anyInt(), any(Boolean.class), any(Boolean.class)))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));
        when(dataService.refreshCompletedFixtures(anyInt(), any(Boolean.class), any(Boolean.class)))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));
        when(dataService.refreshSeriesCatalogue(anyInt(), anyInt(), any(Boolean.class), any(Boolean.class)))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));
        when(dataService.hydrateSupportingDatasets(anyInt(), anyInt())).thenReturn(true);

        scheduler.tick();

        verify(dataService).refreshActiveLiveStates(properties.getLiveStatePollLimit());
    }

    @Test
    @DisplayName("Live-state polling can be disabled with a zero limit and stays bounded")
    void liveStatePollLimitCanBeDisabledAndIsBounded() {
        assertThat(properties.getLiveStatePollLimit()).isEqualTo(10);
        properties.setLiveStatePollLimit(0);
        assertThat(properties.getLiveStatePollLimit()).isZero();
        properties.setLiveStatePollLimit(500);
        assertThat(properties.getLiveStatePollLimit()).isEqualTo(50);
    }

    private CricketMatchEntity match(String id, String status, String phase, OffsetDateTime scheduledAt) {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setStatus(status);
        entity.setMatchPhase(phase);
        entity.setSeries("Test ODI Series");
        entity.setScheduledAt(scheduledAt);
        return entity;
    }
}

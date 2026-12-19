package com.earthpulse.api.cricket.scheduler;

import com.earthpulse.api.cricket.entity.CricketDiscoveryCheckpointEntity;
import com.earthpulse.api.cricket.repository.CricketDiscoveryCheckpointRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.service.CricketDataService;
import com.earthpulse.api.cricket.service.CricketDiscoveryCheckpointService;
import com.earthpulse.api.cricket.service.CricketProviderRegistry;
import com.earthpulse.api.cricket.service.CricketRetentionService;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CricketAdaptiveSchedulerPhase5Test {

    @Test
    @DisplayName("Discovery cursors and scheduled windows persist across scheduler restarts")
    void schedulerCursorsPersistAcrossRestart() {
        ConcurrentHashMap<String, CricketDiscoveryCheckpointEntity> store = new ConcurrentHashMap<>();
        CricketDiscoveryCheckpointRepository cpRepo = mock(CricketDiscoveryCheckpointRepository.class);
        when(cpRepo.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        when(cpRepo.save(any(CricketDiscoveryCheckpointEntity.class))).thenAnswer(inv -> {
            CricketDiscoveryCheckpointEntity e = inv.getArgument(0);
            store.put(e.getCheckpointKey(), e);
            return e;
        });
        CricketDiscoveryCheckpointService cpService = new CricketDiscoveryCheckpointService(cpRepo);

        CricketSchedulerProperties props = new CricketSchedulerProperties();
        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        when(registry.hasAnyProvider()).thenReturn(true);
        CricketDataService dataService = mock(CricketDataService.class);
        when(dataService.refreshUpcomingDiscovery(anyInt(), anyInt(), eq(true), eq(true)))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));
        when(dataService.refreshCompletedFixtures(anyInt(), eq(true), eq(true)))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));
        when(dataService.refreshSeriesCatalogue(anyInt(), anyInt(), eq(true), eq(true)))
                .thenReturn(new CricketDataService.FixtureRefreshResult(true, List.of(), false, Instant.now()));
        CricketSchedulerLeaseService leaseService = mock(CricketSchedulerLeaseService.class);
        when(leaseService.tryAcquire(anyString(), anyLong())).thenReturn(true);
        CricketMatchRepository matchRepo = mock(CricketMatchRepository.class);
        when(matchRepo.findByStatusOrderByScheduledAtAsc(anyString())).thenReturn(List.of());
        when(matchRepo.findByStatusInOrderByScheduledAtAsc(any())).thenReturn(List.of());

        CricketAdaptiveScheduler first = new CricketAdaptiveScheduler(
                props, registry, dataService, new CricketRefreshPolicy(props),
                new CricketBackoffPolicy(5000, 900000, 60000, 0.2),
                leaseService, mock(CricketRetentionService.class), matchRepo,
                new SimpleMeterRegistry(), mock(TaskScheduler.class));
        first.setCheckpointService(cpService);

        // Single startup tick executes all due jobs (upcoming, completed, series, datasets) and persists cursors
        assertThat(first.tick()).isEqualTo(CricketAdaptiveScheduler.TickResult.REFRESHED_FIXTURES);
        assertThat(first.upcomingWindowCursor()).isEqualTo(1);
        assertThat(first.seriesCatalogueCursor()).isEqualTo(1);

        // Second scheduler instance boots later and recovers cursors from PostgreSQL checkpoints
        CricketAdaptiveScheduler restarted = new CricketAdaptiveScheduler(
                props, registry, dataService, new CricketRefreshPolicy(props),
                new CricketBackoffPolicy(5000, 900000, 60000, 0.2),
                leaseService, mock(CricketRetentionService.class), matchRepo,
                new SimpleMeterRegistry(), mock(TaskScheduler.class));
        restarted.setCheckpointService(cpService);
        restarted.recoverCheckpointsFromPersistence(Instant.now());
        assertThat(restarted.upcomingWindowCursor()).isEqualTo(1);
        assertThat(restarted.seriesCatalogueCursor()).isEqualTo(1);
    }
}

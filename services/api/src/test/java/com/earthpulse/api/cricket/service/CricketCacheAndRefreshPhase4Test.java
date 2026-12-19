package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.config.CricketSseProperties;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.event.CricketChangeType;
import com.earthpulse.api.cricket.event.CricketPostgresEventBridge;
import com.earthpulse.api.cricket.event.CricketSseService;
import com.earthpulse.api.cricket.event.CricketWireEvent;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.jdbc.DataSourceProperties;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CricketCacheAndRefreshPhase4Test {

    @Test
    @DisplayName("Cache stampede protection coalesces 32 concurrent cache-miss readers into one loader call")
    void stampedeProtectionExecutesLoaderOnce() throws Exception {
        CricketCacheService cache = new CricketCacheService(100);
        AtomicInteger loadCount = new AtomicInteger();
        CountDownLatch gate = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(32);
        try {
            List<Future<String>> futures = java.util.stream.IntStream.range(0, 32)
                    .mapToObj(i -> pool.submit(() -> {
                        gate.await(2, TimeUnit.SECONDS);
                        return cache.getStaleWhileRevalidate(
                                "read:matches:LIVE",
                                Duration.ofSeconds(10),
                                Duration.ofSeconds(60),
                                () -> {
                                    loadCount.incrementAndGet();
                                    return "db-payload";
                                },
                                null).value();
                    }))
                    .toList();
            gate.countDown();
            for (Future<String> future : futures) {
                assertThat(future.get(5, TimeUnit.SECONDS)).isEqualTo("db-payload");
            }
            assertThat(loadCount.get()).isEqualTo(1);
            assertThat(cache.stats().misses()).isEqualTo(1);
            assertThat(cache.stats().hits()).isEqualTo(31);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Stale-while-revalidate serves stale entry immediately while background refresh updates cleanly once")
    void staleWhileRevalidateServesImmediatelyAndCoalescesRefresh() {
        AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-14T10:00:00Z"));
        Clock mutableClock = new Clock() {
            @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return nowRef.get(); }
        };
        CricketCacheService cache = new CricketCacheService(64);
        CricketCacheService timedCache = new CricketCacheService(64, mutableClock);
        assertThat(cache.stats().maxEntries()).isEqualTo(64);

        // Initial load at T+0 (softTtl=5s, hardTtl=60s)
        var initial = timedCache.getStaleWhileRevalidate(
                "read:live:top", Duration.ofSeconds(5), Duration.ofSeconds(60),
                () -> "v1", null);
        assertThat(initial.state()).isEqualTo(CricketCacheService.CacheState.MISS);
        assertThat(initial.value()).isEqualTo("v1");

        // Advance to T+10s -> within hardTtl, past softTtl -> serves v1 STALE immediately & revalidates
        nowRef.set(Instant.parse("2026-12-14T10:00:10Z"));
        AtomicInteger revalidations = new AtomicInteger();
        var stale = timedCache.getStaleWhileRevalidate(
                "read:live:top", Duration.ofSeconds(5), Duration.ofSeconds(60),
                () -> "v2", () -> {
                    revalidations.incrementAndGet();
                    timedCache.put("read:live:top", "v2");
                });
        assertThat(stale.state()).isEqualTo(CricketCacheService.CacheState.STALE);
        assertThat(stale.value()).isEqualTo("v1");
        assertThat(revalidations.get()).isEqualTo(1);

        // Next call immediately gets updated FRESH v2!
        var refreshed = timedCache.getStaleWhileRevalidate(
                "read:live:top", Duration.ofSeconds(5), Duration.ofSeconds(60),
                () -> "v3", null);
        assertThat(refreshed.state()).isEqualTo(CricketCacheService.CacheState.FRESH);
        assertThat(refreshed.value()).isEqualTo("v2");
    }

    @Test
    @DisplayName("LRU cache bounds memory strictly and cross-instance PostgreSQL NOTIFY invalidates local L1 entries")
    void lruBoundedEvictionAndCrossInstanceInvalidation() throws Exception {
        CricketCacheService cache = new CricketCacheService(16);
        for (int i = 0; i < 24; i++) {
            cache.put("read:match:m-" + i, "val-" + i);
        }
        assertThat(cache.size()).isEqualTo(16);
        assertThat(cache.stats().evictions()).isEqualTo(8);

        // Cross-instance NOTIFY removes hot match/list entries on peer instance
        cache.put("read:match:match-42", "old-score");
        cache.put("read:live:ALL|l=10", "old-live-list");
        CricketSseService sseService = mock(CricketSseService.class);
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        CricketPostgresEventBridge bridge = new CricketPostgresEventBridge(
                new DataSourceProperties(), objectMapper, sseService, new CricketSseProperties(), cache);
        CricketWireEvent wire = new CricketWireEvent(
                "evt-1", CricketChangeType.SCORE_UPDATED, "match-42", "BIGBALLS",
                Instant.now(), Instant.now(), null);
        bridge.handlePayload(objectMapper.writeValueAsString(wire));

        var missCheck = cache.getStaleWhileRevalidate(
                "read:match:match-42", Duration.ofSeconds(60), Duration.ofMinutes(5),
                () -> "fresh-from-postgres", null);
        assertThat(missCheck.state()).isEqualTo(CricketCacheService.CacheState.MISS);
        assertThat(missCheck.value()).isEqualTo("fresh-from-postgres");
    }

    @Test
    @DisplayName("Completed scorecards and player DB records serve without triggering upstream refresh")
    void completedScorecardAndFreshPlayerSkipUpstream() throws Exception {
        ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        CricketMatchRepository matchRepo = mock(CricketMatchRepository.class);
        CricketScorecardRepository scorecardRepo = mock(CricketScorecardRepository.class);
        CricketPlayerRepository playerRepo = mock(CricketPlayerRepository.class);
        CricketProviderMappingService mappingService = mock(CricketProviderMappingService.class);
        CricketMatchRefreshService refreshService = mock(CricketMatchRefreshService.class);
        CricketProviderHealthService healthService = mock(CricketProviderHealthService.class);
        CricketCacheService cache = new CricketCacheService(32);

        CricketMatchEntity completed = new CricketMatchEntity();
        completed.setId("m-comp-1");
        completed.setProvider("BIGBALLS");
        completed.setProviderId("bb-comp-1");
        completed.setStatus("COMPLETED");
        completed.setMatchPhase("COMPLETED");
        completed.setTeams(objectMapper.writeValueAsString(List.of(
                new TeamRef("India", "IND", null), new TeamRef("Aus", "AUS", null))));

        CricketScorecardEntity card = new CricketScorecardEntity();
        card.setMatchId("m-comp-1");
        card.setAvailability(CricketAvailability.AVAILABLE.name());
        card.setInnings(objectMapper.writeValueAsString(List.of(
                new CricketInnings("India", "50.0", 300, 6, List.of(), List.of()))));
        card.setUpdatedAt(Instant.now().minusSeconds(7200));

        when(matchRepo.findById("m-comp-1")).thenReturn(Optional.of(completed));
        when(scorecardRepo.findById("m-comp-1")).thenReturn(Optional.of(card));
        when(mappingService.findProviderId(CricketProvider.BIGBALLS, "m-comp-1")).thenReturn(Optional.of("bb-comp-1"));

        CricketScorecardService scorecardService = new CricketScorecardService(
                matchRepo, scorecardRepo, mappingService, cache, refreshService, healthService, objectMapper);
        var cardRes = scorecardService.getScorecard("m-comp-1");
        assertThat(cardRes.data().availability()).isEqualTo(CricketAvailability.AVAILABLE);
        assertThat(cardRes.dataStatus().stale()).isFalse();
        verify(refreshService, never()).triggerScorecardRefreshIfDue(anyString(), any());

        CricketPlayerEntity player = new CricketPlayerEntity();
        player.setId("p-fresh-1");
        player.setName("Jasprit Test");
        player.setProvider("BIGBALLS");
        player.setProfile(objectMapper.writeValueAsString(Map.of("role", "Bowler")));
        player.setSummary(objectMapper.writeValueAsString(List.of()));
        player.setUpdatedAt(Instant.now());
        when(playerRepo.findById("p-fresh-1")).thenReturn(Optional.of(player));

        CricketPlayerReadService playerService = new CricketPlayerReadService(
                playerRepo, cache, refreshService, healthService, objectMapper);
        var playerRes = playerService.getPlayer("p-fresh-1", null);
        assertThat(playerRes.data().name()).isEqualTo("Jasprit Test");
        verify(refreshService, never()).triggerPlayerRefreshIfDue(anyString(), any());
    }

    @Test
    @DisplayName("Background refresh deduplication coalesces rapid simultaneous triggers and preserves cooldown")
    void backgroundRefreshDeduplicatesSimultaneousTriggers() throws Exception {
        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        when(registry.hasAnyProvider()).thenReturn(true);
        CricketCacheService cache = new CricketCacheService(32);
        CricketMatchRepository matchRepo = mock(CricketMatchRepository.class);
        CricketLiveStateRepository liveRepo = mock(CricketLiveStateRepository.class);
        CricketScorecardRepository cardRepo = mock(CricketScorecardRepository.class);
        ObjectMapper mapper = new ObjectMapper();
        CountDownLatch jobStarted = new CountDownLatch(1);
        CountDownLatch allowFinish = new CountDownLatch(1);
        AtomicInteger runs = new AtomicInteger();

        ExecutorService singleWorker = Executors.newSingleThreadExecutor();
        try {
            CricketMatchRefreshService refreshService = new CricketMatchRefreshService(
                    registry, mock(CricketProviderMappingService.class), mock(CricketConflictService.class),
                    mock(CricketProviderHealthService.class), cache, matchRepo, liveRepo, cardRepo,
                    null, null, null, mapper, null, null, null, null,
                    singleWorker, Clock.systemUTC());

            boolean first = refreshService.triggerBackground("bg:test", Duration.ofSeconds(30), () -> {
                runs.incrementAndGet();
                jobStarted.countDown();
                try {
                    allowFinish.await(3, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            assertThat(first).isTrue();
            assertThat(jobStarted.await(2, TimeUnit.SECONDS)).isTrue();

            // Duplicate triggers while active or inside cooldown must be coalesced
            assertThat(refreshService.triggerBackground("bg:test", Duration.ofSeconds(30), runs::incrementAndGet))
                    .isFalse();
            allowFinish.countDown();
            Thread.sleep(50);
            assertThat(refreshService.triggerBackground("bg:test", Duration.ofSeconds(30), runs::incrementAndGet))
                    .isFalse();
            assertThat(runs.get()).isEqualTo(1);
        } finally {
            singleWorker.shutdownNow();
        }
    }
}

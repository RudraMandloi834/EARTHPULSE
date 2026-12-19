package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsPlayerDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketDiscoveryCheckpointEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerProviderMappingEntity;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketDiscoveryCheckpointRepository;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CricketCheckpointAndHydrationPhase5Test {

    @Test
    @DisplayName("Unsupported or unauthorized endpoints (403/401) mark dataset unavailable cleanly without returning empty OK or blocking matches")
    void unsupportedEndpointTreatedAsUnavailableNotEmptySuccess() {
        ConcurrentHashMap<String, CricketDiscoveryCheckpointEntity> store = new ConcurrentHashMap<>();
        CricketDiscoveryCheckpointRepository cpRepo = mock(CricketDiscoveryCheckpointRepository.class);
        when(cpRepo.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        when(cpRepo.save(any(CricketDiscoveryCheckpointEntity.class))).thenAnswer(inv -> {
            CricketDiscoveryCheckpointEntity e = inv.getArgument(0);
            store.put(e.getCheckpointKey(), e);
            return e;
        });
        CricketDiscoveryCheckpointService cpService = new CricketDiscoveryCheckpointService(cpRepo);

        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        HighlightlyCricketClient hlClient = mock(HighlightlyCricketClient.class);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(registry.highlightly()).thenReturn(hlClient);
        when(hlClient.fetchStandings("l-forbidden", 2026))
                .thenThrow(new CricketProviderException("forbidden", "HIGHLIGHTLY", "/standings", 403));

        CricketStandingRepository standingRepo = mock(CricketStandingRepository.class);
        when(standingRepo.findByLeagueIdAndSeason("l-forbidden", 2026)).thenReturn(Optional.empty());
        CricketProviderHealthService healthService = mock(CricketProviderHealthService.class);
        CricketCacheService cacheService = new CricketCacheService(32);
        ObjectMapper mapper = new ObjectMapper();

        CricketMatchRefreshService refreshService = new CricketMatchRefreshService(
                registry, mock(CricketProviderMappingService.class), mock(CricketConflictService.class),
                healthService, cacheService, mock(CricketMatchRepository.class),
                mock(CricketLiveStateRepository.class), mock(CricketScorecardRepository.class),
                mock(CricketSeriesRepository.class), standingRepo, mock(CricketPlayerRepository.class),
                mapper, CricketQuotaGuard.NO_OP,
                com.earthpulse.api.cricket.event.CricketChangePublisher.NO_OP, new CricketTeamIdentityService(), null);
        refreshService.setCheckpointService(cpService);

        var outcome = refreshService.refreshStandings("l-forbidden", 2026);
        assertThat(outcome.unavailableProviders()).containsExactly("HIGHLIGHTLY");
        // Must NOT poison healthy global Highlightly health status for /matches
        verify(healthService, never()).markFailure(eq(CricketProvider.HIGHLIGHTLY), anyString());
        assertThat(cpService.isEndpointMarkedUnsupported("dataset:standings:HIGHLIGHTLY", Instant.now())).isTrue();

        CricketSeriesReadService seriesReadService = new CricketSeriesReadService(
                mock(CricketSeriesRepository.class), mock(CricketMatchRepository.class), standingRepo,
                cacheService, refreshService, healthService, mapper);
        seriesReadService.setCheckpointService(cpService);

        var readRes = seriesReadService.getStandings("l-forbidden", 2026);
        assertThat(readRes.dataStatus().degraded()).isTrue();
        assertThat(readRes.dataStatus().dataFreshness()).isEqualTo(CricketDataFreshness.UNAVAILABLE);
        assertThat(readRes.dataStatus().availability()).isEqualTo("UNAVAILABLE");
        assertThat(readRes.dataStatus().unavailableProviders()).containsExactly("HIGHLIGHTLY");
    }

    @Test
    @DisplayName("Player provider mapping resolves canonical player profiles and preserves null missing stats cleanly")
    void playerProviderMappingAndNullPreservation() {
        ConcurrentHashMap<String, CricketPlayerEntity> players = new ConcurrentHashMap<>();
        ConcurrentHashMap<CricketPlayerProviderMappingEntity.PK, CricketPlayerProviderMappingEntity> mappings =
                new ConcurrentHashMap<>();

        CricketPlayerRepository playerRepo = mock(CricketPlayerRepository.class);
        when(playerRepo.findById(anyString())).thenAnswer(inv -> Optional.ofNullable(players.get(inv.getArgument(0))));
        when(playerRepo.save(any(CricketPlayerEntity.class))).thenAnswer(inv -> {
            CricketPlayerEntity e = inv.getArgument(0);
            players.put(e.getId(), e);
            return e;
        });

        CricketPlayerProviderMappingRepository mappingRepo = mock(CricketPlayerProviderMappingRepository.class);
        when(mappingRepo.findByProviderAndProviderPlayerId(anyString(), anyString())).thenAnswer(inv ->
                Optional.ofNullable(mappings.get(new CricketPlayerProviderMappingEntity.PK(
                        inv.getArgument(0), inv.getArgument(1)))));
        when(mappingRepo.findByPlayerId(anyString())).thenAnswer(inv -> {
            String pid = inv.getArgument(0);
            return mappings.values().stream().filter(m -> pid.equals(m.getPlayerId())).toList();
        });
        when(mappingRepo.save(any(CricketPlayerProviderMappingEntity.class))).thenAnswer(inv -> {
            CricketPlayerProviderMappingEntity m = inv.getArgument(0);
            mappings.put(new CricketPlayerProviderMappingEntity.PK(m.getProvider(), m.getProviderPlayerId()), m);
            return m;
        });

        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        BigBallsCricketClient bbClient = mock(BigBallsCricketClient.class);
        when(registry.isConfigured(CricketProvider.BIGBALLS)).thenReturn(true);
        when(registry.bigBalls()).thenReturn(bbClient);
        // Missing bowling stats must remain null rather than zero
        when(bbClient.fetchPlayer("bb-virat-18")).thenReturn(
                new BigBallsPlayerDto("bb-virat-18", "Virat Kohli", new TeamDto(null, "India", "IND", null), null, null, null));

        CricketCacheService cacheService = new CricketCacheService(32);
        ObjectMapper mapper = new ObjectMapper();
        CricketMatchRefreshService refreshService = new CricketMatchRefreshService(
                registry, mock(CricketProviderMappingService.class), mock(CricketConflictService.class),
                mock(CricketProviderHealthService.class), cacheService, mock(CricketMatchRepository.class),
                mock(CricketLiveStateRepository.class), mock(CricketScorecardRepository.class),
                mock(CricketSeriesRepository.class), mock(CricketStandingRepository.class), playerRepo,
                mapper, CricketQuotaGuard.NO_OP,
                com.earthpulse.api.cricket.event.CricketChangePublisher.NO_OP, new CricketTeamIdentityService(), null);
        refreshService.setPlayerMappingRepository(mappingRepo);

        var synced = refreshService.refreshPlayer("bb-virat-18", CricketProvider.BIGBALLS);
        assertThat(synced.value().name()).isEqualTo("Virat Kohli");
        assertThat(mappings).containsKey(new CricketPlayerProviderMappingEntity.PK("BIGBALLS", "bb-virat-18"));

        CricketPlayerReadService playerRead = new CricketPlayerReadService(
                playerRepo, cacheService, refreshService, mock(CricketProviderHealthService.class), mapper);
        playerRead.setPlayerMappingRepository(mappingRepo);

        var read = playerRead.getPlayer("bb-virat-18", CricketProvider.BIGBALLS);
        assertThat(read.data().name()).isEqualTo("Virat Kohli");
        assertThat(read.data().summary().get(0).statistics()).isEmpty();
    }

    @Test
    @DisplayName("Quota exhaustion during background dataset hydration fails closed without touching HTTP reads")
    void quotaExhaustionFailsClosedSafely() {
        CricketProviderRegistry registry = mock(CricketProviderRegistry.class);
        CricketQuotaGuard quotaGuard = mock(CricketQuotaGuard.class);
        when(registry.isConfigured(CricketProvider.HIGHLIGHTLY)).thenReturn(true);
        when(quotaGuard.hasNormalBudget(CricketProvider.HIGHLIGHTLY)).thenReturn(false);

        CricketSeriesRepository seriesRepo = mock(CricketSeriesRepository.class);
        CricketMatchRefreshService refreshService = new CricketMatchRefreshService(
                registry, mock(CricketProviderMappingService.class), mock(CricketConflictService.class),
                mock(CricketProviderHealthService.class), new CricketCacheService(16),
                mock(CricketMatchRepository.class), mock(CricketLiveStateRepository.class),
                mock(CricketScorecardRepository.class), seriesRepo, mock(CricketStandingRepository.class),
                mock(CricketPlayerRepository.class),
                new ObjectMapper(), quotaGuard, com.earthpulse.api.cricket.event.CricketChangePublisher.NO_OP,
                new CricketTeamIdentityService(), mock(CricketSeriesProviderMappingRepository.class));

        boolean hydrated = refreshService.hydrateSupportingDatasets(0, 12);
        assertThat(hydrated).isFalse();
        verify(seriesRepo, never()).findAllByOrderBySeasonDescNameAsc();
    }
}

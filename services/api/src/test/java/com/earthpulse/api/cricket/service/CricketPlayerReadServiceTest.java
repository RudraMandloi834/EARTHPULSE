package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerProviderMappingEntity;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.PlayerBattingPerformance;
import com.earthpulse.api.cricket.model.PlayerBowlingPerformance;
import com.earthpulse.api.cricket.model.PlayerMatchPerformance;
import com.earthpulse.api.cricket.repository.CricketPlayerProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketPlayerReadServiceTest {

    @Mock private CricketPlayerRepository playerRepository;
    @Mock private CricketPlayerProviderMappingRepository mappingRepository;
    @Mock private CricketCacheService cacheService;
    @Mock private CricketMatchRefreshService refreshService;
    @Mock private CricketProviderHealthService healthService;
    @Mock private CricketHighlightlyPlayerService highlightlyPlayerService;
    @Mock private CricketHighlightlySquadService squadService;

    private CricketPlayerReadService service;

    @BeforeEach
    void setUp() {
        service = new CricketPlayerReadService(playerRepository, cacheService, refreshService,
                healthService, new ObjectMapper().findAndRegisterModules());
        service.setPlayerMappingRepository(mappingRepository);
        service.setHighlightlyPlayerService(highlightlyPlayerService);
        service.setSquadService(squadService);

        lenient().when(cacheService.getStaleWhileRevalidate(anyString(), any(Duration.class),
                        any(Duration.class), any(), any()))
                .thenAnswer(invocation -> {
                    @SuppressWarnings("unchecked")
                    java.util.function.Supplier<Object> loader = invocation.getArgument(3);
                    return new CricketCacheService.CachedResult<>(loader.get(),
                            CricketCacheService.CacheState.MISS, Instant.now());
                });
        lenient().when(refreshService.preferredPlayerProvider()).thenReturn(CricketProvider.HIGHLIGHTLY);
    }

    @Test
    @DisplayName("Prefers the Highlightly player source when no provider is requested")
    void prefersHighlightlyProvider() {
        CricketPlayerEntity stored = storedPlayer("hl-1", "HIGHLIGHTLY", "hl-1");
        lenient().when(mappingRepository.findByProviderAndProviderPlayerId(any(), any()))
                .thenReturn(Optional.empty());
        when(playerRepository.findById("hl-1")).thenReturn(Optional.of(stored));

        CricketResponse<?> response = service.getPlayer("hl-1", null);

        assertThat(response.data()).isNotNull();
        verify(refreshService).preferredPlayerProvider();
    }

    @Test
    @DisplayName("Resolves a provider player id through the provider mapping table")
    void resolvesProviderPlayerId() {
        CricketPlayerEntity stored = storedPlayer("canonical-1", "BIGBALLS", "bb-1");
        lenient().when(mappingRepository.findByProviderAndProviderPlayerId(any(), any()))
                .thenReturn(Optional.empty());
        when(mappingRepository.findByProviderAndProviderPlayerId(CricketProvider.HIGHLIGHTLY.name(), "hl-9"))
                .thenReturn(Optional.of(mapping("canonical-1", "hl-9")));
        when(playerRepository.findById("hl-9")).thenReturn(Optional.empty());
        when(playerRepository.findById("canonical-1")).thenReturn(Optional.of(stored));

        CricketResponse<?> response = service.getPlayer("hl-9", null);

        assertThat(response.data()).isNotNull();
    }

    @Test
    @DisplayName("Attaches the provider match figures only when a match was requested")
    void attachesMatchPerformanceOnlyWhenRequested() {
        CricketPlayerEntity stored = storedPlayer("hl-1", "HIGHLIGHTLY", "hl-1");
        when(playerRepository.findById("hl-1")).thenReturn(Optional.of(stored));
        PlayerMatchPerformance performance = new PlayerMatchPerformance(
                "match-1", "Alpha", "Test Player",
                new PlayerBattingPerformance(42, 30, 4, 1, 140.0, null),
                new PlayerBowlingPerformance("4.0", 0, 1, 24, 6.0),
                CricketProvider.HIGHLIGHTLY.name());
        when(squadService.matchPerformance("match-1", "Test Player")).thenReturn(Optional.of(performance));

        CricketResponse<?> withoutMatch = service.getPlayer("hl-1", null);
        assertThat(withoutMatch.data()).isNotNull();
        verify(squadService, never()).matchPerformance(anyString(), anyString());

        CricketResponse<?> withMatch = service.getPlayer("hl-1", null, "match-1");
        assertThat(withMatch.data()).isNotNull();
        verify(squadService).matchPerformance("match-1", "Test Player");
    }

    @Test
    @DisplayName("Reports a pending profile instead of fabricating one when nothing is stored")
    void reportsPendingProfile() {
        when(playerRepository.findById("12345")).thenReturn(Optional.empty());
        lenient().when(mappingRepository.findByProviderAndProviderPlayerId(any(), any()))
                .thenReturn(Optional.empty());
        lenient().when(playerRepository.findFirstByNameIgnoreCase("12345")).thenReturn(Optional.empty());

        CricketResponse<?> response = service.getPlayer("12345", null);

        assertThat(response.data()).isNull();
        assertThat(response.dataStatus().availability()).isEqualTo("PENDING");
        assertThat(response.dataStatus().dataFreshness()).isNotEqualTo(CricketDataFreshness.FRESH);
    }

    @Test
    @DisplayName("Never lets a visitor request reach the provider directly")
    void doesNotCallProviderOnRead() {
        CricketPlayerEntity stored = storedPlayer("hl-1", "HIGHLIGHTLY", "hl-1");
        when(playerRepository.findById("hl-1")).thenReturn(Optional.of(stored));

        service.getPlayer("hl-1", null);

        verify(highlightlyPlayerService, never()).fetchPlayerDetail(anyString());
        verify(refreshService, never()).refreshPlayer(anyString(), any());
    }

    private CricketPlayerEntity storedPlayer(String id, String provider, String providerPlayerId) {
        CricketPlayerEntity entity = new CricketPlayerEntity();
        entity.setId(id);
        entity.setName("Test Player");
        entity.setTeam("Alpha");
        entity.setProvider(provider);
        entity.setProviderPlayerId(providerPlayerId);
        entity.setProfile("{\"provider\":\"" + provider + "\",\"longName\":\"Test Player\"}");
        entity.setSummary("[]");
        entity.setUpdatedAt(Instant.now());
        return entity;
    }

    private CricketPlayerProviderMappingEntity mapping(String playerId, String providerPlayerId) {
        CricketPlayerProviderMappingEntity entity = new CricketPlayerProviderMappingEntity();
        entity.setProvider(CricketProvider.HIGHLIGHTLY.name());
        entity.setProviderPlayerId(providerPlayerId);
        entity.setPlayerId(playerId);
        entity.setUpdatedAt(Instant.now());
        return entity;
    }
}

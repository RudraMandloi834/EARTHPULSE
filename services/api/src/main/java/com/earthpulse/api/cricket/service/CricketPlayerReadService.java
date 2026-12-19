package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerProviderMappingEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.model.CricketDataFreshness;
import com.earthpulse.api.cricket.model.CricketDataStatus;
import com.earthpulse.api.cricket.model.CricketPlayer;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketResponse;
import com.earthpulse.api.cricket.model.PlayerMatchPerformance;
import com.earthpulse.api.cricket.repository.CricketPlayerProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Database-first read service for cricket player profiles.
 *
 * <p>Provider split: Highlightly is the dedicated cricket player source, so a
 * player read prefers the Highlightly profile (identity, styles and the
 * per-format career breakdown). Big Balls remains the fallback for player
 * records it already holds. Resolved canonical and provider-mapped player ids
 * are served without blocking HTTP reads on upstream calls.</p>
 */
@Service
public class CricketPlayerReadService {

    private static final Duration PLAYER_SOFT_TTL = Duration.ofMinutes(5);
    private static final Duration PLAYER_HARD_TTL = Duration.ofHours(6);
    private static final Duration PLAYER_DB_STALE_THRESHOLD = Duration.ofHours(24);

    private final CricketPlayerRepository playerRepository;
    private final CricketCacheService cacheService;
    private final CricketMatchRefreshService refreshService;
    private final CricketProviderHealthService healthService;
    private final ObjectMapper objectMapper;
    private CricketPlayerProviderMappingRepository playerMappingRepository;
    private CricketDiscoveryCheckpointService checkpointService;
    private CricketHighlightlyPlayerService highlightlyPlayerService;
    private CricketHighlightlySquadService squadService;

    @Autowired
    public CricketPlayerReadService(CricketPlayerRepository playerRepository,
                                    CricketCacheService cacheService,
                                    CricketMatchRefreshService refreshService,
                                    CricketProviderHealthService healthService,
                                    ObjectMapper objectMapper) {
        this.playerRepository = playerRepository;
        this.cacheService = cacheService;
        this.refreshService = refreshService;
        this.healthService = healthService;
        this.objectMapper = objectMapper;
    }

    @Autowired(required = false)
    public void setPlayerMappingRepository(CricketPlayerProviderMappingRepository playerMappingRepository) {
        this.playerMappingRepository = playerMappingRepository;
    }

    @Autowired(required = false)
    public void setCheckpointService(CricketDiscoveryCheckpointService checkpointService) {
        this.checkpointService = checkpointService;
    }

    @Autowired(required = false)
    public void setHighlightlyPlayerService(CricketHighlightlyPlayerService highlightlyPlayerService) {
        this.highlightlyPlayerService = highlightlyPlayerService;
    }

    @Autowired(required = false)
    public void setSquadService(CricketHighlightlySquadService squadService) {
        this.squadService = squadService;
    }

    public CricketResponse<CricketPlayer> getPlayer(String playerId, CricketProvider requestedProvider) {
        return getPlayer(playerId, requestedProvider, null);
    }

    /**
     * Reads a player profile. When {@code matchId} is supplied, the response
     * also carries the match-specific figures the provider published for that
     * player.
     */
    public CricketResponse<CricketPlayer> getPlayer(String playerId, CricketProvider requestedProvider,
                                                    String matchId) {
        String normalizedId = playerId == null ? "" : playerId.trim();
        CricketProvider effectiveProvider = effectiveProvider(requestedProvider);
        String providerKey = effectiveProvider == null ? "AUTO" : effectiveProvider.name();
        String cacheKey = "read:player:" + normalizedId + ":" + providerKey
                + (matchId == null || matchId.isBlank() ? "" : ":" + matchId.trim());
        boolean refreshableId = isRefreshablePlayerIdentifier(normalizedId);

        CricketCacheService.CachedResult<PlayerSnapshot> cached = cacheService.getStaleWhileRevalidate(
                cacheKey,
                PLAYER_SOFT_TTL,
                PLAYER_HARD_TTL,
                () -> loadPlayerFromDb(normalizedId, effectiveProvider),
                refreshableId ? () -> triggerPlayerRefresh(normalizedId, effectiveProvider) : null);
        if (cached == null) {
            cached = new CricketCacheService.CachedResult<>(
                    loadPlayerFromDb(normalizedId, effectiveProvider),
                    CricketCacheService.CacheState.MISS,
                    Instant.now());
        }

        PlayerSnapshot snapshot = cached.value();
        boolean staleDb = !snapshot.present()
                || isOlderThan(snapshot.lastUpdatedAt(), PLAYER_DB_STALE_THRESHOLD);
        if (staleDb && refreshableId) {
            triggerPlayerRefresh(normalizedId, effectiveProvider);
        }

        List<String> unavailable = downProviders(effectiveProvider);
        boolean degraded = !unavailable.isEmpty();

        if (!snapshot.present()) {
            String availability = (!refreshableId || degraded) ? "UNAVAILABLE" : "PENDING";
            return new CricketResponse<>(
                    null,
                    CricketDataStatus.of(degraded, false, unavailable, Instant.now(),
                            CricketDataFreshness.UNAVAILABLE, null,
                            snapshot.providers(), availability));
        }

        boolean stale = cached.state() == CricketCacheService.CacheState.STALE || (staleDb && degraded);
        CricketDataFreshness freshness = stale
                ? CricketDataFreshness.STALE
                : (cached.hit() ? CricketDataFreshness.CACHED : CricketDataFreshness.FRESH);
        CricketPlayer player = attachMatchPerformance(snapshot.player(), matchId);
        return new CricketResponse<>(
                player,
                CricketDataStatus.of(degraded, stale, unavailable, Instant.now(),
                        freshness, snapshot.lastUpdatedAt(), snapshot.providers(), "AVAILABLE"));
    }

    /**
     * Highlightly is the dedicated player source; Big Balls is only used when
     * Highlightly is not configured.
     */
    private CricketProvider effectiveProvider(CricketProvider requestedProvider) {
        if (requestedProvider != null) {
            return requestedProvider;
        }
        if (refreshService != null) {
            return refreshService.preferredPlayerProvider();
        }
        return CricketProvider.BIGBALLS;
    }

    /**
     * Adds the provider's match-specific figures when a match was requested.
     * A missing card stays absent: no performance is invented.
     */
    private CricketPlayer attachMatchPerformance(CricketPlayer player, String matchId) {
        if (player == null || matchId == null || matchId.isBlank() || squadService == null) {
            return player;
        }
        Optional<PlayerMatchPerformance> performance = squadService.matchPerformance(matchId, player.name());
        if (performance.isEmpty()) {
            return player;
        }
        PlayerMatchPerformance value = performance.get();
        return new CricketPlayer(player.id(), player.name(), player.team(), player.profile(),
                player.summary(), player.provider(), player.coverage(), player.formats(),
                new PlayerMatchPerformance(matchId.trim(), value.team(), value.playerName(),
                        value.batting(), value.bowling(), value.source()));
    }

    private PlayerSnapshot loadPlayerFromDb(String playerId, CricketProvider requestedProvider) {
        if (playerId == null || playerId.isBlank()) {
            return new PlayerSnapshot(null, false, null, List.of());
        }
        Optional<CricketPlayerEntity> entity = playerRepository.findById(playerId);
        if (entity.isEmpty() && playerMappingRepository != null) {
            if (requestedProvider != null) {
                entity = playerMappingRepository
                        .findByProviderAndProviderPlayerId(requestedProvider.name(), playerId)
                        .flatMap(mapping -> playerRepository.findById(mapping.getPlayerId()));
            } else {
                for (CricketProvider candidate : CricketProvider.values()) {
                    entity = playerMappingRepository
                            .findByProviderAndProviderPlayerId(candidate.name(), playerId)
                            .flatMap(mapping -> playerRepository.findById(mapping.getPlayerId()));
                    if (entity.isPresent()) {
                        break;
                    }
                }
            }
        }
        if (entity.isEmpty() && requestedProvider != null) {
            entity = playerRepository.findByProviderAndProviderPlayerId(requestedProvider.name(), playerId);
        }
        if (entity.isEmpty()) {
            entity = playerRepository.findFirstByNameIgnoreCase(playerId);
        }
        if (entity.isEmpty()) {
            return new PlayerSnapshot(null, false, null, List.of());
        }
        CricketPlayerEntity stored = entity.get();
        List<String> providers = stored.getProvider() == null ? List.of() : List.of(stored.getProvider());
        return new PlayerSnapshot(
                CricketModelMapper.toModel(stored, objectMapper),
                true,
                stored.getUpdatedAt(),
                providers);
    }

    /**
     * Only genuine provider/canonical identifiers (UUIDs, numeric IDs, or mapped IDs)
     * trigger background provider lookups. Display names like "RG Sharma" stay strictly DB-only.
     */
    private boolean isRefreshablePlayerIdentifier(String playerId) {
        if (playerId == null || playerId.isBlank()) {
            return false;
        }
        if (playerId.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
                || playerId.matches("\\d{1,16}")) {
            return true;
        }
        if (playerMappingRepository != null) {
            for (CricketProvider candidate : CricketProvider.values()) {
                if (playerMappingRepository.findByProviderAndProviderPlayerId(candidate.name(), playerId).isPresent()) {
                    return true;
                }
            }
        }
        return false;
    }

    private void triggerPlayerRefresh(String playerId, CricketProvider provider) {
        if (provider == CricketProvider.HIGHLIGHTLY && highlightlyPlayerService != null) {
            String providerPlayerId = resolveHighlightlyProviderPlayerId(playerId);
            if (providerPlayerId != null) {
                highlightlyPlayerService.triggerRefreshIfDue(providerPlayerId);
                return;
            }
        }
        if (refreshService != null) {
            refreshService.triggerPlayerRefreshIfDue(playerId, provider);
        }
    }

    /**
     * Highlightly provider id for a canonical player id (or the id itself when
     * it already is a Highlightly id).
     */
    private String resolveHighlightlyProviderPlayerId(String playerId) {
        if (playerMappingRepository != null) {
            Optional<CricketPlayerProviderMappingEntity> mapping = playerMappingRepository
                    .findByProviderAndProviderPlayerId(CricketProvider.HIGHLIGHTLY.name(), playerId);
            if (mapping.isPresent()) {
                return mapping.get().getProviderPlayerId();
            }
            Optional<CricketPlayerProviderMappingEntity> byPlayer = playerMappingRepository
                    .findByPlayerId(playerId).stream()
                    .filter(item -> CricketProvider.HIGHLIGHTLY.name().equalsIgnoreCase(item.getProvider()))
                    .findFirst();
            if (byPlayer.isPresent()) {
                return byPlayer.get().getProviderPlayerId();
            }
        }
        return playerId;
    }

    private List<String> downProviders(CricketProvider requestedProvider) {
        List<String> down = new java.util.ArrayList<>(2);
        CricketProvider effective = requestedProvider != null ? requestedProvider : CricketProvider.BIGBALLS;
        if (isDown(effective) || isUnsupported(effective)) {
            down.add(effective.name());
        }
        return List.copyOf(down);
    }

    private boolean isDown(CricketProvider provider) {
        if (healthService == null) {
            return false;
        }
        Optional<CricketProviderHealthEntity> health = healthService.findHealth(provider);
        return health.isPresent() && "DOWN".equalsIgnoreCase(health.get().getStatus());
    }

    private boolean isUnsupported(CricketProvider provider) {
        return checkpointService != null
                && checkpointService.isEndpointMarkedUnsupported("dataset:player:" + provider.name(), Instant.now());
    }

    private static boolean isOlderThan(Instant timestamp, Duration age) {
        return timestamp == null || timestamp.plus(age).isBefore(Instant.now());
    }

    private record PlayerSnapshot(
            CricketPlayer player,
            boolean present,
            Instant lastUpdatedAt,
            List<String> providers) {
    }
}

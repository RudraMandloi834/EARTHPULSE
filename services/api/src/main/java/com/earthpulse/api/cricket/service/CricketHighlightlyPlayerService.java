package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerPageDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamPageDto;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketPlayer;
import com.earthpulse.api.cricket.model.CricketPlayerCoverage;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.PlayerFormatSummary;
import com.earthpulse.api.cricket.quota.CricketQuotaExceededException;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Highlightly player directory and profile access.
 *
 * <p>Highlightly publishes the player directory and the player profile, so this
 * service is the dedicated source for cricket player identity. Every provider
 * call is quota-reserved, cached for the documented refresh interval (once a
 * day) and recorded against provider health, so no visitor request reaches the
 * provider directly.</p>
 */
@Service
public class CricketHighlightlyPlayerService {

    private static final Logger log = LoggerFactory.getLogger(CricketHighlightlyPlayerService.class);

    /** Highlightly documents a once-a-day refresh interval for player data. */
    public static final Duration PLAYER_CACHE_TTL = Duration.ofHours(24);

    /** Page size used for directory paging. The provider caps a page at 1000. */
    private static final int DIRECTORY_PAGE_SIZE = 1000;

    /** Hard cap on pages fetched for one directory sweep. */
    private static final int MAX_DIRECTORY_PAGES = 4;

    private final HighlightlyCricketClient client;
    private final CricketCacheService cacheService;
    private final CricketQuotaGuard quotaGuard;
    private final CricketProviderHealthService healthService;
    private final CricketPlayerIdentityService identityService;
    private final CricketPlayerRepository playerRepository;
    private final ObjectMapper objectMapper;
    private final Executor asyncExecutor;
    private final ExecutorService ownedExecutor;

    private final ConcurrentHashMap<String, Boolean> inflight = new ConcurrentHashMap<>();

    @Autowired
    public CricketHighlightlyPlayerService(HighlightlyCricketClient client,
                                           CricketCacheService cacheService,
                                           CricketQuotaGuard quotaGuard,
                                           CricketProviderHealthService healthService,
                                           CricketPlayerIdentityService identityService,
                                           CricketPlayerRepository playerRepository,
                                           ObjectMapper objectMapper) {
        this(client, cacheService, quotaGuard, healthService, identityService, playerRepository,
                objectMapper, null);
    }

    CricketHighlightlyPlayerService(HighlightlyCricketClient client,
                                    CricketCacheService cacheService,
                                    CricketQuotaGuard quotaGuard,
                                    CricketProviderHealthService healthService,
                                    CricketPlayerIdentityService identityService,
                                    CricketPlayerRepository playerRepository,
                                    ObjectMapper objectMapper,
                                    Executor customExecutor) {
        this.client = client;
        this.cacheService = cacheService;
        this.quotaGuard = quotaGuard == null ? CricketQuotaGuard.NO_OP : quotaGuard;
        this.healthService = healthService;
        this.identityService = identityService;
        this.playerRepository = playerRepository;
        this.objectMapper = objectMapper;
        if (customExecutor != null) {
            this.ownedExecutor = null;
            this.asyncExecutor = customExecutor;
        } else {
            this.ownedExecutor = createBoundedDaemonExecutor();
            this.asyncExecutor = this.ownedExecutor;
        }
    }

    private static ExecutorService createBoundedDaemonExecutor() {
        AtomicInteger counter = new AtomicInteger(1);
        ThreadFactory factory = runnable -> {
            Thread thread = new Thread(runnable, "cricket-hl-player-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        return new ThreadPoolExecutor(
                1, 2, 30L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(32),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
    }

    @PreDestroy
    public void shutdown() {
        if (ownedExecutor != null) {
            ownedExecutor.shutdownNow();
        }
    }

    /** One page of the player directory. */
    public HighlightlyPlayerPageDto fetchPlayerPage(int limit, int offset, String name, Long teamId) {
        int safeLimit = Math.max(1, Math.min(limit, DIRECTORY_PAGE_SIZE));
        int safeOffset = Math.max(0, offset);
        String cacheKey = "hl:players:page:" + safeLimit + ":" + safeOffset + ":"
                + (name == null ? "" : name.trim().toLowerCase(Locale.ROOT)) + ":"
                + (teamId == null ? "" : teamId);
        return providerCall(cacheKey, () -> client.fetchPlayersPage(safeLimit, safeOffset, name, teamId));
    }

    /**
     * Full team roster from the player directory, paging until the provider
     * reports that the whole result set has been read.
     */
    public List<HighlightlyPlayerDto> fetchTeamRoster(Long teamId) {
        if (teamId == null) {
            return List.of();
        }
        List<HighlightlyPlayerDto> players = new ArrayList<>();
        int offset = 0;
        for (int page = 0; page < MAX_DIRECTORY_PAGES; page++) {
            HighlightlyPlayerPageDto pageDto = fetchPlayerPage(DIRECTORY_PAGE_SIZE, offset, null, teamId);
            List<HighlightlyPlayerDto> data = pageDto == null ? List.of() : pageDto.safeData();
            players.addAll(data);
            Integer total = pageDto == null || pageDto.pagination() == null
                    ? null : pageDto.pagination().totalCount();
            if (data.isEmpty() || total == null || offset + data.size() >= total) {
                break;
            }
            offset += data.size();
        }
        return List.copyOf(players);
    }

    /**
     * Resolves one player by name. The provider returns candidates; only an
     * unambiguous normalised full-name match is accepted.
     */
    public Optional<HighlightlyPlayerDto> findPlayerByName(String name) {
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        HighlightlyPlayerPageDto page = fetchPlayerPage(5, 0, name.trim(), null);
        if (page == null) {
            return Optional.empty();
        }
        List<HighlightlyPlayerDto> exact = new ArrayList<>();
        for (HighlightlyPlayerDto candidate : page.safeData()) {
            if (CricketPlayerNameNormalizer.sameName(candidate.longName(), name)) {
                exact.add(candidate);
            }
        }
        return exact.size() == 1 ? Optional.of(exact.get(0)) : Optional.empty();
    }

    /** Single player with the per-format, per-season career breakdown. */
    public Optional<HighlightlyPlayerDto> fetchPlayerDetail(String providerPlayerId) {
        if (providerPlayerId == null || providerPlayerId.isBlank()) {
            return Optional.empty();
        }
        String cacheKey = "hl:player:" + providerPlayerId.trim();
        try {
            return Optional.of(providerCall(cacheKey, () -> client.fetchPlayer(providerPlayerId.trim())));
        } catch (CricketProviderException e) {
            if (e.getHttpStatus() == 404) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /** Resolves the Highlightly team id for a team name or abbreviation. */
    public Optional<HighlightlyTeamDto> resolveTeam(String name, String abbreviation) {
        String cacheKey = "hl:team:resolve:" + (name == null ? "" : name.trim().toLowerCase(Locale.ROOT))
                + ":" + (abbreviation == null ? "" : abbreviation.trim().toLowerCase(Locale.ROOT));
        HighlightlyTeamPageDto page = providerCall(cacheKey,
                () -> client.fetchTeamsPage(25, 0, name, abbreviation));
        List<HighlightlyTeamDto> candidates = page == null ? List.of() : page.safeData();
        if (candidates.isEmpty()) {
            return Optional.empty();
        }
        if (name != null && !name.isBlank()) {
            for (HighlightlyTeamDto candidate : candidates) {
                if (CricketPlayerNameNormalizer.sameName(candidate.name(), name)) {
                    return Optional.of(candidate);
                }
            }
        }
        if (abbreviation != null && !abbreviation.isBlank()) {
            for (HighlightlyTeamDto candidate : candidates) {
                if (candidate.abbreviation() != null
                        && candidate.abbreviation().equalsIgnoreCase(abbreviation.trim())) {
                    return Optional.of(candidate);
                }
            }
        }
        return candidates.size() == 1 ? Optional.of(candidates.get(0)) : Optional.empty();
    }

    /**
     * Fetches a player profile from the provider, stores it against the
     * canonical identity and returns the mapped player.
     */
    public Optional<CricketPlayer> refreshProfile(String providerPlayerId) {
        Optional<HighlightlyPlayerDto> dto = fetchPlayerDetail(providerPlayerId);
        if (dto.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(persist(dto.get()));
    }

    /** Stores a provider player and returns the canonical model. */
    public CricketPlayer persist(HighlightlyPlayerDto dto) {
        Map<String, Object> profile = CricketHighlightlyPlayerMapper.toProfile(dto);
        List<PlayerFormatSummary> formats = CricketHighlightlyPlayerMapper.toFormats(dto);
        String canonicalId = identityService.persist(CricketProvider.HIGHLIGHTLY,
                CricketHighlightlyPlayerMapper.toIdentity(dto), profile, formats);
        String id = canonicalId != null ? canonicalId : dto.id();
        String name = dto.longName();
        String team = CricketHighlightlyPlayerMapper.currentTeamName(dto);
        CricketPlayerCoverage coverage = CricketModelMapper.coverageOf(profile, List.of(), formats, Instant.now());
        return new CricketPlayer(id, name, team, profile, List.of(),
                CricketProvider.HIGHLIGHTLY, coverage, formats, null);
    }

    /** Reads an already stored Highlightly player profile. */
    public Optional<CricketPlayer> loadStoredProfile(String providerPlayerId) {
        Optional<String> canonicalId = identityService.findCanonicalId(CricketProvider.HIGHLIGHTLY, providerPlayerId);
        if (canonicalId.isEmpty()) {
            return Optional.empty();
        }
        Optional<CricketPlayerEntity> entity = playerRepository.findById(canonicalId.get());
        if (entity.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(CricketModelMapper.toModel(entity.get(), objectMapper));
    }

    /**
     * Schedules a background profile refresh. Concurrent requests for the same
     * player share one provider call.
     */
    public boolean triggerRefreshIfDue(String providerPlayerId) {
        if (providerPlayerId == null || providerPlayerId.isBlank()) {
            return false;
        }
        String key = providerPlayerId.trim();
        if (inflight.putIfAbsent(key, Boolean.TRUE) != null) {
            return false;
        }
        try {
            asyncExecutor.execute(() -> {
                try {
                    refreshProfile(key);
                } catch (RuntimeException e) {
                    log.debug("Background Highlightly player refresh skipped for {}: {}", key, e.getMessage());
                } finally {
                    inflight.remove(key);
                }
            });
            return true;
        } catch (RuntimeException e) {
            inflight.remove(key);
            return false;
        }
    }

    /** True when the provider quota still allows a normal request. */
    public boolean hasQuotaBudget() {
        return quotaGuard.hasNormalBudget(CricketProvider.HIGHLIGHTLY);
    }

    /** True when the failure was caused by the exhausted daily quota. */
    public boolean isQuotaExhausted(RuntimeException error) {
        return error instanceof CricketQuotaExceededException;
    }

    private <T> T providerCall(String cacheKey, java.util.function.Supplier<T> loader) {
        return cacheService.get(cacheKey, PLAYER_CACHE_TTL, () -> {
            quotaGuard.acquire(CricketProvider.HIGHLIGHTLY, false, "player_directory");
            try {
                T value = loader.get();
                quotaGuard.recordSuccess(CricketProvider.HIGHLIGHTLY);
                healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
                return value;
            } catch (CricketProviderException e) {
                quotaGuard.recordFailure(CricketProvider.HIGHLIGHTLY, e.getHttpStatus() == 429);
                if (e.getHttpStatus() == 429) {
                    healthService.markFailure(CricketProvider.HIGHLIGHTLY, "highlightly quota exhausted");
                } else if (e.getHttpStatus() != 404) {
                    healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
                }
                throw e;
            } catch (RuntimeException e) {
                quotaGuard.recordFailure(CricketProvider.HIGHLIGHTLY, false);
                healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
                throw e;
            }
        });
    }
}

package com.earthpulse.api.cricket.service;

import com.earthpulse.api.common.ResourceNotFoundException;
import com.earthpulse.api.cricket.client.BigBallsCricketClient;
import com.earthpulse.api.cricket.client.HighlightlyCricketClient;
import com.earthpulse.api.cricket.dto.BigBallsBattingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsBowlingRowDto;
import com.earthpulse.api.cricket.dto.BigBallsFallOfWicketDto;
import com.earthpulse.api.cricket.dto.BigBallsInningsDto;
import com.earthpulse.api.cricket.dto.BigBallsLiveScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchDto;
import com.earthpulse.api.cricket.dto.BigBallsMatchStateResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsPartnershipDto;
import com.earthpulse.api.cricket.dto.BigBallsPlayerDto;
import com.earthpulse.api.cricket.dto.BigBallsScoreDto;
import com.earthpulse.api.cricket.dto.BigBallsScorecardResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsScoresResponseDto;
import com.earthpulse.api.cricket.dto.BigBallsSeriesDto;
import com.earthpulse.api.cricket.dto.BigBallsStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyLeagueDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchDto;
import com.earthpulse.api.cricket.dto.HighlightlyMatchStateDto;
import com.earthpulse.api.cricket.dto.HighlightlyPlayerDto;
import com.earthpulse.api.cricket.dto.HighlightlyStandingGroupDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStandingDto;
import com.earthpulse.api.cricket.dto.HighlightlyTeamStateDto;
import com.earthpulse.api.cricket.dto.TeamDto;
import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerEntity;
import com.earthpulse.api.cricket.entity.CricketPlayerProviderMappingEntity;
import com.earthpulse.api.cricket.entity.CricketScorecardEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesEntity;
import com.earthpulse.api.cricket.entity.CricketSeriesProviderMappingEntity;
import com.earthpulse.api.cricket.entity.CricketStandingEntity;
import com.earthpulse.api.cricket.event.CricketChangePublisher;
import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketAvailability;
import com.earthpulse.api.cricket.model.CricketBattingEntry;
import com.earthpulse.api.cricket.model.CricketBowlingEntry;
import com.earthpulse.api.cricket.model.CricketExtras;
import com.earthpulse.api.cricket.model.CricketFallOfWicket;
import com.earthpulse.api.cricket.model.CricketInnings;
import com.earthpulse.api.cricket.model.CricketLinescore;
import com.earthpulse.api.cricket.model.CricketMatch;
import com.earthpulse.api.cricket.model.CricketMatchDetail;
import com.earthpulse.api.cricket.model.CricketMatchFormat;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketPartnership;
import com.earthpulse.api.cricket.model.CricketPlayer;
import com.earthpulse.api.cricket.model.CricketPlayerCoverage;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.model.CricketScoreState;
import com.earthpulse.api.cricket.model.CricketScoreValidator;
import com.earthpulse.api.cricket.model.CricketScorecard;
import com.earthpulse.api.cricket.model.CricketTimeContract;
import com.earthpulse.api.cricket.model.CricketSeriesStatus;
import com.earthpulse.api.cricket.model.CricketStanding;
import com.earthpulse.api.cricket.model.PlayerFormatSummary;
import com.earthpulse.api.cricket.model.PlayerStat;
import com.earthpulse.api.cricket.model.PlayerSummary;
import com.earthpulse.api.cricket.model.TeamRef;
import com.earthpulse.api.cricket.model.TeamStanding;
import com.earthpulse.api.cricket.quota.CricketQuotaExceededException;
import com.earthpulse.api.cricket.quota.CricketQuotaGuard;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketPlayerRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesProviderMappingRepository;
import com.earthpulse.api.cricket.repository.CricketSeriesRepository;
import com.earthpulse.api.cricket.repository.CricketStandingRepository;
import com.earthpulse.api.cricket.scheduler.CricketLivePhase;
import com.earthpulse.api.cricket.scheduler.CricketPhaseDetector;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Owns upstream cricket provider synchronization, normalization, persistence,
 * SSE material-change publishing, cache invalidation, and bounded, deduplicated
 * background refresh execution. Public HTTP read services invoke only non-blocking
 * {@code trigger*IfDue} methods on this service.
 */
@Service
public class CricketMatchRefreshService {

    private static final Logger log = LoggerFactory.getLogger(CricketMatchRefreshService.class);

    private static final Duration LIVE_TTL = Duration.ofSeconds(20);
    private static final Duration LIVE_STATE_TTL = Duration.ofSeconds(25);
    private static final Duration LIVE_STATE_SCHEDULER_TTL = Duration.ofMinutes(5);
    private static final Duration MATCH_LIST_TTL = Duration.ofMinutes(5);
    private static final Duration MATCH_DETAIL_TTL = Duration.ofMinutes(2);
    private static final Duration COMPLETED_TTL = Duration.ofHours(24);
    private static final Duration SCORECARD_TTL = Duration.ofMinutes(10);
    private static final Duration SERIES_TTL = Duration.ofMinutes(60);
    private static final Duration STANDINGS_TTL = Duration.ofMinutes(60);
    private static final Duration PLAYER_TTL = Duration.ofHours(24);

    private static final Duration BG_LIVE_MIN_INTERVAL = Duration.ofSeconds(15);
    private static final Duration BG_DETAIL_MIN_INTERVAL = Duration.ofSeconds(45);
    private static final Duration BG_SCORECARD_MIN_INTERVAL = Duration.ofSeconds(60);
    private static final Duration BG_LIST_MIN_INTERVAL = Duration.ofSeconds(90);
    private static final Duration BG_CATALOG_MIN_INTERVAL = Duration.ofMinutes(5);
    private static final Duration BG_PLAYER_MIN_INTERVAL = Duration.ofMinutes(10);

    /**
     * Backoff applied after a Big Balls completed scorecard is confirmed
     * unavailable for a match. The endpoint is not permanently unsupported (the
     * provider could still publish a card later), but retrying every few hours
     * forever spends budget on matches that will never yield a card. A long
     * bounded backoff stops the churn while still allowing a slow re-check.
     */
    private static final Duration CONFIRMED_UNAVAILABLE_BACKOFF = Duration.ofDays(30);

    private static final Pattern TARGET_PATTERN = Pattern.compile("T:(\\d+)");
    private static final int MAX_LIMIT = 50;
    private static final ZoneId ASIA_KOLKATA = ZoneId.of("Asia/Kolkata");
    private static final int MAX_HIGHLIGHTLY_PAGES_PER_DATE = 2;
    // Per completed-window tick scorecard enrichments. Raised from 2 to 4
    // (Phase 5.2) to help drain the historical Big Balls completed backlog
    // alongside the reconcile-tick recovery batch.
    private static final int MAX_COMPLETED_SCORECARD_ENRICHMENTS = 4;
    private static final int MAX_PRIORITY_SERIES_LOOKUPS = 2;
    private static final int MAX_TRACKED_TRIGGER_TIMESTAMPS = 1024;

    private static final List<String> PRIORITY_DISCOVERY_SERIES = List.of(
            "ICC", "India", "IPL", "WPL", "Ranji", "Vijay Hazare", "Syed Mushtaq"
    );

    private final CricketProviderRegistry registry;
    private final CricketProviderMappingService mappingService;
    private final CricketConflictService conflictService;
    private final CricketProviderHealthService healthService;
    private final CricketCacheService cacheService;
    private final CricketMatchRepository matchRepository;
    private final CricketLiveStateRepository liveStateRepository;
    private final CricketScorecardRepository scorecardRepository;
    private final CricketSeriesRepository seriesRepository;
    private final CricketStandingRepository standingRepository;
    private final CricketPlayerRepository playerRepository;
    private final ObjectMapper objectMapper;
    private final CricketQuotaGuard quotaGuard;
    private final CricketChangePublisher changePublisher;
    private final CricketTeamIdentityService teamIdentityService;
    private final CricketSeriesProviderMappingRepository seriesMappingRepository;
    private CricketPlayerProviderMappingRepository playerMappingRepository;
    private CricketHighlightlyPlayerService highlightlyPlayerService;
    private CricketPlayerIdentityService playerIdentityService;
    private CricketDiscoveryCheckpointService checkpointService;

    private final Executor asyncExecutor;
    private final ExecutorService ownedExecutor;
    private final Clock clock;
    private final Map<String, CompletableFuture<Void>> inflightJobs = new ConcurrentHashMap<>();
    private final Map<String, Instant> lastTriggeredAt = new ConcurrentHashMap<>();

    private int liveDetailLookupLimit = 3;

    @Autowired
    public CricketMatchRefreshService(
            CricketProviderRegistry registry,
            CricketProviderMappingService mappingService,
            CricketConflictService conflictService,
            CricketProviderHealthService healthService,
            CricketCacheService cacheService,
            CricketMatchRepository matchRepository,
            CricketLiveStateRepository liveStateRepository,
            CricketScorecardRepository scorecardRepository,
            CricketSeriesRepository seriesRepository,
            CricketStandingRepository standingRepository,
            CricketPlayerRepository playerRepository,
            ObjectMapper objectMapper,
            CricketQuotaGuard quotaGuard,
            CricketChangePublisher changePublisher,
            CricketTeamIdentityService teamIdentityService,
            CricketSeriesProviderMappingRepository seriesMappingRepository) {
        this(registry, mappingService, conflictService, healthService, cacheService,
                matchRepository, liveStateRepository, scorecardRepository, seriesRepository,
                standingRepository, playerRepository, objectMapper,
                quotaGuard, changePublisher, teamIdentityService, seriesMappingRepository,
                null, Clock.systemUTC());
    }

    CricketMatchRefreshService(
            CricketProviderRegistry registry,
            CricketProviderMappingService mappingService,
            CricketConflictService conflictService,
            CricketProviderHealthService healthService,
            CricketCacheService cacheService,
            CricketMatchRepository matchRepository,
            CricketLiveStateRepository liveStateRepository,
            CricketScorecardRepository scorecardRepository,
            CricketSeriesRepository seriesRepository,
            CricketStandingRepository standingRepository,
            CricketPlayerRepository playerRepository,
            ObjectMapper objectMapper,
            CricketQuotaGuard quotaGuard,
            CricketChangePublisher changePublisher,
            CricketTeamIdentityService teamIdentityService,
            CricketSeriesProviderMappingRepository seriesMappingRepository,
            Executor customExecutor,
            Clock clock) {
        this.registry = registry;
        this.mappingService = mappingService;
        this.conflictService = conflictService;
        this.healthService = healthService;
        this.cacheService = cacheService;
        this.matchRepository = matchRepository;
        this.liveStateRepository = liveStateRepository;
        this.scorecardRepository = scorecardRepository;
        this.seriesRepository = seriesRepository;
        this.standingRepository = standingRepository;
        this.playerRepository = playerRepository;
        this.objectMapper = objectMapper;
        this.quotaGuard = quotaGuard == null ? CricketQuotaGuard.NO_OP : quotaGuard;
        this.changePublisher = changePublisher == null ? CricketChangePublisher.NO_OP : changePublisher;
        this.teamIdentityService = teamIdentityService == null ? new CricketTeamIdentityService() : teamIdentityService;
        this.seriesMappingRepository = seriesMappingRepository;
        this.clock = clock == null ? Clock.systemUTC() : clock;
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
            Thread thread = new Thread(runnable, "cricket-bg-refresh-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
        return new ThreadPoolExecutor(
                1, 2, 30L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(32),
                factory,
                new ThreadPoolExecutor.AbortPolicy());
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
    public void setPlayerIdentityService(CricketPlayerIdentityService playerIdentityService) {
        this.playerIdentityService = playerIdentityService;
    }

    @PreDestroy
    public void shutdown() {
        if (ownedExecutor != null) {
            ownedExecutor.shutdownNow();
        }
    }

    // ------------------------------------------------------------------
    // Non-blocking, deduplicated background refresh triggers (GET path)
    // ------------------------------------------------------------------

    public boolean triggerLiveRefreshIfDue(int limit) {
        if (!registry.hasAnyProvider()) {
            return false;
        }
        return triggerBackground("bg:live", BG_LIVE_MIN_INTERVAL, () -> refreshLiveSnapshot(limit));
    }

    public boolean triggerUpcomingDiscoveryIfDue(int limit) {
        if (!registry.hasAnyProvider()) {
            return false;
        }
        return triggerBackground("bg:matches:upcoming", BG_LIST_MIN_INTERVAL,
                () -> refreshUpcomingDiscovery(clamp(limit), 0, true, false));
    }

    public boolean triggerCompletedDiscoveryIfDue(int limit) {
        if (!registry.hasAnyProvider()) {
            return false;
        }
        return triggerBackground("bg:matches:completed", BG_CATALOG_MIN_INTERVAL,
                () -> refreshCompletedFixtures(clamp(limit), true, false));
    }

    public boolean triggerMatchDetailRefreshIfDue(String matchId, CricketMatchStatus status) {
        if (matchId == null || matchId.isBlank() || !registry.hasAnyProvider()) {
            return false;
        }
        if (status != null && status.isTerminal()) {
            return false;
        }
        Duration interval = status != null && status.isActivePlay()
                ? BG_LIVE_MIN_INTERVAL : BG_DETAIL_MIN_INTERVAL;
        return triggerBackground("bg:match:" + matchId, interval, () -> refreshMatchDetail(matchId));
    }

    public boolean triggerScorecardRefreshIfDue(String matchId, CricketMatchStatus status) {
        if (matchId == null || matchId.isBlank() || !registry.isConfigured(CricketProvider.BIGBALLS)) {
            return false;
        }
        if (CricketModelMapper.isNotStartedMatch(status)) {
            return false;
        }
        Duration interval = status != null && status.isActivePlay()
                ? BG_LIVE_MIN_INTERVAL : BG_SCORECARD_MIN_INTERVAL;
        return triggerBackground("bg:scorecard:" + matchId, interval, () -> refreshScorecard(matchId));
    }

    public boolean triggerSeriesRefreshIfDue(int limit) {
        if (!registry.hasAnyProvider()) {
            return false;
        }
        return triggerBackground("bg:series", BG_CATALOG_MIN_INTERVAL, () -> refreshSeriesList(limit));
    }

    public boolean triggerStandingsRefreshIfDue(String leagueId, int season) {
        if (leagueId == null || leagueId.isBlank() || !registry.isConfigured(CricketProvider.HIGHLIGHTLY)) {
            return false;
        }
        if (isDatasetMarkedUnsupported(datasetStandingsCapability())) {
            return false;
        }
        return triggerBackground("bg:standings:" + leagueId + ":" + season, BG_CATALOG_MIN_INTERVAL,
                () -> refreshStandings(leagueId, season));
    }

    public boolean triggerPlayerRefreshIfDue(String playerId, CricketProvider provider) {
        if (playerId == null || playerId.isBlank() || !registry.hasAnyProvider()) {
            return false;
        }
        CricketProvider effective = provider != null
                ? provider
                : preferredPlayerProvider();
        if (!registry.isConfigured(effective)) {
            return false;
        }
        if (isDatasetMarkedUnsupported(datasetPlayerCapability(effective))) {
            return false;
        }
        return triggerBackground("bg:player:" + effective.name() + ":" + playerId, BG_PLAYER_MIN_INTERVAL,
                () -> refreshPlayer(playerId, effective));
    }

    /**
     * Highlightly is the dedicated cricket player source (directory, squads,
     * profiles, career statistics); Big Balls stays the source for fixtures,
     * live scores, innings and match status.
     */
    public CricketProvider preferredPlayerProvider() {
        if (registry.isConfigured(CricketProvider.HIGHLIGHTLY)) {
            return CricketProvider.HIGHLIGHTLY;
        }
        return registry.isConfigured(CricketProvider.BIGBALLS)
                ? CricketProvider.BIGBALLS : CricketProvider.HIGHLIGHTLY;
    }

    boolean triggerBackground(String key, Duration minInterval, Runnable task) {
        Instant now = clock.instant();
        Instant last = lastTriggeredAt.get(key);
        if (last != null && last.plus(minInterval).isAfter(now)) {
            return false;
        }
        CompletableFuture<Void> candidate = new CompletableFuture<>();
        CompletableFuture<Void> existing = inflightJobs.putIfAbsent(key, candidate);
        if (existing != null) {
            return false;
        }
        if (lastTriggeredAt.size() > MAX_TRACKED_TRIGGER_TIMESTAMPS) {
            lastTriggeredAt.clear();
        }
        lastTriggeredAt.put(key, now);
        try {
            asyncExecutor.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    log.debug("Background cricket refresh skipped for {}: {}", key, e.getMessage());
                } finally {
                    candidate.complete(null);
                    inflightJobs.remove(key, candidate);
                }
            });
            return true;
        } catch (RuntimeException e) {
            candidate.completeExceptionally(e);
            inflightJobs.remove(key, candidate);
            lastTriggeredAt.remove(key, now);
            return false;
        }
    }

    public int inFlightBackgroundCount() {
        return inflightJobs.size();
    }

    // ------------------------------------------------------------------
    // Explicit synchronous refresh / persistence entry points
    // ------------------------------------------------------------------

    public CricketDataService.LiveRefreshResult refreshLiveSnapshot(int limit) {
        int safeLimit = clamp(limit);
        List<String> unavailable = new ArrayList<>();
        RefreshSignals signals = new RefreshSignals();
        LiveSyncResult sync = syncLive(safeLimit, unavailable, signals);
        return new CricketDataService.LiveRefreshResult(sync.snapshotAvailable(), sync.internalIds().size(),
                List.copyOf(unavailable), signals.rateLimited, Instant.now());
    }

    /**
     * Bounded Big Balls {@code /state} polling for currently active matches.
     * Uses the normal (non-live-reserve) budget, a five-minute per-match
     * freshness window, and a per-run cap so it never exceeds the configured
     * daily quota guard or increases the scheduler's live polling cadence.
     */
    public CricketDataService.LiveStateRefreshResult refreshActiveLiveStates(int limit) {
        Instant now = Instant.now();
        List<String> unavailable = new ArrayList<>();
        RefreshSignals signals = new RefreshSignals();
        if (!registry.isConfigured(CricketProvider.BIGBALLS)) {
            unavailable.add(CricketProvider.BIGBALLS.name());
            return new CricketDataService.LiveStateRefreshResult(0, 0, List.copyOf(unavailable),
                    false, now);
        }
        List<CricketMatchEntity> active = activeLiveEntities();
        int safeLimit = Math.max(1, Math.min(limit, MAX_LIMIT));
        int attempted = 0;
        int updated = 0;
        BigBallsCricketClient client = registry.bigBalls();
        for (CricketMatchEntity entity : active) {
            if (attempted >= safeLimit) {
                break;
            }
            if (!quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)) {
                break;
            }
            CricketMatchStatus status = effectiveEntityStatus(entity);
            if (status == null || !status.isActivePlay()) {
                continue;
            }
            Optional<String> providerId = resolveBigBallsProviderId(entity);
            if (providerId.isEmpty()) {
                continue;
            }
            List<CricketLiveStateEntity> existingStates =
                    liveStateRepository.findByMatchIdOrderByInningsIdAsc(entity.getId());
            boolean freshBigBallsState = existingStates != null && existingStates.stream()
                    .filter(s -> CricketProvider.BIGBALLS.name().equalsIgnoreCase(s.getProvider()))
                    .map(CricketLiveStateEntity::getFetchedAt)
                    .filter(Objects::nonNull)
                    .anyMatch(fetched -> fetched.plus(LIVE_STATE_SCHEDULER_TTL).isAfter(now));
            if (freshBigBallsState) {
                continue;
            }
            attempted++;
            String pid = providerId.get();
            try {
                CricketMatch before = toModel(entity);
                BigBallsMatchStateResponseDto state = providerCall("bb:state:sched:" + pid,
                        LIVE_STATE_SCHEDULER_TTL, CricketProvider.BIGBALLS, false, "live_state",
                        () -> client.fetchState(pid));
                if (state != null && state.state() != null) {
                    Instant recordedAt = applyBigBallsState(entity, state, pid);
                    matchRepository.save(entity);
                    changePublisher.matchChanged(before, toModel(entity), CricketProvider.BIGBALLS,
                            recordedAt, Instant.now());
                    updated++;
                    healthService.markSuccess(CricketProvider.BIGBALLS);
                }
            } catch (CricketProviderException e) {
                signals.observe(e);
                if (e.getHttpStatus() == 429) {
                    healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
                    unavailable.add(CricketProvider.BIGBALLS.name());
                    break;
                }
            } catch (RuntimeException ignored) {
                // A single match state failure never aborts the remaining batch.
            }
        }
        return new CricketDataService.LiveStateRefreshResult(updated, attempted,
                List.copyOf(unavailable), signals.rateLimited, Instant.now());
    }

    private List<CricketMatchEntity> activeLiveEntities() {
        List<CricketMatchEntity> entities = matchRepository.findByStatusInOrderByScheduledAtAsc(List.of(
                CricketMatchStatus.LIVE.name(),
                CricketMatchStatus.INNINGS_BREAK.name(),
                CricketMatchStatus.DELAYED.name(),
                CricketMatchStatus.INTERRUPTED.name(),
                CricketMatchStatus.STUMPS.name()));
        return entities == null ? List.of() : entities;
    }

    public CricketDataService.FixtureRefreshResult refreshScheduledFixtures(int limit) {
        int safeLimit = clamp(limit);
        List<String> unavailable = new ArrayList<>();
        RefreshSignals signals = new RefreshSignals();
        boolean fresh = syncScheduled(safeLimit, unavailable, signals);
        return new CricketDataService.FixtureRefreshResult(fresh, List.copyOf(unavailable),
                signals.rateLimited, Instant.now());
    }

    public CricketDataService.FixtureRefreshResult refreshUpcomingDiscovery(int limit,
                                                                            int windowCursor,
                                                                            boolean runBigBalls,
                                                                            boolean runHighlightly) {
        int safeLimit = clamp(limit);
        List<String> unavailable = new ArrayList<>();
        RefreshSignals signals = new RefreshSignals();
        LocalDate istToday = LocalDate.now(ASIA_KOLKATA);
        List<String> priorityDates = prioritizedUpcomingDates(istToday, windowCursor);

        boolean bbFresh = false;
        if (runBigBalls && registry.isConfigured(CricketProvider.BIGBALLS)) {
            bbFresh = syncBigBallsUpcomingWindow(priorityDates, safeLimit, unavailable, signals);
        } else if (runBigBalls) {
            unavailable.add(CricketProvider.BIGBALLS.name());
        }

        boolean hlFresh = false;
        if (runHighlightly && registry.isConfigured(CricketProvider.HIGHLIGHTLY)) {
            hlFresh = syncHighlightlyDateWindow(priorityDates, safeLimit, "upcoming_discovery", unavailable, signals);
        } else if (runHighlightly) {
            unavailable.add(CricketProvider.HIGHLIGHTLY.name());
        }

        return new CricketDataService.FixtureRefreshResult(bbFresh || hlFresh, List.copyOf(unavailable),
                signals.rateLimited, Instant.now());
    }

    public CricketDataService.FixtureRefreshResult refreshCompletedFixtures(int limit,
                                                                            boolean runBigBalls,
                                                                            boolean runHighlightly) {
        int safeLimit = clamp(limit);
        List<String> unavailable = new ArrayList<>();
        RefreshSignals signals = new RefreshSignals();
        boolean bbFresh = false;
        boolean hlFresh = false;

        if (runBigBalls && registry.isConfigured(CricketProvider.BIGBALLS)) {
            bbFresh = syncBigBallsCompletedWindow(safeLimit, unavailable, signals);
        } else if (runBigBalls) {
            unavailable.add(CricketProvider.BIGBALLS.name());
        }

        if (runHighlightly && registry.isConfigured(CricketProvider.HIGHLIGHTLY)) {
            LocalDate istToday = LocalDate.now(ASIA_KOLKATA);
            List<String> recentCompletedDates = List.of(
                    istToday.minusDays(1).toString(),
                    istToday.minusDays(2).toString());
            hlFresh = syncHighlightlyDateWindow(recentCompletedDates, safeLimit,
                    "completed_discovery", unavailable, signals);
        } else if (runHighlightly) {
            unavailable.add(CricketProvider.HIGHLIGHTLY.name());
        }

        return new CricketDataService.FixtureRefreshResult(bbFresh || hlFresh, List.copyOf(unavailable),
                signals.rateLimited, Instant.now());
    }

    public CricketDataService.FixtureRefreshResult refreshSeriesCatalogue(int limit,
                                                                          int seriesCursor,
                                                                          boolean runBigBalls,
                                                                          boolean runHighlightly) {
        int safeLimit = clamp(limit);
        List<String> unavailable = new ArrayList<>();
        RefreshSignals signals = new RefreshSignals();
        boolean bbFresh = false;
        boolean hlFresh = false;

        if (runBigBalls && registry.isConfigured(CricketProvider.BIGBALLS)) {
            try {
                BigBallsCricketClient client = registry.bigBalls();
                List<BigBallsSeriesDto> dtos = providerCall("bb:series:" + safeLimit, SERIES_TTL,
                        CricketProvider.BIGBALLS, false, "series_catalogue_discovery",
                        () -> client.fetchSeries(safeLimit));
                for (BigBallsSeriesDto dto : dtos) {
                    saveSeries(dto);
                }
                Set<String> seenSeriesMatches = new LinkedHashSet<>();
                List<String> candidateSeries = selectDiscoverySeries(dtos, seriesCursor);
                int queried = 0;
                for (String seriesName : candidateSeries) {
                    if (queried >= MAX_PRIORITY_SERIES_LOOKUPS || !quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)) {
                        break;
                    }
                    queried++;
                    List<BigBallsMatchDto> seriesMatches = providerCall(
                            "bb:matches:series:" + seriesName + ":" + safeLimit,
                            MATCH_LIST_TTL, CricketProvider.BIGBALLS, false,
                            "bigballs_series_fixture_discovery:" + seriesName,
                            () -> client.fetchMatchesBySeries(seriesName, safeLimit));
                    for (BigBallsMatchDto match : seriesMatches) {
                        if (match.id() != null && seenSeriesMatches.add(match.id())) {
                            upsertBigBallsMatch(match);
                        }
                    }
                }
                cacheService.invalidatePrefix("read:series:");
                cacheService.invalidatePrefix("read:competitions:");
                bbFresh = true;
                healthService.markSuccess(CricketProvider.BIGBALLS);
            } catch (CricketProviderException e) {
                signals.observe(e);
                healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
                unavailable.add(CricketProvider.BIGBALLS.name());
            }
        } else if (runBigBalls) {
            unavailable.add(CricketProvider.BIGBALLS.name());
        }

        if (runHighlightly && registry.isConfigured(CricketProvider.HIGHLIGHTLY)
                && quotaGuard.hasNormalBudget(CricketProvider.HIGHLIGHTLY)) {
            try {
                HighlightlyCricketClient client = registry.highlightly();
                int offset = (Math.max(0, seriesCursor) % 4) * MAX_LIMIT;
                List<HighlightlyLeagueDto> leagues = providerCall("hl:leagues:" + MAX_LIMIT + ":" + offset,
                        SERIES_TTL, CricketProvider.HIGHLIGHTLY, false,
                        "highlightly_league_catalogue_discovery",
                        () -> client.fetchLeagues(MAX_LIMIT, offset));
                for (HighlightlyLeagueDto league : leagues) {
                    saveHighlightlyLeague(league);
                }
                cacheService.invalidatePrefix("read:series:");
                cacheService.invalidatePrefix("read:competitions:");
                hlFresh = true;
                healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
            } catch (CricketProviderException e) {
                signals.observe(e);
                healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
                if (!unavailable.contains(CricketProvider.HIGHLIGHTLY.name())) {
                    unavailable.add(CricketProvider.HIGHLIGHTLY.name());
                }
            }
        } else if (runHighlightly) {
            unavailable.add(CricketProvider.HIGHLIGHTLY.name());
        }

        return new CricketDataService.FixtureRefreshResult(bbFresh || hlFresh, List.copyOf(unavailable),
                signals.rateLimited, Instant.now());
    }

    public CricketProviderMappingService.ReconciliationReport reconcileRecentMatches() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        CricketProviderMappingService.ReconciliationReport report =
                mappingService.reconcileStoredMatches(now.minusDays(3), now.plusDays(14));
        if (report != null && report.canonicalBackfilled() > 0) {
            cacheService.invalidateMatchRelated(null);
        }
        return report;
    }

    /**
     * Reconciles overdue non-terminal matches older than {@code gracePeriod}.
     * Repairs stale DB statuses whose persisted score/phase is already terminal,
     * queries configured providers using retained provider IDs within budget
     * and recheck cooldowns, records cross-provider status conflicts instead of
     * guessing, and never infers COMPLETED from elapsed time alone.
     */
    public StaleMatchReconciliationReport reconcileStaleScheduledMatches(
            Duration gracePeriod, Duration recheckInterval, int maxLookups) {
        Instant now = clock.instant();
        Duration effectiveGrace = gracePeriod == null ? Duration.ofHours(2) : gracePeriod;
        Duration effectiveRecheck = recheckInterval == null ? Duration.ofMinutes(30) : recheckInterval;
        Instant cutoff = now.minus(effectiveGrace);

        List<CricketMatchEntity> candidates = new ArrayList<>();
        candidates.addAll(matchRepository.findByStatusOrderByScheduledAtAsc(CricketMatchStatus.SCHEDULED.name()));
        candidates.addAll(matchRepository.findByStatusInOrderByScheduledAtAsc(List.of(
                CricketMatchStatus.LIVE.name(),
                CricketMatchStatus.INNINGS_BREAK.name(),
                CricketMatchStatus.DELAYED.name(),
                CricketMatchStatus.INTERRUPTED.name(),
                CricketMatchStatus.STUMPS.name())));

        int scanned = 0;
        int repairedLocally = 0;
        int providerQueries = 0;
        int updatedFromProvider = 0;
        int confirmedStillScheduled = 0;
        int conflictsRecorded = 0;

        for (CricketMatchEntity entity : candidates) {
            if (entity.getScheduledAt() == null || !entity.getScheduledAt().toInstant().isBefore(cutoff)) {
                continue;
            }
            scanned++;

            // 1. Local normalization repair first (0 provider calls):
            // e.g. status='SCHEDULED' with match_phase='COMPLETED' or result text already present.
            CricketMatchStatus effectiveStored = effectiveEntityStatus(entity);
            if ("SCHEDULED".equalsIgnoreCase(entity.getStatus()) && effectiveStored.isTerminal()) {
                CricketMatch before = toModel(entity);
                entity.setStatus(effectiveStored.toDbStatus());
                entity.setMatchPhase(CricketLivePhase.COMPLETED.name());
                entity.setUpdatedAt(now);
                matchRepository.save(entity);
                matchRepository.flush();
                cacheService.invalidateMatchRelated(entity.getId());
                changePublisher.matchChanged(before, toModel(entity), toProvider(entity.getProvider()), null, now);
                repairedLocally++;
                continue;
            }

            if (providerQueries >= Math.max(0, maxLookups)) {
                continue;
            }
            String cpKey = "stale:match:" + entity.getId();
            if (checkpointService != null) {
                var existingCp = checkpointService.find(cpKey);
                if (existingCp.isPresent() && existingCp.get().getNextRunAt() != null
                        && existingCp.get().getNextRunAt().isAfter(now)) {
                    continue;
                }
            }

            Optional<String> bbId = resolveBigBallsProviderId(entity);
            Optional<String> hlId = resolveHighlightlyProviderId(entity);
            CricketMatch before = toModel(entity);
            CricketMatchStatus bbStatus = null;
            CricketMatchStatus hlStatus = null;
            BigBallsMatchDto bbDto = null;
            HighlightlyMatchDto hlDto = null;

            if (bbId.isPresent()
                    && registry.isConfigured(CricketProvider.BIGBALLS)
                    && quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)
                    && !isHealthDown(CricketProvider.BIGBALLS, now)) {
                providerQueries++;
                try {
                    BigBallsCricketClient client = registry.bigBalls();
                    String pid = bbId.get();
                    bbDto = providerCall("bb:stale:" + pid, MATCH_DETAIL_TTL,
                            CricketProvider.BIGBALLS, false, () -> client.fetchMatch(pid));
                    CricketMatchStatus incomingBb = CricketStatusNormalizer.resolveIncoming(
                            bbDto.status(), null, null, entity.getScheduledAt(), effectiveStored).status();
                    bbStatus = incomingBb;
                    healthService.markSuccess(CricketProvider.BIGBALLS);
                } catch (CricketProviderException e) {
                    healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
                } catch (RuntimeException ignored) {
                    // Single match lookup failure never aborts remaining batch
                }
            }

            if (hlId.isPresent()
                    && registry.isConfigured(CricketProvider.HIGHLIGHTLY)
                    && quotaGuard.hasNormalBudget(CricketProvider.HIGHLIGHTLY)
                    && !isHealthDown(CricketProvider.HIGHLIGHTLY, now)) {
                providerQueries++;
                try {
                    HighlightlyCricketClient client = registry.highlightly();
                    String pid = hlId.get();
                    hlDto = providerCall("hl:stale:" + pid, MATCH_DETAIL_TTL,
                            CricketProvider.HIGHLIGHTLY, false, () -> client.fetchMatch(pid));
                    hlStatus = toHighlightlyStatus(hlDto, effectiveStored);
                    healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
                } catch (CricketProviderException e) {
                    healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
                } catch (RuntimeException ignored) {
                    // Single match lookup failure never aborts remaining batch
                }
            }

            // If both mapped providers responded and disagree on status, retain uncertainty & record discrepancy
            if (bbStatus != null && hlStatus != null && bbStatus != hlStatus) {
                conflictService.recordFieldDiscrepancy(entity.getId(), "status",
                        CricketProvider.BIGBALLS, bbStatus.name(),
                        CricketProvider.HIGHLIGHTLY, hlStatus.name());
                conflictsRecorded++;
                if (checkpointService != null) {
                    checkpointService.saveScheduleCheckpoint(cpKey, 0, now.plus(effectiveRecheck), now,
                            "CONFLICT_STATUS", bbStatus.name() + " vs " + hlStatus.name());
                }
                continue;
            }

            boolean updated = false;
            CricketProvider actingProvider = null;
            if (bbDto != null && bbStatus != null && bbStatus != CricketMatchStatus.SCHEDULED) {
                applyBigBallsMatch(entity, bbDto, true);
                matchRepository.save(entity);
                matchRepository.flush();
                actingProvider = CricketProvider.BIGBALLS;
                updated = true;
            } else if (hlDto != null && hlStatus != null && hlStatus != CricketMatchStatus.SCHEDULED) {
                HighlightlyApplyResult applied = applyHighlightlyMatch(entity, hlDto);
                matchRepository.save(entity);
                matchRepository.flush();
                if (applied.storeLiveState()) {
                    storeHighlightlyState(entity.getId(), hlDto, applied.liveStateStatus(),
                            entity.getMatchPhase(), now);
                }
                actingProvider = CricketProvider.HIGHLIGHTLY;
                updated = true;
            } else if (bbStatus == CricketMatchStatus.SCHEDULED || hlStatus == CricketMatchStatus.SCHEDULED) {
                // Provider explicitly confirms not_started / scheduled: NEVER infer COMPLETED from clock.
                confirmedStillScheduled++;
                if (checkpointService != null) {
                    checkpointService.saveScheduleCheckpoint(cpKey, 0, now.plus(effectiveRecheck), now,
                            "OVERDUE_UNCONFIRMED", "Provider still reports SCHEDULED past kickoff grace period");
                }
            }

            if (updated) {
                updatedFromProvider++;
                cacheService.invalidateMatchRelated(entity.getId());
                changePublisher.matchChanged(before, toModel(entity), actingProvider, null, now);
                if (checkpointService != null) {
                    checkpointService.saveScheduleCheckpoint(cpKey, 0, null, now,
                            CricketDiscoveryCheckpointService.STATUS_OK, null);
                }
            }
        }
        return new StaleMatchReconciliationReport(
                scanned, repairedLocally, providerQueries, updatedFromProvider, confirmedStillScheduled, conflictsRecorded);
    }

    /**
     * Bounded recovery for completed matches missing scorecards:
     * marks Highlightly-only terminal matches UNAVAILABLE_ON_PROVIDER without
     * spending API calls, and retries Big Balls scorecards within quota and
     * cooldown budgets while preserving null provider stats cleanly.
     */
    public ScorecardRecoveryReport recoverCompletedScorecards(int maxBigBallsLookups) {
        Instant now = clock.instant();
        List<CricketMatchEntity> terminalMatches = matchRepository.findByStatusInOrderByScheduledAtAsc(List.of(
                CricketMatchStatus.COMPLETED.name(),
                CricketMatchStatus.ABANDONED.name(),
                CricketMatchStatus.NO_RESULT.name()));

        int scanned = 0;
        int markedHighlightlyUnavailable = 0;
        int bigBallsAttempts = 0;
        int recoveredAvailable = 0;
        int confirmedUnavailable = 0;
        int unexpectedFailures = 0;
        int skippedExistingOrCooldown = 0;

        for (CricketMatchEntity entity : terminalMatches) {
            scanned++;
            Optional<CricketScorecardEntity> existingCard = scorecardRepository.findById(entity.getId());
            if (existingCard.isPresent() && CricketModelMapper.hasValidInnings(existingCard.get(), objectMapper)) {
                skippedExistingOrCooldown++;
                continue;
            }

            Optional<String> bigBallsId = resolveBigBallsProviderId(entity);
            if (bigBallsId.isEmpty()) {
                if (existingCard.isEmpty()) {
                    CricketScorecardEntity unavailableCard = new CricketScorecardEntity();
                    unavailableCard.setMatchId(entity.getId());
                    unavailableCard.setAvailability(CricketAvailability.UNAVAILABLE_ON_PROVIDER.toDbValue());
                    unavailableCard.setInnings("[]");
                    unavailableCard.setUpdatedAt(now);
                    scorecardRepository.save(unavailableCard);
                    cacheService.invalidatePrefix("read:scorecard:" + entity.getId());
                    markedHighlightlyUnavailable++;
                } else {
                    skippedExistingOrCooldown++;
                }
                continue;
            }

            if (!CricketMatchStatus.COMPLETED.name().equalsIgnoreCase(entity.getStatus())) {
                skippedExistingOrCooldown++;
                continue;
            }

            String unavailKey = "sc:unavail:" + entity.getId();
            if (existingCard.isPresent()
                    && CricketAvailability.UNAVAILABLE_ON_PROVIDER.toDbValue().equalsIgnoreCase(existingCard.get().getAvailability())
                    && existingCard.get().getUpdatedAt() != null
                    && existingCard.get().getUpdatedAt().isAfter(now.minus(Duration.ofHours(6)))) {
                skippedExistingOrCooldown++;
                continue;
            }
            if (checkpointService != null) {
                var cp = checkpointService.find(unavailKey);
                if (cp.isPresent() && cp.get().getNextRunAt() != null && cp.get().getNextRunAt().isAfter(now)) {
                    skippedExistingOrCooldown++;
                    continue;
                }
            }

            if (bigBallsAttempts >= Math.max(0, maxBigBallsLookups)
                    || !registry.isConfigured(CricketProvider.BIGBALLS)
                    || !quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)
                    || isHealthDown(CricketProvider.BIGBALLS, now)) {
                continue;
            }

            bigBallsAttempts++;
            try {
                SyncOutcome<CricketScorecard> outcome = refreshScorecard(entity.getId());
                if (outcome.value() != null && outcome.value().availability() == CricketAvailability.AVAILABLE) {
                    recoveredAvailable++;
                    if (checkpointService != null) {
                        checkpointService.clearEndpointStatus(unavailKey);
                    }
                } else {
                    if (!quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)) {
                        // Budget was consumed while querying: stop without
                        // marking this or the remaining matches as permanently
                        // unavailable; the daily budget governs the next run.
                        break;
                    }
                    confirmedUnavailable++;
                    if (checkpointService != null) {
                        checkpointService.saveScheduleCheckpoint(unavailKey, 0,
                                now.plus(CONFIRMED_UNAVAILABLE_BACKOFF), now,
                                CricketDiscoveryCheckpointService.STATUS_UNAVAILABLE_UNSUPPORTED,
                                "Scorecard unavailable on Big Balls");
                    }
                }
            } catch (CricketQuotaExceededException budgetExhausted) {
                // Local daily budget exhausted mid-scan: stop querying rather
                // than treating every remaining match as permanently
                // unavailable. No checkpoint is written, so the budget guard
                // (not a false unavailability) governs the next attempt.
                break;
            } catch (RuntimeException ignored) {
                // An unexpected runtime failure (bad payload, parse error, NPE)
                // is neither a confirmed provider unavailability nor a quota
                // problem. Count it separately and keep scanning; never write a
                // permanent unsupported checkpoint off the back of it.
                unexpectedFailures++;
            }
        }
        return new ScorecardRecoveryReport(
                scanned, markedHighlightlyUnavailable, bigBallsAttempts, recoveredAvailable,
                confirmedUnavailable, unexpectedFailures, skippedExistingOrCooldown);
    }

    private boolean isHealthDown(CricketProvider provider, Instant now) {
        return healthService.findHealth(provider)
                .map(h -> "DOWN".equalsIgnoreCase(h.getStatus())
                        && h.getLastFailureAt() != null
                        && h.getLastFailureAt().plus(Duration.ofMinutes(2)).isAfter(now))
                .orElse(false);
    }

    public SyncOutcome<CricketMatchDetail> refreshMatchDetail(String id) {
        CricketMatchEntity entity = matchRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Cricket match not found: " + id));
        Instant fetchedAt = clock.instant();
        List<String> unavailable = new ArrayList<>();
        boolean stale = false;

        Optional<String> bigBallsId = resolveBigBallsProviderId(entity);
        if (bigBallsId.isPresent()) {
            if (registry.isConfigured(CricketProvider.BIGBALLS)) {
                try {
                    BigBallsCricketClient client = registry.bigBalls();
                    String providerId = bigBallsId.get();
                    boolean livePriority = effectiveEntityStatus(entity).isActivePlay();
                    CricketMatch beforeMatch = toModel(entity);
                    BigBallsMatchDto dto = providerCall("bb:match:" + providerId, MATCH_DETAIL_TTL,
                            CricketProvider.BIGBALLS, livePriority, () -> client.fetchMatch(providerId));
                    applyBigBallsMatch(entity, dto, true);
                    matchRepository.save(entity);
                    changePublisher.matchChanged(beforeMatch, toModel(entity), CricketProvider.BIGBALLS,
                            null, Instant.now());

                    BigBallsMatchStateResponseDto state = providerCall("bb:state:" + providerId, LIVE_STATE_TTL,
                            CricketProvider.BIGBALLS, livePriority, () -> client.fetchState(providerId));
                    Instant recordedAt = applyBigBallsState(entity, state, providerId);
                    matchRepository.save(entity);
                    changePublisher.matchChanged(beforeMatch, toModel(entity), CricketProvider.BIGBALLS,
                            recordedAt, Instant.now());
                    healthService.markSuccess(CricketProvider.BIGBALLS);
                    cacheService.invalidateMatchRelated(id);
                } catch (CricketProviderException e) {
                    healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
                    unavailable.add(CricketProvider.BIGBALLS.name());
                    stale = !liveStateRepository.findByMatchIdOrderByInningsIdAsc(id).isEmpty();
                }
            } else {
                unavailable.add(CricketProvider.BIGBALLS.name());
            }
        } else {
            boolean refreshed = highlightlyDetailRefresh(entity, unavailable);
            if (refreshed) {
                cacheService.invalidateMatchRelated(id);
            }
            stale = !refreshed
                    && !liveStateRepository.findByMatchIdOrderByInningsIdAsc(id).isEmpty()
                    && !unavailable.isEmpty();
        }

        List<CricketScoreState> liveState = CricketModelMapper.selectConsistentLiveState(
                liveStateRepository.findByMatchIdOrderByInningsIdAsc(id).stream()
                        .map(CricketModelMapper::toScoreState)
                        .toList(),
                toProvider(entity.getPrimaryProvider()));
        return new SyncOutcome<>(new CricketMatchDetail(toModel(entity), liveState), unavailable, stale, fetchedAt);
    }

    public SyncOutcome<CricketScorecard> refreshScorecard(String matchId) {
        Instant fetchedAt = clock.instant();
        List<String> unavailable = new ArrayList<>();
        CricketMatchEntity matchEntity = matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Cricket match not found: " + matchId));

        CricketMatchStatus matchStatus = effectiveEntityStatus(matchEntity);
        Optional<CricketScorecardEntity> existingStored = scorecardRepository.findById(matchId);
        Optional<String> providerId = resolveBigBallsProviderId(matchEntity);
        if (providerId.isEmpty()) {
            if (existingStored.isPresent()) {
                return new SyncOutcome<>(CricketModelMapper.toScorecard(existingStored.get(), objectMapper),
                        List.of(), true, fetchedAt);
            }
            CricketAvailability state = CricketModelMapper.isNotStartedMatch(matchStatus)
                    ? CricketAvailability.NOT_STARTED
                    : CricketAvailability.UNAVAILABLE_ON_PROVIDER;
            return new SyncOutcome<>(new CricketScorecard(matchId, state, List.of()), List.of(), false, fetchedAt);
        }
        if (CricketModelMapper.isNotStartedMatch(matchStatus)) {
            if (existingStored.isPresent() && hasValidInnings(existingStored.get())) {
                return new SyncOutcome<>(CricketModelMapper.toScorecard(existingStored.get(), objectMapper),
                        List.of(), false, fetchedAt);
            }
            return new SyncOutcome<>(new CricketScorecard(matchId, CricketAvailability.NOT_STARTED, List.of()),
                    List.of(), false, fetchedAt);
        }
        if (!registry.isConfigured(CricketProvider.BIGBALLS)) {
            unavailable.add(CricketProvider.BIGBALLS.name());
            if (existingStored.isPresent()) {
                return new SyncOutcome<>(CricketModelMapper.toScorecard(existingStored.get(), objectMapper),
                        unavailable, true, fetchedAt);
            }
            return new SyncOutcome<>(new CricketScorecard(matchId, CricketAvailability.FAILED, List.of()),
                    unavailable, false, fetchedAt);
        }

        try {
            BigBallsCricketClient client = registry.bigBalls();
            String pid = providerId.get();
            BigBallsScorecardResponseDto dto = providerCall("bb:scorecard:" + pid, SCORECARD_TTL,
                    CricketProvider.BIGBALLS, false, () -> client.fetchScorecard(pid));
            List<CricketInnings> innings = toInnings(dto.innings());
            boolean providerSaysAvailable = dto.meta() == null || !Boolean.FALSE.equals(dto.meta().available());
            CricketAvailability availability;
            if (providerSaysAvailable && !innings.isEmpty()) {
                availability = CricketAvailability.AVAILABLE;
            } else if (matchStatus.isActivePlay()) {
                availability = CricketAvailability.PENDING;
            } else {
                availability = CricketAvailability.UNAVAILABLE_ON_PROVIDER;
            }

            if (availability != CricketAvailability.AVAILABLE
                    && existingStored.isPresent() && hasValidInnings(existingStored.get())) {
                healthService.markSuccess(CricketProvider.BIGBALLS);
                return new SyncOutcome<>(CricketModelMapper.toScorecard(existingStored.get(), objectMapper),
                        List.of(), true, fetchedAt);
            }

            // Reconcile the incoming card against the stored card with
            // field-level, non-inventing preservation. An older provider
            // response is rejected; a demonstrably newer one is trusted; when
            // freshness cannot be established, stored populated fields are kept
            // wherever the incoming payload omits them.
            boolean storedValid = existingStored.isPresent() && hasValidInnings(existingStored.get());
            boolean preservedStored = false;
            if (availability == CricketAvailability.AVAILABLE && storedValid) {
                List<CricketInnings> storedInnings =
                        CricketModelMapper.toScorecard(existingStored.get(), objectMapper).innings();
                Instant providerUpdatedAt = dto.meta() == null ? null : parseInstant(dto.meta().updatedAt());
                ScorecardMerge merge = mergeScorecard(storedInnings, innings,
                        providerUpdatedAt, existingStored.get().getUpdatedAt());
                if (merge.stale()) {
                    healthService.markSuccess(CricketProvider.BIGBALLS);
                    return new SyncOutcome<>(CricketModelMapper.toScorecard(existingStored.get(), objectMapper),
                            List.of(), true, fetchedAt);
                }
                innings = merge.innings();
                preservedStored = merge.incomplete();
            }

            CricketScorecardEntity entity = existingStored.orElseGet(() -> {
                CricketScorecardEntity created = new CricketScorecardEntity();
                created.setMatchId(matchId);
                return created;
            });
            String previousInnings = entity.getInnings();
            String previousAvailability = entity.getAvailability();
            String incomingInnings = toJson(innings);
            boolean inningsChanged = !Objects.equals(previousInnings, incomingInnings);
            boolean availabilityChanged = !Objects.equals(previousAvailability, availability.toDbValue());
            boolean matchFlagChanged =
                    Boolean.TRUE.equals(matchEntity.getScorecardAvailable()) != (availability == CricketAvailability.AVAILABLE);
            CricketMatch beforeMatch = toModel(matchEntity);

            // Idempotent: only touch the scorecard row (and its updatedAt) when
            // content actually changed, so repeated refreshes of an unchanged
            // completed scorecard do not masquerade as fresh provider activity.
            if (inningsChanged || availabilityChanged) {
                entity.setAvailability(availability.toDbValue());
                entity.setInnings(incomingInnings);
                entity.setUpdatedAt(Instant.now());
                scorecardRepository.save(entity);
            }
            if ((availability == CricketAvailability.AVAILABLE && inningsChanged) || matchFlagChanged) {
                if (availability == CricketAvailability.AVAILABLE) {
                    matchEntity.setInnings(incomingInnings);
                }
                matchEntity.setScorecardAvailable(availability == CricketAvailability.AVAILABLE);
                matchEntity.setUpdatedAt(Instant.now());
                matchRepository.save(matchEntity);
            }

            Instant scorecardFetchedAt = Instant.now();
            if (inningsChanged || availabilityChanged) {
                changePublisher.scorecardChanged(toModel(matchEntity), CricketProvider.BIGBALLS, scorecardFetchedAt);
            }
            if (inningsChanged || availabilityChanged || matchFlagChanged) {
                changePublisher.matchChanged(beforeMatch, toModel(matchEntity), CricketProvider.BIGBALLS,
                        null, scorecardFetchedAt);
                cacheService.invalidateMatchRelated(matchId);
            }

            healthService.markSuccess(CricketProvider.BIGBALLS);
            return new SyncOutcome<>(CricketModelMapper.toScorecard(entity, objectMapper), List.of(),
                    preservedStored, fetchedAt);
        } catch (CricketQuotaExceededException budgetExhausted) {
            // A locally exhausted daily budget is neither an upstream failure
            // nor a permanent unavailability. Surface stored data honestly,
            // leave provider health untouched, and let the daily budget reset
            // govern the next attempt.
            unavailable.add(CricketProvider.BIGBALLS.name());
            if (existingStored.isPresent()) {
                return new SyncOutcome<>(CricketModelMapper.toScorecard(existingStored.get(), objectMapper),
                        unavailable, true, fetchedAt);
            }
            return new SyncOutcome<>(new CricketScorecard(matchId, CricketAvailability.PENDING, List.of()),
                    unavailable, false, fetchedAt);
        } catch (CricketProviderException e) {
            healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
            unavailable.add(CricketProvider.BIGBALLS.name());
            if (existingStored.isPresent()) {
                return new SyncOutcome<>(CricketModelMapper.toScorecard(existingStored.get(), objectMapper),
                        unavailable, true, fetchedAt);
            }
            return new SyncOutcome<>(new CricketScorecard(matchId, CricketAvailability.FAILED, List.of()),
                    unavailable, false, fetchedAt);
        }
    }

    public boolean refreshSeriesList(int limit) {
        int safeLimit = clamp(limit);
        if (!registry.isConfigured(CricketProvider.BIGBALLS)) {
            return false;
        }
        try {
            BigBallsCricketClient client = registry.bigBalls();
            List<BigBallsSeriesDto> dtos = providerCall("bb:series:" + safeLimit, SERIES_TTL,
                    CricketProvider.BIGBALLS, false, () -> client.fetchSeries(safeLimit));
            for (BigBallsSeriesDto dto : dtos) {
                saveSeries(dto);
            }
            cacheService.invalidatePrefix("read:series:");
            cacheService.invalidatePrefix("read:competitions:");
            healthService.markSuccess(CricketProvider.BIGBALLS);
            return true;
        } catch (CricketProviderException e) {
            healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
            return false;
        }
    }

    public SyncOutcome<CricketStanding> refreshStandings(String leagueId, int resolvedSeason) {
        Instant fetchedAt = clock.instant();
        List<String> unavailable = new ArrayList<>();
        if (registry.isConfigured(CricketProvider.HIGHLIGHTLY)) {
            if (isDatasetMarkedUnsupported(datasetStandingsCapability())) {
                unavailable.add(CricketProvider.HIGHLIGHTLY.name());
            } else {
                try {
                    HighlightlyCricketClient client = registry.highlightly();
                    List<HighlightlyStandingGroupDto> groups = providerCall(
                            "hl:standings:" + leagueId + ":" + resolvedSeason, STANDINGS_TTL,
                            CricketProvider.HIGHLIGHTLY, false,
                            () -> client.fetchStandings(leagueId, resolvedSeason));
                    List<TeamStanding> standings = toStandings(groups);

                    CricketStandingEntity entity = standingRepository.findByLeagueIdAndSeason(leagueId, resolvedSeason)
                            .orElseGet(() -> {
                                CricketStandingEntity created = new CricketStandingEntity();
                                created.setLeagueId(leagueId);
                                created.setSeason(resolvedSeason);
                                return created;
                            });
                    entity.setStandings(toJson(standings));
                    entity.setUpdatedAt(Instant.now());
                    standingRepository.save(entity);
                    cacheService.invalidatePrefix("read:standings:" + leagueId + ":");
                    clearDatasetStatus(datasetStandingsCapability());
                    healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
                    return new SyncOutcome<>(new CricketStanding(leagueId, resolvedSeason, standings),
                            List.of(), false, fetchedAt);
                } catch (CricketProviderException e) {
                    if (isUnsupportedStatus(e.getHttpStatus())) {
                        markDatasetUnsupported(datasetStandingsCapability(), e.getMessage());
                    } else {
                        healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
                    }
                    unavailable.add(CricketProvider.HIGHLIGHTLY.name());
                }
            }
        } else {
            unavailable.add(CricketProvider.HIGHLIGHTLY.name());
        }

        Optional<CricketStandingEntity> stored = standingRepository.findByLeagueIdAndSeason(leagueId, resolvedSeason);
        List<TeamStanding> standings = stored
                .map(entity -> parseJson(entity.getStandings(), new TypeReference<List<TeamStanding>>() { }))
                .orElse(List.of());
        return new SyncOutcome<>(new CricketStanding(leagueId, resolvedSeason, standings),
                unavailable, stored.isPresent(), fetchedAt);
    }

    public SyncOutcome<CricketPlayer> refreshPlayer(String playerId, CricketProvider requestedProvider) {
        Instant fetchedAt = clock.instant();
        List<String> unavailable = new ArrayList<>();
        CricketProvider provider = requestedProvider;
        if (provider == null) {
            provider = preferredPlayerProvider();
        }
        String resolvedProviderPlayerId = resolveProviderPlayerId(playerId, provider);
        try {
            CricketPlayer player;
            HighlightlyPlayerDto highlightlyDto = null;
            if (provider == CricketProvider.BIGBALLS) {
                BigBallsCricketClient client = registry.bigBalls();
                BigBallsPlayerDto dto = providerCall("bb:player:" + resolvedProviderPlayerId, PLAYER_TTL,
                        CricketProvider.BIGBALLS, false, () -> client.fetchPlayer(resolvedProviderPlayerId));
                player = toPlayer(dto);
            } else {
                HighlightlyCricketClient client = registry.highlightly();
                highlightlyDto = providerCall("hl:player:" + resolvedProviderPlayerId, PLAYER_TTL,
                        CricketProvider.HIGHLIGHTLY, false, () -> client.fetchPlayer(resolvedProviderPlayerId));
                player = toPlayer(highlightlyDto);
            }
            String canonicalId;
            if (provider == CricketProvider.HIGHLIGHTLY && playerIdentityService != null) {
                // The canonical identity service owns the merge rules: a provider
                // record is only linked to an existing player when a normalised
                // name and a second verified identifier agree.
                canonicalId = playerIdentityService.persist(CricketProvider.HIGHLIGHTLY,
                        CricketHighlightlyPlayerMapper.toIdentity(highlightlyDto),
                        player.profile(),
                        player.safeFormats());
            } else {
                canonicalId = savePlayer(player, provider, resolvedProviderPlayerId);
            }
            if (canonicalId != null && !canonicalId.isBlank() && !canonicalId.equals(player.id())) {
                player = new CricketPlayer(canonicalId, player.name(), player.team(), player.profile(),
                        player.summary(), player.provider(), player.coverage(),
                        player.safeFormats(), player.matchPerformance());
            }
            cacheService.invalidatePrefix("read:player:" + playerId);
            cacheService.invalidatePrefix("read:player:" + resolvedProviderPlayerId);
            if (canonicalId != null) {
                cacheService.invalidatePrefix("read:player:" + canonicalId);
            }
            clearDatasetStatus(datasetPlayerCapability(provider));
            healthService.markSuccess(provider);
            return new SyncOutcome<>(player, List.of(), false, fetchedAt);
        } catch (CricketProviderException e) {
            if (isUnsupportedStatus(e.getHttpStatus())) {
                markDatasetUnsupported(datasetPlayerCapability(provider), e.getMessage());
            } else {
                healthService.markFailure(provider, e.getMessage());
            }
            if (e.getHttpStatus() == 404) {
                throw new ResourceNotFoundException("Cricket player not found: " + playerId);
            }
            unavailable.add(provider.name());
            Optional<CricketPlayerEntity> stored = findStoredPlayer(playerId, provider);
            if (stored.isPresent()) {
                return new SyncOutcome<>(CricketModelMapper.toModel(stored.get(), objectMapper),
                        unavailable, true, fetchedAt);
            }
            throw e;
        }
    }

    // ------------------------------------------------------------------
    // Internal sync pipelines
    // ------------------------------------------------------------------

    private LiveSyncResult syncLive(int safeLimit, List<String> unavailable, RefreshSignals signals) {
        Set<String> internalIds = new LinkedHashSet<>();
        boolean snapshotAvailable = false;
        int detailLookups = 0;

        if (registry.isConfigured(CricketProvider.BIGBALLS)) {
            try {
                BigBallsCricketClient client = registry.bigBalls();
                BigBallsScoresResponseDto scores = providerCall("bb:live:" + safeLimit, LIVE_TTL,
                        CricketProvider.BIGBALLS, true, () -> client.fetchLiveScores(safeLimit));
                for (BigBallsLiveScoreDto item : scores.live()) {
                    String internalId = mappingService.findInternalId(CricketProvider.BIGBALLS, item.matchId())
                            .orElse(null);
                    if (internalId == null) {
                        if (detailLookups >= liveDetailLookupLimit) {
                            continue;
                        }
                        detailLookups++;
                        try {
                            BigBallsMatchDto dto = providerCall("bb:match:" + item.matchId(), MATCH_LIST_TTL,
                                    CricketProvider.BIGBALLS, true, () -> client.fetchMatch(item.matchId()));
                            internalId = upsertBigBallsMatch(dto);
                        } catch (CricketProviderException e) {
                            signals.observe(e);
                            continue;
                        }
                    }
                    updateScoreFromBulk(internalId, item, CricketMatchStatus.LIVE);
                    internalIds.add(internalId);
                }
                for (BigBallsLiveScoreDto item : scores.finished()) {
                    if (item.matchId() == null) {
                        continue;
                    }
                    mappingService.findInternalId(CricketProvider.BIGBALLS, item.matchId())
                            .ifPresent(internalId -> updateScoreFromBulk(internalId, item, CricketMatchStatus.COMPLETED));
                }
                snapshotAvailable = true;
                healthService.markSuccess(CricketProvider.BIGBALLS);
            } catch (CricketProviderException e) {
                signals.observe(e);
                healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
                unavailable.add(CricketProvider.BIGBALLS.name());
            }
        } else {
            unavailable.add(CricketProvider.BIGBALLS.name());
        }

        if (internalIds.isEmpty() && registry.isConfigured(CricketProvider.HIGHLIGHTLY)) {
            try {
                HighlightlyCricketClient client = registry.highlightly();
                String today = OffsetDateTime.now(ZoneOffset.UTC).toLocalDate().toString();
                List<HighlightlyMatchDto> dtos = providerCall("hl:matches:" + today + ":" + safeLimit, LIVE_TTL,
                        CricketProvider.HIGHLIGHTLY, true, () -> client.fetchMatches(today, safeLimit, 0));
                for (HighlightlyMatchDto dto : dtos) {
                    if (isLive(dto)) {
                        internalIds.add(upsertHighlightlyMatch(dto));
                    }
                }
                snapshotAvailable = true;
                healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
            } catch (CricketProviderException e) {
                signals.observe(e);
                healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
                if (!unavailable.contains(CricketProvider.HIGHLIGHTLY.name())) {
                    unavailable.add(CricketProvider.HIGHLIGHTLY.name());
                }
            }
        }
        return new LiveSyncResult(internalIds, snapshotAvailable);
    }

    private boolean syncScheduled(int limit, List<String> unavailable, RefreshSignals signals) {
        boolean fresh = false;
        if (!registry.isConfigured(CricketProvider.BIGBALLS)) {
            unavailable.add(CricketProvider.BIGBALLS.name());
        } else {
            try {
                BigBallsCricketClient client = registry.bigBalls();
                List<BigBallsMatchDto> dtos = providerCall("bb:matches:" + limit, MATCH_LIST_TTL,
                        CricketProvider.BIGBALLS, false, () -> client.fetchMatches(limit));
                for (BigBallsMatchDto dto : dtos) {
                    upsertBigBallsMatch(dto);
                }
                fresh = true;
                healthService.markSuccess(CricketProvider.BIGBALLS);
            } catch (CricketProviderException e) {
                signals.observe(e);
                healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
                unavailable.add(CricketProvider.BIGBALLS.name());
            }
        }

        if (unavailable.contains(CricketProvider.BIGBALLS.name())
                && registry.isConfigured(CricketProvider.HIGHLIGHTLY)) {
            try {
                HighlightlyCricketClient client = registry.highlightly();
                String today = OffsetDateTime.now(ZoneOffset.UTC).toLocalDate().toString();
                List<HighlightlyMatchDto> dtos = providerCall("hl:matches:scheduled:" + today,
                        MATCH_LIST_TTL, CricketProvider.HIGHLIGHTLY, false,
                        () -> client.fetchMatches(today, MAX_LIMIT, 0));
                for (HighlightlyMatchDto dto : dtos) {
                    upsertHighlightlyMatch(dto);
                }
                fresh = true;
                healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
            } catch (CricketProviderException e) {
                signals.observe(e);
                healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
                if (!unavailable.contains(CricketProvider.HIGHLIGHTLY.name())) {
                    unavailable.add(CricketProvider.HIGHLIGHTLY.name());
                }
            }
        }
        return fresh;
    }

    private boolean syncBigBallsUpcomingWindow(List<String> dates, int limit,
                                               List<String> unavailable, RefreshSignals signals) {
        try {
            BigBallsCricketClient client = registry.bigBalls();
            Set<String> seenIds = new LinkedHashSet<>();
            for (String date : dates) {
                if (!quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)) {
                    break;
                }
                List<BigBallsMatchDto> dtos = providerCall("bb:matches:date:" + date + ":" + limit,
                        MATCH_LIST_TTL, CricketProvider.BIGBALLS, false,
                        "bigballs_upcoming_date:" + date,
                        () -> client.fetchMatchesByDate(date, limit));
                for (BigBallsMatchDto dto : dtos) {
                    if (dto.id() != null && seenIds.add(dto.id())) {
                        upsertBigBallsMatch(dto);
                    }
                }
            }
            healthService.markSuccess(CricketProvider.BIGBALLS);
            return true;
        } catch (CricketProviderException e) {
            signals.observe(e);
            healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
            unavailable.add(CricketProvider.BIGBALLS.name());
            return false;
        }
    }

    private boolean syncHighlightlyDateWindow(List<String> dates, int limit, String reasonPrefix,
                                              List<String> unavailable, RefreshSignals signals) {
        try {
            HighlightlyCricketClient client = registry.highlightly();
            Set<String> seenIds = new LinkedHashSet<>();
            int pageLimit = Math.max(1, Math.min(limit, MAX_LIMIT));
            for (String date : dates) {
                int offset = 0;
                for (int page = 0; page < MAX_HIGHLIGHTLY_PAGES_PER_DATE; page++) {
                    if (!quotaGuard.hasNormalBudget(CricketProvider.HIGHLIGHTLY)) {
                        break;
                    }
                    int pageOffset = offset;
                    List<HighlightlyMatchDto> dtos = providerCall(
                            "hl:matches:" + date + ":" + pageLimit + ":" + pageOffset,
                            MATCH_LIST_TTL, CricketProvider.HIGHLIGHTLY, false,
                            reasonPrefix + ":highlightly_date=" + date + ":offset=" + pageOffset,
                            () -> client.fetchMatches(date, pageLimit, pageOffset));
                    for (HighlightlyMatchDto dto : dtos) {
                        if (dto.id() != null && seenIds.add(dto.id())) {
                            upsertHighlightlyMatch(dto);
                        }
                    }
                    if (dtos.size() < pageLimit) {
                        break;
                    }
                    offset += pageLimit;
                }
            }
            healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
            return true;
        } catch (CricketProviderException e) {
            signals.observe(e);
            healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
            if (!unavailable.contains(CricketProvider.HIGHLIGHTLY.name())) {
                unavailable.add(CricketProvider.HIGHLIGHTLY.name());
            }
            return false;
        }
    }

    private boolean syncBigBallsCompletedWindow(int limit, List<String> unavailable, RefreshSignals signals) {
        try {
            BigBallsCricketClient client = registry.bigBalls();
            BigBallsScoresResponseDto scores = providerCall("bb:finished:" + limit, COMPLETED_TTL,
                    CricketProvider.BIGBALLS, false, "completed_discovery_bulk",
                    () -> client.fetchFinishedScores(limit));
            int detailLookups = 0;
            int scorecardEnrichments = 0;
            List<String> enrichCandidates = new ArrayList<>();
            for (BigBallsLiveScoreDto item : scores.finished()) {
                String internalId = mappingService.findInternalId(CricketProvider.BIGBALLS, item.matchId())
                        .orElse(null);
                if (internalId == null) {
                    if (detailLookups >= liveDetailLookupLimit || !quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)) {
                        continue;
                    }
                    detailLookups++;
                    try {
                        BigBallsMatchDto dto = providerCall("bb:match:" + item.matchId(), COMPLETED_TTL,
                                CricketProvider.BIGBALLS, false, "completed_discovery_detail",
                                () -> client.fetchMatch(item.matchId()));
                        internalId = upsertBigBallsMatch(dto);
                    } catch (CricketProviderException e) {
                        signals.observe(e);
                        continue;
                    }
                }
                updateScoreFromBulk(internalId, item, CricketMatchStatus.COMPLETED);
                enrichCandidates.add(internalId);
            }
            for (String candidateId : enrichCandidates) {
                if (scorecardEnrichments >= MAX_COMPLETED_SCORECARD_ENRICHMENTS
                        || !quotaGuard.hasNormalBudget(CricketProvider.BIGBALLS)) {
                    break;
                }
                Optional<CricketScorecardEntity> existingCard = scorecardRepository.findById(candidateId);
                if (existingCard.isEmpty() || !hasValidInnings(existingCard.get())) {
                    scorecardEnrichments++;
                    try {
                        refreshScorecard(candidateId);
                    } catch (RuntimeException ignored) {
                        // Selective enrichment failure must not fail completed fixture discovery
                    }
                }
            }
            healthService.markSuccess(CricketProvider.BIGBALLS);
            return true;
        } catch (CricketProviderException e) {
            signals.observe(e);
            healthService.markFailure(CricketProvider.BIGBALLS, e.getMessage());
            unavailable.add(CricketProvider.BIGBALLS.name());
            return false;
        }
    }

    static List<String> prioritizedUpcomingDates(LocalDate istToday, int windowCursor) {
        int cursor = Math.max(0, windowCursor);
        Set<String> ordered = new LinkedHashSet<>();
        ordered.add(istToday.toString());
        ordered.add(istToday.plusDays(1).toString());
        ordered.add(istToday.minusDays(1).toString());
        int nearOffset = 2 + (cursor % 6);
        ordered.add(istToday.plusDays(nearOffset).toString());
        if (cursor % 2 == 1) {
            int farOffset = 8 + ((cursor / 2) % 7);
            ordered.add(istToday.plusDays(farOffset).toString());
        }
        return List.copyOf(ordered);
    }

    private List<String> selectDiscoverySeries(List<BigBallsSeriesDto> catalogued, int seriesCursor) {
        List<String> pool = new ArrayList<>();
        if (catalogued != null) {
            for (BigBallsSeriesDto dto : catalogued) {
                if (dto.name() != null && !dto.name().isBlank() && isPrioritySeriesCandidate(dto.name())) {
                    pool.add(dto.name().trim());
                }
            }
        }
        for (String fallback : PRIORITY_DISCOVERY_SERIES) {
            if (!pool.contains(fallback)) {
                pool.add(fallback);
            }
        }
        if (pool.isEmpty()) {
            return List.of();
        }
        int start = Math.max(0, seriesCursor) % pool.size();
        List<String> selected = new ArrayList<>();
        selected.add(pool.get(start));
        if (pool.size() > 1) {
            selected.add(pool.get((start + 1) % pool.size()));
        }
        return selected;
    }

    private static boolean isPrioritySeriesCandidate(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("india") || lower.contains("ipl") || lower.contains("wpl")
                || lower.contains("ranji") || lower.contains("vijay hazare")
                || lower.contains("syed mushtaq") || lower.contains("odi")
                || lower.contains("t20") || lower.contains("test")
                || lower.contains("world cup") || lower.contains("asia cup");
    }

    private String upsertBigBallsMatch(BigBallsMatchDto dto) {
        ResolvedIdentity resolved = buildBigBallsIdentity(dto);
        CricketProviderMappingService.ResolutionPlan plan =
                mappingService.planResolution(CricketProvider.BIGBALLS, dto.id(), resolved.identity());
        String internalId = plan != null
                ? plan.internalId()
                : mappingService.resolveInternalId(CricketProvider.BIGBALLS, dto.id(), resolved.identity());
        Optional<CricketMatchEntity> existing = matchRepository.findById(internalId);
        // Defense-in-depth: never insert a second row if another match already owns (BIGBALLS, dto.id()).
        if (existing.isEmpty() && dto.id() != null && !dto.id().isBlank()) {
            Optional<CricketMatchEntity> owner = matchRepository.findByProviderAndProviderId(
                    CricketProvider.BIGBALLS.name(), dto.id());
            if (owner.isPresent()) {
                String canonicalOwnerId = mappingService.resolveCanonicalMatchId(owner.get())
                        .orElse(owner.get().getId());
                Optional<CricketMatchEntity> canonicalEntity = matchRepository.findById(canonicalOwnerId);
                if (canonicalEntity.isPresent()) {
                    internalId = canonicalOwnerId;
                    existing = canonicalEntity;
                }
            }
        }
        String resolvedInternalId = internalId;
        CricketMatchEntity entity = existing.orElseGet(() -> {
            CricketMatchEntity created = new CricketMatchEntity();
            created.setId(resolvedInternalId);
            created.setCreatedAt(Instant.now());
            return created;
        });
        CricketMatch before = existing.map(this::toModel).orElse(null);
        applyBigBallsMatch(entity, dto, true, resolved);
        matchRepository.save(entity);
        matchRepository.flush();
        if (plan != null && plan.needsMappingSave()) {
            mappingService.recordMapping(CricketProvider.BIGBALLS, dto.id(), resolvedInternalId,
                    resolved.identity(), plan.confidence(), plan.evidence());
        }
        cacheService.invalidateMatchRelated(resolvedInternalId);
        changePublisher.matchChanged(before, toModel(entity), CricketProvider.BIGBALLS, null, Instant.now());
        return resolvedInternalId;
    }

    private void applyBigBallsMatch(CricketMatchEntity entity, BigBallsMatchDto dto, boolean includeScore) {
        applyBigBallsMatch(entity, dto, includeScore, buildBigBallsIdentity(dto));
    }

    private void applyBigBallsMatch(CricketMatchEntity entity, BigBallsMatchDto dto,
                                    boolean includeScore, ResolvedIdentity resolved) {
        Instant now = clock.instant();
        CricketProvider previousProvider = toProvider(entity.getProvider());
        CricketMatchStatus existingStatus = effectiveEntityStatus(entity);
        BigBallsMergeContext mergeContext = resolveBigBallsMergeContext(entity, dto.id());
        boolean preserveCanonical = mergeContext.preserveCanonical();

        if (!preserveCanonical) {
            entity.setProvider(CricketProvider.BIGBALLS.name());
            entity.setProviderId(dto.id());
        }
        if (entity.getPrimaryProvider() == null || entity.getPrimaryProvider().isBlank()
                || (!mergeContext.highlightlyCanonical() && !mergeContext.providerIdentityOwnedElsewhere())) {
            entity.setPrimaryProvider(CricketProvider.BIGBALLS.name());
        }

        if ((dto.home() != null || dto.away() != null)
                && (!preserveCanonical || entity.getTeams() == null || entity.getTeams().isBlank())) {
            entity.setTeams(toJson(teamRefs(dto.home(), dto.away())));
        }
        String headline = headline(dto.home(), dto.away());
        if (headline != null && (!preserveCanonical || entity.getHeadline() == null || entity.getHeadline().isBlank())) {
            entity.setHeadline(headline);
        }
        if (dto.league() != null && !dto.league().isBlank()) {
            boolean existingRealSeries = entity.getSeries() != null && !entity.getSeries().isBlank()
                    && !CricketProviderMappingService.isGenericFormatBucket(CricketIdentityUtils.normalize(entity.getSeries()));
            boolean incomingGenericSeries = CricketProviderMappingService.isGenericFormatBucket(
                    CricketIdentityUtils.normalize(dto.league()));
            if ((!preserveCanonical || !existingRealSeries) && (!existingRealSeries || !incomingGenericSeries)) {
                entity.setSeries(dto.league());
            }
            linkSeriesIdIfKnown(entity, CricketProvider.BIGBALLS, null, entity.getSeries());
        }
        if (dto.venue() != null && !dto.venue().isBlank()
                && (!preserveCanonical || entity.getVenue() == null || entity.getVenue().isBlank())) {
            entity.setVenue(dto.venue());
        }
        CricketMatchFormat.NormalizedFormat formatResult = toNormalizedFormat(dto.format(), dto.league());
        if (!preserveCanonical || entity.getRawFormat() == null || entity.getRawFormat().isBlank()) {
            entity.setRawFormat(preserveNonBlank(dto.format(), entity.getRawFormat(), 64));
        }
        if (formatResult.format() != null && formatResult.format() != CricketMatchFormat.UNKNOWN) {
            boolean existingConcreteFormat = entity.getFormat() != null && !entity.getFormat().isBlank()
                    && !"UNKNOWN".equalsIgnoreCase(entity.getFormat());
            boolean incomingGenericT20I = formatResult.format() == CricketMatchFormat.T20I
                    && CricketProviderMappingService.isGenericFormatBucket(CricketIdentityUtils.normalize(dto.league()))
                    && existingConcreteFormat;
            if (!preserveCanonical && !incomingGenericT20I) {
                entity.setFormat(formatResult.format().name());
            } else if (!existingConcreteFormat) {
                entity.setFormat(formatResult.format().name());
            }
        }
        applyResolvedTeamIdentity(entity, resolved, !preserveCanonical);
        OffsetDateTime scheduledAt = parseOffsetDateTime(dto.kickoffUtc());
        if (scheduledAt != null && (!preserveCanonical || entity.getScheduledAt() == null)) {
            entity.setScheduledAt(scheduledAt);
        }
        CricketScore existingScore = parseScore(entity.getScore());
        // Evaluate the incoming provider status independently of terminal protection.
        // resolveIncoming() echoes the protected existing terminal status, so it cannot
        // distinguish a genuinely terminal update from a stale non-terminal one.
        CricketMatchStatus incomingParsedStatus =
                CricketStatusNormalizer.parseRaw(dto.status(), null, null);
        CricketStatusNormalizer.NormalizedStatus normalized = CricketStatusNormalizer.resolveIncoming(
                dto.status(),
                null,
                existingScore == null ? null : existingScore.result(),
                entity.getScheduledAt(),
                existingStatus);
        boolean statusAllowed = shouldApplyProviderStatus(entity, CricketProvider.BIGBALLS, null,
                normalized.status(), existingStatus);
        if (statusAllowed && (!preserveCanonical || !existingStatus.isTerminal() || normalized.status().isTerminal())) {
            if (!preserveCanonical || entity.getRawStatus() == null || entity.getRawStatus().isBlank()
                    || !existingStatus.isTerminal()) {
                entity.setRawStatus(preserveNonBlank(dto.status(), entity.getRawStatus(), 64));
            }
            entity.setStatus(normalized.status().toDbStatus());
            entity.setMatchPhase(normalized.phase().name());
            if (incomingParsedStatus != null
                    && (!existingStatus.isTerminal() || incomingParsedStatus.isTerminal())) {
                recordStatusObservation(entity, CricketProvider.BIGBALLS, null);
            }
        }
        boolean staleSecondaryScoreOnTerminal = preserveCanonical
                && existingStatus.isTerminal()
                && (incomingParsedStatus == null || !incomingParsedStatus.isTerminal());
        if (includeScore && dto.score() != null && !staleSecondaryScoreOnTerminal) {
            CricketScore incomingScore = fromScore(dto.score());
            if (preserveCanonical && existingStatus.isTerminal() && existingScore != null && incomingScore != null) {
                incomingScore = preserveCompletedScoreMetadata(existingScore, incomingScore);
            }
            applyAuthoritativeScore(entity, incomingScore, CricketProvider.BIGBALLS, now,
                    previousProvider);
        }
        if (dto.round() != null && !dto.round().isBlank()
                && (!preserveCanonical || entity.getRound() == null || entity.getRound().isBlank())) {
            String round = dto.round().trim();
            entity.setRound(round.length() > 128 ? round.substring(0, 128) : round);
        }
        if (dto.linescore() != null
                && (!preserveCanonical || entity.getLinescore() == null || entity.getLinescore().isBlank())) {
            entity.setLinescore(toJson(new CricketLinescore(dto.linescore().home(), dto.linescore().away())));
        }
        entity.setUpdatedAt(now);
    }

    private BigBallsMergeContext resolveBigBallsMergeContext(CricketMatchEntity entity, String incomingProviderId) {
        boolean sameProviderAlias = CricketProvider.BIGBALLS.name().equalsIgnoreCase(entity.getProvider())
                && entity.getProviderId() != null && !entity.getProviderId().isBlank()
                && !java.util.Objects.equals(entity.getProviderId(), incomingProviderId);
        boolean alreadySameBigBallsIdentity = CricketProvider.BIGBALLS.name().equalsIgnoreCase(entity.getProvider())
                && java.util.Objects.equals(entity.getProviderId(), incomingProviderId);
        // A row that already owns the incoming (BIGBALLS, providerId) identity is a genuine
        // Big Balls row whose provider column is authoritative; it must never be treated as a
        // Highlightly canonical merely because a stale primary_provider value remains.
        boolean highlightlyCanonical = !alreadySameBigBallsIdentity
                && (CricketProvider.HIGHLIGHTLY.name().equalsIgnoreCase(entity.getProvider())
                    || CricketProvider.HIGHLIGHTLY.name().equalsIgnoreCase(entity.getPrimaryProvider()));
        boolean providerIdentityOwnedElsewhere = !sameProviderAlias
                && !highlightlyCanonical
                && !alreadySameBigBallsIdentity
                && incomingProviderId != null && !incomingProviderId.isBlank()
                && matchRepository.findByProviderAndProviderId(CricketProvider.BIGBALLS.name(), incomingProviderId)
                        .map(other -> !java.util.Objects.equals(other.getId(), entity.getId()))
                        .orElse(false);
        return new BigBallsMergeContext(sameProviderAlias, highlightlyCanonical, providerIdentityOwnedElsewhere);
    }

    private static CricketScore preserveCompletedScoreMetadata(CricketScore existing, CricketScore incoming) {
        boolean sameTotals = java.util.Objects.equals(existing.total(), incoming.total())
                || (existing.homeScore() != null && existing.awayScore() != null
                    && incoming.homeScore() != null && incoming.awayScore() != null
                    && ((existing.homeScore().equals(incoming.homeScore()) && existing.awayScore().equals(incoming.awayScore()))
                        || (existing.homeScore().equals(incoming.awayScore()) && existing.awayScore().equals(incoming.homeScore()))));
        if (sameTotals && (existing.result() != null || existing.wickets() != null || existing.overs() != null)) {
            return existing;
        }
        return CricketScoreValidator.sanitize(new CricketScore(
                incoming.overs() != null ? incoming.overs() : existing.overs(),
                incoming.total() != null ? incoming.total() : existing.total(),
                incoming.wickets() != null ? incoming.wickets() : existing.wickets(),
                incoming.result() != null && !incoming.result().isBlank() ? incoming.result() : existing.result(),
                incoming.homeScore(),
                incoming.awayScore()));
    }

    /**
     * Merges an incoming score without letting missing/unknown fields erase
     * already-known values from an earlier snapshot.
     */
    private static CricketScore mergeIncompleteScore(CricketScore existing, CricketScore incoming) {
        if (existing == null) {
            return CricketScoreValidator.sanitize(incoming);
        }
        if (incoming == null) {
            return CricketScoreValidator.sanitize(existing);
        }
        return CricketScoreValidator.sanitize(new CricketScore(
                incoming.overs() != null ? incoming.overs() : existing.overs(),
                incoming.total() != null ? incoming.total() : existing.total(),
                incoming.wickets() != null ? incoming.wickets() : existing.wickets(),
                incoming.result() != null && !incoming.result().isBlank() ? incoming.result() : existing.result(),
                incoming.homeScore() != null ? incoming.homeScore() : existing.homeScore(),
                incoming.awayScore() != null ? incoming.awayScore() : existing.awayScore()));
    }

    /**
     * Fills only unknown fields from an incoming snapshot while keeping every
     * already-known historical field untouched. Used once a match is terminal.
     */
    private static CricketScore mergeMissingScore(CricketScore existing, CricketScore incoming) {
        if (existing == null) {
            return CricketScoreValidator.sanitize(incoming);
        }
        if (incoming == null) {
            return CricketScoreValidator.sanitize(existing);
        }
        return CricketScoreValidator.sanitize(new CricketScore(
                existing.overs() != null ? existing.overs() : incoming.overs(),
                existing.total() != null ? existing.total() : incoming.total(),
                existing.wickets() != null ? existing.wickets() : incoming.wickets(),
                existing.result() != null && !existing.result().isBlank() ? existing.result() : incoming.result(),
                existing.homeScore() != null ? existing.homeScore() : incoming.homeScore(),
                existing.awayScore() != null ? existing.awayScore() : incoming.awayScore()));
    }

    private record BigBallsMergeContext(
            boolean sameProviderAlias,
            boolean highlightlyCanonical,
            boolean providerIdentityOwnedElsewhere) {
        boolean preserveCanonical() {
            return sameProviderAlias || highlightlyCanonical || providerIdentityOwnedElsewhere;
        }
    }

    private Instant applyBigBallsState(CricketMatchEntity entity, BigBallsMatchStateResponseDto response,
                                       String providerId) {
        if (response == null || response.state() == null) {
            return null;
        }
        BigBallsStateDto state = response.state();
        Instant now = clock.instant();
        Instant recordedAt = parseInstant(state.recordedAt());
        // observedAt is the provider observation time only; a missing recorded_at
        // is never replaced by the Earthpulse fetch time.
        Instant observedAt = recordedAt;
        Integer runs = state.runsScored();
        Integer wickets = state.wicketsFallen();
        String overs = formatDecimal(state.oversBowled());
        Integer target = state.target();
        Integer dlsTarget = state.dlsTarget();
        String resultMethod = state.resultMethod() == null || state.resultMethod().isBlank()
                ? null : state.resultMethod().trim();
        String battingTeam = state.battingTeam() == null || state.battingTeam().name() == null
                || state.battingTeam().name().isBlank() ? null : state.battingTeam().name().trim();
        Integer inningsNumber = state.inningsNumber();
        String runRate = formatDecimal(state.currentRunRate());
        String requiredRunRate = formatDecimal(state.requiredRunRate());
        boolean hasScoreEvidence = runs != null || wickets != null || overs != null;
        boolean hasTelemetry = hasScoreEvidence || runRate != null || target != null || requiredRunRate != null
                || dlsTarget != null || resultMethod != null || battingTeam != null;

        String inningsId = state.inningsNumber() == null ? "current" : String.valueOf(state.inningsNumber());
        Optional<CricketLiveStateEntity> existingLive = liveStateRepository
                .findById(new CricketLiveStateEntity.PK(entity.getId(), inningsId));
        boolean sameProvider = false;
        CricketMatchStatus stateExistingStatus = effectiveEntityStatus(entity);
        String metaStatus = response.meta() == null ? null : response.meta().matchStatus();
        CricketScore stateExistingScore = parseScore(entity.getScore());
        String existingResultText = stateExistingScore == null ? null : stateExistingScore.result();
        CricketMatchStatus stateIncomingParsed = CricketStatusNormalizer.parseRaw(
                metaStatus, state.resultMethod(), null);
        CricketStatusNormalizer.NormalizedStatus stateNormalized = CricketStatusNormalizer.resolveIncoming(
                metaStatus,
                state.resultMethod(),
                existingResultText,
                entity.getScheduledAt(),
                stateExistingStatus);
        boolean stateStatusAllowed = shouldApplyProviderStatus(entity, CricketProvider.BIGBALLS, observedAt,
                stateNormalized.status(), stateExistingStatus);
        // A stale status observation that agrees with the current status may still
        // carry newer score/telemetry evidence; a stale payload that disagrees may not.
        boolean stateEvidenceAllowed = stateStatusAllowed
                || stateNormalized.status() == stateExistingStatus;
        if (existingLive.isPresent()) {
            CricketLiveStateEntity existing = existingLive.get();
            sameProvider = CricketProvider.BIGBALLS.name().equalsIgnoreCase(existing.getProvider());
            Instant existingRecorded = existing.getProviderRecordedAt();
            // Never let an older or untimestamped provider snapshot overwrite a newer
            // canonical snapshot from the same provider.
            if (sameProvider && existingRecorded != null
                    && (recordedAt == null || recordedAt.isBefore(existingRecorded))) {
                return existingRecorded;
            }
            if (existing.getFetchedAt() != null && existing.getFetchedAt().isAfter(now)) {
                return existingRecorded;
            }
            // Big Balls is authoritative, but a payload with no score evidence must not
            // replace an existing secondary-provider row.
            if (!sameProvider && !hasScoreEvidence) {
                return existingRecorded;
            }
        }

        if (!stateEvidenceAllowed) {
            return existingLive.map(CricketLiveStateEntity::getProviderRecordedAt)
                    .orElse(entity.getStatusObservedAt());
        }
        CricketMatchStatus existingStatus = effectiveEntityStatus(entity);
        if (hasScoreEvidence) {
            CricketScore existing = parseScore(entity.getScore());
            Integer home = existing == null ? null : existing.homeScore();
            Integer away = existing == null ? null : existing.awayScore();
            Integer liveRuns = sameProvider && existingLive.isPresent() ? existingLive.get().getRuns() : null;
            Integer liveWickets = sameProvider && existingLive.isPresent() ? existingLive.get().getWickets() : null;
            String liveOvers = sameProvider && existingLive.isPresent() ? existingLive.get().getOvers() : null;
            Integer total = runs != null
                    ? maxNullable(runs, maxNullable(home, away))
                    : maxNullable(liveRuns, existing == null ? null : existing.total());
            String mergedOvers = overs != null ? overs
                    : liveOvers != null ? liveOvers
                    : (existing == null ? null : existing.overs());
            Integer mergedWickets = wickets != null ? wickets
                    : liveWickets != null ? liveWickets
                    : (existing == null ? null : existing.wickets());
            String resultText = (state.resultMethod() != null && !state.resultMethod().isBlank())
                    ? state.resultMethod()
                    : (existing == null ? null : existing.result());
            CricketScore incomingScore = CricketScoreValidator.sanitize(
                    new CricketScore(mergedOvers, total, mergedWickets, resultText, home, away));
            // Terminal scores are historical evidence: a stale or incomplete state
            // snapshot may fill unknown fields but must never rewrite known totals.
            if (incomingScore != null) {
                entity.setScore(toJson(existingStatus != null && existingStatus.isTerminal() && existing != null
                        ? mergeMissingScore(existing, incomingScore) : incomingScore));
            }
        }

        CricketStatusNormalizer.NormalizedStatus normalized = stateNormalized;
        if (stateStatusAllowed) {
            entity.setRawStatus(preserveNonBlank(metaStatus, entity.getRawStatus(), 64));
            entity.setStatus(normalized.status().toDbStatus());
            entity.setMatchPhase(normalized.phase().name());
            if (stateIncomingParsed != null
                    && (!existingStatus.isTerminal() || stateIncomingParsed.isTerminal())) {
                recordStatusObservation(entity, CricketProvider.BIGBALLS, observedAt);
            }
        }
        entity.setUpdatedAt(now);

        if (hasTelemetry) {
            CricketLiveStateEntity live = existingLive.orElseGet(() -> {
                CricketLiveStateEntity created = new CricketLiveStateEntity();
                created.setMatchId(entity.getId());
                created.setInningsId(inningsId);
                return created;
            });
            if (sameProvider) {
                // Merge evidence-backed fields only: an incomplete payload never wipes
                // known values, and missing wickets remain NULL rather than becoming 0.
                live.setRuns(runs != null ? runs : live.getRuns());
                live.setWickets(wickets != null ? wickets : live.getWickets());
                live.setOvers(overs != null ? overs : live.getOvers());
                live.setRunRate(runRate != null ? runRate : live.getRunRate());
                live.setTarget(target != null ? target : live.getTarget());
                live.setRequiredRunRate(requiredRunRate != null ? requiredRunRate : live.getRequiredRunRate());
                live.setBattingTeam(battingTeam != null ? battingTeam : live.getBattingTeam());
                live.setDlsTarget(dlsTarget != null ? dlsTarget : live.getDlsTarget());
                live.setResultMethod(resultMethod != null ? resultMethod : live.getResultMethod());
                live.setInningsNumber(inningsNumber != null ? inningsNumber : live.getInningsNumber());
            } else {
                // Never mix secondary-provider telemetry into a canonical Big Balls row.
                live.setRuns(runs);
                live.setWickets(wickets);
                live.setOvers(overs);
                live.setRunRate(runRate);
                live.setTarget(target);
                live.setRequiredRunRate(requiredRunRate);
                live.setBattingTeam(battingTeam);
                live.setDlsTarget(dlsTarget);
                live.setResultMethod(resultMethod);
                live.setInningsNumber(inningsNumber);
            }
            live.setMatchStatus(normalized.status().name());
            live.setProvider(CricketProvider.BIGBALLS.name());
            live.setProviderRecordedAt(recordedAt);
            live.setFetchedAt(now);
            live.setUpdatedAt(now);
            live.setDataAvailability(CricketAvailability.AVAILABLE.toDbValue());
            live.setMatchPhase(entity.getMatchPhase());
            liveStateRepository.save(live);
        }
        return recordedAt;
    }

    private boolean highlightlyDetailRefresh(CricketMatchEntity entity, List<String> unavailable) {
        Optional<String> highlightlyId = mappingService.findProviderId(CricketProvider.HIGHLIGHTLY, entity.getId());
        if (highlightlyId.isEmpty()) {
            return true;
        }
        if (!registry.isConfigured(CricketProvider.HIGHLIGHTLY)) {
            unavailable.add(CricketProvider.HIGHLIGHTLY.name());
            return false;
        }
        try {
            HighlightlyCricketClient client = registry.highlightly();
            String providerId = highlightlyId.get();
            CricketMatch before = toModel(entity);
            boolean activePriority = effectiveEntityStatus(entity).isActivePlay();
            HighlightlyMatchDto dto = providerCall("hl:match:" + providerId, MATCH_DETAIL_TTL,
                    CricketProvider.HIGHLIGHTLY, activePriority,
                    () -> client.fetchMatch(providerId));
            HighlightlyApplyResult applied = applyHighlightlyMatch(entity, dto);
            matchRepository.save(entity);
            matchRepository.flush();
            if (applied.storeLiveState()) {
                storeHighlightlyState(entity.getId(), dto, applied.liveStateStatus(),
                        entity.getMatchPhase(), Instant.now());
            }
            changePublisher.matchChanged(before, toModel(entity), CricketProvider.HIGHLIGHTLY,
                    null, Instant.now());
            healthService.markSuccess(CricketProvider.HIGHLIGHTLY);
            return true;
        } catch (CricketProviderException e) {
            healthService.markFailure(CricketProvider.HIGHLIGHTLY, e.getMessage());
            unavailable.add(CricketProvider.HIGHLIGHTLY.name());
            return false;
        }
    }

    private String upsertHighlightlyMatch(HighlightlyMatchDto dto) {
        ResolvedIdentity resolved = buildHighlightlyIdentity(dto);
        CricketProviderMappingService.ResolutionPlan plan =
                mappingService.planResolution(CricketProvider.HIGHLIGHTLY, dto.id(), resolved.identity());
        String internalId = plan != null
                ? plan.internalId()
                : mappingService.resolveInternalId(CricketProvider.HIGHLIGHTLY, dto.id(), resolved.identity());
        Optional<CricketMatchEntity> existing = matchRepository.findById(internalId);
        CricketMatchEntity entity = existing.orElseGet(() -> {
            CricketMatchEntity created = new CricketMatchEntity();
            created.setId(internalId);
            created.setCreatedAt(Instant.now());
            return created;
        });
        CricketMatch before = existing.map(this::toModel).orElse(null);
        HighlightlyApplyResult applied = applyHighlightlyMatch(entity, dto, resolved);
        matchRepository.save(entity);
        matchRepository.flush();
        if (applied.storeLiveState()) {
            storeHighlightlyState(entity.getId(), dto, applied.liveStateStatus(),
                    entity.getMatchPhase(), Instant.now());
        }
        if (plan != null && plan.needsMappingSave()) {
            mappingService.recordMapping(CricketProvider.HIGHLIGHTLY, dto.id(), internalId,
                    resolved.identity(), plan.confidence(), plan.evidence());
        }
        cacheService.invalidateMatchRelated(internalId);
        changePublisher.matchChanged(before, toModel(entity), CricketProvider.HIGHLIGHTLY, null, Instant.now());
        return internalId;
    }

    private HighlightlyApplyResult applyHighlightlyMatch(CricketMatchEntity entity, HighlightlyMatchDto dto) {
        return applyHighlightlyMatch(entity, dto, buildHighlightlyIdentity(dto));
    }

    private record HighlightlyApplyResult(CricketMatchStatus liveStateStatus, boolean storeLiveState) {
    }

    private HighlightlyApplyResult applyHighlightlyMatch(CricketMatchEntity entity, HighlightlyMatchDto dto,
                                                         ResolvedIdentity resolved) {
        Instant now = clock.instant();
        boolean bigBallsPrimary = CricketProvider.BIGBALLS.name().equals(entity.getPrimaryProvider());
        boolean bigBallsAuthoritative = bigBallsPrimary
                || CricketProvider.BIGBALLS.name().equalsIgnoreCase(entity.getProvider())
                || CricketProvider.BIGBALLS.name().equalsIgnoreCase(entity.getStatusProvider());

        if (entity.getProvider() == null || entity.getProviderId() == null) {
            entity.setProvider(CricketProvider.HIGHLIGHTLY.name());
            entity.setProviderId(dto.id());
        }
        if (entity.getPrimaryProvider() == null) {
            entity.setPrimaryProvider(CricketProvider.HIGHLIGHTLY.name());
        }
        if (entity.getTeams() == null && (dto.homeTeam() != null || dto.awayTeam() != null)) {
            entity.setTeams(toJson(teamRefs(dto.homeTeam(), dto.awayTeam())));
        }
        if (entity.getHeadline() == null) {
            String headline = headline(dto.homeTeam(), dto.awayTeam());
            if (headline != null) {
                entity.setHeadline(headline);
            }
        }
        String leagueName = dto.league() == null ? null : dto.league().name();
        if (dto.league() != null) {
            saveHighlightlyLeague(dto.league());
        }
        if (entity.getSeries() == null && leagueName != null && !leagueName.isBlank()) {
            entity.setSeries(leagueName);
        }
        if (leagueName != null && !leagueName.isBlank()) {
            linkSeriesIdIfKnown(entity, CricketProvider.HIGHLIGHTLY,
                    dto.league() == null ? null : dto.league().id(), leagueName);
        }
        if (entity.getVenue() == null && dto.venue() != null && dto.venue().name() != null) {
            entity.setVenue(dto.venue().name());
        }
        if (!bigBallsPrimary || entity.getRawFormat() == null) {
            entity.setRawFormat(preserveNonBlank(dto.format(), entity.getRawFormat(), 64));
        }
        if (entity.getFormat() == null) {
            CricketMatchFormat.NormalizedFormat formatResult = toNormalizedFormat(dto.format(), leagueName);
            if (formatResult.format() != null) {
                entity.setFormat(formatResult.format().name());
            }
        }
        applyResolvedTeamIdentity(entity, resolved, !bigBallsPrimary);
        if (entity.getScheduledAt() == null) {
            OffsetDateTime scheduledAt = parseOffsetDateTime(dto.startTime());
            if (scheduledAt != null) {
                entity.setScheduledAt(scheduledAt);
            }
        }

        CricketMatchStatus existingStatus = effectiveEntityStatus(entity);
        String stateDescription = dto.state() == null ? null : dto.state().description();
        String stateReport = dto.state() == null ? null : dto.state().report();
        CricketMatchStatus rawIncomingStatus = CricketStatusNormalizer.parseRaw(
                dto.status(), stateDescription, stateReport);
        CricketMatchStatus incomingStatus = toHighlightlyStatus(dto, existingStatus);
        boolean staleSecondaryPayloadOnTerminal = existingStatus != null && existingStatus.isTerminal()
                && (rawIncomingStatus == null || !rawIncomingStatus.isTerminal());

        CricketScore highlightlyScore = fromHighlightlyState(dto.state());
        if (highlightlyScore != null && !staleSecondaryPayloadOnTerminal) {
            CricketScore existing = parseScore(entity.getScore());
            if (existing == null) {
                entity.setScore(toJson(highlightlyScore));
            } else if (!sameScore(existing, highlightlyScore)) {
                if (bigBallsPrimary) {
                    conflictService.recordScoreDiscrepancy(entity.getId(),
                            CricketProvider.BIGBALLS, existing, null,
                            CricketProvider.HIGHLIGHTLY, highlightlyScore, now);
                    entity.setScore(toJson(existing));
                } else if (existingStatus != null && existingStatus.isTerminal()) {
                    // Terminal scores are historical evidence: fill missing fields only and
                    // never let a stale secondary payload rewrite known completed totals.
                    entity.setScore(toJson(mergeMissingScore(existing, highlightlyScore)));
                } else {
                    entity.setScore(toJson(mergeIncompleteScore(existing, highlightlyScore)));
                }
            }
        }

        String phaseText = ((stateDescription == null ? "" : stateDescription) + " "
                + (stateReport == null ? "" : stateReport)).trim();
        CricketLivePhase phase = CricketPhaseDetector.detect(dto.status(), phaseText,
                incomingStatus.isTerminal() ? CricketLivePhase.COMPLETED
                        : incomingStatus == CricketMatchStatus.SCHEDULED ? CricketLivePhase.NOT_STARTED : null);
        boolean statusAllowed = shouldApplyProviderStatus(entity, CricketProvider.HIGHLIGHTLY, null,
                incomingStatus, existingStatus);
        if (!bigBallsAuthoritative) {
            if (statusAllowed) {
                entity.setRawStatus(preserveNonBlank(dto.status(), entity.getRawStatus(), 64));
                if (existingStatus != null && existingStatus.isTerminal()) {
                    // Terminal matches remain terminal with a completed phase even when a
                    // stale secondary payload still reports live play.
                    entity.setStatus(incomingStatus.toDbStatus());
                    entity.setMatchPhase(CricketLivePhase.COMPLETED.name());
                } else {
                    entity.setStatus(incomingStatus.toDbStatus());
                    if (phase != null) {
                        entity.setMatchPhase(phase.name());
                    }
                }
                if (rawIncomingStatus != null
                        && (existingStatus == null || !existingStatus.isTerminal()
                            || rawIncomingStatus.isTerminal())) {
                    recordStatusObservation(entity, CricketProvider.HIGHLIGHTLY, null);
                }
            }
        } else {
            // Big Balls is authoritative for status/phase (including raw status) when
            // it has observed the match. A disagreeing Highlightly payload is recorded
            // as a discrepancy, never applied.
            if (rawIncomingStatus != null && existingStatus != null
                    && rawIncomingStatus != existingStatus) {
                conflictService.recordFieldDiscrepancy(entity.getId(), "status",
                        CricketProvider.BIGBALLS, existingStatus.name(),
                        CricketProvider.HIGHLIGHTLY, rawIncomingStatus.name());
            }
        }
        CricketMatchStatus liveStateStatus = bigBallsAuthoritative && existingStatus != null
                ? existingStatus : incomingStatus;
        boolean storeLiveState = !bigBallsAuthoritative
                && !staleSecondaryPayloadOnTerminal
                && statusAllowed;
        entity.setUpdatedAt(now);
        return new HighlightlyApplyResult(liveStateStatus, storeLiveState);
    }

    private void updateScoreFromBulk(String internalId, BigBallsLiveScoreDto item, CricketMatchStatus bucketStatus) {
        matchRepository.findById(internalId).ifPresent(entity -> {
            Instant now = clock.instant();
            Instant providerUpdatedAt = parseInstant(item.updatedAt());
            // observedAt is the provider observation time only; a missing
            // updated_at is never replaced by the fetch time.
            Instant observedAt = providerUpdatedAt;
            CricketMatch before = toModel(entity);
            CricketMatchStatus existingStatus = effectiveEntityStatus(entity);
            CricketScore existingScore = parseScore(entity.getScore());
            CricketStatusNormalizer.NormalizedStatus normalized = CricketStatusNormalizer.resolveIncoming(
                    item.status() != null && !item.status().isBlank() ? item.status() : bucketStatus.name(),
                    null,
                    existingScore == null ? null : existingScore.result(),
                    entity.getScheduledAt(),
                    existingStatus);
            CricketMatchStatus resolvedStatus = normalized.status();
            if (bucketStatus.isTerminal() && !resolvedStatus.isTerminal()) {
                resolvedStatus = bucketStatus;
            }
            if (!shouldApplyProviderStatus(entity, CricketProvider.BIGBALLS, observedAt,
                    resolvedStatus, existingStatus)) {
                // Out-of-order older snapshot: never let it overwrite a newer status/snapshot.
                return;
            }
            CricketScore incomingScore = fromBulkScore(item);
            if (incomingScore != null) {
                applyAuthoritativeScore(entity, incomingScore, CricketProvider.BIGBALLS, observedAt,
                        toProvider(entity.getProvider()));
            }
            entity.setRawStatus(preserveNonBlank(item.status(), entity.getRawStatus(), 64));
            entity.setStatus(resolvedStatus.toDbStatus());
            entity.setMatchPhase(resolvedStatus.isTerminal()
                    ? CricketLivePhase.COMPLETED.name()
                    : normalized.phase().name());
            recordStatusObservation(entity, CricketProvider.BIGBALLS, observedAt);
            entity.setUpdatedAt(now);
            matchRepository.save(entity);
            cacheService.invalidateMatchRelated(internalId);
            changePublisher.matchChanged(before, toModel(entity), CricketProvider.BIGBALLS,
                    providerUpdatedAt, now);
        });
    }

    /**
     * Applies provider precedence and out-of-order protection for status writes:
     * Big Balls is authoritative over Highlightly; within the same authority a
     * strictly older observation is rejected as out of order.
     */
    private boolean shouldApplyProviderStatus(CricketMatchEntity entity,
                                              CricketProvider incomingProvider,
                                              Instant observedAt,
                                              CricketMatchStatus incomingStatus,
                                              CricketMatchStatus existingStatus) {
        String existingProvider = entity.getStatusProvider();
        boolean existingBigBalls = CricketProvider.BIGBALLS.name().equalsIgnoreCase(existingProvider);
        if (existingBigBalls && incomingProvider != CricketProvider.BIGBALLS) {
            return false;
        }
        if (incomingProvider == CricketProvider.BIGBALLS
                && existingProvider != null && !existingBigBalls) {
            return true;
        }
        Instant existingObserved = entity.getStatusObservedAt();
        if (observedAt == null) {
            if (existingObserved != null) {
                // An untimestamped payload has no trustworthy order: it may not
                // overwrite a known newer observation.
                return false;
            }
            return true;
        }
        if (existingObserved != null && observedAt.isBefore(existingObserved)) {
            // A strictly older provider observation is out of order and must not
            // overwrite newer status, phase, or score state.
            return false;
        }
        return true;
    }

    private void recordStatusObservation(CricketMatchEntity entity,
                                         CricketProvider provider,
                                         Instant observedAt) {
        // observedAt is the provider observation time only. A missing
        // observation timestamp is never replaced by the Earthpulse fetch
        // time: fetch time alone cannot certify freshness.
        Instant safeObserved = observedAt;
        String existingProvider = entity.getStatusProvider();
        Instant existingObserved = entity.getStatusObservedAt();
        boolean sameProvider = provider.name().equalsIgnoreCase(existingProvider);
        if (observedAt != null && sameProvider && existingObserved != null
                && observedAt.isBefore(existingObserved)) {
            safeObserved = existingObserved;
        }
        entity.setStatusProvider(provider.name());
        entity.setStatusObservedAt(safeObserved);
    }

    private void applyAuthoritativeScore(CricketMatchEntity entity, CricketScore score,
                                         CricketProvider provider, Instant recordedAt,
                                         CricketProvider existingProvider) {
        CricketScore sanitized = CricketScoreValidator.sanitize(score);
        if (sanitized == null) {
            return;
        }
        CricketScore existing = parseScore(entity.getScore());
        if (existing != null && existingProvider != null && existingProvider != provider
                && !sameScore(existing, sanitized)) {
            conflictService.recordScoreDiscrepancy(entity.getId(), provider, sanitized, recordedAt,
                    existingProvider, existing, null);
        }
        entity.setScore(toJson(sanitized));
    }

    private ResolvedIdentity buildBigBallsIdentity(BigBallsMatchDto dto) {
        CricketMatchFormat format = toFormat(dto.format(), dto.league());
        CricketTeamIdentityService.ResolvedTeam home = teamIdentityService.resolveTeam(
                CricketProvider.BIGBALLS, dto.home(), dto.league());
        CricketTeamIdentityService.ResolvedTeam away = teamIdentityService.resolveTeam(
                CricketProvider.BIGBALLS, dto.away(), dto.league());
        CricketTeamIdentityService.MatchClassification cls =
                teamIdentityService.classifyMatch(home, away, dto.league(), format);
        List<String> canonicalIds = new ArrayList<>(2);
        if (home != null && home.teamId() != null) {
            canonicalIds.add(home.teamId());
        }
        if (away != null && away.teamId() != null) {
            canonicalIds.add(away.teamId());
        }
        MatchIdentity identity = new MatchIdentity(
                teamNames(dto.home(), dto.away()),
                format,
                parseOffsetDateTime(dto.kickoffUtc()),
                dto.league(),
                canonicalIds,
                cls.category(),
                cls.scope(),
                dto.venue());
        return new ResolvedIdentity(identity, home, away, cls);
    }

    private ResolvedIdentity buildHighlightlyIdentity(HighlightlyMatchDto dto) {
        String leagueName = dto.league() == null ? null : dto.league().name();
        CricketMatchFormat format = toFormat(dto.format(), leagueName);
        CricketTeamIdentityService.ResolvedTeam home = teamIdentityService.resolveTeam(
                CricketProvider.HIGHLIGHTLY, dto.homeTeam(), leagueName);
        CricketTeamIdentityService.ResolvedTeam away = teamIdentityService.resolveTeam(
                CricketProvider.HIGHLIGHTLY, dto.awayTeam(), leagueName);
        CricketTeamIdentityService.MatchClassification cls =
                teamIdentityService.classifyMatch(home, away, leagueName, format);
        List<String> canonicalIds = new ArrayList<>(2);
        if (home != null && home.teamId() != null) {
            canonicalIds.add(home.teamId());
        }
        if (away != null && away.teamId() != null) {
            canonicalIds.add(away.teamId());
        }
        String venue = dto.venue() == null ? null : dto.venue().name();
        MatchIdentity identity = new MatchIdentity(
                teamNames(dto.homeTeam(), dto.awayTeam()),
                format,
                parseOffsetDateTime(dto.startTime()),
                leagueName,
                canonicalIds,
                cls.category(),
                cls.scope(),
                venue);
        return new ResolvedIdentity(identity, home, away, cls);
    }

    private void applyResolvedTeamIdentity(CricketMatchEntity entity,
                                           ResolvedIdentity resolved,
                                           boolean preferOverwrite) {
        if (resolved == null) {
            return;
        }
        if (resolved.home() != null && (preferOverwrite || entity.getHomeTeamId() == null)) {
            entity.setHomeTeamId(resolved.home().teamId());
        }
        if (resolved.away() != null && (preferOverwrite || entity.getAwayTeamId() == null)) {
            entity.setAwayTeamId(resolved.away().teamId());
        }
        CricketTeamIdentityService.MatchClassification cls = resolved.classification();
        if (cls != null) {
            boolean incomingCategoryKnown = cls.category() != null && !"UNKNOWN".equals(cls.category());
            boolean existingCategoryUnknown = entity.getCategory() == null || "UNKNOWN".equals(entity.getCategory());
            if (existingCategoryUnknown && incomingCategoryKnown) {
                entity.setCategory(cls.category());
            } else if (preferOverwrite && incomingCategoryKnown) {
                entity.setCategory(cls.category());
            } else if (entity.getCategory() == null) {
                entity.setCategory(cls.category());
            }

            boolean incomingScopeKnown = cls.scope() != null && !"UNKNOWN".equals(cls.scope());
            boolean existingScopeUnknown = entity.getScope() == null || "UNKNOWN".equals(entity.getScope());
            boolean demoteMisclassifiedIntl = "INTERNATIONAL".equals(entity.getScope())
                    && ("DOMESTIC".equals(cls.scope()) || "FRANCHISE".equals(cls.scope()) || "TOURNAMENT_SLOT".equals(cls.scope()));
            if (existingScopeUnknown && incomingScopeKnown) {
                entity.setScope(cls.scope());
            } else if (preferOverwrite && incomingScopeKnown) {
                entity.setScope(cls.scope());
            } else if (demoteMisclassifiedIntl) {
                entity.setScope(cls.scope());
            } else if (entity.getScope() == null) {
                entity.setScope(cls.scope());
            }

            entity.setIndiaMatch(entity.isIndiaMatch() || cls.isIndiaMatch());
            if (cls.indiaCategory() != null
                    && (entity.getIndiaCategory() == null || preferOverwrite || demoteMisclassifiedIntl)) {
                entity.setIndiaCategory(cls.indiaCategory());
            }
        }
    }

    private void linkSeriesIdIfKnown(CricketMatchEntity entity,
                                     CricketProvider provider,
                                     String providerSeriesId,
                                     String leagueName) {
        if (entity.getSeriesId() != null) {
            return;
        }
        if (seriesMappingRepository != null && provider != null && providerSeriesId != null && !providerSeriesId.isBlank()) {
            seriesMappingRepository.findByProviderAndProviderSeriesId(provider.name(), providerSeriesId)
                    .map(CricketSeriesProviderMappingEntity::getSeriesId)
                    .ifPresent(entity::setSeriesId);
        }
    }

    private Optional<String> resolveBigBallsProviderId(CricketMatchEntity matchEntity) {
        Optional<String> mapped = mappingService.findProviderId(CricketProvider.BIGBALLS, matchEntity.getId());
        if (mapped.isPresent()) {
            return mapped;
        }
        if (CricketProvider.BIGBALLS.name().equalsIgnoreCase(matchEntity.getProvider())
                && matchEntity.getProviderId() != null && !matchEntity.getProviderId().isBlank()) {
            return Optional.of(matchEntity.getProviderId());
        }
        return Optional.empty();
    }

    private Optional<String> resolveHighlightlyProviderId(CricketMatchEntity matchEntity) {
        Optional<String> mapped = mappingService.findProviderId(CricketProvider.HIGHLIGHTLY, matchEntity.getId());
        if (mapped.isPresent()) {
            return mapped;
        }
        if (CricketProvider.HIGHLIGHTLY.name().equalsIgnoreCase(matchEntity.getProvider())
                && matchEntity.getProviderId() != null && !matchEntity.getProviderId().isBlank()) {
            return Optional.of(matchEntity.getProviderId());
        }
        return Optional.empty();
    }

    private CricketScore fromScore(BigBallsScoreDto score) {
        if (score == null || (score.home() == null && score.away() == null)) {
            return null;
        }
        Integer home = CricketScoreValidator.validRuns(score.home());
        Integer away = CricketScoreValidator.validRuns(score.away());
        Integer total = maxNullable(home, away);
        return CricketScoreValidator.sanitize(new CricketScore(null, total, null, null, home, away));
    }

    private CricketScore fromBulkScore(BigBallsLiveScoreDto score) {
        if (score == null || (score.home() == null && score.away() == null)) {
            return null;
        }
        Integer home = CricketScoreValidator.validRuns(score.home());
        Integer away = CricketScoreValidator.validRuns(score.away());
        Integer total = maxNullable(home, away);
        return CricketScoreValidator.sanitize(new CricketScore(null, total, null, null, home, away));
    }

    private CricketScore fromHighlightlyState(HighlightlyMatchStateDto state) {
        if (state == null || state.teams() == null) {
            return null;
        }
        ParsedTeamScore home = parseTeamScore(state.teams().home());
        ParsedTeamScore away = parseTeamScore(state.teams().away());
        if (home == null && away == null) {
            return null;
        }
        Integer homeRuns = home == null ? null : CricketScoreValidator.validRuns(home.runs());
        Integer awayRuns = away == null ? null : CricketScoreValidator.validRuns(away.runs());
        Integer total = maxNullable(homeRuns, awayRuns);
        Integer wickets = null;
        String overs = null;
        if (home != null && (away == null || (homeRuns != null && (awayRuns == null || homeRuns >= awayRuns)))) {
            wickets = CricketScoreValidator.validWickets(home.wickets());
            overs = CricketScoreValidator.validOvers(home.overs());
        } else if (away != null) {
            wickets = CricketScoreValidator.validWickets(away.wickets());
            overs = CricketScoreValidator.validOvers(away.overs());
        }
        return CricketScoreValidator.sanitize(
                new CricketScore(overs, total, wickets, state.report(), homeRuns, awayRuns));
    }

    private void storeHighlightlyState(String matchId, HighlightlyMatchDto dto,
                                       CricketMatchStatus matchStatus, String matchPhase, Instant fetchedAt) {
        if (dto.state() == null || dto.state().teams() == null) {
            return;
        }
        storeLiveState(matchId, "home", dto.state().teams().home(), matchStatus, matchPhase, fetchedAt);
        storeLiveState(matchId, "away", dto.state().teams().away(), matchStatus, matchPhase, fetchedAt);
    }

    private void storeLiveState(String matchId, String inningsId, HighlightlyTeamStateDto state,
                                CricketMatchStatus matchStatus, String matchPhase, Instant fetchedAt) {
        ParsedTeamScore parsed = parseTeamScore(state);
        if (parsed == null || parsed.runs() == null) {
            return;
        }
        // Big Balls is authoritative; never create or refresh secondary Highlightly
        // live-state rows once authoritative Big Balls state exists for the match.
        List<CricketLiveStateEntity> matchStates = liveStateRepository.findByMatchIdOrderByInningsIdAsc(matchId);
        if (matchStates != null && matchStates.stream()
                .anyMatch(s -> CricketProvider.BIGBALLS.name().equalsIgnoreCase(s.getProvider()))) {
            return;
        }
        Optional<CricketLiveStateEntity> existingOpt = liveStateRepository
                .findById(new CricketLiveStateEntity.PK(matchId, inningsId));
        if (existingOpt.isPresent()) {
            CricketLiveStateEntity existing = existingOpt.get();
            // Big Balls is authoritative; secondary Highlightly state never overwrites it.
            if (CricketProvider.BIGBALLS.name().equalsIgnoreCase(existing.getProvider())) {
                return;
            }
            // Never overwrite a newer fetched snapshot with an older one.
            if (existing.getFetchedAt() != null && fetchedAt != null
                    && existing.getFetchedAt().isAfter(fetchedAt)) {
                return;
            }
            boolean existingTerminal = existing.getMatchStatus() != null
                    && CricketMatchStatus.fromStored(existing.getMatchStatus(), null).isTerminal();
            if (existingTerminal && (matchStatus == null || !matchStatus.isTerminal())) {
                return;
            }
            if (existingTerminal && existing.getRuns() != null
                    && parsed.runs() < existing.getRuns()) {
                return;
            }
        }
        CricketLiveStateEntity live = existingOpt.orElseGet(() -> {
            CricketLiveStateEntity created = new CricketLiveStateEntity();
            created.setMatchId(matchId);
            created.setInningsId(inningsId);
            return created;
        });
        live.setRuns(parsed.runs());
        // Missing wickets in the provider score string are unknown -> preserve NULL for
        // new rows and never erase a previously known wicket count with an incomplete payload.
        if (parsed.wickets() != null) {
            live.setWickets(parsed.wickets());
        }
        // Incomplete secondary payloads must not wipe already-known chase context.
        live.setOvers(parsed.overs() != null ? parsed.overs() : live.getOvers());
        live.setTarget(parsed.target() != null ? parsed.target() : live.getTarget());
        live.setMatchStatus(matchStatus == null ? CricketMatchStatus.UNKNOWN.name() : matchStatus.name());
        if (matchPhase != null && !matchPhase.isBlank()) {
            live.setMatchPhase(matchPhase);
        }
        live.setProvider(CricketProvider.HIGHLIGHTLY.name());
        // Highlightly exposes no explicit provider timestamp; keep providerRecordedAt NULL
        // rather than inventing an observation time. fetchedAt records the actual fetch.
        live.setProviderRecordedAt(null);
        live.setFetchedAt(fetchedAt);
        live.setUpdatedAt(fetchedAt);
        live.setDataAvailability(CricketAvailability.AVAILABLE.toDbValue());
        liveStateRepository.save(live);
    }

    private ParsedTeamScore parseTeamScore(HighlightlyTeamStateDto state) {
        if (state == null || state.score() == null || state.score().isBlank()) {
            return null;
        }
        String score = state.score().trim();
        Integer runs;
        Integer wickets = null;
        int slash = score.indexOf('/');
        try {
            if (slash > 0) {
                runs = Integer.parseInt(score.substring(0, slash).trim());
                wickets = Integer.parseInt(score.substring(slash + 1).trim());
            } else {
                runs = Integer.parseInt(score);
            }
        } catch (NumberFormatException e) {
            return null;
        }

        String overs = null;
        Integer target = null;
        String info = state.info();
        if (info != null) {
            int ovIndex = info.indexOf(" ov");
            if (ovIndex > 0) {
                String before = info.substring(0, ovIndex).trim();
                int infoSlash = before.indexOf('/');
                overs = infoSlash > 0 ? before.substring(0, infoSlash).trim() : before;
            }
            Matcher targetMatcher = TARGET_PATTERN.matcher(info);
            if (targetMatcher.find()) {
                try {
                    target = Integer.parseInt(targetMatcher.group(1));
                } catch (NumberFormatException ignored) {
                    target = null;
                }
            }
        }
        return new ParsedTeamScore(runs, wickets, overs, target);
    }

    private void saveSeries(BigBallsSeriesDto dto) {
        if (dto.id() == null || dto.id().isBlank()) {
            return;
        }
        CricketSeriesEntity entity = seriesRepository.findById(dto.id()).orElseGet(() -> {
            CricketSeriesEntity created = new CricketSeriesEntity();
            created.setId(dto.id());
            return created;
        });
        entity.setName(dto.name());
        CricketMatchFormat format = toFormat(dto.format(), dto.name());
        if (format != null) {
            entity.setFormat(format.name());
        }
        entity.setSeason(dto.season());
        int count = dto.matchCount() != null ? dto.matchCount() : (dto.matches() == null ? 0 : dto.matches());
        entity.setMatchCount(count);
        entity.setStatus(toSeriesStatus(dto.status()).name());
        entity.setUpdatedAt(Instant.now());
        seriesRepository.save(entity);
        recordSeriesMapping(CricketProvider.BIGBALLS, dto.id(), entity.getId(), dto.season(), dto.name());
    }

    private void saveHighlightlyLeague(HighlightlyLeagueDto dto) {
        if (dto == null || dto.id() == null || dto.id().isBlank()) {
            return;
        }
        String internalSeriesId = "hl-" + dto.id();
        Integer season = null;
        if (dto.season() != null && !dto.season().isBlank()) {
            try {
                season = Integer.parseInt(dto.season().trim().substring(0, Math.min(4, dto.season().trim().length())));
            } catch (NumberFormatException ignored) {
                season = null;
            }
        }
        CricketSeriesEntity entity = seriesRepository.findById(internalSeriesId).orElseGet(() -> {
            CricketSeriesEntity created = new CricketSeriesEntity();
            created.setId(internalSeriesId);
            return created;
        });
        if (dto.name() != null && !dto.name().isBlank()) {
            entity.setName(dto.name());
        }
        CricketMatchFormat format = toFormat(null, dto.name());
        if (format != null && entity.getFormat() == null) {
            entity.setFormat(format.name());
        }
        if (season != null) {
            entity.setSeason(season);
        }
        if (entity.getStatus() == null) {
            entity.setStatus(CricketSeriesStatus.ACTIVE.name());
        }
        entity.setUpdatedAt(Instant.now());
        seriesRepository.save(entity);
        recordSeriesMapping(CricketProvider.HIGHLIGHTLY, dto.id(), internalSeriesId, season, dto.name());
    }

    private void recordSeriesMapping(CricketProvider provider,
                                     String providerSeriesId,
                                     String seriesId,
                                     Integer season,
                                     String leagueName) {
        if (seriesMappingRepository == null || provider == null || providerSeriesId == null || providerSeriesId.isBlank()) {
            return;
        }
        CricketSeriesProviderMappingEntity mapping = seriesMappingRepository
                .findByProviderAndProviderSeriesId(provider.name(), providerSeriesId)
                .orElseGet(() -> {
                    CricketSeriesProviderMappingEntity created = new CricketSeriesProviderMappingEntity();
                    created.setProvider(provider.name());
                    created.setProviderSeriesId(providerSeriesId);
                    return created;
                });
        mapping.setSeriesId(seriesId);
        mapping.setSeason(season);
        if (leagueName != null && !leagueName.isBlank()) {
            mapping.setLeagueName(leagueName.length() > 255 ? leagueName.substring(0, 255) : leagueName);
        }
        mapping.setUpdatedAt(Instant.now());
        seriesMappingRepository.save(mapping);
    }

    /**
     * Bounded, lowest-priority background hydration of active Highlightly-backed
     * competition standings without exceeding existing quota reserves or blocking
     * match discovery.
     */
    public boolean hydrateSupportingDatasets(int cursor, int limit) {
        if (!registry.isConfigured(CricketProvider.HIGHLIGHTLY)
                || !quotaGuard.hasNormalBudget(CricketProvider.HIGHLIGHTLY)) {
            return false;
        }
        boolean refreshed = false;
        if (!isDatasetMarkedUnsupported(datasetStandingsCapability()) && seriesMappingRepository != null) {
            try {
                List<CricketSeriesEntity> activeSeries = seriesRepository.findAllByOrderBySeasonDescNameAsc();
                List<CricketSeriesEntity> hlSeries = activeSeries.stream()
                        .filter(s -> s.getId() != null && s.getId().startsWith("hl-"))
                        .toList();
                if (!hlSeries.isEmpty()) {
                    CricketSeriesEntity chosen = hlSeries.get(Math.max(0, cursor) % hlSeries.size());
                    String providerSeriesId = chosen.getId().substring(3);
                    int season = chosen.getSeason() == null
                            ? OffsetDateTime.now(ZoneOffset.UTC).getYear() : chosen.getSeason();
                    SyncOutcome<CricketStanding> res = refreshStandings(providerSeriesId, season);
                    refreshed = res.unavailableProviders().isEmpty();
                }
            } catch (RuntimeException ignored) {
                // Dataset hydration never breaks scheduler ticks
            }
        }
        refreshed |= refreshPlayerDirectory(cursor, limit);
        return refreshed;
    }

    /**
     * Bounded, once-a-day refresh of the Highlightly player directory for one
     * rotating fixture team.
     *
     * <p>Highlightly publishes the directory once a day, so the directory is
     * only rebuilt when the cached copy is due. Career statistics are not part
     * of the directory and stay on the on-demand profile route.</p>
     */
    private boolean refreshPlayerDirectory(int cursor, int limit) {
        if (highlightlyPlayerService == null
                || !registry.isConfigured(CricketProvider.HIGHLIGHTLY)
                || !quotaGuard.hasNormalBudget(CricketProvider.HIGHLIGHTLY)) {
            return false;
        }
        try {
            List<String> teamNames = upcomingTeamNames(limit);
            if (teamNames.isEmpty()) {
                return false;
            }
            String teamName = teamNames.get(Math.max(0, cursor) % teamNames.size());
            Optional<com.earthpulse.api.cricket.dto.HighlightlyTeamDto> team =
                    highlightlyPlayerService.resolveTeam(teamName, null);
            if (team.isEmpty() || team.get().id() == null) {
                return false;
            }
            Long teamId = Long.parseLong(team.get().id());
            List<com.earthpulse.api.cricket.dto.HighlightlyPlayerDto> roster =
                    highlightlyPlayerService.fetchTeamRoster(teamId);
            if (roster.isEmpty()) {
                return false;
            }
            for (com.earthpulse.api.cricket.dto.HighlightlyPlayerDto player : roster) {
                highlightlyPlayerService.persist(player);
            }
            return true;
        } catch (RuntimeException ignored) {
            // Directory hydration never breaks scheduler ticks
            return false;
        }
    }

    /** Distinct team names from the upcoming fixture list. */
    private List<String> upcomingTeamNames(int limit) {
        List<CricketMatchEntity> scheduled = matchRepository.findByStatusOrderByScheduledAtAsc("SCHEDULED");
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        int safeLimit = Math.max(1, Math.min(limit, 50));
        for (CricketMatchEntity match : scheduled) {
            if (names.size() >= safeLimit * 2) {
                break;
            }
            String teams = match.getTeams();
            if (teams == null || teams.isBlank()) {
                continue;
            }
            try {
                List<Map<String, Object>> parsed = objectMapper.readValue(teams,
                        new TypeReference<List<Map<String, Object>>>() { });
                if (parsed == null) {
                    continue;
                }
                for (Map<String, Object> team : parsed) {
                    Object name = team.get("name");
                    if (name instanceof String text && !text.isBlank()) {
                        names.add(text.trim());
                    }
                }
            } catch (Exception ignored) {
                // Malformed team payload: skip the fixture.
            }
        }
        return List.copyOf(names);
    }

    private String resolveProviderPlayerId(String requestedId, CricketProvider provider) {
        if (playerMappingRepository == null || provider == null || requestedId == null) {
            return requestedId;
        }
        return playerMappingRepository.findByPlayerId(requestedId).stream()
                .filter(mapping -> provider.name().equalsIgnoreCase(mapping.getProvider()))
                .map(CricketPlayerProviderMappingEntity::getProviderPlayerId)
                .findFirst()
                .orElse(requestedId);
    }

    private Optional<CricketPlayerEntity> findStoredPlayer(String playerId, CricketProvider provider) {
        Optional<CricketPlayerEntity> direct = playerRepository.findById(playerId);
        if (direct.isPresent()) {
            return direct;
        }
        if (playerMappingRepository != null && provider != null) {
            Optional<CricketPlayerProviderMappingEntity> mapped =
                    playerMappingRepository.findByProviderAndProviderPlayerId(provider.name(), playerId);
            if (mapped.isPresent()) {
                return playerRepository.findById(mapped.get().getPlayerId());
            }
        }
        return Optional.empty();
    }

    private static boolean isUnsupportedStatus(int httpStatus) {
        return httpStatus == 401 || httpStatus == 403 || httpStatus == 451 || httpStatus == 501;
    }

    private boolean isDatasetMarkedUnsupported(String capabilityKey) {
        return checkpointService != null
                && checkpointService.isEndpointMarkedUnsupported(capabilityKey, clock.instant());
    }

    private void markDatasetUnsupported(String capabilityKey, String error) {
        if (checkpointService != null) {
            checkpointService.markEndpointUnsupported(capabilityKey, clock.instant().plus(Duration.ofHours(6)), error);
        }
    }

    private void clearDatasetStatus(String capabilityKey) {
        if (checkpointService != null) {
            checkpointService.clearEndpointStatus(capabilityKey);
        }
    }

    private static String datasetStandingsCapability() {
        return "dataset:standings:HIGHLIGHTLY";
    }

    private static String datasetPlayerCapability(CricketProvider provider) {
        return "dataset:player:" + provider.name();
    }

    private String savePlayer(CricketPlayer player, CricketProvider provider, String providerPlayerId) {
        if (player.id() == null || player.id().isBlank()) {
            return null;
        }
        CricketPlayerEntity entity = findStoredPlayer(player.id(), provider).orElseGet(() -> {
            CricketPlayerEntity created = new CricketPlayerEntity();
            created.setId(player.id());
            return created;
        });
        entity.setName(player.name());
        entity.setTeam(player.team());
        if (provider != null && (entity.getProvider() == null || entity.getProvider().isBlank())) {
            entity.setProvider(provider.name());
        }
        String effectiveProviderPlayerId = providerPlayerId != null && !providerPlayerId.isBlank()
                ? providerPlayerId : player.id();
        if (entity.getProviderPlayerId() == null || entity.getProviderPlayerId().isBlank()) {
            entity.setProviderPlayerId(effectiveProviderPlayerId);
        }
        entity.setProfile(toJson(player.profile()));
        entity.setSummary(toJson(player.summary()));
        entity.setUpdatedAt(Instant.now());
        playerRepository.save(entity);
        if (playerMappingRepository != null && provider != null && effectiveProviderPlayerId != null) {
            CricketPlayerProviderMappingEntity mapping = playerMappingRepository
                    .findByProviderAndProviderPlayerId(provider.name(), effectiveProviderPlayerId)
                    .orElseGet(() -> {
                        CricketPlayerProviderMappingEntity created = new CricketPlayerProviderMappingEntity();
                        created.setProvider(provider.name());
                        created.setProviderPlayerId(effectiveProviderPlayerId);
                        return created;
                    });
            mapping.setPlayerId(entity.getId());
            mapping.setProviderName(player.name());
            mapping.setTeamId(entity.getTeamId());
            mapping.setConfidence(1.0);
            mapping.setUpdatedAt(Instant.now());
            playerMappingRepository.save(mapping);
        }
        return entity.getId();
    }

    private CricketPlayer toPlayer(BigBallsPlayerDto dto) {
        Map<String, Object> profile = objectMapper.convertValue(dto, new TypeReference<Map<String, Object>>() { });
        List<PlayerStat> stats = new ArrayList<>();
        if (dto.career() != null) {
            stats.add(new PlayerStat("careerMatches", dto.career().matches()));
        }
        if (dto.batting() != null) {
            stats.add(new PlayerStat("battingRuns", dto.batting().runs()));
            stats.add(new PlayerStat("battingAverage", dto.batting().average()));
            stats.add(new PlayerStat("battingStrikeRate", dto.batting().strikeRate()));
            stats.add(new PlayerStat("fifties", dto.batting().fifties()));
            stats.add(new PlayerStat("hundreds", dto.batting().hundreds()));
            stats.add(new PlayerStat("fours", dto.batting().fours()));
            stats.add(new PlayerStat("sixes", dto.batting().sixes()));
        }
        if (dto.bowling() != null) {
            stats.add(new PlayerStat("bowlingWickets", dto.bowling().wickets()));
            stats.add(new PlayerStat("bowlingOvers", dto.bowling().overs()));
            stats.add(new PlayerStat("bowlingMaidens", dto.bowling().maidens()));
            stats.add(new PlayerStat("bowlingRunsConceded", dto.bowling().runsConceded()));
        }
        String team = dto.team() == null ? null : dto.team().name();
        List<PlayerSummary> summaries = List.of(new PlayerSummary(null, stats));
        CricketPlayerCoverage coverage = CricketModelMapper.coverageOf(profile, summaries, clock.instant());
        return new CricketPlayer(dto.id(), dto.name(), team, profile, summaries,
                CricketProvider.BIGBALLS, coverage);
    }

    private CricketPlayer toPlayer(HighlightlyPlayerDto dto) {
        Map<String, Object> profile = CricketHighlightlyPlayerMapper.toProfile(dto);
        List<PlayerFormatSummary> formats = CricketHighlightlyPlayerMapper.toFormats(dto);
        String team = CricketHighlightlyPlayerMapper.currentTeamName(dto);
        CricketPlayerCoverage coverage = CricketModelMapper.coverageOf(profile, List.of(), formats, clock.instant());
        return new CricketPlayer(dto.id(), dto.longName(), team, profile, List.of(),
                CricketProvider.HIGHLIGHTLY, coverage, formats, null);
    }

    private List<TeamStanding> toStandings(List<HighlightlyStandingGroupDto> groups) {
        List<TeamStanding> standings = new ArrayList<>();
        if (groups == null) {
            return standings;
        }
        for (HighlightlyStandingGroupDto group : groups) {
            List<HighlightlyTeamStandingDto> rows = group.teams() != null ? group.teams() : group.standings();
            if (rows == null) {
                continue;
            }
            for (HighlightlyTeamStandingDto row : rows) {
                if (row.team() == null || row.team().name() == null) {
                    continue;
                }
                Integer won = row.wins();
                Integer lost = row.loses();
                Integer tied = row.ties();
                Integer played = row.played();
                if (played == null && won != null && lost != null && tied != null) {
                    played = won + lost + tied;
                }
                standings.add(new TeamStanding(row.team().name(), played, won, lost, tied,
                        row.points(), row.netRunRate()));
            }
        }
        return standings;
    }

    /**
     * Outcome of reconciling an incoming provider scorecard against the stored
     * card. {@code innings} is the value that should be persisted; {@code stale}
     * means the stored card is entirely kept (an older provider response);
     * {@code incomplete} means some stored populated fields were preserved
     * because the incoming payload omitted them.
     */
    private record ScorecardMerge(List<CricketInnings> innings, boolean incomplete, boolean stale) {
    }

    /**
     * Field-level, non-inventing reconciliation of a provider scorecard against
     * the stored card.
     *
     * <ul>
     *   <li>A reliable provider timestamp that is <em>older</em> than the stored
     *       card is rejected outright (stale) — the stored card is kept whole.</li>
     *   <li>Otherwise (newer/equal/absent provider timestamp) stored populated
     *       fields are preserved wherever the incoming payload omits them, while
     *       incoming non-null values are accepted as legitimate corrections. No
     *       value is ever derived or invented.</li>
     * </ul>
     */
    private ScorecardMerge mergeScorecard(List<CricketInnings> stored,
                                          List<CricketInnings> incoming,
                                          Instant providerUpdatedAt,
                                          Instant storedUpdatedAt) {
        List<CricketInnings> safeStored = stored == null ? List.of() : stored;
        List<CricketInnings> safeIncoming = incoming == null ? List.of() : incoming;

        if (providerUpdatedAt != null && storedUpdatedAt != null
                && providerUpdatedAt.isBefore(storedUpdatedAt)) {
            return new ScorecardMerge(safeStored, true, true);
        }

        boolean incomplete = false;
        int size = Math.max(safeStored.size(), safeIncoming.size());
        List<CricketInnings> merged = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            if (i >= safeIncoming.size()) {
                merged.add(safeStored.get(i));
                incomplete = true;
            } else if (i >= safeStored.size()) {
                merged.add(safeIncoming.get(i));
            } else {
                CricketInnings storedInnings = safeStored.get(i);
                CricketInnings incomingInnings = safeIncoming.get(i);
                CricketInnings mergedInnings = mergeInnings(storedInnings, incomingInnings);
                if (!mergedInnings.equals(incomingInnings)) {
                    incomplete = true;
                }
                merged.add(mergedInnings);
            }
        }
        return new ScorecardMerge(merged, incomplete, false);
    }

    private CricketInnings mergeInnings(CricketInnings stored, CricketInnings incoming) {
        String teamName = incoming.teamName() != null ? incoming.teamName() : stored.teamName();
        String overs = incoming.overs() != null ? incoming.overs() : stored.overs();
        Integer runs = incoming.runs() != null ? incoming.runs() : stored.runs();
        Integer wickets = incoming.wickets() != null ? incoming.wickets() : stored.wickets();
        CricketExtras extras = richerExtras(stored.extras(), incoming.extras());
        List<CricketBattingEntry> batting = richerBatting(stored.batting(), incoming.batting());
        List<CricketBowlingEntry> bowling = richerBowling(stored.bowling(), incoming.bowling());
        List<CricketFallOfWicket> fallOfWickets =
                richerList(stored.fallOfWickets(), incoming.fallOfWickets());
        List<CricketPartnership> partnerships =
                richerList(stored.partnerships(), incoming.partnerships());
        Integer inningsNumber = incoming.inningsNumber() != null
                ? incoming.inningsNumber() : stored.inningsNumber();
        return new CricketInnings(teamName, overs, runs, wickets, batting, bowling,
                extras, fallOfWickets, partnerships, inningsNumber);
    }

    private CricketExtras richerExtras(CricketExtras stored, CricketExtras incoming) {
        if (incoming == null) {
            return stored;
        }
        if (stored == null) {
            return incoming;
        }
        return extrasFieldCount(incoming) >= extrasFieldCount(stored) ? incoming : stored;
    }

    private int extrasFieldCount(CricketExtras extras) {
        if (extras == null) {
            return 0;
        }
        int count = 0;
        if (extras.total() != null) count++;
        if (extras.byes() != null) count++;
        if (extras.legByes() != null) count++;
        if (extras.wides() != null) count++;
        if (extras.noBalls() != null) count++;
        if (extras.penalty() != null) count++;
        return count;
    }

    private List<CricketBattingEntry> richerBatting(List<CricketBattingEntry> stored,
                                                    List<CricketBattingEntry> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            return stored;
        }
        if (stored == null || stored.isEmpty()) {
            return incoming;
        }
        return battingRichness(incoming) >= battingRichness(stored) ? incoming : stored;
    }

    private int battingRichness(List<CricketBattingEntry> batting) {
        if (batting == null) {
            return 0;
        }
        int score = batting.size() * 10;
        for (CricketBattingEntry entry : batting) {
            if (entry.runs() != null) score++;
            if (entry.balls() != null) score++;
            if (entry.strikeRate() != null) score++;
            if (entry.fours() != null) score++;
            if (entry.sixes() != null) score++;
            if (entry.dismissal() != null) score++;
            if (entry.playerId() != null) score++;
        }
        return score;
    }

    private List<CricketBowlingEntry> richerBowling(List<CricketBowlingEntry> stored,
                                                    List<CricketBowlingEntry> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            return stored;
        }
        if (stored == null || stored.isEmpty()) {
            return incoming;
        }
        return bowlingRichness(incoming) >= bowlingRichness(stored) ? incoming : stored;
    }

    private int bowlingRichness(List<CricketBowlingEntry> bowling) {
        if (bowling == null) {
            return 0;
        }
        int score = bowling.size() * 10;
        for (CricketBowlingEntry entry : bowling) {
            if (entry.overs() != null) score++;
            if (entry.maidens() != null) score++;
            if (entry.runs() != null) score++;
            if (entry.wickets() != null) score++;
            if (entry.economy() != null) score++;
            if (entry.wides() != null) score++;
            if (entry.noBalls() != null) score++;
            if (entry.playerId() != null) score++;
        }
        return score;
    }

    private <T> List<T> richerList(List<T> stored, List<T> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            return stored;
        }
        if (stored == null || stored.isEmpty()) {
            return incoming;
        }
        return incoming.size() >= stored.size() ? incoming : stored;
    }

    private List<CricketInnings> toInnings(List<BigBallsInningsDto> innings) {
        if (innings == null) {
            return List.of();
        }
        List<CricketInnings> result = new ArrayList<>();
        for (BigBallsInningsDto inningsDto : innings) {
            String teamName = inningsDto.teamName();
            if (teamName == null && inningsDto.battingTeam() != null) {
                teamName = inningsDto.battingTeam().name();
            }
            if (teamName == null) {
                teamName = "Innings " + (inningsDto.inningsNumber() == null ? result.size() + 1
                        : inningsDto.inningsNumber());
            }
            List<CricketBattingEntry> batting = new ArrayList<>();
            Map<String, String> bowlerNames = new LinkedHashMap<>();
            if (inningsDto.bowling() != null) {
                for (BigBallsBowlingRowDto row : inningsDto.bowling()) {
                    if (row.playerId() != null && row.playerName() != null) {
                        bowlerNames.put(row.playerId(), row.playerName());
                    }
                }
            }
            if (inningsDto.batting() != null) {
                for (BigBallsBattingRowDto row : inningsDto.batting()) {
                    String dismissalType = row.dismissalType();
                    String bowlerName = row.dismissalBowlerId() == null
                            ? null : bowlerNames.get(row.dismissalBowlerId());
                    String dismissal = dismissalType == null || dismissalType.isBlank()
                            ? null
                            : (bowlerName == null ? dismissalType : dismissalType + " · " + bowlerName);
                    batting.add(new CricketBattingEntry(
                            row.playerName(),
                            row.runs(),
                            row.balls(),
                            row.strikeRate(),
                            row.fours(),
                            row.sixes(),
                            dismissal,
                            row.playerId()));
                }
            }
            List<CricketBowlingEntry> bowling = new ArrayList<>();
            if (inningsDto.bowling() != null) {
                for (BigBallsBowlingRowDto row : inningsDto.bowling()) {
                    bowling.add(new CricketBowlingEntry(
                            row.playerName(),
                            row.overs(),
                            row.maidens(),
                            row.runs(),
                            row.wickets(),
                            row.economy(),
                            row.wides(),
                            row.noBalls(),
                            row.playerId()));
                }
            }
            CricketExtras extras = parseExtras(inningsDto.extras());

            // Innings totals and overs are used only when the provider supplied
            // them. They are never derived from (potentially partial) batting
            // rows, because the provider scorecard omits extras and incomplete
            // batting lists, so a computed total would be fabricated.
            Integer runs = inningsDto.runs();
            Integer wickets = inningsDto.wickets();
            String overs = inningsDto.overs() == null || inningsDto.overs().isBlank()
                    ? null : inningsDto.overs();

            List<CricketFallOfWicket> fallOfWickets = parseFallOfWickets(inningsDto.fallOfWickets());
            List<CricketPartnership> partnerships = parsePartnerships(inningsDto.partnerships());

            result.add(new CricketInnings(teamName, overs, runs, wickets,
                    batting, bowling, extras, fallOfWickets, partnerships, inningsDto.inningsNumber()));
        }
        return result;
    }

    private CricketExtras parseExtras(JsonNode node) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return new CricketExtras(node.intValue(), null, null, null, null, null);
        }
        if (!node.isObject()) {
            return null;
        }
        Integer total = firstInt(node, "total", "extras");
        Integer byes = firstInt(node, "byes", "b");
        Integer legByes = firstInt(node, "leg_byes", "legByes", "lb");
        Integer wides = firstInt(node, "wides", "wd", "w");
        Integer noBalls = firstInt(node, "no_balls", "noBalls", "nb");
        Integer penalty = firstInt(node, "penalty", "penalties", "p");
        if (total == null && byes == null && legByes == null && wides == null && noBalls == null && penalty == null) {
            return null;
        }
        if (total == null) {
            total = sumNonNull(byes, legByes, wides, noBalls, penalty);
        }
        return new CricketExtras(total, byes, legByes, wides, noBalls, penalty);
    }

    private Integer sumNonNull(Integer... values) {
        int sum = 0;
        boolean any = false;
        for (Integer value : values) {
            if (value != null) {
                sum += value;
                any = true;
            }
        }
        return any ? sum : null;
    }

    private Integer firstInt(JsonNode node, String... keys) {
        for (String key : keys) {
            JsonNode child = node.get(key);
            if (child != null && child.isNumber()) {
                return child.intValue();
            }
        }
        return null;
    }

    private List<CricketFallOfWicket> parseFallOfWickets(List<BigBallsFallOfWicketDto> rows) {
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        List<CricketFallOfWicket> out = new ArrayList<>(rows.size());
        for (BigBallsFallOfWicketDto row : rows) {
            if (row == null) {
                continue;
            }
            out.add(new CricketFallOfWicket(row.wicketNumber(), row.player(), row.score(), row.overs()));
        }
        return out.isEmpty() ? null : List.copyOf(out);
    }

    private List<CricketPartnership> parsePartnerships(List<BigBallsPartnershipDto> rows) {
        if (rows == null || rows.isEmpty()) {
            return null;
        }
        List<CricketPartnership> out = new ArrayList<>(rows.size());
        for (BigBallsPartnershipDto row : rows) {
            if (row == null) {
                continue;
            }
            out.add(new CricketPartnership(row.wicketNumber(), row.batterOne(), row.batterTwo(),
                    row.runs(), row.balls()));
        }
        return out.isEmpty() ? null : List.copyOf(out);
    }

    private List<String> teamNames(TeamDto home, TeamDto away) {
        List<String> names = new ArrayList<>();
        if (home != null && home.name() != null) {
            names.add(home.name());
        }
        if (away != null && away.name() != null) {
            names.add(away.name());
        }
        return names;
    }

    private List<TeamRef> teamRefs(TeamDto home, TeamDto away) {
        List<TeamRef> teams = new ArrayList<>();
        if (home != null) {
            teams.add(new TeamRef(home.name(), home.shortName(), null));
        }
        if (away != null) {
            teams.add(new TeamRef(away.name(), away.shortName(), null));
        }
        return teams;
    }

    private String headline(TeamDto home, TeamDto away) {
        String homeName = home == null ? null : home.name();
        String awayName = away == null ? null : away.name();
        if (homeName == null && awayName == null) {
            return null;
        }
        if (homeName == null) {
            return awayName;
        }
        if (awayName == null) {
            return homeName;
        }
        return homeName + " vs " + awayName;
    }

    private CricketMatchFormat.NormalizedFormat toNormalizedFormat(String explicit, String context) {
        return CricketMatchFormat.normalize(explicit, context);
    }

    private CricketMatchFormat toFormat(String explicit, String context) {
        return toNormalizedFormat(explicit, context).format();
    }

    private static String preserveNonBlank(String incoming, String existing, int maxLen) {
        if (incoming != null) {
            String trimmed = incoming.trim();
            if (!trimmed.isEmpty()) {
                return trimmed.length() > maxLen ? trimmed.substring(0, maxLen) : trimmed;
            }
        }
        return existing;
    }

    private CricketMatchStatus effectiveEntityStatus(CricketMatchEntity entity) {
        return CricketModelMapper.effectiveEntityStatus(entity, objectMapper);
    }

    private boolean hasValidInnings(CricketScorecardEntity entity) {
        return CricketModelMapper.hasValidInnings(entity, objectMapper);
    }

    private CricketMatch toModel(CricketMatchEntity entity) {
        return CricketModelMapper.toModel(entity, objectMapper);
    }

    private CricketMatchStatus toHighlightlyStatus(HighlightlyMatchDto dto, CricketMatchStatus existingStatus) {
        String description = dto.state() == null ? null : dto.state().description();
        String report = dto.state() == null ? null : dto.state().report();
        OffsetDateTime start = parseOffsetDateTime(dto.startTime());
        CricketStatusNormalizer.NormalizedStatus resolved = CricketStatusNormalizer.resolveIncoming(
                dto.status(), description, report, start, existingStatus);
        if (resolved.status() != CricketMatchStatus.UNKNOWN) {
            return resolved.status();
        }
        if (start != null && start.isAfter(OffsetDateTime.now(ZoneOffset.UTC))
                && (dto.state() == null || dto.state().teams() == null)) {
            return CricketMatchStatus.SCHEDULED;
        }
        return CricketMatchStatus.UNKNOWN;
    }

    private boolean isLive(HighlightlyMatchDto dto) {
        if (dto == null) {
            return false;
        }
        String description = dto.state() == null ? null : dto.state().description();
        String report = dto.state() == null ? null : dto.state().report();
        CricketMatchStatus parsed = CricketStatusNormalizer.parseRaw(dto.status(), description, report);
        return parsed != null && parsed.isActivePlay();
    }

    private CricketSeriesStatus toSeriesStatus(String value) {
        if (value == null) {
            return CricketSeriesStatus.ACTIVE;
        }
        String normalized = value.toLowerCase(Locale.ROOT);
        return normalized.contains("finish") || normalized.contains("complete") || normalized.contains("end")
                ? CricketSeriesStatus.FINISHED : CricketSeriesStatus.ACTIVE;
    }

    private CricketProvider toProvider(String value) {
        return CricketModelMapper.toProvider(value);
    }

    private <T> T providerCall(String key, Duration ttl, CricketProvider provider,
                               boolean priority, java.util.function.Supplier<T> loader) {
        return providerCall(key, ttl, provider, priority, null, loader);
    }

    private <T> T providerCall(String key, Duration ttl, CricketProvider provider,
                               boolean priority, String reason, java.util.function.Supplier<T> loader) {
        return cacheService.get(key, ttl, () -> {
            if (reason == null) {
                log.info("Cricket provider request queued: provider={}, priority={}",
                        provider.name(), priority);
                quotaGuard.acquire(provider, priority);
            } else {
                log.info("Cricket provider request queued: provider={}, priority={}, reason={}",
                        provider.name(), priority, reason);
                quotaGuard.acquire(provider, priority, reason);
            }
            try {
                T value = loader.get();
                quotaGuard.recordSuccess(provider);
                return value;
            } catch (CricketProviderException e) {
                quotaGuard.recordFailure(provider, e.getHttpStatus() == 429);
                throw e;
            } catch (RuntimeException e) {
                quotaGuard.recordFailure(provider, false);
                throw e;
            }
        });
    }

    private int clamp(int limit) {
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    private String formatDecimal(BigDecimal value) {
        return value == null ? null : value.stripTrailingZeros().toPlainString();
    }

    private OffsetDateTime parseOffsetDateTime(String value) {
        return CricketTimeContract.parseOffsetDateTimeUtc(value);
    }

    private Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (Exception ignored) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (Exception ignoredAgain) {
                return null;
            }
        }
    }

    private boolean sameScore(CricketScore a, CricketScore b) {
        if (a == null || b == null) {
            return false;
        }
        if (!Objects.equals(a.total(), b.total())
                || !Objects.equals(a.wickets(), b.wickets())) {
            return false;
        }
        if (a.homeScore() != null && b.homeScore() != null && !a.homeScore().equals(b.homeScore())) {
            return false;
        }
        if (a.awayScore() != null && b.awayScore() != null && !a.awayScore().equals(b.awayScore())) {
            return false;
        }
        return true;
    }

    private Integer maxNullable(Integer left, Integer right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return Math.max(left, right);
    }

    private CricketScore parseScore(String json) {
        return CricketModelMapper.parseScore(objectMapper, json);
    }

    private <T> T parseJson(String json, TypeReference<T> type) {
        return CricketModelMapper.parseJson(objectMapper, json, type);
    }

    private String toJson(Object value) {
        return CricketModelMapper.toJson(objectMapper, value);
    }

    public record SyncOutcome<T>(T value, List<String> unavailableProviders, boolean stale, Instant fetchedAt) {
    }

    private static final class RefreshSignals {
        private boolean rateLimited;

        void observe(CricketProviderException e) {
            if (e != null && e.getHttpStatus() == 429) {
                rateLimited = true;
            }
        }
    }

    private record LiveSyncResult(Set<String> internalIds, boolean snapshotAvailable) {
    }

    private record ResolvedIdentity(
            MatchIdentity identity,
            CricketTeamIdentityService.ResolvedTeam home,
            CricketTeamIdentityService.ResolvedTeam away,
            CricketTeamIdentityService.MatchClassification classification) {
    }

    private record ParsedTeamScore(Integer runs, Integer wickets, String overs, Integer target) {
    }

    public record StaleMatchReconciliationReport(
            int scanned,
            int repairedLocally,
            int providerQueries,
            int updatedFromProvider,
            int confirmedStillScheduled,
            int conflictsRecorded) {
    }

    public record ScorecardRecoveryReport(
            int scanned,
            int markedHighlightlyUnavailable,
            int bigBallsAttempts,
            int recoveredAvailable,
            int confirmedUnavailable,
            int unexpectedFailures,
            int skippedExistingOrCooldown) {
    }
}

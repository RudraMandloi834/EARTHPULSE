package com.earthpulse.api.cricket.scheduler;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.model.CricketMatchStatus;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.service.CricketDataService;
import com.earthpulse.api.cricket.service.CricketDiscoveryCheckpointService;
import com.earthpulse.api.cricket.service.CricketProviderHealthService;
import com.earthpulse.api.cricket.service.CricketProviderRegistry;
import com.earthpulse.api.cricket.service.CricketRetentionService;
import com.earthpulse.api.cricket.service.CricketStatusNormalizer;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cricket-only adaptive scheduler. Disabled by default.
 *
 * <p>Runs independent jobs under a shared PostgreSQL lease so active live
 * matches never starve upcoming fixture discovery, completed-match discovery,
 * series/league discovery, or cross-provider reconciliation. Recovers
 * provider cooldowns and backoff state from persisted health metadata after a
 * restart.</p>
 */
@Component
@ConditionalOnProperty(name = "earthpulse.cricket.scheduler.enabled", havingValue = "true",
        matchIfMissing = false)
public class CricketAdaptiveScheduler {

    private static final Logger log = LoggerFactory.getLogger(CricketAdaptiveScheduler.class);
    private static final ObjectMapper SCORE_MAPPER = new ObjectMapper();

    private final CricketSchedulerProperties properties;
    private final CricketProviderRegistry registry;
    private final CricketDataService dataService;
    private final CricketRefreshPolicy refreshPolicy;
    private final CricketBackoffPolicy backoffPolicy;
    private final CricketSchedulerLeaseService leaseService;
    private final CricketRetentionService retentionService;
    private final CricketMatchRepository matchRepository;
    private final MeterRegistry meterRegistry;
    private final TaskScheduler taskScheduler;
    private final CricketProviderHealthService healthService;
    private final Clock clock;

    private final AtomicBoolean inFlight = new AtomicBoolean();
    private final AtomicBoolean missingCredentialsLogged = new AtomicBoolean();
    private final AtomicBoolean healthRecovered = new AtomicBoolean();

    private volatile ScheduledFuture<?> scheduledFuture;
    private volatile Instant nextLiveRefreshAt = Instant.EPOCH;
    private volatile Instant nextFixtureRefreshAt = Instant.EPOCH;
    private volatile Instant nextHighlightlyDiscoveryAt = Instant.EPOCH;
    private volatile Instant nextCompletedRefreshAt = Instant.EPOCH;
    private volatile Instant nextSeriesRefreshAt = Instant.EPOCH;
    private volatile Instant nextReconcileAt = Instant.EPOCH;
    private volatile Instant nextDatasetHydrationAt = Instant.EPOCH;
    private volatile Instant nextRetentionAt = Instant.EPOCH;

    private volatile int liveFailures;
    private volatile int fixtureFailures;
    private volatile int completedFailures;
    private volatile int seriesFailures;
    private volatile int bigBallsFailures;
    private volatile int highlightlyFailures;
    private volatile Instant bigBallsCooldownUntil = Instant.EPOCH;
    private volatile Instant highlightlyCooldownUntil = Instant.EPOCH;
    private volatile int upcomingWindowCursor;
    private volatile int seriesCatalogueCursor;
    private volatile int datasetHydrationCursor;
    private CricketDiscoveryCheckpointService checkpointService;

    public CricketAdaptiveScheduler(CricketSchedulerProperties properties,
                                    CricketProviderRegistry registry,
                                    CricketDataService dataService,
                                    CricketRefreshPolicy refreshPolicy,
                                    CricketBackoffPolicy backoffPolicy,
                                    CricketSchedulerLeaseService leaseService,
                                    CricketRetentionService retentionService,
                                    CricketMatchRepository matchRepository,
                                    MeterRegistry meterRegistry,
                                    TaskScheduler taskScheduler) {
        this(properties, registry, dataService, refreshPolicy, backoffPolicy, leaseService,
                retentionService, matchRepository, meterRegistry, taskScheduler, null, Clock.systemUTC());
    }

    @Autowired
    public CricketAdaptiveScheduler(CricketSchedulerProperties properties,
                                    CricketProviderRegistry registry,
                                    CricketDataService dataService,
                                    CricketRefreshPolicy refreshPolicy,
                                    CricketBackoffPolicy backoffPolicy,
                                    CricketSchedulerLeaseService leaseService,
                                    CricketRetentionService retentionService,
                                    CricketMatchRepository matchRepository,
                                    MeterRegistry meterRegistry,
                                    @Qualifier("cricketSchedulerTaskScheduler") TaskScheduler taskScheduler,
                                    CricketProviderHealthService healthService) {
        this(properties, registry, dataService, refreshPolicy, backoffPolicy, leaseService,
                retentionService, matchRepository, meterRegistry, taskScheduler, healthService, Clock.systemUTC());
    }

    public CricketAdaptiveScheduler(CricketSchedulerProperties properties,
                             CricketProviderRegistry registry,
                             CricketDataService dataService,
                             CricketRefreshPolicy refreshPolicy,
                             CricketBackoffPolicy backoffPolicy,
                             CricketSchedulerLeaseService leaseService,
                             CricketRetentionService retentionService,
                             CricketMatchRepository matchRepository,
                             MeterRegistry meterRegistry,
                             TaskScheduler taskScheduler,
                             CricketProviderHealthService healthService,
                             Clock clock) {
        this.properties = properties;
        this.registry = registry;
        this.dataService = dataService;
        this.refreshPolicy = refreshPolicy;
        this.backoffPolicy = backoffPolicy;
        this.leaseService = leaseService;
        this.retentionService = retentionService;
        this.matchRepository = matchRepository;
        this.meterRegistry = meterRegistry;
        this.taskScheduler = taskScheduler;
        this.healthService = healthService;
        this.clock = clock == null ? Clock.systemUTC() : clock;
    }

    @Autowired(required = false)
    public void setCheckpointService(CricketDiscoveryCheckpointService checkpointService) {
        this.checkpointService = checkpointService;
    }

    public int upcomingWindowCursor() {
        return upcomingWindowCursor;
    }

    public int seriesCatalogueCursor() {
        return seriesCatalogueCursor;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        if (scheduledFuture != null) {
            return;
        }
        recoverCheckpointsFromPersistence(clock.instant());
        Instant startAt = clock.instant().plusMillis(properties.getInitialDelayMs());
        scheduledFuture = taskScheduler.scheduleWithFixedDelay(this::runScheduledTick,
                startAt, Duration.ofMillis(properties.getTickMs()));
        log.info("Cricket adaptive scheduler started (tick={}ms)", properties.getTickMs());
    }

    @PreDestroy
    public void stop() {
        ScheduledFuture<?> current = scheduledFuture;
        scheduledFuture = null;
        if (current != null) {
            current.cancel(false);
        }
    }

    /** Fixed-delay wrapper: prevents overlapping executions in one instance. */
    void runScheduledTick() {
        if (!inFlight.compareAndSet(false, true)) {
            counter("overlap_skipped").increment();
            return;
        }
        try {
            tick();
        } catch (RuntimeException e) {
            counter("failed").increment();
            log.warn("Cricket scheduler tick failed: {}", e.getClass().getSimpleName());
        } finally {
            inFlight.set(false);
        }
    }

    public TickResult tick() {
        if (!registry.hasAnyProvider()) {
            if (missingCredentialsLogged.compareAndSet(false, true)) {
                log.warn("Cricket scheduler is enabled but no provider credentials are configured; polling is disabled");
            }
            counter("no_credentials").increment();
            return TickResult.NO_CREDENTIALS;
        }

        String owner = properties.getOwnerId();
        if (!leaseService.tryAcquire(owner, properties.getLeaseTtlSeconds())) {
            counter("locked").increment();
            return TickResult.LOCKED;
        }
        try {
            Instant now = clock.instant();
            recoverCheckpointsFromPersistence(now);
            maybePurgeRetention(now);
            return refreshDecision(now);
        } finally {
            leaseService.release(owner);
        }
    }

    void recoverCheckpointsFromPersistence(Instant now) {
        if (!healthRecovered.compareAndSet(false, true)) {
            return;
        }
        if (healthService != null) {
            recoverProviderCooldown(CricketProvider.BIGBALLS, now);
            recoverProviderCooldown(CricketProvider.HIGHLIGHTLY, now);
        }
        if (checkpointService != null) {
            checkpointService.find("sched:upcoming").ifPresent(cp -> {
                upcomingWindowCursor = Math.max(0, cp.getCursorValue()) % 28;
                if (cp.getNextRunAt() != null && cp.getNextRunAt().isAfter(now)) {
                    nextFixtureRefreshAt = cp.getNextRunAt();
                }
            });
            checkpointService.find("sched:completed").ifPresent(cp -> {
                if (cp.getNextRunAt() != null && cp.getNextRunAt().isAfter(now)) {
                    nextCompletedRefreshAt = cp.getNextRunAt();
                }
            });
            checkpointService.find("sched:hl_discovery").ifPresent(cp -> {
                if (cp.getNextRunAt() != null && cp.getNextRunAt().isAfter(now)) {
                    nextHighlightlyDiscoveryAt = cp.getNextRunAt();
                }
            });
            checkpointService.find("sched:series").ifPresent(cp -> {
                seriesCatalogueCursor = Math.max(0, cp.getCursorValue()) % 16;
                if (cp.getNextRunAt() != null && cp.getNextRunAt().isAfter(now)) {
                    nextSeriesRefreshAt = cp.getNextRunAt();
                }
            });
            checkpointService.find("sched:reconcile").ifPresent(cp -> {
                if (cp.getNextRunAt() != null && cp.getNextRunAt().isAfter(now)) {
                    nextReconcileAt = cp.getNextRunAt();
                }
            });
            checkpointService.find("sched:datasets").ifPresent(cp -> {
                datasetHydrationCursor = Math.max(0, cp.getCursorValue());
                if (cp.getNextRunAt() != null && cp.getNextRunAt().isAfter(now)) {
                    nextDatasetHydrationAt = cp.getNextRunAt();
                }
            });
        }
    }

    private void recoverProviderCooldown(CricketProvider provider, Instant now) {
        healthService.findHealth(provider).ifPresent(health -> {
            if (!"DOWN".equalsIgnoreCase(health.getStatus())
                    || health.getConsecutiveFailures() <= 0
                    || health.getLastFailureAt() == null) {
                return;
            }
            boolean rateLimited = health.getLastError() != null
                    && (health.getLastError().contains("429")
                    || health.getLastError().toLowerCase(Locale.ROOT).contains("rate"));
            Duration delay = backoffPolicy.nextDelay(health.getConsecutiveFailures(), rateLimited);
            Instant until = health.getLastFailureAt().plus(delay);
            if (until.isAfter(now)) {
                if (provider == CricketProvider.BIGBALLS) {
                    bigBallsFailures = health.getConsecutiveFailures();
                    bigBallsCooldownUntil = until;
                } else {
                    highlightlyFailures = health.getConsecutiveFailures();
                    highlightlyCooldownUntil = until;
                }
                log.info("Recovered {} backoff cooldown after restart until {} (failures={})",
                        provider.name(), until, health.getConsecutiveFailures());
            }
        });
    }

    private TickResult refreshDecision(Instant now) {
        boolean anyWorkRan = false;
        boolean liveRan = false;
        boolean liveFresh = false;
        boolean fixtureFresh = false;
        boolean fixtureFailed = false;

        // 1. Live score refresh (when active play or starting-soon matches exist and due)
        List<CricketMatchEntity> live = findActiveEntities();
        if (!live.isEmpty()) {
            CricketRefreshPlan livePlan = refreshPolicy.plan(states(live), now);
            if (livePlan.kind() != CricketRefreshPlan.RefreshKind.NONE && !now.isBefore(nextLiveRefreshAt)) {
                liveRan = true;
                anyWorkRan = true;
                CricketDataService.LiveRefreshResult result =
                        dataService.refreshLiveSnapshot(properties.getLivePollLimit());
                if (result != null && result.snapshotAvailable()) {
                    liveFailures = 0;
                    Duration next = livePlan.interval() == null ? properties.getLive() : livePlan.interval();
                    nextLiveRefreshAt = now.plus(next);
                    counter("live_refreshed").increment();
                    liveFresh = true;
                    persistCheckpoint("sched:live", result.matchesUpdated(), nextLiveRefreshAt, now,
                            CricketDiscoveryCheckpointService.STATUS_OK, null);
                    if (properties.getLiveStatePollLimit() > 0) {
                        CricketDataService.LiveStateRefreshResult stateResult =
                                dataService.refreshActiveLiveStates(properties.getLiveStatePollLimit());
                        if (stateResult != null && stateResult.providerRequests() > 0) {
                            String stateStatus = stateResult.matchesUpdated() > 0
                                    ? CricketDiscoveryCheckpointService.STATUS_OK
                                    : (stateResult.rateLimited()
                                            ? CricketDiscoveryCheckpointService.STATUS_RATE_LIMITED
                                            : CricketDiscoveryCheckpointService.STATUS_FAILED);
                            persistCheckpoint("sched:live_state", stateResult.matchesUpdated(), null, now,
                                    stateStatus, null);
                        }
                    }
                } else {
                    liveFailures++;
                    boolean rateLimited = result != null && result.rateLimited();
                    Duration next = backoffPolicy.nextDelay(liveFailures, rateLimited);
                    nextLiveRefreshAt = now.plus(next);
                    applyProviderCooldowns(result == null ? List.of() : result.unavailableProviders(), rateLimited, now);
                    counter("live_failed").increment();
                    persistCheckpoint("sched:live", 0, nextLiveRefreshAt, now,
                            rateLimited
                                    ? CricketDiscoveryCheckpointService.STATUS_RATE_LIMITED
                                    : CricketDiscoveryCheckpointService.STATUS_FAILED,
                            null);
                    log.warn("Cricket live refresh unavailable (providers={}); next attempt in {}s",
                            result == null ? List.of() : result.unavailableProviders(), next.toSeconds());
                }
            } else if (livePlan.kind() == CricketRefreshPlan.RefreshKind.NONE) {
                counter("no_active_live").increment();
            }
        }

        boolean hlWindowDue = !now.isBefore(nextHighlightlyDiscoveryAt);
        boolean hlWindowUsed = false;

        // 2. Upcoming fixture discovery (NEVER starved by active live matches)
        if (!now.isBefore(nextFixtureRefreshAt)) {
            List<CricketMatchEntity> scheduled = matchRepository
                    .findByStatusOrderByScheduledAtAsc(CricketMatchStatus.SCHEDULED.name());
            CricketRefreshPlan fixturePlan = refreshPolicy.plan(states(scheduled), now);
            boolean runBb = !isInCooldown(CricketProvider.BIGBALLS, now);
            boolean runHl = !isInCooldown(CricketProvider.HIGHLIGHTLY, now) && hlWindowDue;

            CricketDataService.FixtureRefreshResult result = runUpcomingWithFallback(
                    fixturePlan, runBb, runHl, now);
            if (result != null && result.fresh()) {
                anyWorkRan = true;
                fixtureFresh = true;
                fixtureFailures = 0;
                clearRecoveredCooldowns(runBb, runHl, result.unavailableProviders());
                Duration next = fixturePlan.interval() == null ? properties.getEmptyRefresh() : fixturePlan.interval();
                nextFixtureRefreshAt = now.plus(next);
                counter("fixtures_refreshed").increment();
            } else if (result != null) {
                anyWorkRan = true;
                fixtureFailed = true;
                fixtureFailures++;
                Duration next = backoffPolicy.nextDelay(fixtureFailures, result.rateLimited());
                nextFixtureRefreshAt = now.plus(next);
                applyProviderCooldowns(result.unavailableProviders(), result.rateLimited(), now);
                counter("fixtures_failed").increment();
                log.warn("Cricket fixture refresh unavailable (providers={}); next attempt in {}s",
                        result.unavailableProviders(), next.toSeconds());
            } else {
                // Unit test mock fallback when refreshScheduledFixtures returned null
                Duration next = fixturePlan.interval() == null ? properties.getEmptyRefresh() : fixturePlan.interval();
                nextFixtureRefreshAt = now.plus(next);
            }
            if (runHl) {
                hlWindowUsed = true;
            }
            upcomingWindowCursor = (upcomingWindowCursor + 1) % 28;
            persistCheckpoint("sched:upcoming", upcomingWindowCursor, nextFixtureRefreshAt, now,
                    result != null && result.fresh() ? CricketDiscoveryCheckpointService.STATUS_OK
                            : CricketDiscoveryCheckpointService.STATUS_FAILED, null);
        }

        // 3. Completed match discovery & selective scorecard enrichment
        if (!now.isBefore(nextCompletedRefreshAt)) {
            boolean runBb = !isInCooldown(CricketProvider.BIGBALLS, now);
            boolean runHl = !isInCooldown(CricketProvider.HIGHLIGHTLY, now) && hlWindowDue;
            CricketDataService.FixtureRefreshResult result = dataService.refreshCompletedFixtures(
                    properties.getFixturePollLimit(), runBb, runHl);
            if (result != null && result.fresh()) {
                anyWorkRan = true;
                fixtureFresh = true;
                completedFailures = 0;
                clearRecoveredCooldowns(runBb, runHl, result.unavailableProviders());
                nextCompletedRefreshAt = now.plus(properties.getCompletedRefresh());
                counter("completed_refreshed").increment();
            } else if (result != null) {
                anyWorkRan = true;
                fixtureFailed = true;
                completedFailures++;
                Duration next = backoffPolicy.nextDelay(completedFailures, result.rateLimited());
                nextCompletedRefreshAt = now.plus(next);
                applyProviderCooldowns(result.unavailableProviders(), result.rateLimited(), now);
                counter("completed_failed").increment();
            } else {
                nextCompletedRefreshAt = now.plus(properties.getCompletedRefresh());
            }
            if (runHl) {
                hlWindowUsed = true;
            }
            persistCheckpoint("sched:completed", 0, nextCompletedRefreshAt, now,
                    result != null && result.fresh() ? CricketDiscoveryCheckpointService.STATUS_OK
                            : CricketDiscoveryCheckpointService.STATUS_FAILED, null);
        }

        if (hlWindowUsed) {
            nextHighlightlyDiscoveryAt = now.plus(properties.getHighlightlyDiscoveryInterval());
            persistCheckpoint("sched:hl_discovery", 0, nextHighlightlyDiscoveryAt, now,
                    CricketDiscoveryCheckpointService.STATUS_OK, null);
        }

        // 4. Series & league catalogue discovery
        if (!now.isBefore(nextSeriesRefreshAt)) {
            boolean runBb = !isInCooldown(CricketProvider.BIGBALLS, now);
            boolean runHl = !isInCooldown(CricketProvider.HIGHLIGHTLY, now);
            CricketDataService.FixtureRefreshResult result = dataService.refreshSeriesCatalogue(
                    properties.getFixturePollLimit(), seriesCatalogueCursor, runBb, runHl);
            if (result != null && result.fresh()) {
                anyWorkRan = true;
                fixtureFresh = true;
                seriesFailures = 0;
                nextSeriesRefreshAt = now.plus(properties.getSeriesRefresh());
                counter("series_refreshed").increment();
            } else if (result != null) {
                anyWorkRan = true;
                fixtureFailed = true;
                seriesFailures++;
                Duration next = backoffPolicy.nextDelay(seriesFailures, result.rateLimited());
                nextSeriesRefreshAt = now.plus(next);
                applyProviderCooldowns(result.unavailableProviders(), result.rateLimited(), now);
                counter("series_failed").increment();
            } else {
                nextSeriesRefreshAt = now.plus(properties.getSeriesRefresh());
            }
            seriesCatalogueCursor = (seriesCatalogueCursor + 1) % 16;
            persistCheckpoint("sched:series", seriesCatalogueCursor, nextSeriesRefreshAt, now,
                    result != null && result.fresh() ? CricketDiscoveryCheckpointService.STATUS_OK
                            : CricketDiscoveryCheckpointService.STATUS_FAILED, null);
        }

        // 5. Cross-provider reconciliation, stale scheduled reconciliation & completed scorecard recovery
        if (!now.isBefore(nextReconcileAt)) {
            dataService.reconcileRecentMatches();
            dataService.reconcileStaleScheduledMatches(
                    properties.getStaleScheduledGrace(),
                    properties.getStaleScheduledRecheckInterval(),
                    properties.getStaleScheduledLookupsPerRun());
            dataService.recoverCompletedScorecards(properties.getCompletedScorecardRecoveryBatch());
            nextReconcileAt = now.plus(properties.getReconcileInterval());
            persistCheckpoint("sched:reconcile", 0, nextReconcileAt, now,
                    CricketDiscoveryCheckpointService.STATUS_OK, null);
            counter("reconciled").increment();
        }

        // 6. Lowest-priority bounded dataset hydration (standings)
        if (!now.isBefore(nextDatasetHydrationAt) && !isInCooldown(CricketProvider.HIGHLIGHTLY, now)) {
            boolean hydrated = dataService.hydrateSupportingDatasets(
                    datasetHydrationCursor, properties.getFixturePollLimit());
            datasetHydrationCursor = (datasetHydrationCursor + 1) % 32;
            nextDatasetHydrationAt = now.plus(properties.getSeriesRefresh());
            persistCheckpoint("sched:datasets", datasetHydrationCursor, nextDatasetHydrationAt, now,
                    hydrated ? CricketDiscoveryCheckpointService.STATUS_OK
                            : CricketDiscoveryCheckpointService.STATUS_FAILED, null);
        }

        if (liveRan) {
            return liveFresh ? TickResult.REFRESHED_LIVE : TickResult.FAILED_LIVE;
        }
        if (fixtureFresh) {
            return TickResult.REFRESHED_FIXTURES;
        }
        if (fixtureFailed) {
            return TickResult.FAILED_FIXTURES;
        }
        if (!anyWorkRan) {
            counter("not_due").increment();
            return TickResult.NOT_DUE;
        }
        counter("no_action").increment();
        return TickResult.NO_ACTION;
    }

    private void persistCheckpoint(String key, int cursorValue, Instant nextRunAt,
                                   Instant lastRunAt, String status, String error) {
        if (checkpointService != null) {
            checkpointService.saveScheduleCheckpoint(key, cursorValue, nextRunAt, lastRunAt, status, error);
        }
    }

    private CricketDataService.FixtureRefreshResult runUpcomingWithFallback(CricketRefreshPlan fixturePlan,
                                                                          boolean runBb,
                                                                          boolean runHl,
                                                                          Instant now) {
        CricketDataService.FixtureRefreshResult result = dataService.refreshUpcomingDiscovery(
                properties.getFixturePollLimit(), upcomingWindowCursor, runBb, runHl);
        if (result == null) {
            return dataService.refreshScheduledFixtures(properties.getFixturePollLimit());
        }
        return result;
    }

    private boolean isInCooldown(CricketProvider provider, Instant now) {
        return switch (provider) {
            case BIGBALLS -> now.isBefore(bigBallsCooldownUntil);
            case HIGHLIGHTLY -> now.isBefore(highlightlyCooldownUntil);
        };
    }

    private void applyProviderCooldowns(List<String> unavailableProviders, boolean rateLimited, Instant now) {
        if (unavailableProviders == null || unavailableProviders.isEmpty()) {
            return;
        }
        for (String provider : unavailableProviders) {
            if (CricketProvider.BIGBALLS.name().equalsIgnoreCase(provider)) {
                bigBallsFailures++;
                bigBallsCooldownUntil = now.plus(backoffPolicy.nextDelay(bigBallsFailures, rateLimited));
            } else if (CricketProvider.HIGHLIGHTLY.name().equalsIgnoreCase(provider)) {
                highlightlyFailures++;
                highlightlyCooldownUntil = now.plus(backoffPolicy.nextDelay(highlightlyFailures, rateLimited));
            }
        }
    }

    private void clearRecoveredCooldowns(boolean ranBb, boolean ranHl, List<String> unavailableProviders) {
        List<String> failed = unavailableProviders == null ? List.of() : unavailableProviders;
        if (ranBb && !failed.contains(CricketProvider.BIGBALLS.name())) {
            bigBallsFailures = 0;
            bigBallsCooldownUntil = Instant.EPOCH;
        }
        if (ranHl && !failed.contains(CricketProvider.HIGHLIGHTLY.name())) {
            highlightlyFailures = 0;
            highlightlyCooldownUntil = Instant.EPOCH;
        }
    }

    private void maybePurgeRetention(Instant now) {
        if (!properties.isRetentionEnabled() || now.isBefore(nextRetentionAt)) {
            return;
        }
        try {
            CricketRetentionService.RetentionResult result = retentionService.purgeExpired();
            nextRetentionAt = now.plus(properties.getRetentionInterval());
            log.info("Cricket retention purged: liveState={}, scorecards={}, discrepancies={}, usage={}",
                    result.liveStates(), result.scorecards(),
                    result.discrepancies(), result.providerUsage());
        } catch (RuntimeException e) {
            nextRetentionAt = now.plus(properties.getRetentionInterval());
            log.warn("Cricket retention failed: {}", e.getClass().getSimpleName());
        }
    }

    private List<CricketMatchEntity> findActiveEntities() {
        List<CricketMatchEntity> primary =
                matchRepository.findByStatusOrderByScheduledAtAsc(CricketMatchStatus.LIVE.name());
        List<CricketMatchEntity> subStates = matchRepository.findByStatusInOrderByScheduledAtAsc(List.of(
                CricketMatchStatus.INNINGS_BREAK.name(),
                CricketMatchStatus.DELAYED.name(),
                CricketMatchStatus.INTERRUPTED.name(),
                CricketMatchStatus.STUMPS.name()));
        if (subStates == null || subStates.isEmpty()) {
            return primary;
        }
        List<CricketMatchEntity> combined = new ArrayList<>(primary);
        combined.addAll(subStates);
        return combined;
    }

    private List<CricketMatchScheduleState> states(List<CricketMatchEntity> entities) {
        return entities.stream().map(entity -> {
            CricketScore score = parseScore(entity.getScore());
            CricketStatusNormalizer.NormalizedStatus normalized =
                    CricketStatusNormalizer.normalizeStored(entity.getStatus(), entity.getMatchPhase(), score);
            return new CricketMatchScheduleState(entity.getId(), normalized.status(), entity.getScheduledAt(),
                    normalized.phase(), properties.isPrioritySeries(entity.getSeries()));
        }).toList();
    }

    private CricketScore parseScore(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return com.earthpulse.api.cricket.model.CricketScoreValidator.sanitize(
                    SCORE_MAPPER.readValue(json, CricketScore.class));
        } catch (Exception ignored) {
            return null;
        }
    }

    private Counter counter(String outcome) {
        return Counter.builder("cricket.scheduler.ticks")
                .description("Cricket scheduler tick outcomes")
                .tag("outcome", outcome)
                .register(meterRegistry);
    }

    public enum TickResult {
        NO_CREDENTIALS,
        LOCKED,
        NOT_DUE,
        NO_ACTION,
        REFRESHED_LIVE,
        REFRESHED_FIXTURES,
        FAILED_LIVE,
        FAILED_FIXTURES
    }
}

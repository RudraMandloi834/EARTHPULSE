package com.earthpulse.api.discovery.service;

import com.earthpulse.api.collection.entity.CollectionRunEntity;
import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.model.CollectionRunStatus;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.collection.repository.CollectionRunRepository;
import com.earthpulse.api.collection.service.CollectionCoordinator;
import com.earthpulse.api.collection.service.CollectionLeaseService;
import com.earthpulse.api.discovery.dto.FirstPartyCollectionStatusDto;
import com.earthpulse.api.discovery.dto.FirstPartyFeedResponse;
import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.discovery.dto.PersonalizedFeedResponse;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.entity.ProcessingRunEntity;
import com.earthpulse.api.processing.model.ArticlesProcessedEvent;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.processing.repository.ProcessingRunRepository;
import com.earthpulse.api.processing.service.ProcessingLeaseService;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * First-party Global News feed orchestrator reusing Phase 13N discovery ranking
 * and Phase 13G/13H/13I publisher & pipeline telemetry without duplicating ranking logic.
 */
@Service
public class FirstPartyFeedService {

    private static final Duration STATUS_CACHE_TTL = Duration.ofSeconds(15);

    private final PersonalizedDiscoveryService discoveryService;
    private final PublisherRepository publisherRepository;
    private final PublisherSourceRepository sourceRepository;
    private final CollectedArticleRepository collectedRepository;
    private final ProcessedArticleRepository processedRepository;
    private final CollectionRunRepository collectionRunRepository;
    private final ProcessingRunRepository processingRunRepository;
    private final CollectionLeaseService collectionLeaseService;
    private final ProcessingLeaseService processingLeaseService;
    private final CollectionCoordinator collectionCoordinator;

    private record CachedStatus(
            FirstPartyCollectionStatusDto status,
            Instant cachedAt,
            Instant checkedAt,
            Instant latestProcessedAt
    ) {}
    private final AtomicReference<CachedStatus> cachedStatusRef = new AtomicReference<>();

    @Autowired
    public FirstPartyFeedService(
            PersonalizedDiscoveryService discoveryService,
            @Autowired(required = false) PublisherRepository publisherRepository,
            @Autowired(required = false) PublisherSourceRepository sourceRepository,
            @Autowired(required = false) CollectedArticleRepository collectedRepository,
            @Autowired(required = false) ProcessedArticleRepository processedRepository,
            @Autowired(required = false) CollectionRunRepository collectionRunRepository,
            @Autowired(required = false) ProcessingRunRepository processingRunRepository,
            @Autowired(required = false) CollectionLeaseService collectionLeaseService,
            @Autowired(required = false) ProcessingLeaseService processingLeaseService,
            @Autowired(required = false) CollectionCoordinator collectionCoordinator
    ) {
        this.discoveryService = discoveryService;
        this.publisherRepository = publisherRepository;
        this.sourceRepository = sourceRepository;
        this.collectedRepository = collectedRepository;
        this.processedRepository = processedRepository;
        this.collectionRunRepository = collectionRunRepository;
        this.processingRunRepository = processingRunRepository;
        this.collectionLeaseService = collectionLeaseService;
        this.processingLeaseService = processingLeaseService;
        this.collectionCoordinator = collectionCoordinator;
    }

    /**
     * Queries the first-party feed delegating ranking, filtering, deduplication, and
     * optional personalization cleanly to PersonalizedDiscoveryService.
     */
    @Transactional(readOnly = true)
    public FirstPartyFeedResponse getFeed(PersonalizedDiscoveryRequest request) {
        PersonalizedFeedResponse feed = discoveryService.discoverFeed(request);
        return attachCollectionStatus(feed);
    }

    /**
     * Queries first-party PostgreSQL + PostGIS processed news strictly for a selected location
     * (LOCAL &gt; REGIONAL &gt; NATIONAL), with zero GDELT fallback.
     */
    @Transactional(readOnly = true)
    public FirstPartyFeedResponse getLocationFeed(
            String city,
            String region,
            String country,
            String countryCode,
            Double lat,
            Double lon,
            Double radiusKm,
            String timeRange,
            String topic,
            java.util.List<String> interests,
            boolean personalized,
            int page,
            int size
    ) {
        PersonalizedFeedResponse feed = discoveryService.discoverLocationFeed(
                city, region, country, countryCode, lat, lon, radiusKm,
                timeRange, topic, interests, personalized, page, size
        );
        return attachCollectionStatus(feed);
    }

    private FirstPartyFeedResponse attachCollectionStatus(PersonalizedFeedResponse feed) {
        FirstPartyCollectionStatusDto statusDto = getCollectionStatus();

        String feedStatus = feed.status();
        if ("EMPTY".equalsIgnoreCase(feedStatus) && statusDto.totalProcessedArticles() > 0) {
            feedStatus = "NO_MATCHES";
        }

        return new FirstPartyFeedResponse(
                feedStatus,
                FirstPartyFeedResponse.ATTRIBUTION_FIRST_PARTY,
                feed.mode(),
                feed.sortBy(),
                feed.timeRange(),
                feed.personalizationApplied(),
                feed.chronologicalOrderPreserved(),
                feed.page(),
                feed.size(),
                feed.totalElements(),
                feed.totalPages(),
                feed.isFirst(),
                feed.isLast(),
                feed.deduplicatedCount(),
                feed.items(),
                statusDto,
                feed.validationWarnings(),
                feed.factualIntegrityNotice(),
                Instant.now()
        );
    }

    /**
     * Computes truthful publisher coverage and collection/processing health status in UTC.
     */
    @Transactional(readOnly = true)
    public FirstPartyCollectionStatusDto getCollectionStatus() {
        CachedStatus cached = cachedStatusRef.get();
        Instant now = Instant.now();
        if (cached != null && Duration.between(cached.cachedAt(), now).compareTo(STATUS_CACHE_TTL) < 0) {
            boolean cacheStillMatchesDb = true;
            if (Duration.between(cached.checkedAt(), now).toSeconds() >= 5) {
                try {
                    long dbCount = (processedRepository != null) ? processedRepository.count() : cached.status().totalProcessedArticles();
                    Instant dbLatestProc = (processedRepository != null) ? processedRepository.findLatestProcessedAt().orElse(null) : null;
                    Instant dbLatestRun = (collectionRunRepository != null)
                            ? collectionRunRepository.findTopByOrderByStartedAtDesc().map(CollectionRunEntity::getStartedAt).orElse(null)
                            : cached.status().lastWorkflowExecutedAt();

                    boolean processedChanged = dbCount != cached.status().totalProcessedArticles()
                            || (dbLatestProc != null && !dbLatestProc.equals(cached.latestProcessedAt()));
                    boolean runChanged = (dbLatestRun != null && !dbLatestRun.equals(cached.status().lastWorkflowExecutedAt()));

                    if (processedChanged || runChanged) {
                        cacheStillMatchesDb = false;
                    } else {
                        cachedStatusRef.compareAndSet(cached, new CachedStatus(cached.status(), cached.cachedAt(), now, cached.latestProcessedAt()));
                    }
                } catch (Exception ignored) {}
            }
            if (cacheStillMatchesDb) {
                return cached.status();
            }
        }

        long activePublishers = (publisherRepository != null) ? publisherRepository.countByActive(true) : 0L;
        long allowedPublishers = (publisherRepository != null) ? publisherRepository.countByEligibilityStatus(PolicyEligibility.ALLOWED) : 0L;
        long totalSources = (sourceRepository != null) ? sourceRepository.count() : 0L;
        long healthySources = (sourceRepository != null) ? sourceRepository.countByHealthStatus(HealthStatus.HEALTHY) : 0L;
        long totalCollected = (collectedRepository != null) ? collectedRepository.count() : 0L;
        long totalProcessed = (processedRepository != null) ? processedRepository.count() : 0L;
        long pendingProcessing = (processingLeaseService != null)
                ? processingLeaseService.countDueArticles()
                : ((collectedRepository != null) ? collectedRepository.countDueForProcessing(now) : 0L);
        long failedProcessing = (processedRepository != null) ? processedRepository.countByProcessingStatus("FAILED") : 0L;
        long dueSources = 0L;
        if (collectionLeaseService != null) {
            dueSources = collectionLeaseService.countDueSources();
        } else if (sourceRepository != null) {
            dueSources = sourceRepository.countDueSources(now);
        }

        Instant latestPub = (processedRepository != null)
                ? processedRepository.findLatestPublishedAt().orElse(null)
                : null;
        Instant latestProcTimestamp = null;
        if (processedRepository != null) {
            try {
                latestProcTimestamp = processedRepository.findLatestProcessedAt().orElse(null);
            } catch (Exception ignored) {}
        }

        Instant lastWorkflowAt = null;
        Instant lastCollAt = null;
        Long lastCollDurationMs = null;
        String lastCollStatus = "NEVER_RUN";
        String lastCollMode = null;
        String lastCollWorker = null;
        int lastSucceededSources = 0;
        int lastFailedSources = 0;
        String lastCollError = null;
        if (collectionRunRepository != null) {
            try {
                Optional<CollectionRunEntity> latestColl =
                        collectionRunRepository.findTopByExecutionModeOrderByStartedAtDesc(CollectionExecutionMode.SCHEDULED);
                if (latestColl.isEmpty()) {
                    // Backward compatible fallback for older databases that only recorded
                    // SCHEDULED_BATCH rows before the RSS collector split.
                    latestColl = collectionRunRepository.findTopByOrderByStartedAtDesc();
                }
                if (latestColl.isPresent()) {
                    CollectionRunEntity run = latestColl.get();
                    lastWorkflowAt = run.getStartedAt();
                    lastCollStatus = run.getStatus() != null ? run.getStatus().name() : "UNKNOWN";
                    lastCollMode = run.getExecutionMode() != null ? run.getExecutionMode().name() : null;
                    lastCollWorker = run.getWorkerId();
                    lastSucceededSources = run.getSourcesSucceeded();
                    lastFailedSources = run.getSourcesFailed();
                    lastCollError = run.getErrorSummary();
                    if (run.getStatus() == CollectionRunStatus.COMPLETED) {
                        lastCollAt = run.getFinishedAt() != null ? run.getFinishedAt() : run.getStartedAt();
                        lastCollDurationMs = run.getDurationMs();
                    }
                }
                if (lastCollAt == null) {
                    Optional<CollectionRunEntity> lastOk =
                            collectionRunRepository.findTopByExecutionModeAndStatusOrderByStartedAtDesc(
                                    CollectionExecutionMode.SCHEDULED, CollectionRunStatus.COMPLETED);
                    if (lastOk.isEmpty()) {
                        lastOk = collectionRunRepository.findTopByStatusOrderByStartedAtDesc(CollectionRunStatus.COMPLETED);
                    }
                    if (lastOk.isPresent()) {
                        CollectionRunEntity okRun = lastOk.get();
                        lastCollAt = okRun.getFinishedAt() != null ? okRun.getFinishedAt() : okRun.getStartedAt();
                        lastCollDurationMs = okRun.getDurationMs();
                    }
                }
            } catch (Exception e) {
                lastCollStatus = "TELEMETRY_WARN";
                lastCollError = e.getMessage();
            }
        }

        Instant lastProcAt = null;
        Long lastProcLatencySec = null;
        if (processingRunRepository != null) {
            try {
                Optional<ProcessingRunEntity> latestProc = processingRunRepository.findTopByOrderByStartedAtDesc();
                if (latestProc.isPresent()) {
                    ProcessingRunEntity run = latestProc.get();
                    lastProcAt = run.getFinishedAt() != null ? run.getFinishedAt() : run.getStartedAt();
                    if (run.getDurationMs() != null) {
                        lastProcLatencySec = Math.max(0L, run.getDurationMs() / 1000L);
                    }
                }
            } catch (Exception ignored) {
                // Keep telemetry resilient if legacy processing run row fails deserialization
            }
        }
        if (lastProcLatencySec == null && lastCollAt != null && lastProcAt != null && !lastProcAt.isBefore(lastCollAt)) {
            lastProcLatencySec = Duration.between(lastCollAt, lastProcAt).toSeconds();
        }

        Long latestArticleAgeMinutes = (latestPub != null)
                ? Math.max(0L, Duration.between(latestPub, now).toMinutes())
                : null;
        Long recentMedianPubToCollectSec = computeRecentMedianPublishToCollectSeconds(now);

        boolean inProgress = (collectionCoordinator != null && collectionCoordinator.isRunning());
        boolean delayed = pendingProcessing > 0;
        String freshness = computeFreshness(
                latestPub,
                totalProcessed,
                failedProcessing,
                lastCollStatus,
                lastCollAt,
                dueSources,
                now
        );

        String notice = String.format(
                "%d policy-verified (ALLOWED) publishers actively polled out of %d registered sources; coverage reflects configured sources, not all global media.",
                allowedPublishers,
                activePublishers
        );

        FirstPartyCollectionStatusDto dto = new FirstPartyCollectionStatusDto(
                activePublishers,
                allowedPublishers,
                healthySources,
                totalSources,
                totalCollected,
                totalProcessed,
                pendingProcessing,
                failedProcessing,
                lastWorkflowAt,
                lastCollAt,
                lastProcAt,
                latestPub,
                freshness,
                lastCollStatus,
                lastCollMode,
                lastCollWorker,
                lastSucceededSources,
                lastFailedSources,
                dueSources,
                lastCollError,
                inProgress,
                delayed,
                notice,
                latestArticleAgeMinutes,
                lastCollDurationMs,
                lastProcLatencySec,
                recentMedianPubToCollectSec
        );

        cachedStatusRef.set(new CachedStatus(dto, now, now, latestProcTimestamp));
        return dto;
    }

    @EventListener
    public void onArticlesProcessed(ArticlesProcessedEvent event) {
        invalidateCache();
    }

    public void invalidateCache() {
        cachedStatusRef.set(null);
    }

    private Long computeRecentMedianPublishToCollectSeconds(Instant now) {
        if (processedRepository == null) return null;
        try {
            Instant windowStart = now.minus(6, ChronoUnit.HOURS);
            List<ProcessedArticleEntity> samples = processedRepository.findRecentExactTimestampsAfter(
                    windowStart, PageRequest.of(0, 60)
            );
            if (samples == null || samples.isEmpty()) return null;

            List<Long> lags = new ArrayList<>();
            for (ProcessedArticleEntity pa : samples) {
                Instant pub = pa.getNormalizedPublishedAt();
                Instant coll = (pa.getCollectedArticle() != null) ? pa.getCollectedArticle().getCollectedAt() : null;
                if (pub != null && coll != null && !coll.isBefore(pub)) {
                    lags.add(Duration.between(pub, coll).toSeconds());
                }
            }
            if (lags.isEmpty()) return null;
            Collections.sort(lags);
            return lags.get(lags.size() / 2);
        } catch (Exception ignored) {
            return null;
        }
    }

    private static final long STALE_COLLECTION_THRESHOLD_HOURS = 2L;

    private String computeFreshness(
            Instant latestPublishedAt,
            long totalProcessed,
            long failedProcessing,
            String lastCollectionStatus,
            Instant lastCollectionAt,
            long dueSources,
            Instant now
    ) {
        boolean latestRunErrored = "FAILED".equalsIgnoreCase(lastCollectionStatus)
                || "TIMED_OUT".equalsIgnoreCase(lastCollectionStatus)
                || "TELEMETRY_WARN".equalsIgnoreCase(lastCollectionStatus);

        if (totalProcessed == 0) {
            return latestRunErrored ? "ERROR" : "UNOBSERVED";
        }
        if (latestPublishedAt == null) {
            return latestRunErrored ? "ERROR" : "UNOBSERVED";
        }
        if (failedProcessing > 0 && failedProcessing >= totalProcessed) {
            return "ERROR";
        }
        if (dueSources > 0 && (lastCollectionAt == null
                || Duration.between(lastCollectionAt, now).toHours() >= STALE_COLLECTION_THRESHOLD_HOURS)) {
            return latestRunErrored ? "ERROR" : "STALE";
        }
        long hours = Math.max(0L, Duration.between(latestPublishedAt, now).toHours());
        if (hours < 24) return "FRESH";
        if (hours < 72) return "RECENT";
        return latestRunErrored ? "ERROR" : "STALE";
    }
}

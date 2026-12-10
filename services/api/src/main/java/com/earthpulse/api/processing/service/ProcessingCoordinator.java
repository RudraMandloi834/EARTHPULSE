package com.earthpulse.api.processing.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.ProcessingRunMetricsDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.entity.ProcessingRunEntity;
import com.earthpulse.api.processing.stage.DuplicateSyndicationStage;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * High-performance coordinator for the Phase 13I News Processing & Intelligence Pipeline.
 * Orchestrates bounded batch execution, distributed SKIP LOCKED leases, fault isolation,
 * and high-veracity run reporting.
 */
@Service
public class ProcessingCoordinator {

    private static final Logger log = LoggerFactory.getLogger(ProcessingCoordinator.class);

    private final ProcessingProperties properties;
    private final ProcessingLeaseService leaseService;
    private final ProcessingMetricsService metricsService;
    private final NewsProcessingPipeline pipeline;
    private final PublisherRepository publisherRepository;
    private final CollectedArticleRepository collectedRepository;
    private final ApplicationEventPublisher eventPublisher;

    private final String workerId = "proc-worker-" + UUID.randomUUID().toString().substring(0, 8);
    private final AtomicBoolean runningContinuous = new AtomicBoolean(false);
    private Thread continuousThread;

    public ProcessingCoordinator(
            ProcessingProperties properties,
            ProcessingLeaseService leaseService,
            ProcessingMetricsService metricsService,
            NewsProcessingPipeline pipeline,
            PublisherRepository publisherRepository,
            CollectedArticleRepository collectedRepository
    ) {
        this(properties, leaseService, metricsService, pipeline, publisherRepository, collectedRepository, null);
    }

    @Autowired
    public ProcessingCoordinator(
            ProcessingProperties properties,
            ProcessingLeaseService leaseService,
            ProcessingMetricsService metricsService,
            NewsProcessingPipeline pipeline,
            PublisherRepository publisherRepository,
            CollectedArticleRepository collectedRepository,
            @Autowired(required = false) ApplicationEventPublisher eventPublisher
    ) {
        this.properties = properties;
        this.leaseService = leaseService;
        this.metricsService = metricsService;
        this.pipeline = pipeline;
        this.publisherRepository = publisherRepository;
        this.collectedRepository = collectedRepository;
        this.eventPublisher = eventPublisher;
    }

    /**
     * Drains all due collected articles sequentially across bounded batches until none remain or deadline approaches.
     * Reused across scheduled CollectionRunner and standalone ProcessingRunner invocations.
     */
    public int drainAllDueBatches(int batchSize, int maxDurationSeconds, int maxRounds) {
        int effectiveRounds = Math.max(1, maxRounds);
        int effectiveMaxSec = maxDurationSeconds > 0 ? maxDurationSeconds : properties.getMaxExecutionDurationSeconds();
        long deadlineMs = System.currentTimeMillis() + (effectiveMaxSec * 1000L);
        int totalProcessed = 0;

        for (int round = 0; round < effectiveRounds && System.currentTimeMillis() < deadlineMs - 2000L; round++) {
            int remainingSec = (int) Math.max(5L, (deadlineMs - System.currentTimeMillis()) / 1000L);
            ProcessingRunMetricsDto metrics = runProcessingBatch(batchSize, remainingSec);
            if (metrics == null || metrics.articlesClaimed() == 0) {
                break;
            }
            totalProcessed += metrics.articlesProcessed();
        }
        return totalProcessed;
    }

    /**
     * Executes a single bounded batch of unprocessed articles.
     *
     * @param batchSize          maximum number of articles to claim and process
     * @param maxDurationSeconds maximum allowable execution time before graceful cutoff
     * @return Execution metrics and telemetry snapshot
     */
    public ProcessingRunMetricsDto runProcessingBatch(int batchSize, int maxDurationSeconds) {
        int effectiveBatchSize = batchSize > 0 ? batchSize : properties.getBatchSize();
        int effectiveMaxDuration = maxDurationSeconds > 0 ? maxDurationSeconds : properties.getMaxExecutionDurationSeconds();
        long maxDurationMs = effectiveMaxDuration * 1000L;
        long startTime = System.currentTimeMillis();

        log.info("Starting processing batch with worker: {}, batchSize: {}, maxDuration: {}s",
                workerId, effectiveBatchSize, effectiveMaxDuration);

        // 1. Claim batch of due articles via SKIP LOCKED
        List<CollectedArticleEntity> claimed = leaseService.claimDueArticles(workerId, effectiveBatchSize);
        if (claimed.isEmpty()) {
            log.info("No articles currently due for processing. Batch complete.");
            return null;
        }

        log.info("Claimed {} articles for processing batch.", claimed.size());

        // 2. Start run tracking
        ProcessingRunEntity runRecord = metricsService.startRun(workerId, claimed.size());
        UUID runId = runRecord.getId();

        int processedCount = 0;
        int failedCount = 0;
        int reviewRequiredCount = 0;
        int syndicatedCount = 0;
        StringBuilder errorSummary = new StringBuilder();

        Map<UUID, PublisherEntity> publisherCache = new ConcurrentHashMap<>();
        List<CollectedArticleEntity> unprocessedClaimed = new ArrayList<>();
        DuplicateSyndicationStage.SyndicationBatchContext syndicationContext = null;
        try {
            syndicationContext = pipeline.loadSyndicationBatchContext(Instant.now());
            log.info("Loaded batch syndication context: {} recent candidate headlines", syndicationContext.size());
        } catch (Exception ex) {
            log.debug("Falling back to per-article syndication lookup: {}", ex.getMessage());
        }

        // 3. Process claimed articles iteratively
        for (int i = 0; i < claimed.size(); i++) {
            CollectedArticleEntity rawArticle = claimed.get(i);

            // Time budget enforcement
            long elapsed = System.currentTimeMillis() - startTime;
            if (elapsed >= maxDurationMs) {
                log.warn("Processing batch reached time budget cutoff ({}ms elapsed). Yielding remaining {} articles.",
                        elapsed, claimed.size() - i);
                unprocessedClaimed.addAll(claimed.subList(i, claimed.size()));
                break;
            }

            try {
                // Fetch publisher if available
                PublisherEntity publisher = null;
                if (rawArticle.getPublisherId() != null) {
                    publisher = publisherCache.computeIfAbsent(
                            rawArticle.getPublisherId(),
                            id -> publisherRepository.findById(id).orElse(null)
                    );
                }

                // Execute 6-stage pipeline reusing shared batch syndication context when available
                ProcessedArticleEntity processed = syndicationContext != null
                        ? pipeline.processArticle(rawArticle, publisher, syndicationContext)
                        : pipeline.processArticle(rawArticle, publisher);

                processedCount++;
                if ("REVIEW_REQUIRED".equalsIgnoreCase(processed.getProcessingStatus())) {
                    reviewRequiredCount++;
                }
                if (processed.isSyndicated()) {
                    syndicatedCount++;
                }

            } catch (Exception e) {
                failedCount++;
                String errMsg = String.format("Article %s [%s] failed: %s",
                        rawArticle.getId(), rawArticle.getTitle(), e.getMessage());
                log.error(errMsg, e);

                if (errorSummary.length() > 0) {
                    errorSummary.append("; ");
                }
                errorSummary.append(errMsg);

                // Safely update article status to FAILED and clear lease
                try {
                    rawArticle.setProcessingStatus("FAILED");
                    rawArticle.setProcessingLeaseId(null);
                    rawArticle.setProcessingLeaseExpiresAt(null);
                    rawArticle.setProcessedAt(Instant.now());
                    collectedRepository.save(rawArticle);
                } catch (Exception ex) {
                    log.error("Failed to persist FAILED status for article {}", rawArticle.getId(), ex);
                }
            }
        }

        // 4. Bulk release leases on unprocessed articles from time cutoff
        if (!unprocessedClaimed.isEmpty()) {
            List<UUID> remainderIds = unprocessedClaimed.stream()
                    .map(CollectedArticleEntity::getId)
                    .toList();
            try {
                leaseService.releaseLeases(remainderIds, workerId);
            } catch (Exception e) {
                log.warn("Failed bulk lease release for {} remainder articles: {}", remainderIds.size(), e.getMessage());
            }
        }

        // 5. Finalize run status
        String finalStatus = "COMPLETED";
        if (failedCount > 0 && processedCount == 0) {
            finalStatus = "FAILED";
        } else if (failedCount > 0) {
            finalStatus = "PARTIAL_SUCCESS";
        }

        ProcessingRunEntity completedRun = metricsService.completeRun(
                runId,
                finalStatus,
                processedCount,
                failedCount,
                reviewRequiredCount,
                syndicatedCount,
                errorSummary.length() > 0 ? errorSummary.toString() : null
        );

        if (processedCount > 0 && eventPublisher != null) {
            eventPublisher.publishEvent(
                    new com.earthpulse.api.processing.model.ArticlesProcessedEvent(
                            processedCount,
                            java.time.Instant.now()
                    )
            );
        }

        if (completedRun != null) {
            metricsService.printConsoleSummary(completedRun);
            return ProcessingRunMetricsDto.fromEntity(completedRun);
        }

        return null;
    }

    /**
     * Starts continuous processing in a background worker thread.
     */
    public synchronized void startContinuousWorker() {
        if (runningContinuous.get()) {
            log.info("Continuous processing worker already running.");
            return;
        }

        runningContinuous.set(true);
        continuousThread = new Thread(() -> {
            log.info("Continuous processing worker thread started: {}", workerId);
            while (runningContinuous.get()) {
                try {
                    long dueCount = leaseService.countDueArticles();
                    if (dueCount > 0) {
                        runProcessingBatch(properties.getBatchSize(), properties.getMaxExecutionDurationSeconds());
                    } else {
                        Thread.sleep(properties.getPollIntervalMs());
                    }
                } catch (InterruptedException e) {
                    log.info("Continuous processing worker thread interrupted.");
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    log.error("Unexpected error in continuous processing worker loop: {}", e.getMessage(), e);
                    try {
                        Thread.sleep(properties.getPollIntervalMs());
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            log.info("Continuous processing worker thread stopped: {}", workerId);
        }, "earthpulse-processing-worker");

        continuousThread.setDaemon(true);
        continuousThread.start();
    }

    /**
     * Stops continuous worker loop.
     */
    public synchronized void stopContinuousWorker() {
        if (!runningContinuous.get()) return;
        runningContinuous.set(false);
        if (continuousThread != null) {
            continuousThread.interrupt();
        }
    }

    /**
     * Releases any active leases held by this worker on JVM shutdown.
     */
    @PreDestroy
    public void cleanup() {
        stopContinuousWorker();
        try {
            leaseService.releaseAllLeasesForWorker(workerId);
        } catch (Exception e) {
            log.warn("Error releasing processing leases during shutdown: {}", e.getMessage());
        }
    }

    public String getWorkerId() {
        return workerId;
    }

    public boolean isRunningContinuous() {
        return runningContinuous.get();
    }
}

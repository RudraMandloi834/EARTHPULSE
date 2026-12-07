package com.earthpulse.api.collection.service;

import com.earthpulse.api.collection.CollectionProperties;
import com.earthpulse.api.collection.dto.FetchResult;
import com.earthpulse.api.collection.entity.CollectionRunEntity;
import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.model.CollectionRunStatus;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.service.ProcessingCoordinator;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Coordinates and orchestrates independent news collection execution batches.
 * Enforces global concurrency and per-domain rate limits, executes bounded batch workloads,
 * updates checkpoints and adaptive schedules, and tracks full observability metrics.
 */
@Service
public class CollectionCoordinator {

    private static final Logger log = LoggerFactory.getLogger(CollectionCoordinator.class);

    private final CollectionProperties properties;
    private final CollectionLeaseService leaseService;
    private final PublisherSourceFetcher sourceFetcher;
    private final CollectionResultProcessor resultProcessor;
    private final CollectionScheduler scheduler;
    private final CollectionMetricsService metricsService;
    private final PublisherSourceRepository sourceRepository;
    private final PublisherRepository publisherRepository;
    private final ProcessingCoordinator processingCoordinator;
    private final ProcessingProperties processingProperties;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile String currentWorkerId = null;

    public CollectionCoordinator(
            CollectionProperties properties,
            CollectionLeaseService leaseService,
            PublisherSourceFetcher sourceFetcher,
            CollectionResultProcessor resultProcessor,
            CollectionScheduler scheduler,
            CollectionMetricsService metricsService,
            PublisherSourceRepository sourceRepository,
            PublisherRepository publisherRepository
    ) {
        this(properties, leaseService, sourceFetcher, resultProcessor, scheduler, metricsService, sourceRepository, publisherRepository, null, null);
    }

    @Autowired
    public CollectionCoordinator(
            CollectionProperties properties,
            CollectionLeaseService leaseService,
            PublisherSourceFetcher sourceFetcher,
            CollectionResultProcessor resultProcessor,
            CollectionScheduler scheduler,
            CollectionMetricsService metricsService,
            PublisherSourceRepository sourceRepository,
            PublisherRepository publisherRepository,
            @Autowired(required = false) ProcessingCoordinator processingCoordinator,
            @Autowired(required = false) ProcessingProperties processingProperties
    ) {
        this.properties = properties;
        this.leaseService = leaseService;
        this.sourceFetcher = sourceFetcher;
        this.resultProcessor = resultProcessor;
        this.scheduler = scheduler;
        this.metricsService = metricsService;
        this.sourceRepository = sourceRepository;
        this.publisherRepository = publisherRepository;
        this.processingCoordinator = processingCoordinator;
        this.processingProperties = processingProperties;
    }

    /**
     * Executes a bounded batch collection run. Designed for GitHub Actions scheduled execution
     * or single-batch CLI triggers.
     */
    public CollectionRunEntity runScheduledBatch(int batchSize, int maxDurationSeconds) {
        String workerId = resolveWorkerId();
        this.currentWorkerId = workerId;
        long startTime = System.currentTimeMillis();
        long deadlineMs = startTime + (maxDurationSeconds * 1000L);

        long dueCount = leaseService.countDueSources();
        CollectionRunEntity run = metricsService.startRun(CollectionExecutionMode.SCHEDULED, workerId, (int) dueCount);

        List<PublisherSourceEntity> sources = leaseService.claimDueSources(workerId, batchSize);
        if (sources.isEmpty()) {
            log.info("No sources due for collection. Exiting run cleanly.");
            CollectionRunEntity completed = metricsService.completeRun(
                    run.getId(), CollectionRunStatus.COMPLETED,
                    0, 0, 0, 0, 0, 0, 0, "No sources due for collection"
            );
            metricsService.printConsoleSummary(completed, 0, 0);
            return completed;
        }

        log.info("Worker [{}] claimed {} sources for collection batch (due: {}).", workerId, sources.size(), dueCount);

        // Concurrency controls
        int threadPoolSize = Math.max(1, properties.getGlobalConcurrency());
        ExecutorService executor = Executors.newFixedThreadPool(threadPoolSize);
        ConcurrentHashMap<String, Semaphore> domainSemaphores = new ConcurrentHashMap<>();

        AtomicInteger attempted = new AtomicInteger(0);
        AtomicInteger succeeded = new AtomicInteger(0);
        AtomicInteger notModified = new AtomicInteger(0);
        AtomicInteger failed = new AtomicInteger(0);
        AtomicInteger discovered = new AtomicInteger(0);
        AtomicInteger accepted = new AtomicInteger(0);
        AtomicInteger duplicate = new AtomicInteger(0);
        AtomicLong totalFetchDuration = new AtomicLong(0);
        AtomicLong maxFetchDuration = new AtomicLong(0);
        ConcurrentLinkedQueue<String> errors = new ConcurrentLinkedQueue<>();
        AtomicBoolean timedOut = new AtomicBoolean(false);

        List<Future<?>> futures = new CopyOnWriteArrayList<>();

        for (PublisherSourceEntity source : sources) {
            Future<?> future = executor.submit(() -> {
                // Check if time budget is exhausted (reserve 5s safety cushion)
                if (System.currentTimeMillis() >= deadlineMs - 5000L) {
                    timedOut.set(true);
                    leaseService.releaseLease(source.getId(), workerId);
                    return;
                }

                String domain = extractDomain(source.getSourceUrl());
                Semaphore domainSemaphore = domainSemaphores.computeIfAbsent(
                        domain, d -> new Semaphore(properties.getPerDomainConcurrency())
                );

                boolean acquired = false;
                try {
                    acquired = domainSemaphore.tryAcquire(properties.getReadTimeoutMs(), TimeUnit.MILLISECONDS);
                    if (!acquired) {
                        log.warn("Domain concurrency limit reached for domain [{}] on source [{}]; skipping this round.", domain, source.getId());
                        leaseService.releaseLease(source.getId(), workerId);
                        return;
                    }

                    FetchResult result = sourceFetcher.fetchSource(source);
                    attempted.incrementAndGet();
                    totalFetchDuration.addAndGet(result.durationMs());
                    maxFetchDuration.updateAndGet(curr -> Math.max(curr, result.durationMs()));

                    int acceptedForSource = -1;
                    if (result.status() == FetchResult.FetchStatus.SUCCESS) {
                        succeeded.incrementAndGet();
                        PublisherEntity publisher = source.getPublisher() != null ? source.getPublisher()
                                : (source.getPublisherId() != null ? publisherRepository.findById(source.getPublisherId()).orElse(null) : null);
                        CollectionResultProcessor.ProcessingResult procRes = resultProcessor.processAndPersist(publisher, source, result.items());
                        acceptedForSource = procRes.acceptedCount();
                        discovered.addAndGet(procRes.discoveredCount());
                        accepted.addAndGet(acceptedForSource);
                        duplicate.addAndGet(procRes.duplicateCount());
                    } else if (result.status() == FetchResult.FetchStatus.NOT_MODIFIED) {
                        notModified.incrementAndGet();
                    } else {
                        failed.incrementAndGet();
                        if (result.errorMessage() != null) {
                            errors.add(source.getId() + ": " + result.errorMessage());
                        }
                    }

                    // Update scheduling checkpoints and health using newly accepted article yield
                    scheduler.updateSchedulingAfterFetch(source, result, acceptedForSource);

                    // Clear lease fields upon successful completion
                    source.setLeaseId(null);
                    source.setLeaseAcquiredAt(null);
                    source.setLeaseExpiresAt(null);
                    sourceRepository.save(source);

                } catch (Exception e) {
                    failed.incrementAndGet();
                    errors.add(source.getId() + " exception: " + e.getMessage());
                    log.error("Error collecting source {}: {}", source.getId(), e.getMessage(), e);
                    leaseService.releaseLease(source.getId(), workerId);
                } finally {
                    if (acquired) {
                        domainSemaphore.release();
                    }
                }
            });
            futures.add(future);
        }

        // Wait for all tasks to complete or time out
        executor.shutdown();
        long remainingBudgetMs = Math.max(1000L, deadlineMs - System.currentTimeMillis());
        try {
            boolean terminated = executor.awaitTermination(remainingBudgetMs, TimeUnit.MILLISECONDS);
            if (!terminated) {
                timedOut.set(true);
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            timedOut.set(true);
            executor.shutdownNow();
        }

        // Clean up any lingering leases held by this worker
        leaseService.releaseAllLeasesForWorker(workerId);

        // Compute metrics
        int attemptedCount = attempted.get();
        long avgFetch = attemptedCount > 0 ? (totalFetchDuration.get() / attemptedCount) : 0;
        long maxFetch = maxFetchDuration.get();
        String errorSummary = errors.isEmpty() ? null : String.join("; ", errors.stream().limit(5).toList());

        CollectionRunStatus finalStatus = timedOut.get()
                ? CollectionRunStatus.TIMED_OUT
                : (attemptedCount > 0 && succeeded.get() == 0 && notModified.get() == 0 && failed.get() > 0)
                        ? CollectionRunStatus.FAILED
                        : CollectionRunStatus.COMPLETED;

        CollectionRunEntity completed = metricsService.completeRun(
                run.getId(),
                finalStatus,
                attemptedCount,
                succeeded.get(),
                notModified.get(),
                failed.get(),
                discovered.get(),
                accepted.get(),
                duplicate.get(),
                errorSummary
        );

        metricsService.printConsoleSummary(completed, avgFetch, maxFetch);
        return completed;
    }

    /**
     * Executes one iteration of the continuous collection loop.
     * Skips creating empty collection_runs records when no sources are due, and optionally
     * drains newly collected articles into processed_articles right after collection.
     */
    public boolean runContinuousTick() {
        long dueCount = leaseService.countDueSources();
        if (dueCount <= 0) {
            return false;
        }
        CollectionRunEntity completed = runScheduledBatch(
                properties.getBatchSize(),
                properties.getMaxExecutionDurationSeconds()
        );
        if (properties.isRunProcessingAfterCollection()
                && processingCoordinator != null
                && completed != null
                && completed.getArticlesAccepted() > 0) {
            int batch = (processingProperties != null) ? processingProperties.getBatchSize() : 50;
            int maxSec = (processingProperties != null) ? processingProperties.getMaxExecutionDurationSeconds() : 180;
            processingCoordinator.drainAllDueBatches(batch, maxSec, 10);
        }
        return true;
    }

    /**
     * Executes the persistent collection loop for background worker mode (local dev / Render Background Worker).
     */
    public void runContinuousLoop() {
        running.set(true);
        log.info("Starting continuous news collection worker loop (poll interval: {}ms)...", properties.getPollIntervalMs());

        while (running.get() && !Thread.currentThread().isInterrupted()) {
            try {
                runContinuousTick();
                Thread.sleep(properties.getPollIntervalMs());
            } catch (InterruptedException e) {
                log.info("Continuous news collection loop interrupted.");
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.error("Unhandled exception in continuous news collection loop: {}", e.getMessage(), e);
                try {
                    Thread.sleep(5000); // Backoff before retrying continuous loop
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }

        log.info("Continuous news collection worker loop stopped.");
    }

    /**
     * Signals the continuous worker loop to stop gracefully.
     */
    public void stop() {
        running.set(false);
    }

    public boolean isRunning() {
        return running.get();
    }

    @PreDestroy
    public void cleanup() {
        stop();
        if (currentWorkerId != null) {
            log.info("CollectionCoordinator shutting down; releasing leases for worker {}", currentWorkerId);
            try {
                leaseService.releaseAllLeasesForWorker(currentWorkerId);
            } catch (Exception e) {
                log.warn("Failed to release leases during shutdown: {}", e.getMessage());
            }
        }
    }

    private String resolveWorkerId() {
        String envWorker = System.getenv("WORKER_ID");
        if (envWorker != null && !envWorker.isBlank()) {
            return envWorker.trim();
        }
        return "collector-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private String extractDomain(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            return host != null ? host.toLowerCase() : "default";
        } catch (Exception e) {
            return "default";
        }
    }
}

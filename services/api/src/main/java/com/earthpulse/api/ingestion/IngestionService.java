package com.earthpulse.api.ingestion;

import com.earthpulse.api.config.SpatialConfig;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.events.VeracityTier;
import com.earthpulse.api.ingestion.dto.SourceStatusResponse;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

/**
 * Core orchestration service for fetching, deduplicating, and persisting
 * real-world external event feeds with bounded parallel HTTP fetching,
 * batched PostgreSQL/PostGIS persistence, transaction isolation, and structured metrics.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);
    private static final int LOOKUP_CHUNK_SIZE = 500;
    private static final int WRITE_BATCH_SIZE = 50;
    private static final long PERSISTENCE_GATE_TIMEOUT_SECONDS = 30L;

    private final List<IngestionSourceAdapter> adapters;
    private final EventRepository eventRepository;
    private final IngestionSourceStatusRepository statusRepository;
    private final IngestionProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final DataSource dataSource;
    private final EntityManager entityManager;
    private final Set<String> activeExecutions = ConcurrentHashMap.newKeySet();
    /**
     * Bounds concurrent Phase 2 DB persistence on this JVM to 1 active worker at a time
     * so 1 advisory-lock connection + 1 REQUIRES_NEW chunk connection never exceeds 2
     * active pool slots (leaving headroom on DB_POOL_MAX_SIZE=3 without a DB schema change).
     */
    private final Semaphore persistenceGate = new Semaphore(1, true);

    public IngestionService(
            List<IngestionSourceAdapter> adapters,
            EventRepository eventRepository,
            IngestionSourceStatusRepository statusRepository
    ) {
        this(adapters, eventRepository, statusRepository, null, null, null, null);
    }

    public IngestionService(
            List<IngestionSourceAdapter> adapters,
            EventRepository eventRepository,
            IngestionSourceStatusRepository statusRepository,
            IngestionProperties properties,
            PlatformTransactionManager transactionManager
    ) {
        this(adapters, eventRepository, statusRepository, properties, transactionManager, null, null);
    }

    @Autowired
    public IngestionService(
            List<IngestionSourceAdapter> adapters,
            EventRepository eventRepository,
            IngestionSourceStatusRepository statusRepository,
            @Autowired(required = false) IngestionProperties properties,
            @Autowired(required = false) PlatformTransactionManager transactionManager,
            @Autowired(required = false) DataSource dataSource,
            @Autowired(required = false) EntityManager entityManager
    ) {
        this.adapters = adapters;
        this.eventRepository = eventRepository;
        this.statusRepository = statusRepository;
        this.properties = properties != null ? properties : new IngestionProperties();
        this.dataSource = dataSource;
        this.entityManager = entityManager;
        if (transactionManager != null) {
            TransactionTemplate tpl = new TransactionTemplate(transactionManager);
            tpl.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.transactionTemplate = tpl;
        } else {
            this.transactionTemplate = null;
            log.debug("IngestionService constructed without PlatformTransactionManager; batch REQUIRES_NEW isolation disabled.");
        }
    }

    /**
     * Executes bounded-concurrency HTTP fetching across all enabled adapters, followed by
     * sequential single-transaction batch persistence per source so database pool pressure
     * remains minimal on free-tier PostgreSQL.
     */
    public List<IngestionResult> ingestAll() {
        long batchStartNs = System.nanoTime();
        List<IngestionSourceAdapter> enabled = new ArrayList<>();
        for (IngestionSourceAdapter adapter : adapters) {
            if (adapter.isEnabled()) {
                enabled.add(adapter);
            } else {
                log.debug("Ingestion adapter '{}' is disabled in configuration", adapter.getSourceId());
            }
        }
        if (enabled.isEmpty()) {
            return List.of();
        }

        // Phase 1: Bounded parallel HTTP fetching + JSON parsing (zero DB connections held open)
        List<IngestionSourceAdapter> claimedAdapters = new ArrayList<>();
        List<IngestionResult> immediateResults = new ArrayList<>();
        for (IngestionSourceAdapter adapter : enabled) {
            String sourceId = adapter.getSourceId();
            if (!activeExecutions.add(sourceId)) {
                log.warn("Ingestion for source '{}' is already running; skipping overlapping execution", sourceId);
                immediateResults.add(new IngestionResult(sourceId, 0, 0, 0, "SKIPPED_OVERLAPPING", "Execution already in progress"));
            } else {
                claimedAdapters.add(adapter);
            }
        }

        Map<String, Future<AdapterFetchOutcome>> futures = new LinkedHashMap<>();
        int poolThreads = Math.max(1, Math.min(claimedAdapters.size(), 5));
        ExecutorService fetchExecutor = Executors.newFixedThreadPool(poolThreads, r -> {
            Thread t = new Thread(r, "ingestion-fetch-worker");
            t.setDaemon(true);
            return t;
        });

        try {
            for (IngestionSourceAdapter adapter : claimedAdapters) {
                futures.put(adapter.getSourceId(), fetchExecutor.submit(() -> executeFetchPhase(adapter)));
            }

            long budgetMs = Math.max(10_000L, properties.getBatchFetchBudgetSeconds() * 1000L);
            long deadlineMs = System.currentTimeMillis() + budgetMs;

            // Phase 2: Sequential batched DB persistence per adapter
            List<IngestionResult> results = new ArrayList<>(immediateResults);
            for (IngestionSourceAdapter adapter : claimedAdapters) {
                String sourceId = adapter.getSourceId();
                AdapterFetchOutcome outcome;
                try {
                    long remainingMs = Math.max(500L, deadlineMs - System.currentTimeMillis());
                    outcome = futures.get(sourceId).get(remainingMs, TimeUnit.MILLISECONDS);
                } catch (TimeoutException te) {
                    futures.get(sourceId).cancel(true);
                    outcome = AdapterFetchOutcome.failure(
                            new IngestionException("Ingestion fetch exceeded batch budget for " + sourceId, te, 0, 1),
                            Math.max(0L, budgetMs)
                    );
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    outcome = AdapterFetchOutcome.failure(
                            new IngestionException("Ingestion fetch interrupted for " + sourceId, ie, 0, 0),
                            0L
                    );
                } catch (ExecutionException ee) {
                    Throwable cause = ee.getCause() != null ? ee.getCause() : ee;
                    outcome = AdapterFetchOutcome.failure(cause, 0L);
                }

                results.add(persistOutcomeAndRecordStatus(adapter, outcome));
                if (futures.get(sourceId).isDone()) {
                    activeExecutions.remove(sourceId);
                }
            }

            long totalBatchMs = (System.nanoTime() - batchStartNs) / 1_000_000L;
            log.info("Stage 0 batch ingestion finished: sources={}, totalDurationMs={}",
                    results.size(), totalBatchMs);
            return results;
        } finally {
            fetchExecutor.shutdownNow();
            for (IngestionSourceAdapter adapter : claimedAdapters) {
                activeExecutions.remove(adapter.getSourceId());
            }
        }
    }

    /**
     * Executes ingestion for a specific adapter by ID.
     */
    public IngestionResult ingestFromSource(String sourceId) {
        IngestionSourceAdapter adapter = adapters.stream()
                .filter(a -> a.getSourceId().equalsIgnoreCase(sourceId))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown ingestion source: " + sourceId));

        return ingestFromAdapter(adapter);
    }

    /**
     * Ingests from a given adapter with concurrency locking, batched persistence, and error isolation.
     */
    public IngestionResult ingestFromAdapter(IngestionSourceAdapter adapter) {
        String sourceId = adapter.getSourceId();

        if (!activeExecutions.add(sourceId)) {
            log.warn("Ingestion for source '{}' is already running; skipping overlapping execution", sourceId);
            return new IngestionResult(sourceId, 0, 0, 0, "SKIPPED_OVERLAPPING", "Execution already in progress");
        }

        try {
            AdapterFetchOutcome outcome = executeFetchPhase(adapter);
            return persistOutcomeAndRecordStatus(adapter, outcome);
        } finally {
            activeExecutions.remove(sourceId);
        }
    }

    private AdapterFetchOutcome executeFetchPhase(IngestionSourceAdapter adapter) {
        long fetchStartNs = System.nanoTime();
        try {
            IngestionSourceAdapter.FetchBatchResult fetched = adapter.fetchEventsWithTelemetry();
            long elapsedMs = (System.nanoTime() - fetchStartNs) / 1_000_000L;
            if (fetched != null) {
                long effectiveFetchMs = fetched.fetchDurationMs() > 0 ? fetched.fetchDurationMs() : elapsedMs;
                List<NormalizedEventRecord> records = fetched.records() != null ? fetched.records() : List.of();
                return new AdapterFetchOutcome(records, null, effectiveFetchMs, fetched.retryCount(), fetched.timeoutCount());
            }
            // Mockito mocks or custom implementations that only stub fetchEvents() return null above
            List<NormalizedEventRecord> records = adapter.fetchEvents();
            long fallbackElapsedMs = (System.nanoTime() - fetchStartNs) / 1_000_000L;
            return new AdapterFetchOutcome(records != null ? records : List.of(), null, fallbackElapsedMs, 0, 0);
        } catch (Throwable t) {
            long elapsedMs = (System.nanoTime() - fetchStartNs) / 1_000_000L;
            return AdapterFetchOutcome.failure(t, elapsedMs);
        }
    }

    private IngestionResult persistOutcomeAndRecordStatus(IngestionSourceAdapter adapter, AdapterFetchOutcome outcome) {
        String sourceId = adapter.getSourceId();
        String sourceName = adapter.getSourceName();
        boolean enabled = adapter.isEnabled();
        long dbStartNs = System.nanoTime();

        if (outcome.error() != null) {
            Throwable err = outcome.error();
            int retries = outcome.retryCount();
            int timeouts = outcome.timeoutCount();
            if (err instanceof IngestionException ie) {
                retries = Math.max(retries, ie.getRetryCount());
                timeouts = Math.max(timeouts, ie.getTimeoutCount());
            } else if (IngestionFeedClient.isTimeoutException(err)) {
                timeouts = Math.max(timeouts, 1);
            }

            log.error("Ingestion failed for source '{}': {}", sourceId, err.getMessage(), err);
            int dbFailures = 0;
            try {
                recordExecutionStatus(sourceId, sourceName, enabled, false, "FAILURE", err.getMessage(), 0, 0, false);
            } catch (Exception statusEx) {
                dbFailures++;
                log.error("Failed persisting failure status for source '{}': {}", sourceId, statusEx.getMessage());
            }
            long dbMs = (System.nanoTime() - dbStartNs) / 1_000_000L;
            return new IngestionResult(
                    sourceId, 0, 0, 0, "FAILURE", err.getMessage(),
                    0, 0, outcome.fetchDurationMs(), dbMs, retries, timeouts, dbFailures
            );
        }

        List<NormalizedEventRecord> records = outcome.records() != null ? outcome.records() : List.of();
        boolean gateAcquired = false;
        try {
            gateAcquired = persistenceGate.tryAcquire(PERSISTENCE_GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted waiting for persistence gate for source '{}'", sourceId);
            long dbMs = (System.nanoTime() - dbStartNs) / 1_000_000L;
            return new IngestionResult(
                    sourceId, 0, 0, 0, "FAILURE", "Interrupted waiting for persistence slot",
                    records.size(), 0, outcome.fetchDurationMs(), dbMs,
                    outcome.retryCount(), outcome.timeoutCount(), 0
            );
        }
        if (!gateAcquired) {
            log.warn("Timed out waiting for persistence gate after {}s for source '{}'",
                    PERSISTENCE_GATE_TIMEOUT_SECONDS, sourceId);
            long dbMs = (System.nanoTime() - dbStartNs) / 1_000_000L;
            return new IngestionResult(
                    sourceId, 0, 0, 0, "FAILURE", "Timed out waiting for database persistence slot",
                    records.size(), 0, outcome.fetchDurationMs(), dbMs,
                    outcome.retryCount(), outcome.timeoutCount(), 1
            );
        }

        try (AdvisorySourceLock lock = acquireSourceAdvisoryLock(sourceId)) {
            if (!lock.acquired()) {
                log.warn("Cross-process advisory lock busy for source '{}'; skipping overlapping persistence.", sourceId);
                long dbMs = (System.nanoTime() - dbStartNs) / 1_000_000L;
                return new IngestionResult(
                        sourceId, 0, 0, 0, "SKIPPED_OVERLAPPING",
                        "Another process is actively persisting " + sourceId,
                        records.size(), 0, outcome.fetchDurationMs(), dbMs,
                        outcome.retryCount(), outcome.timeoutCount(), 0
                );
            }

            int newCount = 0;
            int updatedCount = 0;
            int skippedCount = 0;
            int failedCount = 0;
            int dbFailures = 0;

            try {
                BatchPersistenceStats stats = persistBatchWithTransaction(records);
                newCount = stats.inserted();
                updatedCount = stats.updated();
                skippedCount = stats.skipped();
                failedCount = stats.failed();
                dbFailures = stats.dbFailures();

                int totalHandled = newCount + updatedCount + skippedCount;
                String finalStatus;
                String statusError = null;
                boolean updateSuccessAt;
                boolean resetFailures;

                if (failedCount == 0 && dbFailures == 0) {
                    finalStatus = "SUCCESS";
                    updateSuccessAt = true;
                    resetFailures = true;
                } else if (totalHandled > 0) {
                    finalStatus = "PARTIAL_SUCCESS";
                    updateSuccessAt = true;
                    // Policy: reset consecutiveFailures when dbFailures == 0 (DB connectivity healthy; only bad upstream rows failed),
                    // but keep incrementing consecutiveFailures if any DB outage/connection failure occurred during persistence.
                    resetFailures = (dbFailures == 0);
                    statusError = String.format(
                            "Partial ingestion for %s: %d handled (%d inserted, %d updated, %d skipped), %d failed (dbFailures=%d)",
                            sourceId, totalHandled, newCount, updatedCount, skippedCount, failedCount, dbFailures
                    );
                } else {
                    finalStatus = "FAILURE";
                    updateSuccessAt = false;
                    resetFailures = false;
                    statusError = String.format(
                            "All %d fetched record(s) failed persistence for %s (dbFailures=%d)",
                            failedCount, sourceId, dbFailures
                    );
                }

                try {
                    recordExecutionStatus(
                            sourceId, sourceName, enabled,
                            updateSuccessAt, finalStatus, statusError,
                            newCount, updatedCount, resetFailures
                    );
                } catch (Exception statusEx) {
                    dbFailures++;
                    if (isDatabaseConnectionException(statusEx)) {
                        log.error("Failed persisting source status due to DB connection error [source={}]: {}",
                                sourceId, statusEx.getMessage());
                    } else {
                        log.error("Failed persisting source status [source={}]: {}", sourceId, statusEx.getMessage(), statusEx);
                    }
                    finalStatus = "FAILURE";
                    statusError = statusEx.getMessage();
                }

                long dbMs = (System.nanoTime() - dbStartNs) / 1_000_000L;
                if ("SUCCESS".equals(finalStatus)) {
                    log.info(
                            "Ingestion completed [source={}, status={}]: fetched={}, inserted={}, updated={}, skipped={}, failed={}, fetchMs={}, dbMs={}, retries={}, timeouts={}",
                            sourceId, finalStatus, records.size(), newCount, updatedCount, skippedCount, failedCount,
                            outcome.fetchDurationMs(), dbMs, outcome.retryCount(), outcome.timeoutCount()
                    );
                } else {
                    log.warn(
                            "Ingestion finished [source={}, status={}]: fetched={}, inserted={}, updated={}, skipped={}, failed={}, dbFailures={}, fetchMs={}, dbMs={}, reason={}",
                            sourceId, finalStatus, records.size(), newCount, updatedCount, skippedCount, failedCount, dbFailures,
                            outcome.fetchDurationMs(), dbMs, statusError
                    );
                }

                return new IngestionResult(
                        sourceId, newCount, updatedCount, failedCount, finalStatus, statusError,
                        records.size(), skippedCount, outcome.fetchDurationMs(), dbMs,
                        outcome.retryCount(), outcome.timeoutCount(), dbFailures
                );
            } catch (Exception e) {
                Throwable root = (e instanceof BatchAbortException bae && bae.getCause() != null)
                        ? bae.getCause()
                        : e;
                if (e instanceof BatchAbortException bae) {
                    BatchPersistenceStats committed = bae.partialStats();
                    newCount = committed.inserted();
                    updatedCount = committed.updated();
                    skippedCount = committed.skipped();
                    failedCount = committed.failed();
                    dbFailures = committed.dbFailures();
                }
                if (isDatabaseConnectionException(root)) {
                    dbFailures++;
                }

                log.error(
                        "Database persistence aborted [source={}, committedNew={}, committedUpdated={}, failed={}, dbFailures={}]: {}",
                        sourceId, newCount, updatedCount, failedCount, dbFailures, root.getMessage(), root
                );
                try {
                    recordExecutionStatus(
                            sourceId, sourceName, enabled,
                            false, "FAILURE", root.getMessage(),
                            newCount, updatedCount, false
                    );
                } catch (Exception statusEx) {
                    dbFailures++;
                    log.error("Failed updating failure status for source '{}': {}", sourceId, statusEx.getMessage());
                }
                long dbMs = (System.nanoTime() - dbStartNs) / 1_000_000L;
                return new IngestionResult(
                        sourceId, newCount, updatedCount, failedCount, "FAILURE", root.getMessage(),
                        records.size(), skippedCount, outcome.fetchDurationMs(), dbMs,
                        outcome.retryCount(), outcome.timeoutCount(), dbFailures
                );
            }
        } catch (Exception lockEx) {
            int dbFailures = isDatabaseConnectionException(lockEx) ? 1 : 0;
            log.error("Failed acquiring database coordination lock for source '{}': {}", sourceId, lockEx.getMessage(), lockEx);
            long dbMs = (System.nanoTime() - dbStartNs) / 1_000_000L;
            return new IngestionResult(
                    sourceId, 0, 0, 0, "FAILURE", lockEx.getMessage(),
                    records.size(), 0, outcome.fetchDurationMs(), dbMs,
                    outcome.retryCount(), outcome.timeoutCount(), dbFailures
            );
        } finally {
            persistenceGate.release();
        }
    }

    private void recordExecutionStatus(
            String sourceId,
            String sourceName,
            boolean enabled,
            boolean updateSuccessAt,
            String statusValue,
            String errorMessage,
            long newCount,
            long updatedCount,
            boolean resetFailures
    ) {
        Instant now = Instant.now();
        String sanitizedError = errorMessage != null ? sanitizeErrorMessage(errorMessage) : null;
        String dbErrorParam = sanitizedError != null ? sanitizedError : "";

        Runnable writeTask = () -> {
            int affected = statusRepository.upsertExecutionStatus(
                    sourceId, sourceName, enabled, now, updateSuccessAt, statusValue,
                    dbErrorParam, Math.max(0L, newCount), Math.max(0L, updatedCount), resetFailures
            );
            if (affected > 0) {
                return;
            }
            // Fallback for Mockito mocks or non-PostgreSQL repositories where native upsert returns 0
            IngestionSourceStatusEntity status = getOrCreateStatus(sourceId, sourceName, enabled);
            status.setLastAttemptAt(now);
            if (updateSuccessAt) {
                status.setLastSuccessAt(now);
            }
            status.setLastStatus(statusValue);
            status.setLastErrorMessage(sanitizedError);
            status.setEventsIngestedCount(status.getEventsIngestedCount() + Math.max(0L, newCount));
            status.setEventsUpdatedCount(status.getEventsUpdatedCount() + Math.max(0L, updatedCount));
            if (resetFailures) {
                status.setConsecutiveFailures(0);
            } else {
                status.setConsecutiveFailures(status.getConsecutiveFailures() + 1);
            }
            statusRepository.save(status);
        };

        if (transactionTemplate != null) {
            transactionTemplate.executeWithoutResult(tx -> writeTask.run());
        } else {
            writeTask.run();
        }
    }

    private BatchPersistenceStats persistBatchWithTransaction(List<NormalizedEventRecord> rawRecords) {
        if (rawRecords == null || rawRecords.isEmpty()) {
            return new BatchPersistenceStats(0, 0, 0, 0, 0);
        }

        // Deduplicate by (sourceId, externalId) within the same feed batch while validating record keys
        Map<String, List<NormalizedEventRecord>> bySource = new LinkedHashMap<>();
        int invalidPreCount = 0;
        for (NormalizedEventRecord rec : rawRecords) {
            if (rec == null || rec.sourceId() == null || rec.sourceId().isBlank()
                    || rec.externalId() == null || rec.externalId().isBlank()) {
                invalidPreCount++;
                continue;
            }
            bySource.computeIfAbsent(rec.sourceId(), k -> new ArrayList<>()).add(rec);
        }
        if (invalidPreCount > 0) {
            log.warn("Skipped {} invalid null/blank-key ingestion record(s) during pre-validation.", invalidPreCount);
        }

        // Deduplicate per sourceId keeping the freshest snapshot (newest publishedAt / eventTime)
        Map<String, Map<String, NormalizedEventRecord>> dedupedBySource = new LinkedHashMap<>();
        for (Map.Entry<String, List<NormalizedEventRecord>> entry : bySource.entrySet()) {
            Map<String, NormalizedEventRecord> map = new LinkedHashMap<>();
            for (NormalizedEventRecord rec : entry.getValue()) {
                map.merge(rec.externalId(), rec, this::pickFresherRecord);
            }
            dedupedBySource.put(entry.getKey(), map);
        }

        // Step 1: Preload all existing EventEntity rows via chunked IN queries
        Map<String, EventEntity> existingByCompositeKey = new HashMap<>();
        for (Map.Entry<String, Map<String, NormalizedEventRecord>> entry : dedupedBySource.entrySet()) {
            String srcId = entry.getKey();
            List<String> extIds = new ArrayList<>(entry.getValue().keySet());
            for (int i = 0; i < extIds.size(); i += LOOKUP_CHUNK_SIZE) {
                List<String> chunk = extIds.subList(i, Math.min(i + LOOKUP_CHUNK_SIZE, extIds.size()));
                List<EventEntity> found = eventRepository.findBySourceIdAndExternalIdIn(srcId, chunk);
                if (found != null) {
                    for (EventEntity entity : found) {
                        existingByCompositeKey.put(srcId + "\0" + entity.getExternalId(), entity);
                    }
                }
            }
        }

        // Step 2: Classify inserts, updates, and unchanged/stale skips
        List<EventEntity> toInsert = new ArrayList<>();
        List<NormalizedEventRecord> sourceRecordsForInsert = new ArrayList<>();
        Map<String, List<EventEntity>> detachedUpdatesBySource = new LinkedHashMap<>();
        Map<String, List<NormalizedEventRecord>> sourceRecordsForUpdateBySource = new LinkedHashMap<>();
        int skipped = 0;
        int failed = invalidPreCount;
        Instant retrieveNow = Instant.now();

        for (Map.Entry<String, Map<String, NormalizedEventRecord>> entry : dedupedBySource.entrySet()) {
            for (NormalizedEventRecord record : entry.getValue().values()) {
                try {
                    String key = record.sourceId() + "\0" + record.externalId();
                    EventEntity existing = existingByCompositeKey.get(key);
                    if (existing != null) {
                        if (isStaleUpdate(existing, record) || !hasMeaningfulChanges(existing, record)) {
                            skipped++;
                            continue;
                        }
                        if (transactionTemplate == null) {
                            applyDynamicUpdates(existing, record, retrieveNow);
                            detachedUpdatesBySource
                                    .computeIfAbsent(record.sourceId(), k -> new ArrayList<>())
                                    .add(existing);
                        }
                        sourceRecordsForUpdateBySource
                                .computeIfAbsent(record.sourceId(), k -> new ArrayList<>())
                                .add(record);
                    } else {
                        toInsert.add(buildNewEntity(record, retrieveNow));
                        sourceRecordsForInsert.add(record);
                    }
                } catch (Exception e) {
                    failed++;
                    log.warn("Failed preparing event record [source={}, externalId={}]: {}",
                            record.sourceId(), record.externalId(), e.getMessage());
                }
            }
        }

        // Step 3: Batch persist inserts & updates inside bounded chunked REQUIRES_NEW transactions
        int inserted = 0;
        int updated = 0;
        int dbFailures = 0;

        for (int i = 0; i < toInsert.size(); i += WRITE_BATCH_SIZE) {
            int end = Math.min(i + WRITE_BATCH_SIZE, toInsert.size());
            List<EventEntity> batch = toInsert.subList(i, end);
            List<NormalizedEventRecord> batchRecords = sourceRecordsForInsert.subList(i, end);
            try {
                BatchPersistenceStats chunkOutcome = saveInsertChunkOrIsolate(batch, batchRecords);
                inserted += chunkOutcome.inserted();
                updated += chunkOutcome.updated();
                skipped += chunkOutcome.skipped();
                failed += chunkOutcome.failed();
                dbFailures += chunkOutcome.dbFailures();
            } catch (Exception fatalChunkEx) {
                throw mergeChunkAbort(fatalChunkEx, inserted, updated, skipped, failed, dbFailures);
            }
        }

        for (Map.Entry<String, List<NormalizedEventRecord>> entry : sourceRecordsForUpdateBySource.entrySet()) {
            String srcId = entry.getKey();
            List<NormalizedEventRecord> updateRecords = entry.getValue();
            List<EventEntity> detachedEntities = detachedUpdatesBySource.getOrDefault(srcId, List.of());
            for (int i = 0; i < updateRecords.size(); i += WRITE_BATCH_SIZE) {
                int end = Math.min(i + WRITE_BATCH_SIZE, updateRecords.size());
                List<NormalizedEventRecord> chunkRecords = updateRecords.subList(i, end);
                List<EventEntity> chunkDetached = transactionTemplate == null && i < detachedEntities.size()
                        ? detachedEntities.subList(i, Math.min(end, detachedEntities.size()))
                        : List.of();
                try {
                    BatchPersistenceStats chunkOutcome = saveUpdateChunkOrIsolate(srcId, chunkDetached, chunkRecords, retrieveNow);
                    inserted += chunkOutcome.inserted();
                    updated += chunkOutcome.updated();
                    skipped += chunkOutcome.skipped();
                    failed += chunkOutcome.failed();
                    dbFailures += chunkOutcome.dbFailures();
                } catch (Exception fatalChunkEx) {
                    throw mergeChunkAbort(fatalChunkEx, inserted, updated, skipped, failed, dbFailures);
                }
            }
        }

        return new BatchPersistenceStats(inserted, updated, skipped, failed, dbFailures);
    }

    private BatchAbortException mergeChunkAbort(
            Exception fatalChunkEx,
            int priorInserted,
            int priorUpdated,
            int priorSkipped,
            int priorFailed,
            int priorDbFailures
    ) {
        if (fatalChunkEx instanceof BatchAbortException chunkAbort) {
            BatchPersistenceStats partial = chunkAbort.partialStats();
            Throwable root = chunkAbort.getCause() != null ? chunkAbort.getCause() : chunkAbort;
            return new BatchAbortException(root, new BatchPersistenceStats(
                    priorInserted + partial.inserted(),
                    priorUpdated + partial.updated(),
                    priorSkipped + partial.skipped(),
                    priorFailed + partial.failed(),
                    priorDbFailures + partial.dbFailures()
            ));
        }
        return new BatchAbortException(
                fatalChunkEx,
                new BatchPersistenceStats(priorInserted, priorUpdated, priorSkipped, priorFailed, priorDbFailures)
        );
    }

    private BatchPersistenceStats saveInsertChunkOrIsolate(
            List<EventEntity> batch,
            List<NormalizedEventRecord> batchRecords
    ) {
        if (batch.isEmpty()) {
            return new BatchPersistenceStats(0, 0, 0, 0, 0);
        }
        try {
            if (transactionTemplate != null) {
                transactionTemplate.executeWithoutResult(status -> {
                    eventRepository.saveAll(batch);
                    eventRepository.flush();
                });
            } else {
                eventRepository.saveAll(batch);
                eventRepository.flush();
            }
            return new BatchPersistenceStats(batch.size(), 0, 0, 0, 0);
        } catch (Exception batchEx) {
            if (!isRowConstraintOrValidationException(batchEx)) {
                throw batchEx;
            }
            if (transactionTemplate == null && entityManager != null) {
                entityManager.clear();
            }
            log.warn("Batch insert failed due to row/constraint issue ({}), isolating {} records individually",
                    batchEx.getMessage(), batch.size());
            return isolateChunkRecords(batchRecords);
        }
    }

    private BatchPersistenceStats saveUpdateChunkOrIsolate(
            String sourceId,
            List<EventEntity> detachedChunk,
            List<NormalizedEventRecord> batchRecords,
            Instant retrieveNow
    ) {
        if (batchRecords.isEmpty()) {
            return new BatchPersistenceStats(0, 0, 0, 0, 0);
        }
        try {
            final int[] counts = new int[3]; // [0]=updated, [1]=insertedMissing, [2]=skipped
            if (transactionTemplate != null) {
                transactionTemplate.executeWithoutResult(status -> {
                    List<String> extIds = batchRecords.stream()
                            .map(NormalizedEventRecord::externalId)
                            .toList();
                    List<EventEntity> managedFound = eventRepository.findBySourceIdAndExternalIdIn(sourceId, extIds);
                    Map<String, EventEntity> managedByExtId = new HashMap<>();
                    if (managedFound != null) {
                        for (EventEntity e : managedFound) {
                            managedByExtId.put(e.getExternalId(), e);
                        }
                    }

                    List<EventEntity> dirtyEntities = new ArrayList<>();
                    for (NormalizedEventRecord rec : batchRecords) {
                        EventEntity managed = managedByExtId.get(rec.externalId());
                        if (managed != null) {
                            if (isStaleUpdate(managed, rec) || !hasMeaningfulChanges(managed, rec)) {
                                counts[2]++;
                                continue;
                            }
                            applyDynamicUpdates(managed, rec, retrieveNow);
                            dirtyEntities.add(managed);
                            counts[0]++;
                        } else {
                            // Row disappeared concurrently after Step 1; re-insert safely as new entity
                            dirtyEntities.add(buildNewEntity(rec, retrieveNow));
                            counts[1]++;
                        }
                    }

                    if (!dirtyEntities.isEmpty()) {
                        eventRepository.saveAll(dirtyEntities);
                        eventRepository.flush();
                    }
                });
                return new BatchPersistenceStats(counts[1], counts[0], counts[2], 0, 0);
            } else {
                eventRepository.saveAll(detachedChunk);
                eventRepository.flush();
                return new BatchPersistenceStats(0, detachedChunk.size(), 0, 0, 0);
            }
        } catch (Exception batchEx) {
            if (!isRowConstraintOrValidationException(batchEx)) {
                throw batchEx;
            }
            if (transactionTemplate == null && entityManager != null) {
                entityManager.clear();
            }
            log.warn("Batch update failed due to row/constraint issue ({}), isolating {} records individually",
                    batchEx.getMessage(), batchRecords.size());
            return isolateChunkRecords(batchRecords);
        }
    }

    private BatchPersistenceStats isolateChunkRecords(List<NormalizedEventRecord> batchRecords) {
        int inserted = 0;
        int updated = 0;
        int skipped = 0;
        int fail = 0;
        int dbErrs = 0;
        for (NormalizedEventRecord rec : batchRecords) {
            boolean[] attemptedInsert = new boolean[1];
            try {
                UpsertOutcome outcome;
                if (transactionTemplate != null) {
                    outcome = transactionTemplate.execute(status -> upsertRecordDetailed(rec, attemptedInsert));
                } else {
                    outcome = upsertRecordDetailed(rec, attemptedInsert);
                }
                if (outcome == UpsertOutcome.INSERTED) {
                    inserted++;
                } else if (outcome == UpsertOutcome.UPDATED) {
                    updated++;
                } else {
                    skipped++;
                }
            } catch (Exception itemEx) {
                if (attemptedInsert[0] && itemEx instanceof DataIntegrityViolationException && transactionTemplate != null
                        && !isNonIsolatableDatabaseException(itemEx)) {
                    // Concurrent-insert race: previous REQUIRES_NEW rolled back cleanly; verify in a fresh transaction
                    try {
                        UpsertOutcome resolvedRace = transactionTemplate.execute(status -> updateExistingIfPresent(rec));
                        if (resolvedRace != null) {
                            if (resolvedRace == UpsertOutcome.UPDATED) {
                                updated++;
                            } else {
                                skipped++;
                            }
                            continue;
                        }
                    } catch (Exception raceEx) {
                        if (isDatabaseConnectionException(raceEx) || !isRowConstraintOrValidationException(raceEx)) {
                            throw new BatchAbortException(
                                    raceEx,
                                    new BatchPersistenceStats(inserted, updated, skipped, fail, dbErrs)
                            );
                        }
                    }
                }
                if (isDatabaseConnectionException(itemEx) || !isRowConstraintOrValidationException(itemEx)) {
                    log.error("Aborting record fallback due to non-row database failure [source={}, externalId={}]: {}",
                            rec.sourceId(), rec.externalId(), itemEx.getMessage());
                    throw new BatchAbortException(
                            itemEx,
                            new BatchPersistenceStats(inserted, updated, skipped, fail, dbErrs)
                    );
                }
                fail++;
                log.warn("Isolated event save failed [source={}, externalId={}]: {}",
                        rec.sourceId(), rec.externalId(), itemEx.getMessage());
            }
        }
        return new BatchPersistenceStats(inserted, updated, skipped, fail, dbErrs);
    }

    /**
     * Idempotent upsert transaction per record.
     * Preserved for direct single-record callers.
     *
     * @return true if a new record was created, false if an existing record was updated, stale, or unchanged.
     */
    @Transactional
    public boolean upsertRecord(NormalizedEventRecord record) {
        return upsertRecordDetailed(record, null) == UpsertOutcome.INSERTED;
    }

    private UpsertOutcome upsertRecordDetailed(NormalizedEventRecord record, boolean[] attemptedInsert) {
        Optional<EventEntity> existing = eventRepository.findBySourceIdAndExternalId(
                record.sourceId(), record.externalId());

        if (existing.isPresent()) {
            return applyExistingRecordDecision(existing.get(), record);
        }
        if (attemptedInsert != null) {
            attemptedInsert[0] = true;
        }
        EventEntity newEntity = buildNewEntity(record, Instant.now());
        eventRepository.save(newEntity);
        eventRepository.flush();
        return UpsertOutcome.INSERTED;
    }

    private UpsertOutcome updateExistingIfPresent(NormalizedEventRecord record) {
        return eventRepository.findBySourceIdAndExternalId(record.sourceId(), record.externalId())
                .map(entity -> applyExistingRecordDecision(entity, record))
                .orElse(null);
    }

    private UpsertOutcome applyExistingRecordDecision(EventEntity entity, NormalizedEventRecord record) {
        if (isStaleUpdate(entity, record)) {
            return UpsertOutcome.SKIPPED_STALE;
        }
        if (!hasMeaningfulChanges(entity, record)) {
            return UpsertOutcome.SKIPPED_UNCHANGED;
        }
        applyDynamicUpdates(entity, record, Instant.now());
        eventRepository.save(entity);
        return UpsertOutcome.UPDATED;
    }

    private EventEntity buildNewEntity(NormalizedEventRecord record, Instant retrievedAt) {
        String internalId = generateStableId(record.sourceId(), record.externalId());
        return new EventEntity(
                internalId,
                cap(record.title(), 255),
                record.summary(),
                record.category(),
                record.severity(),
                record.veracity(),
                record.latitude(),
                record.longitude(),
                record.altitudeMeters(),
                record.eventTime(),
                record.publishedAt(),
                retrievedAt,
                record.sourceName(),
                cap(record.sourceUrl(), 1024),
                record.sourceId(),
                record.externalId(),
                false,
                cap(record.eventType(), 64),
                cap(record.lifecycleStatus(), 32),
                record.validFrom(),
                record.validUntil(),
                record.scheduledTime(),
                cap(record.rawSeverity(), 64),
                record.measurementValue(),
                cap(record.measurementUnit(), 32)
        );
    }

    /**
     * Selects the fresher duplicate record within the same feed batch.
     * Precedence: publishedAt is authoritative when present; eventTime is used only as fallback.
     * A timestamp-less record never overrides a record with any timestamp.
     * Equal effective timestamps prefer explicit publishedAt over null publishedAt, otherwise last-seen.
     */
    NormalizedEventRecord pickFresherRecord(NormalizedEventRecord current, NormalizedEventRecord candidate) {
        if (current == null) return candidate;
        if (candidate == null) return current;

        Instant currentTs = effectiveTimestamp(current.publishedAt(), current.eventTime());
        Instant candidateTs = effectiveTimestamp(candidate.publishedAt(), candidate.eventTime());

        if (currentTs != null && candidateTs == null) {
            return current;
        }
        if (currentTs == null && candidateTs != null) {
            return candidate;
        }
        if (currentTs != null) {
            if (candidateTs.isBefore(currentTs)) {
                return current;
            }
            if (candidateTs.isAfter(currentTs)) {
                return candidate;
            }
            // Equal effective timestamps: prefer explicit publishedAt over eventTime-only fallback
            if (current.publishedAt() != null && candidate.publishedAt() == null) {
                return current;
            }
        }
        return candidate;
    }

    /**
     * Rejects stale snapshots against the persisted entity.
     * Precedence: publishedAt overrides eventTime; when only one side provides publishedAt,
     * its effective timestamp (publishedAt != null ? publishedAt : eventTime) is compared so
     * a timestamp-less or older snapshot cannot overwrite a newer bulletin.
     */
    boolean isStaleUpdate(EventEntity existing, NormalizedEventRecord record) {
        if (existing == null || record == null) {
            return false;
        }
        Instant incomingEffective = effectiveTimestamp(record.publishedAt(), record.eventTime());
        Instant existingEffective = effectiveTimestamp(existing.getPublishedAt(), existing.getEventTime());

        if (existingEffective != null && incomingEffective == null) {
            return true;
        }
        if (incomingEffective != null && existingEffective != null) {
            return incomingEffective.isBefore(existingEffective);
        }
        return false;
    }

    private static Instant effectiveTimestamp(Instant publishedAt, Instant eventTime) {
        return publishedAt != null ? publishedAt : eventTime;
    }

    private boolean shouldUpgradeVeracity(VeracityTier existing, VeracityTier incoming) {
        if (incoming == null) {
            return false;
        }
        if (existing == null) {
            return true;
        }
        return veracityRank(incoming) > veracityRank(existing);
    }

    private int veracityRank(VeracityTier tier) {
        if (tier == null) return -1;
        return switch (tier) {
            case UNVERIFIED -> 0;
            case REPORTED -> 1;
            case CONFIRMED -> 2;
        };
    }

    private void applyDynamicUpdates(EventEntity entity, NormalizedEventRecord record, Instant retrievedAt) {
        if (record.title() != null && !record.title().isBlank()) {
            entity.setTitle(cap(record.title(), 255));
        }
        if (record.summary() != null && !record.summary().isBlank()) {
            entity.setSummary(record.summary());
        }
        if (record.category() != null) {
            entity.setCategory(record.category());
        }
        if (record.severity() != null) {
            entity.setSeverity(record.severity());
        }
        if (shouldUpgradeVeracity(entity.getVeracity(), record.veracity())) {
            entity.setVeracity(record.veracity());
        }
        entity.setLatitude(record.latitude());
        entity.setLongitude(record.longitude());
        if (record.altitudeMeters() != null) {
            entity.setAltitudeMeters(record.altitudeMeters());
        }
        entity.setLocation(SpatialConfig.createPoint(record.longitude(), record.latitude()));
        if (record.eventTime() != null) {
            entity.setEventTime(record.eventTime());
        }
        if (record.publishedAt() != null) {
            entity.setPublishedAt(record.publishedAt());
        }
        if (record.sourceName() != null && !record.sourceName().isBlank()) {
            entity.setSourceName(record.sourceName());
        }
        if (record.sourceUrl() != null) {
            entity.setSourceUrl(cap(record.sourceUrl(), 1024));
        }
        if (record.eventType() != null) {
            entity.setEventType(cap(record.eventType(), 64));
        }
        if (record.lifecycleStatus() != null) {
            entity.setLifecycleStatus(cap(record.lifecycleStatus(), 32));
        }
        if (record.validFrom() != null) {
            entity.setValidFrom(record.validFrom());
        }
        if (record.validUntil() != null) {
            entity.setValidUntil(record.validUntil());
        }
        if (record.scheduledTime() != null) {
            entity.setScheduledTime(record.scheduledTime());
        }
        if (record.rawSeverity() != null) {
            entity.setRawSeverity(cap(record.rawSeverity(), 64));
        }
        if (record.measurementValue() != null) {
            entity.setMeasurementValue(record.measurementValue());
        }
        if (record.measurementUnit() != null) {
            entity.setMeasurementUnit(cap(record.measurementUnit(), 32));
        }
        entity.setRetrievedAt(retrievedAt);
    }

    private boolean hasMeaningfulChanges(EventEntity existing, NormalizedEventRecord record) {
        if (record.title() != null && !record.title().isBlank()
                && !Objects.equals(existing.getTitle(), cap(record.title(), 255))) return true;
        if (record.summary() != null && !record.summary().isBlank()
                && !Objects.equals(existing.getSummary(), record.summary())) return true;
        if (record.category() != null && existing.getCategory() != record.category()) return true;
        if (record.severity() != null && existing.getSeverity() != record.severity()) return true;
        if (shouldUpgradeVeracity(existing.getVeracity(), record.veracity())) return true;
        if (!Objects.equals(existing.getLatitude(), record.latitude())) return true;
        if (!Objects.equals(existing.getLongitude(), record.longitude())) return true;
        if (record.altitudeMeters() != null && !Objects.equals(existing.getAltitudeMeters(), record.altitudeMeters())) return true;
        if (record.eventTime() != null && !Objects.equals(existing.getEventTime(), record.eventTime())) return true;
        if (record.publishedAt() != null && !Objects.equals(existing.getPublishedAt(), record.publishedAt())) return true;
        if (record.sourceName() != null && !record.sourceName().isBlank()
                && !Objects.equals(existing.getSourceName(), record.sourceName())) return true;
        if (record.sourceUrl() != null && !Objects.equals(existing.getSourceUrl(), cap(record.sourceUrl(), 1024))) return true;
        if (record.eventType() != null && !Objects.equals(existing.getEventType(), cap(record.eventType(), 64))) return true;
        if (record.lifecycleStatus() != null && !Objects.equals(existing.getLifecycleStatus(), cap(record.lifecycleStatus(), 32))) return true;
        if (record.validFrom() != null && !Objects.equals(existing.getValidFrom(), record.validFrom())) return true;
        if (record.validUntil() != null && !Objects.equals(existing.getValidUntil(), record.validUntil())) return true;
        if (record.scheduledTime() != null && !Objects.equals(existing.getScheduledTime(), record.scheduledTime())) return true;
        if (record.rawSeverity() != null && !Objects.equals(existing.getRawSeverity(), cap(record.rawSeverity(), 64))) return true;
        if (record.measurementValue() != null && !Objects.equals(existing.getMeasurementValue(), record.measurementValue())) return true;
        return record.measurementUnit() != null && !Objects.equals(existing.getMeasurementUnit(), cap(record.measurementUnit(), 32));
    }

    /**
     * Returns sanitized operational statuses for all ingestion sources.
     */
    public List<SourceStatusResponse> getSourceStatuses() {
        for (IngestionSourceAdapter adapter : adapters) {
            ensureStatusExists(adapter.getSourceId(), adapter.getSourceName(), adapter.isEnabled());
        }

        return statusRepository.findAll().stream()
                .map(SourceStatusResponse::fromEntity)
                .sorted(Comparator.comparing(SourceStatusResponse::sourceId))
                .collect(Collectors.toList());
    }

    private void ensureStatusExists(String sourceId, String sourceName, boolean enabled) {
        if (statusRepository.findBySourceId(sourceId).isPresent()) {
            return;
        }
        try {
            statusRepository.insertIfAbsent(sourceId, sourceName, enabled, Instant.now());
            if (statusRepository.findBySourceId(sourceId).isPresent()) {
                return;
            }
        } catch (Exception ignored) {
            // Fall through cleanly to JPA lookup/save for mocked/non-PostgreSQL test repositories
        }
        try {
            statusRepository.save(new IngestionSourceStatusEntity(sourceId, sourceName, enabled));
        } catch (DataIntegrityViolationException ignored) {
            // Another concurrent writer inserted the row first
        }
    }

    private IngestionSourceStatusEntity getOrCreateStatus(String sourceId, String sourceName, boolean enabled) {
        return statusRepository.findBySourceId(sourceId)
                .orElseGet(() -> {
                    try {
                        return statusRepository.save(new IngestionSourceStatusEntity(sourceId, sourceName, enabled));
                    } catch (DataIntegrityViolationException dive) {
                        return statusRepository.findBySourceId(sourceId).orElseThrow(() -> dive);
                    }
                });
    }

    String generateStableId(String sourceId, String externalId) {
        String safeSource = sourceId.replaceAll("[^a-zA-Z0-9_-]", "").toLowerCase(Locale.ROOT);
        String safeExt = externalId.replaceAll("[^a-zA-Z0-9_-]", "-");
        String candidate = safeSource + "-" + safeExt;

        boolean losslessSource = sourceId.equals(safeSource);
        boolean losslessExt = externalId.equals(safeExt);
        if (losslessSource && losslessExt && candidate.length() <= 64) {
            return candidate;
        }
        String prefix = safeSource.length() > 20 ? safeSource.substring(0, 20) : safeSource;
        return prefix + "-" + sha256Hex(sourceId + "|" + externalId).substring(0, 40);
    }

    private static String sha256Hex(String value) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    static boolean isDatabaseConnectionException(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof org.springframework.dao.DataAccessResourceFailureException
                    || cursor instanceof org.springframework.dao.QueryTimeoutException
                    || cursor instanceof org.springframework.transaction.CannotCreateTransactionException
                    || cursor instanceof org.springframework.transaction.TransactionTimedOutException
                    || cursor instanceof java.sql.SQLTransientConnectionException
                    || cursor instanceof java.sql.SQLNonTransientConnectionException
                    || cursor instanceof java.sql.SQLTimeoutException
                    || cursor instanceof java.sql.SQLRecoverableException
                    || cursor instanceof org.hibernate.exception.JDBCConnectionException
                    || cursor instanceof java.net.SocketTimeoutException
                    || cursor instanceof java.io.EOFException) {
                return true;
            }
            if (cursor instanceof SQLException sqlEx) {
                String state = sqlEx.getSQLState();
                if (state != null && (state.startsWith("08") || state.startsWith("57P")
                        || "57014".equals(state) || "53300".equals(state) || "53400".equals(state))) {
                    return true;
                }
            }
            if ((cursor instanceof DataAccessException
                    || cursor instanceof jakarta.persistence.PersistenceException
                    || cursor instanceof org.springframework.transaction.TransactionException)
                    && cursor.getMessage() != null) {
                String msg = cursor.getMessage().toLowerCase(Locale.ROOT);
                if (msg.contains("connection") || msg.contains("timeout") || msg.contains("timed out")
                        || msg.contains("terminat") || msg.contains("broken pipe")
                        || msg.contains("socket closed") || msg.contains("pool")) {
                    return true;
                }
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    static boolean isNonIsolatableDatabaseException(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof org.springframework.jdbc.BadSqlGrammarException
                    || cursor instanceof org.springframework.dao.InvalidDataAccessResourceUsageException
                    || cursor instanceof org.springframework.dao.InvalidDataAccessApiUsageException
                    || cursor instanceof org.springframework.dao.ConcurrencyFailureException
                    || cursor instanceof org.springframework.transaction.UnexpectedRollbackException
                    || cursor instanceof java.sql.SQLTransactionRollbackException
                    || cursor instanceof java.sql.SQLSyntaxErrorException) {
                return true;
            }
            if (cursor instanceof SQLException sqlEx) {
                String state = sqlEx.getSQLState();
                if (state != null && (state.startsWith("42") || "40001".equals(state) || "40P01".equals(state))) {
                    return true;
                }
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    static boolean isRowConstraintOrValidationException(Throwable ex) {
        if (ex == null || isDatabaseConnectionException(ex) || isNonIsolatableDatabaseException(ex)) {
            return false;
        }
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof DataIntegrityViolationException
                    || cursor instanceof org.hibernate.exception.ConstraintViolationException
                    || cursor instanceof jakarta.validation.ConstraintViolationException
                    || cursor instanceof jakarta.persistence.EntityExistsException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    AdvisorySourceLock acquireSourceAdvisoryLock(String sourceId) throws SQLException {
        if (dataSource == null) {
            return AdvisorySourceLock.noop();
        }
        Connection conn = dataSource.getConnection();
        try {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase(Locale.ROOT).contains("postgres")) {
                conn.close();
                return AdvisorySourceLock.noop();
            }
            String lockKey = "earthpulse:ingestion:" + sourceId;
            try (PreparedStatement ps = conn.prepareStatement("SELECT pg_try_advisory_lock(hashtext(?))")) {
                ps.setString(1, lockKey);
                try (ResultSet rs = ps.executeQuery()) {
                    boolean acquired = rs.next() && rs.getBoolean(1);
                    if (!acquired) {
                        conn.close();
                        return AdvisorySourceLock.busy();
                    }
                    return AdvisorySourceLock.held(conn, lockKey, dataSource);
                }
            }
        } catch (Throwable t) {
            try {
                conn.close();
            } catch (SQLException suppressed) {
                t.addSuppressed(suppressed);
            }
            if (t instanceof SQLException se) {
                throw se;
            }
            if (t instanceof RuntimeException re) {
                throw re;
            }
            throw new RuntimeException(t);
        }
    }

    static final class AdvisorySourceLock implements AutoCloseable {
        private final boolean acquired;
        private final Connection connection;
        private final String lockKey;
        private final DataSource dataSource;

        private AdvisorySourceLock(boolean acquired, Connection connection, String lockKey, DataSource dataSource) {
            this.acquired = acquired;
            this.connection = connection;
            this.lockKey = lockKey;
            this.dataSource = dataSource;
        }

        static AdvisorySourceLock noop() {
            return new AdvisorySourceLock(true, null, null, null);
        }

        static AdvisorySourceLock busy() {
            return new AdvisorySourceLock(false, null, null, null);
        }

        static AdvisorySourceLock held(Connection connection, String lockKey, DataSource dataSource) {
            return new AdvisorySourceLock(true, connection, lockKey, dataSource);
        }

        boolean acquired() {
            return acquired;
        }

        @Override
        public void close() {
            if (connection == null) {
                return;
            }
            boolean unlockFailed = false;
            try (PreparedStatement ps = connection.prepareStatement("SELECT pg_advisory_unlock(hashtext(?))")) {
                ps.setString(1, lockKey);
                ps.execute();
            } catch (Exception e) {
                unlockFailed = true;
                log.warn("PostgreSQL advisory unlock failed for key '{}'; evicting/aborting connection to prevent session lock leak: {}",
                        lockKey, e.getMessage());
            } finally {
                if (unlockFailed) {
                    evictOrAbortLockConnection(connection, dataSource);
                } else {
                    try {
                        connection.close();
                    } catch (Exception e) {
                        log.debug("Failed closing advisory lock connection: {}", e.getMessage());
                    }
                }
            }
        }

        private static void evictOrAbortLockConnection(Connection connection, DataSource dataSource) {
            if (dataSource instanceof com.zaxxer.hikari.HikariDataSource hikariDataSource) {
                try {
                    hikariDataSource.evictConnection(connection);
                    return;
                } catch (Exception evictEx) {
                    log.debug("HikariDataSource.evictConnection failed, falling back to JDBC abort: {}", evictEx.getMessage());
                }
            }
            try {
                connection.abort(Runnable::run);
            } catch (Exception | AbstractMethodError abortEx) {
                log.debug("Connection.abort unavailable/failed ({}), attempting close()", abortEx.getMessage());
                try {
                    connection.close();
                } catch (Exception closeEx) {
                    log.debug("Failed closing dirty advisory lock connection: {}", closeEx.getMessage());
                }
            }
        }
    }

    private enum UpsertOutcome {
        INSERTED,
        UPDATED,
        SKIPPED_UNCHANGED,
        SKIPPED_STALE
    }

    private static final class BatchAbortException extends RuntimeException {
        private final BatchPersistenceStats partialStats;

        BatchAbortException(Throwable cause, BatchPersistenceStats partialStats) {
            super(cause.getMessage(), cause);
            this.partialStats = partialStats;
        }

        BatchPersistenceStats partialStats() {
            return partialStats;
        }
    }

    private static String cap(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private String sanitizeErrorMessage(String message) {
        if (message == null) return "Unknown error";
        if (message.length() > 500) {
            return message.substring(0, 500) + "...";
        }
        return message;
    }

    private record AdapterFetchOutcome(
            List<NormalizedEventRecord> records,
            Throwable error,
            long fetchDurationMs,
            int retryCount,
            int timeoutCount
    ) {
        static AdapterFetchOutcome failure(Throwable error, long fetchDurationMs) {
            int retries = 0;
            int timeouts = 0;
            if (error instanceof IngestionException ie) {
                retries = ie.getRetryCount();
                timeouts = ie.getTimeoutCount();
            } else if (IngestionFeedClient.isTimeoutException(error)) {
                timeouts = 1;
            }
            return new AdapterFetchOutcome(List.of(), error, fetchDurationMs, retries, timeouts);
        }
    }

    private record BatchPersistenceStats(int inserted, int updated, int skipped, int failed, int dbFailures) {}

    public record IngestionResult(
            String sourceId,
            int newEventsCount,
            int updatedEventsCount,
            int failedEventsCount,
            String status,
            String errorMessage,
            int fetchedEventsCount,
            int skippedEventsCount,
            long fetchDurationMs,
            long dbDurationMs,
            int retryCount,
            int timeoutCount,
            int dbConnectionFailures
    ) {
        public IngestionResult(
                String sourceId,
                int newEventsCount,
                int updatedEventsCount,
                int failedEventsCount,
                String status,
                String errorMessage
        ) {
            this(sourceId, newEventsCount, updatedEventsCount, failedEventsCount, status, errorMessage,
                    newEventsCount + updatedEventsCount + failedEventsCount, 0, 0L, 0L, 0, 0, 0);
        }
    }
}

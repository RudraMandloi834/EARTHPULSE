package com.earthpulse.api.processing.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.processing.ProcessingProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Manages atomic database-backed article claiming using PostgreSQL SKIP LOCKED.
 * Prevents duplicate processing across concurrent workers and reclaims expired leases.
 */
@Service
public class ProcessingLeaseService {

    private static final Logger log = LoggerFactory.getLogger(ProcessingLeaseService.class);

    private final CollectedArticleRepository collectedArticleRepository;
    private final ProcessingProperties properties;

    public ProcessingLeaseService(
            CollectedArticleRepository collectedArticleRepository,
            ProcessingProperties properties
    ) {
        this.collectedArticleRepository = collectedArticleRepository;
        this.properties = properties;
    }

    /**
     * Atomically claims a batch of unprocessed articles for a worker.
     */
    @Transactional
    public List<CollectedArticleEntity> claimDueArticles(String workerId, int limit) {
        Instant now = Instant.now();

        // 1. Recover expired leases from crashed or timed-out workers
        int reclaimed = collectedArticleRepository.reclaimExpiredProcessingLeases(now);
        if (reclaimed > 0) {
            log.info("Reclaimed {} expired processing leases from previous workers.", reclaimed);
        }

        // 2. Select due article IDs with FOR UPDATE SKIP LOCKED
        List<UUID> dueIds = collectedArticleRepository.findDueForProcessingIdsForUpdate(now, limit);
        if (dueIds == null || dueIds.isEmpty()) {
            return Collections.emptyList();
        }

        // 3. Atomically acquire leases
        Instant leaseExpiresAt = now.plus(Duration.ofMinutes(properties.getLeaseDurationMinutes()));
        collectedArticleRepository.claimProcessingLeases(dueIds, workerId, leaseExpiresAt);

        // 4. Return claimed article entities
        return collectedArticleRepository.findAllById(dueIds);
    }

    /**
     * Releases lease on a single article back to PENDING.
     */
    @Transactional
    public void releaseLease(UUID articleId, String workerId) {
        collectedArticleRepository.releaseProcessingLease(articleId, workerId);
    }

    /**
     * Releases leases on multiple unprocessed articles in a single SQL statement.
     */
    @Transactional
    public int releaseLeases(List<UUID> articleIds, String workerId) {
        if (articleIds == null || articleIds.isEmpty()) {
            return 0;
        }
        return collectedArticleRepository.releaseProcessingLeases(articleIds, workerId);
    }

    /**
     * Releases all leases held by a worker instance (e.g. during graceful shutdown).
     */
    @Transactional
    public void releaseAllLeasesForWorker(String workerId) {
        int released = collectedArticleRepository.releaseAllProcessingLeasesForWorker(workerId);
        if (released > 0) {
            log.info("Released {} held processing leases for worker: {}", released, workerId);
        }
    }

    /**
     * Counts how many articles are currently due for processing.
     */
    @Transactional(readOnly = true)
    public long countDueArticles() {
        return collectedArticleRepository.countDueForProcessing(Instant.now());
    }
}

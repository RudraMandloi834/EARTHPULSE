package com.earthpulse.api.collection.service;

import com.earthpulse.api.collection.CollectionProperties;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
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
 * Manages atomic database-backed source claiming using PostgreSQL locks.
 * Prevents overlapping worker runs and reclaims abandoned leases after crashes.
 */
@Service
public class CollectionLeaseService {

    private static final Logger log = LoggerFactory.getLogger(CollectionLeaseService.class);

    private final PublisherSourceRepository sourceRepository;
    private final CollectionProperties properties;

    public CollectionLeaseService(PublisherSourceRepository sourceRepository, CollectionProperties properties) {
        this.sourceRepository = sourceRepository;
        this.properties = properties;
    }

    /**
     * Atomically claims a batch of due sources for a worker.
     */
    @Transactional
    public List<PublisherSourceEntity> claimDueSources(String workerId, int limit) {
        Instant now = Instant.now();

        // 1. Recover expired leases from crashed workers
        int reclaimed = sourceRepository.reclaimExpiredLeases(now);
        if (reclaimed > 0) {
            log.info("Reclaimed {} expired collection leases from crashed workers.", reclaimed);
        }

        // 2. Select due source IDs with FOR UPDATE SKIP LOCKED
        List<UUID> dueIds = sourceRepository.findDueSourceIdsForUpdate(now, limit);
        if (dueIds == null || dueIds.isEmpty()) {
            return Collections.emptyList();
        }

        // 3. Atomically acquire lease
        Instant leaseExpiresAt = now.plus(Duration.ofMinutes(properties.getLeaseDurationMinutes()));
        sourceRepository.claimLeases(dueIds, workerId, now, leaseExpiresAt);

        // 4. Return claimed source entities with eagerly fetched publisher
        return sourceRepository.findAllWithPublisherByIdIn(dueIds);
    }

    /**
     * Releases a lease on a specific source.
     */
    @Transactional
    public void releaseLease(UUID sourceId, String workerId) {
        sourceRepository.releaseLease(sourceId, workerId);
    }

    /**
     * Releases all leases held by a worker instance (e.g. during graceful shutdown).
     */
    @Transactional
    public void releaseAllLeasesForWorker(String workerId) {
        int released = sourceRepository.releaseAllLeasesForWorker(workerId);
        if (released > 0) {
            log.info("Released {} held leases for worker: {}", released, workerId);
        }
    }

    /**
     * Counts how many sources are currently due for collection.
     */
    @Transactional(readOnly = true)
    public long countDueSources() {
        return sourceRepository.countDueSources(Instant.now());
    }
}

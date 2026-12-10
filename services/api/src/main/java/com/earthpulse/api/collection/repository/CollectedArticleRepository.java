package com.earthpulse.api.collection.repository;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Repository
public interface CollectedArticleRepository extends JpaRepository<CollectedArticleEntity, UUID> {

    boolean existsBySourceIdAndNormalizedUrlHash(UUID sourceId, String normalizedUrlHash);

    @Query("SELECT a.normalizedUrlHash FROM CollectedArticleEntity a WHERE a.sourceId = :sourceId AND a.normalizedUrlHash IN :hashes")
    Set<String> findExistingUrlHashes(@Param("sourceId") UUID sourceId, @Param("hashes") Collection<String> hashes);

    boolean existsByNormalizedUrlHash(String normalizedUrlHash);

    Optional<CollectedArticleEntity> findByNormalizedUrlHash(String normalizedUrlHash);

    List<CollectedArticleEntity> findBySourceIdOrderByPublishedAtDesc(UUID sourceId, Pageable pageable);

    List<CollectedArticleEntity> findByPublisherIdOrderByPublishedAtDesc(UUID publisherId, Pageable pageable);

    Page<CollectedArticleEntity> findAllByOrderByCollectedAtDesc(Pageable pageable);

    @Query("SELECT a FROM CollectedArticleEntity a WHERE a.publishedAt >= :since OR (a.publishedAt IS NULL AND a.collectedAt >= :since) ORDER BY a.collectedAt DESC")
    List<CollectedArticleEntity> findRecentArticles(@Param("since") Instant since, Pageable pageable);

    long countByPublisherId(UUID publisherId);

    long countBySourceId(UUID sourceId);

    long countByProcessingStatus(String processingStatus);

    @Query("SELECT COUNT(a) FROM CollectedArticleEntity a " +
           "WHERE a.processingStatus IN ('PENDING', 'FAILED') " +
           "AND (a.processingLeaseExpiresAt IS NULL OR a.processingLeaseExpiresAt < :now)")
    long countDueForProcessing(@Param("now") Instant now);

    @Query(value = "SELECT id FROM collected_articles " +
                   "WHERE processing_status IN ('PENDING', 'FAILED') " +
                   "AND (processing_lease_expires_at IS NULL OR processing_lease_expires_at < :now) " +
                   "ORDER BY CASE WHEN processing_status = 'PENDING' THEN 0 ELSE 1 END, collected_at ASC " +
                   "LIMIT :limit FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<UUID> findDueForProcessingIdsForUpdate(@Param("now") Instant now, @Param("limit") int limit);

    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE CollectedArticleEntity a SET a.processingLeaseId = :workerId, " +
           "a.processingStatus = 'PROCESSING', a.processingLeaseExpiresAt = :leaseExpiresAt " +
           "WHERE a.id IN :ids")
    int claimProcessingLeases(@Param("ids") List<UUID> ids,
                              @Param("workerId") String workerId,
                              @Param("leaseExpiresAt") Instant leaseExpiresAt);

    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE CollectedArticleEntity a SET a.processingLeaseId = null, " +
           "a.processingLeaseExpiresAt = null, a.processingStatus = 'PENDING' " +
           "WHERE a.id = :articleId AND a.processingLeaseId = :workerId")
    int releaseProcessingLease(@Param("articleId") UUID articleId, @Param("workerId") String workerId);

    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE CollectedArticleEntity a SET a.processingLeaseId = null, " +
           "a.processingLeaseExpiresAt = null, a.processingStatus = 'PENDING' " +
           "WHERE a.id IN :articleIds AND a.processingLeaseId = :workerId")
    int releaseProcessingLeases(@Param("articleIds") List<UUID> articleIds, @Param("workerId") String workerId);

    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE CollectedArticleEntity a SET a.processingLeaseId = null, " +
           "a.processingLeaseExpiresAt = null, a.processingStatus = 'PENDING' " +
           "WHERE a.processingLeaseId = :workerId")
    int releaseAllProcessingLeasesForWorker(@Param("workerId") String workerId);

    @org.springframework.data.jpa.repository.Modifying
    @Query("UPDATE CollectedArticleEntity a SET a.processingLeaseId = null, " +
           "a.processingLeaseExpiresAt = null, a.processingStatus = 'PENDING' " +
           "WHERE a.processingStatus = 'PROCESSING' AND a.processingLeaseExpiresAt < :now")
    int reclaimExpiredProcessingLeases(@Param("now") Instant now);
}

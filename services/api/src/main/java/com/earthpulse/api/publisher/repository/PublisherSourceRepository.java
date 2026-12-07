package com.earthpulse.api.publisher.repository;

import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PublisherSourceRepository extends JpaRepository<PublisherSourceEntity, UUID> {

    @Query("SELECT s FROM PublisherSourceEntity s JOIN FETCH s.publisher WHERE s.id IN :ids")
    List<PublisherSourceEntity> findAllWithPublisherByIdIn(@Param("ids") List<UUID> ids);

    @Query("SELECT s FROM PublisherSourceEntity s WHERE s.publisher.id = :publisherId")
    List<PublisherSourceEntity> findByPublisherId(@Param("publisherId") UUID publisherId);

    @Query("SELECT s FROM PublisherSourceEntity s WHERE s.publisher.id = :publisherId AND s.sourceUrl = :sourceUrl")
    Optional<PublisherSourceEntity> findByPublisherIdAndSourceUrl(@Param("publisherId") UUID publisherId, @Param("sourceUrl") String sourceUrl);

    @Query("SELECT COUNT(s) > 0 FROM PublisherSourceEntity s WHERE s.publisher.id = :publisherId AND s.sourceUrl = :sourceUrl")
    boolean existsByPublisherIdAndSourceUrl(@Param("publisherId") UUID publisherId, @Param("sourceUrl") String sourceUrl);

    long countBySourceType(AccessMethod sourceType);

    long countByEligibilityStatus(PolicyEligibility eligibilityStatus);

    long countByHealthStatus(HealthStatus healthStatus);

    List<PublisherSourceEntity> findByActiveTrueAndEligibilityStatus(PolicyEligibility eligibilityStatus);

    @Query("SELECT s.sourceType, COUNT(s) FROM PublisherSourceEntity s GROUP BY s.sourceType")
    List<Object[]> countSourcesByMethod();

    @Query("SELECT COUNT(s) FROM PublisherSourceEntity s " +
           "WHERE s.active = true " +
           "AND s.eligibilityStatus = com.earthpulse.api.publisher.model.PolicyEligibility.ALLOWED " +
           "AND s.sourceType != com.earthpulse.api.publisher.model.AccessMethod.PERMITTED_HTML " +
           "AND (s.nextFetchAt IS NULL OR s.nextFetchAt <= :now) " +
           "AND (s.cooldownUntil IS NULL OR s.cooldownUntil <= :now) " +
           "AND (s.leaseExpiresAt IS NULL OR s.leaseExpiresAt < :now)")
    long countDueSources(@Param("now") Instant now);

    @Query(value = "SELECT id FROM publisher_sources " +
                   "WHERE active = true " +
                   "AND eligibility_status = 'ALLOWED' " +
                   "AND source_type != 'PERMITTED_HTML' " +
                   "AND (next_fetch_at IS NULL OR next_fetch_at <= :now) " +
                   "AND (cooldown_until IS NULL OR cooldown_until <= :now) " +
                   "AND (lease_expires_at IS NULL OR lease_expires_at < :now) " +
                   "ORDER BY next_fetch_at ASC NULLS FIRST " +
                   "LIMIT :limit " +
                   "FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<UUID> findDueSourceIdsForUpdate(@Param("now") Instant now, @Param("limit") int limit);

    @Modifying
    @Query("UPDATE PublisherSourceEntity s " +
           "SET s.leaseId = :leaseId, " +
           "    s.leaseAcquiredAt = :now, " +
           "    s.leaseExpiresAt = :leaseExpiresAt, " +
           "    s.lastAttemptAt = :now " +
           "WHERE s.id IN (:ids)")
    int claimLeases(
            @Param("ids") List<UUID> ids,
            @Param("leaseId") String leaseId,
            @Param("now") Instant now,
            @Param("leaseExpiresAt") Instant leaseExpiresAt
    );

    @Modifying
    @Query("UPDATE PublisherSourceEntity s " +
           "SET s.leaseId = null, s.leaseAcquiredAt = null, s.leaseExpiresAt = null " +
           "WHERE s.id = :id AND s.leaseId = :leaseId")
    int releaseLease(@Param("id") UUID id, @Param("leaseId") String leaseId);

    @Modifying
    @Query("UPDATE PublisherSourceEntity s " +
           "SET s.leaseId = null, s.leaseAcquiredAt = null, s.leaseExpiresAt = null " +
           "WHERE s.leaseId = :leaseId")
    int releaseAllLeasesForWorker(@Param("leaseId") String leaseId);

    @Modifying
    @Query("UPDATE PublisherSourceEntity s " +
           "SET s.leaseId = null, s.leaseAcquiredAt = null, s.leaseExpiresAt = null " +
           "WHERE s.leaseExpiresAt IS NOT NULL AND s.leaseExpiresAt < :now")
    int reclaimExpiredLeases(@Param("now") Instant now);
}

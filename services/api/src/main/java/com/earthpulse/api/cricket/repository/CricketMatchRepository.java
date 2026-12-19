package com.earthpulse.api.cricket.repository;

import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface CricketMatchRepository extends JpaRepository<CricketMatchEntity, String>, CricketMatchRepositoryCustom {

    Optional<CricketMatchEntity> findByProviderAndProviderId(String provider, String providerId);

    @Query("""
            SELECT m FROM CricketMatchEntity m
            WHERE m.status = :status
              AND NOT EXISTS (
                    SELECT 1 FROM CricketProviderMappingEntity pm
                    WHERE pm.provider = m.provider
                      AND pm.providerId = m.providerId
                      AND pm.internalId <> m.id
                  )
            ORDER BY m.scheduledAt ASC
            """)
    List<CricketMatchEntity> findByStatusOrderByScheduledAtAsc(@Param("status") String status);

    @Query("""
            SELECT m FROM CricketMatchEntity m
            WHERE m.status IN :statuses
              AND NOT EXISTS (
                    SELECT 1 FROM CricketProviderMappingEntity pm
                    WHERE pm.provider = m.provider
                      AND pm.providerId = m.providerId
                      AND pm.internalId <> m.id
                  )
            ORDER BY m.scheduledAt ASC
            """)
    List<CricketMatchEntity> findByStatusInOrderByScheduledAtAsc(@Param("statuses") Collection<String> statuses);

    @Query("""
            SELECT m FROM CricketMatchEntity m
            WHERE m.scheduledAt BETWEEN :windowStart AND :windowEnd
              AND NOT EXISTS (
                    SELECT 1 FROM CricketProviderMappingEntity pm
                    WHERE pm.provider = m.provider
                      AND pm.providerId = m.providerId
                      AND pm.internalId <> m.id
                  )
            ORDER BY m.scheduledAt ASC
            """)
    List<CricketMatchEntity> findCandidatesInTimeWindow(
            @Param("windowStart") OffsetDateTime windowStart,
            @Param("windowEnd") OffsetDateTime windowEnd);

    /**
     * Featured-match candidate pool: scheduled fixtures inside the approved
     * window plus every active-status row (the ranker verifies live freshness
     * and rejects anomalies such as future-scheduled LIVE rows). Read-only and
     * provider-free; uses the existing {@code (status, scheduled_at)} indexes.
     */
    @Query("""
            SELECT m FROM CricketMatchEntity m
            WHERE m.scheduledAt IS NOT NULL
              AND m.scheduledAt <= :horizonEnd
              AND (
                    (m.status = 'SCHEDULED' AND m.scheduledAt > :graceStart)
                 OR (m.status IN :activeStatuses)
                  )
              AND NOT EXISTS (
                    SELECT 1 FROM CricketProviderMappingEntity pm
                    WHERE pm.provider = m.provider
                      AND pm.providerId = m.providerId
                      AND pm.internalId <> m.id
                  )
            ORDER BY m.scheduledAt ASC, m.id ASC
            """)
    List<CricketMatchEntity> findFeaturedCandidates(
            @Param("graceStart") OffsetDateTime graceStart,
            @Param("horizonEnd") OffsetDateTime horizonEnd,
            @Param("activeStatuses") Collection<String> activeStatuses);

    List<CricketMatchEntity> findAllByOrderByScheduledAtAsc();

    /**
     * Provider fixtures inside a scheduled-time window. Used to line a
     * canonical match up with the same fixture as published by another
     * provider (for example Highlightly match squads).
     */
    List<CricketMatchEntity> findByProviderAndScheduledAtBetweenOrderByScheduledAtAsc(
            String provider, OffsetDateTime start, OffsetDateTime end);

    boolean existsByProviderAndProviderId(String provider, String providerId);

    @Modifying
    @Query(value = """
            UPDATE cricket_matches
            SET scorecard_available = FALSE,
                updated_at = CURRENT_TIMESTAMP
            WHERE scorecard_available IS TRUE
              AND id IN (SELECT match_id FROM cricket_scorecards WHERE updated_at < :cutoff)
            """, nativeQuery = true)
    int resetScorecardAvailabilityForExpired(@Param("cutoff") Instant cutoff);
}

package com.earthpulse.api.ingestion;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface IngestionSourceStatusRepository extends JpaRepository<IngestionSourceStatusEntity, String> {

    Optional<IngestionSourceStatusEntity> findBySourceId(String sourceId);

    /**
     * Atomically initializes a source status row if absent without racing on duplicate primary keys.
     */
    @Modifying(flushAutomatically = true)
    @Transactional
    @Query(value = """
            INSERT INTO ingestion_source_status (
                source_id, source_name, enabled, last_status,
                events_ingested_count, events_updated_count, consecutive_failures, updated_at
            ) VALUES (
                :sourceId, :sourceName, :enabled, 'IDLE',
                0, 0, 0, :now
            )
            ON CONFLICT (source_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("sourceId") String sourceId,
            @Param("sourceName") String sourceName,
            @Param("enabled") boolean enabled,
            @Param("now") Instant now
    );

    /**
     * Atomically inserts or updates execution status and accumulates counters without read-modify-write races.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Transactional
    @Query(value = """
            INSERT INTO ingestion_source_status (
                source_id, source_name, enabled, last_attempt_at, last_success_at, last_status,
                last_error_message, events_ingested_count, events_updated_count, consecutive_failures, updated_at
            ) VALUES (
                :sourceId, :sourceName, :enabled, :attemptAt,
                CASE WHEN :updateSuccessAt = true THEN CAST(:attemptAt AS TIMESTAMPTZ) ELSE CAST(NULL AS TIMESTAMPTZ) END,
                :status, NULLIF(CAST(:errorMessage AS VARCHAR(1024)), ''), :newCount, :updatedCount,
                CASE WHEN :resetFailures = true THEN 0 ELSE 1 END,
                :attemptAt
            )
            ON CONFLICT (source_id) DO UPDATE SET
                source_name = EXCLUDED.source_name,
                enabled = EXCLUDED.enabled,
                last_attempt_at = EXCLUDED.last_attempt_at,
                last_success_at = CASE
                    WHEN :updateSuccessAt = true THEN EXCLUDED.last_success_at
                    ELSE ingestion_source_status.last_success_at
                END,
                last_status = EXCLUDED.last_status,
                last_error_message = EXCLUDED.last_error_message,
                events_ingested_count = ingestion_source_status.events_ingested_count + :newCount,
                events_updated_count = ingestion_source_status.events_updated_count + :updatedCount,
                consecutive_failures = CASE
                    WHEN :resetFailures = true THEN 0
                    ELSE ingestion_source_status.consecutive_failures + 1
                END,
                updated_at = EXCLUDED.updated_at
            """, nativeQuery = true)
    int upsertExecutionStatus(
            @Param("sourceId") String sourceId,
            @Param("sourceName") String sourceName,
            @Param("enabled") boolean enabled,
            @Param("attemptAt") Instant attemptAt,
            @Param("updateSuccessAt") boolean updateSuccessAt,
            @Param("status") String status,
            @Param("errorMessage") String errorMessage,
            @Param("newCount") long newCount,
            @Param("updatedCount") long updatedCount,
            @Param("resetFailures") boolean resetFailures
    );
}

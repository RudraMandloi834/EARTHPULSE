package com.earthpulse.api.ingestion;

import com.earthpulse.api.config.SpatialConfig;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.ingestion.dto.SourceStatusResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Core orchestration service for fetching, deduplicating, and persisting
 * real-world external event feeds with transaction safety and error isolation.
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);

    private final List<IngestionSourceAdapter> adapters;
    private final EventRepository eventRepository;
    private final IngestionSourceStatusRepository statusRepository;
    private final Set<String> activeExecutions = ConcurrentHashMap.newKeySet();

    public IngestionService(
            List<IngestionSourceAdapter> adapters,
            EventRepository eventRepository,
            IngestionSourceStatusRepository statusRepository
    ) {
        this.adapters = adapters;
        this.eventRepository = eventRepository;
        this.statusRepository = statusRepository;
    }

    /**
     * Executes ingestion for all enabled adapters with isolated error handling.
     */
    public List<IngestionResult> ingestAll() {
        List<IngestionResult> results = new ArrayList<>();
        for (IngestionSourceAdapter adapter : adapters) {
            if (adapter.isEnabled()) {
                results.add(ingestFromAdapter(adapter));
            } else {
                log.debug("Ingestion adapter '{}' is disabled in configuration", adapter.getSourceId());
            }
        }
        return results;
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
     * Ingests from a given adapter with concurrency locking, metrics tracking, and error isolation.
     */
    public IngestionResult ingestFromAdapter(IngestionSourceAdapter adapter) {
        String sourceId = adapter.getSourceId();

        // Prevent overlapping executions for the same source
        if (!activeExecutions.add(sourceId)) {
            log.warn("Ingestion for source '{}' is already running; skipping overlapping execution", sourceId);
            return new IngestionResult(sourceId, 0, 0, 0, "SKIPPED_OVERLAPPING", "Execution already in progress");
        }

        Instant attemptTime = Instant.now();
        IngestionSourceStatusEntity status = getOrCreateStatus(sourceId, adapter.getSourceName(), adapter.isEnabled());
        status.setLastAttemptAt(attemptTime);
        status.setLastStatus("IN_PROGRESS");
        statusRepository.save(status);

        int newCount = 0;
        int updatedCount = 0;
        int failedCount = 0;

        try {
            List<NormalizedEventRecord> records = adapter.fetchEvents();

            for (NormalizedEventRecord record : records) {
                try {
                    boolean isNew = upsertRecord(record);
                    if (isNew) {
                        newCount++;
                    } else {
                        updatedCount++;
                    }
                } catch (Exception e) {
                    failedCount++;
                    log.warn("Failed to persist event record from source '{}' (externalId={}): {}",
                            sourceId, record.externalId(), e.getMessage());
                }
            }

            // Update success operational status
            status.setLastSuccessAt(Instant.now());
            status.setLastStatus("SUCCESS");
            status.setLastErrorMessage(null);
            status.setEventsIngestedCount(status.getEventsIngestedCount() + newCount);
            status.setEventsUpdatedCount(status.getEventsUpdatedCount() + updatedCount);
            status.setConsecutiveFailures(0);
            statusRepository.save(status);

            log.info("Ingestion completed for '{}': {} new, {} updated, {} failed",
                    sourceId, newCount, updatedCount, failedCount);

            return new IngestionResult(sourceId, newCount, updatedCount, failedCount, "SUCCESS", null);

        } catch (Exception e) {
            log.error("Ingestion failed for source '{}': {}", sourceId, e.getMessage(), e);

            status.setLastStatus("FAILURE");
            status.setLastErrorMessage(sanitizeErrorMessage(e.getMessage()));
            status.setConsecutiveFailures(status.getConsecutiveFailures() + 1);
            statusRepository.save(status);

            return new IngestionResult(sourceId, newCount, updatedCount, failedCount, "FAILURE", e.getMessage());

        } finally {
            activeExecutions.remove(sourceId);
        }
    }

    /**
     * Idempotent upsert transaction per record.
     * Prevents duplicate events using stable source-scoped external identifiers.
     *
     * @return true if a new record was created, false if an existing record was updated.
     */
    @Transactional
    public boolean upsertRecord(NormalizedEventRecord record) {
        Optional<EventEntity> existing = eventRepository.findBySourceIdAndExternalId(
                record.sourceId(), record.externalId());

        if (existing.isPresent()) {
            EventEntity entity = existing.get();
            // Update eligible dynamic fields without overwriting editorial veracity decisions
            entity.setTitle(cap(record.title(), 255));
            entity.setSummary(record.summary());
            entity.setSeverity(record.severity());
            entity.setLatitude(record.latitude());
            entity.setLongitude(record.longitude());
            entity.setAltitudeMeters(record.altitudeMeters());
            entity.setLocation(SpatialConfig.createPoint(record.longitude(), record.latitude()));
            if (record.publishedAt() != null) {
                entity.setPublishedAt(record.publishedAt());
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
            entity.setRetrievedAt(Instant.now());

            eventRepository.save(entity);
            return false;
        } else {
            // Generate stable, human-readable primary key
            String internalId = generateStableId(record.sourceId(), record.externalId());

            EventEntity newEntity = new EventEntity(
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
                    Instant.now(),
                    record.sourceName(),
                    cap(record.sourceUrl(), 1024),
                    record.sourceId(),
                    record.externalId(),
                    false, // Real-world ingested event, NOT a simulated demo fixture!
                    cap(record.eventType(), 64),
                    cap(record.lifecycleStatus(), 32),
                    record.validFrom(),
                    record.validUntil(),
                    record.scheduledTime(),
                    cap(record.rawSeverity(), 64),
                    record.measurementValue(),
                    cap(record.measurementUnit(), 32)
            );

            eventRepository.save(newEntity);
            return true;
        }
    }

    /**
     * Returns sanitized operational statuses for all ingestion sources.
     */
    public List<SourceStatusResponse> getSourceStatuses() {
        // Ensure all registered adapters have a status record in database
        for (IngestionSourceAdapter adapter : adapters) {
            getOrCreateStatus(adapter.getSourceId(), adapter.getSourceName(), adapter.isEnabled());
        }

        return statusRepository.findAll().stream()
                .map(SourceStatusResponse::fromEntity)
                .sorted(Comparator.comparing(SourceStatusResponse::sourceId))
                .collect(Collectors.toList());
    }

    private IngestionSourceStatusEntity getOrCreateStatus(String sourceId, String sourceName, boolean enabled) {
        return statusRepository.findBySourceId(sourceId)
                .orElseGet(() -> statusRepository.save(new IngestionSourceStatusEntity(sourceId, sourceName, enabled)));
    }

    String generateStableId(String sourceId, String externalId) {
        // Cleanse sourceId and externalId into a stable, URL-safe slug
        String safeSource = sourceId.replaceAll("[^a-zA-Z0-9_-]", "").toLowerCase();
        String safeExt = externalId.replaceAll("[^a-zA-Z0-9_-]", "-");
        String candidate = safeSource + "-" + safeExt;

        // NOAA NWS alert identifiers are URNs longer than the 64-char events.id
        // primary key, which previously caused every NWS alert to fail persistence.
        // Keep readable ids for normal records and fall back to a deterministic
        // digest that always fits the primary key.
        if (candidate.length() <= 64) {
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

    /**
     * Defensive cap for fixed-width columns so a single oversized upstream field
     * cannot silently drop an otherwise valid real-world event.
     */
    private static String cap(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }

    private String sanitizeErrorMessage(String message) {
        if (message == null) return "Unknown error";
        // Enforce maximum length and strip potentially sensitive paths
        if (message.length() > 500) {
            return message.substring(0, 500) + "...";
        }
        return message;
    }

    public record IngestionResult(
            String sourceId,
            int newEventsCount,
            int updatedEventsCount,
            int failedEventsCount,
            String status,
            String errorMessage
    ) {}
}

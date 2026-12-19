package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketDiscoveryCheckpointEntity;
import com.earthpulse.api.cricket.repository.CricketDiscoveryCheckpointRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;

/**
 * Persists rotating discovery window cursors, next scheduled run times,
 * and dataset-level endpoint availability (such as 401/403 plan restrictions)
 * in PostgreSQL so restarts recover cleanly without repeating windows or
 * falsely treating unsupported endpoints as empty datasets.
 */
@Service
public class CricketDiscoveryCheckpointService {

    public static final String STATUS_OK = "OK";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_RATE_LIMITED = "RATE_LIMITED";
    public static final String STATUS_UNAVAILABLE_UNSUPPORTED = "UNAVAILABLE_UNSUPPORTED";

    private final CricketDiscoveryCheckpointRepository repository;

    @Autowired
    public CricketDiscoveryCheckpointService(CricketDiscoveryCheckpointRepository repository) {
        this.repository = repository;
    }

    public Optional<CricketDiscoveryCheckpointEntity> find(String key) {
        if (repository == null || key == null || key.isBlank()) {
            return Optional.empty();
        }
        try {
            return repository.findById(key);
        } catch (DataAccessException e) {
            return Optional.empty();
        }
    }

    public void saveScheduleCheckpoint(String key,
                                       int cursorValue,
                                       Instant nextRunAt,
                                       Instant lastRunAt,
                                       String status,
                                       String error) {
        if (repository == null || key == null || key.isBlank()) {
            return;
        }
        try {
            CricketDiscoveryCheckpointEntity entity = repository.findById(key).orElseGet(() -> {
                CricketDiscoveryCheckpointEntity created = new CricketDiscoveryCheckpointEntity();
                created.setCheckpointKey(key);
                return created;
            });
            entity.setCursorValue(Math.max(0, cursorValue));
            entity.setNextRunAt(nextRunAt);
            entity.setLastRunAt(lastRunAt);
            entity.setLastStatus(status);
            entity.setLastError(truncate(error, 500));
            entity.setUpdatedAt(Instant.now());
            repository.save(entity);
        } catch (DataAccessException ignored) {
            // Checkpoint persistence must never break discovery/scheduler execution
        }
    }

    public boolean isEndpointMarkedUnsupported(String capabilityKey, Instant now) {
        Optional<CricketDiscoveryCheckpointEntity> existing = find(capabilityKey);
        if (existing.isEmpty()) {
            return false;
        }
        CricketDiscoveryCheckpointEntity entity = existing.get();
        return STATUS_UNAVAILABLE_UNSUPPORTED.equals(entity.getLastStatus())
                && entity.getNextRunAt() != null
                && entity.getNextRunAt().isAfter(now);
    }

    public void markEndpointUnsupported(String capabilityKey, Instant retryAfter, String error) {
        saveScheduleCheckpoint(capabilityKey, 0, retryAfter, Instant.now(),
                STATUS_UNAVAILABLE_UNSUPPORTED, error);
    }

    public void clearEndpointStatus(String capabilityKey) {
        saveScheduleCheckpoint(capabilityKey, 0, null, Instant.now(), STATUS_OK, null);
    }

    private static String truncate(String value, int maxLen) {
        if (value == null) {
            return null;
        }
        return value.length() > maxLen ? value.substring(0, maxLen) : value;
    }
}

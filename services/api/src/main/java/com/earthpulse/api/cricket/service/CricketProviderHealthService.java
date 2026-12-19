package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketProviderHealthEntity;
import com.earthpulse.api.cricket.model.CricketProvider;
import com.earthpulse.api.cricket.repository.CricketProviderHealthRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Optional;

/**
 * Persists provider call health so failures, consecutive errors, and 429
 * cooldowns are observable and recoverable across process restarts without
 * logging credentials or full response bodies.
 */
@Service
public class CricketProviderHealthService {

    private final CricketProviderHealthRepository repository;

    public CricketProviderHealthService(CricketProviderHealthRepository repository) {
        this.repository = repository;
    }

    public void markSuccess(CricketProvider provider) {
        CricketProviderHealthEntity entity = load(provider);
        entity.setStatus("UP");
        entity.setLastSuccessAt(Instant.now());
        entity.setConsecutiveFailures(0);
        entity.setLastError(null);
        entity.setUpdatedAt(Instant.now());
        repository.save(entity);
    }

    public void markFailure(CricketProvider provider, String error) {
        CricketProviderHealthEntity entity = load(provider);
        entity.setStatus("DOWN");
        entity.setLastFailureAt(Instant.now());
        entity.setConsecutiveFailures(entity.getConsecutiveFailures() + 1);
        String safe = error == null ? "provider request failed" : error;
        entity.setLastError(safe.length() > 500 ? safe.substring(0, 500) : safe);
        entity.setUpdatedAt(Instant.now());
        repository.save(entity);
    }

    public Optional<CricketProviderHealthEntity> findHealth(CricketProvider provider) {
        if (provider == null) {
            return Optional.empty();
        }
        return repository.findById(provider.name());
    }

    private CricketProviderHealthEntity load(CricketProvider provider) {
        return repository.findById(provider.name()).orElseGet(() -> {
            CricketProviderHealthEntity entity = new CricketProviderHealthEntity();
            entity.setProvider(provider.name());
            return entity;
        });
    }
}

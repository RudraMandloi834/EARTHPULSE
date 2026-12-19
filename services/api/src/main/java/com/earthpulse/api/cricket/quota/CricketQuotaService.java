package com.earthpulse.api.cricket.quota;

import com.earthpulse.api.cricket.model.CricketProvider;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;

/**
 * Cricket-only quota guard backed by PostgreSQL. It records every outbound
 * provider request before it happens and records the outcome afterwards.
 * Credentials never enter this class.
 */
@Service
public class CricketQuotaService implements CricketQuotaGuard {

    private static final Logger log = LoggerFactory.getLogger(CricketQuotaService.class);

    private final CricketUsageRepository repository;
    private final CricketQuotaProperties properties;
    private final MeterRegistry meterRegistry;
    private final Clock clock;

    @Autowired
    public CricketQuotaService(CricketUsageRepository repository,
                               CricketQuotaProperties properties,
                               MeterRegistry meterRegistry) {
        this(repository, properties, meterRegistry, Clock.systemUTC());
    }

    CricketQuotaService(CricketUsageRepository repository,
                        CricketQuotaProperties properties,
                        MeterRegistry meterRegistry,
                        Clock clock) {
        this.repository = repository;
        this.properties = properties;
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    @Override
    public void acquire(CricketProvider provider, boolean priority) {
        acquire(provider, priority, priority ? "live_priority" : "standard");
    }

    @Override
    public void acquire(CricketProvider provider, boolean priority, String reason) {
        int limit = priority
                ? properties.getDailyBudget(provider)
                : properties.getNormalLimit(provider);
        LocalDate day = today();
        try {
            if (!repository.tryAcquire(provider.name(), day, limit)) {
                repository.recordSkipped(provider.name(), day);
                counter(provider, "skipped").increment();
                log.warn("Cricket provider {} request skipped (reason={}): daily budget exhausted for {}",
                        provider.name(), reason, day);
                throw new CricketQuotaExceededException(provider);
            }
            log.info("Cricket provider request reserved: provider={}, priority={}, utcDay={}, reason={}",
                    provider.name(), priority, day, reason);
        } catch (DataAccessException e) {
            // Fail closed: without accounting a shared daily budget cannot be
            // protected across instances. No provider request is made.
            counter(provider, "accounting_failure").increment();
            log.warn("Cricket quota accounting unavailable for {} (reason={}): {}",
                    provider.name(), reason, e.getClass().getSimpleName());
            throw new CricketQuotaExceededException(provider);
        }
    }

    @Override
    public boolean hasNormalBudget(CricketProvider provider) {
        LocalDate day = today();
        int normalLimit = properties.getNormalLimit(provider);
        if (normalLimit <= 0) {
            return false;
        }
        try {
            return repository.findByDay(day).stream()
                    .filter(row -> provider.name().equals(row.provider()))
                    .mapToInt(CricketUsageRepository.UsageRow::requestCount)
                    .findFirst()
                    .orElse(0) < normalLimit;
        } catch (DataAccessException e) {
            return false;
        }
    }

    @Override
    public void recordSuccess(CricketProvider provider) {
        recordOutcome(provider, CricketUsageRepository.Outcome.SUCCESS, "success");
    }

    @Override
    public void recordFailure(CricketProvider provider, boolean rateLimited) {
        recordOutcome(provider, rateLimited
                ? CricketUsageRepository.Outcome.RATE_LIMITED
                : CricketUsageRepository.Outcome.FAILURE,
                rateLimited ? "rate_limited" : "failure");
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    private void recordOutcome(CricketProvider provider,
                               CricketUsageRepository.Outcome outcome,
                               String metricOutcome) {
        try {
            repository.recordOutcome(provider.name(), today(), outcome);
            counter(provider, metricOutcome).increment();
        } catch (DataAccessException e) {
            log.warn("Cricket quota outcome could not be persisted for {}: {}",
                    provider.name(), e.getClass().getSimpleName());
        }
    }

    private Counter counter(CricketProvider provider, String outcome) {
        return Counter.builder("cricket.provider.requests")
                .description("Cricket provider request outcomes")
                .tag("provider", provider.name())
                .tag("outcome", outcome)
                .register(meterRegistry);
    }
}

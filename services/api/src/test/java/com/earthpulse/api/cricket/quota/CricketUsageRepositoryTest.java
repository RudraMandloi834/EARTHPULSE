package com.earthpulse.api.cricket.quota;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises the real atomic upserts against PostgreSQL. It never calls a
 * cricket provider and rolls back every row it writes.
 */
@SpringBootTest
@Transactional
class CricketUsageRepositoryTest {

    private static final String PROVIDER = "TEST_BUDGET_PROVIDER";
    private static final LocalDate DAY = LocalDate.parse("2026-12-01");

    @Autowired
    private CricketUsageRepository repository;

    @Test
    @DisplayName("Concurrent-style reservations cannot exceed the daily limit")
    void reservationsAreCappedAtomically() {
        assertThat(repository.tryAcquire(PROVIDER, DAY, 2)).isTrue();
        assertThat(repository.tryAcquire(PROVIDER, DAY, 2)).isTrue();
        assertThat(repository.tryAcquire(PROVIDER, DAY, 2)).isFalse();

        List<CricketUsageRepository.UsageRow> rows = repository.findByDay(DAY).stream()
                .filter(row -> row.provider().equals(PROVIDER))
                .toList();
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).requestCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Each UTC day has an independent counter")
    void daysAreIndependent() {
        assertThat(repository.tryAcquire(PROVIDER, DAY, 1)).isTrue();
        assertThat(repository.tryAcquire(PROVIDER, DAY, 1)).isFalse();
        assertThat(repository.tryAcquire(PROVIDER, DAY.plusDays(1), 1)).isTrue();
    }

    @Test
    @DisplayName("Skip, success, failure and rate-limit counters are recorded in place")
    void recordsEveryOutcome() {
        repository.tryAcquire(PROVIDER, DAY, 10);
        repository.recordOutcome(PROVIDER, DAY, CricketUsageRepository.Outcome.SUCCESS);
        repository.recordOutcome(PROVIDER, DAY, CricketUsageRepository.Outcome.FAILURE);
        repository.recordOutcome(PROVIDER, DAY, CricketUsageRepository.Outcome.RATE_LIMITED);
        repository.recordSkipped(PROVIDER, DAY);

        CricketUsageRepository.UsageRow row = repository.findByDay(DAY).stream()
                .filter(candidate -> candidate.provider().equals(PROVIDER))
                .findFirst()
                .orElseThrow();
        assertThat(row.requestCount()).isEqualTo(1);
        assertThat(row.successCount()).isEqualTo(1);
        assertThat(row.failureCount()).isEqualTo(1);
        assertThat(row.rateLimitedCount()).isEqualTo(1);
        assertThat(row.skippedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Retention deletes only usage rows older than the cutoff day")
    void deletesOnlyOldUsage() {
        repository.tryAcquire(PROVIDER, DAY, 5);
        repository.tryAcquire(PROVIDER, DAY.plusDays(2), 5);

        repository.deleteOlderThan(DAY.plusDays(1));

        List<CricketUsageRepository.UsageRow> rows = repository.findByDay(DAY).stream()
                .filter(row -> row.provider().equals(PROVIDER))
                .toList();
        assertThat(rows).isEmpty();
        assertThat(repository.findByDay(DAY.plusDays(2)))
                .anyMatch(row -> row.provider().equals(PROVIDER));
    }
}

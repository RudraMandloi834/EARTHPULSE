package com.earthpulse.api.cricket.quota;

import com.earthpulse.api.cricket.model.CricketProvider;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketQuotaServiceTest {

    private static final LocalDate DAY_ONE = LocalDate.parse("2026-12-13");

    @Mock private CricketUsageRepository repository;

    private CricketQuotaProperties properties;
    private MutableClock clock;
    private CricketQuotaService service;

    @BeforeEach
    void setUp() {
        properties = new CricketQuotaProperties();
        clock = new MutableClock(Instant.parse("2026-12-13T23:59:59Z"));
        service = new CricketQuotaService(repository, properties, new SimpleMeterRegistry(), clock);
    }

    @Test
    @DisplayName("Ordinary requests consume the normal budget and priority requests may use the reserve")
    void distinguishesNormalAndPriorityBudgets() {
        properties.setBigBallsDailyBudget(100);
        properties.setBigBallsLiveReserve(20);
        when(repository.tryAcquire(any(), any(), anyInt())).thenReturn(true);

        service.acquire(CricketProvider.BIGBALLS, false);
        service.acquire(CricketProvider.BIGBALLS, true);

        verify(repository).tryAcquire("BIGBALLS", DAY_ONE, 80);
        verify(repository).tryAcquire("BIGBALLS", DAY_ONE, 100);
    }

    @Test
    @DisplayName("The UTC day advances at midnight, not at a local timezone boundary")
    void utcDayBoundary() {
        when(repository.tryAcquire(any(), any(), anyInt())).thenReturn(true);

        service.acquire(CricketProvider.HIGHLIGHTLY, false);
        assertThat(service.today()).isEqualTo(DAY_ONE);

        clock.advanceSeconds(2);
        service.acquire(CricketProvider.HIGHLIGHTLY, false);

        verify(repository).tryAcquire("HIGHLIGHTLY", DAY_ONE, properties.getNormalLimit(CricketProvider.HIGHLIGHTLY));
        verify(repository).tryAcquire("HIGHLIGHTLY", DAY_ONE.plusDays(1),
                properties.getNormalLimit(CricketProvider.HIGHLIGHTLY));
    }

    @Test
    @DisplayName("An exhausted budget is skipped and raises a provider-shaped quota error")
    void exhaustedBudgetFailsClosedWithoutCallingProvider() {
        when(repository.tryAcquire(any(), any(), anyInt())).thenReturn(false);

        assertThatThrownBy(() -> service.acquire(CricketProvider.BIGBALLS, false))
                .isInstanceOf(CricketQuotaExceededException.class)
                .hasMessageContaining("BIGBALLS");
        verify(repository).recordSkipped("BIGBALLS", DAY_ONE);
    }

    @Test
    @DisplayName("Accounting failures fail closed rather than allowing unmetered provider calls")
    void accountingFailureFailsClosed() {
        when(repository.tryAcquire(any(), any(), anyInt()))
                .thenThrow(new DataAccessResourceFailureException("db down"));

        assertThatThrownBy(() -> service.acquire(CricketProvider.BIGBALLS, true))
                .isInstanceOf(CricketQuotaExceededException.class);
        verify(repository, never()).recordSkipped(any(), any());
    }

    @Test
    @DisplayName("Rate limits and ordinary failures are recorded separately")
    void recordsOutcomesSeparately() {
        service.recordFailure(CricketProvider.BIGBALLS, true);
        service.recordFailure(CricketProvider.BIGBALLS, false);
        service.recordSuccess(CricketProvider.BIGBALLS);

        verify(repository).recordOutcome("BIGBALLS", DAY_ONE,
                CricketUsageRepository.Outcome.RATE_LIMITED);
        verify(repository).recordOutcome("BIGBALLS", DAY_ONE,
                CricketUsageRepository.Outcome.FAILURE);
        verify(repository).recordOutcome("BIGBALLS", DAY_ONE,
                CricketUsageRepository.Outcome.SUCCESS);
    }

    @Test
    @DisplayName("Configured budgets are clamped to the verified provider limits")
    void budgetsAreClampedToVerifiedLimits() {
        properties.setBigBallsDailyBudget(99_999);
        properties.setHighlightlyDailyBudget(9_999);

        assertThat(properties.getDailyBudget(CricketProvider.BIGBALLS)).isEqualTo(2_000);
        assertThat(properties.getDailyBudget(CricketProvider.HIGHLIGHTLY)).isEqualTo(100);
        assertThat(properties.getNormalLimit(CricketProvider.HIGHLIGHTLY))
                .isLessThanOrEqualTo(properties.getDailyBudget(CricketProvider.HIGHLIGHTLY));
    }

    @Test
    @DisplayName("A zero budget never calls a provider")
    void zeroBudgetNeverCallsProvider() {
        properties.setHighlightlyDailyBudget(0);
        when(repository.tryAcquire(any(), any(), anyInt())).thenReturn(false);

        assertThatThrownBy(() -> service.acquire(CricketProvider.HIGHLIGHTLY, false))
                .isInstanceOf(CricketQuotaExceededException.class);
        verify(repository).tryAcquire(eq("HIGHLIGHTLY"), eq(DAY_ONE), eq(0));
    }

    static final class MutableClock extends Clock {
        private Instant instant;

        MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advanceSeconds(long seconds) {
            instant = instant.plusSeconds(seconds);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}

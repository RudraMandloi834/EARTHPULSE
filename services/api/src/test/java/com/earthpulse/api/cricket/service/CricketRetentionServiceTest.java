package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.quota.CricketUsageRepository;
import com.earthpulse.api.cricket.repository.CricketDiscrepancyRepository;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.earthpulse.api.cricket.repository.CricketScorecardRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketRetentionServiceTest {

    @Mock private CricketDiscrepancyRepository discrepancyRepository;
    @Mock private CricketLiveStateRepository liveStateRepository;
    @Mock private CricketScorecardRepository scorecardRepository;
    @Mock private CricketUsageRepository usageRepository;
    @Mock private CricketMatchRepository matchRepository;

    @Test
    @DisplayName("Uses the configured retention window, resets scorecard availability, preserves historical highlights, and returns deletion counts")
    void purgesOnlyExpiredHighChurnRows() {
        CricketRetentionService service = new CricketRetentionService(
                discrepancyRepository, liveStateRepository, scorecardRepository,
                usageRepository, matchRepository, 30);
        when(discrepancyRepository.deleteByRecordedAtBefore(any(Instant.class))).thenReturn(2L);
        when(liveStateRepository.deleteByUpdatedAtBefore(any(Instant.class))).thenReturn(4L);
        when(matchRepository.resetScorecardAvailabilityForExpired(any(Instant.class))).thenReturn(1);
        when(scorecardRepository.deleteByUpdatedAtBefore(any(Instant.class))).thenReturn(1L);
        when(usageRepository.deleteOlderThan(any())).thenReturn(5L);

        CricketRetentionService.RetentionResult result = service.purgeExpired();

        InOrder order = Mockito.inOrder(matchRepository, scorecardRepository);
        order.verify(matchRepository).resetScorecardAvailabilityForExpired(any(Instant.class));
        order.verify(scorecardRepository).deleteByUpdatedAtBefore(any(Instant.class));
        assertThat(service.getRetentionDays()).isEqualTo(30);
        assertThat(result.cutoff()).isBetween(Instant.now().minus(31, ChronoUnit.DAYS),
                Instant.now().minus(29, ChronoUnit.DAYS));
        assertThat(result.discrepancies()).isEqualTo(2);
        assertThat(result.liveStates()).isEqualTo(4);
        assertThat(result.scorecards()).isEqualTo(1);
        assertThat(result.providerUsage()).isEqualTo(5);
    }
}

package com.earthpulse.api.cricket.service;

import com.earthpulse.api.cricket.entity.CricketLiveStateEntity;
import com.earthpulse.api.cricket.entity.CricketMatchEntity;
import com.earthpulse.api.cricket.model.CricketScore;
import com.earthpulse.api.cricket.repository.CricketLiveStateRepository;
import com.earthpulse.api.cricket.repository.CricketMatchRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CricketStatusBackfillServiceTest {

    private static final Instant FIXED_NOW = Instant.parse("2026-12-14T15:00:00Z");

    @Mock private CricketMatchRepository matchRepository;
    @Mock private CricketLiveStateRepository liveStateRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("Repairs stale LIVE completed matches, Match Over, future NOT_STARTED, null ODI format, and syncs live state cleanly")
    void repairsStaleStatusesAndIsIdempotent() throws Exception {
        CricketMatchEntity staleCompleted = match("m-1", "LIVE", "COMPLETED", "ODI", "Vijay Hazare Trophy",
                OffsetDateTime.parse("2026-12-14T03:30:00Z"),
                new CricketScore(null, 294, 4, "Karnataka won by 6 wickets", 294, 292));

        CricketMatchEntity matchOver = match("m-2", "LIVE", "LIVE", "ODI", "England A Women in India",
                OffsetDateTime.parse("2026-12-14T08:30:00Z"),
                new CricketScore(null, 368, null, "Match Over", 368, 147));

        CricketMatchEntity futureNotStarted = match("m-3", "LIVE", "NOT_STARTED", "TEST", "Plunket Shield",
                OffsetDateTime.parse("2026-12-14T21:30:00Z"), null);

        CricketMatchEntity ambiguousPastNotStarted = match("m-4", "LIVE", "NOT_STARTED", "TEST", "Unclear Series",
                OffsetDateTime.parse("2026-12-14T05:00:00Z"), null);

        CricketMatchEntity activeLive = match("m-5", "LIVE", "LIVE", "T20", "ILT20",
                OffsetDateTime.parse("2026-12-14T14:30:00Z"),
                new CricketScore("14.0", 109, 3, "KnightRiders chose to field.", null, 109));

        CricketMatchEntity odiCricketNullFormat = match("m-6", "SCHEDULED", "NOT_STARTED", null, "ODI Cricket",
                OffsetDateTime.parse("2027-10-08T08:00:00Z"), null);

        CricketMatchEntity stumpsLegacy = match("m-7", "LIVE", "STUMPS", "TEST", "Plunket Shield",
                OffsetDateTime.parse("2026-12-13T21:30:00Z"), null);

        CricketMatchEntity noResultLegacy = match("m-8", "LIVE", "LIVE", "ODI", "Bilateral Series",
                OffsetDateTime.parse("2026-12-13T10:00:00Z"),
                new CricketScore("12.0", 72, 2, "No result", 72, null));

        CricketLiveStateEntity staleLiveState = new CricketLiveStateEntity();
        staleLiveState.setMatchId("m-1");
        staleLiveState.setInningsId("home");
        staleLiveState.setMatchStatus("LIVE");
        staleLiveState.setMatchPhase(null);

        List<CricketMatchEntity> allMatches = List.of(
                staleCompleted, matchOver, futureNotStarted, ambiguousPastNotStarted, activeLive,
                odiCricketNullFormat, stumpsLegacy, noResultLegacy);
        when(matchRepository.findAll()).thenReturn(allMatches);
        when(liveStateRepository.findAll()).thenReturn(List.of(staleLiveState));

        CricketStatusBackfillService service = new CricketStatusBackfillService(
                matchRepository, liveStateRepository, objectMapper, new MockEnvironment(),
                Clock.fixed(FIXED_NOW, ZoneOffset.UTC));

        CricketStatusBackfillService.BackfillReport firstRun = service.repairStoredStatuses();

        assertThat(firstRun.scannedMatches()).isEqualTo(8);
        assertThat(firstRun.corrections()).hasSize(5);
        assertThat(staleCompleted.getStatus()).isEqualTo("COMPLETED");
        assertThat(matchOver.getStatus()).isEqualTo("COMPLETED");
        assertThat(futureNotStarted.getStatus()).isEqualTo("SCHEDULED");
        assertThat(ambiguousPastNotStarted.getStatus()).isEqualTo("LIVE"); // Never guessed!
        assertThat(activeLive.getStatus()).isEqualTo("LIVE");
        assertThat(odiCricketNullFormat.getFormat()).isEqualTo("ODI");
        assertThat(stumpsLegacy.getStatus()).isEqualTo("STUMPS");
        assertThat(stumpsLegacy.getMatchPhase()).isEqualTo("STUMPS");
        assertThat(noResultLegacy.getStatus()).isEqualTo("NO_RESULT");
        assertThat(noResultLegacy.getMatchPhase()).isEqualTo("COMPLETED");
        assertThat(firstRun.formatUpdates()).isEqualTo(1);
        assertThat(firstRun.liveStateUpdates()).isEqualTo(1);
        assertThat(staleLiveState.getMatchStatus()).isEqualTo("COMPLETED");
        assertThat(staleLiveState.getMatchPhase()).isEqualTo("COMPLETED");

        verify(matchRepository).saveAll(anyList());
        verify(liveStateRepository).saveAll(anyList());

        // Second run must be completely idempotent (zero updates!)
        CricketStatusBackfillService.BackfillReport secondRun = service.repairStoredStatuses();
        assertThat(secondRun.corrections()).isEmpty();
        assertThat(secondRun.liveStateUpdates()).isZero();
        assertThat(secondRun.formatUpdates()).isZero();
    }

    private CricketMatchEntity match(String id, String status, String phase, String format, String series,
                                     OffsetDateTime scheduledAt, CricketScore score) throws Exception {
        CricketMatchEntity entity = new CricketMatchEntity();
        entity.setId(id);
        entity.setProvider("HIGHLIGHTLY");
        entity.setStatus(status);
        entity.setMatchPhase(phase);
        entity.setFormat(format);
        entity.setSeries(series);
        entity.setScheduledAt(scheduledAt);
        if (score != null) {
            entity.setScore(objectMapper.writeValueAsString(score));
        }
        return entity;
    }
}

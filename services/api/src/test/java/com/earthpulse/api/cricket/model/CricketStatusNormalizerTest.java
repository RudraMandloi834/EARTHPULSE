package com.earthpulse.api.cricket.model;

import com.earthpulse.api.cricket.service.CricketStatusNormalizer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class CricketStatusNormalizerTest {

    @ParameterizedTest
    @CsvSource({
            "Live, 'India won by 6 wickets', COMPLETED",
            "LIVE, 'Australia lost by 14 runs', COMPLETED",
            "LIVE, 'England defeated by 8 wickets', COMPLETED",
            "Live, 'Match tied', COMPLETED",
            "Live, 'Match drawn', COMPLETED",
            "Live, 'Match Over', COMPLETED",
            "Live, 'No result', NO_RESULT",
            "NO_RESULT, '', NO_RESULT",
            "Live, 'Match abandoned due to rain', ABANDONED",
            "Live, 'Match cancelled', CANCELLED",
            "Live, 'Match postponed', POSTPONED"
    })
    @DisplayName("Verified terminal results always defeat stale LIVE indicators")
    void completedResultsBeatStaleLiveStatus(String rawStatus, String resultText, CricketMatchStatus expected) {
        CricketStatusNormalizer.NormalizedStatus resolved = CricketStatusNormalizer.resolveIncoming(
                rawStatus, null, resultText, null, CricketMatchStatus.LIVE);

        assertThat(resolved.status()).isEqualTo(expected);
        assertThat(resolved.status().isTerminal()).isTrue();
    }

    @Test
    @DisplayName("Missing or unrecognized provider statuses never default to LIVE")
    void missingOrUnrecognizedStatusNeverDefaultsToLive() {
        assertThat(CricketStatusNormalizer.resolveIncoming(null, null, null, null, null).status())
                .isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(CricketStatusNormalizer.resolveIncoming("weird_unknown_state", "", "", null, null).status())
                .isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(CricketMatchStatus.fromStored(null, null)).isEqualTo(CricketMatchStatus.UNKNOWN);
        assertThat(CricketMatchStatus.fromStored("GARBAGE", null)).isEqualTo(CricketMatchStatus.UNKNOWN);
    }

    @Test
    @DisplayName("Verified terminal status cannot be overwritten by stale LIVE or SCHEDULED")
    void terminalStatusIsImmutableAgainstStaleUpdates() {
        CricketStatusNormalizer.NormalizedStatus resolved = CricketStatusNormalizer.resolveIncoming(
                "live", "In play", "India need 20 runs", null, CricketMatchStatus.COMPLETED);

        assertThat(resolved.status()).isEqualTo(CricketMatchStatus.COMPLETED);
        assertThat(resolved.reason()).startsWith("terminal_protected_against_");
    }

    @Test
    @DisplayName("Recognizes break, delay, interruption, stumps, scheduled and live")
    void normalizesActiveAndScheduledStatuses() {
        assertThat(CricketStatusNormalizer.parseRaw("live", "Innings break", null))
                .isEqualTo(CricketMatchStatus.INNINGS_BREAK);
        assertThat(CricketStatusNormalizer.parseRaw("live", "Rain delay - wet outfield", null))
                .isEqualTo(CricketMatchStatus.DELAYED);
        assertThat(CricketStatusNormalizer.parseRaw("live", "Match interrupted due to bad light", null))
                .isEqualTo(CricketMatchStatus.INTERRUPTED);
        assertThat(CricketStatusNormalizer.parseRaw("live", "Day 2: Stumps", null))
                .isEqualTo(CricketMatchStatus.STUMPS);
        assertThat(CricketStatusNormalizer.parseRaw("scheduled", "Not started", null))
                .isEqualTo(CricketMatchStatus.SCHEDULED);
        assertThat(CricketStatusNormalizer.parseRaw("In Play", "Team A need 40 runs to win", null))
                .isEqualTo(CricketMatchStatus.LIVE);
    }

    @ParameterizedTest
    @CsvSource({
            "abandoned, ABANDONED",
            "postponed, POSTPONED",
            "cancelled, CANCELLED",
            "Match suspended due to bad light, INTERRUPTED",
            "no result, NO_RESULT",
            "Delayed - rain, DELAYED",
            "Day 2: Stumps, STUMPS"
    })
    @DisplayName("Abandoned, postponed, suspended, no-result, delayed and cancelled statuses normalize explicitly")
    void normalizesTerminalAndInterruptedStatuses(String raw, CricketMatchStatus expected) {
        assertThat(CricketStatusNormalizer.parseRaw(raw, null, null)).isEqualTo(expected);
    }

    @Test
    @DisplayName("Stored STUMPS phase and LIVE column hydrate cleanly and V18 direct statuses match canonical names")
    void v17DbStatusAndStoredHydration() {
        assertThat(CricketMatchStatus.STUMPS.toDbStatus()).isEqualTo("STUMPS");
        assertThat(CricketMatchStatus.UNKNOWN.toDbStatus()).isEqualTo("UNKNOWN");
        assertThat(CricketMatchStatus.NO_RESULT.toDbStatus()).isEqualTo("NO_RESULT");
        assertThat(CricketMatchStatus.STUMPS.toV17DbStatus()).isEqualTo("LIVE");
        assertThat(CricketMatchStatus.UNKNOWN.toV17DbStatus()).isNull();
        assertThat(CricketMatchStatus.fromStored("LIVE", "STUMPS")).isEqualTo(CricketMatchStatus.STUMPS);
        assertThat(CricketMatchStatus.fromStored("STUMPS", "STUMPS")).isEqualTo(CricketMatchStatus.STUMPS);
        assertThat(CricketMatchStatus.fromStored("NO_RESULT", "COMPLETED")).isEqualTo(CricketMatchStatus.NO_RESULT);
    }
}

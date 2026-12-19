package com.earthpulse.api.cricket.scheduler;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CricketPhaseDetectorTest {

    @Test
    @DisplayName("Status wins over report text for terminal states")
    void completedStatusWins() {
        assertThat(CricketPhaseDetector.detect("completed", "innings break", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.COMPLETED);
    }

    @Test
    @DisplayName("Break, weather and day-end text map to their phases")
    void detectsBreaks() {
        assertThat(CricketPhaseDetector.detect("live", "Innings break", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.INNINGS_BREAK);
        assertThat(CricketPhaseDetector.detect("live", "Rain delay", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.RAIN_DELAY);
        assertThat(CricketPhaseDetector.detect("live", "Tea", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.TEA);
        assertThat(CricketPhaseDetector.detect("live", "Lunch", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.LUNCH);
        assertThat(CricketPhaseDetector.detect("live", "Stumps", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.STUMPS);
    }

    @Test
    @DisplayName("A final result report completes a match with a stale live status")
    void completedResultWinsOverStaleLiveStatus() {
        assertThat(CricketPhaseDetector.detect("live", "Sri Lanka U19 won by 89 runs", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.COMPLETED);
        assertThat(CricketPhaseDetector.detect("live", "Match tied", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.COMPLETED);
        assertThat(CricketPhaseDetector.detect("live", "Match drawn", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.COMPLETED);
        assertThat(CricketPhaseDetector.detect("live", "Match Over", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.COMPLETED);
        assertThat(CricketPhaseDetector.detect("live", "No result", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.COMPLETED);
        assertThat(CricketPhaseDetector.detect("live", "Match abandoned due to rain", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.COMPLETED);
        assertThat(CricketPhaseDetector.detect("cancelled", "Fixture cancelled", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.COMPLETED);
        assertThat(CricketPhaseDetector.detect("postponed", "Match postponed", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.COMPLETED);
        assertThat(CricketPhaseDetector.detect("live", "Team A need 40 runs to win", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.LIVE);
    }

    @Test
    @DisplayName("A team name containing tea is not mistaken for the tea break")
    void doesNotMatchInsideWords() {
        assertThat(CricketPhaseDetector.detect("live", "Team A batting", CricketLivePhase.LIVE))
                .isEqualTo(CricketLivePhase.LIVE);
    }

    @Test
    @DisplayName("Unknown text keeps the supplied fallback")
    void unknownTextUsesFallback() {
        assertThat(CricketPhaseDetector.detect(null, "nothing useful", CricketLivePhase.RAIN_DELAY))
                .isEqualTo(CricketLivePhase.RAIN_DELAY);
    }
}

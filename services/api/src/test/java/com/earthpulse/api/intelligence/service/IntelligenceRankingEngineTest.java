package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.intelligence.dto.*;
import com.earthpulse.api.intelligence.model.BreakingNewsState;
import com.earthpulse.api.intelligence.model.CorroborationStrength;
import com.earthpulse.api.intelligence.model.EvolutionState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class IntelligenceRankingEngineTest {

    private IntelligenceRankingEngine rankingEngine;

    @BeforeEach
    void setUp() {
        rankingEngine = new IntelligenceRankingEngine();
    }

    private EventCorroborationDto createCorroboration(int indCount, double corrScore) {
        return new EventCorroborationDto(
                "cluster-1",
                indCount,
                indCount,
                0,
                CorroborationStrength.fromCount(indCount),
                corrScore,
                2,
                List.of("US", "IN"),
                List.of(),
                List.of(),
                new SourceDiversityDto(0.8, 2, 2, true, List.of("US", "IN"), List.of(), 500.0),
                "Corroborated"
        );
    }

    @Test
    @DisplayName("Personalization boost is cleanly additive without mutating objective factual score")
    void testPersonalizationSeparation() {
        EventEntity ev = new EventEntity();
        ev.setId("ev-1");
        ev.setTitle("Pacific Rim Volcanic Alert");
        ev.setSeverity(EventSeverity.HIGH);
        ev.setSourceName("USGS");

        EventCorroborationDto corr = createCorroboration(3, 70.0);
        BreakingNewsStatusDto brk = new BreakingNewsStatusDto(
                BreakingNewsState.DEVELOPING, false, 1.0, 3, 3, List.of(), "Developing", Instant.now()
        );

        // 1. Without personalization
        IntelligenceScoreBreakdownDto unpersonalized = rankingEngine.evaluateRanking(
                ev, Collections.emptyList(), corr, brk, "VOLCANO", EvolutionState.EMERGING,
                Instant.now(), 0, Collections.emptySet(), false
        );

        // 2. With personalized interest matching "VOLCANO"
        IntelligenceScoreBreakdownDto personalized = rankingEngine.evaluateRanking(
                ev, Collections.emptyList(), corr, brk, "VOLCANO", EvolutionState.EMERGING,
                Instant.now(), 0, Set.of("VOLCANO"), true
        );

        // Factual score must remain identical
        assertThat(personalized.totalFactualScore()).isEqualTo(unpersonalized.totalFactualScore());
        assertThat(unpersonalized.personalizationBoost()).isEqualTo(0.0);
        assertThat(personalized.personalizationBoost()).isEqualTo(15.0);
        assertThat(personalized.finalRankScore()).isEqualTo(unpersonalized.totalFactualScore() + 15.0);
    }

    @Test
    @DisplayName("Uncertainty discount applies when reporting discrepancies or unverified single source exist")
    void testUncertaintyDiscountForConflicts() {
        EventCorroborationDto corr = createCorroboration(1, 20.0);
        BreakingNewsStatusDto brk = new BreakingNewsStatusDto(
                BreakingNewsState.NORMAL, false, 0.0, 1, 3, List.of(), "Normal", Instant.now()
        );

        // Single news source, no physical sensor, 2 conflicting claims
        IntelligenceScoreBreakdownDto breakdown = rankingEngine.evaluateRanking(
                null, Collections.emptyList(), corr, brk, "WEATHER", EvolutionState.EMERGING,
                Instant.now(), 2, Collections.emptySet(), false
        );

        // Must include discount for single source (-10) and 2 conflicts (-6)
        assertThat(breakdown.uncertaintyDiscount()).isGreaterThanOrEqualTo(16.0);
        assertThat(breakdown.contributingSignals()).anyMatch(s -> s.contains("Uncertainty: Single uncorroborated source"));
        assertThat(breakdown.contributingSignals()).anyMatch(s -> s.contains("Uncertainty: 2 detected reporting discrepancies"));
    }
}

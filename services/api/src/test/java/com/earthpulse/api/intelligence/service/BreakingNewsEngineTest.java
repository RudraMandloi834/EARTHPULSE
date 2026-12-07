package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.earthpulse.api.intelligence.dto.BreakingNewsStatusDto;
import com.earthpulse.api.intelligence.dto.EventCorroborationDto;
import com.earthpulse.api.intelligence.dto.PublisherCoverageDto;
import com.earthpulse.api.intelligence.dto.SourceDiversityDto;
import com.earthpulse.api.intelligence.model.BreakingNewsState;
import com.earthpulse.api.intelligence.model.CorroborationStrength;
import com.earthpulse.api.intelligence.model.EvolutionState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BreakingNewsEngineTest {

    private BreakingNewsEngine engine;

    @BeforeEach
    void setUp() {
        engine = new BreakingNewsEngine();
    }

    private EventCorroborationDto createCorroboration(int publisherCount, int countryCount, Instant recentTime) {
        List<PublisherCoverageDto> pubs = List.of(
                new PublisherCoverageDto("bbc.com", "BBC", "GB", 1, true, 90.0, recentTime, recentTime),
                new PublisherCoverageDto("reuters.com", "Reuters", "US", 1, true, 95.0, recentTime, recentTime),
                new PublisherCoverageDto("thehindu.com", "The Hindu", "IN", 1, true, 88.0, recentTime, recentTime),
                new PublisherCoverageDto("lemonde.fr", "Le Monde", "FR", 1, true, 85.0, recentTime, recentTime),
                new PublisherCoverageDto("japantimes.co.jp", "Japan Times", "JP", 1, true, 87.0, recentTime, recentTime)
        ).subList(0, Math.min(publisherCount, 5));

        SourceDiversityDto diversity = new SourceDiversityDto(
                0.8, countryCount, countryCount, countryCount >= 2, List.of("GB", "US", "IN"), List.of("DIGITAL_PRESS"), 500.0
        );

        return new EventCorroborationDto(
                "cluster-test",
                publisherCount,
                publisherCount,
                0,
                CorroborationStrength.fromCount(publisherCount),
                80.0,
                countryCount,
                List.of("GB", "US", "IN"),
                pubs,
                List.of(),
                diversity,
                "Multi-source coverage"
        );
    }

    @Test
    @DisplayName("Rapid influx of 3+ independent publishers within velocity window triggers BREAKING state")
    void testRapidSurgeTriggersBreaking() {
        Instant now = Instant.now();
        EventCorroborationDto corr = createCorroboration(3, 2, now.minusSeconds(1800)); // 30 mins ago

        BreakingNewsStatusDto dto = engine.evaluateBreakingStatus(
                null, Collections.emptyList(), corr, EvolutionState.ESCALATING, 65.0, now
        );

        assertThat(dto.state()).isEqualTo(BreakingNewsState.BREAKING);
        assertThat(dto.isBreaking()).isTrue();
        assertThat(dto.velocityScore()).isGreaterThanOrEqualTo(1.0);
        assertThat(dto.triggerSignals()).isNotEmpty();
    }

    @Test
    @DisplayName("Widespread 5+ independent multi-national coverage with high impact triggers MAJOR_DEVELOPING")
    void testMajorDevelopingSurge() {
        Instant now = Instant.now();
        EventCorroborationDto corr = createCorroboration(5, 3, now.minusSeconds(3600));

        BreakingNewsStatusDto dto = engine.evaluateBreakingStatus(
                null, Collections.emptyList(), corr, EvolutionState.ESCALATING, 75.0, now
        );

        assertThat(dto.state()).isEqualTo(BreakingNewsState.MAJOR_DEVELOPING);
        assertThat(dto.isBreaking()).isTrue();
    }

    @Test
    @DisplayName("Stabilizing or resolved cluster transitions to STABILIZING regardless of prior velocity")
    void testStabilizingCluster() {
        Instant now = Instant.now();
        EventCorroborationDto corr = createCorroboration(5, 3, now.minusSeconds(1800));

        BreakingNewsStatusDto dto = engine.evaluateBreakingStatus(
                null, Collections.emptyList(), corr, EvolutionState.STABILIZING, 40.0, now
        );

        assertThat(dto.state()).isEqualTo(BreakingNewsState.STABILIZING);
        assertThat(dto.isBreaking()).isFalse();
    }

    @Test
    @DisplayName("Single source with older timestamps evaluates to NORMAL baseline")
    void testBaselineNormal() {
        Instant oldTime = Instant.now().minusSeconds(86400); // 24 hours ago
        EventCorroborationDto corr = createCorroboration(1, 1, oldTime);

        BreakingNewsStatusDto dto = engine.evaluateBreakingStatus(
                null, Collections.emptyList(), corr, EvolutionState.EMERGING, 20.0, oldTime
        );

        assertThat(dto.state()).isEqualTo(BreakingNewsState.NORMAL);
        assertThat(dto.isBreaking()).isFalse();
    }
}

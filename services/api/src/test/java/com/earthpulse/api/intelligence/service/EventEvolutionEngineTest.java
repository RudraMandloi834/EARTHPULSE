package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.earthpulse.api.intelligence.model.EvolutionState;
import com.earthpulse.api.news.dto.NewsArticleDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EventEvolutionEngineTest {

    private EventEvolutionEngine evolutionEngine;

    @BeforeEach
    void setUp() {
        evolutionEngine = new EventEvolutionEngine();
    }

    private EventEntity createTestEvent(String id, EventSeverity severity, String lifecycleStatus, Instant eventTime) {
        return new EventEntity(
                id,
                "Test Event " + id,
                "Summary",
                EventCategory.DISASTER,
                severity,
                VeracityTier.CONFIRMED,
                37.7749,
                -122.4194,
                0.0,
                eventTime,
                eventTime,
                eventTime,
                "USGS",
                "https://example.com/event/" + id,
                "USGS",
                "USGS-" + id,
                false,
                "hazard",
                lifecycleStatus,
                eventTime,
                null,
                null,
                null,
                6.5,
                "magnitude"
        );
    }

    private NewsArticleDto createArticle(String id, String title, Instant publishedAt) {
        return new NewsArticleDto(
                id,
                title,
                "https://example.com/" + id,
                null,
                "example.com",
                "20261101T000000Z",
                publishedAt,
                null,
                "EN",
                "US",
                "DISASTER",
                37.7749,
                -122.4194,
                "San Francisco"
        );
    }

    @Test
    @DisplayName("Should detect RESOLVED state when canonical event lifecycle is RESOLVED or EXPIRED")
    void shouldDetectResolvedFromAuthoritativeSensorLifecycle() {
        EventEntity event = createTestEvent("ev-1", EventSeverity.MEDIUM, "RESOLVED", Instant.now().minus(2, ChronoUnit.HOURS));
        EventEvolutionEngine.EvolutionResult result = evolutionEngine.evaluateEvolution(
                event, Collections.emptyList(), Collections.emptyList(), event.getEventTime(), event.getEventTime()
        );

        assertThat(result.state()).isEqualTo(EvolutionState.RESOLVED);
        assertThat(result.reasoning()).containsIgnoringCase("explicitly transitioned alert status to RESOLVED");
    }

    @Test
    @DisplayName("Should detect RESOLVED state when news headline contains verified resolution token")
    void shouldDetectResolvedFromNewsResolutionTokens() {
        EventEntity event = createTestEvent("ev-2", EventSeverity.MEDIUM, "ACTIVE", Instant.now().minus(10, ChronoUnit.HOURS));
        NewsArticleDto article = createArticle("art-1", "Officials confirm wildfire is 100% contained", Instant.now());

        EventEvolutionEngine.EvolutionResult result = evolutionEngine.evaluateEvolution(
                event, Collections.emptyList(), List.of(article), event.getEventTime(), Instant.now()
        );

        assertThat(result.state()).isEqualTo(EvolutionState.RESOLVED);
        assertThat(result.reasoning()).containsIgnoringCase("100% contained");
    }

    @Test
    @DisplayName("Strict invariant: Absence of recent news reports MUST NOT infer RESOLVED")
    void shouldNotInferResolvedWhenReportingStops() {
        Instant pastTime = Instant.now().minus(72, ChronoUnit.HOURS);
        EventEntity event = createTestEvent("ev-silent", EventSeverity.MEDIUM, "ACTIVE", pastTime);

        // No new articles for 72 hours
        EventEvolutionEngine.EvolutionResult result = evolutionEngine.evaluateEvolution(
                event, Collections.emptyList(), Collections.emptyList(), pastTime, pastTime
        );

        assertThat(result.state()).isNotEqualTo(EvolutionState.RESOLVED);
        assertThat(result.state()).isEqualTo(EvolutionState.STABILIZING);
        assertThat(result.reasoning()).containsIgnoringCase("stabilizing");
    }

    @Test
    @DisplayName("Should detect ESCALATING when hazard has CRITICAL severity")
    void shouldDetectEscalatingFromCriticalSeverity() {
        EventEntity event = createTestEvent("ev-crit", EventSeverity.CRITICAL, "ACTIVE", Instant.now().minus(2, ChronoUnit.HOURS));

        EventEvolutionEngine.EvolutionResult result = evolutionEngine.evaluateEvolution(
                event, Collections.emptyList(), Collections.emptyList(), event.getEventTime(), event.getEventTime()
        );

        assertThat(result.state()).isEqualTo(EvolutionState.ESCALATING);
        assertThat(result.reasoning()).containsIgnoringCase("critical hazard classification verified");
    }

    @Test
    @DisplayName("Should detect ESCALATING when reporting surge occurs (3+ articles in past 6 hours)")
    void shouldDetectEscalatingFromReportingSurge() {
        EventEntity event = createTestEvent("ev-surge", EventSeverity.LOW, "ACTIVE", Instant.now().minus(4, ChronoUnit.HOURS));
        Instant recent = Instant.now().minus(1, ChronoUnit.HOURS);
        List<NewsArticleDto> articles = List.of(
                createArticle("art-1", "Earthquake felt widely in downtown region", recent),
                createArticle("art-2", "Local authorities activate emergency protocols", recent),
                createArticle("art-3", "Tremors shake coastal infrastructure", recent)
        );

        EventEvolutionEngine.EvolutionResult result = evolutionEngine.evaluateEvolution(
                event, Collections.emptyList(), articles, event.getEventTime(), recent
        );

        assertThat(result.state()).isEqualTo(EvolutionState.ESCALATING);
        assertThat(result.reasoning()).containsIgnoringCase("fresh reports received in past 6 hours");
    }

    @Test
    @DisplayName("Should detect EMERGING when event is recent (< 12h) with low report count")
    void shouldDetectEmergingForRecentEvents() {
        Instant early = Instant.now().minus(2, ChronoUnit.HOURS);
        EventEntity event = createTestEvent("ev-early", EventSeverity.MEDIUM, "ACTIVE", early);
        NewsArticleDto article = createArticle("art-1", "Preliminary magnitude 4.5 earthquake recorded", early);

        EventEvolutionEngine.EvolutionResult result = evolutionEngine.evaluateEvolution(
                event, Collections.emptyList(), List.of(article), early, early
        );

        assertThat(result.state()).isEqualTo(EvolutionState.EMERGING);
        assertThat(result.reasoning()).containsIgnoringCase("Initial detection phase");
    }
}

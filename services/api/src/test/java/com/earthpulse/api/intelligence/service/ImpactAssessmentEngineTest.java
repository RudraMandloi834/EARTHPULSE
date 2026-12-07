package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.earthpulse.api.intelligence.dto.ImpactAssessmentDto;
import com.earthpulse.api.intelligence.model.ConfidenceLevel;
import com.earthpulse.api.news.dto.NewsArticleDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ImpactAssessmentEngineTest {

    private ImpactAssessmentEngine impactEngine;

    @BeforeEach
    void setUp() {
        impactEngine = new ImpactAssessmentEngine();
    }

    private EventEntity createTestEvent(EventSeverity severity, Double magnitude, Instant eventTime) {
        return new EventEntity(
                "ev-test",
                "Severe Seismic Event",
                "Summary",
                EventCategory.DISASTER,
                severity,
                VeracityTier.CONFIRMED,
                35.6762,
                139.6503,
                0.0,
                eventTime,
                eventTime,
                eventTime,
                "USGS",
                "https://example.com/event/ev-test",
                "USGS",
                "USGS-001",
                false,
                "hazard",
                "ACTIVE",
                eventTime,
                null,
                null,
                null,
                magnitude,
                "mag"
        );
    }

    private NewsArticleDto createArticle(String id, String domain, Instant publishedAt) {
        return new NewsArticleDto(
                id,
                "Earthquake rocks metropolitan area",
                "https://" + domain + "/article/" + id,
                null,
                domain,
                "20261101T000000Z",
                publishedAt,
                null,
                "EN",
                "JP",
                "DISASTER",
                35.6762,
                139.6503,
                "Tokyo"
        );
    }

    @Test
    @DisplayName("Should bound score strictly within 0.0 and 100.0")
    void shouldBoundScoreCorrectly() {
        EventEntity event = createTestEvent(EventSeverity.CRITICAL, 7.8, Instant.now());
        List<NewsArticleDto> articles = List.of(
                createArticle("1", "bbc.com", Instant.now()),
                createArticle("2", "reuters.com", Instant.now()),
                createArticle("3", "cnn.com", Instant.now()),
                createArticle("4", "aljazeera.com", Instant.now()),
                createArticle("5", "apnews.com", Instant.now()),
                createArticle("6", "theguardian.com", Instant.now())
        );

        ImpactAssessmentDto assessment = impactEngine.evaluateImpact(
                event, Collections.emptyList(), articles, 150.0, Instant.now()
        );

        assertThat(assessment.score()).isGreaterThanOrEqualTo(0.0);
        assertThat(assessment.score()).isLessThanOrEqualTo(100.0);
        assertThat(assessment.level()).isEqualTo("CRITICAL");
        assertThat(assessment.confidence()).isEqualTo(ConfidenceLevel.HIGH);
        assertThat(assessment.contributingSignals()).isNotEmpty();
    }

    @Test
    @DisplayName("Should assign HIGH confidence when physical sensor corroborated by 3+ independent domains")
    void shouldAssignHighConfidenceWithTelemetryAndCorroboration() {
        EventEntity event = createTestEvent(EventSeverity.HIGH, 6.2, Instant.now());
        List<NewsArticleDto> articles = List.of(
                createArticle("1", "reuters.com", Instant.now()),
                createArticle("2", "apnews.com", Instant.now()),
                createArticle("3", "bloomberg.com", Instant.now())
        );

        ImpactAssessmentDto assessment = impactEngine.evaluateImpact(
                event, Collections.emptyList(), articles, 30.0, Instant.now()
        );

        assertThat(assessment.confidence()).isEqualTo(ConfidenceLevel.HIGH);
    }

    @Test
    @DisplayName("Should include missing data indicators when corroboration is absent or unverified")
    void shouldFlagMissingDataIndicators() {
        EventEntity event = createTestEvent(EventSeverity.LOW, null, Instant.now().minus(72, ChronoUnit.HOURS));

        ImpactAssessmentDto assessment = impactEngine.evaluateImpact(
                event, Collections.emptyList(), Collections.emptyList(), null, event.getEventTime()
        );

        assertThat(assessment.missingDataIndicators()).isNotEmpty();
        assertThat(assessment.missingDataIndicators()).anyMatch(msg -> msg.contains("Mainstream media corroboration not yet indexed"));
        assertThat(assessment.missingDataIndicators()).anyMatch(msg -> msg.contains("No new situational reports received"));
    }

    @Test
    @DisplayName("Strict invariant: Never fabricate casualty or population exposure figures")
    void shouldNeverFabricateCasualtyOrPopulation() {
        EventEntity event = createTestEvent(EventSeverity.MEDIUM, 5.0, Instant.now());

        ImpactAssessmentDto assessment = impactEngine.evaluateImpact(
                event, Collections.emptyList(), Collections.emptyList(), 10.0, Instant.now()
        );

        assertThat(assessment.hasCasualtiesReported()).isFalse();
        assertThat(assessment.casualtiesSummary()).isNull();
        assertThat(assessment.affectedPopulationEstimate()).isNull();
    }
}

package com.earthpulse.api.intelligence.dto;

import com.earthpulse.api.events.dto.EventResponse;
import com.earthpulse.api.intelligence.model.ConfidenceLevel;
import com.earthpulse.api.intelligence.model.EvolutionState;
import com.earthpulse.api.news.dto.NewsArticleDto;

import java.time.Instant;
import java.util.List;

/**
 * Detailed intelligence representation of a clustered incident, synthesizing verified
 * physical events, multi-source press reports, evolution state, corroboration, and impact metrics.
 */
public record IntelligenceClusterDto(
        String clusterId,
        String title,
        String summary,
        String hazardCategory,
        EvolutionState evolutionState,
        String evolutionReasoning,
        ImpactAssessmentDto impactAssessment,
        ClusterEvidenceDto evidence,
        ClusterLocationDto primaryLocation,
        List<ClusterLocationDto> verifiedLocations,
        Instant firstObserved,
        Instant lastUpdated,
        int articleCount,
        int linkedEventCount,
        int independentPublisherCount,
        List<EventResponse> linkedEvents,
        List<NewsArticleDto> relatedArticles,
        List<ClusterTimelineEventDto> timeline,
        EventCorroborationDto corroboration,
        BreakingNewsStatusDto breakingNews,
        List<ReportConflictDto> conflicts,
        IntelligenceScoreBreakdownDto scoreBreakdown
) {
    /**
     * Backward-compatible 18-parameter constructor (Phase 13F).
     */
    public IntelligenceClusterDto(
            String clusterId,
            String title,
            String summary,
            String hazardCategory,
            EvolutionState evolutionState,
            String evolutionReasoning,
            ImpactAssessmentDto impactAssessment,
            ClusterEvidenceDto evidence,
            ClusterLocationDto primaryLocation,
            List<ClusterLocationDto> verifiedLocations,
            Instant firstObserved,
            Instant lastUpdated,
            int articleCount,
            int linkedEventCount,
            int independentPublisherCount,
            List<EventResponse> linkedEvents,
            List<NewsArticleDto> relatedArticles,
            List<ClusterTimelineEventDto> timeline
    ) {
        this(
                clusterId,
                title,
                summary,
                hazardCategory,
                evolutionState,
                evolutionReasoning,
                impactAssessment,
                evidence,
                primaryLocation,
                verifiedLocations,
                firstObserved,
                lastUpdated,
                articleCount,
                linkedEventCount,
                independentPublisherCount,
                linkedEvents,
                relatedArticles,
                timeline,
                null,
                null,
                List.of(),
                null
        );
    }

    public ClusterSummaryDto toSummary() {
        List<String> domains = relatedArticles != null
                ? relatedArticles.stream().map(NewsArticleDto::domain).filter(d -> d != null && !d.isBlank()).distinct().toList()
                : List.of();

        String corrStrength = (corroboration != null && corroboration.corroborationStrength() != null)
                ? corroboration.corroborationStrength().name()
                : (independentPublisherCount > 1 ? "DEVELOPING" : (independentPublisherCount == 1 ? "SINGLE_SOURCE" : "UNCONFIRMED"));

        String brkState = (breakingNews != null && breakingNews.state() != null)
                ? breakingNews.state().name()
                : "NORMAL";

        boolean breaking = breakingNews != null && breakingNews.isBreaking();
        int conflictsTotal = (conflicts != null) ? conflicts.size() : 0;
        int countriesTotal = (corroboration != null) ? corroboration.distinctCountriesCount() : 0;

        return new ClusterSummaryDto(
                clusterId,
                title,
                summary,
                hazardCategory,
                evolutionState,
                impactAssessment != null ? impactAssessment.score() : 0.0,
                impactAssessment != null ? impactAssessment.confidence() : ConfidenceLevel.LOW,
                primaryLocation,
                firstObserved,
                lastUpdated,
                articleCount,
                linkedEventCount,
                independentPublisherCount,
                domains,
                corrStrength,
                brkState,
                breaking,
                conflictsTotal,
                countriesTotal
        );
    }
}

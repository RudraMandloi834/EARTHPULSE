package com.earthpulse.api.intelligence.dto;

import com.earthpulse.api.intelligence.model.ConfidenceLevel;
import com.earthpulse.api.intelligence.model.EvolutionState;

import java.time.Instant;
import java.util.List;

/**
 * Compact overview representation of an incident cluster for list views and feeds.
 * Includes corroboration tier, breaking status, conflict count, and source diversity.
 */
public record ClusterSummaryDto(
        String clusterId,
        String title,
        String summary,
        String hazardCategory,
        EvolutionState evolutionState,
        double impactScore,
        ConfidenceLevel confidence,
        ClusterLocationDto primaryLocation,
        Instant firstObserved,
        Instant lastUpdated,
        int articleCount,
        int linkedEventCount,
        int independentPublisherCount,
        List<String> publisherDomains,
        String corroborationStrength,
        String breakingNewsState,
        boolean isBreaking,
        int conflictCount,
        int distinctCountriesCount
) {
    /**
     * Backward-compatible 14-parameter constructor (Phase 13F).
     */
    public ClusterSummaryDto(
            String clusterId,
            String title,
            String summary,
            String hazardCategory,
            EvolutionState evolutionState,
            double impactScore,
            ConfidenceLevel confidence,
            ClusterLocationDto primaryLocation,
            Instant firstObserved,
            Instant lastUpdated,
            int articleCount,
            int linkedEventCount,
            int independentPublisherCount,
            List<String> publisherDomains
    ) {
        this(
                clusterId,
                title,
                summary,
                hazardCategory,
                evolutionState,
                impactScore,
                confidence,
                primaryLocation,
                firstObserved,
                lastUpdated,
                articleCount,
                linkedEventCount,
                independentPublisherCount,
                publisherDomains,
                "UNCONFIRMED",
                "NORMAL",
                false,
                0,
                0
        );
    }
}

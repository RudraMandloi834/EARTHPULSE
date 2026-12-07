package com.earthpulse.api.intelligence.dto;

import com.earthpulse.api.intelligence.model.BreakingNewsState;

import java.time.Instant;
import java.util.List;

/**
 * Deterministic breaking news classification, velocity metrics, and trigger signals.
 */
public record BreakingNewsStatusDto(
        BreakingNewsState state,
        boolean isBreaking,
        double velocityScore,
        int independentPublisherCount,
        int recentArticlesWindowHours,
        List<String> triggerSignals,
        String reasoning,
        Instant evaluatedAt
) {
}

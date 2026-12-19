package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Innings-level statistics from {@code GET /matches/{id}}. Highlightly
 * publishes batting and bowling cards per innings plus team fielding totals.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyMatchStatisticsDto(
        String name,
        String abbreviation,
        Integer inningNumber,
        List<HighlightlyInningsBatsmanDto> inningBatsmen,
        List<HighlightlyInningsBowlerDto> inningBowlers,
        HighlightlyFieldingSummaryDto fieldingSummary) {
}

package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Subscription tier metadata returned with every paginated Highlightly
 * payload. It is surfaced verbatim so the UI can explain plan-limited
 * coverage instead of silently presenting a short page as complete data.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyPlanDto(
        String tier,
        String message) {
}

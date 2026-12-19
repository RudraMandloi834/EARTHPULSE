package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Year-by-year statistics for one discipline inside one format.
 *
 * <p>Highlightly returns one entry per year; a discipline that the provider
 * does not cover for that player is returned as an empty list rather than a
 * list of zeros.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyPlayerYearStatsDto(
        Integer year,
        List<HighlightlyPlayerStatDto> statistics) {
}

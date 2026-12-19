package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * One entry of the Highlightly career record. The provider returns one entry
 * per format (Tests, ODIs, T20Is) and each entry splits into batting, bowling
 * and fielding lists.
 *
 * <p>There is no single career total in the payload: totals have to be read
 * per format and per year, which is exactly how Earthpulse renders them.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyPlayerSummaryDto(
        String format,
        List<HighlightlyPlayerYearStatsDto> batting,
        List<HighlightlyPlayerYearStatsDto> bowling,
        List<HighlightlyPlayerYearStatsDto> fielding) {
}

package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Team fielding totals for one innings. Highlightly publishes these per team,
 * not per player.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyFieldingSummaryDto(
        Integer catches,
        Integer catchesDropped,
        Integer runsSaved,
        Integer runOuts,
        Integer stumpings) {
}

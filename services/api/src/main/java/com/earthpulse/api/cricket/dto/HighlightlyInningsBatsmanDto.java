package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Batting card entry for one batter in one innings.
 *
 * <p>All values are provider supplied and nullable; nothing is derived from
 * the other values.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyInningsBatsmanDto(
        Integer runs,
        Integer balls,
        Integer fours,
        Integer sixes,
        Double battingStrikeRate,
        String dismissalStatus,
        HighlightlyPlayerRefDto player) {
}

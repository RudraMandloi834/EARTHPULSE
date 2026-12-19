package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Bowling card entry for one bowler in one innings.
 *
 * <p>Overs are kept as the raw provider string because the provider uses
 * cricket overs notation (for example {@code "4.3"}), which must not be
 * reinterpreted as a decimal.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyInningsBowlerDto(
        String overs,
        HighlightlyPlayerRefDto player,
        Double economy,
        Integer maidens,
        Integer wickets,
        Integer concededRuns) {
}

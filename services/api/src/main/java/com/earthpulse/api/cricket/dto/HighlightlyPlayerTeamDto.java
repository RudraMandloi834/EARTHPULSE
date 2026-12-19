package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Team association supplied on a Highlightly player record. The provider
 * returns every team the player has been associated with and flags the current
 * one with {@code isCurrent}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyPlayerTeamDto(
        Long id,
        String abbreviation,
        String logo,
        Boolean isCurrent) {
}

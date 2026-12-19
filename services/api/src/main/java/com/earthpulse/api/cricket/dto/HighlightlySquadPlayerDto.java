package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * One player inside a Highlightly match squad.
 *
 * <p>The provider identifies squad members by name only and carries no player
 * id, so Earthpulse resolves the Highlightly player id separately and never
 * assumes the name is unique.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlySquadPlayerDto(
        String name,
        List<String> battingStyles,
        List<String> bowlingStyles,
        List<String> roles) {
}

package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Match squad entry returned by {@code GET /matches/{id}}.
 *
 * <p>Highlightly publishes the team squad for a match. The payload does not
 * split the list into a confirmed playing XI and a bench, so Earthpulse never
 * labels these players as a confirmed XI.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlySquadDto(
        HighlightlyTeamDto team,
        List<HighlightlySquadPlayerDto> players) {
}

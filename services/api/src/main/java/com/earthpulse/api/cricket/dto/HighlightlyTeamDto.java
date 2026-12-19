package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Highlightly team record ({@code GET /teams} and the team object embedded in
 * match and squad payloads).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyTeamDto(
        String id,
        String logo,
        String name,
        String abbreviation) {
}

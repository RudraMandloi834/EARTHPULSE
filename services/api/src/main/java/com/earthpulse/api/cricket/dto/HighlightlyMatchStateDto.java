package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyMatchStateDto(
        HighlightlyTeamStatesDto teams,
        String report,
        String description) {
}

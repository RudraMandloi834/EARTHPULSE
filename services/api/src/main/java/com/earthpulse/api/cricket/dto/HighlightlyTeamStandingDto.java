package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyTeamStandingDto(
        Integer position,
        TeamDto team,
        Integer played,
        Integer wins,
        @JsonAlias({"losses"}) Integer loses,
        Integer ties,
        Integer points,
        @JsonProperty("netRunRate") String netRunRate) {
}

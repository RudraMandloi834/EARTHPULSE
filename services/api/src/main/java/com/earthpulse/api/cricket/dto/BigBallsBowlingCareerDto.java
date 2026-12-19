package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsBowlingCareerDto(
        Integer innings,
        String overs,
        @JsonProperty("balls_bowled") Integer ballsBowled,
        Integer maidens,
        @JsonProperty("runs_conceded") Integer runsConceded,
        Integer wickets) {
}

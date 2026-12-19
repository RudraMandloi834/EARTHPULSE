package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsFallOfWicketDto(
        @JsonAlias({"wicket_number", "wicketNumber", "wicket"}) Integer wicketNumber,
        @JsonAlias({"player_name", "playerName", "player", "batsman"}) String player,
        @JsonAlias({"score", "runs", "team_runs"}) Integer score,
        @JsonAlias({"overs", "over"}) String overs) {
}

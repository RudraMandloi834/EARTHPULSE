package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsBowlingRowDto(
        @JsonProperty("player_id") String playerId,
        @JsonProperty("player_name") String playerName,
        String overs,
        Integer maidens,
        Integer runs,
        Integer wickets,
        String economy,
        Integer wides,
        @JsonProperty("no_balls") Integer noBalls) {
}

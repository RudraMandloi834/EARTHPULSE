package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsBattingRowDto(
        @JsonProperty("player_id") String playerId,
        @JsonProperty("player_name") String playerName,
        Integer runs,
        Integer balls,
        Integer fours,
        Integer sixes,
        @JsonProperty("strike_rate") String strikeRate,
        @JsonProperty("dismissal_type") String dismissalType,
        @JsonProperty("dismissal_bowler_id") String dismissalBowlerId) {
}

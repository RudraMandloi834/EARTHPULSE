package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsPartnershipDto(
        @JsonAlias({"wicket_number", "wicketNumber", "wicket"}) Integer wicketNumber,
        @JsonAlias({"batter_one", "batterOne", "player_1", "batsman_1"}) String batterOne,
        @JsonAlias({"batter_two", "batterTwo", "player_2", "batsman_2"}) String batterTwo,
        @JsonAlias({"runs", "score"}) Integer runs,
        @JsonAlias({"balls"}) Integer balls) {
}

package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsBattingCareerDto(
        Integer innings,
        Integer runs,
        BigDecimal average,
        @JsonProperty("strike_rate") BigDecimal strikeRate,
        Integer fifties,
        Integer hundreds,
        Integer ducks,
        Integer fours,
        Integer sixes) {
}

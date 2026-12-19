package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsScorecardResponseDto(
        @JsonProperty("match_id") String matchId,
        List<BigBallsInningsDto> innings,
        BigBallsScorecardMetaDto meta) {
}

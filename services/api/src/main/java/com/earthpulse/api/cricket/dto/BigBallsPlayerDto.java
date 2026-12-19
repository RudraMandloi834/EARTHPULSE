package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsPlayerDto(
        String id,
        String name,
        TeamDto team,
        BigBallsCareerDto career,
        BigBallsBattingCareerDto batting,
        BigBallsBowlingCareerDto bowling) {
}

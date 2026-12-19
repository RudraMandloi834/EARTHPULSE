package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsMatchDto(
        String id,
        String sport,
        String league,
        String format,
        String venue,
        TeamDto home,
        TeamDto away,
        @JsonProperty("kickoff_utc") String kickoffUtc,
        String status,
        BigBallsScoreDto score,
        BigBallsLinescoreDto linescore,
        String round) {
}

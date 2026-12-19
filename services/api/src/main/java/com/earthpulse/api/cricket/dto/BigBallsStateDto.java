package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsStateDto(
        @JsonProperty("innings_number") Integer inningsNumber,
        @JsonProperty("batting_team") TeamDto battingTeam,
        @JsonProperty("overs_bowled") BigDecimal oversBowled,
        @JsonProperty("runs_scored") Integer runsScored,
        @JsonProperty("wickets_fallen") Integer wicketsFallen,
        @JsonProperty("current_run_rate") BigDecimal currentRunRate,
        Integer target,
        @JsonProperty("required_run_rate") BigDecimal requiredRunRate,
        @JsonProperty("dls_target") Integer dlsTarget,
        @JsonProperty("result_method") String resultMethod,
        @JsonProperty("recorded_at") String recordedAt) {
}

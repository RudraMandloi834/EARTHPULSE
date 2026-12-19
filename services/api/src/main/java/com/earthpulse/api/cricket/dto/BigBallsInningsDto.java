package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsInningsDto(
        @JsonProperty("innings_number") Integer inningsNumber,
        @JsonProperty("team_name") String teamName,
        @JsonProperty("batting_team") TeamDto battingTeam,
        List<BigBallsBattingRowDto> batting,
        List<BigBallsBowlingRowDto> bowling,
        @JsonAlias({"overs", "overs_bowled"}) String overs,
        @JsonAlias({"runs", "total_runs", "score", "total"}) Integer runs,
        @JsonAlias({"wickets", "wickets_fallen"}) Integer wickets,
        JsonNode extras,
        @JsonAlias({"fall_of_wickets", "fallOfWickets", "fow"}) List<BigBallsFallOfWicketDto> fallOfWickets,
        List<BigBallsPartnershipDto> partnerships) {

    /** Backward-compatible 5-arg constructor for existing fixtures/tests. */
    public BigBallsInningsDto(Integer inningsNumber, String teamName, TeamDto battingTeam,
                              List<BigBallsBattingRowDto> batting, List<BigBallsBowlingRowDto> bowling) {
        this(inningsNumber, teamName, battingTeam, batting, bowling, null, null, null, null, null, null);
    }
}

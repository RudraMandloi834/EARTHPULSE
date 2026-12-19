package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyStandingGroupDto(
        String name,
        @JsonAlias("groupName") String groupName,
        List<HighlightlyTeamStandingDto> teams,
        List<HighlightlyTeamStandingDto> standings) {
}

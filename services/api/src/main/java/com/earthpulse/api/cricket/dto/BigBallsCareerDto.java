package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsCareerDto(
        Integer matches,
        @JsonProperty("first_match") String firstMatch,
        @JsonProperty("last_match") String lastMatch,
        List<String> formats) {
}

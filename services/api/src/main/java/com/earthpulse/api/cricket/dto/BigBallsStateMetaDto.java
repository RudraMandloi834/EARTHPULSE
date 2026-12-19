package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsStateMetaDto(
        String source,
        Boolean cached,
        Boolean live,
        @JsonProperty("match_status") String matchStatus) {
}

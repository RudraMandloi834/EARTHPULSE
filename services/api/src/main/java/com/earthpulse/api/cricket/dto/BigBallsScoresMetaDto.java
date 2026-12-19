package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsScoresMetaDto(
        String source,
        String via,
        double confidence,
        @JsonProperty("fetchedAt") String fetchedAt,
        @JsonProperty("ttlSeconds") long ttlSeconds) {
}

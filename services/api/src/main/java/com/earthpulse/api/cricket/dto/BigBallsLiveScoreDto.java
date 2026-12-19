package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsLiveScoreDto(
        @JsonProperty("match_id") String matchId,
        Integer home,
        Integer away,
        String status,
        @JsonProperty("updated_at") String updatedAt) {
}

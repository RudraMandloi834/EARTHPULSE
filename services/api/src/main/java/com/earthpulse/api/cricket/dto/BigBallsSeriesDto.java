package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BigBallsSeriesDto(
        String id,
        String name,
        String format,
        Integer season,
        Integer matches,
        @JsonProperty("match_count") Integer matchCount,
        String status,
        @JsonProperty("start_date") String startDate,
        @JsonProperty("end_date") String endDate) {
}

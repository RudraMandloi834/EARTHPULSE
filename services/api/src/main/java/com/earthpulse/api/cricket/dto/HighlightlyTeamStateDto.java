package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyTeamStateDto(String score, String info) {
}

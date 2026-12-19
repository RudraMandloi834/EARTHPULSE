package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Player reference embedded in Highlightly match payloads. The provider
 * identifies match players by name and supplies batting style, bowling style
 * and role labels.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyPlayerRefDto(
        String name,
        List<String> battingStyles,
        List<String> bowlingStyles,
        List<String> roles) {
}

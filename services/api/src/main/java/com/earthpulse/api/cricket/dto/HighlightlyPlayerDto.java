package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Highlightly player record.
 *
 * <p>Mirrors the verified {@code GET /players} and {@code GET /players/{id}}
 * contract (Cricket API, BASIC plan): the directory route returns general
 * information only, while the by-id route adds the per-format, per-season
 * career breakdown.</p>
 *
 * <p>Every field is optional on the wire. A missing value stays {@code null}
 * (or an empty list) and is never coerced into a zero.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyPlayerDto(
        String id,
        @JsonProperty("longName") String longName,
        String gender,
        /** Date of birth as a Unix timestamp in milliseconds. */
        Long dateOfBirth,
        List<String> battingStyles,
        List<String> bowlingStyles,
        List<String> longBattingStyles,
        List<String> longBowlingStyles,
        List<HighlightlyPlayerTeamDto> teams,
        List<HighlightlyPlayerSummaryDto> summary) {
}

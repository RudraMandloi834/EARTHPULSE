package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * A single Highlightly statistic. The value is numeric for countable
 * statistics but textual for composite ones (for example {@code "3 (3ct 0st)"}),
 * so it is kept as the raw provider value.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyPlayerStatDto(
        @JsonAlias("name") String displayName,
        Object value) {
}

package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Paginated Highlightly player directory page ({@code GET /players}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyPlayerPageDto(
        List<HighlightlyPlayerDto> data,
        HighlightlyPaginationDto pagination,
        HighlightlyPlanDto plan) {

    public List<HighlightlyPlayerDto> safeData() {
        return data == null ? List.of() : data;
    }
}

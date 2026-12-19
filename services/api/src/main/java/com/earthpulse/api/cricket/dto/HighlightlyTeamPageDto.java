package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Paginated Highlightly team directory page ({@code GET /teams}).
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyTeamPageDto(
        List<HighlightlyTeamDto> data,
        HighlightlyPaginationDto pagination,
        HighlightlyPlanDto plan) {

    public List<HighlightlyTeamDto> safeData() {
        return data == null ? List.of() : data;
    }
}

package com.earthpulse.api.cricket.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Pagination metadata returned with every paginated Highlightly payload.
 *
 * @param totalCount number of records matching the query, not the page size
 * @param offset     offset the page was fetched at
 * @param limit      page size that was requested
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record HighlightlyPaginationDto(
        Integer totalCount,
        Integer offset,
        Integer limit) {
}

package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Standard cricket API response envelope carrying data, freshness metadata,
 * optional server pagination details, and optional applied filter metadata.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CricketResponse<T>(
        T data,
        CricketDataStatus dataStatus,
        CricketPagination pagination,
        CricketAppliedFilters filters) {

    /**
     * Backward-compatible 2-argument constructor for callers and tests without pagination.
     */
    public CricketResponse(T data, CricketDataStatus dataStatus) {
        this(data, dataStatus, null, null);
    }

    /**
     * Backward-compatible 3-argument constructor for paginated callers without filter echo.
     */
    public CricketResponse(T data, CricketDataStatus dataStatus, CricketPagination pagination) {
        this(data, dataStatus, pagination, null);
    }
}

package com.earthpulse.api.cricket.repository;

import java.util.List;

/**
 * Paginated SQL query result for server-filtered cricket match listings.
 */
public record CricketMatchPageResult(
        List<CricketMatchSummaryProjection> rows,
        long totalItems,
        int page,
        int limit) {
}

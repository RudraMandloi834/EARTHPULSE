package com.earthpulse.api.cricket.model;

/**
 * Deterministic pagination metadata for database-backed cricket list endpoints.
 */
public record CricketPagination(
        int page,
        int limit,
        long totalItems,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious) {

    public static CricketPagination of(int page, int limit, long totalItems) {
        int safePage = Math.max(0, page);
        int safeLimit = Math.max(1, limit);
        long safeTotal = Math.max(0L, totalItems);
        int totalPages = safeTotal == 0 ? 0 : (int) Math.ceil((double) safeTotal / safeLimit);
        boolean hasNext = safePage + 1 < totalPages;
        boolean hasPrevious = safePage > 0 && totalPages > 0;
        return new CricketPagination(safePage, safeLimit, safeTotal, totalPages, hasNext, hasPrevious);
    }
}

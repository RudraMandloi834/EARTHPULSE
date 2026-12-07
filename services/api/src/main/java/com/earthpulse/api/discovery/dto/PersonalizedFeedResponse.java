package com.earthpulse.api.discovery.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Standardized response envelope for Phase 13N Personalized News Discovery & Relevance Engine.
 */
public record PersonalizedFeedResponse(
        String status,
        String mode,
        String sortBy,
        String timeRange,
        boolean personalizationApplied,
        boolean chronologicalOrderPreserved,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean isFirst,
        boolean isLast,
        int deduplicatedCount,
        List<PersonalizedArticleDto> items,
        Map<String, Object> activePreferencesSummary,
        List<String> validationWarnings,
        String factualIntegrityNotice,
        Instant generatedAt
) {
    public static final String DEFAULT_INTEGRITY_NOTICE =
            "Personalization influences discovery order and highlights relevant signals only. "
                    + "Factual corroboration counts, publisher reliability, breaking status, and event impact remain unaltered. "
                    + "News volume reflects reporting density, not real-world incident frequency.";
}

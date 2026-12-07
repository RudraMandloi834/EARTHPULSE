package com.earthpulse.api.discovery.dto;

import java.time.Instant;
import java.util.List;

/**
 * Standardized first-party Global News feed envelope powered strictly by
 * EARTHPULSE's collected and processed PostgreSQL archive & intelligence engines.
 */
public record FirstPartyFeedResponse(
        String status,
        String sourceAttribution,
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
        FirstPartyCollectionStatusDto collectionStatus,
        List<String> validationWarnings,
        String factualIntegrityNotice,
        Instant generatedAt
) {
    public static final String ATTRIBUTION_FIRST_PARTY = "EARTHPULSE First-Party News Collection & Intelligence Archive";
}

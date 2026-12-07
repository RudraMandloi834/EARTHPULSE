package com.earthpulse.api.processing.dto;

import java.util.UUID;

/**
 * Result of exact and syndicated duplicate detection.
 */
public record DuplicateAnalysisDto(
        boolean isExactDuplicate,
        boolean isSyndicated,
        String syndicationClusterId,
        Double similarity,
        int syndicatedCount,
        UUID rootArticleId
) {}

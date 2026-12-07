package com.earthpulse.api.collection.dto;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;

import java.time.Instant;
import java.util.UUID;

/**
 * Normalized immutable DTO for collected news article metadata.
 */
public record CollectedArticleDto(
        UUID id,
        UUID publisherId,
        UUID sourceId,
        String canonicalUrl,
        String normalizedUrlHash,
        String title,
        String description,
        String author,
        Instant publishedAt,
        Instant collectedAt,
        String contentFingerprint,
        String language,
        String rawMetadata
) {
    public static CollectedArticleDto fromEntity(CollectedArticleEntity entity) {
        if (entity == null) return null;
        return new CollectedArticleDto(
                entity.getId(),
                entity.getPublisherId(),
                entity.getSourceId(),
                entity.getCanonicalUrl(),
                entity.getNormalizedUrlHash(),
                entity.getTitle(),
                entity.getDescription(),
                entity.getAuthor(),
                entity.getPublishedAt(),
                entity.getCollectedAt(),
                entity.getContentFingerprint(),
                entity.getLanguage(),
                entity.getRawMetadata()
        );
    }
}

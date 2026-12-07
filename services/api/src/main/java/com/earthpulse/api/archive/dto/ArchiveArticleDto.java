package com.earthpulse.api.archive.dto;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.processing.dto.CategoryMatchDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.model.GeographicScope;
import com.earthpulse.api.processing.model.ProcessingCategory;
import com.earthpulse.api.processing.model.ProcessingStatus;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * High-veracity historical article DTO presenting comprehensive archive metadata,
 * original publisher provenance, geocoded spatial coordinates, multi-label categories,
 * wire syndication relationships, and verified collection timestamps.
 */
public record ArchiveArticleDto(
        UUID id,
        UUID collectedArticleId,
        String canonicalUrl,
        String title,
        String summary,
        String author,
        Instant normalizedPublishedAt,
        String publishedAtConfidence,
        String publishedAtSource,
        Instant collectedAt,
        Instant processedAt,
        String language,
        double languageConfidence,
        boolean isEnglish,
        String primaryCategory,
        String primaryCategoryDisplayName,
        double primaryCategoryConfidence,
        List<CategoryMatchDto> matchedCategories,
        String country,
        String countryCode,
        String stateProvince,
        String city,
        String region,
        String locality,
        Double latitude,
        Double longitude,
        double geographicConfidence,
        GeographicScope geographicScope,
        List<String> geographicMatchedSignals,
        boolean isExactDuplicate,
        boolean isSyndicated,
        String syndicationClusterId,
        Double syndicationSimilarity,
        int syndicatedSourceCount,
        ProcessingStatus processingStatus,
        List<String> missingMetadataFlags,
        UUID publisherId,
        String publisherName,
        String publisherDomain,
        String publisherCountry,
        Double publisherTrustScore,
        UUID sourceId,
        String sourceName,
        String sourceUrl
) {

    public static ArchiveArticleDto fromEntity(ProcessedArticleEntity entity, ObjectMapper mapper) {
        if (entity == null) return null;

        List<CategoryMatchDto> matchedCats = Collections.emptyList();
        if (entity.getMatchedCategories() != null && !entity.getMatchedCategories().isBlank() && mapper != null) {
            try {
                matchedCats = mapper.readValue(entity.getMatchedCategories(), new TypeReference<>() {});
            } catch (Exception ignored) {}
        }

        List<String> geoSignals = Collections.emptyList();
        if (entity.getGeographicMatchedSignals() != null && !entity.getGeographicMatchedSignals().isBlank() && mapper != null) {
            try {
                geoSignals = mapper.readValue(entity.getGeographicMatchedSignals(), new TypeReference<>() {});
            } catch (Exception ignored) {}
        }

        List<String> flags = Collections.emptyList();
        if (entity.getMissingMetadataFlags() != null && !entity.getMissingMetadataFlags().isBlank() && mapper != null) {
            try {
                flags = mapper.readValue(entity.getMissingMetadataFlags(), new TypeReference<>() {});
            } catch (Exception ignored) {}
        }

        GeographicScope scope;
        try {
            scope = GeographicScope.valueOf(entity.getGeographicScope());
        } catch (Exception e) {
            scope = GeographicScope.UNCERTAIN;
        }

        ProcessingStatus status;
        try {
            status = ProcessingStatus.valueOf(entity.getProcessingStatus());
        } catch (Exception e) {
            status = ProcessingStatus.PROCESSED;
        }

        ProcessingCategory cat = ProcessingCategory.fromString(entity.getPrimaryCategory());
        String catDisplayName = (cat != null) ? cat.getDisplayName() : entity.getPrimaryCategory();

        // Provenance details
        PublisherEntity publisher = entity.getPublisher();
        String pubName = (publisher != null) ? publisher.getName() : null;
        String pubDomain = (publisher != null) ? publisher.getCanonicalDomain() : null;
        String pubCountry = (publisher != null) ? publisher.getCountry() : null;
        Double pubTrust = (publisher != null) ? publisher.getTrustScore() : null;

        PublisherSourceEntity source = entity.getSource();
        String srcName = (source != null) ? source.getSourceName() : null;
        String srcUrl = (source != null) ? source.getSourceUrl() : null;

        CollectedArticleEntity collected = entity.getCollectedArticle();
        Instant collectedAt = (collected != null) ? collected.getCollectedAt() : entity.getCreatedAt();

        return new ArchiveArticleDto(
                entity.getId(),
                entity.getCollectedArticleId(),
                entity.getCanonicalUrl(),
                entity.getTitle(),
                entity.getSummary(),
                entity.getAuthor(),
                entity.getNormalizedPublishedAt(),
                entity.getPublishedAtConfidence(),
                entity.getPublishedAtSource(),
                collectedAt,
                entity.getProcessedAt(),
                entity.getLanguage(),
                entity.getLanguageConfidence(),
                entity.isEnglish(),
                entity.getPrimaryCategory(),
                catDisplayName,
                entity.getPrimaryCategoryConfidence(),
                matchedCats,
                entity.getCountry(),
                entity.getCountryCode(),
                entity.getStateProvince(),
                entity.getCity(),
                entity.getRegion(),
                entity.getLocality(),
                entity.getLatitude(),
                entity.getLongitude(),
                entity.getGeographicConfidence(),
                scope,
                geoSignals,
                entity.isExactDuplicate(),
                entity.isSyndicated(),
                entity.getSyndicationClusterId(),
                entity.getSyndicationSimilarity(),
                entity.getSyndicatedSourceCount(),
                status,
                flags,
                entity.getPublisherId(),
                pubName,
                pubDomain,
                pubCountry,
                pubTrust,
                entity.getSourceId(),
                srcName,
                srcUrl
        );
    }
}

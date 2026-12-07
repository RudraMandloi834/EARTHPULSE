package com.earthpulse.api.processing.dto;

import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.model.GeographicScope;
import com.earthpulse.api.processing.model.ProcessingCategory;
import com.earthpulse.api.processing.model.ProcessingStatus;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * High-veracity processed article DTO representing enriched intelligence.
 * Provides seamless bridge methods to Phase 13D ranking, Phase 13E preferences,
 * and Phase 13F event correlation and incident clustering.
 */
public record ProcessedArticleDto(
        UUID id,
        UUID collectedArticleId,
        UUID publisherId,
        UUID sourceId,
        String canonicalUrl,
        String title,
        String summary,
        String author,
        Instant normalizedPublishedAt,
        String publishedAtConfidence,
        String publishedAtSource,
        String language,
        double languageConfidence,
        boolean isEnglish,
        String primaryCategory,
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
        String processingVersion,
        Instant processedAt,
        String processingError,
        List<String> missingMetadataFlags
) {

    public static ProcessedArticleDto fromEntity(ProcessedArticleEntity entity, ObjectMapper mapper) {
        if (entity == null) return null;

        List<CategoryMatchDto> matchedCats = Collections.emptyList();
        if (entity.getMatchedCategories() != null && !entity.getMatchedCategories().isBlank() && mapper != null) {
            try {
                matchedCats = mapper.readValue(entity.getMatchedCategories(), new TypeReference<>() {});
            } catch (Exception ignored) {
            }
        }

        List<String> geoSignals = Collections.emptyList();
        if (entity.getGeographicMatchedSignals() != null && !entity.getGeographicMatchedSignals().isBlank() && mapper != null) {
            try {
                geoSignals = mapper.readValue(entity.getGeographicMatchedSignals(), new TypeReference<>() {});
            } catch (Exception ignored) {
            }
        }

        List<String> flags = Collections.emptyList();
        if (entity.getMissingMetadataFlags() != null && !entity.getMissingMetadataFlags().isBlank() && mapper != null) {
            try {
                flags = mapper.readValue(entity.getMissingMetadataFlags(), new TypeReference<>() {});
            } catch (Exception ignored) {
            }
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

        return new ProcessedArticleDto(
                entity.getId(),
                entity.getCollectedArticleId(),
                entity.getPublisherId(),
                entity.getSourceId(),
                entity.getCanonicalUrl(),
                entity.getTitle(),
                entity.getSummary(),
                entity.getAuthor(),
                entity.getNormalizedPublishedAt(),
                entity.getPublishedAtConfidence(),
                entity.getPublishedAtSource(),
                entity.getLanguage(),
                entity.getLanguageConfidence(),
                entity.isEnglish(),
                entity.getPrimaryCategory(),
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
                entity.getProcessingVersion(),
                entity.getProcessedAt(),
                entity.getProcessingError(),
                flags
        );
    }

    /**
     * Bridges processed article to the standard NewsArticleDto contract
     * used across Phase 13D ranking, Phase 13E user preferences, and Phase 13F event clustering.
     */
    public NewsArticleDto toNewsArticleDto(PublisherEntity publisher) {
        String domain = (publisher != null) ? publisher.getCanonicalDomain() : "earthpulse.net";
        String displayCountry = (country != null) ? country : (publisher != null ? publisher.getCountry() : "International");
        String locationDisplay = (city != null) ? city : (stateProvince != null ? stateProvince : displayCountry);

        // Derive Phase 13D/13E NewsTopicCategory string
        ProcessingCategory procCat = ProcessingCategory.fromString(primaryCategory);
        String mappedTopic = procCat.toNewsTopicCategory().name();

        return new NewsArticleDto(
                id.toString(),
                title,
                canonicalUrl,
                null,
                domain,
                normalizedPublishedAt != null ? normalizedPublishedAt.toString() : processedAt.toString(),
                normalizedPublishedAt != null ? normalizedPublishedAt : processedAt,
                null, // social image
                language,
                displayCountry,
                mappedTopic,
                latitude,
                longitude,
                locationDisplay,
                null, // correlatedEvent
                geographicScope != null ? geographicScope.name() : "NATIONAL",
                "Processed via EarthPulse Stage 13I Intelligence Pipeline",
                Math.max(1.0, primaryCategoryConfidence * 10.0),
                syndicatedSourceCount,
                "earthpulse-processed"
        );
    }
}

package com.earthpulse.api.processing.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.*;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.model.ProcessingStatus;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.processing.stage.*;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collections;
import java.util.Optional;

/**
 * Main intelligence pipeline orchestrator coordinating the 6 processing stages
 * for a single collected article into an enriched, categorized, and geocoded intelligence record.
 */
@Service
public class NewsProcessingPipeline {

    private static final Logger log = LoggerFactory.getLogger(NewsProcessingPipeline.class);

    private final ProcessingProperties properties;
    private final TimestampNormalizationStage timestampStage;
    private final LanguageValidationStage languageStage;
    private final CategoryClassificationStage categoryStage;
    private final GeographicExtractionStage geoStage;
    private final DuplicateSyndicationStage duplicateStage;
    private final MetadataQualityStage qualityStage;
    private final ProcessedArticleRepository processedRepository;
    private final CollectedArticleRepository collectedRepository;
    private final ObjectMapper objectMapper;

    public NewsProcessingPipeline(
            ProcessingProperties properties,
            TimestampNormalizationStage timestampStage,
            LanguageValidationStage languageStage,
            CategoryClassificationStage categoryStage,
            GeographicExtractionStage geoStage,
            DuplicateSyndicationStage duplicateStage,
            MetadataQualityStage qualityStage,
            ProcessedArticleRepository processedRepository,
            CollectedArticleRepository collectedRepository,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.timestampStage = timestampStage;
        this.languageStage = languageStage;
        this.categoryStage = categoryStage;
        this.geoStage = geoStage;
        this.duplicateStage = duplicateStage;
        this.qualityStage = qualityStage;
        this.processedRepository = processedRepository;
        this.collectedRepository = collectedRepository;
        this.objectMapper = objectMapper;
    }

    public DuplicateSyndicationStage.SyndicationBatchContext loadSyndicationBatchContext(Instant referenceTime) {
        return duplicateStage.loadBatchContext(referenceTime);
    }

    /**
     * Uses a section-specific source category (for example a dedicated Sports feed)
     * as the feed hint when it maps to a known category; otherwise keeps the
     * publisher-level topic hint unchanged.
     */
    private String resolveCategoryHint(String publisherCategory, CollectedArticleEntity rawArticle) {
        if (rawArticle == null || rawArticle.getRawMetadata() == null
                || rawArticle.getRawMetadata().isBlank()) {
            return publisherCategory;
        }
        try {
            String sourceCategory = objectMapper.readTree(rawArticle.getRawMetadata())
                    .path("sourceCategory").asText("").trim();
            if (!sourceCategory.isEmpty()) {
                for (String hint : com.earthpulse.api.processing.model.ProcessingCategory.SPORTS
                        .getFeedCategoryHints()) {
                    if (hint.equalsIgnoreCase(sourceCategory)) {
                        return sourceCategory;
                    }
                }
            }
        } catch (Exception ignored) {
            // Malformed metadata simply falls back to the publisher hint.
        }
        return publisherCategory;
    }

    /**
     * Executes the complete 6-stage intelligence pipeline on a single collected article record.
     */
    @Transactional
    public ProcessedArticleEntity processArticle(CollectedArticleEntity rawArticle, PublisherEntity publisher) {
        return processArticle(rawArticle, publisher, null);
    }

    /**
     * Batch-aware overload reusing preloaded {@link DuplicateSyndicationStage.SyndicationBatchContext}.
     */
    @Transactional
    public ProcessedArticleEntity processArticle(
            CollectedArticleEntity rawArticle,
            PublisherEntity publisher,
            DuplicateSyndicationStage.SyndicationBatchContext syndicationContext
    ) {
        String publisherCountry = (publisher != null) ? publisher.getCountry() : "India";
        String publisherCountryCode = (publisher != null) ? publisher.getCountryCode() : "IN";
        String publisherCategory = (publisher != null) ? publisher.getTopicCategories() : "";
        String categoryHint = resolveCategoryHint(publisherCategory, rawArticle);

        // Stage A: Timestamp Normalization
        TimestampNormalizationDto timestampResult = timestampStage.normalize(rawArticle);

        // Stage B: Language Validation
        LanguageValidationDto languageResult = languageStage.validate(rawArticle.getTitle(), rawArticle.getDescription());

        // Stage C: Category Classification
        CategoryClassificationStage.ClassificationResult categoryResult = categoryStage.classify(
                rawArticle.getTitle(), rawArticle.getDescription(), categoryHint,
                rawArticle.getCanonicalUrl()
        );

        // Stage D: Geographic Extraction & Disambiguation
        GeographicExtractionDto geoResult = geoStage.extract(
                rawArticle.getTitle(), rawArticle.getDescription(), publisherCountry, publisherCountryCode
        );

        // Stage E: Canonicalization & Wire Syndication Intelligence
        DuplicateAnalysisDto duplicateResult = duplicateStage.analyze(
                rawArticle.getCanonicalUrl(),
                rawArticle.getTitle(),
                timestampResult.normalizedInstant(),
                syndicationContext
        );

        // Stage F: Metadata Quality & Verification Audit
        MetadataQualityStage.QualityAssessment qualityResult = qualityStage.assess(
                rawArticle, timestampResult, languageResult, categoryResult, geoResult
        );

        // Serialize complex fields to JSONB
        String matchedCategoriesJson = writeJson(categoryResult.matchedCategories());
        String geoSignalsJson = writeJson(geoResult.matchedSignals());
        String missingFlagsJson = writeJson(qualityResult.missingFlags());

        // Upsert processed article entity (idempotent processing)
        ProcessedArticleEntity entity = processedRepository.findByCollectedArticleId(rawArticle.getId())
                .orElseGet(ProcessedArticleEntity::new);

        entity.setCollectedArticleId(rawArticle.getId());
        entity.setPublisherId(rawArticle.getPublisherId());
        entity.setSourceId(rawArticle.getSourceId());
        entity.setCanonicalUrl(rawArticle.getCanonicalUrl());
        entity.setTitle(rawArticle.getTitle());
        entity.setSummary(rawArticle.getDescription());
        entity.setAuthor(rawArticle.getAuthor());

        // Timestamp enrichment
        entity.setNormalizedPublishedAt(timestampResult.normalizedInstant());
        entity.setPublishedAtConfidence(timestampResult.confidence().name());
        entity.setPublishedAtSource(timestampResult.source());

        // Language enrichment
        entity.setLanguage(languageResult.language());
        entity.setLanguageConfidence(languageResult.confidence());
        entity.setEnglish(languageResult.isEnglish());

        // Category enrichment
        entity.setPrimaryCategory(categoryResult.primaryCategory().getId());
        entity.setPrimaryCategoryConfidence(categoryResult.primaryConfidence());
        entity.setMatchedCategories(matchedCategoriesJson);

        // Geographic enrichment
        entity.setCountry(geoResult.country());
        entity.setCountryCode(geoResult.countryCode());
        entity.setStateProvince(geoResult.stateProvince());
        entity.setCity(geoResult.city());
        entity.setRegion(geoResult.region());
        entity.setLocality(geoResult.locality());
        entity.setLatitude(geoResult.latitude());
        entity.setLongitude(geoResult.longitude());
        entity.updateLocationFromCoordinates();
        entity.setGeographicConfidence(geoResult.confidence());
        entity.setGeographicScope(geoResult.scope().name());
        entity.setGeographicMatchedSignals(geoSignalsJson);

        // Duplicate & Syndication
        entity.setExactDuplicate(duplicateResult.isExactDuplicate());
        entity.setSyndicated(duplicateResult.isSyndicated());
        entity.setSyndicationClusterId(duplicateResult.syndicationClusterId());
        entity.setSyndicationSimilarity(duplicateResult.similarity());
        entity.setSyndicatedSourceCount(duplicateResult.syndicatedCount());

        // Quality & Versioning
        entity.setProcessingStatus(qualityResult.status().name());
        entity.setProcessingVersion(properties.getPipelineVersion());
        entity.setProcessedAt(Instant.now());
        entity.setProcessingError(qualityResult.errorSummary());
        entity.setMissingMetadataFlags(missingFlagsJson);

        ProcessedArticleEntity savedProcessed = processedRepository.save(entity);
        if (syndicationContext != null && !duplicateResult.isExactDuplicate()) {
            syndicationContext.registerProcessed(
                    savedProcessed.getId(),
                    savedProcessed.getTitle(),
                    duplicateResult.syndicationClusterId(),
                    duplicateResult.syndicatedCount(),
                    duplicateStage.tokenizeTitle(savedProcessed.getTitle())
            );
        }

        // Update raw collected article status and clear lease
        rawArticle.setProcessingStatus(qualityResult.status().name());
        rawArticle.setProcessedAt(Instant.now());
        rawArticle.setProcessingLeaseId(null);
        rawArticle.setProcessingLeaseExpiresAt(null);
        collectedRepository.save(rawArticle);

        return savedProcessed;
    }

    private String writeJson(Object obj) {
        if (obj == null) return "[]";
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }
}

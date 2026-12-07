package com.earthpulse.api.processing.stage;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.processing.dto.CategoryMatchDto;
import com.earthpulse.api.processing.dto.GeographicExtractionDto;
import com.earthpulse.api.processing.dto.LanguageValidationDto;
import com.earthpulse.api.processing.dto.TimestampNormalizationDto;
import com.earthpulse.api.processing.model.GeographicScope;
import com.earthpulse.api.processing.model.ProcessingStatus;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Stage F: Metadata Quality & Verification Audit Stage.
 * Computes data veracity flags, assesses missing attributes, and flags edge cases
 * for human review without silently fabricating or discarding intelligence.
 */
@Component
public class MetadataQualityStage {

    public record QualityAssessment(
            ProcessingStatus status,
            List<String> missingFlags,
            double overallQualityScore,
            String errorSummary
    ) {}

    /**
     * Evaluates data completeness and veracity across all extraction stages.
     */
    public QualityAssessment assess(
            CollectedArticleEntity rawArticle,
            TimestampNormalizationDto timestampResult,
            LanguageValidationDto languageResult,
            CategoryClassificationStage.ClassificationResult categoryResult,
            GeographicExtractionDto geoResult
    ) {
        List<String> flags = new ArrayList<>();

        if (rawArticle.getTitle() == null || rawArticle.getTitle().isBlank() ||
            rawArticle.getCanonicalUrl() == null || rawArticle.getCanonicalUrl().isBlank()) {
            flags.add("MISSING_CRITICAL_FIELDS");
            return new QualityAssessment(ProcessingStatus.FAILED, flags, 0.0, "Missing critical title or canonical URL");
        }

        double score = 1.0;

        // 1. Author completeness
        if (rawArticle.getAuthor() == null || rawArticle.getAuthor().isBlank()) {
            flags.add("MISSING_AUTHOR");
            score -= 0.10;
        }

        // 2. Summary / Description completeness
        if (rawArticle.getDescription() == null || rawArticle.getDescription().isBlank()) {
            flags.add("MISSING_DESCRIPTION");
            score -= 0.15;
        }

        // 3. Timestamp veracity
        if (timestampResult.missingFlag() != null) {
            flags.add(timestampResult.missingFlag());
            score -= 0.20;
        }

        // 4. Language certainty
        if (!languageResult.isEnglish() || languageResult.confidence() < 0.60) {
            flags.add("UNCERTAIN_LANGUAGE");
            score -= 0.25;
        }

        // 5. Category confidence
        if (categoryResult.primaryConfidence() < 0.35) {
            flags.add("LOW_CATEGORY_CONFIDENCE");
            score -= 0.15;
        }

        // 6. Geographic confidence
        if (geoResult.scope() == GeographicScope.UNCERTAIN || geoResult.confidence() < 0.50) {
            flags.add("UNCERTAIN_GEOGRAPHY");
            score -= 0.10;
        }

        double boundedScore = Math.max(0.0, Math.min(1.0, score));

        // Determine processing status:
        // If language is completely uncertain or non-English, require review
        ProcessingStatus status;
        String errorSummary = null;

        if (!languageResult.isEnglish() && languageResult.confidence() >= 0.70) {
            status = ProcessingStatus.REVIEW_REQUIRED;
            errorSummary = "Non-English content detected (" + languageResult.explanation() + ")";
        } else if (flags.contains("UNCERTAIN_LANGUAGE") && categoryResult.primaryConfidence() < 0.30) {
            status = ProcessingStatus.REVIEW_REQUIRED;
            errorSummary = "Low linguistic and category confidence requires review";
        } else {
            status = ProcessingStatus.PROCESSED;
        }

        return new QualityAssessment(status, flags, boundedScore, errorSummary);
    }
}

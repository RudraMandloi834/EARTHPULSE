package com.earthpulse.api.processing.stage;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.processing.dto.GeographicExtractionDto;
import com.earthpulse.api.processing.dto.LanguageValidationDto;
import com.earthpulse.api.processing.dto.TimestampNormalizationDto;
import com.earthpulse.api.processing.model.GeographicScope;
import com.earthpulse.api.processing.model.ProcessingCategory;
import com.earthpulse.api.processing.model.ProcessingStatus;
import com.earthpulse.api.processing.model.TimestampConfidence;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MetadataQualityStageTest {

    private MetadataQualityStage stage;

    @BeforeEach
    void setUp() {
        stage = new MetadataQualityStage();
    }

    @Test
    @DisplayName("Should pass high quality article with status PROCESSED")
    void testHighQualityArticle() {
        CollectedArticleEntity raw = new CollectedArticleEntity();
        raw.setId(UUID.randomUUID());
        raw.setTitle("Cabinet approves semiconductor fabrication unit in Gujarat");
        raw.setDescription("The multi-billion dollar investment will support domestic electronics manufacturing.");
        raw.setCanonicalUrl("https://thehindu.com/news/123");
        raw.setAuthor("Staff Reporter");

        TimestampNormalizationDto timestamp = new TimestampNormalizationDto(
                Instant.now(), TimestampConfidence.EXACT, "PUBLISHER_EXPLICIT", null
        );

        LanguageValidationDto language = new LanguageValidationDto("en", 0.95, true, "English stopwords verified");

        CategoryClassificationStage.ClassificationResult category = new CategoryClassificationStage.ClassificationResult(
                ProcessingCategory.TECHNOLOGY_AI, 0.85, Collections.emptyList()
        );

        GeographicExtractionDto geo = new GeographicExtractionDto(
                "India", "IN", "Gujarat", "Gandhinagar", null, null, 23.2156, 72.6369,
                0.90, GeographicScope.LOCAL, List.of("Gandhinagar", "Gujarat")
        );

        MetadataQualityStage.QualityAssessment assessment = stage.assess(raw, timestamp, language, category, geo);

        assertThat(assessment.status()).isEqualTo(ProcessingStatus.PROCESSED);
        assertThat(assessment.overallQualityScore()).isGreaterThanOrEqualTo(0.90);
        assertThat(assessment.missingFlags()).isEmpty();
    }

    @Test
    @DisplayName("Should flag REVIEW_REQUIRED when language is non-English or confidence is low")
    void testReviewRequiredForNonEnglish() {
        CollectedArticleEntity raw = new CollectedArticleEntity();
        raw.setId(UUID.randomUUID());
        raw.setTitle("Some title");
        raw.setDescription("Some description");
        raw.setCanonicalUrl("https://example.com/art");

        TimestampNormalizationDto timestamp = new TimestampNormalizationDto(
                Instant.now(), TimestampConfidence.EXACT, "PUBLISHER_EXPLICIT", null
        );

        LanguageValidationDto language = new LanguageValidationDto("hi", 0.80, false, "Devanagari script detected");

        CategoryClassificationStage.ClassificationResult category = new CategoryClassificationStage.ClassificationResult(
                ProcessingCategory.GENERAL_NEWS, 0.20, Collections.emptyList()
        );

        GeographicExtractionDto geo = new GeographicExtractionDto(
                "India", "IN", null, null, null, null, null, null,
                0.50, GeographicScope.NATIONAL, Collections.emptyList()
        );

        MetadataQualityStage.QualityAssessment assessment = stage.assess(raw, timestamp, language, category, geo);

        assertThat(assessment.status()).isEqualTo(ProcessingStatus.REVIEW_REQUIRED);
        assertThat(assessment.errorSummary()).contains("Non-English content detected");
    }

    @Test
    @DisplayName("Should mark FAILED when critical title or URL is missing")
    void testFailedWhenCriticalFieldsMissing() {
        CollectedArticleEntity raw = new CollectedArticleEntity();
        raw.setId(UUID.randomUUID());
        raw.setTitle(null);
        raw.setCanonicalUrl(null);

        TimestampNormalizationDto timestamp = new TimestampNormalizationDto(
                Instant.now(), TimestampConfidence.FALLBACK, "FALLBACK", "MISSING_ORIGINAL_TIMESTAMP"
        );
        LanguageValidationDto language = new LanguageValidationDto("en", 0.50, false, "Uncertain language");
        CategoryClassificationStage.ClassificationResult category = new CategoryClassificationStage.ClassificationResult(
                ProcessingCategory.GENERAL_NEWS, 0.0, Collections.emptyList()
        );
        GeographicExtractionDto geo = new GeographicExtractionDto(
                "International", "XX", null, null, null, null, null, null,
                0.1, GeographicScope.GLOBAL, Collections.emptyList()
        );

        MetadataQualityStage.QualityAssessment assessment = stage.assess(raw, timestamp, language, category, geo);

        assertThat(assessment.status()).isEqualTo(ProcessingStatus.FAILED);
        assertThat(assessment.errorSummary()).contains("Missing critical title or canonical URL");
    }
}

package com.earthpulse.api.processing.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.collection.service.ArticleIdentityEngine;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.model.ProcessingStatus;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.processing.stage.*;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class NewsProcessingPipelineTest {

    private ProcessingProperties properties;
    private ProcessedArticleRepository processedRepository;
    private CollectedArticleRepository collectedRepository;
    private ObjectMapper objectMapper;
    private NewsProcessingPipeline pipeline;

    @BeforeEach
    void setUp() {
        properties = new ProcessingProperties();
        processedRepository = mock(ProcessedArticleRepository.class);
        collectedRepository = mock(CollectedArticleRepository.class);
        objectMapper = new ObjectMapper();

        TimestampNormalizationStage timestampStage = new TimestampNormalizationStage(objectMapper);
        LanguageValidationStage languageStage = new LanguageValidationStage(properties);
        CategoryClassificationStage categoryStage = new CategoryClassificationStage(properties);
        GeographicKnowledgeRegistry geoRegistry = new GeographicKnowledgeRegistry();
        GeographicExtractionStage geoStage = new GeographicExtractionStage(geoRegistry);
        ArticleIdentityEngine identityEngine = new ArticleIdentityEngine();
        DuplicateSyndicationStage duplicateStage = new DuplicateSyndicationStage(properties, identityEngine, processedRepository);
        MetadataQualityStage qualityStage = new MetadataQualityStage();

        pipeline = new NewsProcessingPipeline(
                properties,
                timestampStage,
                languageStage,
                categoryStage,
                geoStage,
                duplicateStage,
                qualityStage,
                processedRepository,
                collectedRepository,
                objectMapper
        );
    }

    @Test
    @DisplayName("Should execute 6 stages and persist enriched processed article")
    void testProcessArticleSuccessfully() {
        UUID articleId = UUID.randomUUID();
        UUID publisherId = UUID.randomUUID();

        CollectedArticleEntity raw = new CollectedArticleEntity();
        raw.setId(articleId);
        raw.setPublisherId(publisherId);
        raw.setTitle("Tamil Nadu announces new green hydrogen energy policy in Chennai");
        raw.setDescription("The state government released incentives for renewable clean energy infrastructure investments.");
        raw.setCanonicalUrl("https://thehindu.com/news/national/tamil-nadu/green-hydrogen/123.ece");
        raw.setAuthor("Staff Bureau");
        raw.setPublishedAt(Instant.parse("2026-11-10T12:00:00Z"));
        raw.setCollectedAt(Instant.now());

        PublisherEntity publisher = new PublisherEntity();
        publisher.setName("The Hindu");
        publisher.setCountry("India");
        publisher.setCountryCode("IN");

        when(processedRepository.findByCollectedArticleId(articleId)).thenReturn(Optional.empty());
        when(processedRepository.save(any(ProcessedArticleEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        ProcessedArticleEntity processed = pipeline.processArticle(raw, publisher);

        assertThat(processed).isNotNull();
        assertThat(processed.getCollectedArticleId()).isEqualTo(articleId);
        assertThat(processed.isEnglish()).isTrue();
        assertThat(processed.getPrimaryCategory()).isEqualTo("ENERGY_INFRASTRUCTURE");
        assertThat(processed.getCity()).isEqualTo("Chennai");
        assertThat(processed.getStateProvince()).isEqualTo("Tamil Nadu");
        assertThat(processed.getCountryCode()).isEqualTo("IN");
        assertThat(processed.getLatitude()).isEqualTo(13.0827);
        assertThat(processed.getLongitude()).isEqualTo(80.2707);
        assertThat(processed.getProcessingStatus()).isEqualTo("PROCESSED");

        // Verify raw article was updated
        verify(collectedRepository).save(raw);
        assertThat(raw.getProcessingStatus()).isEqualTo("PROCESSED");
        assertThat(raw.getProcessingLeaseId()).isNull();
    }

    @Test
    @DisplayName("Uses a dedicated Sports source category as the feed hint for generic sports headlines")
    void testSportsSourceCategoryHint() {
        UUID articleId = UUID.randomUUID();
        UUID publisherId = UUID.randomUUID();

        CollectedArticleEntity raw = new CollectedArticleEntity();
        raw.setId(articleId);
        raw.setPublisherId(publisherId);
        raw.setTitle("PV Sindhu crashes out in quarterfinals after three-game battle");
        raw.setDescription("The Indian shuttler lost the decider 21-19 in the final game.");
        raw.setCanonicalUrl("https://thehindu.com/sport/badminton/pv-sindhu-quarterfinal/article123.ece");
        raw.setRawMetadata("{\"sourceCategory\":\"Sports\",\"enclosureUrl\":\"https://thehindu.com/img.jpg\"}");
        raw.setPublishedAt(Instant.now().minusSeconds(600));
        raw.setCollectedAt(Instant.now());

        PublisherEntity publisher = new PublisherEntity();
        publisher.setName("The Hindu");
        publisher.setCountry("India");
        publisher.setCountryCode("IN");
        publisher.setTopicCategories("National, Politics, Business, International");

        when(processedRepository.findByCollectedArticleId(articleId)).thenReturn(Optional.empty());
        when(processedRepository.save(any(ProcessedArticleEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        ProcessedArticleEntity processed = pipeline.processArticle(raw, publisher);

        assertThat(processed.getPrimaryCategory()).isEqualTo("SPORTS");
    }

    @Test
    @DisplayName("Should be idempotent when re-processing an already processed article")
    void testIdempotentReprocessing() {
        UUID articleId = UUID.randomUUID();
        CollectedArticleEntity raw = new CollectedArticleEntity();
        raw.setId(articleId);
        raw.setTitle("ISRO launches satellite into polar orbit");
        raw.setDescription("Space agency confirms successful deployment.");
        raw.setCanonicalUrl("https://example.com/isro-launch");
        raw.setPublishedAt(Instant.parse("2026-11-10T08:00:00Z"));
        raw.setCollectedAt(Instant.now());

        ProcessedArticleEntity existing = new ProcessedArticleEntity();
        existing.setId(UUID.randomUUID());
        existing.setCollectedArticleId(articleId);

        when(processedRepository.findByCollectedArticleId(articleId)).thenReturn(Optional.of(existing));
        when(processedRepository.save(any(ProcessedArticleEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        ProcessedArticleEntity result = pipeline.processArticle(raw, null);

        assertThat(result.getId()).isEqualTo(existing.getId());
        verify(processedRepository).save(existing);
    }
}

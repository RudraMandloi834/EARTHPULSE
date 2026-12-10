package com.earthpulse.api.processing.stage;

import com.earthpulse.api.collection.service.ArticleIdentityEngine;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.DuplicateAnalysisDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DuplicateSyndicationStageTest {

    private ProcessingProperties properties;
    private ArticleIdentityEngine identityEngine;
    private ProcessedArticleRepository processedRepository;
    private DuplicateSyndicationStage stage;

    @BeforeEach
    void setUp() {
        properties = new ProcessingProperties();
        properties.setSyndicationSimilarityThreshold(0.75);
        properties.setSyndicationLookbackHours(48);

        identityEngine = new ArticleIdentityEngine();
        processedRepository = mock(ProcessedArticleRepository.class);

        stage = new DuplicateSyndicationStage(properties, identityEngine, processedRepository);
    }

    @Test
    @DisplayName("Should detect exact duplicate when canonical URL already processed")
    void testDetectExactDuplicateUrl() {
        String url = "https://www.thehindu.com/news/national/article12345.ece";
        ProcessedArticleEntity existing = new ProcessedArticleEntity();
        existing.setId(UUID.randomUUID());
        existing.setCanonicalUrl(url);
        existing.setSyndicated(true);
        existing.setSyndicationClusterId("syn-cluster-001");

        when(processedRepository.findByCanonicalUrl(identityEngine.normalizeUrl(url))).thenReturn(List.of(existing));

        DuplicateAnalysisDto result = stage.analyze(url, "Test Title Headline", Instant.now());

        assertThat(result.isExactDuplicate()).isTrue();
        assertThat(result.isSyndicated()).isTrue();
        assertThat(result.syndicationClusterId()).isEqualTo("syn-cluster-001");
    }

    @Test
    @DisplayName("Should detect wire syndication when headline shares high token Jaccard similarity")
    void testDetectSyndicatedHeadline() {
        Instant now = Instant.now();
        String url = "https://timesofindia.indiatimes.com/india/modi-inaugurates-highway/123.cms";
        String newTitle = "PM Narendra Modi inaugurates Delhi Mumbai Expressway section";

        ProcessedArticleEntity existing = new ProcessedArticleEntity();
        existing.setId(UUID.randomUUID());
        existing.setCanonicalUrl("https://indianexpress.com/article/modi-expressway/999.html");
        existing.setTitle("PM Narendra Modi inaugurates Delhi Mumbai Expressway project");
        existing.setSyndicationClusterId("syn-expressway-cluster");
        existing.setSyndicatedSourceCount(1);

        when(processedRepository.findByCanonicalUrl(url)).thenReturn(Collections.emptyList());
        when(processedRepository.findRecentCandidatesForSyndication(any(Instant.class)))
                .thenReturn(List.of(existing));

        DuplicateAnalysisDto result = stage.analyze(url, newTitle, now);

        assertThat(result.isExactDuplicate()).isFalse();
        assertThat(result.isSyndicated()).isTrue();
        assertThat(result.syndicationClusterId()).isEqualTo("syn-expressway-cluster");
        assertThat(result.similarity()).isGreaterThanOrEqualTo(0.75);
        assertThat(result.syndicatedCount()).isGreaterThanOrEqualTo(2);
    }

    @Test
    @DisplayName("Should treat distinct headlines as unique non-syndicated articles")
    void testUniqueNonSyndicatedArticle() {
        Instant now = Instant.now();
        String url = "https://www.thehindu.com/sci-tech/space/isro-mission/123.ece";
        String title = "ISRO prepares for solar observation mission launch";

        when(processedRepository.findByCanonicalUrl(url)).thenReturn(Collections.emptyList());
        when(processedRepository.findRecentCandidatesForSyndication(any(Instant.class)))
                .thenReturn(Collections.emptyList());

        DuplicateAnalysisDto result = stage.analyze(url, title, now);

        assertThat(result.isExactDuplicate()).isFalse();
        assertThat(result.isSyndicated()).isFalse();
        assertThat(result.syndicationClusterId()).isNull();
        assertThat(result.syndicatedCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("Reuses single preloaded batch syndication context without scanning per article")
    void testBatchContextReusesLightweightProjectionAcrossArticles() {
        Instant now = Instant.now();
        UUID existingId = UUID.randomUUID();

        ProcessedArticleRepository.SyndicationCandidateView view = new ProcessedArticleRepository.SyndicationCandidateView() {
            @Override public UUID getId() { return existingId; }
            @Override public String getTitle() { return "RBI holds benchmark repo rate steady amid inflation monitoring"; }
            @Override public String getSyndicationClusterId() { return null; }
            @Override public int getSyndicatedSourceCount() { return 1; }
        };

        when(processedRepository.findRecentSyndicationCandidates(any(Instant.class), any()))
                .thenReturn(List.of(view));
        when(processedRepository.findByCanonicalUrl(anyString())).thenReturn(Collections.emptyList());

        DuplicateSyndicationStage.SyndicationBatchContext ctx = stage.loadBatchContext(now);
        DuplicateAnalysisDto first = stage.analyze(
                "https://indianexpress.com/article/rbi-repo-rate-steady/1.html",
                "RBI holds benchmark repo rate steady amid inflation watch",
                now,
                ctx
        );
        DuplicateAnalysisDto second = stage.analyze(
                "https://thehindu.com/business/rbi-repo-rate-steady/2.ece",
                "RBI holds benchmark repo rate steady amid inflation concerns",
                now,
                ctx
        );

        assertThat(first.isSyndicated()).isTrue();
        assertThat(second.isSyndicated()).isTrue();
        assertThat(second.syndicationClusterId()).isEqualTo(first.syndicationClusterId());
        verify(processedRepository, times(1)).findRecentSyndicationCandidates(any(Instant.class), any());
        verify(processedRepository, never()).findRecentCandidatesForSyndication(any(Instant.class));
        verify(processedRepository, times(2)).updateSyndicationRoot(eq(existingId), anyString(), anyInt(), any(Instant.class));
    }
}

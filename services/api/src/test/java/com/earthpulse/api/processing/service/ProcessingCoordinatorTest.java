package com.earthpulse.api.processing.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.ProcessingRunMetricsDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.entity.ProcessingRunEntity;
import com.earthpulse.api.processing.stage.DuplicateSyndicationStage;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ProcessingCoordinatorTest {

    private ProcessingProperties properties;
    private ProcessingLeaseService leaseService;
    private ProcessingMetricsService metricsService;
    private NewsProcessingPipeline pipeline;
    private PublisherRepository publisherRepository;
    private CollectedArticleRepository collectedRepository;
    private ProcessingCoordinator coordinator;

    @BeforeEach
    void setUp() {
        properties = new ProcessingProperties();
        properties.setBatchSize(10);
        properties.setMaxExecutionDurationSeconds(60);

        leaseService = mock(ProcessingLeaseService.class);
        metricsService = mock(ProcessingMetricsService.class);
        pipeline = mock(NewsProcessingPipeline.class);
        publisherRepository = mock(PublisherRepository.class);
        collectedRepository = mock(CollectedArticleRepository.class);

        coordinator = new ProcessingCoordinator(
                properties,
                leaseService,
                metricsService,
                pipeline,
                publisherRepository,
                collectedRepository
        );
    }

    @Test
    @DisplayName("Should return null when no articles are due")
    void testNoArticlesDue() {
        when(leaseService.claimDueArticles(anyString(), anyInt())).thenReturn(Collections.emptyList());

        ProcessingRunMetricsDto result = coordinator.runProcessingBatch(10, 60);

        assertThat(result).isNull();
        verify(metricsService, never()).startRun(anyString(), anyInt());
    }

    @Test
    @DisplayName("Should process batch successfully and complete run")
    void testProcessBatchSuccessfully() {
        UUID articleId = UUID.randomUUID();
        CollectedArticleEntity raw = new CollectedArticleEntity();
        raw.setId(articleId);
        raw.setTitle("Test Article");

        ProcessingRunEntity runEntity = new ProcessingRunEntity("worker-1");
        ProcessedArticleEntity processedEntity = new ProcessedArticleEntity();
        processedEntity.setProcessingStatus("PROCESSED");

        when(leaseService.claimDueArticles(anyString(), eq(10))).thenReturn(List.of(raw));
        when(metricsService.startRun(anyString(), eq(1))).thenReturn(runEntity);
        when(pipeline.processArticle(eq(raw), any())).thenReturn(processedEntity);
        when(metricsService.completeRun(any(), eq("COMPLETED"), eq(1), eq(0), eq(0), eq(0), any()))
                .thenReturn(runEntity);

        ProcessingRunMetricsDto result = coordinator.runProcessingBatch(10, 60);

        verify(pipeline).processArticle(eq(raw), any());
        verify(metricsService).completeRun(any(), eq("COMPLETED"), eq(1), eq(0), eq(0), eq(0), any());
        verify(metricsService).printConsoleSummary(runEntity);
    }

    @Test
    @DisplayName("Should isolate single article failure and complete batch with PARTIAL_SUCCESS")
    void testIsolateArticleFailure() {
        CollectedArticleEntity badArticle = new CollectedArticleEntity();
        badArticle.setId(UUID.randomUUID());
        badArticle.setTitle("Corrupt Article");

        CollectedArticleEntity goodArticle = new CollectedArticleEntity();
        goodArticle.setId(UUID.randomUUID());
        goodArticle.setTitle("Good Article");

        ProcessingRunEntity runEntity = new ProcessingRunEntity("worker-1");
        ProcessedArticleEntity processedGood = new ProcessedArticleEntity();
        processedGood.setProcessingStatus("PROCESSED");

        when(leaseService.claimDueArticles(anyString(), eq(10))).thenReturn(List.of(badArticle, goodArticle));
        when(metricsService.startRun(anyString(), eq(2))).thenReturn(runEntity);
        when(pipeline.processArticle(eq(badArticle), any())).thenThrow(new RuntimeException("Parsing failure"));
        when(pipeline.processArticle(eq(goodArticle), any())).thenReturn(processedGood);
        when(metricsService.completeRun(any(), eq("PARTIAL_SUCCESS"), eq(1), eq(1), eq(0), eq(0), anyString()))
                .thenReturn(runEntity);

        coordinator.runProcessingBatch(10, 60);

        verify(collectedRepository).save(badArticle);
        assertThat(badArticle.getProcessingStatus()).isEqualTo("FAILED");
        verify(pipeline).processArticle(eq(goodArticle), any());
        verify(metricsService).completeRun(any(), eq("PARTIAL_SUCCESS"), eq(1), eq(1), eq(0), eq(0), anyString());
    }

    @Test
    @DisplayName("Should reuse loaded batch syndication context when available")
    void testBatchSyndicationContextReuse() {
        CollectedArticleEntity raw = new CollectedArticleEntity();
        raw.setId(UUID.randomUUID());
        raw.setTitle("Batch Headline");

        DuplicateSyndicationStage.SyndicationBatchContext batchCtx =
                DuplicateSyndicationStage.SyndicationBatchContext.empty();
        ProcessingRunEntity runEntity = new ProcessingRunEntity("worker-1");
        ProcessedArticleEntity processed = new ProcessedArticleEntity();
        processed.setProcessingStatus("PROCESSED");

        when(leaseService.claimDueArticles(anyString(), eq(10))).thenReturn(List.of(raw));
        when(metricsService.startRun(anyString(), eq(1))).thenReturn(runEntity);
        when(pipeline.loadSyndicationBatchContext(any())).thenReturn(batchCtx);
        when(pipeline.processArticle(eq(raw), any(), eq(batchCtx))).thenReturn(processed);
        when(metricsService.completeRun(any(), eq("COMPLETED"), eq(1), eq(0), eq(0), eq(0), any()))
                .thenReturn(runEntity);

        coordinator.runProcessingBatch(10, 60);

        verify(pipeline).loadSyndicationBatchContext(any());
        verify(pipeline).processArticle(eq(raw), any(), eq(batchCtx));
        verify(pipeline, never()).processArticle(eq(raw), any());
    }

    @Test
    @DisplayName("Should bulk release remaining leases when batch hits time cutoff")
    void testBulkReleaseLeasesOnTimeCutoff() {
        CollectedArticleEntity a1 = new CollectedArticleEntity();
        a1.setId(UUID.randomUUID());
        CollectedArticleEntity a2 = new CollectedArticleEntity();
        a2.setId(UUID.randomUUID());

        ProcessingRunEntity runEntity = new ProcessingRunEntity("worker-1");
        when(leaseService.claimDueArticles(anyString(), eq(10))).thenReturn(List.of(a1, a2));
        when(metricsService.startRun(anyString(), eq(2))).thenReturn(runEntity);
        // Simulate immediate time budget expiration
        when(pipeline.processArticle(eq(a1), any())).thenAnswer(inv -> {
            Thread.sleep(5);
            ProcessedArticleEntity p = new ProcessedArticleEntity();
            p.setProcessingStatus("PROCESSED");
            return p;
        });
        when(metricsService.completeRun(any(), anyString(), anyInt(), anyInt(), anyInt(), anyInt(), any()))
                .thenReturn(runEntity);

        // -1 uses properties default (60s), so create coordinator with properties.maxExecutionDurationSeconds = 0
        properties.setMaxExecutionDurationSeconds(0);
        coordinator.runProcessingBatch(10, 0);

        verify(leaseService).releaseLeases(eq(List.of(a1.getId(), a2.getId())), eq(coordinator.getWorkerId()));
        verify(leaseService, never()).releaseLease(any(), anyString());
    }
}

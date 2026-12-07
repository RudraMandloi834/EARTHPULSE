package com.earthpulse.api.processing.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.ProcessingRunMetricsDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.entity.ProcessingRunEntity;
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
}

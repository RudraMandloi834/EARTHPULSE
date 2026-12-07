package com.earthpulse.api.collection;

import com.earthpulse.api.collection.dto.FetchResult;
import com.earthpulse.api.collection.entity.CollectionRunEntity;
import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.model.CollectionRunStatus;
import com.earthpulse.api.collection.service.*;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.service.ProcessingCoordinator;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.PublisherType;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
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

class CollectionCoordinatorTest {

    private CollectionProperties properties;
    private CollectionLeaseService leaseService;
    private PublisherSourceFetcher sourceFetcher;
    private CollectionResultProcessor resultProcessor;
    private CollectionScheduler scheduler;
    private CollectionMetricsService metricsService;
    private PublisherSourceRepository sourceRepository;
    private PublisherRepository publisherRepository;
    private CollectionCoordinator coordinator;

    @BeforeEach
    void setUp() {
        properties = new CollectionProperties();
        properties.setGlobalConcurrency(2);
        properties.setPerDomainConcurrency(1);

        leaseService = mock(CollectionLeaseService.class);
        sourceFetcher = mock(PublisherSourceFetcher.class);
        resultProcessor = mock(CollectionResultProcessor.class);
        scheduler = mock(CollectionScheduler.class);
        metricsService = mock(CollectionMetricsService.class);
        sourceRepository = mock(PublisherSourceRepository.class);
        publisherRepository = mock(PublisherRepository.class);

        coordinator = new CollectionCoordinator(
                properties,
                leaseService,
                sourceFetcher,
                resultProcessor,
                scheduler,
                metricsService,
                sourceRepository,
                publisherRepository
        );
    }

    @Test
    @DisplayName("Should cleanly complete when no sources are due for collection")
    void testCleanExitWhenNoSourcesDue() {
        when(leaseService.countDueSources()).thenReturn(0L);
        CollectionRunEntity runEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        runEntity.setId(UUID.randomUUID());
        when(metricsService.startRun(eq(CollectionExecutionMode.SCHEDULED), anyString(), eq(0))).thenReturn(runEntity);
        when(leaseService.claimDueSources(anyString(), anyInt())).thenReturn(Collections.emptyList());

        CollectionRunEntity completedEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        completedEntity.setId(runEntity.getId());
        completedEntity.complete(CollectionRunStatus.COMPLETED);
        when(metricsService.completeRun(eq(runEntity.getId()), eq(CollectionRunStatus.COMPLETED), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyString()))
                .thenReturn(completedEntity);

        CollectionRunEntity result = coordinator.runScheduledBatch(10, 60);

        assertThat(result.getStatus()).isEqualTo(CollectionRunStatus.COMPLETED);
        verify(leaseService, never()).releaseLease(any(), any());
    }

    @Test
    @DisplayName("Should claim, fetch, process and update sources in batch")
    void testExecuteBatchSuccessfully() {
        UUID publisherId = UUID.randomUUID();
        PublisherEntity publisher = new PublisherEntity("BBC", "bbc.co.uk", PublisherType.BROADCASTER);
        publisher.setId(publisherId);

        PublisherSourceEntity source = new PublisherSourceEntity(publisherId, "https://feeds.bbci.co.uk/news/rss.xml", AccessMethod.RSS);
        source.setId(UUID.randomUUID());

        when(leaseService.countDueSources()).thenReturn(1L);
        CollectionRunEntity runEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        runEntity.setId(UUID.randomUUID());
        when(metricsService.startRun(eq(CollectionExecutionMode.SCHEDULED), anyString(), eq(1))).thenReturn(runEntity);

        when(leaseService.claimDueSources(anyString(), eq(10))).thenReturn(List.of(source));
        when(sourceFetcher.fetchSource(source)).thenReturn(FetchResult.success(200, "etag", "lastMod", List.of(), 120));
        when(publisherRepository.findById(publisherId)).thenReturn(Optional.of(publisher));
        when(resultProcessor.processAndPersist(any(), any(), any()))
                .thenReturn(new CollectionResultProcessor.ProcessingResult(5, 5, 0, Collections.emptyList()));

        CollectionRunEntity completedEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        completedEntity.setId(runEntity.getId());
        completedEntity.complete(CollectionRunStatus.COMPLETED);
        when(metricsService.completeRun(any(), eq(CollectionRunStatus.COMPLETED), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), any()))
                .thenReturn(completedEntity);

        CollectionRunEntity result = coordinator.runScheduledBatch(10, 60);

        assertThat(result.getStatus()).isEqualTo(CollectionRunStatus.COMPLETED);
        verify(sourceFetcher).fetchSource(source);
        verify(scheduler).updateSchedulingAfterFetch(eq(source), any(), eq(5));
        verify(sourceRepository).save(source);
    }

    @Test
    @DisplayName("Should isolate one failing publisher and continue collecting healthy sources in the same batch")
    void testFailedPublisherIsolation() {
        UUID publisherId = UUID.randomUUID();
        PublisherEntity publisher = new PublisherEntity("BBC", "bbc.co.uk", PublisherType.BROADCASTER);
        publisher.setId(publisherId);

        PublisherSourceEntity healthy = new PublisherSourceEntity(publisherId, "https://feeds.bbci.co.uk/news/rss.xml", AccessMethod.RSS);
        healthy.setId(UUID.randomUUID());
        PublisherSourceEntity failing = new PublisherSourceEntity(publisherId, "https://feeds.example.com/broken.xml", AccessMethod.RSS);
        failing.setId(UUID.randomUUID());

        when(leaseService.countDueSources()).thenReturn(2L);
        CollectionRunEntity runEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        runEntity.setId(UUID.randomUUID());
        when(metricsService.startRun(eq(CollectionExecutionMode.SCHEDULED), anyString(), eq(2))).thenReturn(runEntity);
        when(leaseService.claimDueSources(anyString(), eq(10))).thenReturn(List.of(healthy, failing));

        when(sourceFetcher.fetchSource(healthy)).thenReturn(FetchResult.success(200, "etag", "lastMod", List.of(), 80));
        when(sourceFetcher.fetchSource(failing)).thenThrow(new RuntimeException("upstream reset"));
        when(publisherRepository.findById(publisherId)).thenReturn(Optional.of(publisher));
        when(resultProcessor.processAndPersist(any(), any(), any()))
                .thenReturn(new CollectionResultProcessor.ProcessingResult(3, 3, 0, Collections.emptyList()));

        CollectionRunEntity completedEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        completedEntity.setId(runEntity.getId());
        completedEntity.complete(CollectionRunStatus.COMPLETED);
        when(metricsService.completeRun(any(), eq(CollectionRunStatus.COMPLETED), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), any()))
                .thenReturn(completedEntity);

        CollectionRunEntity result = coordinator.runScheduledBatch(10, 60);

        assertThat(result.getStatus()).isEqualTo(CollectionRunStatus.COMPLETED);
        verify(resultProcessor).processAndPersist(any(), eq(healthy), any());
        verify(resultProcessor, never()).processAndPersist(any(), eq(failing), any());
        verify(scheduler).updateSchedulingAfterFetch(eq(healthy), any(), eq(3));
        verify(scheduler, never()).updateSchedulingAfterFetch(eq(failing), any(), anyInt());
        verify(sourceRepository).save(healthy);
        verify(sourceRepository, never()).save(failing);
        verify(leaseService).releaseLease(eq(failing.getId()), anyString());
        verify(metricsService).completeRun(
                eq(runEntity.getId()), eq(CollectionRunStatus.COMPLETED),
                eq(1), eq(1), eq(0), eq(1),
                eq(3), eq(3), eq(0), any()
        );
    }

    @Test
    @DisplayName("Continuous tick skips creating empty collection_runs when no sources are due")
    void testContinuousTickSkipsWhenNothingDue() {
        when(leaseService.countDueSources()).thenReturn(0L);

        boolean ran = coordinator.runContinuousTick();

        assertThat(ran).isFalse();
        verify(metricsService, never()).startRun(any(), anyString(), anyInt());
        verify(leaseService, never()).claimDueSources(anyString(), anyInt());
    }

    @Test
    @DisplayName("Continuous tick collects due sources and automatically drains processing when accepted > 0")
    void testContinuousTickCollectsAndDrainsProcessing() {
        ProcessingCoordinator procCoordinator = mock(ProcessingCoordinator.class);
        ProcessingProperties procProps = new ProcessingProperties();
        procProps.setBatchSize(50);
        procProps.setMaxExecutionDurationSeconds(180);
        properties.setRunProcessingAfterCollection(true);

        CollectionCoordinator autoCoordinator = new CollectionCoordinator(
                properties, leaseService, sourceFetcher, resultProcessor, scheduler,
                metricsService, sourceRepository, publisherRepository, procCoordinator, procProps
        );

        UUID publisherId = UUID.randomUUID();
        PublisherEntity publisher = new PublisherEntity("BBC", "bbc.co.uk", PublisherType.BROADCASTER);
        publisher.setId(publisherId);
        PublisherSourceEntity source = new PublisherSourceEntity(publisherId, "https://feeds.bbci.co.uk/news/rss.xml", AccessMethod.RSS);
        source.setId(UUID.randomUUID());

        when(leaseService.countDueSources()).thenReturn(1L);
        CollectionRunEntity runEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        runEntity.setId(UUID.randomUUID());
        when(metricsService.startRun(eq(CollectionExecutionMode.SCHEDULED), anyString(), eq(1))).thenReturn(runEntity);
        when(leaseService.claimDueSources(anyString(), anyInt())).thenReturn(List.of(source));
        when(sourceFetcher.fetchSource(source)).thenReturn(FetchResult.success(200, "etag", "lastMod", List.of(), 90));
        when(publisherRepository.findById(publisherId)).thenReturn(Optional.of(publisher));
        when(resultProcessor.processAndPersist(any(), any(), any()))
                .thenReturn(new CollectionResultProcessor.ProcessingResult(4, 4, 0, Collections.emptyList()));

        CollectionRunEntity completedEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        completedEntity.setId(runEntity.getId());
        completedEntity.setArticlesAccepted(4);
        completedEntity.complete(CollectionRunStatus.COMPLETED);
        when(metricsService.completeRun(any(), eq(CollectionRunStatus.COMPLETED), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), anyInt(), any()))
                .thenReturn(completedEntity);

        boolean ran = autoCoordinator.runContinuousTick();

        assertThat(ran).isTrue();
        verify(procCoordinator).drainAllDueBatches(50, 180, 10);
    }

    @Test
    @DisplayName("Should mark collection run FAILED when all attempted sources fail without any success or 304")
    void testAllFailedRunMarkedFailed() {
        UUID publisherId = UUID.randomUUID();
        PublisherSourceEntity source = new PublisherSourceEntity(publisherId, "https://feeds.bbci.co.uk/news/rss.xml", AccessMethod.RSS);
        source.setId(UUID.randomUUID());

        when(leaseService.countDueSources()).thenReturn(1L);
        CollectionRunEntity runEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        runEntity.setId(UUID.randomUUID());
        when(metricsService.startRun(eq(CollectionExecutionMode.SCHEDULED), anyString(), eq(1))).thenReturn(runEntity);
        when(leaseService.claimDueSources(anyString(), anyInt())).thenReturn(List.of(source));
        when(sourceFetcher.fetchSource(source))
                .thenReturn(FetchResult.failure(FetchResult.FetchStatus.NETWORK_ERROR, null, 25, "Transient DNS resolution error"));

        CollectionRunEntity failedEntity = new CollectionRunEntity(CollectionExecutionMode.SCHEDULED, "worker-1");
        failedEntity.setId(runEntity.getId());
        failedEntity.complete(CollectionRunStatus.FAILED);
        when(metricsService.completeRun(any(), eq(CollectionRunStatus.FAILED), eq(1), eq(0), eq(0), eq(1), eq(0), eq(0), eq(0), any()))
                .thenReturn(failedEntity);

        CollectionRunEntity result = coordinator.runScheduledBatch(10, 60);

        assertThat(result.getStatus()).isEqualTo(CollectionRunStatus.FAILED);
        verify(metricsService).completeRun(any(), eq(CollectionRunStatus.FAILED), eq(1), eq(0), eq(0), eq(1), eq(0), eq(0), eq(0), any());
    }
}

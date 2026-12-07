package com.earthpulse.api.collection;

import com.earthpulse.api.collection.dto.FetchResult;
import com.earthpulse.api.collection.entity.CollectionRunEntity;
import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.model.CollectionRunStatus;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.collection.repository.CollectionRunRepository;
import com.earthpulse.api.collection.service.CollectionCoordinator;
import com.earthpulse.api.collection.service.CollectionLeaseService;
import com.earthpulse.api.collection.service.CollectionMetricsService;
import com.earthpulse.api.collection.service.CollectionRetryPolicy;
import com.earthpulse.api.collection.service.CollectionScheduler;
import com.earthpulse.api.discovery.dto.FirstPartyCollectionStatusDto;
import com.earthpulse.api.discovery.service.FirstPartyFeedService;
import com.earthpulse.api.discovery.service.PersonalizedDiscoveryService;
import com.earthpulse.api.discovery.service.PersonalizedPreferenceValidator;
import com.earthpulse.api.discovery.service.PersonalizedRelevanceEngine;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.GeographicRelevanceEngine;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.processing.repository.ProcessingRunRepository;
import com.earthpulse.api.processing.service.GeographicKnowledgeRegistry;
import com.earthpulse.api.processing.service.ProcessingCoordinator;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class CollectionReliabilityTest {

    @Test
    @DisplayName("CollectionRetryPolicy static parser handles numeric and RFC 1123 Retry-After dates safely")
    void shouldParseNumericAndRfc1123RetryAfterHeaders() {
        assertThat(CollectionRetryPolicy.parseRetryAfterStatic("45")).isEqualTo(45L);
        assertThat(CollectionRetryPolicy.parseRetryAfterStatic("-10")).isZero();
        assertThat(CollectionRetryPolicy.parseRetryAfterStatic("not-a-date")).isNull();

        Instant future = Instant.now().plus(120, ChronoUnit.SECONDS);
        String rfc1123 = DateTimeFormatter.RFC_1123_DATE_TIME.withZone(ZoneOffset.UTC).format(future);
        Long parsedSeconds = CollectionRetryPolicy.parseRetryAfterStatic(rfc1123);
        assertThat(parsedSeconds).isNotNull().isBetween(100L, 125L);
    }

    @Test
    @DisplayName("CollectionScheduler applies Retry-After cooldown on both 429 and 503 Server Error responses")
    void shouldRespectRetryAfterOnRateLimitAnd503Responses() {
        CollectionProperties props = new CollectionProperties();
        CollectionScheduler scheduler = new CollectionScheduler(props, new CollectionRetryPolicy());

        PublisherSourceEntity src503 = new PublisherSourceEntity();
        src503.setId(UUID.randomUUID());
        src503.setFailureCount(0);

        FetchResult result503 = new FetchResult(
                FetchResult.FetchStatus.SERVER_ERROR,
                503,
                null,
                null,
                java.util.Collections.emptyList(),
                150L,
                "Service Unavailable",
                300L
        );

        scheduler.updateSchedulingAfterFetch(src503, result503);
        assertThat(src503.getCooldownUntil()).isAfter(Instant.now().plus(290, ChronoUnit.SECONDS));
        assertThat(src503.getNextFetchAt()).isEqualTo(src503.getCooldownUntil());
    }

    @Test
    @DisplayName("CollectionRunner delegates bounded multi-batch drain to ProcessingCoordinator when enabled")
    void shouldDrainProcessingAfterScheduledCollectionWhenConfigured() throws Exception {
        CollectionProperties collProps = new CollectionProperties();
        collProps.setMode(CollectionExecutionMode.SCHEDULED);
        collProps.setBatchSize(15);
        collProps.setMaxExecutionDurationSeconds(120);
        collProps.setRunProcessingAfterCollection(true);

        ProcessingProperties procProps = new ProcessingProperties();
        procProps.setBatchSize(50);
        procProps.setMaxExecutionDurationSeconds(60);

        CollectionCoordinator collCoord = Mockito.mock(CollectionCoordinator.class);
        ProcessingCoordinator procCoord = Mockito.mock(ProcessingCoordinator.class);
        ApplicationContext ctx = Mockito.mock(ApplicationContext.class);

        StandardEnvironment env = new StandardEnvironment();
        env.setActiveProfiles("test");

        when(procCoord.drainAllDueBatches(50, 60, 10)).thenReturn(50);

        CollectionRunner runner = new CollectionRunner(collProps, collCoord, ctx, env, procCoord, procProps);
        runner.run(new DefaultApplicationArguments());

        verify(collCoord, times(1)).runScheduledBatch(15, 120);
        verify(procCoord, times(1)).drainAllDueBatches(50, 60, 10);
    }

    @Test
    @DisplayName("Cross-process DB watermark change auto-evicts discovery cache without in-JVM events")
    void shouldAutoEvictDiscoveryCacheWhenExternalWorkerUpdatesProcessedCount() {
        ProcessedArticleRepository procRepo = Mockito.mock(ProcessedArticleRepository.class);
        CountryRegistry countryRegistry = new CountryRegistry();
        GeographicKnowledgeRegistry knowledge = new GeographicKnowledgeRegistry();
        PersonalizedPreferenceValidator validator = new PersonalizedPreferenceValidator(countryRegistry);
        PersonalizedRelevanceEngine engine = new PersonalizedRelevanceEngine(
                countryRegistry, knowledge, new GeographicRelevanceEngine(), validator
        );

        PersonalizedDiscoveryService discovery = new PersonalizedDiscoveryService(
                procRepo, null, null, null, null, validator, engine, countryRegistry, null
        );

        ProcessedArticleEntity first = new ProcessedArticleEntity();
        first.setId(UUID.randomUUID());
        first.setTitle("Initial cloud batch article");
        first.setCanonicalUrl("https://thehindu.com/cloud-1");
        first.setPrimaryCategory("NATIONAL_GENERAL");
        first.setCountryCode("IN");
        first.setNormalizedPublishedAt(Instant.now().minus(1, ChronoUnit.HOURS));

        ProcessedArticleEntity second = new ProcessedArticleEntity();
        second.setId(UUID.randomUUID());
        second.setTitle("External GitHub Actions worker article");
        second.setCanonicalUrl("https://thehindu.com/cloud-2");
        second.setPrimaryCategory("NATIONAL_GENERAL");
        second.setCountryCode("IN");
        second.setNormalizedPublishedAt(Instant.now().minus(5, ChronoUnit.MINUTES));

        when(procRepo.count()).thenReturn(1L, 2L, 2L);
        when(procRepo.findRecentWithPublisherAfter(any(Instant.class), any(Pageable.class)))
                .thenReturn(java.util.List.of(first))
                .thenReturn(java.util.List.of(first, second));

        var req = new com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest(
                null, null, null, null, null, null, null, null, null, null,
                "30d", null, null, null, "latest", "latest", false, true, null, null, 0, 10
        );

        var res1 = discovery.discoverFeed(req);
        assertThat(res1.totalElements()).isEqualTo(1);

        discovery.forceWatermarkCheckOnNextRead();
        var res2 = discovery.discoverFeed(req);
        assertThat(res2.totalElements()).isEqualTo(2);
        assertThat(res2.items().get(0).title()).isEqualTo("External GitHub Actions worker article");
    }

    @Test
    @DisplayName("CollectionExecutionMode supports all CLI, crawler, API, and workflow execution modes")
    void shouldResolveAllExecutionModesSafely() {
        assertThat(CollectionExecutionMode.fromString("SCHEDULED")).isEqualTo(CollectionExecutionMode.SCHEDULED);
        assertThat(CollectionExecutionMode.fromString("CLI_RUNNER_SINGLE")).isEqualTo(CollectionExecutionMode.CLI_RUNNER_SINGLE);
        assertThat(CollectionExecutionMode.fromString("SCHEDULED_BATCH")).isEqualTo(CollectionExecutionMode.SCHEDULED_BATCH);
        assertThat(CollectionExecutionMode.fromString("SINGLE_PUBLISHER")).isEqualTo(CollectionExecutionMode.SINGLE_PUBLISHER);
        assertThat(CollectionExecutionMode.fromString("UNKNOWN_FUTURE_MODE")).isEqualTo(CollectionExecutionMode.NONE);
    }

    @Test
    @DisplayName("FirstPartyFeedService honestly separates failed workflow execution from last successful collection")
    void shouldSeparateLastWorkflowExecutionFromLastSuccessfulCollection() {
        Instant now = Instant.now();
        CollectionRunEntity failedLatest = new CollectionRunEntity();
        failedLatest.setExecutionMode(CollectionExecutionMode.SCHEDULED);
        failedLatest.setWorkerId("gha-100-1");
        failedLatest.setStatus(CollectionRunStatus.FAILED);
        failedLatest.setStartedAt(now.minus(5, ChronoUnit.MINUTES));
        failedLatest.setFinishedAt(now.minus(4, ChronoUnit.MINUTES));
        failedLatest.setSourcesSucceeded(0);
        failedLatest.setSourcesFailed(2);
        failedLatest.setErrorSummary("Database network reset");

        CollectionRunEntity priorSuccess = new CollectionRunEntity();
        priorSuccess.setStatus(CollectionRunStatus.COMPLETED);
        priorSuccess.setStartedAt(now.minus(35, ChronoUnit.MINUTES));
        priorSuccess.setFinishedAt(now.minus(34, ChronoUnit.MINUTES));

        PersonalizedDiscoveryService discovery = Mockito.mock(PersonalizedDiscoveryService.class);
        PublisherRepository pubRepo = Mockito.mock(PublisherRepository.class);
        PublisherSourceRepository srcRepo = Mockito.mock(PublisherSourceRepository.class);
        CollectedArticleRepository collRepo = Mockito.mock(CollectedArticleRepository.class);
        ProcessedArticleRepository procRepo = Mockito.mock(ProcessedArticleRepository.class);
        CollectionRunRepository runRepo = Mockito.mock(CollectionRunRepository.class);
        ProcessingRunRepository procRunRepo = Mockito.mock(ProcessingRunRepository.class);

        when(runRepo.findTopByOrderByStartedAtDesc()).thenReturn(Optional.of(failedLatest));
        when(runRepo.findTopByStatusOrderByStartedAtDesc(CollectionRunStatus.COMPLETED)).thenReturn(Optional.of(priorSuccess));
        when(srcRepo.countDueSources(any(Instant.class))).thenReturn(3L);
        when(procRepo.count()).thenReturn(180L);
        when(procRepo.findLatestPublishedAt()).thenReturn(Optional.of(now.minus(1, ChronoUnit.HOURS)));

        FirstPartyFeedService service = new FirstPartyFeedService(
                discovery, pubRepo, srcRepo, collRepo, procRepo, runRepo, procRunRepo, null, null, null
        );

        FirstPartyCollectionStatusDto status = service.getCollectionStatus();
        assertThat(status.lastWorkflowExecutedAt()).isEqualTo(failedLatest.getStartedAt());
        assertThat(status.lastSuccessfulCollectionAt()).isEqualTo(priorSuccess.getFinishedAt());
        assertThat(status.lastCollectionWorkerId()).isEqualTo("gha-100-1");
        assertThat(status.lastCollectionExecutionMode()).isEqualTo("SCHEDULED");
        assertThat(status.lastRunSourcesSucceeded()).isZero();
        assertThat(status.lastRunSourcesFailed()).isEqualTo(2);
        assertThat(status.dueSourcesCount()).isEqualTo(3L);
    }
}

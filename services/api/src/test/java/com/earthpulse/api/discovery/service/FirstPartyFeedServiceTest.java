package com.earthpulse.api.discovery.service;

import com.earthpulse.api.collection.entity.CollectedArticleEntity;
import com.earthpulse.api.collection.entity.CollectionRunEntity;
import com.earthpulse.api.collection.model.CollectionRunStatus;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.collection.repository.CollectionRunRepository;
import com.earthpulse.api.discovery.dto.FirstPartyCollectionStatusDto;
import com.earthpulse.api.discovery.dto.FirstPartyFeedResponse;
import com.earthpulse.api.discovery.dto.PersonalizedArticleDto;
import com.earthpulse.api.discovery.dto.PersonalizedDiscoveryRequest;
import com.earthpulse.api.intelligence.dto.ClusterLocationDto;
import com.earthpulse.api.intelligence.dto.ClusterSummaryDto;
import com.earthpulse.api.intelligence.model.ConfidenceLevel;
import com.earthpulse.api.intelligence.model.EvolutionState;
import com.earthpulse.api.intelligence.repository.EventCorroborationSnapshotRepository;
import com.earthpulse.api.intelligence.service.EventIntelligenceService;
import com.earthpulse.api.news.service.CountryRegistry;
import com.earthpulse.api.news.service.GeographicRelevanceEngine;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.model.ArticlesProcessedEvent;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.processing.repository.ProcessingRunRepository;
import com.earthpulse.api.processing.service.GeographicKnowledgeRegistry;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.entity.PublisherSourceEntity;
import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.HealthStatus;
import com.earthpulse.api.publisher.model.PolicyEligibility;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.earthpulse.api.publisher.repository.PublisherSourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class FirstPartyFeedServiceTest {

    private ProcessedArticleRepository processedArticleRepository;
    private PublisherRepository publisherRepository;
    private PublisherSourceRepository sourceRepository;
    private CollectedArticleRepository collectedRepository;
    private CollectionRunRepository collectionRunRepository;
    private ProcessingRunRepository processingRunRepository;
    private EventIntelligenceService eventIntelligenceService;
    private EventCorroborationSnapshotRepository snapshotRepository;

    private PersonalizedDiscoveryService discoveryService;
    private FirstPartyFeedService feedService;

    @BeforeEach
    void setUp() {
        processedArticleRepository = Mockito.mock(ProcessedArticleRepository.class);
        publisherRepository = Mockito.mock(PublisherRepository.class);
        sourceRepository = Mockito.mock(PublisherSourceRepository.class);
        collectedRepository = Mockito.mock(CollectedArticleRepository.class);
        collectionRunRepository = Mockito.mock(CollectionRunRepository.class);
        processingRunRepository = Mockito.mock(ProcessingRunRepository.class);
        eventIntelligenceService = Mockito.mock(EventIntelligenceService.class);
        snapshotRepository = Mockito.mock(EventCorroborationSnapshotRepository.class);

        when(snapshotRepository.findAllByOrderByCalculatedAtDesc(any(Pageable.class)))
                .thenReturn(Page.empty());

        CountryRegistry countryRegistry = new CountryRegistry();
        GeographicKnowledgeRegistry knowledgeRegistry = new GeographicKnowledgeRegistry();
        PersonalizedPreferenceValidator validator = new PersonalizedPreferenceValidator(countryRegistry);
        PersonalizedRelevanceEngine engine = new PersonalizedRelevanceEngine(
                countryRegistry, knowledgeRegistry, new GeographicRelevanceEngine(), validator
        );

        // Explicitly pass null for legacy NewsService and NewsCacheService (zero GDELT dependency)
        discoveryService = new PersonalizedDiscoveryService(
                processedArticleRepository,
                null,
                null,
                eventIntelligenceService,
                snapshotRepository,
                null,
                null,
                validator,
                engine,
                countryRegistry,
                null
        );

        feedService = new FirstPartyFeedService(
                discoveryService,
                publisherRepository,
                sourceRepository,
                collectedRepository,
                processedArticleRepository,
                collectionRunRepository,
                processingRunRepository,
                null,
                null,
                null
        );
    }

    private PersonalizedDiscoveryRequest request(
            String mode, String timeRange, String sortBy, boolean personalized,
            String country, String topic
    ) {
        return new PersonalizedDiscoveryRequest(
                null, null, null, null, null,
                country, null, null, topic, null, timeRange,
                null, null, null, sortBy, mode,
                personalized, true, null, null, 0, 20
        );
    }

    private ProcessedArticleEntity article(
            String title,
            String url,
            String publisherDomain,
            String publisherName,
            String sourceName,
            AccessMethod accessMethod,
            String category,
            String countryCode,
            String state,
            String city,
            Instant publishedAt,
            Instant collectedAt
    ) {
        UUID pubId = UUID.randomUUID();
        UUID srcId = UUID.randomUUID();

        PublisherEntity pub = new PublisherEntity();
        pub.setId(pubId);
        pub.setName(publisherName);
        pub.setCanonicalDomain(publisherDomain);
        pub.setTrustScore(84.0);
        pub.setEligibilityStatus(PolicyEligibility.ALLOWED);

        PublisherSourceEntity src = new PublisherSourceEntity();
        src.setId(srcId);
        src.setPublisher(pub);
        src.setSourceName(sourceName);
        src.setSourceType(accessMethod);
        src.setSourceUrl("https://" + publisherDomain + "/feed");
        src.setHealthStatus(HealthStatus.HEALTHY);

        CollectedArticleEntity coll = new CollectedArticleEntity();
        coll.setId(UUID.randomUUID());
        coll.setCollectedAt(collectedAt);
        coll.setPublishedAt(publishedAt);

        ProcessedArticleEntity pa = new ProcessedArticleEntity();
        pa.setId(UUID.randomUUID());
        pa.setCollectedArticleId(coll.getId());
        pa.setCollectedArticle(coll);
        pa.setPublisherId(pubId);
        pa.setPublisher(pub);
        pa.setSourceId(srcId);
        pa.setSource(src);
        pa.setTitle(title);
        pa.setSummary(title + " detailed report.");
        pa.setCanonicalUrl(url);
        pa.setPrimaryCategory(category);
        pa.setCountryCode(countryCode);
        pa.setCountry("IN".equals(countryCode) ? "India" : "Germany");
        pa.setStateProvince(state);
        pa.setCity(city);
        pa.setGeographicScope(city != null ? "LOCAL" : "NATIONAL");
        pa.setNormalizedPublishedAt(publishedAt);
        pa.setPublishedAtConfidence("EXACT");
        pa.setLanguage("en");
        pa.setProcessingStatus("PROCESSED");
        pa.setSyndicatedSourceCount(1);
        return pa;
    }

    @Test
    @DisplayName("Returns EMPTY without GDELT fallback when database has zero processed articles")
    void shouldReturnEmptyWithoutGdeltFallbackWhenDbIsEmpty() {
        when(processedArticleRepository.findRecentWithPublisherAfter(any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of());
        when(processedArticleRepository.count()).thenReturn(0L);
        when(publisherRepository.countByActive(true)).thenReturn(2L);
        when(publisherRepository.countByEligibilityStatus(PolicyEligibility.ALLOWED)).thenReturn(2L);

        FirstPartyFeedResponse response = feedService.getFeed(
                request("top_stories", "30d", "ranked", false, null, null)
        );

        assertThat(response.status()).isEqualTo("EMPTY");
        assertThat(response.sourceAttribution()).isEqualTo(FirstPartyFeedResponse.ATTRIBUTION_FIRST_PARTY);
        assertThat(response.items()).isEmpty();
        assertThat(response.collectionStatus().dataFreshness()).isEqualTo("UNOBSERVED");
        assertThat(response.collectionStatus().totalProcessedArticles()).isZero();
    }

    @Test
    @DisplayName("Distinguishes NO_MATCHES from EMPTY when filters match nothing in a populated database")
    void shouldDistinguishNoMatchesWhenDbHasArticles() {
        Instant now = Instant.now();
        ProcessedArticleEntity indiaTech = article(
                "Bengaluru semiconductor design lab expands",
                "https://thehindu.com/sci-tech/semi",
                "thehindu.com", "The Hindu", "The Hindu Sci-Tech RSS", AccessMethod.RSS,
                "TECHNOLOGY_AI", "IN", "Karnataka", "Bengaluru",
                now.minus(2, ChronoUnit.HOURS), now.minus(1, ChronoUnit.HOURS)
        );
        when(processedArticleRepository.findRecentWithPublisherAfter(any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(indiaTech));
        when(processedArticleRepository.count()).thenReturn(1L);
        when(processedArticleRepository.findLatestPublishedAt()).thenReturn(Optional.of(now.minus(2, ChronoUnit.HOURS)));

        FirstPartyFeedResponse response = feedService.getFeed(
                request("top_stories", "30d", "ranked", false, "JP", "HEALTH")
        );

        assertThat(response.status()).isEqualTo("NO_MATCHES");
        assertThat(response.items()).isEmpty();
        assertThat(response.collectionStatus().totalProcessedArticles()).isEqualTo(1L);
        assertThat(response.collectionStatus().dataFreshness()).isEqualTo("FRESH");
    }

    @Test
    @DisplayName("Maps provenance metadata cleanly for RSS and Scrapy crawler articles")
    void shouldExposeProvenanceMetadataAndCrawlerAttribution() {
        Instant now = Instant.now();
        Instant pubTime = now.minus(3, ChronoUnit.HOURS);
        Instant collTime = now.minus(1, ChronoUnit.HOURS);

        ProcessedArticleEntity rssArticle = article(
                "Chennai coastal flood defences upgraded ahead of monsoon",
                "https://thehindu.com/news/cities/chennai/flood-upgrade",
                "thehindu.com", "The Hindu", "The Hindu Chennai RSS", AccessMethod.RSS,
                "CLIMATE_ENVIRONMENT", "IN", "Tamil Nadu", "Chennai",
                pubTime, collTime
        );
        ProcessedArticleEntity crawledArticle = article(
                "Berlin transit grid adopts hydrogen buses across metro lines",
                "https://dw.com/en/berlin-hydrogen-transit",
                "dw.com", "Deutsche Welle", "DW World Crawl", AccessMethod.PERMITTED_HTML,
                "ENERGY_INFRASTRUCTURE", "DE", "Berlin", "Berlin",
                now.minus(5, ChronoUnit.HOURS), collTime
        );

        when(processedArticleRepository.findRecentWithPublisherAfter(any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(rssArticle, crawledArticle));
        when(processedArticleRepository.count()).thenReturn(2L);
        when(processedArticleRepository.findLatestPublishedAt()).thenReturn(Optional.of(pubTime));

        FirstPartyFeedResponse response = feedService.getFeed(
                request("top_stories", "30d", "ranked", false, null, null)
        );

        assertThat(response.status()).isEqualTo("OK");
        assertThat(response.items()).hasSize(2);

        PersonalizedArticleDto rssDto = response.items().stream()
                .filter(i -> "thehindu.com".equals(i.publisherDomain()))
                .findFirst().orElseThrow();
        assertThat(rssDto.provider()).isEqualTo("earthpulse-rss");
        assertThat(rssDto.sourceName()).isEqualTo("The Hindu Chennai RSS");
        assertThat(rssDto.publishedAtConfidence()).isEqualTo("EXACT");
        assertThat(rssDto.collectedAt()).isEqualTo(collTime);

        PersonalizedArticleDto crawlerDto = response.items().stream()
                .filter(i -> "dw.com".equals(i.publisherDomain()))
                .findFirst().orElseThrow();
        assertThat(crawlerDto.provider()).isEqualTo("earthpulse-crawler");
        assertThat(crawlerDto.sourceName()).isEqualTo("DW World Crawl");
    }

    @Test
    @DisplayName("Latest News mode preserves strict chronological descending order even with personalized=true")
    void shouldPreserveStrictChronologyInLatestMode() {
        Instant now = Instant.now();
        ProcessedArticleEntity newerNotPreferred = article(
                "Berlin climate summit opens plenary session",
                "https://dw.com/en/climate-summit",
                "dw.com", "Deutsche Welle", "DW Top RSS", AccessMethod.RSS,
                "CLIMATE_ENVIRONMENT", "DE", null, "Berlin",
                now.minus(30, ChronoUnit.MINUTES), now.minus(10, ChronoUnit.MINUTES)
        );
        ProcessedArticleEntity olderPreferred = article(
                "Mumbai fintech ecosystem crosses new payment volume",
                "https://thehindu.com/business/fintech",
                "thehindu.com", "The Hindu", "The Hindu Business RSS", AccessMethod.RSS,
                "ECONOMY", "IN", "Maharashtra", "Mumbai",
                now.minus(4, ChronoUnit.HOURS), now.minus(1, ChronoUnit.HOURS)
        );

        when(processedArticleRepository.findRecentWithPublisherAfter(any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(olderPreferred, newerNotPreferred));
        when(processedArticleRepository.count()).thenReturn(2L);

        PersonalizedDiscoveryRequest latestPersonalized = new PersonalizedDiscoveryRequest(
                List.of("ECONOMY"), List.of("ECONOMY"), List.of("IN"), List.of("Maharashtra"), List.of("Mumbai"),
                null, null, null, null, null, "30d", null, null, null,
                "latest", "latest", true, true, null, null, 0, 20
        );

        FirstPartyFeedResponse response = feedService.getFeed(latestPersonalized);
        assertThat(response.chronologicalOrderPreserved()).isTrue();
        assertThat(response.items()).hasSize(2);
        assertThat(response.items().get(0).canonicalUrl()).isEqualTo("https://dw.com/en/climate-summit");
        assertThat(response.items().get(1).canonicalUrl()).isEqualTo("https://thehindu.com/business/fintech");
    }

    @Test
    @DisplayName("Personalization never mutates factual corroboration, breaking state, or reliability scores")
    void shouldKeepFactualMetricsImmutableAcrossPersonalization() {
        Instant now = Instant.now();
        ProcessedArticleEntity art = article(
                "National power restoration emergency operation accelerates",
                "https://thehindu.com/news/national/grid",
                "thehindu.com", "The Hindu", "The Hindu National RSS", AccessMethod.RSS,
                "ENERGY_INFRASTRUCTURE", "IN", "Delhi", "New Delhi",
                now.minus(2, ChronoUnit.HOURS), now.minus(1, ChronoUnit.HOURS)
        );

        ClusterSummaryDto cluster = new ClusterSummaryDto(
                "cluster-grid-1",
                "National power restoration emergency bulletin",
                "Grid recovery operations underway",
                "ENERGY_INFRASTRUCTURE",
                EvolutionState.ESCALATING,
                72.0,
                ConfidenceLevel.HIGH,
                new ClusterLocationDto("New Delhi, India", 28.6139, 77.2090, true),
                now.minus(3, ChronoUnit.HOURS),
                now,
                6,
                1,
                4,
                List.of("thehindu.com", "dw.com"),
                "STRONG",
                "BREAKING",
                true,
                0,
                2
        );

        when(eventIntelligenceService.getCachedClustersIfAvailable()).thenReturn(List.of(cluster));
        when(processedArticleRepository.findRecentWithPublisherAfter(any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(art));
        when(processedArticleRepository.count()).thenReturn(1L);

        FirstPartyFeedResponse neutralResp = feedService.getFeed(
                request("top_stories", "30d", "ranked", false, null, null)
        );
        FirstPartyFeedResponse prefResp = feedService.getFeed(new PersonalizedDiscoveryRequest(
                List.of("ENERGY"), List.of("ENERGY_INFRASTRUCTURE"), List.of("IN"), List.of("Delhi"), List.of("New Delhi"),
                null, null, null, null, null, "30d", null, null, null,
                "ranked", "top_stories", true, true, null, null, 0, 20
        ));

        PersonalizedArticleDto nDto = neutralResp.items().get(0);
        PersonalizedArticleDto pDto = prefResp.items().get(0);

        assertThat(pDto.corroborationCount()).isEqualTo(nDto.corroborationCount()).isEqualTo(4);
        assertThat(pDto.corroborationStrength()).isEqualTo(nDto.corroborationStrength()).isEqualTo("MODERATE");
        assertThat(pDto.breakingNewsState()).isEqualTo(nDto.breakingNewsState()).isEqualTo("BREAKING");
        assertThat(pDto.isBreaking()).isEqualTo(nDto.isBreaking()).isTrue();
        assertThat(pDto.factualScore()).isEqualTo(nDto.factualScore());
        assertThat(pDto.eventImpactScore()).isEqualTo(nDto.eventImpactScore()).isEqualTo(72.0);
    }

    @Test
    @DisplayName("ArticlesProcessedEvent invalidates caches so newly processed articles appear immediately")
    void shouldAutoEvictCachesOnArticlesProcessedEvent() {
        Instant now = Instant.now();
        ProcessedArticleEntity first = article(
                "Initial morning briefing report",
                "https://thehindu.com/first",
                "thehindu.com", "The Hindu", "The Hindu RSS", AccessMethod.RSS,
                "NATIONAL_GENERAL", "IN", null, null,
                now.minus(3, ChronoUnit.HOURS), now.minus(2, ChronoUnit.HOURS)
        );
        ProcessedArticleEntity newlyProcessed = article(
                "Afternoon breaking policy update",
                "https://thehindu.com/second",
                "thehindu.com", "The Hindu", "The Hindu RSS", AccessMethod.RSS,
                "GOVERNANCE_POLITICS", "IN", null, null,
                now.minus(10, ChronoUnit.MINUTES), now.minus(5, ChronoUnit.MINUTES)
        );

        java.util.concurrent.atomic.AtomicLong mockDbCount = new java.util.concurrent.atomic.AtomicLong(1L);
        when(processedArticleRepository.findRecentWithPublisherAfter(any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(first))
                .thenReturn(List.of(first, newlyProcessed));
        when(processedArticleRepository.count()).thenAnswer(inv -> mockDbCount.get());

        FirstPartyFeedResponse beforeEvent = feedService.getFeed(
                request("latest", "30d", "latest", false, null, null)
        );
        assertThat(beforeEvent.items()).hasSize(1);
        assertThat(beforeEvent.collectionStatus().totalProcessedArticles()).isEqualTo(1L);

        // Fire post-processing completion event
        mockDbCount.set(2L);
        ArticlesProcessedEvent event = new ArticlesProcessedEvent(1, Instant.now());
        discoveryService.onArticlesProcessed(event);
        feedService.onArticlesProcessed(event);

        FirstPartyFeedResponse afterEvent = feedService.getFeed(
                request("latest", "30d", "latest", false, null, null)
        );
        assertThat(afterEvent.items()).hasSize(2);
        assertThat(afterEvent.items().get(0).title()).isEqualTo("Afternoon breaking policy update");
        assertThat(afterEvent.collectionStatus().totalProcessedArticles()).isEqualTo(2L);
    }

    @Test
    @DisplayName("Status endpoint exposes truthful publisher counts, pending delay, and collection run status")
    void shouldReportTruthfulCollectionAndPublisherTelemetry() {
        Instant now = Instant.now();
        CollectionRunEntity run = new CollectionRunEntity();
        run.setStatus(CollectionRunStatus.FAILED);
        run.setStartedAt(now.minus(10, ChronoUnit.MINUTES));
        run.setFinishedAt(now.minus(9, ChronoUnit.MINUTES));
        run.setErrorSummary("1 feed returned HTTP 429");

        when(publisherRepository.countByActive(true)).thenReturn(21L);
        when(publisherRepository.countByEligibilityStatus(PolicyEligibility.ALLOWED)).thenReturn(2L);
        when(sourceRepository.count()).thenReturn(12L);
        when(sourceRepository.countByHealthStatus(HealthStatus.HEALTHY)).thenReturn(5L);
        when(collectedRepository.count()).thenReturn(190L);
        when(processedArticleRepository.count()).thenReturn(186L);
        when(collectedRepository.countDueForProcessing(any(Instant.class))).thenReturn(4L);
        when(processedArticleRepository.countByProcessingStatus("FAILED")).thenReturn(0L);
        when(processedArticleRepository.findLatestPublishedAt()).thenReturn(Optional.of(now.minus(2, ChronoUnit.DAYS)));
        when(collectionRunRepository.findTopByOrderByStartedAtDesc()).thenReturn(Optional.of(run));

        FirstPartyCollectionStatusDto status = feedService.getCollectionStatus();

        assertThat(status.activePublishersCount()).isEqualTo(21L);
        assertThat(status.allowedPublishersCount()).isEqualTo(2L);
        assertThat(status.healthySourcesCount()).isEqualTo(5L);
        assertThat(status.totalCollectedArticles()).isEqualTo(190L);
        assertThat(status.totalProcessedArticles()).isEqualTo(186L);
        assertThat(status.pendingProcessingCount()).isEqualTo(4L);
        assertThat(status.processingDelayed()).isTrue();
        assertThat(status.dataFreshness()).isEqualTo("RECENT");
        assertThat(status.lastCollectionStatus()).isEqualTo("FAILED");
        assertThat(status.lastCollectionError()).isEqualTo("1 feed returned HTTP 429");
        assertThat(status.coverageNotice()).contains("2 policy-verified (ALLOWED)");
    }

    @Test
    @DisplayName("Syndicated wire copies do not inflate independent corroboration count")
    void shouldNotInflateCorroborationForSyndicatedWireCopies() {
        Instant now = Instant.now();
        ProcessedArticleEntity syndicatedWire = article(
                "PTI: National highway corridor expansion clears cabinet review",
                "https://indianexpress.com/article/india/pti-highway-expansion",
                "indianexpress.com", "The Indian Express", "IE India", AccessMethod.RSS,
                "ENERGY_INFRASTRUCTURE", "IN", "Delhi", "New Delhi",
                now.minus(1, ChronoUnit.HOURS), now.minus(30, ChronoUnit.MINUTES)
        );
        syndicatedWire.setSyndicated(true);
        syndicatedWire.setSyndicationClusterId("pti-wire-42");
        syndicatedWire.setSyndicatedSourceCount(4);

        when(processedArticleRepository.findRecentWithPublisherAfter(any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(syndicatedWire));
        when(processedArticleRepository.count()).thenReturn(1L);

        FirstPartyFeedResponse response = feedService.getFeed(
                request("top_stories", "30d", "ranked", false, null, null)
        );

        assertThat(response.items()).hasSize(1);
        PersonalizedArticleDto dto = response.items().get(0);
        assertThat(dto.deduplicatedWireCount()).isEqualTo(4);
        assertThat(dto.corroborationCount()).isEqualTo(1);
        assertThat(dto.corroborationStrength()).isEqualTo("SINGLE_SOURCE");
    }

    @Test
    @DisplayName("Computes measured latencies and distinguishes STALE vs ERROR freshness states")
    void shouldExposeMeasuredLatencyAndStaleErrorFreshnessStates() {
        Instant now = Instant.now();
        CollectionRunEntity completedRun = new CollectionRunEntity();
        completedRun.setStatus(CollectionRunStatus.COMPLETED);
        completedRun.setExecutionMode(com.earthpulse.api.collection.model.CollectionExecutionMode.SCHEDULED);
        completedRun.setWorkerId("collector-fast-1");
        completedRun.setStartedAt(now.minus(12, ChronoUnit.MINUTES));
        completedRun.setFinishedAt(now.minus(12, ChronoUnit.MINUTES).plusMillis(4200));
        completedRun.setDurationMs(4200L);

        ProcessedArticleEntity exactSample = article(
                "Live port logistics brief",
                "https://thehindu.com/business/port-brief",
                "thehindu.com", "The Hindu", "The Hindu Business", AccessMethod.RSS,
                "BUSINESS_ECONOMY", "IN", "Tamil Nadu", "Chennai",
                now.minus(15, ChronoUnit.MINUTES), now.minus(12, ChronoUnit.MINUTES)
        );
        exactSample.setProcessedAt(now.minus(11, ChronoUnit.MINUTES));

        when(publisherRepository.countByActive(true)).thenReturn(17L);
        when(publisherRepository.countByEligibilityStatus(PolicyEligibility.ALLOWED)).thenReturn(17L);
        when(processedArticleRepository.count()).thenReturn(10L);
        when(processedArticleRepository.findLatestPublishedAt()).thenReturn(Optional.of(now.minus(15, ChronoUnit.MINUTES)));
        when(processedArticleRepository.findLatestProcessedAt()).thenReturn(Optional.of(now.minus(11, ChronoUnit.MINUTES)));
        when(processedArticleRepository.findRecentExactTimestampsAfter(any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(exactSample));
        when(collectionRunRepository.findTopByOrderByStartedAtDesc()).thenReturn(Optional.of(completedRun));

        FirstPartyCollectionStatusDto freshStatus = feedService.getCollectionStatus();
        assertThat(freshStatus.dataFreshness()).isEqualTo("FRESH");
        assertThat(freshStatus.latestArticleAgeMinutes()).isBetween(14L, 16L);
        assertThat(freshStatus.lastCollectionDurationMs()).isEqualTo(4200L);
        assertThat(freshStatus.recentMedianPublishToCollectSeconds()).isBetween(170L, 190L);
        assertThat(freshStatus.lastCollectionWorkerId()).isEqualTo("collector-fast-1");

        // Stale (>= 72h) when latest completed run succeeded
        feedService.invalidateCache();
        when(processedArticleRepository.findLatestPublishedAt()).thenReturn(Optional.of(now.minus(96, ChronoUnit.HOURS)));
        FirstPartyCollectionStatusDto staleStatus = feedService.getCollectionStatus();
        assertThat(staleStatus.dataFreshness()).isEqualTo("STALE");

        // ERROR when 0 processed articles and latest run FAILED
        feedService.invalidateCache();
        CollectionRunEntity failedRun = new CollectionRunEntity();
        failedRun.setStatus(CollectionRunStatus.FAILED);
        failedRun.setStartedAt(now.minus(5, ChronoUnit.MINUTES));
        failedRun.setErrorSummary("Database connection lost");
        when(processedArticleRepository.count()).thenReturn(0L);
        when(processedArticleRepository.findLatestPublishedAt()).thenReturn(Optional.empty());
        when(collectionRunRepository.findTopByOrderByStartedAtDesc()).thenReturn(Optional.of(failedRun));
        FirstPartyCollectionStatusDto errorStatus = feedService.getCollectionStatus();
        assertThat(errorStatus.dataFreshness()).isEqualTo("ERROR");
    }

    @Test
    @DisplayName("First-party location feed ranks LOCAL > REGIONAL > NATIONAL using DB/PostGIS and excludes GDELT")
    void shouldRankFirstPartyLocationHierarchyAndSupportAnyIsoCountry() {
        Instant now = Instant.now();
        ProcessedArticleEntity nationalIndia = article(
                "Union cabinet approves new port tariff guidelines",
                "https://thehindu.com/business/port-tariff",
                "thehindu.com", "The Hindu", "National News", AccessMethod.RSS,
                "BUSINESS_ECONOMY", "IN", null, null,
                now.minus(1, ChronoUnit.HOURS), now.minus(30, ChronoUnit.MINUTES)
        );
        ProcessedArticleEntity regionalKarnataka = article(
                "Karnataka power utility announces solar storage corridor",
                "https://deccanherald.com/karnataka-solar",
                "deccanherald.com", "Deccan Herald", "Deccan Herald Top Stories", AccessMethod.RSS,
                "ENERGY_INFRASTRUCTURE", "IN", "Karnataka", null,
                now.minus(3, ChronoUnit.HOURS), now.minus(1, ChronoUnit.HOURS)
        );
        ProcessedArticleEntity localBengaluru = article(
                "Bengaluru Metro plans two new airport links across corridors",
                "https://indianexpress.com/cities/bangalore/metro",
                "indianexpress.com", "The Indian Express", "Indian Express Top Feed", AccessMethod.RSS,
                "POLITICS_GOVERNMENT", "IN", "Karnataka", "Bengaluru",
                now.minus(6, ChronoUnit.HOURS), now.minus(2, ChronoUnit.HOURS)
        );
        ProcessedArticleEntity unrelatedGermany = article(
                "Berlin transit strikes delay morning commuter rail",
                "https://dw.com/en/berlin-transit",
                "dw.com", "Deutsche Welle", "DW World News", AccessMethod.RSS,
                "POLITICS_GOVERNMENT", "DE", "Berlin", "Berlin",
                now.minus(20, ChronoUnit.MINUTES), now.minus(10, ChronoUnit.MINUTES)
        );

        when(processedArticleRepository.findLocationMatchedWithPublisherAfter(
                any(), any(), any(), eq("IN"), any(), any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of(unrelatedGermany, nationalIndia, regionalKarnataka, localBengaluru));
        when(processedArticleRepository.count()).thenReturn(4L);
        when(processedArticleRepository.findLatestPublishedAt()).thenReturn(Optional.of(now.minus(20, ChronoUnit.MINUTES)));

        FirstPartyFeedResponse res = feedService.getLocationFeed(
                "Bengaluru", "Karnataka", "India", "IN", 12.9716, 77.5946, 80.0,
                "48h", null, null, false, 0, 30
        );

        assertThat(res.status()).isEqualTo("OK");
        assertThat(res.sourceAttribution()).isEqualTo(FirstPartyFeedResponse.ATTRIBUTION_FIRST_PARTY);
        assertThat(res.items()).extracting(PersonalizedArticleDto::title)
                .doesNotContain("Berlin transit strikes delay morning commuter rail");
        assertThat(res.items()).hasSize(3);
        assertThat(res.items().get(0).geographicScope()).isEqualTo("LOCAL");
        assertThat(res.items().get(1).geographicScope()).isEqualTo("REGIONAL");
        assertThat(res.items().get(2).geographicScope()).isEqualTo("NATIONAL");
        assertThat(res.items().get(0).provider()).isEqualTo("earthpulse-rss");
        verify(processedArticleRepository).findLocationMatchedWithPublisherAfter(
                any(), any(), any(), eq("IN"), any(), any(Instant.class), any(Pageable.class));

        // Also verifies non-24-preset ISO countries like Iran (IR) return NO_MATCHES honestly rather than 400 INVALID_FILTER
        when(processedArticleRepository.findLocationMatchedWithPublisherAfter(
                any(), any(), any(), eq("IR"), any(), any(Instant.class), any(Pageable.class)))
                .thenReturn(List.of());
        FirstPartyFeedResponse emptyIran = feedService.getLocationFeed(
                "Razavi Khorasan", "Razavi Khorasan", "Iran", "IR", 36.297, 59.606, 80.0,
                "48h", null, null, false, 0, 30
        );
        assertThat(emptyIran.status()).isEqualTo("NO_MATCHES");
        assertThat(emptyIran.items()).isEmpty();
    }
}

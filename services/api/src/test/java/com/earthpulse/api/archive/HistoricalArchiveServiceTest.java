package com.earthpulse.api.archive;

import com.earthpulse.api.archive.dto.*;
import com.earthpulse.api.archive.repository.ArchiveArticleRepository;
import com.earthpulse.api.archive.service.HistoricalArchiveService;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HistoricalArchiveServiceTest {

    private ArchiveProperties properties;
    private ArchiveArticleRepository archiveRepository;
    private CollectedArticleRepository collectedRepository;
    private EventRepository eventRepository;
    private PublisherRepository publisherRepository;
    private ObjectMapper objectMapper;
    private HistoricalArchiveService archiveService;

    @BeforeEach
    void setUp() {
        properties = new ArchiveProperties();
        archiveRepository = mock(ArchiveArticleRepository.class);
        collectedRepository = mock(CollectedArticleRepository.class);
        eventRepository = mock(EventRepository.class);
        publisherRepository = mock(PublisherRepository.class);
        objectMapper = new ObjectMapper();

        archiveService = new HistoricalArchiveService(
                properties,
                archiveRepository,
                collectedRepository,
                eventRepository,
                publisherRepository,
                objectMapper
        );
    }

    @Test
    @DisplayName("Should delegate to spatial radius query when radius search parameters present")
    void testSearchRadiusDelegation() {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null,
                null, null,
                null, null, null, null,
                13.0827, 80.2707, 50.0,
                0, 20, "publishedAt", "DESC"
        );

        ProcessedArticleEntity entity = new ProcessedArticleEntity();
        entity.setId(UUID.randomUUID());
        entity.setTitle("Chennai Storm Update");
        entity.setCity("Chennai");
        entity.setLatitude(13.0827);
        entity.setLongitude(80.2707);

        when(archiveRepository.findWithinRadius(eq(13.0827), eq(80.2707), eq(50000.0), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity)));

        Page<ArchiveArticleDto> result = archiveService.search(filter);

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).title()).isEqualTo("Chennai Storm Update");
        verify(archiveRepository).findWithinRadius(eq(13.0827), eq(80.2707), eq(50000.0), any(Pageable.class));
    }

    @Test
    @DisplayName("Should delegate to spatial bounding-box query when bbox coordinates present")
    void testSearchBoundingBoxDelegation() {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null,
                null, null,
                8.0, 75.0, 15.0, 82.0,
                null, null, null,
                0, 20, "publishedAt", "DESC"
        );

        ProcessedArticleEntity entity = new ProcessedArticleEntity();
        entity.setId(UUID.randomUUID());
        entity.setTitle("South India Infrastructure");
        entity.setLatitude(12.5);
        entity.setLongitude(78.0);

        when(archiveRepository.findWithinBoundingBox(eq(8.0), eq(75.0), eq(15.0), eq(82.0), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity)));

        Page<ArchiveArticleDto> result = archiveService.search(filter);

        assertThat(result.getContent()).hasSize(1);
        verify(archiveRepository).findWithinBoundingBox(eq(8.0), eq(75.0), eq(15.0), eq(82.0), any(Pageable.class));
    }

    @Test
    @DisplayName("Should execute specification search with multi-dimensional criteria")
    void testSpecificationSearch() {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                "NATIONAL", "India", "IN", null, "New Delhi", "POLITICS_GOVERNMENT",
                null, null, "Parliament", "all", null, null, null, null,
                "PROCESSED", false,
                null, null, null, null, null, null, null,
                0, 20, "publishedAt", "DESC"
        );

        ProcessedArticleEntity entity = new ProcessedArticleEntity();
        entity.setId(UUID.randomUUID());
        entity.setTitle("Parliament debates new bill");
        entity.setPrimaryCategory("POLITICS_GOVERNMENT");

        when(archiveRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(entity)));

        Page<ArchiveArticleDto> result = archiveService.search(filter);

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).title()).isEqualTo("Parliament debates new bill");
        verify(archiveRepository).findAll(any(Specification.class), any(Pageable.class));
    }

    @Test
    @DisplayName("Should retrieve article by ID with full provenance")
    void testGetArticleById() {
        UUID articleId = UUID.randomUUID();
        ProcessedArticleEntity entity = new ProcessedArticleEntity();
        entity.setId(articleId);
        entity.setTitle("ISRO launches Aditya-L1");

        PublisherEntity pub = new PublisherEntity();
        pub.setName("The Hindu");
        pub.setCanonicalDomain("thehindu.com");
        pub.setCountry("India");
        entity.setPublisher(pub);

        when(archiveRepository.findByIdWithDetails(articleId)).thenReturn(Optional.of(entity));

        Optional<ArchiveArticleDto> result = archiveService.getArticleById(articleId);

        assertThat(result).isPresent();
        assertThat(result.get().publisherName()).isEqualTo("The Hindu");
        assertThat(result.get().publisherDomain()).isEqualTo("thehindu.com");
    }

    @Test
    @DisplayName("Should discover articles correlated with an incident event")
    void testGetArticlesRelatedToEvent() {
        String eventId = "usgs-eq-001";
        EventEntity event = new EventEntity();
        event.setId(eventId);
        event.setTitle("M6.2 Earthquake off coast of Honshu");
        event.setCategory(EventCategory.DISASTER);
        event.setSeverity(EventSeverity.HIGH);
        event.setLatitude(38.297);
        event.setLongitude(142.372);
        event.setEventTime(Instant.now().minusSeconds(3600));

        ProcessedArticleEntity correlated = new ProcessedArticleEntity();
        correlated.setId(UUID.randomUUID());
        correlated.setTitle("Tsunami warning issued following Japan earthquake");
        correlated.setLatitude(38.3);
        correlated.setLongitude(142.4);
        correlated.setNormalizedPublishedAt(Instant.now());

        when(eventRepository.findById(eventId)).thenReturn(Optional.of(event));
        when(archiveRepository.findWithinRadiusAndWindow(anyDouble(), anyDouble(), anyDouble(), any(), any()))
                .thenReturn(List.of(correlated));

        Optional<EventArchiveRelationDto> relation = archiveService.getArticlesRelatedToEvent(eventId, 150.0, 48);

        assertThat(relation).isPresent();
        assertThat(relation.get().eventId()).isEqualTo(eventId);
        assertThat(relation.get().totalCorrelatedArticles()).isEqualTo(1);
        assertThat(relation.get().correlatedArticles().get(0).title()).isEqualTo("Tsunami warning issued following Japan earthquake");
    }

    @Test
    @DisplayName("Should assemble comprehensive archive statistics from database")
    void testGetArchiveStats() {
        when(collectedRepository.count()).thenReturn(180L);
        when(archiveRepository.count()).thenReturn(180L);
        when(collectedRepository.countDueForProcessing(any())).thenReturn(0L);
        when(archiveRepository.countDistinctSyndicationClusters()).thenReturn(2L);

        List<Object[]> countryRows = List.of(
                new Object[]{"IN", "India", 140L},
                new Object[]{"US", "United States", 20L}
        );
        when(archiveRepository.countArticlesByCountryGroup(any())).thenReturn(countryRows);

        List<Object[]> categoryRows = List.of(
                new Object[]{"POLITICS_GOVERNMENT", 120L},
                new Object[]{"BUSINESS_ECONOMY", 60L}
        );
        when(archiveRepository.countArticlesByCategoryGroup()).thenReturn(categoryRows);

        List<Object[]> publisherRows = new java.util.ArrayList<>();
        publisherRows.add(new Object[]{UUID.randomUUID(), "The Hindu", "thehindu.com", "India", 180L});
        when(archiveRepository.countArticlesByPublisherGroup(anyInt())).thenReturn(publisherRows);

        List<Object[]> dailyCollectRows = new java.util.ArrayList<>();
        dailyCollectRows.add(new Object[]{LocalDate.now(), 60L});
        when(archiveRepository.countDailyCollectionVolume(anyInt())).thenReturn(dailyCollectRows);

        List<Object[]> dailyProcessRows = new java.util.ArrayList<>();
        dailyProcessRows.add(new Object[]{LocalDate.now(), 60L});
        when(archiveRepository.countDailyProcessingVolume(anyInt())).thenReturn(dailyProcessRows);

        ArchiveStatsDto stats = archiveService.getArchiveStats();

        assertThat(stats.totalCollectedArticles()).isEqualTo(180L);
        assertThat(stats.totalProcessedArticles()).isEqualTo(180L);
        assertThat(stats.pendingProcessingCount()).isEqualTo(0L);
        assertThat(stats.articlesByCountry()).hasSize(2);
        assertThat(stats.articlesByCategory()).hasSize(2);
        assertThat(stats.articlesByPublisher()).hasSize(1);
    }
}

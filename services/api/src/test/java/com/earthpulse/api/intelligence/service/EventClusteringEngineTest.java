package com.earthpulse.api.intelligence.service;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.earthpulse.api.intelligence.dto.IntelligenceClusterDto;
import com.earthpulse.api.news.dto.NewsArticleDto;
import com.earthpulse.api.news.service.NewsCorrelationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class EventClusteringEngineTest {

    private EventClusteringEngine clusteringEngine;

    @BeforeEach
    void setUp() {
        EventRepository eventRepository = mock(EventRepository.class);
        NewsCorrelationService correlationService = new NewsCorrelationService(eventRepository);
        EventEvolutionEngine evolutionEngine = new EventEvolutionEngine();
        ImpactAssessmentEngine impactEngine = new ImpactAssessmentEngine();
        clusteringEngine = new EventClusteringEngine(correlationService, evolutionEngine, impactEngine);
    }

    private EventEntity createTestEvent(
            String id,
            String title,
            EventCategory category,
            Double lat,
            Double lon,
            Instant eventTime,
            String sourceName
    ) {
        return new EventEntity(
                id,
                title,
                "Summary: " + title,
                category,
                EventSeverity.HIGH,
                VeracityTier.CONFIRMED,
                lat,
                lon,
                0.0,
                eventTime,
                eventTime,
                eventTime,
                sourceName,
                "https://example.com/" + id,
                sourceName,
                "EXT-" + id,
                false,
                "hazard",
                "ACTIVE",
                eventTime,
                null,
                null,
                null,
                6.5,
                "magnitude"
        );
    }

    private NewsArticleDto createArticle(
            String id,
            String title,
            String url,
            String domain,
            Instant publishedAt,
            Double lat,
            Double lon,
            String locationName
    ) {
        return new NewsArticleDto(
                id,
                title,
                url,
                null,
                domain,
                "20261101T000000Z",
                publishedAt,
                null,
                "EN",
                "US",
                "DISASTERS_EMERGENCIES",
                lat,
                lon,
                locationName
        );
    }

    @Test
    @DisplayName("Should anchor cluster to physical event and correlate related news")
    void shouldClusterPhysicalEventWithCorrelatedNews() {
        Instant now = Instant.now();
        EventEntity earthquake = createTestEvent(
                "eq-101",
                "M 6.5 - 15km SE of Ferndale, California",
                EventCategory.DISASTER,
                40.5762,
                -124.264,
                now.minus(2, ChronoUnit.HOURS),
                "USGS"
        );

        NewsArticleDto news = createArticle(
                "news-201",
                "Magnitude 6.5 earthquake strikes off the coast of Northern California near Ferndale",
                "https://sfgate.com/bayarea/earthquake-ferndale",
                "sfgate.com",
                now.minus(1, ChronoUnit.HOURS),
                40.5762,
                -124.264,
                "Ferndale"
        );

        List<IntelligenceClusterDto> clusters = clusteringEngine.clusterIncidents(List.of(earthquake), List.of(news));

        assertThat(clusters).hasSize(1);
        IntelligenceClusterDto cluster = clusters.get(0);
        assertThat(cluster.clusterId()).isEqualTo("cluster-eq-101");
        assertThat(cluster.relatedArticles()).hasSize(1);
        assertThat(cluster.linkedEvents()).hasSize(1);
        assertThat(cluster.primaryLocation().hasCoordinates()).isTrue();
        assertThat(cluster.primaryLocation().latitude()).isEqualTo(40.5762);
    }

    @Test
    @DisplayName("Should merge multi-sensor physical detections of the same incident (USGS + GDACS)")
    void shouldMergeMultiSensorPhysicalDetections() {
        Instant now = Instant.now();
        EventEntity usgsEvent = createTestEvent(
                "usgs-301",
                "M 6.8 - Off the coast of Honshu, Japan",
                EventCategory.DISASTER,
                38.297,
                142.372,
                now.minus(1, ChronoUnit.HOURS),
                "USGS"
        );

        // GDACS detected same event 5 minutes later at nearby coordinate (< 100km)
        EventEntity gdacsEvent = createTestEvent(
                "gdacs-401",
                "Green Alert for Earthquake in Japan",
                EventCategory.DISASTER,
                38.350,
                142.410,
                now.minus(55, ChronoUnit.MINUTES),
                "GDACS"
        );

        List<IntelligenceClusterDto> clusters = clusteringEngine.clusterIncidents(
                List.of(usgsEvent, gdacsEvent),
                Collections.emptyList()
        );

        assertThat(clusters).hasSize(1);
        IntelligenceClusterDto cluster = clusters.get(0);
        assertThat(cluster.linkedEvents()).hasSize(2);
        assertThat(cluster.verifiedLocations()).hasSize(2);
    }

    @Test
    @DisplayName("Should deduplicate syndicated wire articles with identical token fingerprints")
    void shouldDeduplicateSyndicatedWireArticles() {
        Instant now = Instant.now();
        EventEntity wildfire = createTestEvent(
                "wf-501",
                "Smoke Creek Wildfire Complex",
                EventCategory.DISASTER,
                34.123,
                -118.456,
                now.minus(3, ChronoUnit.HOURS),
                "NASA_EONET"
        );

        // Multiple publishers republishing the same AP wire copy
        NewsArticleDto art1 = createArticle(
                "ap-1",
                "Wildfire explodes in size as fierce winds sweep through canyon",
                "https://washingtonpost.com/wildfire-explodes",
                "washingtonpost.com",
                now.minus(2, ChronoUnit.HOURS),
                34.123,
                -118.456,
                "California"
        );

        NewsArticleDto art2 = createArticle(
                "ap-2",
                "Wildfire explodes in size as fierce winds sweep through canyon",
                "https://seattletimes.com/wildfire-explodes",
                "seattletimes.com",
                now.minus(2, ChronoUnit.HOURS),
                34.123,
                -118.456,
                "California"
        );

        List<IntelligenceClusterDto> clusters = clusteringEngine.clusterIncidents(
                List.of(wildfire),
                List.of(art1, art2)
        );

        assertThat(clusters).hasSize(1);
        IntelligenceClusterDto cluster = clusters.get(0);
        // Deduplicated articles list should retain 1 distinct article
        assertThat(cluster.relatedArticles()).hasSize(1);
        // But publisher corroboration count still counts both independent reporting domains
        assertThat(cluster.independentPublisherCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("Should reject merging disparate incidents merely sharing country or broad topic")
    void shouldRejectGroupingDisparateIncidents() {
        Instant now = Instant.now();
        // Event in Mumbai
        EventEntity mumbaiFlood = createTestEvent(
                "flood-mumbai",
                "Urban Flooding in Mumbai Suburbs",
                EventCategory.WEATHER,
                19.0760,
                72.8777,
                now.minus(1, ChronoUnit.HOURS),
                "GDACS"
        );

        // Event in Delhi (1150km away)
        EventEntity delhiFlood = createTestEvent(
                "flood-delhi",
                "Yamuna River Overflow in Delhi",
                EventCategory.WEATHER,
                28.7041,
                77.1025,
                now.minus(1, ChronoUnit.HOURS),
                "GDACS"
        );

        List<IntelligenceClusterDto> clusters = clusteringEngine.clusterIncidents(
                List.of(mumbaiFlood, delhiFlood),
                Collections.emptyList()
        );

        // They must NOT be merged into one cluster
        assertThat(clusters).hasSize(2);
    }

    @Test
    @DisplayName("Should handle missing or null coordinates without crashing or fabricating Null Island (0,0)")
    void shouldHandleMissingCoordinatesSafely() {
        Instant now = Instant.now();
        EventEntity missingCoordEvent = createTestEvent(
                "ev-nocoord",
                "Severe Weather Warning for Great Lakes",
                EventCategory.WEATHER,
                null,
                null,
                now,
                "NOAA"
        );

        List<IntelligenceClusterDto> clusters = clusteringEngine.clusterIncidents(
                List.of(missingCoordEvent),
                Collections.emptyList()
        );

        assertThat(clusters).hasSize(1);
        IntelligenceClusterDto cluster = clusters.get(0);
        assertThat(cluster.primaryLocation().hasCoordinates()).isFalse();
        assertThat(cluster.primaryLocation().latitude()).isNull();
        assertThat(cluster.primaryLocation().longitude()).isNull();
    }
}

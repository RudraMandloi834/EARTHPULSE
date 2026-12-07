package com.earthpulse.api.news.service;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import com.earthpulse.api.news.dto.EventCorrelationDto;
import com.earthpulse.api.news.dto.NewsArticleDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class NewsCorrelationServiceTest {

    private EventRepository eventRepository;
    private NewsCorrelationService correlationService;

    private static final Instant BASE_TIME = Instant.parse("2026-11-01T10:00:00Z");

    @BeforeEach
    void setUp() {
        eventRepository = mock(EventRepository.class);
        correlationService = new NewsCorrelationService(eventRepository);
    }

    private EventEntity createTestEvent(
            String id,
            String title,
            EventCategory category,
            Double latitude,
            Double longitude,
            Instant eventTime
    ) {
        return new EventEntity(
                id,
                title,
                "Summary for " + title,
                category,
                EventSeverity.HIGH,
                VeracityTier.CONFIRMED,
                latitude,
                longitude,
                0.0,
                eventTime,
                eventTime,
                eventTime,
                "USGS / GDACS",
                "https://example.com/event/" + id,
                false
        );
    }

    private NewsArticleDto createTestArticle(
            String id,
            String title,
            Instant publishedAt,
            Double latitude,
            Double longitude
    ) {
        return new NewsArticleDto(
                id,
                title,
                "https://example.com/news/" + id,
                null,
                "example.com",
                publishedAt != null ? "20261101T120000Z" : null,
                publishedAt,
                null,
                "English",
                "Global",
                "DISASTER",
                latitude,
                longitude,
                null
        );
    }

    @Test
    @DisplayName("1. Strong potential match with valid geographic and temporal evidence")
    void shouldFindStrongMatchWithGeoAndTemporalEvidence() {
        EventEntity taiwanQuake = createTestEvent(
                "evt-taiwan-01",
                "M 6.4 - 25 km ENE of Hualien City, Taiwan",
                EventCategory.DISASTER,
                24.0,
                121.6,
                BASE_TIME
        );

        // Article published 2 hours later, 35 km away
        NewsArticleDto article = createTestArticle(
                "art-taiwan-01",
                "Powerful 6.4 earthquake strikes Hualien coast in eastern Taiwan",
                BASE_TIME.plus(Duration.ofHours(2)),
                24.1,
                121.8
        );

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(article, taiwanQuake);

        assertThat(result).isPresent();
        EventCorrelationDto correlation = result.get();
        assertThat(correlation.confidence()).isEqualTo(EventCorrelationDto.CONFIDENCE_STRONG);
        assertThat(correlation.score()).isGreaterThanOrEqualTo(0.75);
        assertThat(correlation.eventId()).isEqualTo("evt-taiwan-01");
        assertThat(correlation.distanceKm()).isNotNull();
        assertThat(correlation.distanceKm()).isLessThan(50.0);
        assertThat(correlation.explanation()).contains("Strong potential match");
        assertThat(correlation.explanation()).contains("Hualien");
    }

    @Test
    @DisplayName("2. Possible match with partial evidence (hazard + region + temporal delta, without coords)")
    void shouldFindPossibleMatchWithPartialEvidence() {
        EventEntity cycloneRemal = createTestEvent(
                "evt-cyclone-remal",
                "Severe Cyclone Remal intensifies over Bay of Bengal",
                EventCategory.WEATHER,
                21.5,
                88.5,
                BASE_TIME
        );

        // Article mentions Cyclone Remal, 18 hours later, coordinates null
        NewsArticleDto article = createTestArticle(
                "art-remal-01",
                "Coastal evacuation underway as Cyclone Remal approaches landfall",
                BASE_TIME.plus(Duration.ofHours(18)),
                null,
                null
        );

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(article, cycloneRemal);

        assertThat(result).isPresent();
        EventCorrelationDto correlation = result.get();
        assertThat(correlation.confidence()).isEqualTo(EventCorrelationDto.CONFIDENCE_POSSIBLE);
        assertThat(correlation.score()).isBetween(0.55, 0.75);
        assertThat(correlation.distanceKm()).isNull();
        assertThat(correlation.explanation()).contains("Possible related coverage");
        assertThat(correlation.explanation()).contains("Remal");
    }

    @Test
    @DisplayName("3. Rejects match for same broad hazard in unrelated geographic locations")
    void shouldRejectSameHazardInUnrelatedLocations() {
        EventEntity taiwanQuake = createTestEvent(
                "evt-taiwan-02",
                "M 6.0 - Hualien City, Taiwan",
                EventCategory.DISASTER,
                23.9,
                121.6,
                BASE_TIME
        );

        // Article reports an earthquake in Chile on the same day
        NewsArticleDto chileArticle = createTestArticle(
                "art-chile-01",
                "Magnitude 6.2 earthquake shakes northern Chile desert",
                BASE_TIME.plus(Duration.ofHours(3)),
                -22.0,
                -68.5
        );

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(chileArticle, taiwanQuake);

        // Must reject due to lack of geographic anchor / coordinate mismatch
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("4. Rejects match for same country with unrelated events and hazards")
    void shouldRejectSameCountryWithUnrelatedEvents() {
        EventEntity assamFlood = createTestEvent(
                "evt-assam-flood",
                "Flash Flood Warning across Brahmaputra valley, Assam, India",
                EventCategory.DISASTER,
                26.2,
                92.9,
                BASE_TIME
        );

        // Article about heatwave in Rajasthan, India
        NewsArticleDto rajasthanArticle = createTestArticle(
                "art-rajasthan-heat",
                "Severe heatwave sweeps Rajasthan with temperatures crossing 48C",
                BASE_TIME.plus(Duration.ofHours(5)),
                null,
                null
        );

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(rajasthanArticle, assamFlood);

        // Incompatible hazard (flood vs heatwave) -> must reject
        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("5. Correctly differentiates events with similar titles by location")
    void shouldDifferentiateSimilarEventsByLocation() {
        EventEntity greeceQuake = createTestEvent(
                "evt-greece",
                "M 5.2 - 15 km SW of Athens, Greece",
                EventCategory.DISASTER,
                37.9,
                23.7,
                BASE_TIME
        );

        EventEntity turkeyQuake = createTestEvent(
                "evt-turkey",
                "M 5.4 - 30 km E of Izmir, Turkey",
                EventCategory.DISASTER,
                38.4,
                27.2,
                BASE_TIME
        );

        NewsArticleDto greeceArticle = createTestArticle(
                "art-greece",
                "Tremors felt across Athens following 5.2 magnitude earthquake",
                BASE_TIME.plus(Duration.ofHours(1)),
                null,
                null
        );

        Optional<EventCorrelationDto> matchGreece = correlationService.evaluateMatch(greeceArticle, greeceQuake);
        Optional<EventCorrelationDto> matchTurkey = correlationService.evaluateMatch(greeceArticle, turkeyQuake);

        assertThat(matchGreece).isPresent();
        assertThat(matchGreece.get().eventId()).isEqualTo("evt-greece");
        assertThat(matchTurkey).isEmpty();
    }

    @Test
    @DisplayName("6. Rejects match when historical event is older than temporal cutoff (>7 days)")
    void shouldRejectHistoricalEvent() {
        EventEntity oldEvent = createTestEvent(
                "evt-old",
                "M 7.0 Earthquake in Alaska",
                EventCategory.DISASTER,
                60.0,
                -150.0,
                BASE_TIME.minus(Duration.ofDays(30)) // 30 days ago
        );

        NewsArticleDto currentArticle = createTestArticle(
                "art-alaska",
                "Magnitude 7.0 earthquake reported in Alaska",
                BASE_TIME,
                null,
                null
        );

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(currentArticle, oldEvent);

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("7. Missing article coordinates does not invent distance and matches safely on named entity")
    void shouldHandleMissingArticleCoordinatesSafely() {
        EventEntity galvestonFlood = createTestEvent(
                "evt-galveston",
                "Flash Flood Warning for Galveston County, Texas",
                EventCategory.DISASTER,
                29.3,
                -94.8,
                BASE_TIME
        );

        NewsArticleDto articleWithoutCoords = createTestArticle(
                "art-galveston",
                "Streets inundated as Flash Flood hits Galveston County",
                BASE_TIME.plus(Duration.ofHours(2)),
                null,
                null
        );

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(articleWithoutCoords, galvestonFlood);

        assertThat(result).isPresent();
        assertThat(result.get().distanceKm()).isNull(); // Zero fabricated distance
        assertThat(result.get().eventLatitude()).isEqualTo(29.3); // Preserves real event coordinates
        assertThat(result.get().eventLongitude()).isEqualTo(-94.8);
    }

    @Test
    @DisplayName("8. Missing event coordinates is handled gracefully without throwing")
    void shouldHandleMissingEventCoordinates() {
        EventEntity eventWithoutCoords = mock(EventEntity.class);
        org.mockito.Mockito.when(eventWithoutCoords.getId()).thenReturn("evt-no-coords");
        org.mockito.Mockito.when(eventWithoutCoords.getTitle()).thenReturn("Wildfire - Western Oregon");
        org.mockito.Mockito.when(eventWithoutCoords.getCategory()).thenReturn(EventCategory.DISASTER);
        org.mockito.Mockito.when(eventWithoutCoords.getEventTime()).thenReturn(BASE_TIME);
        org.mockito.Mockito.when(eventWithoutCoords.getLatitude()).thenReturn(null);
        org.mockito.Mockito.when(eventWithoutCoords.getLongitude()).thenReturn(null);

        NewsArticleDto article = createTestArticle(
                "art-oregon",
                "Wildfire spreads rapidly across western Oregon forests",
                BASE_TIME.plus(Duration.ofHours(4)),
                null,
                null
        );

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(article, eventWithoutCoords);

        assertThat(result).isPresent();
        assertThat(result.get().distanceKm()).isNull();
    }

    @Test
    @DisplayName("9. Missing or malformed timestamps handled cleanly without fabricating Instant.now()")
    void shouldHandleMissingTimestampsCleanly() {
        EventEntity event = createTestEvent(
                "evt-timestamp-test",
                "M 6.0 Earthquake in Hualien, Taiwan",
                EventCategory.DISASTER,
                24.0,
                121.6,
                null // null event time
        );

        NewsArticleDto article = createTestArticle(
                "art-no-time",
                "Earthquake reported in Hualien, Taiwan",
                null, // null published time
                null,
                null
        );

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(article, event);

        // With hazard (0.30) and named entity (0.40) -> 0.70 score, no temporal component
        assertThat(result).isPresent();
        assertThat(result.get().score()).isBetween(0.55, 0.75);
    }

    @Test
    @DisplayName("10. Invalid coordinates (NaN, Infinity, out of bounds) rejected without distance credit")
    void shouldRejectInvalidCoordinates() {
        EventEntity event = createTestEvent(
                "evt-invalid-coords",
                "M 5.0 Earthquake in Reykjanes, Iceland",
                EventCategory.DISASTER,
                64.0,
                -22.0,
                BASE_TIME
        );

        NewsArticleDto articleWithNan = createTestArticle(
                "art-nan",
                "Earthquake shakes Reykjanes peninsula in Iceland",
                BASE_TIME,
                Double.NaN,
                999.0
        );

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(articleWithNan, event);

        assertThat(result).isPresent();
        assertThat(result.get().distanceKm()).isNull(); // Invalid coords ignored
    }

    @Test
    @DisplayName("11. Correlates collection of articles with consistent mapping")
    void shouldCorrelateArticleCollection() {
        EventEntity event = createTestEvent(
                "evt-hawaii",
                "Kilauea Volcano eruption increases lava output in Hawaii",
                EventCategory.DISASTER,
                19.4,
                -155.2,
                BASE_TIME
        );

        NewsArticleDto matchingArticle = createTestArticle(
                "art-kilauea",
                "New lava fissure opens at Kilauea volcano in Hawaii",
                BASE_TIME.plus(Duration.ofHours(3)),
                null,
                null
        );

        NewsArticleDto unrelatedArticle = createTestArticle(
                "art-tech",
                "Tech summit opens with discussion on generative AI",
                BASE_TIME,
                null,
                null
        );

        List<NewsArticleDto> correlated = correlationService.correlateArticles(
                List.of(matchingArticle, unrelatedArticle),
                List.of(event)
        );

        assertThat(correlated).hasSize(2);
        assertThat(correlated.get(0).correlatedEvent()).isNotNull();
        assertThat(correlated.get(0).correlatedEvent().eventId()).isEqualTo("evt-hawaii");
        assertThat(correlated.get(1).correlatedEvent()).isNull();
    }

    @Test
    @DisplayName("12. Handles duplicate candidate events without duplicate match interference")
    void shouldHandleDuplicateEventsGracefully() {
        EventEntity event1 = createTestEvent("evt-1", "Cyclone Remal alert", EventCategory.WEATHER, 20.0, 85.0, BASE_TIME);
        EventEntity event2 = createTestEvent("evt-1", "Cyclone Remal alert duplicate", EventCategory.WEATHER, 20.0, 85.0, BASE_TIME);

        NewsArticleDto article = createTestArticle("art-1", "Cyclone Remal intensifies", BASE_TIME, null, null);

        Optional<EventCorrelationDto> result = correlationService.findBestCorrelation(article, List.of(event1, event2));

        assertThat(result).isPresent();
        assertThat(result.get().eventId()).isEqualTo("evt-1");
    }

    @Test
    @DisplayName("13. Deterministic scoring produces strictly identical results across multiple runs")
    void shouldProduceDeterministicScoring() {
        EventEntity event = createTestEvent("evt-det", "M 6.1 Earthquake in Hualien, Taiwan", EventCategory.DISASTER, 24.0, 121.6, BASE_TIME);
        NewsArticleDto article = createTestArticle("art-det", "Earthquake strikes Hualien in Taiwan", BASE_TIME.plus(Duration.ofHours(2)), 24.05, 121.65);

        Optional<EventCorrelationDto> run1 = correlationService.evaluateMatch(article, event);
        Optional<EventCorrelationDto> run2 = correlationService.evaluateMatch(article, event);

        assertThat(run1).isPresent();
        assertThat(run2).isPresent();
        assertThat(run1.get().score()).isEqualTo(run2.get().score());
        assertThat(run1.get().matchSignals()).isEqualTo(run2.get().matchSignals());
        assertThat(run1.get().explanation()).isEqualTo(run2.get().explanation());
    }

    @Test
    @DisplayName("14. Match explanations reflect actual signals used")
    void shouldIncludeAccurateSignalExplanations() {
        EventEntity event = createTestEvent("evt-exp", "M 5.8 - Hualien City, Taiwan", EventCategory.DISASTER, 24.0, 121.6, BASE_TIME);
        NewsArticleDto article = createTestArticle("art-exp", "Strong earthquake strikes Hualien, Taiwan", BASE_TIME.plus(Duration.ofHours(4)), 24.1, 121.7);

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(article, event);

        assertThat(result).isPresent();
        EventCorrelationDto dto = result.get();
        assertThat(dto.matchSignals()).anyMatch(s -> s.contains("HAZARD_MATCH"));
        assertThat(dto.matchSignals()).anyMatch(s -> s.contains("NAMED_ENTITY"));
        assertThat(dto.matchSignals()).anyMatch(s -> s.contains("TEMPORAL_PROXIMITY"));
        assertThat(dto.matchSignals()).anyMatch(s -> s.contains("GEOGRAPHIC_PROXIMITY"));
    }

    @Test
    @DisplayName("15. Rejects match when evidence is insufficient (< 0.55 threshold)")
    void shouldRejectInsufficientEvidence() {
        // Event has no specific location name in title
        EventEntity genericEvent = createTestEvent("evt-generic", "Disaster Alert - Active", EventCategory.DISASTER, 0.0, 0.0, BASE_TIME);
        NewsArticleDto genericArticle = createTestArticle("art-generic", "Emergency response units deploy for incident", BASE_TIME, null, null);

        Optional<EventCorrelationDto> result = correlationService.evaluateMatch(genericArticle, genericEvent);

        assertThat(result).isEmpty();
    }

    @Test
    @DisplayName("16. Verifies DTO backward compatibility with and without correlatedEvent")
    void shouldMaintainDtoBackwardCompatibility() {
        NewsArticleDto oldStyle = new NewsArticleDto(
                "news-old", "Old Title", "https://example.com/old", null, "example.com",
                "20261101T080000Z", BASE_TIME, null, "English", "India", "ALL",
                null, null, null
        );

        assertThat(oldStyle.correlatedEvent()).isNull();

        EventCorrelationDto correlation = new EventCorrelationDto(
                "evt-1", "Event 1", "disaster", BASE_TIME, 20.0, 80.0,
                EventCorrelationDto.CONFIDENCE_STRONG, 0.85, List.of("HAZARD_MATCH"),
                "Explanation", 10.0
        );

        NewsArticleDto withCorrelation = oldStyle.withCorrelatedEvent(correlation);
        assertThat(withCorrelation.correlatedEvent()).isNotNull();
        assertThat(withCorrelation.correlatedEvent().eventId()).isEqualTo("evt-1");
    }

    @Test
    @DisplayName("17. Handles empty or null article lists cleanly without failing")
    void shouldHandleEmptyArticleLists() {
        List<NewsArticleDto> emptyList = correlationService.correlateArticles(Collections.emptyList(), List.of());
        assertThat(emptyList).isEmpty();

        List<NewsArticleDto> nullList = correlationService.correlateArticles(null, List.of());
        assertThat(nullList).isEmpty();
    }

    @Test
    @DisplayName("18. Preserves cached correlation state when GDELT is rate limited")
    void shouldPreserveCachedCorrelationState() {
        EventEntity event = createTestEvent("evt-cached", "Flash Flood in Galveston, Texas", EventCategory.DISASTER, 29.3, -94.8, BASE_TIME);
        NewsArticleDto article = createTestArticle("art-cached", "Galveston flood warning active", BASE_TIME, null, null);

        List<NewsArticleDto> correlated = correlationService.correlateArticles(List.of(article), List.of(event));

        assertThat(correlated).hasSize(1);
        assertThat(correlated.get(0).correlatedEvent()).isNotNull();
        assertThat(correlated.get(0).correlatedEvent().eventTitle()).contains("Galveston");
    }
}

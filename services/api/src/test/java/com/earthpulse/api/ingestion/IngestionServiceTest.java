package com.earthpulse.api.ingestion;

import com.earthpulse.api.events.EventCategory;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.events.EventSeverity;
import com.earthpulse.api.events.VeracityTier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest
@Transactional
class IngestionServiceTest {

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private IngestionSourceStatusRepository statusRepository;

    private IngestionService ingestionService;
    private IngestionSourceAdapter mockAdapter1;
    private IngestionSourceAdapter mockAdapter2;

    @BeforeEach
    void setUp() {
        mockAdapter1 = mock(IngestionSourceAdapter.class);
        when(mockAdapter1.getSourceId()).thenReturn("mock-feed-1");
        when(mockAdapter1.getSourceName()).thenReturn("Mock Feed 1");
        when(mockAdapter1.isEnabled()).thenReturn(true);

        mockAdapter2 = mock(IngestionSourceAdapter.class);
        when(mockAdapter2.getSourceId()).thenReturn("mock-feed-2");
        when(mockAdapter2.getSourceName()).thenReturn("Mock Feed 2");
        when(mockAdapter2.isEnabled()).thenReturn(true);

        ingestionService = new IngestionService(
                List.of(mockAdapter1, mockAdapter2),
                eventRepository,
                statusRepository
        );
    }

    @Test
    @DisplayName("Long NOAA NWS URN identifiers map to a deterministic primary key within 64 characters")
    void shouldFitLongUrnIdentifiersIntoPrimaryKey() {
        String urn = "urn:oid:2.49.0.1.840.0." + "a".repeat(40) + ".001.1";

        String id = ingestionService.generateStableId("noaa-nws", urn);

        assertThat(id).hasSizeLessThanOrEqualTo(64);
        assertThat(ingestionService.generateStableId("noaa-nws", urn)).isEqualTo(id);
        assertThat(ingestionService.generateStableId("noaa-nws", urn + "x")).isNotEqualTo(id);
    }

    @Test
    @DisplayName("Real NWS alerts with long URN ids persist instead of failing on a fixed-width column")
    void shouldPersistEventsWithLongExternalIds() {
        String urn = "urn:oid:2.49.0.1.840.0." + "b".repeat(40) + ".001.1";
        NormalizedEventRecord record = new NormalizedEventRecord(
                "mock-feed-1",
                urn,
                "Flood Warning for a long NWS area description",
                "Summary",
                EventCategory.WEATHER,
                EventSeverity.HIGH,
                VeracityTier.REPORTED,
                38.9,
                -77.0,
                null,
                Instant.parse("2026-12-09T10:00:00Z"),
                Instant.parse("2026-12-09T10:00:00Z"),
                "NOAA NWS",
                "https://api.weather.gov/alerts/urn"
        );

        when(mockAdapter1.fetchEvents()).thenReturn(List.of(record));

        IngestionService.IngestionResult result = ingestionService.ingestFromAdapter(mockAdapter1);

        assertThat(result.status()).isEqualTo("SUCCESS");
        assertThat(result.newEventsCount()).isEqualTo(1);
        assertThat(result.failedEventsCount()).isZero();
        Optional<EventEntity> stored = eventRepository.findBySourceIdAndExternalId("mock-feed-1", urn);
        assertThat(stored).isPresent();
        assertThat(stored.get().getId()).hasSizeLessThanOrEqualTo(64);
    }

    @Test
    @DisplayName("Idempotent ingestion: repeated processing updates existing record without duplicating")
    void shouldBeIdempotentOnRepeatedIngestion() {
        NormalizedEventRecord record = new NormalizedEventRecord(
                "mock-feed-1",
                "ext-item-101",
                "Initial Title",
                "Initial Summary",
                EventCategory.DISASTER,
                EventSeverity.MEDIUM,
                VeracityTier.REPORTED,
                15.5,
                45.2,
                null,
                Instant.parse("2026-10-31T10:00:00Z"),
                Instant.parse("2026-10-31T10:00:00Z"),
                "Mock Feed 1",
                "https://example.com/item1"
        );

        when(mockAdapter1.fetchEvents()).thenReturn(List.of(record));

        // First run: new event created
        IngestionService.IngestionResult result1 = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(result1.status()).isEqualTo("SUCCESS");
        assertThat(result1.newEventsCount()).isEqualTo(1);
        assertThat(result1.updatedEventsCount()).isEqualTo(0);

        Optional<EventEntity> saved = eventRepository.findBySourceIdAndExternalId("mock-feed-1", "ext-item-101");
        assertThat(saved).isPresent();
        assertThat(saved.get().getTitle()).isEqualTo("Initial Title");
        assertThat(saved.get().isSimulatedDemo()).isFalse();

        // Second run with updated summary and severity
        NormalizedEventRecord updatedRecord = new NormalizedEventRecord(
                "mock-feed-1",
                "ext-item-101",
                "Updated Title",
                "Updated Detailed Summary",
                EventCategory.DISASTER,
                EventSeverity.HIGH,
                VeracityTier.REPORTED,
                15.5,
                45.2,
                null,
                Instant.parse("2026-10-31T10:00:00Z"),
                Instant.parse("2026-10-31T10:15:00Z"),
                "Mock Feed 1",
                "https://example.com/item1"
        );
        when(mockAdapter1.fetchEvents()).thenReturn(List.of(updatedRecord));

        IngestionService.IngestionResult result2 = ingestionService.ingestFromAdapter(mockAdapter1);
        assertThat(result2.status()).isEqualTo("SUCCESS");
        assertThat(result2.newEventsCount()).isEqualTo(0);
        assertThat(result2.updatedEventsCount()).isEqualTo(1);

        Optional<EventEntity> updated = eventRepository.findBySourceIdAndExternalId("mock-feed-1", "ext-item-101");
        assertThat(updated).isPresent();
        assertThat(updated.get().getTitle()).isEqualTo("Updated Title");
        assertThat(updated.get().getSummary()).isEqualTo("Updated Detailed Summary");
        assertThat(updated.get().getSeverity()).isEqualTo(EventSeverity.HIGH);
    }

    @Test
    @DisplayName("Isolates source failures: a failing adapter does not prevent other adapters from executing")
    void shouldIsolateFailuresBetweenSources() {
        when(mockAdapter1.fetchEvents()).thenThrow(new IngestionException("Network timeout connecting to upstream"));

        NormalizedEventRecord record = new NormalizedEventRecord(
                "mock-feed-2",
                "ext-item-202",
                "Feed 2 Event",
                "Summary 2",
                EventCategory.WEATHER,
                EventSeverity.CRITICAL,
                VeracityTier.CONFIRMED,
                -20.0,
                55.0,
                null,
                Instant.parse("2026-10-31T11:00:00Z"),
                Instant.parse("2026-10-31T11:00:00Z"),
                "Mock Feed 2",
                "https://example.com/item2"
        );
        when(mockAdapter2.fetchEvents()).thenReturn(List.of(record));

        List<IngestionService.IngestionResult> results = ingestionService.ingestAll();

        assertThat(results).hasSize(2);

        IngestionService.IngestionResult res1 = results.stream()
                .filter(r -> r.sourceId().equals("mock-feed-1")).findFirst().orElseThrow();
        assertThat(res1.status()).isEqualTo("FAILURE");
        assertThat(res1.errorMessage()).contains("Network timeout");

        IngestionService.IngestionResult res2 = results.stream()
                .filter(r -> r.sourceId().equals("mock-feed-2")).findFirst().orElseThrow();
        assertThat(res2.status()).isEqualTo("SUCCESS");
        assertThat(res2.newEventsCount()).isEqualTo(1);

        // Verify status table recorded failure for feed 1 and success for feed 2
        Optional<IngestionSourceStatusEntity> status1 = statusRepository.findBySourceId("mock-feed-1");
        assertThat(status1).isPresent();
        assertThat(status1.get().getLastStatus()).isEqualTo("FAILURE");
        assertThat(status1.get().getLastErrorMessage()).contains("Network timeout");

        Optional<IngestionSourceStatusEntity> status2 = statusRepository.findBySourceId("mock-feed-2");
        assertThat(status2).isPresent();
        assertThat(status2.get().getLastStatus()).isEqualTo("SUCCESS");
        assertThat(status2.get().getEventsIngestedCount()).isGreaterThanOrEqualTo(1);
    }
}

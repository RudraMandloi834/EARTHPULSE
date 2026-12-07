package com.earthpulse.api.events;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Transactional
class EventSpatialIntegrationTest {

    @Autowired
    private EventRepository eventRepository;

    @Test
    @DisplayName("Persists spatial Point with SRID 4326 and retrieves coordinates accurately")
    void shouldPersistAndRetrieveSpatialPoint() {
        String testId = "test-geo-point-" + System.currentTimeMillis();

        EventEntity entity = new EventEntity(
                testId,
                "Test Rome Event",
                "Rome spatial test summary",
                EventCategory.SECURITY,
                EventSeverity.MEDIUM,
                VeracityTier.CONFIRMED,
                41.9028,
                12.4964,
                0.0,
                Instant.now(),
                Instant.now(),
                Instant.now(),
                "Rome Source",
                "https://example.com/rome",
                false
        );

        eventRepository.save(entity);

        Optional<EventEntity> retrieved = eventRepository.findById(testId);
        assertThat(retrieved).isPresent();
        assertThat(retrieved.get().getLocation()).isNotNull();
        assertThat(retrieved.get().getLocation().getSRID()).isEqualTo(4326);
        assertThat(retrieved.get().getLocation().getX()).isEqualTo(12.4964);
        assertThat(retrieved.get().getLocation().getY()).isEqualTo(41.9028);
        assertThat(retrieved.get().getLongitude()).isEqualTo(12.4964);
        assertThat(retrieved.get().getLatitude()).isEqualTo(41.9028);
    }

    @Test
    @DisplayName("findEventsInStandardViewport returns only events within bounding box")
    void shouldQueryStandardViewport() {
        // Query around Mediterranean: west 10, south 35, east 20, north 45
        List<EventEntity> events = eventRepository.findEventsInStandardViewport(10.0, 35.0, 20.0, 45.0, null, 10);
        assertThat(events).isNotNull();
        for (EventEntity event : events) {
            assertThat(event.getLongitude()).isBetween(10.0, 20.0);
            assertThat(event.getLatitude()).isBetween(35.0, 45.0);
        }
    }

    @Test
    @DisplayName("findEventsInAntimeridianViewport handles bounding box spanning international date line")
    void shouldQueryAntimeridianViewport() {
        // Antimeridian crossing: west=170 to east=-160 (covering 170..180 and -180..-160)
        List<EventEntity> events = eventRepository.findEventsInAntimeridianViewport(170.0, -50.0, -160.0, 50.0, null, 10);
        assertThat(events).isNotNull();
        for (EventEntity event : events) {
            boolean inWestBox = event.getLongitude() >= 170.0 && event.getLongitude() <= 180.0;
            boolean inEastBox = event.getLongitude() >= -180.0 && event.getLongitude() <= -160.0;
            assertThat(inWestBox || inEastBox).isTrue();
            assertThat(event.getLatitude()).isBetween(-50.0, 50.0);
        }
    }

    @Test
    @DisplayName("findAll with Pageable sorts stably by eventTime descending")
    void shouldSortPaginatedEventsDescending() {
        Page<EventEntity> page = eventRepository.findAll(
                PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, "eventTime"))
        );

        assertThat(page.getContent()).isNotEmpty();
        List<EventEntity> content = page.getContent();
        for (int i = 0; i < content.size() - 1; i++) {
            Instant current = content.get(i).getEventTime();
            Instant next = content.get(i + 1).getEventTime();
            assertThat(current).isAfterOrEqualTo(next);
        }
    }
}

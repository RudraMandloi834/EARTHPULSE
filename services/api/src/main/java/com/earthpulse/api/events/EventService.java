package com.earthpulse.api.events;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.common.ResourceNotFoundException;
import com.earthpulse.api.events.dto.CategoryInfoResponse;
import com.earthpulse.api.events.dto.EventResponse;
import com.earthpulse.api.events.dto.EventSummaryResponse;
import com.earthpulse.api.events.dto.ViewportQueryRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

@Service
@Transactional(readOnly = true)
public class EventService {

    public static final int MAX_PAGE_SIZE = 100;
    public static final int MAX_VIEWPORT_LIMIT = 500;

    private final EventRepository eventRepository;

    public EventService(EventRepository eventRepository) {
        this.eventRepository = eventRepository;
    }

    /**
     * Backward-compatible retrieve paginated events with optional category and time range filters.
     */
    public PagedResponse<EventResponse> getEvents(
            String categoryStr,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        return getEvents(categoryStr, null, null, null, from, to, page, size);
    }

    /**
     * Multi-dimensional paginated list of events with category, severity, source, simulated status,
     * and temporal bounds.
     */
    public PagedResponse<EventResponse> getEvents(
            String categoryStr,
            String severityStr,
            String sourceId,
            Boolean isSimulatedDemo,
            Instant from,
            Instant to,
            int page,
            int size
    ) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));

        Pageable pageable = PageRequest.of(boundedPage, boundedSize,
                Sort.by(Sort.Direction.DESC, "eventTime").and(Sort.by(Sort.Direction.ASC, "id")));

        EventCategory category = EventCategory.findByKey(categoryStr).orElse(null);
        EventSeverity severity = EventSeverity.findByKey(severityStr).orElse(null);

        Specification<EventEntity> spec = Specification.where(null);
        if (category != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("category"), category));
        }
        if (severity != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("severity"), severity));
        }
        if (sourceId != null && !sourceId.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("sourceId"), sourceId.trim()));
        }
        if (isSimulatedDemo != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("simulatedDemo"), isSimulatedDemo));
        }
        if (from != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("eventTime"), from));
        }
        if (to != null) {
            spec = spec.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("eventTime"), to));
        }

        Page<EventEntity> entityPage = eventRepository.findAll(spec, pageable);
        Page<EventResponse> responsePage = entityPage.map(EventResponse::fromEntity);
        return PagedResponse.from(responsePage);
    }

    /**
     * Compute authentic situation summary metrics directly from persisted event data.
     */
    public EventSummaryResponse getEventSummary() {
        long total = eventRepository.count();
        long real = eventRepository.countBySimulatedDemo(false);
        long simulated = eventRepository.countBySimulatedDemo(true);
        Instant past24h = Instant.now().minus(Duration.ofHours(24));
        long quakes24h = eventRepository.countByCategoryAndEventTimeAfter(EventCategory.DISASTER, past24h);
        long activeDisasters = eventRepository.countByCategory(EventCategory.DISASTER);
        long critical = eventRepository.countBySeverity(EventSeverity.CRITICAL);
        long high = eventRepository.countBySeverity(EventSeverity.HIGH);
        long medium = eventRepository.countBySeverity(EventSeverity.MEDIUM);
        long low = eventRepository.countBySeverity(EventSeverity.LOW);
        Instant earliest = eventRepository.findEarliestEventTime().orElse(null);
        Instant latest = eventRepository.findLatestEventTime().orElse(null);

        return new EventSummaryResponse(
                total,
                real,
                simulated,
                quakes24h,
                activeDisasters,
                critical,
                high,
                medium,
                low,
                earliest,
                latest
        );
    }

    /**
     * Look up a single event by stable ID.
     */
    public EventResponse getEventById(String id) {
        EventEntity entity = eventRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Event with id '" + id + "' not found"));
        return EventResponse.fromEntity(entity);
    }

    /**
     * Spatial viewport query utilizing PostGIS indexes.
     * Handles both normal and antimeridian-crossing bounding boxes.
     */
    public List<EventResponse> getEventsInViewport(ViewportQueryRequest request) {
        int boundedLimit = Math.max(1, Math.min(request.limit(), MAX_VIEWPORT_LIMIT));
        String categoryParam = request.category() != null && !request.category().isBlank()
                ? EventCategory.fromKey(request.category()).name()
                : null;

        List<EventEntity> entities;
        if (request.crossesAntimeridian()) {
            entities = eventRepository.findEventsInAntimeridianViewport(
                    request.west(),
                    request.south(),
                    request.east(),
                    request.north(),
                    categoryParam,
                    boundedLimit
            );
        } else {
            entities = eventRepository.findEventsInStandardViewport(
                    request.west(),
                    request.south(),
                    request.east(),
                    request.north(),
                    categoryParam,
                    boundedLimit
            );
        }

        return entities.stream().map(EventResponse::fromEntity).toList();
    }

    /**
     * Return list of supported domain categories.
     */
    public List<CategoryInfoResponse> getSupportedCategories() {
        return Arrays.stream(EventCategory.values())
                .map(CategoryInfoResponse::from)
                .toList();
    }
}

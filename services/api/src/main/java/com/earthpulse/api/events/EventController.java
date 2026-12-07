package com.earthpulse.api.events;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.events.dto.CategoryInfoResponse;
import com.earthpulse.api.events.dto.EventResponse;
import com.earthpulse.api.events.dto.EventSummaryResponse;
import com.earthpulse.api.events.dto.ViewportQueryRequest;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * Versioned REST Controller for planetary events and spatial queries.
 */
@RestController
@RequestMapping("/api/v1")
@Validated
public class EventController {

    private final EventService eventService;

    public EventController(EventService eventService) {
        this.eventService = eventService;
    }

    /**
     * Paginated list of events with optional multi-dimensional filters.
     * Path: GET /api/v1/events
     */
    @GetMapping("/events")
    public ResponseEntity<PagedResponse<EventResponse>> getEvents(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String sourceId,
            @RequestParam(required = false) Boolean isSimulatedDemo,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        PagedResponse<EventResponse> response = eventService.getEvents(
                category, severity, sourceId, isSimulatedDemo, from, to, page, size);
        return ResponseEntity.ok(response);
    }

    /**
     * Authentic situation telemetry summary derived across all persisted events.
     * Path: GET /api/v1/events/summary
     */
    @GetMapping("/events/summary")
    public ResponseEntity<EventSummaryResponse> getEventSummary() {
        EventSummaryResponse summary = eventService.getEventSummary();
        return ResponseEntity.ok(summary);
    }

    /**
     * Look up a single event by ID.
     * Path: GET /api/v1/events/{id}
     */
    @GetMapping("/events/{id}")
    public ResponseEntity<EventResponse> getEventById(@PathVariable String id) {
        EventResponse response = eventService.getEventById(id);
        return ResponseEntity.ok(response);
    }

    /**
     * Spatial viewport query returning events within the bounding box.
     * Supports antimeridian crossing when west > east.
     * Path: GET /api/v1/events/viewport
     */
    @GetMapping("/events/viewport")
    public ResponseEntity<List<EventResponse>> getEventsInViewport(
            @RequestParam @NotNull(message = "West longitude is required")
            @DecimalMin(value = "-180.0", message = "West must be between -180.0 and 180.0")
            @DecimalMax(value = "180.0", message = "West must be between -180.0 and 180.0") Double west,

            @RequestParam @NotNull(message = "South latitude is required")
            @DecimalMin(value = "-90.0", message = "South must be between -90.0 and 90.0")
            @DecimalMax(value = "90.0", message = "South must be between -90.0 and 90.0") Double south,

            @RequestParam @NotNull(message = "East longitude is required")
            @DecimalMin(value = "-180.0", message = "East must be between -180.0 and 180.0")
            @DecimalMax(value = "180.0", message = "East must be between -180.0 and 180.0") Double east,

            @RequestParam @NotNull(message = "North latitude is required")
            @DecimalMin(value = "-90.0", message = "North must be between -90.0 and 90.0")
            @DecimalMax(value = "90.0", message = "North must be between -90.0 and 90.0") Double north,

            @RequestParam(required = false) Integer zoom,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) String category
    ) {
        ViewportQueryRequest request = new ViewportQueryRequest(west, south, east, north, zoom, limit, category);
        List<EventResponse> events = eventService.getEventsInViewport(request);
        return ResponseEntity.ok(events);
    }

    /**
     * Supported event categories.
     * Path: GET /api/v1/categories
     */
    @GetMapping("/categories")
    public ResponseEntity<List<CategoryInfoResponse>> getCategories() {
        return ResponseEntity.ok(eventService.getSupportedCategories());
    }
}

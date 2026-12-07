package com.earthpulse.api.intelligence;

import com.earthpulse.api.common.PagedResponse;
import com.earthpulse.api.intelligence.dto.*;
import com.earthpulse.api.intelligence.service.EventIntelligenceService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * REST controller for querying incident intelligence clusters, publisher corroboration,
 * conflicting report analyses, breaking news alerts, and publisher reliability.
 */
@RestController
@RequestMapping("/api/v1/intelligence")
@Validated
public class EventIntelligenceController {

    private final EventIntelligenceService intelligenceService;

    public EventIntelligenceController(EventIntelligenceService intelligenceService) {
        this.intelligenceService = intelligenceService;
    }

    /**
     * Lists aggregated incident clusters with multi-attribute filtering and corroboration signals.
     * Path: GET /api/v1/intelligence/clusters
     */
    @GetMapping("/clusters")
    public ResponseEntity<PagedResponse<ClusterSummaryDto>> getClusters(
            @RequestParam(value = "status", required = false)
            String status,

            @RequestParam(value = "category", required = false)
            String category,

            @RequestParam(value = "timespan", defaultValue = "48h")
            String timespan,

            @RequestParam(value = "minImpact", required = false)
            Double minImpact,

            @RequestParam(value = "isBreaking", required = false)
            Boolean isBreaking,

            @RequestParam(value = "minCorroboration", required = false)
            String minCorroboration,

            @RequestParam(value = "interests", required = false)
            String interests,

            @RequestParam(value = "personalized", defaultValue = "false")
            boolean personalized,

            @RequestParam(value = "page", defaultValue = "0")
            @Min(value = 0, message = "Page index must be >= 0")
            int page,

            @RequestParam(value = "size", defaultValue = "20")
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = 100, message = "Page size cannot exceed 100")
            int size
    ) {
        PagedResponse<ClusterSummaryDto> response;
        if (isBreaking == null && minCorroboration == null && interests == null && !personalized) {
            response = intelligenceService.getClusters(
                    status,
                    category,
                    timespan,
                    minImpact,
                    page,
                    size
            );
        } else {
            response = intelligenceService.getClusters(
                    status,
                    category,
                    timespan,
                    minImpact,
                    isBreaking,
                    minCorroboration,
                    interests,
                    personalized,
                    page,
                    size
            );
        }
        return ResponseEntity.ok(response);
    }

    /**
     * Retrieves full intelligence details for a specific incident cluster.
     * Path: GET /api/v1/intelligence/clusters/{id}
     */
    @GetMapping("/clusters/{id}")
    public ResponseEntity<IntelligenceClusterDto> getClusterById(@PathVariable("id") String id) {
        return intelligenceService.getClusterById(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Retrieves corroboration details for an incident cluster.
     * Path: GET /api/v1/intelligence/clusters/{id}/corroboration
     */
    @GetMapping("/clusters/{id}/corroboration")
    public ResponseEntity<EventCorroborationDto> getClusterCorroboration(@PathVariable("id") String id) {
        return intelligenceService.getClusterCorroboration(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Retrieves conflicting report summaries for an incident cluster.
     * Path: GET /api/v1/intelligence/clusters/{id}/conflicts
     */
    @GetMapping("/clusters/{id}/conflicts")
    public ResponseEntity<List<ReportConflictDto>> getClusterConflicts(@PathVariable("id") String id) {
        List<ReportConflictDto> conflicts = intelligenceService.getClusterConflicts(id);
        if (conflicts.isEmpty() && intelligenceService.getClusterById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(conflicts);
    }

    /**
     * Retrieves the chronological progression timeline for an incident cluster.
     * Path: GET /api/v1/intelligence/clusters/{id}/timeline
     */
    @GetMapping("/clusters/{id}/timeline")
    public ResponseEntity<List<ClusterTimelineEventDto>> getClusterTimeline(@PathVariable("id") String id) {
        List<ClusterTimelineEventDto> timeline = intelligenceService.getClusterTimeline(id);
        if (timeline.isEmpty() && intelligenceService.getClusterById(id).isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(timeline);
    }

    /**
     * Retrieves breaking news feed sorted by independent reporting velocity.
     * Path: GET /api/v1/intelligence/breaking
     */
    @GetMapping("/breaking")
    public ResponseEntity<PagedResponse<ClusterSummaryDto>> getBreakingNews(
            @RequestParam(value = "timespan", defaultValue = "24h")
            String timespan,

            @RequestParam(value = "minVelocity", required = false)
            Double minVelocity,

            @RequestParam(value = "page", defaultValue = "0")
            @Min(value = 0, message = "Page index must be >= 0")
            int page,

            @RequestParam(value = "size", defaultValue = "20")
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = 100, message = "Page size cannot exceed 100")
            int size
    ) {
        PagedResponse<ClusterSummaryDto> response = intelligenceService.getBreakingNews(
                timespan,
                minVelocity,
                page,
                size
        );
        return ResponseEntity.ok(response);
    }

    /**
     * Retrieves transparent publisher reliability intelligence.
     * Path: GET /api/v1/intelligence/publishers/{idOrDomain}/reliability
     */
    @GetMapping("/publishers/{idOrDomain}/reliability")
    public ResponseEntity<PublisherReliabilityDto> getPublisherReliability(
            @PathVariable("idOrDomain") String idOrDomain
    ) {
        return intelligenceService.getPublisherReliability(idOrDomain)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}

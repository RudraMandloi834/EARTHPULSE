package com.earthpulse.api.ingestion;

import com.earthpulse.api.ingestion.dto.SourceStatusResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Versioned REST Controller for ingestion source observability and manual sync triggers.
 * Read-only status inspection and safe trigger operations without credential exposure.
 */
@RestController
@RequestMapping("/api/v1/ingestion")
public class IngestionController {

    private final IngestionService ingestionService;

    public IngestionController(IngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    /**
     * Inspect operational health and metrics for all registered ingestion sources.
     * Path: GET /api/v1/ingestion/sources
     */
    @GetMapping("/sources")
    public ResponseEntity<List<SourceStatusResponse>> getSourceStatuses() {
        List<SourceStatusResponse> statuses = ingestionService.getSourceStatuses();
        return ResponseEntity.ok(statuses);
    }

    /**
     * Triggers immediate ingestion for a specific source adapter.
     * Path: POST /api/v1/ingestion/sources/{sourceId}/trigger
     */
    @PostMapping("/sources/{sourceId}/trigger")
    public ResponseEntity<IngestionService.IngestionResult> triggerSourceIngestion(
            @PathVariable String sourceId
    ) {
        IngestionService.IngestionResult result = ingestionService.ingestFromSource(sourceId);
        return ResponseEntity.ok(result);
    }
}

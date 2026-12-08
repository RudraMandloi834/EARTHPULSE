package com.earthpulse.api.processing.controller;

import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.processing.ProcessingProperties;
import com.earthpulse.api.processing.dto.ProcessedArticleDto;
import com.earthpulse.api.processing.dto.ProcessingRunMetricsDto;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.repository.ProcessedArticleRepository;
import com.earthpulse.api.processing.service.ProcessingCoordinator;
import com.earthpulse.api.processing.service.ProcessingLeaseService;
import com.earthpulse.api.processing.service.ProcessingMetricsService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * REST controller exposing management, metrics, triggering, and intelligence query endpoints
 * for the Phase 13I News Processing & Intelligence Pipeline.
 */
@RestController
@RequestMapping("/api/v1/processing")
public class ProcessingController {

    private static final Logger log = LoggerFactory.getLogger(ProcessingController.class);

    private final ProcessingCoordinator coordinator;
    private final ProcessingLeaseService leaseService;
    private final ProcessingMetricsService metricsService;
    private final ProcessedArticleRepository processedRepository;
    private final CollectedArticleRepository collectedRepository;
    private final ProcessingProperties properties;
    private final ObjectMapper objectMapper;

    public ProcessingController(
            ProcessingCoordinator coordinator,
            ProcessingLeaseService leaseService,
            ProcessingMetricsService metricsService,
            ProcessedArticleRepository processedRepository,
            CollectedArticleRepository collectedRepository,
            ProcessingProperties properties,
            ObjectMapper objectMapper
    ) {
        this.coordinator = coordinator;
        this.leaseService = leaseService;
        this.metricsService = metricsService;
        this.processedRepository = processedRepository;
        this.collectedRepository = collectedRepository;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /**
     * Operational status of the news processing engine.
     */
    @GetMapping("/status")
    public ResponseEntity<ProcessingStatusResponse> getStatus() {
        long totalCollected = collectedRepository.count();
        long totalProcessed = processedRepository.count();
        long pendingCount = leaseService.countDueArticles();
        long failedCount = processedRepository.countByProcessingStatus("FAILED");
        long reviewRequiredCount = processedRepository.countByProcessingStatus("REVIEW_REQUIRED");
        long syndicatedCount = processedRepository.countByIsSyndicatedTrue();
        ProcessingRunMetricsDto latestRun = metricsService.getLatestRun().orElse(null);

        ProcessingStatusResponse response = new ProcessingStatusResponse(
                properties.getMode().name(),
                properties.getPipelineVersion(),
                totalCollected,
                totalProcessed,
                pendingCount,
                failedCount,
                reviewRequiredCount,
                syndicatedCount,
                latestRun
        );

        return ResponseEntity.ok(response);
    }

    /**
     * Recent pipeline batch execution run reports.
     */
    @GetMapping("/runs")
    public ResponseEntity<List<ProcessingRunMetricsDto>> getRecentRuns(
            @RequestParam(defaultValue = "20") int limit
    ) {
        return ResponseEntity.ok(metricsService.getRecentRuns(limit));
    }

    /**
     * Manually triggers a batch processing execution run.
     */
    @PostMapping("/trigger")
    public ResponseEntity<ProcessingTriggerResponse> triggerProcessing(
            @RequestParam(required = false) Integer batchSize,
            @RequestParam(required = false) Integer maxDurationSeconds,
            @RequestParam(defaultValue = "false") boolean async
    ) {
        int effectiveBatchSize = batchSize != null ? Math.min(50, Math.max(1, batchSize)) : properties.getBatchSize();
        int effectiveDuration = maxDurationSeconds != null ? Math.min(300, Math.max(5, maxDurationSeconds)) : properties.getMaxExecutionDurationSeconds();

        if (async) {
            CompletableFuture.runAsync(() -> {
                try {
                    coordinator.runProcessingBatch(effectiveBatchSize, effectiveDuration);
                } catch (Exception e) {
                    log.error("Error executing asynchronous processing trigger: {}", e.getMessage(), e);
                }
            });
            return ResponseEntity.accepted().body(new ProcessingTriggerResponse(
                    "ACCEPTED",
                    "Processing batch started asynchronously.",
                    null
            ));
        }

        ProcessingRunMetricsDto metrics = coordinator.runProcessingBatch(effectiveBatchSize, effectiveDuration);
        return ResponseEntity.ok(new ProcessingTriggerResponse(
                "COMPLETED",
                metrics != null ? "Processing batch completed successfully." : "No articles were due for processing.",
                metrics
        ));
    }

    /**
     * Paginated intelligence search across enriched articles.
     */
    @GetMapping("/articles")
    public ResponseEntity<Page<ProcessedArticleDto>> getArticles(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String countryCode,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) Boolean syndicated,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        int safeSize = Math.min(Math.max(1, size), 100);
        int safePage = Math.max(0, page);

        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "normalizedPublishedAt"));

        Specification<ProcessedArticleEntity> spec = Specification.where(null);

        if (category != null && !category.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("primaryCategory"), category.trim()));
        }
        if (countryCode != null && !countryCode.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(cb.upper(root.get("countryCode")), countryCode.trim().toUpperCase()));
        }
        if (city != null && !city.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(cb.lower(root.get("city")), city.trim().toLowerCase()));
        }
        if (scope != null && !scope.isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("geographicScope"), scope.trim().toUpperCase()));
        }
        if (syndicated != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("isSyndicated"), syndicated));
        }
        if (search != null && !search.isBlank()) {
            String pattern = "%" + search.trim().toLowerCase() + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("title")), pattern),
                    cb.like(cb.lower(root.get("summary")), pattern)
            ));
        }

        Page<ProcessedArticleEntity> entityPage = processedRepository.findAll(spec, pageable);
        Page<ProcessedArticleDto> dtoPage = entityPage.map(entity -> ProcessedArticleDto.fromEntity(entity, objectMapper));

        return ResponseEntity.ok(dtoPage);
    }

    public record ProcessingStatusResponse(
            String mode,
            String pipelineVersion,
            long totalCollected,
            long totalProcessed,
            long pendingCount,
            long failedCount,
            long reviewRequiredCount,
            long syndicatedCount,
            ProcessingRunMetricsDto latestRun
    ) {}

    public record ProcessingTriggerResponse(
            String status,
            String message,
            ProcessingRunMetricsDto metrics
    ) {}
}

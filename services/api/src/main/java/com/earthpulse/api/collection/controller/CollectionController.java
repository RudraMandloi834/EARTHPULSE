package com.earthpulse.api.collection.controller;

import com.earthpulse.api.collection.CollectionProperties;
import com.earthpulse.api.collection.dto.CollectedArticleDto;
import com.earthpulse.api.collection.dto.CollectionMetricsDto;
import com.earthpulse.api.collection.entity.CollectionRunEntity;
import com.earthpulse.api.collection.model.CollectionExecutionMode;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.collection.service.CollectionCoordinator;
import com.earthpulse.api.collection.service.CollectionLeaseService;
import com.earthpulse.api.collection.service.CollectionMetricsService;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * REST Controller exposing operational controls and observability endpoints
 * for the Independent News Collection Engine.
 */
@RestController
@RequestMapping("/api/v1/collection")
public class CollectionController {

    private final CollectionProperties properties;
    private final CollectionCoordinator coordinator;
    private final CollectionLeaseService leaseService;
    private final CollectionMetricsService metricsService;
    private final CollectedArticleRepository articleRepository;

    public CollectionController(
            CollectionProperties properties,
            CollectionCoordinator coordinator,
            CollectionLeaseService leaseService,
            CollectionMetricsService metricsService,
            CollectedArticleRepository articleRepository
    ) {
        this.properties = properties;
        this.coordinator = coordinator;
        this.leaseService = leaseService;
        this.metricsService = metricsService;
        this.articleRepository = articleRepository;
    }

    /**
     * Returns the current operational status of the collection engine.
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus() {
        long dueCount = leaseService.countDueSources();
        CollectionMetricsDto latest = metricsService.getLatestMetrics().orElse(null);

        Map<String, Object> response = Map.of(
                "executionMode", properties.getMode().name(),
                "workerRunning", coordinator.isRunning(),
                "dueSources", dueCount,
                "globalConcurrency", properties.getGlobalConcurrency(),
                "perDomainConcurrency", properties.getPerDomainConcurrency(),
                "leaseDurationMinutes", properties.getLeaseDurationMinutes(),
                "latestRun", latest != null ? latest : Map.of()
        );

        return ResponseEntity.ok(response);
    }

    /**
     * Returns historical collection run metrics.
     */
    @GetMapping("/runs")
    public ResponseEntity<List<CollectionMetricsDto>> getRuns(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.min(100, Math.max(1, size));
        List<CollectionMetricsDto> runs = metricsService.getRecentRuns(PageRequest.of(boundedPage, boundedSize));
        return ResponseEntity.ok(runs);
    }

    /**
     * Triggers an on-demand collection batch execution.
     */
    @PostMapping("/trigger")
    public ResponseEntity<?> triggerCollection(
            @RequestParam(required = false) Integer batchSize,
            @RequestParam(required = false) Integer maxDurationSeconds,
            @RequestParam(defaultValue = "true") boolean async
    ) {
        int effectiveBatchSize = batchSize != null ? Math.min(50, Math.max(1, batchSize)) : properties.getBatchSize();
        int effectiveDuration = maxDurationSeconds != null ? Math.min(300, Math.max(5, maxDurationSeconds)) : properties.getMaxExecutionDurationSeconds();

        if (async) {
            CompletableFuture.runAsync(() -> coordinator.runScheduledBatch(effectiveBatchSize, effectiveDuration));
            return ResponseEntity.accepted().body(Map.of(
                    "status", "ACCEPTED",
                    "message", "Collection batch triggered asynchronously",
                    "batchSize", effectiveBatchSize,
                    "maxDurationSeconds", effectiveDuration
            ));
        } else {
            CollectionRunEntity result = coordinator.runScheduledBatch(effectiveBatchSize, effectiveDuration);
            return ResponseEntity.ok(result);
        }
    }

    /**
     * Lists collected article records.
     */
    @GetMapping("/articles")
    public ResponseEntity<List<CollectedArticleDto>> getArticles(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) UUID publisherId,
            @RequestParam(required = false) UUID sourceId
    ) {
        int boundedPage = Math.max(0, page);
        int boundedSize = Math.min(100, Math.max(1, size));
        PageRequest pageRequest = PageRequest.of(boundedPage, boundedSize);

        List<CollectedArticleDto> articles;
        if (sourceId != null) {
            articles = articleRepository.findBySourceIdOrderByPublishedAtDesc(sourceId, pageRequest)
                    .stream()
                    .map(CollectedArticleDto::fromEntity)
                    .toList();
        } else if (publisherId != null) {
            articles = articleRepository.findByPublisherIdOrderByPublishedAtDesc(publisherId, pageRequest)
                    .stream()
                    .map(CollectedArticleDto::fromEntity)
                    .toList();
        } else {
            articles = articleRepository.findAllByOrderByCollectedAtDesc(pageRequest)
                    .stream()
                    .map(CollectedArticleDto::fromEntity)
                    .toList();
        }

        return ResponseEntity.ok(articles);
    }
}

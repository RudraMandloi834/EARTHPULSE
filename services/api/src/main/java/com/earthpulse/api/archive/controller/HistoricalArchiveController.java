package com.earthpulse.api.archive.controller;

import com.earthpulse.api.archive.dto.ArchiveArticleDto;
import com.earthpulse.api.archive.dto.ArchiveSearchFilter;
import com.earthpulse.api.archive.dto.ArchiveStatsDto;
import com.earthpulse.api.archive.dto.EventArchiveRelationDto;
import com.earthpulse.api.archive.service.HistoricalArchiveService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * REST controller exposing faceted search, spatial discovery, operational statistics,
 * and event-news correlation across the EARTHPULSE Historical News Archive.
 */
@RestController
@RequestMapping("/api/v1/archive")
public class HistoricalArchiveController {

    private static final Logger log = LoggerFactory.getLogger(HistoricalArchiveController.class);

    private final HistoricalArchiveService archiveService;

    public HistoricalArchiveController(HistoricalArchiveService archiveService) {
        this.archiveService = archiveService;
    }

    /**
     * Faceted historical search with multi-dimensional filtering, time presets, and spatial bounding.
     */
    @GetMapping("/articles")
    public ResponseEntity<Page<ArchiveArticleDto>> searchArticles(
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String country,
            @RequestParam(required = false) String countryCode,
            @RequestParam(required = false) String stateProvince,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) UUID publisherId,
            @RequestParam(required = false) String publisherDomain,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String timePreset,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromPublishedAt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toPublishedAt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromCollectedAt,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toCollectedAt,
            @RequestParam(required = false) String processingStatus,
            @RequestParam(required = false) Boolean syndicated,
            @RequestParam(required = false) Double minLat,
            @RequestParam(required = false) Double minLon,
            @RequestParam(required = false) Double maxLat,
            @RequestParam(required = false) Double maxLon,
            @RequestParam(required = false) Double centerLat,
            @RequestParam(required = false) Double centerLon,
            @RequestParam(required = false) Double radiusKm,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "publishedAt") String sortBy,
            @RequestParam(defaultValue = "DESC") String sortDirection
    ) {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                scope, country, countryCode, stateProvince, city, category,
                publisherId, publisherDomain, keyword, timePreset,
                fromPublishedAt, toPublishedAt, fromCollectedAt, toCollectedAt,
                processingStatus, syndicated,
                minLat, minLon, maxLat, maxLon,
                centerLat, centerLon, radiusKm,
                page, size, sortBy, sortDirection
        );

        return ResponseEntity.ok(archiveService.search(filter));
    }

    /**
     * Retrieves an individual historical article with complete publisher and source provenance.
     */
    @GetMapping("/articles/{id}")
    public ResponseEntity<ArchiveArticleDto> getArticleById(@PathVariable UUID id) {
        return archiveService.getArticleById(id)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Retrieves all independent publisher coverage clustered under a wire syndication story.
     */
    @GetMapping("/articles/syndication/{clusterId}")
    public ResponseEntity<List<ArchiveArticleDto>> getArticlesBySyndicationCluster(
            @PathVariable String clusterId
    ) {
        return ResponseEntity.ok(archiveService.getArticlesBySyndicationCluster(clusterId));
    }

    /**
     * Retrieves historical news articles correlated with a specific physical incident event.
     */
    @GetMapping("/events/{eventId}/articles")
    public ResponseEntity<EventArchiveRelationDto> getArticlesRelatedToEvent(
            @PathVariable String eventId,
            @RequestParam(required = false) Double radiusKm,
            @RequestParam(required = false) Integer timeWindowHours
    ) {
        return archiveService.getArticlesRelatedToEvent(eventId, radiusKm, timeWindowHours)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Real-time operational statistics, category/geographic distributions, and archive volume.
     */
    @GetMapping("/stats")
    public ResponseEntity<ArchiveStatsDto> getArchiveStats() {
        return ResponseEntity.ok(archiveService.getArchiveStats());
    }

    /**
     * PostGIS spatial bounding-box discovery endpoint.
     */
    @GetMapping("/geo/bounding-box")
    public ResponseEntity<Page<ArchiveArticleDto>> getArticlesInBoundingBox(
            @RequestParam double minLat,
            @RequestParam double minLon,
            @RequestParam double maxLat,
            @RequestParam double maxLon,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null,
                null, null,
                minLat, minLon, maxLat, maxLon,
                null, null, null,
                page, size, "publishedAt", "DESC"
        );
        return ResponseEntity.ok(archiveService.search(filter));
    }

    /**
     * PostGIS spatial radius discovery endpoint.
     */
    @GetMapping("/geo/radius")
    public ResponseEntity<Page<ArchiveArticleDto>> getArticlesInRadius(
            @RequestParam double lat,
            @RequestParam double lon,
            @RequestParam(defaultValue = "100.0") double radiusKm,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        ArchiveSearchFilter filter = new ArchiveSearchFilter(
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null,
                null, null,
                null, null, null, null,
                lat, lon, radiusKm,
                page, size, "publishedAt", "DESC"
        );
        return ResponseEntity.ok(archiveService.search(filter));
    }
}

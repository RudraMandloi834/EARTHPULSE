package com.earthpulse.api.archive.service;

import com.earthpulse.api.archive.ArchiveProperties;
import com.earthpulse.api.archive.dto.*;
import com.earthpulse.api.archive.repository.ArchiveArticleRepository;
import com.earthpulse.api.collection.repository.CollectedArticleRepository;
import com.earthpulse.api.events.EventEntity;
import com.earthpulse.api.events.EventRepository;
import com.earthpulse.api.processing.entity.ProcessedArticleEntity;
import com.earthpulse.api.processing.model.ProcessingCategory;
import com.earthpulse.api.publisher.entity.PublisherEntity;
import com.earthpulse.api.publisher.repository.PublisherRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Date;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * High-performance query and analytics engine for the EARTHPULSE Historical News Archive.
 * Provides multi-dimensional faceted searching, PostGIS spatial radius & bounding-box discovery,
 * real-time database telemetry, and cross-phase event relationship correlation.
 */
@Service
public class HistoricalArchiveService {

    private static final Logger log = LoggerFactory.getLogger(HistoricalArchiveService.class);

    private final ArchiveProperties properties;
    private final ArchiveArticleRepository archiveRepository;
    private final CollectedArticleRepository collectedRepository;
    private final EventRepository eventRepository;
    private final PublisherRepository publisherRepository;
    private final ObjectMapper objectMapper;

    public HistoricalArchiveService(
            ArchiveProperties properties,
            ArchiveArticleRepository archiveRepository,
            CollectedArticleRepository collectedRepository,
            EventRepository eventRepository,
            PublisherRepository publisherRepository,
            ObjectMapper objectMapper
    ) {
        this.properties = properties;
        this.archiveRepository = archiveRepository;
        this.collectedRepository = collectedRepository;
        this.eventRepository = eventRepository;
        this.publisherRepository = publisherRepository;
        this.objectMapper = objectMapper;
    }

    /**
     * Executes multi-dimensional faceted search across the historical news archive.
     */
    @Transactional(readOnly = true)
    public Page<ArchiveArticleDto> search(ArchiveSearchFilter filter) {
        int safePage = Math.max(0, filter.page());
        int safeSize = Math.min(Math.max(1, filter.size()), properties.getMaxPageSize());

        // 1. Spatial Radius Discovery
        if (filter.hasRadius()) {
            double effectiveRadiusMeters = Math.min(filter.radiusKm(), properties.getMaxRadiusKm()) * 1000.0;
            Pageable pageable = PageRequest.of(safePage, safeSize);
            Page<ProcessedArticleEntity> spatialPage = archiveRepository.findWithinRadius(
                    filter.centerLat(), filter.centerLon(), effectiveRadiusMeters, pageable
            );
            return spatialPage.map(entity -> ArchiveArticleDto.fromEntity(entity, objectMapper));
        }

        // 2. Spatial Bounding Box Discovery
        if (filter.hasBoundingBox()) {
            Pageable pageable = PageRequest.of(safePage, safeSize);
            Page<ProcessedArticleEntity> bboxPage = archiveRepository.findWithinBoundingBox(
                    filter.minLat(), filter.minLon(), filter.maxLat(), filter.maxLon(), pageable
            );
            return bboxPage.map(entity -> ArchiveArticleDto.fromEntity(entity, objectMapper));
        }

        // 3. Faceted Specification Search
        Sort.Direction direction = "ASC".equalsIgnoreCase(filter.sortDirection()) ? Sort.Direction.ASC : Sort.Direction.DESC;
        String sortProperty = switch (filter.sortBy().toLowerCase(Locale.ROOT)) {
            case "processedat" -> "processedAt";
            case "confidence" -> "geographicConfidence";
            default -> "normalizedPublishedAt";
        };
        Pageable pageable = PageRequest.of(safePage, safeSize, Sort.by(direction, sortProperty));

        Specification<ProcessedArticleEntity> spec = buildSpecification(filter);
        Page<ProcessedArticleEntity> entityPage = archiveRepository.findAll(spec, pageable);

        return entityPage.map(entity -> ArchiveArticleDto.fromEntity(entity, objectMapper));
    }

    /**
     * Retrieves an individual historical article with complete publisher provenance.
     */
    @Transactional(readOnly = true)
    public Optional<ArchiveArticleDto> getArticleById(UUID id) {
        return archiveRepository.findByIdWithDetails(id)
                .map(entity -> ArchiveArticleDto.fromEntity(entity, objectMapper));
    }

    /**
     * Retrieves all independent publisher coverage clustered under a wire syndication ID.
     */
    @Transactional(readOnly = true)
    public List<ArchiveArticleDto> getArticlesBySyndicationCluster(String clusterId) {
        if (clusterId == null || clusterId.isBlank()) {
            return Collections.emptyList();
        }
        return archiveRepository.findBySyndicationClusterIdWithDetails(clusterId.trim())
                .stream()
                .map(entity -> ArchiveArticleDto.fromEntity(entity, objectMapper))
                .collect(Collectors.toList());
    }

    /**
     * Discovers historical articles spatially and temporally associated with a sensory incident event.
     */
    @Transactional(readOnly = true)
    public Optional<EventArchiveRelationDto> getArticlesRelatedToEvent(
            String eventId, Double radiusKm, Integer temporalWindowHours
    ) {
        Optional<EventEntity> optEvent = eventRepository.findById(eventId);
        if (optEvent.isEmpty()) {
            return Optional.empty();
        }

        EventEntity event = optEvent.get();
        double effectiveRadiusKm = (radiusKm != null && radiusKm > 0)
                ? Math.min(radiusKm, properties.getMaxRadiusKm())
                : properties.getDefaultRadiusKm();

        int effectiveHours = (temporalWindowHours != null && temporalWindowHours > 0)
                ? temporalWindowHours
                : properties.getDefaultTimeWindowHours();

        Instant fromTime = event.getEventTime().minus(Duration.ofHours(effectiveHours));
        Instant toTime = event.getEventTime().plus(Duration.ofHours(effectiveHours));

        List<ProcessedArticleEntity> spatialCandidates = archiveRepository.findWithinRadiusAndWindow(
                event.getLatitude(),
                event.getLongitude(),
                effectiveRadiusKm * 1000.0,
                fromTime,
                toTime
        );

        List<ArchiveArticleDto> articles = spatialCandidates.stream()
                .map(entity -> ArchiveArticleDto.fromEntity(entity, objectMapper))
                .collect(Collectors.toList());

        long independentPublishers = articles.stream()
                .map(ArchiveArticleDto::publisherId)
                .filter(Objects::nonNull)
                .distinct()
                .count();

        long syndicatedStories = articles.stream()
                .filter(ArchiveArticleDto::isSyndicated)
                .count();

        EventArchiveRelationDto relation = new EventArchiveRelationDto(
                event.getId(),
                event.getTitle(),
                event.getCategory() != null ? event.getCategory().name() : "GENERAL",
                event.getSeverity() != null ? event.getSeverity().name() : "UNKNOWN",
                event.getLatitude(),
                event.getLongitude(),
                event.getEventTime(),
                effectiveRadiusKm,
                effectiveHours,
                articles,
                articles.size(),
                (int) independentPublishers,
                (int) syndicatedStories
        );

        return Optional.of(relation);
    }

    /**
     * Computes real-time operational statistics and distribution telemetry across the archive.
     */
    @Transactional(readOnly = true)
    public ArchiveStatsDto getArchiveStats() {
        long totalCollected = collectedRepository.count();
        long totalProcessed = archiveRepository.count();
        long pendingProcessing = collectedRepository.countDueForProcessing(Instant.now());
        long failedProcessing = archiveRepository.count((root, query, cb) -> cb.equal(root.get("processingStatus"), "FAILED"));
        long reviewRequired = archiveRepository.count((root, query, cb) -> cb.equal(root.get("processingStatus"), "REVIEW_REQUIRED"));
        long syndicatedCount = archiveRepository.count((root, query, cb) -> cb.isTrue(root.get("isSyndicated")));
        long distinctClusters = archiveRepository.countDistinctSyndicationClusters();
        double syndicationRate = totalProcessed > 0 ? (double) syndicatedCount / totalProcessed : 0.0;

        // Earliest and latest published dates
        Instant earliestPub = null;
        Instant latestPub = null;
        List<Object[]> dateRangeRows = archiveRepository.findPublishedAtRange();
        if (!dateRangeRows.isEmpty() && dateRangeRows.get(0) != null) {
            Object[] row = dateRangeRows.get(0);
            if (row.length >= 2) {
                if (row[0] instanceof Instant inst) earliestPub = inst;
                if (row[1] instanceof Instant inst) latestPub = inst;
            }
        }

        // Articles by Country (Top 20)
        List<CountryStatDto> countryStats = archiveRepository.countArticlesByCountryGroup(PageRequest.of(0, 20))
                .stream()
                .map(row -> new CountryStatDto(
                        (String) row[0],
                        (String) row[1],
                        ((Number) row[2]).longValue()
                ))
                .collect(Collectors.toList());

        // Articles by Category
        List<CategoryStatDto> categoryStats = archiveRepository.countArticlesByCategoryGroup()
                .stream()
                .map(row -> {
                    String catId = (String) row[0];
                    ProcessingCategory procCat = ProcessingCategory.fromString(catId);
                    String displayName = (procCat != null) ? procCat.getDisplayName() : catId;
                    return new CategoryStatDto(catId, displayName, ((Number) row[1]).longValue());
                })
                .collect(Collectors.toList());

        // Articles by Publisher (Top 15)
        List<PublisherStatDto> publisherStats = archiveRepository.countArticlesByPublisherGroup(15)
                .stream()
                .map(row -> new PublisherStatDto(
                        (UUID) row[0],
                        (String) row[1],
                        (String) row[2],
                        (String) row[3],
                        ((Number) row[4]).longValue()
                ))
                .collect(Collectors.toList());

        // Daily Collection Volume (Last 30 days)
        List<DailyVolumeDto> dailyCollection = archiveRepository.countDailyCollectionVolume(30)
                .stream()
                .map(row -> {
                    LocalDate date = null;
                    if (row[0] instanceof Date sqlDate) {
                        date = sqlDate.toLocalDate();
                    } else if (row[0] instanceof LocalDate ld) {
                        date = ld;
                    }
                    return new DailyVolumeDto(date, ((Number) row[1]).longValue());
                })
                .collect(Collectors.toList());

        // Daily Processing Volume (Last 30 days)
        List<DailyVolumeDto> dailyProcessing = archiveRepository.countDailyProcessingVolume(30)
                .stream()
                .map(row -> {
                    LocalDate date = null;
                    if (row[0] instanceof Date sqlDate) {
                        date = sqlDate.toLocalDate();
                    } else if (row[0] instanceof LocalDate ld) {
                        date = ld;
                    }
                    return new DailyVolumeDto(date, ((Number) row[1]).longValue());
                })
                .collect(Collectors.toList());

        return new ArchiveStatsDto(
                totalCollected,
                totalProcessed,
                pendingProcessing,
                failedProcessing,
                reviewRequired,
                syndicatedCount,
                distinctClusters,
                syndicationRate,
                earliestPub,
                latestPub,
                countryStats,
                categoryStats,
                publisherStats,
                dailyCollection,
                dailyProcessing,
                Instant.now()
        );
    }

    private Specification<ProcessedArticleEntity> buildSpecification(ArchiveSearchFilter filter) {
        Specification<ProcessedArticleEntity> spec = Specification.where(null);

        // Scope
        if (filter.scope() != null && !filter.scope().isBlank() && !"ALL".equalsIgnoreCase(filter.scope())) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("geographicScope"), filter.scope().trim().toUpperCase(Locale.ROOT)));
        }

        // Country
        if (filter.country() != null && !filter.country().isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(cb.lower(root.get("country")), filter.country().trim().toLowerCase(Locale.ROOT)));
        }

        // Country Code
        if (filter.countryCode() != null && !filter.countryCode().isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(cb.upper(root.get("countryCode")), filter.countryCode().trim().toUpperCase(Locale.ROOT)));
        }

        // State / Province
        if (filter.stateProvince() != null && !filter.stateProvince().isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(cb.lower(root.get("stateProvince")), filter.stateProvince().trim().toLowerCase(Locale.ROOT)));
        }

        // City
        if (filter.city() != null && !filter.city().isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(cb.lower(root.get("city")), filter.city().trim().toLowerCase(Locale.ROOT)));
        }

        // Category
        if (filter.category() != null && !filter.category().isBlank() && !"ALL".equalsIgnoreCase(filter.category())) {
            ProcessingCategory mappedCat = ProcessingCategory.fromString(filter.category().trim());
            String catId = (mappedCat != null) ? mappedCat.getId() : filter.category().trim().toUpperCase(Locale.ROOT);
            spec = spec.and((root, query, cb) -> cb.equal(root.get("primaryCategory"), catId));
        }

        // Publisher ID
        if (filter.publisherId() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("publisherId"), filter.publisherId()));
        }

        // Publisher Domain
        if (filter.publisherDomain() != null && !filter.publisherDomain().isBlank()) {
            String domain = filter.publisherDomain().trim().toLowerCase(Locale.ROOT);
            spec = spec.and((root, query, cb) -> cb.equal(cb.lower(root.join("publisher").get("canonicalDomain")), domain));
        }

        // Keyword Search (in Title or Summary)
        if (filter.keyword() != null && !filter.keyword().isBlank()) {
            String pattern = "%" + filter.keyword().trim().toLowerCase(Locale.ROOT) + "%";
            spec = spec.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("title")), pattern),
                    cb.like(cb.lower(root.get("summary")), pattern)
            ));
        }

        // Published Date Range
        Instant[] pubRange = filter.resolvePublishedAtRange();
        if (pubRange[0] != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("normalizedPublishedAt"), pubRange[0]));
        }
        if (pubRange[1] != null) {
            spec = spec.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("normalizedPublishedAt"), pubRange[1]));
        }

        // Collected Date Range
        if (filter.fromCollectedAt() != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), filter.fromCollectedAt()));
        }
        if (filter.toCollectedAt() != null) {
            spec = spec.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("createdAt"), filter.toCollectedAt()));
        }

        // Processing Status
        if (filter.processingStatus() != null && !filter.processingStatus().isBlank()) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("processingStatus"), filter.processingStatus().trim().toUpperCase(Locale.ROOT)));
        }

        // Syndicated
        if (filter.syndicated() != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("isSyndicated"), filter.syndicated()));
        }

        return spec;
    }
}

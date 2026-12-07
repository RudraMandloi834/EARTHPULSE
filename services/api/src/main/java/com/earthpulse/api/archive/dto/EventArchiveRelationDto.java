package com.earthpulse.api.archive.dto;

import java.time.Instant;
import java.util.List;

/**
 * Historical event intelligence dossier linking physical sensory events to corroborated
 * archive news articles, multi-publisher reports, and wire syndication clusters.
 */
public record EventArchiveRelationDto(
        String eventId,
        String eventTitle,
        String eventCategory,
        String eventSeverity,
        Double eventLatitude,
        Double eventLongitude,
        Instant eventTime,
        double searchRadiusKm,
        int temporalWindowHours,
        List<ArchiveArticleDto> correlatedArticles,
        int totalCorrelatedArticles,
        int independentPublisherCount,
        int syndicatedStoryCount
) {}

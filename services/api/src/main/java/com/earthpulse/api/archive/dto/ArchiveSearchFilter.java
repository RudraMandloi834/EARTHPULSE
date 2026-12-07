package com.earthpulse.api.archive.dto;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/**
 * Encapsulates multi-dimensional query filters for historical archive discovery.
 */
public record ArchiveSearchFilter(
        String scope,
        String country,
        String countryCode,
        String stateProvince,
        String city,
        String category,
        UUID publisherId,
        String publisherDomain,
        String keyword,
        String timePreset,
        Instant fromPublishedAt,
        Instant toPublishedAt,
        Instant fromCollectedAt,
        Instant toCollectedAt,
        String processingStatus,
        Boolean syndicated,
        Double minLat,
        Double minLon,
        Double maxLat,
        Double maxLon,
        Double centerLat,
        Double centerLon,
        Double radiusKm,
        int page,
        int size,
        String sortBy,
        String sortDirection
) {

    public ArchiveSearchFilter {
        if (size <= 0) size = 20;
        if (size > 100) size = 100;
        if (page < 0) page = 0;
        if (sortBy == null || sortBy.isBlank()) sortBy = "publishedAt";
        if (sortDirection == null || sortDirection.isBlank()) sortDirection = "DESC";
    }

    /**
     * Resolves the effective [from, to] Instant bounds for publishedAt based on timePreset or explicit parameters.
     */
    public Instant[] resolvePublishedAtRange() {
        Instant now = Instant.now();

        if (timePreset != null && !timePreset.isBlank()) {
            String preset = timePreset.trim().toLowerCase(Locale.ROOT);
            return switch (preset) {
                case "1h" -> new Instant[]{now.minus(Duration.ofHours(1)), now};
                case "24h" -> new Instant[]{now.minus(Duration.ofHours(24)), now};
                case "48h" -> new Instant[]{now.minus(Duration.ofHours(48)), now};
                case "7d" -> new Instant[]{now.minus(Duration.ofDays(7)), now};
                case "30d" -> new Instant[]{now.minus(Duration.ofDays(30)), now};
                case "all" -> new Instant[]{null, null};
                default -> new Instant[]{fromPublishedAt, toPublishedAt};
            };
        }

        return new Instant[]{fromPublishedAt, toPublishedAt};
    }

    public boolean hasBoundingBox() {
        return minLat != null && minLon != null && maxLat != null && maxLon != null;
    }

    public boolean hasRadius() {
        return centerLat != null && centerLon != null && radiusKm != null && radiusKm > 0;
    }
}

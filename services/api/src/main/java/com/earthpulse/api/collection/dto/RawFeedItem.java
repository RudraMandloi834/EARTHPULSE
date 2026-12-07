package com.earthpulse.api.collection.dto;

import java.time.Instant;
import java.util.Map;

/**
 * Raw article item extracted from a feed before URL canonicalization and deduplication.
 */
public record RawFeedItem(
        String rawUrl,
        String title,
        String description,
        String author,
        Instant publishedAt,
        String guid,
        String enclosureUrl,
        String category,
        Map<String, String> extraMetadata
) {}

package com.earthpulse.api.processing.model;

import java.time.Instant;

/**
 * Application event published when newly collected articles finish processing
 * into processed_articles, allowing read caches to invalidate immediately.
 */
public record ArticlesProcessedEvent(
        int processedCount,
        Instant completedAt
) {
}

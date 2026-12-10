package com.earthpulse.api.ingestion;

import java.util.List;

/**
 * Interface contract for external intelligence and disaster feed adapters.
 */
public interface IngestionSourceAdapter {

    /**
     * Unique source key (e.g., "usgs-earthquakes", "gdacs-disasters").
     */
    String getSourceId();

    /**
     * Human-readable attribution name.
     */
    String getSourceName();

    /**
     * Whether this source adapter is currently enabled in application configuration.
     */
    boolean isEnabled();

    /**
     * Fetches, normalizes, and validates upstream event records.
     * Bounded by HTTP timeouts and isolating malformed records.
     *
     * @return list of parsed and validated NormalizedEventRecord instances.
     * @throws IngestionException if the upstream request fails.
     */
    List<NormalizedEventRecord> fetchEvents();

    /**
     * Fetches events along with HTTP duration, retry, and timeout telemetry.
     * Custom/mock adapters default cleanly to wrapping {@link #fetchEvents()}.
     */
    default FetchBatchResult fetchEventsWithTelemetry() {
        long startNs = System.nanoTime();
        List<NormalizedEventRecord> records = fetchEvents();
        long fetchMs = (System.nanoTime() - startNs) / 1_000_000L;
        return new FetchBatchResult(records != null ? records : List.of(), fetchMs, 0, 0);
    }

    record FetchBatchResult(
            List<NormalizedEventRecord> records,
            long fetchDurationMs,
            int retryCount,
            int timeoutCount
    ) {}
}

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
}

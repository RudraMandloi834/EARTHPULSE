package com.earthpulse.api.processing.model;

/**
 * Execution modes for the Phase 13I News Processing & Intelligence Pipeline.
 */
public enum ProcessingExecutionMode {
    /**
     * Web API only. Does not run automatically on startup; triggered via REST API.
     */
    NONE,

    /**
     * Executes a single bounded processing batch and terminates cleanly (ideal for GitHub Actions / cron).
     */
    SCHEDULED,

    /**
     * Runs continuously in the background polling for unprocessed articles (ideal for Render Background Worker).
     */
    CONTINUOUS
}

package com.earthpulse.api.processing.model;

/**
 * Lifecycle status of an article in the news processing & intelligence pipeline.
 */
public enum ProcessingStatus {
    PENDING,
    PROCESSING,
    PROCESSED,
    REVIEW_REQUIRED,
    FAILED
}

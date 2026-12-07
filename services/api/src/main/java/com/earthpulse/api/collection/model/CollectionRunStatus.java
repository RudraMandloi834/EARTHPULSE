package com.earthpulse.api.collection.model;

/**
 * Status of a news collection run cycle.
 */
public enum CollectionRunStatus {
    RUNNING,
    COMPLETED,
    FAILED,
    TIMED_OUT,
    INTERRUPTED
}

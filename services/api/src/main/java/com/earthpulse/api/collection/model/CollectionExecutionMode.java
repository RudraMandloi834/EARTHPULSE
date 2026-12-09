package com.earthpulse.api.collection.model;

/**
 * Execution mode for the independent news collection engine.
 */
public enum CollectionExecutionMode {
    NONE,
    SCHEDULED,
    CONTINUOUS,
    CLI_RUNNER_SINGLE,
    CLI_RUNNER_DAEMON,
    SCHEDULED_BATCH,
    WEB_CRAWLER,
    SINGLE_PUBLISHER,
    API_TRIGGERED;

    public static CollectionExecutionMode fromString(String value) {
        if (value == null || value.isBlank()) {
            return NONE;
        }
        for (CollectionExecutionMode mode : values()) {
            if (mode.name().equalsIgnoreCase(value.trim())) {
                return mode;
            }
        }
        return NONE;
    }
}

package com.earthpulse.api.cricket.model;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

/**
 * Scorecard and live-state data availability lifecycle states.
 */
public enum CricketAvailability {
    AVAILABLE,
    NOT_STARTED,
    PENDING,
    UNAVAILABLE_ON_PROVIDER,
    FAILED;

    /**
     * Canonical persistence representation supported by V18+ {@code VARCHAR(32)} columns.
     */
    public String toDbValue() {
        return name();
    }

    @JsonCreator
    public static CricketAvailability from(String raw) {
        if (raw == null || raw.isBlank()) {
            return UNAVAILABLE_ON_PROVIDER;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "AVAILABLE" -> AVAILABLE;
            case "NOT_STARTED" -> NOT_STARTED;
            case "PENDING" -> PENDING;
            case "UNAVAILABLE_ON_PROVIDER", "PROVIDER_UNAVAILABLE", "UNAVAILABLE" -> UNAVAILABLE_ON_PROVIDER;
            case "FAILED" -> FAILED;
            default -> UNAVAILABLE_ON_PROVIDER;
        };
    }
}

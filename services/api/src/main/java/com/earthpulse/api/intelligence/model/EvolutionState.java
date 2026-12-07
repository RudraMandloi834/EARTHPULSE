package com.earthpulse.api.intelligence.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/**
 * Deterministic lifecycle progression states for clustered event intelligence.
 */
public enum EvolutionState {

    EMERGING("EMERGING", "Emerging"),
    ESCALATING("ESCALATING", "Escalating"),
    STABILIZING("STABILIZING", "Stabilizing"),
    RESOLVED("RESOLVED", "Resolved"),
    UNKNOWN("UNKNOWN", "Unknown");

    private final String key;
    private final String label;

    EvolutionState(String key, String label) {
        this.key = key;
        this.label = label;
    }

    @JsonValue
    public String getKey() {
        return key;
    }

    public String getLabel() {
        return label;
    }

    @JsonCreator
    public static EvolutionState fromString(String value) {
        if (value == null || value.isBlank()) {
            return UNKNOWN;
        }
        String clean = value.trim().toUpperCase(Locale.ROOT);
        for (EvolutionState state : values()) {
            if (state.key.equals(clean) || state.name().equals(clean)) {
                return state;
            }
        }
        return UNKNOWN;
    }
}

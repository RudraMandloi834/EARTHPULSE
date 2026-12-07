package com.earthpulse.api.intelligence.model;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Locale;

/**
 * Veracity and corroboration confidence levels for intelligence assessments.
 */
public enum ConfidenceLevel {

    HIGH("HIGH"),
    MEDIUM("MEDIUM"),
    LOW("LOW");

    private final String value;

    ConfidenceLevel(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static ConfidenceLevel fromString(String input) {
        if (input == null || input.isBlank()) {
            return LOW;
        }
        String clean = input.trim().toUpperCase(Locale.ROOT);
        for (ConfidenceLevel cl : values()) {
            if (cl.value.equals(clean) || cl.name().equals(clean)) {
                return cl;
            }
        }
        return LOW;
    }
}

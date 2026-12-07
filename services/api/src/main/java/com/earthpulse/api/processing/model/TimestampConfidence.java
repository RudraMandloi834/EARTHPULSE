package com.earthpulse.api.processing.model;

/**
 * Veracity classification of article publication timestamps.
 */
public enum TimestampConfidence {
    EXACT("Provider Explicit Timestamp"),
    ESTIMATED("Parsed with Lenient Format"),
    FALLBACK("Collected At Fallback"),
    UNKNOWN("Unverifiable Timestamp");

    private final String description;

    TimestampConfidence(String description) {
        this.description = description;
    }

    public String getDescription() {
        return description;
    }
}

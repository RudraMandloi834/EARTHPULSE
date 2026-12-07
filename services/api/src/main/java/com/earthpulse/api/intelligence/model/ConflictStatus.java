package com.earthpulse.api.intelligence.model;

/**
 * Resolution status of a detected difference between reports.
 * Different reporting times are never automatically treated as direct contradictions.
 */
public enum ConflictStatus {
    /** An update where later reporting naturally supersedes earlier numbers as an event unfolds. */
    TEMPORAL_UPDATE("Temporal Update"),

    /** Contemporaneous reports providing different figures or statements. */
    POTENTIAL_DIFFERENCE("Potential Difference"),

    /** Genuine factual conflict without authoritative agency resolution available. */
    UNRESOLVED("Unresolved Discrepancy"),

    /** Verified direct contradiction between authoritative and non-authoritative claims. */
    CONFIRMED_CONTRADICTION("Confirmed Contradiction");

    private final String label;

    ConflictStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
